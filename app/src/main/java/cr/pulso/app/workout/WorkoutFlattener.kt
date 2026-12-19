package cr.pulso.app.workout

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.GoalTargets
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.WorkoutBlock

object WorkoutFlattener {

    fun flatten(blocks: List<WorkoutBlock>): List<StepSpec> {
        val steps = mutableListOf<StepSpec>()
        blocks.forEachIndexed { blockIndex, block ->
            for (repetition in 1..block.repeats) {
                val isWork = block.type == BlockType.WORK
                val isRest = block.type == BlockType.REST
                steps += StepSpec(
                    blockIndex = blockIndex,
                    repetition = repetition,
                    repetitions = block.repeats,
                    kind = block.type,
                    measure = block.measure,
                    value = block.value,
                    target = if (isRest) null else GoalTargets.of(block),
                    hrCheckLow = if (isWork) block.hrCheckLow else null,
                    hrCheckHigh = if (isWork) block.hrCheckHigh else null,
                )
                if (block.restEnabled && repetition < block.repeats) {
                    steps += StepSpec(
                        blockIndex = blockIndex,
                        repetition = repetition,
                        repetitions = block.repeats,
                        kind = BlockType.REST,
                        measure = block.restMeasure,
                        value = block.restValue,
                        target = null,
                        hrCheckLow = null,
                        hrCheckHigh = null,
                    )
                }
            }
        }
        return steps
    }
}
