package com.kai.keyboard

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Снегопад «Зимнего оформления»: снежинки остаются в пределах области и возвращаются наверх. */
class SnowTest {

    private fun snow() = Snow(rnd = Random(42)).also { it.resize(1080f, 900f, 3f) }

    @Test
    fun startsInsideArea() {
        val s = snow()
        for (i in 0 until s.count) {
            assertTrue(s.x[i] in 0f..1080f)
            assertTrue(s.y[i] in 0f..900f)
        }
    }

    @Test
    fun fallsDown() {
        val s = snow()
        val before = s.y.copyOf()
        s.step(0.05f)
        var moved = 0
        for (i in 0 until s.count) if (s.y[i] > before[i]) moved++
        assertTrue(moved > s.count / 2)
    }

    @Test
    fun respawnsOnTopAndStaysInBounds() {
        val s = snow()
        repeat(2000) { s.step(0.016f) }
        for (i in 0 until s.count) {
            assertTrue(s.y[i] - s.radius[i] <= 900f)
            assertTrue(s.x[i] >= -s.radius[i] && s.x[i] <= 1080f + s.radius[i])
        }
    }

    @Test
    fun hugeTimeJumpIsClamped() {
        val a = snow()
        val b = snow()
        a.step(100f)
        b.step(0.1f)
        for (i in 0 until a.count) assertEquals(b.y[i], a.y[i], 0.001f)
    }

    @Test
    fun noStepBeforeResize() {
        val s = Snow(rnd = Random(1))
        s.step(0.1f)
        assertEquals(0f, s.width, 0f)
    }
}
