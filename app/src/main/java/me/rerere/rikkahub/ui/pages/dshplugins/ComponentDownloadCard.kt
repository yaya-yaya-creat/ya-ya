package me.rerere.rikkahub.ui.pages.dshplugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import org.koin.compose.koinInject

/**
 * 默认 rootfs 源：Ubuntu 官方 base（公共 CA，无需自建镜像）。
 *
 * 注意这只是「系统本体」：不含 Node.js / npm / git。
 * 插件宿主与工作区脚本都依赖 Node，装完这套 base 后需要自行补齐运行时
 * （见卡片里的提示文字）。自用版则直接把预装好的 rootfs 打进 APK。
 */
const val DEFAULT_ROOTFS_URL =
    "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.3-base-arm64.tar.gz"

/**
 * 扩展组件（本地宿主 rootfs）按需下载。
 *
 * APK 里已经不再内置 113 MB 的 rootfs；需要本地 DSH 宿主时，
 * 在这里填一个直链下载安装即可（下载后落在工作区里，不占安装包）。
 */
@Composable
fun ComponentDownloadCard(modifier: Modifier = Modifier) {
    val repo: WorkspaceRepository = koinInject()
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(DEFAULT_ROOTFS_URL) }
    // 检查 APK 里是否已内置 rootfs：内置时无需下载
    val bundled = remember {
        runCatching {
            val ctx = org.koin.core.context.GlobalContext.get().get<android.content.Context>()
            !ctx.assets.list("rootfs").isNullOrEmpty()
        }.getOrDefault(false)
    }
    var status by remember {
        mutableStateOf(if (bundled) "已内置（约 113 MB），无需下载" else "未安装（APK 未内置 rootfs）")
    }
    var busy by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("扩展组件（按需下载）", style = MaterialTheme.typography.titleSmall)
            Text(
                "Linux 终端需要一份 rootfs。默认填的是 Ubuntu 官方 base（约 30 MB），" +
                    "它只有系统本体，**不含 Node.js / npm / git**。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "要完整跑起来（插件宿主、工作区脚本都要 Node）：\n" +
                    "· 直接在对话里跟 AI 说「帮我把工作区的 Node 环境装好」\n" +
                    "· 或自己在终端执行 apt update && apt install -y nodejs npm git\n" +
                    "· 或改用别人提供的、已预装运行时的 rootfs 直链",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(status, style = MaterialTheme.typography.bodySmall)
            if (bundled) {
                Text(
                    "需要更换其它发行版时才用下面的直链下载。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "内置的是已预装 Node.js / npm / git 的 Ubuntu 24.04，开箱即用；" +
                        "换成官方 base 之类的精简 rootfs 后需要自行补齐运行时。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("rootfs 直链（.tgz / .tar.gz）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    enabled = !busy && url.startsWith("http"),
                    onClick = {
                        busy = true
                        scope.launch {
                            val ws = runCatching { repo.listFlow().first().firstOrNull() }.getOrNull()
                            if (ws == null) {
                                status = "还没有工作区，先在设置里建一个"
                                busy = false
                                return@launch
                            }
                            status = "下载中…"
                            val ok = runCatching {
                                repo.installRootfs(ws.id, url) { p ->
                                    status = "进行中：" + p.stage
                                }
                            }.getOrDefault(false)
                            status = if (ok) "已安装 ✅（重启 App 生效）" else "安装失败，检查链接"
                            busy = false
                        }
                    },
                ) { Text(if (busy) "处理中…" else "下载安装") }
                if (DEFAULT_ROOTFS_URL.isNotBlank()) {
                    TextButton(onClick = { url = DEFAULT_ROOTFS_URL; status = "已填入默认源" }) { Text("默认源") }
                }
                TextButton(onClick = { url = ""; status = "已清空链接" }) { Text("清空") }
            }
        }
    }
}
