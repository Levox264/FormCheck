package com.example.formcheck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class CriteriaLoaderTest {
    // Gradle runs unit tests with the app module as the working directory.
    private val dir = File("src/main/assets/criteria")

    private fun text(name: String) = File(dir, "$name.json").readText()
    private fun load(name: String) = CriteriaLoader.parse(text(name), name)

    private val files get() = dir.listFiles { f -> f.extension == "json" && !f.name.startsWith("_") }!!
        .map { it.nameWithoutExtension }.sorted()

    private fun assertRejected(json: String, expected: String) {
        try {
            CriteriaLoader.parse(json, "test")
            fail("Expected rejection mentioning '$expected'")
        } catch (e: CriteriaException) {
            assertTrue(e.message, e.message!!.contains(expected))
        }
    }

    /** push-up with one exact piece of text swapped; fails if the text is no longer there. */
    private fun broken(old: String, new: String): String {
        val original = text("pushup")
        assertTrue("fixture text missing: $old", old in original)
        return original.replaceFirst(old, new)
    }

    @Test fun loadsAllFourteenFilesAndEveryVariant() {
        val all = files.map(::load)
        assertEquals(14, all.size)
        assertEquals(36, all.sumOf { it.variants.size })
        assertEquals(14, all.map { it.id }.toSet().size)
        assertEquals(5, all.count { it.base.type == ExerciseType.HOLD })
    }

    @Test fun idsShareTheNamesAlreadyUsedByTheApp() {
        val ids = files.map { load(it).id }
        assertTrue(ids.containsAll(listOf("pushup", "pullup", "dip", "squat", "bulgarian_split_squat")))
    }

    @Test fun loadsEngineDefaults() {
        val d = CriteriaLoader.parseDefaults(text("_engine"))
        assertEquals(0.5f, d.minVisibility, 0f)
        assertEquals(300L, d.ruleMinDurationMs)
    }

    @Test fun readsPushUpValues() {
        val c = load("pushup").resolve()
        assertEquals(RepPhases("elbowAngle", 130f, 140f, 600), c.phases)
        assertNull(c.hold)
        val depth = c.rules.single { it.id == "insufficient_depth" }
        assertEquals(Evaluate.REP_MIN, depth.evaluate)
        assertEquals(95f, depth.condition.allowedMax!!, 0f)
    }

    @Test fun variantOverridesOneRuleAndLeavesBaseAlone() {
        val pushup = load("pushup")
        fun depth(v: String?) = pushup.resolve(v).rules.single { it.id == "insufficient_depth" }.condition.allowedMax
        assertEquals(105f, depth("wide")!!, 0f)
        assertEquals(95f, depth(null)!!, 0f)
    }

    @Test fun variantNullRemovesALimitAndDisablesRules() {
        val tuck = load("hs").resolve("tuck")
        val knees = tuck.rules.single { it.id == "bent_knees" }.condition
        assertNull(knees.allowedMin)
        assertEquals(110f, knees.allowedMax!!, 0f)
        assertTrue(tuck.rules.none { it.id == "banana_back" })
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownVariantThrows() {
        load("pushup").resolve("nope")
    }

    @Test fun rejectsUnknownMetric() =
        assertRejected(broken("\"signal\": \"elbowAngle\"", "\"signal\": \"elbowAngel\""), "elbowAngel")

    @Test fun rejectsUnknownMetricKind() =
        assertRejected(broken("\"kind\": \"tilt\"", "\"kind\": \"lean\""), "unknown metric kind")

    @Test fun rejectsUnknownPoint() =
        assertRejected(broken("\"wrist\"", "\"wirst\""), "unknown point")

    @Test fun rejectsMisspelledKey() =
        assertRejected(broken("\"allowedMax\"", "\"alowedMax\""), "unknown keys")

    @Test fun rejectsOverrideOfUnknownRule() =
        assertRejected(broken("\"overrideRules\": {", "\"disableRules\": [\"ghost\"], \"overrideRules\": {"), "ghost")

    @Test fun rejectsInvalidJson() = assertRejected("{ not json", "test")
}
