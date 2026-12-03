package me.rerere.rikkahub.ui.pages.dshplugins

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkahub.data.dsh.DshHostPhase
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cube
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel

/** 能力标签筛选按钮（取自目录里常见的能力值） */
private val CAPABILITY_FILTERS = listOf(
    "shell", "fs-read", "fs-write", "network", "env", "browser", "vision",
)

/**
 * DSH 插件管理页。
 *
 * 四个区块：
 *   1. 宿主状态
 *   2. 已安装
 *   3. 目录状态（版本 / 条目数 / 更新按钮）
 *   4. 市场（搜索 + 分类 + 列表）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DshPluginsPage() {
    val vm: DshPluginsVM = koinViewModel()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); vm.dismissMessage() }
    }

    // 打开已装插件面板时整个页面换成面板视图
    state.panelPluginId?.let { id ->
        DshPluginPanelPage(pluginId = id, onBack = { vm.closePanel() })
        return
    }

    // 有选中插件就整个页面换成详情视图
    state.detailPlugin?.let { p ->
        val installedNow = state.installed.any { it.name == p.name || it.id == p.id }
        DshPluginDetailPage(
            plugin = p,
            installed = installedNow,
            busy = state.busy,
            onInstall = { vm.install(p) },
            onUninstall = { vm.uninstall(p.name) },
            onBack = { vm.closeDetail() },
        )
        return
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("DSH 插件") },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(Modifier.fillMaxSize()) {
            // 两个 Tab 的布局对齐 dsh-go：上面「信息」看宿主/已装/市场，
            // 下面「插件」直接看每个插件自己声明的面板。
            TabRow(
                selectedTabIndex = state.topTab,
                modifier = Modifier.padding(top = innerPadding.calculateTopPadding()),
            ) {
                Tab(
                    selected = state.topTab == 0,
                    onClick = { vm.selectTopTab(0) },
                    text = { Text("信息") },
                )
                Tab(
                    selected = state.topTab == 1,
                    onClick = { vm.selectTopTab(1) },
                    text = { Text("插件") },
                )
            }
            when (state.topTab) {
                0 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
            // ---------- 宿主状态 ----------
            item {
                CardGroup(title = { Text("运行状态") }) {
                    item(
                        headlineContent = { Text("插件宿主") },
                        supportingContent = { Text(hostStateText(state)) },
                    )
                }
            }

            // ---------- 已安装 ----------
            if (state.installed.isNotEmpty()) {
                item { SectionTitle("已安装 (" + state.installed.size + ")") }
                items(state.installed, key = { it.id }) { p ->
                    CardGroup {
                        // 点整行进入插件面板 —— 装完必须能点开看到它到底做了什么，
                        // 否则「装了插件没显示面板」这种问题用户无从确认。
                        item(
                            onClick = { vm.openPanel(p.id) },
                            leadingContent = { CardGroupIcon(HugeIcons.Cube) },
                            headlineContent = { Text(p.name) },
                            supportingContent = {
                                val bits = buildList {
                                    if (p.version.isNotBlank()) add("v" + p.version)
                                    if (p.slots.isNotEmpty()) add(p.slots.size.toString() + " 个槽位")
                                    if (p.promptSections.isNotEmpty()) add(p.promptSections.size.toString() + " 段注入")
                                    if (p.tools.isNotEmpty()) add(p.tools.size.toString() + " 个工具")
                                    if (p.failure.isNotBlank()) add("加载失败")
                                }
                                Text(
                                    if (bits.isEmpty()) p.dir else bits.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { vm.uninstall(p.id) }, enabled = !state.busy) { Text("卸载") }
                                }
                            },
                        )
                    }
                }
            }

            // ---------- 目录状态 ----------
            item {
                CardGroup(title = { Text("插件目录") }) {
                    item(
                        headlineContent = {
                            Text(
                                if (state.hasCatalog)
                                    state.catalogCount.toString() + " 个插件 · v" + state.catalogVersion
                                else "尚未下载"
                            )
                        },
                        supportingContent = {
                            Text(
                                if (state.catalogUpdateAvailable) "有新版本可更新"
                                else if (state.hasCatalog) "已是最新"
                                else "点「下载目录」拉取 13281 个插件清单（约 19MB）",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        trailingContent = {
                            if (state.busy) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp))
                            } else {
                                Button(onClick = { vm.downloadCatalog() }) {
                                    Text(if (state.hasCatalog) "更新目录" else "下载目录")
                                }
                            }
                        },
                    )
                    if (state.progress != null) {
                        item(
                            headlineContent = {
                                Text(state.progress.orEmpty(), style = MaterialTheme.typography.bodySmall)
                            },
                        )
                    }
                }
            }

            // ---------- 市场 ----------
            if (state.hasCatalog) {
                item {
                    OutlinedTextField(
                        value = state.keyword,
                        onValueChange = vm::onKeywordChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("搜索插件（名称 / 作者 / 描述）") },
                        singleLine = true,
                    )
                }

                // 分类横向滚
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = state.selectedCategory.isEmpty(),
                                onClick = { vm.onCategoryChange("") },
                                label = { Text("全部") },
                            )
                        }
                        items(state.categories.keys.toList()) { key ->
                            FilterChip(
                                selected = state.selectedCategory == key,
                                onClick = { vm.onCategoryChange(key) },
                                label = {
                                    Text(state.categories[key]?.pick() ?: key, maxLines = 1)
                                },
                            )
                        }
                    }
                }

                // 安装状态
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(InstallFilter.values().toList()) { f ->
                            FilterChip(
                                selected = state.installFilter == f,
                                onClick = { vm.onInstallFilterChange(f) },
                                label = { Text(f.label) },
                            )
                        }
                    }
                }

                // 星数
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Text("星数≥", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp)) }
                        items(listOf(0, 5, 10, 50, 100)) { n ->
                            FilterChip(
                                selected = state.minStars == n,
                                onClick = { vm.onMinStarsChange(n) },
                                label = { Text(if (n == 0) "不限" else n.toString()) },
                            )
                        }
                    }
                }

                // 隐藏依赖引擎、装上只能部分生效的插件
                item {
                    FilterChip(
                        selected = state.hideEngineRisky,
                        onClick = { vm.onHideEngineRiskyChange(!state.hideEngineRisky) },
                        label = { Text("隐藏需引擎 · 功能受限") },
                    )
                }

                // 能力标签
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Text("能力", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp)) }
                        items(CAPABILITY_FILTERS) { cap ->
                            FilterChip(
                                selected = cap in state.capabilityFilter,
                                onClick = { vm.onToggleCapability(cap) },
                                label = { Text(cap) },
                            )
                        }
                    }
                }

                // 排序 + 清空
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { Text("排序", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp)) }
                            items(SortBy.values().toList()) { sb ->
                                FilterChip(
                                    selected = state.sortBy == sb,
                                    onClick = { vm.onSortChange(sb) },
                                    label = { Text(sb.label) },
                                )
                            }
                        }
                        OutlinedButton(onClick = { vm.onClearFilters() }) { Text("清空") }
                    }
                }

                // 批量操作栏
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (state.selectedIds.isEmpty()) "多选装" else "已选 " + state.selectedIds.size,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        OutlinedButton(onClick = { vm.selectAllVisible() }) { Text("全选本页") }
                        if (state.selectedIds.isNotEmpty()) {
                            Button(onClick = { vm.installSelected() }, enabled = !state.busy) {
                                val bp = state.batchProgress
                                Text(if (bp != null) "装中 " + bp.first + "/" + bp.second else "批量安装")
                            }
                            OutlinedButton(onClick = { vm.clearSelection() }) { Text("取消") }
                        }
                    }
                }

                item {
                    Text(
                        "共 " + state.entries.size + " 条结果" + if (state.entries.size >= 500) "（仅显示前 500）" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }

                items(state.entries, key = { it.plugin.id }) { entry ->
                    PluginRow(
                        entry = entry,
                        busy = state.busy,
                        selected = entry.plugin.id in state.selectedIds,
                        onToggleSelect = { vm.toggleSelection(entry.plugin) },
                        onInstall = { vm.install(entry.plugin) },
                        onClick = { vm.openDetail(entry.plugin) },
                    )
                }
            }

            item { Text("", modifier = Modifier.padding(bottom = 24.dp)) }
        }

                1 -> DshGoPluginTab(
                    state = state,
                    onSelectPlugin = vm::selectPlugin,
                    onOpenDetail = vm::openPanel,
                    onUninstall = vm::uninstall,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun PluginRow(
    entry: MarketEntry,
    busy: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onInstall: () -> Unit,
    onClick: () -> Unit,
) {
    val p = entry.plugin
    CardGroup {
        item(
            onClick = onClick,
            headlineContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val stars = p.stars ?: 0
                    if (stars > 0) {
                        Text(
                            "  ★" + stars,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (p.version != null) {
                        Text(
                            "  v" + p.version,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        p.description.pick(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (p.category.isNotBlank()) {
                            Tag(p.category)
                        }
                        p.capabilities.take(3).forEach { Tag(it) }
                        // 依赖 DSH 引擎的插件：装上也只能部分生效，提前标出来
                        val needsEngine = me.rerere.rikkahub.data.dsh.DshEngineRisk.isRisky(p.name) ||
                            me.rerere.rikkahub.data.dsh.DshEngineRisk.heuristic(p.capabilities)
                        if (needsEngine) {
                            Text(
                                "需引擎 · 功能受限",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Text(
                        p.owner,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            trailingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Checkbox(checked = selected, onCheckedChange = { onToggleSelect() })
                    if (entry.installed) {
                        Text("已装", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    } else {
                        OutlinedButton(onClick = onInstall, enabled = !busy) { Text("安装") }
                    }
                }
            },
        )
    }
}

@Composable
private fun Tag(text: String) {
    Box(
        modifier = Modifier
            .background(
                MaterialTheme.colorScheme.secondaryContainer,
                RoundedCornerShape(4.dp),
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

private fun hostStateText(state: DshPluginsUiState): String = when (state.hostState.phase) {
    DshHostPhase.RUNNING -> "运行中 · PID " + state.hostState.pid + " · Node v24"
    DshHostPhase.STARTING -> "启动中…"
    DshHostPhase.STOPPED -> "已停止"
    DshHostPhase.FAILED -> "失败: " + state.hostState.reason
}
