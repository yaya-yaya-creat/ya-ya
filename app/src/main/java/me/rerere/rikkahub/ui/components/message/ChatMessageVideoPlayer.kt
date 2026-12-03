package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowExpand
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Play
import me.rerere.hugeicons.stroke.VolumeHigh
import me.rerere.hugeicons.stroke.VolumeOff
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.width

/** 一集 */
data class VideoEpisode(val name: String, val url: String)

/**
 * 会话内嵌视频播放器。
 *
 * 从 [UIMessagePart.Video.metadata] 里读集数列表：
 *   { "title": "片名", "episodes": [ {"name":"第01集","url":"https://..."}, ... ] }
 * 有集数时右下角出现「选集」，点开是底部弹层，选中即切源。
 *
 * 为什么不用 VideoPlayerDialog：那是全屏弹窗，会盖住对话；这里要的是
 * 「边看边聊」，所以直接内嵌在消息流里。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatMessageVideoPlayer(
    url: String,
    modifier: Modifier = Modifier,
    metadata: JsonObject? = null,
    onFullscreen: (() -> Unit)? = null,
) {
    if (url.isBlank()) {
        ChatMessageVideoPlaceholder(modifier = modifier)
        return
    }

    val context = LocalContext.current
    val episodes = remember(metadata) { parseEpisodes(metadata) }

    var currentIndex by remember(url, episodes) {
        mutableStateOf(episodes.indexOfFirst { it.url == url }.coerceAtLeast(0))
    }
    var currentUrl by remember(url) { mutableStateOf(url) }
    // 分享页（HTML）先解析出真实 m3u8/mp4 再播；解析期间显示"正在解析"
    var resolving by remember(url) { mutableStateOf(!VideoShareResolver.looksLikeMedia(url)) }
    LaunchedEffect(url) {
        if (!VideoShareResolver.looksLikeMedia(url)) {
            val resolved = VideoShareResolver.resolve(context, url)
            if (!resolved.isNullOrBlank()) currentUrl = resolved
            resolving = false
        }
    }
    var muted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    // 应用内全屏（onFullscreen 为 null 时启用）
    var fullscreen by remember { mutableStateOf(false) }
    var fullscreenStartMs by remember { mutableStateOf(0L) }

    // 容器类型：先按 URL 猜，猜错时 onPlayerError 里自动换另一种再试一次
    var videoKind by remember(currentUrl) { mutableStateOf(inferVideoKind(currentUrl)) }
    var triedFallback by remember(currentUrl) { mutableStateOf(false) }

    // 解析中（地址还是分享页）：先不建播放器。
    // 否则 ExoPlayer 会拿 HTML 分享页当 HLS 解析 → PARSING_MANIFEST_MALFORMED，
    // 日志里能看到解析成功的 m3u8 还没来得及接管就已经报错了。
    if (resolving && !VideoShareResolver.looksLikeMedia(currentUrl)) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
                Text(
                    "正在解析播放地址…",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        return
    }

    // 点一下才起播：列表里同时存在多个播放器时，预先 prepare 会一起抢带宽/解码器，
    // 表现就是"划动卡、点开也卡"。改成懒加载，只有真正点了这一集才拉流。
    var started by remember(currentUrl) { mutableStateOf(false) }

    val player = remember(currentUrl, videoKind) {
        newVideoPlayer(context)
    }

    LaunchedEffect(started, currentUrl, videoKind) {
        if (started) {
            player.setMediaSource(buildVideoMediaSource(context, currentUrl, videoKind))
            player.prepare()
            player.playWhenReady = true
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                ready = state == Player.STATE_READY
                // 播放结束且还有下一集：自动续播
                if (state == Player.STATE_ENDED && currentIndex < episodes.size - 1) {
                    val next = episodes[currentIndex + 1]
                    currentUrl = next.url
                    currentIndex += 1
                    error = null
                    ready = false
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                // 容器猜错（manifest/container 解析失败）→ 换另一种类型再试一次，
                // 明显不是网络问题就不要直接报错给用户
                val parsing = e.errorCodeName.contains("PARSING") ||
                    e.errorCodeName.contains("CONTAINER")
                if (parsing && !triedFallback) {
                    triedFallback = true
                    videoKind = if (videoKind == VideoKind.HLS) VideoKind.PROGRESSIVE else VideoKind.HLS
                    error = null
                    ready = false
                    android.util.Log.d("FJVID", "fallback to " + videoKind + " for " + currentUrl)
                } else {
                    error = e.errorCodeName
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            if (!started && !resolving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable { started = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            HugeIcons.Play,
                            contentDescription = "播放",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }

            if (resolving) {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White)
                        Text(
                            "正在解析播放地址…",
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            if (!ready && error == null && !resolving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = Color.White)
                }
            }

            error?.let { err ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.75f))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("视频加载失败", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        Text(err, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // 右下角操作条
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 下一集：只有多集且不是最后一集时显示
                if (episodes.size > 1 && currentIndex < episodes.size - 1) {
                    IconButton(
                        onClick = {
                            val next = episodes[currentIndex + 1]
                            currentUrl = next.url
                            currentIndex += 1
                            error = null
                            ready = false
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            HugeIcons.ArrowRight01,
                            contentDescription = "下一集",
                            tint = Color.White,
                        )
                    }
                }
                if (episodes.size > 1) {
                    Text(
                        "选集",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.2f))
                            .clickable { showEpisodes = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                IconButton(
                    onClick = {
                        muted = !muted
                        player.volume = if (muted) 0f else 1f
                    },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = if (muted) HugeIcons.VolumeOff else HugeIcons.VolumeHigh,
                        contentDescription = if (muted) "取消静音" else "静音",
                        tint = Color.White,
                    )
                }
                // 全屏：优先用调用方给的回调；没给就弹应用内全屏 Dialog。
                // 之前调用方传的是 context.openLocalFile(url) —— 会跳出应用，
                // 对话上下文断掉。现在改成应用内放大，回来还是原位。
                IconButton(
                    onClick = {
                        if (onFullscreen != null) {
                            onFullscreen()
                        } else {
                            // 进全屏前记住进度并暂停内联播放器：
                            // 否则会出现「全屏从 0 开始，但小窗声音还在响」的双播放器
                            fullscreenStartMs = player.currentPosition
                            player.pause()
                            fullscreen = true
                        }
                    },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(HugeIcons.ArrowExpand, contentDescription = "全屏", tint = Color.White)
                }
            }
        }

        // 当前集提示
        if (episodes.size > 1 && episodes.getOrNull(currentIndex) != null) {
            Text(
                episodes[currentIndex].name,
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }

    // 选集弹层
    if (showEpisodes) {
        // 和全屏同一套紧凑样式：深色小卡片 + 半透明遮罩，不再是铺满的大 Sheet
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable { showEpisodes = false },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .width(200.dp)
                    .heightIn(max = 260.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xF01C1C1E))
                    .padding(vertical = 6.dp),
            ) {
                Text(
                    "选集（共 " + episodes.size + " 集）",
                    color = Color(0xFFAAAAAA),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 14.dp, bottom = 4.dp),
                )
                Column(
                    Modifier
                        .heightIn(max = 224.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    episodes.forEachIndexed { i, ep ->
                        val active = i == currentIndex
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (active) Color(0x33FFFFFF) else Color.Transparent)
                                .clickable {
                                    showEpisodes = false
                                    if (ep.url != currentUrl) {
                                        currentUrl = ep.url
                                        currentIndex = i
                                        error = null
                                        ready = false
                                        started = true
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                        ) {
                            Text(
                                (i + 1).toString() + ". " + ep.name,
                                color = if (active) Color(0xFF4CD7F6) else Color(0xFFF5F5F5),
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
    // 应用内全屏：不跳出应用，回来还在原位
    if (fullscreen) {
        VideoFullscreenDialog(
            url = currentUrl,
            startPositionMs = fullscreenStartMs,
            episodes = episodes,
            currentEpisodeIndex = currentIndex,
            onSelectEpisode = { idx ->
                val ep = episodes.getOrNull(idx)
                if (ep != null) {
                    // 只同步状态，不退出全屏（全屏自己会换流）
                    currentIndex = idx
                    if (ep.url != currentUrl) {
                        currentUrl = ep.url
                        error = null
                        ready = false
                        started = false
                    }
                }
            },
            onDismiss = { positionMs, epIndex ->
                // 回到内联：集数对齐全屏，从全屏位置继续播
                currentIndex = epIndex
                runCatching { player.seekTo(positionMs) }
                started = true
                player.playWhenReady = true
                fullscreen = false
            },
        )
    }
}

/** 从 metadata 里读集数 */
private fun parseEpisodes(metadata: JsonObject?): List<VideoEpisode> {
    val arr = metadata?.get("episodes")?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()
    return arr.mapNotNull { el ->
        val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
        val n = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val u = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (u.isBlank()) null else VideoEpisode(n.ifBlank { "正片" }, u)
    }
}

@Composable
private fun ChatMessageVideoPlaceholder(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(HugeIcons.Play, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}