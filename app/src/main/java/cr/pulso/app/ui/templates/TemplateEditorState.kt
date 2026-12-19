package cr.pulso.app.ui.templates

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.WorkoutBlock
import cr.pulso.app.core.model.WorkoutTemplate
import cr.pulso.app.workout.WorkoutValidator
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.util.Locale

@Serializable
enum class DistanceUnit { METERS, KILOMETERS }

/**
 * Editable text representation of one [WorkoutBlock]. Kept free of Compose so the
 * parsing/validation rules can be unit tested on the JVM.
 */
@Serializable
data class BlockDraft(
    val type: BlockType = BlockType.WORK,
    val measure: Measure = Measure.TIME,
    val valueText: String = "",
    val distanceUnit: DistanceUnit = DistanceUnit.METERS,
    val repeatsText: String = "1",
    val restEnabled: Boolean = false,
    val restMeasure: Measure = Measure.TIME,
    val restValueText: String = "",
    val restDistanceUnit: DistanceUnit = DistanceUnit.METERS,
    val targetType: TargetType = TargetType.NONE,
    val targetLowText: String = "",
    val targetHighText: String = "",
    val hrCheckEnabled: Boolean = false,
    val hrCheckLowText: String = "",
    val hrCheckHighText: String = "",
)

@Serializable
data class TemplateDraft(
    val name: String = "",
    val blocks: List<BlockDraft> = emptyList(),
)

data class TemplateBuildResult(
    val blocks: List<WorkoutBlock>,
    val errors: List<String>,
) {
    val isValid: Boolean get() = errors.isEmpty()
}

// ---------- Time (mm:ss / h:mm:ss) ----------

fun parseTimeInput(text: String): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val parts = trimmed.split(':')
    if (parts.size != 2 && parts.size != 3) return null
    if (parts.any { part -> part.isEmpty() || part.length > 8 || !part.all { it in '0'..'9' } }) return null
    val secondsLength = parts.last().length
    if (secondsLength > 2) return null

    val hours: Long
    val minutes: Long
    val seconds = parts.last().toLongOrNull() ?: return null
    if (seconds !in 0..59) return null

    if (parts.size == 2) {
        hours = 0
        minutes = parts[0].toLongOrNull() ?: return null
    } else {
        if (parts[1].length > 2) return null
        hours = parts[0].toLongOrNull() ?: return null
        minutes = parts[1].toLongOrNull() ?: return null
        if (minutes !in 0..59) return null
    }

    val total = hours * 3600 + minutes * 60 + seconds
    if (total <= 0 || total > Int.MAX_VALUE) return null
    return total.toInt()
}

fun formatTimeInput(seconds: Int): String {
    val total = seconds.coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val secs = total % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, secs)
    }
}

// ---------- Distance (meters / km decimals) ----------

private val DecimalPattern = Regex("^\\d+([.,]\\d+)?$")

fun parseDistanceInput(text: String, unit: DistanceUnit): Int? {
    val trimmed = text.trim()
    if (!DecimalPattern.matches(trimmed)) return null
    val value = try {
        BigDecimal(trimmed.replace(',', '.'))
    } catch (_: NumberFormatException) {
        return null
    }
    if (value.signum() <= 0) return null
    return try {
        when (unit) {
            DistanceUnit.METERS -> value.intValueExact()
            DistanceUnit.KILOMETERS -> value.movePointRight(3).intValueExact()
        }.takeIf { it > 0 }
    } catch (_: ArithmeticException) {
        null
    }
}

fun formatDistanceInput(meters: Int, unit: DistanceUnit): String {
    val safeMeters = meters.coerceAtLeast(0)
    return when (unit) {
        DistanceUnit.METERS -> safeMeters.toString()
        DistanceUnit.KILOMETERS -> BigDecimal(safeMeters)
            .movePointLeft(3)
            .stripTrailingZeros()
            .toPlainString()
    }
}

// ---------- Pace (m:ss per km) ----------

fun parsePaceInput(text: String): Int? {
    val trimmed = text.trim()
    val parts = trimmed.split(':')
    if (parts.size != 2) return null
    val minutesText = parts[0]
    val secondsText = parts[1]
    if (minutesText.isEmpty() || minutesText.length > 8) return null
    if (secondsText.isEmpty() || secondsText.length > 2) return null
    if (!minutesText.all { it in '0'..'9' } || !secondsText.all { it in '0'..'9' }) return null
    val minutes = minutesText.toLongOrNull() ?: return null
    val seconds = secondsText.toLongOrNull() ?: return null
    if (seconds !in 0..59) return null
    val total = minutes * 60 + seconds
    if (total <= 0 || total > Int.MAX_VALUE) return null
    return total.toInt()
}

fun formatPaceInput(secPerKm: Int): String {
    val total = secPerKm.coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}

// ---------- Plain integers / RPE / repeats ----------

fun parseIntInput(text: String): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    if (!trimmed.all { it in '0'..'9' }) return null
    return trimmed.toIntOrNull()
}

fun parseRpeInput(text: String): Int? = parseIntInput(text)?.takeIf { it in 1..10 }

fun parseRepeatsInput(text: String): Int? = parseIntInput(text)?.takeIf { it >= 1 }

fun validateTemplateName(name: String): String? =
    if (name.isBlank()) "El nombre de la plantilla es obligatorio" else null

// ---------- Draft -> blocks ----------

fun buildBlocks(drafts: List<BlockDraft>): TemplateBuildResult {
    if (drafts.isEmpty()) {
        return TemplateBuildResult(emptyList(), listOf("La plantilla no tiene bloques"))
    }

    val errors = mutableListOf<String>()
    val blocks = drafts.mapIndexed { index, draft ->
        buildBlock(index, draft, errors)
    }

    if (errors.isEmpty()) {
        errors += WorkoutValidator.validate(blocks)
    }
    return TemplateBuildResult(blocks, errors)
}

fun buildTemplate(name: String, drafts: List<BlockDraft>): TemplateBuildResult {
    val blockResult = buildBlocks(drafts)
    val nameError = validateTemplateName(name)
    val errors = buildList {
        if (nameError != null) add(nameError)
        addAll(blockResult.errors)
    }
    return blockResult.copy(errors = errors)
}

private fun buildBlock(
    index: Int,
    draft: BlockDraft,
    errors: MutableList<String>,
): WorkoutBlock {
    val prefix = "Bloque ${index + 1}"

    val value: Int = when (draft.measure) {
        Measure.TIME -> parseTimeInput(draft.valueText) ?: run {
            errors += "$prefix: el tiempo no es válido (usa m:ss o h:mm:ss)"
            0
        }
        Measure.DISTANCE -> parseDistanceInput(draft.valueText, draft.distanceUnit) ?: run {
            errors += "$prefix: la distancia no es válida (mayor que 0; usa m o km con decimales)"
            0
        }
    }

    val repeats = parseRepeatsInput(draft.repeatsText) ?: run {
        errors += "$prefix: las repeticiones deben ser un número entero mayor o igual a 1"
        1
    }

    var restMeasure = Measure.TIME
    var restValue = 0
    if (draft.restEnabled) {
        restMeasure = draft.restMeasure
        val parsedRest: Int? = when (draft.restMeasure) {
            Measure.TIME -> parseTimeInput(draft.restValueText)
            Measure.DISTANCE -> parseDistanceInput(draft.restValueText, draft.restDistanceUnit)
        }
        if (parsedRest == null) {
            if (draft.restMeasure == Measure.TIME) {
                errors += "$prefix: el descanso no es válido (usa m:ss o h:mm:ss)"
            } else {
                errors += "$prefix: la distancia de descanso no es válida (mayor que 0)"
            }
        } else {
            restValue = parsedRest
        }
    }

    var targetLow = 0
    var targetHigh = 0
    when (draft.targetType) {
        TargetType.NONE -> Unit
        TargetType.PACE -> {
            val low = parsePaceInput(draft.targetLowText)
            val high = parsePaceInput(draft.targetHighText)
            if (low == null) {
                errors += "$prefix: el ritmo rápido no es válido (usa m:ss, ej. 5:50)"
            }
            if (high == null) {
                errors += "$prefix: el ritmo lento no es válido (usa m:ss, ej. 6:05)"
            }
            targetLow = low ?: 0
            targetHigh = high ?: 0
        }
        TargetType.HR -> {
            val low = parseIntInput(draft.targetLowText)
            val high = parseIntInput(draft.targetHighText)
            if (low == null) {
                errors += "$prefix: la FC mínima debe ser un número entero (bpm)"
            }
            if (high == null) {
                errors += "$prefix: la FC máxima debe ser un número entero (bpm)"
            }
            targetLow = low ?: 0
            targetHigh = high ?: 0
        }
        TargetType.RPE -> {
            val low = parseRpeInput(draft.targetLowText)
            val high = parseRpeInput(draft.targetHighText)
            if (low == null) {
                errors += "$prefix: el RPE mínimo debe ser un entero entre 1 y 10"
            }
            if (high == null) {
                errors += "$prefix: el RPE máximo debe ser un entero entre 1 y 10"
            }
            targetLow = low ?: 0
            targetHigh = high ?: 0
        }
    }

    var hrCheckLow: Int? = null
    var hrCheckHigh: Int? = null
    if (draft.hrCheckEnabled) {
        if (draft.type != BlockType.WORK) {
            errors += "$prefix: el control de FC solo se permite en bloques de trabajo"
        } else {
            val low = parseIntInput(draft.hrCheckLowText)
            val high = parseIntInput(draft.hrCheckHighText)
            if (low == null) {
                errors += "$prefix: la FC mínima de control debe ser un número entero (bpm)"
            }
            if (high == null) {
                errors += "$prefix: la FC máxima de control debe ser un número entero (bpm)"
            }
            hrCheckLow = low
            hrCheckHigh = high
        }
    }

    return WorkoutBlock(
        id = 0,
        order = index,
        type = draft.type,
        measure = draft.measure,
        value = value,
        repeats = repeats,
        restEnabled = draft.restEnabled,
        restMeasure = restMeasure,
        restValue = restValue,
        targetType = draft.targetType,
        targetLow = targetLow,
        targetHigh = targetHigh,
        hrCheckLow = hrCheckLow,
        hrCheckHigh = hrCheckHigh,
    )
}

// ---------- Block / template -> draft ----------

fun blockToDraft(block: WorkoutBlock): BlockDraft {
    val valueText = when (block.measure) {
        Measure.TIME -> formatTimeInput(block.value)
        Measure.DISTANCE -> formatDistanceInput(block.value, DistanceUnit.METERS)
    }
    val restValueText = if (block.restEnabled) {
        when (block.restMeasure) {
            Measure.TIME -> formatTimeInput(block.restValue)
            Measure.DISTANCE -> formatDistanceInput(block.restValue, DistanceUnit.METERS)
        }
    } else {
        ""
    }
    val targetLowText = when (block.targetType) {
        TargetType.NONE -> ""
        TargetType.PACE -> formatPaceInput(block.targetLow)
        TargetType.HR, TargetType.RPE -> block.targetLow.toString()
    }
    val targetHighText = when (block.targetType) {
        TargetType.NONE -> ""
        TargetType.PACE -> formatPaceInput(block.targetHigh)
        TargetType.HR, TargetType.RPE -> block.targetHigh.toString()
    }
    val hrCheckEnabled = block.hrCheckLow != null || block.hrCheckHigh != null
    return BlockDraft(
        type = block.type,
        measure = block.measure,
        valueText = valueText,
        distanceUnit = DistanceUnit.METERS,
        repeatsText = block.repeats.toString(),
        restEnabled = block.restEnabled,
        restMeasure = block.restMeasure,
        restValueText = restValueText,
        restDistanceUnit = DistanceUnit.METERS,
        targetType = block.targetType,
        targetLowText = targetLowText,
        targetHighText = targetHighText,
        hrCheckEnabled = hrCheckEnabled,
        hrCheckLowText = block.hrCheckLow?.toString().orEmpty(),
        hrCheckHighText = block.hrCheckHigh?.toString().orEmpty(),
    )
}

fun templateToDraft(template: WorkoutTemplate): TemplateDraft = TemplateDraft(
    name = template.name,
    blocks = template.blocks.map(::blockToDraft),
)

// ---------- Template list summary ----------

fun templateSummary(template: WorkoutTemplate): String {
    val work = template.blocks.firstOrNull { it.type == BlockType.WORK }
        ?: template.blocks.firstOrNull()
        ?: return "Sin bloques"
    val parts = mutableListOf<String>()
    if (work.repeats > 1) parts += "${work.repeats} reps"
    val workText = formatSummaryValue(work.measure, work.value)
    val durationText = if (work.restEnabled) {
        "$workText / ${formatSummaryValue(work.restMeasure, work.restValue)}"
    } else {
        workText
    }
    parts += durationText
    when (work.targetType) {
        TargetType.NONE -> Unit
        TargetType.PACE -> parts += "ritmo"
        TargetType.HR -> parts += "FC"
        TargetType.RPE -> parts += "RPE ${work.targetLow}–${work.targetHigh}"
    }
    return parts.joinToString(" · ")
}

private fun formatSummaryValue(measure: Measure, value: Int): String = when (measure) {
    Measure.TIME -> formatTimeInput(value)
    Measure.DISTANCE -> if (value >= 1000) {
        "${formatDistanceInput(value, DistanceUnit.KILOMETERS)} km"
    } else {
        "$value m"
    }
}
