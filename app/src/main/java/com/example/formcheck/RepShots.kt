package com.example.formcheck

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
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

/** Turns a camera frame into the small picture that is kept for a bad rep. */
object RepShotRenderer {
    private const val MAX_SIDE = 720
    private const val MIN_VISIBILITY = 0.5f

    /** Landmark pairs that make up the drawn skeleton; the same lines as the camera screen. */
    private val BONES = listOf(
        11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
        11 to 23, 12 to 24, 23 to 24,
        23 to 25, 25 to 27, 24 to 26, 26 to 28,
        27 to 29, 29 to 31, 27 to 31, 28 to 30, 30 to 32, 28 to 32,
    )

    /**
     * A new, scaled-down copy of [source] with the skeleton drawn on it, flipped like the preview
     * when [mirror] is set. [landmarks] are in pixels of [source]. Never modifies or keeps [source].
     */
    fun render(source: Bitmap, landmarks: List<Landmark>, mirror: Boolean): Bitmap? = try {
        val scale = minOf(1f, MAX_SIDE / max(source.width, source.height).toFloat())
        val width = max(1, (source.width * scale).roundToInt())
        val height = max(1, (source.height * scale).roundToInt())
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        canvas.drawBitmap(
            source, Rect(0, 0, source.width, source.height), Rect(0, 0, width, height),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        drawSkeleton(canvas, landmarks, scale)
        if (mirror) {
            val flipped = Bitmap.createBitmap(
                picture, 0, 0, width, height, Matrix().apply { preScale(-1f, 1f) }, false,
            )
            if (flipped !== picture) picture.recycle()
            flipped
        } else picture
    } catch (e: OutOfMemoryError) {
        Log.w("RepShots", "Could not make a picture of the rep", e)
        null
    }

    private fun drawSkeleton(canvas: Canvas, landmarks: List<Landmark>, scale: Float) {
        if (landmarks.isEmpty()) return
        val density = canvas.width / 360f
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(229, 72, 77)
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
}

/**
 * Where the pictures of bad reps live: app-private cache, so only this app can read them. They
 * are deleted when the next set starts and when the summary is closed.
 */
class RepShotStore(private val dir: File) {
    private val executor = Executors.newSingleThreadExecutor()

    /** Saves [bitmap] (and recycles it) in the background. Returns the file path, or null if it could not be queued. */
    fun save(bitmap: Bitmap, repNumber: Int): String? {
        dir.mkdirs()
        val file = File(dir, "rep_$repNumber.jpg")
        return try {
            executor.execute {
                try {
                    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                } catch (e: Exception) {
                    Log.w("RepShots", "Could not save the picture of rep $repNumber", e)
                    file.delete()
                } finally {
                    bitmap.recycle()
                }
            }
            file.absolutePath
        } catch (e: RejectedExecutionException) {
            bitmap.recycle()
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
