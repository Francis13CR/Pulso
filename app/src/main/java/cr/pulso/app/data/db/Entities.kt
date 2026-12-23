package cr.pulso.app.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val DbJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Entity(tableName = "workout_templates")
data class WorkoutTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

@Entity(
    tableName = "workout_blocks",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutTemplateEntity::class,
            parentColumns = ["id"],
            childColumns = ["templateId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("templateId")],
)
data class WorkoutBlockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val templateId: Long,
    val order: Int,
    val type: String,
    val measure: String,
    val value: Int,
    val repeats: Int,
    val restEnabled: Boolean,
    val restMeasure: String,
    val restValue: Int,
    val targetType: String,
    val targetLow: Int,
    val targetHigh: Int,
    val hrCheckLow: Int?,
    val hrCheckHigh: Int?,
)

data class TemplateWithBlocks(
    @Embedded val template: WorkoutTemplateEntity,
    @Relation(parentColumn = "id", entityColumn = "templateId")
    val blocks: List<WorkoutBlockEntity>,
)

@Serializable
@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val mode: String,
    val title: String,
    val status: String,
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val activeTimeMs: Long = 0,
    val pausedMs: Long = 0,
    val distanceMeters: Double = 0.0,
    val avgPaceSecPerKm: Int? = null,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val freeGoalsJson: String? = null,
    val goalsResultJson: String? = null,
    val splitsJson: String? = null,
    val checkpointJson: String? = null,
    val summaryJson: String? = null,
    val completedAllSteps: Boolean? = null,
    val uploadStatus: String,
    val stravaActivityId: Long? = null,
    val uploadError: String? = null,
    val tcxPath: String? = null,
    val lastUpdatedAtMs: Long,
    val treadmillSpeedKmh: Double? = null,
)

@Serializable
@Entity(
    tableName = "session_steps",
    primaryKeys = ["sessionId", "stepIndex"],
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SessionStepEntity(
    val sessionId: String,
    val stepIndex: Int,
    val specJson: String,
    val resultJson: String? = null,
)

@Serializable
@Entity(
    tableName = "track_points",
    primaryKeys = ["sessionId", "idx"],
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class TrackPointEntity(
    val sessionId: String,
    val idx: Int,
    val timeMs: Long,
    val latitude: Double?,
    val longitude: Double?,
    val elevationM: Double?,
    val accuracyM: Float,
    val distanceMeters: Double,
    val activeTimeMs: Long,
    val heartRate: Int?,
    val stepIndex: Int?,
    val cadence: Int? = null,
)
