package cr.pulso.app.ui.templates

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.Measure
import cr.pulso.app.core.model.TargetType
import cr.pulso.app.core.model.WorkoutBlock
import cr.pulso.app.core.model.WorkoutTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateEditorStateTest {

    // ---------- Time parsing / formatting ----------

    @Test
    fun `parseTimeInput accepts m ss and h mm ss`() {
        assertEquals(180, parseTimeInput("3:00"))
        assertEquals(3750, parseTimeInput("1:02:30"))
        assertEquals(30, parseTimeInput("0:30"))
        assertEquals(720, parseTimeInput("12:00"))
        assertEquals(330, parseTimeInput("0:05:30"))
        assertEquals(255, parseTimeInput(" 4:15 "))
        assertEquals(3600, parseTimeInput("1:00:00"))
        assertEquals(3600, parseTimeInput("60:00"))
    }

    @Test
    fun `parseTimeInput rejects blank malformed negative zero and out of range parts`() {
        val invalid = listOf(
            "",
            "   ",
            "3",
            "abc",
            "-3:00",
            "3:-5",
            "3:60",
            "1:60:00",
            "1:02:60",
            "0:00",
            "0:0:0",
            "1:2:3:4",
            "3:0a",
            "3.5:00",
            ":30",
            "3:",
            "3:005",
            "1:2:",
        )
        invalid.forEach { input ->
            assertNull("Expected invalid time: '$input'", parseTimeInput(input))
        }
    }

    @Test
    fun `formatTimeInput uses m ss under an hour and h mm ss from an hour`() {
        assertEquals("3:00", formatTimeInput(180))
        assertEquals("1:02:30", formatTimeInput(3750))
        assertEquals("0:30", formatTimeInput(30))
        assertEquals("7:00", formatTimeInput(420))
        assertEquals("1:00:00", formatTimeInput(3600))
        assertEquals("0:00", formatTimeInput(0))
    }

    // ---------- Distance parsing / formatting ----------

    @Test
    fun `parseDistanceInput supports meters and kilometer decimals`() {
        assertEquals(20, parseDistanceInput("20", DistanceUnit.METERS))
        assertEquals(20, parseDistanceInput(" 20 ", DistanceUnit.METERS))
        assertEquals(2500, parseDistanceInput("2.5", DistanceUnit.KILOMETERS))
        assertEquals(2500, parseDistanceInput("2,5", DistanceUnit.KILOMETERS))
        assertEquals(5000, parseDistanceInput("5", DistanceUnit.KILOMETERS))
        assertEquals(1, parseDistanceInput("0.001", DistanceUnit.KILOMETERS))
        assertEquals(20, parseDistanceInput("20.0", DistanceUnit.METERS))
    }

    @Test
    fun `parseDistanceInput rejects invalid blank zero negative and fractional meters`() {
        val invalidMeters = listOf("", "  ", "abc", "-20", "0", "0.0", "20.5", ".5", "1,5", "20 m")
        invalidMeters.forEach { input ->
            assertNull("Expected invalid meters: '$input'", parseDistanceInput(input, DistanceUnit.METERS))
        }
        val invalidKm = listOf("", "  ", "abc", "-2.5", "0", "0.000", "0.0005", "1.2345", "2 km")
        invalidKm.forEach { input ->
            assertNull("Expected invalid km: '$input'", parseDistanceInput(input, DistanceUnit.KILOMETERS))
        }
    }

    @Test
    fun `formatDistanceInput renders meters and km without trailing zeros`() {
        assertEquals("20", formatDistanceInput(20, DistanceUnit.METERS))
        assertEquals("2500", formatDistanceInput(2500, DistanceUnit.METERS))
        assertEquals("2.5", formatDistanceInput(2500, DistanceUnit.KILOMETERS))
        assertEquals("2", formatDistanceInput(2000, DistanceUnit.KILOMETERS))
        assertEquals("0.02", formatDistanceInput(20, DistanceUnit.KILOMETERS))
        assertEquals("1.5", formatDistanceInput(1500, DistanceUnit.KILOMETERS))
    }

    // ---------- Pace parsing / formatting ----------

    @Test
    fun `parsePaceInput parses m ss per km`() {
        assertEquals(350, parsePaceInput("5:50"))
        assertEquals(365, parsePaceInput("6:05"))
        assertEquals(300, parsePaceInput("5:00"))
        assertEquals(245, parsePaceInput(" 4:05 "))
    }

    @Test
    fun `parsePaceInput rejects invalid pace strings`() {
        val invalid = listOf("", " ", "5", "5:60", "0:00", "abc", "-5:50", "5:5x", "1:02:03", "5:", ":50")
        invalid.forEach { input ->
            assertNull("Expected invalid pace: '$input'", parsePaceInput(input))
        }
    }

    @Test
    fun `formatPaceInput renders m ss`() {
        assertEquals("5:50", formatPaceInput(350))
        assertEquals("6:05", formatPaceInput(365))
        assertEquals("5:00", formatPaceInput(300))
    }

    // ---------- RPE / repeats / name ----------

    @Test
    fun `parseRpeInput accepts integers 1 to 10 only`() {
        assertEquals(1, parseRpeInput("1"))
        assertEquals(7, parseRpeInput("7"))
        assertEquals(10, parseRpeInput("10"))
        listOf("0", "11", "7.5", "-1", "abc", "", "  ").forEach { input ->
            assertNull("Expected invalid RPE: '$input'", parseRpeInput(input))
        }
    }

    @Test
    fun `parseRepeatsInput accepts integers at least 1`() {
        assertEquals(1, parseRepeatsInput("1"))
        assertEquals(4, parseRepeatsInput("4"))
        assertEquals(12, parseRepeatsInput(" 12 "))
        listOf("0", "-1", "1.5", "abc", "").forEach { input ->
            assertNull("Expected invalid repeats: '$input'", parseRepeatsInput(input))
        }
    }

    @Test
    fun `validateTemplateName requires non blank name`() {
        val blankError = validateTemplateName("   ")
        assertNotNull(blankError)
        assertNull(validateTemplateName("VO2 4×3 min"))
    }

    // ---------- Building blocks ----------

    @Test
    fun `buildBlocks builds VO2 work block with pace range rest and hr check`() {
        val draft = BlockDraft(
            type = BlockType.WORK,
            measure = Measure.TIME,
            valueText = "3:00",
            repeatsText = "4",
            restEnabled = true,
            restMeasure = Measure.TIME,
            restValueText = "2:00",
            targetType = TargetType.PACE,
            targetLowText = "5:50",
            targetHighText = "6:05",
            hrCheckEnabled = true,
            hrCheckLowText = "180",
            hrCheckHighText = "186",
        )
        val result = buildBlocks(listOf(draft))
        assertTrue(result.errors.toString(), result.isValid)
        assertEquals(
            listOf(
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
            ),
            result.blocks,
        )
    }

    @Test
    fun `buildBlocks builds stairs RPE work block`() {
        val draft = BlockDraft(
            type = BlockType.WORK,
            measure = Measure.TIME,
            valueText = "0:35",
            repeatsText = "8",
            restEnabled = true,
            restMeasure = Measure.TIME,
            restValueText = "1:15",
            targetType = TargetType.RPE,
            targetLowText = "7",
            targetHighText = "8",
        )
        val result = buildBlocks(listOf(draft))
        assertTrue(result.errors.toString(), result.isValid)
        val block = result.blocks.single()
        assertEquals(35, block.value)
        assertEquals(8, block.repeats)
        assertTrue(block.restEnabled)
        assertEquals(75, block.restValue)
        assertEquals(TargetType.RPE, block.targetType)
        assertEquals(7, block.targetLow)
        assertEquals(8, block.targetHigh)
        assertNull(block.hrCheckLow)
        assertNull(block.hrCheckHigh)
    }

    @Test
    fun `buildBlocks builds single warmup repeats one with rest off`() {
        val draft = BlockDraft(
            type = BlockType.WARMUP,
            measure = Measure.TIME,
            valueText = "12:00",
            repeatsText = "1",
            restEnabled = false,
        )
        val result = buildBlocks(listOf(draft))
        assertTrue(result.errors.toString(), result.isValid)
        assertEquals(
            WorkoutBlock(
                order = 0,
                type = BlockType.WARMUP,
                measure = Measure.TIME,
                value = 720,
                repeats = 1,
                restEnabled = false,
                restMeasure = Measure.TIME,
                restValue = 0,
                targetType = TargetType.NONE,
                targetLow = 0,
                targetHigh = 0,
                hrCheckLow = null,
                hrCheckHigh = null,
            ),
            result.blocks.single(),
        )
    }

    @Test
    fun `buildBlocks parses distance blocks in km and meters`() {
        val kmDraft = BlockDraft(
            type = BlockType.WORK,
            measure = Measure.DISTANCE,
            valueText = "2.5",
            distanceUnit = DistanceUnit.KILOMETERS,
            repeatsText = "2",
            restEnabled = true,
            restMeasure = Measure.DISTANCE,
            restValueText = "200",
            restDistanceUnit = DistanceUnit.METERS,
        )
        val kmResult = buildBlocks(listOf(kmDraft))
        assertTrue(kmResult.errors.toString(), kmResult.isValid)
        val kmBlock = kmResult.blocks.single()
        assertEquals(Measure.DISTANCE, kmBlock.measure)
        assertEquals(2500, kmBlock.value)
        assertEquals(Measure.DISTANCE, kmBlock.restMeasure)
        assertEquals(200, kmBlock.restValue)

        val meterDraft = BlockDraft(
            type = BlockType.WORK,
            measure = Measure.DISTANCE,
            valueText = "20",
            distanceUnit = DistanceUnit.METERS,
            repeatsText = "3",
        )
        val meterResult = buildBlocks(listOf(meterDraft))
        assertTrue(meterResult.errors.toString(), meterResult.isValid)
        assertEquals(20, meterResult.blocks.single().value)
    }

    @Test
    fun `buildBlocks preserves block order and uses order index`() {
        val drafts = listOf(
            BlockDraft(type = BlockType.WARMUP, valueText = "10:00", repeatsText = "1"),
            BlockDraft(
                type = BlockType.WORK,
                valueText = "1:00",
                repeatsText = "4",
                targetType = TargetType.HR,
                targetLowText = "150",
                targetHighText = "160",
            ),
            BlockDraft(type = BlockType.COOLDOWN, valueText = "5:00", repeatsText = "1"),
        )
        val result = buildBlocks(drafts)
        assertTrue(result.errors.toString(), result.isValid)
        assertEquals(listOf(0, 1, 2), result.blocks.map { it.order })
        assertEquals(
            listOf(BlockType.WARMUP, BlockType.WORK, BlockType.COOLDOWN),
            result.blocks.map { it.type },
        )
        assertEquals(150, result.blocks[1].targetLow)
        assertEquals(160, result.blocks[1].targetHigh)
    }

    @Test
    fun `buildBlocks ignores inactive target rest and hr check text`() {
        val draft = BlockDraft(
            type = BlockType.COOLDOWN,
            measure = Measure.TIME,
            valueText = "5:00",
            repeatsText = "1",
            restEnabled = false,
            restValueText = "basura",
            targetType = TargetType.NONE,
            targetLowText = "basura",
            targetHighText = "basura",
            hrCheckEnabled = false,
            hrCheckLowText = "basura",
            hrCheckHighText = "basura",
        )
        val result = buildBlocks(listOf(draft))
        assertTrue(result.errors.toString(), result.isValid)
        val block = result.blocks.single()
        assertEquals(0, block.restValue)
        assertEquals(TargetType.NONE, block.targetType)
        assertNull(block.hrCheckLow)
        assertNull(block.hrCheckHigh)
    }

    @Test
    fun `buildBlocks accepts equal RPE bounds`() {
        val result = buildBlocks(
            listOf(
                BlockDraft(
                    type = BlockType.WORK,
                    valueText = "1:00",
                    repeatsText = "2",
                    targetType = TargetType.RPE,
                    targetLowText = "8",
                    targetHighText = "8",
                ),
            ),
        )
        assertTrue(result.errors.toString(), result.isValid)
        assertEquals(8, result.blocks.single().targetLow)
        assertEquals(8, result.blocks.single().targetHigh)
    }

    // ---------- Invalid drafts produce errors ----------

    @Test
    fun `empty drafts produce error`() {
        val result = buildBlocks(emptyList())
        assertFalse(result.isValid)
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.errors.isNotEmpty())
    }

    @Test
    fun `blank and zero time values produce block errors`() {
        val blank = buildBlocks(listOf(BlockDraft(type = BlockType.WORK, measure = Measure.TIME, valueText = "")))
        assertFalse(blank.isValid)
        assertTrue(blank.errors.any { it.contains("Bloque 1") && it.contains("tiempo") })

        val zero = buildBlocks(listOf(BlockDraft(type = BlockType.WORK, measure = Measure.TIME, valueText = "0:00")))
        assertFalse(zero.isValid)
        assertTrue(zero.errors.any { it.contains("Bloque 1") })
    }

    @Test
    fun `invalid distance value produces block error`() {
        val result = buildBlocks(
            listOf(
                BlockDraft(
                    type = BlockType.WORK,
                    measure = Measure.DISTANCE,
                    valueText = "0",
                    distanceUnit = DistanceUnit.METERS,
                ),
            ),
        )
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("Bloque 1") && it.contains("distancia") })
    }

    @Test
    fun `repeats below one or blank produce error`() {
        listOf("0", "-2", "", "abc", "1.5").forEach { repeats ->
            val result = buildBlocks(
                listOf(
                    BlockDraft(
                        type = BlockType.WORK,
                        valueText = "1:00",
                        repeatsText = repeats,
                    ),
                ),
            )
            assertFalse("Expected invalid repeats '$repeats'", result.isValid)
            assertTrue(result.errors.any { it.contains("repeticiones") })
        }
    }

    @Test
    fun `rest enabled with blank or zero rest produces error`() {
        listOf("", "0:00", "abc").forEach { rest ->
            val result = buildBlocks(
                listOf(
                    BlockDraft(
                        type = BlockType.WORK,
                        valueText = "1:00",
                        repeatsText = "4",
                        restEnabled = true,
                        restMeasure = Measure.TIME,
                        restValueText = rest,
                    ),
                ),
            )
            assertFalse("Expected invalid rest '$rest'", result.isValid)
            assertTrue(result.errors.any { it.contains("descanso") })
        }
    }

    @Test
    fun `pace fast greater or equal slow produces error`() {
        listOf(
            "5:50" to "5:50",
            "6:10" to "5:50",
        ).forEach { (fast, slow) ->
            val result = buildBlocks(
                listOf(
                    BlockDraft(
                        type = BlockType.WORK,
                        valueText = "3:00",
                        repeatsText = "4",
                        targetType = TargetType.PACE,
                        targetLowText = fast,
                        targetHighText = slow,
                    ),
                ),
            )
            assertFalse("Expected invalid pace range $fast-$slow", result.isValid)
            assertTrue(result.errors.toString(), result.errors.any { it.contains("ritmo") })
        }
    }

    @Test
    fun `invalid pace format produces parse error`() {
        val result = buildBlocks(
            listOf(
                BlockDraft(
                    type = BlockType.WORK,
                    valueText = "3:00",
                    repeatsText = "4",
                    targetType = TargetType.PACE,
                    targetLowText = "5:70",
                    targetHighText = "6:05",
                ),
            ),
        )
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("ritmo rápido") })
    }

    @Test
    fun `HR out of range or inverted produces error`() {
        listOf(
            "30" to "150",
            "150" to "260",
            "150" to "150",
            "170" to "150",
        ).forEach { (low, high) ->
            val result = buildBlocks(
                listOf(
                    BlockDraft(
                        type = BlockType.WORK,
                        valueText = "1:00",
                        repeatsText = "1",
                        targetType = TargetType.HR,
                        targetLowText = low,
                        targetHighText = high,
                    ),
                ),
            )
            assertFalse("Expected invalid HR $low-$high", result.isValid)
            assertTrue(result.errors.toString(), result.errors.any { it.contains("FC") })
        }
    }

    @Test
    fun `blank HR produces parse error`() {
        val result = buildBlocks(
            listOf(
                BlockDraft(
                    type = BlockType.WORK,
                    valueText = "1:00",
                    repeatsText = "1",
                    targetType = TargetType.HR,
                    targetLowText = "",
                    targetHighText = "150",
                ),
            ),
        )
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("FC mínima") })
    }

    @Test
    fun `RPE invalid or inverted produces error`() {
        listOf(
            "0" to "8",
            "7" to "11",
            "abc" to "8",
            "8" to "7",
        ).forEach { (low, high) ->
            val result = buildBlocks(
                listOf(
                    BlockDraft(
                        type = BlockType.WORK,
                        valueText = "1:00",
                        repeatsText = "1",
                        targetType = TargetType.RPE,
                        targetLowText = low,
                        targetHighText = high,
                    ),
                ),
            )
            assertFalse("Expected invalid RPE $low-$high", result.isValid)
            assertTrue(result.errors.toString(), result.errors.any { it.contains("RPE") })
        }
    }

    @Test
    fun `hr check on non work block is rejected`() {
        val result = buildBlocks(
            listOf(
                BlockDraft(
                    type = BlockType.WARMUP,
                    valueText = "10:00",
                    repeatsText = "1",
                    hrCheckEnabled = true,
                    hrCheckLowText = "180",
                    hrCheckHighText = "186",
                ),
            ),
        )
        assertFalse(result.isValid)
        assertTrue(result.errors.toString(), result.errors.any { it.contains("control de FC") })
        assertNull(result.blocks.single().hrCheckLow)
        assertNull(result.blocks.single().hrCheckHigh)
    }

    @Test
    fun `hr check on work block validates blank inverted and out of range values`() {
        listOf(
            Triple("", "186", "FC mínima de control"),
            Triple("180", "abc", "FC máxima de control"),
            Triple("30", "186", "FC"),
            Triple("186", "180", "FC"),
            Triple("180", "180", "FC"),
        ).forEach { (low, high, expected) ->
            val result = buildBlocks(
                listOf(
                    BlockDraft(
                        type = BlockType.WORK,
                        valueText = "3:00",
                        repeatsText = "4",
                        hrCheckEnabled = true,
                        hrCheckLowText = low,
                        hrCheckHighText = high,
                    ),
                ),
            )
            assertFalse("Expected invalid hr check $low-$high", result.isValid)
            assertTrue(result.errors.toString(), result.errors.any { it.contains(expected) })
        }
    }

    @Test
    fun `buildTemplate requires non blank name and reports block errors`() {
        val validBlocks = listOf(
            BlockDraft(type = BlockType.WORK, valueText = "1:00", repeatsText = "1"),
        )
        val blankName = buildTemplate("   ", validBlocks)
        assertFalse(blankName.isValid)
        assertTrue(blankName.errors.any { it.contains("nombre") })

        val badBlock = buildTemplate(
            "Plantilla",
            listOf(BlockDraft(type = BlockType.WORK, valueText = "", repeatsText = "1")),
        )
        assertFalse(badBlock.isValid)
        assertTrue(badBlock.errors.any { it.contains("Bloque 1") })

        val ok = buildTemplate("  Plantilla  ", validBlocks)
        assertTrue(ok.errors.toString(), ok.isValid)
        assertEquals(60, ok.blocks.single().value)
    }

    // ---------- Draft conversion / round-trip / summary ----------

    @Test
    fun `blockToDraft formats fields and round trips back to the same block`() {
        val work = WorkoutBlock(
            order = 1,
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
        )
        val draft = blockToDraft(work)
        assertEquals("3:00", draft.valueText)
        assertEquals("4", draft.repeatsText)
        assertTrue(draft.restEnabled)
        assertEquals("2:00", draft.restValueText)
        assertEquals(TargetType.PACE, draft.targetType)
        assertEquals("5:50", draft.targetLowText)
        assertEquals("6:05", draft.targetHighText)
        assertTrue(draft.hrCheckEnabled)
        assertEquals("180", draft.hrCheckLowText)
        assertEquals("186", draft.hrCheckHighText)

        val rebuilt = buildBlocks(listOf(draft))
        assertTrue(rebuilt.errors.toString(), rebuilt.isValid)
        assertEquals(work.copy(order = 0), rebuilt.blocks.single())
    }

    @Test
    fun `templateToDraft converts blocks and buildTemplate round trips`() {
        val template = WorkoutTemplate(
            id = 7,
            name = "Escaleras 8×",
            blocks = listOf(
                WorkoutBlock(
                    order = 0,
                    type = BlockType.WARMUP,
                    measure = Measure.TIME,
                    value = 600,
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
                    measure = Measure.DISTANCE,
                    value = 2000,
                ),
            ),
        )
        val draft = templateToDraft(template)
        assertEquals("Escaleras 8×", draft.name)
        assertEquals(3, draft.blocks.size)
        assertEquals("10:00", draft.blocks[0].valueText)
        assertEquals("0:35", draft.blocks[1].valueText)
        assertEquals("8", draft.blocks[1].repeatsText)
        assertEquals("8 reps · 0:35 / 1:15 · RPE 7–8", templateSummary(template))

        val rebuilt = buildTemplate(draft.name, draft.blocks)
        assertTrue(rebuilt.errors.toString(), rebuilt.isValid)
        assertEquals(template.blocks, rebuilt.blocks)
    }

    @Test
    fun `templateSummary describes reps work rest and target`() {
        val vo2 = WorkoutTemplate(
            id = 1,
            name = "VO2 4×3 min",
            blocks = listOf(
                WorkoutBlock(order = 0, type = BlockType.WARMUP, measure = Measure.TIME, value = 720),
                WorkoutBlock(
                    order = 1,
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
            ),
        )
        assertEquals("4 reps · 3:00 / 2:00 · ritmo", templateSummary(vo2))

        val soloWarmup = WorkoutTemplate(
            id = 2,
            name = "Solo trote",
            blocks = listOf(
                WorkoutBlock(order = 0, type = BlockType.WARMUP, measure = Measure.TIME, value = 720),
            ),
        )
        assertEquals("12:00", templateSummary(soloWarmup))
    }
}
