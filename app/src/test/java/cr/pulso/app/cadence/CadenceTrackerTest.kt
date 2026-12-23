package cr.pulso.app.cadence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CadenceTrackerTest {

    /** Adds steps every [intervalMs] in [fromMs]..[toMs] and returns the last step time. */
    private fun CadenceTracker.walk(fromMs: Long, toMs: Long, intervalMs: Long): Long {
        var t = fromMs
        while (t + intervalMs <= toMs) {
            addStep(t)
            t += intervalMs
        }
        addStep(t)
        return t
    }

    @Test
    fun steadyStepsGiveStepsPerMinute() {
        val tracker = CadenceTracker()
        val last = tracker.walk(0, 20_000, 60_000L / 150)
        assertEquals(150, tracker.cadenceAt(last))
    }

    @Test
    fun needsAFewSecondsOfStepsBeforeReporting() {
        val tracker = CadenceTracker()
        val last = tracker.walk(0, 2_000, 350)
        assertNull(tracker.cadenceAt(last))
    }

    @Test
    fun cadenceDisappearsWhenTheRunnerStops() {
        val tracker = CadenceTracker()
        val last = tracker.walk(0, 15_000, 350)
        assertEquals(171, tracker.cadenceAt(last + 5_000))
        assertNull(tracker.cadenceAt(last + 5_001))
    }

    @Test
    fun aStopDoesNotDiluteTheNextCadence() {
        val tracker = CadenceTracker()
        val last = tracker.walk(0, 15_000, 350)
        val resumed = tracker.walk(last + 4_000, last + 9_000, 400)
        assertEquals(150, tracker.cadenceAt(resumed))
    }

    @Test
    fun followsAChangeOfCadenceWithinTheWindow() {
        val tracker = CadenceTracker()
        val last = tracker.walk(0, 20_000, 400)
        val faster = tracker.walk(last + 300, last + 11_000, 300)
        assertEquals(200, tracker.cadenceAt(faster))
    }

    @Test
    fun ignoresRepeatedTimestampsAndImplausibleRates() {
        val tracker = CadenceTracker()
        repeat(20) { tracker.addStep(1_000) }
        assertNull(tracker.cadenceAt(1_000))
        tracker.reset()
        val last = tracker.walk(0, 10_000, 100)
        assertNull(tracker.cadenceAt(last))
    }

    @Test
    fun totalsAreWeightedByTime() {
        val totals = CadenceTotals().plus(180, 3_000).plus(160, 1_000)
        assertEquals(175, totals.averageSpm)
        assertNull(CadenceTotals().averageSpm)
    }
}
