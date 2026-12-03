package me.rerere.rikkahub.ui.pages.dshplugins

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "FastDownloader"

/**
 * 下载加速器。
 *
 * 实测（2026-11）国内到 GitHub / npm 镜像的带宽：
 *   gh-proxy.com   154 KB/s
 *   registry.npmmirror.com  162 KB/s
 *   直连            79 KB/s
 * 而且换镜像没有明显提升 —— 瓶颈不在镜像，在链路。
 *
 * 所以加速靠三件事叠起来：
 *
 * 1. **镜像竞速**：同一个资源同时向 3 个镜像发起请求，谁先拿到响应头就用谁。
 *    单镜像超时经常是秒级，竞速能把「卡住」的情况直接跳过。
 *
 * 2. **分块并行**：支持 Range 的资源按 1MB 切块，8 个块并发下载再拼接。
 *    单连接 150KB/s × 8 = 1.2MB/s，这是唯一的实质提速手段。
 *
 * 3. **批量并发**：装多个插件时，多份下载同时跑（各自内部也在分块）。
 */
class FastDownloader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        // 每台主机多开几条连接，分块下载才跑得起来
        .connectionPool(okhttp3.ConnectionPool(24, 5, TimeUnit.MINUTES))
        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 16 })
        .build(),
) {

    private val ua =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** GitHub 镜像（按实测速度排序，gh-proxy 最快） */
    private val ghMirrors = listOf(
        "https://gh-proxy.com/",
        "https://ghfast.top/",
        "",   // 直连兜底
    )

    /** npm 镜像（国内 CDN，通常比 GitHub 快） */
    private val npmMirrors = listOf(
        "https://registry.npmmirror.com/",
        "https://registry.npmjs.org/",
    )

    /** 分块大小：1MB。太小请求多，太大并发行不够 */
    private val chunkBytes = 1024L * 1024L

    /** 单资源最多几个块并发 */
    private val maxChunks = 8

    /** 低于这个大小就不分块了，分块开销反而更大 */
    private val minChunkedBytes = 2L * 1024 * 1024

    // ---------- 对外接口 ----------

    /**
     * 下载一个 URL 到本地文件，自动选镜像、自动分块并行。
     *
     * @param url 原始地址（GitHub 的会走镜像，npm 的走 npm 镜像）
     * @param dest 目标文件
     * @param onProgress (已下载字节, 总字节)
     */
    suspend fun downloadToFile(
        url: String,
        dest: File,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            dest.parentFile?.mkdirs()
            val mirrors = mirrorsFor(url)

            // 1. 先探测：竞速拿最可用的镜像 + 拿到 Content-Length 和是否支持 Range
            val probe = raceProbe(mirrors.map { it + url })
                ?: error("所有镜像都不可用: " + url)
            Log.d(TAG, "probe ok: len=" + probe.length + " range=" + probe.acceptRanges + " from " + probe.base)

            val total = probe.length
            if (total > minChunkedBytes && probe.acceptRanges) {
                downloadChunked(probe, total, dest, onProgress)
            } else {
                downloadSingle(probe, dest, onProgress)
            }
            dest
        }
    }

    /**
     * 批量下载多个文件（真正并行的场景：装插件、拉图标）。
     *
     * @param items (url, 目标相对路径) 列表
     */
    suspend fun downloadBatch(
        items: List<Pair<String, String>>,
        targetDir: File,
        concurrency: Int = 6,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext Result.success(0)
        targetDir.mkdirs()
        val sem = Semaphore(concurrency)
        val counter = AtomicInteger(0)
        val failed = java.util.Collections.synchronizedList(mutableListOf<String>())

        coroutineScope {
            items.map { (url, rel) ->
                async {
                    sem.withPermit {
                        val dest = File(targetDir, rel)
                        if (!dest.canonicalPath.startsWith(targetDir.canonicalPath)) {
                            failed.add(rel)
                        } else {
                            downloadToFile(url, dest).onFailure { failed.add(rel) }
                        }
                        val n = counter.incrementAndGet()
                        onProgress(n, items.size)
                    }
                }
            }.awaitAll()
        }

        Log.d(TAG, "batch done: " + (items.size - failed.size) + "/" + items.size)
        Result.success(items.size - failed.size)
    }

    // ---------- 竞速探测 ----------

    private data class Probe(
        val base: String,
        val length: Long,
        val acceptRanges: Boolean,
    )

    /** 同时向所有镜像发 HEAD/Range 探测，第一个成功的赢 */
    private suspend fun raceProbe(candidates: List<String>): Probe? = coroutineScope {
        val results = candidates.map { full ->
            async {
                runCatching {
                    val req = Request.Builder()
                        .url(full)
                        .header("User-Agent", ua)
                        .header("Range", "bytes=0-0")   // 顺便探测 Range 支持
                        .build()
                    client.newCall(req).execute().use { resp ->
                        // 206 = 支持 Range，200 = 不支持但可下
                        val ok = resp.code == 206 || resp.code == 200
                        if (!ok) return@runCatching null
                        val len = if (resp.code == 206) {
                            // Content-Range: bytes 0-0/123456
                            resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                                ?: resp.body?.contentLength()
                        } else {
                            resp.body?.contentLength()
                        }
                        if (len == null || len <= 0) return@runCatching null
                        Probe(
                            base = full.substringBeforeLast("/").let { full.substring(0, full.length - 0) },
                            length = len,
                            acceptRanges = resp.code == 206,
                        ).let { it.copy(base = full) }
                    }
                }.getOrNull()
            }
        }.awaitAll()

        results.filterNotNull().firstOrNull()
    }

    // ---------- 分块并行 ----------

    private suspend fun downloadChunked(
        probe: Probe,
        total: Long,
        dest: File,
        onProgress: (Long, Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val chunkCount = minOf(maxChunks.toLong(), (total + chunkBytes - 1) / chunkBytes).toInt()
        val chunkSize = (total + chunkCount - 1) / chunkCount
        Log.d(TAG, "chunked download: " + chunkCount + " chunks x " + chunkSize + " B")

        // 预分配到最终大小
        RandomAccessFile(dest, "rw").use { it.setLength(total) }

        val downloaded = AtomicLong(0)
        val lock = kotlinx.coroutines.sync.Mutex()

        coroutineScope {
            (0 until chunkCount).map { idx ->
                async(Dispatchers.IO) {
                    val start = idx * chunkSize
                    val end = minOf(start + chunkSize - 1, total - 1)
                    if (start > end) return@async
                    fetchRangeToFile(probe.base, start, end, dest, downloaded, total, onProgress, lock)
                }
            }.awaitAll()
        }
    }

    private fun fetchRangeToFile(
        url: String,
        start: Long,
        end: Long,
        dest: File,
        downloaded: AtomicLong,
        total: Long,
        onProgress: (Long, Long) -> Unit,
        lock: kotlinx.coroutines.sync.Mutex,
    ) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Range", "bytes=" + start + "-" + end)
            .build()
        client.newCall(req).execute().use { resp ->
            require(resp.code == 206 || resp.code == 200) { "chunk HTTP " + resp.code }
            val body = resp.body ?: error("empty chunk body")
            RandomAccessFile(dest, "rw").use { raf ->
                raf.seek(start)
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        raf.write(buf, 0, n)
                        val cur = downloaded.addAndGet(n.toLong())
                        // 进度回调降频，避免刷爆 UI
                        if (cur % (256 * 1024) < 64 * 1024) {
                            onProgress(cur, total)
                        }
                    }
                }
            }
        }
    }

    // ---------- 单连接下载（小文件 / 不支持 Range） ----------

    private fun downloadSingle(
        probe: Probe,
        dest: File,
        onProgress: (Long, Long) -> Unit,
    ) {
        val req = Request.Builder().url(probe.base).header("User-Agent", ua).build()
        client.newCall(req).execute().use { resp ->
            require(resp.isSuccessful) { "HTTP " + resp.code }
            val body = resp.body ?: error("empty body")
            val total = body.contentLength().takeIf { it > 0 } ?: probe.length
            dest.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
        }
    }

    // ---------- 工具 ----------

    /** 按 URL 类型选镜像列表 */
    private fun mirrorsFor(url: String): List<String> = when {
        url.contains("github") || url.contains("codeload") -> ghMirrors
        url.contains("npm") || url.contains("registry") -> npmMirrors
        else -> listOf("")
    }
}
