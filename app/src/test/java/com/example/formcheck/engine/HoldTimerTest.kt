package com.example.formcheck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldTimerTest {
    private val plank = TestCriteria.load("plank")

    private class Driver(criteria: Criteria) {
        val timer = HoldTimer(criteria, TestCriteria.defaults)
        var time = 0L

        fun frames(n: Int, line: Float = 0f, tilt: Float = 10f) = repeat(n) {
            timer.update(
                mapOf(
                    "bodyLine" to line, "bodyTilt" to tilt, "elbowAngle" to 90f, "shoulderAngle" to 85f,
                    "kneeAngle" to 175f, "shoulderHeight" to 0.95f,
                ),
                time,
            )
            time += 100
        }
    }

    @Test fun startsAfterSetupAndEnterDelays() {
        val d = Driver(plank)
        d.frames(9)
        assertEquals(false, d.timer.running)
        d.frames(31)
        assertTrue(d.timer.running)
        // 4 s of frames, minus about 1 s of setup and entry
        assertEquals(2900L, d.timer.totalMs)
    }

    @Test fun invalidFaultPausesAndRecovers() {
        val d = Driver(plank).apply { frames(30) }
        d.frames(10, line = 0.16f)
        assertTrue(d.timer.paused)
        val frozen = d.timer.totalMs
        d.frames(10, line = 0.16f)
        assertEquals(frozen, d.timer.totalMs)
        assertEquals(1, d.timer.issueCounts["Lift your hips"])
        d.frames(10)
        assertTrue(d.timer.totalMs > frozen)
    }

    @Test fun warningDoesNotPause() {
        val d = Driver(plank).apply { frames(30) }
        val before = d.timer.totalMs
        d.frames(10, line = -0.16f)
        assertEquals(before + 1000, d.timer.totalMs)
        assertEquals("Lower your hips", d.timer.activeFaults.single().cue)
    }

    @Test fun failingTheHoldConditionStopsAndKeepsTheLongest() {
        val d = Driver(plank).apply { frames(40) }
        val first = d.timer.totalMs
        d.frames(10, line = 0.5f)
        assertEquals(false, d.timer.running)
        assertEquals(first, d.timer.longestMs)
        d.frames(15)
        assertTrue(d.timer.running)
        assertTrue(d.timer.totalMs > first)
        assertEquals(first, d.timer.longestMs)
    }

    @Test fun standingUpStopsTheClockAndRequiresSetupAgain() {
        val d = Driver(plank).apply { frames(30) }
        d.frames(10, tilt = 85f)
        assertEquals(Readiness.WRONG_POSITION, d.timer.readiness.state)
        assertEquals(false, d.timer.running)
    }

    @Test fun aLongFrameGapIsNotCounted() {
        val d = Driver(plank).apply { frames(30) }
        val before = d.timer.totalMs
        d.time += 5000
        d.frames(1)
        assertEquals(before, d.timer.totalMs)
    }

    @Test fun sessionTimesAPlankFromLandmarks() {
        val session = ExerciseSession(plank, TestCriteria.defaults)
        repeat(60) { session.update(forearmPlank(), it * 100L) }
        val end = session.finish()
        assertTrue("held ${end.holdMs}", end.holdMs in 4500..5200)
    }
}
