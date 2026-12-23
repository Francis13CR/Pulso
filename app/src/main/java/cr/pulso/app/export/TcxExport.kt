package cr.pulso.app.export

import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.CalorieEstimator
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.TrackPointRecord
import cr.pulso.app.data.SessionDetail
import cr.pulso.app.data.SessionRepository
import cr.pulso.app.data.db.TrackPointEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shared TCX resolution/regeneration used by both the share action and the Strava
 * uploader. Regenerates the TCX from the persisted summary + track points whenever
 * the summary is available so exports always use the current writer; falls back to
 * the file written at finish time when regeneration is not possible.
 */
object TcxExport {

    const val EXPORTS_DIR = "exports"

    fun exportsDir(filesDir: File): File = File(filesDir, EXPORTS_DIR)

    fun exportFile(filesDir: File, sessionId: String): File =
        File(exportsDir(filesDir), "$sessionId.tcx")

    suspend fun resolveTcxFile(
        sessionRepository: SessionRepository,
        detail: SessionDetail,
        filesDir: File,
        settings: AppSettings,
    ): Result<File> {
        val sessionId = detail.session.id
        val existing = detail.session.tcxPath
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)
            ?.takeIf { it.isFile && it.canRead() && it.length() > 0L }
        val summary = detail.summary
        if (summary != null) {
            return try {
                val points = withContext(Dispatchers.IO) {
                    sessionRepository.getTrackPoints(sessionId).map { it.toRecord() }
                }
                val file = withContext(Dispatchers.IO) {
                    write(
                        summary = summary,
                        points = points,
                        filesDir = filesDir,
                        sessionId = sessionId,
                        caloriesKcal = CalorieEstimator.estimate(summary, settings),
                    )
                }
                Result.success(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (existing != null) {
                    Result.success(existing)
                } else {
                    Result.failure(IllegalStateException("No se pudo generar el archivo TCX.", e))
                }
            }
        }
        return if (existing != null) {
            Result.success(existing)
        } else {
            Result.failure(IllegalStateException("No se pudo generar el archivo TCX."))
        }
    }

    fun write(
        summary: SessionSummary,
        points: List<TrackPointRecord>,
        filesDir: File,
        sessionId: String,
        caloriesKcal: Int? = null,
    ): File {
        val xml = TcxWriter.write(summary, points, caloriesKcal)
        val dir = exportsDir(filesDir)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("No se pudo crear la carpeta de exportaciones")
        }
        val target = exportFile(filesDir, sessionId)
        val temp = File(dir, "$sessionId.tcx.tmp")
        temp.writeText(xml, Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        return target
    }

    /**
     * Deletes the app's exported TCX for [sessionId] (and [tcxPath] only when it
     * lives inside the app's exports directory). Never touches files outside it.
     */
    fun deleteExportedFile(filesDir: File, tcxPath: String?, sessionId: String): Boolean {
        var deleted = false
        val dir = try {
            exportsDir(filesDir).canonicalFile
        } catch (_: Exception) {
            exportsDir(filesDir).absoluteFile
        }
        val sessionFile = File(dir, "$sessionId.tcx")
        val tempFile = File(dir, "$sessionId.tcx.tmp")
        runCatching { if (tempFile.exists()) tempFile.delete() }
        runCatching { if (sessionFile.exists() && sessionFile.delete()) deleted = true }
        if (!tcxPath.isNullOrBlank()) {
            val candidate = try {
                File(tcxPath).canonicalFile
            } catch (_: Exception) {
                null
            }
            if (candidate != null && candidate.parentFile == dir) {
                runCatching { if (candidate.exists() && candidate.delete()) deleted = true }
            }
        }
        return deleted
    }

    internal fun TrackPointEntity.toRecord(): TrackPointRecord = TrackPointRecord(
        timeMs = timeMs,
        latitude = latitude,
        longitude = longitude,
        elevationM = elevationM,
        accuracyM = accuracyM,
        distanceMeters = distanceMeters,
        activeTimeMs = activeTimeMs,
        heartRate = heartRate,
        stepIndex = stepIndex,
        cadence = cadence,
    )
}
