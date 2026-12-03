package me.rerere.rikkahub.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import kotlinx.coroutines.delay

/**
 * 开启动画：图片从纯背景色中淡入，随后逐渐缩小并淡出。
 *
 * **无缝设计**（三个都对齐才不会看出两段）：
 * 1. 背景色 [SplashBg] 必须与 values-v31/themes.xml 的
 *    windowSplashScreenBackground 完全一致 —— 系统那一层只画这个颜色。
 * 2. 系统 Splash 故意不放图标，避免"圆形小图标 → 方形大图"的形状跳变。
 * 3. 本动画开头用 [FADE_IN_MS] 让图片从全透明淡入，
 *    第一帧就是纯色，与系统帧像素级相同，交接处看不出切换。
 */
@Composable
fun SplashAnimationOverlay(
    onFinish: () -> Unit,
) {
    val enter = remember { Animatable(0f) }   // 淡入进度 0→1
    val scale = remember { Animatable(1f) }   // 缩小 1→END_SCALE
    val alpha = remember { Animatable(1f) }   // 淡出 1→0

    // 阶段一：从纯背景色淡入图片
    LaunchedEffect(Unit) {
        enter.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = FADE_IN_MS, easing = LinearEasing),
        )
    }

    // 阶段二：图片出现后开始缩小
    LaunchedEffect(Unit) {
        delay(FADE_IN_MS.toLong())
        scale.animateTo(
            targetValue = END_SCALE,
            animationSpec = tween(durationMillis = SCALE_MS, easing = FastOutSlowInEasing),
        )
        onFinish()
    }

    // 阶段三：缩到一半时淡出
    LaunchedEffect(Unit) {
        delay((FADE_IN_MS + FADE_DELAY_MS).toLong())
        alpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = FADE_MS, easing = LinearEasing),
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SplashBg),
        contentAlignment = Alignment.Center,
    ) {
        // 图片在整个过程中位置、尺寸连续变化，中途没有任何重建，
        // 所以不会出现"跳一下"的观感
        Image(
            painter = painterResource(R.drawable.splash_logo),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(START_DP.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .alpha(alpha.value * enter.value),
        )
    }
}

/** 必须与 themes.xml 里 windowSplashScreenBackground 一致，改一处就要改另一处。 */
internal val SplashBg = Color(0xFFFFFDFB)

private const val START_DP = 220           // 起始尺寸
private const val FADE_IN_MS = 160         // 从纯背景色淡入
private const val SCALE_MS = 620           // 缩小耗时
private const val FADE_DELAY_MS = 240      // 淡出相对开始缩小的延迟
private const val FADE_MS = 380            // 淡出耗时
private const val END_SCALE = 0.42f        // 最终缩到 42%
