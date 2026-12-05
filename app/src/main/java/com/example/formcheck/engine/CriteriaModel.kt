package com.example.formcheck.engine

/** Parsed form of the criteria files (schema version 2). See assets/criteria/SCHEMA.md. */

enum class ExerciseType { REPS, HOLD }
enum class Severity { INVALID, WARNING }
enum class Evaluate { FRAME, REP_MIN, REP_MAX, AT_BOTTOM, REP_END }
enum class SidesMode { NEAR, LOWER, MID, BOTH, WORKING, FRONT_REAR, UPPER_LOWER }
enum class TiltReference { HORIZONTAL, VERTICAL }
enum class OffsetAxis { UP, HEADWARD }
enum class LineSign { DOWN, VENTRAL }
enum class Combine { MIN, MAX }
enum class BodyLength { TORSO, ARM, UPPER_ARM, LEG, FOOT, SHOULDER_WIDTH }

data class CameraSpec(val view: String, val orientation: String, val framing: String)

sealed interface MetricSpec {
    data class Angle(val a: String, val vertex: String, val c: String) : MetricSpec
    data class Tilt(val from: String, val to: String, val reference: TiltReference) : MetricSpec
    data class LineOffset(
        val point: String,
        val lineStart: String,
        val lineEnd: String,
        val positive: LineSign,
        val normalizeBy: BodyLength,
    ) : MetricSpec
    data class Offset(
        val from: String,
        val to: String,
        val axis: OffsetAxis,
        val normalizeBy: BodyLength,
        val relativeToSetup: Boolean,
    ) : MetricSpec
    data class Distance(val from: String, val to: String, val normalizeBy: BodyLength) : MetricSpec
    data class WidthRatio(val a: String, val b: String, val overA: String, val overB: String) : MetricSpec
    data class Combined(val op: Combine, val of: List<String>) : MetricSpec
    data class Range(val of: String, val windowMs: Long) : MetricSpec
}

/** The ACCEPTABLE range of a metric. Either limit may be absent, not both. */
data class Condition(val metric: String, val allowedMin: Float?, val allowedMax: Float?)

data class Rule(
    val id: String,
    val condition: Condition,
    val evaluate: Evaluate,
    val severity: Severity,
    val cue: String,
    /** Null means the engine default. Only meaningful for [Evaluate.FRAME]. */
    val minDurationMs: Long?,
)

data class RepPhases(val signal: String, val attemptBelow: Float, val returnAbove: Float, val minRepMs: Long)

data class HoldSpec(val conditions: List<Condition>, val enterMs: Long, val exitMs: Long)

/** One exercise with a variant already applied. */
data class Criteria(
    val id: String,
    val variant: String?,
    val type: ExerciseType,
    val camera: CameraSpec,
    val sidesMode: SidesMode,
    val landmarks: List<String>,
    val metrics: Map<String, MetricSpec>,
    val gates: List<Condition>,
    val setup: List<Condition>,
    /** Set for [ExerciseType.REPS] only. */
    val phases: RepPhases?,
    /** Set for [ExerciseType.HOLD] only. */
    val hold: HoldSpec?,
    val rules: List<Rule>,
)

/** One criteria file: the base exercise and all of its variants, already merged and validated. */
data class ExerciseCriteria(val base: Criteria, val variants: Map<String, Criteria>) {
    val id: String get() = base.id

    fun resolve(variant: String? = null): Criteria =
        if (variant == null) base
        else requireNotNull(variants[variant]) { "$id has no variant '$variant'. Known: ${variants.keys}" }
}

data class EngineDefaults(
    val minVisibility: Float,
    val ruleMinDurationMs: Long,
    val setupHoldMs: Long,
    val gateExitMs: Long,
    val hysteresisAngleDeg: Float,
    val hysteresisRatio: Float,
    val smoothingMethod: String,
)
