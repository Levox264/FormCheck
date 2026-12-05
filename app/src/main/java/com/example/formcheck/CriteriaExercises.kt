package com.example.formcheck

import android.content.Context
import com.example.formcheck.engine.Criteria
import com.example.formcheck.engine.CriteriaLoader
import com.example.formcheck.engine.EngineDefaults

/**
 * The exercises that already run on the new criteria engine. Everything else still uses the old
 * RepCounter until it has been tested (plan step 9).
 */
object CriteriaExercises {
    private val files = mapOf("pushup" to "pushup", "plank" to "plank")

    fun supports(id: String) = id in files

    fun load(context: Context, id: String): Pair<Criteria, EngineDefaults> {
        fun read(name: String) =
            context.assets.open("criteria/$name.json").bufferedReader().use { it.readText() }
        val name = files.getValue(id)
        return CriteriaLoader.parse(read(name), name).resolve() to CriteriaLoader.parseDefaults(read("_engine"))
    }
}
