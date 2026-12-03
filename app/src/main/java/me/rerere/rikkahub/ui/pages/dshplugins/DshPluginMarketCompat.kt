package me.rerere.rikkahub.ui.pages.dshplugins

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.dsh.catalog.CatalogPlugin
import me.rerere.rikkahub.data.dsh.catalog.InstallSpec
import me.rerere.workspace.WorkspaceManager
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

private const val TAG = "PluginInstall"

/** 全局单例下载器：连接池复用它，避免每次安装重开 */
private val downloader = FastDownloader()

/**
 * 从目录条目安装插件。
 *
 * 两种来源：
 *   InstallSpec.GitHub(owner/repo)  → codeload zip，走镜像
 *   InstallSpec.Npm(pkg)            → registry tarball，直接下
 *
 * 都解压到 workspace files/dsh/plugins/<name>/，返回沙箱内路径。
 */
object DshPluginMarketCompat {

    private val MIRRORS = listOf("https://gh-proxy.com/", "https://ghfast.top/", "")

    private const val NPM_MIRROR = "https://registry.npmmirror.com/"

    private const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun install(
        plugin: CatalogPlugin,
        workspaceRoot: String,
        workspaceManager: WorkspaceManager,
    ): String = withContext(Dispatchers.IO) {
        val filesDir = workspaceManager.filesDir(workspaceRoot)
        // 目录名用插件短名（不含 owner），避免路径里出现斜杠
        val dirName = plugin.name.substringAfterLast("/").ifBlank { plugin.name }
        val target = File(filesDir, "dsh/plugins/" + dirName)
        val tmp = File(filesDir, "dsh/.tmp-" + dirName)

        val spec = plugin.installSpec ?: error("插件没有可用的安装源")
        Log.d(TAG, "installing " + plugin.name + " via " + spec)

        target.deleteRecursively()
        // 不提前建 target：下载/解包失败时留个空目录，下次启动会报
        // 「no manifest found」把用户搞糊涂（看起来装上了、其实一个文件都没有）。
        // 只在真正拿到内容、要搬过去的那一刻才建。
        tmp.deleteRecursively()
        tmp.mkdirs()

        try {
            when (spec) {
                is InstallSpec.GitHub -> installFromGitHub(spec.repo, tmp, target)
                is InstallSpec.Npm -> installFromNpm(spec.pkg, plugin.version, tmp, target)
                is InstallSpec.TgzUrl -> installFromTgzUrl(spec.url, tmp, target)
            }
        } catch (e: Exception) {
            // 失败就彻底清干净：临时目录和目标目录都不留残骸
            Log.w(TAG, "install failed for " + plugin.name + ": " + e.message)
            runCatching { tmp.deleteRecursively() }
            runCatching { target.deleteRecursively() }
            throw e
        }

        tmp.deleteRecursively()

        // 先分析依赖，判断这个插件能不能在我们的宿主里跑
        val report = me.rerere.rikkahub.data.dsh.catalog.PluginDependencyAnalyzer
            .analyze(File(filesDir, "dsh/plugins/" + dirName))

        // 依赖 DSH 引擎包不再拒装：往插件 node_modules 里补一套 stub 包，
        // 让 import 能解析（能跑多少取决于插件用到多少引擎能力）。
        // 无论分析结果如何，都扫一遍插件源码里 import 的 @deepseek-ai/* 并补 stub，
        // 否则插件在 import 阶段就 ERR_MODULE_NOT_FOUND，装上也加载不了。
        runCatching {
            me.rerere.rikkahub.data.dsh.EngineStubs.ensureForPlugin(File(filesDir, "dsh/plugins/" + dirName))
        }.onFailure { Log.w(TAG, "engine stubs failed: " + it.message) }
        // 记录这个插件是否依赖引擎能力，供市场列表提前标注
        runCatching {
            me.rerere.rikkahub.data.dsh.DshEngineRisk.note(plugin.name, report.engineDependencies.isNotEmpty())
        }

        // 有普通 npm 依赖就在 rootfs 里装（测试过 zod 这类可以装）
        installDependenciesIfNeeded(plugin, workspaceRoot, workspaceManager, dirName)

        "/workspace/dsh/plugins/" + dirName
    }

    /**
     * 装插件自己的 npm 依赖。
     *
     * 通过 PRoot 在 rootfs 里执行 npm install —— 插件运行时就在那个环境里，
     * 依赖必须装在插件目录下（node_modules 就近解析）。
     * rootfs 的 npm 已配国内镜像（usr/local/etc/npmrc），装包速度可用。
     */
    private suspend fun installDependenciesIfNeeded(
        plugin: CatalogPlugin,
        workspaceRoot: String,
        workspaceManager: WorkspaceManager,
        dirName: String,
    ) = withContext(Dispatchers.IO) {
        runCatching {
            val filesDir = workspaceManager.filesDir(workspaceRoot)
            val pkgJson = File(filesDir, "dsh/plugins/" + dirName + "/package.json")
            if (!pkgJson.exists()) return@runCatching

            val text = pkgJson.readText()
            // 粗判：没有 dependencies 字段就不用装
            if (!text.contains("\"dependencies\"")) {
                Log.d(TAG, plugin.name + ": no dependencies, skip npm install")
                return@runCatching
            }
            Log.d(TAG, plugin.name + ": installing npm dependencies…")

            val linuxDir = workspaceManager.linuxDir(workspaceRoot)
            val npmBin = File(linuxDir, "usr/local/bin/npm")
            if (!npmBin.exists()) {
                Log.w(TAG, "npm not found, skip dependency install")
                return@runCatching
            }

            // 用 PRoot 跑，和 DshPluginHost 的启动参数保持一致
            val tempDir = workspaceManager.tempDir(workspaceRoot).apply { mkdirs() }
            val nativeDir = nativeLibraryDir
            val cmd = mutableListOf<String>()
            cmd += File(nativeDir, "libproot_exec.so").absolutePath
            cmd += listOf("--root-id", "--link2symlink", "--kill-on-exit")
            cmd += listOf("-r", linuxDir.absolutePath)
            cmd += listOf("-w", "/workspace/dsh/plugins/" + dirName)
            cmd += listOf("-b", filesDir.absolutePath + ":/workspace")
            listOf("/proc", "/dev", "/sys").forEach { p ->
                if (File(p).exists()) { cmd += "-b"; cmd += p }
            }
            cmd += "/usr/bin/env"
            cmd += "HOME=/root"
            cmd += "PATH=/usr/local/bin:/usr/bin:/bin"
            cmd += "/usr/local/bin/npm"
            cmd += "install"
            cmd += "--production"
            cmd += "--no-audit"
            cmd += "--no-fund"

            val pb = ProcessBuilder(cmd).directory(filesDir)
            pb.environment()["PROOT_TMP_DIR"] = tempDir.absolutePath
            pb.environment()["TMPDIR"] = tempDir.absolutePath
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText()
            val exit = proc.waitFor()
            Log.d(TAG, "npm install exit=" + exit + " out=" + out.takeLast(400))
        }.onFailure {
            Log.w(TAG, "installDependencies failed for " + plugin.name, it)
        }
    }

    /** 由 App 启动时注入 nativeLibraryDir（PRoot 的 so 在那儿） */
    @Volatile var nativeLibraryDir: String = ""


    /** GitHub zip：<repo>-main/ 前缀要剥掉。用 FastDownloader 分块并行下 */
    private suspend fun installFromGitHub(repo: String, tmp: File, target: File) {
        // 分支名不能写死：GitHub 上 main 是默认，但大量老仓还在 master。
        // 只试 main 会让这些插件 404 失败，表现就是「装不上」。
        val zip = File(tmp, "src.zip")
        var lastError: Throwable? = null
        var ok = false
        for (branch in listOf("main", "master")) {
            val url = "https://codeload.github.com/" + repo + "/zip/refs/heads/" + branch
            val res = runCatching { downloader.downloadToFile(url, zip) }
            if (res.isSuccess) {
                ok = true
                Log.d(TAG, "downloaded " + repo + "@" + branch)
                break
            }
            lastError = res.exceptionOrNull()
            Log.d(TAG, "branch " + branch + " miss for " + repo + ", trying next")
        }
        if (!ok) {
            throw lastError ?: IllegalStateException("下载失败：" + repo)
        }
        var files = 0
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                val name = e.name
                val slash = name.indexOf('/')
                if (!e.isDirectory && slash > 0) {
                    val rel = name.substring(slash + 1)
                    if (rel.isNotBlank() && !rel.contains("/.")) {
                        val out = File(target, rel)
                        if (out.canonicalPath.startsWith(target.canonicalPath)) {
                            out.parentFile?.mkdirs()
                            out.outputStream().use { o -> zis.copyTo(o) }
                            files++
                        }
                    }
                }
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        require(files > 0) { "GitHub zip 里没有文件，可能默认分支不是 main" }
        Log.d(TAG, "github install: " + files + " files")
    }

    /** npm tarball：package/ 前缀要剥掉 */

    /**
     * 从 npm 装。
     *
     * 不能直接用目录里记录的 version 拼 URL —— 实测 dsh-molecular-viewer 目录写 0.2.4，
     * npm 上只有 0.2.3，拼出来就是 404。所以先查 registry 的 metadata，
     * 拿 dist.tarball 这个**服务端给出的真实地址**再下。
     */
    private suspend fun installFromNpm(pkg: String, version: String?, tmp: File, target: File) {
        val metaUrl = NPM_MIRROR + pkg.replace("/", "%2F")
        val metaBytes = fetchWithMirrors(metaUrl)
        val meta = kotlinx.serialization.json.Json.parseToJsonElement(
            metaBytes.toString(Charsets.UTF_8)
        ).jsonObject

        // 版本解析：优先用目录里的，但必须是 registry 里真实存在的；否则用 latest
        val versions = meta["versions"]?.jsonObject
        val latest = meta["dist-tags"]?.jsonObject?.get("latest")?.jsonPrimitive?.contentOrNull
        val chosen = when {
            version != null && versions?.containsKey(version) == true -> version
            latest != null -> latest
            else -> error("npm 上没有这个包的可用版本: " + pkg)
        }
        if (version != null && chosen != version) {
            Log.w(TAG, pkg + ": 目录记录 " + version + " 不存在，改用 " + chosen)
        }

        // 服务端给的 tarball 地址最可靠
        val tarball = versions?.get(chosen)?.jsonObject
            ?.get("dist")?.jsonObject
            ?.get("tarball")?.jsonPrimitive?.contentOrNull
            ?: (NPM_MIRROR + pkg + "/-/" + pkg.substringAfterLast("/") + "-" + chosen + ".tgz")
        Log.d(TAG, "npm tarball: " + tarball)

        val bytes = fetchWithMirrors(tarball)
        val tgz = File(tmp, "src.tgz").apply { writeBytes(bytes) }

        // npm tarball 是 tar.gz，剥掉 package/ 前缀
        var files = 0
        java.util.zip.GZIPInputStream(tgz.inputStream()).use { gz ->
            val buf = ByteArray(512)
            while (true) {
                val n = readFully(gz, buf)
                if (n < 512) break
                val name = String(buf, 0, 100, Charsets.UTF_8).trimEnd('\u0000', ' ')
                if (name.isBlank()) break
                val sizeStr = String(buf, 124, 12, Charsets.UTF_8).trim('\u0000', ' ')
                val size = if (sizeStr.isBlank()) 0L else sizeStr.toLong(8)
                val data = ByteArray(size.toInt())
                if (size > 0) readFully(gz, data)
                val pad = ((512 - (size % 512)) % 512).toInt()
                if (pad > 0) readFully(gz, ByteArray(pad))

                val rel = name.removePrefix("package/")
                if (rel.isNotBlank() && !rel.endsWith("/") && !rel.contains("/.")) {
                    val out = File(target, rel)
                    if (out.canonicalPath.startsWith(target.canonicalPath)) {
                        out.parentFile?.mkdirs()
                        out.writeBytes(data)
                        files++
                    }
                }
            }
        }
        require(files > 0) { "npm tarball 里没有文件" }
        Log.d(TAG, "npm install: " + files + " files")
    }

    /**
     * 从 .tgz 直链安装（GitHub Releases 常见）。
     *
     * 这种包是标准 npm 包结构（顶层 package/ 目录），
     * 解压时剥掉 package/ 前缀即可。
     */
    private suspend fun installFromTgzUrl(url: String, tmp: File, target: File) {
        val tgz = File(tmp, "src.tgz")
        downloader.downloadToFile(url, tgz).getOrThrow()
        var files = 0
        java.util.zip.GZIPInputStream(tgz.inputStream()).use { gz ->
            val buf = ByteArray(512)
            while (true) {
                val n = readFully(gz, buf)
                if (n < 512) break
                val rawName = String(buf, 0, 100, Charsets.UTF_8).trimEnd('\u0000', ' ')
                if (rawName.isBlank()) break
                val sizeStr = String(buf, 124, 12, Charsets.UTF_8).trim('\u0000', ' ')
                val size = if (sizeStr.isBlank()) 0L else sizeStr.toLong(8)
                val data = ByteArray(size.toInt())
                if (size > 0) readFully(gz, data)
                val pad = ((512 - (size % 512)) % 512).toInt()
                if (pad > 0) readFully(gz, ByteArray(pad))

                val rel = rawName.removePrefix("package/")
                if (rel.isNotBlank() && !rel.endsWith("/") && !rel.contains("/.")) {
                    val out = File(target, rel)
                    if (out.canonicalPath.startsWith(target.canonicalPath)) {
                        out.parentFile?.mkdirs()
                        out.writeBytes(data)
                        files++
                    }
                }
            }
        }
        require(files > 0) { "tgz 里没有文件" }
        Log.d(TAG, "tgz install: " + files + " files")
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

    /**
     * 带镜像回退的 GET。
     *
     * 镜像只对 GitHub 有意义 —— registry.npmmirror.com 本身就是国内 CDN，
     * 再套一层 gh-proxy 纯属浪费（实测 ghfast.top 对 npm 域会超时 30 秒）。
     * 所以按 URL 类型选镜像列表：GitHub 走镜像，其他直连。
     */
    private fun fetchWithMirrors(url: String): ByteArray {
        val mirrors = if (url.contains("github") || url.contains("codeload"))
            MIRRORS
        else
            listOf("")   // 非 GitHub 直连
        var last: Exception? = null
        for (prefix in mirrors) {
            val full = if (prefix.isEmpty()) url else prefix + url
            try {
                val req = Request.Builder().url(full).header("User-Agent", UA).build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        return resp.body?.bytes() ?: error("empty body")
                    }
                    last = java.io.IOException("HTTP " + resp.code + " from " + full)
                }
            } catch (e: Exception) {
                Log.w(TAG, "mirror failed: " + full + " -> " + e.message)
                last = e
            }
        }
        throw last ?: java.io.IOException("all mirrors failed")
    }
}


