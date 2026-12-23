package cr.pulso.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackProcessorTest {

    private val metersPerDegreeLat = 111_195.0
    private val startLat = 10.0
    private val startLon = 0.0

    private fun latAt(meters: Double): Double = startLat + meters / metersPerDegreeLat

    private fun processor() = TrackProcessor()

    @Test
    fun rejectsFixWithAccuracyOver30Meters() {
        val p = processor()
        val outcome = p.addFix(0L, startLat, startLon, 31f)

        assertFalse(outcome.accepted)
        assertEquals(0.0, outcome.distanceDeltaMeters, 1e-6)
        assertEquals(0.0, outcome.totalDistanceMeters, 1e-6)
        assertNull(outcome.smoothedPaceSecPerKm)
        assertFalse(p.hasFix)
        assertEquals(0.0, p.totalDistanceMeters, 1e-6)
    }

    @Test
    fun rejectsNonFiniteCoordinates() {
        val p = processor()
        val outcome = p.addFix(0L, Double.NaN, startLon, 5f)

        assertFalse(outcome.accepted)
        assertFalse(p.hasFix)
    }

    @Test
    fun acceptsValidFixesAtThreeMetersPerSecondAndAccumulates() {
        val p = processor()
        assertTrue(p.addFix(0L, latAt(0.0), startLon, 10f).accepted)

        for (second in 1..3) {
            val outcome = p.addFix(second * 1_000L, latAt(3.0 * second), startLon, 10f)
            assertTrue(outcome.accepted)
            assertEquals(3.0, outcome.distanceDeltaMeters, 0.1)
            assertEquals(3.0 * second, outcome.totalDistanceMeters, 0.1)
        }
        assertTrue(p.hasFix)
        assertEquals(9.0, p.totalDistanceMeters, 0.1)
    }

    @Test
    fun rejectsJumpImplyingMoreThan12MetersPerSecondAndKeepsAnchor() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)

        val jump = p.addFix(1_000L, latAt(20.0), startLon, 10f)
        assertFalse(jump.accepted)
        assertEquals(0.0, jump.distanceDeltaMeters, 1e-6)
        assertEquals(0.0, jump.totalDistanceMeters, 1e-6)

        val next = p.addFix(2_000L, latAt(6.0), startLon, 10f)
        assertTrue(next.accepted)
        assertEquals(6.0, next.distanceDeltaMeters, 0.1)
        assertEquals(6.0, next.totalDistanceMeters, 0.1)
    }

    @Test
    fun gapOver20SecondsReanchorsWithoutAddingDistance() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)

        val gap = p.addFix(21_000L, latAt(63.0), startLon, 10f)
        assertTrue(gap.accepted)
        assertEquals(0.0, gap.distanceDeltaMeters, 1e-6)
        assertEquals(0.0, gap.totalDistanceMeters, 1e-6)
        assertNull(gap.smoothedPaceSecPerKm)
        assertNull(p.smoothedPace(21_000L))

        val next = p.addFix(22_000L, latAt(66.0), startLon, 10f)
        assertTrue(next.accepted)
        assertEquals(3.0, next.distanceDeltaMeters, 0.1)
        assertEquals(3.0, next.totalDistanceMeters, 0.1)
        assertNull(p.smoothedPace(22_000L))
    }

    @Test
    fun smoothedPaceAtThreeMetersPerSecondIs333After8SecondsAndNullBefore() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)
        for (second in 1..7) {
            val outcome = p.addFix(second * 1_000L, latAt(3.0 * second), startLon, 10f)
            assertNull(outcome.smoothedPaceSecPerKm)
            assertNull(p.smoothedPace(second * 1_000L))
        }

        val outcome = p.addFix(8_000L, latAt(24.0), startLon, 10f)
        assertTrue(outcome.accepted)
        assertEquals(333, outcome.smoothedPaceSecPerKm)
        assertEquals(333, p.smoothedPace(8_000L))
    }

    @Test
    fun smoothedPaceRequiresAtLeast20MetersInWindow() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)
        p.addFix(8_000L, latAt(8.0), startLon, 10f)

        assertNull(p.smoothedPace(8_000L))
    }

    @Test
    fun twentySecondsAtThreeMetersPerSecondShows333() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)
        for (second in 1..20) {
            p.addFix(second * 1_000L, latAt(3.0 * second), startLon, 10f)
        }

        assertEquals(333, p.smoothedPace(20_000L))
    }

    @Test
    fun twentySecondsAtTwoAndAHalfMetersPerSecondShows400() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)
        for (second in 1..20) {
            p.addFix(second * 1_000L, latAt(2.5 * second), startLon, 10f)
        }

        assertEquals(400, p.smoothedPace(20_000L))
    }

    @Test
    fun staleFixReturnsNullPaceInCallAndOutcome() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)
        for (second in 1..8) {
            p.addFix(second * 1_000L, latAt(3.0 * second), startLon, 10f)
        }
        assertEquals(333, p.smoothedPace(8_000L))
        assertEquals(333, p.smoothedPace(13_000L))
        assertNull(p.smoothedPace(13_001L))

        val stale = p.addFix(14_001L, latAt(30.3), startLon, 50f)
        assertFalse(stale.accepted)
        assertNull(stale.smoothedPaceSecPerKm)
        assertNull(p.smoothedPace(14_001L))
    }

    @Test
    fun resetAnchorClearsAnchorAndWindowButKeepsDistance() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)
        for (second in 1..8) {
            p.addFix(second * 1_000L, latAt(3.0 * second), startLon, 10f)
        }
        val distanceBeforePause = p.totalDistanceMeters
        assertEquals(24.0, distanceBeforePause, 0.1)

        p.resetAnchor()
        assertFalse(p.hasFix)
        assertEquals(distanceBeforePause, p.totalDistanceMeters, 1e-6)
        assertNull(p.smoothedPace(9_000L))

        val reanchor = p.addFix(20_000L, latAt(100.0), startLon, 10f)
        assertTrue(reanchor.accepted)
        assertEquals(0.0, reanchor.distanceDeltaMeters, 1e-6)
        assertEquals(distanceBeforePause, reanchor.totalDistanceMeters, 1e-6)
        assertNull(reanchor.smoothedPaceSecPerKm)

        for (second in 1..7) {
            p.addFix(20_000L + second * 1_000L, latAt(100.0 + 3.0 * second), startLon, 10f)
        }
        assertNull(p.smoothedPace(27_000L))

        val fullWindow = p.addFix(28_000L, latAt(124.0), startLon, 10f)
        assertEquals(333, fullWindow.smoothedPaceSecPerKm)
    }

    @Test
    fun resetClearsDistanceAndFix() {
        val p = processor()
        p.addFix(0L, latAt(0.0), startLon, 10f)
        p.addFix(1_000L, latAt(3.0), startLon, 10f)
        assertTrue(p.totalDistanceMeters > 0.0)

        p.reset()

        assertEquals(0.0, p.totalDistanceMeters, 1e-6)
        assertFalse(p.hasFix)
        assertNull(p.smoothedPace(1_000L))

        val first = p.addFix(5_000L, latAt(50.0), startLon, 10f)
        assertTrue(first.accepted)
        assertEquals(0.0, first.distanceDeltaMeters, 1e-6)
        assertEquals(0.0, first.totalDistanceMeters, 1e-6)
    }

    /**
     * Shape of a real recording: steady ~3.4 m/s, then the position slides forward at ~5 m/s for
     * about ten seconds while it settles.
     */
    private fun paceDuringPositionSlide(withSpeed: Boolean): List<Int> {
        val p = processor()
        var meters = 0.0
        val paces = mutableListOf<Int>()
        for (second in 0..60) {
            if (second > 0) meters += if (second in 31..40) 5.0 else 3.4
            val outcome = p.addFix(
                second * 1_000L,
                latAt(meters),
                startLon,
                4f,
                speedMps = if (withSpeed) 3.4f else null,
                speedAccuracyMps = if (withSpeed) 0.3f else null,
            )
            if (second >= 20) paces += outcome.smoothedPaceSecPerKm!!
        }
        return paces
    }

    @Test
    fun receiverSpeedKeepsPaceSteadyWhilePositionSlides() {
        // Without receiver speed the slide shows up as a sprint (the reported bug)...
        assertTrue(paceDuringPositionSlide(withSpeed = false).min() < 235)
        // ...with it, the pace stays at the real 4:54 /km.
        assertTrue(paceDuringPositionSlide(withSpeed = true).all { it in 293..295 })
    }

    @Test
    fun receiverSpeedDoesNotAlterDistance() {
        val p = processor()
        for (second in 0..20) {
            p.addFix(second * 1_000L, latAt(3.0 * second), startLon, 4f, 9f, 0.3f)
        }
        assertEquals(60.0, p.totalDistanceMeters, 0.1)
    }

    @Test
    fun unreliableReceiverSpeedFallsBackToPositions() {
        val p = processor()
        for (second in 0..20) {
            p.addFix(second * 1_000L, latAt(4.0 * second), startLon, 4f, 9f, 5f)
        }
        assertEquals(250, p.smoothedPace(20_000L))
    }

    @Test
    fun standingStillShowsNoPaceEvenWithReceiverSpeed() {
        val p = processor()
        for (second in 0..20) {
            p.addFix(second * 1_000L, latAt(0.0), startLon, 4f, 0.1f, 0.3f)
        }
        assertNull(p.smoothedPace(20_000L))
    }

    @Test
    fun resetAnchorDiscardsOldReceiverSpeeds() {
        val p = processor()
        for (second in 0..20) {
            p.addFix(second * 1_000L, latAt(4.0 * second), startLon, 4f, 4f, 0.3f)
        }
        p.resetAnchor()
        p.addFix(21_000L, latAt(84.0), startLon, 4f, 4f, 0.3f)
        assertNull(p.smoothedPace(21_000L))
    }
}
