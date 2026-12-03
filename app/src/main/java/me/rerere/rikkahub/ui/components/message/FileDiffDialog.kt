package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember

/** 一行 diff：'+' 新增 / '-' 删除 / ' ' 上下文 */
data class DiffLine(val marker: Char, val no: Int, val text: String)

/** 一个文件的改动 */
data class FileChange(
    val path: String,
    val status: Status,
    val lines: List<DiffLine>,
) {
    enum class Status { New, Modified, Deleted }
    val added: Int get() = lines.count { it.marker == '+' }
    val removed: Int get() = lines.count { it.marker == '-' }
}

/**
 * 从工具调用里还原「本轮改动」。
 * workspace_write_file: path + text（全部算新增）
 * workspace_edit_file : path + old_text(-) / new_text(+)
 */
/** 只认 JsonPrimitive：数组/对象一律当 null，一次强转不该崩掉整屏消息 */
private fun JsonElement?.safeString(): String? = (this as? JsonPrimitive)?.contentOrNull

fun buildFileChanges(parts: List<me.rerere.ai.ui.UIMessagePart>): List<FileChange> {
    val out = mutableListOf<FileChange>()
    parts.filterIsInstance<me.rerere.ai.ui.UIMessagePart.Tool>()
        .filter { it.isExecuted }
        .forEach { tool ->
            val json = tool.inputAsJson() as? JsonObject ?: return@forEach

            // 任何工具只要命令里出现 rm，就把它当作删除（workspace_shell / adb_shell / 未来新工具都覆盖）
            val cmdText = json["command"].safeString()
                ?: json["cmd"].safeString()
                ?: json["script"].safeString()
            if (!cmdText.isNullOrBlank() && cmdText.contains("rm ")) {
                Regex("""(?:^|[\s;&|])rm\s+((?:-[a-zA-Z]+\s+)*)([^&|;]+)""").findAll(cmdText).forEach { m ->
                    m.groupValues.getOrNull(2).orEmpty().split(" ").forEach { token ->
                        val t = token.trim().trim('"', '\'')
                        if (t.isNotBlank() && !t.startsWith("-") && t != "rm") {
                            out += FileChange(t, FileChange.Status.Deleted, emptyList())
                        }
                    }
                }
            }

            val path = json["path"].safeString() ?: return@forEach
            when (tool.toolName) {

                "workspace_write_file" -> {
                    val text = json["text"].safeString().orEmpty()
                    if (text.isEmpty()) return@forEach
                    val lines = text.lines().mapIndexed { i, l -> DiffLine('+', i + 1, l) }
                    out += FileChange(path, FileChange.Status.New, lines)
                }

                "workspace_edit_file" -> {
                    val oldText = json["old_text"].safeString().orEmpty()
                    val newText = json["new_text"].safeString().orEmpty()
                    val lines = mutableListOf<DiffLine>()
                    var no = 1
                    oldText.lines().forEach { lines += DiffLine('-', no++, it) }
                    newText.lines().forEach { lines += DiffLine('+', no++, it) }
                    out += FileChange(path, FileChange.Status.Modified, lines)
                }
            }
        }
    // 同一个文件多次改动合并
    return out.groupBy { it.path }.map { (path, list) ->
        val merged = list.flatMap { it.lines }
        FileChange(
            path = path,
            status = when {
                list.any { it.status == FileChange.Status.Deleted } -> FileChange.Status.Deleted
                list.all { it.status == FileChange.Status.New } -> FileChange.Status.New
                else -> FileChange.Status.Modified
            },
            lines = merged,
        )
    }
}

@Composable
fun FileDiffDialog(
    changes: List<FileChange>,
    onDismiss: () -> Unit,
    onOpenFile: ((String) -> Unit)? = null,
) {
    val totalAdded = changes.sumOf { it.added }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                val context = androidx.compose.ui.platform.LocalContext.current
                var onlyNew by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) { Text("←", fontSize = 18.sp) }
                    Column(Modifier.weight(1f)) {
                        Text("本轮改动", style = MaterialTheme.typography.titleMedium)
                        Text(
                            changes.size.toString() + " 个文件  +" + totalAdded,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 筛选：只看新建
                    Text(
                        if (onlyNew) "全部" else "只看新建",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { onlyNew = !onlyNew }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    // 复制全部路径
                    Text(
                        "复制路径",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable {
                                val all = changes.joinToString("\n") { it.path }
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                    as android.content.ClipboardManager
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("paths", all))
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
                HorizontalDivider()
                val shown = if (onlyNew) changes.filter { it.status == FileChange.Status.New } else changes
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown) { change ->
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    change.path.substringAfterLast('/'),
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable(enabled = onOpenFile != null) {
                                            onOpenFile?.invoke(change.path)
                                        },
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
                                    else MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "  +" + change.added +
                                        if (change.removed > 0) "  -" + change.removed else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                change.path,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                            )
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surfaceContainerLow,
                                        RoundedCornerShape(8.dp),
                                    )
                                    .horizontalScroll(rememberScrollState())
                                    .padding(vertical = 6.dp),
                            ) {
                                if (change.lines.isEmpty()) {
                                    Text(
                                        if (change.status == FileChange.Status.Deleted) "该文件已被删除"
                                        else "（无内容差异）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                                change.lines.forEach { line ->
                                    DiffRow(line)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffRow(line: DiffLine) {
    val bg = when (line.marker) {
        '+' -> Color(0x3322C55E)
        '-' -> Color(0x33EF4444)
        else -> Color.Transparent
    }
    Row(
        Modifier
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            line.no.toString().padStart(3),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(34.dp),
        )
        Text(
            if (line.marker == ' ') " " else line.marker.toString(),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = when (line.marker) {
                '+' -> Color(0xFF22C55E)
                '-' -> Color(0xFFEF4444)
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.width(12.dp),
        )
        Text(
            line.text,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            softWrap = false,
        )
    }
}
