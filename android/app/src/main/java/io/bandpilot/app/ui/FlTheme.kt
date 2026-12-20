package io.bandpilot.app.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// 调色盘：沿用 FlClash 的 seeded surface 分层（浅色纸白卡片 / 灰色页面，深色靠明度分层）
// ---------------------------------------------------------------------------

enum class LiquidGlassMode(val label: String) {
    NONE("关闭"),
    STANDARD("标准"),
    ULTRA("极致"),
    ;

    companion object {
        fun of(v: Int): LiquidGlassMode = entries.getOrElse(v) { STANDARD }
    }
}

data class Palette(
    val dark: Boolean,
    val page: Int,
    val card: Int,
    val block: Int,
    val inset: Int,
    val text: Int,
    val text2: Int,
    val text3: Int,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val accent: Int,
    val accent2: Int,
    val accent3: Int,
    val good: Int,
    val goodFill: Int,
    val onGoodFill: Int,
    val warn: Int,
    val warnFill: Int,
    val onWarnFill: Int,
    val bad: Int,
    val badFill: Int,
    val onBadFill: Int,
    val track: Int,
    val hairline: Int,
    val ripple: Int,
    val logBg: Int,
)

object Theme {
    fun of(ctx: Context): Palette = if (ctx.isNightMode()) dark() else light()

    fun light(): Palette = Palette(
        dark = false,
        page = 0xFFF0F2F5.toInt(),
        card = 0xFFFBFCFD.toInt(),
        block = 0xFFEDF0F3.toInt(),
        inset = 0xFFE3E7EC.toInt(),
        text = 0xFF11161C.toInt(),
        text2 = 0xFF5B6572.toInt(),
        text3 = 0xFF8B95A1.toInt(),
        primary = 0xFF10A36A.toInt(),
        onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFD2F3E3.toInt(),
        onPrimaryContainer = 0xFF0A3A25.toInt(),
        accent = 0xFF10A36A.toInt(),
        accent2 = 0xFF2B7FD4.toInt(),
        accent3 = 0xFF7A5AF8.toInt(),
        good = 0xFF12884F.toInt(),
        goodFill = 0xFF12A362.toInt(),
        onGoodFill = 0xFFFFFFFF.toInt(),
        warn = 0xFFA86400.toInt(),
        warnFill = 0xFFC77A00.toInt(),
        onWarnFill = 0xFFFFFFFF.toInt(),
        bad = 0xFFC92A2A.toInt(),
        badFill = 0xFFD93838.toInt(),
        onBadFill = 0xFFFFFFFF.toInt(),
        track = 0xFFE3E7EC.toInt(),
        hairline = 0x2411161C,
        ripple = 0x1F000000,
        logBg = 0xFFEEF1F4.toInt(),
    )

    fun dark(): Palette = Palette(
        dark = true,
        page = 0xFF0A0C0F.toInt(),
        card = 0xFF15181D.toInt(),
        block = 0xFF1F232A.toInt(),
        inset = 0xFF2A2F38.toInt(),
        text = 0xFFF2F4F7.toInt(),
        text2 = 0xFFAEB6C2.toInt(),
        text3 = 0xFF7D8794.toInt(),
        primary = 0xFF3FCF8E.toInt(),
        onPrimary = 0xFF04291A.toInt(),
        primaryContainer = 0xFF1C3B2D.toInt(),
        onPrimaryContainer = 0xFFA7F3D0.toInt(),
        accent = 0xFF3FCF8E.toInt(),
        accent2 = 0xFF6BB6FF.toInt(),
        accent3 = 0xFFA08CFF.toInt(),
        good = 0xFF5FD48F.toInt(),
        goodFill = 0xFF1E9E63.toInt(),
        onGoodFill = 0xFFFFFFFF.toInt(),
        warn = 0xFFF0B450.toInt(),
        warnFill = 0xFFB56A00.toInt(),
        onWarnFill = 0xFFFFFFFF.toInt(),
        bad = 0xFFFF8A8A.toInt(),
        badFill = 0xFFC93B3B.toInt(),
        onBadFill = 0xFFFFFFFF.toInt(),
        track = 0xFF2A2F38.toInt(),
        hairline = 0x24FFFFFF,
        ripple = 0x33FFFFFF,
        logBg = 0xFF101317.toInt(),
    )
}

/** Compose 侧颜色模型（由 Palette 转换，供界面组合使用）。 */
@Immutable
data class FlColors(
    val dark: Boolean,
    val page: Color,
    val card: Color,
    val block: Color,
    val inset: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val accent: Color,
    val accent2: Color,
    val accent3: Color,
    val good: Color,
    val goodFill: Color,
    val onGoodFill: Color,
    val warn: Color,
    val warnFill: Color,
    val onWarnFill: Color,
    val bad: Color,
    val badFill: Color,
    val onBadFill: Color,
    val track: Color,
    val hairline: Color,
    val ripple: Color,
    val logBg: Color,
)

fun Palette.toColors(): FlColors = FlColors(
    dark = dark,
    page = Color(page),
    card = Color(card),
    block = Color(block),
    inset = Color(inset),
    text = Color(text),
    text2 = Color(text2),
    text3 = Color(text3),
    primary = Color(primary),
    onPrimary = Color(onPrimary),
    primaryContainer = Color(primaryContainer),
    onPrimaryContainer = Color(onPrimaryContainer),
    accent = Color(accent),
    accent2 = Color(accent2),
    accent3 = Color(accent3),
    good = Color(good),
    goodFill = Color(goodFill),
    onGoodFill = Color(onGoodFill),
    warn = Color(warn),
    warnFill = Color(warnFill),
    onWarnFill = Color(onWarnFill),
    bad = Color(bad),
    badFill = Color(badFill),
    onBadFill = Color(onBadFill),
    track = Color(track),
    hairline = Color(hairline),
    ripple = Color(ripple),
    logBg = Color(logBg),
)

// ---------------------------------------------------------------------------
// 基础工具
// ---------------------------------------------------------------------------

fun Context.isNightMode(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

fun withAlpha(color: Int, alpha: Float): Int {
    val a = (((color ushr 24) and 0xFF) * alpha.coerceIn(0f, 1f)).roundToInt()
    return (a shl 24) or (color and 0x00FFFFFF)
}

fun Int.alpha(a: Float): Color = Color(this).copy(alpha = Color(this).alpha * a.coerceIn(0f, 1f))
