package com.example.formcheck.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTextTest {
    private fun snapshot(r: Readiness, running: Boolean = false, paused: Boolean = false) =
        SessionSnapshot(r, false, 0, 0, 0, 0, running, paused, null)

    @Test fun labelsVariants() {
        assertEquals("Advanced tuck", ScreenText.label("advanced_tuck"))
    }

    @Test fun formatsDurations() {
        assertEquals("0:00", ScreenText.duration(999))
        assertEquals("1:05", ScreenText.duration(65_400))
    }

    @Test fun statusFollowsReadiness() {
        assertTrue(ScreenText.status(snapshot(Readiness.NOT_VISIBLE), ExerciseType.REPS, "side", true)!!.contains("sideways"))
        assertNull(ScreenText.status(snapshot(Readiness.READY), ExerciseType.REPS, "side", false))
        assertEquals("Timer paused", ScreenText.status(snapshot(Readiness.READY, true, true), ExerciseType.HOLD, "side", false))
    }

    @Test fun mapsImagePointsIntoACroppedView() {
        // 480x640 image filling a 480x960 view: scaled 1.5x, 120 px cut off each side
        assertEquals(-120f to 0f, ScreenText.toView(0f, 0f, 480, 640, 480f, 960f, false))
        assertEquals(240f to 480f, ScreenText.toView(240f, 320f, 480, 640, 480f, 960f, true))
        assertEquals(600f to 0f, ScreenText.toView(0f, 0f, 480, 640, 480f, 960f, true))
    }
}
