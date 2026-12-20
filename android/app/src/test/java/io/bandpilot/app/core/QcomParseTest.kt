package io.bandpilot.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Qualcomm QMI 辅助程序输出与位图掩码解析的单测（数据来自 Redmi Note 12 Turbo / 骁龙 7+ Gen 2 实测输出）。 */
class QcomParseTest {

    private val hardwareOutput = """
        HWLEGACY=8301480c00000210
        HWLTE=95000400e2030000000000000000000000000000000000000000000000000000
        HWNR=95000008200100000030000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000
        OK
    """.trimIndent()

    private val stateOutput = """
        RAT=5c00
        LEGACY=ffffffbf00000200
        LTE=ff3fdfffffe71100
        EXTLTE=ff3fdfffffe711006e000000000000000000000000000000000000000000004a
        NRSA=d7380a3be2a1160063fe3f3c00000000000000000000000000000000000000001f00000000000000000000000000000000000000000000000000000000000000
        NRNSA=d7380a3be2a1160063fe3f3c00000000000000000000000000000000000000001f00000000000000000000000000000000000000000000000000000000000000
        NRMODE=0
        OK
    """.trimIndent()

    @Test
    fun parseHardware_matchesSnapdragon7PlusGen2Capabilities() {
        val hw = QcomMasks.parseHardware(hardwareOutput)!!
        assertEquals(setOf(1, 3, 5, 8, 19, 34, 38, 39, 40, 41, 42), hw.lte)
        assertEquals(setOf(1, 3, 5, 8, 28, 38, 41, 77, 78), hw.nr)
        assertEquals(0x83, hw.legacy!![0].toInt() and 0xFF)
    }

    @Test
    fun parseState_readsAllMasks() {
        val st = QcomMasks.parseState(stateOutput)!!
        assertEquals(0x5c, st.rat)
        assertEquals(0, st.nrMode)
        // 默认未锁定时为全频段掩码（包含硬件支持的全部 LTE/NR）
        assertTrue(st.lte.containsAll(setOf(1, 3, 8, 41, 42)))
        assertEquals(st.nrSa, st.nrNsa)
        assertTrue(st.nrSa.containsAll(setOf(1, 3, 5, 8, 28, 38, 41, 77, 78)))
    }

    @Test
    fun parseState_lockedMasksAndVerifySemantics() {
        // 模拟锁定 NR n41/n78 + LTE B3/B8 后 qcom-nas-ctl 的输出
        fun hexMask(bytes: Int, bands: Set<Int>): String {
            val arr = ByteArray(bytes)
            for (b in bands) {
                val idx = (b - 1) / 8
                val bit = (b - 1) % 8
                arr[idx] = (arr[idx].toInt() or (1 shl bit)).toByte()
            }
            return arr.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }
        val out = buildString {
            appendLine("RAT=5c00")
            appendLine("LEGACY=ffffffbf00000200")
            appendLine("LTE=" + hexMask(8, setOf(3, 8)))
            appendLine("EXTLTE=" + hexMask(32, setOf(3, 8)))
            appendLine("NRSA=" + hexMask(64, setOf(41, 78)))
            appendLine("NRNSA=" + hexMask(64, setOf(41, 78)))
            appendLine("NRMODE=0")
            appendLine("OK")
        }
        val st = QcomMasks.parseState(out)!!
        assertEquals(setOf(3, 8), st.lte)
        assertEquals(setOf(41, 78), st.nrSa)
        assertEquals(setOf(41, 78), st.nrNsa)
    }

    @Test
    fun parseErrors_andMalformedHex_returnNull() {
        assertNull(QcomMasks.parseState("ERR=nas_open"))
        assertNull(QcomMasks.parseHardware("ERR=hardware_query"))
        assertNull(QcomMasks.parseState(stateOutput.replace("LTE=ff3fdfffffe71100", "LTE=zz3fdfffffe71100")))
        val err = QcomMasks.parseCtlOutput("ERR=unsupported_nr\nOK\n")
        assertEquals("unsupported_nr", err["ERR"])
    }
}
