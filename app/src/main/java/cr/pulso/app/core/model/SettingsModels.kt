package cr.pulso.app.core.model

import kotlinx.serialization.Serializable

val DEFAULT_ZONES: List<HrZone> = listOf(
    HrZone(index = 1, low = 90, high = 139),
    HrZone(index = 2, low = 140, high = 152),
    HrZone(index = 3, low = 153, high = 165),
    HrZone(index = 4, low = 166, high = 178),
    HrZone(index = 5, low = 179, high = 220),
)

@Serializable
data class AlertConfig(
    val voiceEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val repeatIntervalMs: Long = 60_000,
    val kmSplitsEnabled: Boolean = true,
    /** Warn when running below this many steps per minute; null turns the alert off. */
    val minCadenceSpm: Int? = null,
    /** Pause by itself after standing still outdoors, and resume when moving again. */
    val autoPauseEnabled: Boolean = false,
    /** Beep during the last seconds of every interval step. */
    val stepCountdownEnabled: Boolean = false,
)

const val DEFAULT_OPENCODE_GO_MODEL = "deepseek-v4.1-flash"

@Serializable
data class HrZone(val index: Int, val low: Int, val high: Int)

@Serializable
data class AppSettings(
    val zones: List<HrZone> = DEFAULT_ZONES,
    val voiceEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val repeatIntervalMs: Long = 60_000,
    val kmSplitsEnabled: Boolean = true,
    val minCadenceSpm: Int? = null,
    /** Last belt speed used to start a treadmill workout. */
    val treadmillSpeedKmh: Double = Treadmill.DEFAULT_SPEED_KMH,
    val autoPauseEnabled: Boolean = true,
    val stepCountdownEnabled: Boolean = true,
    /** Seconds counted down before a workout starts; 0 starts at once. */
    val startCountdownSec: Int = 5,
    /** Metronome clicks per minute, one per step; null keeps it off. */
    val metronomeSpm: Int? = null,
    /** Upload to Strava when a workout ends; only has effect once Strava is connected. */
    val autoUploadStrava: Boolean = true,
    val lastBackupAtMs: Long? = null,
    val bandAddress: String? = null,
    val bandName: String? = null,
    val stravaClientId: String? = null,
    val stravaClientSecret: String? = null,
    val stravaAccessToken: String? = null,
    val stravaRefreshToken: String? = null,
    val stravaExpiresAtSec: Long? = null,
    val aiApiKey: String? = null,
    val aiModel: String = DEFAULT_OPENCODE_GO_MODEL,
    val ageYears: Int? = null,
    val weightKg: Double? = null,
    val heightCm: Int? = null,
    val gender: String? = null,
    val onboardingDone: Boolean = false,
    val templatesSeeded: Boolean = false,
)

object Zones {
    private const val ZONE_COUNT = 5

    fun validate(zones: List<HrZone>): List<String> {
        val errors = mutableListOf<String>()
        if (zones.size != ZONE_COUNT) {
            errors += "Deben existir exactamente $ZONE_COUNT zonas (hay ${zones.size})"
        }
        zones.forEachIndexed { position, zone ->
            val expectedIndex = position + 1
            if (zone.index != expectedIndex) {
                errors += "La zona en la posición ${position + 1} debe tener índice $expectedIndex (tiene ${zone.index})"
            }
            if (zone.low >= zone.high) {
                errors += "Zona ${zone.index}: el límite inferior (${zone.low}) debe ser menor que el superior (${zone.high})"
            }
            if (zone.low <= 0) {
                errors += "Zona ${zone.index}: el límite inferior debe ser mayor que 0"
            }
            if (position > 0) {
                val previous = zones[position - 1]
                val expectedLow = previous.high + 1
                if (zone.low != expectedLow) {
                    val kind = if (zone.low > expectedLow) "hueco" else "solapamiento"
                    errors += "Zona ${zone.index}: $kind con la zona ${previous.index} (debería empezar en $expectedLow, empieza en ${zone.low})"
                }
            }
        }
        return errors
    }

    fun zoneFor(zones: List<HrZone>, bpm: Int): Int {
        if (zones.isEmpty()) return 1
        val sorted = zones.sortedBy { it.index }
        val containing = sorted.firstOrNull { bpm in it.low..it.high }
        if (containing != null) return containing.index
        if (bpm < sorted.first().low) return sorted.first().index
        if (bpm > sorted.last().high) return sorted.last().index
        // Defensive fallback for a gap in an unvalidated list: use the last zone
        // whose lower bound is not above the value.
        return sorted.lastOrNull { it.low <= bpm }?.index ?: sorted.first().index
    }
}

fun List<HrZone>.zoneFor(bpm: Int): Int = Zones.zoneFor(this, bpm)

fun AppSettings.toAlertConfig(): AlertConfig = AlertConfig(
    voiceEnabled = voiceEnabled,
    vibrationEnabled = vibrationEnabled,
    repeatIntervalMs = repeatIntervalMs,
    kmSplitsEnabled = kmSplitsEnabled,
    minCadenceSpm = minCadenceSpm,
    autoPauseEnabled = autoPauseEnabled,
    stepCountdownEnabled = stepCountdownEnabled,
)
