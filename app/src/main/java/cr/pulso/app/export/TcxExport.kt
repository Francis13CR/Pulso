package cr.pulso.app.export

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
 * uploader. Prefers the TCX written at finish time and regenerates it lazily from
 * the persisted summary + track points when the file is missing.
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
    ): Result<File> {
        val sessionId = detail.session.id
        val existingPath = detail.session.tcxPath
        if (!existingPath.isNullOrBlank()) {
            val existing = File(existingPath)
            if (existing.isFile && existing.canRead() && existing.length() > 0L) {
                return Result.success(existing)
            }
        }
        val summary = detail.summary
            ?: return Result.failure(IllegalStateException("No se pudo generar el archivo TCX."))
        return try {
            val points = withContext(Dispatchers.IO) {
                sessionRepository.getTrackPoints(sessionId).map { it.toRecord() }
            }
            val file = withContext(Dispatchers.IO) {
                write(summary, points, filesDir, sessionId)
            }
            Result.success(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException("No se pudo generar el archivo TCX.", e))
        }
    }

    fun write(
        summary: SessionSummary,
        points: List<TrackPointRecord>,
        filesDir: File,
        sessionId: String,
    ): File {
        val xml = TcxWriter.write(summary, points)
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

    private fun TrackPointEntity.toRecord(): TrackPointRecord = TrackPointRecord(
        timeMs = timeMs,
        latitude = latitude,
        longitude = longitude,
        elevationM = elevationM,
        accuracyM = accuracyM,
        distanceMeters = distanceMeters,
        activeTimeMs = activeTimeMs,
        heartRate = heartRate,
        stepIndex = stepIndex,
    )
}
