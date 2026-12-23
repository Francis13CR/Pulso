package cr.pulso.app.export

import cr.pulso.app.BuildConfig
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.CalorieEstimator
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.TrackPointRecord
import cr.pulso.app.data.SessionDetail
import cr.pulso.app.data.SessionRepository
import cr.pulso.app.data.db.TrackPointEntity
import cr.pulso.app.export.TcxExport.toRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class ExportedStravaState(
    val uploadStatus: String,
    val activityId: Long?,
    val error: String?,
)

/** Everything Pulso stores about one session; never includes settings, tokens or API keys. */
@Serializable
data class ExportedSession(
    val id: String,
    val title: String,
    val mode: String,
    val status: String,
    val startedAt: String?,
    val endedAt: String?,
    val startedAtMs: Long,
    val endedAtMs: Long?,
    val activeTimeMs: Long,
    val pausedMs: Long,
    val distanceMeters: Double,
    val avgPaceSecPerKm: Int?,
    val avgHr: Int?,
    val maxHr: Int?,
    val avgCadence: Int?,
    val treadmill: Boolean,
    val estimatedCaloriesKcal: Int?,
    val completedAllSteps: Boolean?,
    val strava: ExportedStravaState,
    val plan: SessionPlan,
    val summary: SessionSummary?,
    val trackPoints: List<TrackPointRecord>,
)

object SessionJsonExport {

    const val MIME_TYPE = "application/json"
    private const val FORMAT_VERSION = 1
    private const val FILE_PREFIX = "pulso-sesiones-"
    private const val STALE_EXPORT_MS = 24L * 60L * 60L * 1000L

    private val ExportJson = Json { encodeDefaults = true }
    private val fileNameFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)

    /** Writes [sessionIds] to one JSON file, loading a single session (and its track) at a time. */
    suspend fun export(
        sessionRepository: SessionRepository,
        settings: AppSettings,
        sessionIds: List<String>,
        filesDir: File,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = TcxExport.exportsDir(filesDir)
        if (!dir.exists() && !dir.mkdirs()) {
            return@withContext Result.failure(
                IllegalStateException("No se pudo crear la carpeta de exportaciones."),
            )
        }
        deleteStaleExports(dir, nowMs)
        val stamp = fileNameFormatter.format(Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))
        val target = File(dir, "$FILE_PREFIX$stamp.json")
        var completed = false
        try {
            target.bufferedWriter(Charsets.UTF_8).use { writer ->
                writeHeader(writer, nowMs)
                sessionIds.forEachIndexed { index, id ->
                    val detail = sessionRepository.getSessionDetail(id)
                        ?: throw IllegalStateException("Una de las sesiones ya no existe.")
                    if (index > 0) writer.write(",")
                    writer.write("\n")
                    val session = toExported(detail, sessionRepository.getTrackPoints(id), settings)
                    writer.write(ExportJson.encodeToString(session))
                }
                writer.write("\n]}\n")
            }
            completed = true
            Result.success(target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("No se pudo generar el JSON: ${e.message ?: "error desconocido"}", e),
            )
        } finally {
            if (!completed) target.delete()
        }
    }

    private fun writeHeader(writer: Writer, nowMs: Long) {
        writer.write("{\"format\":\"pulso-sessions\",\"formatVersion\":$FORMAT_VERSION,")
        writer.write("\"appVersion\":${ExportJson.encodeToString(BuildConfig.VERSION_NAME)},")
        writer.write("\"exportedAt\":\"${Instant.ofEpochMilli(nowMs)}\",\"sessions\":[")
    }

    private fun toExported(
        detail: SessionDetail,
        points: List<TrackPointEntity>,
        settings: AppSettings,
    ): ExportedSession {
        val session = detail.session
        return ExportedSession(
            id = session.id,
            title = session.title,
            mode = session.mode,
            status = session.status,
            startedAt = session.startedAtMs.takeIf { it > 0L }?.let(::isoTime),
            endedAt = session.endedAtMs?.let(::isoTime),
            startedAtMs = session.startedAtMs,
            endedAtMs = session.endedAtMs,
            activeTimeMs = session.activeTimeMs,
            pausedMs = session.pausedMs,
            distanceMeters = session.distanceMeters,
            avgPaceSecPerKm = session.avgPaceSecPerKm,
            avgHr = session.avgHr,
            maxHr = session.maxHr,
            avgCadence = detail.summary?.avgCadence,
            treadmill = session.treadmillSpeedKmh != null,
            estimatedCaloriesKcal = CalorieEstimator.estimate(
                session.distanceMeters,
                session.activeTimeMs,
                session.avgHr,
                settings,
            ),
            completedAllSteps = session.completedAllSteps,
            strava = ExportedStravaState(
                uploadStatus = session.uploadStatus,
                activityId = session.stravaActivityId,
                error = session.uploadError,
            ),
            plan = detail.plan,
            summary = detail.summary,
            trackPoints = points.map { it.toRecord() },
        )
    }

    private fun isoTime(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()

    /** Exports are throwaway copies; keep recent ones because another app may still be reading them. */
    private fun deleteStaleExports(dir: File, nowMs: Long) {
        dir.listFiles { file -> file.name.startsWith(FILE_PREFIX) && file.name.endsWith(".json") }
            ?.filter { nowMs - it.lastModified() > STALE_EXPORT_MS }
            ?.forEach { it.delete() }
    }
}
