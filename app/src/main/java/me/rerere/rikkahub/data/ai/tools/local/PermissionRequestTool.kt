package me.rerere.rikkahub.data.ai.tools.local

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.adb.AdbManager
import me.rerere.rikkahub.phoneuse.ShizukuA11y

/**
 * 高危权限登记表。
 *
 * Manifest 里只是「申明」，装完机一律是关闭状态：MANAGE_EXTERNAL_STORAGE、
 * SYSTEM_ALERT_WINDOW、WRITE_SECURE_SETTINGS 这些 Android 根本不会自动授予。
 * 模型要用的唯一入口是 request_permission —— 它自带 needsApproval，
 * 用户点「允许」才会走到 adb 授权 / 系统设置页；点拒绝就停住，权限保持关闭。
 */
internal enum class HighRiskPermission(
    val key: String,
    val label: String,
    val androidPermission: String?,
    val appOp: String? = null,
) {
    ALL_FILES(
        "all_files",
        "访问所有文件",
        Manifest.permission.MANAGE_EXTERNAL_STORAGE,
        "MANAGE_EXTERNAL_STORAGE",
    ),
    OVERLAY("overlay", "悬浮窗", Manifest.permission.SYSTEM_ALERT_WINDOW, "SYSTEM_ALERT_WINDOW"),
    WRITE_SECURE_SETTINGS(
        "write_secure_settings",
        "修改系统设置",
        Manifest.permission.WRITE_SECURE_SETTINGS,
        "WRITE_SECURE_SETTINGS",
    ),
    INSTALL_APK("install_apk", "安装应用", Manifest.permission.REQUEST_INSTALL_PACKAGES),
    QUERY_ALL_PACKAGES("query_all_packages", "读取已安装应用列表", Manifest.permission.QUERY_ALL_PACKAGES),
    MEDIA_LIBRARY("media_library", "读取相册与媒体", Manifest.permission.READ_MEDIA_IMAGES),
    SCREEN_SHARE("screen_share", "屏幕镜像", null),
    ;

    companion object {
        fun of(raw: String?): HighRiskPermission? =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) }
    }
}

internal fun isHighRiskGranted(context: Context, permission: HighRiskPermission): Boolean =
    when (permission) {
        HighRiskPermission.ALL_FILES ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
            }

        HighRiskPermission.OVERLAY -> Settings.canDrawOverlays(context)
        HighRiskPermission.INSTALL_APK -> context.packageManager.canRequestPackageInstalls()
        HighRiskPermission.SCREEN_SHARE -> false
        else -> permission.androidPermission?.let {
            context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        } ?: false
    }

/** 刚弹过、或刚把用户送去设置页的权限，短时间内不再重复打扰（只问一次） */
private val recentlyPrompted = java.util.concurrent.ConcurrentHashMap<String, Long>()
private const val PROMPT_QUIET_MS = 120_000L

private fun markPrompted(permission: HighRiskPermission) {
    recentlyPrompted[permission.key] = System.currentTimeMillis()
}

private fun wasPromptedRecently(permission: HighRiskPermission): Boolean {
    val last = recentlyPrompted[permission.key] ?: return false
    return System.currentTimeMillis() - last < PROMPT_QUIET_MS
}

private suspend fun grantViaShell(
    adbManager: AdbManager,
    context: Context,
    permission: HighRiskPermission,
): Boolean {
    val androidPermission = permission.androidPermission ?: return false
    val command = if (permission.appOp != null) {
        "appops set " + context.packageName + " " + permission.appOp + " allow"
    } else {
        "pm grant " + context.packageName + " " + androidPermission
    }
    // Shizuku 的 shell 身份优先：不用配无线调试，能干的活一样
    val viaShizuku = runCatching { ShizukuA11y.execShell(command) }.getOrNull()
    if (viaShizuku != null) return true
    if (!runCatching { adbManager.isReady() }.getOrDefault(false)) return false
    return runCatching { adbManager.shell(command).isSuccess }.getOrDefault(false)
}

private fun openHighRiskSettingsPage(context: Context, permission: HighRiskPermission) {
    val pkgUri = Uri.parse("package:" + context.packageName)
    val intent = when (permission) {
        HighRiskPermission.ALL_FILES ->
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri)

        HighRiskPermission.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)
        HighRiskPermission.INSTALL_APK -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri)
        else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
    }
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun highRiskStatusJson(context: Context): String = buildJsonObject {
    put("note", "高危权限默认关闭；需要时先 request，用户同意后才打开")
    put("permissions", buildJsonArray {
        HighRiskPermission.entries.forEach { permission ->
            add(buildJsonObject {
                put("key", permission.key)
                put("label", permission.label)
                put("granted", isHighRiskGranted(context, permission))
            })
        }
    })
}.toString()

private suspend fun describePermissionRequest(
    context: Context,
    adbManager: AdbManager,
    target: HighRiskPermission,
    reason: String,
): String {
    if (isHighRiskGranted(context, target)) return "already granted: " + target.key
    markPrompted(target)
    val viaAdb = grantViaShell(adbManager, context, target)
    if (!viaAdb) openHighRiskSettingsPage(context, target)
    val grantedNow = isHighRiskGranted(context, target)
    val how = when {
        grantedNow -> "; granted, no need to ask again"
        viaAdb -> "; adb grant sent but still not granted, check with action=list"
        else -> "; system settings page opened, ask the user to toggle it on, then check with action=list"
    }
    val why = if (reason.isBlank()) "" else " for: " + reason
    return "requested " + target.key + " (" + target.label + ")" + why + how
}

internal fun buildPermissionRequestTool(context: Context, adbManager: AdbManager): Tool = Tool(
    name = "request_permission",
    description = (
        "高危权限默认关闭。需要访问所有文件、悬浮窗、修改系统设置、安装应用、" +
            "读取已安装应用列表、读取相册、屏幕镜像时，必须先调用本工具：" +
            "action=list 查看当前状态，action=request 向用户申请。" +
            "调用会先弹给用户确认，用户拒绝就保持关闭，不要绕路执行。"
        ),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("list"); add("request") })
                    put("description", "list = 查看状态，request = 向用户申请")
                })
                put("permission", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        HighRiskPermission.entries.forEach { add(it.key) }
                    })
                    put("description", "要申请的高危权限 key")
                })
                put("reason", buildJsonObject {
                    put("type", "string")
                    put("description", "为什么需要，会显示给用户")
                })
            },
            required = listOf("action"),
        )
    },
    // 只有「还没授权 + 真要申请」时才麻烦用户；已授权直接放行，
    // 已经问过并开了的权限不会再弹第二次。审批状态本身不持久化，
    // 所以未授权时每次 request 都会问一次，一次只批一次。
    needsApproval = { element ->
        val obj = element.jsonObject
        val requested = obj["action"]?.jsonPrimitive?.contentOrNull ?: "list"
        if (requested != "request") {
            false
        } else {
            val target = HighRiskPermission.of(obj["permission"]?.jsonPrimitive?.contentOrNull)
            target != null && !isHighRiskGranted(context, target) && !wasPromptedRecently(target)
        }
    },
    execute = { args ->
        val p = args.jsonObject
        val action = p["action"]?.jsonPrimitive?.contentOrNull ?: "list"
        val result = runCatching {
            if (action == "request") {
                val target = HighRiskPermission.of(p["permission"]?.jsonPrimitive?.contentOrNull)
                    ?: error(
                        "permission is required, one of " +
                            HighRiskPermission.entries.joinToString(",") { it.key },
                    )
                describePermissionRequest(
                    context = context,
                    adbManager = adbManager,
                    target = target,
                    reason = p["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            } else {
                highRiskStatusJson(context)
            }
        }.getOrElse { "error: " + (it.message ?: "failed") }
        listOf(UIMessagePart.Text(result))
    },
)
