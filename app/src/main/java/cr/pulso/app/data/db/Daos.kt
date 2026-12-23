package cr.pulso.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import cr.pulso.app.analysis.HrTime
import cr.pulso.app.analysis.TimedDistance
import kotlinx.coroutines.flow.Flow

@Dao
interface TemplateDao {

    @Transaction
    @Query("SELECT * FROM workout_templates ORDER BY id ASC")
    fun observeTemplates(): Flow<List<TemplateWithBlocks>>

    @Transaction
    @Query("SELECT * FROM workout_templates WHERE id = :id")
    suspend fun getTemplate(id: Long): TemplateWithBlocks?

    @Query("SELECT * FROM workout_blocks WHERE templateId = :templateId ORDER BY `order` ASC, id ASC")
    suspend fun getBlocksForTemplate(templateId: Long): List<WorkoutBlockEntity>

    @Insert
    suspend fun insertTemplate(template: WorkoutTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: WorkoutTemplateEntity)

    @Query("DELETE FROM workout_templates WHERE id = :id")
    suspend fun deleteTemplate(id: Long)

    @Query("DELETE FROM workout_blocks WHERE templateId = :templateId")
    suspend fun deleteBlocksForTemplate(templateId: Long)

    @Insert
    suspend fun insertBlocks(blocks: List<WorkoutBlockEntity>)

    @Query("SELECT COUNT(*) FROM workout_templates")
    suspend fun countTemplates(): Int
}

@Dao
interface SessionDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSession(session: SessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSteps(steps: List<SessionStepEntity>)

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getSession(id: String): SessionEntity?

    @Query(
        "SELECT * FROM sessions " +
            "WHERE status != 'FINISHED' AND checkpointJson IS NOT NULL " +
            "ORDER BY lastUpdatedAtMs DESC, startedAtMs DESC LIMIT 1",
    )
    suspend fun getActiveSession(): SessionEntity?

    @Query("SELECT * FROM session_steps WHERE sessionId = :sessionId ORDER BY stepIndex ASC")
    suspend fun getSteps(sessionId: String): List<SessionStepEntity>

    @Query(
        "UPDATE sessions SET status = :status, startedAtMs = :startedAtMs, " +
            "activeTimeMs = :activeTimeMs, pausedMs = :pausedMs, " +
            "distanceMeters = :distanceMeters, checkpointJson = :checkpointJson, " +
            "lastUpdatedAtMs = :lastUpdatedAtMs " +
            "WHERE id = :sessionId AND status != 'FINISHED' AND :status != 'FINISHED'",
    )
    suspend fun saveCheckpoint(
        sessionId: String,
        status: String,
        startedAtMs: Long,
        activeTimeMs: Long,
        pausedMs: Long,
        distanceMeters: Double,
        checkpointJson: String,
        lastUpdatedAtMs: Long,
    ): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrackPoints(points: List<TrackPointEntity>)

    @Query("SELECT * FROM track_points WHERE sessionId = :sessionId ORDER BY idx ASC")
    suspend fun getTrackPoints(sessionId: String): List<TrackPointEntity>

    @Query("UPDATE track_points SET distanceMeters = distanceMeters * :factor WHERE sessionId = :sessionId")
    suspend fun scaleTrackPointDistances(sessionId: String, factor: Double)

    @Query("SELECT timeMs, distanceMeters FROM track_points WHERE sessionId = :sessionId ORDER BY idx ASC")
    suspend fun getTimedDistances(sessionId: String): List<TimedDistance>

    /**
     * Active time spent at each heart rate. Each point lasts until the next one, but never more
     * than 10 s, so a signal gap is not credited to the last reading before it.
     */
    @Query(
        "SELECT a.heartRate AS bpm, " +
            "SUM(MIN(MAX(b.activeTimeMs - a.activeTimeMs, 0), 10000)) AS timeMs " +
            "FROM track_points a JOIN track_points b " +
            "ON b.sessionId = a.sessionId AND b.idx = a.idx + 1 " +
            "WHERE a.sessionId IN (:sessionIds) AND a.heartRate IS NOT NULL GROUP BY a.heartRate",
    )
    suspend fun getHrHistogram(sessionIds: List<String>): List<HrTime>

    @Query(
        "SELECT id FROM sessions WHERE status = 'FINISHED' AND mode = 'INTERVAL' " +
            "AND startedAtMs < :beforeMs ORDER BY startedAtMs DESC LIMIT :limit",
    )
    suspend fun getEarlierIntervalIds(beforeMs: Long, limit: Int): List<String>

    @Query("SELECT COUNT(*) FROM track_points WHERE sessionId = :sessionId")
    suspend fun countTrackPoints(sessionId: String): Int

    @Query("SELECT MAX(idx) FROM track_points WHERE sessionId = :sessionId")
    suspend fun maxTrackPointIdx(sessionId: String): Int?

    @Query(
        "UPDATE sessions SET status = 'FINISHED', startedAtMs = :startedAtMs, " +
            "endedAtMs = :endedAtMs, activeTimeMs = :activeTimeMs, pausedMs = :pausedMs, " +
            "distanceMeters = :distanceMeters, avgPaceSecPerKm = :avgPaceSecPerKm, " +
            "avgHr = :avgHr, maxHr = :maxHr, summaryJson = :summaryJson, " +
            "goalsResultJson = :goalsResultJson, splitsJson = :splitsJson, " +
            "completedAllSteps = :completedAllSteps, tcxPath = :tcxPath, " +
            "lastUpdatedAtMs = :lastUpdatedAtMs " +
            "WHERE id = :sessionId AND status != 'FINISHED'",
    )
    suspend fun finishSession(
        sessionId: String,
        startedAtMs: Long,
        endedAtMs: Long,
        activeTimeMs: Long,
        pausedMs: Long,
        distanceMeters: Double,
        avgPaceSecPerKm: Int?,
        avgHr: Int?,
        maxHr: Int?,
        summaryJson: String,
        goalsResultJson: String?,
        splitsJson: String,
        completedAllSteps: Boolean,
        tcxPath: String,
        lastUpdatedAtMs: Long,
    ): Int

    @Query(
        "UPDATE session_steps SET resultJson = :resultJson " +
            "WHERE sessionId = :sessionId AND stepIndex = :stepIndex",
    )
    suspend fun updateStepResult(sessionId: String, stepIndex: Int, resultJson: String)

    @Query("SELECT * FROM sessions WHERE status = 'FINISHED' ORDER BY startedAtMs DESC")
    fun observeHistory(): Flow<List<SessionEntity>>

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun deleteSession(id: String)

    @Query(
        "UPDATE sessions SET uploadStatus = :status, stravaActivityId = :activityId, " +
            "uploadError = :error, lastUpdatedAtMs = :updatedAtMs WHERE id = :sessionId",
    )
    suspend fun updateUploadState(
        sessionId: String,
        status: String,
        activityId: Long?,
        error: String?,
        updatedAtMs: Long,
    ): Int

    /**
     * Atomically claims the upload for [sessionId]: only sessions that are not
     * UPLOADING/UPLOADED, whose UPLOADING state is stale (lastUpdatedAtMs <=
     * staleBeforeMs), or an UPLOADED row when [allowReupload] is 1 can be claimed.
     * Returns 1 when this caller owns the claim.
     */
    @Query(
        "UPDATE sessions SET uploadStatus = :uploading, stravaActivityId = NULL, " +
            "uploadError = NULL, lastUpdatedAtMs = :nowMs " +
            "WHERE id = :sessionId AND (uploadStatus NOT IN ('UPLOADING', 'UPLOADED') " +
            "OR (uploadStatus = 'UPLOADING' AND lastUpdatedAtMs <= :staleBeforeMs) " +
            "OR (uploadStatus = 'UPLOADED' AND :allowReupload = 1))",
    )
    suspend fun claimUpload(
        sessionId: String,
        uploading: String,
        nowMs: Long,
        staleBeforeMs: Long,
        allowReupload: Int,
    ): Int

    /**
     * Fenced terminal write: only the caller that claimed the row at [claimedAtMs]
     * can transition it out of UPLOADING, so a stale failure can never overwrite
     * another attempt's state (nor an UPLOADED row).
     */
    @Query(
        "UPDATE sessions SET uploadStatus = :status, stravaActivityId = :activityId, " +
            "uploadError = :error, lastUpdatedAtMs = :updatedAtMs " +
            "WHERE id = :sessionId AND uploadStatus = 'UPLOADING' " +
            "AND lastUpdatedAtMs = :claimedAtMs",
    )
    suspend fun updateUploadStateIfOwned(
        sessionId: String,
        claimedAtMs: Long,
        status: String,
        activityId: Long?,
        error: String?,
        updatedAtMs: Long,
    ): Int
}
