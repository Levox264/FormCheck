package com.example.formcheck.engine

/**
 * Times a static hold. The clock starts once the hold conditions have passed for enterMs, does
 * not advance while a condition fails or an INVALID fault is active, and stops when a condition
 * has failed for exitMs.
 */
class HoldTimer(
    private val criteria: Criteria,
    private val defaults: EngineDefaults,
    private val maxFrameGapMs: Long = 1000,
) {
    private val spec = requireNotNull(criteria.hold) { "${criteria.id} is not a hold exercise" }
    val readiness = ReadinessTracker(criteria, defaults)
    private val faults = FaultTracker(criteria, defaults)

    var running = false
        private set
    /** True while the hold is running but time is not being added. */
    var paused = false
        private set
    var totalMs = 0L
        private set
    var longestMs = 0L
        private set
    var currentMs = 0L
        private set
    var activeFaults: List<Rule> = emptyList()
        private set

    private val _issueCounts = linkedMapOf<String, Int>()
    /** Cue -> number of separate times that fault appeared. */
    val issueCounts: Map<String, Int> get() = _issueCounts

    private var enterSince: Long? = null
    private var failSince: Long? = null
    private var lastCountedMs: Long? = null

    fun update(values: Map<String, Float>, timeMs: Long) {
        readiness.update(values, timeMs)
        if (readiness.state != Readiness.READY) {
            stop()
            faults.reset()
            activeFaults = emptyList()
            return
        }
        if (!readiness.usable) {
            lastCountedMs = null
            paused = running
            return
        }

        val before = activeFaults.map { it.id }.toSet()
        activeFaults = faults.update(values, timeMs)
        activeFaults.filter { it.id !in before }.forEach { _issueCounts.merge(it.cue, 1, Int::plus) }

        val passing = spec.conditions.all {
            val value = values[it.metric]
            value != null && it.accepts(value, if (running) criteria.margin(it.metric, defaults) else 0f)
        }

        if (!running) {
            if (!passing) {
                enterSince = null
                return
            }
            val since = enterSince ?: timeMs.also { enterSince = it }
            if (timeMs - since < spec.enterMs) return
            running = true
            currentMs = 0
            failSince = null
            lastCountedMs = null
        }

        if (passing) failSince = null
        else {
            val since = failSince ?: timeMs.also { failSince = it }
            if (timeMs - since >= spec.exitMs) {
                stop()
                return
            }
        }

        val counting = passing && activeFaults.none { it.severity == Severity.INVALID }
        paused = !counting
        if (counting) {
            val gap = lastCountedMs?.let { timeMs - it } ?: 0
            if (gap in 1..maxFrameGapMs) {
                totalMs += gap
                currentMs += gap
                longestMs = maxOf(longestMs, currentMs)
            }
            lastCountedMs = timeMs
        } else lastCountedMs = null
    }

    fun finish() = stop()

    private fun stop() {
        running = false
        paused = false
        enterSince = null
        failSince = null
        lastCountedMs = null
    }
}
