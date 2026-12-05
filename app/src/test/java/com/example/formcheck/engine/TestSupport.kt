package com.example.formcheck.engine

import java.io.File

object TestCriteria {
    private val dir = File("src/main/assets/criteria")
    val defaults = CriteriaLoader.parseDefaults(File(dir, "_engine.json").readText())
    fun load(name: String, variant: String? = null) =
        CriteriaLoader.parse(File(dir, "$name.json").readText(), name).resolve(variant)
}

/**
 * Side-view poses in image pixels (y down). Coordinates are given in metres with y up and the
 * floor at 0, as (x, y) for shoulder, elbow, wrist, hip, knee, ankle. [mirror] turns the
 * athlete to face the other way.
 */
fun pose(vararg metres: Pair<Float, Float>, mirror: Boolean = false): List<Landmark> {
    require(metres.size == 6)
    val out = MutableList(33) { Landmark(0f, 0f, 0f, 0f) }
    val indices = listOf(11, 13, 15, 23, 25, 27)
    metres.forEachIndexed { i, (x, y) ->
        val point = Landmark(640f + (if (mirror) -x else x) * 300f, 700f - y * 300f, 0f, 0.99f)
        out[indices[i]] = point
        // The far side is hidden.
        out[indices[i] + 1] = point.copy(visibility = 0.1f)
    }
    return out
}

/** A straight-bodied push-up with the given elbow angle; [hipDrop] pushes the hips down. */
fun pushUp(elbowDeg: Float, hipDrop: Float = 0f, mirror: Boolean = false): List<Landmark> {
    val half = Math.toRadians(elbowDeg / 2.0)
    val shoulderY = (0.6 * Math.sin(half)).toFloat() + 0.08f
    val elbowX = -(0.3 * Math.cos(half)).toFloat()
    val elbowY = (shoulderY + 0.08f) / 2f
    val ankle = -1.3f to 0.1f
    fun along(t: Float) = ankle.first * t to shoulderY + (ankle.second - shoulderY) * t
    val hip = along(0.38f)
    return pose(
        0f to shoulderY, elbowX to elbowY, 0f to 0.08f,
        hip.first to hip.second - hipDrop, along(0.7f), ankle,
        mirror = mirror,
    )
}

val standing = pose(0f to 1.45f, 0.01f to 1.15f, 0.02f to 0.85f, 0f to 0.95f, 0f to 0.5f, 0f to 0.08f)

fun forearmPlank(hipDrop: Float = 0f) = pose(
    0f to 0.4f, 0f to 0.1f, 0.3f to 0.1f, -0.49f to 0.33f - hipDrop, -0.91f to 0.27f, -1.3f to 0.21f,
)
