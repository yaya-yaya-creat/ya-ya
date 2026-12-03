package me.rerere.rikkahub.data.dsh.catalog

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

private const val TAG = "DshCatalogRepo"

/** 目录包在 npm 上的名字 */
private const val CATALOG_PKG = "dsh-plugin-catalog"

/** 目录包在 npm 镜像上的 tgz 地址模板 */
private const val NPM_MIRROR = "https://registry.npmmirror.com/"

/** 目录包的元信息（拿最新版本号用） */
private const val NPM_META = NPM_MIRROR + CATALOG_PKG

private const val UA =
    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

/**
 * DSH 插件目录（13k 条）的本地缓存与更新。
 *
 * 数据来源：npm 上的 [CATALOG_PKG] 包（awesome-dsh-plugin 发布）。
 * 它自带一个 plugins.json（约 18.8MB），列出所有插件的名称、图标、描述、
 * 分类、星数、能力标签和安装命令 —— 这就是 DSH Go 市场看到的那份数据。
 *
 * 更新策略：
 *   - npm 的 dist-tags.latest 是版本号（形如 2026.1126.27880），每天会变
 *   - 本地 meta.json 记着上次下的版本，比对不一致就重下
 *   - 用户也可以手动点「更新目录」强制刷新
 *
 * 缓存位置：filesDir/dsh-catalog/{catalog.json, meta.json}
 */
class DshCatalogRepository(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {

    private val dir: File get() = File(context.filesDir, "dsh-catalog").apply { mkdirs() }
    private val catalogFile: File get() = File(dir, "catalog.json")
    private val metaFile: File get() = File(dir, "meta.json")

    /** 本地是否已有可用的目录缓存 */
    fun hasCache(): Boolean = catalogFile.exists() && catalogFile.length() > 1024

    /** 读本地 meta */
    fun readMeta(): CatalogMeta? = runCatching {
        if (!metaFile.exists()) return null
        CatalogJson.decodeFromString<CatalogMeta>(metaFile.readText())
    }.getOrNull()

    /** 读本地目录（整份解析，约 18.8MB，调用方自己缓存结果） */
    suspend fun loadCatalog(): Result<CatalogRoot> = withContext(Dispatchers.IO) {
        runCatching {
            require(hasCache()) { "目录尚未下载" }
            Log.d(TAG, "parsing catalog (" + catalogFile.length() / 1024 / 1024 + " MB)")
            val text = catalogFile.readText()
            val root = CatalogJson.decodeFromString<CatalogRoot>(text)
            Log.d(TAG, "parsed " + root.plugins.size + " plugins")
            root
        }
    }

    /** 查 npm 上的最新版本号 */
    suspend fun fetchRemoteVersion(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = httpGet(NPM_META)
            val obj = Json.parseToJsonElement(body.toString(Charsets.UTF_8)).jsonObject
            val latest = obj["dist-tags"]?.jsonObject?.get("latest")?.jsonPrimitive?.contentOrNull
            requireNotNull(latest) { "npm 返回里没有 dist-tags.latest" }
            Log.d(TAG, "remote catalog version: " + latest)
            latest
        }
    }

    /** 检查是否有新版本。返回 (有更新?, 远端版本号) */
    suspend fun checkUpdate(): Result<Pair<Boolean, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val remote = fetchRemoteVersion().getOrThrow()
            val local = readMeta()?.version.orEmpty()
            (remote != local) to remote
        }
    }

    /**
     * 下载并解压目录包。
     *
     * tgz 里只有一个 package/plugins.json 和一个 package/index.json，
     * 我们只要 plugins.json（带图标与截图的那份）。
     */
    suspend fun downloadCatalog(
        onProgress: (String) -> Unit = {},
    ): Result<CatalogMeta> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress("查询最新版本…")
            val version = fetchRemoteVersion().getOrThrow()

            onProgress("下载目录包…")
            val tgzUrl = NPM_MIRROR + CATALOG_PKG + "/-/" + CATALOG_PKG + "-" + version + ".tgz"
            Log.d(TAG, "downloading " + tgzUrl)
            val bytes = httpGet(tgzUrl)
            Log.d(TAG, "downloaded " + bytes.size / 1024 / 1024 + " MB")

            onProgress("解压…")
            val extracted = extractPluginsJson(bytes)
            onProgress("写入缓存…")
            catalogFile.writeBytes(extracted)

            // 校验能解析
            val root = CatalogJson.decodeFromString<CatalogRoot>(catalogFile.readText())
            val meta = CatalogMeta(
                version = version,
                downloadedAt = System.currentTimeMillis(),
                count = root.plugins.size,
            )
            metaFile.writeText(CatalogJson.encodeToString(CatalogMeta.serializer(), meta))
            Log.d(TAG, "catalog cached: " + meta.count + " plugins, v" + version)
            meta
        }
    }

    /** 从 tgz 里抽出 plugins.json 的字节 */
    private fun extractPluginsJson(tgz: ByteArray): ByteArray {
        var result: ByteArray? = null
        val tarIn = GZIPInputStream(tgz.inputStream())
        val buf = ByteArray(512)
        while (true) {
            val read = readFully(tarIn, buf)
            if (read < 512) break
            // tar 头：name 在 0..100
            val name = String(buf, 0, 100, Charsets.UTF_8).trimEnd('\u0000', ' ')
            if (name.isEmpty()) break
            val sizeStr = String(buf, 124, 12, Charsets.UTF_8).trim('\u0000', ' ')
            val size = if (sizeStr.isEmpty()) 0L else sizeStr.toLong(8)
            val data = ByteArray(size.toInt())
            if (size > 0) readFully(tarIn, data)
            // 跳过 padding
            val pad = (512 - (size % 512)) % 512
            if (pad > 0) readFully(tarIn, ByteArray(pad.toInt()))
            if (name.endsWith("plugins.json")) {
                result = data
                break
            }
        }
        return result ?: error("tgz 里没有找到 plugins.json")
    }

    private fun readFully(input: java.io.InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) break
            off += n
        }
        return off
    }

    /** 清掉本地缓存 */
    fun clearCache() {
        catalogFile.delete()
        metaFile.delete()
    }

    private fun httpGet(url: String): ByteArray {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { resp ->
            require(resp.isSuccessful) { "HTTP " + resp.code + " from " + url }
            return resp.body?.bytes() ?: error("empty body")
        }
    }
}
