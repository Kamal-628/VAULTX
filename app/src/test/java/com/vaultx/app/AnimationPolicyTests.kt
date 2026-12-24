package com.vaultx.app

import com.vaultx.app.ui.CelebrationBurst
import com.vaultx.app.ui.MotionPolicy
import com.vaultx.app.ui.SnowfallModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationPolicyTests {

    @Test
    fun motionPolicyRespectsUserToggleBatterySaverAndReduceMotion() {
        assertTrue(MotionPolicy.shouldRunDecorativeEffects(effectsEnabled = true, batterySaverActive = false, reduceMotion = false))
        assertFalse(MotionPolicy.shouldRunDecorativeEffects(effectsEnabled = false, batterySaverActive = false, reduceMotion = false))
        assertFalse(MotionPolicy.shouldRunDecorativeEffects(effectsEnabled = true, batterySaverActive = true, reduceMotion = false))
        assertFalse(MotionPolicy.shouldRunDecorativeEffects(effectsEnabled = true, batterySaverActive = false, reduceMotion = true))

        assertTrue(MotionPolicy.shouldRunSnowfall(true, true, false, false))
        assertFalse(MotionPolicy.shouldRunSnowfall(true, false, false, false))
        assertFalse(MotionPolicy.shouldRunSnowfall(true, true, true, false))
        assertFalse(MotionPolicy.shouldRunSnowfall(true, true, false, true))

        assertNull(MotionPolicy.disabledReason(true, false, false))
        assertTrue(MotionPolicy.disabledReason(true, true, false)!!.contains("Battery Saver"))
        assertTrue(MotionPolicy.disabledReason(true, false, true)!!.contains("Reduce Motion"))
    }

    @Test
    fun snowfallModelProducesBoundedFlakesWithContinuousDrift() {
        val flakes = SnowfallModel.createFlakes(count = 26, seed = 42)
        assertEquals(26, flakes.size)
        flakes.forEach { f ->
            val (x0, y0) = SnowfallModel.positionAt(f, 0f)
            val (x1, y1) = SnowfallModel.positionAt(f, 2f)
            assertTrue(x0 in -0.02f..1.02f)
            assertTrue(x1 in -0.02f..1.02f)
            assertTrue(y0 in -0.03f..1.03f)
            assertTrue(y1 in -0.03f..1.03f)
        }
    }

    @Test
    fun celebrationBurstCreatesDeterministicParticlesThatExpireCleanly() {
        val particles = CelebrationBurst.createParticles(seed = 12345L)
        assertEquals(54, particles.size)
        assertTrue(particles.all { it.colorIndex in CelebrationBurst.PALETTE.indices })

        // Before start / after end every particle is inactive
        assertTrue(particles.all { CelebrationBurst.sample(it, 0f) == null })
        assertTrue(particles.all { CelebrationBurst.sample(it, 1f) == null })

        // Mid-burst particles are active and bounded
        val activeMid = particles.mapNotNull { CelebrationBurst.sample(it, 0.35f) }
        assertNotNull(activeMid.firstOrNull())
        assertTrue(activeMid.all { (_, _, alpha) -> alpha in 0f..1f })
    }
}
