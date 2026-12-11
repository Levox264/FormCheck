package com.example.formcheck.engine

import kotlin.math.max

/** Small pure helpers for the camera screen, kept here so they can be unit tested. */
object ScreenText {

    /** The one-line instruction shown above the camera picture, or null when there is nothing to say. */
    fun status(s: SessionSnapshot, type: ExerciseType, cameraView: String, portrait: Boolean): String? {
        val view = if (cameraView == "front") "facing the camera" else "side on"
        return when {
            s.needsFloorCalibration -> "This exercise needs floor calibration, which isn't available yet."
            s.readiness == Readiness.NOT_VISIBLE ->
                "Fit your whole body in the picture, $view." + if (portrait) " Turn your phone sideways." else ""
            s.readiness == Readiness.WRONG_POSITION -> "Get into the start position, $view."
            s.readiness == Readiness.SETTING_UP -> "Hold still…"
            type == ExerciseType.REPS -> null
            s.holdPaused -> "Timer paused"
            s.holdRunning -> "Holding"
            else -> "Hold the position to start the timer."
        }
    }

    /** "advanced_tuck" -> "Advanced tuck" */
    fun label(id: String): String = id.replace('_', ' ').trim().replaceFirstChar { it.uppercase() }

    /** 65400 ms -> "1:05" */
    fun duration(ms: Long): String {
        val seconds = ms / 1000
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    /**
     * Where an image pixel lands in a view that shows the image scaled to fill it and centred
     * (PreviewView's FILL_CENTER). [mirror] is for the front camera, whose preview is flipped.
     */
    fun toView(
        x: Float, y: Float,
        imageWidth: Int, imageHeight: Int,
        viewWidth: Float, viewHeight: Float,
        mirror: Boolean,
    ): Pair<Float, Float> {
        val scale = max(viewWidth / imageWidth, viewHeight / imageHeight)
        val vx = (viewWidth - imageWidth * scale) / 2f + x * scale
        val vy = (viewHeight - imageHeight * scale) / 2f + y * scale
        return (if (mirror) viewWidth - vx else vx) to vy
    }
}
