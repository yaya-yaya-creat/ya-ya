package me.rerere.rikkahub.admin

import android.content.Context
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

internal fun buildDeviceOwnerTool(context: Context): Tool = Tool(
    name = "device_owner",
    description = (
        "Device Owner 能力：静默授予/撤销运行时权限、静默卸载、关状态栏、禁止卸载本应用。" +
            "action=status 先看有没有拿到设备所有者；没拿到就提示用户去 adb 激活。"
        ),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add("status")
                        add("grant_permission")
                        add("revoke_permission")
                        add("uninstall_app")
                        add("set_status_bar")
                        add("block_uninstall")
                    })
                    put("description", "要执行的动作")
                })
                put("packageName", buildJsonObject {
                    put("type", "string")
                    put("description", "目标包名，默认本应用")
                })
                put("permission", buildJsonObject {
                    put("type", "string")
                    put("description", "grant/revoke 用的权限名，如 android.permission.CAMERA")
                })
                put("enabled", buildJsonObject {
                    put("type", "boolean")
                    put("description", "set_status_bar / block_uninstall 的开关")
                })
            },
            required = listOf("action"),
        )
    },
    needsApproval = { element ->
        val action = element.jsonObject["action"]?.jsonPrimitive?.contentOrNull ?: "status"
        action != "status"
    },
    execute = { args ->
        val p = args.jsonObject
        val action = p["action"]?.jsonPrimitive?.contentOrNull ?: "status"
        val pkg = p["packageName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: context.packageName
        val result = runCatching {
            when (action) {
                "status" -> DeviceOwnerOps.status(context)
                "grant_permission" -> DeviceOwnerOps.setPermissionGrantState(
                    context,
                    pkg,
                    p["permission"]?.jsonPrimitive?.contentOrNull ?: error("permission is required"),
                    true,
                )
                "revoke_permission" -> DeviceOwnerOps.setPermissionGrantState(
                    context,
                    pkg,
                    p["permission"]?.jsonPrimitive?.contentOrNull ?: error("permission is required"),
                    false,
                )
                "uninstall_app" -> DeviceOwnerOps.uninstall(context, pkg)
                "set_status_bar" -> DeviceOwnerOps.setStatusBarDisabled(
                    context,
                    p["enabled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true,
                )
                "block_uninstall" -> DeviceOwnerOps.setUninstallBlocked(
                    context,
                    p["enabled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true,
                )
                else -> "unknown action: " + action
            }
        }.getOrElse { "error: " + (it.message ?: "failed") }
        listOf(UIMessagePart.Text(result))
    },
)
