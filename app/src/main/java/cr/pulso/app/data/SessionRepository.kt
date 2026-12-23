package cr.pulso.app.data

import androidx.room.withTransaction
import cr.pulso.app.analysis.HrTime
import cr.pulso.app.analysis.RoutineComparison
import cr.pulso.app.analysis.TimedDistance
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSnapshot
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.data.db.DbJson
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.data.db.SessionEntity
import cr.pulso.app.data.db.SessionStepEntity
import cr.pulso.app.data.db.TrackPointEntity
import cr.pulso.app.session.EngineCheckpoint
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

data class ActiveSessionRecord(
    val sessionId: String,
    val plan: SessionPlan,
    val checkpoint: EngineCheckpoint,
    val trackPointCount: Int,
    val lastIdx: Int?,
)

data class SessionDetail(
    val session: SessionEntity,
    val plan: SessionPlan,
    val summary: SessionSummary?,
    val steps: List<SessionStepEntity>,
)

class SessionRepository(private val db: PulsoDatabase) {

    private val dao = db.sessionDao()

    suspend fun createSession(plan: SessionPlan) {
        val session = SessionEntity(
            id = plan.sessionId,
            mode = plan.mode.name,
            title = plan.title,
            status = SessionStatus.RUNNING.name,
            startedAtMs = 0L,
            freeGoalsJson = plan.freeGoals?.let { DbJson.encodeToString(it) },
            uploadStatus = UploadStatus.NOT_UPLOADED.name,
            lastUpdatedAtMs = System.currentTimeMillis(),
            treadmillSpeedKmh = plan.treadmillSpeedKmh,
        )
        val steps = if (plan.mode == SessionMode.INTERVAL) {
            plan.steps.mapIndexed { index, spec ->
                SessionStepEntity(
                    sessionId = plan.sessionId,
                    stepIndex = index,
                    specJson = DbJson.encodeToString(spec),
                )
            }
        } else {
            emptyList()
        }
        db.withTransaction {
            val inserted = dao.insertSession(session)
            if (inserted != -1L && steps.isNotEmpty()) {
                dao.insertSteps(steps)
            }
        }
    }

    suspend fun saveCheckpoint(
        sessionId: String,
        checkpoint: EngineCheckpoint,
        snapshot: SessionSnapshot,
    ) {
        // The engine sets status = FINISHED before publishing its final snapshot;
        // persisting that checkpoint would strand the row as FINISHED without a
        // summary/tcx and make finishSession a no-op.
        if (checkpoint.status == SessionStatus.FINISHED) return
        dao.saveCheckpoint(
            sessionId = sessionId,
            status = checkpoint.status.name,
            startedAtMs = snapshot.startedAtMs,
            activeTimeMs = snapshot.activeTimeMs,
            pausedMs = checkpoint.pausedMs,
            distanceMeters = snapshot.distanceMeters,
            checkpointJson = DbJson.encodeToString(checkpoint),
            lastUpdatedAtMs = checkpoint.lastWallMs,
        )
    }

    suspend fun appendTrackPoints(points: List<TrackPointEntity>) {
        if (points.isEmpty()) return
        dao.insertTrackPoints(points)
    }

    suspend fun getTrackPoints(sessionId: String): List<TrackPointEntity> =
        dao.getTrackPoints(sessionId)

    suspend fun getTimedDistances(sessionId: String): List<TimedDistance> =
        dao.getTimedDistances(sessionId)

    suspend fun getHrHistogram(sessionIds: List<String>): List<HrTime> =
        if (sessionIds.isEmpty()) emptyList() else dao.getHrHistogram(sessionIds)

    /** Earlier sessions of the same interval routine, newest first. */
    suspend fun getEarlierSameRoutine(detail: SessionDetail, limit: Int = 5): List<SessionDetail> {
        val found = mutableListOf<SessionDetail>()
        for (id in dao.getEarlierIntervalIds(detail.session.startedAtMs, SAME_ROUTINE_SCAN)) {
            val other = getSessionDetail(id) ?: continue
            if (other.summary != null && RoutineComparison.isSameRoutine(detail.plan, other.plan)) found += other
            if (found.size == limit) break
        }
        return found
    }

    suspend fun loadActiveSession(): ActiveSessionRecord? {
        val session = dao.getActiveSession() ?: return null
        val checkpoint = session.checkpointJson
            ?.let { DbJson.decodeFromString<EngineCheckpoint>(it) }
            ?: return null
        val plan = session.toPlan(dao.getSteps(session.id))
        val trackPointCount = dao.countTrackPoints(session.id)
        val lastIdx = dao.maxTrackPointIdx(session.id)
        return ActiveSessionRecord(
            sessionId = session.id,
            plan = plan,
            checkpoint = checkpoint,
            trackPointCount = trackPointCount,
            lastIdx = lastIdx,
        )
    }

    /** [trackDistanceFactor] rescales the stored points when the treadmill distance was corrected. */
    suspend fun finishSession(
        sessionId: String,
        summary: SessionSummary,
        steps: List<StepResult>,
        tcxPath: String,
        endedAtMs: Long,
        trackDistanceFactor: Double = 1.0,
    ): Boolean = db.withTransaction {
        val existing = dao.getSession(sessionId) ?: return@withTransaction false
        if (existing.status == SessionStatus.FINISHED.name) return@withTransaction false

        val updated = dao.finishSession(
            sessionId = sessionId,
            startedAtMs = summary.startedAtMs,
            endedAtMs = endedAtMs,
            activeTimeMs = summary.activeTimeMs,
            pausedMs = summary.pausedMs,
            distanceMeters = summary.distanceMeters,
            avgPaceSecPerKm = summary.avgPaceSecPerKm,
            avgHr = summary.avgHr,
            maxHr = summary.maxHr,
            summaryJson = DbJson.encodeToString(summary),
            goalsResultJson = summary.freeGoals?.let { DbJson.encodeToString(it) },
            splitsJson = DbJson.encodeToString(summary.splits),
            completedAllSteps = summary.completedAllSteps,
            tcxPath = tcxPath,
            lastUpdatedAtMs = endedAtMs,
        )
        if (updated == 0) return@withTransaction false
        if (trackDistanceFactor != 1.0) dao.scaleTrackPointDistances(sessionId, trackDistanceFactor)

        steps.forEach { result ->
            dao.updateStepResult(
                sessionId = sessionId,
                stepIndex = result.stepIndex,
                resultJson = DbJson.encodeToString(result),
            )
        }
        true
    }

    fun observeHistory(): Flow<List<SessionEntity>> = dao.observeHistory()

    suspend fun getSessionDetail(sessionId: String): SessionDetail? {
        val session = dao.getSession(sessionId) ?: return null
        val steps = dao.getSteps(sessionId)
        return SessionDetail(
            session = session,
            plan = session.toPlan(steps),
            summary = session.summaryJson?.let { DbJson.decodeFromString<SessionSummary>(it) },
            steps = steps,
        )
    }

    suspend fun deleteSession(id: String) {
        dao.deleteSession(id)
    }

    suspend fun updateUploadState(
        sessionId: String,
        status: UploadStatus,
        activityId: Long? = null,
        error: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        dao.updateUploadState(
            sessionId = sessionId,
            status = status.name,
            activityId = activityId,
            error = error,
            updatedAtMs = nowMs,
        )
    }

    /**
     * Atomically claims a session for upload, stamping it UPLOADING at [nowMs].
     * A persisted UPLOADING row is claimable only when its lastUpdatedAtMs is at
     * least [staleUploadingMs] old. An UPLOADED row is claimable only when
     * [allowReupload] is true; claiming clears its activity id and upload error.
     */
    suspend fun claimUpload(
        sessionId: String,
        nowMs: Long = System.currentTimeMillis(),
        staleUploadingMs: Long,
        allowReupload: Boolean = false,
    ): Boolean = dao.claimUpload(
        sessionId = sessionId,
        uploading = UploadStatus.UPLOADING.name,
        nowMs = nowMs,
        staleBeforeMs = nowMs - staleUploadingMs,
        allowReupload = if (allowReupload) 1 else 0,
    ) > 0

    /**
     * Transitions a claimed upload to its terminal state (UPLOADED/FAILED) only if
     * the row still belongs to the claim stamped at [claimedAtMs].
     */
    suspend fun finishUpload(
        sessionId: String,
        claimedAtMs: Long,
        status: UploadStatus,
        activityId: Long? = null,
        error: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = dao.updateUploadStateIfOwned(
        sessionId = sessionId,
        claimedAtMs = claimedAtMs,
        status = status.name,
        activityId = activityId,
        error = error,
        updatedAtMs = nowMs,
    ) > 0

    private fun SessionEntity.toPlan(steps: List<SessionStepEntity>): SessionPlan = SessionPlan(
        sessionId = id,
        mode = SessionMode.valueOf(mode),
        title = title,
        steps = steps.map { DbJson.decodeFromString<StepSpec>(it.specJson) },
        freeGoals = freeGoalsJson?.let { DbJson.decodeFromString<FreeRunGoals>(it) },
        treadmillSpeedKmh = treadmillSpeedKmh,
    )

    private companion object {
        const val SAME_ROUTINE_SCAN = 60
    }
}
