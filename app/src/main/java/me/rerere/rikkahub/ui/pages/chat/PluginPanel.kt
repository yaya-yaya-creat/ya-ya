package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.pages.dshplugins.DshGoPluginTab
import me.rerere.rikkahub.ui.pages.dshplugins.DshPluginsVM
import org.koin.androidx.compose.koinViewModel

/**
 * 插件面板内容。外层仍由 ChatPage 的官方 ModalNavigationDrawer 承载，
 * 这里只负责「画什么」，不碰任何手势/滑动逻辑。
 */
@Composable
fun PluginPanel(
    conversation: Conversation,
    innerPadding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp),
    onClose: () -> Unit = {},
) {
    val vm: DshPluginsVM = koinViewModel()
    val state by vm.uiState.collectAsState()
    var tab by remember { mutableIntStateOf(0) }

    Surface(
        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(innerPadding)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("信息") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("插件") })
            }
            when (tab) {
                0 -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    InfoRow("会话", conversation.title.ifBlank { "新聊天" })
                    InfoRow("消息数", conversation.messageNodes.size.toString())
                    InfoRow("状态", if (conversation.messageNodes.isEmpty()) "空会话" else "进行中")
                    var pkgUrl by remember { androidx.compose.runtime.mutableStateOf("") }
                    androidx.compose.material3.OutlinedTextField(
                        value = pkgUrl,
                        onValueChange = { pkgUrl = it },
                        label = { Text("插件包地址（.tgz）") },
                        placeholder = { Text("https://…/plugin.tgz") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    androidx.compose.material3.Button(
                        onClick = { vm.installFromUrl(pkgUrl) },
                        enabled = !state.busy && pkgUrl.startsWith("http"),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (state.busy) (state.progress ?: "安装中…") else "安装插件") }
                    if (state.error != null) {
                        Text(state.error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    me.rerere.rikkahub.ui.pages.dshplugins.CapabilityCheckCard()
                    me.rerere.rikkahub.ui.pages.dshplugins.HostControlRow()
                    me.rerere.rikkahub.ui.pages.dshplugins.ComponentDownloadCard()
                }

                else -> DshGoPluginTab(
                    onClose = onClose,
                    state = state,
                    onSelectPlugin = vm::selectPlugin,
                    onOpenDetail = { id -> vm.openPanel(id) },
                    onUninstall = { id -> vm.uninstall(id) },
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
