package cr.pulso.app.ui.summary

import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.data.SessionDetail
import cr.pulso.app.data.db.SessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionDetailLoadPolicyTest {

    private fun summary() = SessionSummary(
        sessionId = "s-1",
        mode = SessionMode.FREE,
        title = "Corrida libre",
        startedAtMs = 0L,
        endedAtMs = 60_000L,
        activeTimeMs = 60_000L,
        pausedMs = 0L,
        distanceMeters = 100.0,
        avgPaceSecPerKm = 600,
        avgHr = null,
        maxHr = null,
        freeGoals = null,
        steps = emptyList(),
        splits = emptyList(),
        completedAllSteps = false,
        finishedByCompletion = false,
    )

    private fun detail(status: String, summary: SessionSummary?): SessionDetail = SessionDetail(
        session = SessionEntity(
            id = "s-1",
            mode = "FREE",
            title = "Corrida libre",
            status = status,
            startedAtMs = 0L,
            summaryJson = if (summary == null) null else "{}",
            uploadStatus = "NOT_UPLOADED",
            lastUpdatedAtMs = 1L,
        ),
        plan = SessionPlan(sessionId = "s-1", mode = SessionMode.FREE, title = "Corrida libre"),
        summary = summary,
        steps = emptyList(),
    )

    @Test
    fun missingSessionRowRetriesThenReportsNotFound() {
        assertEquals(
            SessionDetailLoadAction.RETRY,
            SessionDetailLoadPolicy.decide(null, attempt = 0),
        )
        assertEquals(
            SessionDetailLoadAction.RETRY,
            SessionDetailLoadPolicy.decide(null, attempt = SessionDetailLoadPolicy.MAX_PENDING_ATTEMPTS - 1),
        )
        assertEquals(
            SessionDetailLoadAction.NOT_FOUND,
            SessionDetailLoadPolicy.decide(null, attempt = SessionDetailLoadPolicy.MAX_PENDING_ATTEMPTS),
        )
    }

    @Test
    fun unfinishedSessionWithoutSummaryKeepsLoadingDuringFinalization() {
        val active = detail(SessionStatus.RUNNING.name, summary = null)
        val paused = detail(SessionStatus.PAUSED.name, summary = null)

        assertEquals(
            SessionDetailLoadAction.RETRY,
            SessionDetailLoadPolicy.decide(active, attempt = 0),
        )
        assertEquals(
            SessionDetailLoadAction.RETRY,
            SessionDetailLoadPolicy.decide(paused, attempt = SessionDetailLoadPolicy.MAX_PENDING_ATTEMPTS - 1),
        )
    }

    @Test
    fun unfinishedSessionWithoutSummaryFallsBackAfterBoundedRetries() {
        val active = detail(SessionStatus.RUNNING.name, summary = null)

        assertEquals(
            SessionDetailLoadAction.LOADED,
            SessionDetailLoadPolicy.decide(active, attempt = SessionDetailLoadPolicy.MAX_PENDING_ATTEMPTS),
        )
    }

    @Test
    fun finishedSessionWithSummaryLoadsImmediately() {
        val finished = detail(SessionStatus.FINISHED.name, summary())

        assertEquals(
            SessionDetailLoadAction.LOADED,
            SessionDetailLoadPolicy.decide(finished, attempt = 0),
        )
    }

    @Test
    fun finishedSessionWithoutSummaryLoadsAsUnavailableWithoutRetry() {
        val corrupt = detail(SessionStatus.FINISHED.name, summary = null)

        assertEquals(
            SessionDetailLoadAction.LOADED,
            SessionDetailLoadPolicy.decide(corrupt, attempt = 0),
        )
    }

    @Test
    fun summaryActionsAreOfferedOnlyWhenSummaryExists() {
        assertFalse(detail(SessionStatus.RUNNING.name, summary = null).hasSummaryForActions())
        assertFalse(detail(SessionStatus.FINISHED.name, summary = null).hasSummaryForActions())
        assertTrue(detail(SessionStatus.FINISHED.name, summary()).hasSummaryForActions())
    }
}
