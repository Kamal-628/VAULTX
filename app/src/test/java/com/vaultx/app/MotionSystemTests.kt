package com.vaultx.app

import com.vaultx.app.ui.VaultXMotion
import com.vaultx.app.ui.VaultXMotionSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSystemTests {
    @Test
    fun motionTokensAndSpecsStayConsistentAndBounded() {
        assertTrue(VaultXMotion.PRESS_MS in 100..160)
        assertTrue(VaultXMotion.SMALL_MS in 160..220)
        assertTrue(VaultXMotion.SCREEN_MS in 180..260)
        assertTrue(VaultXMotionSpecs.EXIT_MS < VaultXMotion.SCREEN_MS)
        assertTrue(VaultXMotionSpecs.SHIMMER_MS in 900..1800)
    }

    @Test
    fun staggerDelayIsZeroWhenReduceMotionEnabledAndCappedForDeepLists() {
        assertEquals(0, VaultXMotionSpecs.staggerDelayMs(0, reduceMotion = false))
        assertEquals(0, VaultXMotionSpecs.staggerDelayMs(5, reduceMotion = true))
        assertEquals(VaultXMotionSpecs.STAGGER_STEP_MS * 2, VaultXMotionSpecs.staggerDelayMs(2, reduceMotion = false))
        val capped = VaultXMotionSpecs.MAX_STAGGER_INDEX * VaultXMotionSpecs.STAGGER_STEP_MS
        assertEquals(capped, VaultXMotionSpecs.staggerDelayMs(50, reduceMotion = false))
    }

    @Test
    fun navigationDirectionAndAmbientMotionRespectState() {
        assertEquals(1, VaultXMotionSpecs.navigationDirection(0, 2))
        assertEquals(-1, VaultXMotionSpecs.navigationDirection(3, 1))
        assertEquals(0, VaultXMotionSpecs.navigationDirection(2, 2))

        assertTrue(VaultXMotionSpecs.shouldAnimateAmbientMotion(reduceMotion = false, batterySaverActive = false))
        assertFalse(VaultXMotionSpecs.shouldAnimateAmbientMotion(reduceMotion = true, batterySaverActive = false))
        assertFalse(VaultXMotionSpecs.shouldAnimateAmbientMotion(reduceMotion = false, batterySaverActive = true))
    }
}
