package cr.pulso.app.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AiModel(val id: String, val name: String)

/**
 * Pure JVM client for the OpenCode Go inference API (OpenAI-compatible).
 *
 * Expected failures are returned as [Result.failure] with a user-facing Spanish
 * message; secret API keys are never logged. No network call is made when
 * [analyze] inputs are blank or when [listModels] fails.
 */
class OpenCodeGoClient(
    private val http: OkHttpClient = defaultHttpClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = "Pulso-Android",
) {
    private val root = baseUrl.trimEnd('/')
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun listModels(apiKey: String? = null): Result<List<AiModel>> {
        val builder = Request.Builder()
            .url("$root/v1/models")
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .get()
        val trimmedKey = apiKey?.trim().orEmpty()
        if (trimmedKey.isNotEmpty()) {
            builder.header("Authorization", "Bearer $trimmedKey")
        }
        return when (val response = execute(builder.build())) {
            is HttpResult.Ok -> parseModels(response.body)
            is HttpResult.Error -> Result.failure(IllegalStateException(response.message))
        }
    }

    suspend fun analyze(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        sessionKey: String? = null,
    ): Result<String> {
        val key = apiKey.trim()
        val modelId = model.trim()
        val system = systemPrompt.trim()
        val user = userPrompt.trim()
        if (key.isEmpty()) {
            return Result.failure(
                IllegalStateException("Configura tu API key de OpenCode Go en Ajustes."),
            )
        }
        if (modelId.isEmpty()) {
            return Result.failure(
                IllegalStateException("Selecciona un modelo de OpenCode Go en Ajustes."),
            )
        }
        if (system.isEmpty() || user.isEmpty()) {
            return Result.failure(
                IllegalStateException("No hay datos suficientes para analizar este entrenamiento."),
            )
        }

        val payload = ChatRequest(
            model = modelId,
            messages = listOf(
                ChatMessage(role = "system", content = system),
                ChatMessage(role = "user", content = user),
            ),
        )
        val body = json.encodeToString(ChatRequest.serializer(), payload)
            .toRequestBody(JSON_MEDIA_TYPE)
        val builder = Request.Builder()
            .url("$root/openai/v1/chat/completions")
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .post(body)
        sessionKey?.trim()?.takeIf { it.isNotEmpty() }?.let { session ->
            builder.header("x-opencode-session", session)
        }

        return when (val response = execute(builder.build())) {
            is HttpResult.Error -> Result.failure(IllegalStateException(response.message))
            is HttpResult.Ok -> parseAnalysis(response.body)
        }
    }

    private fun parseModels(body: String): Result<List<AiModel>> {
        val decoded = try {
            json.decodeFromString(ModelsResponse.serializer(), body)
        } catch (_: Exception) {
            return Result.failure(
                IllegalStateException("Respuesta inválida de OpenCode Go al listar modelos."),
            )
        }
        val models = decoded.data
            .filter { it.type?.trim()?.equals("chat", ignoreCase = true) == true }
            .mapNotNull { entry ->
                val id = entry.id?.trim().orEmpty()
                if (id.isEmpty()) {
                    null
                } else {
                    val name = entry.name?.trim()?.takeIf { it.isNotEmpty() } ?: id
                    AiModel(id = id, name = name)
                }
            }
            .distinctBy { it.id }
        return Result.success(models)
    }

    private fun parseAnalysis(body: String): Result<String> {
        val decoded = try {
            json.decodeFromString(ChatResponse.serializer(), body)
        } catch (_: Exception) {
            return Result.failure(
                IllegalStateException("Respuesta inválida de OpenCode Go."),
            )
        }
        val content = decoded.choices.firstOrNull()?.message?.content
        val text = extractContent(content).trim()
        if (text.isEmpty()) {
            return Result.failure(
                IllegalStateException("OpenCode Go devolvió una respuesta vacía."),
            )
        }
        return Result.success(text)
    }

    private fun extractContent(element: JsonElement?): String {
        if (element == null || element is JsonNull) return ""
        return when (element) {
            is JsonPrimitive -> if (element.isString) element.content else ""
            is JsonArray -> element.mapNotNull { part ->
                when (part) {
                    is JsonObject -> (part["text"] as? JsonPrimitive)
                        ?.takeIf { it.isString }
                        ?.content
                    is JsonPrimitive -> if (part.isString) part.content else null
                    else -> null
                }
            }.joinToString("")
            else -> ""
        }
    }

    private suspend fun execute(request: Request): HttpResult = withContext(Dispatchers.IO) {
        try {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    HttpResult.Ok(body)
                } else {
                    HttpResult.Error(httpErrorMessage(response.code, body))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            HttpResult.Error(NETWORK_ERROR_MESSAGE)
        } catch (_: Exception) {
            HttpResult.Error("No se pudo completar la solicitud a OpenCode Go.")
        }
    }

    private fun httpErrorMessage(code: Int, body: String): String = when (code) {
        401, 403 -> INVALID_KEY_MESSAGE
        429 -> RATE_LIMIT_MESSAGE
        else -> {
            val serverMessage = serverErrorMessage(body)
            if (serverMessage != null) {
                "OpenCode Go respondió HTTP $code: $serverMessage"
            } else {
                "OpenCode Go respondió HTTP $code."
            }
        }
    }

    private fun serverErrorMessage(body: String): String? {
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        val error = root["error"]
        val errorMessage = when (error) {
            is JsonObject -> (error["message"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
            is JsonPrimitive -> if (error.isString) error.content else null
            else -> null
        }
        val topMessage = (root["message"] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
        return (errorMessage ?: topMessage)?.trim()?.takeIf { it.isNotEmpty() }?.take(300)
    }

    private sealed interface HttpResult {
        data class Ok(val body: String) : HttpResult
        data class Error(val message: String) : HttpResult
    }

    @Serializable
    private data class ModelsResponse(
        val data: List<ModelEntry> = emptyList(),
    )

    @Serializable
    private data class ModelEntry(
        val id: String? = null,
        val name: String? = null,
        val type: String? = null,
    )

    @Serializable
    private data class ChatRequest(
        val model: String,
        val messages: List<ChatMessage>,
        val temperature: Double = 0.35,
        val stream: Boolean = false,
    )

    @Serializable
    private data class ChatMessage(
        val role: String,
        val content: String,
    )

    @Serializable
    private data class ChatResponse(
        val choices: List<ChatChoice> = emptyList(),
    )

    @Serializable
    private data class ChatChoice(
        val message: ChatMessageResponse? = null,
    )

    @Serializable
    private data class ChatMessageResponse(
        val content: JsonElement? = null,
    )

    companion object {
        const val DEFAULT_BASE_URL = "https://opencode.ai/inference/go"
        const val INVALID_KEY_MESSAGE =
            "La API key de OpenCode Go no es válida o no tiene acceso a este modelo."
        const val RATE_LIMIT_MESSAGE =
            "OpenCode Go alcanzó un límite de uso. Espera un momento e intenta de nuevo."
        const val NETWORK_ERROR_MESSAGE =
            "No se pudo conectar con OpenCode Go. Revisa tu conexión e intenta de nuevo."

        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}
