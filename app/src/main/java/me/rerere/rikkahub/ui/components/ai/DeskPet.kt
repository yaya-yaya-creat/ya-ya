package me.rerere.rikkahub.ui.components.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.random.Random

/** 桌宠状态：对应 assets/pets/kuroneko 下的三段序列帧图集 */
enum class PetState(val file: String) {
    IDLE("idle"),
    TYPING("typing"),
    THINKING("thinking"),
}

private const val PET_DIR = "pets/kuroneko"
private const val FADE_MS = 200
private const val HANDOFF_MS = 220

private data class Sheet(
    val bitmap: Bitmap,
    val frameWidth: Int,
    val frameHeight: Int,
    val cols: Int,
    val frames: Int,
    val fps: Int,
)

private object PetPack {
    private var loaded = false
    /** pack.json 是否真的读到了；false 时调用方应完全不渲染，别留空阴影 */
    private var available = false
    private var fps = 10
    private val states = mutableMapOf<String, JSONObject>()
    private val transitions = mutableMapOf<String, JSONObject>()
    private val cache = mutableMapOf<String, Sheet>()

    private fun ensure(context: Context) {
        if (loaded) return
        // 精简包（开源版）不带桌宠资源，缺包时静默降级为「不显示桌宠」，
        // 不能让 FileNotFoundException 顺着 LaunchedEffect 冒到主线程把 App 打死。
        loaded = true
        available = false
        runCatching {
            val root = JSONObject(
                context.assets.open(PET_DIR + "/pack.json").bufferedReader().use { it.readText() }
            )
            fps = root.optInt("fps", 10)
            root.optJSONObject("states")?.let { st ->
                st.keys().forEach { k -> states[k] = st.getJSONObject(k) }
            }
            root.optJSONObject("transitions")?.let { tr ->
                tr.keys().forEach { k -> transitions[k] = tr.getJSONObject(k) }
            }
            available = true
        }.onFailure {
            android.util.Log.w("DeskPet", "pet pack unavailable: " + it.message)
        }
    }

    fun isAvailable(context: Context): Boolean {
        ensure(context)
        return available
    }

    /** 只保留最近两个图集，其余立即回收，避免 native heap 越积越大 */
    private fun trimCache(keep: String) {
        if (cache.size <= 1) return
        val victims = cache.keys.filter { it != keep }.take(cache.size - 1)
        victims.forEach { k ->
            runCatching { cache.remove(k) }   // 只解除引用，交给 GC；recycle 会导致正在绘制的帧崩溃
        }
    }

    suspend fun state(context: Context, name: String): Sheet? =
        // thinking 的源视频里腿部被裁掉了（只有上半身），直接用 idle 图集 +
        // 播放端的倾斜/呼吸表现"思考"，保证全身一致
        sheet(context, if (name == "thinking") "idle" else name, false)

    suspend fun transition(context: Context, key: String): Sheet? = sheet(context, key, true)

    fun hasTransition(context: Context, key: String): Boolean {
        ensure(context)
        return transitions.containsKey(key)
    }

    private suspend fun sheet(context: Context, name: String, isTransition: Boolean): Sheet? =
        withContext(Dispatchers.IO) {
            ensure(context)
            val meta = (if (isTransition) transitions[name] else states[name]) ?: return@withContext null
            cache[name] ?: runCatching {
                val entry = PET_DIR + "/" + meta.getString("file")
                // 只用整数倍采样：96dp@3x≈288px，帧宽 360px → 不采样才清晰（内存靠"只留一张"控制）
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 1 }
                val bmp = context.assets.open(entry).use {
                    BitmapFactory.decodeStream(it, null, opts)
                } ?: context.assets.open(entry).use { BitmapFactory.decodeStream(it) }
                val scale = if (bmp.width * 4 <= meta.optInt("frameWidth", 360) * meta.optInt("cols", 6) + 4) 1 else 1
                Sheet(
                    bitmap = bmp,
                    frameWidth = bmp.width / meta.optInt("cols", 6),
                    frameHeight = bmp.height / ((meta.optInt("frames", 36) + meta.optInt("cols", 6) - 1) / meta.optInt("cols", 6)),
                    cols = meta.optInt("cols", 6),
                    frames = meta.optInt("frames", 36),
                    fps = fps,
                ).also { cache[name] = it; trimCache(name) }
            }.getOrNull()
        }
}

@Composable
fun DeskPet(
    state: PetState,
    modifier: Modifier = Modifier,
    width: Dp = 96.dp,
    opacity: Float = 1f,
) {
    val context = LocalContext.current
    // 精简包没有 pets 资源：直接不渲染，否则底下的椭圆阴影会留下一条黑影
    if (!PetPack.isAvailable(context)) return

    val scope = rememberCoroutineScope()

    var loop by remember { mutableStateOf<Sheet?>(null) }
    var outgoing by remember { mutableStateOf<Sheet?>(null) }
    var trans by remember { mutableStateOf<Sheet?>(null) }
    var handoff by remember { mutableStateOf<Sheet?>(null) }
    var handoffFrame by remember { mutableIntStateOf(0) }
    var transProgress by remember { mutableStateOf(0f) }
    var frame by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    // 用来取消"上一段还在播的过渡"，避免两次过渡叠加/闪回
    var transitionToken by remember { mutableIntStateOf(0) }
    val fade = remember { Animatable(1f) }
    val handoffFade = remember { Animatable(1f) }
    val heart = remember { Animatable(0f) }
    var showHeart by remember { mutableStateOf(false) }
    var prevState by remember { mutableStateOf<PetState?>(null) }

    // 播放一段过渡，结束后平滑交接到目标状态的循环
    suspend fun playTransition(key: String, target: PetState) {
        var myHandoffPending = false
        val t = PetPack.transition(context, key)
        if (t != null) {
            val myToken = ++transitionToken
            busy = true
            trans = t
            transProgress = 0f
            val durationMs = (t.frames.toFloat() / t.fps.coerceAtLeast(1) * 1000f)
            var startNs = 0L
            while (true) {
                val p01 = withFrameNanos { now ->
                    if (startNs == 0L) startNs = now
                    ((now - startNs) / 1_000_000f / durationMs).coerceIn(0f, 1f)
                }
                // smoothstep：两端慢、中间快，消除起步/收尾的硬推
                if (myToken != transitionToken) return
                transProgress = p01 * p01 * (3f - 2f * p01)
                if (p01 >= 1f) break
            }
            // 先解码目标图集，再清 trans：否则解码那 80~150ms 画布上没有图集 = 闪一下
            val nextSheet = PetPack.state(context, target.file)
            handoff = t
            handoffFrame = t.frames - 1
            myHandoffPending = true
            loop = nextSheet
            frame = 0
            trans = null
        } else {
            handoff = null
        }
        val next = loop
        if (myHandoffPending && next != null) {
            // 同一帧内：写入新循环图集 + 清掉过渡，避免中间出现"什么都没有"的空白帧
            loop = next
            frame = 0
            trans = null
            handoffFade.snapTo(0f)
            handoffFade.animateTo(1f, tween(HANDOFF_MS, easing = FastOutSlowInEasing))
            handoff = null
            busy = false
            return
        }
        val prev = loop
        if (prev != null && prev !== next && handoff == null) {
            outgoing = prev
            loop = next
            frame = 0
            fade.snapTo(0f)
            fade.animateTo(1f, tween(FADE_MS, easing = FastOutSlowInEasing))
            outgoing = null
        } else {
            loop = next
            frame = 0
            if (handoff != null) {
                handoffFade.snapTo(0f)
                handoffFade.animateTo(1f, tween(HANDOFF_MS, easing = FastOutSlowInEasing))
                handoff = null
            }
        }
        busy = false
    }

    LaunchedEffect(state) {
        val from = prevState
        prevState = state
        val key = if (from != null) from.file + "->" + state.file else ""
        if (key.isNotEmpty() && PetPack.hasTransition(context, key)) {
            playTransition(key, state)
        } else {
            val next = PetPack.state(context, state.file) ?: return@LaunchedEffect
            val prev = loop
            if (prev != null && prev !== next) {
                outgoing = prev
                loop = next
                frame = 0
                fade.snapTo(0f)
                fade.animateTo(1f, tween(FADE_MS, easing = FastOutSlowInEasing))
                outgoing = null
            } else {
                loop = next
                frame = 0
            }
        }
    }

    // 待机随机动作：歪头 / 坐起两种轮换，6~12 秒一次
    LaunchedEffect(state) {
        if (state != PetState.IDLE) return@LaunchedEffect
        var round = 0
        while (true) {
            delay(Random.nextLong(6_000L, 12_000L))
            if (!busy && trans == null) {
                if (round % 2 == 0) {
                    playTransition("idle->thinking", PetState.IDLE)
                    delay(500)
                    playTransition("thinking->idle", PetState.IDLE)
                } else {
                    playTransition("idle->typing", PetState.IDLE)
                    delay(700)
                    playTransition("typing->idle", PetState.IDLE)
                }
                round += 1
            }
        }
    }

    LaunchedEffect(loop) {
        val s = loop ?: return@LaunchedEffect
        val perFrame = 1_000_000_000L / s.fps.coerceAtLeast(1)
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) last = now
                if (now - last >= perFrame) {
                    last = now
                    frame = (frame + 1) % s.frames.coerceAtLeast(1)
                }
            }
        }
    }

    val transition = rememberInfiniteTransition(label = "pet")
    val wave by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    PetState.THINKING -> 2000
                    PetState.TYPING -> 900
                    PetState.IDLE -> 2400
                },
                easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "wave",
    )

    val shown = trans ?: loop
    val aspect = (shown?.frameHeight ?: 314).toFloat() / (shown?.frameWidth ?: 360).toFloat()
    val petHeight = width * aspect
    val fadeValue = fade.value
    val handoffValue = handoffFade.value

    Box(modifier = modifier, contentAlignment = Alignment.BottomCenter) {
        Canvas(
            Modifier
                .width(width)
                .height(10.dp)
                .offset(y = 3.dp),
        ) {
            drawOval(
                color = Color.Black.copy(alpha = 0.16f * opacity),
                topLeft = Offset(size.width * 0.2f, 0f),
                size = Size(size.width * 0.6f, size.height),
            )
        }

        Box(contentAlignment = Alignment.BottomCenter) {
            Canvas(
                modifier = Modifier
                    .width(width)
                    .height(petHeight)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        // 摸头：歪头一下 + 冒爱心
                        // 摸头只做"爱心 + 轻微弹一下"，不再播过渡段：
                        // 过渡播放要走帧循环，和主线程绘制叠在一起容易卡死/闪退。
                        showHeart = true
                        scope.launch {
                            heart.snapTo(0f)
                            heart.animateTo(1f, tween(900))
                            delay(120)
                            showHeart = false
                        }
                    }
                    .graphicsLayer {
                        val w = wave
                        translationY = (if (state == PetState.THINKING) -2.dp else -4.dp).toPx() * w
                        translationX = (w - 0.5f) * 4.dp.toPx()
                        scaleY = 1f + 0.045f * (1f - w)
                        scaleX = 1f - 0.015f * (1f - w)
                        rotationZ = when (state) {
                            PetState.THINKING -> 0f
                            PetState.TYPING -> (w - 0.5f) * 4.5f
                            PetState.IDLE -> (w - 0.5f) * 2.2f
                        }
                        alpha = opacity
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    },
            ) {
                val dw = size.width.toInt()
                val dh = size.height.toInt()

                fun drawSheet(s: Sheet?, idx: Int, alphaMul: Float) {
                    if (s == null || alphaMul <= 0.01f) return
                    val img = s.bitmap.asImageBitmap()
                    val cols = s.cols.coerceAtLeast(1)
                    val col = idx % cols
                    val row = idx / cols
                    if ((row + 1) * s.frameHeight > img.height) return
                    drawImage(
                        image = img,
                        srcOffset = IntOffset(col * s.frameWidth, row * s.frameHeight),
                        srcSize = IntSize(s.frameWidth, s.frameHeight),
                        dstOffset = IntOffset(0, 0),
                        dstSize = IntSize(dw, dh),
                        alpha = opacity * alphaMul,
                    )
                }

                val t = trans
                when {
                    t != null -> {
                        // 只画单帧：叠加相邻帧会出现"两个视频重叠"的重影
                        val idx = (transProgress * (t.frames - 1)).toInt().coerceIn(0, t.frames - 1)
                        drawSheet(t, idx, 1f)
                    }
                    else -> {
                        handoff?.let { drawSheet(it, handoffFrame, 1f - handoffValue) }
                        outgoing?.let { drawSheet(it, frame, 1f - fadeValue) }
                        loop?.let { drawSheet(it, frame, if (handoff != null) handoffValue else fadeValue) }
                    }
                }
            }

            // 思考指示：头顶三个依次跳动的小点（原视频缺腿，靠这个表达"在想"）
            if (state == PetState.THINKING) {
                Canvas(modifier = Modifier.width(width).height(petHeight)) {
                    val w = wave
                    val baseY = size.height * 0.12f
                    val r = size.width * 0.030f
                    val gap = size.width * 0.085f
                    for (i in 0 until 3) {
                        val phase = ((w + i * 0.28f) % 1f)
                        val lift = (kotlin.math.sin(phase * Math.PI).toFloat()) * size.height * 0.05f
                        val alpha = 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin(phase * Math.PI)).toFloat()
                        drawCircle(
                            color = Color(0xFF7C9CF5).copy(alpha = alpha),
                            radius = r,
                            center = Offset(size.width * 0.72f + gap * i, baseY - lift),
                        )
                    }
                }
            }

            // 摸头爱心
            if (showHeart) {
                Canvas(modifier = Modifier.width(width).height(petHeight)) {
                    val p = heart.value
                    val alpha = (1f - p).coerceIn(0f, 1f)
                    val rise = p * size.height * 0.55f
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.55f - rise
                    drawCircle(
                        color = Color(0xFFFF6B8A).copy(alpha = alpha * 0.9f),
                        radius = size.width * 0.055f,
                        center = Offset(cx, cy),
                    )
                    drawCircle(
                        color = Color(0xFFFF6B8A).copy(alpha = alpha * 0.75f),
                        radius = size.width * 0.04f,
                        center = Offset(cx - size.width * 0.16f, cy + size.height * 0.06f),
                    )
                    drawCircle(
                        color = Color(0xFFFF6B8A).copy(alpha = alpha * 0.6f),
                        radius = size.width * 0.032f,
                        center = Offset(cx + size.width * 0.18f, cy - size.height * 0.04f),
                    )
                }
            }
        }
    }
}
