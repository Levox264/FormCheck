package com.example.formcheck.stats

/** One finished set, as stored on disk. Pure Kotlin so it can be unit tested. */
data class SessionRecord(
    val timestampMs: Long,
    val exerciseId: String,
    val goodReps: Int,
    val badReps: Int,
    /** Coaching message -> number of reps in this set that triggered it. */
    val issueCounts: Map<String, Int>,
    /** Time held, for timed exercises such as the plank. 0 for rep sets and for old records. */
    val holdMs: Long = 0L,
    /** Which variant was done, when the exercise has them. Null for old records. */
    val variant: String? = null,
) {
    val totalReps: Int get() = goodReps + badReps
}
