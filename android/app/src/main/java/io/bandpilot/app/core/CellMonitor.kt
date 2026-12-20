package io.bandpilot.app.core

import android.content.Context
import android.os.Build
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

/**
 * 小区测量与下发基站信息读取。读的是系统已缓存的小区列表（allCellInfo），不做主动搜网，
 * 因此不需要 MODIFY_PHONE_STATE；root / Shizuku / 普通应用权限都能读取。
 * 兼容 Android 10（API 29）及以上：高版本才有字段（TAC / 带宽 / CSI-RS）逐个以 SDK 判断 + runCatching 保护。
 */
class CellMonitor(private val ctx: Context) {

    private val tm: TelephonyManager? =
        runCatching { ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager }.getOrNull()

    fun snapshot(tables: BandTables): List<CellSample> {
        val tm = tm ?: return emptyList()
        val list: List<CellInfo> = runCatching { tm.allCellInfo }.getOrNull() ?: return emptyList()
        return list.mapNotNull { parse(it, tables) }.sortedWith(
            compareByDescending<CellSample> { it.registered }
                .thenByDescending { it.rsrp ?: -999 }
                .thenBy { it.rat }
        )
    }

    private fun strOrNull(v: String?): String? = v?.trim()?.takeIf { it.isNotEmpty() && it != "null" && it != "65535" }

    /** 低版本回退字段 getMcc() 已废弃，仅在 mccString 为空时使用。 */
    @Suppress("DEPRECATION")
    private fun legacyLteMcc(id: CellIdentityLte): Int = id.mcc

    private fun parse(ci: CellInfo, t: BandTables): CellSample? = runCatching {
        when (ci) {
            is CellInfoLte -> {
                val id: CellIdentityLte = ci.cellIdentity
                val earfcn = id.earfcn
                val band = Arfcn.lteBandOf(earfcn, t.lte)
                val ss = ci.cellSignalStrength
                val bw = runCatching { id.bandwidth }.getOrNull()?.takeIf { it > 0 }
                val tac = if (Build.VERSION.SDK_INT >= 30)
                    runCatching { id.tac }.getOrNull()?.takeIf { it >= 0 && it != Int.MAX_VALUE } else null
                val mcc = strOrNull(runCatching { id.mccString }.getOrNull())
                    ?: legacyLteMcc(id).takeIf { it in 200..999 }?.toString()
                val mnc = strOrNull(runCatching { id.mncString }.getOrNull())
                val ciId = runCatching { id.ci }.getOrNull()?.takeIf { it >= 0 && it != Int.MAX_VALUE }?.toLong()
                CellSample(
                    rat = "LTE",
                    band = band?.b,
                    bandInferred = band != null,
                    arfcn = earfcn,
                    mhz = band?.let { Arfcn.lteToMhz(earfcn, it) },
                    rsrp = ss.rsrp.takeIf { it != Int.MAX_VALUE && it < 0 },
                    rsrq = ss.rsrq.takeIf { it != Int.MAX_VALUE && it < 0 },
                    sinr = ss.rssnr.takeIf { it != Int.MAX_VALUE },
                    level = ss.level,
                    pci = id.pci.takeIf { it >= 0 },
                    registered = ci.isRegistered,
                    mcc = mcc,
                    mnc = mnc,
                    tac = tac,
                    ci = ciId,
                    bandwidthKhz = bw,
                    cqi = runCatching { ss.cqi }.getOrNull()?.takeIf { it >= 0 && it != Int.MAX_VALUE },
                    timingAdvance = runCatching { ss.timingAdvance }.getOrNull()?.takeIf { it >= 0 && it != Int.MAX_VALUE },
                    rssi = runCatching { ss.rssi }.getOrNull()?.takeIf { it != Int.MAX_VALUE && it < 0 },
                )
            }

            is CellInfoNr -> {
                val id = ci.cellIdentity as? CellIdentityNr
                val arfcn = id?.nrarfcn ?: 0
                // CellIdentityNr.getBands() 是权威值（高版本才有）；为空时才用 ARFCN 反推
                val declared = runCatching { id?.bands?.toList() ?: emptyList<Int>() }.getOrDefault(emptyList())
                val band = declared.firstOrNull() ?: Arfcn.nrBandOf(arfcn, t.nr)?.b
                val ss = ci.cellSignalStrength as? CellSignalStrengthNr
                val ssrp = ss?.ssRsrp
                val ssrq = ss?.ssRsrq
                val ssinr = runCatching { ss?.ssSinr }.getOrNull()
                val csiRsrp = if (Build.VERSION.SDK_INT >= 30) runCatching { ss?.csiRsrp }.getOrNull()?.takeIf { it < 0 } else null
                val csiRsrq = if (Build.VERSION.SDK_INT >= 30) runCatching { ss?.csiRsrq }.getOrNull()?.takeIf { it < 0 } else null
                val csiSinr = if (Build.VERSION.SDK_INT >= 30) runCatching { ss?.csiSinr }.getOrNull()?.takeIf { it > -100 } else null
                val nci = runCatching { id?.nci }.getOrNull()?.takeIf { it >= 0 }
                val tac = if (Build.VERSION.SDK_INT >= 30)
                    runCatching { id?.tac }.getOrNull()?.takeIf { it >= 0 && it != Int.MAX_VALUE } else null
                val mcc = strOrNull(runCatching { id?.mccString }.getOrNull())
                val mnc = strOrNull(runCatching { id?.mncString }.getOrNull())
                CellSample(
                    rat = "NR",
                    band = band,
                    bandInferred = declared.isEmpty(),
                    arfcn = arfcn.takeIf { it > 0 },
                    mhz = arfcn.takeIf { it > 0 }?.let { Arfcn.nrToMhz(it) },
                    rsrp = ssrp?.takeIf { it < 0 && it != Int.MAX_VALUE },
                    rsrq = ssrq?.takeIf { it < 0 && it != Int.MAX_VALUE },
                    sinr = ssinr?.takeIf { it > -100 && it != Int.MAX_VALUE },
                    level = ss?.level ?: 0,
                    pci = id?.pci?.takeIf { it >= 0 },
                    registered = ci.isRegistered,
                    mcc = mcc,
                    mnc = mnc,
                    tac = tac,
                    ci = nci,
                    csiRsrp = csiRsrp,
                    csiRsrq = csiRsrq,
                    csiSinr = csiSinr,
                )
            }

            is CellInfoWcdma -> {
                val id: CellIdentityWcdma = ci.cellIdentity
                val ss = ci.cellSignalStrength
                val lac = if (Build.VERSION.SDK_INT >= 30) runCatching { id.lac }.getOrNull()?.takeIf { it >= 0 } else null
                val cid = runCatching { id.cid }.getOrNull()?.takeIf { it >= 0 }?.toLong()
                CellSample(
                    rat = "WCDMA", band = null, arfcn = id.uarfcn,
                    mhz = null,
                    rsrp = ss.dbm.takeIf { it != Int.MAX_VALUE && it < 0 },
                    rsrq = null, sinr = null, level = ss.level, pci = id.psc.takeIf { it >= 0 },
                    registered = ci.isRegistered,
                    mcc = strOrNull(runCatching { id.mccString }.getOrNull()),
                    mnc = strOrNull(runCatching { id.mncString }.getOrNull()),
                    tac = lac,
                    ci = cid,
                )
            }

            is CellInfoGsm -> {
                val id: CellIdentityGsm = ci.cellIdentity
                val ss = ci.cellSignalStrength
                val lac = if (Build.VERSION.SDK_INT >= 30) runCatching { id.lac }.getOrNull()?.takeIf { it >= 0 } else null
                val cid = runCatching { id.cid }.getOrNull()?.takeIf { it >= 0 }?.toLong()
                CellSample(
                    rat = "GSM", band = null, arfcn = id.arfcn, mhz = null,
                    rsrp = ss.dbm.takeIf { it != Int.MAX_VALUE && it < 0 },
                    rsrq = null, sinr = null, level = ss.level, pci = id.bsic.takeIf { it >= 0 },
                    registered = ci.isRegistered,
                    mcc = strOrNull(runCatching { id.mccString }.getOrNull()),
                    mnc = strOrNull(runCatching { id.mncString }.getOrNull()),
                    tac = lac,
                    ci = cid,
                )
            }

            else -> null
        }
    }.getOrNull()

    /** 判断是否具备读小区信息的运行时权限与定位开关。 */
    fun permissionState(): Pair<Boolean, String> {
        val fine = ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val phone = ctx.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val locOn = runCatching {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            lm.isLocationEnabled
        }.getOrDefault(false)
        return when {
            !phone -> false to "缺少电话状态权限"
            !fine -> false to "缺少精确定位权限（读小区信息必需）"
            !locOn -> false to "系统定位开关未开启（读小区信息必需）"
            else -> true to "正常"
        }
    }

    private fun typeLabel(type: Int): String = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> "NR"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_UMTS -> "WCDMA"
        TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_GSM -> "GSM"
        TelephonyManager.NETWORK_TYPE_UNKNOWN -> "UNKNOWN"
        else -> "OTHER"
    }

    /** 当前注册数据网络类型字符串（NR / LTE / WCDMA / GSM）。 */
    fun networkType(): String {
        val t = tm ?: return "?"
        return runCatching { typeLabel(t.dataNetworkType) }.getOrDefault("?")
    }

    /** 当前语音网络类型（CS 域回落状态）。 */
    fun voiceNetworkType(): String {
        val t = tm ?: return "?"
        return runCatching { typeLabel(t.voiceNetworkType) }.getOrDefault("?")
    }

    fun dataState(): String {
        val t = tm ?: return "?"
        return runCatching {
            when (t.dataState) {
                TelephonyManager.DATA_CONNECTED -> "已连接"
                TelephonyManager.DATA_CONNECTING -> "连接中"
                TelephonyManager.DATA_SUSPENDED -> "挂起"
                TelephonyManager.DATA_DISCONNECTING -> "断开中"
                TelephonyManager.DATA_DISCONNECTED -> "未连接"
                TelephonyManager.DATA_HANDOVER_IN_PROGRESS -> "切换中"
                else -> "未知"
            }
        }.getOrDefault("?")
    }

    /** 当前 PLMN（MCC+MNC），用于运营商识别。 */
    fun plmn(): Pair<String, String>? = splitPlmn(runCatching { tm?.networkOperator }.getOrNull())

    fun operatorName(): String? = runCatching { tm?.networkOperatorName }.getOrNull()
    fun simOperatorName(): String? = runCatching { tm?.simOperatorName }.getOrNull()

    fun simPlmn(): Pair<String, String>? = splitPlmn(runCatching { tm?.simOperator }.getOrNull())

    fun simCountryIso(): String? = runCatching { tm?.simCountryIso }.getOrNull()
    fun networkCountryIso(): String? = runCatching { tm?.networkCountryIso }.getOrNull()

    /** 运营商配置 ID 名称（部分机型能给出更准确的运营商品牌）。 */
    fun carrierIdName(): String? = runCatching { tm?.simCarrierIdName?.toString() }.getOrNull()

    fun isRoaming(): Boolean = runCatching { tm?.isNetworkRoaming ?: false }.getOrDefault(false)

    /** 服务小区 PLMN：优先取带 isRegistered 标记的小区。 */
    fun cellPlmn(cells: List<CellSample>): Pair<String, String>? {
        val c = cells.firstOrNull { it.registered && it.mcc != null && it.mnc != null }
            ?: cells.firstOrNull { it.mcc != null && it.mnc != null }
            ?: return null
        return c.mcc!! to c.mnc!!
    }

    fun servingCell(cells: List<CellSample>): CellSample? =
        cells.firstOrNull { it.registered } ?: cells.firstOrNull()

    fun splitPlmn(op: String?): Pair<String, String>? {
        if (op.isNullOrBlank() || op.length < 5) return null
        val digits = op.trim()
        return digits.substring(0, 3) to digits.substring(3)
    }

    /** SIM 卡槽摘要（Android 10+ 支持 eSIM 标记）。 */
    fun simSlots(): List<SimSlotInfo> {
        val sm = runCatching {
            ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        }.getOrNull() ?: return emptyList()
        val list = runCatching { sm.activeSubscriptionInfoList }.getOrNull() ?: return emptyList()
        return list.mapNotNull { info ->
            runCatching {
                val mcc: String? = info.mccString
                val mnc: String? = info.mncString
                val plmn = if (!mcc.isNullOrBlank() && !mnc.isNullOrBlank()) mcc + mnc else null
                SimSlotInfo(
                    slotIndex = info.simSlotIndex,
                    subscriptionId = info.subscriptionId,
                    carrierName = info.carrierName?.toString(),
                    displayName = info.displayName?.toString(),
                    mccMnc = plmn,
                    countryIso = info.countryIso,
                    isEmbedded = info.isEmbedded,
                )
            }.getOrNull()
        }.sortedBy { it.slotIndex }
    }

    /**
     * 终端 5G 能力：优先用系统能力位图（getSupportedRadioAccessFamily，部分机型可读）；
     * 读不到时按现网 NR 小区 + 芯片目录的 5G 标记推断。
     */
    fun radioCapability(profile: DeviceProfile, cells: List<CellSample>): RadioCapability {
        val t = tm
        if (t != null) {
            val fam = runCatching { t.supportedRadioAccessFamily }.getOrNull()
            if (fam != null && fam > 0L) {
                val nr = (fam and TelephonyManager.NETWORK_TYPE_BITMASK_NR) != 0L
                val sa = if (nr && (networkType() == "NR" || cells.any { it.rat == "NR" && it.registered })) true else null
                return RadioCapability(nr, sa, "系统能力位图", fam)
            }
        }
        val net = networkType()
        val hasNrCell = cells.any { it.rat == "NR" }
        if (net == "NR" || hasNrCell) {
            return RadioCapability(true, if (net == "NR" || cells.any { it.rat == "NR" && it.registered }) true else null, "现网 NR 观测", null)
        }
        val soc5g = profile.socInfo?.fiveG
        return when {
            soc5g == false -> RadioCapability(false, false, "芯片目录（4G SoC）", null)
            soc5g == true -> RadioCapability(true, null, "芯片目录支持 5G，当前未见 NR 小区", null)
            else -> RadioCapability(null, null, "无法判定（按 5G 能力处理）", null)
        }
    }
}
