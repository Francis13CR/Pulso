package cr.pulso.app.strava

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

fun AppSettings.stravaHasCredentials(): Boolean =
    !stravaClientId.isNullOrBlank() && !stravaClientSecret.isNullOrBlank()

fun AppSettings.stravaConnected(): Boolean =
    !stravaAccessToken.isNullOrBlank() || !stravaRefreshToken.isNullOrBlank()

fun AppSettings.stravaConfigured(): Boolean =
    stravaHasCredentials() && stravaConnected()

/**
 * Strava OAuth 2.0 (authorization code) without a backend: loopback HTTP server on
 * 127.0.0.1 + Chrome Custom Tabs. Tokens are saved in [SettingsRepository] and
 * never logged or surfaced in the UI.
 */
class StravaConnectionManager(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val stravaAuth: StravaAuth,
    private val callbackTimeoutMs: Long = 180_000L,
    private val launcher: (Context, String) -> String? = { ctx, url ->
        launchAuthorizationUrl(ctx, url)
    },
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {

    private val appContext: Context = context.applicationContext

    /**
     * Runs the full connect flow. Returns a failure with a Spanish message on
     * validation, launch, timeout, state/code, exchange or persistence errors.
     * The callback server is always closed before returning.
     */
    suspend fun connect(clientId: String, clientSecret: String): Result<Unit> {
        val id = clientId.trim()
        val secret = clientSecret.trim()
        if (id.isEmpty() || secret.isEmpty()) {
            return Result.failure(
                IllegalStateException("Ingresa Client ID y Client Secret de Strava."),
            )
        }
        val state = UUID.randomUUID().toString()
        val server = LoopbackCallbackServer()
        try {
            val port = try {
                withContext(Dispatchers.IO) { server.start() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Result.failure(
                    IllegalStateException(
                        "No se pudo iniciar el servidor local para Strava. Intenta de nuevo.",
                        e,
                    ),
                )
            }
            val url = stravaAuth.buildAuthorizeUrl(id, port, state)
            val launchError = withContext(mainDispatcher) { launcher(appContext, url) }
            if (launchError != null) {
                return Result.failure(IllegalStateException(launchError))
            }

            val callback = withContext(Dispatchers.IO) {
                server.awaitCallback(callbackTimeoutMs)
            }
            if (callback == null) {
                return Result.failure(
                    IllegalStateException("Se agotó el tiempo para autorizar Strava. Intenta de nuevo."),
                )
            }
            if (!callback.error.isNullOrBlank()) {
                return Result.failure(
                    IllegalStateException(
                        "Strava rechazó la autorización (${callback.error}). Intenta de nuevo.",
                    ),
                )
            }
            if (callback.state != state) {
                return Result.failure(
                    IllegalStateException(
                        "La respuesta de Strava no es válida (estado distinto). Intenta de nuevo.",
                    ),
                )
            }
            val code = callback.code?.trim().orEmpty()
            if (code.isEmpty()) {
                return Result.failure(
                    IllegalStateException(
                        "Strava no devolvió el código de autorización. Intenta de nuevo.",
                    ),
                )
            }

            val tokens = try {
                withContext(Dispatchers.IO) { stravaAuth.exchangeCode(id, secret, code) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Result.failure(
                    IllegalStateException(
                        e.message?.takeIf { it.isNotBlank() }
                            ?: "No se pudo completar la conexión con Strava.",
                        e,
                    ),
                )
            }

            try {
                settingsRepository.update {
                    it.copy(
                        stravaClientId = id,
                        stravaClientSecret = secret,
                        stravaAccessToken = tokens.accessToken,
                        stravaRefreshToken = tokens.refreshToken,
                        stravaExpiresAtSec = tokens.expiresAtSec,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Result.failure(
                    IllegalStateException("No se pudieron guardar los tokens de Strava.", e),
                )
            }
            return Result.success(Unit)
        } finally {
            server.close()
        }
    }

    /** Clears tokens/expiry but keeps Client ID and Secret. */
    suspend fun disconnect(): Result<Unit> = try {
        settingsRepository.update {
            it.copy(
                stravaAccessToken = null,
                stravaRefreshToken = null,
                stravaExpiresAtSec = null,
            )
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IllegalStateException("No se pudo desconectar Strava.", e))
    }

    companion object {
        /**
         * Launches the authorization URL in Chrome Custom Tabs, falling back to a
         * plain browser Intent. Returns an error message, or null on success.
         */
        internal fun launchAuthorizationUrl(context: Context, url: String): String? {
            val uri = Uri.parse(url)
            val customTabFailure = runCatching {
                val customTabs = CustomTabsIntent.Builder().build()
                customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                customTabs.launchUrl(context, uri)
            }.exceptionOrNull()
            if (customTabFailure == null) return null
            val browserFailure = runCatching {
                val intent = Intent(Intent.ACTION_VIEW, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }.exceptionOrNull()
            return if (browserFailure == null) {
                null
            } else {
                "No hay un navegador disponible para autorizar Strava."
            }
        }
    }
}
