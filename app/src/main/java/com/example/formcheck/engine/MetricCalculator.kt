package com.example.formcheck.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sign

/**
 * Computes the metrics of one resolved exercise. As in the old MetricEngine, a metric that
 * cannot be measured this frame is simply absent from the result.
 */
class MetricCalculator(private val metrics: Map<String, MetricSpec>) {
    private val baseline = mutableMapOf<String, Float>()
    private val collecting = mutableMapOf<String, MutableList<Float>>()
    private val history = mutableMapOf<String, ArrayDeque<Pair<Long, Float>>>()

    fun compute(points: BodyPoints, body: BodyModel, timeMs: Long): Map<String, Float> {
        val out = mutableMapOf<String, Float>()
        val done = mutableSetOf<String>()

        fun value(name: String): Float? {
            if (name in done) return out[name]
            val result = when (val spec = metrics.getValue(name)) {
                is MetricSpec.Combined -> {
                    val parts = spec.of.map { value(it) }
                    if (parts.any { it == null }) null
                    else parts.filterNotNull().let { if (spec.op == Combine.MIN) it.min() else it.max() }
                }
                is MetricSpec.Range -> value(spec.of)?.let { windowRange(name, it, timeMs, spec.windowMs) }
                is MetricSpec.Offset -> offset(spec, points, body)?.let { raw ->
                    if (!spec.relativeToSetup) raw
                    else {
                        collecting[name]?.add(raw)
                        baseline[name]?.let { raw - it }
                    }
                }
                else -> geometric(spec, points, body)
            }
            done += name
            if (result != null) out[name] = result
            return result
        }

        metrics.keys.forEach { value(it) }
        return out
    }

    /** Starts (or restarts) gathering the setup values that relativeToSetup metrics subtract. */
    fun startBaseline() {
        baseline.clear()
        collecting.clear()
        metrics.filterValues { it is MetricSpec.Offset && it.relativeToSetup }
            .keys.forEach { collecting[it] = mutableListOf() }
    }

    fun finishBaseline() {
        for ((name, values) in collecting) if (values.isNotEmpty()) baseline[name] = values.average().toFloat()
        collecting.clear()
    }

    fun reset() {
        baseline.clear()
        collecting.clear()
        history.clear()
    }

    private fun windowRange(name: String, value: Float, timeMs: Long, windowMs: Long): Float {
        val samples = history.getOrPut(name) { ArrayDeque() }
        samples.addLast(timeMs to value)
        while (samples.first().first < timeMs - windowMs) samples.removeFirst()
        return samples.maxOf { it.second } - samples.minOf { it.second }
    }

    private fun offset(spec: MetricSpec.Offset, p: BodyPoints, body: BodyModel): Float? {
        val from = p.get(spec.from) ?: return null
        val to = p.get(spec.to) ?: return null
        val length = body.get(spec.normalizeBy) ?: return null
        return when (spec.axis) {
            // Image y grows downwards.
            OffsetAxis.UP -> (from.y - to.y) / length
            OffsetAxis.HEADWARD -> {
                val shoulder = p.get("shoulder") ?: return null
                val hip = p.get("hip") ?: return null
                (to.x - from.x) * sign(shoulder.x - hip.x) / length
            }
        }
    }

    private fun geometric(spec: MetricSpec, p: BodyPoints, body: BodyModel): Float? = when (spec) {
        is MetricSpec.Angle -> {
            val a = p.get(spec.a)
            val b = p.get(spec.vertex)
            val c = p.get(spec.c)
            if (a == null || b == null || c == null) null
            else Geometry.interiorAngleDeg(a.copy(z = 0f), b.copy(z = 0f), c.copy(z = 0f))
        }
        is MetricSpec.Tilt -> {
            val a = p.get(spec.from)
            val b = p.get(spec.to)
            if (a == null || b == null || BodyPoints.distance(a, b) < 1e-3f) null
            else {
                val fromHorizontal = Math.toDegrees(atan2(abs(b.y - a.y), abs(b.x - a.x)).toDouble()).toFloat()
                if (spec.reference == TiltReference.HORIZONTAL) fromHorizontal else 90f - fromHorizontal
            }
        }
        is MetricSpec.LineOffset -> lineOffset(spec, p, body)
        is MetricSpec.Distance -> {
            val a = p.get(spec.from)
            val b = p.get(spec.to)
            val length = body.get(spec.normalizeBy)
            if (a == null || b == null || length == null) null else BodyPoints.distance(a, b) / length
        }
        is MetricSpec.WidthRatio -> {
            val a = p.get(spec.a)
            val b = p.get(spec.b)
            val c = p.get(spec.overA)
            val d = p.get(spec.overB)
            if (a == null || b == null || c == null || d == null) null
            else BodyPoints.distance(c, d).takeIf { it > 1e-3f }?.let { BodyPoints.distance(a, b) / it }
        }
        // Handled by the caller.
        is MetricSpec.Offset, is MetricSpec.Combined, is MetricSpec.Range -> null
    }

    private fun lineOffset(spec: MetricSpec.LineOffset, p: BodyPoints, body: BodyModel): Float? {
        val point = p.get(spec.point) ?: return null
        val a = p.get(spec.lineStart) ?: return null
        val b = p.get(spec.lineEnd) ?: return null
        val length = body.get(spec.normalizeBy) ?: return null
        val lineLength = BodyPoints.distance(a, b).takeIf { it > 1e-3f } ?: return null
        var nx = -(b.y - a.y) / lineLength
        var ny = (b.x - a.x) / lineLength
        val flip = when (spec.positive) {
            LineSign.DOWN -> ny < 0f
            LineSign.VENTRAL -> {
                val nose = p.get("nose") ?: return null
                val ear = p.get("ear") ?: return null
                nx * (nose.x - ear.x) < 0f
            }
        }
        if (flip) {
            nx = -nx
            ny = -ny
        }
        return ((point.x - a.x) * nx + (point.y - a.y) * ny) / length
    }
}
