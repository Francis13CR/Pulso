package cr.pulso.app.session

import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinalizationStartCoordinatorTest {

    private fun plan(id: String) =
        SessionPlan(sessionId = id, mode = SessionMode.FREE, title = "Corrida $id")

    @Test
    fun startWhileFinalizingIsQueuedNotDropped() {
        val coordinator = FinalizationStartCoordinator()
        val plan = plan("new-1")

        val result = coordinator.requestStart(
            plan = plan,
            finalizing = true,
            finalizationCompleted = false,
        )

        assertEquals(FinalizationStartCoordinator.StartRequestResult.QUEUED, result)
        assertTrue(coordinator.hasPending)
        assertEquals(plan, coordinator.pendingPlan)
    }

    @Test
    fun queuedStartRunsAfterOldFinalizationSettles() {
        val coordinator = FinalizationStartCoordinator()
        val plan = plan("new-1")
        coordinator.requestStart(plan, finalizing = true, finalizationCompleted = false)

        val action = coordinator.onFinalizationSettled()

        assertEquals(
            FinalizationStartCoordinator.PostFinalizationAction.StartPending(plan),
            action,
        )
        assertFalse(coordinator.hasPending)
        assertNull(coordinator.pendingPlan)
    }

    @Test
    fun finalizationWithoutPendingStartStopsAfterDelay() {
        val coordinator = FinalizationStartCoordinator()

        val action = coordinator.onFinalizationSettled()

        assertEquals(
            FinalizationStartCoordinator.PostFinalizationAction.StopAfterDelay,
            action,
        )
    }

    @Test
    fun repeatedStartDuringFinalizationKeepsLatestPlan() {
        val coordinator = FinalizationStartCoordinator()
        val first = plan("first")
        val second = plan("second")

        coordinator.requestStart(first, finalizing = true, finalizationCompleted = false)
        val result = coordinator.requestStart(second, finalizing = true, finalizationCompleted = false)

        assertEquals(FinalizationStartCoordinator.StartRequestResult.QUEUED, result)
        assertEquals(second, coordinator.pendingPlan)
        assertEquals(
            FinalizationStartCoordinator.PostFinalizationAction.StartPending(second),
            coordinator.onFinalizationSettled(),
        )
    }

    @Test
    fun startAfterFinalNotificationPostedResetsAndStartsNow() {
        val coordinator = FinalizationStartCoordinator()
        coordinator.requestStart(plan("stale"), finalizing = true, finalizationCompleted = false)

        val result = coordinator.requestStart(
            plan("latest"),
            finalizing = true,
            finalizationCompleted = true,
        )

        assertEquals(
            FinalizationStartCoordinator.StartRequestResult.START_NOW_AFTER_RESET,
            result,
        )
        assertFalse(coordinator.hasPending)
        assertNull(coordinator.pendingPlan)
    }

    @Test
    fun startWhenNotFinalizingStartsNow() {
        val coordinator = FinalizationStartCoordinator()

        val result = coordinator.requestStart(
            plan("fresh"),
            finalizing = false,
            finalizationCompleted = false,
        )

        assertEquals(FinalizationStartCoordinator.StartRequestResult.START_NOW, result)
        assertFalse(coordinator.hasPending)
    }

    @Test
    fun resetClearsPendingPlan() {
        val coordinator = FinalizationStartCoordinator()
        coordinator.requestStart(plan("pending"), finalizing = true, finalizationCompleted = false)

        coordinator.reset()

        assertFalse(coordinator.hasPending)
        assertEquals(
            FinalizationStartCoordinator.PostFinalizationAction.StopAfterDelay,
            coordinator.onFinalizationSettled(),
        )
    }
}
