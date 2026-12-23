package cr.pulso.app.ai

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.FreeGoalsResult
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.HrCheckStatus
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.RangeStats
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.extraSegment
import cr.pulso.app.data.SessionDetail
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Builds the Spanish coaching prompts for the optional OpenCode Go analysis.
 * Only structured summary data is sent: never GPS coordinates, route points,
 * session ids, API keys or wall-clock timestamps beyond the local date.
 */
object TrainingAnalysisPrompt {

    fun systemPrompt(): String =
        "Eres un entrenador de carrera experimentado que responde en español claro, " +
            "cercano y práctico. Analiza ÚNICAMENTE los datos estructurados del " +
            "entrenamiento que recibes; no inventes datos ausentes. Si falta " +
            "información relevante, dilo brevemente.\n" +
            "Estructura tu respuesta con estas secciones:\n" +
            "1. Resumen\n" +
            "2. Puntos fuertes\n" +
            "3. Oportunidades de mejora\n" +
            "4. Sugerencias para la próxima sesión (2 o 3 acciones concretas)\n" +
            "Usa lenguaje práctico y motivador, sin tecnicismos innecesarios. Si se " +
            "incluye un perfil del corredor (edad, peso, altura, género), úsalo solo " +
            "como contexto general para adaptar el análisis; si no aparece, no lo " +
            "supongas. No hagas diagnósticos médicos ni des consejos clínicos; si " +
            "detectas señales de alarma, recomienda consultar a un profesional. " +
            "Extensión máxima aproximada: 250-300 palabras."

    fun userPrompt(
        detail: SessionDetail,
        zones: List<HrZone>,
        ageYears: Int? = null,
        weightKg: Double? = null,
        heightCm: Int? = null,
        gender: String? = null,
    ): String {
        val summary = detail.summary
        val session = detail.session
        val title = (summary?.title ?: session.title).trim().ifBlank { "Entrenamiento" }
        val mode = summary?.mode ?: detail.plan.mode
        val startedAtMs = summary?.startedAtMs?.takeIf { it > 0L } ?: session.startedAtMs
        val activeTimeMs = summary?.activeTimeMs ?: session.activeTimeMs
        val pausedMs = summary?.pausedMs ?: session.pausedMs
        val distanceMeters = summary?.distanceMeters ?: session.distanceMeters
        val avgPaceSecPerKm = summary?.avgPaceSecPerKm ?: session.avgPaceSecPerKm
        val avgHr = summary?.avgHr ?: session.avgHr
        val maxHr = summary?.maxHr ?: session.maxHr
        val freeGoalsResult = summary?.freeGoals
        val freeGoalsTarget = detail.plan.freeGoals
        val steps = summary?.steps.orEmpty()
        val splits = summary?.splits.orEmpty()

        return buildString {
            appendLine("Resumen del entrenamiento (datos estructurados):")
            appendLine("Título: $title")
            if (startedAtMs > 0L) {
                val date = Instant.ofEpochMilli(startedAtMs)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                appendLine("Fecha: $date")
            }
            appendLine(
                "Modalidad: ${if (mode == SessionMode.INTERVAL) "Intervalos" else "Carrera libre"}",
            )
            if (detail.plan.treadmillSpeedKmh != null) {
                appendLine("Lugar: cinta de correr (ritmo según la velocidad de la cinta, sin GPS)")
            }
            appendLine("Tiempo activo: ${formatActiveTime(activeTimeMs)}")
            appendLine("Tiempo en pausa: ${formatActiveTime(pausedMs)}")
            appendLine("Distancia: ${formatDistanceKm(distanceMeters)} km")
            avgPaceSecPerKm?.let { appendLine("Ritmo medio: ${formatPace(it)} /km") }
            avgHr?.let { appendLine("FC media: $it bpm") }
            maxHr?.let { appendLine("FC máxima: $it bpm") }
            summary?.avgCadence?.let { appendLine("Cadencia media: $it pasos/min") }

            runnerProfileLine(ageYears, weightKg, heightCm, gender)?.let { profile ->
                appendLine(profile)
            }

            if (zones.isNotEmpty()) {
                appendLine()
                appendLine("Zonas de frecuencia cardíaca configuradas:")
                zones.sortedBy { it.index }.forEach { zone ->
                    appendLine("Z${zone.index}: ${zone.low}-${zone.high} bpm")
                }
            }

            val goalsBlock = buildString {
                appendGoals(freeGoalsTarget, freeGoalsResult)
            }
            if (goalsBlock.isNotBlank()) {
                appendLine()
                append(goalsBlock)
            }

            if (steps.isNotEmpty()) {
                appendLine()
                appendLine("Pasos del entrenamiento:")
                steps.forEachIndexed { index, step ->
                    val spec = detail.plan.steps.getOrNull(step.stepIndex)
                    appendStep(index, step, spec)
                }
                summary?.extraSegment()?.let { extra ->
                    val pace = extra.avgPaceSecPerKm?.let { " · Ritmo medio: ${formatPace(it)} /km" }.orEmpty()
                    appendLine(
                        "Extra en modo libre tras completar el plan: " +
                            "${formatActiveTime(extra.activeTimeMs)} · " +
                            "${formatDistanceKm(extra.distanceMeters)} km$pace",
                    )
                }
            }

            if (splits.isNotEmpty()) {
                appendLine()
                appendLine("Splits por kilómetro:")
                splits.forEach { split ->
                    val parts = buildList {
                        add("Tiempo: ${formatActiveTime(split.splitTimeMs)}")
                        split.splitPaceSecPerKm?.let { add("Ritmo: ${formatPace(it)} /km") }
                        split.hrAtSplit?.let { add("FC: $it bpm") }
                        split.avgCadence?.let { add("Cadencia: $it pasos/min") }
                    }
                    appendLine("Km ${split.kilometer}: ${parts.joinToString(" · ")}")
                }
            }
        }.trimEnd() + "\n"
    }

    private fun StringBuilder.appendGoals(
        targets: FreeRunGoals?,
        result: FreeGoalsResult?,
    ) {
        if (targets == null && result == null) return
        val lines = mutableListOf<String>()
        val resultDistance = result?.distanceGoalMeters
        if (resultDistance != null) {
            val status = if (result.distanceGoalReached) "Cumplido" else "No cumplido"
            lines += "Objetivo de distancia: ${formatDistanceKm(resultDistance.toDouble())} km — $status"
        } else if (targets?.distanceMeters != null) {
            lines += "Objetivo de distancia: ${formatDistanceKm(targets.distanceMeters.toDouble())} km"
        }
        targets?.pace?.let { pace ->
            lines += "Ritmo objetivo: ${formatPace(pace.lowSecPerKm)}–${formatPace(pace.highSecPerKm)} /km"
        }
        targets?.hr?.let { hr ->
            lines += "FC objetivo: ${hr.lowBpm}–${hr.highBpm} bpm"
        }
        result?.paceStats?.let { stats ->
            lines += "Rango de ritmo:"
            lines += rangeStatsLines(stats, belowLabel = "Más rápido", aboveLabel = "Más lento")
        }
        result?.hrStats?.let { stats ->
            lines += "Rango de FC:"
            lines += rangeStatsLines(stats, belowLabel = "Por debajo", aboveLabel = "Por encima")
        }
        if (lines.isNotEmpty()) {
            appendLine("Objetivos de carrera libre:")
            lines.forEach { appendLine(it) }
        }
    }

    private fun StringBuilder.appendStep(index: Int, step: StepResult, spec: StepSpec?) {
        val label = step.label.trim().ifBlank { fallbackStepLabel(step.kind) }
        val status = if (step.skipped) "Saltado" else "Completado"
        appendLine("Paso ${index + 1}: $label — $status")
        appendLine("  Tiempo activo: ${formatActiveTime(step.activeTimeMs)}")
        if (step.distanceMeters > 0.0) {
            appendLine("  Distancia: ${formatDistanceKm(step.distanceMeters)} km")
        }
        step.avgPaceSecPerKm?.let { appendLine("  Ritmo medio: ${formatPace(it)} /km") }
        step.avgHr?.let { appendLine("  FC media: $it bpm") }
        step.maxHr?.let { appendLine("  FC máxima: $it bpm") }
        step.avgCadence?.let { appendLine("  Cadencia media: $it pasos/min") }
        step.rangeStats?.let { stats ->
            val paceTarget = spec?.target is GoalTarget.Pace
            appendLine("  Tiempo en rango:")
            appendLine(
                rangeStatsLines(
                    stats = stats,
                    belowLabel = if (paceTarget) "Más rápido" else "Por debajo",
                    aboveLabel = if (paceTarget) "Más lento" else "Por encima",
                    indent = "  ",
                ),
            )
        }
        step.repResult?.let { rep ->
            val parts = buildList {
                rep.avgPaceSecPerKm?.let { add("Ritmo medio de la serie: ${formatPace(it)} /km") }
                rep.endHr?.let { add("FC final: $it bpm") }
                rep.hrCheckStatus?.let { add("Control de FC: ${hrCheckLabel(it)}") }
            }
            if (parts.isNotEmpty()) {
                appendLine("  ${parts.joinToString(" · ")}")
            }
        }
    }

    private fun rangeStatsLines(
        stats: RangeStats,
        belowLabel: String,
        aboveLabel: String,
        indent: String = "  ",
    ): String {
        val totalMs = stats.belowLowMs + stats.inRangeMs + stats.aboveHighMs
        return buildString {
            appendLine(
                "${indent}- Dentro del rango: ${formatActiveTime(stats.inRangeMs)} " +
                    "(${rangePercentage(stats.inRangeMs, totalMs)} %)",
            )
            appendLine(
                "${indent}- $belowLabel: ${formatActiveTime(stats.belowLowMs)} " +
                    "(${rangePercentage(stats.belowLowMs, totalMs)} %)",
            )
            append(
                "${indent}- $aboveLabel: ${formatActiveTime(stats.aboveHighMs)} " +
                    "(${rangePercentage(stats.aboveHighMs, totalMs)} %)",
            )
        }
    }

    private fun fallbackStepLabel(kind: BlockType): String = when (kind) {
        BlockType.WARMUP -> "Calentamiento"
        BlockType.WORK -> "Trabajo"
        BlockType.REST -> "Descanso"
        BlockType.COOLDOWN -> "Enfriamiento"
    }

    private fun hrCheckLabel(status: HrCheckStatus): String = when (status) {
        HrCheckStatus.IN_RANGE -> "Dentro"
        HrCheckStatus.BELOW -> "Por debajo"
        HrCheckStatus.ABOVE -> "Por encima"
        HrCheckStatus.NO_DATA -> "Sin dato"
    }

    private fun rangePercentage(ms: Long, totalMs: Long): Int {
        if (totalMs <= 0L || ms <= 0L) return 0
        return ((ms.toDouble() * 100.0) / totalMs.toDouble()).roundToInt()
    }

    private fun runnerProfileLine(
        ageYears: Int?,
        weightKg: Double?,
        heightCm: Int?,
        gender: String?,
    ): String? {
        val parts = buildList {
            ageYears?.takeIf { it > 0 }?.let { add("$it años") }
            weightKg?.takeIf { it.isFinite() && it > 0.0 }?.let { add("${formatWeightKg(it)} kg") }
            heightCm?.takeIf { it > 0 }?.let { add("$it cm") }
            genderLabel(gender)?.let { add(it) }
        }
        return if (parts.isEmpty()) null else "Perfil del corredor: ${parts.joinToString(", ")}"
    }

    private fun genderLabel(raw: String?): String? = when (raw?.trim()?.lowercase(Locale.ROOT)) {
        "male" -> "masculino"
        "female" -> "femenino"
        "other" -> "otro"
        "unspecified" -> "sin especificar"
        else -> null
    }

    private fun formatWeightKg(kg: Double): String {
        val formatted = String.format(SpanishLocale, "%.2f", kg)
            .trimEnd('0')
            .trimEnd(',')
        return formatted.ifEmpty { "0" }
    }

    private fun formatPace(secPerKm: Int): String {
        if (secPerKm <= 0) return "--:--"
        val minutes = secPerKm / 60
        val seconds = secPerKm % 60
        return String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    private fun formatDistanceKm(meters: Double): String =
        String.format(SpanishLocale, "%.2f", meters / 1000.0)

    private fun formatActiveTime(ms: Long): String {
        val totalSeconds = ms.coerceAtLeast(0L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private val SpanishLocale: Locale = Locale.forLanguageTag("es")
}
