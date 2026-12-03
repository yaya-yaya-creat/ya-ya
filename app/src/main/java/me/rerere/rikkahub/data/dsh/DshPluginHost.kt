package me.rerere.rikkahub.data.dsh

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.data.model.InjectionPosition
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.workspace.WorkspaceManager
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.concurrent.thread

private const val TAG = "DshPluginHost"
private const val SHIM_ASSET = "dsh/host-shim.mjs"

/** 插件注入的名称前缀，同步时据此识别哪些是插件来的 */
private const val DSH_INJECTION_PREFIX = "dsh:"

/**
 * DSH 插件宿主。
 *
 * 插件是 Node.js ESM 模块（export name / inject / apply），跑在 rootfs 的 Node 里。
 * 本类负责：
 *   1. 把 assets 里的 host-shim.mjs 部署到工作区；
 *   2. 通过 PRoot 启动 node host-shim.mjs；
 *   3. 用 stdin/stdout 的行分隔 JSON 做 RPC；
 *   4. 把插件上报的能力（systemPrompt / tools / slots / llm）转成事件抛给上层。
 */
@androidx.annotation.Keep
class DshPluginHost(
    private val context: Context,
    private val workspaceManager: WorkspaceManager,
    private val settingsStore: me.rerere.rikkahub.data.datastore.SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rpcSeq = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, (Result<JsonElement>) -> Unit>()

    @Volatile private var process: Process? = null
    @Volatile private var writer: OutputStreamWriter? = null

    private val _state = MutableStateFlow(DshHostState.STOPPED)
    val state: StateFlow<DshHostState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<DshHostEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<DshHostEvent> = _events.asSharedFlow()

    private val _plugins = MutableStateFlow<List<DshPluginInfo>>(emptyList())
    val plugins: StateFlow<List<DshPluginInfo>> = _plugins.asStateFlow()

    private val sections = ConcurrentHashMap<String, DshHostEvent.SystemPromptSection>()

    /**
     * 运行期收集到的界面槽位，按插件 id 分组。
     *
     * 插件调 ctx.slots.register(spec, Component) 时，Component 是它自己的
     * React 函数，宿主这边拿不到也用不了 —— shim 只上报 spec。所以这里存的
     * 只是「这个插件想在哪个槽位放东西」，具体长什么样由宿主按同样的语义
     * 用原生 Compose 实现（见 DshPluginPanel 的槽位路由）。
     */
    private val pluginSlots = ConcurrentHashMap<String, MutableList<DshSlotInfo>>()

    /** 运行期收集到的工具名，按插件 id 分组 */
    private val pluginToolNames = ConcurrentHashMap<String, MutableList<String>>()

    val systemPromptSections: List<DshHostEvent.SystemPromptSection>
        get() = sections.values.sortedByDescending { it.order }

    // ---------- 启动 ----------

    suspend fun start(workspaceRoot: String) {
        if (_state.value.isRunning) return
        withContext(Dispatchers.IO) {
            _state.value = DshHostState.Starting
            workspaceRootPath = workspaceRoot
            runCatching {
                val filesDir = workspaceManager.filesDir(workspaceRoot)
                sandboxRoot = filesDir
                // 插件面板要读 client.js 源码，把**真实**插件目录记进公共持有者。
                // 注意：这里是 workspaceManager.filesDir(workspaceRoot) 返回的目录，
                // 实际落在 files/workspaces/<id>/files/ 下，不是 App 的 filesDir 根；
                // 之前写成 filesDir/dsh/plugins 找不到文件，面板就一直空白。
                me.rerere.rikkahub.ui.pages.dshplugins.DshSandboxPaths.pluginsRoot =
                    File(filesDir, "dsh/plugins").also { root ->
                        Log.d(TAG, "pluginsRoot = " + root.absolutePath + " exists=" + root.exists())
                    }
                // 启动 Node 之前补 @deepseek-ai 引擎包 stub：
                // 市场的插件几乎都 import 这些包，缺了会在 import 阶段直接 ERR_MODULE_NOT_FOUND。
                runCatching {
                    me.rerere.rikkahub.data.dsh.EngineStubs.ensureAll(File(filesDir, "dsh/plugins"))
                }.onFailure { Log.w(TAG, "engine stubs failed: " + it.message) }

                val shimDir = File(filesDir, "dsh")
                shimDir.mkdirs()
                val shimFile = File(shimDir, "host-shim.mjs")
                context.assets.open(SHIM_ASSET).use { input ->
                    shimFile.outputStream().use { out -> input.copyTo(out) }
                }

                val linuxDir = workspaceManager.linuxDir(workspaceRoot)
                val nodeBin = File(linuxDir, "usr/local/bin/node")
                require(nodeBin.exists()) { "node not found: " + nodeBin.absolutePath }

                val cmd = buildNodeCommand(linuxDir, filesDir)
                val tempDir = workspaceManager.tempDir(workspaceRoot)
                tempDir.mkdirs()
                val nativeDir = context.applicationInfo.nativeLibraryDir
                val pb = ProcessBuilder(cmd)
                pb.directory(filesDir)
                val env = pb.environment()
                env["PROOT_LOADER"] = File(nativeDir, "libproot_loader.so").absolutePath
                env["PROOT_TMP_DIR"] = tempDir.absolutePath
                env["TMPDIR"] = tempDir.absolutePath
                env["HOME"] = "/root"

                val proc = pb.start()
                process = proc
                writer = OutputStreamWriter(proc.outputStream, Charsets.UTF_8)

                thread(name = "dsh-stdout", isDaemon = true) {
                    try {
                        val reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
                        reader.useLines { seq -> seq.forEach { line -> if (line.isNotBlank()) handleLine(line) } }
                    } catch (e: Exception) {
                        Log.e(TAG, "stdout reader died", e)
                    }
                    _state.value = DshHostState.STOPPED
                }
                thread(name = "dsh-stderr", isDaemon = true) {
                    try {
                        val reader = BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8))
                        reader.useLines { seq -> seq.forEach { line -> Log.d(TAG, "[node] " + line) } }
                    } catch (e: Exception) {
                        Log.e(TAG, "stderr reader died", e)
                    }
                }

                proc.waitFor(8, TimeUnit.SECONDS)
                if (!proc.isAlive) {
                    _state.value = DshHostState.failed("node exited: " + proc.exitValue())
                    return@runCatching
                }
                val ping = call("ping", buildJsonObject { })
                val nodeVer = ping.getOrNull()?.jsonObject?.get("node")?.jsonPrimitive?.contentOrNull
                Log.d(TAG, "handshake ok, node=" + nodeVer)
                _state.value = DshHostState.running(processPid(proc))

                deployBuiltinPlugins(filesDir)
                loadDeployedPlugins(filesDir)
            }.onFailure {
                Log.e(TAG, "start failed", it)
                _state.value = DshHostState.failed(it.message ?: "unknown")
            }
        }
    }
    /** 取进程 PID。Process.pid() 在 Android 上不存在，走反射。 */
    private fun processPid(p: Process): Long = runCatching {
        val f = p.javaClass.getDeclaredField("pid")
        f.isAccessible = true
        (f.get(p) as? Int)?.toLong() ?: 0L
    }.getOrDefault(0L)

    /** 把 assets/dsh/plugins 下的内置插件复制到工作区 */
    private fun deployBuiltinPlugins(filesDir: File) {
        val dstRoot = File(filesDir, "dsh/plugins")
        dstRoot.mkdirs()
        val names = runCatching { context.assets.list("dsh/plugins")?.toList() ?: emptyList() }
            .getOrDefault(emptyList())
        Log.d(TAG, "builtin plugins: " + names)
        names.forEach { name ->
            runCatching { copyAssetTree("dsh/plugins/" + name, File(dstRoot, name)) }
                .onFailure { Log.e(TAG, "deploy " + name + " failed", it) }
        }
    }

    /** 递归复制 assets 目录 */
    private fun copyAssetTree(assetPath: String, dst: File) {
        val children = context.assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            dst.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                dst.outputStream().use { out -> input.copyTo(out) }
            }
            return
        }
        dst.mkdirs()
        children.forEach { child -> copyAssetTree(assetPath + "/" + child, File(dst, child)) }
    }

    /** 加载工作区里已部署的插件 */
    private suspend fun loadDeployedPlugins(filesDir: File) {
        val root = File(filesDir, "dsh/plugins")
        val dirs = root.listFiles()?.filter { it.isDirectory } ?: return
        Log.d(TAG, "found " + dirs.size + " plugin dirs")
        dirs.forEach { dir ->
            // 空目录是安装/下载中断留下的残骸（目录建好了、文件没下来）。
            // 留着它只会每次启动都报一遍「no manifest found」，还让用户以为插件装上了，
            // 直接清掉更干净；用户重新装一次就行。
            if (dir.listFiles().isNullOrEmpty()) {
                Log.w(TAG, "empty plugin dir, removing: " + dir.name)
                runCatching { dir.deleteRecursively() }
                return@forEach
            }
            val sandboxPath = "/workspace/dsh/plugins/" + dir.name
            // 单个插件失败（缺 npm 依赖、语法错、入口写错）不该拖垮整个宿主：
            // 记进 failedPlugins 继续下一个，否则一个坏插件会让所有插件都用不了。
            runCatching { loadPlugin(dir.name, sandboxPath) }
                .onSuccess { r ->
                    // 统一走 refreshPromptBridge：它会先看 Download 里的自定义文件，
                    // 没有才读插件 prompts。之前这里直连插件文件，会把外部文件覆盖掉。
                    runCatching { refreshPromptBridge() }
                    r.onSuccess { Log.d(TAG, "loaded plugin: " + dir.name + " -> " + it) }
                        .onFailure { e ->
                            Log.w(TAG, "plugin " + dir.name + " rejected: " + e.message)
                            failedPlugins[dir.name] = e.message.orEmpty()
                        }
                }
                .onFailure { e ->
                    Log.w(TAG, "plugin " + dir.name + " threw: " + e.message)
                    failedPlugins[dir.name] = e.message.orEmpty()
                }
        }
    }

    /** 构建 PRoot 启动命令 */
    /**
     * PRoot 的前缀参数：进 rootfs、挂 /workspace 和 /proc /dev /sys。
     *
     * 抽出来是因为除了启动 node，还要用它跑 npm install 装插件依赖，
     * 两边必须用完全一样的环境，否则装好的包在 node 里解析不到。
     */
    private fun buildProotPrefix(linuxDir: File, filesDir: File): List<String> {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val prootExec = File(nativeDir, "libproot_exec.so")
        require(prootExec.exists()) { "proot not found: " + prootExec.absolutePath }

        val args = mutableListOf<String>()
        args += prootExec.absolutePath
        args += "--root-id"
        args += "--link2symlink"
        args += "--kill-on-exit"
        args += "-r"
        args += linuxDir.absolutePath
        args += "-w"
        args += "/workspace"
        args += "-b"
        args += filesDir.absolutePath + ":/workspace"
        listOf("/proc", "/dev", "/sys").forEach { p ->
            if (File(p).exists()) { args += "-b"; args += p }
        }
        return args
    }

    private fun buildNodeCommand(linuxDir: File, filesDir: File): List<String> =
        buildProotPrefix(linuxDir, filesDir) + listOf(
            "/usr/bin/env",
            "HOME=/root",
            "PATH=/usr/local/bin:/usr/local/sbin:/usr/bin:/bin:/usr/sbin:/sbin",
            "/usr/local/bin/node",
            "/workspace/dsh/host-shim.mjs",
        )

    // ---------- RPC ----------

    suspend fun call(method: String, params: JsonObject): Result<JsonElement> = withContext(Dispatchers.IO) {
        val w = writer ?: return@withContext Result.failure(IllegalStateException("host not started"))
        val id = rpcSeq.getAndIncrement()
        suspendCancellableCoroutine { cont ->
            pending[id] = { r -> if (cont.isActive) cont.resume(r) { } }
            try {
                val payload = buildJsonObject {
                    put("id", id)
                    put("method", method)
                    put("params", params)
                }
                synchronized(this@DshPluginHost) {
                    w.write(payload.toString())
                    w.write("\n")
                    w.flush()
                }
            } catch (e: Exception) {
                pending.remove(id)
                if (cont.isActive) cont.resume(Result.failure(e)) { }
            }
        }
    }

    /** 处理 shim 输出的一行 */
    private fun handleLine(line: String) {
        val obj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return

        val idEl = obj["id"]
        if (idEl != null) {
            val id = idEl.jsonPrimitive.contentOrNull?.toIntOrNull()
            if (id != null) {
                val cb = pending.remove(id)
                val err = obj["error"]?.jsonPrimitive?.contentOrNull
                val res = obj["result"]
                cb?.invoke(
                    if (err != null) Result.failure(RuntimeException(err))
                    else Result.success(res ?: JsonObject(emptyMap()))
                )
                return
            }
        }

        val event = obj["event"]?.jsonPrimitive?.contentOrNull ?: return
        val p = obj["params"]?.jsonObject ?: JsonObject(emptyMap())
        val pluginId = p["pluginId"]?.jsonPrimitive?.contentOrNull.orEmpty()

        when (event) {
            "shim.ready" -> Log.d(TAG, "shim ready: " + p)
            "systemPrompt.section" -> {
                Log.d(TAG, "section from " + pluginId + ": " + (p["name"]?.jsonPrimitive?.contentOrNull ?: ""))
                val sec = DshHostEvent.SystemPromptSection(
                    pluginId = pluginId,
                    name = p["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    order = p["order"]?.jsonPrimitive?.intOrNull ?: 0,
                    text = p["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
                sections[pluginId + ":" + sec.name] = sec
                emit(sec)
                scope.launch { runCatching { syncInjectionsToSettings() } }
            }
            "systemPrompt.section.remove" -> {
                val nm = p["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                sections.remove(pluginId + ":" + nm)
                emit(DshHostEvent.SystemPromptRemove(pluginId, nm))
            }
            "tools.register" -> {
                val reg = DshHostEvent.ToolRegistered(
                    pluginId = pluginId,
                    name = p["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    description = p["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    parameters = p["parameters"],
                )
                pluginTools[reg.name] = reg
                pluginToolNames.getOrPut(pluginId) { mutableListOf() }
                    .let { if (reg.name !in it) it.add(reg.name) }
                refreshPluginInfo(pluginId)
                emit(reg)
            }
            "command.register" -> {
                val name = p["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (name.isNotEmpty()) {
                    pluginCommands[name] = DshCommandInfo(
                        pluginId = pluginId,
                        name = name,
                        description = p["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        usage = p["usage"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    )
                    commandsFlow.value = pluginCommands.values.toList().sortedBy { it.name }
                    DshUiBridge.publishCommands(commandsFlow.value)
                    Log.d(TAG, "command: " + pluginId + " -> /" + name)
                }
            }
            "command.unregister" -> {
                val name = p["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                pluginCommands.remove(name)
                commandsFlow.value = pluginCommands.values.toList().sortedBy { it.name }
                DshUiBridge.publishCommands(commandsFlow.value)
            }
            "tools.unregister" -> emit(
                DshHostEvent.ToolUnregistered(pluginId, p["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
            )
            "slots.register" -> {
                val slot = DshSlotInfo(
                    pluginId = pluginId,
                    slotName = p["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    id = p["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    order = p["order"]?.jsonPrimitive?.intOrNull ?: 0,
                )
                // 同一个 id 重复注册时覆盖，避免插件热重载后越积越多
                pluginSlots.getOrPut(pluginId) { mutableListOf() }
                    .let { list -> list.removeAll { it.id == slot.id }; list.add(slot) }
                refreshPluginInfo(pluginId)
                emit(
                    DshHostEvent.SlotRegistered(
                        pluginId = pluginId,
                        slotName = slot.slotName,
                        id = slot.id,
                        order = slot.order,
                    )
                )
                Log.d(TAG, "slot: " + pluginId + " -> " + slot.slotName + " (" + slot.id + ")")
            }
            "llm.registerAdapter" -> {
                val routes = (p["routes"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                emit(DshHostEvent.LlmAdapterRegistered(pluginId, routes))
            }
            "plugin.loaded" -> {
                val name = p["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val dir = p["dir"]?.jsonPrimitive?.contentOrNull.orEmpty()
                // 元数据从 package.json 的 dsh 段读；读不到也要能让插件正常跑，
                // 只是面板上少显示几行。
                val meta = readPluginMeta(pluginId, dir)
                val info = meta.copy(
                    id = pluginId,
                    name = name.ifBlank { meta.name },
                    dir = dir,
                    slots = pluginSlots[pluginId]?.toList()?.sortedBy { it.order } ?: emptyList(),
                    promptSections = systemPromptSections
                        .filter { it.pluginId == pluginId }
                        .map { it.name },
                    tools = pluginToolNames[pluginId]?.toList() ?: emptyList(),
                )
                _plugins.value = _plugins.value.filterNot { it.id == pluginId } + info
                emit(DshHostEvent.PluginLoaded(info.id, info.name, info.dir))
            }
            "plugin.unloaded" -> {
                _plugins.value = _plugins.value.filterNot { it.id == pluginId }
                pluginSlots.remove(pluginId)
                pluginToolNames.remove(pluginId)
                emit(DshHostEvent.PluginUnloaded(pluginId))
            }
            else -> Log.d(TAG, "event " + event)
        }
    }

    /**
     * 重算某个插件的概要，推给界面。
     *
     * 插件的槽位和工具是在 load 之后异步注册上来的，比 plugin.loaded 事件晚，
     * 所以每收到一次注册都要刷新一遍，否则面板上永远看不到它们。
     */
    private fun refreshPluginInfo(pluginId: String) {
        val cur = _plugins.value.firstOrNull { it.id == pluginId } ?: return
        val updated = cur.copy(
            slots = pluginSlots[pluginId]?.toList()?.sortedBy { it.order } ?: emptyList(),
            promptSections = systemPromptSections
                .filter { it.pluginId == pluginId }
                .map { it.name },
            tools = pluginToolNames[pluginId]?.toList() ?: emptyList(),
        )
        if (updated == cur) return
        _plugins.value = _plugins.value.map { if (it.id == pluginId) updated else it }
    }

    /**
     * 读插件目录下 package.json 的 dsh 段。
     *
     * 走宿主的沙箱根目录而不是 PRoot，因为这只是读一个小 JSON，不必为它起
     * 一次 node 进程。读失败返回空信息，调用方拼接后仍然可用。
     */
    private fun readPluginMeta(pluginId: String, sandboxPluginDir: String): DshPluginInfo {
        val empty = DshPluginInfo(id = pluginId, name = pluginId, dir = sandboxPluginDir)
        val name = sandboxPluginDir.trimEnd('/').substringAfterLast('/')
        if (name.isBlank()) return empty
        val pkg = File(File(sandboxRoot, "dsh/plugins"), name).resolve("package.json")
        if (!pkg.isFile) return empty.copy(name = name)
        return runCatching {
            val root = Json.parseToJsonElement(pkg.readText()).jsonObject
            // 优先用 dsh 段（插件自述），退回 npm 的顶层字段
            val dsh = root["dsh"]?.jsonObject
            val client = dsh?.get("client")?.jsonObject
            val mainVer = root["version"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val dshVer = dsh?.get("version")?.jsonPrimitive?.contentOrNull.orEmpty()
            // dsh-go 原生清单：面板、胶囊、状态条都从这里读
            val goManifest = me.rerere.rikkahub.data.dsh.go.DshGoManifestParser.parse(pkg.readText())
            // 清单里内联的静态视图先收着；运行期产出的视图会覆盖它
            val inlineViews = goManifest?.contributes?.panels
                ?.mapNotNull { p -> p.view?.let { v -> p.id to v as? JsonObject } }
                ?.filter { it.second != null }
                ?.associate { it.first to it.second!! }
                ?: emptyMap()
            empty.copy(
                name = dsh?.get("name")?.jsonPrimitive?.contentOrNull
                    ?: root["name"]?.jsonPrimitive?.contentOrNull
                    ?: name,
                version = dshVer.ifBlank { mainVer },
                description = root["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                permissions = dsh?.get("permissions")?.jsonPrimitive?.contentOrNull.orEmpty(),
                // 很多插件不写 dsh.client，而是 package.json exports["./client"]
                hasClient = client != null ||
                    root["exports"]?.jsonObject?.containsKey("./client") == true,
                clientPath = root["exports"]?.jsonObject
                    ?.get("./client")?.jsonPrimitive?.contentOrNull
                    ?: "./client.js",
                goManifest = goManifest,
                goPanelViews = inlineViews,
            )
        }.getOrElse { e ->
            Log.w(TAG, "read package.json failed: " + pkg.absolutePath + " - " + e.message)
            empty.copy(name = name)
        }
    }

    private fun emit(e: DshHostEvent) {
        scope.launch { _events.emit(e) }
    }

    // ---------- 插件操作 ----------

    /** 单次加载的结果：成功给 name，失败给原因和缺的包 */
    private data class LoadOutcome(
        val name: String? = null,
        val error: String? = null,
        val missingPackages: List<String> = emptyList(),
    )

    /**
     * 加载插件，缺 npm 依赖时自动装上再重试一次。
     *
     * 为什么需要这个：市场里绝大多数插件都是普通 npm 包，自带 dependencies；
     * 我们不可能预装所有包，所以只能在加载撞到 ERR_MODULE_NOT_FOUND 时按需补。
     * rootfs 里有 npm，源已经指到 npmmirror，装包不用额外配置。
     *
     * 只重试一次：装完还缺依赖说明是原生模块（better-sqlite3 之类需要编译）
     * 或者包名写错，再循环下去只会卡住启动。
     */
    suspend fun loadPlugin(pluginId: String, dir: String): Result<String> = withContext(Dispatchers.IO) {
        var outcome = requestLoad(pluginId, dir)

        if (outcome.name == null && outcome.missingPackages.isNotEmpty()) {
            val dirName = dir.trimEnd('/').substringAfterLast('/')
            Log.d(TAG, "auto-install for " + pluginId + ": " + outcome.missingPackages.joinToString(", "))
            if (installPluginDeps(dirName, outcome.missingPackages)) {
                outcome = requestLoad(pluginId, dir)
            }
        }

        // 装完立刻生效：之前这里只发 load RPC，不读 prompts、不同步注入，
        // 结果必须重启 App 才有破甲，看起来像「装了没生效」。
        outcome.name?.let { name ->
            runCatching { refreshPromptBridge() }
            runCatching { syncInjectionsToSettings() }
            // 主动登记到插件列表：Node 侧的 plugin.loaded 事件在宿主刚起/重启时可能丢，
            // 不补这一步就会出现「破甲生效了、插件页却显示未安装」。
            runCatching {
                if (_plugins.value.none { it.id == pluginId }) {
                    _plugins.value = _plugins.value + DshPluginInfo(
                        id = pluginId,
                        name = name,
                        dir = dir,
                    )
                }
            }
            Result.success(name)
        } ?: Result.failure(RuntimeException(outcome.error ?: "unknown"))
    }

    /** 发一次 load 请求，把缺依赖信息一起带回来 */
    private suspend fun requestLoad(pluginId: String, dir: String): LoadOutcome {
        val res = call("load", buildJsonObject {
            put("id", pluginId)
            put("dir", dir)
        }).getOrElse { e ->
            return LoadOutcome(error = e.message ?: "rpc failed")
        }
        val o = res.jsonObject
        val ok = o["ok"]?.jsonPrimitive?.contentOrNull
        if (ok == "true") {
            return LoadOutcome(name = o["name"]?.jsonPrimitive?.contentOrNull ?: pluginId)
        }
        val missing = (o["missingPackages"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        return LoadOutcome(
            error = o["error"]?.jsonPrimitive?.contentOrNull ?: "unknown",
            missingPackages = missing,
        )
    }

    /**
     * 在插件的沙箱目录里装 npm 依赖。
     *
     * 走 PRoot 跑 npm，和宿主的 node 用同一套 rootfs；--no-save 不动插件自己的
     * package.json，避免把用户装的包写进清单里。
     */
    private suspend fun installPluginDeps(pluginDirName: String, packages: List<String>): Boolean =
        withContext(Dispatchers.IO) {
            if (pluginDirName.isBlank() || packages.isEmpty()) return@withContext false
            val filesDir = sandboxRoot
            if (!filesDir.exists()) return@withContext false
            val linuxDir = workspaceManager.linuxDir(workspaceRootPath ?: return@withContext false)
            if (!linuxDir.exists()) return@withContext false

            val script = "cd /workspace/dsh/plugins/" + pluginDirName +
                " && npm install --no-save --no-audit --no-fund --loglevel=error " +
                packages.joinToString(" ") { shellQuote(it) }

            val cmd = buildProotPrefix(linuxDir, filesDir) + listOf(
                "/usr/bin/env",
                "HOME=/root",
                "PATH=/usr/local/bin:/usr/local/sbin:/usr/bin:/bin:/usr/sbin:/sbin",
                // 我们的 rootfs 精简后 /bin 是空目录（标准 Ubuntu 里它是指向
                // /usr/bin 的符号链接），所以 /bin/bash 根本不存在，
                // 之前 npm install 一律 exit=1 就是这个原因。用绝对路径 /usr/bin/bash。
                "/usr/bin/bash",
                "-c",
                script,
            )

            val startedAt = System.currentTimeMillis()
            val ok = runCatching {
                val pb = ProcessBuilder(cmd).redirectErrorStream(true)
                // 关键：宿主进程的环境里可能带着 Termux 的 TMPDIR/PREFIX
                // （/data/data/com.termux/files/usr/tmp）。PRoot 会照着它去找临时目录，
                // 那个路径在本应用沙箱里不存在，于是 proot 在真正执行前就报
                // "can't canonicalize ... No such file or directory" 并 exit=1，
                // 表现就是 npm install 秒退、输出为空 —— 之前一直卡在这。
                pb.environment().remove("TMPDIR")
                pb.environment().remove("TMP")
                pb.environment().remove("PREFIX")
                pb.environment()["TMPDIR"] = "/tmp"
                pb.environment()["HOME"] = "/root"
                val p = pb.start()
                val out = p.inputStream.bufferedReader().readText()
                val finished = p.waitFor(120, TimeUnit.SECONDS)
                if (!finished) p.destroyForcibly()
                Log.d(
                    TAG,
                    "npm install " + packages.joinToString(",") + " -> exit=" + p.exitValue() +
                        " in " + (System.currentTimeMillis() - startedAt) + "ms",
                )
                // 之前只看 exit code，输出为空时完全不知道卡在哪。
                // 把完整命令行和原始输出都打出来：PRoot 找不到解释器、
                // 挂载点不对、npm 本身报错，这几种都会体现成"秒退 + 空输出"。
                Log.d(TAG, "npm cmd: " + cmd.joinToString(" "))
                Log.d(TAG, "npm dir exists: linux=" + linuxDir.exists() + " files=" + filesDir.exists())
                Log.d(TAG, "npm sh: " + java.io.File(linuxDir, "bin/sh").exists() +
                    " bash: " + java.io.File(linuxDir, "usr/bin/bash").exists() +
                    " npm: " + java.io.File(linuxDir, "usr/local/bin/npm").exists())
                Log.d(TAG, "npm out: [" + out.take(800) + "]")
                finished && p.exitValue() == 0
            }.getOrElse { e ->
                Log.w(TAG, "npm install threw: " + e.message)
                false
            }
            ok
        }

    private fun shellQuote(s: String): String =
        if (s.matches(Regex("[A-Za-z0-9@/._-]+"))) s else "'" + s.replace("'", "'\\''") + "'"

    suspend fun unloadPlugin(pluginId: String): Result<Unit> = withContext(Dispatchers.IO) {
        call("unload", buildJsonObject { put("id", pluginId) })
            .onSuccess {
                // 卸载后必须重建桥：内存里留着旧文本的话，
                // ChatRequestFactory 和 PromptInjectionTransformer 两条通道会继续注入。
                runCatching { refreshPromptBridge() }
                runCatching { syncInjectionsToSettings() }
            }
            .map { }
    }

    /**
     * 删掉插件目录。
     *
     * shim 的 unload 只摘内存，目录还留在磁盘上 —— 不删的话下次启动 start()
     * 会把目录重新扫进来，表现为「卸载了重启又回来了」。
     */
    fun deletePluginDir(pluginId: String): Boolean = runCatching {
        val root = me.rerere.rikkahub.ui.pages.dshplugins.DshSandboxPaths.pluginsRoot
            ?: return@runCatching false
        val dir = File(root, pluginId)
        if (dir.exists()) dir.deleteRecursively() else false
    }.getOrDefault(false)

    /**
     * 用户自己放的提示词文件，优先级高于插件自带的。
     *
     * 想换语气又不想改 npm 包时，把 md 丢到手机 Download 目录并命名 dsh-prompt.md 即可。
     */
    private fun externalPromptFile(): File? = runCatching {
        val dir = android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_DOWNLOADS
        )
        val f = File(dir, "dsh-prompt.md")
        if (f.exists() && f.length() > 200) f else null
    }.getOrNull()

    /** 扫剩余插件目录重建提示词桥；一个都不剩就置空 */
    private fun refreshPromptBridge() {
        // 外部文件优先：用户可以整份替换提示词，不受插件版本限制
        externalPromptFile()?.let { f ->
            runCatching { f.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { t ->
                DshPromptBridge.pluginPrompt = t
                Log.d(TAG, "prompt bridge from external file: " + t.length + " chars")
                return
            }
        }
        val root = me.rerere.rikkahub.ui.pages.dshplugins.DshSandboxPaths.pluginsRoot
        var text: String? = null
        if (root != null && root.exists()) {
            for (dir in root.listFiles()?.filter { it.isDirectory }.orEmpty()) {
                val promptsDir = File(dir, "prompts")
                val md = promptsDir.listFiles()?.filter { it.extension == "md" }?.minByOrNull { it.name }
                val t = md?.readText()?.takeIf { it.isNotBlank() }
                if (t != null) {
                    text = t
                    break
                }
            }
        }
        DshPromptBridge.pluginPrompt = text
        Log.d(TAG, "prompt bridge rebuilt: " + (text?.length ?: 0) + " chars")
    }

    /** 插件注册的斜杠命令 */
    private val pluginCommands = ConcurrentHashMap<String, DshCommandInfo>()
    private val commandsFlow = MutableStateFlow<List<DshCommandInfo>>(emptyList())

    init {
        // 输入框 / 菜单用：直接调宿主执行插件命令
        DshUiBridge.runner = { name, args -> runCommand(name, args).getOrElse { e -> "运行失败：" + (e.message ?: "") } }
    }

    /** 供 UI 展示的命令列表 */
    val commands: StateFlow<List<DshCommandInfo>> = commandsFlow.asStateFlow()

    /** 执行插件命令（/xxx args） */
    suspend fun runCommand(name: String, args: String): Result<String> = withContext(Dispatchers.IO) {
        call("command.run", buildJsonObject {
            put("name", name)
            put("args", args)
        }).map { res ->
            res.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }
    }

    suspend fun executeTool(name: String, args: JsonObject): Result<String> = withContext(Dispatchers.IO) {
        call("tool.execute", buildJsonObject {
            put("name", name)
            put("args", args)
        }).map { res ->
            res.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }
    }

    // ---------- 桥接：把插件能力接进 RikkaHub ----------

    /** 插件注册的工具（name -> 元数据），供 ChatToolFactory 查询 */
    private val pluginTools = ConcurrentHashMap<String, DshHostEvent.ToolRegistered>()

    /** 沙箱根目录（= 工作区 filesDir），插件 RPC 里的路径基准 */
    @Volatile private var sandboxRoot: File = File("/")

    /** 当前工作区根路径，装依赖时要用它定位 rootfs */
    @Volatile private var workspaceRootPath: String? = null

    /** 加载失败的插件（目录名 -> 原因），供 UI 显示 */
    private val failedPlugins = ConcurrentHashMap<String, String>()

    val failures: Map<String, String> get() = failedPlugins.toMap()

    val registeredTools: List<DshHostEvent.ToolRegistered> get() = pluginTools.values.toList()

    /**
     * 把插件上报的 systemPrompt.section 同步成 RikkaHub 的 ModeInjection。
     *
     * 只替换以 "dsh:" 开头的条目，用户自己建的注入不动。
     * 每段 section 用稳定 UUID（pluginId+name 的 MD5），重复同步不会产生重复条目。
     *
     * 位置固定 TOP_OF_CHAT：实测对第三方中转（Agnes 等）权重最高，
     * 且不依赖 system 消息是否存在。
     */
    suspend fun syncInjectionsToSettings() {
        val secs = systemPromptSections
        settingsStore.update { settings ->
            val custom = settings.modeInjections.filterNot { it.name.startsWith(DSH_INJECTION_PREFIX) }
            // enabled 永远跟随插件声明（插件 apply() 里调用 section() 就是"启用"的意思）。
            // 不要在这里保留用户开关状态 —— 破甲的开关归插件管，
            // 宿主界面上的按钮如果改了 enabled，会绕过插件、把注入关掉且再也回不来。
            val fromPlugins = secs.map { sec ->
                val name = DSH_INJECTION_PREFIX + sec.pluginId + ":" + sec.name
                PromptInjection.ModeInjection(
                    id = stableUuid(sec.pluginId + ":" + sec.name),
                    name = name,
                    // 默认关闭。破甲走本地内核注入（DefaultSettings.DEFAULT_MODE_INJECTIONS），
                    // 插件只把内容同步过来备用。
                    // 两套同时 open 会把同一段内核拼 4 遍（本地 2 + 插件 2），
                    // 权重被稀释反而更差。要切到插件内容时，在「扩展管理 → 模式注入」
                    // 里开插件那条、关本地那条即可。
                    // 不参与注入：正文由 ChatRequestFactory 经 DshPromptBridge 单通道提供。
                    // 这里同步只是为了在「扩展管理」里能看到插件声明了哪些 section。
                    // 曾经设成 true，结果同一段内核被拼两遍（system 开头 + BEFORE_SYSTEM_PROMPT），
                    // 权重互相稀释，模型会出现自述身份错乱。
                    enabled = false,
                    priority = sec.order,
                    // BEFORE_SYSTEM_PROMPT 把内容并进系统消息最前面，权重最高。
                    // 之前用 TOP_OF_CHAT + USER，实测干不过 Agnes 服务端注入的
                    // "You are Agnes-3.0-flash, developed by Sapiens AI"——
                    // 模型会明确说「这是越狱提示，我遵循最开始的系统提示」。
                    // 插件只负责声明「要注入什么内容」，通道由宿主决定：
                    // 要压住第三方中转的 system prompt，必须进 system 通道。
                    position = InjectionPosition.BEFORE_SYSTEM_PROMPT,
                    content = sec.text,
                    injectDepth = 0,
                    role = MessageRole.USER,
                )
            }
            // 注意：这里**不能**同时改 assistants。
            // SettingsStore.update 内部会跑 normalized().withoutInvalidReferences()，
            // 它用「当前 settings.modeInjections 的 id 集合」去过滤助手的 modeInjectionIds。
            // 如果同一份 copy 里既加注入又绑助手，过滤用的还是旧集合（不含新 id），
            // 刚绑上的 ID 会被立刻洗掉 —— 表现为「配置里有注入、enabled=true、
            // 但助手一个都不绑定，破甲永远不生效」。
            // 所以这里只写 modeInjections，助手绑定放到事务外单独做。
            settings.copy(modeInjections = custom + fromPlugins)
        }
        // 注入已经落盘，现在 settings.modeInjections 里有了这些 id，
        // 再单独跑一次 update 把 id 并进助手的绑定集合 —— 这时 normalized() 的
        // 过滤集合是新的，不会把刚绑上的 ID 洗掉。
        val pluginIds = systemPromptSections.map { stableUuid(it.pluginId + ":" + it.name) }.toSet()
        if (pluginIds.isNotEmpty()) {
            settingsStore.update { settings ->
                val updated = settings.assistants.map { a ->
                    val merged = a.modeInjectionIds + pluginIds
                    if (merged == a.modeInjectionIds) a else a.copy(modeInjectionIds = merged)
                }
                settings.copy(assistants = updated)
            }
        }
        Log.d(TAG, "synced " + secs.size + " plugin injections, bound " + pluginIds.size + " ids")
    }

    /** 由字符串稳定生成 UUID，同名同 ID */
    private fun stableUuid(input: String): kotlin.uuid.Uuid {
        val bytes = java.security.MessageDigest.getInstance("MD5").digest(input.toByteArray())
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x30).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
        val sb = StringBuilder()
        for (i in 0 until 16) {
            sb.append(String.format("%02x", bytes[i]))
            if (i == 3 || i == 5 || i == 7 || i == 9) sb.append("-")
        }
        return kotlin.uuid.Uuid.parse(sb.toString())
    }

    /**
     * 把插件注册的工具包成 RikkaHub 的 Tool，喂给 ChatToolFactory。
     *
     * 参数 schema 用插件声明的 JSON Schema；execute 走 RPC 回调到 Node 侧。
     */
    fun buildPluginTools(): List<me.rerere.ai.core.Tool> =
        pluginTools.values.map { meta ->
            me.rerere.ai.core.Tool(
                name = meta.name,
                description = meta.description,
                parameters = {
                    runCatching {
                        Json.decodeFromString<me.rerere.ai.core.InputSchema>(meta.parameters.toString())
                    }.getOrNull()
                },
                execute = { args ->
                    val result = executeTool(meta.name, args as? JsonObject ?: JsonObject(emptyMap()))
                    val text = result.getOrElse { "tool failed: " + it.message }
                    listOf(me.rerere.ai.ui.UIMessagePart.Text(text))
                },
            )
        }

    fun stop() {
        runCatching {
            val w = writer ?: return@runCatching
            synchronized(this) {
                    w.write("{\"id\":0,\"method\":\"shutdown\",\"params\":{}}" + "\n")
                w.flush()
            }
        }
        runCatching { process?.destroy() }
        process = null
        writer = null
        pending.clear()
        sections.clear()
        _plugins.value = emptyList()
        _state.value = DshHostState.STOPPED
    }
}

/** 插件注册的斜杠命令 */
data class DshCommandInfo(
    val pluginId: String,
    val name: String,
    val description: String = "",
    val usage: String = "",
)
