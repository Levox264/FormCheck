package com.example.formcheck.engine

import com.example.formcheck.ExerciseRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    private fun lm(x: Float, y: Float, z: Float = 0f) = Landmark(x, y, z, 1f)

    @Test fun rightAngle() {
        assertEquals(90f, Geometry.interiorAngleDeg(lm(1f, 0f), lm(0f, 0f), lm(0f, 1f))!!, 0.01f)
    }

    @Test fun straightLine() {
        assertEquals(180f, Geometry.interiorAngleDeg(lm(-1f, 0f), lm(0f, 0f), lm(1f, 0f))!!, 0.01f)
    }

    @Test fun usesZ() {
        assertEquals(90f, Geometry.interiorAngleDeg(lm(1f, 0f, 0f), lm(0f, 0f, 0f), lm(0f, 0f, 1f))!!, 0.01f)
    }

    @Test fun degenerateReturnsNull() {
        assertNull(Geometry.interiorAngleDeg(lm(0f, 0f), lm(0f, 0f), lm(1f, 1f)))
    }
}

class ExerciseRepositoryTest {
    @Test fun idsAreUnique() {
        val ids = ExerciseRepository.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun menuMatchesTheCriteriaFiles() {
        assertEquals(CriteriaCatalog.files.keys, ExerciseRepository.all.map { it.id }.toSet())
        assertEquals(14, ExerciseRepository.all.size)
    }

    @Test fun releasedExercisesAreInTheMenu() {
        for (id in CriteriaCatalog.released) assertNotNull(id, ExerciseRepository.find(id))
    }

    @Test fun removedExercisesStillHaveANameAndNoCrash() {
        assertEquals(null, ExerciseRepository.find("seated_calf_raise"))
        assertEquals(null, ExerciseRepository.find(null))
        assertEquals("Seated calf raise", ExerciseRepository.nameOf("seated_calf_raise"))
        assertEquals("Push-up", ExerciseRepository.nameOf("pushup"))
        assertEquals(ExerciseRepository.all.first().id, ExerciseRepository.fallback().id)
    }
}
