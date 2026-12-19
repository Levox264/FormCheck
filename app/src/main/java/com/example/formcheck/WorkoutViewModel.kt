package com.example.formcheck

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.lifecycle.AndroidViewModel
import com.example.formcheck.engine.Criteria
import com.example.formcheck.engine.EngineDefaults
import com.example.formcheck.engine.ExerciseCriteria
import com.example.formcheck.engine.FloorCalibrator
import com.example.formcheck.engine.requiresFloor
import com.google.mediapipe.framework.image.BitmapExtractor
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

/** What the camera screen is doing before and during a set. */
enum class WorkoutStage { PICK_VARIANT, CALIBRATE, RUN }

/**
 * Owns the set in progress and the pose model, so counts and timers survive screen rotation.
 * Uses image-space landmarks (aspect-corrected), which the criteria files are written for.
 */
class WorkoutViewModel(application: Application) : AndroidViewModel(application) {
    private val _ui = MutableStateFlow(WorkoutUi())
    val ui: StateFlow<WorkoutUi> = _ui.asStateFlow()

    val analysisExecutor = Executors.newSingleThreadExecutor()
    val frontCamera = MutableStateFlow(true)

    private val _stage = MutableStateFlow(WorkoutStage.PICK_VARIANT)
    val stage: StateFlow<WorkoutStage> = _stage.asStateFlow()

    /** Variant ids to choose from; empty when there is nothing to choose. */
    var variants: List<String> = emptyList()
        private set

    private val _calibration = MutableStateFlow(0f)
    val calibration: StateFlow<Float> = _calibration.asStateFlow()

    private var allCriteria: ExerciseCriteria? = null
    private var defaults: EngineDefaults? = null
    private var calibrator: FloorCalibrator? = null
    private var chosen: Criteria? = null

    private val lock = Any()
    private var tracker: SetTracker? = null
    private var landmarker: PoseLandmarker? = null
    private var finished: FinishedSet? = null
    private var lastFrameMs = 0L
    private var started = false
    private var shotStore: RepShotStore? = null

    /** Safe to call again after the activity is recreated. */
    fun start(exercise: ExerciseDefinition) {
        val context = getApplication<Application>()
        if (started) return
        started = true
        // Pictures of an earlier set are no longer needed.
        RepShotStore.clear(context)
        shotStore = RepShotStore.forSet(context)
        val (all, engineDefaults) = CriteriaExercises.loadAll(context, exercise.id)
        allCriteria = all
        defaults = engineDefaults
        variants = all.variants.keys.toList()
        if (variants.isEmpty()) chooseVariant(null) else _stage.value = WorkoutStage.PICK_VARIANT

        landmarker = try {
            createLandmarker(Delegate.GPU)
        } catch (e: Exception) {
            Log.w("PoseLandmarker", "GPU delegate failed, using CPU", e)
            createLandmarker(Delegate.CPU)
        }
    }

    /** Called from the screen when the person picks a variant; null is the standard version. */
    fun chooseVariant(variant: String?) {
        synchronized(lock) {
            val all = allCriteria ?: return
            val criteria = all.resolve(variant)
            chosen = criteria
            if (criteria.requiresFloor()) {
                calibrator = FloorCalibrator()
                _calibration.value = 0f
                _stage.value = WorkoutStage.CALIBRATE
            } else beginSet(criteria, null)
        }
    }

    private fun beginSet(criteria: Criteria, floorY: Float?) {
        tracker = CriteriaTracker(criteria, defaults!!, floorY, shotStore)
        _stage.value = WorkoutStage.RUN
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
            val current = tracker
            if (current == null) {
                // Choosing a variant or calibrating: only draw the skeleton.
                if (_stage.value == WorkoutStage.CALIBRATE) {
                    val cal = calibrator
                    if (cal != null) {
                        cal.update(landmarks, result.timestampMs(), input.height)
                        _calibration.value = cal.progress
                        cal.floorY?.let { beginSet(chosen!!, it) }
                    }
                }
                _ui.value = WorkoutUi(landmarks = landmarks, imageWidth = input.width, imageHeight = input.height)
                return
            }
            val frame = FrameSource({ BitmapExtractor.extract(input) }, frontCamera.value)
            _ui.value = current.onFrame(landmarks, result.timestampMs(), _ui.value, portrait, frame)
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
