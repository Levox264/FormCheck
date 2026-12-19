package com.example.formcheck.engine

/** One judged attempt. [counted] is false when a rule of severity INVALID was broken. */
data class RepOutcome(val number: Int, val counted: Boolean, val issues: List<String>) {
    val clean: Boolean get() = issues.isEmpty()
}

/**
 * Counts and judges reps from metric values and timestamps. Feed it one frame at a time and
 * call [finish] when the set ends, so the last rep is judged.
 */
class RepEngine(
    private val criteria: Criteria,
    private val defaults: EngineDefaults,
    private val lockoutTimeoutMs: Long = 2000,
) {
    private enum class Stage { IDLE, ATTEMPT, RETURNED }

    private val phases = requireNotNull(criteria.phases) { "${criteria.id} is not a reps exercise" }
    val readiness = ReadinessTracker(criteria, defaults)
    private val faults = FaultTracker(criteria, defaults)

    private val _outcomes = mutableListOf<RepOutcome>()
    val outcomes: List<RepOutcome> get() = _outcomes

    var activeFaults: List<Rule> = emptyList()
        private set
    var onRep: (RepOutcome) -> Unit = {}
    var onRepSkipped: (String) -> Unit = {}

    val inAttempt: Boolean get() = stage == Stage.ATTEMPT

    /** True from the return to the top until the rep is judged. */
    val awaitingJudgement: Boolean get() = stage == Stage.RETURNED

    /** True on a frame that is the lowest so far in this attempt (the bottom of the rep). */
    var newLow: Boolean = false
        private set

    /** True on a frame that is the highest so far since the return (the top of the rep). */
    var newHigh: Boolean = false
        private set

    private var highestEnd = Float.NEGATIVE_INFINITY
    private var stage = Stage.IDLE
    private var attemptStart = 0L
    private var returnedAt = 0L
    private var lowestSignal = 0f
    private val lows = mutableMapOf<String, Float>()
    private val highs = mutableMapOf<String, Float>()
    private val ends = mutableMapOf<String, Float>()
    private var bottom: Map<String, Float> = emptyMap()
    private val frameIssues = linkedMapOf<String, Rule>()

    fun update(values: Map<String, Float>, timeMs: Long) {
        newLow = false
        newHigh = false
        readiness.update(values, timeMs)
        if (readiness.justLost) {
            abandon("lost your position")
            return
        }
        if (readiness.state != Readiness.READY) {
            activeFaults = emptyList()
            return
        }
        if (stage == Stage.RETURNED && timeMs - returnedAt >= lockoutTimeoutMs) close()
        // A brief glitch while READY: ignore the frame.
        if (!readiness.usable) return

        activeFaults = faults.update(values, timeMs)
        // A relativeToSetup signal has no value yet on the very first ready frame.
        val signal = values[phases.signal] ?: return
        when (stage) {
            Stage.IDLE -> if (signal < phases.attemptBelow) start(values, signal, timeMs)
            Stage.ATTEMPT -> {
                track(values, signal)
                if (signal > phases.returnAbove) {
                    if (timeMs - attemptStart < phases.minRepMs) {
                        stage = Stage.IDLE
                        onRepSkipped("too quick")
                    } else {
                        stage = Stage.RETURNED
                        returnedAt = timeMs
                        ends.clear()
                        highestEnd = Float.NEGATIVE_INFINITY
                        trackEnd(values)
                    }
                }
            }
            Stage.RETURNED ->
                if (signal < phases.attemptBelow) {
                    close()
                    start(values, signal, timeMs)
                } else trackEnd(values)
        }
    }

    /** Judges a rep that has returned to the top; an unfinished attempt is dropped. */
    fun finish() {
        if (stage == Stage.RETURNED) close()
        stage = Stage.IDLE
    }

    private fun abandon(reason: String) {
        if (stage == Stage.ATTEMPT) onRepSkipped(reason)
        finish()
        faults.reset()
        activeFaults = emptyList()
    }

    private fun start(values: Map<String, Float>, signal: Float, timeMs: Long) {
        stage = Stage.ATTEMPT
        attemptStart = timeMs
        lowestSignal = Float.MAX_VALUE
        lows.clear()
        highs.clear()
        frameIssues.clear()
        track(values, signal)
    }

    private fun track(values: Map<String, Float>, signal: Float) {
        for ((name, v) in values) {
            lows[name] = minOf(lows[name] ?: v, v)
            highs[name] = maxOf(highs[name] ?: v, v)
        }
        if (signal < lowestSignal) {
            lowestSignal = signal
            bottom = values.toMap()
            newLow = true
        }
        activeFaults.forEach { frameIssues[it.id] = it }
    }

    private fun trackEnd(values: Map<String, Float>) {
        for ((name, v) in values) ends[name] = maxOf(ends[name] ?: v, v)
        val signal = values[phases.signal]
        if (signal != null && signal > highestEnd) {
            highestEnd = signal
            newHigh = true
        }
    }

    private fun close() {
        stage = Stage.IDLE
        val broken = mutableListOf<Rule>()
        for (rule in criteria.rules) {
            if (rule.evaluate == Evaluate.FRAME) {
                if (rule.id in frameIssues) broken += rule
                continue
            }
            val source = when (rule.evaluate) {
                Evaluate.REP_MIN -> lows
                Evaluate.REP_MAX -> highs
                Evaluate.AT_BOTTOM -> bottom
                else -> ends
            }
            val value = source[rule.condition.metric]
            if (value == null) {
                // Never pass a rep when a check that could reject it saw nothing.
                if (rule.severity == Severity.INVALID) {
                    onRepSkipped("couldn't see enough to judge it")
                    return
                }
            } else if (!rule.condition.accepts(value)) broken += rule
        }
        val outcome = RepOutcome(
            number = _outcomes.size + 1,
            counted = broken.none { it.severity == Severity.INVALID },
            issues = broken.map { it.cue },
        )
        _outcomes += outcome
        onRep(outcome)
    }
}
