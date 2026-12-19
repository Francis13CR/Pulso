package cr.pulso.app.workout

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.GoalTargets
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.WorkoutBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutFlattenerTest {

    @Test
    fun flattenFourByThreeMinWorkWithRestAndCooldownYieldsStepsBetweenRepsOnly() {
        val blocks = listOf(
            WorkoutBlock(
                order = 0,
                type = BlockType.WORK,
                measure = Measure.TIME,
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
            WorkoutBlock(
                order = 1,
                type = BlockType.COOLDOWN,
                measure = Measure.TIME,
                value = 480,
            ),
        )

        val steps = WorkoutFlattener.flatten(blocks)

        assertEquals(8, steps.size)
        assertEquals(
            listOf(
                BlockType.WORK, BlockType.REST,
                BlockType.WORK, BlockType.REST,
                BlockType.WORK, BlockType.REST,
                BlockType.WORK, BlockType.COOLDOWN,
            ),
            steps.map { it.kind },
        )
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4, 1), steps.map { it.repetition })
        assertEquals(listOf(4, 4, 4, 4, 4, 4, 4, 1), steps.map { it.repetitions })
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 0, 1), steps.map { it.blockIndex })

        // No REST after rep 4.
        assertEquals(BlockType.WORK, steps[6].kind)
        assertEquals(4, steps[6].repetition)
        assertEquals(BlockType.COOLDOWN, steps[7].kind)

        val workSteps = steps.filter { it.kind == BlockType.WORK }
        assertEquals(4, workSteps.size)
        workSteps.forEach {
            assertEquals(GoalTarget.Pace(350, 365), it.target)
            assertEquals(180, it.hrCheckLow)
            assertEquals(186, it.hrCheckHigh)
            assertEquals(Measure.TIME, it.measure)
            assertEquals(180, it.value)
        }

        val restSteps = steps.filter { it.kind == BlockType.REST }
        assertEquals(3, restSteps.size)
        restSteps.forEach {
            assertNull(it.target)
            assertNull(it.hrCheckLow)
            assertNull(it.hrCheckHigh)
            assertEquals(Measure.TIME, it.measure)
            assertEquals(120, it.value)
        }

        assertEquals("Serie 1 de 4", StepLabels.label(steps[0]))
        assertEquals("Serie 4 de 4", StepLabels.label(steps[6]))
        assertEquals("Descanso 2 de 4", StepLabels.label(steps[3]))
        assertEquals("Enfriamiento", StepLabels.label(steps[7]))
    }

    @Test
    fun restOmittedForSingleRepetitionOrWhenRestDisabled() {
        val single = WorkoutBlock(
            order = 0,
            type = BlockType.WORK,
            measure = Measure.TIME,
            value = 60,
            repeats = 1,
            restEnabled = true,
            restValue = 30,
        )
        val singleSteps = WorkoutFlattener.flatten(listOf(single))
        assertEquals(1, singleSteps.size)
        assertEquals(BlockType.WORK, singleSteps[0].kind)
        assertEquals("Trabajo", StepLabels.label(singleSteps[0]))

        val noRest = WorkoutBlock(
            order = 0,
            type = BlockType.WORK,
            measure = Measure.TIME,
            value = 60,
            repeats = 3,
            restEnabled = false,
            restValue = 30,
        )
        val noRestSteps = WorkoutFlattener.flatten(listOf(noRest))
        assertEquals(3, noRestSteps.size)
        assertTrue(noRestSteps.all { it.kind == BlockType.WORK })
        assertEquals(listOf(1, 2, 3), noRestSteps.map { it.repetition })
    }

    @Test
    fun restBlockWithOwnTypeIsEmittedAsRestWithNoTargetOrHrCheck() {
        val blocks = listOf(
            WorkoutBlock(
                order = 0,
                type = BlockType.REST,
                measure = Measure.DISTANCE,
                value = 100,
                repeats = 2,
                targetType = TargetType.RPE,
                targetLow = 5,
                targetHigh = 6,
                hrCheckLow = 140,
                hrCheckHigh = 150,
            ),
        )

        val steps = WorkoutFlattener.flatten(blocks)

        assertEquals(2, steps.size)
        steps.forEach {
            assertEquals(BlockType.REST, it.kind)
            assertEquals(Measure.DISTANCE, it.measure)
            assertEquals(100, it.value)
            assertNull(it.target)
            assertNull(it.hrCheckLow)
            assertNull(it.hrCheckHigh)
        }
    }

    @Test
    fun flattenStairsExample() {
        val blocks = listOf(
            WorkoutBlock(
                order = 0,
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
                order = 1,
                type = BlockType.COOLDOWN,
                measure = Measure.TIME,
                value = 300,
            ),
        )

        val steps = WorkoutFlattener.flatten(blocks)

        assertEquals(16, steps.size) // 8 work + 7 rest between reps + cooldown
        val workSteps = steps.filter { it.kind == BlockType.WORK }
        val restSteps = steps.filter { it.kind == BlockType.REST }
        assertEquals(8, workSteps.size)
        assertEquals(7, restSteps.size)
        assertTrue(workSteps.all { it.target == GoalTarget.Rpe(7, 8) })
        assertTrue(restSteps.all { it.target == null })
        for (i in 0 until 15) {
            assertEquals(if (i % 2 == 0) BlockType.WORK else BlockType.REST, steps[i].kind)
        }
        assertEquals(BlockType.COOLDOWN, steps.last().kind)
        assertTrue(restSteps.all { it.measure == Measure.TIME && it.value == 75 })
    }

    @Test
    fun warmupBlockHasCalentamientoLabel() {
        val blocks = listOf(
            WorkoutBlock(
                order = 0,
                type = BlockType.WARMUP,
                measure = Measure.TIME,
                value = 720,
            ),
        )

        val steps = WorkoutFlattener.flatten(blocks)

        assertEquals(1, steps.size)
        assertEquals("Calentamiento", StepLabels.label(steps[0]))
        assertEquals(1, steps[0].repetition)
        assertEquals(1, steps[0].repetitions)
    }

    @Test
    fun goalTargetsMapsBlockTargetFields() {
        assertNull(
            GoalTargets.of(
                WorkoutBlock(order = 0, type = BlockType.WORK, measure = Measure.TIME, value = 60),
            ),
        )
        assertEquals(
            GoalTarget.Pace(350, 365),
            GoalTargets.of(
                WorkoutBlock(
                    order = 0,
                    type = BlockType.WORK,
                    measure = Measure.TIME,
                    value = 60,
                    targetType = TargetType.PACE,
                    targetLow = 350,
                    targetHigh = 365,
                ),
            ),
        )
        assertEquals(
            GoalTarget.HeartRate(140, 152),
            GoalTargets.of(
                WorkoutBlock(
                    order = 0,
                    type = BlockType.WORK,
                    measure = Measure.TIME,
                    value = 60,
                    targetType = TargetType.HR,
                    targetLow = 140,
                    targetHigh = 152,
                ),
            ),
        )
        assertEquals(
            GoalTarget.Rpe(7, 8),
            GoalTargets.of(
                WorkoutBlock(
                    order = 0,
                    type = BlockType.WORK,
                    measure = Measure.TIME,
                    value = 60,
                    targetType = TargetType.RPE,
                    targetLow = 7,
                    targetHigh = 8,
                ),
            ),
        )
    }
}
