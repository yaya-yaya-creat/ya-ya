package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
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
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.Json

/**
 * 日常高频工具集：http_fetch / file_convert / qr_tool / zip_tool / calculator / regex_tool。
 * 都是纯本地能力（http_fetch 走网络），不依赖工作区容器。
 */

private val everydayHttp: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
}

// ---------------- http_fetch ----------------
internal fun buildHttpFetchTool(): Tool = Tool(
    name = "http_fetch",
    description = """
        Fetch any HTTP(S) endpoint and return status, headers and body.
        Supports method GET/POST/PUT/DELETE, custom headers and a raw body.
        Use it for JSON APIs; prefer scrape_web for human-readable pages.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("url", buildJsonObject {
                    put("type", "string")
                    put("description", "Absolute http(s) URL")
                })
                put("method", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("GET"); add("POST"); add("PUT"); add("DELETE") })
                    put("description", "HTTP method, default GET")
                })
                put("headers", buildJsonObject {
                    put("type", "object")
                    put("description", "Optional headers object, e.g. {\"Authorization\": \"Bearer ...\"}")
                })
                put("body", buildJsonObject {
                    put("type", "string")
                    put("description", "Raw request body for POST/PUT")
                })
            },
            required = listOf("url"),
        )
    },
    execute = { args ->
        val p = args.jsonObject
        val url = p["url"]?.jsonPrimitive?.contentOrNull ?: error("url is required")
        val method = (p["method"]?.jsonPrimitive?.contentOrNull ?: "GET").uppercase()
        val body = p["body"]?.jsonPrimitive?.contentOrNull
        val builder = Request.Builder().url(url)
        p["headers"]?.jsonObject?.forEach { (k, v) ->
            v.jsonPrimitive.contentOrNull?.let { builder.header(k, it) }
        }
        val reqBody = body?.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
        when (method) {
            "POST" -> builder.post(reqBody ?: "".toRequestBody(null))
            "PUT" -> builder.put(reqBody ?: "".toRequestBody(null))
            "DELETE" -> builder.delete(reqBody)
            else -> builder.get()
        }
        val result = runCatching {
            everydayHttp.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                buildJsonObject {
                    put("status", resp.code)
                    put("contentType", resp.header("Content-Type").orEmpty())
                    put("body", if (text.length > 20_000) text.take(20_000) + "\n...[truncated]" else text)
                }.toString()
            }
        }.getOrElse { e -> buildJsonObject { put("error", e.message ?: "request failed") }.toString() }
        listOf(UIMessagePart.Text(result))
    },
)

// ---------------- file_convert ----------------
internal fun buildFileConvertTool(): Tool = Tool(
    name = "file_convert",
    description = """
        Convert between text formats: json<->csv, markdown->html, base64 encode/decode, url encode/decode.
        Input and output are strings, so it also works for clipboard-sized payloads.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("mode", buildJsonObject {
                    put("type", "string")
                    put(
                        "enum",
                        buildJsonArray {
                            add("json_to_csv"); add("csv_to_json")
                            add("md_to_html"); add("base64_encode"); add("base64_decode")
                            add("url_encode"); add("url_decode")
                        },
                    )
                    put("description", "Conversion mode")
                })
                put("input", buildJsonObject {
                    put("type", "string")
                    put("description", "Source text")
                })
            },
            required = listOf("mode", "input"),
        )
    },
    execute = { args ->
        val p = args.jsonObject
        val mode = p["mode"]?.jsonPrimitive?.contentOrNull ?: error("mode is required")
        val input = p["input"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val out = runCatching {
            when (mode) {
                "base64_encode" -> Base64.getEncoder().encodeToString(input.toByteArray())
                "base64_decode" -> String(Base64.getDecoder().decode(input.trim()))
                "url_encode" -> URLEncoder.encode(input, "UTF-8")
                "url_decode" -> java.net.URLDecoder.decode(input, "UTF-8")
                "md_to_html" -> mdToHtml(input)
                "csv_to_json" -> csvToJson(input)
                "json_to_csv" -> jsonToCsv(input)
                else -> "unknown mode: " + mode
            }
        }.getOrElse { e -> "error: " + (e.message ?: "failed") }
        listOf(UIMessagePart.Text(out))
    },
)

private fun mdToHtml(md: String): String {
    val sb = StringBuilder()
    md.lines().forEach { line ->
        val t = line.trim()
        sb.append(
            when {
                t.startsWith("# ") -> "<h1>" + esc(t.removePrefix("# ")) + "</h1>"
                t.startsWith("## ") -> "<h2>" + esc(t.removePrefix("## ")) + "</h2>"
                t.startsWith("### ") -> "<h3>" + esc(t.removePrefix("### ")) + "</h3>"
                t.startsWith("- ") -> "<li>" + esc(t.removePrefix("- ")) + "</li>"
                t.isBlank() -> "<br/>"
                else -> "<p>" + esc(t) + "</p>"
            }
        )
        sb.append("\n")
    }
    return sb.toString()
}

private fun esc(s: String): String =
    s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private fun csvToJson(csv: String): String {
    val rows = csv.lines().filter { it.isNotBlank() }
    if (rows.isEmpty()) return "[]"
    val head = rows.first().split(",").map { it.trim().trim('"') }
    val arr = buildJsonArray {
        rows.drop(1).forEach { row ->
            val cells = row.split(",").map { it.trim().trim('"') }
            add(buildJsonObject {
                head.forEachIndexed { i, k -> put(k, cells.getOrNull(i) ?: "") }
            })
        }
    }
    return arr.toString()
}

private fun jsonToCsv(json: String): String {
    val arr = kotlinx.serialization.json.Json.parseToJsonElement(json).jsonArray
    if (arr.isEmpty()) return ""
    val keys = arr.first().jsonObject.keys.toList()
    val sb = StringBuilder(keys.joinToString(",")).append("\n")
    arr.forEach { el ->
        val o = el.jsonObject
        sb.append(keys.joinToString(",") { k -> o[k]?.jsonPrimitive?.contentOrNull.orEmpty() }).append("\n")
    }
    return sb.toString()
}

// ---------------- qr_tool ----------------
internal fun buildQrTool(context: Context): Tool = Tool(
    name = "qr_tool",
    description = """
        Generate a QR code PNG from text or a URL and return it as a chat image.
        Optionally provide a file name (saved into the app cache).
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("text", buildJsonObject {
                    put("type", "string")
                    put("description", "Content to encode")
                })
                put("size", buildJsonObject {
                    put("type", "integer")
                    put("description", "Pixel size, default 512")
                })
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional file name without extension")
                })
            },
            required = listOf("text"),
        )
    },
    execute = { args ->
        val p = args.jsonObject
        val text = p["text"]?.jsonPrimitive?.contentOrNull ?: error("text is required")
        val size = p["size"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 512
        val name = p["name"]?.jsonPrimitive?.contentOrNull ?: "qrcode"
        val parts = runCatching {
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            for (x in 0 until size) {
                for (y in 0 until size) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
                }
            }
            val dir = File(context.cacheDir, "qr").apply { mkdirs() }
            val file = File(dir, name + ".png")
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            listOf(
                UIMessagePart.Text("二维码已生成：" + file.absolutePath),
                UIMessagePart.Image(url = file.toURI().toString()),
            )
        }.getOrElse { e -> listOf(UIMessagePart.Text("生成失败：" + (e.message ?: ""))) }
        parts
    },
)

// ---------------- zip_tool ----------------
internal fun buildZipTool(): Tool = Tool(
    name = "zip_tool",
    description = """
        Work with zip archives on the device: list entries, extract one/all, or create a zip from a directory.
        Paths are absolute local paths (not workspace sandbox paths).
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("list"); add("extract"); add("create") })
                    put("description", "Operation")
                })
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "Zip file path (list/extract) or output zip path (create)")
                })
                put("target", buildJsonObject {
                    put("type", "string")
                    put("description", "Extract destination dir, or source dir when creating")
                })
                put("entry", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional single entry name for extract")
                })
            },
            required = listOf("action", "path"),
        )
    },
    execute = { args ->
        val p = args.jsonObject
        val action = p["action"]?.jsonPrimitive?.contentOrNull ?: error("action is required")
        val path = p["path"]?.jsonPrimitive?.contentOrNull ?: error("path is required")
        val target = p["target"]?.jsonPrimitive?.contentOrNull
        val entry = p["entry"]?.jsonPrimitive?.contentOrNull
        val out = runCatching {
            when (action) {
                "list" -> {
                    ZipFile(File(path)).use { zip ->
                        zip.entries().asSequence().take(200)
                            .joinToString("\n") { it.name + "  (" + it.size + "B)" }
                    }
                }

                "extract" -> {
                    val dest = File(target ?: File(path).parent ?: ".").apply { mkdirs() }
                    ZipFile(File(path)).use { zip ->
                        var count = 0
                        zip.entries().asSequence().forEach { e ->
                            if (entry != null && e.name != entry) return@forEach
                            val f = File(dest, e.name)
                            if (e.isDirectory) f.mkdirs() else {
                                f.parentFile?.mkdirs()
                                zip.getInputStream(e).use { input -> f.outputStream().use { input.copyTo(it) } }
                                count++
                            }
                        }
                        "已解压 " + count + " 个文件到 " + dest.absolutePath
                    }
                }

                "create" -> {
                    val src = File(target ?: error("target is required for create"))
                    val zipFile = File(path)
                    ZipOutputStream(zipFile.outputStream()).use { zos ->
                        src.walkTopDown().filter { it.isFile }.forEach { f ->
                            val rel = f.relativeTo(src).path.replace('\\', '/')
                            zos.putNextEntry(ZipEntry(rel))
                            f.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                    "已生成 " + zipFile.absolutePath
                }

                else -> "unknown action"
            }
        }.getOrElse { e -> "error: " + (e.message ?: "failed") }
        listOf(UIMessagePart.Text(out))
    },
)

// ---------------- calculator ----------------
internal fun buildCalculatorTool(): Tool = Tool(
    name = "calculator",
    description = """
        Evaluate arithmetic expressions safely, including parentheses, + - * / % ^,
        and functions sqrt/sin/cos/tan/log/ln/abs/round. Use it instead of mental math.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("expression", buildJsonObject {
                    put("type", "string")
                    put("description", "e.g. (128*3+7)/2 or sqrt(2)*10")
                })
            },
            required = listOf("expression"),
        )
    },
    execute = { args ->
        val expr = args.jsonObject["expression"]?.jsonPrimitive?.contentOrNull
            ?: error("expression is required")
        val out = runCatching { "= " + MiniCalc.eval(expr) }
            .getOrElse { "error: " + (it.message ?: "bad expression") }
        listOf(UIMessagePart.Text(out))
    },
)

/** 小型表达式求值：递归下降，支持 + - * / % ^ 与常用函数 */
internal object MiniCalc {
    fun eval(input: String): Double {
        val s = input.replace(" ", "")
        val r = Parser(s)
        val v = r.expr()
        require(r.pos == s.length) { "unexpected char at " + r.pos }
        return v
    }

    private class Parser(val s: String) {
        var pos = 0

        fun expr(): Double {
            var v = term()
            while (pos < s.length) {
                when (s[pos]) {
                    '+' -> { pos++; v += term() }
                    '-' -> { pos++; v -= term() }
                    else -> return v
                }
            }
            return v
        }

        fun term(): Double {
            var v = power()
            while (pos < s.length) {
                when (s[pos]) {
                    '*' -> { pos++; v *= power() }
                    '/' -> { pos++; v /= power() }
                    '%' -> { pos++; v %= power() }
                    else -> return v
                }
            }
            return v
        }

        fun power(): Double {
            val base = unary()
            if (pos < s.length && s[pos] == '^') {
                pos++
                return Math.pow(base, power())
            }
            return base
        }

        fun unary(): Double = when {
            pos < s.length && s[pos] == '-' -> { pos++; -unary() }
            pos < s.length && s[pos] == '+' -> { pos++; unary() }
            pos < s.length && s[pos] == '(' -> {
                pos++
                val v = expr()
                require(pos < s.length && s[pos] == ')') { "missing )" }
                pos++
                v
            }
            pos < s.length && s[pos].isLetter() -> {
                val start = pos
                while (pos < s.length && (s[pos].isLetter() || s[pos].isDigit())) pos++
                val name = s.substring(start, pos).lowercase()
                if (name == "pi") return Math.PI
                if (name == "e") return Math.E
                require(pos < s.length && s[pos] == '(') { "expected ( after " + name }
                pos++
                val arg = expr()
                require(pos < s.length && s[pos] == ')') { "missing )" }
                pos++
                when (name) {
                    "sqrt" -> Math.sqrt(arg)
                    "sin" -> Math.sin(arg)
                    "cos" -> Math.cos(arg)
                    "tan" -> Math.tan(arg)
                    "log" -> Math.log10(arg)
                    "ln" -> Math.log(arg)
                    "abs" -> Math.abs(arg)
                    "round" -> Math.round(arg).toDouble()
                    else -> error("unknown function " + name)
                }
            }
            else -> {
                val start = pos
                while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                s.substring(start, pos).toDoubleOrNull() ?: error("number expected at " + start)
            }
        }
    }
}

// ---------------- regex_tool ----------------
internal fun buildRegexTool(): Tool = Tool(
    name = "regex_tool",
    description = """
        Run a regular expression over text: match (list groups), replace, or extract all matches.
        Java/Kotlin regex syntax.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add("test"); add("find_all"); add("replace") })
                    put("description", "Operation")
                })
                put("pattern", buildJsonObject {
                    put("type", "string")
                    put("description", "Regex pattern")
                })
                put("input", buildJsonObject {
                    put("type", "string")
                    put("description", "Input text")
                })
                put("replacement", buildJsonObject {
                    put("type", "string")
                    put("description", "Replacement template for replace ($1 for groups)")
                })
            },
            required = listOf("action", "pattern", "input"),
        )
    },
    execute = { args ->
        val p = args.jsonObject
        val action = p["action"]?.jsonPrimitive?.contentOrNull ?: "test"
        val pattern = p["pattern"]?.jsonPrimitive?.contentOrNull ?: error("pattern is required")
        val input = p["input"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val replacement = p["replacement"]?.jsonPrimitive?.contentOrNull ?: ""
        val out = runCatching {
            val re = Regex(pattern)
            when (action) {
                "find_all" -> re.findAll(input).take(100)
                    .joinToString("\n") { it.value }
                    .ifEmpty { "(no match)" }

                "replace" -> re.replace(input, replacement)

                else -> {
                    val m = re.find(input)
                    if (m == null) "no match"
                    else "match: " + m.value + "\nrange: " + m.range +
                        "\ngroups: " + m.groupValues.drop(1).joinToString(" | ")
                }
            }
        }.getOrElse { "error: " + (it.message ?: "bad pattern") }
        listOf(UIMessagePart.Text(out))
    },
)

// ---------------- attach_file ----------------

/** 把 /workspace/... 这种虚拟路径落到真实文件上；找不到就返回 null，让模型知道失败 */
private fun resolveAttachFile(context: Context, raw: String): java.io.File? {
    val direct = java.io.File(raw)
    if (direct.isFile && direct.canRead()) return direct
    val rel = raw.removePrefix("/workspace/").removePrefix("workspace/").trimStart('/')
    if (rel.isEmpty()) return null
    val roots = listOf(java.io.File(context.filesDir, "workspaces"))
    roots.forEach { root ->
        if (!root.isDirectory) return@forEach
        val hit = root.walkTopDown()
            .maxDepth(12)
            .firstOrNull { it.isFile && it.path.replace('\\', '/').endsWith("/" + rel) }
        if (hit != null) return hit
    }
    return null
}
/**
 * 把文件「放进会话」：返回一个 Document part，聊天界面会渲染成文件芯片，
 * 点一下走 App 内置预览（图片/PDF/文本/HTML/docx/音视频）。
 * 这样模型不用再借 adb shell 推文件到手机再用 WPS 打开。
 */
internal fun buildAttachFileTool(context: Context): Tool = Tool(
    name = "attach_file",
    description = """
        Attach a file (workspace path or absolute local path) to the conversation so the user can open it inline.
        Returns a file chip in the chat; tapping it opens the built-in viewer.
        Use this after creating any document the user should see.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "Workspace path or absolute path, e.g. /workspace/report.docx")
                })
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional display file name")
                })
            },
            required = listOf("path"),
        )
    },
    execute = { args ->
        val p = args.jsonObject
        val path = p["path"]?.jsonPrimitive?.contentOrNull ?: error("path is required")
        val name = p["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: path.substringAfterLast('/')
        val mime = when (name.substringAfterLast('.').lowercase()) {
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "html", "htm" -> "text/html"
            "md" -> "text/markdown"
            "json" -> "application/json"
            else -> "text/plain"
        }
        // 真把文件找出来：模型常给 /workspace/... 这种 proot 虚拟路径，
        // 之前的实现直接把字符串塞进 Document，界面上永远是空白。
        val real = resolveAttachFile(context, path)
        if (real == null) {
            listOf(
                UIMessagePart.Text(
                    "attach failed: file not found: " + path +
                        ". Workspace paths must exist under the workspace files dir; copy it out first if needed.",
                ),
            )
        } else {
            // 图片必须走 Image part：Document 在聊天里只渲染成文件芯片，图永远不显示
            val uri = android.net.Uri.fromFile(real).toString()
            val parts = mutableListOf<UIMessagePart>()
            parts += UIMessagePart.Text("文件已放入会话：" + name + " (" + real.length() + "B)")
            when {
                mime.startsWith("image/") -> parts += UIMessagePart.Image(url = uri)
                mime.startsWith("video/") -> parts += UIMessagePart.Video(url = uri)
                mime.startsWith("audio/") -> parts += UIMessagePart.Audio(url = uri)
                else -> parts += UIMessagePart.Document(url = uri, fileName = name, mime = mime)
            }
            parts
        }
    },
)
