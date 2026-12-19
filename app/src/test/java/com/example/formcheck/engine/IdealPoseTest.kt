package com.example.formcheck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class IdealPoseTest {
    // MediaPipe indices (left side): shoulder 11, elbow 13, wrist 15, hip 23, knee 25, ankle 27.
    private fun frame(vararg joints: Triple<Int, Float, Float>): List<Landmark> {
        val all = MutableList(33) { Landmark(0f, 0f, 0f, 0f) }
        for ((index, x, y) in joints) all[index] = Landmark(x, y, 0f, 1f)
        return all
    }

    private fun criteria(metrics: Map<String, MetricSpec>, vararg rules: Rule, id: String = "test") = Criteria(
        id = id, variant = null, type = ExerciseType.REPS,
        camera = CameraSpec("side", "landscape", "full_body"), sidesMode = SidesMode.NEAR,
        landmarks = emptyList(), metrics = metrics, gates = emptyList(), setup = emptyList(),
        phases = null, hold = null, rules = rules.toList(),
    )

    private fun rule(id: String, metric: String, min: Float? = null, max: Float? = null) =
        Rule(id, Condition(metric, min, max), Evaluate.FRAME, Severity.WARNING, id, null)

    /** One frame measured with the real metric code, so the check does not rely on this file's own maths. */
    private class Case(val criteria: Criteria, val landmarks: List<Landmark>) {
        val points = BodyPoints(landmarks, SidesMode.NEAR, false, SideChoice(), 0.5f, null)
        val body = BodyModel().also { it.observe(points, SidesMode.NEAR) }
        val values = MetricCalculator(criteria.metrics).compute(points, body, 0)
        val lengths = BodyLength.entries.mapNotNull { l -> body.get(l)?.let { l to it } }.toMap()

        fun ideal(rule: Rule) = IdealPoseCalculator.forRule(criteria, rule, points, lengths, values)

        /** The same metric measured again after every moved joint is put where the pose says. */
        fun measuredAfter(pose: IdealPose, metric: String): Float {
            val moved = landmarks.map { l ->
                val move = pose.moves.firstOrNull { it.actual.x == l.x && it.actual.y == l.y }
                if (move == null) l else l.copy(x = move.ideal.x, y = move.ideal.y)
            }
            val after = BodyPoints(moved, SidesMode.NEAR, false, SideChoice(), 0.5f, null)
            return MetricCalculator(criteria.metrics).compute(after, body, 0).getValue(metric)
        }
    }

    private fun <T : Any> some(value: T?): T = value ?: throw AssertionError("expected a pose, got none")

    private fun length(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)

    // ---- angles ----------------------------------------------------------------------------

    private val elbow = mapOf("elbowAngle" to MetricSpec.Angle("shoulder", "elbow", "wrist"))
    private val armFrame = frame(Triple(11, 300f, 200f), Triple(13, 400f, 300f), Triple(15, 450f, 410f))

    @Test fun tooShallowElbowMovesTheShoulderToTheLimit() {
        val r = rule("insufficient_depth", "elbowAngle", max = 95f)
        val case = Case(criteria(elbow, r), armFrame)
        val before = case.values.getValue("elbowAngle")
        assertTrue(before > 95f)
        val pose = some(case.ideal(r))
        val move = pose.moves.single()
        // The shoulder is the joint that gives way: elbow and wrist stay put.
        assertEquals(300f, move.actual.x); assertEquals(200f, move.actual.y)
        assertEquals(95f, case.measuredAfter(pose, "elbowAngle"), 0.5f)
        assertEquals(length(Pt(300f, 200f), Pt(400f, 300f)), length(move.ideal, Pt(400f, 300f)), 0.01f)
    }

    @Test fun elbowNotLockedOutStraightensAtTheLimit() {
        val r = rule("incomplete_lockout", "elbowAngle", min = 155f)
        val case = Case(criteria(elbow, r), frame(Triple(11, 300f, 200f), Triple(13, 400f, 300f), Triple(15, 500f, 300f)))
        assertTrue(case.values.getValue("elbowAngle") < 155f)
        assertEquals(155f, case.measuredAfter(some(case.ideal(r)), "elbowAngle"), 0.5f)
    }

    @Test fun hangingLegRaiseMovesTheLegsNotTheShoulder() {
        val metrics = mapOf("hipAngle" to MetricSpec.Angle("shoulder", "hip", "ankle"))
        val r = rule("insufficient_height", "hipAngle", max = 95f)
        val case = Case(
            criteria(metrics, r, id = "hanginglegraises"),
            frame(Triple(11, 300f, 100f), Triple(23, 300f, 300f), Triple(27, 380f, 470f)),
        )
        assertTrue(case.values.getValue("hipAngle") > 95f)
        val pose = some(case.ideal(r))
        assertEquals(380f, pose.moves.single().actual.x) // the ankle
        assertEquals(95f, case.measuredAfter(pose, "hipAngle"), 0.5f)
    }

    @Test fun hangingLegRaiseStillStraightensTheElbowsWithTheHandsFixed() {
        val r = rule("bent_elbows", "elbowAngle", min = 155f)
        val case = Case(criteria(elbow, r, id = "hanginglegraises"), frame(Triple(11, 300f, 200f), Triple(13, 400f, 300f), Triple(15, 500f, 300f)))
        val pose = some(case.ideal(r))
        assertEquals(300f, pose.moves.single().actual.x) // the shoulder, not the hand on the bar
    }

    @Test fun pikeHipsMoveOnAnArcBetweenTheFixedShoulderAndAnkle() {
        val metrics = mapOf("hipAngle" to MetricSpec.Angle("shoulder", "hip", "ankle"))
        val r = rule("hips_too_low", "hipAngle", max = 120f)
        val shoulder = Pt(200f, 400f)
        val ankle = Pt(600f, 400f)
        val case = Case(
            criteria(metrics, r, id = "pikepushup"),
            frame(Triple(11, shoulder.x, shoulder.y), Triple(23, 420f, 300f), Triple(27, ankle.x, ankle.y)),
        )
        val before = case.values.getValue("hipAngle")
        assertTrue(before > 120f)
        val pose = some(case.ideal(r))
        val hip = pose.moves.single()
        assertEquals(120f, case.measuredAfter(pose, "hipAngle"), 0.5f)
        // Still above the shoulder-ankle line, like before.
        assertTrue(hip.ideal.y < 400f)
        // The hip rose, it did not flip over.
        assertTrue(hip.ideal.y < hip.actual.y)
    }

    @Test fun aBentExtendedArmIsStraightenedAllTheWay() {
        val metrics = mapOf("extendedElbow" to MetricSpec.Angle("extended_shoulder", "extended_elbow", "extended_wrist"))
        val r = rule("extended_arm_bends", "extendedElbow", min = 178f)
        // Working side is LEFT by default, so the extended arm is the right one (12, 14, 16).
        val case = Case(criteria(metrics, r), frame(Triple(12, 100f, 300f), Triple(14, 250f, 330f), Triple(16, 400f, 300f)))
        val pose = some(case.ideal(r))
        assertEquals(180f, case.measuredAfter(pose, "extendedElbow"), 0.5f)
    }

    // ---- tilt, offset, distance, width, line -------------------------------------------------

    @Test fun leaningTorsoIsBroughtBackToTheLimitKeepingItsLength() {
        val metrics = mapOf("torsoLean" to MetricSpec.Tilt("hip", "shoulder", TiltReference.VERTICAL))
        val r = rule("excessive_torso_lean", "torsoLean", max = 45f)
        // The shoulder is far ahead of the hip: leaning about 68 degrees from vertical.
        val case = Case(criteria(metrics, r), frame(Triple(23, 300f, 400f), Triple(11, 550f, 300f)))
        assertTrue(case.values.getValue("torsoLean") > 60f)
        val pose = some(case.ideal(r))
        assertEquals(45f, case.measuredAfter(pose, "torsoLean"), 0.5f)
        assertEquals(length(Pt(300f, 400f), Pt(550f, 300f)), length(Pt(300f, 400f), pose.moves.single().ideal), 0.01f)
    }

    @Test fun squatDepthLowersTheHipToTheLimit() {
        val metrics = mapOf("hipAboveKnee" to MetricSpec.Offset("knee", "hip", OffsetAxis.UP, BodyLength.LEG, false))
        val r = Rule("insufficient_depth", Condition("hipAboveKnee", null, 0.03f), Evaluate.REP_MIN, Severity.INVALID, "deeper", null)
        val case = Case(
            criteria(metrics, r),
            frame(Triple(11, 300f, 100f), Triple(23, 300f, 300f), Triple(25, 380f, 380f), Triple(27, 300f, 500f)),
        )
        assertTrue(case.values.getValue("hipAboveKnee") > 0.03f)
        val pose = some(case.ideal(r))
        assertEquals(0.03f, case.measuredAfter(pose, "hipAboveKnee"), 0.005f)
        assertTrue(pose.moves.single().ideal.y > pose.moves.single().actual.y) // the hip goes down
    }

    @Test fun headMovesForwardUntilItTravelsFarEnough() {
        val metrics = mapOf("headTravel" to MetricSpec.Offset("wrist", "ear", OffsetAxis.HEADWARD, BodyLength.ARM, false))
        val r = Rule("head_not_forward", Condition("headTravel", 0.1f, null), Evaluate.AT_BOTTOM, Severity.WARNING, "head", null)
        val case = Case(
            criteria(metrics, r),
            frame(
                Triple(11, 300f, 300f), Triple(13, 330f, 380f), Triple(15, 340f, 460f), Triple(23, 200f, 330f),
                Triple(7, 300f, 280f),
            ),
        )
        assertTrue(case.values.getValue("headTravel") < 0.1f)
        assertEquals(0.1f, case.measuredAfter(some(case.ideal(r)), "headTravel"), 0.005f)
    }

    @Test fun saggingHipsAreLiftedOntoTheStraightLine() {
        val metrics = mapOf("bodyLine" to MetricSpec.LineOffset("hip", "shoulder", "ankle", LineSign.DOWN, BodyLength.TORSO))
        val r = rule("hip_sag", "bodyLine", max = 0.12f)
        val case = Case(
            criteria(metrics, r),
            frame(Triple(11, 100f, 300f), Triple(23, 330f, 380f), Triple(27, 600f, 330f)),
        )
        assertTrue(case.values.getValue("bodyLine") > 0.12f)
        val pose = some(case.ideal(r))
        assertEquals(0f, case.measuredAfter(pose, "bodyLine"), 0.005f)
        assertEquals(3, pose.lines.single().size)
    }

    @Test fun pikedHipsAreLoweredOntoTheLimitWhenAStraightLineIsNotAllowed() {
        val metrics = mapOf("bodyLine" to MetricSpec.LineOffset("hip", "shoulder", "ankle", LineSign.DOWN, BodyLength.TORSO))
        val r = rule("needs_sag", "bodyLine", min = 0.1f)
        val case = Case(criteria(metrics, r), frame(Triple(11, 100f, 300f), Triple(23, 330f, 300f), Triple(27, 600f, 300f)))
        assertEquals(0.1f, case.measuredAfter(some(case.ideal(r)), "bodyLine"), 0.005f)
    }

    @Test fun kneesThatCaveInAreSpreadToTheLimit() {
        val metrics = mapOf(
            "kneeWidth" to MetricSpec.WidthRatio("left_knee", "right_knee", "left_ankle", "right_ankle"),
        )
        val r = rule("knee_cave", "kneeWidth", min = 0.85f)
        val case = Case(
            criteria(metrics, r),
            frame(Triple(25, 280f, 400f), Triple(26, 340f, 400f), Triple(27, 250f, 600f), Triple(28, 370f, 600f)),
        )
        assertTrue(case.values.getValue("kneeWidth") < 0.85f)
        val pose = some(case.ideal(r))
        assertEquals(2, pose.moves.size)
        assertEquals(0.85f, case.measuredAfter(pose, "kneeWidth"), 0.01f)
    }

    @Test fun toesStayingAwayFromTheBarAreBroughtToTheLimit() {
        val metrics = mapOf("toeToBar" to MetricSpec.Distance("toe", "bar", BodyLength.TORSO))
        val r = Rule("toes_miss_bar", Condition("toeToBar", null, 0.25f), Evaluate.REP_MIN, Severity.WARNING, "toes", null)
        val case = Case(
            criteria(metrics, r),
            frame(Triple(11, 300f, 200f), Triple(23, 300f, 400f), Triple(15, 300f, 100f), Triple(16, 300f, 100f), Triple(31, 380f, 300f)),
        )
        assertTrue(case.values.getValue("toeToBar") > 0.25f)
        assertEquals(0.25f, case.measuredAfter(some(case.ideal(r)), "toeToBar"), 0.01f)
    }

    // ---- which metric, and when there is nothing to draw -------------------------------------

    @Test fun aMinOfTwoSidesIsTracedToTheSideThatFailed() {
        val metrics = mapOf(
            "leftElbow" to MetricSpec.Angle("left_shoulder", "left_elbow", "left_wrist"),
            "rightElbow" to MetricSpec.Angle("right_shoulder", "right_elbow", "right_wrist"),
            "lowestElbow" to MetricSpec.Combined(Combine.MIN, listOf("leftElbow", "rightElbow")),
        )
        val r = Rule("incomplete_lockout", Condition("lowestElbow", 150f, null), Evaluate.REP_END, Severity.WARNING, "lockout", null)
        val case = Case(
            criteria(metrics, r),
            frame(
                // Left arm straight, right arm bent.
                Triple(11, 300f, 200f), Triple(13, 400f, 200f), Triple(15, 500f, 200f),
                Triple(12, 300f, 250f), Triple(14, 400f, 250f), Triple(16, 450f, 330f),
            ),
        )
        assertTrue(case.values.getValue("leftElbow") > 170f && case.values.getValue("rightElbow") < 150f)
        val pose = some(case.ideal(r))
        assertEquals(300f, pose.moves.single().actual.x)
        assertEquals(250f, pose.moves.single().actual.y) // the right shoulder
        assertEquals(150f, case.measuredAfter(pose, "rightElbow"), 0.5f)
    }

    @Test fun aValueInsideTheLimitsHasNothingToCorrect() {
        val r = rule("insufficient_depth", "elbowAngle", max = 170f)
        assertNull(Case(criteria(elbow, r), armFrame).ideal(r))
    }

    @Test fun aSwingOverTimeHasNoPositionToCorrect() {
        val metrics = mapOf(
            "torsoLean" to MetricSpec.Tilt("hip", "shoulder", TiltReference.VERTICAL),
            "bodySwing" to MetricSpec.Range("torsoLean", 1000),
        )
        val r = rule("excessive_swing", "bodySwing", max = 0f)
        val case = Case(criteria(metrics, r), frame(Triple(23, 300f, 400f), Triple(11, 550f, 300f)))
        assertNull(case.ideal(r))
    }

    @Test fun aJointThatIsNotVisibleHasNothingToCorrect() {
        val r = rule("insufficient_depth", "elbowAngle", max = 95f)
        val hidden = armFrame.toMutableList().also { it[15] = it[15].copy(visibility = 0f) }
        assertNull(Case(criteria(elbow, r), hidden).ideal(r))
    }
}
