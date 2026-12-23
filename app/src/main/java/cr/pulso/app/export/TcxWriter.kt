package cr.pulso.app.export

import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.TrackPointRecord
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object TcxWriter {

    private const val TCX_NS = "http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
    private const val TPX_NS = "http://www.garmin.com/xmlschemas/ActivityExtension/v2"

    private val utcFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).withZone(ZoneOffset.UTC)

    // <Calories> is an xsd:unsignedShort in the TCX v2 schema.
    private const val MAX_CALORIES = 65_535
    private const val MAX_RUN_CADENCE = 254L

    fun write(
        summary: SessionSummary,
        points: List<TrackPointRecord>,
        caloriesKcal: Int? = null,
    ): String {
        val sb = StringBuilder(1024 + points.size * 320)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<TrainingCenterDatabase xmlns=\"").append(TCX_NS).append("\">\n")
        sb.append("  <Activities>\n")
        sb.append("    <Activity Sport=\"Running\">\n")
        sb.append("      <Id>").append(formatTime(summary.startedAtMs)).append("</Id>\n")

        val lapStartMs = points.firstOrNull()?.timeMs ?: summary.startedAtMs
        val totalTimeSeconds = if (points.size >= 2) {
            val elapsedMs = points.last().timeMs - points.first().timeMs
            if (elapsedMs > 0) elapsedMs / 1000.0 else 0.0
        } else {
            0.0
        }

        sb.append("      <Lap StartTime=\"").append(formatTime(lapStartMs)).append("\">\n")
        sb.append("        <TotalTimeSeconds>").append(formatDecimal(totalTimeSeconds, 3))
            .append("</TotalTimeSeconds>\n")
        sb.append("        <DistanceMeters>").append(formatDecimal(summary.distanceMeters, 3))
            .append("</DistanceMeters>\n")
        // Calories is a required element in the TCX v2 schema so 0 is
        // written when there is no estimate. Omitting it makes the file schema-invalid and Strava
        // ignores heart-rate data from such uploads.
        sb.append("        <Calories>").append((caloriesKcal ?: 0).coerceIn(0, MAX_CALORIES))
            .append("</Calories>\n")
        // Official TCX v2 Lap order: AverageHeartRateBpm precedes MaximumHeartRateBpm.
        summary.avgHr?.let {
            sb.append("        <AverageHeartRateBpm><Value>").append(it)
                .append("</Value></AverageHeartRateBpm>\n")
        }
        summary.maxHr?.let {
            sb.append("        <MaximumHeartRateBpm><Value>").append(it)
                .append("</Value></MaximumHeartRateBpm>\n")
        }
        sb.append("        <Intensity>Active</Intensity>\n")
        sb.append("        <TriggerMethod>Manual</TriggerMethod>\n")
        sb.append("        <Track>\n")

        points.forEachIndexed { index, point ->
            sb.append("          <Trackpoint>\n")
            sb.append("            <Time>").append(formatTime(point.timeMs)).append("</Time>\n")
            if (point.latitude != null && point.longitude != null) {
                sb.append("            <Position>\n")
                sb.append("              <LatitudeDegrees>").append(formatDecimal(point.latitude, 7))
                    .append("</LatitudeDegrees>\n")
                sb.append("              <LongitudeDegrees>").append(formatDecimal(point.longitude, 7))
                    .append("</LongitudeDegrees>\n")
                sb.append("            </Position>\n")
            }
            point.elevationM?.let {
                sb.append("            <AltitudeMeters>").append(formatDecimal(it, 3))
                    .append("</AltitudeMeters>\n")
            }
            sb.append("            <DistanceMeters>").append(formatDecimal(point.distanceMeters, 3))
                .append("</DistanceMeters>\n")
            point.heartRate?.let {
                sb.append("            <HeartRateBpm><Value>").append(it)
                    .append("</Value></HeartRateBpm>\n")
            }
            val speed = computeSpeed(points, index)
            // ActivityExtension v2 counts one foot (strides per minute), so half the steps; Strava
            // doubles it back when showing a run.
            val runCadence = point.cadence?.let { Math.round(it / 2.0).coerceIn(0L, MAX_RUN_CADENCE) }
            if (speed != null || runCadence != null) {
                sb.append("            <Extensions>\n")
                sb.append("              <TPX xmlns=\"").append(TPX_NS).append("\">\n")
                speed?.let {
                    sb.append("                <Speed>").append(formatDecimal(it, 3))
                        .append("</Speed>\n")
                }
                runCadence?.let {
                    sb.append("                <RunCadence>").append(it).append("</RunCadence>\n")
                }
                sb.append("              </TPX>\n")
                sb.append("            </Extensions>\n")
            }
            sb.append("          </Trackpoint>\n")
        }

        sb.append("        </Track>\n")
        sb.append("      </Lap>\n")
        sb.append("    </Activity>\n")
        sb.append("  </Activities>\n")
        sb.append("</TrainingCenterDatabase>\n")
        return sb.toString()
    }

    private fun computeSpeed(points: List<TrackPointRecord>, index: Int): Double? {
        if (index == 0) return null
        val previous = points[index - 1]
        val current = points[index]
        val deltaTimeMs = current.timeMs - previous.timeMs
        val deltaDistance = current.distanceMeters - previous.distanceMeters
        if (deltaTimeMs <= 0 || deltaDistance <= 0) return null
        return deltaDistance / (deltaTimeMs / 1000.0)
    }

    private fun formatTime(epochMs: Long): String = utcFormatter.format(Instant.ofEpochMilli(epochMs))

    private fun formatDecimal(value: Double, maxDecimals: Int): String {
        if (!value.isFinite()) return "0"
        return BigDecimal.valueOf(value)
            .setScale(maxDecimals, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    }
}
