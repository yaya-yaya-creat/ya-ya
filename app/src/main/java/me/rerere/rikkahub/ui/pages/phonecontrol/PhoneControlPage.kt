package me.rerere.rikkahub.ui.pages.phonecontrol

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.BatteryCharging02
import me.rerere.hugeicons.stroke.CheckmarkBadge01
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.MobileNavigator01
import me.rerere.hugeicons.stroke.Notification02
import me.rerere.hugeicons.stroke.Settings02
import me.rerere.hugeicons.stroke.Shield01
import me.rerere.rikkahub.adb.AdbManager
import me.rerere.rikkahub.data.datastore.PhoneControlMode
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.phoneuse.isPhoneUseCheckedInSystem
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.openAccessibilitySettings
import me.rerere.rikkahub.utils.plus
import org.koin.compose.koinInject

/** Shizuku 授权请求码，取一个本页不冲突的值 */
private const val SHIZUKU_REQUEST_CODE = 4210

/**
 * 手机操控设置页。
 *
 * 四个区块，对应 Onvyra 那个页面：
 *   1. 选择操控模式（无线调试 / Root）
 *   2. 系统权限设置（无障碍 / 电池 / 通知）—— 一键跳系统页
 *   3. 操控状态（实时显示四项是否就绪）
 *   4. 授权设置（总开关 / 二次确认 / 预览小窗）
 *
 * 所有状态都是实时读的，不需要手动刷新。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneControlPage(
    settings: Settings,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val phoneUseManager: PhoneUseManager = koinInject()
    val adbManager: AdbManager = koinInject()

    // 无障碍服务是否在跑
    val serviceOn = phoneUseManager.controller.collectAsStateWithLifecycle().value != null
    // 系统里是否勾选了（勾了但没跑 = 被杀掉了）
    var checkedInSystem by remember { mutableStateOf(isPhoneUseCheckedInSystem(context)) }
    // 悬浮窗权限
    var overlayGranted by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    // adb 是否已连接
    var adbReady by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        checkedInSystem = isPhoneUseCheckedInSystem(context)
        overlayGranted = android.provider.Settings.canDrawOverlays(context)
        adbReady = withContext(Dispatchers.IO) { adbManager.isReady() }
    }

    val pc = settings.phoneControl

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("手机操控") },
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---------- 1. 操控模式 ----------
            item {
                SectionLabel("选择操控模式")
                CardGroup {
                    item(
                        onClick = {
                            onUpdateSettings { it.copy(phoneControl = it.phoneControl.copy(mode = PhoneControlMode.WIRELESS)) }
                        },
                        leadingContent = {
                            CardGroupIcon(HugeIcons.ComputerTerminal01, contentColor = MaterialTheme.colorScheme.onSurface)
                        },
                        headlineContent = { Text("无线调试模式") },
                        supportingContent = { Text("通过无线调试执行系统命令，不需要 root") },
                        trailingContent = {
                            if (pc.mode == PhoneControlMode.WIRELESS) {
                                Icon(HugeIcons.CheckmarkBadge01, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                    )
                    item(
                        onClick = {
                            onUpdateSettings { it.copy(phoneControl = it.phoneControl.copy(mode = PhoneControlMode.ROOT)) }
                        },
                        leadingContent = {
                            CardGroupIcon(HugeIcons.Shield01, contentColor = MaterialTheme.colorScheme.onSurface)
                        },
                        headlineContent = { Text("Root 模式") },
                        supportingContent = { Text("通过 su 提权，需要设备已 root") },
                        trailingContent = {
                            if (pc.mode == PhoneControlMode.ROOT) {
                                Icon(HugeIcons.CheckmarkBadge01, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                    )
                }
            }

            // ---------- 2. 系统权限设置 ----------
            item {
                SectionLabel("系统权限设置")
                CardGroup {
                    item(
                        onClick = {
                            context.openAccessibilitySettings()
                        },
                        leadingContent = { CardGroupIcon(HugeIcons.MobileNavigator01, contentColor = MaterialTheme.colorScheme.onSurface) },
                        headlineContent = { Text("打开系统无障碍设置") },
                        supportingContent = { Text("开启「Phone Use」才能读屏和点按") },
                    )
                    item(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        android.net.Uri.parse("package:" + context.packageName),
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }.onFailure {
                                scope.launch { snackbar.showSnackbar("无法打开电池优化设置") }
                            }
                        },
                        leadingContent = { CardGroupIcon(HugeIcons.BatteryCharging02, contentColor = MaterialTheme.colorScheme.onSurface) },
                        headlineContent = { Text("打开后台与电池设置") },
                        supportingContent = { Text("关闭电池优化，避免操控被系统中断") },
                    )
                    item(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }.onFailure {
                                scope.launch { snackbar.showSnackbar("无法打开通知设置") }
                            }
                        },
                        leadingContent = { CardGroupIcon(HugeIcons.Notification02, contentColor = MaterialTheme.colorScheme.onSurface) },
                        headlineContent = { Text("手机操控通知与待机保护") },
                        supportingContent = { Text("允许通知，操控时能看到进度") },
                    )
                    // 覆盖安装 APK 后系统会清掉无障碍授权，这一项借 Shizuku 的 shell
                    // 身份把它写回去，用户就不必每次装完都手动去系统设置点一遍。
                    item(
                        onClick = {
                            scope.launch {
                                if (!me.rerere.rikkahub.phoneuse.ShizukuA11y.isBinderAlive()) {
                                    snackbar.showSnackbar("没检测到 Shizuku 服务。先打开 Shizuku 再来")
                                    return@launch
                                }
                                if (!me.rerere.rikkahub.phoneuse.ShizukuA11y.hasPermission()) {
                                    // 会弹系统授权框，用户同意后再点一次本项即可
                                    me.rerere.rikkahub.phoneuse.ShizukuA11y.requestPermission(SHIZUKU_REQUEST_CODE)
                                    snackbar.showSnackbar("已在 Shizuku 里请求授权，允许后再点一次")
                                    return@launch
                                }
                                val ok = me.rerere.rikkahub.phoneuse.ShizukuA11y.ensureEnabled(context)
                                snackbar.showSnackbar(
                                    if (ok) "已用 Shizuku 写回无障碍授权" else "写入失败，去系统设置手动开"
                                )
                                checkedInSystem = me.rerere.rikkahub.phoneuse.ShizukuA11y.isCheckedInSystem(context)
                            }
                        },
                        leadingContent = { CardGroupIcon(HugeIcons.Shield01, contentColor = MaterialTheme.colorScheme.onSurface) },
                        headlineContent = { Text("用 Shizuku 修复无障碍") },
                        supportingContent = {
                            Text(
                                if (me.rerere.rikkahub.phoneuse.ShizukuA11y.isBinderAlive())
                                    "装完新版本后系统会清掉授权，点这里用 shell 身份写回去"
                                else
                                    "未检测到 Shizuku 服务"
                            )
                        },
                    )
                }
            }

            // ---------- 3. 操控状态 ----------
            item {
                SectionLabel("操控状态")
                CardGroup {
                    StatusRow(
                        icon = HugeIcons.MobileNavigator01,
                        label = "手机操控",
                        ok = pc.allowAi && serviceOn,
                        okText = "已就绪",
                        badText = if (!pc.allowAi) "未授权" else "尚未就绪",
                    )
                    StatusRow(
                        icon = HugeIcons.ComputerTerminal01,
                        label = "无线调试",
                        ok = adbReady,
                        okText = "已连接",
                        badText = "未连接",
                    )
                    StatusRow(
                        icon = HugeIcons.CheckmarkBadge01,
                        label = "无障碍",
                        ok = serviceOn,
                        okText = "已开启",
                        badText = if (checkedInSystem) "已勾选但服务未运行" else "未开启",
                    )
                    StatusRow(
                        icon = HugeIcons.Alert02,
                        label = "预览小窗",
                        ok = overlayGranted && pc.showPreview,
                        okText = "已启用",
                        badText = if (!overlayGranted) "缺少悬浮窗权限" else "未启用",
                    )
                    if (serviceOn) {
                        item {
                            Text(
                                "操控运行中。要停止，去系统无障碍设置里关掉「Phone Use」。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // ---------- 4. 授权设置 ----------
            item {
                SectionLabel("授权设置")
                CardGroup {
                    SwitchRow(
                        icon = HugeIcons.MobileNavigator01,
                        title = "允许 AI 操作这台手机",
                        subtitle = "总开关。关闭后 AI 完全不能读屏或点按",
                        checked = pc.allowAi,
                        onCheckedChange = { v ->
                            onUpdateSettings { it.copy(phoneControl = it.phoneControl.copy(allowAi = v)) }
                        },
                    )
                    SwitchRow(
                        icon = HugeIcons.Shield01,
                        title = "敏感操作前二次确认",
                        subtitle = "打开新 App、输入文字前先征得你同意",
                        checked = pc.confirmSensitive,
                        onCheckedChange = { v ->
                            onUpdateSettings { it.copy(phoneControl = it.phoneControl.copy(confirmSensitive = v)) }
                        },
                    )
                    SwitchRow(
                        icon = HugeIcons.Settings02,
                        title = "显示操控预览小窗",
                        subtitle = "操作时显示小窗，你能看见 AI 在点哪里",
                        checked = pc.showPreview,
                        onCheckedChange = { v ->
                            onUpdateSettings { it.copy(phoneControl = it.phoneControl.copy(showPreview = v)) }
                        },
                    )
                }
            }

            item { Text("", modifier = Modifier.padding(bottom = 24.dp)) }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
}

/** 状态行：左边图标 + 名称，右边状态徽标 */
/**
 * 状态行：左边图标 + 名称，右边状态徽标。
 *
 * 作为 CardGroup 的扩展而不是独立 Composable —— 它本身就渲染一个 item，
 * 套在外面会让 CardGroup 反复嵌套、视觉上多出内边距。
 */
private fun CardGroupScope.StatusRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    ok: Boolean,
    okText: String,
    badText: String,
) {
    item(
        leadingContent = {
            Icon(
                icon,
                contentDescription = null,
                tint = if (ok) MaterialTheme.colorScheme.primary
                       else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
        },
        headlineContent = { Text(label) },
        trailingContent = {
            Text(
                if (ok) okText else badText,
                style = MaterialTheme.typography.labelMedium,
                color = if (ok) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
            )
        },
    )
}

/** 带开关的设置行 */
private fun CardGroupScope.SwitchRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    item(
        leadingContent = {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        },
    )
}
