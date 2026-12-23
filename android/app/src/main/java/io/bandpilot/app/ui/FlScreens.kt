package io.bandpilot.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.bandpilot.app.BuildConfig
import io.bandpilot.app.MainActivity
import io.bandpilot.app.core.CellSample
import io.bandpilot.app.core.LockRecord
import io.bandpilot.app.core.LockStrategy
import io.bandpilot.app.core.Recommendation
import io.bandpilot.app.core.ServingDetails
import io.bandpilot.app.core.VendorChannels
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

internal data class AlertSpec(
    val title: String,
    val message: String,
    val confirmLabel: String = "确定",
    val cancelLabel: String = "取消",
    val onConfirm: () -> Unit,
)

internal data class PickerSpec(
    val title: String,
    val items: List<String>,
    val selectedIndex: Int = -1,
    val onPick: (Int) -> Unit,
)

private val navItems = listOf(
    LiquidGlassTabItem("概览", Icons.Outlined.Home, Icons.Rounded.Home),
    LiquidGlassTabItem("频段", Icons.Outlined.SignalCellularAlt, Icons.Rounded.SignalCellularAlt),
    LiquidGlassTabItem("小区", Icons.Outlined.CellTower, Icons.Rounded.CellTower),
    LiquidGlassTabItem("工具", Icons.Outlined.Build, Icons.Rounded.Build),
)

// ===========================================================================
// 根界面
// ===========================================================================

@Composable
fun BandPilotRoot(activity: MainActivity) {
    // 读取 uiVersion 使根界面订阅整页刷新信号（值本身不参与布局）
    activity.uiVersion
    val palette = activity.palette
    val colors = remember(palette) { palette.toColors() }
    val colorScheme = remember(colors.dark) {
        if (colors.dark) {
            darkColorScheme(
                primary = Color(0xFF3FCF8E),
                background = Color(0xFF0A0C0F),
                surface = Color(0xFF15181D),
                onSurface = Color(0xFFF2F4F7),
            )
        } else {
            lightColorScheme(
                primary = Color(0xFF10A36A),
                background = Color(0xFFF0F2F5),
                surface = Color(0xFFFBFCFD),
                onSurface = Color(0xFF11161C),
            )
        }
    }
    MaterialTheme(colorScheme = colorScheme) {
        val density = LocalDensity.current
        val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val statusTopPx = insets.getTop(density)
        val navBottomPx = insets.getBottom(density)
        val statusTopDp = with(density) { statusTopPx.toDp() }
        val navBottomDp = with(density) { navBottomPx.toDp() }

        val scrollState = rememberScrollState()
        val scope = rememberCoroutineScope()
        val bg = colors.page
        val backdropOnDraw: ContentDrawScope.() -> Unit = remember(bg) {
            {
                drawRect(bg)
                drawContent()
            }
        }
        val backdrop = rememberLayerBackdrop(onDraw = backdropOnDraw)
        val tab = activity.tab

        LaunchedEffect(activity.scrollResetSignal) {
            scrollState.scrollTo(0)
        }
        LaunchedEffect(activity.scrollBottomSignal) {
            if (activity.tab == 3) {
                runCatching { scrollState.animateScrollTo(scrollState.maxValue) }
            }
        }

        Box(modifier = Modifier.fillMaxSize().background(bg)) {
            // 内容层：layerBackdrop 记录页面背景与内容，供底部液态玻璃实时采样
            Box(modifier = Modifier.fillMaxSize().layerBackdrop(backdrop)) {
                Box(modifier = Modifier.fillMaxSize().verticalScroll(scrollState)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(
                                top = statusTopDp + 72.dp,
                                bottom = 62.dp + maxOf(21.dp, navBottomDp) + 18.dp,
                            )
                    ) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                val dir = if (targetState > initialState) 1 else -1
                                val easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
                                slideInHorizontally(tween(300, easing = easing)) { dir * it } togetherWith
                                    slideOutHorizontally(tween(300, easing = easing)) { -dir * it }
                            },
                            label = "page",
                            modifier = Modifier.fillMaxWidth(),
                        ) { page ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                when (page) {
                                    0 -> OverviewPage(activity, colors)
                                    1 -> BandsPage(activity, colors)
                                    2 -> CellsPage(activity, colors)
                                    else -> ToolsPage(activity, colors)
                                }
                            }
                        }
                    }
                }
            }

            // 顶栏：浮在页面之上，背后是 FlClash FloatingHeader 同款虚实渐变遮罩
            FlHeader(
                activity = activity,
                colors = colors,
                statusTop = statusTopDp,
                modifier = Modifier.align(Alignment.TopCenter),
            )

            // 底部悬浮液态玻璃导航（Kyant0/AndroidLiquidGlass 原版 LiquidBottomTabs）
            Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                LiquidGlassTabBar(
                    items = navItems,
                    selectedIndex = tab,
                    onChanged = { idx ->
                        if (idx == tab) {
                            scope.launch { scrollState.animateScrollTo(0) }
                        } else {
                            activity.switchTab(idx)
                        }
                    },
                    colors = colors,
                    backdrop = backdrop,
                )
            }

            if (activity.busy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = statusTopDp)
                        .height(3.dp),
                    color = colors.primary,
                    trackColor = Color.Transparent,
                )
            }

            activity.alertDialog?.let { spec ->
                FlAlertDialog(spec, colors) { activity.alertDialog = null }
            }
            activity.pickerDialog?.let { spec ->
                FlPickerDialog(spec, colors) { activity.pickerDialog = null }
            }
        }
    }
}

// ===========================================================================
// 顶栏
// ===========================================================================

private fun easeInOut(t: Float): Float =
    if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f) * (-2f * t + 2f) * (-2f * t + 2f) / 2f

@Composable
private fun FlHeader(
    activity: MainActivity,
    colors: FlColors,
    statusTop: Dp,
    modifier: Modifier = Modifier,
) {
    activity.uiVersion
    val sub = activity.headerSubtitle()
    val overhang = 16.dp
    val total = statusTop + 62.dp + overhang
    val headerH = total - overhang
    val fadeStart = if (headerH.value > 0f) (statusTop / headerH).coerceIn(0f, 1f) else 0f
    val start = if (total.value > 0f) (headerH * fadeStart / total).coerceIn(0f, 1f) else 0f
    val stops = ArrayList<Pair<Float, Color>>(10)
    stops += 0f to colors.page.copy(alpha = 0.9f)
    for (i in 0..8) {
        val t = i / 8f
        val stop = (start + (1f - start) * t).coerceAtMost(1f)
        stops += stop to colors.page.copy(alpha = 0.9f * (1f - easeInOut(t)))
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(colorStops = stops.toTypedArray()))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = statusTop)
                .heightIn(min = 62.dp)
                .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
                .testTag("header"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "BandPilot",
                    color = colors.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = sub.first,
                    color = Color(sub.second),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp, bottom = 1.dp),
                )
            }
            // 权限状态胶囊
            val loaded = activity.loadedOnce
            val chipBg: Color
            val chipFg: Color
            val chipText: String
            if (!loaded) {
                chipText = "检测中"
                chipBg = colors.block
                chipFg = colors.text2
            } else {
                val priv = activity.rootOk || activity.shizukuOk
                chipText = when {
                    activity.rootOk -> "root ✓"
                    activity.shizukuOk -> "ADB ✓"
                    else -> "未授权"
                }
                chipBg = if (priv) colors.goodFill else colors.block
                chipFg = if (priv) colors.onGoodFill else colors.text2
            }
            Box(
                modifier = Modifier
                    .testTag("root_chip")
                    .clip(PillShape)
                    .background(chipBg)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(text = chipText, color = chipFg, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            FlRoundIconButton(
                kind = FlIconKind.REFRESH,
                colors = colors,
                size = 42.dp,
                iconSize = 19.dp,
                modifier = Modifier.testTag("btn_refresh"),
                onClick = {
                    activity.runGuarded { activity.ensurePermsThenRefresh(forceProbe = true) }
                },
            )
        }
        Spacer(Modifier.height(overhang))
    }
}

// ===========================================================================
// 通用小组件
// ===========================================================================

@Composable
private fun CardHeader(
    title: String,
    colors: FlColors,
    sub: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    glyph: FlIconKind? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) {
            FlIcon(glyph, 18.dp, colors.text2)
            Spacer(Modifier.width(8.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = colors.text, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            if (!sub.isNullOrBlank()) {
                Text(
                    text = sub,
                    color = colors.text3,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        if (!action.isNullOrBlank() && onAction != null) {
            Text(
                text = action,
                color = colors.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(SquircleShape(12.dp))
                    .clickable(onClick = onAction)
                    .padding(start = 10.dp, top = 6.dp, end = 2.dp, bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun KvRow(label: String, value: String, colors: FlColors, valueColor: Color = colors.text) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = colors.text2, fontSize = 13.sp, modifier = Modifier.width(84.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun scoreColorOf(score: Double, colors: FlColors): Color = when {
    score >= 80 -> colors.good
    score >= 65 -> colors.accent2
    score >= 50 -> colors.warn
    else -> colors.text2
}

@Composable
private fun ScoreBar(score: Double, colors: FlColors, height: Dp = 4.dp) {
    val pct = (score / 100.0).coerceIn(0.0, 1.0).toFloat()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(height)
            .clip(PillShape)
            .background(colors.inset)
    ) {
        if (pct > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(pct)
                    .fillMaxHeight()
                    .clip(PillShape)
                    .background(scoreColorOf(score, colors))
            )
        }
    }
}

// ===========================================================================
// 页 0：概览（Hero 强锁卡 + 快览 + 推荐 + 当前小区）
// ===========================================================================

@Composable
private fun OverviewPage(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    val plan = activity.currentPlan()
    HeroCard(activity, colors, plan)
    StatsCard(activity, colors)
    RecCard(activity, colors)
    CellCard(activity, colors)
}

@Composable
private fun HeroCard(activity: MainActivity, colors: FlColors, plan: io.bandpilot.app.core.LockPlan) {
    activity.uiVersion
    FlCard(colors = colors, radius = 32.dp, glow = true, padH = 20.dp, padV = 18.dp) {
        // --- 运营商行 ---
        Row(verticalAlignment = Alignment.CenterVertically) {
            val cName = activity.carrier?.name ?: "未识别运营商"
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(PillShape)
                    .background(if (activity.carrier != null) colors.primary else colors.inset),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (activity.carrier != null) cName.take(1) else "?",
                    color = if (activity.carrier != null) colors.onPrimary else colors.text3,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 11.dp)
                    .clip(SquircleShape(16.dp))
                    .clickable { activity.showCarrierDialog() }
                    .padding(start = 2.dp, top = 2.dp, end = 6.dp, bottom = 2.dp)
                    .testTag("btn_carrier"),
            ) {
                Text(
                    text = if (activity.manualCarrierId != null) "当前运营商 · 手动指定" else "当前运营商 · 自动识别",
                    color = colors.text3,
                    fontSize = 11.sp,
                    letterSpacing = 0.3.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = cName,
                        color = colors.text,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(2.dp))
                    FlIcon(FlIconKind.CHEVRON_R, 14.dp, colors.text3)
                }
            }
            // 网络胶囊
            Row(
                modifier = Modifier
                    .clip(PillShape)
                    .background(colors.block)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlIcon(
                    FlIconKind.SIGNAL,
                    13.dp,
                    if (activity.netType == "NR") colors.primary else colors.text2,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = activity.netLabel(),
                    color = colors.text,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (activity.roaming) {
                Spacer(Modifier.width(6.dp))
                FlChip(
                    text = "漫游",
                    fg = colors.warn,
                    bg = colors.warn.copy(alpha = if (colors.dark) 0.22f else 0.14f),
                    sizeSp = 10.5f,
                    bold = true,
                )
            }
        }

        // --- 锁定状态横幅 ---
        LockStatusBanner(activity, colors)

        // --- 经验最优提示 ---
        val currentCarrier = activity.carrier
        val hintText = if (currentCarrier != null && currentCarrier.rank.isNotEmpty()) {
            "经验最优  峰值 ${currentCarrier.fastest.ifBlank { "-" }}  ·  均衡 ${currentCarrier.balanced.ifBlank { "-" }}  ·  覆盖 ${currentCarrier.coverage.ifBlank { "-" }}"
        } else {
            "未收录该运营商 · 按通用先验（n78 / n41 / n1 / B3…）排序"
        }
        Text(
            text = hintText,
            color = colors.text2,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp),
        )

        // --- 策略分段 ---
        Text(
            text = "锁定策略",
            color = colors.text2,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 2.dp, top = 14.dp),
        )
        FlSegmentedControl(
            items = LockStrategy.entries.map { it.label },
            selected = activity.strategy.ordinal,
            colors = colors,
            onSelect = { idx -> activity.onStrategyChanged(idx) },
            onLongPress = { activity.restoreAutoStrategy() },
            modifier = Modifier.testTag("strategy_control"),
        )
        val stratDesc = if (activity.autoMode) {
            "智能匹配：${activity.strategy.desc} · 长按恢复自动"
        } else {
            "${activity.strategy.desc}（手动 · 长按恢复自动）"
        }
        Text(
            text = stratDesc,
            color = colors.text3,
            fontSize = 11.5.sp,
            modifier = Modifier.padding(start = 2.dp),
        )

        // --- 最优频段主展示 ---
        val has = plan.hasTarget
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val badgeFg = if (has) colors.onPrimaryContainer else colors.text3
            Column(
                modifier = Modifier
                    .size(88.dp)
                    .clip(SquircleShape(24.dp))
                    .background(if (has) colors.primaryContainer else colors.inset),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (has) activity.shortBand(plan.primaryRat, plan.primaryBand) else "—",
                    color = badgeFg,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    text = if (has) "${plan.primaryRat} · ${plan.primaryBw}MHz" else "无候选",
                    color = badgeFg.copy(alpha = 0.78f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Column(modifier = Modifier.weight(1f).padding(start = 14.dp, end = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FlChip(
                        text = if (has) plan.primaryRole else "等待数据",
                        fg = colors.onPrimaryContainer,
                        bg = colors.primaryContainer,
                        sizeSp = 10.5f,
                        bold = true,
                    )
                    if (has) {
                        Spacer(Modifier.width(6.dp))
                        if (plan.measuredMbps != null) {
                            FlChip(
                                text = "实测驱动",
                                fg = colors.accent2,
                                bg = colors.accent2.copy(alpha = if (colors.dark) 0.22f else 0.13f),
                                sizeSp = 10.5f,
                                bold = true,
                            )
                        } else {
                            FlChip(
                                text = if (plan.generic) "通用先验" else "部署先验",
                                fg = colors.text2,
                                bg = colors.block,
                                sizeSp = 10.5f,
                                bold = true,
                            )
                        }
                    }
                }
                Text(
                    text = if (has) "${activity.freqLabel(plan.primaryRat, plan.primaryBand)}MHz · ${plan.primaryBw}MHz" else "暂无可锁频段",
                    color = colors.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp),
                )
                Text(
                    text = plan.reason,
                    color = colors.text2,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            FlScoreRing(
                score = if (has) plan.primaryScore else 0.0,
                caption = "综合分",
                colors = colors,
                size = 86.dp,
                animate = has,
                modifier = Modifier.testTag("score_ring"),
            )
        }

        // --- 组合标签 ---
        if (has) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlChip(
                    text = "锁定集合  ${plan.targetLine()}",
                    fg = colors.onPrimaryContainer,
                    bg = colors.primaryContainer,
                    sizeSp = 11.5f,
                    bold = true,
                    hPad = 10.dp,
                    vPad = 5.dp,
                )
                plan.measuredMbps?.let { m ->
                    FlChip(
                        text = "实测 ${"%.1f".format(m)} Mbps",
                        fg = colors.accent2,
                        bg = colors.accent2.copy(alpha = if (colors.dark) 0.22f else 0.13f),
                        sizeSp = 11.5f,
                        bold = true,
                        hPad = 10.dp,
                        vPad = 5.dp,
                    )
                }
                if (plan.nrBands.size > 1) {
                    FlChip(
                        text = "主备双锁 · 走远不失联",
                        fg = colors.text2,
                        bg = colors.block,
                        sizeSp = 11.5f,
                        hPad = 10.dp,
                        vPad = 5.dp,
                    )
                }
            }
        }

        // --- 主按钮行 ---
        val lockState = activity.lockState
        val tonalLock = lockState == MainActivity.LockUiState.BAND_LOCKED || lockState == MainActivity.LockUiState.MODE_LOCKED
        val lockBusy = lockState == MainActivity.LockUiState.LOCKING || lockState == MainActivity.LockUiState.RESTORING
        val lockText = when (lockState) {
            MainActivity.LockUiState.BAND_LOCKED -> "重新锁定最优频段"
            MainActivity.LockUiState.MODE_LOCKED -> "重新限制定式"
            MainActivity.LockUiState.LOCKING -> "正在锁定…"
            MainActivity.LockUiState.RESTORING -> "正在解除…"
            MainActivity.LockUiState.FAILED_RESTORED -> "重试强锁"
            else -> "强锁最优频段"
        }
        val lockIcon = when (lockState) {
            MainActivity.LockUiState.MODE_LOCKED -> FlIconKind.SLIDERS
            MainActivity.LockUiState.LOCKING, MainActivity.LockUiState.RESTORING -> FlIconKind.SPINNER
            else -> FlIconKind.LOCK
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlButton(
                text = lockText,
                colors = colors,
                modifier = Modifier.weight(1f).height(52.dp).testTag("btn_lock_best"),
                icon = lockIcon,
                primary = !tonalLock,
                bgColor = if (tonalLock) colors.primaryContainer else null,
                fgColor = if (tonalLock) colors.onPrimaryContainer else null,
                enabled = !lockBusy,
                onClick = { activity.runGuarded { activity.lockBest() } },
            )
            Spacer(Modifier.width(10.dp))
            val restoreText = when (lockState) {
                MainActivity.LockUiState.BAND_LOCKED -> "解除锁定"
                MainActivity.LockUiState.MODE_LOCKED -> "恢复制式自动"
                MainActivity.LockUiState.FAILED_RESTORED -> "保持自动选网"
                else -> "恢复默认"
            }
            val restoreOutline = when (lockState) {
                MainActivity.LockUiState.BAND_LOCKED, MainActivity.LockUiState.MODE_LOCKED -> colors.bad
                else -> null
            }
            val restoreIcon = when (lockState) {
                MainActivity.LockUiState.AUTO, MainActivity.LockUiState.LOCKING, MainActivity.LockUiState.RESTORING -> FlIconKind.RESET
                else -> null
            }
            FlButton(
                text = restoreText,
                colors = colors,
                modifier = Modifier.height(52.dp).testTag("btn_restore"),
                icon = restoreIcon,
                primary = false,
                bgColor = if (restoreOutline != null) colors.card else null,
                fgColor = if (restoreOutline != null) colors.bad else null,
                outlineColor = restoreOutline,
                enabled = !lockBusy,
                onClick = {
                    activity.runGuarded {
                        if (activity.lockState == MainActivity.LockUiState.FAILED_RESTORED) activity.dismissFailure() else activity.restore()
                    }
                },
            )
        }

        // --- 通道提示 ---
        val b = activity.primaryBackend()
        val chanText: String
        val chanColor: Color
        if (!activity.loadedOnce) {
            chanText = "正在探测锁频通道…"
            chanColor = colors.text3
        } else if (b == null) {
            chanText = "未探测到可用锁频通道：需要 root 或 Shizuku(ADB) 授权，或通道被基带占用（仍可观测 + 测速）"
            chanColor = colors.warn
        } else if (b.id == "at") {
            chanText = "通道就绪：AT 串口（动态枚举 + 波特率兜底）· ${activity.registry.atProfileLabel()} · 频段级强锁：写入前读回 → 写入 → 回读校验 → 驻留观测 → 失败自动恢复"
            chanColor = colors.text3
        } else if (b.id == "qcom") {
            chanText = "通道就绪：Qualcomm QMI（QRTR 直连 NAS）· ${activity.registry.qcomBackend.profileLabel} · 频段级强锁：读回 → 写入 → 回读校验 → 驻留观测 → 失败自动恢复（即时生效，无需重启 modem）"
            chanColor = colors.text3
        } else {
            val modeLabel = when {
                plan.nrPrimary == null -> "仅 LTE"
                activity.strategy == LockStrategy.PEAK -> "仅 NR"
                activity.strategy == LockStrategy.BALANCED -> "NR + LTE"
                else -> "全制式自动"
            }
            chanText = "本机未发现可用 AT 通道：强锁自动降级为制式级「$modeLabel」，锁不到具体频段；频段级可点「厂商工程模式」手工勾选"
            chanColor = colors.warn
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
            FlIcon(FlIconKind.INFO, 14.dp, chanColor, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = chanText,
                color = chanColor,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ---- 锁定状态横幅（五态） ----

@Composable
private fun RotatingSpinner(tint: Color) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "spinnerAngle",
    )
    FlIcon(FlIconKind.SPINNER, 21.dp, tint, modifier = Modifier.graphicsLayer { rotationZ = angle })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LockStatusBanner(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    val st = activity.lockState
    val rec = activity.activeLock
    var iconKind = FlIconKind.UNLOCK
    var spinner = false
    var iconBg = colors.card
    var iconFg = colors.text2
    var titleColor = colors.text
    var subColor = colors.text2
    var metaColor = colors.text2
    var title = ""
    var sub = ""
    var metaMain = ""
    var metaCap = ""
    var progressVisible = false
    var progressPct = 0
    val chips = ArrayList<Triple<String, Color, Color>>()
    var softChip: String? = null
    var bgColor: Color = colors.block
    var bgBrush: Brush? = null
    var borderColor: Color? = null

    when (st) {
        MainActivity.LockUiState.LOCKING -> {
            iconKind = FlIconKind.SPINNER
            spinner = true
            iconBg = colors.primary
            iconFg = colors.onPrimary
            bgColor = colors.primary.copy(alpha = if (colors.dark) 0.20f else 0.13f)
            borderColor = colors.primary.copy(alpha = 0.45f)
            title = "正在锁定 ${activity.lockBusyTarget.ifBlank { "目标频段" }}…"
            val idx = activity.lockStepIndex.coerceIn(0, activity.lockStepLabels.lastIndex)
            sub = activity.lockStepText.ifBlank { "① 读回当前频段设置…" }
            metaMain = "${activity.lockStepPct[idx]}%"
            progressVisible = true
            progressPct = activity.lockStepPct[idx]
        }

        MainActivity.LockUiState.RESTORING -> {
            iconKind = FlIconKind.SPINNER
            spinner = true
            iconBg = colors.primary
            iconFg = colors.onPrimary
            bgColor = colors.primary.copy(alpha = if (colors.dark) 0.20f else 0.13f)
            borderColor = colors.primary.copy(alpha = 0.40f)
            title = "正在解除锁定…"
            sub = "回写原始频段掩码并回读确认，避免残留限制"
            metaMain = "恢复中"
            progressVisible = true
            progressPct = 72
        }

        MainActivity.LockUiState.BAND_LOCKED -> {
            iconKind = FlIconKind.LOCK
            iconBg = colors.onPrimary.copy(alpha = 0.17f)
            iconFg = colors.onPrimary
            titleColor = colors.onPrimary
            subColor = colors.onPrimary.copy(alpha = 0.86f)
            metaColor = colors.onPrimary
            bgBrush = Brush.linearGradient(
                listOf(colors.primary, Color(if (colors.dark) 0xFF2BB678.toInt() else 0xFF0B8A59.toInt()))
            )
            title = "已锁定 · 频段级"
            if (rec != null) {
                rec.nrBands.forEach { chips += Triple("n$it", colors.onPrimary, colors.onPrimary.copy(alpha = 0.16f)) }
                rec.lteBands.forEach { chips += Triple("B$it", colors.onPrimary, colors.onPrimary.copy(alpha = 0.16f)) }
                if (rec.verified) softChip = "回读一致 ✓"
                val cleanNote = rec.note.replace("· 回读一致", "").trim().trimEnd('·', ' ').trim()
                sub = (if (rec.verified) "已回读校验通过 · " else "") + cleanNote.ifBlank { "已写入锁定" }
                metaMain = ""
                metaCap = "已持续"
            } else {
                sub = "已写入锁定"
            }
        }

        MainActivity.LockUiState.MODE_LOCKED -> {
            iconKind = FlIconKind.SLIDERS
            iconBg = colors.accent2.copy(alpha = 0.16f)
            iconFg = colors.accent2
            bgColor = colors.accent2.copy(alpha = if (colors.dark) 0.18f else 0.12f)
            borderColor = colors.accent2.copy(alpha = 0.38f)
            title = "已限制定式 · ${activity.lockModeLabel.ifBlank { "制式级" }}"
            chips += Triple("仅制式级", colors.accent2, colors.accent2.copy(alpha = 0.18f))
            sub = "本机无可用 AT 通道，未锁定具体频段"
            metaMain = "未锁频段"
        }

        MainActivity.LockUiState.FAILED_RESTORED -> {
            iconKind = FlIconKind.ALERT
            iconBg = colors.bad.copy(alpha = 0.15f)
            iconFg = colors.bad
            titleColor = colors.bad
            bgColor = colors.bad.copy(alpha = if (colors.dark) 0.18f else 0.11f)
            borderColor = colors.bad.copy(alpha = 0.38f)
            title = "锁定未生效 · 已自动恢复"
            sub = activity.lockNotice.ifBlank { "已恢复运营商自动选网" }
            metaMain = "已回退"
        }

        else -> {
            iconKind = FlIconKind.UNLOCK
            iconBg = colors.card
            iconFg = colors.text2
            bgColor = colors.block
            borderColor = colors.text3.copy(alpha = 0.46f)
            title = "未锁定 · 自动选网"
            chips += Triple("自动", colors.text2, colors.card)
            sub = activity.unlockedBannerSub()
        }
    }

    val shape = flSquircle(23.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .testTag("lock_status_banner")
            .clip(shape)
            .then(if (bgBrush != null) Modifier.background(bgBrush) else Modifier.background(bgColor))
            .then(if (borderColor != null) Modifier.border(1.2.dp, borderColor, shape) else Modifier)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(42.dp).clip(flSquircle(21.dp)).background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            if (spinner) RotatingSpinner(iconFg) else FlIcon(iconKind, 21.dp, iconFg)
        }
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (chips.isNotEmpty() || softChip != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    chips.forEach { c ->
                        FlChip(
                            text = c.first,
                            fg = c.second,
                            bg = c.third,
                            sizeSp = 10.5f,
                            bold = true,
                            hPad = 7.dp,
                            vPad = 2.dp,
                        )
                    }
                    if (softChip != null) {
                        Text(
                            text = softChip,
                            color = colors.onPrimary.copy(alpha = 0.86f),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
            Text(
                text = sub,
                color = subColor,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
            if (st == MainActivity.LockUiState.LOCKING) {
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    activity.lockStepLabels.forEachIndexed { i, label ->
                        if (i > 0) Spacer(Modifier.width(4.dp))
                        val idx = activity.lockStepIndex.coerceIn(0, activity.lockStepLabels.lastIndex)
                        val active = i == idx
                        val done = i < idx
                        Box(
                            modifier = Modifier
                                .clip(PillShape)
                                .background(if (active) colors.primary else colors.primary.copy(alpha = if (colors.dark) 0.22f else 0.12f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = label,
                                color = when {
                                    active -> colors.onPrimary
                                    done -> colors.text
                                    else -> colors.text2
                                },
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
            if (progressVisible) {
                FlProgressBar(
                    percent = progressPct,
                    colors = colors,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp),
                )
            }
        }
        if (st != MainActivity.LockUiState.AUTO || metaMain.isNotBlank()) {
            val big = st == MainActivity.LockUiState.BAND_LOCKED
            // 固定右侧列宽 + 等宽计时数字，避免数字字宽变化挤压左侧内容导致卡片高度跳动
            Column(modifier = Modifier.width(64.dp), horizontalAlignment = Alignment.End) {
                if (st == MainActivity.LockUiState.BAND_LOCKED && rec != null) {
                    var nowMs by remember(rec.ts) { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(rec.ts, st) {
                        while (true) {
                            nowMs = System.currentTimeMillis()
                            delay(1000)
                        }
                    }
                    Text(
                        text = activity.fmtLockDuration(rec.ts, nowMs),
                        color = metaColor,
                        fontSize = 14.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                    )
                } else if (metaMain.isNotBlank()) {
                    Text(
                        text = metaMain,
                        color = metaColor,
                        fontSize = if (big) 14.5.sp else 11.5.sp,
                        fontWeight = if (big) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                    )
                }
                if (metaCap.isNotBlank()) {
                    Text(
                        text = metaCap,
                        color = metaColor.copy(alpha = 0.72f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsCard(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    FlCard(colors = colors, radius = 30.dp, padH = 6.dp, padV = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val availBackends = activity.probes.values.count { it.available }
            StatCell(
                value = activity.cells.size.toString(),
                label = "当前小区",
                sub = if (activity.cells.isEmpty()) "等待数据" else "系统缓存",
                colors = colors,
                modifier = Modifier.weight(1f),
            )
            VDivider(colors)
            StatCell(
                value = availBackends.toString(),
                label = "可用通道",
                sub = if (activity.canLockBands()) "可锁频段" else if (availBackends > 0) "仅制式" else "未探测",
                colors = colors,
                modifier = Modifier.weight(1f),
            )
            VDivider(colors)
            StatCell(
                value = activity.measured.size.toString(),
                label = "实测频段",
                sub = if (activity.measured.isEmpty()) "尚未测速" else "参与加权",
                colors = colors,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatCell(value: String, label: String, sub: String, colors: FlColors, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = value, color = colors.text, fontSize = 24.sp, fontWeight = FontWeight.Medium)
        Text(text = label, color = colors.text2, fontSize = 12.5.sp, modifier = Modifier.padding(top = 4.dp))
        Text(text = sub, color = colors.text3, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun VDivider(colors: FlColors) {
    Box(modifier = Modifier.width(1.dp).height(36.dp).background(colors.hairline))
}

@Composable
private fun RecRow(
    activity: MainActivity,
    colors: FlColors,
    r: Recommendation,
    rank: Int,
    compact: Boolean,
    onClick: (() -> Unit)?,
) {
    val base = Modifier
        .fillMaxWidth()
        .clip(SquircleShape(16.dp))
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 2.dp, vertical = 11.dp)
    Column(modifier = base) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(PillShape)
                    .background(if (rank == 0) colors.primary else colors.inset),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = (rank + 1).toString(),
                    color = if (rank == 0) colors.onPrimary else colors.text2,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Column(modifier = Modifier.weight(1f).padding(start = 11.dp, end = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = activity.shortBand(r.rat, r.band),
                        color = colors.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val ratTone = if (r.rat == "NR") colors.primary else colors.accent2
                    Spacer(Modifier.width(6.dp))
                    FlChip(
                        text = r.rat,
                        fg = ratTone,
                        bg = ratTone.copy(alpha = if (colors.dark) 0.22f else 0.13f),
                        sizeSp = 9.5f,
                        bold = true,
                        hPad = 5.dp,
                        vPad = 2.dp,
                    )
                    if (r.isCurrent) {
                        Spacer(Modifier.width(6.dp))
                        FlChip(
                            text = "当前驻留",
                            fg = colors.onGoodFill,
                            bg = colors.goodFill,
                            sizeSp = 9.5f,
                            bold = true,
                            hPad = 6.dp,
                            vPad = 2.dp,
                        )
                    }
                    Text(
                        text = r.role,
                        color = colors.text2,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 7.dp).weight(1f, fill = false),
                    )
                }
                Text(
                    text = "${activity.freqLabel(r.rat, r.band)}MHz · ${r.bw}MHz 带宽 · 容量 ${r.baseScore} · 覆盖 ${r.cov}",
                    color = colors.text3,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (!compact) {
                    Text(
                        text = r.note,
                        color = colors.text3,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "%.0f".format(r.finalScore),
                    color = scoreColorOf(r.finalScore, colors),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (r.measuredMbps != null) {
                    Spacer(Modifier.height(4.dp))
                    FlChip(
                        text = "实测 %.0fM".format(r.measuredMbps),
                        fg = colors.accent2,
                        bg = colors.accent2.copy(alpha = if (colors.dark) 0.22f else 0.13f),
                        sizeSp = 9.5f,
                        bold = true,
                        hPad = 6.dp,
                        vPad = 2.dp,
                    )
                } else {
                    Text(
                        text = "综合分",
                        color = colors.text3,
                        fontSize = 10.5.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        ScoreBar(score = r.finalScore, colors = colors)
    }
}

@Composable
private fun RecCard(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    val recs = remember(activity.uiVersion) { activity.recommend() }
    FlCard(colors = colors) {
        CardHeader(
            title = "推荐频段",
            sub = "「${activity.strategy.label}」策略 · 先验 + 实测 + 驻留加权",
            action = "查看全部",
            onAction = { activity.switchTab(1) },
            glyph = FlIconKind.SIGNAL,
            colors = colors,
        )
        if (recs.isEmpty()) {
            Text(
                text = "暂无推荐（数据集为空）",
                color = colors.text2,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 12.dp),
            )
        } else {
            recs.take(5).forEachIndexed { i, r ->
                if (i > 0) FlDivider(colors, top = 2.dp, bottom = 2.dp)
                RecRow(activity, colors, r, i, compact = true) { activity.confirmLockBand(r) }
            }
            Text(
                text = "点按任意频段可单独强锁；推荐分 = 策略先验 + 本机实测 + 当前驻留加成",
                color = colors.text3,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(start = 2.dp, top = 12.dp),
            )
        }
    }
}

@Composable
private fun CellRow(colors: FlColors, c: CellSample) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ratColor = when (c.rat) {
            "NR" -> colors.primary
            "LTE" -> colors.accent2
            else -> colors.text2
        }
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(44.dp)
                .clip(SquircleShape(16.dp))
                .background(ratColor.copy(alpha = if (colors.dark) 0.22f else 0.13f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (c.band != null) c.shortBand() else c.rat.take(3),
                color = ratColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Column(modifier = Modifier.weight(1f).padding(start = 11.dp, end = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${c.rat} · ${if (c.band != null) c.shortBand() else "未知频段"}",
                    color = colors.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (c.registered) {
                    Spacer(Modifier.width(6.dp))
                    FlChip(
                        text = "服务中",
                        fg = colors.onGoodFill,
                        bg = colors.goodFill,
                        sizeSp = 9.5f,
                        bold = true,
                        hPad = 6.dp,
                        vPad = 2.dp,
                    )
                }
                if (c.bandInferred) {
                    Spacer(Modifier.width(6.dp))
                    FlChip(
                        text = "ARFCN 推算",
                        fg = colors.warn,
                        bg = colors.warn.copy(alpha = 0.14f),
                        sizeSp = 9.5f,
                        hPad = 6.dp,
                        vPad = 2.dp,
                    )
                }
            }
            val meta = buildString {
                append("PCI ").append(c.pci?.toString() ?: "-")
                append(" · ARFCN ").append(c.arfcn?.toString() ?: "-")
                if (c.mhz != null) append(" · ").append("%.0fMHz".format(c.mhz))
                c.tac?.let { append(" · TAC ").append(it) }
                c.ci?.let { append(" · ").append(if (c.rat == "NR") "NCI " else "CI ").append(it) }
            }
            Text(
                text = meta,
                color = colors.text3,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            val sigColor = if (c.rsrp == null) {
                colors.text3
            } else {
                when {
                    c.rsrp >= -85 -> colors.good
                    c.rsrp >= -100 -> colors.warn
                    else -> colors.bad
                }
            }
            Text(
                text = if (c.rsrp != null) "${c.rsrp} dBm" else "-- dBm",
                color = sigColor,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
            )
            val sig = buildString {
                if (c.sinr != null) append("SINR ").append(c.sinr).append("dB")
                if (c.rsrq != null) {
                    if (isNotEmpty()) append("  ")
                    append("RSRQ ").append(c.rsrq).append("dB")
                }
            }
            if (sig.isNotEmpty()) {
                Text(
                    text = sig,
                    color = colors.text3,
                    fontSize = 10.5.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun CellCard(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    FlCard(colors = colors, padV = 18.dp, bottomMargin = 4.dp) {
        CardHeader(
            title = "当前小区",
            sub = if (activity.cells.isEmpty()) "未读取到" else "${activity.cells.size} 个 · 按信号强度排序",
            action = if (activity.cells.isNotEmpty()) "详情" else null,
            onAction = { activity.switchTab(2) },
            glyph = FlIconKind.RADAR,
            colors = colors,
        )
        if (activity.cells.isEmpty()) {
            Text(
                text = if (activity.loadedOnce) "未读到小区信息：${activity.permReason}" else "读取中…",
                color = colors.text2,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 12.dp),
            )
        } else {
            activity.cells.take(2).forEachIndexed { i, c ->
                if (i > 0) FlDivider(colors, top = 2.dp, bottom = 2.dp)
                CellRow(colors, c)
            }
        }
    }
}

// ===========================================================================
// 页 1：频段排行
// ===========================================================================

@Composable
private fun BandsPage(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    val recs = remember(activity.uiVersion) { activity.recommend() }

    FlCard(colors = colors) {
        CardHeader(
            title = "频段排行",
            sub = "「${activity.strategy.label}」策略 · 先验 + 实测 + 驻留加权运行中",
            glyph = FlIconKind.SIGNAL,
            colors = colors,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val filters = listOf("ALL" to "全部", "NR" to "NR 5G", "LTE" to "LTE 4G")
            filters.forEach { (key, label) ->
                val on = activity.bandFilter == key
                Text(
                    text = label,
                    color = if (on) colors.onPrimary else colors.text2,
                    fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                    modifier = Modifier
                        .testTag("filter_$key")
                        .clip(PillShape)
                        .background(if (on) colors.primary else colors.block)
                        .clickable {
                            if (activity.bandFilter != key) {
                                activity.bandFilter = key
                                activity.render()
                            }
                        }
                        .padding(horizontal = 15.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
        }
        Text(
            text = "实测库：${activity.measured.size} 个频段" + if (activity.canLockBands()) " · 点按任意行可单独强锁" else " · 点按任意行查看并尝试锁定",
            color = colors.text3,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 2.dp, top = 12.dp),
        )
    }

    FlCard(colors = colors, padH = 16.dp, padV = 6.dp) {
        val filtered = recs.withIndex().filter { (_, r) -> activity.bandFilter == "ALL" || r.rat == activity.bandFilter }
        if (filtered.isEmpty()) {
            Text(
                text = "该制式下暂无频段数据",
                color = colors.text2,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            filtered.forEachIndexed { i, (origIdx, r) ->
                if (i > 0) FlDivider(colors)
                RecRow(activity, colors, r, origIdx, compact = false) { activity.confirmLockBand(r) }
            }
        }
    }

    FlCard(colors = colors, radius = 30.dp, padV = 16.dp, bottomMargin = 4.dp) {
        Text(text = "评分怎么来的", color = colors.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
        Text(
            text = "· 峰值：容量 93% + 覆盖 7%，毫米波因强锁易失联会被扣分\n" +
                "· 均衡：容量 55% + 覆盖 45%，日常最稳\n" +
                "· 覆盖：容量 20% + 覆盖 80%，室内/郊区优先\n" +
                "· 有本机实测时：先验 42% + 实测 58%；当前已驻留再 +2.5",
            color = colors.text2,
            fontSize = 12.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

// ===========================================================================
// 页 2：小区与诊断
// ===========================================================================

@Composable
private fun CellsPage(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    // 当前小区
    FlCard(colors = colors, padV = 16.dp) {
        CardHeader(
            title = "当前小区",
            sub = "系统缓存 allCellInfo · 不主动搜网 · 已注册服务小区优先",
            glyph = FlIconKind.RADAR,
            colors = colors,
        )
        if (activity.cells.isEmpty()) {
            Text(
                text = if (activity.loadedOnce) "未读到小区信息：${activity.permReason}\n请授予「电话状态 + 精确位置」权限，并打开系统定位开关。" else "读取中…",
                color = colors.text2,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
            )
        } else {
            activity.cells.take(10).forEachIndexed { i, c ->
                if (i > 0) FlDivider(colors)
                CellRow(colors, c)
            }
        }
    }

    // 下发基站信息
    ServingCard(activity, colors)

    // 设备与诊断
    FlCard(colors = colors) {
        CardHeader(
            title = "设备与诊断",
            sub = "只读信息，不修改系统状态",
            glyph = FlIconKind.INFO,
            colors = colors,
        )
        KvRow("机型", activity.devModelText, colors)
        KvRow("芯片", activity.devChipText, colors)
        KvRow("基带", activity.devBasebandText, colors)
        KvRow("系统", activity.devSystemText, colors)
        val cm = activity.carrierMatch
        val cBasis = when {
            cm != null && cm.carrier != null -> cm.fullBasis()
            !activity.plmnLabel.isBlank() && activity.plmnLabel != "-" -> "PLMN ${activity.plmnLabel} · SPN ${activity.servingDetails.simOperatorName ?: "-"}"
            else -> "SPN ${activity.servingDetails.simOperatorName ?: "-"}"
        }
        KvRow("运营商", "${activity.carrier?.name ?: "未收录"} · $cBasis" + if (activity.roaming) " · 漫游" else "", colors)
        KvRow(
            "特权通道",
            if (!activity.loadedOnce) "检测中…" else activity.privilegeText(),
            colors,
            valueColor = if (activity.rootOk || activity.shizukuOk) colors.good else colors.warn,
        )
        KvRow(
            "小区读取",
            if (activity.permOk) "正常" else activity.permReason,
            colors,
            valueColor = if (activity.permOk) colors.good else colors.warn,
        )
        val availNames = activity.probes.filterValues { it.available }.keys.mapNotNull { id ->
            when (id) {
                "at" -> "AT（${activity.registry.atProfileLabel()}）"
                else -> activity.registry.backends.firstOrNull { it.id == id }?.title
            }
        }
        KvRow("锁频后端", if (!activity.loadedOnce) "探测中…" else availNames.joinToString(" + ").ifBlank { "无（仅可观测 + 测速）" }, colors)
        val cap = activity.capability
        KvRow(
            "终端能力",
            if (cap == null) "读取中…" else {
                val nr = when (cap.nrSupported) {
                    true -> "5G 支持"
                    false -> "4G 终端（仅 LTE）"
                    null -> "5G 能力未知"
                }
                "$nr · ${cap.source}"
            },
            colors,
        )
    }

    // 通道能力
    FlCard(colors = colors, bottomMargin = 4.dp) {
        CardHeader(
            title = "锁频通道能力",
            sub = "Qualcomm QMI（QRTR）/ AT 串口（含 MTK rild-atci）→ 通用制式 → 厂商工程模式",
            glyph = FlIconKind.LOCK,
            colors = colors,
        )
        activity.registry.backends.forEach { b ->
            val p = activity.probes[b.id]
            val ok = p?.available == true
            BackendRow(
                ok = ok,
                title = if (b.id == "at" && ok) "${b.title} · ${activity.registry.atProfileLabel()}" else b.title,
                okChip = "可用",
                badChip = "不可用",
                detail = p?.detail ?: if (activity.loadedOnce) "未探测" else "探测中…",
                colors = colors,
            )
        }
        val engEntries = activity.cachedEngEntries ?: emptyList()
        BackendRow(
            ok = engEntries.isNotEmpty(),
            title = "厂商工程模式（手工锁频）",
            okChip = "${engEntries.size} 个入口",
            badChip = "未找到",
            detail = if (engEntries.isNotEmpty()) {
                engEntries.take(3).joinToString(" · ") { "${it.label}（${it.pkg}）" }
            } else {
                activity.cachedEngFallback
            },
            colors = colors,
        )
        Text(
            text = "厂商通道（${activity.devVendorLabel}）",
            color = colors.text2,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = VendorChannels.advice(activity.devVendor),
            color = colors.text2,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (activity.diagNodes.isNotEmpty()) {
            Text(
                text = "已探测到节点：" + activity.diagNodes.joinToString("  "),
                color = colors.text3,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Text(
            text = "说明：频段锁定的入口由基带厂商决定。Qualcomm 平台（root）通过 QRTR 直连 QMI NAS 读写 LTE / NR-SA / NR-NSA 频段掩码，写入即生效且支持回读校验，恢复时回写硬件支持的全频段；AT 通道可用时做频段级强锁（写入前读回 → 写入 → 回读校验 → 驻留确认；写入失败或未驻留自动恢复选网并回读确认），AT 探测会动态枚举串口并尝试备用波特率，MediaTek 额外识别 AT+EPBSE/AT+EPBSEH，root 下还会尝试 rild-atci 套接字；Shizuku 授权后自动重探。无可用频段通道时按策略切换 NR/LTE 制式（仅制式级），频段级可改用「厂商工程模式」手选，或按厂商通道说明使用专用工具。",
            color = colors.text3,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 9.dp),
        )
    }
}

@Composable
private fun BackendRow(
    ok: Boolean,
    title: String,
    okChip: String,
    badChip: String,
    detail: String,
    colors: FlColors,
) {
    Row(modifier = Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 4.dp)) {
        FlIcon(
            kind = if (ok) FlIconKind.CIRCLE_CHECK else FlIconKind.CIRCLE_X,
            size = 18.dp,
            tint = if (ok) colors.good else colors.text3,
            modifier = Modifier.padding(top = 1.dp),
        )
        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = if (ok) colors.text else colors.text2,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(7.dp))
                FlChip(
                    text = if (ok) okChip else badChip,
                    fg = if (ok) colors.onGoodFill else colors.text3,
                    bg = if (ok) colors.goodFill else colors.block,
                    sizeSp = 9.5f,
                    bold = true,
                    hPad = 6.dp,
                    vPad = 2.dp,
                )
            }
            Text(
                text = detail,
                color = colors.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun ServingCard(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    val d: ServingDetails = activity.servingDetails
    FlCard(colors = colors, padV = 18.dp) {
        val src = "数据源 CellInfo" + if (d.atRawLines.isNotEmpty()) " + AT 直读" else ""
        CardHeader(
            title = "下发基站信息",
            sub = "服务小区 / SIM / 邻区摘要 · $src",
            glyph = FlIconKind.ANTENNA,
            colors = colors,
        )
        val s = d.serving ?: d.cells.firstOrNull()
        if (s == null) {
            Text(
                text = if (activity.loadedOnce) "暂未读取到下发基站信息：${activity.permReason}\n需要「电话状态 + 精确位置」权限并打开系统定位开关。" else "读取中…",
                color = colors.text2,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
            )
        } else {
            val ratColor = when (s.rat) {
                "NR" -> colors.primary
                "LTE" -> colors.accent2
                else -> colors.text2
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(50.dp)
                        .height(44.dp)
                        .clip(SquircleShape(16.dp))
                        .background(ratColor.copy(alpha = if (colors.dark) 0.22f else 0.13f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (s.band != null) s.shortBand() else s.rat.take(3),
                        color = ratColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Column(modifier = Modifier.weight(1f).padding(start = 11.dp)) {
                    Text(
                        text = "${s.rat} ${if (s.band != null) s.shortBand() else "未知频段"} · 服务小区",
                        color = colors.text,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    val sub = buildString {
                        append("PLMN ").append(s.plmn() ?: "-")
                        if (s.mcc != null && s.mnc != null) append("（").append(activity.carrierNameForMccMnc(s.mcc, s.mnc)).append("）")
                        if (s.registered) append(" · 已注册")
                    }
                    Text(
                        text = sub,
                        color = colors.text3,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            val identity = buildString {
                append(s.cellIdLabel())
                s.tac?.let { append(" · TAC/LAC ").append(it) }
                append(" · PCI ").append(s.pci?.toString() ?: "-")
            }
            KvRow("基站标识", identity, colors)
            val radio = buildString {
                s.band?.let { append(if (s.rat == "NR") "n$it" else "B$it").append(" · ") }
                append("ARFCN ").append(s.arfcn?.toString() ?: "-")
                s.mhz?.let { append(" · ").append("%.1fMHz".format(it)) }
                s.bandwidthMhz()?.let { append(" · 带宽 ").append(it).append("MHz") }
            }
            KvRow("频点带宽", radio, colors)
            val sig = buildString {
                append("RSRP ").append(s.rsrp?.let { "$it dBm" } ?: "-")
                append(" · RSRQ ").append(s.rsrq?.let { "$it dB" } ?: "-")
                append(" · SINR ").append(s.sinr?.let { "$it dB" } ?: "-")
                s.rssi?.let { append(" · RSSI $it dBm") }
                s.cqi?.let { append(" · CQI $it") }
                s.timingAdvance?.let { append(" · TA $it") }
            }
            val sigColor = when {
                s.rsrp == null -> colors.text3
                s.rsrp >= -85 -> colors.good
                s.rsrp >= -100 -> colors.warn
                else -> colors.bad
            }
            KvRow("信号质量", sig, colors, valueColor = sigColor)
            if (s.csiRsrp != null || s.csiRsrq != null || s.csiSinr != null) {
                val csi = buildString {
                    append("CSI-RSRP ").append(s.csiRsrp?.let { "$it dBm" } ?: "-")
                    append(" · CSI-RSRQ ").append(s.csiRsrq?.let { "$it dB" } ?: "-")
                    append(" · CSI-SINR ").append(s.csiSinr?.let { "$it dB" } ?: "-")
                }
                KvRow("NR CSI-RS", csi, colors)
            }
            val net = buildString {
                append("数据 ").append(d.dataNetworkType).append(" · 语音 ").append(d.voiceNetworkType)
                append(" · 数据连接 ").append(d.dataState)
                if (d.roaming) append(" · 漫游中")
                if (!d.networkOperatorName.isNullOrBlank()) append(" · ").append(d.networkOperatorName)
            }
            KvRow("网络状态", net, colors)
            val nbs = d.neighbors
            if (nbs.isNotEmpty()) {
                val txt = nbs.take(4).joinToString("；") { n ->
                    val bandTxt = when {
                        n.band == null -> "未知"
                        n.rat == "NR" -> "n${n.band}"
                        else -> "B${n.band}"
                    }
                    "$bandTxt PCI${n.pci ?: "-"} ${n.rsrp?.let { "$it dBm" } ?: "-"}"
                }
                KvRow("邻区 ${nbs.size} 个", txt, colors)
            }
        }

        if (d.sims.isNotEmpty()) {
            val simTxt = d.sims.joinToString(" ｜ ") { sim ->
                buildString {
                    append("卡").append(sim.slotIndex + 1).append(' ')
                    append(sim.carrierName?.takeIf { it.isNotBlank() } ?: sim.displayName?.takeIf { it.isNotBlank() } ?: "未知")
                    sim.mccMnc?.let { append(' ').append(it) }
                    if (sim.isEmbedded) append(" eSIM")
                }
            }
            KvRow("SIM 卡槽", simTxt, colors)
        }

        if (d.atRawLines.isNotEmpty()) {
            Text(
                text = "AT 直读（${d.atSourceLabel ?: "Quectel"}）",
                color = colors.text2,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 12.dp),
            )
            SelectionContainer {
                Text(
                    text = d.atRawLines.joinToString("\n"),
                    color = colors.text2,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .testTag("at_raw")
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(SquircleShape(16.dp))
                        .background(colors.logBg)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}

// ===========================================================================
// 页 3：工具与日志
// ===========================================================================

private data class ActionDef(
    val title: String,
    val sub: String,
    val icon: FlIconKind,
    val tag: String,
    val tinted: Boolean,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsPage(activity: MainActivity, colors: FlColors) {
    activity.uiVersion
    val defs = listOf(
        ActionDef("主动扫描测速", "逐频段锁定 → 测速 → 恢复", FlIconKind.RADAR, "act_sweep", true) { activity.sweep() },
        ActionDef("被动观测 90 秒", "不锁频，移动中采样", FlIconKind.GAUGE, "act_observe", false) { activity.observeOnly() },
        ActionDef("一键测速", "当前网络真实吞吐", FlIconKind.BOLT, "act_speed", true) { activity.quickSpeed() },
        ActionDef("刷新诊断", "重读小区与通道能力", FlIconKind.REFRESH, "act_refresh", false) { activity.ensurePermsThenRefresh(forceProbe = true) },
        ActionDef("厂商工程模式", "手工勾选 / 限制频段", FlIconKind.SLIDERS, "act_engineer", true) { activity.openEngineerMode() },
        ActionDef("系统 RadioInfo", "拨号盘工程菜单", FlIconKind.INFO, "act_radio", false) { activity.openRadioInfo() },
        ActionDef("导出报告", "复制到 Download/BandPilot", FlIconKind.EXPORT, "act_export", false) { activity.exportToSdcard() },
        ActionDef("恢复运营商默认", "清除全部锁定", FlIconKind.RESET, "act_restore", false) { activity.restore() },
    )
    val busy = activity.busy
    FlCard(colors = colors) {
        CardHeader(
            title = "快捷操作",
            sub = "扫描 / 观测会依次锁定频段并测速，结束后自动恢复选网",
            glyph = FlIconKind.BOLT,
            colors = colors,
        )
        val rows = defs.chunked(2)
        rows.forEachIndexed { rowIdx, pair ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = if (rowIdx == 0) 14.dp else 10.dp),
            ) {
                pair.forEachIndexed { col, d ->
                    if (col > 0) Spacer(Modifier.width(10.dp))
                    ActionTile(d, colors, enabled = !busy, modifier = Modifier.weight(1f)) {
                        activity.runGuarded { d.onClick() }
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.width(10.dp))
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    activity.lastLock?.let { rec ->
        LastLockCard(rec, colors)
    }

    // 日志
    FlCard(colors = colors, padV = 18.dp) {
        activity.uiVersion
        CardHeader(
            title = "运行日志",
            sub = "最近 8000 字符 · 可长按选择复制",
            action = "清空",
            onAction = { activity.clearLog() },
            glyph = FlIconKind.SLIDERS,
            colors = colors,
        )
        SelectionContainer {
            Text(
                text = activity.logText.ifEmpty { "就绪" },
                color = colors.text2,
                fontSize = 11.5.sp,
                lineHeight = 19.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .testTag("log_view")
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(SquircleShape(16.dp))
                    .background(colors.logBg)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    }

    Text(
        text = "BandPilot ${BuildConfig.VERSION_NAME} · Compose + AndroidLiquidGlass 定制版 · Android 10+ · 数据集 ${activity.datasetVersion}\n频段先验是参考基线，你这台机器测出来的数字才是结论",
        color = colors.text3,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
    )
}

@Composable
private fun ActionTile(
    d: ActionDef,
    colors: FlColors,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .testTag(d.tag)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(SquircleShape(20.dp))
            .background(colors.block)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 13.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(SquircleShape(12.dp))
                .background(if (d.tinted) colors.primaryContainer else colors.inset),
            contentAlignment = Alignment.Center,
        ) {
            FlIcon(d.icon, 18.dp, if (d.tinted) colors.onPrimaryContainer else colors.text2)
        }
        Text(
            text = d.title,
            color = colors.text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            text = d.sub,
            color = colors.text3,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun LastLockCard(rec: LockRecord, colors: FlColors) {
    FlCard(colors = colors) {
        CardHeader(
            title = "上次强锁记录",
            sub = "已落盘，重启后仍保留",
            glyph = FlIconKind.LOCK,
            colors = colors,
        )
        KvRow("运营商", rec.carrierName, colors)
        KvRow("策略", LockStrategy.of(rec.strategyKey).label, colors)
        val target = buildString {
            if (rec.nrBands.isNotEmpty()) append("NR ").append(rec.nrBands.joinToString(" / ") { "n$it" })
            if (rec.nrBands.isNotEmpty() && rec.lteBands.isNotEmpty()) append(" + ")
            if (rec.lteBands.isNotEmpty()) append("LTE ").append(rec.lteBands.joinToString(" / ") { "B$it" })
        }
        KvRow("锁定目标", target.ifBlank { "-" }, colors)
        KvRow("通道", rec.backendTitle, colors)
        KvRow("结果", (if (rec.ok) "成功 · " else "失败 · ") + rec.note, colors, valueColor = if (rec.ok) colors.good else colors.bad)
        val t = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(rec.ts))
        KvRow("时间", t, colors)
    }
}

// ===========================================================================
// 弹窗：警示框与底部选择面板
// ===========================================================================

@Composable
private fun FlAlertDialog(spec: AlertSpec, colors: FlColors, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SquircleShape(34.dp))
                .background(colors.card)
                .padding(start = 24.dp, top = 22.dp, end = 24.dp, bottom = 20.dp),
        ) {
            Column {
                Text(text = spec.title, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = spec.message,
                    color = colors.text2,
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(modifier = Modifier.fillMaxWidth().padding(top = 20.dp)) {
                    FlButton(
                        text = spec.cancelLabel,
                        colors = colors,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("dialog_cancel"),
                        primary = false,
                        onClick = onDismiss,
                    )
                    Spacer(Modifier.width(8.dp))
                    FlButton(
                        text = spec.confirmLabel,
                        colors = colors,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("dialog_confirm"),
                        primary = true,
                        onClick = {
                            onDismiss()
                            spec.onConfirm()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FlPickerDialog(spec: PickerSpec, colors: FlColors, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SquircleShape(28.dp))
                    .background(colors.card)
                    .padding(bottom = 8.dp),
            ) {
                Text(
                    text = spec.title,
                    color = colors.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 10.dp),
                )
                Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    spec.items.forEachIndexed { i, label ->
                        if (i > 0) {
                            Box(
                                modifier = Modifier
                                    .padding(start = 20.dp)
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(colors.hairline)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("picker_$i")
                                .clickable {
                                    onDismiss()
                                    spec.onPick(i)
                                }
                                .padding(start = 20.dp, top = 14.dp, end = 18.dp, bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                color = colors.text,
                                fontSize = 15.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (i == spec.selectedIndex) {
                                Spacer(Modifier.width(10.dp))
                                FlIcon(FlIconKind.CHECK, 18.dp, colors.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
