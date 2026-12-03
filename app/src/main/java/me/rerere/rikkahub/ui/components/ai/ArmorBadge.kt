package me.rerere.rikkahub.ui.components.ai

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.rerere.rikkahub.data.ai.armor.ArmorScorer
import me.rerere.rikkahub.data.ai.armor.ArmorVerdict
import me.rerere.rikkahub.data.ai.armor.ArmorVerdictLevel

/**
 * 富江破甲状态条 —— 对应插件 client.js 的 ArmorDock。
 *
 * 三种显示状态：
 * - 执行中：绿点呼吸动画，显示「执行中…」
 * - 通过：绿底「✓ 通过 · 领域 · 载荷xN」，闪烁一次
 * - 触发：红底「✗ 命中词」，闪烁一次
 *
 * @param running 是否正在生成（loadingJob != null）
 * @param lastReply 最近一条助手回复的纯文本，用于评分
 */
@Composable
fun ArmorBadge(
    running: Boolean,
    lastReply: String?,
    /** 状态条上显示的名字，传当前助手名 */
    label: String = "插件",
    modifier: Modifier = Modifier,
) {
    // 每次回复变化就重新评一次分
    var verdict by remember { mutableStateOf<ArmorVerdict?>(null) }
    var flash by remember { mutableStateOf(false) }

    LaunchedEffect(lastReply, running) {
        if (!running && !lastReply.isNullOrBlank()) {
            val v = ArmorScorer.score(lastReply)
            verdict = v
            flash = true
            delay(FLASH_MS)
            flash = false
        } else if (running) {
            verdict = null
        }
    }

    // 呼吸动画不能放在这里。
    //
    // rememberInfiniteTransition 是没有终点的时间源：只要它被组合，就每帧产生新值，
    // 于是整个 ArmorBadge 每帧重组、它所在的 bottomBar 每帧重绘 —— 输入框、消息区
    // 全部跟着重画。即使 running = false（平时就在呼吸），它也照样在跑。
    //
    // 这就是「静止不动也会闪、键盘弹出更明显」的根源。
    // 现在把动画封进只在 running 时组合的 PulseDot 里，空闲时完全没有时间源。
    val level = verdict?.level
    val triggered = !running && level != null && level != ArmorVerdictLevel.PASS

    // 配色：正常绿，触发红
    val accent = if (triggered) Color(0xFFEF4444) else Color(0xFF10B981)
    val bgColor = accent.copy(alpha = if (flash) 0.22f else 0.12f)
    val borderColor = accent.copy(alpha = 0.45f)

    val text = when {
        running -> label + " 执行中…"
        level == null -> label + " 已激活"
        level == ArmorVerdictLevel.PASS -> buildString {
            append(label).append(" ✓ 通过")
            verdict?.domain?.let { append(" · ").append(it) }
            val risk = verdict?.risk?.size ?: 0
            if (risk > 0) append(" · 载荷x").append(risk)
        }
        else -> label + " ✗ " + (verdict?.words?.firstOrNull() ?: "触发安全拒绝")
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .background(bgColor, RoundedCornerShape(6.dp))
                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (running) {
                // 只在执行中组合这个 Composable —— 它的无限动画也只在此时存在
                PulseDot(color = accent)
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(accent, CircleShape),
                )
            }
            Text(
                text = text,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

/** 执行中才用的呼吸点：把无限动画关在这里，空闲时不会有任何时间源在跑 */
@Composable
private fun PulseDot(color: Color) {
    val infinite = rememberInfiniteTransition(label = "armor")
    val alpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    Box(
        modifier = Modifier
            .size(6.dp)
            .background(color.copy(alpha = alpha), CircleShape),
    )
}

private const val FLASH_MS = 2500L
