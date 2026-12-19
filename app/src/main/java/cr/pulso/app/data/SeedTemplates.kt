package cr.pulso.app.data

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.WorkoutBlock
import cr.pulso.app.core.model.WorkoutTemplate

val SEED_TEMPLATES: List<WorkoutTemplate> = listOf(
    WorkoutTemplate(
        name = "VO2 4×3 min",
        blocks = listOf(
            WorkoutBlock(
                order = 0,
                type = BlockType.WARMUP,
                measure = Measure.TIME,
                value = 12 * 60,
            ),
            WorkoutBlock(
                order = 1,
                type = BlockType.WORK,
                measure = Measure.TIME,
                value = 3 * 60,
                repeats = 4,
                restEnabled = true,
                restMeasure = Measure.TIME,
                restValue = 2 * 60,
                targetType = TargetType.PACE,
                targetLow = 350, // 5:50 /km
                targetHigh = 365, // 6:05 /km
                hrCheckLow = 180,
                hrCheckHigh = 186,
            ),
            WorkoutBlock(
                order = 2,
                type = BlockType.COOLDOWN,
                measure = Measure.TIME,
                value = 10 * 60,
            ),
        ),
    ),
    WorkoutTemplate(
        name = "Escaleras 8×",
        blocks = listOf(
            WorkoutBlock(
                order = 0,
                type = BlockType.WARMUP,
                measure = Measure.TIME,
                value = 10 * 60,
            ),
            WorkoutBlock(
                order = 1,
                type = BlockType.WORK,
                measure = Measure.TIME,
                value = 35,
                repeats = 8,
                restEnabled = true,
                restMeasure = Measure.TIME,
                restValue = 75,
                targetType = TargetType.RPE,
                targetLow = 7,
                targetHigh = 8,
            ),
            WorkoutBlock(
                order = 2,
                type = BlockType.COOLDOWN,
                measure = Measure.TIME,
                value = 5 * 60,
            ),
        ),
    ),
)
