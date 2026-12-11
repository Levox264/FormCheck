package com.example.formcheck

import android.content.Context
import android.content.pm.ApplicationInfo
import com.example.formcheck.engine.CriteriaCatalog
import com.example.formcheck.engine.CriteriaLoader
import com.example.formcheck.engine.EngineDefaults
import com.example.formcheck.engine.ExerciseCriteria

/**
 * Which exercises run on the criteria engine. Released ones (CriteriaCatalog.released) do so in
 * every build; the rest only in debug builds, until they have passed their own clips. In normal
 * builds the exercises that used to exist keep the old counter, and new ones stay hidden.
 */
object CriteriaExercises {
    fun supports(id: String) = id in CriteriaCatalog.files

    private fun debuggable(context: Context) =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** True when this exercise should run on the new engine in this build. */
    fun active(context: Context, id: String) =
        supports(id) && (id in CriteriaCatalog.released || debuggable(context))

    /** True when the exercise belongs in the menu of this build. */
    fun visible(context: Context, id: String) =
        id !in CriteriaCatalog.newOnly || active(context, id)

    fun loadAll(context: Context, id: String): Pair<ExerciseCriteria, EngineDefaults> {
        fun read(name: String) =
            context.assets.open("criteria/$name.json").bufferedReader().use { it.readText() }
        val name = CriteriaCatalog.files.getValue(id)
        return CriteriaLoader.parse(read(name), name) to CriteriaLoader.parseDefaults(read("_engine"))
    }
}
