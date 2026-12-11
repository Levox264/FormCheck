package com.example.formcheck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorCalibratorTest {
    private fun feet(y: Float, visible: Boolean = true) =
        MutableList(33) { Landmark(0f, 0f, 0f, 0f) }.also {
            for (i in 27..32) it[i] = Landmark(100f, y - (if (i < 29) 10 else 0), 0f, if (visible) 1f else 0f)
        }

    @Test fun findsTheFloorAfterStandingStill() {
        val c = FloorCalibrator()
        for (i in 0..20) c.update(feet(900f + (i % 3)), i * 100L, 1000)
        assertEquals(901f, c.floorY!!, 1.5f)
    }

    @Test fun movingRestartsTheWait() {
        val c = FloorCalibrator()
        for (i in 0..10) c.update(feet(900f), i * 100L, 1000)
        c.update(feet(800f), 1100, 1000)
        assertNull(c.floorY)
        assertTrue(c.progress < 0.1f)
    }

    @Test fun hiddenFeetNeverCalibrate() {
        val c = FloorCalibrator()
        for (i in 0..40) c.update(feet(900f, visible = false), i * 100L, 1000)
        assertNull(c.floorY)
        assertFalse(c.progress > 0f)
    }

    @Test fun whichExercisesNeedTheFloor() {
        assertTrue(TestCriteria.load("pullup").requiresFloor())
        assertFalse(TestCriteria.load("pushup").requiresFloor())
    }

    @Test fun everyCatalogFileLoadsWithItsOwnIdAndAllVariants() {
        for ((id, file) in CriteriaCatalog.files) {
            val all = CriteriaLoader.parse(java.io.File("src/main/assets/criteria/$file.json").readText(), file)
            assertEquals(id, all.id)
            assertNotNull(all.resolve(null))
            all.variants.keys.forEach { assertEquals(id, all.resolve(it).id) }
        }
        assertEquals(14, CriteriaCatalog.files.size)
    }
}
