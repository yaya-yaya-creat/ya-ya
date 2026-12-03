package me.rerere.rikkahub.ui.pages.dshplugins

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private data class Cap(val name: String, val detail: String, val ok: Boolean, val open: (Context) -> Unit)

private fun capabilities(ctx: Context): List<Cap> {
    val a11y = Settings.Secure.getString(
        ctx.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    )?.contains("PhoneUseAccessibilityService") == true
    val storage = Environment.isExternalStorageManager()
    val overlay = Settings.canDrawOverlays(ctx)
    val shizuku = runCatching {
        ctx.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        true
    }.getOrDefault(false)
    return listOf(
        Cap("无障碍（phone_use）", if (a11y) "已开启，能看屏幕/点按/输入" else "未开启，模型无法操作手机", a11y) { c ->
            c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
        Cap("全盘文件（device_file）", if (storage) "已授权，可读写 /sdcard" else "未授权，只能读 App 目录", storage) { c ->
            c.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + c.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        },
        Cap("悬浮窗", if (overlay) "已授权" else "未授权，截图/悬浮工具受限", overlay) { c ->
            c.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + c.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        },
        Cap("Shizuku", if (shizuku) "已安装，可走 ADB 级操作" else "未安装，adb 类能力不可用", shizuku) { c ->
            c.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        },
    )
}

/** 手机能力自检：一眼看清 phone_use / 文件 / 悬浮窗 / Shizuku 哪些能用。 */
@Composable
fun CapabilityCheckCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val caps = remember(tick) { capabilities(ctx) }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("手机能力自检", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { tick++ }) { Text("刷新") }
            }
            caps.forEach { cap ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (cap.ok) "✅" else "❌")
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(cap.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            cap.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!cap.ok) TextButton(onClick = { cap.open(ctx) }) { Text("去开启") }
                }
            }
        }
    }
}
