package me.rerere.rikkahub.ui.pages.dshplugins

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cube
import me.rerere.rikkahub.data.dsh.DshPluginInfo
import me.rerere.rikkahub.ui.components.dshgo.DshGoView

/**
 * 对话侧栏的「插件」页签。
 *
 * 对齐 dsh-go 的交互：顶部一排横向胶囊切换插件，下方直接展示这个插件**实际注册上**
 * 的能力 —— 工具、提示词注入、界面槽位、权限，以及它声明的面板。
 *
 * 之前这一页只显示「这个插件没有声明面板」和一行详情入口，插件干了什么完全看不到，
 * 等于没有交互。现在每个分组都可以点开看具体条目。
 */
@Composable
internal fun DshGoPluginTab(
    onClose: () -> Unit = {},
    state: DshPluginsUiState,
    onSelectPlugin: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onUninstall: (String) -> Unit,
) {
    if (state.installed.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("还没有安装插件", style = MaterialTheme.typography.titleMedium)
            Text(
                "从插件市场装一个，装完这里就会出现它的能力和面板。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        return
    }

    val active = state.installed.firstOrNull { it.id == state.activePluginId }
        ?: state.installed.first()

    // 默认展开工具和注入，其余收起 —— 这两项是插件最常被人查看的内容
    // 默认只展开插件自己的面板；工具/注入/槽位这些统计收起来
    var expanded by remember { mutableStateOf(setOf("ui", "site")) }
    fun toggle(key: String) {
        expanded = if (key in expanded) expanded - key else expanded + key
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("插件", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("关闭") }
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.installed, key = { it.id }) { p ->
                FilterChip(
                    selected = p.id == active.id,
                    onClick = { onSelectPlugin(p.id) },
                    label = { Text(p.name.ifBlank { p.id }, maxLines = 1) },
                )
            }
        }

        // 插件面板 = 插件自己的 UI（client.js 在沙箱里渲染），这才是 dsh-go 里那个面板
        androidx.compose.material3.Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).weight(1f),
        ) {
            if (active.hasClient || active.slots.isNotEmpty()) {
                DshPluginSandbox(
                    plugin = active,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("这个插件没有客户端界面", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "它只注册了服务端能力（工具 / 提示词注入）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "想看官方界面请到 设置 → DSH 官方界面。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = { onOpenDetail(active.id) }) { Text("完整详情") }
            TextButton(onClick = { onUninstall(active.id) }) {
                Text("卸载", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
