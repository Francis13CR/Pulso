package cr.pulso.app.data

import android.util.Log
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.export.TcxExport
import cr.pulso.app.strava.StravaAuth
import cr.pulso.app.strava.StravaClient
import cr.pulso.app.strava.StravaException
import cr.pulso.app.strava.UploadOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Uploads a finished session's TCX to Strava and persists the upload state.
 *
 * All network calls run on [Dispatchers.IO]; the UI launches [upload] from an
 * application-scoped coroutine so leaving the screen does not cancel it.
 *
 * Concurrency: the row is claimed atomically in Room (UPLOADING stamped with the
 * claim time) BEFORE any settings read, token refresh, TCX generation or network
 * call, so overlapping uploads from different screens/instances cannot both run.
 * Terminal writes are fenced to the claim timestamp, so a late failure from a
 * timed-out attempt can never overwrite a newer claim or an UPLOADED row.
 *
 * Crash recovery: a persisted UPLOADING row older than [STALE_UPLOADING_MS] is
 * considered stale and can be claimed/retried again (UI shows a retry affordance).
 */
class SessionUploader(
    private val settingsRepository: SettingsRepository,
    private val sessionRepository: SessionRepository,
    private val stravaAuth: StravaAuth,
    private val stravaClient: StravaClient,
    private val filesDir: File,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    suspend fun upload(sessionId: String, allowReupload: Boolean = false): UploadOutcome {
        val detail = sessionRepository.getSessionDetail(sessionId)
            ?: return UploadOutcome.Error(MISSING_SESSION_MESSAGE)

        val nowMs = clock()
        val status = parseStatus(detail.session.uploadStatus)
        when (status) {
            UploadStatus.UPLOADED -> if (!allowReupload) return uploadedResult(detail)
            UploadStatus.UPLOADING -> {
                if (!isUploadInProgressStale(status, detail.session.lastUpdatedAtMs, nowMs)) {
                    return UploadOutcome.Error(IN_PROGRESS_MESSAGE)
                }
            }
            else -> Unit
        }

        // Atomic claim before any prep/network work (including token refresh).
        val claimedAtMs = nowMs
        val claimed = try {
            sessionRepository.claimUpload(
                sessionId = sessionId,
                nowMs = claimedAtMs,
                staleUploadingMs = STALE_UPLOADING_MS,
                allowReupload = allowReupload,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo reclamar la subida de la sesión $sessionId", e)
            return UploadOutcome.Error(PREPARE_ERROR_MESSAGE)
        }
        if (!claimed) {
            val latest = try {
                sessionRepository.getSessionDetail(sessionId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            return when {
                latest == null -> UploadOutcome.Error(MISSING_SESSION_MESSAGE)
                parseStatus(latest.session.uploadStatus) == UploadStatus.UPLOADED &&
                    !allowReupload -> uploadedResult(latest)
                else -> UploadOutcome.Error(IN_PROGRESS_MESSAGE)
            }
        }

        // From here on this call owns the UPLOADING row; every exit path must
        // persist a terminal state (or reset on cancellation).
        return try {
            performClaimedUpload(sessionId, detail, claimedAtMs)
        } catch (e: CancellationException) {
            persistTerminal(
                sessionId = sessionId,
                claimedAtMs = claimedAtMs,
                status = UploadStatus.FAILED,
                error = CANCELLED_MESSAGE,
            )
            throw e
        }
    }

    private suspend fun performClaimedUpload(
        sessionId: String,
        detail: SessionDetail,
        claimedAtMs: Long,
    ): UploadOutcome {
        val settings = try {
            settingsRepository.current()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return fail(sessionId, claimedAtMs, "No se pudo leer la configuración de Strava. Reintenta.")
        }
        val clientId = settings.stravaClientId?.trim().orEmpty()
        val clientSecret = settings.stravaClientSecret?.trim().orEmpty()
        if (clientId.isEmpty() || clientSecret.isEmpty()) {
            return fail(sessionId, claimedAtMs, "Configura Strava en Ajustes.")
        }
        val accessToken = settings.stravaAccessToken?.trim().orEmpty()
        val refreshToken = settings.stravaRefreshToken?.trim().orEmpty()
        if (accessToken.isEmpty() && refreshToken.isEmpty()) {
            return fail(sessionId, claimedAtMs, "Conecta Strava en Ajustes.")
        }

        val nowSec = clock() / 1000L
        val expiresAtSec = settings.stravaExpiresAtSec
        val needsRefresh = accessToken.isEmpty() ||
            expiresAtSec == null ||
            expiresAtSec - nowSec < REFRESH_MARGIN_SEC
        val token = if (needsRefresh) {
            if (refreshToken.isEmpty()) {
                return fail(sessionId, claimedAtMs, "Conecta Strava en Ajustes.")
            }
            val refreshed = try {
                withContext(Dispatchers.IO) {
                    stravaAuth.refresh(clientId, clientSecret, refreshToken)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val offline = e is StravaException && e.retryable
                return fail(
                    sessionId,
                    claimedAtMs,
                    if (offline) {
                        "No se pudo contactar a Strava. Reintenta."
                    } else {
                        "No se pudo renovar la sesión de Strava. Vuelve a conectar en Ajustes."
                    },
                    retryable = offline,
                )
            }
            try {
                settingsRepository.update {
                    it.copy(
                        stravaAccessToken = refreshed.accessToken,
                        stravaRefreshToken = refreshed.refreshToken,
                        stravaExpiresAtSec = refreshed.expiresAtSec,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return fail(sessionId, claimedAtMs, "No se pudieron guardar los tokens de Strava. Reintenta.")
            }
            val trimmed = refreshed.accessToken.trim()
            if (trimmed.isEmpty()) {
                return fail(sessionId, claimedAtMs, "Conecta Strava en Ajustes.")
            }
            trimmed
        } else {
            accessToken
        }

        val tcxFile = TcxExport.resolveTcxFile(sessionRepository, detail, filesDir, settings).getOrElse {
            return fail(sessionId, claimedAtMs, "No se pudo generar el archivo TCX.")
        }

        val name = uploadDisplayName(detail.session.title, detail.session.startedAtMs, clock)
        val externalId = "pulso-$sessionId"

        val outcome = try {
            withContext(Dispatchers.IO) {
                stravaClient.uploadTcx(
                    accessToken = token,
                    tcxFile = tcxFile,
                    name = name,
                    externalId = externalId,
                    treadmill = detail.plan.treadmillSpeedKmh != null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return fail(sessionId, claimedAtMs, "Sin conexión o error de red al subir a Strava. Reintenta.", retryable = true)
        }

        return when (outcome) {
            is UploadOutcome.Success -> {
                persistTerminal(
                    sessionId = sessionId,
                    claimedAtMs = claimedAtMs,
                    status = UploadStatus.UPLOADED,
                    activityId = outcome.activityId,
                    error = null,
                )
                outcome
            }
            is UploadOutcome.Error -> {
                val message = if (outcome.duplicate) {
                    "Strava dijo que esta actividad ya estaba subida."
                } else {
                    outcome.message.trim().ifEmpty { "No se pudo subir a Strava." }
                }
                persistTerminal(
                    sessionId = sessionId,
                    claimedAtMs = claimedAtMs,
                    status = UploadStatus.FAILED,
                    activityId = null,
                    error = message,
                )
                UploadOutcome.Error(message, outcome.duplicate, outcome.retryable)
            }
            is UploadOutcome.Timeout -> {
                persistTerminal(
                    sessionId = sessionId,
                    claimedAtMs = claimedAtMs,
                    status = UploadStatus.FAILED,
                    activityId = null,
                    error = TIMEOUT_MESSAGE,
                )
                outcome
            }
        }
    }

    private suspend fun fail(
        sessionId: String,
        claimedAtMs: Long,
        message: String,
        retryable: Boolean = false,
    ): UploadOutcome.Error {
        persistTerminal(
            sessionId = sessionId,
            claimedAtMs = claimedAtMs,
            status = UploadStatus.FAILED,
            activityId = null,
            error = message,
        )
        return UploadOutcome.Error(message, retryable = retryable)
    }

    /** Fenced terminal write for the attempt that claimed the row at [claimedAtMs]. */
    private suspend fun persistTerminal(
        sessionId: String,
        claimedAtMs: Long,
        status: UploadStatus,
        activityId: Long? = null,
        error: String? = null,
    ): Boolean = withContext(NonCancellable) {
        try {
            val updated = sessionRepository.finishUpload(
                sessionId = sessionId,
                claimedAtMs = claimedAtMs,
                status = status,
                activityId = activityId,
                error = error,
                nowMs = clock(),
            )
            if (!updated) {
                Log.w(
                    TAG,
                    "No se pudo persistir $status para la sesión $sessionId: " +
                        "la fila ya no pertenece a este intento",
                )
            }
            updated
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Error al persistir $status para la sesión $sessionId", e)
            false
        }
    }

    private fun uploadedResult(detail: SessionDetail): UploadOutcome {
        val activityId = detail.session.stravaActivityId
        return if (activityId != null) {
            UploadOutcome.Success(activityId)
        } else {
            UploadOutcome.Error(ALREADY_UPLOADED_MESSAGE)
        }
    }

    private fun parseStatus(raw: String): UploadStatus =
        runCatching { UploadStatus.valueOf(raw) }.getOrDefault(UploadStatus.NOT_UPLOADED)

    companion object {
        const val TIMEOUT_MESSAGE = "La subida sigue procesándose; reintenta en unos minutos."
        const val STALE_UPLOADING_MS = 180_000L
        private const val MISSING_SESSION_MESSAGE = "No se encontró el entrenamiento."
        private const val IN_PROGRESS_MESSAGE = "Ya hay una subida en curso."
        private const val ALREADY_UPLOADED_MESSAGE = "La actividad ya fue subida."
        private const val PREPARE_ERROR_MESSAGE = "No se pudo preparar la subida a Strava. Reintenta."
        private const val CANCELLED_MESSAGE = "La subida se canceló. Reintenta."
        private const val REFRESH_MARGIN_SEC = 120L
        private const val TAG = "SessionUploader"
        private val dateFormatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

        /** True when a persisted UPLOADING state is old enough to be retried. */
        fun isUploadInProgressStale(
            status: UploadStatus,
            lastUpdatedAtMs: Long,
            nowMs: Long,
        ): Boolean = status == UploadStatus.UPLOADING &&
            nowMs - lastUpdatedAtMs >= STALE_UPLOADING_MS

        /** Strava activity name: session title + local start date (or clock date fallback). */
        internal fun uploadDisplayName(title: String, startedAtMs: Long, clock: () -> Long): String {
            val safeTitle = title.trim().ifEmpty { "Carrera" }
            val ms = if (startedAtMs > 0L) startedAtMs else clock()
            val date = dateFormatter.format(
                Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate(),
            )
            return "$safeTitle $date"
        }
    }
}
