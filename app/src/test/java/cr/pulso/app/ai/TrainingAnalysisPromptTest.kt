package cr.pulso.app.ai

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.FreeGoalsResult
import cr.pulso.app.core.model.FreeRunGoals
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.HrCheckStatus
import cr.pulso.app.core.model.HrZone
import cr.pulso.app.core.model.KilometerSplit
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.RangeStats
import cr.pulso.app.core.model.RepResult
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionStatus
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult
import cr.pulso.app.core.model.StepSpec
import cr.pulso.app.core.model.UploadStatus
import cr.pulso.app.data.SessionDetail
import cr.pulso.app.data.db.SessionEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TrainingAnalysisPromptTest {

    private val startedAtMs = Instant.parse("2026-12-19T12:00:00Z").toEpochMilli()

    private fun session(id: String, mode: SessionMode, title: String) = SessionEntity(
        id = id,
        mode = mode.name,
        title = title,
        status = SessionStatus.FINISHED.name,
        startedAtMs = startedAtMs,
        uploadStatus = UploadStatus.UPLOADED.name,
        lastUpdatedAtMs = startedAtMs + 1_800_000L,
    )

    private fun freeDetail(): SessionDetail {
        val id = "free-secret-session-id"
        val plan = SessionPlan(
            sessionId = id,
            mode = SessionMode.FREE,
            title = "Rodaje libre",
            freeGoals = FreeRunGoals(
                distanceMeters = 5_000,
                pace = GoalTarget.Pace(330, 360),
                hr = GoalTarget.HeartRate(140, 152),
            ),
        )
        val summary = SessionSummary(
            sessionId = id,
            mode = SessionMode.FREE,
            title = "Rodaje libre",
            startedAtMs = startedAtMs,
            endedAtMs = startedAtMs + 1_560_000L,
            activeTimeMs = 1_500_000L,
            pausedMs = 60_000L,
            distanceMeters = 5_120.0,
            avgPaceSecPerKm = 293,
            avgHr = 149,
            maxHr = 171,
            freeGoals = FreeGoalsResult(
                distanceGoalMeters = 5_000,
                distanceGoalReached = true,
                paceStats = RangeStats(
                    belowLowMs = 60_000L,
                    inRangeMs = 1_200_000L,
                    aboveHighMs = 240_000L,
                ),
                hrStats = RangeStats(
                    belowLowMs = 120_000L,
                    inRangeMs = 1_260_000L,
                    aboveHighMs = 120_000L,
                ),
            ),
            steps = emptyList(),
            splits = listOf(
                KilometerSplit(
                    kilometer = 1,
                    splitTimeMs = 290_000L,
                    splitPaceSecPerKm = 290,
                    hrAtSplit = 148,
                ),
                KilometerSplit(
                    kilometer = 2,
                    splitTimeMs = 300_000L,
                    splitPaceSecPerKm = 300,
                    hrAtSplit = 151,
                ),
            ),
            completedAllSteps = false,
            finishedByCompletion = false,
        )
        return SessionDetail(
            session = session(id, SessionMode.FREE, "Rodaje libre"),
            plan = plan,
            summary = summary,
            steps = emptyList(),
        )
    }

    @Test
    fun freeRunPromptIncludesTotalsGoalsStatsSplitsAndZones() {
        val prompt = TrainingAnalysisPrompt.userPrompt(freeDetail(), listOf(
            HrZone(1, 90, 139),
            HrZone(2, 140, 152),
        ))

        val expectedDate = Instant.ofEpochMilli(startedAtMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .toString()
        assertTrue(prompt.contains("Título: Rodaje libre"))
        assertTrue(prompt.contains("Fecha: $expectedDate"))
        assertTrue(prompt.contains("Modalidad: Carrera libre"))
        assertTrue(prompt.contains("Tiempo activo: 25:00"))
        assertTrue(prompt.contains("Tiempo en pausa: 1:00"))
        assertTrue(prompt.contains("Distancia: 5,12 km"))
        assertTrue(prompt.contains("Ritmo medio: 4:53 /km"))
        assertTrue(prompt.contains("FC media: 149 bpm"))
        assertTrue(prompt.contains("FC máxima: 171 bpm"))
        assertTrue(prompt.contains("Z1: 90-139 bpm"))
        assertTrue(prompt.contains("Z2: 140-152 bpm"))
        assertTrue(prompt.contains("Objetivo de distancia: 5,00 km — Cumplido"))
        assertTrue(prompt.contains("Ritmo objetivo: 5:30–6:00 /km"))
        assertTrue(prompt.contains("FC objetivo: 140–152 bpm"))
        assertTrue(prompt.contains("Dentro del rango: 20:00 (80 %)"))
        assertTrue(prompt.contains("Más rápido: 1:00 (4 %)"))
        assertTrue(prompt.contains("Más lento: 4:00 (16 %)"))
        assertTrue(prompt.contains("Por debajo: 2:00 (8 %)"))
        assertTrue(prompt.contains("Por encima: 2:00 (8 %)"))
        assertTrue(prompt.contains("Km 1: Tiempo: 4:50 · Ritmo: 4:50 /km · FC: 148 bpm"))
        assertTrue(prompt.contains("Km 2: Tiempo: 5:00 · Ritmo: 5:00 /km · FC: 151 bpm"))

        assertFalse(prompt.contains("null", ignoreCase = true))
        assertFalse(prompt.contains("free-secret-session-id"))
        assertFalse(prompt.contains("latitude", ignoreCase = true))
        assertFalse(prompt.contains("longitude", ignoreCase = true))
        assertFalse(prompt.contains("-34.6037"))
        assertFalse(prompt.contains("-58.3816"))
        assertFalse(prompt.contains("ruta", ignoreCase = true))
        assertFalse(prompt.contains("ubicación", ignoreCase = true))
    }

    @Test
    fun intervalPromptIncludesStepsRangeLabelsAndRepResults() {
        val id = "interval-secret-session-id"
        val specs = listOf(
            StepSpec(0, 1, 1, BlockType.WARMUP, Measure.TIME, 600, null),
            StepSpec(1, 1, 1, BlockType.WORK, Measure.TIME, 180, GoalTarget.Pace(350, 365)),
            StepSpec(1, 1, 1, BlockType.REST, Measure.TIME, 60, null),
            StepSpec(2, 1, 1, BlockType.WORK, Measure.TIME, 150, GoalTarget.HeartRate(140, 152)),
        )
        val plan = SessionPlan(
            sessionId = id,
            mode = SessionMode.INTERVAL,
            title = "VO2 4×3 min",
            steps = specs,
        )
        val steps = listOf(
            StepResult(
                stepIndex = 0,
                kind = BlockType.WARMUP,
                label = "Calentamiento",
                skipped = false,
                activeTimeMs = 600_000L,
                distanceMeters = 1_500.0,
                avgPaceSecPerKm = 400,
                avgHr = 130,
                maxHr = 145,
                rangeStats = null,
                repResult = null,
            ),
            StepResult(
                stepIndex = 1,
                kind = BlockType.WORK,
                label = "Serie 1",
                skipped = false,
                activeTimeMs = 180_000L,
                distanceMeters = 900.0,
                avgPaceSecPerKm = 300,
                avgHr = 175,
                maxHr = 186,
                rangeStats = RangeStats(
                    belowLowMs = 10_000L,
                    inRangeMs = 150_000L,
                    aboveHighMs = 20_000L,
                ),
                repResult = RepResult(
                    avgPaceSecPerKm = 300,
                    endHr = 185,
                    hrCheckStatus = HrCheckStatus.IN_RANGE,
                ),
            ),
            StepResult(
                stepIndex = 2,
                kind = BlockType.REST,
                label = "Descanso",
                skipped = true,
                activeTimeMs = 0L,
                distanceMeters = 0.0,
                avgPaceSecPerKm = null,
                avgHr = null,
                maxHr = null,
                rangeStats = null,
                repResult = RepResult(
                    avgPaceSecPerKm = null,
                    endHr = null,
                    hrCheckStatus = HrCheckStatus.NO_DATA,
                ),
            ),
            StepResult(
                stepIndex = 3,
                kind = BlockType.WORK,
                label = "Serie 2",
                skipped = false,
                activeTimeMs = 150_000L,
                distanceMeters = 700.0,
                avgPaceSecPerKm = 320,
                avgHr = 150,
                maxHr = 158,
                rangeStats = RangeStats(
                    belowLowMs = 30_000L,
                    inRangeMs = 90_000L,
                    aboveHighMs = 30_000L,
                ),
                repResult = RepResult(
                    avgPaceSecPerKm = 320,
                    endHr = 142,
                    hrCheckStatus = HrCheckStatus.BELOW,
                ),
            ),
        )
        val summary = SessionSummary(
            sessionId = id,
            mode = SessionMode.INTERVAL,
            title = "VO2 4×3 min",
            startedAtMs = startedAtMs,
            endedAtMs = startedAtMs + 1_200_000L,
            activeTimeMs = 1_080_000L,
            pausedMs = 0L,
            distanceMeters = 3_100.0,
            avgPaceSecPerKm = 348,
            avgHr = 158,
            maxHr = 186,
            freeGoals = null,
            steps = steps,
            splits = emptyList(),
            completedAllSteps = false,
            finishedByCompletion = false,
        )
        val detail = SessionDetail(
            session = session(id, SessionMode.INTERVAL, "VO2 4×3 min"),
            plan = plan,
            summary = summary,
            steps = emptyList(),
        )

        val prompt = TrainingAnalysisPrompt.userPrompt(detail, emptyList())

        assertTrue(prompt.contains("Modalidad: Intervalos"))
        assertTrue(prompt.contains("Paso 1: Calentamiento — Completado"))
        assertTrue(prompt.contains("Paso 2: Serie 1 — Completado"))
        assertTrue(prompt.contains("Paso 3: Descanso — Saltado"))
        assertTrue(prompt.contains("Paso 4: Serie 2 — Completado"))
        assertTrue(prompt.contains("Ritmo medio: 5:00 /km"))
        assertTrue(prompt.contains("FC media: 175 bpm"))
        assertTrue(prompt.contains("FC máxima: 186 bpm"))
        assertTrue(prompt.contains("Dentro del rango: 2:30 (83 %)"))
        assertTrue(prompt.contains("Más rápido: 0:10 (6 %)"))
        assertTrue(prompt.contains("Más lento: 0:20 (11 %)"))
        assertTrue(
            prompt.contains(
                "Ritmo medio de la serie: 5:00 /km · FC final: 185 bpm · Control de FC: Dentro",
            ),
        )
        assertTrue(prompt.contains("Control de FC: Sin dato"))
        assertTrue(prompt.contains("Por debajo: 0:30 (20 %)"))
        assertTrue(prompt.contains("Por encima: 0:30 (20 %)"))
        assertTrue(prompt.contains("Control de FC: Por debajo"))
        assertFalse(prompt.contains("null", ignoreCase = true))
        assertFalse(prompt.contains(id))
        assertFalse(prompt.contains("latitude", ignoreCase = true))
        assertFalse(prompt.contains("longitude", ignoreCase = true))
        assertFalse(prompt.contains("ruta", ignoreCase = true))
    }

    @Test
    fun promptHandlesMissingSummaryAndEmptyDataGracefully() {
        val id = "empty-session-id"
        val detail = SessionDetail(
            session = session(id, SessionMode.FREE, "   "),
            plan = SessionPlan(
                sessionId = id,
                mode = SessionMode.FREE,
                title = "   ",
                steps = emptyList(),
                freeGoals = null,
            ),
            summary = null,
            steps = emptyList(),
        )

        val prompt = TrainingAnalysisPrompt.userPrompt(detail, emptyList())

        assertTrue(prompt.contains("Título: Entrenamiento"))
        assertTrue(prompt.contains("Modalidad: Carrera libre"))
        assertTrue(prompt.contains("Tiempo activo: 0:00"))
        assertTrue(prompt.contains("Distancia: 0,00 km"))
        assertFalse(prompt.contains("null", ignoreCase = true))
        assertFalse(prompt.contains(id))
        assertFalse(prompt.contains("Objetivos de carrera libre"))
        assertFalse(prompt.contains("Pasos del entrenamiento"))
        assertFalse(prompt.contains("Splits por kilómetro"))
        assertFalse(prompt.contains("Zonas de frecuencia cardíaca"))
        assertFalse(prompt.contains("Ritmo medio"))
        assertFalse(prompt.contains("FC media"))

        val summaryWithoutOptionalData = SessionSummary(
            sessionId = id,
            mode = SessionMode.FREE,
            title = "Suelto",
            startedAtMs = startedAtMs,
            endedAtMs = startedAtMs + 60_000L,
            activeTimeMs = 60_000L,
            pausedMs = 0L,
            distanceMeters = 200.0,
            avgPaceSecPerKm = null,
            avgHr = null,
            maxHr = null,
            freeGoals = FreeGoalsResult(
                distanceGoalMeters = 1_000,
                distanceGoalReached = false,
                paceStats = null,
                hrStats = null,
            ),
            steps = emptyList(),
            splits = emptyList(),
            completedAllSteps = false,
            finishedByCompletion = false,
        )
        val prompt2 = TrainingAnalysisPrompt.userPrompt(
            detail.copy(summary = summaryWithoutOptionalData),
            emptyList(),
        )
        assertTrue(prompt2.contains("Objetivo de distancia: 1,00 km — No cumplido"))
        assertFalse(prompt2.contains("null", ignoreCase = true))
        assertFalse(prompt2.contains("Ritmo medio"))
        assertFalse(prompt2.contains("FC media"))
        assertFalse(prompt2.contains("FC máxima"))
    }

    @Test
    fun promptIncludesRunnerProfileOnlyWhenFieldsArePresent() {
        val detail = freeDetail()

        val full = TrainingAnalysisPrompt.userPrompt(
            detail = detail,
            zones = emptyList(),
            ageYears = 42,
            weightKg = 78.0,
            heightCm = 175,
            gender = "male",
        )
        assertTrue(full.contains("Perfil del corredor: 42 años, 78 kg, 175 cm, masculino"))

        val partial = TrainingAnalysisPrompt.userPrompt(
            detail = detail,
            zones = emptyList(),
            weightKg = 78.5,
            gender = "female",
        )
        assertTrue(partial.contains("Perfil del corredor: 78,5 kg, femenino"))
        assertFalse(partial.contains("años"))

        val unspecified = TrainingAnalysisPrompt.userPrompt(
            detail = detail,
            zones = emptyList(),
            ageYears = 30,
            gender = "unspecified",
        )
        assertTrue(unspecified.contains("Perfil del corredor: 30 años, sin especificar"))

        val other = TrainingAnalysisPrompt.userPrompt(
            detail = detail,
            zones = emptyList(),
            gender = "other",
        )
        assertTrue(other.contains("Perfil del corredor: otro"))

        val none = TrainingAnalysisPrompt.userPrompt(detail, emptyList())
        assertFalse(none.contains("Perfil del corredor"))

        val invalidGender = TrainingAnalysisPrompt.userPrompt(
            detail = detail,
            zones = emptyList(),
            heightCm = 170,
            gender = "unknown-value",
        )
        assertTrue(invalidGender.contains("Perfil del corredor: 170 cm"))
        assertFalse(invalidGender.contains("unknown-value"))
    }

    @Test
    fun systemPromptRequestsSpanishCoachingWithSectionsAndNoMedicalDiagnosis() {
        val prompt = TrainingAnalysisPrompt.systemPrompt()

        assertTrue(prompt.contains("español", ignoreCase = true))
        assertTrue(prompt.contains("entrenador de carrera", ignoreCase = true))
        assertTrue(prompt.contains("Resumen"))
        assertTrue(prompt.contains("Puntos fuertes"))
        assertTrue(prompt.contains("Oportunidades de mejora"))
        assertTrue(prompt.contains("próxima sesión"))
        assertTrue(prompt.contains("diagnósticos médicos"))
        assertTrue(prompt.contains("250-300 palabras"))
    }
}
