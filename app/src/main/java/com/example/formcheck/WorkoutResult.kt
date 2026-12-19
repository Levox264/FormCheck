package com.example.formcheck

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class RepJudgement(
    val repNumber: Int,
    val good: Boolean,
    val issues: List<String>,
    /** Picture of the rep, only for reps that were not clean. Path to an app-private file. */
    val photoPath: String? = null,
) : Parcelable

@Parcelize
data class WorkoutResult(
    val exerciseId: String,
    val goodReps: Int,
    val badReps: Int,
    val judgements: List<RepJudgement>,
    /** Time held in milliseconds, for timed exercises. 0 for rep sets. */
    val holdMs: Long = 0L,
    /** Cues that fired during a hold (each once per time it started). */
    val holdIssues: List<String> = emptyList(),
    val variant: String? = null,
) : Parcelable