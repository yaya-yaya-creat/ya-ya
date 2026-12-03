package me.rerere.rikkahub.phoneuse.mirror

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import me.rerere.rikkahub.phoneuse.PhoneController
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import org.koin.core.context.GlobalContext
import kotlin.math.hypot
import kotlin.math.min

private const val TAG = "MirrorActivity"

/**
 * 分屏镜像（无障碍版）。
 *
 * 原来是 SurfaceView 直连 VirtualDisplay：零拷贝、60fps，但要 MediaProjection
 * 授权，Android 14 上还会被「共享一个应用」坑成白屏。
 *
 * 现在改成 ImageView 显示 [ScreenMirror] 的帧。画面来自无障碍 takeScreenshot，
 * 5-6fps——看得清 AI 在点哪，代价是要占一点内存做 Bitmap 解码。
 *
 * 触摸仍然换算成真实屏幕坐标后交给 [PhoneController.gesture]。
 */
class MirrorActivity : ComponentActivity() {

    companion object {
        /**
         * 无障碍服务连上后登记自己，小窗里的点按要借它注入手势。
         * 由 PhoneUseAccessibilityService.onServiceConnected 和 MirrorService 读写。
         */
        @Volatile
        var controller: PhoneController? = null

        fun start(context: Context) {
            context.startActivity(
                Intent(context, MirrorActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private var imageView: ImageView? = null
    private var statusText: TextView? = null
    private var mirror: ScreenMirror? = null
    private var controller: PhoneController? = null
    private var pipRequested = false

    private var screenW = 0
    private var screenH = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val metrics = resources.displayMetrics
        screenW = metrics.widthPixels
        screenH = metrics.heightPixels
        mirror = ScreenMirror(applicationContext, phoneUseManager())
        buildUi()
        beginCapture()
    }

    private fun buildUi() {
        val container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
        }
        imageView = iv

        val status = TextView(this).apply {
            text = "正在等待无障碍服务…"
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
        }
        statusText = status

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 6, 16, 6)
            setBackgroundColor(Color.parseColor("#CC000000"))
        }
        val label = TextView(this).apply {
            text = "镜像中 · 点按可操作"
            setTextColor(Color.WHITE)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val stop = TextView(this).apply {
            text = "停止"
            setTextColor(Color.parseColor("#FF8888"))
            textSize = 12f
            setPadding(20, 6, 20, 6)
            setOnClickListener { stopAll() }
        }
        bar.addView(label)
        bar.addView(stop)

        container.addView(iv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        container.addView(status, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        container.addView(bar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP,
        ))

        attachTouch(iv)
        setContentView(container)
    }

    /** 触摸：换算成真实屏幕坐标后注入手势 */
    private fun attachTouch(v: View) {
        val slop = 12f * resources.displayMetrics.density
        var downX = 0f
        var downY = 0f
        var downAt = 0L

        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    downAt = System.currentTimeMillis()
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val ctl = this@MirrorActivity.controller
                        ?: phoneUseManager().controller.value
                    if (ctl == null) {
                        Log.w(TAG, "no controller")
                        return@setOnTouchListener true
                    }
                    val w = view.width
                    val h = view.height
                    if (w <= 0 || h <= 0) return@setOnTouchListener true

                    // 画面按 FIT_CENTER 缩放居中，先把触摸点映射回画面区域
                    val scale = min(w.toFloat() / screenW, h.toFloat() / screenH)
                    val drawW = screenW * scale
                    val drawH = screenH * scale
                    val offX = (w - drawW) / 2f
                    val offY = (h - drawH) / 2f

                    fun map(px: Float, py: Float): Pair<Float, Float> {
                        val sx = ((px - offX) / scale).coerceIn(0f, screenW.toFloat())
                        val sy = ((py - offY) / scale).coerceIn(0f, screenH.toFloat())
                        return sx to sy
                    }

                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    val scope = lifecycleScope

                    if (hypot(dx, dy) < slop) {
                        val (sx, sy) = map(downX, downY)
                        scope.launch { ctl.gesture(sx, sy, sx, sy, 60L) }
                        Log.d(TAG, "tap -> (" + sx.toInt() + "," + sy.toInt() + ")")
                    } else {
                        val (sx1, sy1) = map(downX, downY)
                        val (sx2, sy2) = map(ev.x, ev.y)
                        val dur = (System.currentTimeMillis() - downAt).coerceIn(100L, 800L)
                        scope.launch { ctl.gesture(sx1, sy1, sx2, sy2, dur) }
                        Log.d(TAG, "swipe (" + sx1.toInt() + "," + sy1.toInt() + ")")
                    }
                    true
                }

                else -> false
            }
        }
    }

    /**
     * 无障碍没开就直接告诉用户，别让 PiP 开着一个黑窗。
     */
    private fun phoneUseManager(): PhoneUseManager = GlobalContext.get().get()

    private fun beginCapture() {
        val ctl = phoneUseManager().controller.value
        if (ctl == null) {
            Toast.makeText(this, "请先在系统设置里开启 Phone Use 无障碍服务", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        controller = ctl
        val m = mirror ?: return
        m.start()

        // 订阅帧
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                m.frame.collect { bmp ->
                    imageView?.setImageBitmap(bmp)
                    if (bmp != null) statusText?.visibility = View.GONE
                }
            }
        }

        if (!pipRequested) {
            pipRequested = true
            window.decorView.postDelayed({ enterPip() }, 900L)
        }
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val aspect = Rational(screenW, screenH)
        runCatching {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(aspect).build(),
            )
            Log.d(TAG, "entered PiP")
        }.onFailure { Log.e(TAG, "enterPip failed", it) }
    }

    override fun onPictureInPictureModeChanged(
        isInPip: Boolean,
        newConfig: android.content.res.Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        Log.d(TAG, "PiP=" + isInPip)
    }

    private fun stopAll() {
        mirror?.stop()
        finish()
    }

    override fun onDestroy() {
        mirror?.stop()
        mirror = null
        super.onDestroy()
    }
}
