package me.rerere.rikkahub.data.ai.tools.local

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async

private const val TAG = "VideoSearchTool"

const val VIDEO_SEARCH_TOOL_NAME = "video_search"

/**
 * 视频搜索工具。
 *
 * 面向苹果CMS（MacCMS / maccms v10）标准 API：
 *   GET {base}/api.php/provide/vod/?ac=detail&wd={关键词}
 * 返回 JSON 里的 list[].vod_play_url 字段形如：
 *   "第01集$https://xxx.m3u8#第02集$https://yyy.m3u8"
 * 解析出播放地址后包成 [UIMessagePart.Video]，会话里就能直接播。
 *
 * 为什么做成「可配置源」而不是写死：这类聚合源随时会换域名或失效，
 * 写死的源一旦挂了整个功能就没用了。设置里填好自己的 API 即可。
 */
class VideoSearchTool(
    private val settingsStore: me.rerere.rikkahub.data.datastore.SettingsStore,
) {

    // 用 VideoNet 的客户端：带 DNS-over-HTTPS，绕过被污染的系统 DNS
    private val client = me.rerere.rikkahub.data.net.VideoNet.client

    private val ua =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    fun create(): Tool = Tool(
        name = VIDEO_SEARCH_TOOL_NAME,
        description = buildString {
            appendLine("Search movies and TV series, then return playable video URLs.")
            appendLine("The result is rendered as an inline player in the chat, so the user can watch without leaving.")
            appendLine()
            appendLine("Use this when the user asks to watch / find a video, film, or series.")
            append("Requires a configured CMS source in Settings > Media.")
        },
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("keyword", buildJsonObject {
                        put("type", "string")
                        put("description", "Title or keywords, e.g. 诡秘之主")
                    })
                    put("limit", buildJsonObject {
                        put("type", "integer")
                        put("description", "How many results to return, default 3")
                    })
                },
                required = listOf("keyword"),
            )
        },
        execute = { args ->
            val obj = args as? JsonObject
            val keyword = obj?.get("keyword")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val limit = obj?.get("limit")?.jsonPrimitive?.intOrNull ?: 3

            if (keyword.isBlank()) {
                listOf(UIMessagePart.Text("error: keyword is required"))
            } else {
                search(keyword, limit.coerceIn(1, 8))
            }
        },
    )

    private suspend fun search(keyword: String, limit: Int): List<UIMessagePart> =
        withContext(Dispatchers.IO) {
            val sources = loadSources()
            if (sources.isEmpty()) {
                return@withContext listOf(
                    UIMessagePart.Text(
                        "还没有配置视频源。请到 设置 → 媒体 → 视频源 填一个苹果CMS API 地址" +
                            "（形如 https://你的域名/api.php/provide/vod/），再让我搜一次。"
                    )
                )
            }

            var lastError: String? = null
            // 并发查所有源：串行时 3 个源 × 6 秒 ≈ 18 秒，用户以为卡死；
            // 并发后总耗时接近最快的那个源。
            val results = kotlinx.coroutines.coroutineScope {
                sources
                    .map { base ->
                        async(kotlinx.coroutines.Dispatchers.IO) {
                            base to runCatching { querySource(base, keyword) }
                        }
                    }
                    .map { it.await() }
            }
            for ((base, r) in results) {
                r.onSuccess { items ->
                    if (items.isNotEmpty()) {
                        val picked = items.take(limit)
                        val parts = mutableListOf<UIMessagePart>()
                        parts += UIMessagePart.Text(
                            "在「" + base.substringAfter("//").substringBefore("/") + "」找到 " +
                                items.size + " 个结果，给你前 " + picked.size + " 个："
                        )
                        picked.forEach { v ->
                            parts += UIMessagePart.Text(
                                "**" + v.title + "**" + (if (v.remarks.isNotBlank()) " · " + v.remarks else "") +
                                    (if (v.year.isNotBlank()) " · " + v.year else "")
                            )
                            // 集数放 metadata，播放器读它来渲染选集列表
                            val meta = buildJsonObject {
                                put("title", v.title)
                                put("episodes", kotlinx.serialization.json.buildJsonArray {
                                    v.episodes.forEach { (n, u) ->
                                        add(buildJsonObject {
                                            put("name", n)
                                            put("url", u)
                                        })
                                    }
                                })
                            }
                            parts += UIMessagePart.Video(url = v.playUrl, metadata = meta)
                        }
                        Log.d(TAG, "found " + picked.size + " videos from " + base)
                        // 记住这个源：写回设置最前面，下次优先用它（相当于 onvyra 的
                        // video_find_sources + 记忆可用源）
                        runCatching {
                            settingsStore.update { s ->
                                val exists = s.videoSources.firstOrNull() == base
                                if (exists) s
                                else s.copy(videoSources = (listOf(base) + s.videoSources).distinct().take(8))
                            }
                        }
                        return@withContext parts
                    }
                }.onFailure {
                    Log.w(TAG, "source failed " + base + ": " + it.message)
                    lastError = it.message
                }
            }

            listOf(
                UIMessagePart.Text(
                    "没搜到「" + keyword + "」" +
                        (lastError?.let { "（最后一个源报错：" + it + "）" } ?: "") +
                        "。可能是源里没有这部片，或者关键词换一下。"
                )
            )
        }

    /**
     * 很多源（ffzy 就是）的 vod_play_url 给的是**分享页**：
     *   https://vip.ffzy-plays.com/share/<hash>
     * 那是 HTML，播放器拿到只会报 ERROR_CODE_PARSING_MANIFEST_MALFORMED。
     * 这里抓一次页面，把里面真正的 m3u8 / mp4 抠出来；抠不到就返回 null，
     * 上层会退化成一条可点的链接，而不是一个永远转圈的播放器。
     */
    private fun resolvePlayUrl(url: String): String? {
        val lower = url.lowercase()
        if (lower.contains(".m3u8") || lower.contains(".mp4") ||
            lower.contains(".webm") || lower.contains(".mkv")
        ) return url
        if (!lower.startsWith("http")) return null

        val html = runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", ua)
                .header("Referer", url.substringBefore("/share").trimEnd('/') + "/")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                resp.body?.string().orEmpty()
            }
        }.getOrDefault("")
        if (html.isBlank()) return null

        // 常见内嵌形式：直接 m3u8/mp4 地址、JSON 里的 url、"var url = ..."
        val patterns = listOf(
            Regex("""https?://[^\s"'<>\]+?\.m3u8[^\s"'<>\]*"""),
            Regex("""https?://[^\s"'<>\]+?\.mp4[^\s"'<>\]*"""),
            Regex(""""url"\s*:\s*"([^"]+?\.(?:m3u8|mp4)[^"]*)""""),
            Regex("""'url'\s*:\s*'([^']+?\.(?:m3u8|mp4)[^']*)'"""),
            Regex("""var\s+url\s*=\s*['"]([^'"]+)['"]"""),
        )
        for (re in patterns) {
            val m = re.find(html) ?: continue
            val v = (m.groupValues.getOrNull(1) ?: m.value).trim()
            if (v.startsWith("http") && (v.contains(".m3u8") || v.contains(".mp4"))) {
                Log.d(TAG, "resolved play url: " + v.take(80))
                return v
            }
        }
        Log.w(TAG, "share page has no direct media url: " + url)
        return null
    }


    /** 读 master m3u8 里的 RESOLUTION，返回最高高度；不是 master 或读不到返回 0 */
    private fun probeMaxHeight(url: String): Int {
        val body = runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", ua)
                .header("Referer", url.substringBefore("/", url.substringAfter("//")))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return 0
                resp.body?.string().orEmpty()
            }
        }.getOrDefault("")
        if (body.isBlank()) return 0
        return Regex("""RESOLUTION=(\d+)x(\d+)""")
            .findAll(body)
            .mapNotNull { it.groupValues.getOrNull(2)?.toIntOrNull() }
            .maxOrNull() ?: 0
    }

    /** 一条搜索结果 */
    private data class VideoItem(
        val title: String,
        val playUrl: String,
        val remarks: String = "",
        val year: String = "",
        /** 全部集数：集名 -> 播放地址。选集功能靠它 */
        val episodes: List<Pair<String, String>> = emptyList(),
    )

    /** 查一个源，解析出可播放的条目 */
    private fun querySource(base: String, keyword: String): List<VideoItem> {
        val url = base.trimEnd('/') + "/api.php/provide/vod/?ac=detail&wd=" +
            URLEncoder.encode(keyword, "UTF-8")
        val req = Request.Builder().url(url).header("User-Agent", ua).build()

        val body = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP " + resp.code)
            resp.body?.string() ?: error("empty body")
        }

        val root = Json.parseToJsonElement(body).jsonObject
        val list = root["list"]?.jsonArray ?: return emptyList()

        val out = mutableListOf<VideoItem>()
        for (el in list) {
            val o = el.jsonObject
            val title = o["vod_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val playRaw = o["vod_play_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (title.isBlank() || playRaw.isBlank()) continue

            // 多线路：vod_play_url 用 $$$ 分隔多条线路，每条线路的画质可能不同。
            // 只对「直链线路」做一次 master m3u8 探测（读 RESOLUTION），挑分辨率最高的那条；
            // 分享页线路没法在工具里探测，作为备选排在后面。
            val lineUrls = playRaw.split("$$$").filter { it.isNotBlank() }
            val lineEps: List<List<Pair<String, String>>> = lineUrls.map { line ->
                line.split("#").mapNotNull { seg ->
                    val n = seg.substringBefore("$", "").trim()
                    val u = seg.substringAfter("$", seg).trim()
                    if (!u.startsWith("http")) null else (n.ifBlank { "正片" }) to u
                }
            }.filter { it.isNotEmpty() }

            if (lineEps.isEmpty()) continue

            // 逐线路取最高分辨率（只有直链才探得到）
            var bestIdx = 0
            var bestHeight = 0
            lineEps.forEachIndexed { idx, eps ->
                val u = eps.firstOrNull()?.second ?: return@forEachIndexed
                if (!u.startsWith("http")) return@forEachIndexed
                if (!(u.contains(".m3u8") || u.contains(".mp4"))) return@forEachIndexed
                val h = runCatching { probeMaxHeight(u) }.getOrDefault(0)
                if (h > bestHeight) {
                    bestHeight = h
                    bestIdx = idx
                }
            }
            val episodes = lineEps[bestIdx]
            val firstUrl = episodes.first().second

            out.add(
                VideoItem(
                    title = title,
                    playUrl = firstUrl,
                    episodes = episodes,
                    year = o["vod_year"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ),
            )
        }
        return out
    }

    /** 读设置里的源；用户没配时用内置的几个公共源兜底 */
    private suspend fun loadSources(): List<String> {
        val s = settingsStore.settingsFlow.first()
        val user = s.videoSources.filter { it.isNotBlank() }
        return (user + BUILTIN_SOURCES).distinct()
    }

    companion object {
        /**
         * 内置公共苹果CMS源。聚合源域名经常更换，挂了就跳过（工具会依次尝试，
         * 全部失败才报错），也可以在这里补新的。
         */
        private val BUILTIN_SOURCES = listOf(
            // 实测可用（2026-11，走 DoH 解析）
            "https://api.ffzyapi.com",
            // 以下为常见公共采集接口，并发探测，能通就用、不通自动跳过
            "https://cj.ffzyapi.com",
            "https://api.1080zyku.com",
            "https://cj.rycjapi.com",
            "https://api.maotaizy.cc",
            "https://api.tudouzy.com",
            "https://api.qiqizy.net",
            "https://cj.lziapi.com",
            "https://bfzyapi.com",
            "https://cj.ukuapi.com",
            "https://caiji.dyttzyapi.com",
            "https://api.hongniuzy2.com",
            "https://api.yzzy-api.com",
            "https://cj.heiyuzy.com",
        )
    }
}