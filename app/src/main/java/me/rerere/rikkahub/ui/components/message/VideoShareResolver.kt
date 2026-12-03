package me.rerere.rikkahub.ui.components.message

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 分享页解析器（对应 onvyra 的 video_resolve）。
 *
 * 关键点：WebView 必须**挂到一个真实窗口**上才会完整执行 JS 与网络请求，
 * 之前只 new 出来不 attach，onPageFinished 有时不回调，表现为「解析失败」。
 * 这里挂到 Activity 的 content 上（1×1、透明、不可见），解析完立即移除并销毁。
 */
internal object VideoShareResolver {

    private const val TAG = "FJVID"

    fun looksLikeMedia(url: String): Boolean {
        val l = url.lowercase()
        return l.startsWith("http") &&
            (l.contains(".m3u8") || l.contains(".mp4") || l.contains(".webm") || l.contains(".mkv"))
    }

    private const val JS = """
(function () {
  var out = [];
  function push(u) { if (u && /^https?:/i.test(u) && /\.(m3u8|mp4)(\?|#|$)/i.test(u)) out.push(u); }
  try {
    document.querySelectorAll('video,source').forEach(function (e) { push(e.src); push(e.getAttribute('src')); });
    document.querySelectorAll('[data-src],[data-url]').forEach(function (e) {
      push(e.getAttribute('data-src')); push(e.getAttribute('data-url'));
    });
    performance.getEntriesByType('resource').forEach(function (r) { push(r.name); });
    ['url','videoUrl','playUrl','m3u8','source','src','video'].forEach(function (k) {
      try { var v = window[k]; if (typeof v === 'string') push(v); } catch (e) {}
    });
    var html = document.documentElement ? document.documentElement.innerHTML : '';
    var m = html.match(/https?:[^"'\s<>]+?\.(m3u8|mp4)[^"'\s<>]*/ig);
    if (m) m.forEach(push);
  } catch (e) {}
  return out.slice(0, 5).join('\n');
})()
"""

    private fun firstMedia(raw: String?): String? = raw
        ?.replace("\\n", "\n")
        ?.trim('"')
        ?.split("\n")
        ?.map { it.trim() }
        ?.firstOrNull { looksLikeMedia(it) }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun resolve(context: Context, pageUrl: String, timeoutMs: Long = 22_000): String? {
        if (looksLikeMedia(pageUrl)) return pageUrl

        android.util.Log.d(TAG, "resolve start: " + pageUrl.take(120))

        // 静态抓一次作为兜底（有些源页面里直接嵌了地址）
        val staticHit = withContext(Dispatchers.IO) {
            runCatching {
                val req = okhttp3.Request.Builder().url(pageUrl)
                    .header("User-Agent", VIDEO_UA)
                    .header("Referer", pageUrl.substringBefore("/share").trimEnd('/') + "/")
                    .build()
                me.rerere.rikkahub.data.net.VideoNet.client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    Regex("""https?://[^\s"'<>\\]+?\.(?:m3u8|mp4)[^\s"'<>\\]*""")
                        .find(body)?.value
                }
            }.getOrNull()
        }
        if (!staticHit.isNullOrBlank()) {
            android.util.Log.d(TAG, "static hit: " + staticHit.take(100))
            return staticHit
        }
        android.util.Log.d(TAG, "static miss, fallback to WebView")

        return withTimeoutOrNull(timeoutMs) {
            val activity = context.findActivity()
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<String?> { cont ->
                    val container = FrameLayout(context)
                    container.alpha = 0f
                    val web = WebView(context)
                    web.setBackgroundColor(Color.TRANSPARENT)
                    var done = false

                    fun cleanup() {
                        runCatching { container.removeView(web) }
                        runCatching { (container.parent as? ViewGroup)?.removeView(container) }
                        runCatching { web.stopLoading(); web.destroy() }
                    }

                    fun finish(result: String?) {
                        if (done) return
                        done = true
                        android.util.Log.d(TAG, "webview result=" + (result?.take(100) ?: "null"))
                        cleanup()
                        if (cont.isActive) cont.resume(result)
                    }

                    web.settings.javaScriptEnabled = true
                    web.settings.domStorageEnabled = true
                    web.settings.userAgentString = VIDEO_UA
                    web.settings.mediaPlaybackRequiresUserGesture = false
                    web.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            // 连续注入几次：地址通常是页面 JS 跑完才出现
                            for (i in 0..3) {
                                view?.postDelayed({
                                    if (done) return@postDelayed
                                    view.evaluateJavascript(JS) { raw ->
                                        val hit = firstMedia(raw)
                                        if (hit != null) finish(hit)
                                    }
                                }, (1200L * i) + 800L)
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: android.webkit.WebResourceRequest?,
                            error: android.webkit.WebResourceError?,
                        ) {
                            if (request?.isForMainFrame == true) {
                                android.util.Log.d(TAG, "webview error: " + error?.description)
                            }
                        }
                    }

                    // 挂到窗口上，否则 JS 不跑
                    runCatching {
                        if (activity != null) {
                            activity.addContentView(
                                container,
                                ViewGroup.LayoutParams(1, 1),
                            )
                        }
                    }
                    container.addView(web, FrameLayout.LayoutParams(1, 1))

                    cont.invokeOnCancellation { runCatching { cleanup() } }
                    runCatching { web.loadUrl(pageUrl) }.onFailure { finish(null) }
                }
            }
        }
    }
}
