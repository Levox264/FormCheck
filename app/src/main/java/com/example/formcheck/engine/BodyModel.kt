package com.example.formcheck.engine

/**
 * Body segment lengths in pixels, used to normalise distances. They are the median of recent
 * frames until [frozen] is set (when setup passes), so they do not change during a set.
 * Limbs are summed segment by segment, so a bent arm or leg still measures correctly.
 */
class BodyModel(private val window: Int = 30) {
    private val samples = BodyLength.entries.associateWith { ArrayDeque<Float>() }
    var frozen = false

    fun observe(points: BodyPoints, mode: SidesMode) {
        fun length(vararg names: String): Float? {
            var total = 0f
            for (i in 0 until names.size - 1) {
                val a = points.get(names[i]) ?: return null
                val b = points.get(names[i + 1]) ?: return null
                total += BodyPoints.distance(a, b)
            }
            return total
        }
        // Files that name sides by role have no meaningful unprefixed limb, so measure both.
        fun limb(vararg names: String): Float? = when (mode) {
            SidesMode.WORKING, SidesMode.UPPER_LOWER -> listOfNotNull(
                length(*names.map { "left_$it" }.toTypedArray()),
                length(*names.map { "right_$it" }.toTypedArray()),
            ).maxOrNull()
            SidesMode.FRONT_REAR -> length(*names.map { if (it == "shoulder") it else "front_$it" }.toTypedArray())
            else -> length(*names)
        }
        add(BodyLength.TORSO, if (mode == SidesMode.FRONT_REAR) length("shoulder", "front_hip") else length("shoulder", "hip"))
        add(BodyLength.ARM, limb("shoulder", "elbow", "wrist"))
        add(BodyLength.UPPER_ARM, limb("shoulder", "elbow"))
        add(BodyLength.LEG, limb("hip", "knee", "ankle"))
        add(BodyLength.FOOT, limb("heel", "toe"))
        add(BodyLength.SHOULDER_WIDTH, length("left_shoulder", "right_shoulder"))
    }

    fun get(length: BodyLength): Float? {
        val values = samples.getValue(length)
        if (values.isEmpty()) return null
        return values.sorted()[values.size / 2].takeIf { it > 1e-3f }
    }

    fun reset() {
        samples.values.forEach { it.clear() }
        frozen = false
    }

    private fun add(key: BodyLength, value: Float?) {
        val values = samples.getValue(key)
        // A length that has never been measured is still accepted after freezing.
        if (value == null || (frozen && values.isNotEmpty())) return
        values.addLast(value)
        if (values.size > window) values.removeFirst()
    }
}
