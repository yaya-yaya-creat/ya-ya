package me.rerere.rikkahub.admin

import android.app.admin.DevicePolicyManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.VersionedPackage
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Device Owner 能力封装。拿到 DO 之后这些动作都不再需要 root，也不再需要 adb 配对：
 * 静默授予/撤销运行时权限、静默卸载、关状态栏、禁止卸载本应用。
 */
object DeviceOwnerOps {

    fun component(context: Context): ComponentName =
        ComponentName(context, RikkaDeviceAdminReceiver::class.java)

    fun dpm(context: Context): DevicePolicyManager? =
        runCatching { context.getSystemService(DevicePolicyManager::class.java) }.getOrNull()

    fun isDeviceOwner(context: Context): Boolean = runCatching {
        dpm(context)?.isDeviceOwnerApp(context.packageName) == true
    }.getOrDefault(false)

    fun isAdminActive(context: Context): Boolean = runCatching {
        dpm(context)?.isAdminActive(component(context)) == true
    }.getOrDefault(false)

    fun status(context: Context): String = buildJsonObject {
        put("deviceOwner", isDeviceOwner(context))
        put("adminActive", isAdminActive(context))
        put(
            "activateHint",
            "adb shell dpm set-device-owner " + context.packageName + "/.admin.RikkaDeviceAdminReceiver",
        )
        put("capabilities", buildJsonArray {
            listOf(
                "grant_permission",
                "revoke_permission",
                "uninstall_app",
                "set_status_bar",
                "block_uninstall",
            ).forEach { add(it) }
        })
    }.toString()

    fun setPermissionGrantState(
        context: Context,
        packageName: String,
        permission: String,
        granted: Boolean,
    ): String {
        val manager = dpm(context) ?: return "error: dpm unavailable"
        if (!isDeviceOwner(context)) return "error: not device owner"
        val state = if (granted) {
            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
        } else {
            DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED
        }
        val ok = runCatching {
            manager.setPermissionGrantState(component(context), packageName, permission, state)
        }.getOrDefault(false)
        return if (ok) {
            (if (granted) "granted " else "revoked ") + permission + " for " + packageName
        } else {
            "error: setPermissionGrantState returned false for " + permission
        }
    }

    fun uninstall(context: Context, packageName: String): String {
        if (!isDeviceOwner(context)) return "error: not device owner"
        if (packageName == context.packageName) return "error: refusing to uninstall self"
        return runCatching {
            val installer = context.packageManager.packageInstaller
            val statusIntent = Intent(context, RikkaDeviceAdminReceiver::class.java)
                .setAction("me.rerere.rikkahub.UNINSTALL_STATUS")
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val status = PendingIntent.getBroadcast(context, 0, statusIntent, flags)
            installer.uninstall(
                VersionedPackage(packageName, PackageManager.VERSION_CODE_HIGHEST),
                0,
                status.intentSender,
            )
            "uninstall requested: " + packageName
        }.getOrElse { "error: " + (it.message ?: "uninstall failed") }
    }

    fun setStatusBarDisabled(context: Context, disabled: Boolean): String {
        val manager = dpm(context) ?: return "error: dpm unavailable"
        if (!isDeviceOwner(context)) return "error: not device owner"
        return runCatching {
            manager.setStatusBarDisabled(component(context), disabled)
            "status bar disabled=" + disabled
        }.getOrElse { "error: " + (it.message ?: "failed") }
    }

    fun setUninstallBlocked(context: Context, blocked: Boolean): String {
        val manager = dpm(context) ?: return "error: dpm unavailable"
        if (!isDeviceOwner(context)) return "error: not device owner"
        return runCatching {
            manager.setUninstallBlocked(component(context), context.packageName, blocked)
            "uninstall blocked=" + blocked
        }.getOrElse { "error: " + (it.message ?: "failed") }
    }

    fun isPermissionGranted(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
