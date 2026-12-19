package cr.pulso.app.workout

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.StepSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StepLabelsTest {

    private fun step(
        kind: BlockType,
        repetition: Int = 1,
        repetitions: Int = 1,
    ) = StepSpec(
        blockIndex = 0,
        repetition = repetition,
        repetitions = repetitions,
        kind = kind,
        measure = Measure.TIME,
        value = 60,
        target = null,
    )

    @Test
    fun targetTextFormatsPaceHrRpeAndNull() {
        assertEquals("5:50–6:05 /km", StepLabels.targetText(GoalTarget.Pace(350, 365)))
        assertEquals("5:05–5:30 /km", StepLabels.targetText(GoalTarget.Pace(305, 330)))
        assertEquals("140–152 bpm", StepLabels.targetText(GoalTarget.HeartRate(140, 152)))
        assertEquals("RPE 7–8", StepLabels.targetText(GoalTarget.Rpe(7, 8)))
        assertNull(StepLabels.targetText(null))
    }

    @Test
    fun labelUsesSpanishNamesForKindsAndRepetitions() {
        assertEquals("Calentamiento", StepLabels.label(step(BlockType.WARMUP)))
        assertEquals("Enfriamiento", StepLabels.label(step(BlockType.COOLDOWN)))
        assertEquals("Trabajo", StepLabels.label(step(BlockType.WORK)))
        assertEquals("Serie 1 de 4", StepLabels.label(step(BlockType.WORK, repetition = 1, repetitions = 4)))
        assertEquals("Serie 3 de 8", StepLabels.label(step(BlockType.WORK, repetition = 3, repetitions = 8)))
        assertEquals("Descanso", StepLabels.label(step(BlockType.REST)))
        assertEquals("Descanso 2 de 4", StepLabels.label(step(BlockType.REST, repetition = 2, repetitions = 4)))
    }
}
