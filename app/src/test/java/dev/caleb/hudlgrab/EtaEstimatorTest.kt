package dev.caleb.hudlgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EtaEstimatorTest {
    @Test
    fun estimatesFromRate() {
        val e = EtaEstimator(); assertNull(e.add(0, 0)); assertNull(e.add(2_000, 2))
        assertEquals(90_000.0, e.add(10_000, 10)!!.toDouble(), 1_000.0)
    }

    @Test
    fun noProgressIsNull() {
        assertNull(EtaEstimator().apply { add(0, 5); add(10_000, 5) }.add(20_000, 5))
    }

    @Test
    fun formats() {
        assertEquals("~3 min left", formatEta(170_000)); assertEquals("~45 s left", formatEta(45_000)); assertEquals("~1 h 05 min left", formatEta(3_900_000))
    }
}
