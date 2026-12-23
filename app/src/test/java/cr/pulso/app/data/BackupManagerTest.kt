package cr.pulso.app.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.analysis.BestEffortsStore
import cr.pulso.app.analysis.HrTime
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.WorkoutBlock
import cr.pulso.app.core.model.WorkoutTemplate
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.data.db.TrackPointEntity
import cr.pulso.app.session.Plans
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class BackupManagerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val phones = mutableListOf<Phone>()

    private inner class Phone {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), PulsoDatabase::class.java,
        ).allowMainThreadQueries().build()
        private val dir = folder.newFolder()
        val settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(dir, "s.preferences_pb") },
        )
        val templates = TemplateRepository(db)
        val sessions = SessionRepository(db)
        val backup = BackupManager(db, settings, templates)

        init {
            phones += this
        }
    }

    @After
    fun tearDown() {
        phones.forEach { it.db.close() }
        scope.cancel()
    }

    private fun interval(id: String): SessionPlan = Plans.vo2().copy(sessionId = id)

    private suspend fun Phone.store(plan: SessionPlan, startedAtMs: Long, points: Int = 50) {
        sessions.createSession(plan)
        sessions.appendTrackPoints(
            List(points) { i ->
                TrackPointEntity(
                    sessionId = plan.sessionId, idx = i, timeMs = startedAtMs + i * 1_000L,
                    latitude = if (i % 2 == 0) 9.9 else null, longitude = if (i % 2 == 0) -84.1 else null,
                    elevationM = null, accuracyM = 4f, distanceMeters = 30.0 * i, activeTimeMs = 1_000L * i,
                    heartRate = if (i < 10) null else 150, stepIndex = null, cadence = 170,
                )
            },
        )
        val summary = SessionSummary(
            sessionId = plan.sessionId, mode = plan.mode, title = plan.title, startedAtMs = startedAtMs,
            endedAtMs = startedAtMs + 60_000L, activeTimeMs = 49_000L, pausedMs = 0L, distanceMeters = 1_470.0,
            avgPaceSecPerKm = 33, avgHr = 150, maxHr = 150, freeGoals = null, steps = emptyList(),
            splits = emptyList(), completedAllSteps = true, finishedByCompletion = true,
        )
        assertTrue(sessions.finishSession(plan.sessionId, summary, emptyList(), "/data/viejo/a.tcx", startedAtMs))
    }

    private val template = WorkoutTemplate(
        name = "Series ñ",
        blocks = listOf(WorkoutBlock(order = 0, type = BlockType.WORK, measure = Measure.TIME, value = 180, repeats = 4)),
    )

    private suspend fun Phone.fill() {
        store(interval("a"), 1_000_000L)
        store(SessionPlan("b", SessionMode.FREE, "Libre", treadmillSpeedKmh = 9.5), 2_000_000L)
        sessions.createSession(SessionPlan("en-curso", SessionMode.FREE, "Sin terminar"))
        templates.saveTemplate(template)
        settings.update {
            it.copy(
                weightKg = 70.0, metronomeSpm = 170, stravaClientId = "ID-SECRETO", stravaClientSecret = "SECRETO-1",
                stravaAccessToken = "SECRETO-2", stravaRefreshToken = "SECRETO-3", stravaExpiresAtSec = 99L,
                aiApiKey = "SECRETO-4",
            )
        }
    }

    @Test
    fun restoresEverythingOnAnotherPhoneAndNeverTwice() = runBlocking {
        val old = Phone().apply { fill() }
        val file = folder.newFile("r.zip")
        val manifest = old.backup.write(file, nowMs = 5L).getOrThrow()
        assertEquals(2, manifest.sessions)
        assertEquals(1, manifest.templates)
        assertEquals(manifest, old.backup.inspect(file).getOrThrow())

        val new = Phone()
        new.settings.update { it.copy(aiApiKey = "clave-nueva") }
        assertEquals(RestoreResult(2, 1), new.backup.restore(file).getOrThrow())

        for (id in listOf("a", "b")) {
            val dao = new.db.sessionDao()
            assertEquals(old.db.sessionDao().getSession(id)!!.copy(tcxPath = null), dao.getSession(id))
            assertEquals(old.db.sessionDao().getSteps(id), dao.getSteps(id))
            assertEquals(old.db.sessionDao().getTrackPoints(id), dao.getTrackPoints(id))
        }
        assertNull(new.db.sessionDao().getSession("en-curso"))
        assertEquals("Series ñ", new.templates.observeTemplates().first().single().name)
        val settings = new.settings.current()
        assertEquals(70.0, settings.weightKg!!, 0.0)
        assertEquals(170, settings.metronomeSpm)
        assertEquals("clave-nueva", settings.aiApiKey)
        assertNull(settings.stravaAccessToken)

        assertEquals(RestoreResult(0, 0), new.backup.restore(file).getOrThrow())
        assertEquals(2, new.db.sessionDao().observeHistory().first().size)
    }

    @Test
    fun neverWritesCredentials() = runBlocking {
        val phone = Phone().apply { fill() }
        val file = folder.newFile("r.zip")
        phone.backup.write(file).getOrThrow()
        ZipFile(file).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                val text = zip.getInputStream(entry).readBytes().toString(Charsets.UTF_8)
                assertFalse(entry.name, text.contains("SECRETO"))
            }
        }
    }

    @Test
    fun rejectsForeignDamagedAndNewerFilesWithoutTouchingAnything() = runBlocking {
        val phone = Phone().apply { fill() }
        val good = folder.newFile("r.zip")
        phone.backup.write(good).getOrThrow()

        val text = folder.newFile("nota.txt").apply { writeText("hola") }
        val cut = folder.newFile("cortado.zip").apply { writeBytes(good.readBytes().copyOf(good.length().toInt() / 2)) }
        val other = folder.newFile("otro.zip")
        ZipOutputStream(other.outputStream()).use {
            it.putNextEntry(ZipEntry("foto.txt"))
            it.write(1)
        }
        val newer = folder.newFile("nuevo.zip")
        ZipFile(good).use { zip ->
            ZipOutputStream(newer.outputStream()).use { out ->
                zip.entries().asSequence().forEach { entry ->
                    out.putNextEntry(ZipEntry(entry.name))
                    val content = zip.getInputStream(entry).readBytes().toString(Charsets.UTF_8)
                    out.write(content.replace("\"formatVersion\":1", "\"formatVersion\":2").toByteArray())
                }
            }
        }
        val target = Phone()
        for (file in listOf(text, cut, other, newer)) {
            assertTrue(file.name, target.backup.inspect(file).isFailure)
            assertTrue(file.name, target.backup.restore(file).isFailure)
        }
        assertTrue(target.backup.inspect(newer).exceptionOrNull()!!.message!!.contains("versión más nueva"))
        assertTrue(target.db.sessionDao().observeHistory().first().isEmpty())
        assertNull(target.settings.current().weightKg)
    }

    @Test
    fun invalidZonesInTheFileKeepTheCurrentOnes() = runBlocking {
        val source = Phone()
        source.settings.update { it.copy(zones = listOf(HrZone(1, 200, 100))) }
        val file = folder.newFile("r.zip")
        source.backup.write(file).getOrThrow()
        val target = Phone()
        val before = target.settings.current().zones
        target.backup.restore(file).getOrThrow()
        assertEquals(before, target.settings.current().zones)
    }

    @Test
    fun histogramCreditsEachPointUntilTheNextWithoutLongGaps() = runBlocking {
        val phone = Phone().apply { store(interval("a"), 1_000_000L) }
        phone.sessions.appendTrackPoints(
            listOf(TrackPointEntity("a", 50, 9_000_000L, null, null, null, 4f, 1_470.0, 500_000L, 160, null)),
        )
        // Points 10..48 last 1 s each; point 49 is followed by a long gap, capped at 10 s.
        assertEquals(listOf(HrTime(150, 49_000L)), phone.sessions.getHrHistogram(listOf("a")))
        assertTrue(phone.sessions.getHrHistogram(emptyList()).isEmpty())
    }

    @Test
    fun findsEarlierRunsOfTheSameRoutineNewestFirst() = runBlocking {
        val phone = Phone()
        phone.store(interval("vieja"), 1_000_000L)
        phone.store(interval("reciente"), 2_000_000L)
        phone.store(Plans.interval(listOf(Plans.step(value = 60)), id = "distinta"), 2_500_000L)
        phone.store(interval("hoy"), 3_000_000L)
        phone.store(interval("despues"), 4_000_000L)
        val detail = phone.sessions.getSessionDetail("hoy")!!
        assertEquals(
            listOf("reciente", "vieja"),
            phone.sessions.getEarlierSameRoutine(detail).map { it.session.id },
        )
    }

    @Test
    fun bestMarksSkipTreadmillAndSurviveADeletedSession() = runBlocking {
        val phone = Phone()
        phone.store(interval("a"), 1_000_000L)
        phone.store(SessionPlan("cinta", SessionMode.FREE, "Cinta", treadmillSpeedKmh = 20.0), 2_000_000L)
        val store = BestEffortsStore(phone.sessions, File(folder.root, "marcas.json"))
        val history = phone.db.sessionDao().observeHistory().first()
        repeat(2) {
            val marks = store.bestMarks(history)
            assertEquals(setOf(1_000), marks.keys)
            assertEquals("a", marks.getValue(1_000).sessionId)
            assertEquals(33_333.0, marks.getValue(1_000).timeMs.toDouble(), 5.0)
        }
        assertTrue(store.bestMarks(history.filter { it.id != "a" }).isEmpty())
    }
}
