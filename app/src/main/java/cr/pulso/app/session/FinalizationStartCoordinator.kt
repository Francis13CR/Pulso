package cr.pulso.app.session

import cr.pulso.app.core.model.SessionPlan

/**
 * Pure coordinator for ACTION_START requests that arrive while the previous session is
 * still finalizing (persisting it and waiting for the completion speech).
 *
 * There is a single pending slot and the latest request wins, so the workout the user
 * chose most recently is the one that starts next.
 */
class FinalizationStartCoordinator {

    enum class StartRequestResult {
        /** No session is finalizing; start immediately through the normal path. */
        START_NOW,

        /** Finalization already posted its final notification; reset state and start now. */
        START_NOW_AFTER_RESET,

        /** Finalization is still in progress; keep this plan as the pending start. */
        QUEUED,
    }

    sealed interface PostFinalizationAction {
        /** Start the queued plan instead of waiting to stop the service. */
        data class StartPending(val plan: SessionPlan) : PostFinalizationAction

        /** No pending start: keep the final notification visible and stop after the delay. */
        data object StopAfterDelay : PostFinalizationAction
    }

    var pendingPlan: SessionPlan? = null
        private set

    val hasPending: Boolean get() = pendingPlan != null

    fun requestStart(
        plan: SessionPlan,
        finalizing: Boolean,
        finalizationCompleted: Boolean,
    ): StartRequestResult = when {
        !finalizing -> StartRequestResult.START_NOW
        finalizationCompleted -> {
            pendingPlan = null
            StartRequestResult.START_NOW_AFTER_RESET
        }
        else -> {
            pendingPlan = plan
            StartRequestResult.QUEUED
        }
    }

    /**
     * Called once the old session is persisted and its final notification has been
     * posted. Decides whether to start the queued workout or stop after the delay.
     */
    fun onFinalizationSettled(): PostFinalizationAction {
        val plan = pendingPlan ?: return PostFinalizationAction.StopAfterDelay
        pendingPlan = null
        return PostFinalizationAction.StartPending(plan)
    }

    fun reset() {
        pendingPlan = null
    }
}
