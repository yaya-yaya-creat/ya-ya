package me.rerere.rikkahub.data.dsh.catalog

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.dsh.DshEngineRisk
import me.rerere.rikkahub.data.net.VideoNet
import okhttp3.Request

/**
 * 装之前先探一次依赖：拉 package.json，看有没有 @deepseek-ai 引擎包。
 *
 * 市场目录里没有 dependencies 字段，所以只能现拉：
 *  - 有 npm 字段 → registry.npmmirror.com/<pkg>/latest（带 dependencies）
 *  - 否则走 GitHub raw 的 package.json
 *
 * 结果写进 DshEngineRisk，市场列表据此标「需引擎 · 功能受限」。
 */
object DshDependencyProbe {
    private const val TAG = "DshDepProbe"
    private const val UA = "Mozilla/5.0 (Linux; Android) RikkaHub"

    suspend fun probe(plugin: CatalogPlugin): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val text = fetchPackageJson(plugin) ?: return@runCatching false
            val needsEngine = ENGINE_ANY.find(text) != null
            DshEngineRisk.note(plugin.name, needsEngine)
            Log.d(TAG, plugin.name + " needsEngine=" + needsEngine)
            needsEngine
        }
    }

    private val ENGINE_ANY = Regex("@deepseek-ai/(dsh|cordis|cosmokit)")

    private fun fetchPackageJson(plugin: CatalogPlugin): String? {
        val urls = buildList {
            val npm = plugin.npm
            if (!npm.isNullOrBlank()) {
                add("https://registry.npmmirror.com/" + npm + "/latest")
            }
            val repo = githubRepo(plugin)
            if (repo != null) {
                add("https://raw.githubusercontent.com/" + repo + "/HEAD/package.json")
                add("https://cdn.jsdelivr.net/gh/" + repo + "@main/package.json")
            }
        }
        for (u in urls) {
            val body = runCatching {
                val req = Request.Builder().url(u).header("User-Agent", UA).build()
                VideoNet.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.getOrNull()
            if (!body.isNullOrBlank()) return body
        }
        return null
    }

    /** 从 install 命令里抠出 owner/repo */
    private fun githubRepo(plugin: CatalogPlugin): String? {
        val s = plugin.install
        Regex("github:([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)").find(s)?.let { return it.groupValues[1] }
        Regex("github\\.com/([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)").find(s)?.let { return it.groupValues[1] }
        if (plugin.owner.isNotBlank() && plugin.name.isNotBlank() && plugin.url.contains("github")) {
            return plugin.owner + "/" + plugin.name
        }
        return null
    }
}
