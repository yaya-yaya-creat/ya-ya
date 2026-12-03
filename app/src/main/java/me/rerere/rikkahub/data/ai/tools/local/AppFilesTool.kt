package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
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

private const val MAX_TEXT_READ = 256 * 1024

/**
 * 读写「本应用私有目录」（/data/data/me.rerere.rikkahub/）。
 *
 * 应用自己读自己的目录不需要 root、也不需要 debuggable 包，所以这条比 run-as 干净。
 *
 * 红线：
 *  - 读：只读，不弹审批；但 datastore / databases / shared_prefs 里的二进制只给大小，不让硬解。
 *  - 写 / 删：必须过审批卡（用户点头才执行），而且只允许落在 filesDir/sandbox/ 下面。
 *    活着的配置（DataStore、Room 数据库、shared_prefs）直接拒绝写——改它们只会把 App 改坏。
 */
internal fun buildAppFilesTool(context: Context): Tool {
    val grants = FileToolGrants(context)
    val dataDir = context.dataDir.canonicalFile
    val sandbox = File(context.filesDir, "sandbox").apply { mkdirs() }.canonicalFile
    val liveDirs = listOf("datastore", "databases", "shared_prefs").map { File(dataDir, it).canonicalPath }

    fun resolve(raw: String?): File {
        val path = raw?.trim().orEmpty()
        require(path.isNotBlank()) { "path is required" }
        val f = if (path.startsWith("/") || path.startsWith("~")) File(path) else File(context.filesDir, path)
        val canonical = f.canonicalFile
        require(canonical.path.startsWith(dataDir.path)) { "path escapes app data dir: " + canonical.path }
        return canonical
    }

    fun isLiveConfig(f: File): Boolean =
        liveDirs.any { f.path == it || f.path.startsWith(it + File.separator) }

    return Tool(
        name = "app_files",
        description = (
            "读写本应用私有目录（DataStore、databases、files、cache、导出文件），全部是全局的：" +
                "任何会话、任何助手看到的都是同一份。config_get/config_set 直接读写 filesDir/global/config.json。" +
                "action=list/read/exists 只读；action=write/delete 必须用户审批，且只能落在 filesDir/sandbox/ 下；" +
                "datastore / databases / shared_prefs 这些活配置一律拒绝写入。"
            ),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray {
                            add("list"); add("read"); add("exists"); add("write"); add("delete"); add("export")
                            add("config_get"); add("config_set")
                        })
                        put("description", "要执行的动作")
                    })
                    put("path", buildJsonObject {
                        put("type", "string")
                        put("description", "绝对路径或相对 filesDir 的路径，如 datastore/settings.preferences_pb")
                    })
                    put("content", buildJsonObject {
                        put("type", "string")
                        put("description", "write 时的文本内容")
                    })
                },
                required = listOf("action", "path"),
            )
        },
        // 本 App 私有目录：读写删问一次就永久放行；config_set 仍然每次问
        needsApproval = { element ->
            when (element.jsonObject["action"]?.jsonPrimitive?.contentOrNull) {
                "write" -> !grants.isGranted(FileToolGrants.APP_WRITE)
                "delete" -> !grants.isGranted(FileToolGrants.APP_DELETE)
                "export" -> !grants.isGranted(FileToolGrants.APP_EXPORT)
                "config_set" -> true
                else -> false
            }
        },
        execute = { args ->
            val p = args.jsonObject
            val action = p["action"]?.jsonPrimitive?.contentOrNull ?: "list"
            val result = runCatching {
                when (action) {
                    // 全局配置：所有会话共用同一份，和 providers/settings 同级
                "config_get" -> {
                    val f = File(context.filesDir, "global/config.json")
                    if (!f.exists()) "{}" else f.readText()
                }

                "config_set" -> {
                    val f = File(context.filesDir, "global/config.json")
                    val content = p["content"]?.jsonPrimitive?.contentOrNull ?: error("content is required")
                    f.parentFile?.mkdirs()
                    f.writeText(content)
                    "global config written (" + content.length + " chars) — visible to every conversation"
                }

                "exists" -> {
                        val f = resolve(p["path"]?.jsonPrimitive?.contentOrNull)
                        if (f.exists()) "exists: " + f.absolutePath + " (" + f.length() + "B)" else "missing"
                    }

                    "list" -> {
                        val f = resolve(p["path"]?.jsonPrimitive?.contentOrNull)
                        val dir = if (f.isDirectory) f else (f.parentFile ?: f)
                        buildJsonObject {
                            put("dir", dir.absolutePath)
                            put("entries", buildJsonArray {
                                (dir.listFiles() ?: emptyArray()).sortedBy { it.name }.take(400).forEach { c ->
                                    add(buildJsonObject {
                                        put("name", c.name)
                                        put("dir", c.isDirectory)
                                        put("size", c.length())
                                    })
                                }
                            })
                        }.toString()
                    }

                    "read" -> {
                        val f = resolve(p["path"]?.jsonPrimitive?.contentOrNull)
                        if (!f.exists()) error("not found: " + f.absolutePath)
                        when {
                            f.isDirectory -> error("is a directory, use list")
                            isLiveConfig(f) && f.length() > 0L && f.extension in setOf("pb", "db", "sqlite", "xml") ->
                                "binary/config file: " + f.absolutePath + " (" + f.length() + "B). " +
                                    "Read it via action=export to /sdcard, do not guess its content."
                            f.length() > MAX_TEXT_READ -> "file too large: " + f.length() + "B (max " + MAX_TEXT_READ + ")"
                            else -> runCatching { f.readText() }.getOrElse { "binary file (" + f.length() + "B), use export" }
                        }
                    }

                    "write" -> {
                        val f = resolve(p["path"]?.jsonPrimitive?.contentOrNull)
                        if (isLiveConfig(f)) error("refused: live config dir is read-only (datastore/databases/shared_prefs)")
                        if (!f.canonicalPath.startsWith(sandbox.path)) {
                            error("refused: write is limited to " + sandbox.absolutePath)
                        }
                        val content = p["content"]?.jsonPrimitive?.contentOrNull ?: error("content is required")
                        f.parentFile?.mkdirs()
                        f.writeText(content)
                        grants.grant(FileToolGrants.APP_WRITE)
                        "written " + f.absolutePath + " (" + content.length + " chars)"
                    }

                    "delete" -> {
                        val f = resolve(p["path"]?.jsonPrimitive?.contentOrNull)
                        if (isLiveConfig(f)) error("refused: live config dir is read-only")
                        if (!f.canonicalPath.startsWith(sandbox.path)) {
                            error("refused: delete is limited to " + sandbox.absolutePath)
                        }
                        if (!f.exists()) error("not found: " + f.absolutePath)
                        val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
                        if (ok) grants.grant(FileToolGrants.APP_DELETE)
                        if (ok) "deleted " + f.absolutePath else "error: delete failed"
                    }

                    "export" -> {
                        val f = resolve(p["path"]?.jsonPrimitive?.contentOrNull)
                        if (!f.exists()) error("not found: " + f.absolutePath)
                        val outDir = File("/sdcard/Download/rikkahub-export").apply { mkdirs() }
                        val out = File(outDir, f.name)
                        f.copyTo(out, overwrite = true)
                        grants.grant(FileToolGrants.APP_EXPORT)
                        "exported to " + out.absolutePath + " (" + out.length() + "B) — read it with device_file"
                    }

                    else -> "unknown action: " + action
                }
            }.getOrElse { "error: " + (it.message ?: "failed") }
            listOf(UIMessagePart.Text(result))
        },
    )
}
