package me.rerere.rikkahub.ui.pages.adb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.adb.AdbManager
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import org.koin.compose.koinInject

/**
 * ADB / 无线调试配对页。
 *
 * 使用流程：
 *   1. 用户到系统设置打开「开发者选项 → 无线调试」
 *   2. 点「使用配对码配对设备」，看到 6 位码和端口
 *   3. 在本页填入端口和配对码，点配对
 *   4. 配对成功后点连接，之后 adb_shell 工具就能用了
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdbSettingsPage() {
    val adb: AdbManager = koinInject()
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }

    var port by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("未连接") }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { connected = adb.isReady() }
        status = if (connected) "已连接" else "未连接"
    }

    fun run(fn: () -> Result<Unit>, okText: String) {
        scope.launch {
            busy = true
            val r = withContext(Dispatchers.IO) { runCatching { fn().getOrThrow() } }
            busy = false
            r.onSuccess {
                status = okText
                connected = adb.isReady()
                snackbar.showSnackbar(okText)
            }.onFailure { e ->
                status = "失败: " + (e.message ?: "未知错误")
                snackbar.showSnackbar(e.message ?: "操作失败")
            }
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("ADB 无线调试") },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                CardGroup(title = { Text("状态") }) {
                    item(
                        headlineContent = { Text(status) },
                        supportingContent = {
                            Text(
                                "配对一次后长期有效。无线调试关闭或重启手机后需要重连。",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        trailingContent = {
                            if (busy) CircularProgressIndicator()
                        },
                    )
                }
            }

            item {
                CardGroup(title = { Text("1. 配对") }) {
                    item(headlineContent = { Text("在系统设置里打开「开发者选项 → 无线调试」，点「使用配对码配对设备」") });
                    item(
                        headlineContent = {
                            OutlinedTextField(
                                value = port,
                                onValueChange = { if (it.all(Char::isDigit) && it.length <= 5) port = it },
                                label = { Text("配对端口（弹窗里显示的端口号）") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                        },
                    )
                    item(
                        headlineContent = {
                            OutlinedTextField(
                                value = code,
                                onValueChange = { if (it.all(Char::isDigit) && it.length <= 6) code = it },
                                label = { Text("6 位配对码") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                        },
                    )
                    item(
                        headlineContent = { Text("填入后点配对") },
                        trailingContent = {
                            Button(
                                onClick = {
                                    val p = port.toIntOrNull()
                                    if (p == null || code.length != 6) {
                                        scope.launch { snackbar.showSnackbar("请填正确的端口和 6 位配对码") }
                                    } else {
                                        run({ adb.pairWithCode(p, code) }, "配对成功")
                                    }
                                },
                                enabled = !busy && port.isNotBlank() && code.length == 6,
                            ) { Text("配对") }
                        },
                    )
                }
            }

            item {
                CardGroup(title = { Text("2. 连接") }) {
                    item(
                        headlineContent = { Text("配对成功后点这里建立连接") },
                        trailingContent = {
                            OutlinedButton(
                                onClick = { run({ adb.connectAndCheck() }, "已连接") },
                                enabled = !busy,
                            ) { Text(if (connected) "重连" else "连接") }
                        },
                    )
                    item(
                        headlineContent = { Text("忘记配对信息") },
                        supportingContent = { Text("清除本机保存的 ADB 密钥，下次需要重新配对", style = MaterialTheme.typography.bodySmall) },
                        trailingContent = {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { adb.forget() }
                                        connected = false
                                        status = "未连接"
                                        snackbar.showSnackbar("已清除配对信息")
                                    }
                                },
                                enabled = !busy,
                            ) { Text("清除") }
                        },
                    )
                }
            }

            item {
                Text(
                    "配对后 AI 就能通过 adb_shell 工具执行 pm / settings / am / dumpsys / input 等系统命令，" +
                        "相当于电脑上的 adb shell。这是 PRoot 沙箱做不到的部分。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item { Text("", modifier = Modifier.padding(bottom = 24.dp)) }
        }
    }
}