package com.example.formcheck.engine

import kotlin.math.hypot

enum class Side { LEFT, RIGHT }

val Side.other: Side get() = if (this == Side.LEFT) Side.RIGHT else Side.LEFT

/** MediaPipe pose landmark indices as (left, right). */
private val PAIRS = mapOf(
    "ear" to (7 to 8),
    "shoulder" to (11 to 12),
    "elbow" to (13 to 14),
    "wrist" to (15 to 16),
    "hip" to (23 to 24),
    "knee" to (25 to 26),
    "ankle" to (27 to 28),
    "heel" to (29 to 30),
    "toe" to (31 to 32),
)
private const val NOSE = 0
private const val MOUTH_LEFT = 9
private const val MOUTH_RIGHT = 10

/** Which physical side each kind of prefix currently means. */
data class SideChoice(
    val near: Side = Side.LEFT,
    val lower: Side = Side.LEFT,
    val working: Side = Side.LEFT,
    val front: Side = Side.LEFT,
    val upper: Side = Side.LEFT,
)

/**
 * Resolves the point names used in criteria files against one frame of image-space landmarks
 * (pixels, y pointing down). A point that is not visible enough resolves to null.
 */
class BodyPoints(
    private val landmarks: List<Landmark>,
    private val mode: SidesMode,
    private val frontView: Boolean,
    private val choice: SideChoice,
    private val minVisibility: Float,
    private val floorY: Float?,
) {
    fun get(name: String): Landmark? = when {
        name == "nose" -> visible(NOSE)
        name == "mouth" -> mid(visible(MOUTH_LEFT), visible(MOUTH_RIGHT))
        // In a side view one wrist usually hides the other, so one visible wrist is enough.
        name == "bar" -> {
            val l = side("wrist", Side.LEFT)
            val r = side("wrist", Side.RIGHT)
            mid(l, r) ?: l ?: r
        }
        // Only the height of the floor is meaningful; it is only used by "up" offsets.
        name == "floor" -> floorY?.let { Landmark(0f, it, 0f, 1f) }
        name.startsWith("left_") -> side(name.removePrefix("left_"), Side.LEFT)
        name.startsWith("right_") -> side(name.removePrefix("right_"), Side.RIGHT)
        name.startsWith("mid_") -> midOf(name.removePrefix("mid_"))
        name.startsWith("working_") -> side(name.removePrefix("working_"), choice.working)
        name.startsWith("extended_") -> side(name.removePrefix("extended_"), choice.working.other)
        name.startsWith("front_") -> side(name.removePrefix("front_"), choice.front)
        name.startsWith("rear_") -> side(name.removePrefix("rear_"), choice.front.other)
        name.startsWith("upper_") -> side(name.removePrefix("upper_"), choice.upper)
        name.startsWith("lower_") -> side(name.removePrefix("lower_"), choice.upper.other)
        else -> unprefixed(name)
    }

    private fun unprefixed(base: String): Landmark? = when (mode) {
        SidesMode.NEAR, SidesMode.FRONT_REAR -> side(base, choice.near)
        SidesMode.LOWER -> side(base, choice.lower)
        SidesMode.MID, SidesMode.WORKING, SidesMode.UPPER_LOWER -> midOf(base)
        SidesMode.BOTH -> if (frontView) midOf(base) else side(base, choice.near)
    }

    private fun side(base: String, side: Side): Landmark? {
        if (base == "mouth") return visible(if (side == Side.LEFT) MOUTH_LEFT else MOUTH_RIGHT)
        val pair = PAIRS[base] ?: return null
        return visible(if (side == Side.LEFT) pair.first else pair.second)
    }

    private fun midOf(base: String) = mid(side(base, Side.LEFT), side(base, Side.RIGHT))

    private fun visible(index: Int): Landmark? =
        landmarks.getOrNull(index)?.takeIf { it.visibility >= minVisibility }

    private fun mid(a: Landmark?, b: Landmark?): Landmark? =
        if (a == null || b == null) null
        else Landmark((a.x + b.x) / 2f, (a.y + b.y) / 2f, 0f, minOf(a.visibility, b.visibility))

    companion object {
        fun distance(a: Landmark, b: Landmark): Float = hypot(a.x - b.x, a.y - b.y)

        /** Mean visibility of the named base points on one side. */
        fun sideVisibility(landmarks: List<Landmark>, side: Side, bases: Collection<String>): Float {
            val values = bases.mapNotNull { PAIRS[it] }.mapNotNull {
                landmarks.getOrNull(if (side == Side.LEFT) it.first else it.second)?.visibility
            }
            return if (values.isEmpty()) 0f else values.average().toFloat()
        }

        fun point(landmarks: List<Landmark>, base: String, side: Side): Landmark? {
            val pair = PAIRS[base] ?: return null
            return landmarks.getOrNull(if (side == Side.LEFT) pair.first else pair.second)
        }
    }
}
