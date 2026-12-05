package com.example.formcheck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepEngineTest {
    private val pushup = TestCriteria.load("pushup")

    /** Feeds push-up metric values at 10 frames per second. */
    private class Driver(criteria: Criteria) {
        val engine = RepEngine(criteria, TestCriteria.defaults)
        val skipped = mutableListOf<String>()
        var time = 0L

        init {
            engine.onRepSkipped = { skipped += it }
        }

        fun frame(elbow: Float, line: Float = 0f, tilt: Float = 12f, height: Float? = null) {
            engine.update(
                mapOf(
                    "elbowAngle" to elbow, "bodyLine" to line, "hipAngle" to 175f, "bodyTilt" to tilt,
                    "shoulderHeight" to (height ?: if (elbow > 150f) 0.9f else 0.5f),
                ),
                time,
            )
            time += 100
        }

        fun setUp() = repeat(8) { frame(170f) }

        fun rep(bottom: Float, top: Float = 170f, line: Float = 0f) {
            for (a in listOf(150f, 125f, 110f)) frame(maxOf(a, bottom), line)
            repeat(4) { frame(bottom, line) }
            for (a in listOf(110f, 125f)) frame(maxOf(a, bottom), line)
            repeat(3) { frame(top) }
        }
    }

    private fun drive(block: Driver.() -> Unit) = Driver(pushup).apply { setUp(); block(); engine.finish() }

    @Test fun goodRepsAreCountedClean() {
        val d = drive { repeat(3) { rep(85f) } }
        assertEquals(3, d.engine.outcomes.size)
        assertTrue(d.engine.outcomes.all { it.counted && it.clean })
    }

    @Test fun shallowRepIsRejected() {
        val o = drive { rep(115f) }.engine.outcomes.single()
        assertEquals(false, o.counted)
        assertEquals(listOf("Lower your chest further"), o.issues)
    }

    @Test fun missingLockoutIsAWarning() {
        val o = drive { rep(85f, top = 148f) }.engine.outcomes.single()
        assertEquals(true, o.counted)
        assertEquals(listOf("Straighten your arms at the top"), o.issues)
    }

    @Test fun lastRepIsJudgedWhenTheSetEnds() {
        val d = Driver(pushup).apply { setUp(); rep(85f) }
        assertEquals(0, d.engine.outcomes.size)
        d.engine.finish()
        assertEquals(1, d.engine.outcomes.size)
    }

    @Test fun lastRepIsJudgedAfterTheTimeout() {
        val d = Driver(pushup).apply { setUp(); rep(85f); repeat(25) { frame(170f) } }
        assertEquals(1, d.engine.outcomes.size)
    }

    @Test fun saggingHipsRejectTheRep() {
        val o = drive { rep(85f, line = 0.2f) }.engine.outcomes.single()
        assertEquals(false, o.counted)
        assertEquals(listOf("Lift your hips"), o.issues)
    }

    @Test fun aShortSagIsIgnored() {
        val o = drive {
            frame(120f)
            frame(100f, line = 0.2f)
            frame(85f, line = 0.2f)
            repeat(4) { frame(85f) }
            repeat(3) { frame(170f) }
        }.engine.outcomes.single()
        assertTrue(o.clean)
    }

    @Test fun standingArmCurlsNeverStart() {
        val d = Driver(pushup).apply {
            repeat(20) { frame(170f, tilt = 88f, height = 1f) }
            repeat(3) { for (a in listOf(170f, 60f, 60f, 60f, 60f, 60f, 60f, 60f, 170f)) frame(a, tilt = 88f, height = 0.5f) }
            engine.finish()
        }
        assertEquals(0, d.engine.outcomes.size)
        assertEquals(Readiness.WRONG_POSITION, d.engine.readiness.state)
    }

    @Test fun tooQuickAttemptIsSkipped() {
        val d = drive { frame(100f); frame(170f) }
        assertEquals(0, d.engine.outcomes.size)
        assertEquals(listOf("too quick"), d.skipped)
    }

    @Test fun losingThePositionMidRepDropsIt() {
        val d = drive {
            frame(110f); frame(90f)
            repeat(10) { frame(90f, tilt = 80f) }
        }
        assertEquals(0, d.engine.outcomes.size)
        assertEquals(listOf("lost your position"), d.skipped)
    }

    @Test fun aBriefGlitchMidRepIsTolerated() {
        val d = drive {
            frame(110f)
            repeat(3) { frame(90f, tilt = 80f) }
            repeat(5) { frame(85f) }
            repeat(3) { frame(170f) }
        }
        assertEquals(1, d.engine.outcomes.size)
    }

    @Test fun sessionCountsRepsFromLandmarks() {
        val session = ExerciseSession(pushup, TestCriteria.defaults)
        var t = 0L
        fun feed(angle: Float, frames: Int) = repeat(frames) { session.update(pushUp(angle), t); t += 100 }
        feed(172f, 10)
        repeat(3) { feed(120f, 3); feed(80f, 8); feed(120f, 3); feed(172f, 10) }
        val end = session.finish()
        assertEquals(3, end.countedReps)
        assertEquals(3, end.cleanReps)
    }

    @Test fun sessionIgnoresSomeoneStanding() {
        val session = ExerciseSession(pushup, TestCriteria.defaults)
        repeat(30) { session.update(standing, it * 100L) }
        assertEquals(Readiness.WRONG_POSITION, session.finish().readiness)
    }

    @Test fun setupRelativeSignalDoesNotBreakTheFirstReadyFrame() {
        val engine = RepEngine(TestCriteria.load("squat", "front_view"), TestCriteria.defaults)
        val values = mapOf("pelvisTilt" to 1f, "torsoUp" to 1f, "hipAboveAnkle" to 0.9f)
        repeat(8) { engine.update(values, it * 100L) }
        assertEquals(0, engine.outcomes.size)
    }

    @Test fun sessionWithoutFloorSaysSo() {
        val session = ExerciseSession(TestCriteria.load("dips"), TestCriteria.defaults)
        assertTrue(session.update(standing, 0).needsFloorCalibration)
    }
}
