package cr.pulso.app

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.core.model.ActiveStep
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.session.WorkoutNotification
import cr.pulso.app.session.WorkoutService
import cr.pulso.app.ui.NavRequest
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
class IntentRoutingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun snapshot() = SessionSnapshot(
        sessionId = "active-1",
        mode = SessionMode.INTERVAL,
        status = SessionStatus.RUNNING,
        title = "VO2 4x3",
        startedAtMs = 0L,
        activeTimeMs = 30_000L,
        distanceMeters = 100.0,
        currentPaceSecPerKm = 330,
        hrBpm = 150,
        activeStep = ActiveStep(
            index = 0,
            total = 2,
            kind = cr.pulso.app.core.model.BlockType.WORK,
            repetition = 1,
            repetitions = 1,
            measure = Measure.TIME,
            value = 60,
            target = null,
            remainingMs = 30_000L,
            remainingMeters = null,
            label = "Serie 1 de 1",
            nextLabel = null,
        ),
        freeGoals = null,
        distanceGoalReached = false,
        gpsHasFix = true,
        completedSteps = 0,
    )

    private fun summary() = SessionSummary(
        sessionId = "finished-1",
        mode = SessionMode.INTERVAL,
        title = "VO2 4x3",
        startedAtMs = 0L,
        endedAtMs = 600_000L,
        activeTimeMs = 600_000L,
        pausedMs = 0L,
        distanceMeters = 2_000.0,
        avgPaceSecPerKm = 300,
        avgHr = 150,
        maxHr = 175,
        freeGoals = null,
        steps = emptyList(),
        splits = emptyList(),
        completedAllSteps = true,
        finishedByCompletion = true,
    )

    // ---------- Intent -> NavRequest mapping ----------

    @Test
    fun activeNotificationContentIntentMapsToActiveRun() {
        val notification = WorkoutNotification.buildActiveNotification(context, snapshot())
        assertNotNull(notification.contentIntent)
        val intent: Intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertTrue(intent.getBooleanExtra(WorkoutService.EXTRA_OPEN_ACTIVE_RUN, false))
        assertNull(intent.getStringExtra(WorkoutService.EXTRA_SESSION_ID))
        assertFalse(intent.getBooleanExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, false))
        assertEquals(NavRequest.OpenActiveRun, navRequestForIntent(intent))
    }

    @Test
    fun activeNotificationFinishActionStillMapsToOpenFinishConfirm() {
        val notification = WorkoutNotification.buildActiveNotification(context, snapshot())
        val finishAction = notification.actions.last()
        val intent: Intent = shadowOf(finishAction.actionIntent).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertTrue(intent.getBooleanExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, false))
        assertEquals(NavRequest.OpenFinishConfirm, navRequestForIntent(intent))
    }

    @Test
    fun finalNotificationContentIntentMapsToSummary() {
        val notification = WorkoutNotification.buildFinalNotification(context, summary(), "finished-1")
        val intent: Intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals("finished-1", intent.getStringExtra(WorkoutService.EXTRA_SESSION_ID))
        assertFalse(intent.getBooleanExtra(WorkoutService.EXTRA_OPEN_ACTIVE_RUN, false))
        assertEquals(NavRequest.OpenSummary("finished-1"), navRequestForIntent(intent))
    }

    @Test
    fun finishConfirmExtraWinsOverSessionId() {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(WorkoutService.EXTRA_SESSION_ID, "active-1")
            .putExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, true)
        assertEquals(NavRequest.OpenFinishConfirm, navRequestForIntent(intent))
    }

    @Test
    fun plainLaunchMapsToNull() {
        assertNull(navRequestForIntent(null))
        assertNull(navRequestForIntent(Intent(context, MainActivity::class.java)))
        assertNull(
            navRequestForIntent(
                Intent(context, MainActivity::class.java)
                    .putExtra(WorkoutService.EXTRA_SESSION_ID, "   "),
            ),
        )
    }

    @Test
    fun consumingNavExtrasPreventsReplayOnRecreation() {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(WorkoutService.EXTRA_OPEN_ACTIVE_RUN, true)
            .putExtra(WorkoutService.EXTRA_SESSION_ID, "finished-1")
            .putExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM, true)
        consumeNavExtras(intent)
        assertNull(navRequestForIntent(intent))
        assertFalse(intent.hasExtra(WorkoutService.EXTRA_OPEN_ACTIVE_RUN))
        assertFalse(intent.hasExtra(WorkoutService.EXTRA_SESSION_ID))
        assertFalse(intent.hasExtra(WorkoutService.EXTRA_OPEN_FINISH_CONFIRM))
    }

    @Test
    fun finalizingNotificationKeepsTitleAndShowsFinalizingText() {
        val notification = WorkoutNotification.buildFinalizingNotification(context, "VO2 4x3")
        assertEquals(WorkoutNotification.CHANNEL_ID, notification.channelId)
        assertEquals("VO2 4x3", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Finalizando…", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue(notification.actions.isNullOrEmpty())
    }
}
