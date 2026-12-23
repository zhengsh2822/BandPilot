package io.bandpilot.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockStateSyncTest {

    @Test
    fun target_restoresBandLockedWhenReadRestricted() {
        val restricted: Pair<Set<Int>, Set<Int>> = setOf(3, 8) to setOf(78)
        assertEquals(LockSyncTarget.BAND_LOCKED, LockStateSync.target("AUTO", restricted))
        assertEquals(LockSyncTarget.BAND_LOCKED, LockStateSync.target("BAND_LOCKED", restricted))
        assertEquals(LockSyncTarget.BAND_LOCKED, LockStateSync.target("FAILED_RESTORED", restricted))
    }

    @Test
    fun target_keepsBusyOrUnreadableStates() {
        val restricted: Pair<Set<Int>, Set<Int>> = emptySet<Int>() to setOf(78)
        assertEquals(LockSyncTarget.KEEP, LockStateSync.target("LOCKING", restricted))
        assertEquals(LockSyncTarget.KEEP, LockStateSync.target("RESTORING", restricted))
        assertEquals(LockSyncTarget.KEEP, LockStateSync.target("BAND_LOCKED", null))
        assertEquals(LockSyncTarget.KEEP, LockStateSync.target("AUTO", null))
        assertEquals(LockSyncTarget.KEEP, LockStateSync.target("MODE_LOCKED", emptySet<Int>() to emptySet()))
    }

    @Test
    fun target_switchesToAutoOnlyWhenBaselineIsUnrestricted() {
        val none = emptySet<Int>() to emptySet<Int>()
        assertEquals(LockSyncTarget.AUTO, LockStateSync.target("BAND_LOCKED", none))
        assertEquals(LockSyncTarget.KEEP, LockStateSync.target("AUTO", none))
        // 只限制单制式也算被锁定
        assertEquals(LockSyncTarget.BAND_LOCKED, LockStateSync.target("AUTO", setOf(3) to emptySet()))
    }

    @Test
    fun interruptedSweepRestore_requiresNarrowedMask() {
        val restricted = setOf(1) to setOf(41)
        val none = emptySet<Int>() to emptySet<Int>()
        assertTrue(LockStateSync.interruptedSweepNeedsRestore(true, restricted))
        assertFalse(LockStateSync.interruptedSweepNeedsRestore(false, restricted))
        assertFalse(LockStateSync.interruptedSweepNeedsRestore(true, none))
        assertFalse(LockStateSync.interruptedSweepNeedsRestore(true, null))
    }

    @Test
    fun qcomRestrictedBands_distinguishesHardwareFullFromLocked() {
        val hwLte = setOf(1, 3, 8, 41)
        val hwNr = setOf(1, 41, 78)
        fun state(lte: Set<Int>, nrSa: Set<Int>, nrNsa: Set<Int> = nrSa) =
            QcomMasks.State(0x5c, byteArrayOf(), lte, lte, nrSa, nrNsa, 0)

        assertEquals(
            emptySet<Int>() to emptySet<Int>(),
            QcomMasks.restrictedBands(state(hwLte, hwNr), hwLte, hwNr),
        )
        assertEquals(
            setOf(3, 8) to setOf(78),
            QcomMasks.restrictedBands(state(setOf(3, 8), setOf(78)), hwLte, hwNr),
        )
        // 仅锁 NR：LTE 未限制返回空，NR 返回限制集合
        assertEquals(
            emptySet<Int>() to setOf(41),
            QcomMasks.restrictedBands(state(hwLte, setOf(41)), hwLte, hwNr),
        )
        assertNull(QcomMasks.restrictedBands(state(hwLte, hwNr), emptySet(), hwNr))
    }

    @Test
    fun qcomRestrictedBands_usesExtendedLteWhenHardwareHasHighBands() {
        val hwLte = setOf(3, 66)
        val eff = setOf(3, 66)
        val st = QcomMasks.State(0x5c, byteArrayOf(), setOf(3), eff, hwLteOfNr(), hwLteOfNr(), 0)
        assertEquals(emptySet<Int>() to emptySet<Int>(), QcomMasks.restrictedBands(st, hwLte, hwLteOfNr()))
    }

    private fun hwLteOfNr(): Set<Int> = setOf(1, 78)
}
