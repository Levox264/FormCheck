package com.example.formcheck.engine

import kotlin.math.PI
import kotlin.math.abs

/**
 * One Euro filter on every landmark's x and y: strong smoothing when still, little lag when
 * moving. Coordinates are image pixels, which is what [beta] is tuned for.
 */
class PoseSmoother(
    private val minCutoff: Float = 1.5f,
    private val beta: Float = 0.01f,
    private val derivativeCutoff: Float = 1f,
    private val resetAfterMs: Long = 500,
) {
    private class Axis(var value: Float, var speed: Float = 0f)

    private var xs: List<Axis> = emptyList()
    private var ys: List<Axis> = emptyList()
    private var lastMs = 0L

    fun filter(landmarks: List<Landmark>, timeMs: Long): List<Landmark> {
        val dt = (timeMs - lastMs) / 1000f
        if (xs.size != landmarks.size || dt <= 0f || timeMs - lastMs > resetAfterMs) {
            xs = landmarks.map { Axis(it.x) }
            ys = landmarks.map { Axis(it.y) }
            lastMs = timeMs
            return landmarks
        }
        lastMs = timeMs
        return landmarks.mapIndexed { i, l -> l.copy(x = step(xs[i], l.x, dt), y = step(ys[i], l.y, dt)) }
    }

    fun reset() {
        xs = emptyList()
        ys = emptyList()
    }

    private fun step(axis: Axis, raw: Float, dt: Float): Float {
        val rawSpeed = (raw - axis.value) / dt
        axis.speed += alpha(derivativeCutoff, dt) * (rawSpeed - axis.speed)
        axis.value += alpha(minCutoff + beta * abs(axis.speed), dt) * (raw - axis.value)
        return axis.value
    }

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }
}
