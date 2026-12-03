package me.rerere.rikkahub.phoneuse.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat

private const val TAG = "MirrorService"
private const val CHANNEL_ID = "screen_mirror"
private const val NOTIFICATION_ID = 0x4D52

/**
 * 承载 MediaProjection 的前台服务。
 *
 * Android 14（API 34）起，MediaProjection 必须在
 * foregroundServiceType=mediaProjection 的前台服务里启动，否则
 * getMediaProjection() 直接抛 SecurityException。
 *
 * 本服务只做一件事：把进程抬成前台类型，让镜像能跑；
 * 实际的捕获逻辑仍在 [ScreenMirror] 里。
 */
class MirrorService : Service() {

    companion object {
        /** 服务是否已真正进入前台（mediaProjection 类型可用） */
        @Volatile
        var isForeground: Boolean = false
            private set

        /** 进入前台后的回调，由 MirrorActivity 设置 */
        @Volatile
        var onForeground: (() -> Unit)? = null

        /** 服务实例，悬浮窗要挂在它身上才能在 Activity 结束后继续存在 */
        @Volatile
        var instance: MirrorService? = null
            private set

        /** 镜像实例与悬浮窗都由服务持有：Activity 退出后它们不能跟着死 */
        @Volatile
        var mirror: ScreenMirror? = null

        @Volatile
        var overlay: MirrorOverlay? = null

        /** 由 MirrorActivity 在拿到授权后调用 */
        fun start(context: Context) {
            val intent = Intent(context, MirrorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MirrorService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * 建悬浮窗。由 MirrorActivity 在把 mirror 交出来之后调用 ——
     * onStartCommand 阶段 mirror 还没赋值，那里调用会拿到 null。
     */
    fun ensureOverlay() {
        if (overlay != null) return
        val m = mirror ?: run {
            Log.w(TAG, "ensureOverlay: mirror not set yet")
            return
        }
        runCatching {
            val ov = MirrorOverlay(this, m)
            ov.controller = MirrorActivity.controller
            ov.onClose = {
                m.stop()
                stopSelf()
            }
            ov.show()
            overlay = ov
            Log.d(TAG, "overlay ensured")
        }.onFailure { Log.e(TAG, "ensureOverlay failed", it) }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        // API 29+ 才能指定 foregroundServiceType；mediaProjection 从 29 起可用
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        isForeground = true
        Log.d(TAG, "foreground started")

        // 前台服务已经从系统拿到窗口令牌，用它的 context 建悬浮窗
        // 才能在 Activity 退出后继续显示。
        runCatching {
            val m = mirror
            if (m != null && overlay == null) {
                val ov = MirrorOverlay(this, m)
                ov.onClose = {
                    m.stop()
                    stopSelf()
                }
                overlay = ov
            }
        }.onFailure { Log.e(TAG, "create overlay failed", it) }
        // 通知等待方：现在可以安全调用 getMediaProjection()
        onForeground?.invoke()
        onForeground = null
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "屏幕镜像", NotificationManager.IMPORTANCE_LOW).apply {
                description = "分屏镜像运行时显示"
                setShowBadge(false)
            },
        )
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("屏幕镜像运行中")
            .setContentText("AI 可以看到当前屏幕，点按可停止")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    override fun onDestroy() {
        isForeground = false
        instance = null
        overlay?.hide()
        overlay = null
        mirror = null
        Log.d(TAG, "service destroyed")
        super.onDestroy()
    }
}