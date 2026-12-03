package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.File02
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import org.koin.compose.koinInject
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import java.io.File

/**
 * 消息下方的「本轮改动」卡片 —— 对齐 dshgo：
 *
 *   改动了 N 个文件
 *   📄 文件名            新建   +5
 *   查看改动                        >
 *
 * 点卡片任意位置进「本轮改动」全屏 diff 页（行号 + 绿加红删）。
 */
@Composable
internal fun EditedFilesList(
    parts: List<UIMessagePart>,
    assistant: Assistant?,
) {
    // 解析失败就当没有改动，别让一条消息炸掉整个聊天页
    val changes = remember(parts) { runCatching { buildFileChanges(parts) }.getOrDefault(emptyList()) }
    if (changes.isEmpty()) return

    var showDiff by remember { mutableStateOf(false) }
    var previewFile by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val workspaceRepository: WorkspaceRepository = koinInject()
    val workspaceId = assistant?.workspaceId?.toString()
    val totalAdded = changes.sumOf { it.added }

    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(14.dp),
        onClick = { showDiff = true },
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = HugeIcons.File02,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    "改动了 " + changes.size + " 个文件",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
                Text(
                    "+" + totalAdded,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Column(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                changes.take(6).forEach { change ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = HugeIcons.File02,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            change.path.substringAfterLast('/'),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 8.dp).weight(1f),
                        )
                        Text(
                            when (change.status) {
                                FileChange.Status.New -> "新建"
                                FileChange.Status.Modified -> "修改"
                                FileChange.Status.Deleted -> "删除"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (change.status == FileChange.Status.Deleted)
                                MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            buildString {
                                append("  +").append(change.added)
                                if (change.removed > 0) append("  -").append(change.removed)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (changes.size > 6) {
                    Text(
                        "还有 " + (changes.size - 6) + " 个文件…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                    )
                }
            }
            HorizontalDivider(Modifier.padding(top = 8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { showDiff = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "查看改动",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "复制路径",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable {
                            val all = changes.joinToString("\n") { it.path }
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("paths", all))
                        }
                        .padding(horizontal = 8.dp),
                )
                Text(">", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (showDiff) {
        FileDiffDialog(
            changes = changes,
            onDismiss = { showDiff = false },
            onOpenFile = { path ->
                val wid = workspaceId
                if (wid == null) {
                    showDiff = false
                } else {
                    scope.launch {
                        runCatching {
                            val dir = File(context.cacheDir, "workspace_preview").apply { mkdirs() }
                            val file = File(dir, path.substringAfterLast('/'))
                            file.outputStream().use { out ->
                                workspaceRepository.exportAbsoluteFile(wid, path, out)
                            }
                            previewFile = file.absolutePath
                        }
                    }
                }
            },
        )
    }

    previewFile?.let { pv ->
        FilePreviewDialog(url = pv, onDismiss = { previewFile = null })
    }
}
