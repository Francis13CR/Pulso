package cr.pulso.app.data

import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.export.TcxExport
import cr.pulso.app.strava.StravaAuth
import cr.pulso.app.strava.StravaClient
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
 * application-scoped coroutine so leaving the screen does not cancel it. If the
 * coroutine is cancelled anyway (e.g. process shutdown), the session is reset to
 * FAILED instead of being left stuck in UPLOADING.
 */
class SessionUploader(
    private val settingsRepository: SettingsRepository,
    private val sessionRepository: SessionRepository,
    private val stravaAuth: StravaAuth,
    private val stravaClient: StravaClient,
    private val filesDir: File,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    suspend fun upload(sessionId: String): UploadOutcome {
        val detail = sessionRepository.getSessionDetail(sessionId)
            ?: return UploadOutcome.Error("No se encontró el entrenamiento.")

        when (parseStatus(detail.session.uploadStatus)) {
            UploadStatus.UPLOADED -> {
                val activityId = detail.session.stravaActivityId
                return if (activityId != null) {
                    UploadOutcome.Success(activityId)
                } else {
                    UploadOutcome.Error("La actividad ya fue subida.")
                }
            }
            UploadStatus.UPLOADING -> return UploadOutcome.Error("Ya hay una subida en curso.")
            else -> Unit
        }

        val settings = settingsRepository.current()
        val clientId = settings.stravaClientId?.trim().orEmpty()
        val clientSecret = settings.stravaClientSecret?.trim().orEmpty()
        if (clientId.isEmpty() || clientSecret.isEmpty()) {
            return fail(sessionId, "Configura Strava en Ajustes.")
        }
        val accessToken = settings.stravaAccessToken?.trim().orEmpty()
        val refreshToken = settings.stravaRefreshToken?.trim().orEmpty()
        if (accessToken.isEmpty() && refreshToken.isEmpty()) {
            return fail(sessionId, "Conecta Strava en Ajustes.")
        }

        val nowSec = clock() / 1000L
        val expiresAtSec = settings.stravaExpiresAtSec
        val needsRefresh = accessToken.isEmpty() ||
            expiresAtSec == null ||
            expiresAtSec - nowSec < REFRESH_MARGIN_SEC
        val token = if (needsRefresh) {
            if (refreshToken.isEmpty()) {
                return fail(sessionId, "Conecta Strava en Ajustes.")
            }
            val refreshed = try {
                withContext(Dispatchers.IO) {
                    stravaAuth.refresh(clientId, clientSecret, refreshToken)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return fail(
                    sessionId,
                    "No se pudo renovar la sesión de Strava. Vuelve a conectar en Ajustes.",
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
                return fail(sessionId, "No se pudieron guardar los tokens de Strava. Reintenta.")
            }
            refreshed.accessToken.trim().also {
                if (it.isEmpty()) {
                    return fail(sessionId, "Conecta Strava en Ajustes.")
                }
            }
        } else {
            accessToken
        }

        val tcxFile = TcxExport.resolveTcxFile(sessionRepository, detail, filesDir).getOrElse {
            return fail(sessionId, "No se pudo generar el archivo TCX.")
        }

        try {
            sessionRepository.updateUploadState(sessionId, UploadStatus.UPLOADING, null, null)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return UploadOutcome.Error("No se pudo preparar la subida a Strava. Reintenta.")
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
                )
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                runCatching {
                    sessionRepository.updateUploadState(
                        sessionId,
                        UploadStatus.FAILED,
                        null,
                        "La subida se canceló. Reintenta.",
                    )
                }
            }
            throw e
        } catch (_: Exception) {
            return fail(sessionId, "Sin conexión o error de red al subir a Strava. Reintenta.")
        }

        return when (outcome) {
            is UploadOutcome.Success -> {
                withContext(NonCancellable) {
                    runCatching {
                        sessionRepository.updateUploadState(
                            sessionId,
                            UploadStatus.UPLOADED,
                            outcome.activityId,
                            null,
                        )
                    }
                }
                outcome
            }
            is UploadOutcome.Error -> {
                val message = if (outcome.duplicate) {
                    "Strava dijo que esta actividad ya estaba subida."
                } else {
                    outcome.message.trim().ifEmpty { "No se pudo subir a Strava." }
                }
                withContext(NonCancellable) {
                    runCatching {
                        sessionRepository.updateUploadState(
                            sessionId,
                            UploadStatus.FAILED,
                            null,
                            message,
                        )
                    }
                }
                UploadOutcome.Error(message = message, duplicate = outcome.duplicate)
            }
            is UploadOutcome.Timeout -> {
                val message = TIMEOUT_MESSAGE
                withContext(NonCancellable) {
                    runCatching {
                        sessionRepository.updateUploadState(
                            sessionId,
                            UploadStatus.FAILED,
                            null,
                            message,
                        )
                    }
                }
                outcome
            }
        }
    }

    private suspend fun fail(sessionId: String, message: String): UploadOutcome.Error {
        withContext(NonCancellable) {
            runCatching {
                sessionRepository.updateUploadState(
                    sessionId,
                    UploadStatus.FAILED,
                    null,
                    message,
                )
            }
        }
        return UploadOutcome.Error(message)
    }

    private fun parseStatus(raw: String): UploadStatus =
        runCatching { UploadStatus.valueOf(raw) }.getOrDefault(UploadStatus.NOT_UPLOADED)

    companion object {
        const val TIMEOUT_MESSAGE = "La subida sigue procesándose; reintenta en unos minutos."
        private const val REFRESH_MARGIN_SEC = 120L
        private val dateFormatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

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
