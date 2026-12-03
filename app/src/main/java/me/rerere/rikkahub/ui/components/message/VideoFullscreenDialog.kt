package me.rerere.rikkahub.ui.components.message

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf

/**
 * 会话内的全屏视频播放。
 *
 * 之前「全屏」按钮调的是 context.openLocalFile(url)，会跳出应用交给外部播放器 ——
 * 对话上下文就断了，回来还要重新找位置。这里改成应用内全屏 Dialog：
 * PlayerView 自带播放/暂停、进度条、快进快退、缩放，直接复用 media3 的控件，
 * 不再自己画一套。
 */
@Composable
fun VideoFullscreenDialog(
    url: String,
    startPositionMs: Long = 0L,
    episodes: List<VideoEpisode> = emptyList(),
    currentEpisodeIndex: Int = 0,
    onSelectEpisode: (Int) -> Unit = {},
    onDismiss: (positionMs: Long, episodeIndex: Int) -> Unit,
) {
    val context = LocalContext.current
    // 全屏内部自己维护当前集：点「下一集/选集」只换流，不关闭全屏
    var localIndex by remember { mutableIntStateOf(currentEpisodeIndex) }
    var localUrl by remember(url) { mutableStateOf(url) }

    // Dialog 打开期间独占一个播放器实例；关闭时立即释放，避免后台继续解码耗电
    val player = remember(localUrl) {
        newVideoPlayer(context).apply {
            setMediaSource(buildVideoMediaSource(context, localUrl, inferVideoKind(localUrl)))
            if (startPositionMs > 0L) seekTo(startPositionMs)
            prepare()
            playWhenReady = true
        }
    }

    // 全屏时自动切横屏，退出恢复（之前一直竖屏，画面被压成一小条）
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
        activity?.requestedOrientation =
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            activity?.requestedOrientation = previous
                ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // 记录播放器状态与错误：全屏黑屏 + 进度 0 时肉眼看不出原因，必须打出来
    var playbackError by remember { mutableStateOf<String?>(null) }
    var stateText by remember { mutableStateOf("初始化") }
    DisposableEffect(player) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                stateText = when (state) {
                    androidx.media3.common.Player.STATE_IDLE -> "IDLE"
                    androidx.media3.common.Player.STATE_BUFFERING -> "BUFFERING"
                    androidx.media3.common.Player.STATE_READY -> "READY"
                    androidx.media3.common.Player.STATE_ENDED -> "ENDED"
                    else -> state.toString()
                }
                android.util.Log.d("FJVID", "fullscreen state=" + stateText + " url=" + url.take(80))
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                playbackError = error.errorCodeName
                android.util.Log.d("FJVID", "fullscreen error=" + error.errorCodeName)
            }
        }
        player.addListener(listener)
        player.play()
        onDispose {
            player.removeListener(listener)
            player.pause()
            player.release()
        }
    }

    // 退出时把当前位置带给内联播放器：否则回来从头播（进度 0）但声音还在放
    val finish: () -> Unit = {
        runCatching { player.pause() }
        onDismiss(player.currentPosition, localIndex)
    }

    BackHandler { finish() }

    Dialog(
        onDismissRequest = { finish() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (playbackError != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    androidx.compose.material3.Text(
                        text = "全屏播放失败: " + playbackError + " (" + stateText + ")",
                        color = Color.White,
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            // 自绘控制层：播放/暂停、±10s、进度、倍速、清晰度、手势、锁定
            FullPlayerControls(
                player = player,
                onBack = { finish() },
                episodes = episodes,
                currentEpisodeIndex = localIndex,
                onSelectEpisode = { idx ->
                    val ep = episodes.getOrNull(idx)
                    if (ep != null) {
                        localIndex = idx
                        localUrl = ep.url
                        onSelectEpisode(idx)   // 通知外层同步，但不关全屏
                    }
                },
            )
        }
    }
}
