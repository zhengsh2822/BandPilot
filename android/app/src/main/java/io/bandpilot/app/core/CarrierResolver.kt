package io.bandpilot.app.core

/** 运营商解析结果：主运营商 + 识别依据 + 置信度 + 虚拟运营商标注。 */
data class CarrierMatch(
    val carrier: Carrier?,
    val plmn: String?,
    val basis: String,
    val confidence: Int,
    val mvnoName: String? = null,
    val notes: String = "",
) {
    fun label(): String = carrier?.name ?: "未识别运营商"
    fun fullBasis(): String = buildString {
        append(basis)
        if (!mvnoName.isNullOrBlank()) append(" · 虚拟运营商 ").append(mvnoName)
        if (notes.isNotBlank()) append(" · ").append(notes)
    }
}

/**
 * 多源运营商识别：
 *  SIM PLMN > 网络 PLMN > 服务小区 PLMN > SPN/运营商名/运营商配置 ID 模糊匹配 > 通用先验。
 * 覆盖大陆四大运营商（移动/联通/电信/广电）与内置 31 家境外运营商，同时识别常见虚拟运营商品牌。
 */
object CarrierResolver {

    // 常见移动转售（虚商）品牌关键词（SPN / 显示名里出现即标注，承载网络仍由 PLMN 判定）
    private val mvnoBrands: List<Pair<String, List<String>>> = listOf(
        "小米移动" to listOf("小米移动", "MI MOBILE", "XIAOMI MVNO"),
        "京东通信" to listOf("京东通信", "JINGDONG"),
        "阿里通信" to listOf("阿里通信", "ALICOM"),
        "蜗牛移动" to listOf("蜗牛移动", "SNAIL", "免卡"),
        "分享通信" to listOf("分享通信", "SHARING"),
        "天音移动" to listOf("天音移动", "天音"),
        "迪信通" to listOf("迪信通", "DIXIN"),
        "话机世界" to listOf("话机世界"),
        "远特通信" to listOf("远特通信", "远特"),
        "三五互联" to listOf("三五互联"),
        "中兴视通" to listOf("中兴视通", "ZTE VISION"),
        "银盛华翔" to listOf("银盛华翔", "银盛"),
        "联想懂的通信" to listOf("懂的通信", "联想懂的"),
        "民生通讯" to listOf("民生通讯"),
        "博元讯息" to listOf("博元讯息"),
        "海航通信" to listOf("海航通信"),
        "长江时代" to listOf("长江时代"),
        "用友移动" to listOf("用友移动"),
        "中期移动" to listOf("中期移动"),
        "星美通信" to listOf("星美通信"),
        "恒大和通信" to listOf("恒大和"),
        "国美极信" to listOf("国美极信", "极信通信"),
        "连连科技" to listOf("连连科技"),
        "华翔联信" to listOf("华翔联信"),
        "凤凰资产" to listOf("凤凰资产"),
        "网信移动" to listOf("网信移动"),
        "乐语通信" to listOf("乐语通信"),
        "海信通信" to listOf("海信通信"),
        "青牛通信" to listOf("青牛"),
        "二六三移动" to listOf("二六三", "263移动"),
        "北纬通信" to listOf("北纬通信"),
    )

    fun matchMvno(vararg names: String?): String? {
        for (n in names) {
            val s = n?.trim()?.uppercase() ?: continue
            if (s.isEmpty()) continue
            for ((brand, keys) in mvnoBrands) {
                if (keys.any { s.contains(it.uppercase()) }) return brand
            }
        }
        return null
    }

    fun formatPlmn(mcc: String, mnc: String): String = mcc + mnc

    /** 校验并规范化 MCC/MNC；返回原始字符串对（MNC 保留 2/3 位，不补零，方便展示真实 PLMN）。 */
    fun cleanPlmn(mcc: String?, mnc: String?): Pair<String, String>? {
        val m = mcc?.trim()?.filter { it.isDigit() } ?: return null
        val n = mnc?.trim()?.filter { it.isDigit() } ?: return null
        if (m.length != 3 || n.isEmpty() || n.length > 3) return null
        return m to n
    }

    private fun lookup(t: BandTables, mcc: String, mnc: String): Carrier? {
        val variants = linkedSetOf(mnc, mnc.padStart(2, '0'), mnc.padStart(3, '0'))
        for (v in variants) {
            t.findByPlmn(mcc, v)?.let { return it }
        }
        return null
    }

    fun resolve(
        t: BandTables,
        simPlmnRaw: Pair<String, String>?,
        netPlmnRaw: Pair<String, String>?,
        cellPlmnRaw: Pair<String, String>?,
        simName: String?,
        netName: String?,
        spn: String?,
        carrierIdName: String? = null,
    ): CarrierMatch {
        val sim = simPlmnRaw?.let { cleanPlmn(it.first, it.second) }
        val net = netPlmnRaw?.let { cleanPlmn(it.first, it.second) }
        val cell = cellPlmnRaw?.let { cleanPlmn(it.first, it.second) }

        val simCarrier = sim?.let { lookup(t, it.first, it.second) }
        val netCarrier = net?.let { lookup(t, it.first, it.second) }
        val cellCarrier = cell?.let { lookup(t, it.first, it.second) }

        val mvno = matchMvno(spn, simName, netName, carrierIdName)

        var carrier: Carrier? = null
        var plmn: String? = null
        var basis = ""
        var confidence = 20
        when {
            simCarrier != null -> {
                carrier = simCarrier
                plmn = formatPlmn(sim.first, sim.second)
                basis = "SIM PLMN $plmn"
                confidence = if (mvno != null) 92 else 96
            }
            netCarrier != null -> {
                carrier = netCarrier
                plmn = formatPlmn(net.first, net.second)
                basis = "网络 PLMN $plmn"
                confidence = 90
            }
            cellCarrier != null -> {
                carrier = cellCarrier
                plmn = formatPlmn(cell.first, cell.second)
                basis = "服务小区 PLMN $plmn"
                confidence = 84
            }
            else -> {
                val byName = listOf(spn, simName, netName, carrierIdName)
                    .filterNot { it.isNullOrBlank() }
                    .firstNotNullOfOrNull { name -> t.findByName(name)?.let { it to name } }
                if (byName != null) {
                    carrier = byName.first
                    basis = "SPN/名称匹配 ${byName.second}"
                    confidence = 68
                } else {
                    plmn = sim?.let { formatPlmn(it.first, it.second) }
                        ?: net?.let { formatPlmn(it.first, it.second) }
                        ?: cell?.let { formatPlmn(it.first, it.second) }
                    basis = if (plmn != null) "PLMN $plmn 未收录（使用通用先验）" else "无可用 PLMN / SPN"
                    confidence = 20
                }
            }
        }

        // 漫游 / 双卡差异说明
        val notes = buildString {
            if (sim != null && net != null) {
                val sf = formatPlmn(sim.first, sim.second)
                val nf = formatPlmn(net.first, net.second)
                if (sf != nf) append("服务网络 PLMN ").append(nf).append(" 与 SIM 不同（漫游/副卡）")
            }
            if (plmn == null && cell != null) {
                if (isNotEmpty()) append("；")
                append("小区 PLMN ").append(formatPlmn(cell.first, cell.second))
            }
        }
        return CarrierMatch(carrier, plmn, basis, confidence, mvno, notes)
    }
}

/** 芯片厂商对应的通道说明与节点探测。 */
object VendorChannels {

    fun advice(vendor: String): String = when (vendor) {
        "qualcomm" -> "骁龙平台通道：① Qualcomm QMI（QRTR 直连 NAS/DMS，读写 LTE/NR-SA/NR-NSA 掩码，需 root；探测成功时跳过 AT）② AT 串口（自动识别 Quectel/华为/展锐命令族，需厂商暴露节点）③ 通用制式控制（cmd phone / settings）④ 工程模式 RadioInfo / 厂商隐藏菜单"
        "mediatek" -> "联发科平台通道：① AT+EPBSE / AT+EPBSEH（EngineerMode 同款，root 下自动尝试 /dev/radio/* 串口与 rild-atci 套接字，支持 LTE/NR 回读校验）② MTK 工程模式 BandSelect / BandMode（可手工勾选 LTE/NR 频段）③ 通用制式控制（cmd phone / settings）"
        "exynos" -> "三星 Exynos 平台通道：① 三星隐藏网络设置 RAT Selection（*#2263#，可逐频段开关）② 通用制式控制（cmd phone / settings）③ AT 串口（若节点存在）"
        "kirin" -> "海思 Kirin 平台通道：① 项目菜单 / 工程模式（*#*#2846579#*#*）② AT^SYSCFGEX 仅支持 LTE 频段掩码（需 AT 串口）③ 通用制式控制（cmd phone / settings）"
        "unisoc" -> "紫光展锐平台通道：① AT+SPLBAND 频段掩码（LTE / NR 均支持，需 AT 串口）② 展锐工程模式（*#*#83781#*#*）③ 通用制式控制（cmd phone / settings）"
        "google" -> "Google Tensor（Exynos 衍生基带）：① 通用制式控制（cmd phone / settings）② RadioInfo / 工程菜单 ③ 若厂商暴露 AT 串口则自动识别命令族"
        "apple" -> "Apple A 系列：iOS 不开放基带频段锁定与 ARFCN/RSRP 接口，也没有可运行的 Android 环境；本 App 仅在芯片目录与跨平台先验中提供对照（iOS 源码可做部署先验与测速记录）"
        else -> "未识别芯片厂商：仅通用制式控制（cmd phone / settings）+ AT 串口通用探测 + 工程模式兜底"
    }

    private val diagNodes = listOf(
        "/dev/diag", "/dev/qmi", "/dev/qmi0", "/dev/qmi1", "/dev/mi_diag",
        "/dev/rmnet_ctrl", "/dev/smdcntl0", "/dev/at_mdm0", "/dev/smd11",
    )

    /** 探测高通 Diag/QMI 等节点，返回存在的路径（只读）。 */
    fun probeDiagNodes(): List<String> {
        if (!RootShell.canElevated()) return emptyList()
        return diagNodes.filter { RootShell.exists(it) }
    }
}
