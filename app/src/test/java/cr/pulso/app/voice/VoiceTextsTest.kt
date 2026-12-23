package cr.pulso.app.voice

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.GoalTarget
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.StepSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VoiceTextsTest {

    private fun step(
        kind: BlockType = BlockType.WORK,
        repetition: Int = 1,
        repetitions: Int = 1,
        measure: Measure = Measure.TIME,
        value: Int = 180,
        target: GoalTarget? = null,
    ) = StepSpec(
        blockIndex = 0,
        repetition = repetition,
        repetitions = repetitions,
        kind = kind,
        measure = measure,
        value = value,
        target = target,
    )

    @Test
    fun speakPaceSpellsOutMinutesAndSeconds() {
        assertEquals("5 minutos por kilómetro", VoiceTexts.speakPace(300))
        assertEquals("5 minutos 50 segundos por kilómetro", VoiceTexts.speakPace(350))
        assertEquals("6 minutos 5 segundos por kilómetro", VoiceTexts.speakPace(365))
    }

    @Test
    fun noSpokenPaceLooksLikeATimeOfDay() {
        val pace = GoalTarget.Pace(300, 360)
        val spoken = listOf(
            VoiceTexts.paceFast(280, 300, 360),
            VoiceTexts.paceSlow(400, 300, 360),
            VoiceTexts.paceRepeatFast(280),
            VoiceTexts.paceRepeatSlow(400),
            VoiceTexts.split(1, 300_000, 300, 150),
            VoiceTexts.split(1, 420_000, 300, 150),
            VoiceTexts.stepStart(step(target = pace)),
            VoiceTexts.stepResult("Serie 1", 300, 150, null, null, null),
        )
        spoken.forEach { text ->
            assertFalse("Suena como una hora: $text", Regex("\\d:\\d").containsMatchIn(text))
        }
    }

    @Test
    fun speakDurationReadsHoursMinutesAndSeconds() {
        assertEquals("3 minutos", VoiceTexts.speakDuration(180_000))
        assertEquals("2 minutos 30 segundos", VoiceTexts.speakDuration(150_000))
        assertEquals("35 segundos", VoiceTexts.speakDuration(35_000))
        assertEquals("1 hora 5 minutos", VoiceTexts.speakDuration(3_900_000))
        assertEquals("1 hora", VoiceTexts.speakDuration(3_600_000))
        assertEquals("1 minuto", VoiceTexts.speakDuration(60_000))
        assertEquals("1 segundo", VoiceTexts.speakDuration(1_000))
        assertEquals("0 segundos", VoiceTexts.speakDuration(0))
        assertEquals("0 segundos", VoiceTexts.speakDuration(-5_000))
    }

    @Test
    fun speakDistanceReadsKilometersAndMeters() {
        assertEquals("5 kilómetros", VoiceTexts.speakDistance(5000))
        assertEquals("1 kilómetro", VoiceTexts.speakDistance(1000))
        assertEquals("60 metros", VoiceTexts.speakDistance(60))
        assertEquals("1 metro", VoiceTexts.speakDistance(1))
        assertEquals("0 metros", VoiceTexts.speakDistance(0))
        assertEquals("5 coma 5 kilómetros", VoiceTexts.speakDistance(5500))
        assertEquals("5 coma 25 kilómetros", VoiceTexts.speakDistance(5250))
        assertEquals("5 coma 05 kilómetros", VoiceTexts.speakDistance(5050))
    }

    @Test
    fun heartRateRangeMessagesUseTuteoNeutral() {
        assertEquals(
            "Frecuencia alta: 155, por encima de 152. Baja el ritmo.",
            VoiceTexts.hrHigh(155, 152),
        )
        assertEquals(
            "Frecuencia baja: 137, por debajo de 140. Sube el ritmo.",
            VoiceTexts.hrLow(137, 140),
        )
        assertEquals(
            "Sigue alta: 156. Baja el ritmo.",
            VoiceTexts.hrRepeatHigh(156),
        )
        assertEquals(
            "Sigue baja: 137. Sube el ritmo.",
            VoiceTexts.hrRepeatLow(137),
        )
    }

    @Test
    fun paceRangeMessagesUseTuteoNeutral() {
        assertEquals(
            "Vas rápido: 5 minutos 40 segundos por kilómetro. " +
                "Baja a entre 5 minutos 50 segundos y 6 minutos 5 segundos por kilómetro.",
            VoiceTexts.paceFast(340, 350, 365),
        )
        assertEquals(
            "Vas lento: 6 minutos 12 segundos por kilómetro. " +
                "Sube a entre 5 minutos 50 segundos y 6 minutos 5 segundos por kilómetro.",
            VoiceTexts.paceSlow(372, 350, 365),
        )
        assertEquals(
            "Sigue rápido: 5 minutos 40 segundos por kilómetro. Baja el ritmo.",
            VoiceTexts.paceRepeatFast(340),
        )
        assertEquals(
            "Sigue lento: 6 minutos 12 segundos por kilómetro. Sube el ritmo.",
            VoiceTexts.paceRepeatSlow(372),
        )
    }

    @Test
    fun goalReachedSpeaksDistance() {
        assertEquals("Objetivo cumplido: 5 kilómetros.", VoiceTexts.goalReached(5000))
        assertEquals("Objetivo cumplido: 1 kilómetro.", VoiceTexts.goalReached(1000))
    }

    @Test
    fun splitIncludesOptionalPaceAndHeartRate() {
        assertEquals(
            "1 kilómetro, ritmo 6 minutos 5 segundos por kilómetro, FC 146.",
            VoiceTexts.split(1, 365_000, 365, 146),
        )
        assertEquals(
            "1 kilómetro, 6 minutos 5 segundos.",
            VoiceTexts.split(1, 365_000, null, null),
        )
        assertEquals(
            "2 kilómetros, 1 hora 1 minuto 5 segundos, " +
                "ritmo 6 minutos 5 segundos por kilómetro, FC 150.",
            VoiceTexts.split(2, 3_665_000, 365, 150),
        )
    }

    @Test
    fun stepStartAnnouncesWarmupAndWorkTargets() {
        assertEquals(
            "Calentamiento, 12 minutos.",
            VoiceTexts.stepStart(
                step(kind = BlockType.WARMUP, measure = Measure.TIME, value = 720),
            ),
        )
        assertEquals(
            "Serie 1 de 4, 3 minutos, ritmo entre 5 minutos 50 segundos y 6 minutos 5 segundos por kilómetro.",
            VoiceTexts.stepStart(
                step(
                    repetition = 1,
                    repetitions = 4,
                    value = 180,
                    target = GoalTarget.Pace(350, 365),
                ),
            ),
        )
        assertEquals(
            "Serie 1 de 8, 35 segundos, RPE 7 a 8.",
            VoiceTexts.stepStart(
                step(
                    repetition = 1,
                    repetitions = 8,
                    value = 35,
                    target = GoalTarget.Rpe(7, 8),
                ),
            ),
        )
        assertEquals(
            "Serie 1 de 4, 3 minutos a 140 a 152 pulsaciones.",
            VoiceTexts.stepStart(
                step(
                    repetition = 1,
                    repetitions = 4,
                    value = 180,
                    target = GoalTarget.HeartRate(140, 152),
                ),
            ),
        )
        assertEquals(
            "Trabajo, 400 metros, ritmo entre 5 minutos 50 segundos y 6 minutos 5 segundos por kilómetro.",
            VoiceTexts.stepStart(
                step(
                    measure = Measure.DISTANCE,
                    value = 400,
                    target = GoalTarget.Pace(350, 365),
                ),
            ),
        )
        assertEquals(
            "Enfriamiento, 8 minutos.",
            VoiceTexts.stepStart(
                step(kind = BlockType.COOLDOWN, measure = Measure.TIME, value = 480),
            ),
        )
    }

    @Test
    fun restStartAnnouncesRestDurationOrDistance() {
        assertEquals(
            "Descanso, 2 minutos.",
            VoiceTexts.restStart(
                step(kind = BlockType.REST, repetition = 1, repetitions = 4, value = 120),
            ),
        )
        assertEquals(
            "Descanso, 200 metros.",
            VoiceTexts.restStart(
                step(kind = BlockType.REST, measure = Measure.DISTANCE, value = 200),
            ),
        )
    }

    @Test
    fun stepResultCombinesPaceHeartRateCheckAndNextStep() {
        assertEquals(
            "Serie 2 lista: ritmo 5 minutos 57 segundos por kilómetro, FC 183, dentro de 180 a 186. Descanso, 2 minutos.",
            VoiceTexts.stepResult("Serie 2", 357, 183, 180, 186, "Descanso, 2 minutos."),
        )
        assertEquals(
            "Serie 2 lista: ritmo 5 minutos 57 segundos por kilómetro, FC 178, por debajo de 180 a 186.",
            VoiceTexts.stepResult("Serie 2", 357, 178, 180, 186, null),
        )
        assertEquals(
            "Serie 2 lista: ritmo 5 minutos 57 segundos por kilómetro, FC 190, por encima de 180 a 186.",
            VoiceTexts.stepResult("Serie 2", 357, 190, 180, 186, null),
        )
        assertEquals(
            "Serie 2 lista: ritmo 5 minutos 57 segundos por kilómetro, sin dato de FC.",
            VoiceTexts.stepResult("Serie 2", 357, null, 180, 186, null),
        )
        assertEquals(
            "Serie 2 lista: FC 183.",
            VoiceTexts.stepResult("Serie 2", null, 183, null, null, null),
        )
        assertEquals(
            "Serie 2 lista: ritmo 5 minutos 57 segundos por kilómetro. Descanso, 2 minutos.",
            VoiceTexts.stepResult("Serie 2", 357, null, null, null, "Descanso, 2 minutos."),
        )
    }

    @Test
    fun fixedSessionAndBandMessages() {
        assertEquals(
            "Entrenamiento completado. Sigues en modo libre hasta que finalices.",
            VoiceTexts.sessionComplete(),
        )
        assertEquals("Se perdió la banda.", VoiceTexts.bandLost())
        assertEquals("Banda reconectada.", VoiceTexts.bandReconnected())
    }
}
