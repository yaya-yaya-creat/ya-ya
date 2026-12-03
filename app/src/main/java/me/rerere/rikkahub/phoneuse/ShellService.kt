package me.rerere.rikkahub.phoneuse

/**
 * AIDL 的实现在这里。这个类不会跑在当前进程 —— Shizuku 会把它加载到
 * 它自己的 shell 进程里，所以能执行只有 shell 才能做的事（写 secure settings、
 * pm/am 等）。别在这里碰应用自己的状态，那些对象在这个进程里根本不存在。
 */
class ShellService : IShellService.Stub() {
    override fun exec(cmd: String): String = runCatching {
        val p = ProcessBuilder("sh", "-c", cmd)
            .redirectErrorStream(true)
            .start()
        val out = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor()
        out
    }.getOrElse { "error: " + it.message }

    override fun destroy() {
        System.exit(0)
    }
}
