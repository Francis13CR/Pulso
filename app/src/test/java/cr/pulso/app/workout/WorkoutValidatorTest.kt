package cr.pulso.app.workout

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.WorkoutBlock
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutValidatorTest {

    private fun block(
        type: BlockType = BlockType.WORK,
        measure: Measure = Measure.TIME,
        value: Int = 180,
        repeats: Int = 1,
        restEnabled: Boolean = false,
        restMeasure: Measure = Measure.TIME,
        restValue: Int = 0,
        targetType: TargetType = TargetType.NONE,
        targetLow: Int = 0,
        targetHigh: Int = 0,
        hrCheckLow: Int? = null,
        hrCheckHigh: Int? = null,
    ) = WorkoutBlock(
        order = 0,
        type = type,
        measure = measure,
        value = value,
        repeats = repeats,
        restEnabled = restEnabled,
        restMeasure = restMeasure,
        restValue = restValue,
        targetType = targetType,
        targetLow = targetLow,
        targetHigh = targetHigh,
        hrCheckLow = hrCheckLow,
        hrCheckHigh = hrCheckHigh,
    )

    @Test
    fun rejectsEmptyList() {
        assertTrue(WorkoutValidator.validate(emptyList()).isNotEmpty())
    }

    @Test
    fun rejectsZeroOrNegativeValues() {
        assertTrue(WorkoutValidator.validate(listOf(block(value = 0))).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(block(measure = Measure.DISTANCE, value = 0))).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(block(value = -10))).isNotEmpty())
    }

    @Test
    fun rejectsInvalidPaceTarget() {
        val lowNotBelowHigh = block(
            targetType = TargetType.PACE,
            targetLow = 365,
            targetHigh = 350,
        )
        val equalBounds = block(
            targetType = TargetType.PACE,
            targetLow = 350,
            targetHigh = 350,
        )
        assertTrue(WorkoutValidator.validate(listOf(lowNotBelowHigh)).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(equalBounds)).isNotEmpty())
    }

    @Test
    fun rejectsInvalidHrTarget() {
        val lowOutOfRange = block(
            targetType = TargetType.HR,
            targetLow = 30,
            targetHigh = 100,
        )
        val highOutOfRange = block(
            targetType = TargetType.HR,
            targetLow = 140,
            targetHigh = 260,
        )
        val lowNotBelowHigh = block(
            targetType = TargetType.HR,
            targetLow = 160,
            targetHigh = 150,
        )
        assertTrue(WorkoutValidator.validate(listOf(lowOutOfRange)).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(highOutOfRange)).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(lowNotBelowHigh)).isNotEmpty())
    }

    @Test
    fun rejectsRpeTargetOutside1To10() {
        val lowOutOfRange = block(
            targetType = TargetType.RPE,
            targetLow = 0,
            targetHigh = 5,
        )
        val highOutOfRange = block(
            targetType = TargetType.RPE,
            targetLow = 7,
            targetHigh = 11,
        )
        assertTrue(WorkoutValidator.validate(listOf(lowOutOfRange)).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(highOutOfRange)).isNotEmpty())
    }

    @Test
    fun rejectsRestEnabledWithZeroRestValue() {
        val errors = WorkoutValidator.validate(
            listOf(
                block(
                    repeats = 4,
                    restEnabled = true,
                    restMeasure = Measure.TIME,
                    restValue = 0,
                ),
            ),
        )
        assertTrue(errors.isNotEmpty())
    }

    @Test
    fun rejectsIncompleteHrCheck() {
        val missingHigh = block(hrCheckLow = 180, hrCheckHigh = null)
        val missingLow = block(hrCheckLow = null, hrCheckHigh = 186)
        assertTrue(WorkoutValidator.validate(listOf(missingHigh)).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(missingLow)).isNotEmpty())
    }

    @Test
    fun rejectsInvalidHrCheckRange() {
        val lowNotBelowHigh = block(hrCheckLow = 186, hrCheckHigh = 180)
        val outOfRange = block(hrCheckLow = 20, hrCheckHigh = 260)
        assertTrue(WorkoutValidator.validate(listOf(lowNotBelowHigh)).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(outOfRange)).isNotEmpty())
    }

    @Test
    fun rejectsHrCheckOnNonWorkBlocks() {
        val warmupWithHrCheck = block(
            type = BlockType.WARMUP,
            value = 720,
            hrCheckLow = 140,
            hrCheckHigh = 150,
        )
        val cooldownWithHrCheck = block(
            type = BlockType.COOLDOWN,
            value = 480,
            hrCheckLow = 140,
            hrCheckHigh = 150,
        )
        assertTrue(WorkoutValidator.validate(listOf(warmupWithHrCheck)).isNotEmpty())
        assertTrue(WorkoutValidator.validate(listOf(cooldownWithHrCheck)).isNotEmpty())
    }

    @Test
    fun rejectsRepeatsBelowOne() {
        assertTrue(WorkoutValidator.validate(listOf(block(repeats = 0))).isNotEmpty())
    }

    @Test
    fun acceptsValidVo2Blocks() {
        val blocks = listOf(
            block(type = BlockType.WARMUP, value = 720),
            block(
                type = BlockType.WORK,
                value = 180,
                repeats = 4,
                restEnabled = true,
                restMeasure = Measure.TIME,
                restValue = 120,
                targetType = TargetType.PACE,
                targetLow = 350,
                targetHigh = 365,
                hrCheckLow = 180,
                hrCheckHigh = 186,
            ),
            block(type = BlockType.COOLDOWN, value = 600),
        )

        val errors = WorkoutValidator.validate(blocks)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun acceptsValidStairsBlocks() {
        val blocks = listOf(
            block(type = BlockType.WARMUP, value = 600),
            block(
                type = BlockType.WORK,
                value = 35,
                repeats = 8,
                restEnabled = true,
                restMeasure = Measure.TIME,
                restValue = 75,
                targetType = TargetType.RPE,
                targetLow = 7,
                targetHigh = 8,
            ),
            block(type = BlockType.COOLDOWN, value = 300),
        )

        val errors = WorkoutValidator.validate(blocks)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun acceptsValidDistanceAndHrBlocks() {
        val blocks = listOf(
            block(
                type = BlockType.WORK,
                measure = Measure.DISTANCE,
                value = 20,
                repeats = 3,
                restEnabled = true,
                restMeasure = Measure.DISTANCE,
                restValue = 60,
                targetType = TargetType.HR,
                targetLow = 140,
                targetHigh = 152,
            ),
        )

        val errors = WorkoutValidator.validate(blocks)
        assertTrue(errors.toString(), errors.isEmpty())
    }
}
