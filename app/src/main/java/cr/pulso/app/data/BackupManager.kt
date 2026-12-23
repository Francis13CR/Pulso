package cr.pulso.app.data

import androidx.room.withTransaction
import cr.pulso.app.BuildConfig
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.WorkoutTemplate
import cr.pulso.app.core.model.Zones
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.data.db.SessionEntity
import cr.pulso.app.data.db.SessionStepEntity
import cr.pulso.app.data.db.TrackPointEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@Serializable
data class BackupManifest(
    val format: String,
    val formatVersion: Int,
    val appVersion: String,
    val createdAtMs: Long,
    val sessions: Int,
    val templates: Int,
)

data class RestoreResult(val sessionsAdded: Int, val templatesAdded: Int)

/**
 * Full copy of the user's data in one ZIP: settings, routines and every finished session with its
 * track. Credentials (Strava, AI key) are never written, because the file is meant to be stored
 * outside the phone. Restoring only adds what is missing; it never deletes or overwrites a session.
 */
class BackupManager(
    private val db: PulsoDatabase,
    private val settingsRepository: SettingsRepository,
    private val templateRepository: TemplateRepository,
) {
    @Serializable
    private data class SessionBackup(
        val session: SessionEntity,
        val steps: List<SessionStepEntity>,
        val points: List<TrackPointEntity>,
    )

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    suspend fun write(target: File, nowMs: Long = System.currentTimeMillis()): Result<BackupManifest> =
        guarded("No se pudo crear el respaldo") {
            val dao = db.sessionDao()
            val sessions = dao.observeHistory().first()
            val templates = templateRepository.observeTemplates().first()
            val manifest = BackupManifest(
                format = FORMAT,
                formatVersion = FORMAT_VERSION,
                appVersion = BuildConfig.VERSION_NAME,
                createdAtMs = nowMs,
                sessions = sessions.size,
                templates = templates.size,
            )
            ZipOutputStream(target.outputStream().buffered()).use { zip ->
                zip.entry(MANIFEST, json.encodeToString(manifest))
                zip.entry(SETTINGS, json.encodeToString(settingsRepository.current().withoutCredentials()))
                zip.entry(TEMPLATES, json.encodeToString(templates))
                sessions.forEachIndexed { index, session ->
                    val backup = SessionBackup(
                        // The TCX lives in this phone's storage and is regenerated when needed.
                        session = session.copy(tcxPath = null, checkpointJson = null),
                        steps = dao.getSteps(session.id),
                        points = dao.getTrackPoints(session.id),
                    )
                    zip.entry(sessionEntry(index), json.encodeToString(backup))
                }
            }
            manifest
        }

    /** Reads the whole file, so a damaged or foreign one is rejected before anything is touched. */
    suspend fun inspect(source: File): Result<BackupManifest> = guarded("El archivo no es un respaldo válido") {
        ZipFile(source).use { zip ->
            val manifest = zip.manifest()
            json.decodeFromString<AppSettings>(zip.text(SETTINGS))
            check(json.decodeFromString<List<WorkoutTemplate>>(zip.text(TEMPLATES)).size == manifest.templates) {
                "faltan rutinas"
            }
            repeat(manifest.sessions) { zip.session(it) }
            manifest
        }
    }

    suspend fun restore(source: File): Result<RestoreResult> = guarded("No se pudo restaurar el respaldo") {
        ZipFile(source).use { zip ->
            val manifest = zip.manifest()
            val settings = json.decodeFromString<AppSettings>(zip.text(SETTINGS))
            val templates = json.decodeFromString<List<WorkoutTemplate>>(zip.text(TEMPLATES))
            val dao = db.sessionDao()
            val existing = templateRepository.observeTemplates().first().map { it.content() }.toMutableSet()
            val result = db.withTransaction {
                var sessionsAdded = 0
                repeat(manifest.sessions) { index ->
                    val backup = zip.session(index)
                    if (dao.insertSession(backup.session) != -1L) {
                        dao.insertSteps(backup.steps)
                        dao.insertTrackPoints(backup.points)
                        sessionsAdded++
                    }
                }
                var templatesAdded = 0
                templates.forEach { template ->
                    if (existing.add(template.content())) {
                        templateRepository.saveTemplate(template.content())
                        templatesAdded++
                    }
                }
                RestoreResult(sessionsAdded, templatesAdded)
            }
            settingsRepository.update { current -> settings.restoredOver(current) }
            result
        }
    }

    /** Database ids differ between phones, so routines are compared by what they contain. */
    private fun WorkoutTemplate.content(): WorkoutTemplate =
        copy(id = 0, blocks = blocks.map { it.copy(id = 0) })

    private fun AppSettings.withoutCredentials(): AppSettings = copy(
        stravaClientId = null,
        stravaClientSecret = null,
        stravaAccessToken = null,
        stravaRefreshToken = null,
        stravaExpiresAtSec = null,
        aiApiKey = null,
    )

    private fun AppSettings.restoredOver(current: AppSettings): AppSettings = copy(
        zones = if (Zones.validate(zones).isEmpty()) zones else current.zones,
        stravaClientId = current.stravaClientId,
        stravaClientSecret = current.stravaClientSecret,
        stravaAccessToken = current.stravaAccessToken,
        stravaRefreshToken = current.stravaRefreshToken,
        stravaExpiresAtSec = current.stravaExpiresAtSec,
        aiApiKey = current.aiApiKey,
        onboardingDone = current.onboardingDone || onboardingDone,
        templatesSeeded = true,
        lastBackupAtMs = current.lastBackupAtMs,
    )

    private fun ZipFile.manifest(): BackupManifest {
        val manifest = json.decodeFromString<BackupManifest>(text(MANIFEST))
        check(manifest.format == FORMAT) { "no lo creó Pulso" }
        check(manifest.formatVersion <= FORMAT_VERSION) { "lo creó una versión más nueva de Pulso" }
        return manifest
    }

    private fun ZipFile.session(index: Int): SessionBackup {
        val backup = json.decodeFromString<SessionBackup>(text(sessionEntry(index)))
        val id = backup.session.id
        check(
            backup.session.status == SessionStatus.FINISHED.name &&
                backup.steps.all { it.sessionId == id } && backup.points.all { it.sessionId == id },
        ) { "una sesión está dañada" }
        return backup
    }

    private fun ZipFile.text(name: String): String {
        val entry = getEntry(name) ?: error("falta $name")
        return getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun ZipOutputStream.entry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private suspend fun <T> guarded(message: String, block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // check() and error() carry a reason written for the user; other failures do not.
                val reason = (e as? IllegalStateException)?.message?.let { ": $it" }.orEmpty()
                Result.failure(IllegalStateException("$message$reason.", e))
            }
        }

    companion object {
        const val MIME_TYPE = "application/zip"
        private const val FORMAT = "pulso-backup"
        private const val FORMAT_VERSION = 1
        private const val MANIFEST = "manifest.json"
        private const val SETTINGS = "settings.json"
        private const val TEMPLATES = "templates.json"

        private fun sessionEntry(index: Int) = "sessions/$index.json"
    }
}
