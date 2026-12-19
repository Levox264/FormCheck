package com.example.formcheck.engine

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tan

/** A position in image pixels (y points down). */
data class Pt(val x: Float, val y: Float)

/** The joints a failed rule is about, drawn where they should have been. */
data class IdealPose(
    /** Lines through the corrected joints, e.g. the corrected arm. */
    val lines: List<List<Pt>>,
    /** Every joint that had to move: where it was and where it should be. */
    val moves: List<Move>,
) {
    data class Move(val actual: Pt, val ideal: Pt)
}

/**
 * Works out where the joints of one frame should have been for a failed rule to pass.
 *
 * The rule says which metric is wrong and by how much, so the metric's own definition is
 * inverted: the one joint that can fix it is moved the shortest way, keeping the length of
 * every bone, until the metric equals the limit it broke (or the straight line, for body line).
 * Everything is plain geometry on the points of that frame, no model involved.
 */
object IdealPoseCalculator {
    private const val STRAIGHT_DEG = 175f

    /** [values] are the frame's metric values as the engine measured them, [lengths] its body lengths in pixels. */
    fun forRule(
        criteria: Criteria,
        rule: Rule,
        points: BodyPoints,
        lengths: Map<BodyLength, Float>,
        values: Map<String, Float>,
    ): IdealPose? {
        val condition = rule.condition
        val (name, spec) = resolve(criteria, condition.metric, condition, values) ?: return null
        val value = values[name] ?: return null
        val target = target(condition, value) ?: return null
        return when (spec) {
            is MetricSpec.Angle -> angle(criteria.id, rule.id, spec, target, points)
            is MetricSpec.Tilt -> tilt(spec, target, points)
            is MetricSpec.Offset -> offset(spec, target - value, points, lengths)
            is MetricSpec.Distance -> distance(spec, target, points, lengths)
            is MetricSpec.WidthRatio -> widthRatio(spec, target, points)
            is MetricSpec.LineOffset -> lineOffset(spec, condition, target, points, lengths)
            // A swing over time has no single position to correct.
            else -> null
        }
    }

    /** The metric that actually broke the rule: a min/max of two sides is traced to the worse side. */
    private fun resolve(
        criteria: Criteria,
        name: String,
        condition: Condition,
        values: Map<String, Float>,
    ): Pair<String, MetricSpec>? = when (val spec = criteria.metrics[name]) {
        null, is MetricSpec.Range -> null
        is MetricSpec.Combined -> spec.of
            .mapNotNull { child -> values[child]?.let { child to violation(condition, it) } }
            .filter { it.second > 0f }
            .maxByOrNull { it.second }
            ?.let { resolve(criteria, it.first, condition, values) }
        else -> name to spec
    }

    private fun violation(c: Condition, v: Float): Float = maxOf(
        v - (c.allowedMax ?: Float.POSITIVE_INFINITY),
        (c.allowedMin ?: Float.NEGATIVE_INFINITY) - v,
        0f,
    )

    /** The limit that was broken, or null when the value is inside the allowed range. */
    private fun target(c: Condition, v: Float): Float? =
        c.allowedMax?.takeIf { v > it } ?: c.allowedMin?.takeIf { v < it }

    // ---- angle: the interior angle at a joint ------------------------------------------------

    private enum class Mover { A, C, VERTEX }

    /**
     * Which joint gives way. Hands and feet on the floor or the bar stay where they are while the
     * body moves, so by default the point at the start of the angle (shoulder, hip) moves. Hanging
     * leg raises are the other way round (the hands hold the bar, the legs move), and where both
     * ends are fixed (arm straight on the floor, piked hips) the joint in the middle moves.
     */
    private fun mover(exerciseId: String, ruleId: String): Mover = when {
        exerciseId == "hanginglegraises" && ruleId != "bent_elbows" -> Mover.C
        exerciseId == "pikepushup" && ruleId == "hips_too_low" -> Mover.VERTEX
        ruleId == "extended_arm_bends" -> Mover.VERTEX
        else -> Mover.A
    }

    private fun angle(exerciseId: String, ruleId: String, spec: MetricSpec.Angle, target: Float, p: BodyPoints): IdealPose? {
        val a = p.get(spec.a)?.pt() ?: return null
        val v = p.get(spec.vertex)?.pt() ?: return null
        val c = p.get(spec.c)?.pt() ?: return null
        return when (mover(exerciseId, ruleId)) {
            Mover.A -> rotateAbout(v, a, c, target)?.let { IdealPose(listOf(listOf(it, v, c)), listOf(IdealPose.Move(a, it))) }
            Mover.C -> rotateAbout(v, c, a, target)?.let { IdealPose(listOf(listOf(a, v, it)), listOf(IdealPose.Move(c, it))) }
            Mover.VERTEX -> vertexOnArc(a, v, c, target)?.let { IdealPose(listOf(listOf(a, it, c)), listOf(IdealPose.Move(v, it))) }
        }
    }

    /**
     * Turns [mover] around [pivot] until the angle between pivot->mover and pivot->[fixed] is
     * [degrees], on the same side as before and with the bone length unchanged.
     */
    private fun rotateAbout(pivot: Pt, mover: Pt, fixed: Pt, degrees: Float): Pt? {
        val length = hypot(mover.x - pivot.x, mover.y - pivot.y)
        if (length < 1e-3f || hypot(fixed.x - pivot.x, fixed.y - pivot.y) < 1e-3f) return null
        val fixedAngle = atan2(fixed.y - pivot.y, fixed.x - pivot.x)
        var offset = atan2(mover.y - pivot.y, mover.x - pivot.x) - fixedAngle
        while (offset > Math.PI) offset -= (2 * Math.PI).toFloat()
        while (offset <= -Math.PI) offset += (2 * Math.PI).toFloat()
        val side = if (offset >= 0f) 1f else -1f
        val direction = fixedAngle + side * Math.toRadians(degrees.toDouble()).toFloat()
        return Pt(pivot.x + length * cos(direction), pivot.y + length * sin(direction))
    }

    /**
     * The joint [v] between two fixed points [a] and [c]: every point that sees a-c under the same
     * angle lies on a circle through a and c (inscribed angle theorem). This returns the point of
     * that circle on v's side of the chord that is nearest to v.
     */
    private fun vertexOnArc(a: Pt, v: Pt, c: Pt, degrees: Float): Pt? {
        val chord = hypot(c.x - a.x, c.y - a.y)
        if (chord < 1e-3f) return null
        val mx = (a.x + c.x) / 2f
        val my = (a.y + c.y) / 2f
        if (degrees >= STRAIGHT_DEG) {
            // Straight: the joint lies on the chord itself.
            val t = (((v.x - a.x) * (c.x - a.x) + (v.y - a.y) * (c.y - a.y)) / (chord * chord)).coerceIn(0f, 1f)
            return Pt(a.x + t * (c.x - a.x), a.y + t * (c.y - a.y))
        }
        val nx = -(c.y - a.y) / chord
        val ny = (c.x - a.x) / chord
        val side = (v.x - mx) * nx + (v.y - my) * ny
        val s = if (side >= 0f) 1f else -1f
        val theta = Math.toRadians(degrees.toDouble()).toFloat()
        val radius = chord / (2f * sin(theta))
        val centreOffset = (chord / 2f) / tan(theta) // towards v's side; negative beyond a right angle
        val ox = mx + s * nx * centreOffset
        val oy = my + s * ny * centreOffset
        val dx = v.x - ox
        val dy = v.y - oy
        val apexHeight = (chord / 2f) / tan(theta / 2f)
        val apex = Pt(mx + s * nx * apexHeight, my + s * ny * apexHeight)
        val distance = hypot(dx, dy)
        if (distance < 1e-3f) return apex
        val nearest = Pt(ox + dx / distance * radius, oy + dy / distance * radius)
        // The nearest point has to stay on v's side of the chord, or it is the wrong arc.
        val nearestSide = (nearest.x - mx) * nx + (nearest.y - my) * ny
        return if (nearestSide * s > 0f) nearest else apex
    }

    // ---- tilt: the lean of a segment away from horizontal or vertical -----------------------

    /** The second point swings around the first until the segment leans by [degrees]. */
    private fun tilt(spec: MetricSpec.Tilt, degrees: Float, p: BodyPoints): IdealPose? {
        val from = p.get(spec.from)?.pt() ?: return null
        val to = p.get(spec.to)?.pt() ?: return null
        val length = hypot(to.x - from.x, to.y - from.y)
        if (length < 1e-3f) return null
        val fromHorizontal = if (spec.reference == TiltReference.HORIZONTAL) degrees else 90f - degrees
        val radians = Math.toRadians(fromHorizontal.toDouble()).toFloat()
        val sx = if (to.x >= from.x) 1f else -1f
        val sy = if (to.y >= from.y) 1f else -1f
        val ideal = Pt(from.x + sx * length * cos(radians), from.y + sy * length * sin(radians))
        return IdealPose(listOf(listOf(from, ideal)), listOf(IdealPose.Move(to, ideal)))
    }

    // ---- offset: a height (or forward travel) in body lengths --------------------------------

    /** The second point moves straight up/down (or forward) by [change] body lengths. */
    private fun offset(spec: MetricSpec.Offset, change: Float, p: BodyPoints, lengths: Map<BodyLength, Float>): IdealPose? {
        val to = p.get(spec.to)?.pt() ?: return null
        val length = lengths[spec.normalizeBy] ?: return null
        val ideal = when (spec.axis) {
            // Image y grows downwards, and the metric is (from.y - to.y) / length.
            OffsetAxis.UP -> Pt(to.x, to.y - change * length)
            OffsetAxis.HEADWARD -> {
                val shoulder = p.get("shoulder") ?: return null
                val hip = p.get("hip") ?: return null
                val direction = sign(shoulder.x - hip.x).takeIf { it != 0f } ?: 1f
                Pt(to.x + change * length * direction, to.y)
            }
        }
        return IdealPose(emptyList(), listOf(IdealPose.Move(to, ideal)))
    }

    // ---- distance and width ------------------------------------------------------------------

    /** The first point slides along the line to the second until they are [target] body lengths apart. */
    private fun distance(spec: MetricSpec.Distance, target: Float, p: BodyPoints, lengths: Map<BodyLength, Float>): IdealPose? {
        val from = p.get(spec.from)?.pt() ?: return null
        val to = p.get(spec.to)?.pt() ?: return null
        val length = lengths[spec.normalizeBy] ?: return null
        val current = hypot(from.x - to.x, from.y - to.y)
        if (current < 1e-3f) return null
        val wanted = target * length
        val ideal = Pt(to.x + (from.x - to.x) / current * wanted, to.y + (from.y - to.y) / current * wanted)
        return IdealPose(listOf(listOf(to, ideal)), listOf(IdealPose.Move(from, ideal)))
    }

    /** Both points move along their line, symmetrically, until their gap is [target] times the reference gap. */
    private fun widthRatio(spec: MetricSpec.WidthRatio, target: Float, p: BodyPoints): IdealPose? {
        val a = p.get(spec.a)?.pt() ?: return null
        val b = p.get(spec.b)?.pt() ?: return null
        val over1 = p.get(spec.overA)?.pt() ?: return null
        val over2 = p.get(spec.overB)?.pt() ?: return null
        val gap = hypot(b.x - a.x, b.y - a.y)
        if (gap < 1e-3f) return null
        val half = target * hypot(over2.x - over1.x, over2.y - over1.y) / 2f
        val mx = (a.x + b.x) / 2f
        val my = (a.y + b.y) / 2f
        val ux = (b.x - a.x) / gap
        val uy = (b.y - a.y) / gap
        val ideal1 = Pt(mx - ux * half, my - uy * half)
        val ideal2 = Pt(mx + ux * half, my + uy * half)
        return IdealPose(listOf(listOf(ideal1, ideal2)), listOf(IdealPose.Move(a, ideal1), IdealPose.Move(b, ideal2)))
    }

    // ---- line offset: how far a joint sits off the line between two others -------------------

    /**
     * The joint moves along the line's normal. The straight line (offset 0) is the ideal when the
     * rule allows it, otherwise the limit that was broken.
     */
    private fun lineOffset(
        spec: MetricSpec.LineOffset,
        condition: Condition,
        limit: Float,
        p: BodyPoints,
        lengths: Map<BodyLength, Float>,
    ): IdealPose? {
        val point = p.get(spec.point)?.pt() ?: return null
        val start = p.get(spec.lineStart)?.pt() ?: return null
        val end = p.get(spec.lineEnd)?.pt() ?: return null
        val length = lengths[spec.normalizeBy] ?: return null
        val lineLength = hypot(end.x - start.x, end.y - start.y)
        if (lineLength < 1e-3f) return null
        var nx = -(end.y - start.y) / lineLength
        var ny = (end.x - start.x) / lineLength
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
        val current = ((point.x - start.x) * nx + (point.y - start.y) * ny) / length
        val straightIsAllowed = (condition.allowedMin ?: Float.NEGATIVE_INFINITY) <= 0f &&
            0f <= (condition.allowedMax ?: Float.POSITIVE_INFINITY)
        val goal = if (straightIsAllowed) 0f else limit
        val shift = (goal - current) * length
        val ideal = Pt(point.x + nx * shift, point.y + ny * shift)
        return IdealPose(listOf(listOf(start, ideal, end)), listOf(IdealPose.Move(point, ideal)))
    }

    private fun Landmark.pt() = Pt(x, y)
}
