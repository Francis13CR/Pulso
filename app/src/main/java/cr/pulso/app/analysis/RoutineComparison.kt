package cr.pulso.app.analysis

import cr.pulso.app.core.model.BlockType
import cr.pulso.app.core.model.SessionMode
import cr.pulso.app.core.model.SessionPlan
import cr.pulso.app.core.model.SessionSummary
import cr.pulso.app.core.model.StepResult

data class IntervalPair(val label: String, val current: StepResult, val previous: StepResult?)

object RoutineComparison {

    /** Same blocks in the same order; the name and the targets may have changed since. */
    fun isSameRoutine(a: SessionPlan, b: SessionPlan): Boolean =
        a.mode == SessionMode.INTERVAL && b.mode == SessionMode.INTERVAL && a.steps.isNotEmpty() &&
            a.steps.map { Triple(it.kind, it.measure, it.value) } ==
            b.steps.map { Triple(it.kind, it.measure, it.value) }

    /** Work intervals of [current] next to the same ones of [previous]; skipped ones do not count. */
    fun pairs(current: SessionSummary, previous: SessionSummary): List<IntervalPair> {
        val before = previous.steps.filterNot { it.skipped }.associateBy { it.stepIndex }
        return current.steps
            .filter { it.kind == BlockType.WORK && !it.skipped }
            .map { IntervalPair(it.label, it, before[it.stepIndex]) }
    }

    /** Average pace over the given intervals, weighted by distance. */
    fun averagePace(steps: List<StepResult>): Int? {
        val meters = steps.sumOf { it.distanceMeters }
        return if (meters > 0.0) Math.round(steps.sumOf { it.activeTimeMs } / meters).toInt() else null
    }
}
