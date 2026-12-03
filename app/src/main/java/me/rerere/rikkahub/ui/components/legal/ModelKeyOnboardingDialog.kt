package me.rerere.rikkahub.ui.components.legal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

/**
 * 同意免责声明后的第二步引导：拿模型 Key + 说明本应用给模型的权限。
 */
@Composable
fun ModelKeyOnboardingDialog(onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("先配一个模型 Key") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("1. 打开 Agnes 控制台注册并登录（下方按钮可直接跳转）", style = MaterialTheme.typography.bodySmall)
                Text("2. 在控制台里创建 API Key 并复制", style = MaterialTheme.typography.bodySmall)
                Text("3. 回到本应用：设置 → 提供商 → Agnes → 把 Key 粘贴进「API Key」", style = MaterialTheme.typography.bodySmall)
                Text("4. 回到聊天页，顶部模型选 Agnes 3.0 Flash，即可开聊", style = MaterialTheme.typography.bodySmall)
                Text(" ", style = MaterialTheme.typography.bodySmall)
                Text("关于权限（请务必读完）", style = MaterialTheme.typography.titleSmall)
                Text(
                    "本应用默认给模型较高权限：可以读写工作区文件、执行命令行、修改本应用配置、调用插件与工具。" +
                        "也就是说模型的判断会直接作用到你的设备上，请只在你信任的模型和服务商下使用，重要数据先备份。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(" ", style = MaterialTheme.typography.bodySmall)
                Text("不会用就直接问 AI", style = MaterialTheme.typography.titleSmall)
                Text(
                    "本应用集成了使用文档与工具，遇到不会的地方（怎么换模型、怎么装插件、怎么调权限）直接在对话框里问就行，模型会一步步带你做。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                runCatching { uriHandler.openUri("https://agnes-ai.cn") }
            }) { Text("去获取 Key") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("我知道了") }
        },
    )
}
