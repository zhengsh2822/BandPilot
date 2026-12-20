package io.bandpilot.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Quectel 回读解析的纯 JVM 测试（不依赖 Android 运行时）。 */
class AtParseTest {

    @Test
    fun parsesLteBandList() {
        val r = "+QNWPREFCFG: \"lte_band\",3:41\r\n\r\nOK\r\n"
        assertEquals(setOf(3, 41), AtBackend.parseBandSet(r, "lte_band"))
    }

    @Test
    fun parsesZeroAsEmptySet() {
        val r = "+QNWPREFCFG: \"nr5g_band\",0\r\n\r\nOK\r\n"
        assertEquals(emptySet<Int>(), AtBackend.parseBandSet(r, "nr5g_band"))
    }

    @Test
    fun nsaLineDoesNotShadowNrQuery() {
        // 回显里同时包含 nsa_nr5g_band 与 nr5g_band 时，必须精确命中 "nr5g_band"
        val r = "+QNWPREFCFG: \"nsa_nr5g_band\",78\r\n+QNWPREFCFG: \"nr5g_band\",41:79\r\n\r\nOK\r\n"
        assertEquals(setOf(41, 79), AtBackend.parseBandSet(r, "nr5g_band"))
    }

    @Test
    fun quotedOrSpacedFormatsStillParse() {
        assertEquals(setOf(1, 3, 8), AtBackend.parseBandSet("+QNWPREFCFG: \"lte_band\", 1:3:8", "lte_band"))
    }

    @Test
    fun garbageReturnsNull() {
        assertNull(AtBackend.parseBandSet("", "lte_band"))
        assertNull(AtBackend.parseBandSet("ERROR\r\n", "lte_band"))
        assertNull(AtBackend.parseBandSet("+QNWPREFCFG: \"lte_band\",\r\n", "lte_band"))
    }

    @Test
    fun parsesHuaweiSyscfgexLteMask() {
        val resp = "^SYSCFGEX: \"03\",3FFFFFFF,1,2,800C5,,\r\nOK\r\n"
        val got = AtProtocol.parseSyscfgexLteMask(resp)
        assertEquals(setOf(1, 3, 7, 8, 20), got)
    }

    @Test
    fun parsesUnisocSplbandReadback() {
        assertEquals(512 to 272, AtProtocol.parseSplband("+SPLBAND: 512,0,272,0\r\nOK\r\n"))
        assertEquals(null, AtProtocol.parseSplband("ERROR"))
    }

    @Test
    fun unisocMasks_followPublicBitmaps() {
        // 文档示例：LTE B1+B3 → FDD 低段掩码 5；B41 → TDD 掩码 256；NR N1+N78 → (fdd 1, tdd 256)
        val lte = UnisocMasks.lte(setOf(1, 3))
        assertEquals(Triple(0, 5, 0), lte)
        val lte41 = UnisocMasks.lte(setOf(41))
        assertEquals(Triple(256, 0, 0), lte41)
        val nr = UnisocMasks.nr(setOf(1, 78))
        assertEquals(1 to 256, nr)
        val nr2 = UnisocMasks.nr(setOf(41, 78, 79))
        assertEquals(0 to 784, nr2)
        // 未收录频段应拒绝（返回 null），不盲写
        assertEquals(null, UnisocMasks.nr(setOf(66)))
        val back = UnisocMasks.nrBandsFromMasks(512, 272)
        assertEquals(setOf(28), back.first)
        assertEquals(setOf(41, 78), back.second)  // 272 = 256(N78) + 16(N41)
    }

    @Test
    fun cleanAtLines_stripsEchoAndStatus() {
        val raw = "AT+QENG=\"servingcell\"\r\n+QENG: \"servingcell\",\"LTE\"\r\n\r\nOK\r\n"
        assertEquals(listOf("+QENG: \"servingcell\",\"LTE\""), AtProtocol.cleanAtLines(raw))
    }

    @Test
    fun describeState_marksAutoEmptyAndUnknown() {
        assertEquals("LTE B3/B41 · NR n28/n41", AtProtocol.describeState(setOf(3, 41), setOf(41, 28)))
        assertEquals("LTE 自动(全频段) · NR 自动(全频段)", AtProtocol.describeState(emptySet(), emptySet()))
        assertEquals("LTE 未知 · NR n41", AtProtocol.describeState(null, setOf(41)))
        assertEquals("未读到任何一项时返回空串", "", AtProtocol.describeState(null, null))
    }

    @Test
    fun atPortDiscovery_parsesDevPathsAndFiltersNoise() {
        val raw = "ls: /dev/at*: No such file or directory\n" +
            "/dev/smd7\n" +
            "  /dev/ttyHS0  \n" +
            "/dev/ttyC0\n" +
            "/dev/smd7\n" +
            "not-a-path\n" +
            "/dev/../etc/passwd\n" +
            "/dev/serial/by-id/usb-Quectel_EC25-if00-port0\n"
        val got = AtPortDiscovery.parse(raw)
        assertEquals(
            listOf(
                "/dev/smd7",
                "/dev/ttyHS0",
                "/dev/ttyC0",
                "/dev/serial/by-id/usb-Quectel_EC25-if00-port0",
            ),
            got,
        )
    }

    @Test
    fun atPortDiscovery_marksLikelyModemPorts() {
        assertEquals(true, AtPortDiscovery.isLikelyAtNode("/dev/smd7"))
        assertEquals(true, AtPortDiscovery.isLikelyAtNode("/dev/ttyHS1"))
        assertEquals(true, AtPortDiscovery.isLikelyAtNode("/dev/ccci_uart1"))
        assertEquals(true, AtPortDiscovery.isLikelyAtNode("/dev/serial/by-path/pci-0000:00:14.0-usb-0:1:1.0-port0"))
        assertEquals(true, AtPortDiscovery.isLikelyAtNode("/dev/radio/pttycmd1"))
        assertEquals(true, AtPortDiscovery.isLikelyAtNode("/dev/radio/atci1"))
        assertEquals(false, AtPortDiscovery.isLikelyAtNode("/dev/ttyS0"))
        assertEquals(false, AtPortDiscovery.isLikelyAtNode("/dev/null"))
    }

    @Test
    fun mtk_parsesEpbseReadback() {
        val resp = "+EPBSE: 138,185,168165597,33762,2,0,0,0,0,0\r\n\r\nOK\r\n"
        assertEquals(
            listOf(138L, 185L, 168165597L, 33762L, 2L, 0L, 0L, 0L, 0L, 0L),
            MtkMasks.parseEpbse(resp),
        )
        assertNull(MtkMasks.parseEpbse("ERROR"))
        assertNull(MtkMasks.parseEpbse(""))
        assertNull(MtkMasks.parseEpbse("+EPBSE: 1,2\r\nOK"))
    }

    @Test
    fun mtk_parsesEpbsehReadbackAndConvertsBands() {
        val resp = "+EPBSEH: \"0000008a\",\"000000b9\",\"0A0600DD000083E200000002\"," +
            "\"0A0000D5000081A000003002\",\"\"\r\nOK\r\n"
        val h = MtkMasks.parseEpbseh(resp)!!
        assertEquals(0x8aL, h.gsm)
        assertEquals(0xb9L, h.umts)
        assertEquals(listOf(0x0A0600DDL, 0x83E2L, 2L), h.lteChunks)
        assertEquals(listOf(0x0A0000D5L, 0x81A0L, 0x3002L), h.nrChunks)
        // 区块 0 的 0x0A0000D5：bits 0,2,4,6,7,25,27 → n1/n3/n5/n7/n8/n26/n28
        assertEquals(setOf(1, 3, 5, 7, 8, 26, 28), MtkMasks.bandsFromChunks(listOf(0x0A0000D5L)))
        // 反向编码：只留 n41（区块1 bit8）+ n78（区块2 bit13）
        val chunks = MtkMasks.chunksForBands(setOf(41, 78), 3)!!
        assertEquals(listOf(0L, 1L shl 8, 1L shl 13), chunks)
        assertEquals(setOf(41, 78), MtkMasks.bandsFromChunks(chunks))
        assertNull(MtkMasks.chunksForBands(setOf(0), 1))
        assertNull(MtkMasks.chunksForBands(setOf(600), 1))
        assertNull(MtkMasks.parseEpbseh("+EPBSEH: \"0000008a\",\"000000b9\",\"ZZZZ\",\"\"\r\nOK"))
    }

    @Test
    fun mtk_buildsEpbsehAndEpbseCommands() {
        val bseh = MtkMasks.epbsehCommand(
            0x8aL, 0xb9L,
            listOf(0x0A0600DDL, 0x83E2L, 2L),
            listOf(0x0A0000D5L, 0x81A0L, 0x3002L),
        )
        assertEquals(
            "AT+EPBSEH=\"0000008a\",\"000000b9\",\"0a0600dd000083e200000002\",\"0a0000d5000081a000003002\"",
            bseh,
        )
        // LTE 区块不足 3 个时补 0
        assertEquals(
            "AT+EPBSEH=\"000000ff\",\"0000ffff\",\"000000010000000000000000\",\"00000002\"",
            MtkMasks.epbsehCommand(255L, 65535L, listOf(1L), listOf(2L)),
        )
        assertEquals(
            "AT+EPBSE=138,185,168165597,33762,2,0",
            MtkMasks.epbseCommand(138L, 185L, listOf(168165597L, 33762L, 2L, 0L)),
        )
    }

    @Test
    fun isSyscfgexAuto_detectsAutoModeAndRejectsOthers() {
        assertEquals(true, AtProtocol.isSyscfgexAuto("^SYSCFGEX: \"00\",3FFFFFFF,1,2,7FFFFFFFFFFFFFFF,,\r\nOK\r\n"))
        assertEquals(false, AtProtocol.isSyscfgexAuto("^SYSCFGEX: \"03\",3FFFFFFF,1,2,800C5,,\r\nOK\r\n"))
        assertEquals(null, AtProtocol.isSyscfgexAuto("ERROR"))
        assertEquals(null, AtProtocol.isSyscfgexAuto(""))
    }
}
