package cr.pulso.app.workout

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.WorkoutBlock

object WorkoutValidator {

    private val HR_RANGE = 40..250

    fun validate(blocks: List<WorkoutBlock>): List<String> {
        if (blocks.isEmpty()) return listOf("La plantilla no tiene bloques")

        val errors = mutableListOf<String>()
        blocks.forEachIndexed { index, block ->
            val prefix = "Bloque ${index + 1}"

            if (block.repeats < 1) {
                errors += "$prefix: las repeticiones deben ser al menos 1"
            }
            if (block.value <= 0) {
                errors += "$prefix: el valor debe ser mayor que 0"
            }
            if (block.restEnabled && block.restValue <= 0) {
                errors += "$prefix: el descanso debe tener un valor mayor que 0"
            }

            when (block.targetType) {
                TargetType.NONE -> Unit
                TargetType.PACE -> {
                    if (block.targetLow <= 0 || block.targetLow >= block.targetHigh) {
                        errors += "$prefix: el rango de ritmo es inválido (rápido debe ser menor que lento)"
                    }
                }
                TargetType.HR -> {
                    if (block.targetLow !in HR_RANGE ||
                        block.targetHigh !in HR_RANGE ||
                        block.targetLow >= block.targetHigh
                    ) {
                        errors += "$prefix: el rango de FC es inválido (40–250 bpm, mín < máx)"
                    }
                }
                TargetType.RPE -> {
                    if (block.targetLow !in 1..10 ||
                        block.targetHigh !in 1..10 ||
                        block.targetLow > block.targetHigh
                    ) {
                        errors += "$prefix: el rango de RPE es inválido (1–10)"
                    }
                }
            }

            val hasHrCheck = block.hrCheckLow != null || block.hrCheckHigh != null
            if (hasHrCheck) {
                if (block.hrCheckLow == null || block.hrCheckHigh == null) {
                    errors += "$prefix: el control de FC está incompleto"
                } else {
                    if (block.type != BlockType.WORK) {
                        errors += "$prefix: el control de FC solo se permite en bloques de trabajo"
                    }
                    val low = block.hrCheckLow
                    val high = block.hrCheckHigh
                    if (low !in HR_RANGE || high !in HR_RANGE || low >= high) {
                        errors += "$prefix: el rango de control de FC es inválido (40–250 bpm, mín < máx)"
                    }
                }
            }
        }
        return errors
    }
}
