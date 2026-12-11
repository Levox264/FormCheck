package com.example.formcheck.engine

/** True when any metric of this exercise measures from or to the floor. */
fun Criteria.requiresFloor(): Boolean =
    metrics.values.any { it is MetricSpec.Offset && (it.from == "floor" || it.to == "floor") }

/**
 * Finds the floor height in the image from the lowest foot point while the person stands
 * still, so floor-based checks (hip height above the floor, and so on) have a reference.
 * Only valid while the phone stays where it was.
 */
class FloorCalibrator(
    private val minVisibility: Float = 0.5f,
    private val holdMs: Long = 1500,
    /** How far the foot may drift, as a fraction of the image height, before the wait restarts. */
    private val toleranceFraction: Float = 0.02f,
) {
    private val times = ArrayList<Long>()
    private val ys = ArrayList<Float>()

    /** 0..1 */
    var progress = 0f
        private set

    /** Set once the person has stood still for long enough. */
    var floorY: Float? = null
        private set

    fun update(landmarks: List<Landmark>, timeMs: Long, imageHeight: Int) {
        if (floorY != null) return
        val feet = (27..32).mapNotNull { landmarks.getOrNull(it) }.filter { it.visibility >= minVisibility }
        if (feet.size < 2) return restart()
        val y = feet.maxOf { it.y }
        if (ys.isNotEmpty() && kotlin.math.abs(y - median()) > toleranceFraction * imageHeight) restart()
        times += timeMs
        ys += y
        progress = ((timeMs - times.first()).toFloat() / holdMs).coerceIn(0f, 1f)
        if (progress >= 1f && ys.size >= 8) floorY = median()
    }

    fun reset() { restart(); floorY = null }

    private fun restart() { times.clear(); ys.clear(); progress = 0f }
    private fun median() = ys.sorted().let { it[it.size / 2] }
}

/** The exercises that run on the criteria engine, and which file holds each. */
object CriteriaCatalog {
    val files = mapOf(
        "pushup" to "pushup",
        "plank" to "plank",
        "pullup" to "pullup",
        "dip" to "dips",
        "squat" to "squat",
        "bulgarian_split_squat" to "bulgariansquat",
        "pike_pushup" to "pikepushup",
        "archer_pushup" to "archerpushup",
        "hanging_leg_raise" to "hanginglegraises",
        "handstand" to "hs",
        "handstand_pushup" to "hsp",
        "front_lever" to "frontlever",
        "planche" to "planch",
        "human_flag" to "humanflag",
    )

    /** Tested on real clips; these are what normal (non-debug) builds run on the new engine. */
    val released = setOf("pushup", "plank")

    /** Exercises that have no older version, so they stay hidden until released. */
    val newOnly = files.keys - setOf("pushup", "pullup", "dip", "squat", "bulgarian_split_squat")
}
