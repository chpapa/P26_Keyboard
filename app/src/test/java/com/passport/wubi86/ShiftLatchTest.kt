package com.passport.wubi86

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShiftLatchTest {
    @Test
    fun oneTapShiftsExactlyOneLetter() {
        val shift = ShiftLatch()
        assertFalse(shift.consume())
        shift.tap(1_000)
        assertEquals(ShiftLatch.State.ONCE, shift.state)
        assertTrue(shift.consume())
        assertEquals(ShiftLatch.State.OFF, shift.state)
        assertFalse(shift.consume())
    }

    @Test
    fun aSecondTapWithinTheDoubleTapTimeLocks() {
        val shift = ShiftLatch()
        shift.tap(1_000)
        shift.tap(1_000 + ShiftLatch.DOUBLE_TAP_MS)
        assertEquals(ShiftLatch.State.LOCK, shift.state)
        repeat(3) { assertTrue(shift.consume()) }
        assertEquals(ShiftLatch.State.LOCK, shift.state)
        shift.tap(5_000)
        assertEquals(ShiftLatch.State.OFF, shift.state)
    }

    @Test
    fun aSlowSecondTapTurnsShiftOff() {
        val shift = ShiftLatch()
        shift.tap(1_000)
        shift.tap(1_001 + ShiftLatch.DOUBLE_TAP_MS)
        assertEquals(ShiftLatch.State.OFF, shift.state)
        // The next tap starts again: it is not a double tap with the one before.
        shift.tap(1_002 + ShiftLatch.DOUBLE_TAP_MS)
        assertEquals(ShiftLatch.State.ONCE, shift.state)
    }

    @Test
    fun tappingStraightAfterUnlockingDoesNotLockAgain() {
        val shift = ShiftLatch()
        shift.tap(1_000)
        shift.tap(1_100)
        shift.tap(1_200)
        assertEquals(ShiftLatch.State.OFF, shift.state)
        shift.tap(1_300)
        assertEquals(ShiftLatch.State.ONCE, shift.state)
    }

    @Test
    fun leavingTheFieldDropsAOneShotButKeepsALock() {
        val shift = ShiftLatch()
        shift.tap(1_000)
        shift.clearOneShot()
        assertEquals(ShiftLatch.State.OFF, shift.state)
        shift.tap(2_000)
        shift.tap(2_100)
        shift.clearOneShot()
        assertEquals(ShiftLatch.State.LOCK, shift.state)
    }

    @Test
    fun aOneShotThatSelectedTextDoesNotCapitalizeTheNextLetter() {
        val shift = ShiftLatch()
        shift.tap(1_000)
        shift.usedForSelection()
        assertEquals(ShiftLatch.State.ONCE, shift.state)
        assertFalse(shift.consume())
        assertEquals(ShiftLatch.State.OFF, shift.state)
        shift.tap(2_000)
        assertTrue(shift.consume())
    }

    @Test
    fun aLockThatSelectedTextStillCapitalizes() {
        val shift = ShiftLatch()
        shift.tap(1_000)
        shift.tap(1_100)
        shift.usedForSelection()
        assertTrue(shift.consume())
        assertEquals(ShiftLatch.State.LOCK, shift.state)
    }
}
