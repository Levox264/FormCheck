package com.example.formcheck

import android.content.Context
import android.content.pm.ApplicationInfo
import com.example.formcheck.engine.CriteriaCatalog
import com.example.formcheck.engine.CriteriaLoader
import com.example.formcheck.engine.EngineDefaults
import com.example.formcheck.engine.ExerciseCriteria

/**
 * Every exercise runs on the criteria engine. Released ones (CriteriaCatalog.released) are in the
 * menu of every build; the others only in debug builds, until each has passed its own clips.
 */
object CriteriaExercises {
    private fun debuggable(context: Context) =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** True when the exercise belongs in the menu of this build. */
    fun visible(context: Context, id: String) =
        id in CriteriaCatalog.files && (id in CriteriaCatalog.released || debuggable(context))

    fun menu(context: Context): List<ExerciseDefinition> =
        ExerciseRepository.all.filter { visible(context, it.id) }

    /** The exercise for [id], or the first one in the menu when it is unknown or hidden. */
    fun resolve(context: Context, id: String?): ExerciseDefinition =
        ExerciseRepository.find(id)?.takeIf { visible(context, it.id) } ?: menu(context).first()

    fun loadAll(context: Context, id: String): Pair<ExerciseCriteria, EngineDefaults> {
        fun read(name: String) =
            context.assets.open("criteria/$name.json").bufferedReader().use { it.readText() }
        val name = CriteriaCatalog.files.getValue(id)
        return CriteriaLoader.parse(read(name), name) to CriteriaLoader.parseDefaults(read("_engine"))
    }
}
