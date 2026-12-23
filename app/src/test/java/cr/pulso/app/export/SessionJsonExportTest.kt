package cr.pulso.app.export

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.data.SessionRepository
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.data.db.TrackPointEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class SessionJsonExportTest {

    private lateinit var db: PulsoDatabase
    private lateinit var repository: SessionRepository
    private lateinit var filesDir: File

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PulsoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = SessionRepository(db)
        filesDir = Files.createTempDirectory("pulso-json").toFile()
    }

    @After
    fun tearDown() {
        db.close()
        filesDir.deleteRecursively()
    }

    private suspend fun storeSession(id: String, title: String, points: Int) {
        val steps = listOf(
            StepSpec(0, 1, 1, BlockType.WORK, Measure.TIME, value = 60, target = null),
        )
        repository.createSession(SessionPlan(id, SessionMode.INTERVAL, title, steps))
        repository.appendTrackPoints(
            List(points) { idx ->
                TrackPointEntity(id, idx, 1_000L * idx, 9.9, -84.1, 1_100.0, 4f, 3.0 * idx, 1_000L * idx, 150, 0)
            },
        )
        val summary = SessionSummary(
            sessionId = id, mode = SessionMode.INTERVAL, title = title,
            startedAtMs = 1_000_000L, endedAtMs = 1_300_000L, activeTimeMs = 300_000L, pausedMs = 0L,
            distanceMeters = 1_000.0, avgPaceSecPerKm = 300, avgHr = null, maxHr = null, freeGoals = null,
            steps = emptyList(), splits = emptyList(), completedAllSteps = true, finishedByCompletion = true,
        )
        assertTrue(repository.finishSession(id, summary, emptyList(), "", 1_300_000L))
    }

    private fun parse(file: File): JsonObject = Json.parseToJsonElement(file.readText()).jsonObject

    @Test
    fun exportsSelectedSessionsWithPlanSummaryAndFullTrack() = runBlocking {
        storeSession("a", "Con \"comillas\" y ñ", points = 3)
        storeSession("b", "Otra", points = 2)
        storeSession("c", "No elegida", points = 1)
        val settings = AppSettings(weightKg = 70.0, aiApiKey = "clave-secreta", stravaAccessToken = "token-secreto")

        val file = SessionJsonExport.export(repository, settings, listOf("a", "b"), filesDir).getOrThrow()

        val root = parse(file)
        assertEquals("pulso-sessions", root.getValue("format").jsonPrimitive.content)
        val sessions = root.getValue("sessions").jsonArray.map { it.jsonObject }
        assertEquals(listOf("a", "b"), sessions.map { it.getValue("id").jsonPrimitive.content })
        val first = sessions.first()
        assertEquals("Con \"comillas\" y ñ", first.getValue("title").jsonPrimitive.content)
        assertEquals("1970-01-01T00:16:40Z", first.getValue("startedAt").jsonPrimitive.content)
        assertEquals(73, first.getValue("estimatedCaloriesKcal").jsonPrimitive.int)
        assertEquals(1, first.getValue("plan").jsonObject.getValue("steps").jsonArray.size)
        assertEquals(300, first.getValue("summary").jsonObject.getValue("avgPaceSecPerKm").jsonPrimitive.int)
        assertEquals(JsonNull, first.getValue("avgHr"))
        val points = first.getValue("trackPoints").jsonArray
        assertEquals(3, points.size)
        assertEquals(150, points.last().jsonObject.getValue("heartRate").jsonPrimitive.int)
        assertFalse(file.readText().contains("secret"))
    }

    @Test
    fun missingSessionFailsWithoutLeavingAPartialFile() = runBlocking {
        storeSession("a", "Una", points = 1)

        val result = SessionJsonExport.export(repository, AppSettings(), listOf("a", "zzz"), filesDir)

        assertTrue(result.isFailure)
        assertTrue(TcxExport.exportsDir(filesDir).listFiles().orEmpty().isEmpty())
    }
}
