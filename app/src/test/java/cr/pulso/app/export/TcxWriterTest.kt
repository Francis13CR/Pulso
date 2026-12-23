package cr.pulso.app.export

import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.TrackPointRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.ByteArrayInputStream
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory

class TcxWriterTest {

    private val tcxNs = "http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
    private val tpxNs = "http://www.garmin.com/xmlschemas/ActivityExtension/v2"
    private val startMs = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli()

    private fun summary(
        startedAtMs: Long = startMs,
        distanceMeters: Double = 1234.567,
        avgHr: Int? = 152,
        maxHr: Int? = 178,
    ) = SessionSummary(
        sessionId = "session-1",
        mode = SessionMode.FREE,
        title = "Tirada & <test> \"mañana\"",
        startedAtMs = startedAtMs,
        endedAtMs = startedAtMs + 180_000,
        activeTimeMs = 60_000,
        pausedMs = 120_000,
        distanceMeters = distanceMeters,
        avgPaceSecPerKm = 300,
        avgHr = avgHr,
        maxHr = maxHr,
        freeGoals = null,
        steps = emptyList(),
        splits = emptyList(),
        completedAllSteps = false,
        finishedByCompletion = false,
    )

    private fun point(
        timeMs: Long,
        latitude: Double = -34.6037,
        longitude: Double = -58.3816,
        elevationM: Double? = 25.5,
        distanceMeters: Double = 0.0,
        heartRate: Int? = 140,
    ) = TrackPointRecord(
        timeMs = timeMs,
        latitude = latitude,
        longitude = longitude,
        elevationM = elevationM,
        accuracyM = 4.5f,
        distanceMeters = distanceMeters,
        activeTimeMs = 0,
        heartRate = heartRate,
        stepIndex = null,
    )

    private fun parse(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }

    private fun Document.childrenByTag(tag: String): List<Element> =
        documentElement.childrenByTag(tag)

    private fun Element.childrenByTag(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.child(tag: String): Element? =
        (0 until childNodes.length)
            .map { childNodes.item(it) }
            .filterIsInstance<Element>()
            .firstOrNull { it.localName == tag || it.tagName == tag }

    private fun Element.requiredChild(tag: String): Element {
        val child = child(tag)
        assertNotNull("Missing <$tag> in <${tagName}>", child)
        return child!!
    }

    private fun Element.textOf(tag: String): String = requiredChild(tag).textContent

    @Test
    fun treadmillPointsHaveDistanceAndHeartRateButNoPosition() {
        val points = listOf(
            point(timeMs = startMs, distanceMeters = 0.0).copy(latitude = null, longitude = null),
            point(timeMs = startMs + 1_000, distanceMeters = 3.0).copy(latitude = null, longitude = null),
        )
        val doc = parse(TcxWriter.write(summary(), points))
        assertEquals(0, doc.childrenByTag("Position").size)
        val last = doc.childrenByTag("Trackpoint").last()
        assertEquals("3", last.textOf("DistanceMeters"))
        assertEquals("140", last.requiredChild("HeartRateBpm").textOf("Value"))
    }

    @Test
    fun writesRunCadenceAsStridesOfOneFoot() {
        val points = listOf(
            point(timeMs = startMs, distanceMeters = 0.0).copy(cadence = 172),
            point(timeMs = startMs + 1_000, distanceMeters = 3.0).copy(cadence = 175),
            point(timeMs = startMs + 2_000, distanceMeters = 6.0),
        )
        val trackpoints = parse(TcxWriter.write(summary(), points)).childrenByTag("Trackpoint")

        // Without a previous point there is no speed, but cadence is still exported.
        val first = trackpoints[0].childrenByTag("TPX").single()
        assertEquals("86", first.textOf("RunCadence"))
        assertEquals(0, first.childrenByTag("Speed").size)

        // Schema order inside <TPX>: Speed, then RunCadence.
        val second = trackpoints[1].childrenByTag("TPX").single()
        assertTrue(second.textContent.trim().startsWith("3"))
        assertEquals("88", second.textOf("RunCadence"))

        assertEquals(0, trackpoints[2].childrenByTag("RunCadence").size)
    }

    @Test
    fun writesTheEstimatedCaloriesWithinTheSchemaRange() {
        fun calories(kcal: Int?): String =
            parse(TcxWriter.write(summary(), listOf(point(timeMs = startMs)), kcal))
                .childrenByTag("Calories").single().textContent

        assertEquals("373", calories(373))
        assertEquals("0", calories(null))
        assertEquals("0", calories(-5))
        assertEquals("65535", calories(70_000))
    }

    @Test
    fun writesValidTcxWithLapSummaryAndOrderedTrackpoints() {
        val points = listOf(
            point(timeMs = startMs + 1000, latitude = -34.6037, longitude = -58.3816, elevationM = 25.5, distanceMeters = 10.0, heartRate = 140),
            point(timeMs = startMs + 31_000, latitude = -34.6040, longitude = -58.3820, elevationM = 26.25, distanceMeters = 110.5, heartRate = 148),
            point(timeMs = startMs + 61_000, latitude = -34.6051, longitude = -58.3833, elevationM = null, distanceMeters = 210.75, heartRate = 156),
        )

        val doc = parse(TcxWriter.write(summary(), points))
        val root = doc.documentElement
        assertEquals("TrainingCenterDatabase", root.localName)
        assertEquals(tcxNs, root.namespaceURI)

        val activity = root.requiredChild("Activities").requiredChild("Activity")
        assertEquals(tcxNs, activity.namespaceURI)
        assertEquals("Running", activity.getAttribute("Sport"))
        assertEquals("2026-12-18T10:00:00Z", activity.textOf("Id"))

        val lap = activity.requiredChild("Lap")
        assertEquals("2026-12-18T10:00:01Z", lap.getAttribute("StartTime"))
        assertEquals(60.0, lap.textOf("TotalTimeSeconds").toDouble(), 0.001)
        assertEquals(1234.567, lap.textOf("DistanceMeters").toDouble(), 0.001)
        assertEquals("178", lap.requiredChild("MaximumHeartRateBpm").textOf("Value"))
        assertEquals("152", lap.requiredChild("AverageHeartRateBpm").textOf("Value"))
        // TCX v2 schema order inside <Lap>: Calories, AverageHeartRateBpm, MaximumHeartRateBpm.
        // Calories is required by the schema, so it is 0 when there is no estimate.
        val lapChildNames = (0 until lap.childNodes.length)
            .map { lap.childNodes.item(it) }
            .filterIsInstance<Element>()
            .map { it.localName }
        val caloriesIndex = lapChildNames.indexOf("Calories")
        val avgIndex = lapChildNames.indexOf("AverageHeartRateBpm")
        val maxIndex = lapChildNames.indexOf("MaximumHeartRateBpm")
        assertTrue("Calories should be present (order: $lapChildNames)", caloriesIndex >= 0)
        assertEquals("0", lap.requiredChild("Calories").textContent)
        assertTrue("AverageHeartRateBpm should be present", avgIndex >= 0)
        assertTrue("MaximumHeartRateBpm should be present", maxIndex >= 0)
        assertTrue(
            "Calories must precede AverageHeartRateBpm (order: $lapChildNames)",
            caloriesIndex < avgIndex,
        )
        assertTrue(
            "AverageHeartRateBpm must precede MaximumHeartRateBpm (order: $lapChildNames)",
            avgIndex < maxIndex,
        )
        assertEquals("Active", lap.textOf("Intensity"))
        assertEquals("Manual", lap.textOf("TriggerMethod"))

        val track = lap.requiredChild("Track")
        val trackpoints = track.childrenByTag("Trackpoint")
        assertEquals(3, trackpoints.size)

        val expectedTimes = listOf(
            "2026-12-18T10:00:01Z",
            "2026-12-18T10:00:31Z",
            "2026-12-18T10:01:01Z",
        )
        val expectedLats = listOf(-34.6037, -34.6040, -34.6051)
        val expectedLons = listOf(-58.3816, -58.3820, -58.3833)
        val expectedDists = listOf(10.0, 110.5, 210.75)
        val expectedHrs = listOf(140, 148, 156)

        trackpoints.forEachIndexed { i, tp ->
            assertEquals(expectedTimes[i], tp.textOf("Time"))
            assertEquals(tcxNs, tp.requiredChild("Time").namespaceURI)
            val position = tp.requiredChild("Position")
            assertEquals(expectedLats[i], position.textOf("LatitudeDegrees").toDouble(), 1e-6)
            assertEquals(expectedLons[i], position.textOf("LongitudeDegrees").toDouble(), 1e-6)
            assertEquals(expectedDists[i], tp.textOf("DistanceMeters").toDouble(), 0.001)
            assertEquals(expectedHrs[i], tp.requiredChild("HeartRateBpm").textOf("Value").toInt())
        }
        assertEquals("25.5", trackpoints[0].textOf("AltitudeMeters"))
        assertEquals("26.25", trackpoints[1].textOf("AltitudeMeters"))
        assertNull(trackpoints[2].child("AltitudeMeters"))
        assertEquals(tcxNs, trackpoints[0].requiredChild("DistanceMeters").namespaceURI)

        // First point has no previous point, so no speed extension.
        assertNull(trackpoints[0].child("Extensions"))
        // Second point: 100.5 m in 30 s => 3.35 m/s.
        val speed2 = trackpoints[1].requiredChild("Extensions").requiredChild("TPX").requiredChild("Speed")
        assertEquals(tpxNs, speed2.namespaceURI)
        assertEquals(tpxNs, trackpoints[1].requiredChild("Extensions").requiredChild("TPX").namespaceURI)
        assertEquals(3.35, speed2.textContent.toDouble(), 0.001)
        // Third point: 100.25 m in 30 s => 3.341666... m/s.
        val speed3 = trackpoints[2].requiredChild("Extensions").requiredChild("TPX").requiredChild("Speed")
        assertEquals(100.25 / 30.0, speed3.textContent.toDouble(), 0.001)

        // No cadence or running dynamics in the output.
        assertTrue(doc.childrenByTag("Cadence").isEmpty())
        assertTrue(doc.childrenByTag("RunCadence").isEmpty())
    }

    @Test
    fun pauseGapIsIncludedInLapTotalTimeWhileDistanceStaysSummaryValue() {
        val points = listOf(
            point(timeMs = startMs, distanceMeters = 0.0, heartRate = 130),
            point(timeMs = startMs + 60_000, distanceMeters = 200.0, heartRate = 145),
            // 5 minute pause with no trackpoints, distance does not advance.
            point(timeMs = startMs + 360_000, distanceMeters = 200.0, heartRate = 142),
            point(timeMs = startMs + 420_000, distanceMeters = 400.0, heartRate = 150),
        )
        val summary = summary(startedAtMs = startMs, distanceMeters = 400.0, avgHr = 142, maxHr = 150)

        val doc = parse(TcxWriter.write(summary, points))
        val lap = doc.documentElement
            .requiredChild("Activities")
            .requiredChild("Activity")
            .requiredChild("Lap")

        assertEquals("2026-12-18T10:00:00Z", lap.getAttribute("StartTime"))
        // Elapsed from first to last point: 7 minutes (includes the 5 minute pause).
        assertEquals(420.0, lap.textOf("TotalTimeSeconds").toDouble(), 0.001)
        // Distance remains the summary's active distance.
        assertEquals(400.0, lap.textOf("DistanceMeters").toDouble(), 0.001)

        val trackpoints = lap.requiredChild("Track").childrenByTag("Trackpoint")
        assertEquals(4, trackpoints.size)
        assertEquals("2026-12-18T10:01:00Z", trackpoints[1].textOf("Time"))
        assertEquals("2026-12-18T10:06:00Z", trackpoints[2].textOf("Time"))

        // Speed across the pause has zero distance delta, so it is omitted.
        assertNull(trackpoints[2].child("Extensions"))
        // Speed resumes after the pause: 200 m in 60 s => 3.333 m/s.
        val speedAfterPause = trackpoints[3].requiredChild("Extensions").requiredChild("TPX").requiredChild("Speed")
        assertEquals(200.0 / 60.0, speedAfterPause.textContent.toDouble(), 0.001)
    }

    @Test
    fun omitsHeartRateElementsWhenSummaryAndPointsHaveNoHeartRate() {
        val points = listOf(
            point(timeMs = startMs, heartRate = null, distanceMeters = 0.0),
            point(timeMs = startMs + 10_000, heartRate = null, distanceMeters = 30.0),
        )
        val doc = parse(TcxWriter.write(summary(avgHr = null, maxHr = null, distanceMeters = 30.0), points))

        assertTrue(doc.childrenByTag("AverageHeartRateBpm").isEmpty())
        assertTrue(doc.childrenByTag("MaximumHeartRateBpm").isEmpty())
        assertTrue(doc.childrenByTag("HeartRateBpm").isEmpty())

        val trackpoints = doc.childrenByTag("Trackpoint")
        assertEquals(2, trackpoints.size)
        trackpoints.forEach { tp ->
            assertNull(tp.child("HeartRateBpm"))
            // Position is always present even without heart rate.
            val position = tp.requiredChild("Position")
            assertNotNull(position.child("LatitudeDegrees"))
            assertNotNull(position.child("LongitudeDegrees"))
        }
        val speed = trackpoints[1].requiredChild("Extensions").requiredChild("TPX").requiredChild("Speed")
        assertEquals(3.0, speed.textContent.toDouble(), 0.001)
    }

    @Test
    fun omitsOnlyMissingHeartRateElement() {
        val points = listOf(point(timeMs = startMs, heartRate = null))
        val doc = parse(TcxWriter.write(summary(avgHr = null, maxHr = 179), points))
        assertTrue(doc.childrenByTag("AverageHeartRateBpm").isEmpty())
        assertEquals("179", doc.childrenByTag("MaximumHeartRateBpm").single().textOf("Value"))
        assertTrue(doc.childrenByTag("Trackpoint").single().childrenByTag("HeartRateBpm").isEmpty())
    }

    @Test
    fun emptyPointsYieldsValidTcxWithZeroTotalTimeAndSummaryStart() {
        val doc = parse(TcxWriter.write(summary(distanceMeters = 0.0), emptyList()))

        val activity = doc.documentElement
            .requiredChild("Activities")
            .requiredChild("Activity")
        assertEquals("Running", activity.getAttribute("Sport"))
        assertEquals("2026-12-18T10:00:00Z", activity.textOf("Id"))

        val lap = activity.requiredChild("Lap")
        assertEquals("2026-12-18T10:00:00Z", lap.getAttribute("StartTime"))
        assertEquals(0.0, lap.textOf("TotalTimeSeconds").toDouble(), 0.0)
        assertEquals(0.0, lap.textOf("DistanceMeters").toDouble(), 0.0)
        assertEquals("Active", lap.textOf("Intensity"))
        assertEquals("Manual", lap.textOf("TriggerMethod"))
        val track = lap.requiredChild("Track")
        assertTrue(track.childrenByTag("Trackpoint").isEmpty())
    }

    @Test
    fun singlePointHasZeroTotalTimeAndNoSpeed() {
        val doc = parse(TcxWriter.write(summary(), listOf(point(timeMs = startMs + 5_000))))
        val lap = doc.childrenByTag("Lap").single()
        assertEquals("2026-12-18T10:00:05Z", lap.getAttribute("StartTime"))
        assertEquals(0.0, lap.textOf("TotalTimeSeconds").toDouble(), 0.0)
        val tp = doc.childrenByTag("Trackpoint").single()
        assertNull(tp.child("Extensions"))
    }

    @Test
    fun omitsSpeedWhenTimeDoesNotAdvanceOrDistanceDoesNotIncrease() {
        val points = listOf(
            point(timeMs = startMs, distanceMeters = 50.0),
            // Same timestamp: non-positive time delta => no speed.
            point(timeMs = startMs, distanceMeters = 60.0),
            // Earlier timestamp: non-positive time delta => no speed.
            point(timeMs = startMs - 1_000, distanceMeters = 70.0),
            // Distance decreases: no speed.
            point(timeMs = startMs + 10_000, distanceMeters = 40.0),
        )
        val doc = parse(TcxWriter.write(summary(), points))
        val trackpoints = doc.childrenByTag("Trackpoint")
        assertEquals(4, trackpoints.size)
        // All points are emitted in the given order.
        trackpoints.forEachIndexed { i, tp ->
            assertNull("Point $i should have no speed extension", tp.child("Extensions"))
            assertEquals(
                listOf(50.0, 60.0, 70.0, 40.0)[i],
                tp.textOf("DistanceMeters").toDouble(),
                0.001,
            )
        }
        // Elapsed from first (t0) to last (t0 + 10s) point.
        val lap = doc.childrenByTag("Lap").single()
        assertEquals(10.0, lap.textOf("TotalTimeSeconds").toDouble(), 0.001)
    }

    @Test
    fun outputIsWellFormedXmlWithXmlDeclaration() {
        val xml = TcxWriter.write(summary(), listOf(point(timeMs = startMs)))
        assertTrue(xml.trimStart().startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"))
        // Parsing must not throw and must yield the expected root.
        val doc = parse(xml)
        assertEquals(tcxNs, doc.documentElement.namespaceURI)
        assertEquals("TrainingCenterDatabase", doc.documentElement.localName)
    }
}
