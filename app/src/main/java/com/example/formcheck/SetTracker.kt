package com.example.formcheck

import com.example.formcheck.engine.Criteria
import com.example.formcheck.engine.EngineDefaults
import com.example.formcheck.engine.ExerciseSession
import com.example.formcheck.engine.ExerciseType
import com.example.formcheck.engine.Landmark
import com.example.formcheck.engine.IdealPoseCalculator
import com.example.formcheck.engine.PickedShot
import com.example.formcheck.engine.RepShotPicker
import com.example.formcheck.engine.ScreenText

/** Everything the camera screen shows. */
data class WorkoutUi(
    val reps: Int = 0,
    val goodReps: Int = 0,
    val badReps: Int = 0,
    /** Null for rep exercises. */
    val holdMs: Long? = null,
    val status: String? = null,
    val cue: String? = null,
    val skipReason: String? = null,
    /** Increases with every skipped rep, so the same reason can be shown again. */
    val skipCount: Int = 0,
    /** Smoothed pose in image pixels, for the skeleton. */
    val landmarks: List<Landmark> = emptyList(),
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
)

data class FinishedSet(val result: WorkoutResult)

/** One set, fed with pose frames. Callers must not use it from two threads at once. */
interface SetTracker {
    /** [frame] is the camera picture of this frame; when given, bad reps get a picture to show later. */
    fun onFrame(
        landmarks: List<Landmark>,
        timeMs: Long,
        previous: WorkoutUi,
        portrait: Boolean,
        frame: FrameSource? = null,
    ): WorkoutUi
    fun finish(): FinishedSet
}

/** Gates, setup, rep or hold judging and live cues. */
class CriteriaTracker(
    private val criteria: Criteria,
    defaults: EngineDefaults,
    floorY: Float? = null,
    private val shots: RepShotStore? = null,
) : SetTracker {
    private val session = ExerciseSession(criteria, defaults, floorY)
    private var skipped: String? = null
    private var skipCount = 0

    /** Pictures of reps that were not clean, by rep number. Clean reps leave nothing behind. */
    private val photos = mutableMapOf<Int, String>()
    private val picker = RepShotPicker<FrameCapture>(criteria) { it.recycle() }

    override fun onFrame(
        landmarks: List<Landmark>,
        timeMs: Long,
        previous: WorkoutUi,
        portrait: Boolean,
        frame: FrameSource?,
    ): WorkoutUi {
        val s = session.update(landmarks, timeMs)
        val engine = session.reps
        if (engine != null && shots != null && frame != null) {
            keep(picker.onFrame(engine) { capture(frame, landmarks) })
        }
        session.skipReason?.let {
            skipped = it
            skipCount++
        }
        return WorkoutUi(
            reps = s.countedReps,
            goodReps = s.cleanReps,
            // Everything that was not clean, including rejected reps.
            badReps = (session.reps?.outcomes?.size ?: 0) - s.cleanReps,
            holdMs = if (criteria.type == ExerciseType.HOLD) s.holdMs else null,
            status = ScreenText.status(s, criteria.type, criteria.camera.view, portrait),
            cue = s.cue,
            skipReason = skipped,
            skipCount = skipCount,
            landmarks = session.landmarks,
        )
    }

    /** The current frame with what is needed to work out, later, where its joints should have been. */
    private fun capture(frame: FrameSource, raw: List<Landmark>): FrameCapture? {
        if (raw.isEmpty()) return null
        val (picture, scale) = RepShotRenderer.scaledCopy(frame.bitmap()) ?: return null
        return FrameCapture(
            picture, scale, frame.mirror, raw,
            session.pointsFor(raw), session.bodyLengths(), session.metrics,
        )
    }

    /** For a bad rep: works out where the joint behind its first issue should have been, then saves the picture. */
    private fun keep(picked: PickedShot<FrameCapture>?) {
        if (picked == null) return
        val capture = picked.shot
        val ideal = picked.rule?.let {
            IdealPoseCalculator.forRule(criteria, it, capture.points, capture.lengths, capture.values)
        }
        val path = shots?.save(capture, ideal, picked.repNumber)
        if (path != null) photos[picked.repNumber] = path
    }

    override fun finish(): FinishedSet {
        val s = session.finish()
        val outcomes = session.reps?.outcomes.orEmpty()
        session.reps?.let { engine -> keep(picker.onFinish(engine)) }
        shots?.flush()
        return FinishedSet(
            WorkoutResult(
                exerciseId = criteria.id,
                goodReps = s.cleanReps,
                badReps = outcomes.size - s.cleanReps,
                judgements = outcomes.map { RepJudgement(it.number, it.clean, it.issues, photos[it.number]) },
                holdMs = if (criteria.type == ExerciseType.HOLD) s.holdMs else 0L,
                holdIssues = session.hold?.issueCounts?.keys?.toList().orEmpty(),
                variant = criteria.variant,
            ),
        )
    }
}
