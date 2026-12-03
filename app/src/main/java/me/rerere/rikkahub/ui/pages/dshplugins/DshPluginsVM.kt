package me.rerere.rikkahub.ui.pages.dshplugins

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.dsh.DshHostState
import me.rerere.rikkahub.data.dsh.DshPluginHost
import me.rerere.rikkahub.data.dsh.DshPluginInfo
import me.rerere.rikkahub.data.dsh.catalog.CatalogMeta
import me.rerere.rikkahub.data.dsh.catalog.CatalogPlugin
import me.rerere.rikkahub.data.dsh.catalog.CatalogText
import me.rerere.rikkahub.data.dsh.catalog.DshCatalogRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.workspace.WorkspaceManager

private const val TAG = "DshPluginsVM"

/** 市场里的一条插件（已在目录里的） */
data class MarketEntry(
    val plugin: CatalogPlugin,
    val installed: Boolean = false,
    /** 从 npm 字段与 install 命令预判的兼容性（不需要真的下载） */
    val engineHint: Boolean = false,
)


/** 安装状态筛选 */
enum class InstallFilter(val label: String) {
    ALL("全部"),
    INSTALLED("已安装"),
    NOT_INSTALLED("未安装"),
}

/** 排序方式 */
enum class SortBy(val label: String) {
    STARS("按星数"),
    NAME("按名称"),
    UPDATED("按收录时间"),
    VERSION("按版本"),
}

/** 所有可选的能力标签（从目录里统计一次） */
private val ALL_CAPABILITIES = listOf(
    "shell", "fs-read", "fs-write", "network", "env",
    "browser", "vision", "audio", "gpu", "mcp",
)

data class DshPluginsUiState(
    val hostState: DshHostState = DshHostState.STOPPED,
    /** 已加载到宿主里的插件 */
    val installed: List<DshPluginInfo> = emptyList(),
    /** 目录是否已下载 */
    val hasCatalog: Boolean = false,
    /** 目录版本 */
    val catalogVersion: String = "",
    val catalogCount: Int = 0,
    /** 远端是否有新目录 */
    val catalogUpdateAvailable: Boolean = false,
    /** 当前列表（已按搜索/分类过滤） */
    val entries: List<MarketEntry> = emptyList(),
    val hideEngineRisky: Boolean = false,
    /** 全部插件（过滤前），用于本地筛选 */
    val allPlugins: List<CatalogPlugin> = emptyList(),
    val categories: Map<String, CatalogText> = emptyMap(),
    /** 当前选中的分类，空串表示全部 */
    val selectedCategory: String = "",
    val keyword: String = "",
    /** 安装状态筛选 */
    val installFilter: InstallFilter = InstallFilter.ALL,
    /** 星数下限 */
    val minStars: Int = 0,
    /** 能力标签筛选，空集表示不限 */
    val capabilityFilter: Set<String> = emptySet(),
    /** 排序方式 */
    val sortBy: SortBy = SortBy.STARS,
    /** 当前打开的详情页插件（市场的），null 表示未打开 */
    val detailPlugin: CatalogPlugin? = null,
    /** 当前打开的已装插件面板，null 表示未打开。与 detailPlugin 互斥 */
    val panelPluginId: String? = null,
    /** 顶层 Tab：0=信息（宿主/已装/目录/市场），1=插件（看已装插件的面板） */
    val topTab: Int = 0,
    /** 插件 Tab 里选中的插件；空串表示用第一个已装插件 */
    val activePluginId: String = "",
    /** 批量安装选中的插件 id */
    val selectedIds: Set<String> = emptySet(),
    /** 批量安装进度 (已完成, 总数) */
    val batchProgress: Pair<Int, Int>? = null,
    val busy: Boolean = false,
    val progress: String? = null,
    val error: String? = null,
    val commands: List<me.rerere.rikkahub.data.dsh.DshCommandInfo> = emptyList(),
)

/**
 * DSH 插件管理页的 ViewModel。
 *
 * 数据源：npm 上的 dsh-plugin-catalog 包（13281 条），下载后缓到本地。
 * 支持：搜索、分类筛选、目录更新、单插件安装/卸载。
 */
@androidx.annotation.Keep
class DshPluginsVM(
    private val host: DshPluginHost,
    private val catalog: DshCatalogRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val workspaceManager: WorkspaceManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DshPluginsUiState())
    val uiState: StateFlow<DshPluginsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            host.state.collect { st -> _uiState.value = _uiState.value.copy(hostState = st) }
        }
        viewModelScope.launch {
            host.plugins.collect { list -> _uiState.value = _uiState.value.copy(installed = list) }
        }
        viewModelScope.launch {
            host.commands.collect { list -> _uiState.value = _uiState.value.copy(commands = list) }
        }
        bootstrap()
    }

    /** 运行插件命令，返回结果文本 */
    suspend fun runCommand(name: String, args: String): String =
        host.runCommand(name, args).getOrElse { e -> "运行失败：" + (e.message ?: "") }

    private fun bootstrap() {
        viewModelScope.launch {
            // 读本地缓存
            val meta = catalog.readMeta()
            if (catalog.hasCache() && meta != null) {
                _uiState.value = _uiState.value.copy(
                    hasCatalog = true,
                    catalogVersion = meta.version,
                    catalogCount = meta.count,
                )
                loadCatalogIntoMemory()
                // 后台查有没有新版
                checkCatalogUpdate(silent = true)
            }
        }
    }

    /** 把本地目录读进内存并建立初始列表 */
    private suspend fun loadCatalogIntoMemory() {
        val r = catalog.loadCatalog()
        r.onSuccess { root ->
            _uiState.value = _uiState.value.copy(
                allPlugins = root.plugins,
                categories = root.categories,
                catalogCount = root.plugins.size,
            )
            applyFilter()
        }.onFailure {
            Log.e(TAG, "loadCatalog failed", it)
            _uiState.value = _uiState.value.copy(error = "读取目录失败: " + it.message)
        }
    }

    /** 按关键词、分类、安装状态、星数、能力、排序综合过滤 */
    private fun applyFilter() {
        val s = _uiState.value
        val kw = s.keyword.trim().lowercase()
        val cat = s.selectedCategory
        val installedNames = s.installed.map { it.name }.toSet()
        val installedDirs = s.installed.map { it.id }.toSet()

        fun isInstalled(p: CatalogPlugin): Boolean =
            p.name in installedNames || p.id in installedDirs ||
                p.name.substringAfterLast("/") in installedNames

        var list = s.allPlugins.filter { p ->
            // 分类
            (cat.isEmpty() || p.category == cat) &&
                // 关键词
                (kw.isEmpty() ||
                    p.name.lowercase().contains(kw) ||
                    p.owner.lowercase().contains(kw) ||
                    p.description.zh.lowercase().contains(kw) ||
                    p.description.en.lowercase().contains(kw)) &&
                // 安装状态
                when (s.installFilter) {
                    InstallFilter.ALL -> true
                    InstallFilter.INSTALLED -> isInstalled(p)
                    InstallFilter.NOT_INSTALLED -> !isInstalled(p)
                } &&
                // 星数
                (p.stars ?: 0) >= s.minStars &&
                // 能力（要求全部命中）
                (s.capabilityFilter.isEmpty() || s.capabilityFilter.all { it in p.capabilities }) &&
                // 隐藏「需引擎 · 功能受限」的插件
                (!s.hideEngineRisky || !(
                    me.rerere.rikkahub.data.dsh.DshEngineRisk.isRisky(p.name) ||
                        me.rerere.rikkahub.data.dsh.DshEngineRisk.heuristic(p.capabilities)
                    ))
        }

        // 排序
        list = when (s.sortBy) {
            SortBy.STARS -> list.sortedByDescending { it.stars ?: 0 }
            SortBy.NAME -> list.sortedBy { it.name.lowercase() }
            SortBy.UPDATED -> list.sortedByDescending { /* 目录里没有时间字段，用 owner 稳定排序 */ it.owner }
            SortBy.VERSION -> list.sortedByDescending { it.version ?: "" }
        }

        val shown = list.take(500)
        _uiState.value = s.copy(
            entries = shown.map { MarketEntry(it, isInstalled(it)) },
        )
    }

    // ---------- 筛选操作 ----------

    fun onHideEngineRiskyChange(hide: Boolean) {
        _uiState.value = _uiState.value.copy(hideEngineRisky = hide)
        applyFilter()
    }

    /** 拉插件的 package.json 现算依赖，结果写进 DshEngineRisk 后刷新列表 */
    fun probeDependency(plugin: me.rerere.rikkahub.data.dsh.catalog.CatalogPlugin) {
        viewModelScope.launch {
            me.rerere.rikkahub.data.dsh.catalog.DshDependencyProbe.probe(plugin)
            applyFilter()
        }
    }

    fun onInstallFilterChange(f: InstallFilter) {
        _uiState.value = _uiState.value.copy(installFilter = f)
        applyFilter()
    }

    fun onMinStarsChange(n: Int) {
        _uiState.value = _uiState.value.copy(minStars = n)
        applyFilter()
    }

    fun onToggleCapability(cap: String) {
        val cur = _uiState.value.capabilityFilter
        val next = if (cap in cur) cur - cap else cur + cap
        _uiState.value = _uiState.value.copy(capabilityFilter = next)
        applyFilter()
    }

    fun onSortChange(sb: SortBy) {
        _uiState.value = _uiState.value.copy(sortBy = sb)
        applyFilter()
    }

    fun openDetail(p: CatalogPlugin) {
        Log.d("DshPluginsVM", "openDetail: " + p.name)
        _uiState.value = _uiState.value.copy(detailPlugin = p)
    }

    fun closeDetail() {
        _uiState.value = _uiState.value.copy(detailPlugin = null)
    }

    // ---------- 批量安装 ----------

    fun toggleSelection(plugin: CatalogPlugin) {
        val cur = _uiState.value.selectedIds
        val next = if (plugin.id in cur) cur - plugin.id else cur + plugin.id
        _uiState.value = _uiState.value.copy(selectedIds = next)
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedIds = emptySet())
    }

    fun selectAllVisible() {
        _uiState.value = _uiState.value.copy(selectedIds = _uiState.value.entries.map { it.plugin.id }.toSet())
    }

    /**
     * 批量安装选中的插件。
     *
     * 用协程并发装（每个安装内部又会分块并行下 zip），
     * 实测同时装 3-4 个能把带宽吃满。
     */
    fun installSelected() {
        val ids = _uiState.value.selectedIds
        if (ids.isEmpty()) return
        val targets = _uiState.value.allPlugins.filter { it.id in ids }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                busy = true,
                batchProgress = 0 to targets.size,
                error = null,
            )

            val ws = withContext(Dispatchers.IO) {
                workspaceRepository.listFlow().first().firstOrNull { it.type == "LOCAL" }
            }
            if (ws == null || ws.shellStatus != "READY") {
                _uiState.value = _uiState.value.copy(busy = false, batchProgress = null, error = "工作区未就绪")
                return@launch
            }

            val done = java.util.concurrent.atomic.AtomicInteger(0)
            val failed = java.util.Collections.synchronizedList(mutableListOf<String>())
            val sem = kotlinx.coroutines.sync.Semaphore(3)   // 同时装 3 个

            coroutineScope {
                targets.map { plugin ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            runCatching {
                                val dir = DshPluginMarketCompat.install(plugin, ws.root, workspaceManager)
                                host.loadPlugin(plugin.name, dir).getOrThrow()
                            }.onFailure {
                                Log.e(TAG, "batch install failed: " + plugin.name, it)
                                failed.add(plugin.name)
                            }
                            val n = done.incrementAndGet()
                            _uiState.value = _uiState.value.copy(batchProgress = n to targets.size)
                        }
                    }
                }.awaitAll()
            }

            _uiState.value = _uiState.value.copy(
                busy = false,
                batchProgress = null,
                selectedIds = emptySet(),
                error = if (failed.isEmpty()) null else ("失败 " + failed.size + " 个: " + failed.take(3).joinToString()),
            )
            applyFilter()
        }
    }

    fun onClearFilters() {
        _uiState.value = _uiState.value.copy(
            keyword = "",
            selectedCategory = "",
            installFilter = InstallFilter.ALL,
            minStars = 0,
            capabilityFilter = emptySet(),
            sortBy = SortBy.STARS,
        )
        applyFilter()
    }

    /** 当前是否启用了任何筛选（用于 UI 显示「清空」按钮） */
    val hasActiveFilters: Boolean
        get() = _uiState.value.let {
            it.keyword.isNotBlank() || it.selectedCategory.isNotEmpty() ||
                it.installFilter != InstallFilter.ALL || it.minStars > 0 ||
                it.capabilityFilter.isNotEmpty() || it.sortBy != SortBy.STARS
        }

    // ---------- 用户操作 ----------

    fun onKeywordChange(kw: String) {
        _uiState.value = _uiState.value.copy(keyword = kw)
        applyFilter()
    }

    fun onCategoryChange(cat: String) {
        _uiState.value = _uiState.value.copy(selectedCategory = cat)
        applyFilter()
    }

    /** 下载/更新目录 */
    fun downloadCatalog() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true, progress = null, error = null)
            val r = catalog.downloadCatalog { p ->
                _uiState.value = _uiState.value.copy(progress = p)
            }
            r.onSuccess { meta ->
                _uiState.value = _uiState.value.copy(
                    busy = false,
                    progress = null,
                    hasCatalog = true,
                    catalogVersion = meta.version,
                    catalogCount = meta.count,
                    catalogUpdateAvailable = false,
                )
                loadCatalogIntoMemory()
            }.onFailure { e ->
                Log.e(TAG, "downloadCatalog failed", e)
                _uiState.value = _uiState.value.copy(
                    busy = false,
                    progress = null,
                    error = "下载目录失败: " + e.message,
                )
            }
        }
    }

    /** 检查目录是否有新版 */
    fun checkCatalogUpdate(silent: Boolean = false) {
        viewModelScope.launch {
            catalog.checkUpdate().onSuccess { (hasUpdate, remote) ->
                _uiState.value = _uiState.value.copy(catalogUpdateAvailable = hasUpdate)
                if (hasUpdate && !silent) {
                    _uiState.value = _uiState.value.copy(
                        error = "目录有新版本 " + remote + "，点「更新目录」下载",
                    )
                }
            }.onFailure {
                if (!silent) {
                    _uiState.value = _uiState.value.copy(error = "检查更新失败: " + it.message)
                }
            }
        }
    }

    /** 安装目录里的插件 */
    fun install(plugin: CatalogPlugin) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true, progress = "正在安装 " + plugin.name, error = null)
            runCatching {
                val ws = withContext(Dispatchers.IO) {
                    workspaceRepository.listFlow().first().firstOrNull { it.type == "LOCAL" }
                } ?: error("没有本地工作区")
                // 下载/解压插件只需要文件系统，不依赖 rootfs；没有 rootfs 时也能先装好，
                // 等用户下载 rootfs 后再由 host 加载。
                if (ws.shellStatus != "READY") Log.w(TAG, "rootfs 未就绪，插件先落盘，host 加载可能失败")

                // 装新版本前清掉同源旧插件：目录名带版本号（xxx-1.0.0 vs xxx），
                // 不清理会两个插件同时注入提示词，内核被拼两遍、权重互相稀释。
                withContext(Dispatchers.IO) {
                    val base = plugin.name.split("-").take(2).joinToString("-")
                    val root = me.rerere.rikkahub.ui.pages.dshplugins.DshSandboxPaths.pluginsRoot
                    root?.listFiles()
                        ?.filter { it.isDirectory && it.name != plugin.name && it.name.startsWith(base) }
                        ?.forEach { stale ->
                            runCatching { host.unloadPlugin(stale.name) }
                            val gone = runCatching { stale.deleteRecursively() }.getOrDefault(false)
                            Log.d(TAG, "stale plugin " + stale.name + " removed=" + gone)
                        }
                }
                val dir = withContext(Dispatchers.IO) {
                    DshPluginMarketCompat.install(plugin, ws.root, workspaceManager)
                }
                // 插件文件已经落盘；宿主没启动时不必让整个安装失败
                val loaded = runCatching { host.loadPlugin(plugin.name, dir).getOrThrow() }
                _uiState.value = _uiState.value.copy(
                    busy = false,
                    progress = null,
                    error = if (loaded.isSuccess) null
                    else "插件已下载，但宿主未启动（点「启动插件宿主」后重启 App 生效）",
                )
                applyFilter()
            }.onFailure { e ->
                Log.e(TAG, "install failed", e)
                _uiState.value = _uiState.value.copy(
                    busy = false,
                    progress = null,
                    error = "安装失败: " + e.message,
                )
            }
        }
    }

    /**
     * 按用户填的地址安装插件包（.tgz）。
     *
     * 仓库和 APK 都不携带任何提示词内容；插件包由用户自行指定来源
     * （GitHub Release 附件、镜像站都行）。目录名取 URL 末段。
     */
    fun installFromUrl(url: String) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http")) {
            _uiState.value = _uiState.value.copy(error = "请填写 http(s) 开头的 .tgz 地址")
            return
        }
        val name = trimmed.substringAfterLast('/')
            .removeSuffix(".tgz").removeSuffix(".tar.gz")
            .ifBlank { "plugin" }
        install(
            CatalogPlugin(
                name = name,
                url = trimmed,
                install = "dsh plugin --profile web add -w \"" + trimmed + "\"",
            )
        )
    }

    /** 卸载 */
    fun uninstall(pluginId: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busy = true, error = null)
            host.unloadPlugin(pluginId)
                .onSuccess {
                    // 目录不删的话，下次启动 start() 会把插件重新扫回来
                    val removed = host.deletePluginDir(pluginId)
                    _uiState.value = _uiState.value.copy(busy = false)
                    if (!removed) Log.w("DshPluginsVM", "plugin dir not removed: " + pluginId)
                }
                .onFailure { _uiState.value = _uiState.value.copy(busy = false, error = "卸载失败: " + it.message) }
        }
    }

    fun selectTopTab(index: Int) {
        _uiState.value = _uiState.value.copy(topTab = index)
    }

    fun selectPlugin(pluginId: String) {
        _uiState.value = _uiState.value.copy(activePluginId = pluginId)
    }

    /** 打开某个已装插件的行为面板 */
    fun openPanel(pluginId: String) {
        _uiState.value = _uiState.value.copy(panelPluginId = pluginId, detailPlugin = null)
    }

    /** 关闭已装插件面板 */
    fun closePanel() {
        _uiState.value = _uiState.value.copy(panelPluginId = null)
    }

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(error = null)
    }
}
