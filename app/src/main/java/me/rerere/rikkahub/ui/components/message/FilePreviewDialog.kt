package me.rerere.rikkahub.ui.components.message

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import androidx.compose.material3.TextButton
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width

enum class PreviewKind { Image, Video, Audio, Text, Html, Pdf, Docx, Unknown }

fun previewKindOf(nameOrUrl: String): PreviewKind {
    val n = nameOrUrl.substringBefore('?').lowercase()
    return when {
        listOf(".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".heic").any(n::endsWith) -> PreviewKind.Image
        listOf(".mp4", ".m3u8", ".webm", ".mkv", ".mov").any(n::endsWith) -> PreviewKind.Video
        listOf(".mp3", ".m4a", ".wav", ".flac", ".ogg", ".aac").any(n::endsWith) -> PreviewKind.Audio
        n.endsWith(".pdf") -> PreviewKind.Pdf
        n.endsWith(".docx") -> PreviewKind.Docx
        n.endsWith(".html") || n.endsWith(".htm") -> PreviewKind.Html
        listOf(
            ".txt", ".md", ".json", ".kt", ".java", ".py", ".js", ".ts", ".xml", ".yaml", ".yml",
            ".log", ".csv", ".sh", ".toml", ".ini", ".html", ".css", ".sql", ".conf", ".properties",
        ).any(n::endsWith) -> PreviewKind.Text
        else -> PreviewKind.Unknown
    }
}

/**
 * 全屏文件查看器（对标 dshgo 那种：顶部标题栏 + 内容区 + 分享）。
 * 文本带行号、可横向滚动、可选中复制；图片可缩放；PDF 逐页渲染。
 */
@Composable
fun FilePreviewDialog(url: String, workspaceId: String? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val name = url.substringAfterLast('/').take(48)

    // 沙箱路径（/workspace/...）App 读不到：先通过工作区导出到 cache，再用导出后的路径预览
    var resolvedUrl by remember(url) { mutableStateOf<String?>(null) }
    var resolveError by remember(url) { mutableStateOf<String?>(null) }
    val workspaceRepository: me.rerere.rikkahub.data.repository.WorkspaceRepository =
        org.koin.compose.koinInject()

    LaunchedEffect(url, workspaceId) {
        // file:/（单斜杠）和 file:///（三斜杠）都要能解析，attach_file 历史上有两种写法
        val localFile = when {
            url.startsWith("file:///") -> File(url.removePrefix("file://"))
            url.startsWith("file:/ ") -> File(url.removePrefix("file:/ "))
            url.startsWith("file:/") -> File(url.removePrefix("file:"))
            else -> null
        }
        val readable = url.startsWith("content://") ||
            (localFile != null && localFile.exists()) ||
            (!url.startsWith("/") || File(url).exists()) && !url.startsWith("/workspace")
        if (localFile != null && localFile.exists()) {
            resolvedUrl = android.net.Uri.fromFile(localFile).toString()
            return@LaunchedEffect
        }
        if (readable && !url.startsWith("/")) {
            resolvedUrl = url
            return@LaunchedEffect
        }
        val repo: me.rerere.rikkahub.data.repository.WorkspaceRepository? = workspaceRepository
        if (workspaceId == null) {
            resolveError = "缺少工作区上下文，无法读取沙箱文件"
            return@LaunchedEffect
        }
        // 相对路径（只有文件名，如 baidu.min.css）：按工作区相对路径导出
        if (!url.startsWith("/") && !url.startsWith("http")) {
            withContext(Dispatchers.IO) {
                val areas: List<me.rerere.workspace.WorkspaceStorageArea> = listOf(
                    me.rerere.workspace.WorkspaceStorageArea.FILES,
                    me.rerere.workspace.WorkspaceStorageArea.LINUX,
                )
                var ok = false
                for (area in areas) {
                    if (ok) break
                    runCatching {
                        val dir = File(context.cacheDir, "workspace_preview").apply { mkdirs() }
                        val file = File(dir, url.substringAfterLast('/'))
                        file.outputStream().use { out -> repo!!.exportFile(workspaceId, area, url, out) }
                        resolvedUrl = file.absolutePath
                        ok = true
                    }
                }
                if (!ok) {
            resolveError = if (url.startsWith("/sdcard") || url.startsWith("/storage")) {
                "手机上不存在这个文件：" + url + "\n（可能模型只写了路径，实际没有真正生成）"
            } else {
                "工作区里找不到该文件：" + url
            }
        }
            }
            return@LaunchedEffect
        }
        if (repo == null) {
            resolvedUrl = url
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "workspace_preview").apply { mkdirs() }
                val file = File(dir, url.substringAfterLast('/'))
                file.outputStream().use { out -> repo.exportAbsoluteFile(workspaceId, url, out) }
                resolvedUrl = file.absolutePath
            }.onFailure { resolveError = it.message }
        }
    }

    androidx.activity.compose.BackHandler { onDismiss() }

    // 从底部面板里打开时，Dialog 会继承那个小窗口；这里强制拉满整屏
    val dialogWindowProvider = (androidx.compose.ui.platform.LocalView.current.parent
        as? androidx.compose.ui.window.DialogWindowProvider)
    androidx.compose.runtime.SideEffect {
        runCatching {
            dialogWindowProvider?.window?.setLayout(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                // 顶部标题栏
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Text("←", fontSize = 18.sp)
                    }
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { shareFile(context, resolvedUrl ?: url) }) {
                        Text("分享", fontSize = 12.sp)
                    }
                }

                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                    val displayUrl = resolvedUrl
                    if (displayUrl == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                resolveError ?: "正在读取文件…",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    } else when (previewKindOf(displayUrl)) {
                        PreviewKind.Image -> ZoomableAsyncImage(
                            model = displayUrl,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )

                        PreviewKind.Video -> ChatMessageVideoPlayer(url = displayUrl, modifier = Modifier.fillMaxWidth())

                        PreviewKind.Audio -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            ChatMessageVideoPlayer(url = displayUrl, modifier = Modifier.fillMaxWidth())
                        }

                        PreviewKind.Text -> TextPreview(displayUrl)

                        PreviewKind.Html -> HtmlPreview(displayUrl)

                        PreviewKind.Pdf -> PdfPreview(displayUrl)

                        PreviewKind.Docx -> DocxPreview(displayUrl)

                        PreviewKind.Unknown -> Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("这个格式暂不支持内置预览", style = MaterialTheme.typography.bodyMedium)
                            Text(name, style = MaterialTheme.typography.bodySmall)
                            Text("可以点右上角「分享」用其它 App 打开", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

private fun shareFile(context: Context, url: String) {
    runCatching {
        val uri: Uri = if (url.startsWith("content://")) {
            Uri.parse(url)
        } else {
            FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                File(url.removePrefix("file://").let { if (it.startsWith("/")) it else "/" + it.trimStart('/') }),
            )
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = context.contentResolver.getType(uri) ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享文件"))
    }
}

private const val TEXT_LIMIT_BYTES = 32L * 1024 * 1024

/** 读文本：上限 32MB，超出只读前 32MB 并标记截断（大文件也能看开头） */
private suspend fun readTextAsync(context: Context, url: String): Pair<String, Boolean>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val stream = if (url.startsWith("content://")) {
                context.contentResolver.openInputStream(Uri.parse(url))
            } else {
                val f = File(url.removePrefix("file://"))
                if (f.exists()) f.inputStream() else null
            } ?: return@runCatching null
            stream.use { input ->
                val buf = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > TEXT_LIMIT_BYTES) {
                        out.write(buf, 0, n)
                        return@use out.toString("UTF-8") to true
                    }
                    out.write(buf, 0, n)
                }
                out.toString("UTF-8") to false
            }
        }.getOrNull()
    }

@Composable
private fun TextPreview(url: String) {
    val context = LocalContext.current
    var read by remember(url) { mutableStateOf<Pair<String, Boolean>?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    // 字号缩放：文本可以放大阅读
    var fontScale by remember(url) { androidx.compose.runtime.mutableFloatStateOf(1f) }
    LaunchedEffect(url) {
        val r = readTextAsync(context, url)
        read = r
        failed = r == null
    }
    val bodyText = read?.first
    if (bodyText == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(if (failed) "读取失败（路径不可读或不是文本）" else "正在读取…")
        }
        return
    }
    val truncated = read?.second == true
    val linesList = remember(bodyText) { bodyText.lines() }
    val fs = (12f * fontScale)
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                (if (truncated) "已截断(仅前32MB) · " else "") + "字号 " + (fontScale * 100).toInt() + "%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { fontScale = (fontScale - 0.15f).coerceAtLeast(0.6f) }) { Text("A-") }
            TextButton(onClick = { fontScale = (fontScale + 0.15f).coerceAtMost(3f) }) { Text("A+") }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(8.dp),
        ) {
            SelectionContainer {
                Column {
                    linesList.forEachIndexed { i, line ->
                        Row {
                            Text(
                                (i + 1).toString().padStart(3),
                                fontFamily = FontFamily.Monospace,
                                fontSize = (11f * fontScale).sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(38.dp),
                            )
                            Text(
                                line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = fs.sp,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPreview(url: String) {
    val context = LocalContext.current
    var pages by remember(url) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var loading by remember(url) { mutableStateOf(true) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    // 缩放：重新按比例渲染（不是拉伸位图），放大后仍清晰
    var zoom by remember(url) { androidx.compose.runtime.mutableFloatStateOf(1f) }

    LaunchedEffect(url, zoom) {
        loading = true
        withContext(Dispatchers.IO) {
            runCatching {
                val pfd: ParcelFileDescriptor? = if (url.startsWith("content://")) {
                    context.contentResolver.openFileDescriptor(Uri.parse(url), "r")
                } else {
                    val f = File(url.removePrefix("file://"))
                    if (f.exists()) ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) else null
                }
                if (pfd == null) {
                    error = "打不开这个 PDF"
                } else {
                    PdfRenderer(pfd).use { renderer ->
                        val out = mutableListOf<Bitmap>()
                        val factor = (2f * zoom).toInt().coerceIn(1, 6)
                        for (i in 0 until minOf(renderer.pageCount, 30)) {
                            renderer.openPage(i).use { page ->
                                val bmp = Bitmap.createBitmap(
                                    page.width * factor,
                                    page.height * factor,
                                    Bitmap.Config.ARGB_8888,
                                )
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                out += bmp
                            }
                        }
                        pages = out
                        error = null
                    }
                }
            }.onFailure { error = it.message }
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (pages.isEmpty()) "" else (pages.size.toString() + " 页 · " + (zoom * 100).toInt() + "%"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { zoom = (zoom - 0.5f).coerceAtLeast(0.5f) }) { Text("缩小") }
            TextButton(onClick = { zoom = (zoom + 0.5f).coerceAtMost(3f) }) { Text("放大") }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在渲染 PDF…")
            }

            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error!!)
            }

            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(pages.size) { i ->
                    Column(Modifier.padding(8.dp)) {
                        ZoomableBitmap(pages[i])
                        Text(
                            "第 " + (i + 1) + " / " + pages.size + " 页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 位图缩放容器：双指缩放 + 拖动，双击复位 */
@Composable
private fun ZoomableBitmap(bitmap: Bitmap) {
    var scale by remember(bitmap) { androidx.compose.runtime.mutableFloatStateOf(1f) }
    var offsetX by remember(bitmap) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var offsetY by remember(bitmap) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(bitmap) {
                detectTransformGestures { _, pan, zoomChange, _ ->
                    scale = (scale * zoomChange).coerceIn(1f, 5f)
                    if (scale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            }
            .pointerInput(bitmap) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f; offsetX = 0f; offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            },
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                    translationY = offsetY
                },
        )
    }
}

/**
 * HTML 预览：默认用 WebView 渲染页面（像浏览器一样看效果），
 * 右上可切「源码」看原始 HTML 文本。
 */
@Composable
private fun HtmlPreview(url: String) {
    var showSource by remember(url) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (showSource) "源码" else "网页",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { showSource = !showSource }) {
                Text(if (showSource) "看渲染效果" else "看源码")
            }
        }
        if (showSource) {
            TextPreview(url)
        } else {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    android.webkit.WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = true
                        settings.allowContentAccess = true
                        settings.allowFileAccessFromFileURLs = true
                        settings.allowUniversalAccessFromFileURLs = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        val target = if (url.startsWith("http")) url
                        else "file://" + url.removePrefix("file://")
                        loadUrl(target)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** docx：解压 word/document.xml，把段落转成纯文本阅读（不需要第三方库） */
@Composable
private fun DocxPreview(url: String) {
    var text by remember(url) { mutableStateOf<String?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url) {
        withContext(Dispatchers.IO) {
            runCatching {
                java.util.zip.ZipFile(java.io.File(url)).use { zip ->
                    val entry = zip.getEntry("word/document.xml")
                        ?: zip.getEntry("word/document2.xml")
                    if (entry == null) {
                        failed = true
                        return@use
                    }
                    val xml = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    val withBreaks = xml
                        .replace("</w:p>", "\n")
                        .replace("<w:br/>", "\n")
                        .replace("<w:tab/>", "\t")
                    val plain = withBreaks
                        .replace(Regex("<[^>]+>"), "")
                        .replace("&amp;", "&")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace("&quot;", "\"")
                        .replace("&#39;", "'")
                    text = plain.trim()
                }
            }.onFailure { failed = true }
        }
    }
    val body = text
    when {
        body != null -> Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        ) {
            SelectionContainer {
                Text(body, fontSize = 14.sp, lineHeight = 22.sp)
            }
        }

        failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("这个 docx 解析失败（可能是旧版 .doc 或加密文件）")
        }

        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("正在解析文档…")
        }
    }
}
