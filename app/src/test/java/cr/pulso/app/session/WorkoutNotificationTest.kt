package cr.pulso.app.session

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.MainActivity
import cr.pulso.app.core.model.ActiveStep
import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class WorkoutNotificationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun snapshot(
        status: SessionStatus = SessionStatus.RUNNING,
        mode: SessionMode = SessionMode.FREE,
        title: String = "Corrida libre",
        hrBpm: Int? = null,
        paceSec: Int? = null,
        distanceMeters: Double = 0.0,
        activeTimeMs: Long = 0L,
        activeStep: ActiveStep? = null,
    ) = SessionSnapshot(
        sessionId = "session-1",
        mode = mode,
        status = status,
        title = title,
        startedAtMs = 0L,
        activeTimeMs = activeTimeMs,
        distanceMeters = distanceMeters,
        currentPaceSecPerKm = paceSec,
        hrBpm = hrBpm,
        activeStep = activeStep,
        freeGoals = null,
        distanceGoalReached = false,
        gpsHasFix = false,
        completedSteps = 0,
    )

    private fun activeStep(kind: BlockType, label: String) = ActiveStep(
        index = 2,
        total = 9,
        kind = kind,
        repetition = 1,
        repetitions = 4,
        measure = Measure.TIME,
        value = 120,
        target = null,
        remainingMs = 90_000L,
        remainingMeters = null,
        label = label,
        nextLabel = null,
    )

    private fun summary(
        title: String = "VO2 4x3",
        distanceMeters: Double = 2350.0,
        activeTimeMs: Long = 723_000L,
    ) = SessionSummary(
        sessionId = "session-1",
        mode = SessionMode.INTERVAL,
        title = title,
        startedAtMs = 0L,
        endedAtMs = activeTimeMs,
        activeTimeMs = activeTimeMs,
        pausedMs = 0L,
        distanceMeters = distanceMeters,
        avgPaceSecPerKm = null,
        avgHr = null,
        maxHr = null,
        freeGoals = null,
        steps = emptyList(),
        splits = emptyList(),
        completedAllSteps = true,
        finishedByCompletion = true,
    )

    // ---------- Pure formatting ----------

    @Test
    fun formatDurationHandlesMinutesAndHours() {
        assertEquals("0:00", WorkoutNotification.formatDuration(0L))
        assertEquals("0:00", WorkoutNotification.formatDuration(-5_000L))
        assertEquals("1:03", WorkoutNotification.formatDuration(63_000L))
        assertEquals("59:59", WorkoutNotification.formatDuration(3_599_000L))
        assertEquals("1:00:00", WorkoutNotification.formatDuration(3_600_000L))
        assertEquals("1:02:03", WorkoutNotification.formatDuration(3_723_000L))
    }

    @Test
    fun formatPaceUsesPlaceholdersWhenMissing() {
        assertEquals("--:--", WorkoutNotification.formatPace(null))
        assertEquals("--:--", WorkoutNotification.formatPace(0))
        assertEquals("5:32", WorkoutNotification.formatPace(332))
        assertEquals("12:05", WorkoutNotification.formatPace(725))
    }

    @Test
    fun formatDistanceUsesTwoDecimalsWithComma() {
        assertEquals("0,00", WorkoutNotification.formatDistanceKm(0.0))
        assertEquals("2,35", WorkoutNotification.formatDistanceKm(2350.0))
        assertEquals("10,00", WorkoutNotification.formatDistanceKm(10_000.0))
        assertEquals("0,00", WorkoutNotification.formatDistanceKm(Double.NaN))
        assertEquals("0,00", WorkoutNotification.formatDistanceKm(-500.0))
    }

    @Test
    fun activeTitleShowsStateAndIntervalStep() {
        assertEquals("Corrida libre", WorkoutNotification.activeTitle(snapshot()))
        assertEquals(
            "Corrida libre · PAUSADO",
            WorkoutNotification.activeTitle(snapshot(status = SessionStatus.PAUSED)),
        )
        val work = snapshot(
            mode = SessionMode.INTERVAL,
            title = "VO2 4x3",
            activeStep = activeStep(BlockType.WORK, "Serie 1 de 4"),
        )
        assertEquals("VO2 4x3 · Serie 1 de 4", WorkoutNotification.activeTitle(work))
        val restPaused = snapshot(
            status = SessionStatus.PAUSED,
            mode = SessionMode.INTERVAL,
            title = "VO2 4x3",
            activeStep = activeStep(BlockType.REST, "Descanso 1 de 4"),
        )
        assertEquals("VO2 4x3 · Descanso 1 de 4 · PAUSADO", WorkoutNotification.activeTitle(restPaused))
    }

    @Test
    fun activeTextUsesPlaceholdersAndMetrics() {
        assertEquals(
            "FC -- · --:-- /km · 0,00 km · 0:00",
            WorkoutNotification.activeText(snapshot()),
        )
        val populated = snapshot(
            hrBpm = 148,
            paceSec = 332,
            distanceMeters = 2350.0,
            activeTimeMs = 723_000L,
        )
        assertEquals(
            "FC 148 · 5:32 /km · 2,35 km · 12:03",
            WorkoutNotification.activeText(populated),
        )
    }

    @Test
    fun skipRestIsOfferedOnlyDuringIntervalRest() {
        val rest = snapshot(
            mode = SessionMode.INTERVAL,
            activeStep = activeStep(BlockType.REST, "Descanso 1 de 4"),
        )
        val work = snapshot(
            mode = SessionMode.INTERVAL,
            activeStep = activeStep(BlockType.WORK, "Serie 1 de 4"),
        )
        assertTrue(WorkoutNotification.shouldOfferSkipRest(rest))
        assertFalse(
            "La acción Saltar descanso no debe ofrecerse en pausa (el motor la ignora)",
            WorkoutNotification.shouldOfferSkipRest(rest.copy(status = SessionStatus.PAUSED)),
        )
        assertFalse(WorkoutNotification.shouldOfferSkipRest(work))
        assertFalse(WorkoutNotification.shouldOfferSkipRest(snapshot()))
        assertFalse(
            WorkoutNotification.shouldOfferSkipRest(
                snapshot(
                    mode = SessionMode.FREE,
                    activeStep = activeStep(BlockType.REST, "Descanso"),
                ),
            ),
        )
    }

    @Test
    fun finalTextShowsSummaryMetrics() {
        assertEquals("VO2 4x3 · 2,35 km · 12:03", WorkoutNotification.finalText(summary()))
    }

    // ---------- Notification builders ----------

    @Test
    fun channelIsLowImportanceAndSilent() {
        WorkoutNotification.createChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(WorkoutNotification.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
    }

    @Test
    fun runningFreeNotificationOffersPauseAndFinish() {
        val snapshot = snapshot(hrBpm = 140, paceSec = 340, distanceMeters = 1200.0, activeTimeMs = 305_000L)
        val notification = WorkoutNotification.buildActiveNotification(context, snapshot)
        assertEquals(WorkoutNotification.CHANNEL_ID, notification.channelId)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(
            listOf("Pausar", "Finalizar"),
            notification.actions.map { it.title.toString() },
        )

        val pauseIntent = shadowOf(notification.actions[0].actionIntent).savedIntent
        assertEquals(WorkoutService.ACTION_PAUSE, pauseIntent.action)
        assertEquals(WorkoutService::class.java.name, pauseIntent.component?.className)

        val finishIntent = shadowOf(notification.actions[1].actionIntent).savedIntent
        assertEquals(MainActivity::class.java.name, finishIntent.component?.className)
        assertTrue(finishIntent.getBooleanExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, false))
        assertEquals("session-1", finishIntent.getStringExtra(WorkoutService.EXTRA_SESSION_ID))
    }

    @Test
    fun pausedRestNotificationHidesSkipAndOffersResume() {
        val snapshot = snapshot(
            status = SessionStatus.PAUSED,
            mode = SessionMode.INTERVAL,
            title = "VO2 4x3",
            activeStep = activeStep(BlockType.REST, "Descanso 1 de 4"),
        )
        val notification = WorkoutNotification.buildActiveNotification(context, snapshot)
        val titles = notification.actions.map { it.title.toString() }
        assertEquals(listOf("Reanudar", "Finalizar"), titles)

        val resumeIntent = shadowOf(notification.actions[0].actionIntent).savedIntent
        assertEquals(WorkoutService.ACTION_RESUME, resumeIntent.action)
        val finishIntent = shadowOf(notification.actions[1].actionIntent).savedIntent
        assertEquals(MainActivity::class.java.name, finishIntent.component?.className)
        assertTrue(finishIntent.getBooleanExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, false))
    }

    @Test
    fun runningRestNotificationOffersSkipRest() {
        val snapshot = snapshot(
            status = SessionStatus.RUNNING,
            mode = SessionMode.INTERVAL,
            title = "VO2 4x3",
            activeStep = activeStep(BlockType.REST, "Descanso 1 de 4"),
        )
        val notification = WorkoutNotification.buildActiveNotification(context, snapshot)
        val titles = notification.actions.map { it.title.toString() }
        assertEquals(listOf("Pausar", "Saltar descanso", "Finalizar"), titles)

        val pauseIntent = shadowOf(notification.actions[0].actionIntent).savedIntent
        assertEquals(WorkoutService.ACTION_PAUSE, pauseIntent.action)
        val skipIntent = shadowOf(notification.actions[1].actionIntent).savedIntent
        assertEquals(WorkoutService.ACTION_SKIP, skipIntent.action)
        assertEquals(WorkoutService::class.java.name, skipIntent.component?.className)
    }

    @Test
    fun finalNotificationIsDismissibleAndOpensSummary() {
        val notification = WorkoutNotification.buildFinalNotification(context, summary(), "session-1")
        assertEquals(WorkoutNotification.TITLE_FINAL, notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("VO2 4x3 · 2,35 km · 12:03", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT == 0)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertNotNull(notification.contentIntent)
        val intent: Intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals("session-1", intent.getStringExtra(WorkoutService.EXTRA_SESSION_ID))
        assertFalse(intent.getBooleanExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, false))
    }

    @Test
    fun initialAndRestoringNotificationsUseWorkoutChannel() {
        val initial = WorkoutNotification.buildInitialNotification(context, "VO2 4x3")
        assertEquals(WorkoutNotification.CHANNEL_ID, initial.channelId)
        assertEquals("VO2 4x3", initial.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Iniciando…", initial.extras.getCharSequence(Notification.EXTRA_TEXT).toString())

        val restoring = WorkoutNotification.buildRestoringNotification(context)
        assertEquals(WorkoutNotification.CHANNEL_ID, restoring.channelId)
        assertEquals("Restaurando entrenamiento…", restoring.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }
}
