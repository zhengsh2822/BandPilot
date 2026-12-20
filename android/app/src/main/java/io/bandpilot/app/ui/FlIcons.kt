package io.bandpilot.app.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp

fun typefaceMedium(): Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
fun typefaceBold(): Typeface = Typeface.create("sans-serif", Typeface.BOLD)
fun typefaceRegular(): Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
fun typefaceMono(): Typeface = Typeface.create("monospace", Typeface.NORMAL)

/** 手绘线性图标（沿用 FlClash Glyph 风格的 21 个图标）。 */
enum class FlIconKind {
    SIGNAL, LOCK, UNLOCK, RESET, BOLT, RADAR, SLIDERS, EXPORT, REFRESH, CHEVRON_R,
    CHECK, CLOSE, CHIP, INFO, ANTENNA, GAUGE, CIRCLE_X, CIRCLE_CHECK, ALERT, SPINNER,
}

private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}
private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = Color.WHITE
    style = Paint.Style.FILL
}

/** 把图标按 sizePx 画到原生 Canvas 上（供 Compose Canvas 调用，与旧 IconView 几何完全一致）。 */
fun drawFlIcon(canvas: Canvas, kind: FlIconKind, sizePx: Float, tint: Int) {
    val s = sizePx
    if (s <= 0f) return
    val stroke = s * 0.098f
    strokePaint.color = tint
    strokePaint.strokeWidth = stroke
    fillPaint.color = tint
    fun x(v: Float) = v * s
    fun y(v: Float) = v * s

    when (kind) {
        FlIconKind.SIGNAL -> {
            val heights = floatArrayOf(0.34f, 0.52f, 0.72f, 0.94f)
            val bw = 0.125f
            val gap = (0.78f - bw * 4) / 3f
            for (i in 0 until 4) {
                val left = 0.11f + i * (bw + gap)
                val r = x(bw / 2f)
                val rect = RectF(x(left), y(0.94f - heights[i]), x(left + bw), y(0.94f))
                canvas.drawRoundRect(rect, r, r, fillPaint)
            }
        }

        FlIconKind.LOCK -> {
            val body = RectF(x(0.2f), y(0.44f), x(0.8f), y(0.9f))
            canvas.drawRoundRect(body, x(0.1f), x(0.1f), fillPaint)
            val arc = RectF(x(0.31f), y(0.16f), x(0.69f), y(0.62f))
            canvas.drawArc(arc, 180f, 180f, false, strokePaint)
            canvas.drawCircle(x(0.5f), y(0.63f), x(0.05f), whitePaint)
            canvas.drawRoundRect(RectF(x(0.478f), y(0.63f), x(0.522f), y(0.76f)), x(0.02f), x(0.02f), whitePaint)
        }

        FlIconKind.UNLOCK -> {
            val body = RectF(x(0.2f), y(0.44f), x(0.8f), y(0.9f))
            canvas.drawRoundRect(body, x(0.1f), x(0.1f), fillPaint)
            val arc = RectF(x(0.31f), y(0.06f), x(0.69f), y(0.44f))
            canvas.drawArc(arc, 180f, 180f, false, strokePaint)
            canvas.drawLine(x(0.69f), y(0.25f), x(0.69f), y(0.44f), strokePaint)
            canvas.drawCircle(x(0.5f), y(0.63f), x(0.05f), whitePaint)
            canvas.drawRoundRect(RectF(x(0.478f), y(0.63f), x(0.522f), y(0.76f)), x(0.02f), x(0.02f), whitePaint)
        }

        FlIconKind.RESET -> {
            val arc = RectF(x(0.16f), y(0.16f), x(0.84f), y(0.84f))
            canvas.drawArc(arc, 50f, 280f, false, strokePaint)
            val path = Path().apply {
                moveTo(x(0.64f), y(0.10f))
                lineTo(x(0.82f), y(0.27f))
                lineTo(x(0.60f), y(0.34f))
                close()
            }
            canvas.drawPath(path, fillPaint)
        }

        FlIconKind.BOLT -> {
            val path = Path().apply {
                moveTo(x(0.58f), y(0.05f))
                lineTo(x(0.2f), y(0.56f))
                lineTo(x(0.46f), y(0.56f))
                lineTo(x(0.4f), y(0.95f))
                lineTo(x(0.8f), y(0.42f))
                lineTo(x(0.53f), y(0.42f))
                close()
            }
            canvas.drawPath(path, fillPaint)
        }

        FlIconKind.RADAR -> {
            canvas.drawCircle(x(0.5f), y(0.5f), x(0.4f), strokePaint)
            canvas.drawCircle(x(0.5f), y(0.5f), x(0.25f), strokePaint)
            canvas.drawCircle(x(0.5f), y(0.5f), x(0.06f), fillPaint)
            canvas.drawLine(x(0.5f), y(0.5f), x(0.83f), y(0.19f), strokePaint)
        }

        FlIconKind.SLIDERS -> {
            val ys = floatArrayOf(0.24f, 0.5f, 0.76f)
            val xs = floatArrayOf(0.36f, 0.66f, 0.28f)
            for (i in 0..2) {
                canvas.drawLine(x(0.1f), y(ys[i]), x(0.9f), y(ys[i]), strokePaint)
                canvas.drawCircle(x(xs[i]), y(ys[i]), x(0.085f), fillPaint)
            }
        }

        FlIconKind.EXPORT -> {
            val path = Path().apply {
                moveTo(x(0.14f), y(0.6f))
                lineTo(x(0.14f), y(0.86f))
                lineTo(x(0.86f), y(0.86f))
                lineTo(x(0.86f), y(0.6f))
            }
            canvas.drawPath(path, strokePaint)
            canvas.drawLine(x(0.5f), y(0.64f), x(0.5f), y(0.18f), strokePaint)
            val head = Path().apply {
                moveTo(x(0.32f), y(0.36f))
                lineTo(x(0.5f), y(0.17f))
                lineTo(x(0.68f), y(0.36f))
            }
            canvas.drawPath(head, strokePaint)
        }

        FlIconKind.REFRESH -> {
            val arc = RectF(x(0.17f), y(0.17f), x(0.83f), y(0.83f))
            canvas.drawArc(arc, -55f, 285f, false, strokePaint)
            val path = Path().apply {
                moveTo(x(0.86f), y(0.12f))
                lineTo(x(0.88f), y(0.36f))
                lineTo(x(0.65f), y(0.31f))
            }
            canvas.drawPath(path, strokePaint)
        }

        FlIconKind.CHEVRON_R -> {
            val path = Path().apply {
                moveTo(x(0.36f), y(0.2f))
                lineTo(x(0.64f), y(0.5f))
                lineTo(x(0.36f), y(0.8f))
            }
            canvas.drawPath(path, strokePaint)
        }

        FlIconKind.CHECK -> {
            val path = Path().apply {
                moveTo(x(0.2f), y(0.53f))
                lineTo(x(0.43f), y(0.75f))
                lineTo(x(0.82f), y(0.27f))
            }
            canvas.drawPath(path, strokePaint)
        }

        FlIconKind.CLOSE -> {
            canvas.drawLine(x(0.24f), y(0.24f), x(0.76f), y(0.76f), strokePaint)
            canvas.drawLine(x(0.76f), y(0.24f), x(0.24f), y(0.76f), strokePaint)
        }

        FlIconKind.CHIP -> {
            canvas.drawRoundRect(RectF(x(0.25f), y(0.25f), x(0.75f), y(0.75f)), x(0.08f), x(0.08f), strokePaint)
            canvas.drawRoundRect(RectF(x(0.38f), y(0.38f), x(0.62f), y(0.62f)), x(0.04f), x(0.04f), fillPaint)
            val old = strokePaint.strokeWidth
            strokePaint.strokeWidth = stroke * 0.75f
            for (t in floatArrayOf(0.37f, 0.5f, 0.63f)) {
                canvas.drawLine(x(t), y(0.1f), x(t), y(0.24f), strokePaint)
                canvas.drawLine(x(t), y(0.76f), x(t), y(0.9f), strokePaint)
                canvas.drawLine(x(0.1f), y(t), x(0.24f), y(t), strokePaint)
                canvas.drawLine(x(0.76f), y(t), x(0.9f), y(t), strokePaint)
            }
            strokePaint.strokeWidth = old
        }

        FlIconKind.INFO -> {
            canvas.drawCircle(x(0.5f), y(0.5f), x(0.39f), strokePaint)
            canvas.drawCircle(x(0.5f), y(0.31f), x(0.058f), fillPaint)
            canvas.drawLine(x(0.5f), y(0.46f), x(0.5f), y(0.7f), strokePaint)
        }

        FlIconKind.ANTENNA -> {
            canvas.drawCircle(x(0.5f), y(0.33f), x(0.07f), fillPaint)
            val tower = Path().apply {
                moveTo(x(0.5f), y(0.38f))
                lineTo(x(0.3f), y(0.92f))
                moveTo(x(0.5f), y(0.38f))
                lineTo(x(0.7f), y(0.92f))
                moveTo(x(0.39f), y(0.68f))
                lineTo(x(0.61f), y(0.68f))
            }
            canvas.drawPath(tower, strokePaint)
            val old = strokePaint.strokeWidth
            strokePaint.strokeWidth = stroke * 0.85f
            canvas.drawArc(RectF(x(0.2f), y(0.03f), x(0.8f), y(0.63f)), -48f, 96f, false, strokePaint)
            canvas.drawArc(RectF(x(0.04f), y(-0.12f), x(0.96f), y(0.79f)), -44f, 88f, false, strokePaint)
            strokePaint.strokeWidth = old
        }

        FlIconKind.GAUGE -> {
            val arc = RectF(x(0.14f), y(0.16f), x(0.86f), y(0.88f))
            canvas.drawArc(arc, 150f, 240f, false, strokePaint)
            canvas.drawLine(x(0.5f), y(0.62f), x(0.7f), y(0.36f), strokePaint)
            canvas.drawCircle(x(0.5f), y(0.62f), x(0.065f), fillPaint)
        }

        FlIconKind.ALERT -> {
            val path = Path().apply {
                moveTo(x(0.5f), y(0.1f))
                lineTo(x(0.92f), y(0.88f))
                lineTo(x(0.08f), y(0.88f))
                close()
            }
            canvas.drawPath(path, strokePaint)
            canvas.drawLine(x(0.5f), y(0.38f), x(0.5f), y(0.62f), strokePaint)
            canvas.drawCircle(x(0.5f), y(0.75f), x(0.055f), fillPaint)
        }

        FlIconKind.SPINNER -> {
            val arc = RectF(x(0.2f), y(0.2f), x(0.8f), y(0.8f))
            canvas.drawArc(arc, -80f, 280f, false, strokePaint)
        }

        FlIconKind.CIRCLE_X, FlIconKind.CIRCLE_CHECK -> {
            canvas.drawCircle(x(0.5f), y(0.5f), x(0.44f), fillPaint)
            val old = strokePaint.strokeWidth
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = stroke * 0.9f
            if (kind == FlIconKind.CIRCLE_CHECK) {
                val path = Path().apply {
                    moveTo(x(0.28f), y(0.52f))
                    lineTo(x(0.44f), y(0.68f))
                    lineTo(x(0.73f), y(0.35f))
                }
                canvas.drawPath(path, strokePaint)
            } else {
                canvas.drawLine(x(0.34f), y(0.34f), x(0.66f), y(0.66f), strokePaint)
                canvas.drawLine(x(0.66f), y(0.34f), x(0.34f), y(0.66f), strokePaint)
            }
            strokePaint.strokeWidth = old
        }
    }
}

@Composable
fun FlIcon(
    kind: FlIconKind,
    size: Dp,
    tint: ComposeColor,
    modifier: Modifier = Modifier,
) {
    val tintArgb = tint.toArgb()
    Canvas(modifier = modifier.size(size)) {
        drawIntoCanvas { canvas ->
            drawFlIcon(canvas.nativeCanvas, kind, this.size.minDimension, tintArgb)
        }
    }
}
