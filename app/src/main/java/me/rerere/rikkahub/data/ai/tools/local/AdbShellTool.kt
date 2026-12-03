package me.rerere.rikkahub.data.ai.tools.local

import android.util.Log
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.adb.AdbManager

private const val TAG = "AdbShellTool"

const val ADB_SHELL_TOOL_NAME = "adb_shell"

/**
 * 通过无线调试执行 ADB 命令。
 *
 * 和 workspace_shell 的区别：
 *   workspace_shell 在 PRoot 的 Ubuntu 里跑，能力限于 rootfs
 *   adb_shell 在 Android 系统层跑，等价于电脑上执行 adb shell
 *
 * 能做 pm / settings / am / wm / dumpsys / input 等系统级操作，
 * 这是 PRoot 里做不到的部分。前提是用户已配对无线调试。
 */
fun createAdbShellTool(adbManager: AdbManager): Tool = Tool(
    name = ADB_SHELL_TOOL_NAME,
    description = buildString {
        appendLine("Run an ADB shell command on this Android device via wireless debugging.")
        appendLine("Equivalent to running `adb shell <command>` from a computer.")
        appendLine()
        appendLine("Use this for system-level operations that a Linux sandbox cannot do:")
        appendLine("- pm list packages / pm grant / pm revoke / pm disable")
        appendLine("- settings get/put (global/system/secure)")
        appendLine("- am start / am force-stop / am broadcast")
        appendLine("- wm size / wm density")
        appendLine("- dumpsys <service>")
        appendLine("- input tap/swipe/text/keyevent")
        appendLine("- svc wifi / svc data")
        appendLine()
        appendLine("Requires the user to have paired wireless debugging.")
        append("For running commands inside the Linux workspace, use workspace_shell.")
    },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("command", buildJsonObject {
                    put("type", "string")
                    put("description", "The shell command to execute, e.g. pm list packages -3")
                })
                put("timeout_ms", buildJsonObject {
                    put("type", "integer")
                    put("description", "Timeout in milliseconds, default 30000")
                })
            },
            required = listOf("command"),
        )
    },
    execute = { args ->
        val obj = args as? JsonObject
        val command = obj?.get("command")?.jsonPrimitive?.contentOrNull.orEmpty()
        val timeout = obj?.get("timeout_ms")?.jsonPrimitive?.intOrNull ?: 30_000

        if (command.isBlank()) {
            listOf(UIMessagePart.Text("error: command is required"))
        } else {
            // 先走 Shizuku：它借的是 shell 用户身份，能力与 adb shell 等价，
            // 而且不需要用户去配对无线调试。没有 Shizuku 时再退回 ADB 通道。
            val viaShizuku = runCatching {
                me.rerere.rikkahub.phoneuse.ShizukuA11y.execShell(command, timeout.toLong())
            }.getOrNull()

            if (viaShizuku != null) {
                Log.d(TAG, "shizuku ok: " + command.take(60) + " -> " + viaShizuku.length + " chars")
                listOf(UIMessagePart.Text(viaShizuku.ifBlank { "(no output)" }))
            } else {
            val result = adbManager.shell(command, timeout.toLong())
            result.fold(
                onSuccess = { out ->
                    val text = out.ifBlank { "(no output)" }
                    Log.d(TAG, "adb ok: " + command.take(60) + " -> " + text.length + " chars")
                    listOf(UIMessagePart.Text(text))
                },
                onFailure = { e ->
                    Log.e(TAG, "adb failed: " + command.take(60), e)
                    listOf(
                        UIMessagePart.Text(
                            "error: " + (e.message ?: e.javaClass.simpleName) +
                                "\n\n两条路都不通：Shizuku 没授权或没在运行，无线调试也没配对。" +
                                "\n先去 手机操控 → 用 Shizuku 修复无障碍（或在 Shizuku 里授权本应用），" +
                                "或到 设置 → 扩展管理 → ADB 配对无线调试。"
                        )
                    )
                },
            )
            }
        }
    },
)