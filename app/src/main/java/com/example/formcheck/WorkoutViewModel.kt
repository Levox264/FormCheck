package com.example.formcheck

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val MODEL_ASSET = "pose_landmarker_full.task"

/**
 * Owns the set in progress and the pose model, so counts and timers survive screen rotation.
 * Uses image-space landmarks (aspect-corrected), which the criteria files are written for.
 */
class WorkoutViewModel(application: Application) : AndroidViewModel(application) {
    private val _ui = MutableStateFlow(WorkoutUi())
    val ui: StateFlow<WorkoutUi> = _ui.asStateFlow()

    val analysisExecutor = Executors.newSingleThreadExecutor()
    val frontCamera = MutableStateFlow(true)

    private val lock = Any()
    private var tracker: SetTracker? = null
    private var landmarker: PoseLandmarker? = null
    private var finished: FinishedSet? = null
    private var lastFrameMs = 0L

    /** Safe to call again after the activity is recreated. */
    fun start(exercise: ExerciseDefinition) {
        if (tracker != null) return
        val context = getApplication<Application>()
        tracker = if (CriteriaExercises.supports(exercise.id)) {
            val (criteria, defaults) = CriteriaExercises.load(context, exercise.id)
            CriteriaTracker(criteria, defaults)
        } else LegacyTracker(exercise)

        landmarker = try {
            createLandmarker(Delegate.GPU)
        } catch (e: Exception) {
            Log.w("PoseLandmarker", "GPU delegate failed, using CPU", e)
            createLandmarker(Delegate.CPU)
        }
    }

    private fun createLandmarker(delegate: Delegate): PoseLandmarker {
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_ASSET).setDelegate(delegate).build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setResultListener(::onResult)
            .setErrorListener { e -> Log.e("PoseLandmarker", "Detection error", e) }
            .build()
        return PoseLandmarker.createFromOptions(getApplication<Application>(), options)
    }

    /** Runs on [analysisExecutor]. */
    fun analyze(imageProxy: ImageProxy) {
        try {
            val model = landmarker ?: return
            val bitmap = imageProxy.toBitmap()
            val rotation = imageProxy.imageInfo.rotationDegrees
            val upright = if (rotation == 0) bitmap else {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            }
            // MediaPipe needs strictly increasing timestamps from a clock that never jumps.
            lastFrameMs = maxOf(SystemClock.uptimeMillis(), lastFrameMs + 1)
            model.detectAsync(BitmapImageBuilder(upright).build(), lastFrameMs)
        } finally {
            imageProxy.close()
        }
    }

    private fun onResult(result: PoseLandmarkerResult, input: MPImage) {
        val landmarks = result.landmarks().firstOrNull()
            ?.let { MediaPipeAdapter.fromImage2D(it, input.width, input.height) }
            .orEmpty()
        val portrait = getApplication<Application>().resources.configuration.orientation ==
            Configuration.ORIENTATION_PORTRAIT
        synchronized(lock) {
            if (finished != null) return
            val current = tracker ?: return
            _ui.value = current.onFrame(landmarks, result.timestampMs(), _ui.value, portrait)
                .copy(imageWidth = input.width, imageHeight = input.height)
        }
    }

    /** Ends the set; later frames are ignored. */
    fun finishSet(): FinishedSet? = synchronized(lock) {
        finished ?: tracker?.finish().also { finished = it }
    }

    override fun onCleared() {
        // Stop sending frames before the model is closed.
        analysisExecutor.shutdown()
        analysisExecutor.awaitTermination(1, TimeUnit.SECONDS)
        landmarker?.close()
        landmarker = null
    }
}
