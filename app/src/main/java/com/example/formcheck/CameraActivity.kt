package com.example.formcheck

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.formcheck.ui.theme.Accent
import com.example.formcheck.ui.theme.Bad
import com.example.formcheck.ui.theme.FormCheckTheme
import com.example.formcheck.ui.theme.Good
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import com.example.formcheck.stats.WorkoutHistory
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.util.Log
import androidx.activity.viewModels
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import com.example.formcheck.engine.ScreenText
import androidx.compose.runtime.saveable.rememberSaveable

private const val VISIBILITY_THRESHOLD = 0.5f

/** MediaPipe landmark pairs that make up the drawn skeleton. */
private val SKELETON = listOf(
    11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
    11 to 23, 12 to 24, 23 to 24,
    23 to 25, 25 to 27, 24 to 26, 26 to 28,
    27 to 29, 29 to 31, 27 to 31, 28 to 30, 30 to 32, 28 to 32,
)

class CameraActivity : ComponentActivity() {
    private val workout: WorkoutViewModel by viewModels()
    private lateinit var exercise: ExerciseDefinition

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val exerciseId = intent.getStringExtra("exerciseId") ?: "pushup"
        // An old shortcut or saved id may point at an exercise that no longer exists.
        exercise = ExerciseRepository.find(exerciseId) ?: ExerciseRepository.fallback()
        workout.start(exercise)

        setContent {
            FormCheckTheme {
                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { isGranted ->
                    hasCameraPermission = isGranted
                }

                LaunchedEffect(Unit) {
                    if (!hasCameraPermission) {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }

                if (hasCameraPermission) {
                    CameraWorkoutScreen(exercise.displayName, workout, onExitClick = ::endSet)
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Camera permission is required")
                    }
                }
            }
        }
    }

    private fun endSet() {
        val set = workout.finishSet()
        if (set != null) {
            WorkoutHistory.append(applicationContext, set.result)
            setResult(RESULT_OK, Intent().apply { putExtra("workoutResult", set.result) })
        }
        finish()
    }
}

@Composable
fun CameraWorkoutScreen(
    exerciseName: String,
    workout: WorkoutViewModel,
    onExitClick: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val ui by workout.ui.collectAsState()
    val front by workout.frontCamera.collectAsState()
    val stage by workout.stage.collectAsState()
    val calibration by workout.calibration.collectAsState()

    var visibleSkip by remember { mutableStateOf<String?>(null) }
    // Remembers what was already shown, so rotating the phone does not repeat an old message.
    var shownSkips by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(ui.skipCount) {
        if (ui.skipCount > shownSkips) {
            shownSkips = ui.skipCount
            visibleSkip = ui.skipReason
            delay(2000.milliseconds)
            visibleSkip = null
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    // Binds once per camera choice, not on every recomposition.
    DisposableEffect(front, lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val rotation = ContextCompat.getDisplayOrDefault(context).rotation
        // Preview and analysis share one aspect ratio so the skeleton lines up.
        val resolution = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolution)
            .setTargetRotation(rotation)
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolution)
            .setTargetRotation(rotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { it.setAnalyzer(workout.analysisExecutor, workout::analyze) }

        // Turning the phone from one landscape side to the other does not recreate the activity.
        val displays = context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val now = ContextCompat.getDisplayOrDefault(context).rotation
                preview.targetRotation = now
                analysis.targetRotation = now
            }
        }
        displays.registerDisplayListener(listener, null)

        var disposed = false
        providerFuture.addListener({
            if (disposed) return@addListener
            try {
                val cameraProvider = providerFuture.get()
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                )
            } catch (e: Exception) {
                Log.e("CameraActivity", "Camera bind failed", e)
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            displays.unregisterDisplayListener(listener)
            analysis.clearAnalyzer()
            if (providerFuture.isDone) providerFuture.get().unbind(preview, analysis)
        }
    }

    CameraScreen(
        exerciseName = exerciseName,
        ui = ui,
        stage = stage,
        variants = workout.variants,
        calibration = calibration,
        onPickVariant = workout::chooseVariant,
        skipReason = visibleSkip,
        onBack = onExitClick,
        onSwitchCamera = { workout.frontCamera.value = !front },
        onEndSet = onExitClick,
        cameraPreview = {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { previewView },
            )
            Skeleton(ui, mirror = front)
        }
    )
}

@Composable
private fun Skeleton(ui: WorkoutUi, mirror: Boolean) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        if (ui.imageWidth == 0 || ui.landmarks.isEmpty()) return@Canvas
        fun point(index: Int): Offset? {
            val l = ui.landmarks.getOrNull(index)?.takeIf { it.visibility >= VISIBILITY_THRESHOLD } ?: return null
            val (x, y) = ScreenText.toView(l.x, l.y, ui.imageWidth, ui.imageHeight, size.width, size.height, mirror)
            return Offset(x, y)
        }
        for ((from, to) in SKELETON) {
            val a = point(from) ?: continue
            val b = point(to) ?: continue
            drawLine(color = Good, start = a, end = b, strokeWidth = 3.dp.toPx())
        }
        for (index in SKELETON.flatMap { listOf(it.first, it.second) }.distinct()) {
            point(index)?.let { drawCircle(color = Color.White, radius = 4.dp.toPx(), center = it) }
        }
    }
}

@Composable
fun CameraScreen(
    exerciseName: String,
    ui: WorkoutUi,
    stage: WorkoutStage,
    variants: List<String>,
    calibration: Float,
    onPickVariant: (String?) -> Unit,
    skipReason: String?, // null when nothing to show
    onBack: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEndSet: () -> Unit,
    cameraPreview: @Composable () -> Unit,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Box(modifier = Modifier.fillMaxSize()) {
        cameraPreview()

        // Top: back, exercise name, camera switch, then messages.
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GlassIconButton(icon = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", onClick = onBack)
                GlassLabel(text = exerciseName)
                GlassIconButton(icon = Icons.Filled.Cameraswitch, contentDescription = "Switch camera", onClick = onSwitchCamera)
            }
            ui.status?.let { Banner(it, Color.Black.copy(alpha = 0.55f)) }
            ui.cue?.let { Banner(it, Bad.copy(alpha = 0.85f)) }
            SkipBanner(reason = skipReason)
        }

        when (stage) {
            WorkoutStage.PICK_VARIANT -> VariantPicker(variants, onPickVariant)
            WorkoutStage.CALIBRATE -> CalibrationCard(calibration)
            WorkoutStage.RUN -> Unit
        }

        // Bottom: counter or timer, and the end-set button.
        val bottom = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = if (landscape) 8.dp else 20.dp)
        if (stage != WorkoutStage.RUN) {
            // Nothing to count yet.
        } else if (landscape) {
            Row(
                modifier = bottom,
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CounterCard(ui, compact = true)
                Box(Modifier.weight(1f)) { EndSetButton(onClick = onEndSet) }
            }
        } else {
            Column(modifier = bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                CounterCard(ui, compact = false)
                Spacer(Modifier.height(16.dp))
                EndSetButton(onClick = onEndSet)
            }
        }
    }
}

@Composable
private fun GlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription, tint = Color.White)
    }
}

@Composable
private fun GlassLabel(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.35f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
        )
    }
}

@Composable
private fun VariantPicker(variants: List<String>, onPick: (String?) -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .padding(horizontal = 24.dp, vertical = 72.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Which version?", style = MaterialTheme.typography.titleLarge, color = Color.White)
            val options: List<Pair<String, String?>> =
                listOf("Standard" to null) + variants.map { ScreenText.label(it) to it }
            for ((label, id) in options) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Accent)
                        .clickable { onPick(id) }
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.titleMedium, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun CalibrationCard(progress: Float) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Stand where you will train, whole body in view, and keep still. Don't move the phone afterwards.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = Good)
        }
    }
}

@Composable
private fun Banner(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(color)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SkipBanner(reason: String?) {
    AnimatedVisibility(
        visible = reason != null,
        enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { -it / 2 },
        exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 2 },
    ) {
        Banner("Rep not counted: ${reason.orEmpty()}", Color.Black.copy(alpha = 0.55f))
    }
}

@Composable
private fun CounterCard(ui: WorkoutUi, compact: Boolean) {
    // A quick pulse whenever the rep count changes.
    var pulseTarget by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(ui.reps) {
        pulseTarget = 1.08f
        delay(90.milliseconds)
        pulseTarget = 1f
    }
    val animatedScale by animateFloatAsState(
        targetValue = pulseTarget,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "repPulse",
    )

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 28.dp, vertical = if (compact) 8.dp else 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val hold = ui.holdMs
            Text(
                text = if (hold != null) ScreenText.duration(hold) else ui.reps.toString(),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = if (compact) 36.sp else 56.sp),
                color = Color.White,
                modifier = Modifier.scale(animatedScale),
            )
            if (hold == null) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TallyDot(count = ui.goodReps, color = Good)
                    TallyDot(count = ui.badReps, color = Bad)
                }
            }
        }
    }
}

@Composable
private fun TallyDot(count: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f),
        )
    }
}

@Composable
private fun EndSetButton(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Accent)
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = Icons.Filled.Close, contentDescription = null, tint = Color.White)
        Spacer(Modifier.width(8.dp))
        Text(text = "End set", style = MaterialTheme.typography.titleMedium, color = Color.White)
    }
}
