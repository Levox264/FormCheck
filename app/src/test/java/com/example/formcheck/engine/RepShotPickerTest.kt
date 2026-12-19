package com.example.formcheck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepShotPickerTest {
    private val pushup = TestCriteria.load("pushup")

    /** Drives a push-up at 10 frames per second. Pictures are strings: "<frame>#<number taken>". */
    private class Run(criteria: Criteria) {
        val engine = RepEngine(criteria, TestCriteria.defaults)
        val taken = mutableListOf<String>()
        val recycled = mutableListOf<String>()
        val kept = mutableListOf<Pair<Int, String>>()
        private val elbow = mutableMapOf<String, Float>()
        private val line = mutableMapOf<String, Float>()
        private val picker = RepShotPicker<String>(criteria) { recycled += it }
        private var time = 0L
        private var frames = 0

        fun elbowOf(picture: String) = elbow.getValue(picture.substringBefore('#'))
        fun lineOf(picture: String) = line.getValue(picture.substringBefore('#'))

        fun frame(elbowDeg: Float, bodyLine: Float = 0f) {
            engine.update(
                mapOf(
                    "elbowAngle" to elbowDeg, "bodyLine" to bodyLine, "hipAngle" to 175f, "bodyTilt" to 12f,
                    "shoulderHeight" to if (elbowDeg > 150f) 0.9f else 0.5f,
                ),
                time,
            )
            time += 100
            val id = "f${frames++}"
            elbow[id] = elbowDeg
            line[id] = bodyLine
            picker.onFrame(engine) { "$id#${taken.size}".also { taken += it } }?.let { kept += it.repNumber to it.shot }
        }

        fun setUp() = repeat(8) { frame(170f) }

        fun rep(bottom: Float, top: Float = 170f, bodyLine: Float = 0f) {
            for (a in listOf(150f, 125f, 110f)) frame(maxOf(a, bottom), bodyLine)
            repeat(4) { frame(bottom, bodyLine) }
            for (a in listOf(110f, 125f)) frame(maxOf(a, bottom), bodyLine)
            repeat(3) { frame(top) }
        }

        fun end() {
            engine.finish()
            picker.onFinish(engine)?.let { kept += it.repNumber to it.shot }
        }

        /** Every picture that was taken has to be either kept or given back. */
        fun assertNothingLeaks() =
            assertEquals(taken.sorted(), (recycled + kept.map { it.second }).sorted())
    }

    private fun run(block: Run.() -> Unit) = Run(pushup).apply { setUp(); block(); end() }

    @Test fun cleanRepsLeaveNoPictures() {
        val r = run { rep(85f); rep(85f) }
        assertEquals(2, r.engine.outcomes.size)
        assertTrue(r.engine.outcomes.all { it.clean })
        assertTrue(r.kept.isEmpty())
        assertTrue(r.taken.isNotEmpty())
        r.assertNothingLeaks()
    }

    @Test fun aShallowRepKeepsItsBottomFrame() {
        val r = run { rep(115f) }
        val (number, picture) = r.kept.single()
        assertEquals(1, number)
        assertEquals(115f, r.elbowOf(picture))
        r.assertNothingLeaks()
    }

    @Test fun aSaggingRepKeepsAFrameWhereTheHipsSag() {
        val r = run { rep(85f, bodyLine = 0.2f) }
        assertEquals(listOf("Lift your hips"), r.engine.outcomes.single().issues)
        assertEquals(0.2f, r.lineOf(r.kept.single().second))
        r.assertNothingLeaks()
    }

    @Test fun aMissingLockoutKeepsTheTopOfTheReturn() {
        val r = run { rep(85f, top = 148f) }
        assertEquals(listOf("Straighten your arms at the top"), r.engine.outcomes.single().issues)
        assertEquals(148f, r.elbowOf(r.kept.single().second))
        r.assertNothingLeaks()
    }

    @Test fun onlyTheBadRepOfASetKeepsAPicture() {
        val r = run { rep(85f); rep(115f); rep(85f) }
        assertEquals(3, r.engine.outcomes.size)
        assertEquals(listOf(2), r.kept.map { it.first })
        assertEquals(115f, r.elbowOf(r.kept.single().second))
        r.assertNothingLeaks()
    }

    @Test fun aDroppedAttemptLeavesNoPictures() {
        val r = run { frame(100f); frame(170f) }
        assertTrue(r.engine.outcomes.isEmpty())
        assertTrue(r.kept.isEmpty())
        r.assertNothingLeaks()
    }

    @Test fun theLastRepIsPictureOnlyWhenTheSetEnds() {
        val r = Run(pushup).apply { setUp(); rep(115f) }
        assertTrue(r.kept.isEmpty())
        r.end()
        assertEquals(1, r.kept.single().first)
        r.assertNothingLeaks()
    }
}
