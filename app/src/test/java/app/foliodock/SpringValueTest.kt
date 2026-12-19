package app.foliodock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpringValueTest {

    @Test
    fun snapToSetsValueTargetAndClearsVelocity() {
        val spring = SpringValue(0f)
        spring.target = 100f
        spring.step(0.016f)
        assertTrue(spring.velocity > 0f)

        spring.snapTo(42f)
        assertEquals(42f, spring.value, 0.0001f)
        assertEquals(42f, spring.target, 0.0001f)
        assertEquals(0f, spring.velocity, 0.0001f)
    }

    @Test
    fun convergesToTargetAndStops() {
        val spring = SpringValue(0f, stiffness = 380f, damping = 28f)
        spring.target = 10f

        var moving = true
        var steps = 0
        while (moving && steps < 300) {
            moving = spring.step(0.016f)
            steps++
        }

        assertFalse("Spring should settle within 300 frames", moving)
        assertEquals(10f, spring.value, 0.001f)
        assertEquals(0f, spring.velocity, 0.001f)
    }

    @Test
    fun underdampedSpringOvershootsTarget() {
        val spring = SpringValue(0f, stiffness = 400f, damping = 8f)
        spring.target = 1f

        var maxObserved = 0f
        repeat(120) {
            spring.step(0.016f)
            if (spring.value > maxObserved) maxObserved = spring.value
        }

        assertTrue("Underdamped spring should overshoot 1.0 (max=$maxObserved)", maxObserved > 1.05f)
    }

    @Test
    fun clampsLargeDtSafely() {
        val spring = SpringValue(0f, stiffness = 380f, damping = 28f)
        spring.target = 5f
        spring.step(10f)
        assertTrue("Value should remain finite after huge dt", spring.value.isFinite())
        assertTrue("Velocity should remain finite after huge dt", spring.velocity.isFinite())
    }
}
