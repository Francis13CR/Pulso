package cr.pulso.app.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.FreeGoalsResult
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.KilometerSplit
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.RangeStats
import cr.pulso.app.core.model.RepResult
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.core.model.WorkoutBlock
import cr.pulso.app.core.model.WorkoutTemplate
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.core.model.DEFAULT_OPENCODE_GO_MODEL
import cr.pulso.app.core.model.DEFAULT_ZONES
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.data.db.TrackPointEntity
import cr.pulso.app.session.EngineCheckpoint
import cr.pulso.app.workout.WorkoutValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class DataLayerTest {

    private lateinit var context: Context
    private lateinit var db: PulsoDatabase
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PulsoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ---------- fixtures ----------

    private fun block(
        order: Int = 0,
        type: BlockType = BlockType.WORK,
        measure: Measure = Measure.TIME,
        value: Int = 180,
        repeats: Int = 1,
        restEnabled: Boolean = false,
        restMeasure: Measure = Measure.TIME,
        restValue: Int = 0,
        targetType: TargetType = TargetType.NONE,
        targetLow: Int = 0,
        targetHigh: Int = 0,
        hrCheckLow: Int? = null,
        hrCheckHigh: Int? = null,
    ) = WorkoutBlock(
        order = order,
        type = type,
        measure = measure,
        value = value,
        repeats = repeats,
        restEnabled = restEnabled,
        restMeasure = restMeasure,
        restValue = restValue,
        targetType = targetType,
        targetLow = targetLow,
        targetHigh = targetHigh,
        hrCheckLow = hrCheckLow,
        hrCheckHigh = hrCheckHigh,
    )

    private fun sampleSteps(): List<StepSpec> = listOf(
        StepSpec(0, 1, 1, BlockType.WARMUP, Measure.TIME, 720, null),
        StepSpec(
            blockIndex = 1,
            repetition = 1,
            repetitions = 2,
            kind = BlockType.WORK,
            measure = Measure.TIME,
            value = 180,
            target = GoalTarget.Pace(350, 365),
            hrCheckLow = 180,
            hrCheckHigh = 186,
        ),
        StepSpec(1, 1, 2, BlockType.REST, Measure.TIME, 120, null),
        StepSpec(
            blockIndex = 1,
            repetition = 2,
            repetitions = 2,
            kind = BlockType.WORK,
            measure = Measure.TIME,
            value = 180,
            target = GoalTarget.Pace(350, 365),
            hrCheckLow = 180,
            hrCheckHigh = 186,
        ),
    )

    private fun intervalPlan(
        id: String = "s-1",
        title: String = "VO2 4×3 min",
        steps: List<StepSpec> = sampleSteps(),
    ) = SessionPlan(id, SessionMode.INTERVAL, title, steps, null)

    private fun freePlan(
        id: String = "free-1",
        goals: FreeRunGoals? = FreeRunGoals(
            distanceMeters = 5_000,
            pace = GoalTarget.Pace(330, 360),
            hr = GoalTarget.HeartRate(140, 152),
        ),
        steps: List<StepSpec> = emptyList(),
    ) = SessionPlan(id, SessionMode.FREE, "Carrera libre", steps, goals)

    private fun checkpoint(
        sessionId: String,
        status: SessionStatus = SessionStatus.RUNNING,
        activeTimeMs: Long = 123_000L,
        pausedMs: Long = 5_000L,
        distanceMeters: Double = 400.0,
        lastWallMs: Long = 130_000L,
    ) = EngineCheckpoint(
        sessionId = sessionId,
        status = status,
        startedAtMs = 1_000_000L,
        activeTimeMs = activeTimeMs,
        pausedMs = pausedMs,
        pausedAtMs = null,
        lastWallMs = lastWallMs,
        stepIndex = 1,
        stepActiveMs = 10_000L,
        stepStartDistanceMeters = 0.0,
        stepHrSum = 0,
        stepHrCount = 0,
        stepHrMax = null,
        stepBelowLowMs = 0,
        stepInRangeMs = 0,
        stepAboveHighMs = 0,
        completedSteps = emptyList(),
        splits = emptyList(),
        distanceMeters = distanceMeters,
        distanceGoalReached = false,
        freePaceBelowLowMs = 0,
        freePaceInRangeMs = 0,
        freePaceAboveHighMs = 0,
        freeHrBelowLowMs = 0,
        freeHrInRangeMs = 0,
        freeHrAboveHighMs = 0,
        sessionHrSum = 0,
        sessionHrCount = 0,
        sessionHrMax = null,
        skippedAny = false,
        finishedByCompletion = false,
        gpsHasFix = true,
    )

    private fun snapshot(
        sessionId: String,
        status: SessionStatus = SessionStatus.RUNNING,
        activeTimeMs: Long = 123_000L,
        distanceMeters: Double = 400.0,
        mode: SessionMode = SessionMode.INTERVAL,
        freeGoals: FreeRunGoals? = null,
    ) = SessionSnapshot(
        sessionId = sessionId,
        mode = mode,
        status = status,
        title = "title",
        startedAtMs = 1_000_000L,
        activeTimeMs = activeTimeMs,
        distanceMeters = distanceMeters,
        currentPaceSecPerKm = 300,
        hrBpm = 150,
        activeStep = null,
        freeGoals = freeGoals,
        distanceGoalReached = false,
        gpsHasFix = true,
        completedSteps = 0,
    )

    private fun stepResult(index: Int, label: String = "Serie ${index + 1}") = StepResult(
        stepIndex = index,
        kind = BlockType.WORK,
        label = label,
        skipped = false,
        activeTimeMs = 60_000L,
        distanceMeters = 300.0,
        avgPaceSecPerKm = 300,
        avgHr = 150,
        maxHr = 170,
        rangeStats = RangeStats(belowLowMs = 1_000L, inRangeMs = 50_000L, aboveHighMs = 9_000L),
        repResult = RepResult(avgPaceSecPerKm = 300, endHr = 165, hrCheckStatus = null),
    )

    private fun summary(
        sessionId: String,
        mode: SessionMode = SessionMode.INTERVAL,
        steps: List<StepResult> = listOf(stepResult(0), stepResult(1)),
        activeTimeMs: Long = 200_000L,
        pausedMs: Long = 5_000L,
        distanceMeters: Double = 1_000.0,
        avgPaceSecPerKm: Int? = 200,
        avgHr: Int? = 155,
        maxHr: Int? = 178,
        freeGoals: FreeGoalsResult? = null,
        splits: List<KilometerSplit> = listOf(
            KilometerSplit(kilometer = 1, splitTimeMs = 200_000L, splitPaceSecPerKm = 200, hrAtSplit = 160),
        ),
        completedAllSteps: Boolean = true,
        startedAtMs: Long = 1_000_000L,
        endedAtMs: Long = 1_250_000L,
    ) = SessionSummary(
        sessionId = sessionId,
        mode = mode,
        title = "VO2 4×3 min",
        startedAtMs = startedAtMs,
        endedAtMs = endedAtMs,
        activeTimeMs = activeTimeMs,
        pausedMs = pausedMs,
        distanceMeters = distanceMeters,
        avgPaceSecPerKm = avgPaceSecPerKm,
        avgHr = avgHr,
        maxHr = maxHr,
        freeGoals = freeGoals,
        steps = steps,
        splits = splits,
        completedAllSteps = completedAllSteps,
        finishedByCompletion = true,
    )

    private fun trackPoint(
        sessionId: String,
        idx: Int,
        timeMs: Long = 1_000L + idx * 1_000L,
        heartRate: Int? = 140 + idx,
    ) = TrackPointEntity(
        sessionId = sessionId,
        idx = idx,
        timeMs = timeMs,
        latitude = 9.9281 + idx * 0.0001,
        longitude = -84.0907 - idx * 0.0001,
        elevationM = 1_100.0 + idx,
        accuracyM = 5f,
        distanceMeters = idx * 5.0,
        activeTimeMs = idx * 1_000L,
        heartRate = heartRate,
        stepIndex = idx % 2,
    )

    private fun countRows(table: String): Int =
        db.query("SELECT COUNT(*) FROM $table", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private suspend fun <T> withTestSettings(block: suspend (SettingsRepository) -> T): T {
        val dir: File = Files.createTempDirectory("pulso-settings-test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(dir, "test.preferences_pb") },
            )
            return block(SettingsRepository(dataStore))
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    // ---------- templates ----------

    @Test
    fun templateCrudReplacesBlocksDuplicatesAndCascades() = runBlocking {
        val repo = TemplateRepository(db)

        val id = repo.saveTemplate(
            WorkoutTemplate(
                name = "VO2",
                blocks = listOf(
                    block(order = 0, type = BlockType.WARMUP, value = 720),
                    block(
                        order = 1,
                        type = BlockType.WORK,
                        value = 180,
                        repeats = 4,
                        restEnabled = true,
                        restValue = 120,
                        targetType = TargetType.PACE,
                        targetLow = 350,
                        targetHigh = 365,
                        hrCheckLow = 180,
                        hrCheckHigh = 186,
                    ),
                ),
            ),
        )
        assertTrue(id > 0)

        val loaded = repo.getTemplate(id)!!
        assertEquals("VO2", loaded.name)
        assertEquals(listOf(0, 1), loaded.blocks.map { it.order })
        assertEquals(BlockType.WORK, loaded.blocks[1].type)
        assertEquals(TargetType.PACE, loaded.blocks[1].targetType)
        assertEquals(180, loaded.blocks[1].hrCheckLow)
        assertEquals(1, repo.observeTemplates().first().size)

        // Update with same id replaces all blocks.
        repo.saveTemplate(
            WorkoutTemplate(
                id = id,
                name = "VO2 v2",
                blocks = listOf(block(order = 7, type = BlockType.COOLDOWN, value = 600)),
            ),
        )
        val updated = repo.getTemplate(id)!!
        assertEquals("VO2 v2", updated.name)
        assertEquals(1, updated.blocks.size)
        assertEquals(7, updated.blocks[0].order)
        assertEquals(BlockType.COOLDOWN, updated.blocks[0].type)
        assertEquals(1, countRows("workout_blocks"))

        // Duplicate names are allowed.
        val sameNameId = repo.saveTemplate(
            WorkoutTemplate(
                name = "VO2 v2",
                blocks = listOf(block(order = 0, value = 60)),
            ),
        )
        assertNotEquals(id, sameNameId)
        assertEquals(listOf("VO2 v2", "VO2 v2"), repo.observeTemplates().first().map { it.name })

        // Duplicate copies blocks and name suffix.
        val copyId = repo.duplicateTemplate(id)!!
        val copy = repo.getTemplate(copyId)!!
        assertEquals("VO2 v2 (copia)", copy.name)
        assertEquals(1, copy.blocks.size)
        assertEquals(BlockType.COOLDOWN, copy.blocks[0].type)
        assertEquals(600, copy.blocks[0].value)
        assertEquals(7, copy.blocks[0].order)
        assertNull(repo.duplicateTemplate(9_999L))

        // Delete cascades blocks.
        repo.deleteTemplate(copyId)
        assertNull(repo.getTemplate(copyId))
        assertTrue(db.templateDao().getBlocksForTemplate(copyId).isEmpty())
        assertEquals(2, repo.observeTemplates().first().size)
        repo.deleteTemplate(id)
        assertEquals(1, countRows("workout_blocks"))
    }

    // ---------- sessions ----------

    @Test
    fun createSessionInsertsFlattenedStepsIdempotently() = runBlocking {
        val repo = SessionRepository(db)
        val plan = intervalPlan()

        repo.createSession(plan)
        val session = db.sessionDao().getSession("s-1")!!
        assertEquals(SessionMode.INTERVAL.name, session.mode)
        assertEquals("VO2 4×3 min", session.title)
        assertEquals(SessionStatus.RUNNING.name, session.status)
        assertEquals(UploadStatus.NOT_UPLOADED.name, session.uploadStatus)
        assertEquals(4, db.sessionDao().getSteps("s-1").size)
        session.freeGoalsJson?.let { fail("interval plan should not store free goals") }

        // Spec JSON is frozen and decodable.
        val stepSpecs = db.sessionDao().getSteps("s-1").map { json.decodeFromString<StepSpec>(it.specJson) }
        assertEquals(sampleSteps(), stepSpecs)

        // Second create with the same id is a no-op.
        repo.createSession(plan.copy(title = "otro título"))
        assertEquals(1, countRows("sessions"))
        assertEquals(4, countRows("session_steps"))
        assertEquals("VO2 4×3 min", db.sessionDao().getSession("s-1")!!.title)
    }

    @Test
    fun createSessionFreeStoresGoalsAndNoSteps() = runBlocking {
        val repo = SessionRepository(db)
        val goals = FreeRunGoals(
            distanceMeters = 5_000,
            pace = GoalTarget.Pace(330, 360),
            hr = GoalTarget.HeartRate(140, 152),
        )
        val plan = freePlan(id = "free-1", goals = goals, steps = sampleSteps())
        repo.createSession(plan)

        assertEquals(0, db.sessionDao().getSteps("free-1").size)
        val row = db.sessionDao().getSession("free-1")!!
        assertEquals(json.decodeFromString<FreeRunGoals>(row.freeGoalsJson!!), goals)
        assertEquals(SessionMode.FREE.name, row.mode)

        val detail = repo.getSessionDetail("free-1")!!
        assertEquals(plan.copy(steps = emptyList()), detail.plan)
        assertNull(detail.summary)
    }

    @Test
    fun trackPointsAppendIsDuplicateSafeAndOrdered() = runBlocking {
        val repo = SessionRepository(db)
        repo.createSession(intervalPlan(id = "s-1"))

        val original1 = trackPoint("s-1", 1, heartRate = 141)
        repo.appendTrackPoints(
            listOf(
                trackPoint("s-1", 2, heartRate = 142),
                trackPoint("s-1", 0, heartRate = 140),
                original1,
                trackPoint("s-1", 1, timeMs = 9_999L, heartRate = 199),
            ),
        )

        val points = repo.getTrackPoints("s-1")
        assertEquals(listOf(0, 1, 2), points.map { it.idx })
        assertEquals(original1, points[1])
        assertEquals(listOf(140, 141, 142), points.map { it.heartRate })
        assertEquals(3, countRows("track_points"))
    }

    @Test
    fun saveCheckpointUpdatesSessionAndLoadActiveSessionRoundTrips() = runBlocking {
        val repo = SessionRepository(db)
        val plan = intervalPlan()
        repo.createSession(plan)
        assertNull(repo.loadActiveSession())

        val cp = checkpoint("s-1")
        repo.saveCheckpoint("s-1", cp, snapshot("s-1"))

        val row = db.sessionDao().getSession("s-1")!!
        assertEquals(SessionStatus.RUNNING.name, row.status)
        assertEquals(123_000L, row.activeTimeMs)
        assertEquals(5_000L, row.pausedMs)
        assertEquals(400.0, row.distanceMeters, 0.0)
        assertEquals(1_000_000L, row.startedAtMs)
        assertEquals(130_000L, row.lastUpdatedAtMs)
        assertNotNull(row.checkpointJson)

        val active = repo.loadActiveSession()!!
        assertEquals("s-1", active.sessionId)
        assertEquals(plan, active.plan)
        assertEquals(cp, active.checkpoint)
        assertEquals(0, active.trackPointCount)
        assertNull(active.lastIdx)

        repo.appendTrackPoints(listOf(trackPoint("s-1", 0), trackPoint("s-1", 1)))
        val activeWithPoints = repo.loadActiveSession()!!
        assertEquals(2, activeWithPoints.trackPointCount)
        assertEquals(1, activeWithPoints.lastIdx)

        // Paused status round-trips too.
        val pausedCp = checkpoint("s-1", status = SessionStatus.PAUSED, activeTimeMs = 130_000L, lastWallMs = 140_000L)
        repo.saveCheckpoint("s-1", pausedCp, snapshot("s-1", status = SessionStatus.PAUSED, activeTimeMs = 130_000L))
        assertEquals(SessionStatus.PAUSED.name, db.sessionDao().getSession("s-1")!!.status)
        assertEquals(pausedCp, repo.loadActiveSession()!!.checkpoint)
    }

    @Test
    fun finishedCheckpointCannotStrandActiveSessionOrOverwriteFinishedData() = runBlocking {
        val repo = SessionRepository(db)
        repo.createSession(intervalPlan(id = "s-1"))
        repo.saveCheckpoint("s-1", checkpoint("s-1"), snapshot("s-1"))
        val before = db.sessionDao().getSession("s-1")!!

        // The engine sets status FINISHED before publishing the final snapshot; a
        // checkpoint produced around that moment must not mark the row FINISHED
        // without summary/tcx (which would make finishSession a no-op).
        repo.saveCheckpoint(
            "s-1",
            checkpoint(
                "s-1",
                status = SessionStatus.FINISHED,
                activeTimeMs = 150_000L,
                lastWallMs = 200_000L,
            ),
            snapshot(
                "s-1",
                status = SessionStatus.FINISHED,
                activeTimeMs = 150_000L,
            ),
        )
        val afterIgnored = db.sessionDao().getSession("s-1")!!
        assertEquals(before, afterIgnored)
        assertEquals(SessionStatus.RUNNING.name, afterIgnored.status)
        assertNull(afterIgnored.summaryJson)
        assertNull(afterIgnored.endedAtMs)
        val stillActive = repo.loadActiveSession()
        assertNotNull(stillActive)
        assertEquals("s-1", stillActive!!.sessionId)

        val results = listOf(stepResult(0))
        val summary = summary("s-1", steps = results)
        assertTrue(repo.finishSession("s-1", summary, results, "/s-1.tcx", 1_250_000L))

        val finishedBefore = db.sessionDao().getSession("s-1")!!
        assertEquals(SessionStatus.FINISHED.name, finishedBefore.status)
        assertEquals(summary, json.decodeFromString<SessionSummary>(finishedBefore.summaryJson!!))

        // A FINISHED checkpoint arriving after finish cannot overwrite finish data.
        repo.saveCheckpoint(
            "s-1",
            checkpoint(
                "s-1",
                status = SessionStatus.FINISHED,
                activeTimeMs = 999_000L,
                lastWallMs = 9_999_000L,
            ),
            snapshot(
                "s-1",
                status = SessionStatus.FINISHED,
                activeTimeMs = 999_000L,
            ),
        )
        val afterFinish = db.sessionDao().getSession("s-1")!!
        assertEquals(finishedBefore, afterFinish)
        assertEquals(SessionStatus.FINISHED.name, afterFinish.status)
        assertEquals("/s-1.tcx", afterFinish.tcxPath)
        assertEquals(summary, json.decodeFromString<SessionSummary>(afterFinish.summaryJson!!))
    }

    @Test
    fun loadActiveSessionRoundTripsFreeGoals() = runBlocking {
        val repo = SessionRepository(db)
        val plan = freePlan(id = "free-1")
        repo.createSession(plan)
        val cp = checkpoint("free-1")
        repo.saveCheckpoint("free-1", cp, snapshot("free-1", mode = SessionMode.FREE, freeGoals = plan.freeGoals))

        val active = repo.loadActiveSession()!!
        assertEquals("free-1", active.sessionId)
        assertEquals(plan, active.plan)
        assertEquals(cp, active.checkpoint)
    }

    @Test
    fun finishSessionWritesSummaryColumnsStepsAndIsIdempotent() = runBlocking {
        val repo = SessionRepository(db)
        repo.createSession(intervalPlan())
        repo.saveCheckpoint("s-1", checkpoint("s-1"), snapshot("s-1"))
        repo.appendTrackPoints(listOf(trackPoint("s-1", 0)))

        val results = listOf(stepResult(0), stepResult(1, label = "Serie 2"))
        val summary = summary("s-1", steps = results)
        val finished = repo.finishSession("s-1", summary, results, "/data/tcx/s-1.tcx", 1_250_000L)
        assertTrue(finished)

        val row = db.sessionDao().getSession("s-1")!!
        assertEquals(SessionStatus.FINISHED.name, row.status)
        assertEquals(1_000_000L, row.startedAtMs)
        assertEquals(1_250_000L, row.endedAtMs)
        assertEquals(200_000L, row.activeTimeMs)
        assertEquals(5_000L, row.pausedMs)
        assertEquals(1_000.0, row.distanceMeters, 0.0)
        assertEquals(200, row.avgPaceSecPerKm)
        assertEquals(155, row.avgHr)
        assertEquals(178, row.maxHr)
        assertTrue(row.completedAllSteps!!)
        assertEquals("/data/tcx/s-1.tcx", row.tcxPath)
        assertEquals(1_250_000L, row.lastUpdatedAtMs)
        assertEquals(summary, json.decodeFromString<SessionSummary>(row.summaryJson!!))
        assertEquals(summary.splits, json.decodeFromString<List<KilometerSplit>>(row.splitsJson!!))
        assertNull(row.goalsResultJson)

        val steps = db.sessionDao().getSteps("s-1")
        assertEquals(4, steps.size)
        assertEquals(results[0], json.decodeFromString<StepResult>(steps[0].resultJson!!))
        assertEquals(results[1], json.decodeFromString<StepResult>(steps[1].resultJson!!))
        assertEquals(json.encodeToString(results[0]), steps[0].resultJson)
        assertNull(steps[2].resultJson)
        assertNull(steps[3].resultJson)

        assertNull(repo.loadActiveSession())

        // Second call is a no-op and returns false.
        val newSummary = summary(
            "s-1",
            activeTimeMs = 999_000L,
            distanceMeters = 9_999.0,
            avgPaceSecPerKm = 111,
            avgHr = 101,
            maxHr = 202,
            completedAllSteps = false,
            endedAtMs = 2_000_000L,
        )
        val secondResults = listOf(stepResult(2, label = "Otro"))
        assertFalse(repo.finishSession("s-1", newSummary, secondResults, "/other.tcx", 2_000_000L))

        val unchanged = db.sessionDao().getSession("s-1")!!
        assertEquals(200_000L, unchanged.activeTimeMs)
        assertEquals(1_000.0, unchanged.distanceMeters, 0.0)
        assertEquals(200, unchanged.avgPaceSecPerKm)
        assertEquals(155, unchanged.avgHr)
        assertEquals(178, unchanged.maxHr)
        assertEquals("/data/tcx/s-1.tcx", unchanged.tcxPath)
        assertEquals(1_250_000L, unchanged.endedAtMs)
        assertEquals(summary, json.decodeFromString<SessionSummary>(unchanged.summaryJson!!))
        val stepsAfter = db.sessionDao().getSteps("s-1")
        assertEquals(steps, stepsAfter)

        assertFalse(repo.finishSession("missing", summary("missing"), emptyList(), "/x.tcx", 1L))
    }

    @Test
    fun finishSessionFreeStoresGoalsResultAndDetail() = runBlocking {
        val repo = SessionRepository(db)
        val plan = freePlan(id = "free-1")
        repo.createSession(plan)
        val goalsResult = FreeGoalsResult(
            distanceGoalMeters = 5_000,
            distanceGoalReached = true,
            paceStats = RangeStats(belowLowMs = 1_000L, inRangeMs = 30_000L, aboveHighMs = 2_000L),
            hrStats = RangeStats(belowLowMs = 2_000L, inRangeMs = 40_000L, aboveHighMs = 3_000L),
        )
        val summary = summary(
            sessionId = "free-1",
            mode = SessionMode.FREE,
            steps = emptyList(),
            activeTimeMs = 2_000_000L,
            distanceMeters = 5_100.0,
            freeGoals = goalsResult,
            splits = emptyList(),
            completedAllSteps = false,
        )
        assertTrue(repo.finishSession("free-1", summary, emptyList(), "/free.tcx", 3_000_000L))

        val row = db.sessionDao().getSession("free-1")!!
        assertEquals(goalsResult, json.decodeFromString<FreeGoalsResult>(row.goalsResultJson!!))
        assertEquals("[]", row.splitsJson)
        assertEquals(false, row.completedAllSteps)
        assertEquals("[]", row.splitsJson)

        val detail = repo.getSessionDetail("free-1")!!
        assertEquals(row, detail.session)
        assertEquals(plan, detail.plan)
        assertEquals(summary, detail.summary)
        assertTrue(detail.steps.isEmpty())
    }

    @Test
    fun observeHistoryEmitsOnlyFinishedNewestStartedFirst() = runBlocking {
        val repo = SessionRepository(db)

        repo.createSession(intervalPlan(id = "older"))
        repo.finishSession(
            "older",
            summary("older", startedAtMs = 10_000L, endedAtMs = 20_000L),
            emptyList(),
            "/older.tcx",
            20_000L,
        )

        repo.createSession(intervalPlan(id = "newer"))
        repo.finishSession(
            "newer",
            summary("newer", startedAtMs = 30_000L, endedAtMs = 40_000L),
            emptyList(),
            "/newer.tcx",
            40_000L,
        )

        repo.createSession(intervalPlan(id = "running"))
        repo.saveCheckpoint("running", checkpoint("running"), snapshot("running"))

        val history = repo.observeHistory().first()
        assertEquals(listOf("newer", "older"), history.map { it.id })
        assertEquals(listOf("/newer.tcx", "/older.tcx"), history.map { it.tcxPath })

        repo.deleteSession("newer")
        assertEquals(listOf("older"), repo.observeHistory().first().map { it.id })
    }

    @Test
    fun uploadStateTransitionsPersistAndRetryClearsError() = runBlocking {
        val repo = SessionRepository(db)
        repo.createSession(intervalPlan(id = "s-1"))

        fun row() = runBlocking { db.sessionDao().getSession("s-1")!! }
        assertEquals(UploadStatus.NOT_UPLOADED.name, row().uploadStatus)
        assertNull(row().stravaActivityId)
        assertNull(row().uploadError)

        repo.updateUploadState("s-1", UploadStatus.UPLOADING)
        assertEquals(UploadStatus.UPLOADING.name, row().uploadStatus)
        assertNull(row().stravaActivityId)
        assertNull(row().uploadError)

        repo.updateUploadState("s-1", UploadStatus.FAILED, error = "Sin conexión")
        assertEquals(UploadStatus.FAILED.name, row().uploadStatus)
        assertNull(row().stravaActivityId)
        assertEquals("Sin conexión", row().uploadError)

        // Retry clears the previous error.
        repo.updateUploadState("s-1", UploadStatus.UPLOADING)
        assertEquals(UploadStatus.UPLOADING.name, row().uploadStatus)
        assertNull(row().stravaActivityId)
        assertNull(row().uploadError)

        repo.updateUploadState("s-1", UploadStatus.UPLOADED, activityId = 987_654_321L)
        assertEquals(UploadStatus.UPLOADED.name, row().uploadStatus)
        assertEquals(987_654_321L, row().stravaActivityId)
        assertNull(row().uploadError)

        // FAILED with null error clears it as well.
        repo.updateUploadState("s-1", UploadStatus.FAILED, error = "timeout")
        assertEquals("timeout", row().uploadError)
        repo.updateUploadState("s-1", UploadStatus.FAILED)
        assertNull(row().uploadError)
    }

    @Test
    fun deleteSessionCascadesStepsAndTrackPoints() = runBlocking {
        val repo = SessionRepository(db)
        repo.createSession(intervalPlan(id = "s-1"))
        repo.saveCheckpoint("s-1", checkpoint("s-1"), snapshot("s-1"))
        repo.appendTrackPoints(listOf(trackPoint("s-1", 0), trackPoint("s-1", 1)))
        repo.finishSession("s-1", summary("s-1"), emptyList(), "/s-1.tcx", 1_250_000L)

        repo.deleteSession("s-1")

        assertNull(db.sessionDao().getSession("s-1"))
        assertTrue(db.sessionDao().getSteps("s-1").isEmpty())
        assertTrue(repo.getTrackPoints("s-1").isEmpty())
        assertNull(repo.getSessionDetail("s-1"))
        assertTrue(repo.observeHistory().first().isEmpty())
        assertEquals(0, countRows("session_steps"))
        assertEquals(0, countRows("track_points"))
    }

    // ---------- settings ----------

    @Test
    fun settingsDefaultsAndRoundTrip() = runBlocking {
        withTestSettings { repo ->
            assertEquals(AppSettings(), repo.current())
            assertEquals(AppSettings(), repo.settings.first())
            assertNull(repo.current().aiApiKey)
            assertEquals(DEFAULT_OPENCODE_GO_MODEL, repo.current().aiModel)
            assertNull(repo.current().ageYears)
            assertNull(repo.current().weightKg)
            assertNull(repo.current().heightCm)
            assertNull(repo.current().gender)

            val customZones = listOf(
                HrZone(1, 80, 120),
                HrZone(2, 121, 140),
                HrZone(3, 141, 160),
                HrZone(4, 161, 180),
                HrZone(5, 181, 230),
            )
            repo.setZones(customZones)
            repo.update {
                it.copy(
                    voiceEnabled = false,
                    vibrationEnabled = false,
                    repeatIntervalMs = 30_000L,
                    kmSplitsEnabled = false,
                    bandAddress = "AA:BB:CC:DD:EE:FF",
                    bandName = "H808S",
                    stravaClientId = "client-id",
                    stravaClientSecret = "client-secret",
                    stravaAccessToken = "access-token",
                    stravaRefreshToken = "refresh-token",
                    stravaExpiresAtSec = 1_800_000_000L,
                    aiApiKey = "sk-test-key",
                    aiModel = "deepseek-v4-pro",
                    ageYears = 42,
                    weightKg = 78.5,
                    heightCm = 175,
                    gender = "male",
                    onboardingDone = true,
                    templatesSeeded = true,
                )
            }

            val loaded = repo.current()
            assertEquals(customZones, loaded.zones)
            assertEquals(false, loaded.voiceEnabled)
            assertEquals(false, loaded.vibrationEnabled)
            assertEquals(30_000L, loaded.repeatIntervalMs)
            assertEquals(false, loaded.kmSplitsEnabled)
            assertEquals("AA:BB:CC:DD:EE:FF", loaded.bandAddress)
            assertEquals("H808S", loaded.bandName)
            assertEquals("client-id", loaded.stravaClientId)
            assertEquals("client-secret", loaded.stravaClientSecret)
            assertEquals("access-token", loaded.stravaAccessToken)
            assertEquals("refresh-token", loaded.stravaRefreshToken)
            assertEquals(1_800_000_000L, loaded.stravaExpiresAtSec)
            assertEquals("sk-test-key", loaded.aiApiKey)
            assertEquals("deepseek-v4-pro", loaded.aiModel)
            assertEquals(42, loaded.ageYears)
            assertEquals(78.5, loaded.weightKg!!, 0.0)
            assertEquals(175, loaded.heightCm)
            assertEquals("male", loaded.gender)
            assertEquals(true, loaded.onboardingDone)
            assertEquals(true, loaded.templatesSeeded)
            assertEquals(loaded, repo.settings.first())

            // Nullable fields can be cleared again.
            repo.update {
                it.copy(
                    bandAddress = null,
                    bandName = null,
                    stravaClientId = null,
                    stravaClientSecret = null,
                    stravaAccessToken = null,
                    stravaRefreshToken = null,
                    stravaExpiresAtSec = null,
                    aiApiKey = null,
                    ageYears = null,
                    weightKg = null,
                    heightCm = null,
                    gender = null,
                )
            }
            val cleared = repo.current()
            assertNull(cleared.bandAddress)
            assertNull(cleared.bandName)
            assertNull(cleared.stravaClientId)
            assertNull(cleared.stravaClientSecret)
            assertNull(cleared.stravaAccessToken)
            assertNull(cleared.stravaRefreshToken)
            assertNull(cleared.stravaExpiresAtSec)
            assertNull(cleared.aiApiKey)
            assertEquals("deepseek-v4-pro", cleared.aiModel)
            assertNull(cleared.ageYears)
            assertNull(cleared.weightKg)
            assertNull(cleared.heightCm)
            assertNull(cleared.gender)
            // Other settings are preserved.
            assertEquals(customZones, cleared.zones)
            assertEquals(false, cleared.voiceEnabled)

            repo.setZones(DEFAULT_ZONES)
            assertEquals(DEFAULT_ZONES, repo.current().zones)
        }
    }

    @Test
    fun setZonesRejectsInvalidZonesWithoutSaving() = runBlocking {
        withTestSettings { repo ->
            val valid = listOf(
                HrZone(1, 90, 139),
                HrZone(2, 140, 152),
                HrZone(3, 153, 165),
                HrZone(4, 166, 178),
                HrZone(5, 179, 220),
            )
            repo.setZones(valid)

            val invalidSets = listOf(
                // Gap between Z1 and Z2.
                valid.mapIndexed { i, z -> if (i == 1) z.copy(low = 141) else z },
                // Overlap.
                valid.mapIndexed { i, z -> if (i == 1) z.copy(low = 139) else z },
                // Low not below high.
                valid.mapIndexed { i, z -> if (i == 0) z.copy(high = 90) else z },
                // Wrong count.
                valid.take(4),
            )
            invalidSets.forEach { bad ->
                try {
                    repo.setZones(bad)
                    fail("Expected IllegalArgumentException for $bad")
                } catch (expected: IllegalArgumentException) {
                    // expected
                }
                assertEquals(valid, repo.current().zones)
            }
        }
    }

    // ---------- seed templates ----------

    @Test
    fun seedTemplatesAreValidAndSeededOnce() = runBlocking {
        val expectedVoc2 = "VO2 4×3 min"
        val expectedEscaleras = "Escaleras 8×"
        assertEquals(2, SEED_TEMPLATES.size)
        assertEquals(setOf(expectedVoc2, expectedEscaleras), SEED_TEMPLATES.map { it.name }.toSet())
        SEED_TEMPLATES.forEach { template ->
            assertTrue(
                "Seed ${template.name} invalid: ${WorkoutValidator.validate(template.blocks)}",
                WorkoutValidator.validate(template.blocks).isEmpty(),
            )
        }

        val vo2 = SEED_TEMPLATES.first { it.name == expectedVoc2 }
        assertEquals(listOf(0, 1, 2), vo2.blocks.map { it.order })
        assertEquals(3, vo2.blocks.size)
        assertEquals(BlockType.WARMUP, vo2.blocks[0].type)
        assertEquals(Measure.TIME, vo2.blocks[0].measure)
        assertEquals(12 * 60, vo2.blocks[0].value)
        assertEquals(BlockType.WORK, vo2.blocks[1].type)
        assertEquals(Measure.TIME, vo2.blocks[1].measure)
        assertEquals(3 * 60, vo2.blocks[1].value)
        assertEquals(4, vo2.blocks[1].repeats)
        assertTrue(vo2.blocks[1].restEnabled)
        assertEquals(Measure.TIME, vo2.blocks[1].restMeasure)
        assertEquals(2 * 60, vo2.blocks[1].restValue)
        assertEquals(TargetType.PACE, vo2.blocks[1].targetType)
        assertEquals(350, vo2.blocks[1].targetLow)
        assertEquals(365, vo2.blocks[1].targetHigh)
        assertEquals(180, vo2.blocks[1].hrCheckLow)
        assertEquals(186, vo2.blocks[1].hrCheckHigh)
        assertEquals(BlockType.COOLDOWN, vo2.blocks[2].type)
        assertEquals(Measure.TIME, vo2.blocks[2].measure)
        assertEquals(10 * 60, vo2.blocks[2].value)

        val escaleras = SEED_TEMPLATES.first { it.name == expectedEscaleras }
        assertEquals(listOf(0, 1, 2), escaleras.blocks.map { it.order })
        assertEquals(3, escaleras.blocks.size)
        assertEquals(BlockType.WARMUP, escaleras.blocks[0].type)
        assertEquals(10 * 60, escaleras.blocks[0].value)
        assertEquals(BlockType.WORK, escaleras.blocks[1].type)
        assertEquals(Measure.TIME, escaleras.blocks[1].measure)
        assertEquals(35, escaleras.blocks[1].value)
        assertEquals(8, escaleras.blocks[1].repeats)
        assertTrue(escaleras.blocks[1].restEnabled)
        assertEquals(75, escaleras.blocks[1].restValue)
        assertEquals(TargetType.RPE, escaleras.blocks[1].targetType)
        assertEquals(7, escaleras.blocks[1].targetLow)
        assertEquals(8, escaleras.blocks[1].targetHigh)
        assertNull(escaleras.blocks[1].hrCheckLow)
        assertNull(escaleras.blocks[1].hrCheckHigh)
        assertEquals(BlockType.COOLDOWN, escaleras.blocks[2].type)
        assertEquals(5 * 60, escaleras.blocks[2].value)

        withTestSettings { settings ->
            val repo = TemplateRepository(db)
            repo.seedIfNeeded(settings)
            assertTrue(settings.current().templatesSeeded)
            val seeded = repo.observeTemplates().first()
            assertEquals(2, seeded.size)
            assertEquals(setOf(expectedVoc2, expectedEscaleras), seeded.map { it.name }.toSet())
            val storedVo2 = seeded.first { it.name == expectedVoc2 }
            assertEquals(vo2.blocks, storedVo2.blocks.map { it.copy(id = 0) })

            // Second call does not duplicate.
            repo.seedIfNeeded(settings)
            assertEquals(2, repo.observeTemplates().first().size)

            // Deleting all templates does not cause re-seeding once flag is set.
            seeded.forEach { repo.deleteTemplate(it.id) }
            assertTrue(repo.observeTemplates().first().isEmpty())
            repo.seedIfNeeded(settings)
            assertTrue(repo.observeTemplates().first().isEmpty())
        }
    }

    @Test
    fun seedDoesNotInsertWhenTemplatesAlreadyExistButSetsFlag() = runBlocking {
        val repo = TemplateRepository(db)
        val customId = repo.saveTemplate(
            WorkoutTemplate(name = "Custom", blocks = listOf(block(order = 0, value = 60))),
        )

        withTestSettings { settings ->
            assertFalse(settings.current().templatesSeeded)
            repo.seedIfNeeded(settings)
            assertTrue(settings.current().templatesSeeded)
            val templates = repo.observeTemplates().first()
            assertEquals(1, templates.size)
            assertEquals(customId, templates.single().id)
            assertEquals("Custom", templates.single().name)
        }
    }
}
