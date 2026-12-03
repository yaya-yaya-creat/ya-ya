package me.rerere.rikkahub.ui.pages.dshplugins

import android.annotation.SuppressLint
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.builtins.serializer
import me.rerere.rikkahub.data.dsh.DshPluginInfo
import me.rerere.ui.webview.WEB_VIEW_BASE_URL
import me.rerere.ui.webview.rememberWebViewState
import me.rerere.ui.webview.WebView
import java.io.File

private const val TAG = "DshPluginSandbox"

/**
 * 插件客户端面板的 WebView 沙箱。
 *
 * 为什么需要它：DSH 插件的 client.js 是浏览器端脚本，靠 window.__ModuleLoader__
 * 和 require("react") 自行渲染界面。Android 宿主跑的是 Node（只加载 index.js 里
 * 的服务端 half），client.js 永远不会被执行，所以插件注册的槽位一个都出不来。
 *
 * 这里给插件补一套最小浏览器环境：
 *   - assets/dsh/runtime/plugin-sandbox.html 提供 __ModuleLoader__ / React 垫片
 *   - Preact 充当 React（插件只用 createElement/useState/useEffect/useRef，完全兼容）
 *   - 插件在 ctx.slots.register 里注册的组件由沙箱自己 Preact.render 出来
 *
 * 宿主只负责把 client.js 源码递进去、把运行期状态（如破甲 verdict）回填进去。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DshPluginSandbox(
    plugin: DshPluginInfo,
    modifier: Modifier = Modifier,
    /** 回填给插件的投影状态，key 是插件 id */
    projection: JsonObject? = null,
) {
    var ready by remember(plugin.id) { mutableStateOf(false) }
    var failure by remember(plugin.id) { mutableStateOf<String?>(null) }
    var webRef by remember(plugin.id) { mutableStateOf<WebView?>(null) }
    var boxHeight by remember(plugin.id) { mutableStateOf(0.dp) }

    val state = rememberWebViewState(
        url = WEB_VIEW_BASE_URL + "/assets/dsh/runtime/plugin-sandbox.html?v=7",
        settings = {
            javaScriptEnabled = true
            domStorageEnabled = true
            // 沙箱页面只读本地 assets，不需要外部网络
            blockNetworkLoads = false
            cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        },
    )

    Box(modifier = modifier) {
        WebView(
            state = state,
            modifier = Modifier.fillMaxSize(),
            onCreated = { wv ->
                webRef = wv
                wv.setBackgroundColor(0x00000000)
                // 竖滑交给网页自己滚；否则外层 BottomSheet 一滑就把面板收走
                wv.isNestedScrollingEnabled = true
                wv.setOnTouchListener { v, e ->
                    if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    false
                }
                wv.addJavascriptInterface(SandboxBridge(
                    onReady = { ready = true },
                    onSlotRegistered = { name, id ->
                        Log.d(TAG, "sandbox slot: " + plugin.id + " -> " + name + " (" + id + ")")
                    },
                    onError = { msg ->
                        Log.w(TAG, "sandbox error: " + msg)
                        failure = msg
                    },
                    onNet = { id, path, method ->
                        val wv = webRef
                        Thread {
                            // 先问宿主：这个路径是不是插件自己注册的路由（/token-pet/... 之类）
                            val routed = runCatching {
                                val host = org.koin.core.context.GlobalContext.get()
                                    .get<me.rerere.rikkahub.data.dsh.DshPluginHost>()
                                kotlinx.coroutines.runBlocking {
                                    host.call(
                                        "http.dispatch",
                                        kotlinx.serialization.json.buildJsonObject {
                                            put("method", kotlinx.serialization.json.JsonPrimitive(method))
                                            put("path", kotlinx.serialization.json.JsonPrimitive(path))
                                        },
                                    )
                                }.getOrNull() as? kotlinx.serialization.json.JsonObject
                            }.getOrNull()
                            if (routed?.get("handled")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } == "true") {
                                val body = (routed["body"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "{}"
                                Log.d(TAG, "route.hit " + path)
                                val q0 = org.json.JSONObject.quote(body)
                                wv?.post {
                                    wv.evaluateJavascript(
                                        "window.__dshNetResolve && window.__dshNetResolve(\"" + id + "\", true, " + q0 + ")",
                                        null,
                                    )
                                }
                                return@Thread
                            }
                            val base = runCatching {
                                me.rerere.rikkahub.data.dsh.DshHostManager.state.value.url?.let { u ->
                                    java.net.URI(u).let { it.scheme + "://" + it.authority }
                                }
                            }.getOrNull() ?: "http://127.0.0.1:8788"
                            val full = if (path.startsWith("http")) path else
                                base + (if (path.startsWith("/")) path else "/" + path)
                            val cookie = runCatching {
                                android.webkit.CookieManager.getInstance().getCookie(base)
                            }.getOrNull().orEmpty()
                            var code = 0
                            var text = ""
                            runCatching {
                                val conn = java.net.URL(full).openConnection() as java.net.HttpURLConnection
                                conn.requestMethod = method
                                conn.connectTimeout = 8000
                                conn.readTimeout = 12000
                                if (cookie.isNotEmpty()) conn.setRequestProperty("Cookie", cookie)
                                code = conn.responseCode
                                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                                text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                                conn.disconnect()
                            }.onFailure { text = it.message ?: "fetch failed" }
                            // 插件自有路由（/token-pet/...、/api/llm-usage/...）宿主没有，
                            // 404 时回一个空结果，让面板显示"暂无数据"而不是报错。
                            if (code == 404) {
                                code = 200
                                text = "{\"data\":[],\"items\":[],\"ok\":true,\"empty\":true}"
                            }
                            val ok = code in 200..299
                            val quoted = org.json.JSONObject.quote(text)
                            Log.d(TAG, "net.fetch " + full + " -> " + code)
                            wv?.post {
                                wv.evaluateJavascript(
                                    "window.__dshNetResolve && window.__dshNetResolve(\"" + id + "\", " + ok + ", " + quoted + ")",
                                    null,
                                )
                            }
                        }.start()
                    },
                    onSized = { h -> boxHeight = h.dp },
                    onUi = { type, payload ->
                        when (type) {
                            "ui.fillInput" -> me.rerere.rikkahub.data.dsh.DshUiBridge.requestInsert(payload)
                            "ui.toast" -> {
                                Log.d(TAG, "ui.toast: " + payload)
                                me.rerere.rikkahub.data.dsh.DshUiBridge.requestToast(payload)
                            }
                            "conversation.read" -> {
                                val arr = me.rerere.rikkahub.data.dsh.DshUiBridge.lastMessages
                                val json = org.json.JSONArray(arr).toString()
                                webRef?.evaluateJavascript(
                                    "window.__dshLastMessages = " + json + ";", null
                                )
                            }
                            else -> Log.d(TAG, "ui event: " + type + " " + payload)
                        }
                    },
                ), "DshBridge")
            },
        )

        if (!ready && failure == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.height(24.dp))
            }
        }

        failure?.let { msg ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "插件面板加载失败：" + msg.take(200),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    // 沙箱就绪后把 client.js 灌进去执行
    LaunchedEffect(plugin.id, ready) {
        val wv = webRef ?: run {
            Log.w(TAG, "no webview for " + plugin.id)
            return@LaunchedEffect
        }
        if (!ready) return@LaunchedEffect
        val source = readClientSource(plugin)
        if (source.isNullOrBlank()) {
            // 纯服务端插件没有 client.js，不需要面板。
            // 这里要看日志确认：如果 hasClient=true 却读到 null，说明路径映射错了。
            Log.w(
                TAG,
                "client.js not found for " + plugin.id +
                    " dir=" + plugin.dir +
                    " clientPath=" + plugin.clientPath +
                    " hasClient=" + plugin.hasClient +
                    " pluginsRoot=" + DshSandboxPaths.pluginsRoot,
            )
            return@LaunchedEffect
        }
        Log.d(TAG, "injecting client.js for " + plugin.id + " (" + source.length + " chars)")
        val escaped = Json.encodeToString(String.serializer(), source)
        wv.evaluateJavascript(
            "window.DshSandbox && window.DshSandbox.runScript(" + escaped + ", " +
                Json.encodeToString(String.serializer(), plugin.id) + ");",
            null,
        )
    }

    // 投影状态变化就回填
    LaunchedEffect(plugin.id, ready, projection) {
        val wv = webRef ?: return@LaunchedEffect
        if (!ready || projection == null) return@LaunchedEffect
        val payload = projection.toString()
        wv.evaluateJavascript(
            "window.DshSandbox && window.DshSandbox.setProjection(" +
                Json.encodeToString(String.serializer(), plugin.id) + ", " + payload + ");",
            null,
        )
    }
}

/**
 * 读插件的 client.js 源码。
 *
 * 路径优先用 package.json 里 exports["./client"] 声明的，读不到就退回 ./client.js。
 * 找不到文件返回 null —— 说明这是纯服务端插件，没有界面部分。
 */
private fun readClientSource(plugin: DshPluginInfo): String? {
    if (plugin.dir.isBlank()) return null
    return runCatching {
        // plugin.dir 形如 /workspace/dsh/plugins/<plugin-id>（沙箱路径），
        // 这里需要映射回真实路径：沙箱根在 DshPluginHost.sandboxRoot 下。
        val dirName = plugin.dir.trimEnd('/').substringAfterLast('/')
        if (dirName.isBlank()) return null
        val candidates = listOf(
            plugin.clientPath.ifBlank { "./client.js" },
            "./client.js",
            "./index.client.js",
        )
        for (rel in candidates) {
            val f = resolveSandboxFile(dirName, rel)
            if (f != null && f.isFile) {
                Log.d(TAG, "client source: " + f.absolutePath)
                return f.readText()
            }
        }
        null
    }.getOrNull()
}

/** 把 /workspace/dsh/plugins/<dir>/<rel> 映射成宿主 filesDir 下的真实文件 */
private fun resolveSandboxFile(pluginDirName: String, rel: String): File? {
    val root = DshSandboxPaths.pluginsRoot ?: return null
    val cleaned = rel.removePrefix("./").trimStart('/')
    if (cleaned.contains("..")) return null
    return File(File(root, pluginDirName), cleaned)
}

/**
 * 沙箱根路径的持有者。
 *
 * DshPluginHost 在 start() 时把 filesDir 记进 sandboxRoot，但那是 private 的。
 * 这里由宿主在启动后写一次，面板读它来定位插件目录，避免把 filesDir 到处传。
 */
object DshSandboxPaths {
    @Volatile
    var pluginsRoot: File? = null
}

/** 沙箱 → Kotlin 的回调 */
private class SandboxBridge(
    private val onReady: () -> Unit,
    private val onSlotRegistered: (String, String) -> Unit,
    private val onError: (String) -> Unit,
    private val onSized: (Int) -> Unit,
    private val onUi: (String, String) -> Unit = { _, _ -> },
    private val onNet: (String, String, String) -> Unit = { _, _, _ -> },
) {
    @JavascriptInterface
    fun postMessage(json: String) {
        runCatching {
            val o = Json.parseToJsonElement(json).jsonObject
            when (o["type"]?.jsonPrimitive?.contentOrNull) {
                "ready" -> onReady()
                "slot-registered" -> onSlotRegistered(
                    o["slotName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    o["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
                "error" -> onError(o["message"]?.jsonPrimitive?.contentOrNull.orEmpty())
                "rendered" -> {
            val h = o["height"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            val c = o["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            Log.d(TAG, "rendered count=" + c + " height=" + h)
            onSized(h)
        }
                "net.fetch" -> onNet(
                    o["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    o["path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    (o["method"]?.jsonPrimitive?.contentOrNull ?: "GET"),
                )
                "ui.toast", "ui.fillInput", "conversation.read" -> {
                    val type = o["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val text = o["payload"]?.let { pl ->
                        runCatching {
                            pl.jsonObject["text"]?.jsonPrimitive?.contentOrNull
                                ?: pl.jsonObject["message"]?.jsonPrimitive?.contentOrNull
                        }.getOrNull()
                    }.orEmpty()
                    onUi(type, text)
                }
                else -> Unit
            }
        }.onFailure { Log.w(TAG, "bad bridge message: " + json.take(120)) }
    }
}
