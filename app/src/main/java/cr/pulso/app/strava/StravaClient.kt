package cr.pulso.app.strava

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException

class StravaClient(
    private val http: OkHttpClient = OkHttpClient(),
    apiBaseUrl: String = "https://www.strava.com/api/v3",
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val pollIntervalMs: Long = 3_000,
    private val maxPolls: Int = 40,
) {

    private val baseUrl = apiBaseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    fun uploadTcx(
        accessToken: String,
        tcxFile: File,
        name: String,
        externalId: String,
        treadmill: Boolean = false,
    ): UploadOutcome {
        val bytes = try {
            tcxFile.readBytes()
        } catch (e: IOException) {
            return UploadOutcome.Error("No se pudo leer el archivo TCX: ${e.message}")
        }

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("data_type", "tcx")
            .addFormDataPart("name", name)
            .addFormDataPart("sport_type", "Run")
            .addFormDataPart("external_id", externalId)
            // Strava has no treadmill sport type: it is a run flagged as done on a trainer.
            .addFormDataPart("trainer", if (treadmill) "1" else "0")
            .addFormDataPart(
                "file",
                tcxFile.name,
                bytes.toRequestBody("application/xml".toMediaType()),
            )
            .build()

        val uploadRequest = Request.Builder()
            .url("$baseUrl/uploads")
            .header("Authorization", "Bearer $accessToken")
            .post(multipart)
            .build()

        val uploadBody = when (val result = execute(uploadRequest, "subir el entrenamiento")) {
            is CallResult.Ok -> result.body
            is CallResult.Error -> return UploadOutcome.Error(result.message, retryable = result.retryable)
        }
        val upload = decodeUpload(uploadBody)
            ?: return UploadOutcome.Error(
                "Respuesta inválida de Strava al subir el entrenamiento: ${uploadBody.take(200)}",
            )

        errorOutcome(upload)?.let { return it }
        upload.activityId?.let { return UploadOutcome.Success(it) }
        if ("ready".equals(upload.status, ignoreCase = true)) {
            return UploadOutcome.Error("Strava marcó la subida como lista pero no devolvió activity_id")
        }
        val uploadId = upload.id
            ?: return UploadOutcome.Error("Respuesta inválida de Strava: falta id de subida")

        for (poll in 0 until maxPolls) {
            val pollRequest = Request.Builder()
                .url("$baseUrl/uploads/$uploadId")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            val pollBody = when (val result = execute(pollRequest, "consultar la subida")) {
                is CallResult.Ok -> result.body
                is CallResult.Error -> return UploadOutcome.Error(result.message, retryable = result.retryable)
            }
            val status = decodeUpload(pollBody)
                ?: return UploadOutcome.Error(
                    "Respuesta inválida de Strava al consultar la subida: ${pollBody.take(200)}",
                )

            errorOutcome(status)?.let { return it }
            status.activityId?.let { return UploadOutcome.Success(it) }
            if ("ready".equals(status.status, ignoreCase = true)) {
                return UploadOutcome.Error("Strava marcó la subida como lista pero no devolvió activity_id")
            }
            if (poll < maxPolls - 1) {
                sleep(pollIntervalMs)
            }
        }
        return UploadOutcome.Timeout(uploadId)
    }

    fun activityUrl(activityId: Long): String =
        "https://www.strava.com/activities/$activityId"

    private fun errorOutcome(response: UploadResponse): UploadOutcome.Error? {
        val message = response.error?.takeIf { it.isNotBlank() }
        if (message != null) {
            return UploadOutcome.Error(
                message = message,
                duplicate = message.contains("duplicate", ignoreCase = true),
            )
        }
        if ("error".equals(response.status, ignoreCase = true)) {
            return UploadOutcome.Error("Strava rechazó la subida")
        }
        return null
    }

    private fun execute(request: Request, action: String): CallResult {
        val response = try {
            http.newCall(request).execute()
        } catch (e: IOException) {
            return CallResult.Error("No se pudo conectar con Strava al $action: ${e.message}", retryable = true)
        }
        return try {
            response.use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    CallResult.Error(
                        "Strava respondió HTTP ${resp.code} al $action: ${body.take(200)}",
                        retryable = isTransientHttpError(resp.code),
                    )
                } else {
                    CallResult.Ok(body)
                }
            }
        } catch (e: IOException) {
            CallResult.Error("No se pudo leer la respuesta de Strava al $action: ${e.message}", retryable = true)
        }
    }

    private fun decodeUpload(body: String): UploadResponse? =
        try {
            json.decodeFromString<UploadResponse>(body)
        } catch (_: Exception) {
            null
        }

    private sealed interface CallResult {
        data class Ok(val body: String) : CallResult
        data class Error(val message: String, val retryable: Boolean) : CallResult
    }

    @Serializable
    private data class UploadResponse(
        val id: Long? = null,
        val status: String? = null,
        val error: String? = null,
        @SerialName("activity_id") val activityId: Long? = null,
    )
}
