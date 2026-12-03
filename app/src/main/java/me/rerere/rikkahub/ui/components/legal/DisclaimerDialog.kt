package me.rerere.rikkahub.ui.components.legal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 首次启动的免责声明 / 用户协议。
 *
 * 位置与做法对齐市面应用：安装后第一次打开、主界面之上、全屏、不可点外部/返回关闭，
 * 必须点「同意并继续」才能用；点「不同意」直接退出应用。同意状态记在 SharedPreferences，
 * 只弹一次（清数据或换版本号 KEY 时会再弹）。
 */
@Composable
fun DisclaimerDialog(
    onAgree: () -> Unit,
    onDecline: () -> Unit,
) {
    Dialog(
        onDismissRequest = { /* 不允许点外部关闭 */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                Text("用户协议与免责声明", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "使用本应用前请完整阅读以下内容。点击「同意并继续」即表示你已阅读、理解并接受全部条款。",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
                )
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Section("一、非官方说明", "本应用为第三方个人开发的应用，非任何官方客户端。应用名称、图标、界面可能被修改，但与本应用开发者无关。")
                    Section("二、AI 生成内容的风险", "本应用仅提供与第三方大模型服务通信的客户端功能。模型输出的任何文字、图片、代码、建议均由其服务提供方生成，不构成本开发者的意见、承诺或保证。你需自行判断其准确性并对据此作出的任何行为负责。")
                    Section("三、第三方服务与费用", "使用本应用需要你自行配置模型服务（API Key、接口地址等）。相关账号、密钥、费用、服务条款、可用性均由对应服务商负责，与本应用开发者无关。因密钥泄露、额度损失、账号封禁产生的后果由你自行承担。")
                    Section("四、本地数据与隐私", "对话记录、配置、插件与文件默认保存在你的设备本地。本应用不上传、不收集你的对话内容（除非你主动配置的第三方服务在通信过程中接收）。卸载或清除数据将导致本地数据丢失，请自行备份。")
                    Section("五、功能风险提示", "本应用包含可执行命令行、运行插件、读写文件、控制系统能力等高级功能。这些功能可能修改或删除数据、产生网络请求、影响设备状态。请在了解风险的前提下使用，并对自己的操作负责。")
                    Section("六、禁止用途", "不得利用本应用从事违反所在地法律法规的活动，包括但不限于生成违法内容、侵害他人权益、攻击他人系统、传播恶意程序。")
                    Section("七、责任限制", "本应用按“现状”提供，不附带任何明示或默示担保。在法律允许的最大范围内，开发者不对因使用或无法使用本应用造成的任何直接或间接损失承担责任。")
                    Section("八、开源与许可", "本应用基于开源项目二次开发，遵循其上游许可证。相关源码、参考项目与许可证信息见「关于本应用」页面。")
                    Section("九、条款变更", "本条款可能随版本更新调整。继续使用即视为接受更新后的条款。")
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(onClick = onDecline, modifier = Modifier.weight(1f)) { Text("不同意并退出") }
                    Button(onClick = onAgree, modifier = Modifier.weight(1f)) { Text("同意并继续") }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, body: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodySmall)
    }
}
