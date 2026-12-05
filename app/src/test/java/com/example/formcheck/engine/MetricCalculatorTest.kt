package com.example.formcheck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricCalculatorTest {
    private val pushup = TestCriteria.load("pushup")

    private fun measure(c: Criteria, lm: List<Landmark>, floorY: Float? = null): Map<String, Float> {
        val points = BodyPoints(lm, c.sidesMode, c.camera.view == "front", SideChoice(), 0.5f, floorY)
        val body = BodyModel().apply { observe(points, c.sidesMode) }
        return MetricCalculator(c.metrics).compute(points, body, 0)
    }

    @Test fun elbowAngleMatchesThePoseFacingEitherWay() {
        for (mirror in listOf(false, true)) {
            assertEquals(95f, measure(pushup, pushUp(95f, mirror = mirror)).getValue("elbowAngle"), 0.5f)
        }
    }

    @Test fun saggingHipsArePositiveFacingEitherWay() {
        for (mirror in listOf(false, true)) {
            assertEquals(0f, measure(pushup, pushUp(170f, mirror = mirror)).getValue("bodyLine"), 0.02f)
            assertTrue(measure(pushup, pushUp(170f, 0.12f, mirror)).getValue("bodyLine") > 0.15f)
            assertTrue(measure(pushup, pushUp(170f, -0.12f, mirror)).getValue("bodyLine") < -0.15f)
        }
    }

    @Test fun tiltAndHeightTellStandingFromPushUp() {
        assertTrue(measure(pushup, standing).getValue("bodyTilt") > 80f)
        assertTrue(measure(pushup, pushUp(170f)).getValue("bodyTilt") in 20f..28f)
        assertTrue(measure(pushup, standing).getValue("shoulderHeight") > 0.9f)
    }

    @Test fun hiddenLandmarksLeaveTheMetricOut() {
        val lm = pushUp(170f).toMutableList()
        lm[15] = lm[15].copy(visibility = 0.2f)
        val values = measure(pushup, lm)
        assertFalse("elbowAngle" in values)
        assertTrue("hipAngle" in values)
    }

    @Test fun floorMetricsNeedCalibration() {
        val dips = TestCriteria.load("dips")
        assertFalse("feetClear" in measure(dips, standing))
        assertEquals(0.09f, measure(dips, standing, floorY = 700f).getValue("feetClear"), 0.02f)
    }

    @Test fun ventralOffsetFollowsTheNose() {
        val spec = mapOf<String, MetricSpec>(
            "arch" to MetricSpec.LineOffset("hip", "shoulder", "ankle", LineSign.VENTRAL, BodyLength.TORSO),
        )
        for (facing in listOf(1f, -1f)) {
            val lm = pose(0f to 0.7f, 0f to 0.4f, 0f to 0.1f, 0.1f * facing to 1.2f, 0f to 1.6f, 0f to 2.0f).toMutableList()
            lm[7] = Landmark(640f, 500f, 0f, 1f)
            lm[0] = Landmark(640f + 30f * facing, 500f, 0f, 1f)
            val points = BodyPoints(lm, SidesMode.NEAR, false, SideChoice(), 0.5f, null)
            val body = BodyModel().apply { observe(points, SidesMode.NEAR) }
            assertTrue(MetricCalculator(spec).compute(points, body, 0).getValue("arch") > 0.1f)
        }
    }

    @Test fun relativeMetricsSubtractTheSetupValue() {
        val spec = mapOf<String, MetricSpec>(
            "rise" to MetricSpec.Offset("ankle", "hip", OffsetAxis.UP, BodyLength.LEG, relativeToSetup = true),
        )
        val calc = MetricCalculator(spec)
        fun run(lm: List<Landmark>): Map<String, Float> {
            val points = BodyPoints(lm, SidesMode.NEAR, false, SideChoice(), 0.5f, null)
            return calc.compute(points, BodyModel().apply { observe(points, SidesMode.NEAR) }, 0)
        }
        assertFalse("rise" in run(standing))
        calc.startBaseline()
        run(standing)
        calc.finishBaseline()
        assertEquals(0f, run(standing).getValue("rise"), 0.001f)
    }

    @Test fun rangeCoversOnlyItsWindow() {
        val spec = mapOf<String, MetricSpec>(
            "tilt" to MetricSpec.Tilt("hip", "shoulder", TiltReference.VERTICAL),
            "swing" to MetricSpec.Range("tilt", 1000),
        )
        val calc = MetricCalculator(spec)
        fun run(x: Float, t: Long): Float {
            val lm = pose(x to 1.45f, 0f to 1.1f, 0f to 0.8f, 0f to 0.95f, 0f to 0.5f, 0f to 0.1f)
            val points = BodyPoints(lm, SidesMode.NEAR, false, SideChoice(), 0.5f, null)
            return calc.compute(points, BodyModel(), t).getValue("swing")
        }
        run(0f, 0)
        assertEquals(45f, run(0.5f, 500), 0.5f)
        assertEquals(0f, run(0.5f, 2000), 0.001f)
    }

    @Test fun everyVariantCanBeCalculated() {
        val names = listOf(
            "archerpushup", "bulgariansquat", "dips", "frontlever", "hanginglegraises", "hs", "hsp",
            "humanflag", "pikepushup", "planch", "plank", "pullup", "pushup", "squat",
        )
        val everything = List(33) { Landmark(100f + it * 7f, 200f + (it % 5) * 31f, 0f, 1f) }
        for (name in names) {
            val file = CriteriaLoader.parse(java.io.File("src/main/assets/criteria/$name.json").readText(), name)
            for (c in listOf(file.base) + file.variants.values) {
                val session = ExerciseSession(c, TestCriteria.defaults, floorY = 900f)
                repeat(5) { session.update(everything, it * 33L) }
                session.update(emptyList(), 500)
                session.finish()
                val values = measure(c, everything, 900f)
                val missing = c.metrics.filter { (key, spec) ->
                    key !in values && !(spec is MetricSpec.Offset && spec.relativeToSetup)
                }
                assertTrue("$name/${c.variant}: $missing", missing.isEmpty())
            }
        }
    }
}
