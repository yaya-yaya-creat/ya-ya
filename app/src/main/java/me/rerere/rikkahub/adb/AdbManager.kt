package me.rerere.rikkahub.adb

import android.content.Context
import android.util.Log
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import java.util.concurrent.TimeUnit

private const val TAG = "AdbManager"

/**
 * App 内建的 ADB 客户端。
 *
 * 走的是系统「无线调试」这条官方通道：用户在开发者选项里开无线调试 → 显示配对码 →
 * 本类用 [pair] 完成配对，之后 [connect] 直连本机的 adbd，就能执行 pm/settings/am 等
 * 和电脑 adb 完全等价的命令。
 *
 * 为什么不用 Shizuku：Android 17 上 Shizuku 已失效；无线调试是系统自带的正式通道，
 * 不需要 root、不需要电脑、不需要装第三方。
 *
 * 生命周期：配对一次后密钥落盘（[AdbKeyStore]），之后只要无线调试没关就一直能连。
 */
class AdbManager(private val context: Context) : AbsAdbConnectionManager() {

    private val keyStore = AdbKeyStore(context)

    init {
        setApi(android.os.Build.VERSION.SDK_INT)
        setTimeout(20, TimeUnit.SECONDS)
        setThrowOnUnauthorised(false)
    }

    // ---------- AbsAdbConnectionManager 要求的三项 ----------

    private val keyMaterial: Pair<java.security.PrivateKey, java.security.cert.Certificate> by lazy {
        keyStore.loadOrCreate()
    }

    override fun getPrivateKey(): java.security.PrivateKey = keyMaterial.first

    override fun getCertificate(): java.security.cert.Certificate = keyMaterial.second

    /** adbd 上显示的设备名，用户在天 Wireless debugging 的设备列表里看到的就是这个 */
    override fun getDeviceName(): String = "RikkaHub on " + android.os.Build.MODEL

    // ---------- 配对 ----------

    /**
     * 用配对码完成无线调试配对。
     *
     * @param port 配对端口（系统「使用配对码配对设备」弹窗里显示的那个）
     * @param code 6 位配对码
     */
    fun pairWithCode(port: Int, code: String): Result<Unit> = runCatching {
        require(port in 1..65535) { "配对端口不合法: " + port }
        require(code.length == 6 && code.all { it.isDigit() }) { "配对码应为 6 位数字" }
        Log.d(TAG, "pairing on port " + port)
        val ok = pair(port, code)
        require(ok) { "配对失败：请确认无线调试开着，且配对码/端口没输错" }
        Log.d(TAG, "paired successfully")
    }

    // ---------- 连接 ----------

    /**
     * 连接到已经配对过的设备。
     *
     * autoConnect 会依次尝试 TLS（无线调试端口）和 TCP（5555），
     * 并自动读取系统里的无线调试端口，不需要用户再填。
     */
    fun connectAndCheck(): Result<Unit> = runCatching {
        Log.d(TAG, "auto connecting")
        val ok = autoConnect(context, 20000)
        require(ok) { "连接失败：无线调试可能已关闭，或本机端口被占用" }
        Log.d(TAG, "connected: " + isConnected)
    }

    /** 探测当前是否已连上（不会发起连接） */
    fun isReady(): Boolean = runCatching { isConnected }.getOrDefault(false)

    // ---------- 执行命令 ----------

    /**
     * 跑一条 ADB 命令，返回 stdout+stderr。
     *
     * @param command 完整命令，如 "pm list packages -3" 或 "settings get global adb_wifi_enabled"
     */
    fun shell(command: String, timeoutMs: Long = 30_000): Result<String> = runCatching {
        require(command.isNotBlank()) { "命令不能为空" }
        if (!isReady()) {
            connectAndCheck().getOrThrow()
        }
        val stream: AdbStream = openStream("shell:" + command)
        val sb = StringBuilder()
        stream.use { s ->
            val buf = ByteArray(8192)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val n = runCatching { s.read(buf, 0, buf.size) }.getOrDefault(-1)
                if (n <= 0) break
                sb.append(String(buf, 0, n, Charsets.UTF_8))
            }
        }
        sb.toString()
    }

    /** 断开连接（保留密钥，下次可直连） */
    fun disconnectIfNeeded() {
        runCatching { if (isConnected) disconnect() }
    }

    /** 彻底清除配对信息（用户想换设备/重配对时） */
    fun forget() {
        disconnectIfNeeded()
        keyStore.clear()
    }
}
