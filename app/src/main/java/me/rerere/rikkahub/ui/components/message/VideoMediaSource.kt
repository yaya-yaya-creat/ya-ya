package me.rerere.rikkahub.ui.components.message

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource

internal const val VIDEO_UA =
    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

/** 播放器要按容器类型建不同的 MediaSource；类型判断错就会 */
enum class VideoKind { HLS, PROGRESSIVE }

/**
 * 先按 URL 猜一次，猜不准时靠运行期回退（见 ChatMessageVideoPlayer 里的 onPlayerError）。
 *
 * 之前「认不出来就当 HLS」是错的：聚合源里不少地址其实是没有扩展名的 mp4，
 * 强行当 HLS 解析会抛 ERROR_CODE_PARSING_MANIFEST_MALFORMED。
 * 现在认不出来默认按 progressive（mp4 兼容面最大），失败再自动换 HLS。
 */
internal fun inferVideoKind(url: String): VideoKind {
    val lower = url.lowercase()
    return when {
        lower.contains(".m3u8") -> VideoKind.HLS
        lower.contains(".mpd") -> VideoKind.PROGRESSIVE
        lower.contains(".mp4") -> VideoKind.PROGRESSIVE
        lower.contains(".webm") -> VideoKind.PROGRESSIVE
        lower.contains(".mkv") -> VideoKind.PROGRESSIVE
        // 没有扩展名：先当 mp4 试，失败了播放器会自动回退到 HLS
        else -> VideoKind.PROGRESSIVE
    }
}

internal fun buildVideoMediaSource(context: Context, url: String, kind: VideoKind): MediaSource {
    val origin = runCatching {
        val u = android.net.Uri.parse(url)
        u.scheme + "://" + u.host + "/"
    }.getOrNull().orEmpty()

    // 用 OkHttp 数据源：和搜索共用一套 DoH 解析，源域名被污染也能连上
    val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
        me.rerere.rikkahub.data.net.VideoNet.client
    )
        .setUserAgent(VIDEO_UA)
        .apply {
            if (origin.isNotBlank()) {
                setDefaultRequestProperties(
                    mapOf("Referer" to origin, "Origin" to origin.trimEnd('/'))
                )
            }
        }
    val ds = DefaultDataSource.Factory(context, http)

    val lower = url.lowercase()
    return when (kind) {
        VideoKind.HLS -> HlsMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(url))

        VideoKind.PROGRESSIVE -> {
            val item = MediaItem.Builder().setUri(url).apply {
                when {
                    lower.contains(".webm") -> setMimeType(MimeTypes.VIDEO_WEBM)
                    lower.contains(".mkv") -> setMimeType(MimeTypes.VIDEO_MATROSKA)
                    lower.contains(".mp4") -> setMimeType(MimeTypes.VIDEO_MP4)
                    else -> Unit // 交给 media3 自己嗅探
                }
            }.build()
            ProgressiveMediaSource.Factory(ds).createMediaSource(item)
        }
    }
}

/** 从任意 Context 找宿主 Activity（全屏要它来切横屏） */
internal fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * 统一的播放器工厂：大缓冲 + 视频码率/分辨率上限。
 *
 * 「老是缓冲」的两个典型原因都在这处理：
 *  1) 默认 LoadControl 缓冲太小（min 30s 没给够），网速一抖就重新缓冲 → 加大窗口
 *  2) HLS 主播放列表里最高档往往是 4K/高码率，手机网速撑不住 → 限制播放档位，
 *     让 ExoPlayer 自动挑 720p 以内的流（源没有多档时这条不生效，不影响播放）
 */
internal fun newVideoPlayer(context: Context): androidx.media3.exoplayer.ExoPlayer {
    val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            30_000,   // minBufferMs：至少缓冲 30 秒才敢停
            120_000,  // maxBufferMs
            2_000,    // bufferForPlaybackMs：起播阈值（快速出画面）
            5_000,    // bufferForPlaybackAfterRebufferMs：重缓冲后要补够 5 秒
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    // 之前这里把码率/分辨率限死在 2.5Mbps / 1280×720，源有 1080P 也会被过滤掉，
    // 观感就是「720P 太糊」。现在放宽到 1080P / 12Mbps：
    //  - 1080P 的档位会出现在清晰度列表里，可以手动选
    //  - 带宽够就自动跑 1080P，不够时 ExoPlayer 自己降档
    val trackSelection = androidx.media3.common.TrackSelectionParameters.Builder()
        .setMaxVideoBitrate(12_000_000)
        .setMaxVideoSize(1920, 1080)
        .build()

    val player = androidx.media3.exoplayer.ExoPlayer.Builder(context)
        .setLoadControl(loadControl)
        .setHandleAudioBecomingNoisy(true)
        .build()
    player.trackSelectionParameters = trackSelection
    return player
}
