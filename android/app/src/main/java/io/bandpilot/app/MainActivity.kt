package io.bandpilot.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import io.bandpilot.app.core.AtBackend
import io.bandpilot.app.core.BandBackend
import io.bandpilot.app.core.BandStore
import io.bandpilot.app.core.BandTables
import io.bandpilot.app.core.BackendRegistry
import io.bandpilot.app.core.Carrier
import io.bandpilot.app.core.CarrierMatch
import io.bandpilot.app.core.CarrierResolver
import io.bandpilot.app.core.CellMonitor
import io.bandpilot.app.core.CellSample
import io.bandpilot.app.core.DeviceProfile
import io.bandpilot.app.core.Engine
import io.bandpilot.app.core.LockOutcome
import io.bandpilot.app.core.LockPlan
import io.bandpilot.app.core.LockRecord
import io.bandpilot.app.core.LockStateSync
import io.bandpilot.app.core.LockSyncTarget
import io.bandpilot.app.core.LockStrategy
import io.bandpilot.app.core.ProbeResult
import io.bandpilot.app.core.QualcommQmiBackend
import io.bandpilot.app.core.RadioCapability
import io.bandpilot.app.core.RadioInfoLauncher
import io.bandpilot.app.core.Recommendation
import io.bandpilot.app.core.RootShell
import io.bandpilot.app.core.ServingDetails
import io.bandpilot.app.core.ShizukuBridge
import io.bandpilot.app.core.SpeedTest
import io.bandpilot.app.core.VendorChannels
import io.bandpilot.app.core.VendorEngineerMode
import io.bandpilot.app.core.measuredMap
import io.bandpilot.app.ui.AlertSpec
import io.bandpilot.app.ui.BandPilotRoot
import io.bandpilot.app.ui.Palette
import io.bandpilot.app.ui.PickerSpec
import io.bandpilot.app.ui.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    // ---- 核心 ----
    internal lateinit var tables: BandTables
    internal lateinit var profile: DeviceProfile
    private lateinit var monitor: CellMonitor
    internal lateinit var engine: Engine
    internal lateinit var registry: BackendRegistry
    internal lateinit var store: BandStore
    internal lateinit var palette: Palette

    // ---- Compose 状态桥接（uiVersion 作为整页刷新信号） ----
    internal var uiVersion by mutableIntStateOf(0)
    internal var scrollResetSignal by mutableIntStateOf(0)
    internal var scrollBottomSignal by mutableIntStateOf(0)
    internal var logText by mutableStateOf("")
    internal var alertDialog by mutableStateOf<AlertSpec?>(null)
    internal var pickerDialog by mutableStateOf<PickerSpec?>(null)

    // ---- 状态 ----
    internal var detectedCarrier: Carrier? = null
    internal var carrier: Carrier? = null
    internal var cells: List<CellSample> = emptyList()
    internal var measured: MutableMap<String, Double> = mutableMapOf()
    internal var strategy: LockStrategy = LockStrategy.BALANCED
    internal var manualCarrierId: String? = null
    internal var probes: Map<String, ProbeResult> = emptyMap()
    internal var rootOk = false
    internal var shizukuOk = false
    internal var autoMode = true
    internal var carrierMatch: CarrierMatch? = null
    internal var capability: RadioCapability? = null
    internal var servingDetails: ServingDetails = ServingDetails()
    internal var diagNodes: List<String> = emptyList()
    private var shizukuAsked = false
    internal var loadedOnce = false
    private var lastRootRecheckAt = 0L
    private var rootRecheckPosted = false
    internal var permOk = false
    internal var permReason = "未检查"
    internal var plmnLabel = "-"
    internal var netType = "?"
    internal var roaming = false
    internal var lastLock: LockRecord? = null

    // ---- 锁定状态（对齐 Demo：Hero 顶部状态横幅 + 顶栏副标题 + 按钮随状态切换） ----
    internal enum class LockUiState { AUTO, LOCKING, RESTORING, BAND_LOCKED, MODE_LOCKED, FAILED_RESTORED }

    internal var lockState = LockUiState.AUTO
    internal var activeLock: LockRecord? = null
    internal var lockModeLabel = ""
    internal var lockNotice = ""
    internal var lockBusyTarget = ""
    internal var lockStepIndex = 0
    internal var lockStepText = ""
    internal val lockStepLabels = listOf("读回", "写入", "校验", "驻留")
    internal val lockStepPct = intArrayOf(18, 48, 78, 100)

    internal var busy = false
    internal var liveStatus = ""
    internal var tab = 0
    internal var bandFilter = "ALL"

    private val logBuf = StringBuilder()

    // ---- 设备与诊断（IO 刷新后缓存，UI 只读） ----
    internal var cachedEngEntries: List<VendorEngineerMode.Entry>? = null
    internal var cachedEngFallback = "检测中…"
    internal var devModelText = "读取中…"
    internal var devChipText = "读取中…"
    internal var devBasebandText = "读取中…"
    internal var devSystemText = "读取中…"
    internal var devVendor = "unknown"
    internal var devVendorLabel = "未识别"

    internal val datasetVersion: String get() = if (::tables.isInitialized) tables.version else "-"

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            window.decorView.postDelayed({ maybeRequestShizuku() }, 400L)
            refresh()
        }

    private val shizukuPermListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread { onPrivilegeMaybeChanged() }
    }
    private val shizukuBinderListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread {
            RootShell.invalidate()
            maybeRequestShizuku()
            onPrivilegeMaybeChanged()
        }
    }

    private data class RefreshData(
        val root: Boolean,
        val shizuku: Boolean,
        val cells: List<CellSample>,
        val probes: Map<String, ProbeResult>,
        val perm: Pair<Boolean, String>,
        val match: CarrierMatch,
        val cap: RadioCapability,
        val details: ServingDetails,
        val diagNodes: List<String>,
        val engEntries: List<VendorEngineerMode.Entry>,
        val engFallback: String,
        val devModel: String,
        val devChip: String,
        val devBaseband: String,
        val devSystem: String,
        val devVendor: String,
        val devVendorLabel: String,
        val lockBackendId: String = "",
        val lockBackendTitle: String = "",
        val restricted: Pair<Set<Int>, Set<Int>>? = null,
        val modeValue: Int? = null,
    )

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = Theme.of(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !palette.dark
            isAppearanceLightNavigationBars = !palette.dark
        }

        val loaded = runCatching { BandTables.get(this) }.getOrElse { e ->
            showFatal("频段数据集 assets/carrier_bands.json 读取或解析失败\n\n${e.javaClass.name}: ${e.message}")
            return
        }
        tables = loaded
        profile = DeviceProfile(this)
        monitor = CellMonitor(this)
        engine = Engine(this)
        registry = BackendRegistry(profile)
        store = BandStore(this)
        measured = store.loadMeasured()
        autoMode = store.autoMode
        strategy = store.strategy
        manualCarrierId = store.manualCarrierId
        lastLock = store.loadLastLock()
        logText = ""

        runCatching {
            setContent { BandPilotRoot(this) }
        }.onFailure { e ->
            showFatal("界面构建失败（已记录日志）\n\n${e.javaClass.name}: ${e.message}")
            return
        }
        // 注册 Shizuku 监听：服务启动/授权完成后自动刷新通道能力
        ShizukuBridge.addPermissionListener(shizukuPermListener)
        ShizukuBridge.addBinderListener(shizukuBinderListener)

        appendLog("BandPilot ${BuildConfig.VERSION_NAME} 启动 · 数据集 ${tables.version}")
        ensurePermsThenRefresh()
    }

    override fun onResume() {
        super.onResume()
        if (::tables.isInitialized) {
            runOnUiThread {
                if (RootShell.isShizuku() != shizukuOk && RootShell.isShizuku()) onPrivilegeMaybeChanged()
                recheckRootOnReturn()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 从 Magisk / KernelSU / APatch 授权弹窗或管理器切回时，窗口重新获焦 → 立即重查 root 状态。
        if (hasFocus && ::tables.isInitialized) recheckRootOnReturn()
    }

    /**
     * root 状态在运行中会变化：用户可能在 Magisk 弹窗里点了允许、或去管理器里手动放行后切回。
     * 此时不能沿用上一次「未授权」的缓存，必须清缓存重查；发现 root 后立即重探锁频通道。
     */
    private fun recheckRootOnReturn() {
        if (rootOk || !loadedOnce || isFinishing || !::tables.isInitialized) return
        if (busy) return
        val now = SystemClock.uptimeMillis()
        if (now - lastRootRecheckAt < 1500L) return
        lastRootRecheckAt = now
        RootShell.invalidate()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { RootShell.isRoot() }
            if (ok && !rootOk) {
                // 先置位，随后 refresh() 会复用刚拿到的 root 缓存，避免「每次询问」模式下重复弹 su。
                rootOk = true
                appendLog("检测到 root 授权已生效，重新探测锁频通道…")
                refresh(forceProbe = true)
            } else if (!ok && RootShell.lastRootDiagnostic.isNotBlank()) {
                // 仅写日志，不覆盖主界面；方便用户从「运行日志」看到 su 超时/被拒绝/路径问题。
                appendLog("root 暂未通过：${RootShell.lastRootDiagnostic}")
            }
        }
    }

    /** 一次刷新结束后的轻量重查（避免弹窗刚被允许、页面还停在旧状态）。 */
    private fun scheduleRootRecheck() {
        if (rootOk || !loadedOnce || rootRecheckPosted || isFinishing) return
        rootRecheckPosted = true
        window.decorView.postDelayed({
            rootRecheckPosted = false
            recheckRootOnReturn()
        }, 900L)
    }

    override fun onDestroy() {
        runCatching { ShizukuBridge.removePermissionListener(shizukuPermListener) }
        runCatching { ShizukuBridge.removeBinderListener(shizukuBinderListener) }
        super.onDestroy()
    }

    /** 检测到 Shizuku 服务且未授权时，弹一次 Shizuku 授权请求。 */
    private fun maybeRequestShizuku() {
        if (RootShell.isRoot() || shizukuAsked) return
        if (!ShizukuBridge.isInstalled(this) || !ShizukuBridge.isAlive() || ShizukuBridge.isGranted()) return
        shizukuAsked = true
        appendLog("检测到 Shizuku 服务，请求 ADB 调试授权…")
        ShizukuBridge.requestPermission(4242)
    }

    /** Shizuku 授权状态变化：刷新特权缓存并重读通道/小区。 */
    private fun onPrivilegeMaybeChanged() {
        val granted = RootShell.isShizuku()
        if (granted == shizukuOk && loadedOnce) {
            updateHeader()
            return
        }
        shizukuOk = granted
        RootShell.invalidate()
        if (granted) appendLog("Shizuku ADB 授权成功，已切换为 ADB shell 特权模式")
        if (!busy) refresh() else updateHeader()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val night = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        // 深浅色切换时重建界面以应用对应调色盘（状态均已持久化，不会丢）
        if (night != palette.dark) recreate()
    }

    /** 兜底错误页：任何启动期异常都不许静默闪退，把原因留在屏幕上。 */
    private fun showFatal(msg: String) {
        runCatching {
            val tv = android.widget.TextView(this).apply {
                text = buildString {
                    append("BandPilot 启动异常\n\n").append(msg)
                    append("\n\n崩溃堆栈已写入：\n")
                    append("Android/data/").append(packageName).append("/files/crash.txt")
                    append("\n\n长按可复制，发给开发者定位。")
                }
                textSize = 13f
                setTextColor(Color.parseColor("#B3261E"))
                val p = (20 * resources.displayMetrics.density).toInt()
                setPadding(p, p * 2, p, p)
                setTextIsSelectable(true)
            }
            setContentView(android.widget.ScrollView(this).apply { addView(tv) })
        }
    }

    // =======================================================================
    // Compose 状态桥接
    // =======================================================================

    internal fun bumpUi() {
        uiVersion++
    }

    internal fun render(resetScroll: Boolean = false) {
        if (resetScroll) scrollResetSignal++
        bumpUi()
    }

    internal fun switchTab(idx: Int) {
        if (idx == tab) return
        tab = idx
        scrollResetSignal++
        bumpUi()
    }

    internal fun updateHeader() {
        bumpUi()
    }

    /** 顶栏副标题与配色（随锁定状态/任务状态实时变化）。 */
    internal fun headerSubtitle(): Pair<String, Int> {
        val opName = carrier?.name ?: "未识别运营商"
        val sub: String
        val tone: Int
        if (busy) {
            val st = lockState
            sub = when (st) {
                LockUiState.RESTORING -> "正在解除锁定…"
                LockUiState.LOCKING -> liveStatus.ifBlank { "正在锁定…" }
                else -> liveStatus.ifBlank { "处理中…" }
            }
            tone = palette.primary
        } else {
            when (lockState) {
                LockUiState.BAND_LOCKED -> {
                    sub = "已锁定 ${activeLock?.let { lockTargetShort(it) } ?: "频段"} · $opName · ${netLabel()}"
                    tone = palette.primary
                }
                LockUiState.MODE_LOCKED -> {
                    sub = "已限制定式 · ${lockModeLabel.ifBlank { "制式级" }} · $opName"
                    tone = palette.accent2
                }
                LockUiState.FAILED_RESTORED -> {
                    sub = "锁定未生效 · 已恢复自动 · $opName"
                    tone = palette.bad
                }
                else -> {
                    sub = "频段领航 · $opName · ${netLabel()}"
                    tone = palette.text2
                }
            }
        }
        return sub to tone
    }

    internal fun netLabel(): String = when (netType) {
        "NR" -> "5G NR"
        "LTE" -> "4G LTE"
        "WCDMA" -> "3G WCDMA"
        "GSM" -> "2G GSM"
        "UNKNOWN", "?", "OTHER" -> "无数据"
        else -> netType
    }

    internal fun shortBand(rat: String, band: Int): String =
        if (rat == "NR") "n$band" else "B$band"

    internal fun freqLabel(rat: String, band: Int): String =
        if (rat == "NR") (tables.nrBand(band)?.name ?: "?") else (tables.lteBand(band)?.name ?: "?")

    /** 基于最近一次刷新得到的探测结果，选出当前可用的首选后端。 */
    internal fun primaryBackend(): BandBackend? {
        val list = registry.backends
        return list.firstOrNull { it.id != "mode" && probes[it.id]?.available == true }
            ?: list.firstOrNull { probes[it.id]?.available == true }
    }

    internal fun canLockBands(): Boolean =
        probes["at"]?.available == true || probes["qcom"]?.available == true

    /** 结合终端 5G 能力与 QMI 硬件支持频段生成当前最优方案（自动剔除基带不支持的频段）。 */
    internal fun currentPlan(): LockPlan {
        val hw = (primaryBackend() as? QualcommQmiBackend)?.supportedBands()
        return engine.plan(
            tables, carrier, cells, strategy, measured, capability?.nrSupported,
            supportedLte = hw?.first, supportedNr = hw?.second,
        )
    }

    internal fun recommend(): List<Recommendation> {
        val all = engine.recommend(tables, carrier, cells, strategy, measured)
        val hw = (primaryBackend() as? QualcommQmiBackend)?.supportedBands() ?: return all
        return all.filter {
            (it.rat == "NR" && it.band in hw.second) || (it.rat == "LTE" && it.band in hw.first)
        }
    }

    internal fun privilegeText(): String = when {
        rootOk -> "root（su）已授权"
        shizukuOk -> "Shizuku ADB 已授权"
        else -> "未授权（root / Shizuku 均不可用）"
    }

    private fun unlockBannerFallback(): String = unlockedBannerSub()

    // =======================================================================
    // 锁定状态辅助
    // =======================================================================

    internal fun nowHm(ts: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))

    internal fun fmtLockDuration(startTs: Long, now: Long = System.currentTimeMillis()): String {
        val sec = ((now - startTs) / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
    }

    internal fun lockTargetShort(rec: LockRecord): String {
        val parts = ArrayList<String>()
        if (rec.nrBands.isNotEmpty()) parts += rec.nrBands.joinToString("/") { "n$it" }
        if (rec.lteBands.isNotEmpty()) parts += rec.lteBands.joinToString("/") { "B$it" }
        return parts.joinToString(" · ").ifBlank { "频段" }
    }

    internal fun planTargetShort(plan: LockPlan): String {
        val parts = ArrayList<String>()
        if (plan.nrBands.isNotEmpty()) parts += plan.nrBands.joinToString("/") { "n$it" }
        if (plan.lteBands.isNotEmpty()) parts += plan.lteBands.joinToString("/") { "B$it" }
        return parts.joinToString(" · ").ifBlank { "目标频段" }
    }

    internal fun modeLabelForOutcome(note: String, plan: LockPlan): String {
        val fromNote = Regex("已切换制式：([^（(]+)").find(note)?.groupValues?.getOrNull(1)?.trim()
        if (!fromNote.isNullOrBlank()) return fromNote
        return when {
            plan.nrPrimary == null -> "仅 LTE"
            plan.strategy == LockStrategy.PEAK -> "仅 NR"
            plan.strategy == LockStrategy.BALANCED -> "NR + LTE"
            else -> "全制式自动"
        }
    }

    internal fun unlockedBannerSub(): String {
        if (lockNotice.isNotBlank()) return lockNotice
        val rec = lastLock
        if (rec != null && rec.ok) {
            return "上次锁定记录 ${lockTargetShort(rec)}（${nowHm(rec.ts)}）· 本次启动尚未重新校验，点刷新诊断确认"
        }
        return "当前未写入任何频段限制，手机按运营商策略自动切换"
    }

    internal fun updateLockStep(step: String) {
        if (lockState != LockUiState.LOCKING) return
        val s = step.trim()
        lockStepIndex = when {
            s.contains("①") || s.contains("读回") -> 0
            s.contains("②") || s.contains("写入频段") -> 1
            s.contains("③") || s.contains("回读校验") -> 2
            s.contains("④") || s.contains("⑤") || s.contains("⑥") || s.contains("驻留") || s.contains("恢复") -> 3
            else -> lockStepIndex
        }
        lockStepText = s
            .removePrefix("① ").removePrefix("② ").removePrefix("③ ")
            .removePrefix("④ ").removePrefix("⑤ ").removePrefix("⑥ ")
            .trim().take(90)
        runOnUiThread {
            bumpUi()
        }
    }

    internal fun dismissFailure() {
        lockState = LockUiState.AUTO
        activeLock = null
        lockNotice = "已保持运营商自动选网 · ${nowHm()}"
        render()
    }

    // =======================================================================
    // 状态 / 日志 / 进度
    // =======================================================================

    internal fun runGuarded(block: () -> Unit) {
        if (busy) {
            appendLog("正在执行，请等待当前任务结束")
            return
        }
        block()
    }

    internal fun appendLog(s: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val snapshot: String
        synchronized(logBuf) {
            logBuf.append('[').append(ts).append("] ").append(s).append('\n')
            if (logBuf.length > 60_000) logBuf.delete(0, 20_000)
            snapshot = logBuf.toString().takeLast(8000)
        }
        runOnUiThread {
            logText = snapshot
            if (tab == 3) scrollBottomSignal++
            bumpUi()
        }
    }

    internal fun clearLog() {
        synchronized(logBuf) { logBuf.setLength(0) }
        appendLog("日志已清空")
    }

    private fun setBusy(b: Boolean, hint: String = "") {
        busy = b
        liveStatus = if (b) hint else ""
        runOnUiThread {
            bumpUi()
        }
    }

    private fun updateLiveStatus(s: String) {
        liveStatus = s.take(80)
        runOnUiThread { bumpUi() }
    }

    // =======================================================================
    // 权限与刷新
    // =======================================================================

    internal fun ensurePermsThenRefresh(forceProbe: Boolean = false) {
        val need = listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ACCESS_FINE_LOCATION)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) {
            window.decorView.postDelayed({ maybeRequestShizuku() }, 400L)
            refresh(forceProbe)
        } else {
            permLauncher.launch(need.toTypedArray())
        }
    }

    /**
     * 用回读的通道掩码同步锁定 UI（返回值 = 是否需要触发中断扫描的自动恢复）。
     * 只在非 LOCKING/RESTORING 时执行；基带未限制时才清掉残留的 BAND_LOCKED。
     */
    private fun applyLockReadSync(d: RefreshData): Boolean {
        if (lockState == LockUiState.LOCKING || lockState == LockUiState.RESTORING) return false

        if (store.sweepInProgress) {
            store.sweepInProgress = false
            if (LockStateSync.interruptedSweepNeedsRestore(true, d.restricted)) {
                appendLog(
                    "检测到上次扫描中途退出且频段仍被限制（LTE ${d.restricted?.first.orEmpty().sorted()} · NR ${d.restricted?.second.orEmpty().sorted()}），自动恢复全频段"
                )
                return true
            }
            appendLog("已清理上次扫描中断标记：当前基带未处于收窄频段限制")
        }

        when (LockStateSync.target(lockState.name, d.restricted)) {
            LockSyncTarget.BAND_LOCKED -> {
                val restricted = d.restricted!!
                val lte = restricted.first
                val nr = restricted.second
                val prev = lastLock
                val same = prev != null && prev.ok &&
                    prev.nrBands.toSet() == nr && prev.lteBands.toSet() == lte
                val now = System.currentTimeMillis()
                val rec = LockRecord(
                    ts = if (same && prev.ts > 0L) prev.ts else now,

                    carrierId = carrier?.id ?: prev?.carrierId ?: "unknown",
                    carrierName = carrier?.name ?: prev?.carrierName ?: "",
                    strategyKey = prev?.strategyKey ?: strategy.key,
                    nrBands = nr.sorted(),
                    lteBands = lte.sorted(),
                    primaryRat = if (nr.isNotEmpty()) "NR" else "LTE",
                    primaryBand = nr.sorted().firstOrNull() ?: lte.sorted().firstOrNull() ?: -1,
                    backendId = d.lockBackendId,
                    backendTitle = d.lockBackendTitle,
                    ok = true,
                    verified = true,
                    note = if (same && prev.note.isNotBlank()) prev.note else "基带回读确认当前锁定",
                )
                val changed = lockState != LockUiState.BAND_LOCKED ||
                    activeLock?.nrBands != rec.nrBands || activeLock?.lteBands != rec.lteBands ||
                    lastLock?.nrBands != rec.nrBands || lastLock?.lteBands != rec.lteBands
                activeLock = rec
                lastLock = rec
                lockState = LockUiState.BAND_LOCKED
                lockNotice = ""
                store.saveLastLock(rec)
                if (changed) {
                    appendLog("通道回读同步：当前限制 ${lockTargetShort(rec)}（${rec.backendTitle}），已恢复「已锁定」显示")
                }
            }
            LockSyncTarget.AUTO -> {
                activeLock = null
                lastLock = null
                store.saveLastLock(null)
                lockState = LockUiState.AUTO
                appendLog("通道回读同步：当前无频段限制，已同步为「自动选网」")
            }
            LockSyncTarget.KEEP -> {
                if (lockState == LockUiState.AUTO) {
                    val rec = lastLock
                    if (rec != null && rec.ok && rec.backendId == "mode" &&
                        d.modeValue != null && d.modeValue != 27
                    ) {
                        activeLock = rec
                        lockState = LockUiState.MODE_LOCKED
                        lockModeLabel = modeLabelForOutcome(rec.note, currentPlan())
                        appendLog("通道回读同步：制式限制仍为 ${d.modeValue}，已恢复「已限制定式」显示")
                    }
                }
            }
        }
        return false
    }

    private fun refresh(forceProbe: Boolean = false) {
        if (busy) return
        setBusy(true, "读取设备与网络状态…")
        lifecycleScope.launch {
            try {
                val d: RefreshData = withContext(Dispatchers.IO) {
                    // getprop 会 fork 子进程，必须在后台线程预热，避免首次进入小区页/启动时阻塞 UI
                    runCatching { profile.warmUp() }
                    // root 已确认时复用缓存（避免 Magisk「每次询问」模式重复弹窗）；
                    // root 尚未确认时，手动刷新/重探才清缓存重试；授权弹窗返回后的重查由 onResume/获焦触发。
                    if (forceProbe && !rootOk) RootShell.invalidate()
                    val root = RootShell.isRoot()
                    val shizuku = RootShell.isShizuku()
                    val cellList = monitor.snapshot(tables)
                    // 自动刷新复用缓存；只有手动「刷新诊断」/顶部刷新按钮才强制重新枚举串口与命令族。
                    if (forceProbe) registry.invalidate()
                    val ps = runCatching { registry.probes }
                        .getOrElse { emptyMap<String, ProbeResult>() }
                    // 以回读的基带真实掩码同步锁定 UI（不依赖本地内存状态；失败不影响刷新）
                    val lockBackend = registry.backends.firstOrNull { it.id != "mode" && ps[it.id]?.available == true }
                    val restrictedRead = runCatching { lockBackend?.readRestrictedBands() }.getOrNull()
                    val modeRead = if (ps["mode"]?.available == true) {
                        runCatching { registry.modeBackend.currentModeValue() }.getOrNull()
                    } else null
                    val perm = monitor.permissionState()
                    val match = CarrierResolver.resolve(
                        t = tables,
                        simPlmnRaw = monitor.simPlmn(),
                        netPlmnRaw = monitor.plmn(),
                        cellPlmnRaw = monitor.cellPlmn(cellList),
                        simName = monitor.simOperatorName(),
                        netName = monitor.operatorName(),
                        spn = monitor.simOperatorName(),
                        carrierIdName = monitor.carrierIdName(),
                    )
                    val cap = monitor.radioCapability(profile, cellList)
                    val rawAt = runCatching { registry.atServingRaw() }.getOrDefault(emptyList())
                    val details = ServingDetails(
                        cells = cellList,
                        serving = monitor.servingCell(cellList),
                        sims = runCatching { monitor.simSlots() }.getOrDefault(emptyList()),
                        networkOperatorName = monitor.operatorName(),
                        simOperatorName = monitor.simOperatorName(),
                        dataNetworkType = runCatching { monitor.networkType() }.getOrDefault("?"),
                        voiceNetworkType = runCatching { monitor.voiceNetworkType() }.getOrDefault("?"),
                        dataState = runCatching { monitor.dataState() }.getOrDefault("?"),
                        roaming = runCatching { monitor.isRoaming() }.getOrDefault(false),
                        atRawLines = rawAt,
                        atSourceLabel = registry.atProfileLabel(),
                    )
                    RefreshData(
                        root = root,
                        shizuku = shizuku,
                        cells = cellList,
                        probes = ps,
                        perm = perm,
                        match = match,
                        cap = cap,
                        details = details,
                        diagNodes = runCatching { VendorChannels.probeDiagNodes() }.getOrDefault(emptyList()),
                        engEntries = runCatching {
                            VendorEngineerMode.availableFor(applicationContext, profile.vendor, profile.brand, profile.manufacturer)
                        }.getOrDefault(emptyList()),
                        engFallback = runCatching {
                            "未检测到可启动的厂商工程界面；可尝试拨号：" +
                                VendorEngineerMode.forDevice(profile).mapNotNull { it.dialCode }.distinct().take(3)
                                    .joinToString("  ").ifBlank { "无" }
                        }.getOrDefault("未检测到可启动的厂商工程界面"),
                        devModel = runCatching { profile.marketingModel().ifBlank { "未知" } }.getOrDefault("未知"),
                        devChip = runCatching { "${profile.vendorLabel()} · ${profile.platformLabel()}" }.getOrDefault("-"),
                        devBaseband = runCatching {
                            profile.basebandLabel() + if (profile.basebandVersion.isNotBlank()) " · ${profile.basebandVersion}" else ""
                        }.getOrDefault("-"),
                        devSystem = "Android ${profile.release}（API ${profile.sdk}）",
                        devVendor = runCatching { profile.vendor }.getOrDefault("unknown"),
                        devVendorLabel = runCatching { profile.vendorLabel() }.getOrDefault("未识别"),
                        lockBackendId = lockBackend?.id.orEmpty(),
                        lockBackendTitle = lockBackend?.title.orEmpty(),
                        restricted = restrictedRead,
                        modeValue = modeRead,
                    )
                }
                rootOk = d.root
                shizukuOk = d.shizuku
                cells = d.cells
                probes = d.probes
                permOk = d.perm.first
                permReason = d.perm.second
                carrierMatch = d.match
                detectedCarrier = d.match.carrier
                capability = d.cap
                servingDetails = d.details
                diagNodes = d.diagNodes
                cachedEngEntries = d.engEntries
                cachedEngFallback = d.engFallback
                devModelText = d.devModel
                devChipText = d.devChip
                devBasebandText = d.devBaseband
                devSystemText = d.devSystem
                devVendor = d.devVendor
                devVendorLabel = d.devVendorLabel
                val manual = manualCarrierId?.let { id -> tables.carriers.firstOrNull { it.id == id } }
                carrier = manual ?: detectedCarrier
                netType = d.details.dataNetworkType
                roaming = d.details.roaming
                plmnLabel = d.match.plmn ?: "-"
                if (autoMode) {
                    strategy = engine.autoStrategy(tables, carrier, cells, measured, capability)
                } else {
                    strategy = store.strategy
                }
                val needSweepRestore = applyLockReadSync(d)
                loadedOnce = true
                setBusy(false)
                render()
                val manualTag = if (manualCarrierId != null) "（手动指定）" else ""
                val modeTag = if (autoMode) "智能匹配" else "手动固定"
                appendLog(
                    "刷新完成：${cells.size} 个小区 · 芯片 ${profile.socName}（${profile.vendorLabel()}）· 特权 ${RootShell.privilegeLabel()}" +
                        " · 运营商 ${carrier?.name ?: "未识别"}（${d.match.basis}$manualTag）· 策略 ${strategy.label}（$modeTag）"
                )
                if (!d.root && !d.shizuku) {
                    appendLog("root 检测未通过：${RootShell.lastRootDiagnostic.ifBlank { "su 无响应或未授权" }}")
                }
                scheduleRootRecheck()
                if (needSweepRestore) restore(fromInterruptedSweep = true)
            } catch (t: Throwable) {
                // 刷新链路任何异常都不许把进程带走，留在日志里给人看
                appendLog("刷新失败：${t.javaClass.simpleName}: ${t.message}")
                setBusy(false)
                runCatching { updateHeader() }
                scheduleRootRecheck()
            }
        }
    }

    // =======================================================================
    // 交互：策略 / 运营商 / 确认框
    // =======================================================================

    internal fun onStrategyChanged(idx: Int) {
        val s = LockStrategy.entries.getOrElse(idx) { LockStrategy.BALANCED }
        val wasAuto = autoMode
        autoMode = false
        store.autoMode = false
        if (s == strategy && !wasAuto) return
        strategy = s
        store.strategy = s
        appendLog("锁定策略手动固定为「${s.label}」：${s.desc}")
        render()
    }

    /** 长按策略条：恢复「自动匹配更优方案」。 */
    internal fun restoreAutoStrategy() {
        autoMode = true
        store.autoMode = true
        val auto = engine.autoStrategy(tables, carrier, cells, measured, capability)
        val changed = auto != strategy
        strategy = auto
        appendLog("已恢复智能策略匹配：${auto.label}（${auto.desc}）")
        render()
        if (changed) refresh()
    }

    internal fun showCarrierDialog() {
        val all = tables.carriers
        val names = ArrayList<String>()
        names.add("自动识别" + (detectedCarrier?.let { "（当前：${it.name}）" } ?: "（未识别）"))
        for (c in all) names.add("${c.name} · ${c.country} · ${c.mcc}${c.mnc.firstOrNull() ?: ""}")
        val selectedIndex = manualCarrierId?.let { id -> all.indexOfFirst { it.id == id } + 1 }
            ?.takeIf { it > 0 } ?: 0
        pickerDialog = PickerSpec("选择运营商", names, selectedIndex) { which ->
            if (which == 0) {
                manualCarrierId = null
                store.manualCarrierId = null
                appendLog("运营商恢复自动识别")
            } else {
                val c = all[which - 1]
                manualCarrierId = c.id
                store.manualCarrierId = c.id
                appendLog("运营商手动指定：${c.name}（${c.country}）")
            }
            carrier = manualCarrierId?.let { id -> tables.carriers.firstOrNull { it.id == id } } ?: detectedCarrier
            if (autoMode) strategy = engine.autoStrategy(tables, carrier, cells, measured, capability)
            render()
        }
    }

    internal fun confirmLockBand(r: Recommendation) {
        if (busy) {
            appendLog("正在执行，请等待当前任务结束")
            return
        }
        val base = currentPlan()
        val backend = primaryBackend()
        val msg = buildString {
            append("主锁：").append(shortBand(r.rat, r.band))
            append("（").append(r.role).append(" · ").append(r.bw).append("MHz）\n")
            if (r.rat == "NR" && base.lteBands.isNotEmpty()) {
                append("LTE 锚点：").append(base.lteBands.joinToString(" / ") { "B$it" }).append("（保持数据与回落）\n")
            }
            append("综合评分：").append("%.0f".format(r.finalScore)).append("（容量 ").append(r.baseScore).append(" / 覆盖 ").append(r.cov).append("）\n")
            r.measuredMbps?.let { append("本机实测：").append("%.1f".format(it)).append(" Mbps\n") }
            append("通道：").append(backend?.title ?: "无可用通道")
            if (backend != null && backend.id == "mode") {
                append("\n注意：本机无频段级通道（AT/QMI），只会切换网络制式，锁不到具体频段。")
            } else {
                append("\n写入后会回读校验并等待驻留；未能驻留会自动恢复自动选网。")
            }
        }
        alertDialog = AlertSpec(
            title = "强锁 ${shortBand(r.rat, r.band)} ？",
            message = msg,
            confirmLabel = "强锁",
            cancelLabel = "取消",
            onConfirm = { lockSingleBand(r) },
        )
    }

    // =======================================================================
    // 动作：强锁 / 恢复 / 扫描 / 观测 / 测速 / 导出 / 工程模式
    // =======================================================================

    private fun backendOrWarn(): BandBackend? {
        // 刷新后 probes 是权威结果；未刷新时退回注册表的惰性探测
        val b = primaryBackend() ?: registry.primary()
        if (b == null) {
            appendLog("没有可用的锁频后端。可用「被动观测 90 秒」采集各频段实测速率，或用「厂商工程模式」手工勾选。")
            return null
        }
        appendLog("使用通道：${b.title}（${probes[b.id]?.detail ?: "-"}）")
        return b
    }

    internal fun lockBest() {
        val plan = currentPlan()
        if (!plan.hasTarget) {
            appendLog("无可锁定的候选频段")
            return
        }
        executeLock(plan, "强锁最优频段")
    }

    private fun lockSingleBand(r: Recommendation) {
        val base = currentPlan()
        val plan = if (r.rat == "NR") {
            base.copy(
                nrPrimary = r.band, nrBands = listOf(r.band),
                primaryScore = r.finalScore, primaryRole = r.role, primaryBw = r.bw,
                primaryName = r.bandLabel, measuredMbps = r.measuredMbps,
                reason = "手动指定频段：${shortBand(r.rat, r.band)}",
            )
        } else {
            base.copy(
                nrPrimary = null, nrBands = emptyList(),
                ltePrimary = r.band, lteBands = listOf(r.band),
                primaryScore = r.finalScore, primaryRole = r.role, primaryBw = r.bw,
                primaryName = r.bandLabel, measuredMbps = r.measuredMbps,
                reason = "手动指定频段：${shortBand(r.rat, r.band)}",
            )
        }
        executeLock(plan, "强锁 ${shortBand(r.rat, r.band)}")
    }

    private fun executeLock(planIn: LockPlan, label: String) {
        val b = backendOrWarn() ?: return
        var plan = planIn
        if (b is AtBackend && !b.supportsNrLock && plan.nrBands.isNotEmpty()) {
            appendLog("AT 通道（${b.profileLabel}）不支持 5G NR 频段锁定，自动降级为 LTE 方案")
            plan = engine.plan(tables, carrier, cells, strategy, measured, nrSupported = false)
            if (!plan.hasTarget) {
                appendLog("无可用的 LTE 锁定目标")
                return
            }
        }
        lockState = LockUiState.LOCKING
        lockStepIndex = 0
        lockStepText = "① 读回当前频段设置…"
        lockBusyTarget = planTargetShort(plan)
        lockNotice = ""
        setBusy(true, "强锁 ${shortBand(plan.primaryRat, plan.primaryBand)} 中…")
        render()
        appendLog("▶ $label：${plan.targetLine()}（策略 ${plan.strategy.label}，通道 ${b.title}）")
        lifecycleScope.launch {
            val outcome: LockOutcome = withContext(Dispatchers.IO) {
                engine.strongLock(tables, b, plan, settleMs = 8_000) { step ->
                    appendLog(step)
                    updateLockStep(step)
                    updateLiveStatus(step)
                }
            }
            appendLog((if (outcome.ok) "✓ " else "× ") + "强锁结果：${outcome.note}")
            val rec = LockRecord(
                ts = outcome.ts,
                carrierId = carrier?.id ?: "unknown",
                carrierName = outcome.plan.carrierName,
                strategyKey = outcome.plan.strategy.key,
                nrBands = outcome.plan.nrBands,
                lteBands = outcome.plan.lteBands,
                primaryRat = outcome.plan.primaryRat,
                primaryBand = outcome.plan.primaryBand,
                backendId = outcome.backendId,
                backendTitle = outcome.backendTitle,
                ok = outcome.ok,
                verified = outcome.verified,
                note = outcome.note,
            )
            lastLock = rec
            store.saveLastLock(rec)
            val hm = nowHm(outcome.ts)
            if (outcome.ok) {
                activeLock = rec
                if (outcome.backendId == "mode") {
                    lockState = LockUiState.MODE_LOCKED
                    lockModeLabel = modeLabelForOutcome(outcome.note, outcome.plan)
                } else {
                    lockState = LockUiState.BAND_LOCKED
                    lockModeLabel = ""
                }
                lockNotice = ""
            } else {
                activeLock = null
                lockState = LockUiState.FAILED_RESTORED
                lockNotice = if (outcome.note.contains("未驻留")) {
                    "目标频段未驻留，已恢复运营商自动选网 · $hm"
                } else {
                    "锁定写入失败，已恢复运营商自动选网 · $hm"
                }
            }
            setBusy(false)
            render()
            refresh()
        }
    }

    internal fun restore(fromInterruptedSweep: Boolean = false) {
        val b = backendOrWarn() ?: return
        val prevState = lockState
        if (prevState != LockUiState.LOCKING && prevState != LockUiState.RESTORING) {
            lockState = LockUiState.RESTORING
            render()
        }
        setBusy(true, "恢复自动选网…")
        lifecycleScope.launch {
            val (op, verifiedBack) = withContext(Dispatchers.IO) {
                val r = b.clear()
                val v = runCatching { b.verifyRestored() }.getOrNull()
                r to v
            }
            val clean = op.ok && verifiedBack != false
            val verifyMsg = when (verifiedBack) {
                true -> "（回读校验通过）"
                false -> "（已下发恢复命令，但回读仍显示存在频段限制，请手动确认）"
                null -> "（该通道不支持回读校验）"
            }
            appendLog((if (clean) "✓ " else "× ") + "恢复默认：" + op.detail.replace("\n", " | ").take(240) + verifyMsg)
            if (clean) {
                lastLock = null
                store.saveLastLock(null)
                activeLock = null
                val hm = nowHm()
                lockState = LockUiState.AUTO
                lockNotice = when {
                    fromInterruptedSweep -> "已清理上次中断扫描的残留锁定，恢复自动选网 · $hm"
                    prevState == LockUiState.MODE_LOCKED -> "已解除制式限制，恢复运营商自动选网 · $hm"
                    prevState == LockUiState.AUTO -> "已恢复运营商默认 · $hm"
                    else -> "已解除锁定并恢复运营商默认 · $hm"
                }
            } else if (prevState != LockUiState.LOCKING && prevState != LockUiState.RESTORING) {
                lockState = prevState
            }
            setBusy(false)
            render()
            refresh()
        }
    }

    internal fun sweep() {
        val b = backendOrWarn() ?: return
        if (b.id != "at" && b.id != "qcom") {
            appendLog("本机没有频段级通道（AT/QMI），无法逐频段锁定测速。请改用「被动观测 90 秒」或「厂商工程模式」。")
            return
        }
        val recs = recommend()
        val plan = currentPlan()
        val supportsNr = when (b) {
            is AtBackend -> b.supportsNrLock
            is QualcommQmiBackend -> b.supportsNrLock
            else -> true
        }
        val cands = LinkedHashSet<Pair<String, Int>>()
        if (supportsNr) {
            plan.nrBands.take(2).forEach { cands.add("NR" to it) }
            recs.filter { it.rat == "NR" && it.band < 257 }.take(4).forEach { cands.add("NR" to it.band) }
        } else {
            appendLog("当前 AT 命令族（${(b as AtBackend).profileLabel}）不支持 NR 锁频，仅扫描 LTE 频段")
        }
        recs.filter { it.rat == "LTE" }.take(2).forEach { cands.add("LTE" to it.band) }
        val list = cands.toList()
        if (list.isEmpty()) {
            appendLog("无扫描候选")
            return
        }
        store.sweepInProgress = true
        setBusy(true, "逐频段扫描中，约 ${list.size * 30} 秒…")
        appendLog("开始扫描 ${list.size} 个频段：${list.joinToString { shortBand(it.first, it.second) }}")
        lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) {
                engine.sweep(tables, b, list, settleMs = 12_000, measure = true) { msg ->
                    appendLog(msg)
                    updateLiveStatus(msg)
                }
            }
            measured = store.mergeMeasured(rows.measuredMap())
            val f = runCatching { engine.saveReport("sweep", carrier, profile, rows) }.getOrNull()
            appendLog("扫描完成，实测库已更新：${measured.size} 个频段" + (f?.let { "，报告：${it.absolutePath}" } ?: ""))
            rows.forEach { appendLog(it.line(tables)) }
            // 扫描结束引擎已恢复自动选网；同步 UI 并清除中断标记
            store.sweepInProgress = false
            activeLock = null
            lockState = LockUiState.AUTO
            lockNotice = "扫描结束已恢复自动选网 · ${nowHm()}"
            lastLock = null
            store.saveLastLock(null)
            setBusy(false)
            render()
            refresh()
        }
    }

    internal fun observeOnly() {
        setBusy(true, "被动观测 90 秒，建议在移动中采集…")
        lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) {
                engine.observe(tables, 90_000, speedTestEach = true) { msg ->
                    appendLog(msg)
                    updateLiveStatus(msg)
                }
            }
            measured = store.mergeMeasured(rows.measuredMap())
            val f = runCatching { engine.saveReport("observe", carrier, profile, rows) }.getOrNull()
            appendLog("观测完成，实测库已更新：${measured.size} 个频段" + (f?.let { "，报告：${it.absolutePath}" } ?: ""))
            rows.forEach { appendLog(it.line(tables)) }
            setBusy(false)
            render()
            refresh()
        }
    }

    internal fun quickSpeed() {
        setBusy(true, "一键测速中…")
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { SpeedTest().run { appendLog(it) } }
            appendLog("测速：${r.short()}")
            setBusy(false)
            updateHeader()
        }
    }

    internal fun exportToSdcard() {
        if (busy) {
            appendLog("正在执行，请等待当前任务结束")
            return
        }
        val files = engine.listReports()
        if (files.isEmpty()) {
            appendLog("还没有报告，先跑一次扫描或观测")
            return
        }
        setBusy(true, "导出报告中…")
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                val dir = "/sdcard/Download/BandPilot"
                RootShell.run("mkdir -p $dir", 5_000)
                val cmds = files.joinToString("; ") {
                    "cp \"${it.absolutePath}\" \"$dir/${it.name}\""
                }
                val res = RootShell.run(cmds, 20_000)
                val check = RootShell.run("ls $dir 2>/dev/null | wc -l", 5_000)
                res to check
            }
            val (res, check) = r
            if (res.ok) {
                appendLog("✓ 已导出 ${files.size} 份报告到 /sdcard/Download/BandPilot（目录现有 ${check.out.trim()} 个文件）")
            } else {
                appendLog("导出失败：${res.compact()}")
                appendLog("可先手动查看内部路径：${files.first().absolutePath}")
            }
            setBusy(false)
            updateHeader()
        }
    }

    internal fun openEngineerMode() {
        val e = VendorEngineerMode.launchFor(this, profile.vendor, profile.brand, profile.manufacturer)
        if (e != null) {
            appendLog("已打开 ${e.label}（${e.pkg}）")
            appendLog("在该界面里可直接勾选/限制频段，保存后回到本 App 刷新即可看到效果")
            return
        }
        val avail = VendorEngineerMode.availableFor(this, profile.vendor, profile.brand, profile.manufacturer)
        appendLog("没有可直接启动的工程模式入口（${profile.vendorLabel()}）。")
        if (avail.isNotEmpty()) appendLog("本机存在但启动被拒：" + avail.joinToString { it.pkg })
        val codes = VendorEngineerMode.forDevice(profile)
            .mapNotNull { it.dialCode }.distinct().take(3)
        if (codes.isNotEmpty()) appendLog("请手工拨号尝试：" + codes.joinToString("   "))
    }

    internal fun openRadioInfo() {
        var opened = false
        for (i in RadioInfoLauncher.intents()) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { startActivity(i); true }.getOrDefault(false)
            if (ok) {
                opened = true
                appendLog("已打开系统 RadioInfo")
                break
            }
        }
        if (!opened) appendLog("本机没有暴露 RadioInfo 界面，请手工拨号 *#*#4636#*#*")
    }

    internal fun carrierNameForMccMnc(mcc: String?, mnc: String?): String {
        if (mcc.isNullOrBlank() || mnc.isNullOrBlank()) return "未知运营商"
        return runCatching { tables.findByPlmn(mcc, mnc)?.name }.getOrNull() ?: "$mcc$mnc"
    }
}
