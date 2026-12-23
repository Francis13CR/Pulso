package cr.pulso.app.session

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.PulsoApp
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.data.db.SessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowToast
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Drives WorkoutService under Robolectric to cover the cross-feature handoff that pure
 * unit tests cannot: finishing session A while a new ACTION_START for session B is
 * queued during finalization.
 */
@RunWith(RobolectricTestRunner::class)
class WorkoutServiceFinalizationTest {

    private lateinit var app: PulsoApp
    private lateinit var controller: ServiceController<WorkoutService>
    private lateinit var service: WorkoutService
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val createdSessions = mutableListOf<String>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        runBlocking { app.container.settingsRepository.update { it.copy(startCountdownSec = 0) } }
        controller = Robolectric.buildService(WorkoutService::class.java).create()
        service = controller.get()
    }

    @After
    fun tearDown() {
        runCatching { controller.destroy() }
        runBlocking(Dispatchers.IO) {
            createdSessions.forEach { id ->
                runCatching { app.container.sessionRepository.deleteSession(id) }
            }
        }
    }

    private fun freePlan(title: String): SessionPlan {
        val id = "svc-${UUID.randomUUID()}"
        createdSessions += id
        return SessionPlan(sessionId = id, mode = SessionMode.FREE, title = title)
    }

    private fun startIntent(plan: SessionPlan): Intent =
        Intent(app, WorkoutService::class.java)
            .setAction(WorkoutService.ACTION_START)
            .putExtra(WorkoutService.EXTRA_PLAN_JSON, json.encodeToString(plan))

    private fun actionIntent(action: String): Intent =
        Intent(app, WorkoutService::class.java).setAction(action)

    private fun pumpUntil(timeoutMs: Long = 8_000L, condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(25L, TimeUnit.MILLISECONDS)
            if (condition()) return true
            Thread.sleep(5L)
        }
        shadowOf(Looper.getMainLooper()).idle()
        return condition()
    }

    private fun sessionRow(id: String): SessionEntity? = runBlocking(Dispatchers.IO) {
        app.container.database.sessionDao().getSession(id)
    }

    private fun notificationManager(): NotificationManager =
        app.getSystemService(NotificationManager::class.java)

    @Test
    fun actionStartDuringFinalizationQueuesAndStartsNewSessionAfterOldSaved() {
        val oldPlan = freePlan("Viejo")
        val newPlan = freePlan("Nuevo")

        assertEquals(
            android.app.Service.START_STICKY,
            service.onStartCommand(startIntent(oldPlan), 0, 1),
        )
        assertTrue(
            "La primera sesión debe quedar activa",
            pumpUntil { service.runState.value.snapshot?.sessionId == oldPlan.sessionId },
        )

        assertEquals(
            android.app.Service.START_STICKY,
            service.onStartCommand(actionIntent(WorkoutService.ACTION_CONFIRM_FINISH), 0, 2),
        )
        // The old finalization is in progress (persisting the session). Requesting a new
        // start now must not bounce to the old FINISHED snapshot nor be dropped.
        assertEquals(
            android.app.Service.START_STICKY,
            service.onStartCommand(startIntent(newPlan), 0, 3),
        )
        val queuedState = service.runState.value
        assertNull("No debe exponerse el snapshot FINISHED viejo a la nueva pantalla", queuedState.snapshot)
        assertTrue("La UI debe seguir cargando mientras espera la finalización", queuedState.starting)

        assertTrue(
            "La nueva sesión debe iniciarse tras guardar la anterior",
            pumpUntil {
                val snapshot = service.runState.value.snapshot
                snapshot?.sessionId == newPlan.sessionId &&
                    snapshot.status == SessionStatus.RUNNING &&
                    sessionRow(oldPlan.sessionId)?.status == SessionStatus.FINISHED.name
            },
        )

        val activeState = service.runState.value
        assertEquals(newPlan.sessionId, activeState.snapshot?.sessionId)
        assertEquals(SessionStatus.RUNNING, activeState.snapshot?.status)
        assertFalse(activeState.starting)

        val oldRow = sessionRow(oldPlan.sessionId)
        assertNotNull(oldRow)
        assertEquals(SessionStatus.FINISHED.name, oldRow?.status)
        assertNotNull("La sesión anterior debe conservar su resumen", oldRow?.summaryJson)

        val newRow = sessionRow(newPlan.sessionId)
        assertNotNull("La nueva sesión debe existir en Room", newRow)
        assertEquals(SessionStatus.RUNNING.name, newRow?.status)
        assertNull(newRow?.summaryJson)

        val finalNotification = shadowOf(notificationManager()).getNotification(
            WorkoutService.NOTIF_ID_FINAL,
        )
        assertNotNull("La notificación final de la sesión anterior debe publicarse", finalNotification)
        assertEquals(
            WorkoutNotification.TITLE_FINAL,
            finalNotification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
        )
        val finalIntent = shadowOf(finalNotification!!.contentIntent).savedIntent
        assertEquals(oldPlan.sessionId, finalIntent.getStringExtra(WorkoutService.EXTRA_SESSION_ID))

        val activeNotification = shadowOf(notificationManager()).getNotification(
            WorkoutService.NOTIF_ID_ACTIVE,
        )
        assertNotNull("La nueva sesión debe tener su notificación activa", activeNotification)
        assertTrue(
            activeNotification!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
                .contains("Nuevo"),
        )
    }

    private fun setCountdown(seconds: Int) = runBlocking {
        app.container.settingsRepository.update { it.copy(startCountdownSec = seconds) }
    }

    @Test
    fun countdownRunsBeforeTheWorkoutStarts() {
        setCountdown(1)
        val plan = freePlan("Con cuenta")
        service.onStartCommand(startIntent(plan), 0, 1)
        assertTrue("Debe mostrar la cuenta", pumpUntil { service.runState.value.countdownSec == 1 })
        assertNull("Nada se guarda durante la cuenta", sessionRow(plan.sessionId))
        assertTrue(
            "Debe empezar al terminar la cuenta",
            pumpUntil {
                service.runState.value.countdownSec == null &&
                    sessionRow(plan.sessionId)?.status == SessionStatus.RUNNING.name
            },
        )
        assertEquals(SessionStatus.RUNNING, service.runState.value.snapshot?.status)
    }

    @Test
    fun cancellingTheCountdownLeavesNoSession() {
        setCountdown(10)
        val plan = freePlan("Cancelada")
        service.onStartCommand(startIntent(plan), 0, 1)
        assertTrue(pumpUntil { service.runState.value.countdownSec != null })
        service.onStartCommand(actionIntent(WorkoutService.ACTION_CANCEL_START), 0, 2)
        assertTrue(
            "Debe volver al estado vacío",
            pumpUntil {
                val state = service.runState.value
                state.countdownSec == null && state.snapshot == null && !state.starting
            },
        )
        assertNull(sessionRow(plan.sessionId))
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun repeatedStartDuringFinalizationStartsLatestPlan() {
        val oldPlan = freePlan("Viejo")
        val firstNew = freePlan("Primero")
        val latestNew = freePlan("Último")

        service.onStartCommand(startIntent(oldPlan), 0, 1)
        assertTrue(pumpUntil { service.runState.value.snapshot?.sessionId == oldPlan.sessionId })

        service.onStartCommand(actionIntent(WorkoutService.ACTION_CONFIRM_FINISH), 0, 2)
        service.onStartCommand(startIntent(firstNew), 0, 3)
        service.onStartCommand(startIntent(latestNew), 0, 4)

        assertTrue(
            pumpUntil {
                val snapshot = service.runState.value.snapshot
                snapshot?.sessionId == latestNew.sessionId &&
                    sessionRow(oldPlan.sessionId)?.status == SessionStatus.FINISHED.name
            },
        )

        assertEquals(latestNew.sessionId, service.runState.value.snapshot?.sessionId)
        assertNull("El plan intermedio reemplazado no debe crear una sesión", sessionRow(firstNew.sessionId))
        assertEquals(SessionStatus.FINISHED.name, sessionRow(oldPlan.sessionId)?.status)
        assertEquals(SessionStatus.RUNNING.name, sessionRow(latestNew.sessionId)?.status)
        assertNotNull(shadowOf(notificationManager()).getNotification(WorkoutService.NOTIF_ID_FINAL))
    }

    @Test
    fun invalidPlanStartDoesNotTearDownActiveSession() {
        val activePlan = freePlan("Activa")
        service.onStartCommand(startIntent(activePlan), 0, 1)
        assertTrue(pumpUntil { service.runState.value.snapshot?.sessionId == activePlan.sessionId })

        val invalidIntent = Intent(app, WorkoutService::class.java)
            .setAction(WorkoutService.ACTION_START)
            .putExtra(WorkoutService.EXTRA_PLAN_JSON, "{no-es-json")
        val result = service.onStartCommand(invalidIntent, 0, 2)

        assertEquals(android.app.Service.START_STICKY, result)
        val shadowService = shadowOf(service)
        assertFalse("El servicio no debe detenerse", shadowService.isStoppedBySelf)
        assertFalse("El servicio no debe salir de primer plano", shadowService.isForegroundStopped)
        assertEquals(activePlan.sessionId, service.runState.value.snapshot?.sessionId)
        assertEquals(
            SessionStatus.RUNNING,
            service.runState.value.snapshot?.status,
        )
        assertEquals("No se pudo iniciar el entrenamiento.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun queuedStartStartsEvenWhenStartForegroundIsForbiddenInBackground() {
        val oldPlan = freePlan("Viejo")
        val newPlan = freePlan("Nuevo")

        assertEquals(
            android.app.Service.START_STICKY,
            service.onStartCommand(startIntent(oldPlan), 0, 1),
        )
        assertTrue(
            "La primera sesión debe quedar activa",
            pumpUntil { service.runState.value.snapshot?.sessionId == oldPlan.sessionId },
        )

        // Simulate Android 14+ rejecting a fresh startForeground() while the app is in the
        // background, like it can happen after the user leaves the app while the completion
        // speech is still playing. A queued start must reuse the existing foreground state.
        shadowOf(service).setThrowInStartForeground(
            IllegalStateException("ForegroundServiceStartNotAllowedException"),
        )

        assertEquals(
            android.app.Service.START_STICKY,
            service.onStartCommand(actionIntent(WorkoutService.ACTION_CONFIRM_FINISH), 0, 2),
        )
        assertEquals(
            android.app.Service.START_STICKY,
            service.onStartCommand(startIntent(newPlan), 0, 3),
        )

        assertTrue(
            "La nueva sesión debe iniciarse tras guardar la anterior sin volver a pedir startForeground",
            pumpUntil {
                val snapshot = service.runState.value.snapshot
                snapshot?.sessionId == newPlan.sessionId &&
                    snapshot.status == SessionStatus.RUNNING &&
                    sessionRow(oldPlan.sessionId)?.status == SessionStatus.FINISHED.name
            },
        )
        assertFalse("El servicio no debe haberse detenido", shadowOf(service).isStoppedBySelf)
        assertFalse("El servicio debe seguir en primer plano", shadowOf(service).isForegroundStopped)
        assertEquals(newPlan.sessionId, service.runState.value.snapshot?.sessionId)
        assertEquals(SessionStatus.RUNNING, service.runState.value.snapshot?.status)
        assertEquals(SessionStatus.FINISHED.name, sessionRow(oldPlan.sessionId)?.status)
        assertEquals(SessionStatus.RUNNING.name, sessionRow(newPlan.sessionId)?.status)
        val activeNotification = shadowOf(notificationManager()).getNotification(
            WorkoutService.NOTIF_ID_ACTIVE,
        )
        assertNotNull(activeNotification)
        assertTrue(
            activeNotification!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
                .contains("Nuevo"),
        )
    }

    @Test
    fun malformedStartDuringCompletedFinalizationStopDelayDoesNotReenterForeground() {
        val oldPlan = freePlan("Viejo")

        service.onStartCommand(startIntent(oldPlan), 0, 1)
        assertTrue(pumpUntil { service.runState.value.snapshot?.sessionId == oldPlan.sessionId })

        service.onStartCommand(actionIntent(WorkoutService.ACTION_CONFIRM_FINISH), 0, 2)
        assertTrue(
            "La finalización debe asentarse antes de la ventana de detención diferido",
            pumpUntil {
                shadowOf(notificationManager()).getNotification(WorkoutService.NOTIF_ID_FINAL) != null &&
                    shadowOf(service).isForegroundStopped
            },
        )
        assertFalse("Debe seguir dentro del margen de 6 s antes de stopSelf", shadowOf(service).isStoppedBySelf)

        val invalidIntent = Intent(app, WorkoutService::class.java)
            .setAction(WorkoutService.ACTION_START)
            .putExtra(WorkoutService.EXTRA_PLAN_JSON, "{no-es-json")
        val result = service.onStartCommand(invalidIntent, 0, 3)

        assertEquals(android.app.Service.START_NOT_STICKY, result)
        assertTrue("No debe quedar el servicio vivo tras un inicio inválido", shadowOf(service).isStoppedBySelf)
        assertFalse(
            "No debe volver a publicarse una notificación de primer plano",
            shadowOf(service).isLastForegroundNotificationAttached(),
        )
        assertNotNull("La notificación final debe permanecer", shadowOf(notificationManager()).getNotification(WorkoutService.NOTIF_ID_FINAL))
        assertEquals("No se pudo iniciar el entrenamiento.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun treadmillDistanceTypedAtTheEndReplacesTheEstimate() {
        val plan = freePlan("Cinta").copy(treadmillSpeedKmh = 10.0)
        service.onStartCommand(startIntent(plan), 0, 1)
        assertTrue(
            "La sesión debe acumular distancia sin GPS",
            pumpUntil { (service.runState.value.snapshot?.distanceMeters ?: 0.0) > 0.5 },
        )
        service.onStartCommand(
            actionIntent(WorkoutService.ACTION_TREADMILL_SPEED)
                .putExtra(WorkoutService.EXTRA_SPEED_DELTA_KMH, 2.0),
            0,
            2,
        )
        assertEquals(12.0, service.runState.value.snapshot?.treadmillSpeedKmh ?: 0.0, 0.0)
        service.onStartCommand(
            actionIntent(WorkoutService.ACTION_CONFIRM_FINISH)
                .putExtra(WorkoutService.EXTRA_FINAL_DISTANCE_METERS, 5_000.0),
            0,
            3,
        )
        assertTrue(
            "La sesión debe guardarse",
            pumpUntil { sessionRow(plan.sessionId)?.status == SessionStatus.FINISHED.name },
        )
        val row = sessionRow(plan.sessionId)!!
        assertEquals(5_000.0, row.distanceMeters, 0.001)
        assertEquals(10.0, row.treadmillSpeedKmh!!, 0.0)
    }
}
