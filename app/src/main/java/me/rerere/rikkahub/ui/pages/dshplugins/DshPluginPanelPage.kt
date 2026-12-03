package me.rerere.rikkahub.ui.pages.dshplugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.ui.UIMessage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CheckmarkBadge01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Circle
import me.rerere.hugeicons.stroke.Cpu
import me.rerere.hugeicons.stroke.Layout01
import me.rerere.hugeicons.stroke.Shield01
import me.rerere.hugeicons.stroke.SourceCode
import me.rerere.rikkahub.data.dsh.DshPluginInfo
import me.rerere.rikkahub.data.dsh.DshSlotInfo
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.dshgo.DshGoView
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel

/**
 * 单个插件的行为面板。
 *
 * 为什么要有这个页：插件装上之后，用户需要能看到它到底做了什么 ——
 * 注入了哪几段提示词、注册了哪些工具、往界面哪个槽位塞了东西、
 * 有没有加载失败。原来「已安装」只有一行名字加一个卸载按钮，
 * 等于装完什么都没法确认，也不知道该点哪里。
 *
 * 这里只展示**运行期真实注册上来的**内容（不是 package.json 里声明但没
 * 生效的），失败原因也显示出来，避免「装了但没反应」这种无从排查的状态。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DshPluginPanelPage(
    pluginId: String,
    onBack: () -> Unit = {},
) {
    val vm: DshPluginsVM = koinViewModel()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val plugin = state.installed.firstOrNull { it.id == pluginId }
    // 系统返回键：回到插件市场列表，而不是退出整个插件页面（原来会直接弹回设置页）
    androidx.activity.compose.BackHandler { onBack() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()


    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(plugin?.name ?: pluginId) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    ) { padding ->
        if (plugin == null) {
            Column(Modifier.padding(padding).padding(24.dp)) {
                Text("插件未加载（可能已卸载或宿主未启动）", style = MaterialTheme.typography.bodyMedium)
            }
            return@Scaffold
        }
        // dsh-go 风格：顶部一排胶囊当标签页，点哪个看哪个，而不是把所有面板竖着糊一屏
        val goPanels = plugin.goManifest?.contributes?.panels.orEmpty()
        val tabTitles = buildList {
            add("概览")
            goPanels.forEach { p -> add(p.title ?: p.id) }
            if (plugin.hasClient || plugin.slots.isNotEmpty()) add("界面")
            if (state.commands.isNotEmpty()) add("命令")
        }
        var selectedTab by remember(pluginId) { mutableStateOf(0) }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tabTitles.forEachIndexed { index, title ->
                        item(key = index) {
                            FilterChip(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                label = { Text(title) },
                            )
                        }
                    }
                }
            }

            when {
                selectedTab == 0 -> {
                    item { OverviewCard(plugin) }
                    if (plugin.slots.isNotEmpty()) item { SlotsCard(plugin.slots) }
                    if (plugin.promptSections.isNotEmpty()) item { PromptCard(plugin.promptSections) }
                    if (plugin.tools.isNotEmpty()) item { ToolsCard(plugin.tools) }
                    if (plugin.failure.isNotBlank()) item { FailureCard(plugin.failure) }
                    item { MetaCard(plugin) }
                }

                selectedTab <= goPanels.size -> {
                    val panel = goPanels[selectedTab - 1]
                    val view = plugin.goPanelViews[panel.id]
                    item(key = "gopanel:" + panel.id) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                if (view != null) {
                                    DshGoView(node = view, onAction = {})
                                } else {
                                    Text(
                                        "这个面板的视图要在运行时由插件产出，清单里没有内联。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                (plugin.hasClient || plugin.slots.isNotEmpty()) && selectedTab == goPanels.size + 1 -> {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            DshPluginSandbox(
                                plugin = plugin,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 520.dp),
                            )
                        }
                    }
                }

                else -> {
                    item {
                        DshPluginCommandsCard(
                            commands = state.commands,
                            pluginId = pluginId,
                            onRun = { cmd, args -> vm.runCommand(cmd.name, args) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewCard(p: DshPluginInfo) {
    CardGroup(title = { Text("概览") }) {
        item(
            leadingContent = {
                CardGroupIcon(
                    if (p.failure.isBlank()) HugeIcons.CheckmarkBadge01 else HugeIcons.Cancel01,
                    containerColor = if (p.failure.isBlank())
                        MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.errorContainer,
                    contentColor = if (p.failure.isBlank())
                        MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onErrorContainer,
                )
            },
            headlineContent = { Text(if (p.failure.isBlank()) "运行中" else "加载失败") },
            supportingContent = {
                Text(
                    p.description.ifBlank { p.id },
                    style = MaterialTheme.typography.bodySmall,
                )
            },
        )
        if (p.permissions.isNotBlank()) {
            item(
                leadingContent = { CardGroupIcon(HugeIcons.Shield01) },
                headlineContent = { Text("声明的能力") },
                supportingContent = { Text(p.permissions, style = MaterialTheme.typography.bodySmall) },
            )
        }
    }
}

@Composable
private fun SlotsCard(slots: List<DshSlotInfo>) {
    CardGroup(title = { Text("界面槽位 (" + slots.size + ")") }) {
        slots.forEach { slot ->
            item(
                leadingContent = { CardGroupIcon(HugeIcons.Layout01) },
                headlineContent = { Text(slot.slotName.ifBlank { "未命名槽位" }) },
                supportingContent = {
                    Text(
                        slot.id + " · order " + slot.order,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                },
            )
        }
    }
}

@Composable
private fun PromptCard(names: List<String>) {
    CardGroup(title = { Text("提示词注入 (" + names.size + ")") }) {
        names.forEach { name ->
            item(
                leadingContent = { CardGroupIcon(HugeIcons.SourceCode) },
                headlineContent = { Text(name) },
            )
        }
    }
}

@Composable
private fun ToolsCard(names: List<String>) {
    CardGroup(title = { Text("注册的工具 (" + names.size + ")") }) {
        names.forEach { name ->
            item(
                leadingContent = { CardGroupIcon(HugeIcons.Cpu) },
                headlineContent = { Text(name, fontFamily = FontFamily.Monospace) },
            )
        }
    }
}

@Composable
private fun FailureCard(reason: String) {
    CardGroup(title = { Text("加载失败") }) {
        item(
            leadingContent = { CardGroupIcon(HugeIcons.Cancel01) },
            headlineContent = { Text(reason, style = MaterialTheme.typography.bodySmall) },
        )
    }
}

@Composable
private fun MetaCard(p: DshPluginInfo) {
    CardGroup(title = { Text("元数据") }) {
        item(
            leadingContent = { CardGroupIcon(HugeIcons.Circle) },
            headlineContent = { Text("目录") },
            supportingContent = {
                Text(
                    p.dir,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            },
        )
        item(
            leadingContent = { CardGroupIcon(HugeIcons.Circle) },
            headlineContent = { Text("版本") },
            supportingContent = { Text(p.version.ifBlank { "未声明" }) },
        )
        item(
            leadingContent = { CardGroupIcon(HugeIcons.Circle) },
            headlineContent = { Text("客户端脚本") },
            supportingContent = {
                Text(if (p.hasClient) p.clientPath else "无（纯服务端插件）")
            },
        )
    }

}
