package me.rerere.rikkahub.phoneuse.mirror

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.rerere.rikkahub.phoneuse.PhoneController
import me.rerere.rikkahub.phoneuse.PhoneUseManager

private const val TAG = "ScreenMirror"

/** 镜像状态 */
enum class MirrorState { IDLE, REQUESTING, RUNNING, STOPPED, ERROR }

/**
 * 屏幕镜像核心（无障碍版）。
 *
 * 不再使用 MediaProjection。那条路每次启动都要弹系统授权，Android 14 上
 * 还会让用户选「整屏 / 共享一个应用」，默认是后者——选错了画面就是全白，
 * 而调用方拿不到任何错误信号。
 *
 * 改用无障碍服务的 takeScreenshot()：只要用户在系统设置里开过一次无障碍，
 * 之后就没有任何弹窗，重启应用也还在。
 *
 * 代价是帧率。每次 takeScreenshot 约 100-200ms，轮询间隔 180ms，
 * 实测 5-6fps。小窗只是让人看清 AI 在点哪里，这个刷新率够用；真要看
 * 60fps 的视频流，那得回到 MediaProjection，但那样就换不回「无弹窗」了。
 */
class ScreenMirror(
    private val context: Context,
    private val manager: PhoneUseManager,
) {

    companion object {
        /** 小窗渲染用的最大边，太大耗内存，太小看不清按钮 */
        const val RENDER_MAX_SIDE = 900

        /** 轮询间隔：太短占满 CPU，太长看不清操作 */
        const val FRAME_INTERVAL_MS = 180L

        /** 无障碍还没就绪时的等待间隔 */
        private const val RETRY_MS = 500L
    }

    private val _state = MutableStateFlow(MirrorState.IDLE)
    val state: StateFlow<MirrorState> = _state.asStateFlow()

    /** 最新一帧（长边不超过 RENDER_MAX_SIDE），UI 直接拿来画 */
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame.asStateFlow()

    /** 屏幕真实尺寸，AI 坐标换算要用 */
    @Volatile var screenWidth: Int = 0
        private set
    @Volatile var screenHeight: Int = 0
        private set

    /** 已处理帧数，用于诊断 */
    @Volatile var frameCount: Int = 0
        private set

    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * 旧接口保留但不再需要授权。
     * 返回 null 表示调用方不用发起任何 startActivityForResult。
     */
    @Deprecated("无障碍版无需 MediaProjection 授权，直接用 start()")
    fun createRequestIntent(): Intent? = null

    /** 旧接口：忽略授权结果，转调 [start] */
    @Deprecated("无障碍版无需 MediaProjection 授权，直接用 start()")
    fun start(@Suppress("UNUSED_PARAMETER") resultCode: Int, @Suppress("UNUSED_PARAMETER") data: Intent) = start()

    /**
     * 开始轮询截屏。
     *
     * 无障碍服务没连上时不报错，只是空转等待——用户可能正走去系统设置的路上。
     */
    fun start() {
        if (_state.value == MirrorState.RUNNING) {
            Log.d(TAG, "already running")
            return
        }
        val metrics = context.resources.displayMetrics
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        _state.value = MirrorState.RUNNING
        frameCount = 0

        job?.cancel()
        job = scope.launch {
            Log.d(TAG, "polling started " + screenWidth + "x" + screenHeight)
            while (isActive) {
                val controller: PhoneController? = manager.controller.value
                if (controller == null) {
                    if (_state.value != MirrorState.ERROR) {
                        Log.d(TAG, "waiting for accessibility service")
                    }
                    delay(RETRY_MS)
                    continue
                }
                val bytes = runCatching { controller.screenshot(RENDER_MAX_SIDE) }
                    .getOrElse { e ->
                        Log.w(TAG, "screenshot failed: " + e.message)
                        delay(RETRY_MS)
                        return@getOrElse null
                    }
                if (bytes == null || bytes.isEmpty()) {
                    delay(RETRY_MS)
                    continue
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    _frame.value = bmp
                    frameCount++
                    if (_state.value != MirrorState.RUNNING) _state.value = MirrorState.RUNNING
                }
                delay(FRAME_INTERVAL_MS)
            }
            Log.d(TAG, "polling stopped")
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.value = MirrorState.STOPPED
    }

    /**
     * 把 View 里的触摸坐标换算成真实屏幕坐标。
     *
     * 小窗按 FIT_CENTER 显示，画面四周会有留白；直接用 view 宽高比例换算
     * 会把点按位置整体偏移，所以要先减掉留白、再除以缩放比。
     */
    fun viewToScreen(viewW: Int, viewH: Int, px: Float, py: Float): Pair<Float, Float> {
        if (viewW <= 0 || viewH <= 0 || screenWidth <= 0 || screenHeight <= 0) {
            return 0f to 0f
        }
        val scale = minOf(
            viewW.toFloat() / screenWidth,
            viewH.toFloat() / screenHeight,
        )
        val drawW = screenWidth * scale
        val drawH = screenHeight * scale
        val offX = (viewW - drawW) / 2f
        val offY = (viewH - drawH) / 2f
        val sx = ((px - offX) / scale).coerceIn(0f, screenWidth.toFloat())
        val sy = ((py - offY) / scale).coerceIn(0f, screenHeight.toFloat())
        return sx to sy
    }
}
