package me.rerere.rikkahub.phoneuse.mirror

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import me.rerere.rikkahub.phoneuse.PhoneController
import kotlin.math.abs
import kotlin.math.hypot

private const val TAG = "MirrorOverlay"

/** 小窗默认宽度（dp） */
private const val OVERLAY_WIDTH_DP = 190

/** 判定为滑动的位移阈值（dp） */
private const val SWIPE_SLOP_DP = 12f

/**
 * 分屏镜像小窗。
 *
 * 一个可拖动的悬浮窗，里面渲染 [ScreenMirror] 的最新帧。
 * 用户能直接在小窗里点按/滑动，事件换算成屏幕真实坐标后
 * 通过 [PhoneController.gesture] 注入 —— 所以「在小窗里操作 App」是真的操作。
 *
 * 为什么用原生 View 而不是 Compose：悬浮窗不在任何 Activity 的 View 树里，
 * Compose 需要 ViewTreeLifecycleOwner/SavedStateRegistryOwner/ViewModelStoreOwner
 * 三者齐备才能起 Recomposer，缺一个就直接抛异常；实战中给悬浮窗手工补齐这三者
 * 既啰嗦又容易因 attach 时序失败。这里用 ImageView + TextView 足够，稳定得多。
 */
class MirrorOverlay(
    private val context: Context,
    private val mirror: ScreenMirror,
) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private var imageView: ImageView? = null
    private var statusText: TextView? = null

    /** 注入手势用；由外部设置（无障碍服务实例） */
    var controller: PhoneController? = null

    /** 关闭回调 */
    var onClose: (() -> Unit)? = null

    private val scope = MainScope()

    fun show() {
        if (root != null) return
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val widthPx = (OVERLAY_WIDTH_DP * density).toInt()

        // 按屏幕真实比例算高度，最大不超过屏幕一半
        val aspect = if (mirror.screenWidth > 0) {
            mirror.screenHeight.toFloat() / mirror.screenWidth
        } else 1.78f
        val heightPx = (widthPx * aspect).toInt().coerceAtMost((metrics.heightPixels * 0.55f).toInt())

        val lp = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (metrics.widthPixels - widthPx - (16 * density).toInt()).coerceAtLeast(0)
            y = (80 * density).toInt()
        }

        val container = FrameLayout(context).apply {
            minimumWidth = widthPx
            minimumHeight = heightPx
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.parseColor("#F21C1B1F"))
                setStroke((1 * density).toInt(), Color.parseColor("#40FFFFFF"))
            }
            clipToOutline = true
        }

        // 标题栏：拖动手柄 + 关闭按钮
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * density).toInt(), (2 * density).toInt(), (4 * density).toInt(), (2 * density).toInt())
        }
        val title = TextView(context).apply {
            text = "镜像"
            setTextColor(Color.parseColor("#B0FFFFFF"))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val close = TextView(context).apply {
            text = "×"
            setTextColor(Color.parseColor("#FF8888"))
            textSize = 18f
            setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
            setOnClickListener {
                hide()
                onClose?.invoke()
            }
        }
        header.addView(title)
        header.addView(close)

        // 画面
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
        }
        imageView = image

        // 状态文字（等待画面时显示）
        val status = TextView(context).apply {
            text = "等待画面…"
            setTextColor(Color.parseColor("#80FFFFFF"))
            textSize = 11f
            gravity = Gravity.CENTER
        }
        statusText = status

        val body = FrameLayout(context).apply {
            addView(image, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
            addView(status, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
        }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ))
            addView(body, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ))
        }
        container.addView(column, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ))

        // 触摸：点击注入点按，拖动注入滑动
        attachTouchHandler(body)

        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                Log.d(TAG, "attached: " + v.width + "x" + v.height)
                // attach 瞬间还没布局，尺寸是 0；等一帧再读真实尺寸并确认可见性
                v.post {
                    val msg = "layout done: " + v.width + "x" + v.height +
                        " shown=" + v.isShown + " vis=" + v.visibility
                    Log.d(TAG, msg)
                }
                status.visibility = if (imageView?.drawable == null) View.VISIBLE else View.GONE
            }

            override fun onViewDetachedFromWindow(v: View) {
                Log.d(TAG, "detached")
            }
        })

        runCatching {
            windowManager.addView(container, lp)
            root = container
            Log.d(TAG, "overlay added: " + widthPx + "x" + heightPx)
        }.onFailure { Log.e(TAG, "addView failed", it) }

        // 订阅镜像帧，转到主线程刷新 ImageView
        scope.launch {
            mirror.frame.collect { bmp ->
                if (bmp == null) return@collect
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    imageView?.setImageBitmap(bmp)
                    statusText?.visibility = View.GONE
                }
            }
        }
    }

    /** 触摸处理：位移小算点击，位移大算滑动 */
    private fun attachTouchHandler(target: View) {
        val density = context.resources.displayMetrics.density
        val slop = SWIPE_SLOP_DP * density
        var downX = 0f
        var downY = 0f
        var downAt = 0L

        target.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    downAt = System.currentTimeMillis()
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    val dist = hypot(dx, dy)
                    val w = v.width
                    val h = v.height
                    if (w <= 0 || h <= 0) return@setOnTouchListener true

                    if (dist < slop) {
                        // 点击
                        val (sx, sy) = mirror.viewToScreen(w, h, downX, downY)
                        controller?.let { c ->
                            scope.launch { c.gesture(sx, sy, sx, sy, 60L) }
                        }
                        Log.d(TAG, "tap -> screen(" + sx.toInt() + "," + sy.toInt() + ")")
                    } else {
                        // 滑动
                        val (sx1, sy1) = mirror.viewToScreen(w, h, downX, downY)
                        val (sx2, sy2) = mirror.viewToScreen(w, h, ev.x, ev.y)
                        val dur = (System.currentTimeMillis() - downAt).coerceIn(100L, 800L)
                        controller?.let { c ->
                            scope.launch { c.gesture(sx1, sy1, sx2, sy2, dur) }
                        }
                        Log.d(TAG, "swipe -> (" + sx1.toInt() + "," + sy1.toInt() + ") to (" + sx2.toInt() + "," + sy2.toInt() + ")")
                    }
                    true
                }

                else -> false
            }
        }
    }

    fun hide() {
        val r = root ?: return
        runCatching { windowManager.removeView(r) }
        root = null
        imageView = null
        statusText = null
        Log.d(TAG, "overlay removed")
    }

    val isShowing: Boolean get() = root != null
}