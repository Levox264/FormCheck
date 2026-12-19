package com.example.formcheck.engine

/** Everything the screen needs to draw after one frame. */
data class SessionSnapshot(
    val readiness: Readiness,
    val needsFloorCalibration: Boolean,
    val countedReps: Int,
    val cleanReps: Int,
    val rejectedReps: Int,
    val holdMs: Long,
    val holdRunning: Boolean,
    val holdPaused: Boolean,
    /** The most important thing to fix right now, if any. */
    val cue: String?,
)

/**
 * One set of one exercise: raw landmarks and timestamps in, state out. Not thread safe.
 * [floorY] is the pixel height of the floor from a standing calibration; exercises whose
 * checks use the floor cannot start without it.
 */
class ExerciseSession(
    val criteria: Criteria,
    private val defaults: EngineDefaults,
    private val floorY: Float? = null,
    smoothing: Boolean = true,
) {
    val reps: RepEngine? = if (criteria.type == ExerciseType.REPS) RepEngine(criteria, defaults) else null
    val hold: HoldTimer? = if (criteria.type == ExerciseType.HOLD) HoldTimer(criteria, defaults) else null

    private val smoother = if (smoothing) PoseSmoother() else null
    private val body = BodyModel()
    private val calculator = MetricCalculator(criteria.metrics)
    private var choice = SideChoice()
    private var wasSettingUp = false
    private var lastRepCue: String? = null
    private var lastRepCueUntil = 0L

    private val readiness: ReadinessTracker get() = reps?.readiness ?: hold!!.readiness
    private val frontView = criteria.camera.view == "front"
    private val needsFloor = criteria.requiresFloor()
    private val bases = criteria.landmarks.map { it.substringAfterLast('_') }.distinct()

    var skipReason: String? = null
        private set

    /** The smoothed landmarks of the last frame, for drawing. */
    var landmarks: List<Landmark> = emptyList()
        private set

    /** The metric values of the last frame, as the rules saw them. */
    var metrics: Map<String, Float> = emptyMap()
        private set

    /** Resolves the criteria's point names against [frame] (e.g. unsmoothed landmarks), with the current sides. */
    fun pointsFor(frame: List<Landmark>): BodyPoints =
        BodyPoints(frame, criteria.sidesMode, frontView, choice, defaults.minVisibility, floorY)

    /** The body segment lengths measured so far, in pixels. */
    fun bodyLengths(): Map<BodyLength, Float> =
        BodyLength.entries.mapNotNull { length -> body.get(length)?.let { length to it } }.toMap()

    init {
        reps?.onRep = { lastRepCue = it.issues.firstOrNull() }
        reps?.onRepSkipped = { skipReason = it }
    }

    /** [raw] is empty when no person was detected. [timeMs] must increase from call to call. */
    fun update(raw: List<Landmark>, timeMs: Long): SessionSnapshot {
        skipReason = null
        landmarks = if (raw.isEmpty()) {
            smoother?.reset()
            raw
        } else smoother?.filter(raw, timeMs) ?: raw

        val ready = readiness.state == Readiness.READY
        if (!ready) body.frozen = false
        if (landmarks.isNotEmpty()) chooseSides(ready)
        val points = BodyPoints(landmarks, criteria.sidesMode, frontView, choice, defaults.minVisibility, floorY)
        body.observe(points, criteria.sidesMode)
        val values = calculator.compute(points, body, timeMs)
        metrics = values

        val repsBefore = reps?.outcomes?.size ?: 0
        reps?.update(values, timeMs)
        hold?.update(values, timeMs)
        if ((reps?.outcomes?.size ?: 0) > repsBefore) lastRepCueUntil = timeMs + 2500

        updateSetupState()
        return snapshot(timeMs)
    }

    fun finish(): SessionSnapshot {
        reps?.finish()
        hold?.finish()
        return snapshot(Long.MAX_VALUE)
    }

    private fun updateSetupState() {
        val state = readiness.state
        val settingUp = state == Readiness.SETTING_UP
        if (settingUp && !wasSettingUp) calculator.startBaseline()
        if (state == Readiness.READY && !body.frozen) {
            calculator.finishBaseline()
            body.frozen = true
        }
        if (readiness.justLost) {
            calculator.reset()
            body.reset()
        }
        wasSettingUp = settingUp
    }

    /** Sides follow the picture until setup passes, then stay put. */
    private fun chooseSides(ready: Boolean) {
        fun y(base: String, side: Side) = BodyPoints.point(landmarks, base, side)?.y ?: 0f
        if (!ready) {
            val left = BodyPoints.sideVisibility(landmarks, Side.LEFT, bases)
            val right = BodyPoints.sideVisibility(landmarks, Side.RIGHT, bases)
            // Image y grows downwards, so the larger y is the lower point.
            choice = choice.copy(
                near = if (left >= right) Side.LEFT else Side.RIGHT,
                lower = if (y("shoulder", Side.LEFT) >= y("shoulder", Side.RIGHT)) Side.LEFT else Side.RIGHT,
                front = if (y("ankle", Side.LEFT) >= y("ankle", Side.RIGHT)) Side.LEFT else Side.RIGHT,
                upper = if (y("wrist", Side.LEFT) <= y("wrist", Side.RIGHT)) Side.LEFT else Side.RIGHT,
            )
        }
        // The working arm is re-chosen between reps and locked during one.
        if (criteria.sidesMode == SidesMode.WORKING && reps?.inAttempt != true) {
            val left = elbowAngle(Side.LEFT)
            val right = elbowAngle(Side.RIGHT)
            if (left != null && right != null) {
                choice = choice.copy(working = if (left <= right) Side.LEFT else Side.RIGHT)
            }
        }
    }

    private fun elbowAngle(side: Side): Float? {
        val s = BodyPoints.point(landmarks, "shoulder", side) ?: return null
        val e = BodyPoints.point(landmarks, "elbow", side) ?: return null
        val w = BodyPoints.point(landmarks, "wrist", side) ?: return null
        return Geometry.interiorAngleDeg(s, e, w)
    }

    private fun snapshot(timeMs: Long): SessionSnapshot {
        val outcomes = reps?.outcomes.orEmpty()
        val faults = reps?.activeFaults ?: hold?.activeFaults.orEmpty()
        val live = (faults.firstOrNull { it.severity == Severity.INVALID } ?: faults.firstOrNull())?.cue
        return SessionSnapshot(
            readiness = readiness.state,
            needsFloorCalibration = needsFloor && floorY == null,
            countedReps = outcomes.count { it.counted },
            cleanReps = outcomes.count { it.clean },
            rejectedReps = outcomes.count { !it.counted },
            holdMs = hold?.totalMs ?: 0,
            holdRunning = hold?.running == true,
            holdPaused = hold?.paused == true,
            cue = live ?: lastRepCue?.takeIf { timeMs < lastRepCueUntil },
        )
    }
}
