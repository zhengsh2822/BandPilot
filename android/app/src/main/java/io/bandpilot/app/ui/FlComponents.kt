package io.bandpilot.app.ui

import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.ViewConfiguration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** G2 连续曲率（超椭圆 / squircle）圆角；圆角达到短边一半时退化为正圆端头胶囊。 */
class SquircleShape(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return Outline.Generic(Path())
        val r = with(density) { radius.toPx() }.coerceAtLeast(0f)
        val maxR = min(w, h) / 2f
        if (r >= maxR - 0.01f) {
            return RoundedCornerShape(percent = 50).createOutline(size, layoutDirection, density)
        }
        val p = Path()
        p.moveTo(r, 0f)
        p.lineTo(w - r, 0f)
        corner(p, w - r, r, r, -90.0, 0.0)
        p.lineTo(w, h - r)
        corner(p, w - r, h - r, r, 0.0, 90.0)
        p.lineTo(r, h)
        corner(p, r, h - r, r, 90.0, 180.0)
        p.lineTo(0f, r)
        corner(p, r, r, r, 180.0, 270.0)
        p.close()
        return Outline.Generic(p)
    }

    private fun corner(p: Path, cx: Float, cy: Float, r: Float, from: Double, to: Double) {
        for (i in 0..SAMPLES) {
            val a = Math.toRadians(from + (to - from) * i / SAMPLES)
            val c = cos(a)
            val s = sin(a)
            val dx = (if (c >= 0) 1 else -1) * abs(c).pow(2.0 / N) * r
            val dy = (if (s >= 0) 1 else -1) * abs(s).pow(2.0 / N) * r
            p.lineTo(cx + dx.toFloat(), cy + dy.toFloat())
        }
    }

    private companion object {
        const val N = 2.55
        const val SAMPLES = 22
    }
}

val PillShape = RoundedCornerShape(percent = 50)

@Composable
fun flSquircle(radius: Dp): Shape = remember(radius) { SquircleShape(radius) }

/** 卡片：分层填充、无边框；可选主色光晕（Hero 卡）。 */
@Composable
fun FlCard(
    colors: FlColors,
    modifier: Modifier = Modifier,
    radius: Dp = 30.dp,
    glow: Boolean = false,
    padH: Dp = 20.dp,
    padV: Dp = 18.dp,
    bottomMargin: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = flSquircle(radius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = bottomMargin)
            .clip(shape)
            .drawBehind {
                drawRect(colors.card)
                if (glow) {
                    val w = size.width
                    val h = size.height
                    val cx = w * 0.86f
                    val cy = h * 0.94f
                    val rad = max(w, h) * (if (colors.dark) 0.78f else 0.66f)
                    val a = if (colors.dark) 0.22f else 0.12f
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.primary.copy(alpha = a),
                                colors.primary.copy(alpha = a * 0.35f),
                                colors.primary.copy(alpha = 0f),
                            ),
                            center = Offset(cx, cy),
                            radius = rad.coerceAtLeast(1f),
                        )
                    )
                }
            }
            .padding(horizontal = padH, vertical = padV),
        content = content,
    )
}

@Composable
fun FlDivider(colors: FlColors, top: Dp = 0.dp, bottom: Dp = 0.dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(top = top, bottom = bottom)
            .height(1.dp)
            .background(colors.hairline)
    )
}

@Composable
fun FlVSpace(height: Dp) {
    Spacer(Modifier.height(height))
}

@Composable
fun FlChip(
    text: String,
    fg: Color,
    bg: Color,
    modifier: Modifier = Modifier,
    stroke: Color? = null,
    sizeSp: Float = 11f,
    bold: Boolean = false,
    hPad: Dp = 9.dp,
    vPad: Dp = 4.dp,
) {
    Box(
        modifier = modifier
            .clip(PillShape)
            .background(bg)
            .then(if (stroke != null) Modifier.border(1.dp, stroke, PillShape) else Modifier)
            .padding(horizontal = hPad, vertical = vPad),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = sizeSp.sp,
            fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
fun FlButton(
    text: String,
    colors: FlColors,
    modifier: Modifier = Modifier,
    icon: FlIconKind? = null,
    primary: Boolean = true,
    bgColor: Color? = null,
    fgColor: Color? = null,
    outlineColor: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = bgColor ?: if (primary) colors.primary else colors.block
    val fg = fgColor ?: if (primary) colors.onPrimary else colors.text
    val iconTint = if (bgColor != null) fg else if (primary) colors.onPrimary else colors.text2
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.55f)
            .clip(PillShape)
            .background(bg)
            .then(if (outlineColor != null) Modifier.border(1.5.dp, outlineColor, PillShape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            FlIcon(icon, 19.dp, iconTint)
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, color = fg, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun FlRoundIconButton(
    kind: FlIconKind,
    colors: FlColors,
    size: Dp = 42.dp,
    iconSize: Dp = 19.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val dark = colors.dark
    // 浅色模式下原半透明白玻璃在浅灰页面上几乎无对比，改为实色白底 + 深色描边 + 深色图标
    val borderBrush = if (dark) {
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.35f))
        )
    } else {
        Brush.verticalGradient(
            listOf(colors.text.copy(alpha = 0.22f), colors.text.copy(alpha = 0.14f))
        )
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .drawBehind {
                if (dark) {
                    drawRect(colors.block.copy(alpha = 0.62f))
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.14f), Color.Transparent, Color.White.copy(alpha = 0.07f))
                        )
                    )
                } else {
                    drawRect(brush = Brush.verticalGradient(listOf(Color.White, Color(0xFFEDF0F4))))
                }
            }
            .border(width = 1.2.dp, brush = borderBrush, shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        FlIcon(kind, iconSize, if (dark) colors.text2 else colors.text)
    }
}

/** 评分环：FlClash PercentRing 风格 60 刻度环（每 5 格加长）。 */
@Composable
fun FlScoreRing(
    score: Double,
    caption: String,
    colors: FlColors,
    modifier: Modifier = Modifier,
    size: Dp = 86.dp,
    animate: Boolean = true,
) {
    val target = score.coerceIn(0.0, 100.0).toFloat()
    val animated by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(680, easing = LinearOutSlowInEasing),
        label = "score",
    )
    val shown = if (animate) animated else target
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension
        if (s <= 0f) return@Canvas
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val scale = s / 132f
        val outer = s / 2f - 4f * scale
        val count = 60
        val lit = (shown.coerceIn(0f, 100f) / 100f * count).roundToInt()
        drawIntoCanvas { canvas ->
            val c = canvas.nativeCanvas
            val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = max(2.4f * scale * (density / 2.75f).coerceAtLeast(1f), 1.2f * density)
                strokeCap = Paint.Cap.ROUND
            }
            val primary = colors.primary.toArgb()
            val inset = colors.inset.toArgb()
            for (i in 0 until count) {
                val angle = i.toFloat() / count * Math.PI.toFloat() * 2f - Math.PI.toFloat() / 2f
                val inner = outer - (if (i % 5 == 0) 13f else 8f) * scale
                val dx = cos(angle)
                val dy = sin(angle)
                tick.color = if (i < lit) primary else inset
                c.drawLine(cx + dx * outer, cy + dy * outer, cx + dx * inner, cy + dy * inner, tick)
            }
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colors.text.toArgb()
                textAlign = Paint.Align.CENTER
                typeface = typefaceMedium()
                textSize = 26.sp.toPx()
                fontFeatureSettings = "tnum"
            }
            val numY = cy + tp.textSize * 0.10f
            c.drawText(shown.roundToInt().toString(), cx, numY, tp)
            val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colors.text3.toArgb()
                textAlign = Paint.Align.CENTER
                textSize = 9.5.sp.toPx()
            }
            c.drawText(caption, cx, numY + 15.sp.toPx(), cp)
        }
    }
}

@Composable
fun FlProgressBar(percent: Int, colors: FlColors, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val r = h / 2f
        drawRoundRect(color = colors.primary.copy(alpha = 0.16f), size = Size(w, h), cornerRadius = CornerRadius(r, r))
        val fw = w * percent.coerceIn(0, 100) / 100f
        if (fw > 0f) {
            drawRoundRect(color = colors.primary, size = Size(fw.coerceAtLeast(h), h), cornerRadius = CornerRadius(r, r))
        }
    }
}

// ---------------------------------------------------------------------------
// 分段控件：FlClash / iOS 27 SegmentedControl 的弹簧物理 Compose 实现
// 44dp 轨道 + 主色透镜：按下/拖动抬升并拉伸，文字按透镜裁剪反色，按下未选中项文字变暗
// ---------------------------------------------------------------------------

private const val SEG_INSET = 4.0
private const val SEG_H = 44.0
private const val SEG_THUMB_H = 36.0
private const val SEG_RATIO = SEG_THUMB_H / 28.0
// 按下/拖动时透镜外扩量：旧版 12/8dp×RATIO（≈15.4/10.3dp）放大过多，边缘会被卡片/屏幕裁剪，收敛到 6/4dp
private const val SEG_LIFT_X = 6.0
private const val SEG_LIFT_Y = 4.0
private const val SEG_REACH = 12.0
private const val SEG_LIFT_K = 600.0
private const val SEG_LIFT_C = 48.0
private const val SEG_SLIDE_K = 240.25
private const val SEG_SLIDE_C = 26.35
// 速度拉伸系数（速度单位 dp/s，与旧版 View 版一致；此前误用 px/s 导致拉伸过大被裁剪）
private const val SEG_STRETCH_GAIN = 5.0e-5
private const val SEG_STRETCH_AREA = 1.07
private const val SEG_OVER_Y = 8.0

private val SegLiftSpec = spring<Float>(
    dampingRatio = (SEG_LIFT_C / (2.0 * sqrt(SEG_LIFT_K))).toFloat(),
    stiffness = SEG_LIFT_K.toFloat(),
)
private val SegSlideSpec = spring<Float>(
    dampingRatio = (SEG_SLIDE_C / (2.0 * sqrt(SEG_SLIDE_K))).toFloat(),
    stiffness = SEG_SLIDE_K.toFloat(),
)

@Composable
fun FlSegmentedControl(
    items: List<String>,
    selected: Int,
    colors: FlColors,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    tag: String? = null,
) {
    val count = items.size
    if (count == 0) return
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val x = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    var widthPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var pressedIndex by remember { mutableIntStateOf(-1) }
    var initialised by remember { mutableStateOf(false) }
    val currentSelected = rememberUpdatedState(selected.coerceIn(0, count - 1))
    val currentOnSelect = rememberUpdatedState(onSelect)
    val currentOnLongPress = rememberUpdatedState(onLongPress)

    val insetPx = with(density) { SEG_INSET.dp.toPx() }
    val hPx = with(density) { SEG_H.dp.toPx() }
    val thumbHPx = with(density) { SEG_THUMB_H.dp.toPx() }
    val overPx = with(density) { SEG_OVER_Y.dp.toPx() }
    val liftXPx = with(density) { SEG_LIFT_X.dp.toPx() }
    val liftYPx = with(density) { SEG_LIFT_Y.dp.toPx() }
    val reachPx = with(density) { SEG_REACH.dp.toPx() }
    val textSizePx = with(density) { 15.sp.toPx() }

    fun segWidth(): Float = if (count > 0) (widthPx - 2 * insetPx) / count else 1f
    fun centerOf(i: Int): Float = insetPx + (i.coerceIn(0, count - 1) + 0.5f) * segWidth()
    fun indexAt(px: Float): Int =
        if (count <= 1) 0 else floor((px - insetPx) / segWidth()).toInt().coerceIn(0, count - 1)

    LaunchedEffect(selected, widthPx) {
        if (widthPx <= 0f || dragging) return@LaunchedEffect
        val target = centerOf(selected)
        if (!initialised) {
            x.snapTo(target)
            initialised = true
        } else {
            x.animateTo(target, SegSlideSpec)
        }
    }

    val dim by animateFloatAsState(
        targetValue = if (pressedIndex >= 0) 1f else 0f,
        animationSpec = tween(130),
        label = "segDim",
    )

    val outsidePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = typefaceRegular()
        }
    }
    val insidePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = typefaceMedium()
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height((SEG_H + SEG_OVER_Y * 2).dp)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(count, widthPx) {
                if (widthPx <= 0f) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downX = down.position.x
                    val downIndex = indexAt(downX)
                    pressedIndex = downIndex
                    val lensHalfW = (segWidth() + 2 * liftXPx * lift.value) / 2f
                    var drag = abs(downX - x.value) <= lensHalfW
                    val grab = downX - x.value
                    var finger = x.value
                    var moved = false
                    var longFired = false
                    val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
                    val longJob = if (currentOnLongPress.value != null) {
                        scope.launch {
                            delay(480)
                            if (!moved && !longFired) {
                                longFired = true
                                drag = false
                                pressedIndex = -1
                                runCatching {
                                    context.findActivity()?.window?.decorView?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                }
                                currentOnLongPress.value?.invoke()
                            }
                        }
                    } else null
                    if (drag) {
                        dragging = true
                        scope.launch { lift.animateTo(1f, SegLiftSpec) }
                    }
                    down.consume()
                    var upX = downX
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        upX = change.position.x
                        if (!change.pressed) {
                            longJob?.cancel()
                            change.consume()
                            break
                        }
                        if (upX != downX || change.position.y != down.position.y) {
                            if (!moved && abs(upX - downX) > slop) {
                                moved = true
                                longJob?.cancel()
                            }
                            if (drag && moved) {
                                val left = centerOf(0)
                                val right = centerOf(count - 1)
                                finger = (upX - grab).coerceIn(left - reachPx, right + reachPx)
                                scope.launch { x.snapTo(finger) }
                                change.consume()
                            }
                        }
                    }
                    pressedIndex = -1
                    val wasLong = longFired
                    dragging = false
                    scope.launch { lift.animateTo(0f, SegLiftSpec) }
                    if (wasLong) {
                        scope.launch { x.animateTo(centerOf(currentSelected.value), SegSlideSpec) }
                    } else {
                        val idx = indexAt(if (moved && drag) finger else upX)
                        if (idx != currentSelected.value) {
                            currentOnSelect.value(idx)
                        }
                        scope.launch { x.animateTo(centerOf(idx), SegSlideSpec) }
                    }
                }
            }
    ) {
        if (widthPx <= 0f) return@Canvas
        val w = size.width
        val cy = overPx + hPx / 2f
        drawRoundRect(
            color = colors.block,
            topLeft = Offset(0f, overPx),
            size = Size(w, hPx),
            cornerRadius = CornerRadius(hPx / 2f, hPx / 2f),
        )
        val l = lift.value.coerceIn(0f, 1f)
        val velocityDp = abs(x.velocity) / this.density
        val s = (1.0 + SEG_STRETCH_GAIN * velocityDp / SEG_RATIO).toFloat().coerceIn(0.86f, 1.18f)
        val lensW = (segWidth() + 2 * liftXPx * l) * s
        val lensH = (thumbHPx + 2 * liftYPx * l) / s.pow(SEG_STRETCH_AREA.toFloat())
        val lensLeft = x.value - lensW / 2f
        val lensTop = cy - lensH / 2f
        val lensR = min(lensW, lensH) / 2f
        drawRoundRect(
            color = colors.primary,
            topLeft = Offset(lensLeft, lensTop),
            size = Size(lensW, lensH),
            cornerRadius = CornerRadius(lensR, lensR),
        )
        drawIntoCanvas { canvas ->
            val c = canvas.nativeCanvas
            val lensPath = android.graphics.Path().apply {
                addRoundRect(RectF(lensLeft, lensTop, lensLeft + lensW, lensTop + lensH), lensR, lensR, android.graphics.Path.Direction.CW)
            }
            val outside = colors.text2.toArgb()
            val inside = colors.onPrimary.toArgb()
            outsidePaint.textSize = textSizePx
            insidePaint.textSize = textSizePx
            // 透镜外文字
            val save = c.save()
            c.clipOutPath(lensPath)
            outsidePaint.color = outside
            val ofm = outsidePaint.fontMetrics
            val obaseline = cy - (ofm.ascent + ofm.descent) / 2f
            for (i in 0 until count) {
                outsidePaint.alpha = if (i == pressedIndex) {
                    ((1f - 0.8f * dim) * 255f).roundToInt().coerceIn(0, 255)
                } else {
                    255
                }
                c.drawText(items[i], (insetPx + (i + 0.5f) * segWidth()), obaseline, outsidePaint)
            }
            c.restoreToCount(save)
            // 透镜内文字
            val save2 = c.save()
            c.clipPath(lensPath)
            insidePaint.color = inside
            insidePaint.alpha = 255
            val ifm = insidePaint.fontMetrics
            val ibaseline = cy - (ifm.ascent + ifm.descent) / 2f
            for (i in 0 until count) {
                c.drawText(items[i], (insetPx + (i + 0.5f) * segWidth()), ibaseline, insidePaint)
            }
            c.restoreToCount(save2)
        }
    }
}

/** 从 Compose Context 里找到宿主 Activity（震动反馈用）。 */
internal fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx: android.content.Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
