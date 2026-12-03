package me.rerere.rikkahub.ui.pages.dshplugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import me.rerere.rikkahub.data.dsh.DshHostManager

/** 本地 DSH 宿主开关：默认不启动（省电），需要插件服务端能力时手动开。 */
@Composable
fun HostControlRow(modifier: Modifier = Modifier) {
    val state by DshHostManager.state.collectAsState()
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "本地宿主：" + state.phase + if (state.url != null) "（已连通）" else "",
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = {
            if (state.phase == "running") {
                DshHostManager.reset()
            } else {
                DshHostManager.start()
            }
        }) { Text(if (state.phase == "running") "停止" else "启动插件宿主") }
    }
}
