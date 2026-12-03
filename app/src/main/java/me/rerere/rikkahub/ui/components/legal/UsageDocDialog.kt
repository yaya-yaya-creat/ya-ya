package me.rerere.rikkahub.ui.components.legal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 应用内使用文档（替换原来点了没反应的那一行）。 */
@Composable
fun UsageDocDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("使用文档") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Doc("一、配好模型", "设置 → 提供商 → 选择 Agnes / 其他中转 → 填 API Key 与 Base URL → 保存；回到聊天页顶部选择模型。支持多个 Key 与多个地址：地址在「多地址 / 多 Key」里选「用这个」，Key 自动轮换。")
                Doc("二、聊天与附件", "输入框上方可切换权限档（变更前确认 / 自主模式 / 完全访问）。点输入框左下角图标可加图片、文件；模型回复里的文件点一下就能预览，支持 PDF、Word、代码、图片与视频。")
                Doc("三、桌宠", "输入框上方的小猫会随状态变化：打字时坐起、思考时头顶冒点、待机时自己动。点它可以摸头。滚屏不会挡住列表。")
                Doc("四、权限", "完全访问 = 模型可读写文件、执行命令、改应用配置，不再逐次询问。仅在你信任模型时使用。")
                Doc("五、插件", "设置 → DSH 插件 → 市场安装。带「需引擎 · 功能受限」标注的插件只能部分生效。插件的面板按钮可以把内容填进输入框。")
                Doc("六、遇到问题", "先把「设置 → 日志」里的报错发出来；也可以直接在聊天里问模型，它能读应用配置并给出具体步骤。")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
    )
}

@Composable
private fun Doc(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodySmall)
    }
}
