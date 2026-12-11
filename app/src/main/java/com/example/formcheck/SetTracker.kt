package com.example.formcheck

import android.util.Log
import com.example.formcheck.engine.Criteria
import com.example.formcheck.engine.EngineDefaults
import com.example.formcheck.engine.ExerciseSession
import com.example.formcheck.engine.ExerciseType
import com.example.formcheck.engine.Landmark
import com.example.formcheck.engine.MetricEngine
import com.example.formcheck.engine.RepCounter
import com.example.formcheck.engine.RepLogger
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
    fun onFrame(landmarks: List<Landmark>, timeMs: Long, previous: WorkoutUi, portrait: Boolean): WorkoutUi
    fun finish(): FinishedSet
}

/** The old two-threshold counter, for exercises not yet moved to the criteria engine. */
class LegacyTracker(private val exercise: ExerciseDefinition) : SetTracker {
    private val metrics = MetricEngine(exercise.requiredMetricIds)
    private var skipped: String? = null
    private var skipCount = 0
    private val counter = RepCounter(
        counting = exercise.counting,
        checks = exercise.checks,
        logger = RepLogger { Log.d("RepCounter", it) },
    ).also {
        it.onRepSkipped = { reason ->
            skipped = reason
            skipCount++
        }
    }

    override fun onFrame(landmarks: List<Landmark>, timeMs: Long, previous: WorkoutUi, portrait: Boolean): WorkoutUi {
        if (landmarks.isNotEmpty()) counter.update(metrics.compute(landmarks))
        return WorkoutUi(
            reps = counter.repCount,
            goodReps = counter.goodRepCount,
            badReps = counter.badRepCount,
            skipReason = skipped,
            skipCount = skipCount,
            landmarks = landmarks,
        )
    }

    override fun finish() = FinishedSet(
        WorkoutResult(
            exerciseId = exercise.id,
            goodReps = counter.goodRepCount,
            badReps = counter.badRepCount,
            judgements = counter.judgements.map { RepJudgement(it.repNumber, it.isGood, it.issues) },
        ),
    )
}

/** The new engine: gates, setup, rep or hold judging and live cues. */
class CriteriaTracker(
    private val criteria: Criteria,
    defaults: EngineDefaults,
    floorY: Float? = null,
) : SetTracker {
    private val session = ExerciseSession(criteria, defaults, floorY)
    private var skipped: String? = null
    private var skipCount = 0

    override fun onFrame(landmarks: List<Landmark>, timeMs: Long, previous: WorkoutUi, portrait: Boolean): WorkoutUi {
        val s = session.update(landmarks, timeMs)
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

    override fun finish(): FinishedSet {
        val s = session.finish()
        val outcomes = session.reps?.outcomes.orEmpty()
        return FinishedSet(
            WorkoutResult(
                exerciseId = criteria.id,
                goodReps = s.cleanReps,
                badReps = outcomes.size - s.cleanReps,
                judgements = outcomes.map { RepJudgement(it.number, it.clean, it.issues) },
                holdMs = if (criteria.type == ExerciseType.HOLD) s.holdMs else 0L,
                holdIssues = session.hold?.issueCounts?.keys?.toList().orEmpty(),
                variant = criteria.variant,
            ),
        )
    }
}
