package me.rerere.rikkahub.phoneuse;

/**
 * 跑在 Shizuku 进程里的 shell 服务。
 *
 * Shizuku 的 newProcess 在 13.x 变成 private，官方推荐做法是自定义一个
 * user service：这份 AIDL 由 Shizuku 用 shell 身份实例化，我们通过
 * bindUserService 拿回来调用，等于借到了 shell 权限。
 */
interface IShellService {
    // 方法 ID 必须落在 0..16777114（AIDL 编译器的硬上限），
    // Shizuku 官方示例里的 16777115 在当前 build-tools 上会直接被拒。
    /** 执行一条 shell 命令，返回合并后的 stdout+stderr */
    String exec(String cmd) = 16777114;

    /** 用完销毁，释放 Shizuku 侧的进程 */
    void destroy() = 16777113;
}
