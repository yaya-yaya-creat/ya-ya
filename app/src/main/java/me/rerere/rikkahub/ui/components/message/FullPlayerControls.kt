package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.boundsInWindow

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
private val WHITE = Color(0xFFF5F5F5)
private val POPUP_BG = Color(0xF01C1C1E)
private val SELECTED_BG = Color(0x33FFFFFF)
private val ACCENT = Color(0xFF4CD7F6)

@Composable
fun FullPlayerControls(
    player: ExoPlayer,
    onBack: () -> Unit,
    title: String = "",
    episodes: List<VideoEpisode> = emptyList(),
    currentEpisodeIndex: Int = 0,
    onSelectEpisode: (Int) -> Unit = {},
    onRetry: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    var playing by remember { mutableStateOf(player.isPlaying) }
    var position by remember { mutableStateOf(player.currentPosition) }
    var duration by remember { mutableStateOf(player.duration.coerceAtLeast(0L)) }
    var buffering by remember { mutableStateOf(true) }
    var speed by remember { mutableFloatStateOf(1f) }
    var showSpeed by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var seekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var qualities by remember { mutableStateOf<List<Int>>(emptyList()) }
    var selectedHeight by remember { mutableIntStateOf(0) }
    var volOverlay by remember { mutableStateOf<Int?>(null) }
    // 弹层锚点：腾讯的做法是「按钮在哪，弹层就在哪」（贴在该按钮正上方）
    var anchorSpeed by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var anchorQuality by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var anchorEpisodes by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var anchorMenu by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var briOverlay by remember { mutableStateOf<Int?>(null) }

    fun refreshQualities(tracks: Tracks) {
        val heights = tracks.groups
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .flatMap { g -> (0 until g.length).mapNotNull { i -> g.getTrackFormat(i).height.takeIf { h -> h > 0 } } }
            .distinct().sortedDescending()
        if (heights.isNotEmpty()) qualities = heights
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onTracksChanged(tracks: Tracks) { refreshQualities(tracks) }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                duration = player.duration.coerceAtLeast(0L)
            }
        }
        player.addListener(listener)
        buffering = player.playbackState == Player.STATE_BUFFERING ||
            player.playbackState == Player.STATE_IDLE
        duration = player.duration.coerceAtLeast(0L)
        refreshQualities(player.currentTracks)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            if (duration <= 0L) duration = player.duration.coerceAtLeast(0L)
            delay(400)
        }
    }

    LaunchedEffect(volOverlay, briOverlay) {
        if (volOverlay != null || briOverlay != null) {
            delay(1200)
            volOverlay = null
            briOverlay = null
        }
    }

    LaunchedEffect(chromeVisible, playing) {
        if (chromeVisible && playing) {
            delay(3500)
            if (!showSpeed && !showQuality && !showEpisodes && !showMenu) chromeVisible = false
        }
    }

    fun fmt(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    fun qualityLabel(): String = when {
        selectedHeight == 0 -> "自动"
        selectedHeight >= 1080 -> "1080P"
        selectedHeight >= 720 -> "720P"
        selectedHeight >= 540 -> "540P"
        selectedHeight >= 480 -> "480P"
        else -> selectedHeight.toString() + "P"
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    // 单击：显隐控制层（腾讯也是单击唤出/隐藏）
                    onTap = { chromeVisible = !chromeVisible },
                    // 双击：播放/暂停（用户预期；之前做成了 ±10 秒，双击后还会停住不动）
                    onDoubleTap = {
                        if (player.isPlaying) player.pause() else player.play()
                        playing = player.isPlaying
                        chromeVisible = true
                    },
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, dy ->
                    change.consume()
                    if (change.position.x < size.width / 2f) {
                        val act = context.findActivity() ?: return@detectVerticalDragGestures
                        val attrs = act.window.attributes
                        val cur = (attrs.screenBrightness.takeIf { it > 0f } ?: 0.5f) - dy / 600f
                        attrs.screenBrightness = cur.coerceIn(0.05f, 1f)
                        act.window.attributes = attrs
                        briOverlay = (attrs.screenBrightness * 100).toInt()
                    } else {
                        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE)
                            as android.media.AudioManager
                        val cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                        val target = (cur - dy / 300f * max / 3f).toInt().coerceIn(0, max)
                        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0)
                        volOverlay = target * 100 / max.coerceAtLeast(1)
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { seekPreviewMs = player.currentPosition },
                    onDragEnd = {
                        seekPreviewMs?.let { player.seekTo(it) }
                        seekPreviewMs = null
                    },
                ) { change, dx ->
                    change.consume()
                    val d = duration.coerceAtLeast(1L)
                    seekPreviewMs = ((seekPreviewMs ?: player.currentPosition) + (dx / size.width * d).toLong())
                        .coerceIn(0L, d)
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (buffering) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = WHITE, modifier = Modifier.size(26.dp))
                Spacer(Modifier.height(8.dp))
                Text("正在解析视频…", color = WHITE, fontSize = 12.sp)
            }
        }

        (volOverlay ?: briOverlay)?.let { value ->
            Box(
                Modifier
                    .align(Alignment.Center)
                    .width(54.dp)
                    .height(180.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(POPUP_BG),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value.toString(), color = WHITE, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .width(3.dp)
                            .height(110.dp)
                            .background(Color(0x33FFFFFF), RoundedCornerShape(2.dp)),
                    ) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .width(3.dp)
                                .height((110f * value / 100f).dp)
                                .background(WHITE, RoundedCornerShape(2.dp)),
                        )
                    }
                }
            }
        }

        if (chromeVisible) {
            if (title.isNotBlank()) {
                Text(
                    title,
                    color = WHITE,
                    fontSize = 12.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 14.dp, top = 12.dp, end = 60.dp),
                )
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
            ) {
                Text(
                    fmt(seekPreviewMs ?: position) + " / " + fmt(duration),
                    color = WHITE,
                    fontSize = 11.sp,
                )
                Slider(
                    value = (seekPreviewMs ?: position).toFloat()
                        .coerceIn(0f, duration.toFloat().coerceAtLeast(1f)),
                    onValueChange = { seekPreviewMs = it.toLong() },
                    onValueChangeFinished = {
                        seekPreviewMs?.let { player.seekTo(it) }
                        seekPreviewMs = null
                    },
                    valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = WHITE,
                        activeTrackColor = ACCENT,
                        inactiveTrackColor = Color(0x40FFFFFF),
                    ),
                    modifier = Modifier.fillMaxWidth().height(18.dp),
                )

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BarIcon(if (playing) "❚❚" else "▶") {
                        if (player.isPlaying) player.pause() else player.play()
                        playing = player.isPlaying
                    }
                    BarIcon("▶|") {
                        if (currentEpisodeIndex < episodes.size - 1) onSelectEpisode(currentEpisodeIndex + 1)
                        else player.seekTo(player.currentPosition + 10_000)
                    }
                    Divider()
                    Spacer(Modifier.weight(1f))
                    if (episodes.size > 1) BarText("选集", onBounds = { anchorEpisodes = it }) { showEpisodes = true }
                    BarText(
                        if (speed == 1f) "倍速" else speed.toString().removeSuffix(".0") + "X",
                        onBounds = { anchorSpeed = it },
                    ) { showSpeed = true }
                    BarText(qualityLabel(), onBounds = { anchorQuality = it }) { showQuality = true }
                    BarIcon("🔊") {
                        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE)
                            as android.media.AudioManager
                        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                        val muted = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0
                        am.setStreamVolume(
                            android.media.AudioManager.STREAM_MUSIC,
                            if (muted) max / 2 else 0,
                            0,
                        )
                    }
                    Divider()
                    BarIcon("⚙", onBounds = { anchorMenu = it }) { showMenu = true }
                    BarIcon("⛶") {
                        val act = context.findActivity()
                        val land = act?.resources?.configuration?.orientation ==
                            android.content.res.Configuration.ORIENTATION_LANDSCAPE
                        act?.requestedOrientation = if (land)
                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        else
                            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                }
            }
        }

        if (showSpeed) {
            ButtonAnchoredPopup(anchor = anchorSpeed, onDismiss = { showSpeed = false }, width = 104.dp) {
                Text(
                    "倍速",
                    color = Color(0xFFAAAAAA),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 2.dp),
                )
                Column(
                    Modifier
                        .heightIn(max = 156.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    SPEEDS.forEach { s ->
                        val selected = s == speed
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (selected) SELECTED_BG else Color.Transparent)
                                .clickable {
                                    speed = s
                                    player.setPlaybackSpeed(s)
                                    showSpeed = false
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                s.toString().removeSuffix(".0") + "X",
                                color = if (selected) ACCENT else WHITE,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }

        if (showQuality) {
            ButtonAnchoredPopup(anchor = anchorQuality, onDismiss = { showQuality = false }, width = 176.dp) {
                val rows = mutableListOf<Triple<Int, String, String>>()
                rows += Triple(0, "自动", "")
                qualities.forEach { h ->
                    val label = when {
                        h >= 1080 -> "1080P 高清 SDR"
                        h >= 720 -> "720P 准高清"
                        else -> h.toString() + "P 标清"
                    }
                    val badge = if (h >= 1080) "VIP尊享" else ""
                    rows += Triple(h, label, badge)
                }
                Column(
                    Modifier
                        .heightIn(max = 156.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    rows.forEach { row ->
                        val (h, label, badge) = row
                        val selected = selectedHeight == h
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (selected) SELECTED_BG else Color.Transparent)
                                .clickable {
                                    selectedHeight = h
                                    if (h == 0) {
                                        player.trackSelectionParameters = player.trackSelectionParameters
                                            .buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
                                    } else {
                                        val group = player.currentTracks.groups
                                            .filter { it.type == C.TRACK_TYPE_VIDEO }
                                            .firstOrNull { g ->
                                                (0 until g.length).any { g.getTrackFormat(it).height == h }
                                            }
                                        if (group != null) {
                                            player.trackSelectionParameters = player.trackSelectionParameters
                                                .buildUpon()
                                                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                                .build()
                                        }
                                    }
                                    showQuality = false
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, color = if (selected) ACCENT else WHITE, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            if (badge.isNotBlank()) Text(badge, color = Color(0xFFFFC061), fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        if (showEpisodes) {
            ButtonAnchoredPopup(anchor = anchorEpisodes, onDismiss = { showEpisodes = false }, width = 152.dp) {
                Text(
                    "选集（共 " + episodes.size + " 集）",
                    color = Color(0xFFAAAAAA),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 2.dp),
                )
                Column(
                    Modifier
                        .heightIn(max = 156.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    episodes.indices.forEach { i ->
                        val selected = i == currentEpisodeIndex
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(if (selected) SELECTED_BG else Color.Transparent)
                                .clickable {
                                    showEpisodes = false
                                    onSelectEpisode(i)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                (i + 1).toString() + ". " + episodes[i].name,
                                color = if (selected) ACCENT else WHITE,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        if (showMenu) {
            ButtonAnchoredPopup(anchor = anchorMenu, onDismiss = { showMenu = false }, width = 118.dp) {
                Column {
                    (0..1).forEach { idx ->
                        val label = if (idx == 0) "重新解析" else "退出全屏"
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showMenu = false
                                    if (idx == 0) onRetry() else onBack()
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(label, color = WHITE, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Divider() {
    Box(Modifier.width(1.dp).height(14.dp).background(Color(0x33FFFFFF)))
}

@Composable
private fun BarIcon(
    label: String,
    onBounds: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    onClick: () -> Unit,
) {
    Text(
        label,
        color = WHITE,
        fontSize = 12.sp,
        modifier = Modifier
            .then(
                if (onBounds != null) Modifier.onGloballyPositioned { c -> onBounds(c.boundsInWindow()) }
                else Modifier
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun BarText(
    label: String,
    onBounds: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    onClick: () -> Unit,
) {
    Text(
        label,
        color = WHITE,
        fontSize = 11.sp,
        modifier = Modifier
            .then(
                if (onBounds != null) Modifier.onGloballyPositioned { c -> onBounds(c.boundsInWindow()) }
                else Modifier
            )
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 4.dp),
    )
}

/**
 * 腾讯的做法：弹层就贴在「你点的那个按钮」正上方 —— 按钮在哪，弹层在哪。
 * anchor 是按钮在父容器里的矩形，所以直接用它算偏移。
 */
@Composable
private fun ButtonAnchoredPopup(
    anchor: androidx.compose.ui.geometry.Rect?,
    onDismiss: () -> Unit,
    width: Dp,
    content: @Composable () -> Unit,
) {
    var popupHeight by remember { mutableStateOf(0) }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            Modifier
                .width(width)
                .wrapContentHeight()
                .onSizeChanged { popupHeight = it.height }
                .offset {
                    val a = anchor
                    if (a == null) androidx.compose.ui.unit.IntOffset(0, 0)
                    else androidx.compose.ui.unit.IntOffset(
                        // 右边对齐按钮右边，向上贴在按钮上方 6dp
                        x = (a.right - width.toPx()).toInt().coerceAtLeast(0),
                        y = (a.top - popupHeight - 6 * density).toInt().coerceAtLeast(0),
                    )
                }
                .clip(RoundedCornerShape(8.dp))
                .background(POPUP_BG)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            content()
        }
    }
}

@Composable
private fun AnchoredPopup(
    onDismiss: () -> Unit,
    anchorEnd: Boolean,
    width: Dp = 150.dp,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            Modifier
                .align(if (anchorEnd) Alignment.BottomEnd else Alignment.BottomStart)
                .padding(bottom = 54.dp, end = 10.dp, start = 10.dp)
                .width(width)
                .wrapContentHeight()
                .clip(RoundedCornerShape(8.dp))
                .background(POPUP_BG)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            content()
        }
    }
}
