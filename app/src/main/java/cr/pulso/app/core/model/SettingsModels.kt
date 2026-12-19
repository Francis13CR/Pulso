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
)

@Serializable
data class HrZone(val index: Int, val low: Int, val high: Int)

@Serializable
data class AppSettings(
    val zones: List<HrZone> = DEFAULT_ZONES,
    val voiceEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val repeatIntervalMs: Long = 60_000,
    val kmSplitsEnabled: Boolean = true,
    val bandAddress: String? = null,
    val bandName: String? = null,
    val stravaClientId: String? = null,
    val stravaClientSecret: String? = null,
    val stravaAccessToken: String? = null,
    val stravaRefreshToken: String? = null,
    val stravaExpiresAtSec: Long? = null,
    val onboardingDone: Boolean = false,
    val templatesSeeded: Boolean = false,
)
