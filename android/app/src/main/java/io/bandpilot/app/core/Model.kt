package io.bandpilot.app.core

/** LTE 频段元数据，字段与 3GPP TS 36.101 Table 5.7.3-1 对应。 */
data class LteBand(
    val b: Int,
    val name: String,
    val duplex: String,
    val dlLow: Double,
    val earfcnLo: Int,
    val earfcnHi: Int,
    val maxBw: Int,
)

/** NR 频段元数据，字段与 3GPP TS 38.104 Table 5.4.2.1-1 对应。 */
data class NrBand(
    val b: Int,
    val name: String,
    val duplex: String,
    val fLow: Int,
    val fHigh: Int,
    val arfcnLo: Int,
    val arfcnHi: Int,
    val maxBw: Int,
) {
    val isMmWave: Boolean get() = b >= 257
    /** 频段总带宽（MHz），用于容量评分。 */
    val spanMhz: Int get() = fHigh - fLow
}

/** 运营商在某频段上的部署评级。score = 理论峰值能力，cov = 覆盖/穿透能力。 */
data class BandRank(
    val rat: String,
    val band: Int,
    val bw: Int,
    val score: Int,
    val cov: Int,
    val role: String,
    val note: String,
)

data class Carrier(
    val id: String,
    val name: String,
    val short: String,
    val country: String,
    val mcc: String,
    val mnc: List<String>,
    val spn: List<String>,
    val rank: List<BandRank>,
    val fastest: String,
    val balanced: String,
    val coverage: String,
) {
    /** PLMN 如 46000 */
    fun plmns(): List<String> = mnc.map { mcc + it }

    fun nrRanks(): List<BandRank> = rank.filter { it.rat == "NR" }.sortedByDescending { it.score }
    fun lteRanks(): List<BandRank> = rank.filter { it.rat == "LTE" }.sortedByDescending { it.score }
}

/** 强锁策略：同一张卡在不同场景下「最好的频段」并不是同一个。 */
enum class LockStrategy(val key: String, val label: String, val desc: String) {
    PEAK("peak", "峰值", "追求最高理论速率，优先大带宽高频段"),
    BALANCED("balanced", "均衡", "容量与覆盖折中，日常最稳"),
    COVERAGE("coverage", "覆盖", "优先信号穿透与稳定驻留，室内/郊区首选"),
    ;

    companion object {
        fun of(key: String?): LockStrategy = entries.firstOrNull { it.key == key } ?: BALANCED

        /** 把数据集里的提示串（如 "n41" / "B3" / "n8"）解析成 (RAT, band)。 */
        fun parseHint(hint: String?): Pair<String, Int>? {
            val s = hint?.trim()?.uppercase().orEmpty()
            if (s.length < 2) return null
            val num = s.substring(1).toIntOrNull() ?: return null
            return when (s[0]) {
                'N' -> "NR" to num
                'B' -> "LTE" to num
                else -> null
            }
        }
    }
}

data class Recommendation(
    val rat: String,
    val band: Int,
    val bw: Int,
    val role: String,
    val note: String,
    val baseScore: Int,
    val cov: Int,
    val finalScore: Double,
    val isCurrent: Boolean,
    val measuredMbps: Double?,
    val bandLabel: String,
)

/**
 * 「该运营商当前最优频段」的可执行方案：
 * 主频段 + 同制式备选（防止走远一步就失联）+ LTE 锚点集合 + 解释。
 */
data class LockPlan(
    val strategy: LockStrategy,
    val carrierName: String,
    val generic: Boolean,
    val nrPrimary: Int?,
    val nrBands: List<Int>,
    val ltePrimary: Int?,
    val lteBands: List<Int>,
    val primaryScore: Double,
    val primaryRole: String,
    val primaryBw: Int,
    val primaryName: String,
    val measuredMbps: Double?,
    val reason: String,
) {
    val primaryRat: String get() = if (nrPrimary != null) "NR" else "LTE"
    val primaryBand: Int get() = nrPrimary ?: ltePrimary ?: -1
    val hasTarget: Boolean get() = nrPrimary != null || ltePrimary != null

    fun targetLine(): String = buildString {
        if (nrBands.isNotEmpty()) append("NR ").append(nrBands.joinToString(" / ") { "n$it" })
        if (nrBands.isNotEmpty() && lteBands.isNotEmpty()) append("  +  ")
        if (lteBands.isNotEmpty()) append("LTE ").append(lteBands.joinToString(" / ") { "B$it" })
        if (nrBands.isEmpty() && lteBands.isEmpty()) append("无可用目标")
    }
}

/** 一次强锁执行的结果，供 UI 展示并落盘为「上次锁定」。 */
data class LockOutcome(
    val ok: Boolean,
    val verified: Boolean,
    val plan: LockPlan,
    val backendId: String,
    val backendTitle: String,
    val steps: List<String>,
    val observedBand: String?,
    val note: String,
    val ts: Long = System.currentTimeMillis(),
)

/** 持久化到本地的最近一次锁定记录。 */
data class LockRecord(
    val ts: Long,
    val carrierId: String,
    val carrierName: String,
    val strategyKey: String,
    val nrBands: List<Int>,
    val lteBands: List<Int>,
    val primaryRat: String,
    val primaryBand: Int,
    val backendId: String,
    val backendTitle: String,
    val ok: Boolean,
    val verified: Boolean,
    val note: String,
)

enum class LockSyncTarget { KEEP, AUTO, BAND_LOCKED }

/** 锁定状态同步纯逻辑：以基带/通道回读的「限制集合」（空集合 = 该制式未限制）为准同步 UI。 */
object LockStateSync {

    fun target(current: String, restricted: Pair<Set<Int>, Set<Int>>?): LockSyncTarget {
        if (current == "LOCKING" || current == "RESTORING") return LockSyncTarget.KEEP
        if (restricted == null) return LockSyncTarget.KEEP
        if (restricted.first.isNotEmpty() || restricted.second.isNotEmpty()) return LockSyncTarget.BAND_LOCKED
        return if (current == "BAND_LOCKED") LockSyncTarget.AUTO else LockSyncTarget.KEEP
    }

    /** 上次扫描中途退出（sweepInProgress 仍为 true）且当前基带掩码被收窄 → 需要自动恢复全频段。 */
    fun interruptedSweepNeedsRestore(sweepInProgress: Boolean, restricted: Pair<Set<Int>, Set<Int>>?): Boolean =
        sweepInProgress && restricted != null &&
            (restricted.first.isNotEmpty() || restricted.second.isNotEmpty())
}

data class CellSample(
    val rat: String,          // NR / LTE / WCDMA / GSM
    val band: Int?,           // null = 未能解析
    val bandInferred: Boolean = false,
    val arfcn: Int?,
    val mhz: Double?,
    val rsrp: Int?,
    val rsrq: Int?,
    val sinr: Int?,
    val level: Int,
    val pci: Int?,
    // ---- 下发基站（服务/邻区）扩展字段：Android 10+ CellInfo 能读到的都读出来 ----
    val registered: Boolean = false,
    val mcc: String? = null,
    val mnc: String? = null,
    val tac: Int? = null,           // LTE TAC / NR TAC / 3G LAC
    val ci: Long? = null,           // LTE CI / NR NCI / 3G CID
    val bandwidthKhz: Int? = null,  // LTE 信道带宽（kHz）
    val csiRsrp: Int? = null,       // NR CSI-RS RSRP
    val csiRsrq: Int? = null,
    val csiSinr: Int? = null,
    val cqi: Int? = null,           // LTE CQI
    val timingAdvance: Int? = null, // LTE TA
    val rssi: Int? = null,
    val ts: Long = System.currentTimeMillis(),
) {
    val label: String
        get() = buildString {
            append(rat)
            if (band != null) append(" n").append(band)
            if (bandInferred) append("?")
        }

    fun shortBand(): String = if (rat == "NR") "n${band ?: "?"}" else "B${band ?: "?"}"

    fun plmn(): String? {
        val m = mcc?.takeIf { it.isNotBlank() } ?: return null
        val n = mnc?.takeIf { it.isNotBlank() } ?: return null
        return m + n
    }

    fun bandwidthMhz(): Int? = bandwidthKhz?.takeIf { it > 0 }?.let { (it + 500) / 1000 }

    fun cellIdLabel(): String = when (rat) {
        "NR" -> ci?.let { "NCI $it" } ?: "-"
        "LTE" -> ci?.let { "CI $it" } ?: "-"
        else -> ci?.let { "CID $it" } ?: "-"
    }
}

/** 终端/芯片能力画像，用于自动匹配更优的强锁方案。 */
data class RadioCapability(
    val nrSupported: Boolean?,   // null = 无法判定
    val nrSaLikely: Boolean?,
    val source: String,
    val rawFamily: Long? = null,
)

/** SIM 卡槽摘要。 */
data class SimSlotInfo(
    val slotIndex: Int,
    val subscriptionId: Int?,
    val carrierName: String?,
    val displayName: String?,
    val mccMnc: String?,
    val countryIso: String?,
    val isEmbedded: Boolean,
)

/** 下发基站/服务小区聚合信息（CellInfo + SIM + 可选 AT 直读）。 */
data class ServingDetails(
    val ts: Long = System.currentTimeMillis(),
    val cells: List<CellSample> = emptyList(),
    val serving: CellSample? = null,
    val sims: List<SimSlotInfo> = emptyList(),
    val networkOperatorName: String? = null,
    val simOperatorName: String? = null,
    val dataNetworkType: String = "?",
    val voiceNetworkType: String = "?",
    val dataState: String = "?",
    val roaming: Boolean = false,
    val atRawLines: List<String> = emptyList(),
    val atSourceLabel: String? = null,
) {
    val neighbors: List<CellSample> get() = cells.filter { it !== serving && !it.registered }
}

data class SpeedResult(
    val downMbps: Double = 0.0,
    val upMbps: Double? = null,
    val latencyMs: Double = 0.0,
    val jitterMs: Double = 0.0,
    val bytes: Long = 0,
    val durMs: Long = 0,
    val ok: Boolean = false,
    val err: String? = null,
) {
    fun short(): String = if (!ok) "测速失败: ${err ?: "unknown"}"
    else String.format("%.1f↓ %.1f↑ %dms", downMbps, upMbps ?: 0.0, latencyMs.toInt())
}

data class ProbeResult(val available: Boolean, val detail: String)

data class OpResult(val ok: Boolean, val detail: String)

data class ShellResult(val code: Int, val out: String, val err: String) {
    val ok: Boolean get() = code == 0
    fun compact(): String = (out + "\n" + err).trim().replace(Regex("\\s+"), " ").take(400)
}
