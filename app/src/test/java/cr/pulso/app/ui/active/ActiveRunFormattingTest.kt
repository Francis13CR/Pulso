package cr.pulso.app.ui.active

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveRunFormattingTest {

    @Test
    fun hrGoalStatusClassifiesRawBpm() {
        assertEquals("—", hrGoalStatus(null, 140, 152).label)
        assertFalse(hrGoalStatus(null, 140, 152).hasData)

        val low = hrGoalStatus(139, 140, 152)
        assertEquals("Bajo", low.label)
        assertFalse(low.inRange)

        val inside = hrGoalStatus(140, 140, 152)
        assertEquals("Dentro", inside.label)
        assertTrue(inside.inRange)
        assertTrue(hrGoalStatus(152, 140, 152).inRange)

        val high = hrGoalStatus(153, 140, 152)
        assertEquals("Alto", high.label)
        assertFalse(high.inRange)
    }

    @Test
    fun paceGoalStatusClassifiesFasterAndSlowerPace() {
        // 5:50 = 350 s/km, 6:05 = 365 s/km
        assertEquals("—", paceGoalStatus(null, 350, 365).label)
        assertEquals("—", paceGoalStatus(0, 350, 365).label)

        val tooFast = paceGoalStatus(349, 350, 365)
        assertEquals("Rápido", tooFast.label)
        assertFalse(tooFast.inRange)

        val inside = paceGoalStatus(350, 350, 365)
        assertEquals("Dentro", inside.label)
        assertTrue(inside.inRange)
        assertTrue(paceGoalStatus(365, 350, 365).inRange)

        val tooSlow = paceGoalStatus(366, 350, 365)
        assertEquals("Lento", tooSlow.label)
        assertFalse(tooSlow.inRange)
    }

    @Test
    fun remainingDistanceUsesMetersBelowOneKilometerAndKmAbove() {
        assertEquals("—", formatRemainingDistance(null))
        assertEquals("—", formatRemainingDistance(Double.NaN))
        assertEquals("0 m", formatRemainingDistance(-5.0))
        assertEquals("120 m", formatRemainingDistance(120.0))
        // Fractional meters round up so a pending step never shows "0 m".
        assertEquals("121 m", formatRemainingDistance(120.4))
        assertEquals("1,25 km", formatRemainingDistance(1250.0))
        assertEquals("2,00 km", formatRemainingDistance(2000.0))
    }

    @Test
    fun actionDebounceIgnoresRepeatedTapInsideWindow() {
        assertTrue(canSendAction(lastSentAtMs = null, nowMs = 1_000, windowMs = 600))
        assertFalse(canSendAction(lastSentAtMs = 1_000, nowMs = 1_599, windowMs = 600))
        assertTrue(canSendAction(lastSentAtMs = 1_000, nowMs = 1_600, windowMs = 600))
    }
}
