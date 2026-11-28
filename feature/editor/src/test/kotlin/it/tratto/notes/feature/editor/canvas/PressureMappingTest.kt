package it.tratto.notes.feature.editor.canvas

import it.tratto.notes.core.data.PressureCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PressureMappingTest {
    @Test
    fun softCurve_thickensLightTouches_hardThinsThem() {
        val soft = PressureMapping(PressureCurve.SOFT.exponent)
        val hard = PressureMapping(PressureCurve.HARD.exponent)
        assertTrue(soft.map(0.3f) > 0.3f)
        assertTrue(hard.map(0.3f) < 0.3f)
        assertEquals(1f, soft.map(1f), 1e-6f)
    }

    @Test
    fun unmap_restoresTheRawPressure() {
        val hard = PressureMapping(PressureCurve.HARD.exponent)
        listOf(0.05f, 0.4f, 0.9f).forEach { assertEquals(it, hard.unmap(hard.map(it)), 1e-4f) }
        assertEquals(0.4f, PressureMapping(1f).map(0.4f), 0f)
    }
}
