package com.example.formcheck

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import com.example.formcheck.engine.BodyLength
import com.example.formcheck.engine.BodyPoints
import com.example.formcheck.engine.IdealPose
import com.example.formcheck.engine.Landmark
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/** The current camera frame, taken lazily so no picture is made for frames that are not kept. */
class FrameSource(val bitmap: () -> Bitmap, val mirror: Boolean)

/**
 * Everything kept of one camera frame until its rep is judged: a small copy of the picture and
 * the numbers needed to work out where the joints should have been. [landmarks] are the
 * unsmoothed detections of this very frame, in pixels of the original picture.
 */
class FrameCapture(
    val picture: Bitmap,
    /** How much smaller [picture] is than the camera frame. */
    val scale: Float,
    val mirror: Boolean,
    val landmarks: List<Landmark>,
    val points: BodyPoints,
    val lengths: Map<BodyLength, Float>,
    val values: Map<String, Float>,
) {
    fun recycle() = picture.recycle()
}

/** Turns a captured frame into the picture that is kept for a bad rep. */
object RepShotRenderer {
    private const val MAX_SIDE = 720
    private const val MIN_VISIBILITY = 0.5f
    private val RED = Color.rgb(229, 72, 77)
    private val GREEN = Color.rgb(48, 209, 88)

    /** Landmark pairs that make up the drawn skeleton; the same lines as the camera screen. */
    private val BONES = listOf(
        11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
        11 to 23, 12 to 24, 23 to 24,
        23 to 25, 25 to 27, 24 to 26, 26 to 28,
        27 to 29, 29 to 31, 27 to 31, 28 to 30, 30 to 32, 28 to 32,
    )

    /** A new, scaled-down copy of [source] and the scale used. Never modifies or keeps [source]. */
    fun scaledCopy(source: Bitmap): Pair<Bitmap, Float>? = try {
        val scale = minOf(1f, MAX_SIDE / max(source.width, source.height).toFloat())
        val width = max(1, (source.width * scale).roundToInt())
        val height = max(1, (source.height * scale).roundToInt())
        val copy = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(copy).drawBitmap(
            source, Rect(0, 0, source.width, source.height), Rect(0, 0, width, height),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        copy to scale
    } catch (e: OutOfMemoryError) {
        Log.w("RepShots", "Could not make a picture of the rep", e)
        null
    }

    /**
     * Draws what you did (red skeleton) and, when [ideal] is given, where the joints should have
     * been (green), then flips the picture like the preview when it was mirrored. Takes over
     * [capture]'s picture; the returned bitmap is the one to keep.
     */
    fun compose(capture: FrameCapture, ideal: IdealPose?): Bitmap {
        val canvas = Canvas(capture.picture)
        val density = capture.picture.width / 360f
        drawSkeleton(canvas, capture.landmarks, capture.scale, density)
        if (ideal != null) drawIdeal(canvas, ideal, capture.scale, density)
        val result = if (capture.mirror) {
            val flipped = Bitmap.createBitmap(
                capture.picture, 0, 0, capture.picture.width, capture.picture.height,
                Matrix().apply { preScale(-1f, 1f) }, false,
            )
            if (flipped !== capture.picture) capture.picture.recycle()
            flipped
        } else capture.picture
        // The legend is drawn last so that the flip does not mirror its text.
        if (ideal != null) drawLegend(Canvas(result), density)
        return result
    }

    private fun drawSkeleton(canvas: Canvas, landmarks: List<Landmark>, scale: Float, density: Float) {
        if (landmarks.isEmpty()) return
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = RED
            strokeWidth = 2.5f * density
            strokeCap = Paint.Cap.ROUND
        }
        val joint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        fun at(index: Int) = landmarks.getOrNull(index)?.takeIf { it.visibility >= MIN_VISIBILITY }
        for ((from, to) in BONES) {
            val a = at(from) ?: continue
            val b = at(to) ?: continue
            canvas.drawLine(a.x * scale, a.y * scale, b.x * scale, b.y * scale, line)
        }
        for (index in BONES.flatMap { listOf(it.first, it.second) }.distinct()) {
            val p = at(index) ?: continue
            canvas.drawCircle(p.x * scale, p.y * scale, 3f * density, joint)
        }
    }

    private fun drawIdeal(canvas: Canvas, ideal: IdealPose, scale: Float, density: Float) {
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GREEN
            strokeWidth = 3.5f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        for (polyline in ideal.lines) {
            val path = android.graphics.Path()
            polyline.forEachIndexed { i, p ->
                if (i == 0) path.moveTo(p.x * scale, p.y * scale) else path.lineTo(p.x * scale, p.y * scale)
            }
            canvas.drawPath(path, line)
        }
        // From where each joint was to where it should be.
        val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GREEN
            strokeWidth = 2f * density
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
        }
        for (move in ideal.moves) {
            canvas.drawLine(move.actual.x * scale, move.actual.y * scale, move.ideal.x * scale, move.ideal.y * scale, guide)
            canvas.drawCircle(move.ideal.x * scale, move.ideal.y * scale, 6f * density, dot)
            canvas.drawCircle(move.ideal.x * scale, move.ideal.y * scale, 6f * density, ring)
        }
    }

    private fun drawLegend(canvas: Canvas, density: Float) {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f * density
            setShadowLayer(3f * density, 0f, 0f, Color.BLACK)
        }
        val swatch = Paint(Paint.ANTI_ALIAS_FLAG)
        var y = 18f * density
        for ((color, label) in listOf(RED to "You", GREEN to "Target")) {
            swatch.color = color
            canvas.drawCircle(14f * density, y - 4f * density, 4.5f * density, swatch)
            canvas.drawText(label, 24f * density, y, text)
            y += 18f * density
        }
    }
}

/**
 * Where the pictures of bad reps live: app-private cache, so only this app can read them. They
 * are deleted when the next set starts and when the summary is closed.
 */
class RepShotStore(private val dir: File) {
    private val executor = Executors.newSingleThreadExecutor()

    /**
     * Draws [ideal] on the captured frame and saves it, in the background; the capture's picture is
     * recycled afterwards. Returns the file path, or null if it could not be queued.
     */
    fun save(capture: FrameCapture, ideal: IdealPose?, repNumber: Int): String? {
        dir.mkdirs()
        val file = File(dir, "rep_$repNumber.jpg")
        return try {
            executor.execute {
                var finished: Bitmap? = null
                try {
                    finished = RepShotRenderer.compose(capture, ideal)
                    FileOutputStream(file).use { finished.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                } catch (e: Exception) {
                    Log.w("RepShots", "Could not save the picture of rep $repNumber", e)
                    file.delete()
                } finally {
                    finished?.recycle()
                    if (finished !== capture.picture) capture.recycle()
                }
            }
            file.absolutePath
        } catch (e: RejectedExecutionException) {
            capture.recycle()
            null
        }
    }

    /** Waits until everything queued is on disk. Call once, when the set ends; no more saves after it. */
    fun flush() {
        executor.shutdown()
        executor.awaitTermination(3, TimeUnit.SECONDS)
    }

    companion object {
        private fun directory(context: Context) = File(context.cacheDir, "rep_shots")

        fun forSet(context: Context) = RepShotStore(directory(context))

        /** Deletes every saved picture. */
        fun clear(context: Context) {
            directory(context).listFiles()?.forEach { it.delete() }
        }
    }
}
