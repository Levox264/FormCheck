package com.example.formcheck.engine

/** Shared condition, readiness and live-fault logic used by both the rep and the hold engine. */

fun Condition.accepts(value: Float, margin: Float = 0f): Boolean =
    (allowedMin == null || value >= allowedMin - margin) &&
        (allowedMax == null || value <= allowedMax + margin)

/** Hysteresis margin in the unit of the metric: degrees for angles, otherwise a ratio. */
fun Criteria.margin(metric: String, defaults: EngineDefaults): Float {
    fun degrees(name: String): Boolean = when (val spec = metrics[name]) {
        is MetricSpec.Angle, is MetricSpec.Tilt -> true
        is MetricSpec.Combined -> spec.of.all { degrees(it) }
        is MetricSpec.Range -> degrees(spec.of)
        else -> false
    }
    return if (degrees(metric)) defaults.hysteresisAngleDeg else defaults.hysteresisRatio
}

enum class Readiness { NOT_VISIBLE, WRONG_POSITION, SETTING_UP, READY }

/**
 * Visibility, gates and setup. Once READY it stays ready through problems shorter than
 * gateExitMs; [usable] says whether the current frame may be judged.
 */
class ReadinessTracker(private val criteria: Criteria, private val defaults: EngineDefaults) {
    var state = Readiness.NOT_VISIBLE
        private set
    var usable = false
        private set

    /** True only on the frame where a READY athlete was lost. */
    var justLost = false
        private set

    private var setupSince: Long? = null
    private var badSince: Long? = null

    /** Metrics that must be measurable before anything is judged. */
    private val required: Set<String> =
        (criteria.gates + criteria.setup + (criteria.hold?.conditions ?: emptyList())).map { it.metric }.toSet() +
            listOfNotNull(criteria.phases?.signal)

    fun update(values: Map<String, Float>, timeMs: Long) {
        justLost = false
        val ready = state == Readiness.READY
        // A relativeToSetup metric has no value until setup is done.
        val needed = if (ready) required else required.filterNot { isRelative(it) }
        val visible = needed.all { it in values }
        val gatesPass = visible && criteria.gates.all {
            it.accepts(values.getValue(it.metric), if (ready) criteria.margin(it.metric, defaults) else 0f)
        }
        usable = gatesPass

        if (ready) {
            if (gatesPass) badSince = null
            else {
                val since = badSince ?: timeMs.also { badSince = it }
                if (timeMs - since >= defaults.gateExitMs) {
                    justLost = true
                    lose(if (visible) Readiness.WRONG_POSITION else Readiness.NOT_VISIBLE)
                }
            }
            return
        }

        if (!gatesPass) {
            lose(if (visible) Readiness.WRONG_POSITION else Readiness.NOT_VISIBLE)
        } else if (criteria.setup.all { c -> values[c.metric]?.let { c.accepts(it) } == true }) {
            val since = setupSince ?: timeMs.also { setupSince = it }
            state = if (timeMs - since >= defaults.setupHoldMs) Readiness.READY else Readiness.SETTING_UP
        } else {
            setupSince = null
            state = Readiness.WRONG_POSITION
        }
    }

    private fun isRelative(name: String) = (criteria.metrics[name] as? MetricSpec.Offset)?.relativeToSetup == true

    private fun lose(newState: Readiness) {
        state = newState
        setupSince = null
        badSince = null
    }
}

/** Tracks which "frame" rules are currently broken for long enough to count. */
class FaultTracker(private val criteria: Criteria, private val defaults: EngineDefaults) {
    private val rules = criteria.rules.filter { it.evaluate == Evaluate.FRAME }
    private val badSince = mutableMapOf<String, Long>()
    private val active = linkedMapOf<String, Rule>()

    fun update(values: Map<String, Float>, timeMs: Long): List<Rule> {
        for (rule in rules) {
            val value = values[rule.condition.metric]
            if (value == null) {
                badSince.remove(rule.id)
                active.remove(rule.id)
                continue
            }
            // An active fault only clears once the value is back inside the limit by the margin.
            val margin = if (rule.id in active) -criteria.margin(rule.condition.metric, defaults) else 0f
            if (rule.condition.accepts(value, margin)) {
                badSince.remove(rule.id)
                active.remove(rule.id)
            } else {
                val since = badSince.getOrPut(rule.id) { timeMs }
                if (timeMs - since >= (rule.minDurationMs ?: defaults.ruleMinDurationMs)) active[rule.id] = rule
            }
        }
        return active.values.toList()
    }

    fun reset() {
        badSince.clear()
        active.clear()
    }
}
