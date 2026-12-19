package cr.pulso.app.strava

data class CallbackResult(
    val code: String?,
    val state: String?,
    val error: String?,
)

data class StravaTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtSec: Long,
)

class StravaException(message: String) : Exception(message)

sealed interface UploadOutcome {
    data class Success(val activityId: Long) : UploadOutcome
    data class Error(val message: String, val duplicate: Boolean = false) : UploadOutcome
    data class Timeout(val uploadId: Long) : UploadOutcome
}
