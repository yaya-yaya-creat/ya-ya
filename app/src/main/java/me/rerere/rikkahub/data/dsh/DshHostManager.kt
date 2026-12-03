package me.rerere.rikkahub.data.dsh

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.BackgroundShellManager
import kotlin.uuid.Uuid

/**
 * 在自己工作区（proot Ubuntu）里安装并启动 DSH 宿主。
 *
 * 关键教训：工作区命令返回时会把它 fork 出的后台进程一起杀掉，
 * 所以 dsh 不能用 nohup 起（起来即被杀、日志还是空的）。
 * 必须走 [BackgroundShellManager]：它按会话托管进程并让前台服务保活。
 */
object DshHostManager {

    private const val TAG = "DshHostManager"
    private const val PORT = 8788
    private const val PREFIX = "/workspace/.dsh-web"
    private const val BIN = PREFIX + "/node_modules/.bin/dsh"
    private const val INSTALL_LOG = "/workspace/.dsh-install.log"
    private val HOST_CONVERSATION: Uuid = Uuid.parse("00000000-0000-4000-8000-00000000d5a0")

    data class State(
        val phase: String = "idle",
        val url: String? = null,
        val log: String = "",
    )

    private val tokenRegex = Regex("http://127[.]0[.]0[.]1:[0-9]+/[?]token=[A-Za-z0-9_-]+")

    val state = MutableStateFlow(State())

    @Volatile
    private var busy = false

    private val workScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start() {
        workScope.launch { ensure() }
    }

    suspend fun ensure() {
        // 上一轮若异常退出，busy 会永远为 true（表现为一直 "ensure skipped: busy"）
        if (busy && state.value.phase != "installing" && state.value.phase != "starting") {
            busy = false
        }
        if (busy) {
            Log.d(TAG, "ensure skipped: busy")
            return
        }
        if (state.value.phase == "running") return
        busy = true

        val koin = org.koin.core.context.GlobalContext.get()
        val repo = runCatching { koin.get<WorkspaceRepository>() }.getOrNull()
        if (repo == null) {
            busy = false
            state.value = State("failed", null, "工作区仓库未初始化")
            return
        }
        val settings = runCatching { koin.get<SettingsStore>().settingsFlow.value }.getOrNull()
        val wsId = settings?.assistants?.firstNotNullOfOrNull { it.workspaceId }?.toString()
            ?: runCatching { repo.listFlow().first().firstOrNull()?.id }.getOrNull()
        if (wsId == null) {
            busy = false
            state.value = State("failed", null, "还没有工作区：先在助手设置里建一个")
            return
        }
        Log.d(TAG, "workspace=" + wsId)
        state.value = State("installing", null, "检查本地 dsh")

        val probe = run(repo, wsId, "bash -lc 'test -x " + BIN + " && echo OK || echo MISSING'", 60_000)
        Log.d(TAG, "probe=" + probe.trim())
        if (probe.contains("MISSING")) {
            val cmd = "rm -rf " + PREFIX + "; npm i --prefix " + PREFIX +
                " --cache /workspace/.npm-cache @deepseek-ai/dsh@0.2.2-rc.5" +
                " --no-audit --no-fund --fetch-timeout=60000 --fetch-retries=2"
            run(
                repo, wsId,
                "bash -lc 'rm -f " + INSTALL_LOG + "; " +
                    "(nohup " + cmd + " > " + INSTALL_LOG + " 2>&1; echo __DONE__ >> " + INSTALL_LOG +
                    ") >/dev/null 2>&1 &'",
                30_000,
            )
            var done = false
            for (i in 0 until 150) {
                val tail = run(repo, wsId, "bash -lc 'tail -c 400 " + INSTALL_LOG + " 2>/dev/null'", 30_000)
                state.value = State("installing", null, tail.trim().takeLast(400))
                if (tail.contains("__DONE__")) {
                    done = true
                    break
                }
                delay(4000)
            }
            Log.d(TAG, "install finished=" + done)
            val again = run(repo, wsId, "bash -lc 'test -x " + BIN + " && echo OK || echo NO'", 60_000)
            if (!again.contains("OK")) {
                busy = false
                state.value = State("failed", null, "安装失败（日志 " + INSTALL_LOG + "）")
                return
            }
        }

        state.value = State("starting", null, "启动 dsh web（127.0.0.1:" + PORT + "）")
        val manager = runCatching { koin.get<BackgroundShellManager>() }.getOrNull()
        if (manager == null) {
            busy = false
            state.value = State("failed", null, "后台命令管理器不可用")
            return
        }
        // rootfs 的 /root 只读：DSH_HOME 落在那里时连工作区目录都建不出来，
        // 前端就会弹「无法创建默认工作区」。把 HOME / DSH_HOME 指到可写的 /workspace。
        // 旧宿主要是还活着（旧环境变量/旧版本），先杀掉再起，否则一直沿用旧进程
        runCatching { manager.tasksOf(HOST_CONVERSATION).forEach { manager.kill(HOST_CONVERSATION, it.id) } }
        delay(1200)
        // 宿主在 Linux 上用 `xdg-user-dir DOCUMENTS` 找文档目录，rootfs 里没这个命令，
        // 于是「无法创建默认工作区」。给它一个 shim，直接指向 /workspace/Documents。
        val shim = "mkdir -p /workspace/Documents /workspace/.tools/bin && " +
            "printf '%s\\n' '#!/bin/sh' 'echo /workspace/Documents' > /workspace/.tools/bin/xdg-user-dir && " +
            "chmod +x /workspace/.tools/bin/xdg-user-dir"
        run(repo, wsId, shim, 60_000)

        val command = "export HOME=/workspace/.home; export DSH_HOME=/workspace/.dsh-home; " +
            "mkdir -p \$HOME \$DSH_HOME /workspace/Documents; " +
            "export PATH=/workspace/.tools/bin:/workspace/.tools/node_modules/.bin:\$PATH; " +
            BIN + " --profile web --host 127.0.0.1 --port " + PORT + " --no-open"
        val task = runCatching { manager.start(HOST_CONVERSATION, wsId, command, "") }.getOrElse {
            Log.e(TAG, "start failed: " + (it.message ?: "unknown"), it)
            busy = false
            state.value = State("failed", null, "启动命令失败：" + (it.message ?: "unknown"))
            return
        }
        Log.d(TAG, "started task=" + task.id)

        // 启动后把宿主日志头、目录、环境打出来，省得再盲猜
        val after = run(
            repo, wsId,
            "bash -lc 'ls -ld /workspace/.home /workspace/.dsh-home 2>&1; " +
                "echo ---HEAD---; head -40 /workspace/.dsh-web.log 2>&1'",
            60_000,
        )
        Log.d(TAG, "after start: " + after.take(800).replace("\n", " | "))

        var collected = ""
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            val out = runCatching { manager.readOutput(HOST_CONVERSATION, task.id, 1500) }.getOrNull()
            if (out != null && out.output.isNotEmpty()) {
                collected += out.output
                val url = tokenRegex.find(collected)?.value
                if (url != null) {
                    Log.d(TAG, "url=" + url)
                    busy = false
                    state.value = State("running", url, collected.takeLast(600))
                    return
                }
            }
            delay(1200)
        }
        busy = false
        Log.d(TAG, "start timeout, output=" + collected.takeLast(400))
        state.value = State("failed", null, "启动 60 秒未拿到 token，" + collected.takeLast(500))
    }

    fun reset() {
        state.value = State()
    }

    private suspend fun run(repo: WorkspaceRepository, wsId: String, cmd: String, timeout: Long): String {
        return runCatching {
            val r = repo.executeCommand(wsId, cmd, "", timeout)
            r.stdout + r.stderr
        }.getOrElse { "error: " + (it.message ?: "command failed") }
    }
}
