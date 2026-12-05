package com.example.formcheck.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.longOrNull

class CriteriaException(message: String) : IllegalArgumentException(message)

/**
 * Turns criteria JSON into [ExerciseCriteria]. Strict on purpose: unknown keys, metric kinds,
 * point names and references all throw, so a typo in a file cannot silently disable a check.
 * No Android types, so it runs in plain JVM unit tests.
 */
object CriteriaLoader {

    fun parseDefaults(text: String): EngineDefaults {
        val root = parseObject(text, "_engine")
        root.checkKeys("_engine", "schemaVersion", "defaults")
        root.checkVersion("_engine")
        val d = root.obj("defaults", "_engine")
        val at = "_engine.defaults"
        d.checkKeys(at, "minVisibility", "ruleMinDurationMs", "setupHoldMs", "gateExitMs", "hysteresis", "smoothing")
        val h = d.obj("hysteresis", at)
        h.checkKeys("$at.hysteresis", "angleDeg", "ratio")
        val s = d.obj("smoothing", at)
        s.checkKeys("$at.smoothing", "method")
        return EngineDefaults(
            minVisibility = d.float("minVisibility", at),
            ruleMinDurationMs = d.long("ruleMinDurationMs", at),
            setupHoldMs = d.long("setupHoldMs", at),
            gateExitMs = d.long("gateExitMs", at),
            hysteresisAngleDeg = h.float("angleDeg", "$at.hysteresis"),
            hysteresisRatio = h.float("ratio", "$at.hysteresis"),
            smoothingMethod = s.string("method", "$at.smoothing"),
        )
    }

    fun parse(text: String, source: String = "criteria"): ExerciseCriteria {
        val root = parseObject(text, source)
        root.checkKeys(
            source, "schemaVersion", "id", "type", "camera", "sides", "landmarks", "metrics",
            "gates", "setup", "phases", "hold", "rules", "variants",
        )
        root.checkVersion(source)
        val base = build(root, null, source)
        val variants = root.obj("variants", source).mapValues { (name, element) ->
            val at = "$source.variants.$name"
            build(merge(root, element.asObject(at), at), name, at)
        }
        return ExerciseCriteria(base, variants)
    }

    // ---- variants: merge at JSON level, then validate the result like a base file ----

    private val REPLACED = listOf("camera", "sides", "landmarks", "gates", "setup", "phases", "hold")

    private fun merge(base: JsonObject, variant: JsonObject, at: String): JsonObject {
        variant.checkKeys(at, *REPLACED.toTypedArray(), "metrics", "overrideRules", "disableRules", "addRules")
        val out = base.toMutableMap()
        for (key in REPLACED) variant[key]?.let { out[key] = it }

        variant["metrics"]?.let {
            out["metrics"] = JsonObject(base.obj("metrics", at) + it.asObject("$at.metrics"))
        }

        var rules = base.array("rules", at).map { it.asObject("$at.rules") }
        val ids = rules.map { it.string("id", at) }.toSet()

        val overrides = variant["overrideRules"]?.asObject("$at.overrideRules") ?: JsonObject(emptyMap())
        val disabled = variant["disableRules"]?.asStrings("$at.disableRules") ?: emptyList()
        for (id in overrides.keys + disabled) {
            if (id !in ids) fail(at, "refers to unknown rule '$id'")
        }
        rules = rules.map { rule ->
            val change = overrides[rule.string("id", at)]?.asObject("$at.overrideRules") ?: return@map rule
            if ("id" in change) fail(at, "an override cannot change a rule id")
            // An explicit null removes the field.
            JsonObject((rule + change).filterValues { it !is JsonNull })
        }
        rules = rules.filter { it.string("id", at) !in disabled }
        val added = variant["addRules"]?.asArray("$at.addRules") ?: JsonArray(emptyList())
        out["rules"] = JsonArray(rules + added)
        return JsonObject(out)
    }

    // ---- building and validating one resolved exercise ----

    private fun build(o: JsonObject, variant: String?, at: String): Criteria {
        val type = o.enum<ExerciseType>("type", at)

        val camera = o.obj("camera", at).let {
            it.checkKeys("$at.camera", "view", "orientation", "framing")
            CameraSpec(it.string("view", at), it.string("orientation", at), it.string("framing", at))
        }

        val sides = o.obj("sides", at)
        // workingSide, frontLeg and upperArm are human-readable notes on how the side is chosen.
        sides.checkKeys("$at.sides", "mode", "workingSide", "frontLeg", "upperArm")
        val sidesMode = sides.enum<SidesMode>("mode", "$at.sides")

        val landmarks = o.getValue("landmarks", at).asStrings("$at.landmarks")
        landmarks.forEach { checkPoint(it, "$at.landmarks") }

        val metrics = o.obj("metrics", at).mapValues { (name, element) ->
            metric(element.asObject("$at.metrics.$name"), "$at.metrics.$name")
        }
        checkMetricReferences(metrics, at)

        fun conditions(parent: JsonObject, key: String, where: String): List<Condition> =
            parent.array(key, where).mapIndexed { i, element ->
                val w = "$where.$key[$i]"
                val c = element.asObject(w)
                c.checkKeys(w, "metric", "allowedMin", "allowedMax")
                condition(c, metrics, w)
            }

        val phases = if (type == ExerciseType.REPS) {
            if ("hold" in o) fail(at, "a reps exercise cannot have 'hold'")
            val p = o.obj("phases", at)
            val w = "$at.phases"
            p.checkKeys(w, "signal", "attemptBelow", "returnAbove", "minRepMs")
            RepPhases(
                p.string("signal", w), p.float("attemptBelow", w), p.float("returnAbove", w), p.long("minRepMs", w),
            ).also {
                if (it.signal !in metrics) fail(w, "unknown signal metric '${it.signal}'")
                if (it.attemptBelow >= it.returnAbove) fail(w, "attemptBelow must be less than returnAbove")
            }
        } else null

        val hold = if (type == ExerciseType.HOLD) {
            if ("phases" in o) fail(at, "a hold exercise cannot have 'phases'")
            val h = o.obj("hold", at)
            val w = "$at.hold"
            h.checkKeys(w, "conditions", "enterMs", "exitMs")
            HoldSpec(conditions(h, "conditions", w), h.long("enterMs", w), h.long("exitMs", w))
        } else null

        val rules = o.array("rules", at).mapIndexed { i, element ->
            val w = "$at.rules[$i]"
            val r = element.asObject(w)
            r.checkKeys(w, "id", "metric", "allowedMin", "allowedMax", "evaluate", "severity", "cue", "minDurationMs")
            Rule(
                id = r.string("id", w),
                condition = condition(r, metrics, w),
                evaluate = r.enum<Evaluate>("evaluate", w),
                severity = r.enum<Severity>("severity", w),
                cue = r.string("cue", w),
                minDurationMs = if ("minDurationMs" in r) r.long("minDurationMs", w) else null,
            ).also {
                if (type == ExerciseType.HOLD && it.evaluate != Evaluate.FRAME) {
                    fail(w, "a hold exercise only supports 'frame' rules")
                }
            }
        }
        rules.groupBy { it.id }.filterValues { it.size > 1 }.keys.firstOrNull()?.let {
            fail(at, "duplicate rule id '$it'")
        }

        return Criteria(
            o.string("id", at), variant, type, camera, sidesMode, landmarks, metrics,
            conditions(o, "gates", at), conditions(o, "setup", at), phases, hold, rules,
        )
    }

    private fun condition(o: JsonObject, metrics: Map<String, MetricSpec>, at: String): Condition {
        val name = o.string("metric", at)
        if (name !in metrics) fail(at, "unknown metric '$name'")
        val min = if ("allowedMin" in o) o.float("allowedMin", at) else null
        val max = if ("allowedMax" in o) o.float("allowedMax", at) else null
        if (min == null && max == null) fail(at, "needs allowedMin or allowedMax")
        if (min != null && max != null && min > max) fail(at, "allowedMin is greater than allowedMax")
        return Condition(name, min, max)
    }

    private fun metric(o: JsonObject, at: String): MetricSpec {
        fun keys(vararg k: String) = o.checkKeys(at, "kind", *k)
        fun points(key: String, count: Int): List<String> {
            val list = o.getValue(key, at).asStrings("$at.$key")
            if (list.size != count) fail(at, "'$key' needs $count points")
            list.forEach { checkPoint(it, at) }
            return list
        }
        fun length() = when (val v = o.string("normalizeBy", at)) {
            "torsoLength" -> BodyLength.TORSO
            "armLength" -> BodyLength.ARM
            "upperArmLength" -> BodyLength.UPPER_ARM
            "legLength" -> BodyLength.LEG
            "footLength" -> BodyLength.FOOT
            "shoulderWidth" -> BodyLength.SHOULDER_WIDTH
            else -> fail(at, "unknown body length '$v'")
        }
        return when (val kind = o.string("kind", at)) {
            "angle" -> {
                keys("points")
                val p = points("points", 3)
                MetricSpec.Angle(p[0], p[1], p[2])
            }
            "tilt" -> {
                keys("points", "reference")
                val p = points("points", 2)
                MetricSpec.Tilt(p[0], p[1], o.enum<TiltReference>("reference", at))
            }
            "lineOffset" -> {
                keys("point", "line", "positive", "normalizeBy")
                val point = o.string("point", at).also { checkPoint(it, at) }
                val line = points("line", 2)
                MetricSpec.LineOffset(point, line[0], line[1], o.enum<LineSign>("positive", at), length())
            }
            "offset" -> {
                keys("points", "axis", "normalizeBy", "relativeToSetup")
                val p = points("points", 2)
                val relative = if ("relativeToSetup" in o) o.boolean("relativeToSetup", at) else false
                MetricSpec.Offset(p[0], p[1], o.enum<OffsetAxis>("axis", at), length(), relative)
            }
            "distance" -> {
                keys("points", "normalizeBy")
                val p = points("points", 2)
                MetricSpec.Distance(p[0], p[1], length())
            }
            "widthRatio" -> {
                keys("points", "over")
                val p = points("points", 2)
                val over = points("over", 2)
                MetricSpec.WidthRatio(p[0], p[1], over[0], over[1])
            }
            "min", "max" -> {
                keys("of")
                val of = o.getValue("of", at).asStrings("$at.of")
                if (of.isEmpty()) fail(at, "'of' is empty")
                MetricSpec.Combined(if (kind == "min") Combine.MIN else Combine.MAX, of)
            }
            "range" -> {
                keys("of", "windowMs")
                MetricSpec.Range(o.string("of", at), o.long("windowMs", at))
            }
            else -> fail(at, "unknown metric kind '$kind'")
        }
    }

    /** min / max / range metrics must point at existing metrics and must not form a loop. */
    private fun checkMetricReferences(metrics: Map<String, MetricSpec>, at: String) {
        fun visit(name: String, path: List<String>) {
            val spec = metrics[name] ?: fail(at, "unknown metric '$name' used by '${path.last()}'")
            if (name in path) fail(at, "metrics refer to each other in a loop: ${path + name}")
            val next = when (spec) {
                is MetricSpec.Combined -> spec.of
                is MetricSpec.Range -> listOf(spec.of)
                else -> emptyList()
            }
            next.forEach { visit(it, path + name) }
        }
        metrics.keys.forEach { visit(it, emptyList()) }
    }

    private val BASE_POINTS = setOf(
        "shoulder", "elbow", "wrist", "hip", "knee", "ankle", "heel", "toe", "ear", "nose", "mouth",
    )
    private val PREFIXES = listOf("left_", "right_", "mid_", "working_", "extended_", "front_", "rear_", "upper_", "lower_")

    private fun checkPoint(name: String, at: String) {
        if (name == "bar" || name == "floor") return
        val prefix = PREFIXES.firstOrNull { name.startsWith(it) }.orEmpty()
        if (name.removePrefix(prefix) !in BASE_POINTS) fail(at, "unknown point '$name'")
    }

    // ---- small JSON helpers ----

    private fun fail(at: String, message: String): Nothing = throw CriteriaException("$at: $message")

    private fun parseObject(text: String, at: String): JsonObject {
        val element = try {
            Json.parseToJsonElement(text)
        } catch (e: IllegalArgumentException) {
            fail(at, "not valid JSON: ${e.message}")
        }
        return element.asObject(at)
    }

    private fun JsonElement.asObject(at: String) = this as? JsonObject ?: fail(at, "expected an object")
    private fun JsonElement.asArray(at: String) = this as? JsonArray ?: fail(at, "expected a list")
    private fun JsonElement.asStrings(at: String) = asArray(at).map {
        (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: fail(at, "expected text values")
    }

    private fun JsonObject.getValue(key: String, at: String) = this[key] ?: fail(at, "missing '$key'")
    private fun JsonObject.obj(key: String, at: String) = getValue(key, at).asObject("$at.$key")
    private fun JsonObject.array(key: String, at: String) = getValue(key, at).asArray("$at.$key")

    private fun JsonObject.primitive(key: String, at: String) =
        getValue(key, at) as? JsonPrimitive ?: fail(at, "'$key' must be a single value")

    private fun JsonObject.string(key: String, at: String): String =
        primitive(key, at).takeIf { it.isString }?.content ?: fail(at, "'$key' must be text")

    private fun JsonObject.float(key: String, at: String): Float =
        primitive(key, at).takeUnless { it.isString }?.floatOrNull ?: fail(at, "'$key' must be a number")

    private fun JsonObject.long(key: String, at: String): Long =
        primitive(key, at).takeUnless { it.isString }?.longOrNull ?: fail(at, "'$key' must be a whole number")

    private fun JsonObject.boolean(key: String, at: String): Boolean =
        primitive(key, at).takeUnless { it.isString }?.booleanOrNull ?: fail(at, "'$key' must be true or false")

    /** Matches JSON spellings such as "repMin" or "front_rear" to REP_MIN / FRONT_REAR. */
    private inline fun <reified T : Enum<T>> JsonObject.enum(key: String, at: String): T {
        val raw = string(key, at)
        val wanted = raw.replace(Regex("([a-z])([A-Z])"), "$1_$2").uppercase()
        return enumValues<T>().firstOrNull { it.name == wanted } ?: fail(at, "unknown $key '$raw'")
    }

    private fun JsonObject.checkKeys(at: String, vararg allowed: String) {
        val unknown = keys - allowed.toSet()
        if (unknown.isNotEmpty()) fail(at, "unknown keys $unknown")
    }

    private fun JsonObject.checkVersion(at: String) {
        if (long("schemaVersion", at) != 2L) fail(at, "unsupported schemaVersion")
    }
}
