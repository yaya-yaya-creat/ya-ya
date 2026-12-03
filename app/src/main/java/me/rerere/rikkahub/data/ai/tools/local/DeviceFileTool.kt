package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import android.os.Environment
import java.io.File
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

private const val MAX_READ_BYTES = 512 * 1024

/**
 * 直接读写手机共享存储（/sdcard、Download、/data/local/tmp）。
 *
 * 工作区工具被锁在工作区目录里，dsh-go 那边能随手改任意文件，这里补上这一层。
 * 需要 MANAGE_EXTERNAL_STORAGE（用 request_permission 申请，一次授权长期有效）。
 */
internal fun buildDeviceFileTool(context: Context): Tool = Tool(
    name = "device_file",
    description = (
        "读写手机共享存储里的文件（/sdcard/Download、/DCIM、/data/local/tmp 等）。" +
            "action=list 列目录、read 读文本、write 写文本、exists 判断存在。" +
            "工作区之外的文件都走这个工具；写操作会先弹审批。"
        ),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("list"); add("read"); add("write"); add("delete"); add("exists") })
                    put("description", "要执行的动作")
                })
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "绝对路径，如 /sdcard/Download/a.json")
                })
                put("content", buildJsonObject {
                    put("type", "string")
                    put("description", "write 时的文本内容")
                })
            },
            required = listOf("action", "path"),
        )
    },
    // 外部存储：写问一次就永久放行；删除每次都问
    needsApproval = { element ->
        val grants = FileToolGrants(context)
        when (element.jsonObject["action"]?.jsonPrimitive?.contentOrNull ?: "read") {
            "write" -> !grants.isGranted(FileToolGrants.DEVICE_WRITE)
            "delete" -> true
            else -> false
        }
    },
    execute = { args ->
        val p = args.jsonObject
        val action = p["action"]?.jsonPrimitive?.contentOrNull ?: "read"
        val path = p["path"]?.jsonPrimitive?.contentOrNull ?: error("path is required")
        val result = runCatching {
            val file = File(path)
            when (action) {
                "exists" -> if (file.exists()) "exists: " + file.absolutePath + " (" + file.length() + "B)" else "missing"

                "list" -> {
                    val dir = if (file.isDirectory) file else file.parentFile
                        ?: error("cannot resolve directory for " + path)
                    val entries = dir.listFiles()?.sortedBy { it.name } ?: emptyList()
                    buildJsonObject {
                        put("dir", dir.absolutePath)
                        put("entries", buildJsonArray {
                            entries.take(300).forEach { f ->
                                add(buildJsonObject {
                                    put("name", f.name)
                                    put("dir", f.isDirectory)
                                    put("size", f.length())
                                })
                            }
                        })
                    }.toString()
                }

                "read" -> {
                    if (!file.exists()) error("not found: " + file.absolutePath)
                    if (file.length() > MAX_READ_BYTES) error("file too large: " + file.length() + "B (max " + MAX_READ_BYTES + ")")
                    file.readText()
                }

                "delete" -> {
                    if (!file.exists()) error("not found: " + file.absolutePath)
                    val ok = if (file.isDirectory) file.deleteRecursively() else file.delete()
                    if (ok) "deleted " + file.absolutePath else "error: delete failed"
                }

                "write" -> {
                    val content = p["content"]?.jsonPrimitive?.contentOrNull ?: error("content is required")
                    file.parentFile?.mkdirs()
                    file.writeText(content)
                    FileToolGrants(context).grant(FileToolGrants.DEVICE_WRITE)
                    "written " + file.absolutePath + " (" + content.length + " chars)"
                }

                else -> "unknown action: " + action
            }
        }.getOrElse { "error: " + (it.message ?: "failed") }
        listOf(UIMessagePart.Text(result))
    },
)
