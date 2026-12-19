package com.example.formcheck.engine

/**
 * The picture kept for a rep that was judged as not clean. The caller owns [shot] from now on.
 * [rule] is the rule behind the rep's first issue, if it can be found.
 */
data class PickedShot<T : Any>(val repNumber: Int, val shot: T, val rule: Rule?)

/**
 * Decides which camera frame to keep for each rep. A rep is only judged after the person is back
 * at the top, and by then the frame no longer shows what went wrong, so frames are taken during
 * the rep and the choice is made when the verdict arrives:
 *  - the bottom of the rep, for depth and other "at the bottom" checks (the default),
 *  - the first moment a frame-by-frame check failed, for rules judged on every frame,
 *  - the top of the return, for rules judged on how the rep ends (lockout).
 * Frames of clean reps are handed to [recycle] and never kept.
 *
 * [T] is whatever a picture is (a Bitmap in the app). Not thread safe.
 */
class RepShotPicker<T : Any>(
    private val criteria: Criteria,
    private val recycle: (T) -> Unit,
) {
    private var bottom: T? = null
    private var top: T? = null
    private var fault: T? = null
    private var faultIsInvalid = false
    private var judged = 0

    /**
     * Call after every [RepEngine.update]. [grab] takes a picture of the current frame and is
     * only called when that frame is worth keeping. Returns the picture to keep when a rep that
     * was not clean has just been judged, otherwise null.
     */
    fun onFrame(engine: RepEngine, grab: () -> T?): PickedShot<T>? {
        val picked = resolve(engine)
        when {
            engine.inAttempt -> {
                if (engine.newLow) replace(::bottom, grab())
                val faults = engine.activeFaults
                if (faults.isNotEmpty()) {
                    val invalid = faults.any { it.severity == Severity.INVALID }
                    // Keep the first failing frame, unless a worse failure shows up later.
                    if (fault == null || (invalid && !faultIsInvalid)) {
                        replace(::fault, grab())
                        faultIsInvalid = invalid
                    }
                }
            }
            engine.awaitingJudgement -> if (engine.newHigh) replace(::top, grab())
            // An attempt that was dropped (too quick, lost position): nothing to judge.
            else -> discardAll()
        }
        return picked
    }

    /** Call once after [RepEngine.finish], which may judge the last rep. */
    fun onFinish(engine: RepEngine): PickedShot<T>? = resolve(engine).also { discardAll() }

    private fun resolve(engine: RepEngine): PickedShot<T>? {
        val outcomes = engine.outcomes
        if (outcomes.size <= judged) return null
        judged = outcomes.size
        val outcome = outcomes.last()
        val rule = outcome.issues.firstOrNull()?.let { cue -> criteria.rules.firstOrNull { it.cue == cue } }
        val keep = if (outcome.clean) null else choose(rule)
        for (shot in listOfNotNull(bottom, top, fault)) if (shot !== keep) recycle(shot)
        bottom = null
        top = null
        fault = null
        faultIsInvalid = false
        return keep?.let { PickedShot(outcome.number, it, rule) }
    }

    private fun choose(rule: Rule?): T? {
        return when (rule?.evaluate) {
            Evaluate.REP_END -> top ?: bottom ?: fault
            Evaluate.FRAME -> fault ?: bottom ?: top
            else -> bottom ?: fault ?: top
        }
    }

    private fun replace(slot: kotlin.reflect.KMutableProperty0<T?>, shot: T?) {
        if (shot == null) return
        slot.get()?.let(recycle)
        slot.set(shot)
    }

    private fun discardAll() {
        for (shot in listOfNotNull(bottom, top, fault)) recycle(shot)
        bottom = null
        top = null
        fault = null
        faultIsInvalid = false
    }
}
