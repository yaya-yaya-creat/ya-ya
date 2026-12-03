package me.rerere.rikkahub.ui.pages.dshplugins

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.dsh.DshCommandInfo

/**
 * 插件斜杠命令列表 + 运行对话框。
 *
 * 单独成文件：面板页很长，插进去容易弄坏括号；这里自成一体，
 * 页面里只需要一行调用。
 */
@Composable
fun DshPluginCommandsCard(
    commands: List<DshCommandInfo>,
    pluginId: String,
    onRun: suspend (DshCommandInfo, String) -> String,
) {
    val mine = commands.filter { it.pluginId == pluginId }
    if (mine.isEmpty()) return

    var target by remember { mutableStateOf<DshCommandInfo?>(null) }
    var args by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("插件命令（" + mine.size + "）", style = MaterialTheme.typography.titleSmall)
        mine.forEach { cmd ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("/" + cmd.name, style = MaterialTheme.typography.bodyLarge)
                    if (cmd.description.isNotBlank()) {
                        Text(
                            cmd.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AssistChip(
                    onClick = { target = cmd; args = ""; result = null },
                    label = { Text("运行") },
                )
            }
        }
    }

    target?.let { cmd ->
        AlertDialog(
            onDismissRequest = { target = null },
            title = { Text("/" + cmd.name) },
            text = {
                Column {
                    if (cmd.description.isNotBlank()) {
                        Text(cmd.description, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = args,
                        onValueChange = { args = it },
                        label = { Text("参数（可留空）") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val a = args
                    target = null
                    scope.launch { result = onRun(cmd, a) }
                }) { Text("运行") }
            },
            dismissButton = {
                TextButton(onClick = { target = null }) { Text("取消") }
            },
        )
    }

    result?.let { text ->
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text("执行结果") },
            text = {
                Text(
                    if (text.isBlank()) "（无输出）" else text,
                    fontFamily = FontFamily.Monospace,
                )
            },
            confirmButton = {
                TextButton(onClick = { result = null }) { Text("关闭") }
            },
        )
    }
}
