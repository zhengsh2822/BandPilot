package io.bandpilot.app.core

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 「每个运营商的最优频段」强锁方案回归测试：
 * 1. 三大运营商三种策略的主频段与经验最优一致；
 * 2. 毫米波不会被峰值策略选成强锁主频段；
 * 3. 实测权重：足够快的实测可以翻转结论，慢实测不能；
 * 4. 数据集里 31 家运营商 × 3 策略全部有合法方案。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlannerTest {

    private lateinit var tables: BandTables
    private lateinit var engine: Engine

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        tables = BandTables.get(app)
        engine = Engine(app)
    }

    private fun carrier(id: String): Carrier =
        tables.carriers.firstOrNull { it.id == id } ?: error("carrier $id missing")

    private fun plan(id: String, s: LockStrategy, measured: Map<String, Double> = emptyMap()): LockPlan =
        engine.plan(tables, carrier(id), emptyList(), s, measured)

    @Test
    fun chinaMobile_matchesDeploymentHints() {
        val peak = plan("cmcc", LockStrategy.PEAK)
        assertEquals("移动峰值主频段应是 n79", 79, peak.nrPrimary)
        assertTrue("移动峰值应联合锁定 n41 作为备选", peak.nrBands.contains(41))
        assertEquals("主频段应排在锁定集合第一位", 79, peak.nrBands.first())
        assertTrue("应带 LTE 锚点", peak.lteBands.isNotEmpty())

        val balanced = plan("cmcc", LockStrategy.BALANCED)
        assertEquals("移动均衡主频段应是 n41", 41, balanced.nrPrimary)
        assertTrue("均衡应联合锁定 n28 作为覆盖备选", balanced.nrBands.contains(28))
        assertTrue(balanced.lteBands.contains(3))
        assertTrue(balanced.lteBands.contains(41))

        val coverage = plan("cmcc", LockStrategy.COVERAGE)
        assertEquals("移动覆盖主频段应是 n28", 28, coverage.nrPrimary)
        assertTrue("覆盖优先应锁 700MHz + 低频 LTE", coverage.lteBands.contains(8))
    }

    @Test
    fun unicomTelecom_matchDeploymentHints() {
        assertEquals(78, plan("cucc", LockStrategy.PEAK).nrPrimary)
        assertEquals(78, plan("cucc", LockStrategy.BALANCED).nrPrimary)
        assertEquals(8, plan("cucc", LockStrategy.COVERAGE).nrPrimary)

        assertEquals(78, plan("ctcc", LockStrategy.PEAK).nrPrimary)
        assertEquals(78, plan("ctcc", LockStrategy.BALANCED).nrPrimary)
        assertEquals(5, plan("ctcc", LockStrategy.COVERAGE).nrPrimary)
        assertTrue("电信覆盖组合应包含 n1 作为备选", plan("ctcc", LockStrategy.COVERAGE).nrBands.contains(1))
    }

    @Test
    fun peakNeverPicksMmWaveAsPrimary() {
        val tmo = plan("tmobile_us", LockStrategy.PEAK)
        assertEquals("T-Mobile 峰值应选 n41 而不是毫米波 n261", 41, tmo.nrPrimary)
        assertFalse("毫米波不应进入 NR 锁定集合", tmo.nrBands.any { it >= 257 })
    }

    @Test
    fun measuredSpeedCanOverridePrior_butSlowMeasurementCannot() {
        // 移动均衡先验 n41(78.35) > n28(73.35)；实测 n28 320Mbps → 归一化满分，n28 反超
        val fast = plan("cmcc", LockStrategy.BALANCED, mapOf("NR:28" to 320.0))
        assertEquals("高速实测应让 n28 成为均衡主选", 28, fast.nrPrimary)
        assertNotNull("方案应标注实测驱动", fast.measuredMbps)
        assertTrue(fast.reason.contains("实测"))

        // 同一场景只有 20Mbps 的慢实测：不足以把 n28 拉上来，n41 仍是主选
        val slow = plan("cmcc", LockStrategy.BALANCED, mapOf("NR:28" to 20.0))
        assertEquals("慢实测不应翻转先验结论", 41, slow.nrPrimary)
    }

    @Test
    fun hardwareFilterDropsUnsupportedBands() {
        // 模拟小米 10（SM8250）：电信均衡方案含 n78 / n5，但基带硬件只支持 n1/n3/n41/n78/n79
        val hwLte = setOf(1, 2, 3, 4, 5, 7, 8, 12, 17, 34, 38, 39, 40, 41)
        val hwNr = setOf(1, 3, 41, 78, 79)
        val p = engine.plan(
            tables, carrier("ctcc"), emptyList(), LockStrategy.BALANCED,
            supportedLte = hwLte, supportedNr = hwNr,
        )
        assertEquals("主频段 n78 应保留", 78, p.nrPrimary)
        assertTrue("NR 锁定集合必须全部来自硬件支持集合", p.nrBands.all { it in hwNr })
        assertFalse("硬件不支持的 n5 不应出现在方案中", p.nrBands.contains(5))
        assertTrue("LTE 锚点应全部落在硬件支持集合内", p.lteBands.all { it in hwLte })
        assertTrue("LTE 锚点应保留 B3", p.lteBands.contains(3))

        // 仅支持 n78 时，原本的备选（n1/n5）都应被剔除，只剩 n78
        val only78 = engine.plan(
            tables, carrier("ctcc"), emptyList(), LockStrategy.BALANCED,
            supportedLte = hwLte, supportedNr = setOf(78),
        )
        assertEquals("不支持的 NR 备选应全部被剔除", listOf(78), only78.nrBands)

        // 若首选主频段本身不受支持（覆盖策略主选 n5），应自动改选硬件支持的频段而不是生成空方案
        val cov = engine.plan(
            tables, carrier("ctcc"), emptyList(), LockStrategy.COVERAGE,
            supportedLte = hwLte, supportedNr = hwNr,
        )
        assertTrue("过滤后仍应有可执行方案", cov.hasTarget)
        assertTrue("主频段必须来自硬件支持集合", cov.nrPrimary != null && cov.nrPrimary in hwNr)
        assertTrue("NR 锁定集合全部来自硬件支持集合", cov.nrBands.all { it in hwNr })
    }

    @Test
    fun unknownCarrier_fallsBackToGenericPriors() {
        val p = engine.plan(tables, null, emptyList(), LockStrategy.BALANCED)
        assertTrue("未收录运营商也应有可执行方案", p.hasTarget)
        assertTrue(p.generic)
        assertTrue("通用先验应优先 n78/n41", p.nrPrimary == 78 || p.nrPrimary == 41)
        assertTrue(p.nrBands.isNotEmpty())
        assertTrue(p.lteBands.isNotEmpty())
    }

    @Test
    fun allCarriersHaveValidPlanForEveryStrategy() {
        assertTrue("运营商数量应 >= 31", tables.carriers.size >= 31)
        for (c in tables.carriers) {
            for (s in LockStrategy.entries) {
                val p = engine.plan(tables, c, emptyList(), s)
                assertTrue("${c.id}/${s.key} 应有目标", p.hasTarget)
                val ranks = c.rank.filter { it.rat == p.primaryRat }
                assertTrue("${c.id}/${s.key} 主频段应来自该运营商部署表", ranks.any { it.band == p.primaryBand })
                assertTrue("${c.id}/${s.key} 锁定集合不应为空", p.nrBands.isNotEmpty())
                assertTrue("${c.id}/${s.key} NR 锁定集合应含主频段", p.nrBands.first() == p.nrPrimary)
                assertFalse("${c.id}/${s.key} 不应强锁毫米波", p.nrBands.any { it >= 257 })
                assertTrue("${c.id}/${s.key} LTE 锚点最多 2 个", p.lteBands.size in 1..2)
                assertTrue("${c.id}/${s.key} 评分应在 0..100", p.primaryScore in 0.0..100.0)
            }
        }
    }

    @Test
    fun parsedHintsAreConsistentWithCarrierRanks() {
        // 数据集 hint 字段必须能在 rank 里找到对应频段，并且与均衡/覆盖策略结果一致
        for (c in tables.carriers) {
            val bal = LockStrategy.parseHint(c.balanced)
            val cov = LockStrategy.parseHint(c.coverage)
            assertNotNull("${c.id} balanced hint 解析失败", bal)
            assertNotNull("${c.id} coverage hint 解析失败", cov)
            // csl_hk 的 coverage hint(n28) 不在其 rank 中（仅共享 n41/n78），允许回退到先验最优
            val balIn = c.rank.any { it.rat == bal!!.first && it.band == bal.second }
            val covIn = c.rank.any { it.rat == cov!!.first && it.band == cov.second }
            assertTrue("${c.id} balanced hint 应在 rank 中", balIn)
            if (balIn) assertEquals("${c.id} 均衡策略应与 hint 一致", bal!!.second, plan(c.id, LockStrategy.BALANCED).nrPrimary)
            if (covIn) {
                assertEquals("${c.id} 覆盖策略应与 hint 一致", cov!!.second, plan(c.id, LockStrategy.COVERAGE).primaryBand)
            } else {
                assertEquals("${c.id} hint 缺失时应回退到先验最优 n41", 41, plan(c.id, LockStrategy.COVERAGE).primaryBand)
            }
        }
    }

    @Test
    fun lteOnlyDevice_switchesToLtePrimaryPlan() {
        val p = engine.plan(tables, carrier("cmcc"), emptyList(), LockStrategy.BALANCED, nrSupported = false)
        assertTrue("4G 终端也应有方案", p.hasTarget)
        assertEquals("4G 终端不应把 NR 设为主频段", null, p.nrPrimary)
        assertTrue("4G 终端锁定集合不应包含 NR", p.nrBands.isEmpty())
        assertNotNull("4G 终端应锁 LTE 主频段", p.ltePrimary)
        assertTrue("4G 方案应带适配说明", p.reason.contains("4G 终端"))
    }

    @Test
    fun autoStrategy_picksBySignalCapabilityAndMeasured() {
        val cmcc = carrier("cmcc")
        fun cell(rat: String, band: Int, rsrp: Int) = CellSample(
            rat = rat, band = band, arfcn = null, mhz = null, rsrp = rsrp,
            rsrq = null, sinr = null, level = 4, pci = 1, registered = true,
        )
        val cap5g = RadioCapability(true, true, "test")
        val cap4g = RadioCapability(false, false, "test")

        assertEquals("n79 信号好应自动选峰值", LockStrategy.PEAK,
            engine.autoStrategy(tables, cmcc, listOf(cell("NR", 79, -80)), emptyMap(), cap5g))
        assertEquals("n41 信号正常应自动选均衡", LockStrategy.BALANCED,
            engine.autoStrategy(tables, cmcc, listOf(cell("NR", 41, -93)), emptyMap(), cap5g))
        assertEquals("NR 很弱应自动选覆盖", LockStrategy.COVERAGE,
            engine.autoStrategy(tables, cmcc, listOf(cell("NR", 41, -108)), emptyMap(), cap5g))
        assertEquals("4G 终端应自动选覆盖（LTE 低频优先）", LockStrategy.COVERAGE,
            engine.autoStrategy(tables, cmcc, listOf(cell("LTE", 3, -90)), emptyMap(), cap4g))
        assertEquals("实测命中最快频段且高速应自动选峰值", LockStrategy.PEAK,
            engine.autoStrategy(tables, cmcc, listOf(cell("NR", 41, -90)), mapOf("NR:79" to 320.0), cap5g))
        assertEquals("实测不够快时保持均衡", LockStrategy.BALANCED,
            engine.autoStrategy(tables, cmcc, listOf(cell("NR", 41, -90)), mapOf("NR:79" to 120.0), cap5g))
    }
}
