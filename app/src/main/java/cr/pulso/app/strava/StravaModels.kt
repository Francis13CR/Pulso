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

/** Rate limits and server failures go away by themselves; other rejections do not. */
internal fun isTransientHttpError(code: Int): Boolean = code == 429 || code >= 500

class StravaException(message: String, val retryable: Boolean = false) : Exception(message)

sealed interface UploadOutcome {
    data class Success(val activityId: Long) : UploadOutcome
    /** [retryable]: a network or server problem, not something wrong with the upload itself. */
    data class Error(
        val message: String,
        val duplicate: Boolean = false,
        val retryable: Boolean = false,
    ) : UploadOutcome
    data class Timeout(val uploadId: Long) : UploadOutcome
}
