package io.bandpilot.app.core

/**
 * 频段控制后端。不同基带/厂商暴露的入口完全不同，所以做成可插拔：
 * probe() 先自证能力，只有 probe 通过的后端才允许被调用 apply()。
 * 任何一个后端失败都不会静默 —— 统一返回带原因的 OpResult。
 */
interface BandBackend {
    val id: String
    val title: String

    /** 是否支持"锁到指定频段集合"。 */
    fun probe(): ProbeResult

    fun apply(lte: Set<Int>, nr: Set<Int>): OpResult

    /** 恢复运营商默认（全频段）。 */
    fun clear(): OpResult

    /**
     * 写入后回读校验：null = 该后端不支持回读（由驻留观测兜底），
     * true = 读回集合与写入一致，false = 读回不一致。
     */
    fun verify(lte: Set<Int>, nr: Set<Int>): Boolean? = null

    /** 回读当前频段设置的可读描述（"" = 该通道不支持回读）。 */
    fun readCurrent(): String = ""

    /** 恢复自动选网后再回读一次：null / true / false 含义同 verify。 */
    fun verifyRestored(): Boolean? = null

    /**
     * 回读当前生效的频段限制（用于启动/刷新同步锁定 UI）：
     * 返回 (LTE 限制频段, NR 限制频段)，空集合表示该制式未限制，两个都空表示未锁定（全频段/探测基线）；
     * null = 不支持回读或读取失败。
     */
    fun readRestrictedBands(): Pair<Set<Int>, Set<Int>>? = null

    /** 通过该通道直读服务小区原始信息（如 Quectel QENG），供「下发基站信息」补充展示。 */
    fun servingRaw(): List<String> = emptyList()
}

/** AT 命令族：按串口回显自动识别，避免把 Quectel 命令发给华为/展锐模组。 */
enum class AtProfile(val label: String) {
    QUECTEL_NEW("Quectel QNWPREFCFG"),
    QUECTEL_OLD("Quectel QCFG 老式"),
    HUAWEI("Huawei AT^SYSCFGEX"),
    UNISOC("Unisoc AT+SPLBAND"),
    MTK("MediaTek AT+EPBSE/EPBSEH"),
}

/** 展锐 AT+SPLBAND 频段掩码换算（依据公开的 UNISOC AT Command 文档 / UDX710 实测记录）。 */
object UnisocMasks {
    private val nrFdd = mapOf(1 to 1, 2 to 2, 3 to 4, 5 to 16, 7 to 64, 8 to 128, 28 to 512)
    private val nrTdd = mapOf(34 to 1, 38 to 2, 39 to 4, 40 to 8, 41 to 16, 77 to 128, 78 to 256, 79 to 512)

    /** LTE: 返回 (TDD 掩码, FDD 1-32 掩码, FDD 65-80 掩码)；存在未收录频段返回 null。 */
    fun lte(bands: Set<Int>): Triple<Int, Int, Int>? {
        if (bands.isEmpty()) return Triple(0, 0, 0)
        var tdd = 0
        var fddLow = 0
        var fddHigh = 0
        for (b in bands) {
            when (b) {
                in 1..32 -> fddLow = fddLow or (1 shl (b - 1))
                in 33..64 -> tdd = tdd or (1 shl (b - 33))
                in 65..80 -> fddHigh = fddHigh or (1 shl (b - 65))
                else -> return null
            }
        }
        return Triple(tdd, fddLow, fddHigh)
    }

    /** NR: 返回 (FDD 掩码, TDD 掩码)；存在未收录频段返回 null。 */
    fun nr(bands: Set<Int>): Pair<Int, Int>? {
        if (bands.isEmpty()) return Pair(0, 0)
        var fdd = 0
        var tdd = 0
        for (b in bands) {
            val f = nrFdd[b]
            val t = nrTdd[b]
            when {
                f != null -> fdd = fdd or f
                t != null -> tdd = tdd or t
                else -> return null
            }
        }
        return Pair(fdd, tdd)
    }

    fun nrBandsFromMasks(fdd: Int, tdd: Int): Pair<Set<Int>, Set<Int>> {
        val f = nrFdd.filterValues { (it and fdd) != 0 }.keys
        val t = nrTdd.filterValues { (it and tdd) != 0 }.keys
        return f to t
    }
}

/**
 * MediaTek AT+EPBSE / AT+EPBSEH 频段掩码换算（依据 EngineerMode BandSelect 反编译逻辑与 MT6991 实测）。
 *
 *  - `AT+EPBSE?`  → `+EPBSE: gsm,umts,lte0,lte1[,lte2...lte7]`（十进制，最多 10 字段）
 *  - `AT+EPBSEH?` → `+EPBSEH: "gsm8hex","umts8hex","<lte区块hex>","<nr区块hex>",""`
 *  - 每个 LTE/NR 区块为 32 位，band = 区块序号*32 + bit + 1（区块 0 对应频段 1..32）
 *  - 写入：有 NR 能力时统一走 `AT+EPBSEH="gsm","umts","<3 个 LTE 区块>","<NR 区块>"`；
 *    仅 LTE 固件走 `AT+EPBSE=<gsm>,<umts>,<lte0>,<lte1>...`
 */
object MtkMasks {
    data class Epbseh(
        val gsm: Long,
        val umts: Long,
        val lteChunks: List<Long>,
        val nrChunks: List<Long>,
    )

    /** 解析 AT+EPBSE? 回读：返回 [gsm, umts, lte0, lte1, ...]，失败返回 null。 */
    fun parseEpbse(resp: String): List<Long>? {
        if (resp.isBlank()) return null
        for (raw in resp.lines()) {
            val line = raw.trim()
            val idx = line.indexOf("+EPBSE:")
            if (idx < 0) continue
            val parts = line.substring(idx + "+EPBSE:".length).split(',').map { it.trim() }
            if (parts.size < 4) return null
            return parts.map { it.toLongOrNull() ?: return null }
        }
        return null
    }

    /** 解析 AT+EPBSEH? 回读；字段 2 为 LTE 区块串，字段 3 为 NR 区块串（空串表示无 NR 掩码）。 */
    fun parseEpbseh(resp: String): Epbseh? {
        if (resp.isBlank()) return null
        for (raw in resp.lines()) {
            val line = raw.trim()
            val idx = line.indexOf("+EPBSEH:")
            if (idx < 0) continue
            val fields = line.substring(idx + "+EPBSEH:".length).split(',')
                .map { it.trim().trim('"').trim() }
            if (fields.size < 4) return null
            val gsm = fields[0].toLongOrNull(16) ?: return null
            val umts = fields[1].toLongOrNull(16) ?: return null
            val lte = parseHexChunks(fields[2]) ?: return null
            val nr = if (fields[3].isEmpty()) emptyList() else parseHexChunks(fields[3]) ?: return null
            return Epbseh(gsm, umts, lte, nr)
        }
        return null
    }

    /** 每 8 个十六进制字符为一个 32 位区块；不足 8 位时按 MTK 固件习惯在尾部补 0。 */
    private fun parseHexChunks(hex: String): List<Long>? {
        val s = hex.trim()
        if (s.isEmpty()) return emptyList()
        if (!s.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        val padded = if (s.length % 8 == 0) s else s + "0".repeat(8 - s.length % 8)
        val out = ArrayList<Long>(padded.length / 8)
        var i = 0
        while (i < padded.length) {
            out += padded.substring(i, i + 8).toLongOrNull(16) ?: return null
            i += 8
        }
        return out
    }

    /** 32 位区块掩码 → 频段集合。 */
    fun bandsFromChunks(chunks: List<Long>): Set<Int> {
        val out = sortedSetOf<Int>()
        chunks.forEachIndexed { idx, mask ->
            for (bit in 0 until 32) {
                if ((mask ushr bit) and 1L != 0L) out += idx * 32 + bit + 1
            }
        }
        return out
    }

    /** 频段集合 → 至少 chunkCount 个 32 位掩码；频段非法或超出 512 返回 null。 */
    fun chunksForBands(bands: Set<Int>, chunkCount: Int): List<Long>? {
        if (bands.isEmpty()) return List(chunkCount.coerceAtLeast(0)) { 0L }
        if (bands.any { it < 1 || it > 512 }) return null
        val needed = (bands.max() - 1) / 32 + 1
        val arr = LongArray(maxOf(chunkCount, needed))
        for (b in bands) {
            val idx = (b - 1) / 32
            val bit = (b - 1) % 32
            arr[idx] = arr[idx] or (1L shl bit)
        }
        return arr.toList()
    }

    /** AT+EPBSE=<gsm>,<umts>,<lte0>,<lte1>...（十进制，字段数与回读一致）。 */
    fun epbseCommand(gsm: Long, umts: Long, lteChunks: List<Long>): String = buildString {
        append("AT+EPBSE=").append(gsm).append(',').append(umts)
        for (c in lteChunks) append(',').append(c)
    }

    /** AT+EPBSEH="<gsm8hex>","<umts8hex>","<lte0..2>","<nr0..n>"（与 EngineerMode setBandModeNR 一致）。 */
    fun epbsehCommand(gsm: Long, umts: Long, lteChunks: List<Long>, nrChunks: List<Long>): String {
        val lte = lteChunks.take(3).let { list ->
            list + List((3 - list.size).coerceAtLeast(0)) { 0L }
        }
        val lteHex = lte.joinToString("") { hex8(it) }
        val nrHex = nrChunks.joinToString("") { hex8(it) }
        return "AT+EPBSEH=\"${hex8(gsm)}\",\"${hex8(umts)}\",\"$lteHex\",\"$nrHex\""
    }

    private fun hex8(v: Long): String = String.format(java.util.Locale.US, "%08x", v and 0xFFFFFFFFL)
}

/**
 * Qualcomm QMI（QRTR）频段控制辅助：解析 `qcom-nas-ctl` 的 key=value 输出与位图掩码（纯函数，便于单测）。
 *
 * 掩码规则（与 QMI NAS TLV 一致）：bit(band-1) 置 1 表示启用该频段；
 *  - LTE 低 8 字节：B1..B64
 *  - LTE 扩展 32 字节：B1..B256（同样按 band-1 置位）
 *  - NR 64 字节：n1..n512（SA / NSA 各自一份）
 */
object QcomMasks {

    data class State(
        val rat: Int,
        val legacy: ByteArray,
        val lte: Set<Int>,
        val extLte: Set<Int>,
        val nrSa: Set<Int>,
        val nrNsa: Set<Int>,
        val nrMode: Int,
    )

    data class Hardware(
        val legacy: ByteArray?,
        val lte: Set<Int>,
        val nr: Set<Int>,
    )

    /** 与 verifyRestored 同一未限制口径：LTE/NR 掩码等于硬件全集 = 未限制，否则返回被限制的集合。 */
    fun restrictedBands(st: State, hwLte: Set<Int>, hwNr: Set<Int>): Pair<Set<Int>, Set<Int>>? {
        if (hwLte.isEmpty()) return null
        val effLte = if (hwLte.any { it > 64 }) st.extLte else st.lte
        val lteOk = effLte == hwLte
        val nrOk = st.nrSa == hwNr && st.nrNsa == hwNr
        if (lteOk && nrOk) return emptySet<Int>() to emptySet()
        return (if (lteOk) emptySet() else effLte) to (if (nrOk) emptySet() else st.nrSa)
    }

    /** 解析辅助程序输出的 `KEY=VALUE` 行与无值标志行（如 `OK`），同名取最后一行。 */
    fun parseCtlOutput(out: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (raw in out.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val idx = line.indexOf('=')
            if (idx > 0) {
                map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            } else if (line.all { it.isLetterOrDigit() || it == '_' }) {
                map[line] = ""
            }
        }
        return map
    }

    fun decodeHex(hex: String?, expectedBytes: Int): ByteArray? {
        val s = hex?.trim() ?: return null
        if (s.length != expectedBytes * 2) return null
        val out = ByteArray(expectedBytes)
        for (i in 0 until expectedBytes) {
            val hi = Character.digit(s[i * 2], 16)
            val lo = Character.digit(s[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    /** 按 bit(band-1) 解析位图掩码为频段集合（band 从 1 开始，最多 maxBand）。 */
    fun bandsFromMask(bytes: ByteArray, maxBand: Int = bytes.size * 8): Set<Int> {
        val out = sortedSetOf<Int>()
        val limit = minOf(maxBand, bytes.size * 8)
        for (band in 1..limit) {
            val idx = (band - 1) / 8
            val bit = (band - 1) % 8
            if (((bytes[idx].toInt() ushr bit) and 1) == 1) out += band
        }
        return out
    }

    /** 解析 `qcom-nas-ctl get` 输出；缺少 OK 或字段不合法返回 null。 */
    fun parseState(out: String): State? {
        val m = parseCtlOutput(out)
        if (!m.containsKey("OK")) return null
        val lte = decodeHex(m["LTE"], 8) ?: return null
        val ext = decodeHex(m["EXTLTE"], 32) ?: return null
        val sa = decodeHex(m["NRSA"], 64) ?: return null
        val nsa = decodeHex(m["NRNSA"], 64) ?: return null
        val legacy = decodeHex(m["LEGACY"], 8) ?: ByteArray(8)
        val ratBytes = decodeHex(m["RAT"], 2)
        val rat = if (ratBytes != null) {
            (ratBytes[0].toInt() and 0xFF) or ((ratBytes[1].toInt() and 0xFF) shl 8)
        } else 0
        val nrMode = m["NRMODE"]?.toIntOrNull() ?: -1
        return State(
            rat = rat,
            legacy = legacy,
            lte = bandsFromMask(lte, 64),
            extLte = bandsFromMask(ext, 256),
            nrSa = bandsFromMask(sa, 512),
            nrNsa = bandsFromMask(nsa, 512),
            nrMode = nrMode,
        )
    }

    /** 解析 `qcom-nas-ctl hardware` 输出；缺少 OK 或字段不合法返回 null。 */
    fun parseHardware(out: String): Hardware? {
        val m = parseCtlOutput(out)
        if (!m.containsKey("OK")) return null
        val lte = decodeHex(m["HWLTE"], 32) ?: return null
        val nr = decodeHex(m["HWNR"], 64) ?: return null
        val legacy = decodeHex(m["HWLEGACY"], 8)
        return Hardware(
            legacy = legacy,
            lte = bandsFromMask(lte, 256),
            nr = bandsFromMask(nr, 512),
        )
    }
}

/** AT 回显解析（纯函数，方便单元测试）。 */
object AtProtocol {
    /**
     * 解析 Quectel 回读行，例如：
     *   +QNWPREFCFG: "lte_band",3:41
     *   +QNWPREFCFG: "nr5g_band",0
     */
    fun parseBandSet(resp: String, key: String): Set<Int>? {
        if (resp.isBlank()) return null
        for (raw in resp.lines()) {
            val line = raw.trim()
            val k = line.indexOf("\"$key\"")
            if (k < 0) continue
            val rest = line.substring(k + key.length + 2).trimStart(',', ' ', ':', '"')
            val token = rest.takeWhile { it.isDigit() || it == ':' }
            if (token.isEmpty()) return null
            return token.split(':').mapNotNull { it.toIntOrNull() }.filter { it > 0 }.toSet()
        }
        return null
    }

    /** 解析华为 AT^SYSCFGEX? 回读的 LTE 频段掩码（第 5 个字段，十六进制位图）。 */
    fun parseSyscfgexLteMask(resp: String): Set<Int>? {
        if (resp.isBlank()) return null
        for (raw in resp.lines()) {
            val line = raw.trim()
            if (!line.contains("SYSCFGEX", true)) continue
            val afterColon = line.substringAfter(':', "").ifBlank { return null }
            val parts = afterColon.split(',').map { it.trim().trim('"') }
            if (parts.size < 5) return null
            val mask = parts[4].removePrefix("0x").removePrefix("0X").takeWhile { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
            if (mask.isEmpty()) return null
            return runCatching { Arfcn.decodeMask(mask).toSet() }.getOrNull()
        }
        return null
    }

    /** 解析展锐 +SPLBAND: <nrFdd>,0,<nrTdd>,0 → (fddMask, tddMask)。 */
    fun parseSplband(resp: String): Pair<Int, Int>? {
        if (resp.isBlank()) return null
        for (raw in resp.lines()) {
            val line = raw.trim()
            if (!line.contains("SPLBAND", true)) continue
            val after = line.substringAfter(':', "").ifBlank { return null }
            val parts = after.split(',').map { it.trim().trim('"') }
            if (parts.size < 3) return null
            val fdd = parts[0].toIntOrNull() ?: return null
            val tdd = parts[2].toIntOrNull() ?: return null
            return fdd to tdd
        }
        return null
    }

    /** 把回读到的频段集合描述成可读状态：null = 未读到（未知），空集 = 自动（全频段）。 */
    fun describeState(lte: Set<Int>?, nr: Set<Int>?): String {
        if (lte == null && nr == null) return ""
        fun fmt(s: Set<Int>?, prefix: String): String = when {
            s == null -> "未知"
            s.isEmpty() -> "自动(全频段)"
            else -> s.sorted().joinToString("/") { "$prefix$it" }
        }
        return "LTE ${fmt(lte, "B")} · NR ${fmt(nr, "n")}"
    }

    /** 解析华为 AT^SYSCFGEX? 第一字段：是否为自动模式（"00"）。 */
    fun isSyscfgexAuto(resp: String): Boolean? {
        if (resp.isBlank()) return null
        for (raw in resp.lines()) {
            val line = raw.trim()
            if (!line.contains("SYSCFGEX", true)) continue
            val after = line.substringAfter(':', "").ifBlank { return null }
            val first = after.split(',').firstOrNull()?.trim()?.trim('"') ?: return null
            if (first.isEmpty()) return null
            return first.equals("00", true)
        }
        return null
    }

    fun cleanAtLines(raw: String): List<String> = raw.lines()
        .map { it.trim().trim('\r') }
        .filter { it.isNotEmpty() && it != "OK" && it != "ERROR" && !it.startsWith("AT+") && !it.startsWith("AT^") && !it.startsWith("AT&") }
}

/**
 * 动态 AT 串口发现（只读）：
 *  - 固定候选表覆盖主流机型；本对象再从 /dev、/dev/serial 枚举自定义命名串口，补上固定表漏掉的节点；
 *  - 按「名字像 AT/串口」过滤，避免把无关设备送去探测；
 *  - 解析逻辑单独抽出，便于纯 JVM 单元测试。
 */
object AtPortDiscovery {
    private const val LS_CMD =
        "ls -1d /dev/at* /dev/smd* /dev/ttyHS* /dev/ttyGS* /dev/ttyC* /dev/ttyMT* /dev/ccci_uart* " +
            "/dev/umts_at* /dev/radio_at* /dev/radio/ptty* /dev/radio/atci* /dev/radio/at* /dev/ttyS* " +
            "/dev/ttyACM* /dev/ttyUSB* /dev/hsu* /dev/ttyWWAN* /dev/serial/by-path/* /dev/serial/by-id/* 2>/dev/null"

    fun parse(output: String): List<String> = output.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("/dev/") && it.length in 5..160 && !it.contains("..") }
        .distinct()
        .toList()

    /** 特权 shell 下枚举动态节点；无特权时返回空表（固定候选表仍会被探测）。 */
    fun discover(): List<String> {
        if (!RootShell.canElevated()) return emptyList()
        val r = runCatching { RootShell.run(LS_CMD, 5_000) }.getOrNull() ?: return emptyList()
        return parse(r.out)
    }

    /** 这些节点更可能不是 115200；波特率兜底只扫它们，控制探测耗时。 */
    fun isLikelyAtNode(path: String): Boolean = listOf(
        "/dev/at", "/dev/smd", "/dev/ttyHS", "/dev/ttyGS", "/dev/ttyC", "/dev/ttyMT", "/dev/ccci",
        "/dev/umts_at", "/dev/radio_at", "/dev/radio/", "/dev/ttyACM", "/dev/ttyUSB", "/dev/ttyWWAN", "/dev/serial/",
    ).any { path.startsWith(it) } || path.contains("uart", true) || path.contains("hsu", true)
}

/** AT 探针的波特率顺序：首项 115200 为默认；其余仅在首轮无结果时用于高概率串口。 */
private val BAUD_CANDIDATES = intArrayOf(115200, 921600, 460800, 230400, 57600, 9600)

/** root 专用的 MediaTek ATCI 套接字：由 AtciBridge 通过 app_process 在 root 进程里连接。 */
private const val RILD_ATCI = "@rild-atci"

/**
 * AT 通道后端 —— 最通用的跨厂商频段锁定入口。
 *
 * 走的是"从特权 shell（root 或 Shizuku ADB）打开串口 -> 配置 raw/波特率 -> 发 AT -> 读回显"这条链路，
 * 自动探测并识别五种命令族：
 *  - Quectel 新式  AT+QNWPREFCFG="lte_band"/"nr5g_band"/"nsa_nr5g_band"（按固件实际支持的子命令读写，支持回读校验）
 *  - Quectel 老式  AT+QCFG="band",0,<lte hex>,<lte hex>
 *  - 华为 Balong    AT^SYSCFGEX="03",3FFFFFFF,1,2,<lte mask>,,（仅 LTE 频段掩码）
 *  - 展锐 Unisoc    AT+SPLBAND=1,…（LTE）/ AT+SPLBAND=2,…（NR）（支持 NR 回读校验）
 *  - 联发科 MTK     AT+EPBSE=<gsm>,<umts>,<lte 区块…> / AT+EPBSEH="<gsm>","<umts>","<lte 区块>","<NR 区块>"
 *                   （EM BandSelect 同款：32 位区块位图，支持 LTE/NR 回读校验，恢复时回写探测基线）
 *
 * 识别增强：除固定候选外动态枚举 /dev 串口（含 /dev/radio/ptty*、/dev/radio/atci* 与 MTK ttyMT*）；
 * 115200 无回显时对高概率串口尝试常用波特率；root 下额外尝试 MediaTek 的 rild-atci 套接字（经 root 桥）。
 * 每次 probe 都会清空旧状态，避免以过期的串口/命令族缓存去写当前设备。
 */
class AtBackend(private val dev: DeviceProfile) : BandBackend {

    override val id = "at"
    override val title = "AT 命令通道（串口）"

    private var node: String? = null
    private var profile: AtProfile? = null
    private var lastProbe = "未探测"
    private var baud = 115200
    private var qLte = false
    private var qNr = false
    private var qNsa = false

    /** MTK EPBSEH 是否可用（决定能否锁 NR，以及写频走 EPBSEH 还是 EPBSE）。 */
    private var mtkHasNr = false
    /** 探测时读到的原始频段配置，作为「恢复运营商默认」的回写目标。 */
    private var mtkBaseline: MtkMasks.Epbseh? = null

    val nodePath: String? get() = node
    val profileLabel: String get() = profile?.label ?: "未识别命令族"
    val supportsNrLock: Boolean get() =
        (profile == AtProfile.QUECTEL_NEW && (qNr || qNsa)) ||
            profile == AtProfile.UNISOC ||
            (profile == AtProfile.MTK && mtkHasNr)

    /** 清空探测状态；特权变化 / 手动刷新诊断时调用，强制重新识别串口与命令族。 */
    fun reset() {
        node = null
        profile = null
        baud = 115200
        qLte = false
        qNr = false
        qNsa = false
        mtkHasNr = false
        mtkBaseline = null
    }

    private fun successText(cand: String, detected: AtProfile): String {
        val caps = when (detected) {
            AtProfile.QUECTEL_NEW -> when {
                qLte && (qNr || qNsa) -> "（LTE+NR，支持回读校验）"
                qLte -> "（仅 LTE，支持回读校验）"
                else -> "（仅 NR，支持回读校验）"
            }
            AtProfile.QUECTEL_OLD -> "（仅 LTE 位图，不支持回读校验）"
            AtProfile.HUAWEI -> "（仅 LTE 频段掩码，不支持 NR 锁频）"
            AtProfile.UNISOC -> "（LTE/NR 掩码，NR 支持回读校验）"
            AtProfile.MTK -> if (mtkHasNr) {
                "（AT+EPBSE/EPBSEH，LTE+NR 掩码，支持回读校验）"
            } else {
                "（AT+EPBSE，仅 GSM/UMTS/LTE 掩码，支持回读校验）"
            }
        }
        val route = if (cand == RILD_ATCI) "rild-atci 套接字（root 桥）" else "$cand · ${baud} baud"
        return "$route · AT 回显正常 · ${detected.label}$caps"
    }

    override fun probe(): ProbeResult {
        reset()
        if (!RootShell.canElevated()) {
            lastProbe = "未获得 root 或 Shizuku 授权，无法打开串口设备（授权后点「刷新诊断」会自动重试）"
            return ProbeResult(false, lastProbe)
        }
        if (dev.vendor == "apple") {
            lastProbe = "Apple A 系列（iOS）无 Android AT 通道"
            return ProbeResult(false, lastProbe)
        }
        val fixed = dev.atCandidates()
        val dynamic = AtPortDiscovery.discover().filterNot { it in fixed }
        val atci = if (canUseAtci()) listOf(RILD_ATCI) else emptyList()
        val all = (fixed + dynamic + atci).take(49)
        val existing = all.filter { it == RILD_ATCI || RootShell.exists(it) }
        if (existing.isEmpty()) {
            lastProbe = "未找到可用 AT 串口节点（按 ${dev.vendorLabel()} 排序 + 动态枚举共 ${all.size} 个路径，均不存在）"
            return ProbeResult(false, lastProbe)
        }
        val notes = ArrayList<String>()
        var sawEcho = false

        // 第一轮：115200 是绝大多数蜂窝模组 AT 口的默认波特率，先快速扫一遍。
        for (cand in existing) {
            baud = 115200
            if (cand == RILD_ATCI) {
                // MediaTek rild-atci 套接字：通过 root 进程内的 app_process 桥接，不走 tty。
                node = cand
                val echo = send("AT", 1200)
                if (!echo.contains("OK")) {
                    notes += "rild-atci：root 桥无 AT 回显（套接字权限、槽位属性或 root 桥启动失败）"
                    continue
                }
                sawEcho = true
                val detected = detectProfile()
                if (detected != null) {
                    profile = detected
                    lastProbe = successText(cand, detected)
                    return ProbeResult(true, lastProbe)
                }
                notes += "rild-atci：AT 有回显，但未识别到已知锁频命令族"
                continue
            }
            // 先确认节点可被特权 shell 打开；打不开单独归因，不与“有回显但无命令族”混淆
            val open = RootShell.run("sh -c 'exec 3<>$cand 2>/dev/null && echo NODE_OPEN'", 3_000)
            if (!(open.out + open.err).contains("NODE_OPEN")) {
                notes += "$cand：存在但打不开（权限不足或被基带/其他进程独占）"
                continue
            }
            node = cand
            val echo = send("AT", 900)
            if (!echo.contains("OK")) {
                notes += "$cand：节点可打开但 115200 无 AT 回显"
                continue
            }
            sawEcho = true
            val detected = detectProfile()
            if (detected != null) {
                profile = detected
                lastProbe = successText(cand, detected)
                return ProbeResult(true, lastProbe)
            }
            notes += "$cand：AT 有回显，但未识别到已知锁频命令族（Quectel / 华为 / 展锐 / MTK）"
        }

        // 第二轮：对高概率串口尝试其它常用波特率；只在首轮没有找到任何已知命令族时执行。
        val retryNodes = existing.filter { it != RILD_ATCI && AtPortDiscovery.isLikelyAtNode(it) }.take(10)
        for (cand in retryNodes) {
            for (rate in BAUD_CANDIDATES.drop(1)) {
                baud = rate
                node = cand
                val echo = send("AT", 450)
                if (!echo.contains("OK")) continue
                sawEcho = true
                val detected = detectProfile()
                if (detected != null) {
                    profile = detected
                    lastProbe = successText(cand, detected)
                    return ProbeResult(true, lastProbe)
                }
                notes += "$cand@${rate}：AT 有回显，但未识别到已知锁频命令族"
                break
            }
        }

        reset()
        val dynamicNote = if (dynamic.isNotEmpty()) "，其中动态发现 ${dynamic.size} 个" else ""
        val head = if (sawEcho) {
            "检测到 AT 回显，但未识别到已知锁频命令族（Quectel / 华为 / 展锐 / MTK）；已拒绝盲写"

        } else {
            "找到 ${existing.size} 个候选串口节点$dynamicNote，但 115200 与备用波特率均无法完成 AT 通信"
        }
        val hint = if (sawEcho) {
            "原因：可能为未知模组命令族，或该串口不是锁频通道"
        } else {
            "原因：节点被基带/其他进程独占、SELinux 拒绝，或该模组不使用 115200/921600/460800/230400/57600/9600"
        }
        lastProbe = buildString {
            append(head).append('\n').append(hint)
            for (n in notes.take(4)) append('\n').append("· ").append(n)
            if (notes.size > 4) append("\n· … 另有 ${notes.size - 4} 个节点")
        }
        return ProbeResult(false, lastProbe)
    }

    private fun detectProfile(): AtProfile? {
        qLte = false
        qNr = false
        qNsa = false
        mtkHasNr = false
        mtkBaseline = null
        // MediaTek 设备优先查 EPBSE/EPBSEH；rild-atci 套接字只可能是 MTK，直接尝试它。
        if (node == RILD_ATCI) return if (detectMtk() != null) AtProfile.MTK else null
        val mediatek = dev.vendor == "mediatek"
        if (mediatek && detectMtk() != null) return AtProfile.MTK
        val qLteResp = send("AT+QNWPREFCFG=\"lte_band\"?", 900)
        qLte = qLteResp.contains("QNWPREFCFG") && qLteResp.contains("lte_band")
        val qNrResp = send("AT+QNWPREFCFG=\"nr5g_band\"?", 900)
        qNr = qNrResp.contains("QNWPREFCFG") && qNrResp.contains("nr5g_band") &&
            !qNrResp.contains("nsa_nr5g_band")
        val qNsaResp = send("AT+QNWPREFCFG=\"nsa_nr5g_band\"?", 900)
        qNsa = qNsaResp.contains("QNWPREFCFG") && qNsaResp.contains("nsa_nr5g_band")
        if (qLte || qNr || qNsa) return AtProfile.QUECTEL_NEW
        val o = send("AT+QCFG=\"band\"", 900)
        if (o.contains("+QCFG") || o.contains("\"band\"")) return AtProfile.QUECTEL_OLD
        val sys = send("AT^SYSCFGEX?", 900)
        if (sys.contains("SYSCFGEX", true) && !sys.contains("ERROR")) return AtProfile.HUAWEI
        val spl = send("AT+SPLBAND=3", 900)
        val spl2 = if (spl.contains("SPLBAND", true)) spl else send("AT+SPLBAND=0", 900)
        if (spl2.contains("SPLBAND", true) && !spl2.contains("ERROR")) return AtProfile.UNISOC
        if (!mediatek && detectMtk() != null) return AtProfile.MTK
        return null
    }

    /**
     * MTK 命令族识别（只读）：`AT+EPBSE?` 能解析出 GSM/UMTS/LTE 掩码即判定可用；
     * 再查 `AT+EPBSEH?` 确认 NR 能力，并把当前配置记为恢复基线。
     */
    private fun detectMtk(): AtProfile? {
        val bseResp = send("AT+EPBSE?", 900)
        if (!bseResp.contains("+EPBSE:")) return null
        val epbse = MtkMasks.parseEpbse(bseResp) ?: return null
        val lte = epbse.drop(2)
        if (lte.isEmpty()) return null
        val hResp = send("AT+EPBSEH?", 900)
        val h = if (hResp.contains("+EPBSEH:")) MtkMasks.parseEpbseh(hResp) else null
        mtkHasNr = h != null
        mtkBaseline = MtkMasks.Epbseh(
            gsm = epbse[0],
            umts = epbse[1],
            lteChunks = lte,
            nrChunks = h?.nrChunks ?: emptyList(),
        )
        return AtProfile.MTK
    }

    /** 读当前 MTK 频段配置（EPBSE 取完整 LTE 区块，EPBSEH 取 NR 区块）；失败返回 null。 */
    private fun readMtkSnapshot(): MtkMasks.Epbseh? {
        val epbse = MtkMasks.parseEpbse(send("AT+EPBSE?", 1200)) ?: return null
        val lte = epbse.drop(2).takeIf { it.isNotEmpty() } ?: return null
        var gsm = epbse[0]
        var umts = epbse[1]
        var nr = emptyList<Long>()
        if (mtkHasNr) {
            val h = MtkMasks.parseEpbseh(send("AT+EPBSEH?", 1200)) ?: return null
            gsm = h.gsm
            umts = h.umts
            nr = h.nrChunks
        }
        return MtkMasks.Epbseh(gsm, umts, lte, nr)
    }

    /** 仅 root 且检测到 MediaTek rild-atci 套接字时启用（套接字由 ATCI 守护进程按 1 号卡槽提供）。 */
    private fun canUseAtci(): Boolean {
        if (!RootShell.isRoot()) return false
        if (dev.vendor != "mediatek" && dev.vendor != "unknown") return false
        if (!RootShell.exists("/dev/socket/rild-atci")) return false
        val sim = dev.prop("persist.vendor.service.atci.sim")
        return sim.isEmpty() || sim == "0"
    }

    /** 通过 app_process 在 root 进程里运行 AtciBridge，连接 /dev/socket/rild-atci。 */
    private fun sendAtci(cmd: String, waitMs: Int): String {
        val apk = dev.apkPath
        if (apk.isBlank()) return ""
        val encoded = android.util.Base64.encodeToString(cmd.toByteArray(Charsets.ISO_8859_1), android.util.Base64.NO_WRAP)
        val quoted = apk.replace("'", "'\\''")
        val r = RootShell.run(
            "CLASSPATH='$quoted' app_process /system/bin io.bandpilot.app.core.AtciBridge $encoded",
            waitMs + 7_000L,
        )
        return r.out
    }

    private fun send(cmd: String, waitMs: Int): String {
        val n = node ?: return ""
        if (n == RILD_ATCI) return sendAtci(cmd, waitMs)
        // 只使用双引号，避免与外层单引号冲突
        val script = buildString {
            append("exec 3<>").append(n).append("; ")
            append("stty -F ").append(n).append(" ").append(baud).append(" raw -echo 2>/dev/null; ")
            append("printf \"").append(cmd.replace("\"", "\\\"")).append("\\r\" >&3; ")
            append("timeout ").append(String.format("%.1f", waitMs / 1000.0)).append(" ")
            append("dd bs=1 count=1024 <&3 2>/dev/null | tr -d \"\\r\"")
        }
        val r = RootShell.run("sh -c '$script'", waitMs + 4_000L)
        return r.out
    }

    /** 发一条设置命令，失败自动重试一次，日志带结果。 */
    private fun setCmd(cmd: String, waitMs: Int, log: StringBuilder): Boolean {
        var first = true
        repeat(2) {
            val r = send(cmd, waitMs)
            if (r.contains("OK")) {
                if (first) log.append(cmd).append(" -> OK\n") else log.append("  （重试）").append(cmd).append(" -> OK\n")
                return true
            }
            if (first) log.append(cmd).append(" -> ").append(r.trim().lineSequence().lastOrNull { it.isNotBlank() } ?: "无响应").append('\n')
            first = false
        }
        log.append("  × 重试后仍未返回 OK\n")
        return false
    }

    override fun apply(lte: Set<Int>, nr: Set<Int>): OpResult {
        if (node == null || profile == null) return OpResult(false, "AT 通道未初始化，请先 probe")
        if (lte.isEmpty() && nr.isEmpty()) return OpResult(false, "未指定任何频段")
        val log = StringBuilder()
        val ok = when (profile) {
            AtProfile.QUECTEL_NEW -> applyQuectelNew(lte, nr, log)
            AtProfile.QUECTEL_OLD -> {
                if (nr.isNotEmpty() && lte.isEmpty()) {
                    return OpResult(false, "Quectel 老式 QCFG 仅支持 LTE 频段，不能单独锁 NR")
                }
                if (lte.isEmpty()) false
                else setCmd("AT+QCFG=\"band\",0,0x${Arfcn.maskHex(lte)},0x${Arfcn.maskHex(lte)}", 1500, log)
            }
            AtProfile.HUAWEI -> {
                if (nr.isNotEmpty()) {
                    return OpResult(false, "华为 AT 通道（AT^SYSCFGEX）仅支持 4G LTE 频段掩码，不支持 5G NR 频段锁定；请改用制式控制或工程模式")
                }
                setCmd("AT^SYSCFGEX=\"03\",3FFFFFFF,1,2,${Arfcn.maskHex(lte)},,", 1500, log)
            }
            AtProfile.UNISOC -> applyUnisoc(lte, nr, log)
            AtProfile.MTK -> applyMtk(lte, nr, log)
            null -> false
        }
        return if (ok) OpResult(true, log.toString().trim())
        else OpResult(false, "AT 命令未成功：\n${log.toString().trim().ifBlank { "无响应" }}")
    }

    private fun quectelNrKey(): String? = when {
        qNr -> "nr5g_band"
        qNsa -> "nsa_nr5g_band"
        else -> null
    }

    private fun applyQuectelNew(lte: Set<Int>, nr: Set<Int>, log: StringBuilder): Boolean {
        var allOk = true
        if (lte.isNotEmpty()) {
            if (!qLte) {
                log.append("× 该固件未识别 lte_band 命令，无法写入 LTE 频段\n")
                allOk = false
            } else if (!setCmd("AT+QNWPREFCFG=\"lte_band\",${Arfcn.colonList(lte)}", 1500, log)) {
                allOk = false
            }
        }
        if (nr.isNotEmpty()) {
            var anyNrOk = false
            if (qNr) {
                if (setCmd("AT+QNWPREFCFG=\"nr5g_band\",${Arfcn.colonList(nr)}", 1500, log)) anyNrOk = true
            }
            if (qNsa) {
                // NSA 的 NR 允许频段：与 SA 同步写入；失败不判死整体（只要另一条 NR 命令成功），但如实记日志
                if (setCmd("AT+QNWPREFCFG=\"nsa_nr5g_band\",${Arfcn.colonList(nr)}", 1200, log)) anyNrOk = true
            }
            if (!qNr && !qNsa) {
                log.append("× 该固件未识别 nr5g_band / nsa_nr5g_band 命令，无法写入 NR 频段\n")
                allOk = false
            } else if (!anyNrOk) {
                allOk = false
            }
        }
        return allOk
    }

    private fun applyUnisoc(lte: Set<Int>, nr: Set<Int>, log: StringBuilder): Boolean {
        var allOk = true
        if (lte.isNotEmpty()) {
            val m = UnisocMasks.lte(lte)
            if (m == null) {
                log.append("× LTE 频段集合 ${lte.sorted()} 含展锐掩码未收录的频段，已拒绝写入\n")
                allOk = false
            } else {
                val ok = setCmd("AT+SPLBAND=1,0,${m.first},0,0,${m.second},${m.third}", 1500, log)
                if (!ok) allOk = false
            }
        }
        if (nr.isNotEmpty()) {
            val m = UnisocMasks.nr(nr)
            if (m == null) {
                log.append("× NR 频段集合 ${nr.sorted()} 含展锐掩码未收录的频段，已拒绝写入\n")
                allOk = false
            } else {
                val ok = setCmd("AT+SPLBAND=2,${m.first},0,${m.second},0", 1500, log)
                if (!ok) allOk = false
            }
        }
        return allOk
    }

    /**
     * MTK 写入：有 NR 能力时按 EngineerMode 的做法统一走 AT+EPBSEH（同时带 GSM/UMTS/LTE/NR 四组掩码，
     * 未指定的制式沿用探测时读到的原值，不额外收窄）；仅 LTE 固件走 AT+EPBSE 多字段十进制格式。
     */
    private fun applyMtk(lte: Set<Int>, nr: Set<Int>, log: StringBuilder): Boolean {
        val base = mtkBaseline
        if (base == null) {
            log.append("× 未保留 MTK 原始配置基线，已拒绝写入（请重新探测）\n")
            return false
        }
        if (nr.isNotEmpty() && !mtkHasNr) {
            log.append("× 该 MTK 固件不支持 AT+EPBSEH，无法锁定 NR 频段\n")
            return false
        }
        val targetLte = if (lte.isNotEmpty()) {
            MtkMasks.chunksForBands(lte, base.lteChunks.size) ?: run {
                log.append("× LTE 频段集合 ${lte.sorted()} 含非法或超范围频段，已拒绝写入\n")
                return false
            }
        } else base.lteChunks
        val targetNr = if (nr.isNotEmpty()) {
            MtkMasks.chunksForBands(nr, base.nrChunks.size) ?: run {
                log.append("× NR 频段集合 ${nr.sorted()} 含非法或超范围频段，已拒绝写入\n")
                return false
            }
        } else base.nrChunks
        val cmd = if (mtkHasNr) {
            MtkMasks.epbsehCommand(base.gsm, base.umts, targetLte, targetNr)
        } else {
            MtkMasks.epbseCommand(base.gsm, base.umts, targetLte)
        }
        return setCmd(cmd, 1500, log)
    }

    override fun clear(): OpResult {
        if (node == null || profile == null) return OpResult(false, "AT 通道未初始化")
        val log = StringBuilder()
        var ok = false
        when (profile) {
            AtProfile.QUECTEL_NEW -> {
                val cmds = ArrayList<String>()
                if (qLte) cmds += "AT+QNWPREFCFG=\"lte_band\",0"
                if (qNr) cmds += "AT+QNWPREFCFG=\"nr5g_band\",0"
                if (qNsa) cmds += "AT+QNWPREFCFG=\"nsa_nr5g_band\",0"
                for (c in cmds) {
                    if (setCmd(c, 1200, log)) ok = true
                }
                if (cmds.isEmpty()) log.append("× 未识别可清除的 Quectel 频段命令\n")
            }
            AtProfile.QUECTEL_OLD -> if (setCmd("AT+QCFG=\"band\",0,0,0", 1500, log)) ok = true
            AtProfile.HUAWEI -> if (setCmd("AT^SYSCFGEX=\"00\",3FFFFFFF,1,2,7FFFFFFFFFFFFFFF,,", 1500, log)) ok = true
            AtProfile.UNISOC -> {
                val lte = setCmd("AT+SPLBAND=1,0,0,0,0,0,0", 1500, log)
                val nr = setCmd("AT+SPLBAND=2,0,0,0,0", 1500, log)
                ok = lte || nr
            }
            AtProfile.MTK -> {
                val base = mtkBaseline
                if (base == null) {
                    log.append("× 未保留 MTK 原始配置基线，无法恢复（请重新探测）\n")
                } else {
                    val cmd = if (mtkHasNr) {
                        MtkMasks.epbsehCommand(base.gsm, base.umts, base.lteChunks, base.nrChunks)
                    } else {
                        MtkMasks.epbseCommand(base.gsm, base.umts, base.lteChunks)
                    }
                    ok = setCmd(cmd, 1500, log)
                }
            }
            null -> {}
        }
        return OpResult(ok, log.toString().trim())
    }

    override fun verify(lte: Set<Int>, nr: Set<Int>): Boolean? {
        if (node == null || profile == null) return null
        var checked = 0
        var all = true
        when (profile) {
            AtProfile.QUECTEL_NEW -> {
                if (lte.isNotEmpty() && qLte) {
                    val got = AtProtocol.parseBandSet(send("AT+QNWPREFCFG=\"lte_band\"?", 1200), "lte_band")
                    if (got != null) {
                        checked++
                        if (got != lte) all = false
                    }
                }
                if (nr.isNotEmpty()) {
                    val key = quectelNrKey()
                    val got = if (key != null) {
                        AtProtocol.parseBandSet(send("AT+QNWPREFCFG=\"$key\"?", 1200), key)
                    } else null
                    if (got != null) {
                        checked++
                        if (got != nr) all = false
                    }
                }
            }
            AtProfile.HUAWEI -> {
                if (lte.isNotEmpty()) {
                    val got = AtProtocol.parseSyscfgexLteMask(send("AT^SYSCFGEX?", 1200))
                    if (got != null) {
                        checked++
                        if (got != lte) all = false
                    }
                }
            }
            AtProfile.UNISOC -> {
                if (nr.isNotEmpty()) {
                    val masks = UnisocMasks.nr(nr)
                    val got = AtProtocol.parseSplband(send("AT+SPLBAND=3", 1200))
                    if (masks != null && got != null) {
                        checked++
                        if (got.first != masks.first || got.second != masks.second) all = false
                    }
                }
            }
            AtProfile.MTK -> {
                val snap = readMtkSnapshot()
                if (snap != null) {
                    if (lte.isNotEmpty()) {
                        checked++
                        if (MtkMasks.bandsFromChunks(snap.lteChunks) != lte) all = false
                    }
                    if (nr.isNotEmpty() && mtkHasNr) {
                        checked++
                        if (MtkMasks.bandsFromChunks(snap.nrChunks) != nr) all = false
                    }
                }
            }
            AtProfile.QUECTEL_OLD -> return null
            null -> return null
        }
        return if (checked == 0) null else all
    }

    override fun readCurrent(): String {
        if (node == null || profile == null) return ""
        return when (profile) {
            AtProfile.QUECTEL_NEW -> {
                val l = if (qLte) {
                    AtProtocol.parseBandSet(send("AT+QNWPREFCFG=\"lte_band\"?", 1200), "lte_band")
                } else null
                val key = quectelNrKey()
                val n = if (key != null) {
                    AtProtocol.parseBandSet(send("AT+QNWPREFCFG=\"$key\"?", 1200), key)
                } else null
                AtProtocol.describeState(l, n)
            }
            AtProfile.QUECTEL_OLD ->
                AtProtocol.cleanAtLines(send("AT+QCFG=\"band\"", 1000))
                    .firstOrNull { it.contains("QCFG", true) }?.take(120).orEmpty()
            AtProfile.HUAWEI -> {
                val l = AtProtocol.parseSyscfgexLteMask(send("AT^SYSCFGEX?", 1200))
                AtProtocol.describeState(l, null)
            }
            AtProfile.UNISOC -> {
                val g = AtProtocol.parseSplband(send("AT+SPLBAND=3", 1200)) ?: return ""
                val (fdd, tdd) = UnisocMasks.nrBandsFromMasks(g.first, g.second)
                val all = fdd + tdd
                if (all.isEmpty()) "NR 自动(全频段)" else "NR " + all.sorted().joinToString("/") { "n$it" }
            }
            AtProfile.MTK -> {
                val snap = readMtkSnapshot() ?: return ""
                val l = MtkMasks.bandsFromChunks(snap.lteChunks)
                if (!mtkHasNr) {
                    "LTE " + if (l.isEmpty()) "自动(全频段)" else l.sorted().joinToString("/") { "B$it" }
                } else {
                    AtProtocol.describeState(l, MtkMasks.bandsFromChunks(snap.nrChunks))
                }
            }
            null -> ""
        }
    }

    override fun verifyRestored(): Boolean? {
        if (node == null || profile == null) return null
        return when (profile) {
            AtProfile.QUECTEL_NEW -> {
                val l = if (qLte) {
                    AtProtocol.parseBandSet(send("AT+QNWPREFCFG=\"lte_band\"?", 1200), "lte_band")
                } else null
                val key = quectelNrKey()
                val n = if (key != null) {
                    AtProtocol.parseBandSet(send("AT+QNWPREFCFG=\"$key\"?", 1200), key)
                } else null
                if (l == null && n == null) null
                else (l ?: emptySet()).isEmpty() && (n ?: emptySet()).isEmpty()
            }
            AtProfile.HUAWEI -> AtProtocol.isSyscfgexAuto(send("AT^SYSCFGEX?", 1200))
            AtProfile.UNISOC -> {
                val g = AtProtocol.parseSplband(send("AT+SPLBAND=3", 1200)) ?: return null
                g.first == 0 && g.second == 0
            }
            AtProfile.MTK -> {
                val base = mtkBaseline ?: return null
                val snap = readMtkSnapshot() ?: return null
                var same = MtkMasks.bandsFromChunks(snap.lteChunks) == MtkMasks.bandsFromChunks(base.lteChunks)
                if (mtkHasNr) {
                    same = same && MtkMasks.bandsFromChunks(snap.nrChunks) == MtkMasks.bandsFromChunks(base.nrChunks)
                }
                same
            }
            AtProfile.QUECTEL_OLD -> null
            null -> null
        }
    }

    override fun readRestrictedBands(): Pair<Set<Int>, Set<Int>>? {
        if (node == null || profile == null) return null
        return when (profile) {
            AtProfile.QUECTEL_NEW -> {
                val l = if (qLte) {
                    AtProtocol.parseBandSet(send("AT+QNWPREFCFG=\"lte_band\"?", 1200), "lte_band")
                } else null
                val key = quectelNrKey()
                val n = if (key != null) {
                    AtProtocol.parseBandSet(send("AT+QNWPREFCFG=\"$key\"?", 1200), key)
                } else null
                if (l == null && n == null) null else (l.orEmpty() to n.orEmpty())
            }
            AtProfile.HUAWEI -> {
                val resp = send("AT^SYSCFGEX?", 1200)
                when (AtProtocol.isSyscfgexAuto(resp)) {
                    true -> emptySet<Int>() to emptySet()
                    false -> AtProtocol.parseSyscfgexLteMask(resp)?.let { it to emptySet() }
                    null -> null
                }
            }
            AtProfile.MTK -> {
                val base = mtkBaseline ?: return null
                val snap = readMtkSnapshot() ?: return null
                val l = MtkMasks.bandsFromChunks(snap.lteChunks)
                val baseL = MtkMasks.bandsFromChunks(base.lteChunks)
                if (!mtkHasNr) {
                    if (l == baseL) emptySet<Int>() to emptySet() else l to emptySet()
                } else {
                    val n = MtkMasks.bandsFromChunks(snap.nrChunks)
                    val baseN = MtkMasks.bandsFromChunks(base.nrChunks)
                    if (l == baseL && n == baseN) emptySet<Int>() to emptySet() else l to n
                }
            }
            // QUECTEL_OLD 无可靠位图回读；UNISOC 查询回显含位图与制式混合字段，暂不用于状态同步
            AtProfile.QUECTEL_OLD, AtProfile.UNISOC, null -> null
        }
    }

    override fun servingRaw(): List<String> {
        if (node == null || profile == null) return emptyList()
        val out = ArrayList<String>()
        when (profile) {
            AtProfile.QUECTEL_NEW, AtProfile.QUECTEL_OLD -> {
                out += AtProtocol.cleanAtLines(send("AT+QENG=\"servingcell\"", 1600)).filter { it.startsWith("+QENG") }.take(4)
                out += AtProtocol.cleanAtLines(send("AT+QNWINFO", 1000)).filter { it.startsWith("+QNWINFO") }.take(2)
                out += AtProtocol.cleanAtLines(send("AT+CEREG?", 900)).filter { it.startsWith("+CEREG") }.take(2)
            }
            AtProfile.HUAWEI -> {
                out += AtProtocol.cleanAtLines(send("AT^HCSQ?", 1100)).take(2)
                out += AtProtocol.cleanAtLines(send("AT^SYSINFO?", 1000)).take(2)
            }
            AtProfile.UNISOC -> {
                out += AtProtocol.cleanAtLines(send("AT+SPLBAND=3", 1100)).filter { it.contains("SPLBAND", true) }.take(2)
                out += AtProtocol.cleanAtLines(send("AT+CGREG?", 900)).filter { it.startsWith("+CGREG") }.take(2)
            }
            AtProfile.MTK -> {
                out += AtProtocol.cleanAtLines(send("AT+EPBSE?", 1100)).filter { it.contains("EPBSE", true) }.take(2)
                if (mtkHasNr) {
                    out += AtProtocol.cleanAtLines(send("AT+EPBSEH?", 1100)).filter { it.contains("EPBSEH", true) }.take(2)
                }
                out += AtProtocol.cleanAtLines(send("AT+CEREG?", 900)).filter { it.startsWith("+CEREG") }.take(2)
            }
            null -> {}
        }
        return out.map { it.take(300) }.distinct().take(8)
    }

    companion object {
        fun parseBandSet(resp: String, key: String): Set<Int>? = AtProtocol.parseBandSet(resp, key)
    }
}

/**
 * Qualcomm QMI 频段通道（QRTR）—— 小米/红米等骁龙机型的频段级锁频入口。
 *
 * 通过随 APK 附带的 arm64 小工具 `qcom-nas-ctl`（源码见 app/src/main/cpp/qcom_nas_ctl.c）
 * 以 root 身份经 AF_QIPCRTR 直连 modem 的 QMI NAS / DMS 服务：
 *  - 读取当前 RAT / LTE（低 64 + 扩展） / NR-SA / NR-NSA 频段掩码；
 *  - 写入频段掩码（TLV 0x15/0x24 写 LTE；NR 新固件走 0x2F/0x30 独立掩码，旧固件如 SM8250 只认 0x2B 合并掩码，任一成功即可），秒级生效、无需重启 modem；
 *  - 恢复时把 LTE / NR 写回 DMS 上报的硬件支持全频段（等价「自动选网」）。
 * 需要 root（Shizuku 的 shell 身份通常无法直连 QRTR）；探测为纯只读（DMS GET_BANDS + NAS GET）。
 */
class QualcommQmiBackend(private val dev: DeviceProfile) : BandBackend {

    override val id = "qcom"
    override val title = "Qualcomm QMI 频段通道（QRTR）"

    private val sim = 1
    private var lastProbe = "未探测"
    private var helperPath: String? = null
    private var helperError = "辅助程序未释放"
    private var hwLte: Set<Int> = emptySet()
    private var hwNr: Set<Int> = emptySet()
    private var hwReady = false

    val profileLabel: String get() = "QMI NAS · SIM$sim"
    val supportsNrLock: Boolean get() = true

    /** 探测成功后返回 DMS 上报的硬件支持频段（LTE to NR）；未探测或失败返回 null。 */
    fun supportedBands(): Pair<Set<Int>, Set<Int>>? =
        if (hwReady) hwLte to hwNr else null

    /** 特权状态变化 / 手动刷新诊断时清理探测缓存。 */
    fun reset() {
        helperPath = null
        helperError = "辅助程序未释放"
        hwLte = emptySet()
        hwNr = emptySet()
        hwReady = false
    }

    private fun isExecFailure(r: ShellResult): Boolean {
        if (r.code == 126 || r.code == 127) return true
        val err = r.err.lowercase()
        return err.contains("permission denied") || err.contains("can't execute") ||
            err.contains("not found") || err.contains("inaccessible")
    }

    private fun execCtl(args: String, timeoutMs: Long = 12_000): ShellResult {
        var primary = helperPath
        if (primary == null) {
            primary = dev.installAssetExecutable("qcom-nas-ctl")
            if (primary != null) helperPath = primary
        }
        if (primary == null) {
            helperError = "无法从 APK 释放 qcom-nas-ctl 辅助程序"
            return ShellResult(-1, "", helperError)
        }
        val r = RootShell.run("'$primary' $args", timeoutMs)
        if (isExecFailure(r) && primary != TMP_HELPER) {
            // 个别 SELinux 策略禁止执行应用私有目录，退回 /data/local/tmp 再试一次
            val cp = RootShell.run("cp '$primary' $TMP_HELPER && chmod 755 $TMP_HELPER", 5_000)
            if (cp.ok) {
                helperPath = TMP_HELPER
                return RootShell.run("'$TMP_HELPER' $args", timeoutMs)
            }
        }
        return r
    }

    private fun firstLine(r: ShellResult): String =
        (r.err + "\n" + r.out).lineSequence().map { it.trim() }
            .firstOrNull { it.isNotBlank() && it != "OK" } ?: "exit=${r.code}"

    override fun probe(): ProbeResult {
        reset()
        if (dev.vendor != "qualcomm") {
            lastProbe = "非 Qualcomm 平台（当前 ${dev.vendorLabel()}），不启用 QMI 通道"
            return ProbeResult(false, lastProbe)
        }
        if (!RootShell.isRoot()) {
            lastProbe = "Qualcomm QMI 通道需要 root 授权（Shizuku 的 ADB 身份通常无法直连 QRTR；授权后点「刷新诊断」重试）"
            return ProbeResult(false, lastProbe)
        }
        val hwRes = execCtl("hardware")
        val hw = QcomMasks.parseHardware(hwRes.out)
        if (!hwRes.ok || hw == null) {
            lastProbe = "Qualcomm QRTR 硬件能力查询失败：${firstLine(hwRes)}"
            return ProbeResult(false, lastProbe)
        }
        val stRes = execCtl("get $sim")
        val st = QcomMasks.parseState(stRes.out)
        if (!stRes.ok || st == null) {
            lastProbe = "Qualcomm QMI NAS 状态查询失败：${firstLine(stRes)}"
            return ProbeResult(false, lastProbe)
        }
        hwLte = hw.lte
        hwNr = hw.nr
        hwReady = true
        lastProbe = "Qualcomm QMI NAS（QRTR · SIM$sim）· 硬件支持 LTE ${fmtBands(hwLte, "B")} · NR ${fmtBands(hwNr, "n")} · " +
            "当前 ${describeState(st)} · 即时生效，支持回读校验"
        return ProbeResult(true, lastProbe)
    }

    private fun fmtBands(set: Set<Int>, prefix: String): String =
        if (set.isEmpty()) "无" else set.sorted().joinToString("/") { "$prefix$it" }

    /** 实际生效的 LTE 掩码：硬件含 B65+ 时用 32 字节扩展掩码（写入时也走 0x24），否则用低 8 字节（0x15）。 */
    private fun effectiveLte(st: QcomMasks.State): Set<Int> =
        if (hwLte.any { it > 64 }) st.extLte else st.lte

    private fun describeState(st: QcomMasks.State): String {
        fun fmt(set: Set<Int>, hw: Set<Int>, prefix: String): String = when {
            set.isEmpty() -> "无"
            hw.isNotEmpty() && set.containsAll(hw) -> "自动(全频段)"
            else -> set.sorted().joinToString("/") { "$prefix$it" }
        }
        val lteDesc = fmt(effectiveLte(st), hwLte, "B")
        val nrDesc = if (st.nrSa == st.nrNsa) {
            fmt(st.nrSa, hwNr, "n")
        } else {
            "SA " + fmt(st.nrSa, hwNr, "n") + " / NSA " + fmt(st.nrNsa, hwNr, "n")
        }
        return "LTE $lteDesc · NR $nrDesc"
    }

    private fun errText(map: Map<String, String>, r: ShellResult): String = when (map["ERR"]) {
        "nas_open" -> "无法连接 Qualcomm NAS 服务（QRTR 发现或 SIM 绑定失败）"
        "hardware_query" -> "读取硬件支持频段失败（DMS 无响应）"
        "unsupported_lte" -> "LTE 频段超出本机硬件支持"
        "unsupported_nr" -> "NR 频段超出本机硬件支持"
        "lte_set_failed" -> "modem 拒绝 LTE 频段写入"
        "nr_set_failed" -> "modem 拒绝 NR 频段写入"
        "legacy_reset_failed" -> "modem 拒绝恢复 GSM/WCDMA 掩码"
        "lte_reset_failed" -> "modem 拒绝恢复 LTE 掩码"
        "nr_reset_failed" -> "modem 拒绝恢复 NR 掩码"
        "state_query" -> "读取当前频段状态失败"
        "empty_target" -> "未指定任何频段"
        "invalid_lte", "invalid_nr" -> "频段参数不合法"
        else -> firstLine(r)
    }

    override fun apply(lte: Set<Int>, nr: Set<Int>): OpResult {
        if (lte.isEmpty() && nr.isEmpty()) return OpResult(false, "未指定任何频段")
        if (hwReady) {
            val badLte = lte.filter { it !in hwLte }
            if (badLte.isNotEmpty()) {
                return OpResult(false, "LTE 频段 ${fmtBands(badLte.toSet(), "B")} 超出本机硬件支持（支持 ${fmtBands(hwLte, "B")}）→ 已拒绝写入")
            }
            val badNr = nr.filter { it !in hwNr }
            if (badNr.isNotEmpty()) {
                return OpResult(false, "NR 频段 ${fmtBands(badNr.toSet(), "n")} 超出本机硬件支持（支持 ${fmtBands(hwNr, "n")}）→ 已拒绝写入")
            }
        }
        val lteArg = if (lte.isEmpty()) "-" else lte.sorted().joinToString(",")
        val nrArg = if (nr.isEmpty()) "-" else nr.sorted().joinToString(",")
        val r = execCtl("set $sim $lteArg $nrArg", 20_000)
        val map = QcomMasks.parseCtlOutput(r.out)
        if (!r.ok || map.containsKey("ERR") || !map.containsKey("OK")) {
            return OpResult(false, "Qualcomm QMI 写入未成功：${errText(map, r)}")
        }
        val detail = buildString {
            append("Qualcomm QMI（SIM$sim）写入成功（QMI NAS 即时生效）")
            if (lte.isNotEmpty()) append("\n  LTE 掩码：").append(fmtBands(lte, "B"))
            if (nr.isNotEmpty()) append("\n  NR 掩码：").append(fmtBands(nr, "n")).append("（SA + NSA 同步写入）")
            if (map.containsKey("WARN")) append("\n  旧版 NR 合并掩码 TLV 被 modem 拒绝，已使用 SA/NSA 独立掩码")
        }
        return OpResult(true, detail)
    }

    override fun clear(): OpResult {
        val r = execCtl("reset $sim", 20_000)
        val map = QcomMasks.parseCtlOutput(r.out)
        if (!r.ok || map.containsKey("ERR") || !map.containsKey("OK")) {
            return OpResult(false, "Qualcomm QMI 恢复默认失败：${errText(map, r)}")
        }
        val detail = buildString {
            append("Qualcomm QMI（SIM$sim）已恢复硬件支持的全部频段")
            if (hwReady) append("（LTE ${fmtBands(hwLte, "B")} · NR ${fmtBands(hwNr, "n")}）")
            if (map.containsKey("WARN")) append("\n  旧版 NR 合并掩码 TLV 被 modem 拒绝，已使用 SA/NSA 独立掩码")
        }
        return OpResult(true, detail)
    }

    override fun verify(lte: Set<Int>, nr: Set<Int>): Boolean? {
        val r = execCtl("get $sim", 10_000)
        val st = QcomMasks.parseState(r.out) ?: return null
        var checked = 0
        var all = true
        if (lte.isNotEmpty()) {
            checked++
            val got = if (lte.any { it > 64 }) st.extLte else st.lte
            if (got != lte) all = false
        }
        if (nr.isNotEmpty()) {
            checked++
            if (st.nrSa != nr || st.nrNsa != nr) all = false
        }
        return if (checked == 0) null else all
    }

    override fun readCurrent(): String {
        val r = execCtl("get $sim", 10_000)
        val st = QcomMasks.parseState(r.out) ?: return ""
        return "SIM$sim · ${describeState(st)}"
    }

    override fun verifyRestored(): Boolean? {
        if (!hwReady) return null
        val r = execCtl("get $sim", 10_000)
        val st = QcomMasks.parseState(r.out) ?: return null
        val lteOk = effectiveLte(st) == hwLte
        val nrOk = st.nrSa == hwNr && st.nrNsa == hwNr
        return lteOk && nrOk
    }

    override fun readRestrictedBands(): Pair<Set<Int>, Set<Int>>? {
        if (!hwReady) return null
        val r = execCtl("get $sim", 10_000)
        val st = QcomMasks.parseState(r.out) ?: return null
        return QcomMasks.restrictedBands(st, hwLte, hwNr)
    }

    companion object {
        private const val TMP_HELPER = "/data/local/tmp/bandpilot_qcom_nas_ctl"
    }
}

/**
 * 通用网络制式后端 —— 无需任何厂商接口，root 或 Shizuku（ADB）下对 Android 10+ 设备可用。
 * 它锁不了"具体频段"，但能锁 RAT（NR only / NR+LTE / LTE only），
 * 这是排除慢频段的最后一道有效手段，也是其它后端失效时的保底路径。
 */
class ModeBackend : BandBackend {

    override val id = "mode"
    override val title = "网络制式控制（通用）"

    // RILConstants
    private val NR_ONLY = 23
    private val NR_LTE = 24
    private val NR_LTE_GSM_WCDMA = 27
    private val LTE_ONLY = 11

    private var cmdPhoneSupported = false
    private var lastProbe = "未探测"

    override fun probe(): ProbeResult {
        if (!RootShell.canElevated()) {
            lastProbe = "无 root / Shizuku 授权"
            return ProbeResult(false, lastProbe)
        }
        val help = RootShell.run("cmd phone help", 6_000)
        val text = help.out + help.err
        cmdPhoneSupported = text.contains("set-preferred-network-type") ||
            text.contains("setpreferrednetworktype")
        lastProbe = if (cmdPhoneSupported)
            "cmd phone set-preferred-network-type 可用（双卡槽自动尝试），失败回退 settings 三项键"
        else
            "cmd phone 无 set-preferred-network-type 子命令，回退 settings（preferred_network_mode / mode1 / mode2）"
        return ProbeResult(true, lastProbe)   // settings 路径始终可尝试
    }

    fun setPreferred(mode: Int, label: String): OpResult = setMode(mode, label)

    fun currentModeValue(): Int? = rawMode().trim().toIntOrNull()

    /** 当前首选网络模式的原始值（先 mode，再 mode1 / mode2），用于诊断展示。 */
    fun rawMode(): String {
        for (key in MODE_KEYS) {
            val v = RootShell.run("settings get global $key", 3_500).out.trim()
            if (v.isNotBlank() && v != "null") return v
        }
        return ""
    }

    private fun setMode(mode: Int, label: String): OpResult {
        val trail = StringBuilder()
        if (cmdPhoneSupported) {
            // 双卡机型：尽量两个卡槽都尝试，避免只改到未使用的 slot 0。
            for (slot in 0..1) {
                val r = RootShell.run("cmd phone set-preferred-network-type $slot $mode", 8_000)
                trail.append("cmd phone[slot=$slot,$mode]: ").append(r.compact()).append('\n')
                val txt = r.out + r.err
                if (r.ok && !txt.contains("Exception") && !txt.contains("Error")) {
                    return OpResult(true, "$label\n${trail.toString().trim()}")
                }
            }
        }
        // Android 10/11 / 部分双卡机型：同时写全局默认值与 mode1/mode2，回读任意一个一致即视为成功。
        for (key in MODE_KEYS) {
            val r2 = RootShell.run("settings put global $key $mode", 5_000)
            trail.append("settings put $key[$mode]: code=${r2.code}").append('\n')
        }
        var applied = false
        for (key in MODE_KEYS) {
            val back = RootShell.run("settings get global $key", 4_000).out.trim()
            trail.append("$key=").append(back)
            if (back == mode.toString()) applied = true
        }
        return OpResult(applied, "$label\n${trail.toString().trim()}")
    }

    override fun apply(lte: Set<Int>, nr: Set<Int>): OpResult = when {
        nr.isNotEmpty() && lte.isNotEmpty() -> setMode(NR_LTE_GSM_WCDMA, "NR + LTE 自动（保留 GSM/WCDMA 回落）")
        nr.isNotEmpty() -> setMode(NR_ONLY, "仅 NR（强制 5G 驻留）")
        lte.isNotEmpty() -> setMode(LTE_ONLY, "仅 LTE（排除 5G 与非 LTE）")
        else -> OpResult(false, "未指定任何制式")
    }

    override fun clear(): OpResult = setMode(NR_LTE_GSM_WCDMA, "恢复自动（NR+LTE+GSM+WCDMA）")

    override fun readCurrent(): String {
        val v = rawMode()
        return if (v.isBlank() || v == "null") "" else "preferred_network_mode=$v"
    }

    override fun verifyRestored(): Boolean? {
        // 只有读回明确等于恢复写入的 27 才判通过；cmd phone 生效但 settings 未同步时返回 null（不误报失败）
        val n = rawMode().trim().toIntOrNull() ?: return null
        return if (n == NR_LTE_GSM_WCDMA) true else null
    }

    companion object {
        private val MODE_KEYS = listOf("preferred_network_mode", "preferred_network_mode1", "preferred_network_mode2")
    }
}

/**
 * 后端注册表：按"特异性从高到低"排序，优先用真正能锁频段的后端。
 */
class BackendRegistry(private val dev: DeviceProfile) {
    val atBackend: AtBackend = AtBackend(dev)
    val qcomBackend: QualcommQmiBackend = QualcommQmiBackend(dev)
    val modeBackend: ModeBackend = ModeBackend()
    val backends: List<BandBackend> = listOf(atBackend, qcomBackend, modeBackend)

    private var cachedProbes: Map<String, ProbeResult>? = null
    private var cachedPrivilege: String? = null

    /**
     * 探测结果按「特权通道状态」缓存：Shizuku 授权成功后 privilegeLabel 变化会立即重探，
     * 用户点「刷新诊断」时调用 invalidate() 也会强制重新枚举串口/波特率与命令族。
     *
     * 顺序：先探 Qualcomm QMI（纯 QMI，不碰串口）；可用时跳过耗时的 AT 串口枚举。
     */
    val probes: Map<String, ProbeResult>
        get() {
            val privilege = RootShell.privilegeLabel()
            val hit = cachedProbes
            if (hit != null && cachedPrivilege == privilege) return hit
            atBackend.reset()
            qcomBackend.reset()
            val fresh = LinkedHashMap<String, ProbeResult>()
            val qcomProbe = runCatching { qcomBackend.probe() }
                .getOrElse { e -> ProbeResult(false, e.message ?: "probe 异常") }
            fresh[qcomBackend.id] = qcomProbe
            fresh[atBackend.id] = if (qcomProbe.available) {
                ProbeResult(false, "已启用 Qualcomm QMI 通道（QRTR 即时生效），跳过 AT 串口探测")
            } else {
                runCatching { atBackend.probe() }
                    .getOrElse { e -> ProbeResult(false, e.message ?: "probe 异常") }
            }
            fresh[modeBackend.id] = runCatching { modeBackend.probe() }
                .getOrElse { e -> ProbeResult(false, e.message ?: "probe 异常") }
            cachedProbes = fresh
            cachedPrivilege = privilege
            return fresh
        }

    fun invalidate() {
        cachedProbes = null
        cachedPrivilege = null
        atBackend.reset()
        qcomBackend.reset()
    }

    fun primary(): BandBackend? =
        backends.firstOrNull { probes[it.id]?.available == true && it.id != "mode" }
            ?: backends.firstOrNull { probes[it.id]?.available == true }

    /** 本机是否具备「频段级」锁定能力（AT 串口或 Qualcomm QMI 通道）。 */
    fun canLockBands(): Boolean =
        probes["at"]?.available == true || probes["qcom"]?.available == true

    /** AT 直读服务小区（仅在 AT 通道可用时调用，IO 线程）。 */
    fun atServingRaw(): List<String> {
        if (probes["at"]?.available != true) return emptyList()
        return runCatching { atBackend.servingRaw() }.getOrDefault(emptyList())
    }

    fun atProfileLabel(): String = atBackend.profileLabel
}

/**
 * 一键跳系统自带工程模式，作为本 App 通道失效时的手工兜底。
 */
object RadioInfoLauncher {
    fun intents(): List<android.content.Intent> = listOf(
        android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
            setClassName("com.android.settings", "com.android.settings.RadioInfo")
        },
        android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
            setClassName("com.android.phone", "com.android.phone.settings.RadioInfo")
        },
        android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
            setClassName("com.android.settings", "com.android.settings.Settings\$RadioInfoActivity")
        },
    )
}
