package me.rerere.rikkahub.phoneuse

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/**
 * 用 Shizuku 把无障碍服务重新打开。
 *
 * 覆盖安装 APK 之后系统会清掉该应用的无障碍授权——用户看到的就是
 * 「昨天还能用 AI 操作手机，今天装完新版本又变回未授权」。这是 Android
 * 的安全策略，应用自己绕不开，除非借到 shell 身份。
 *
 * Shizuku 的服务端就是以 shell 用户起的。这里通过 bindUserService 把
 * [ShellService] 注入到那个进程里，就能执行 settings 命令写回授权。
 *
 * 老版本的 Shizuku.newProcess 能一行搞定，但 13.x 把它改成 private 了，
 * 所以走官方的 AIDL user service 路线。
 */
object ShizukuA11y {
    private const val TAG = "ShizukuA11y"
    private const val PHONE_USE_CLASS = "me.rerere.rikkahub.phoneuse.PhoneUseAccessibilityService"
    private const val BIND_TIMEOUT_MS = 6000L

    @Volatile private var shell: IShellService? = null
    @Volatile private var pending: CompletableDeferred<IShellService?>? = null

    /** 应用上下文，由 RikkaHubApp.onCreate 注入；execShell 要用它去绑定 */
    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            shell = runCatching { IShellService.Stub.asInterface(service) }.getOrNull()
            pending?.complete(shell)
            Log.d(TAG, "shell service connected: " + (shell != null))
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shell = null
            Log.d(TAG, "shell service disconnected")
        }
    }

    fun isBinderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestPermission(requestCode: Int) {
        runCatching { Shizuku.requestPermission(requestCode) }
            .onFailure { Log.w(TAG, "requestPermission failed: " + it.message) }
    }

    /** 绑上 shell user service；已经有就直接返回 */
    private suspend fun bindShell(context: Context): IShellService? {
        shell?.let { return it }
        val deferred = CompletableDeferred<IShellService?>()
        pending = deferred
        return runCatching {
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, ShellService::class.java.name),
            )
                // daemon(true)：同一个 shell service 复用一条进程，不再每次 bind 都 fork 出新的。
                // 之前 daemon(false) 实机上攒了 3 个 me.rerere.rikkahub:shell 残留。
                .daemon(true)
                .processNameSuffix("shell")
                .debuggable(false)
                .version(1)
            Shizuku.bindUserService(args, connection)
            withTimeoutOrNull(BIND_TIMEOUT_MS) { deferred.await() }
        }.getOrElse {
            Log.w(TAG, "bindShell failed: " + it.message)
            null
        }.also { pending = null }
    }

    /**
     * 把无障碍服务写回系统设置。
     *
     * 读出现有列表再追加，不整体覆盖——那会把用户其他无障碍服务
     * （小米的截图服务、输入法的自动化等）一起关掉。
     */
    suspend fun ensureEnabled(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!isBinderAlive()) {
            Log.d(TAG, "binder not alive")
            return@withContext false
        }
        if (!hasPermission()) {
            Log.d(TAG, "permission not granted")
            return@withContext false
        }
        val svc = bindShell(context)
        if (svc == null) {
            Log.d(TAG, "shell service unavailable")
            return@withContext false
        }

        val self = context.packageName + "/" + PHONE_USE_CLASS
        val current = runCatching {
            svc.exec("settings get secure enabled_accessibility_services")
        }.getOrDefault("").trim()

        val parts = current.split(':').filter { it.isNotBlank() }.toMutableList()
        if (parts.any { it.equals(self, ignoreCase = true) }) {
            Log.d(TAG, "already registered")
            return@withContext true
        }
        parts.add(self)
        val next = parts.joinToString(":")

        val out = runCatching {
            svc.exec("settings put secure enabled_accessibility_services '" + next + "'")
        }.getOrDefault("")
        val enabledOut = runCatching {
            svc.exec("settings put secure accessibility_enabled 1")
        }.getOrDefault("")
        Log.d(TAG, "restore done, put=[" + out.trim() + "] enabled=[" + enabledOut.trim() + "]")
        true
    }

    /**
     * 直接执行一条 shell 命令，拿不到 shell 身份时返回 null。
     *
     * 这是 adb_shell 工具的主通道：有 Shizuku 就不需要配无线调试，
     * 能力一样（pm / am / settings / dumpsys / input 全都能跑）。
     */
    suspend fun execShell(cmd: String, timeoutMs: Long = 30_000): String? = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext null
        if (!isBinderAlive() || !hasPermission()) return@withContext null
        val svc = bindShell(ctx) ?: return@withContext null
        runCatching {
            withTimeoutOrNull(timeoutMs) { svc.exec(cmd) }
        }.getOrNull()
    }

    /** 界面上显示当前系统里是否勾选了我们（不依赖 Shizuku） */
    fun isCheckedInSystem(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val target = ComponentName(context.packageName, PHONE_USE_CLASS)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == target }
    }
}
