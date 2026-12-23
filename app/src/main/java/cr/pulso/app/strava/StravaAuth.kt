package cr.pulso.app.strava

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class StravaAuth(
    private val http: OkHttpClient = OkHttpClient(),
    webBaseUrl: String = "https://www.strava.com",
    @Suppress("unused")
    private val apiBaseUrl: String = "https://www.strava.com/api/v3",
) {

    private val baseUrl = webBaseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    fun buildAuthorizeUrl(clientId: String, port: Int, state: String): String {
        val redirectUri = "http://localhost:$port/callback"
        return buildString {
            append(baseUrl)
            append("/oauth/authorize?client_id=").append(encode(clientId))
            append("&redirect_uri=").append(encode(redirectUri))
            append("&response_type=code")
            append("&approval_prompt=auto")
            append("&scope=").append(encode("activity:write"))
            append("&state=").append(encode(state))
        }
    }

    fun exchangeCode(clientId: String, clientSecret: String, code: String): StravaTokens {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("client_secret", clientSecret)
            .add("code", code)
            .add("grant_type", "authorization_code")
            .build()
        return requestTokens(form, "canjear el código")
    }

    fun refresh(clientId: String, clientSecret: String, refreshToken: String): StravaTokens {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("client_secret", clientSecret)
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
            .build()
        return requestTokens(form, "refrescar el token")
    }

    private fun requestTokens(form: FormBody, action: String): StravaTokens {
        val request = Request.Builder()
            .url("$baseUrl/oauth/token")
            .post(form)
            .build()
        val response = try {
            http.newCall(request).execute()
        } catch (e: IOException) {
            throw StravaException("No se pudo conectar con Strava para $action: ${e.message}", retryable = true)
        }
        return try {
            response.use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw StravaException(
                        "Strava respondió HTTP ${resp.code} al $action: ${body.take(200)}",
                        retryable = isTransientHttpError(resp.code),
                    )
                }
                val parsed = try {
                    json.decodeFromString<TokenResponse>(body)
                } catch (e: Exception) {
                    throw StravaException(
                        "Respuesta inválida de Strava al $action: ${body.take(200)}",
                    )
                }
                val accessToken = parsed.accessToken
                    ?: throw StravaException("Respuesta inválida de Strava al $action: falta access_token")
                val refreshToken = parsed.refreshToken
                    ?: throw StravaException("Respuesta inválida de Strava al $action: falta refresh_token")
                val expiresAt = parsed.expiresAt
                    ?: throw StravaException("Respuesta inválida de Strava al $action: falta expires_at")
                StravaTokens(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtSec = expiresAt,
                )
            }
        } catch (e: IOException) {
            throw StravaException("No se pudo leer la respuesta de Strava al $action: ${e.message}", retryable = true)
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    @Serializable
    private data class TokenResponse(
        @SerialName("access_token") val accessToken: String? = null,
        @SerialName("refresh_token") val refreshToken: String? = null,
        @SerialName("expires_at") val expiresAt: Long? = null,
    )
}
