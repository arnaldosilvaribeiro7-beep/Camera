package com.luminacam.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.luminacam.app.ai.CompositionAssistant
import com.luminacam.app.ai.LocalCompositionAnalyzer
import com.luminacam.app.ai.OnDeviceAiEngine
import com.luminacam.app.camera.CameraCapabilities
import com.luminacam.app.camera.CameraController
import com.luminacam.app.camera.RootCameraStatus
import com.luminacam.app.camera.RootCameraTuner
import com.luminacam.app.camera.SensorCapabilities
import com.luminacam.app.camera.HorizonSensor
import com.luminacam.app.model.AspectRatioMode
import com.luminacam.app.model.CameraMode
import com.luminacam.app.model.CaptureProgressState
import com.luminacam.app.model.CapturedPhoto
import com.luminacam.app.model.CompositionCoachState
import com.luminacam.app.model.FlashMode
import com.luminacam.app.model.CameraThemeFilter
import com.luminacam.app.model.NormalizedRect
import com.luminacam.app.model.SceneType
import com.luminacam.app.model.SubjectTrackState
import com.luminacam.app.model.TimerMode
import com.luminacam.app.processing.AdvancedCompPhotoConfig
import com.luminacam.app.processing.CinematicEffect
import com.luminacam.app.processing.LibPatcherConfig
import com.luminacam.app.processing.ProcessingXmlProfile
import com.luminacam.app.processing.XmlProfileManager
import com.luminacam.app.processing.MultiFrameHdrProcessor
import com.luminacam.app.ui.components.AiCoachSuggestionBar
import com.luminacam.app.ui.components.CameraModeSelectorRow
import com.luminacam.app.ui.components.CameraTopBar
import com.luminacam.app.ui.components.CinematicEffectPanel
import com.luminacam.app.ui.components.PhotoPreviewDialog
import com.luminacam.app.ui.components.ProTelemetry
import com.luminacam.app.ui.components.ProViewfinderHud
import com.luminacam.app.ui.components.QuickActionRow
import com.luminacam.app.ui.components.SettingsModalDialog
import com.luminacam.app.ui.components.ShutterControlRow
import com.luminacam.app.ui.components.ViewfinderOverlays
import com.luminacam.app.ui.theme.AccentBlue
import com.luminacam.app.ui.theme.CameraBlack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

private const val PREFS_NAME = "luminacam_prefs"
private const val KEY_THEME_FILTER = "theme_filter"
private const val KEY_CINEMATIC_EFFECT = "cinematic_effect"
private const val KEY_ASPECT_RATIO = "aspect_ratio"
private const val KEY_FLASH_MODE = "flash_mode"
private const val KEY_TIMER_MODE = "timer_mode"
private const val KEY_SHOW_GRID = "show_grid"
private const val KEY_AUTO_ZOOM = "auto_zoom"
private const val KEY_AI_COACH = "ai_coach"
private const val KEY_EXPOSURE_COMP = "exposure_comp"
private const val KEY_MANUAL_EXP_ENABLED = "manual_exp_enabled"
private const val KEY_MANUAL_ISO = "manual_iso"
private const val KEY_MANUAL_SHUTTER_MS = "manual_shutter_ms"
private const val KEY_ROOT_CAMERA_ENABLED = "root_camera_enabled"

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    val cameraController = remember { CameraController(context) }
    val horizonSensor = remember { HorizonSensor(context) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    var cameraMode by remember { mutableStateOf(CameraMode.PHOTO) }
    var aspectRatio by remember {
        val saved = prefs.getString(KEY_ASPECT_RATIO, AspectRatioMode.RATIO_3_4.name)
        mutableStateOf(AspectRatioMode.entries.firstOrNull { it.name == saved } ?: AspectRatioMode.RATIO_3_4)
    }
    var flashMode by remember {
        val saved = prefs.getString(KEY_FLASH_MODE, FlashMode.OFF.name)
        mutableStateOf(FlashMode.entries.firstOrNull { it.name == saved } ?: FlashMode.OFF)
    }
    var themeFilter by remember {
        val saved = prefs.getString(KEY_THEME_FILTER, CameraThemeFilter.NONE.name)
        mutableStateOf(CameraThemeFilter.entries.firstOrNull { it.name == saved } ?: CameraThemeFilter.NONE)
    }
    var timerMode by remember {
        val saved = prefs.getString(KEY_TIMER_MODE, TimerMode.OFF.name)
        mutableStateOf(TimerMode.entries.firstOrNull { it.name == saved } ?: TimerMode.OFF)
    }
    var showGrid by remember { mutableStateOf(prefs.getBoolean(KEY_SHOW_GRID, true)) }
    var useFrontCamera by remember { mutableStateOf(false) }

    var currentZoom by remember { mutableFloatStateOf(1f) }
    var minZoom by remember { mutableFloatStateOf(0.5f) }
    var maxZoom by remember { mutableFloatStateOf(8f) }
    var rollDegrees by remember { mutableFloatStateOf(0f) }

    var subjectState by remember { mutableStateOf(SubjectTrackState()) }
    var coachState by remember { mutableStateOf(CompositionCoachState()) }
    var captureState by remember { mutableStateOf<CaptureProgressState>(CaptureProgressState.Idle) }
    var lastPhoto by remember { mutableStateOf<CapturedPhoto?>(null) }

    var latestSceneMetrics by remember {
        mutableStateOf(LocalCompositionAnalyzer.SceneMetrics(128f, 128f, 128f, 0f, 0f))
    }

    var sensorCaps by remember(useFrontCamera) {
        mutableStateOf(CameraCapabilities.inspect(context, useFrontCamera))
    }
    var libPatcher by remember(useFrontCamera) {
        mutableStateOf(LibPatcherConfig.load(prefs, useFrontCamera))
    }
    var exposureCompNormalized by remember {
        mutableFloatStateOf(prefs.getFloat(KEY_EXPOSURE_COMP, 0f))
    }
    var manualExposureEnabled by remember {
        mutableStateOf(prefs.getBoolean(KEY_MANUAL_EXP_ENABLED, false))
    }
    var manualIso by remember {
        mutableIntStateOf(prefs.getInt(KEY_MANUAL_ISO, 400))
    }
    var manualShutterMs by remember {
        mutableFloatStateOf(prefs.getFloat(KEY_MANUAL_SHUTTER_MS, 16f))
    }
    var rootCameraEnabled by remember { mutableStateOf(prefs.getBoolean(KEY_ROOT_CAMERA_ENABLED, false)) }
    var rootStatus by remember { mutableStateOf<RootCameraStatus?>(null) }
    var advancedConfig by remember { mutableStateOf(AdvancedCompPhotoConfig.load(prefs)) }
    var xmlProfiles by remember { mutableStateOf(XmlProfileManager.listProfiles(context)) }
    var proTelemetry by remember { mutableStateOf(ProTelemetry()) }

    LaunchedEffect(rootCameraEnabled) {
        if (rootCameraEnabled) {
            rootStatus = RootCameraTuner.applyRootCameraTuning(
                freezeActive = false
            )
        } else {
            rootStatus = null
        }
    }
    var rawRebindTrigger by remember { mutableIntStateOf(0) }

    var showSettings by remember { mutableStateOf(false) }
    var showPhotoPreview by remember { mutableStateOf(false) }
    var showEffectsPanel by remember { mutableStateOf(false) }
    var selectedEffect by remember {
        val savedId = prefs.getString(KEY_CINEMATIC_EFFECT, CinematicEffect.ORIGINAL.id)
        mutableStateOf(CinematicEffect.byId(savedId))
    }

    LaunchedEffect(
        useFrontCamera,
        cameraMode,
        flashMode,
        manualExposureEnabled,
        manualIso,
        manualShutterMs,
        showSettings,
        rawRebindTrigger
    ) {
        if (showSettings && manualExposureEnabled) return@LaunchedEffect
        val activeCaps = sensorCaps ?: CameraCapabilities.inspect(context, useFrontCamera)
        val clampedIso = activeCaps?.isoRange?.let { manualIso.coerceIn(it.lower, it.upper) } ?: manualIso
        val shutterNs = (manualShutterMs * 1_000_000f).toLong().let { rawNs ->
            activeCaps?.exposureTimeRangeNs?.let { rawNs.coerceIn(it.lower, it.upper) } ?: rawNs
        }
        cameraController.bind(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            useFrontCamera = useFrontCamera,
            cameraMode = cameraMode,
            flashMode = flashMode,
            exposureCompNormalized = exposureCompNormalized,
            manualExposureEnabled = manualExposureEnabled,
            manualIso = clampedIso,
            manualShutterNs = shutterNs,
            onCapabilitiesReady = { caps -> sensorCaps = caps },
            onAnalysisFrame = { frame ->
                val m = frame.sceneMetrics
                latestSceneMetrics = m

                if (advancedConfig.compositionAssistantEnabled) {
                    val (nextTrack, coachMsg) = CompositionAssistant.evaluate(
                        detectedBox = frame.box,
                        detectedLabel = frame.label,
                        metrics = m,
                        rollDegrees = rollDegrees,
                        currentZoom = currentZoom,
                        previousState = subjectState
                    )
                    subjectState = nextTrack
                    coachState = CompositionCoachState(suggestion = coachMsg)
                } else if (subjectState.isTracking && !subjectState.isManualOverride) {
                    subjectState = SubjectTrackState()
                }

                if (advancedConfig.showFocusPeaking || advancedConfig.showZebraClipping || advancedConfig.aiSceneRecognitionEnabled) {
                    val bins = FloatArray(24)
                    val centerIdx = ((m.averageLuma / 255f) * 23f).toInt().coerceIn(0, 23)
                    val topIdx = ((m.topLuma / 255f) * 23f).toInt().coerceIn(0, 23)
                    val botIdx = ((m.bottomLuma / 255f) * 23f).toInt().coerceIn(0, 23)
                    for (i in 0 until 24) {
                        val dc = kotlin.math.abs(i - centerIdx)
                        val dt = kotlin.math.abs(i - topIdx)
                        val db = kotlin.math.abs(i - botIdx)
                        bins[i] = (
                            kotlin.math.exp(-(dc * dc) / 14f) * 0.65f +
                            kotlin.math.exp(-(dt * dt) / 10f) * 0.25f +
                            kotlin.math.exp(-(db * db) / 10f) * 0.25f
                        )
                    }
                    val hiClip = ((maxOf(m.averageLuma, m.topLuma) - 200f) / 55f * 35f).coerceIn(0f, 100f)
                    val shClip = ((55f - minOf(m.averageLuma, m.bottomLuma)) / 55f * 35f).coerceIn(0f, 100f)
                    val sceneCategory = OnDeviceAiEngine.classifyFromMetrics(
                        averageLuma = m.averageLuma,
                        blueSkyRatio = m.blueSkyRatio,
                        greenRatio = m.greenRatio,
                        topLuma = m.topLuma,
                        bottomLuma = m.bottomLuma
                    )
                    proTelemetry = ProTelemetry(
                        lumaHistogram = bins,
                        highlightClipPercent = hiClip,
                        shadowClipPercent = shClip,
                        sceneLabel = sceneCategory.label
                    )
                }
            },
            onZoomRangeReady = { minZ, maxZ ->
                minZoom = minZ
                maxZoom = maxZ
                currentZoom = currentZoom.coerceIn(minZ, maxZ)
                if (!manualExposureEnabled && exposureCompNormalized != 0f) {
                    cameraController.setExposureCompensationNormalized(exposureCompNormalized)
                }
            }
        )
    }

    DisposableEffect(Unit) {
        horizonSensor.start { roll -> rollDegrees = roll }
        onDispose {
            horizonSensor.stop()
            cameraController.release()
        }
    }

    LaunchedEffect(captureState) {
        if (captureState is CaptureProgressState.RecordingVideo) {
            while (captureState is CaptureProgressState.RecordingVideo) {
                delay(1000L)
                val current = captureState as? CaptureProgressState.RecordingVideo ?: break
                captureState = CaptureProgressState.RecordingVideo(current.elapsedSeconds + 1)
            }
        }
    }

    fun scanLandscapeBestSpot() {
        val snapshot = cameraController.capturePreviewBitmap()
        if (snapshot == null) {
            Toast.makeText(context, "Aguardando visor da câmera...", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val spot = LocalCompositionAnalyzer.findBestLandscapeSpot(snapshot)
            snapshot.recycle()

            coachState = CompositionCoachState(
                suggestion = spot.suggestion
            )
            val targetZ = spot.suggestedZoom.coerceIn(minZoom, maxZoom)
            currentZoom = targetZ
            cameraController.setZoomRatio(targetZ)
        }
    }

    fun handleShutterClick() {
        if (cameraMode == CameraMode.VIDEO) {
            if (captureState is CaptureProgressState.RecordingVideo) {
                cameraController.stopVideoRecording()
                captureState = CaptureProgressState.Idle
            } else if (captureState is CaptureProgressState.Idle) {
                val started = cameraController.startVideoRecording(
                    onVideoSaved = { uri ->
                        if (uri != null) {
                            lastPhoto = CapturedPhoto(
                                uri = uri,
                                                                frameCount = 1,
                                timestampMillis = System.currentTimeMillis(),
                                isVideo = true,
                                modeLabel = "Vídeo"
                            )
                            Toast.makeText(context, "Vídeo salvo em Movies/LuminaCam", Toast.LENGTH_SHORT).show()
                        }
                        captureState = CaptureProgressState.Idle
                    },
                    onError = { err ->
                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                        captureState = CaptureProgressState.Idle
                    }
                )
                if (started) {
                    captureState = CaptureProgressState.RecordingVideo(0)
                }
            }
            return
        }

        if (captureState !is CaptureProgressState.Idle) return

        if (cameraMode == CameraMode.PANORAMA) {
            scope.launch {
                val totalSteps = 5
                val panoFrames = mutableListOf<Bitmap>()
                for (step in 1..totalSteps) {
                    captureState = CaptureProgressState.CapturingPanorama(step, totalSteps)
                    cameraController.capturePreviewBitmap()?.let { panoFrames.add(it) }
                    if (step < totalSteps) delay(650L)
                }
                captureState = CaptureProgressState.ProcessingPhoto("Montando panorama...")
                val savedUri = MultiFrameHdrProcessor.stitchPanoramaAndSave(context, panoFrames)
                panoFrames.forEach { if (!it.isRecycled) it.recycle() }
                if (savedUri != null) {
                    lastPhoto = CapturedPhoto(
                        uri = savedUri,
                                                frameCount = totalSteps,
                        timestampMillis = System.currentTimeMillis(),
                        modeLabel = "Panorama"
                    )
                    Toast.makeText(context, "Panorama salvo na Galeria", Toast.LENGTH_SHORT).show()
                }
                captureState = CaptureProgressState.Idle
            }
            return
        }

        scope.launch {
            if (timerMode.seconds > 0) {
                for (sec in timerMode.seconds downTo 1) {
                    captureState = CaptureProgressState.Countdown(sec)
                    delay(1000L)
                }
            }

            val shouldUseBurst = currentZoom >= 2.0f || advancedConfig.requiresExtraFrames
            if (!shouldUseBurst) {
                captureState = CaptureProgressState.CapturingFrames(1, 1, "Capturando foto")
                val singleFile = cameraController.captureSingleHighResFile()
                if (singleFile != null) {
                    captureState = CaptureProgressState.ProcessingPhoto("Processando imagem...")
                    val savedUri = MultiFrameHdrProcessor.processAndSave(
                        context = context,
                        frameFiles = listOf(singleFile),
                        cameraMode = cameraMode,
                        aspectRatioMode = aspectRatio,
                        isFrontCamera = useFrontCamera,
                        libPatcher = libPatcher,
                        zoomRatio = currentZoom,
                        themeFilter = themeFilter,
                        advancedConfig = advancedConfig,
                        cinematicEffect = selectedEffect,
                        onProgress = { stage ->
                            captureState = CaptureProgressState.ProcessingPhoto(stage)
                        }
                    )
                    if (savedUri != null) {
                        lastPhoto = CapturedPhoto(
                            uri = savedUri,
                            frameCount = 1,
                            timestampMillis = System.currentTimeMillis(),
                            modeLabel = if (cameraMode == CameraMode.PORTRAIT) "Retrato" else "Foto"
                        )
                        Toast.makeText(context, "Foto salva na Galeria", Toast.LENGTH_SHORT).show()
                    }
                }
                captureState = CaptureProgressState.Idle
            } else {
                val isHdr = advancedConfig.hdrMode != com.luminacam.app.processing.HdrMode.OFF
                val plannedFrames = when {
                    isHdr -> advancedConfig.hdrMode.targetFrames
                    currentZoom >= 2.0f -> 6
                    else -> 4
                }
                val capLabel = if (isHdr) advancedConfig.hdrMode.label else "Capturando quadros"
                captureState = CaptureProgressState.CapturingFrames(0, plannedFrames, capLabel)
                if (isHdr) {
                    val hdrFrames = cameraController.captureUltraFastHdrBitmaps(
                        frameCount = plannedFrames
                    ) { captured, total ->
                        captureState = CaptureProgressState.CapturingFrames(captured, total, capLabel)
                    }
                    if (hdrFrames.isEmpty()) {
                        captureState = CaptureProgressState.Error("Falha ao capturar HDR")
                        delay(1500L)
                        captureState = CaptureProgressState.Idle
                        return@launch
                    }
                    captureState = CaptureProgressState.ProcessingPhoto("Fundindo ${capLabel}...")
                    val savedUri = MultiFrameHdrProcessor.processBurstBitmapsAndSave(
                        context = context,
                        rawFrames = hdrFrames,
                        cameraMode = cameraMode,
                        aspectRatioMode = aspectRatio,
                        libPatcher = libPatcher,
                        isFrontCamera = useFrontCamera,
                        zoomRatio = currentZoom,
                        themeFilter = themeFilter,
                        advancedConfig = advancedConfig,
                        cinematicEffect = selectedEffect,
                        onProgress = { stage ->
                            captureState = CaptureProgressState.ProcessingPhoto(stage)
                        }
                    )
                    hdrFrames.forEach { if (!it.isRecycled) it.recycle() }
                    if (savedUri != null) {
                        lastPhoto = CapturedPhoto(
                            uri = savedUri,
                            frameCount = hdrFrames.size,
                            timestampMillis = System.currentTimeMillis(),
                            modeLabel = capLabel
                        )
                        Toast.makeText(context, "Foto salva na Galeria", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    val burstFiles = cameraController.captureAdvancedBurstFiles(
                        frameCount = plannedFrames
                    ) { captured, total ->
                        captureState = CaptureProgressState.CapturingFrames(captured, total, capLabel)
                    }
                    if (burstFiles.isEmpty()) {
                        captureState = CaptureProgressState.Error("Falha ao capturar foto")
                        delay(1500L)
                        captureState = CaptureProgressState.Idle
                        return@launch
                    }
                    captureState = CaptureProgressState.ProcessingPhoto("Alinhando e fundindo quadros...")
                    val savedUri = MultiFrameHdrProcessor.processAndSave(
                        context = context,
                        frameFiles = burstFiles,
                        cameraMode = cameraMode,
                        aspectRatioMode = aspectRatio,
                        isFrontCamera = useFrontCamera,
                        libPatcher = libPatcher,
                        zoomRatio = currentZoom,
                        themeFilter = themeFilter,
                        advancedConfig = advancedConfig,
                        cinematicEffect = selectedEffect,
                        onProgress = { stage ->
                            captureState = CaptureProgressState.ProcessingPhoto(stage)
                        }
                    )
                    if (savedUri != null) {
                        lastPhoto = CapturedPhoto(
                            uri = savedUri,
                            frameCount = burstFiles.size,
                            timestampMillis = System.currentTimeMillis(),
                            modeLabel = if (cameraMode == CameraMode.PORTRAIT) "Retrato" else "Foto"
                        )
                        Toast.makeText(context, "Foto salva na Galeria", Toast.LENGTH_SHORT).show()
                    }
                }
                captureState = CaptureProgressState.Idle
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(CameraBlack)) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .background(CameraBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        CameraTopBar(
            aspectRatio = aspectRatio,
            flashMode = flashMode,
            onSelectAspectRatio = { aspectRatio = it; prefs.edit().putString(KEY_ASPECT_RATIO, it.name).apply() },
            onCycleFlash = {
                val entries = FlashMode.entries
                flashMode = entries[(flashMode.ordinal + 1) % entries.size]
                prefs.edit().putString(KEY_FLASH_MODE, flashMode.name).apply()
                cameraController.setFlashMode(flashMode)
            },
            onOpenSettings = { showSettings = true }
        )

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspectRatio.ratio)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0A0A0C))
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                ViewfinderOverlays(
                    showGrid = showGrid,
                    rollDegrees = rollDegrees,
                    cameraMode = cameraMode,
                    captureState = captureState,
                    subjectState = if (advancedConfig.compositionAssistantEnabled) subjectState else SubjectTrackState(),
                    currentZoom = currentZoom,
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    onTapToFocusOrMark = { nx, ny ->
                        cameraController.focusAt(nx, ny)
                    },
                    onAdjustBox = { newBox ->
                        val analysis = LocalCompositionAnalyzer.analyze(
                            box = newBox,
                            subjectLabel = subjectState.label,
                            metrics = latestSceneMetrics,
                            cameraMode = cameraMode,
                            currentZoom = currentZoom,
                            isLandscapeTarget = subjectState.isLandscapeTarget
                        )
                        subjectState = subjectState.copy(
                            isTracking = true,
                            isManualOverride = true,
                            box = newBox,
                                        targetFocalPoint = LocalCompositionAnalyzer.fixedCenterPoint,
                            isAligned = analysis.isAligned,
                            suggestedZoom = analysis.suggestedZoom
                        )
                        coachState = coachState.copy(
                            suggestion = analysis.suggestion
                        )
                    },
                    onSelectZoom = { zoom ->
                        currentZoom = zoom
                        cameraController.setZoomRatio(zoom)
                    }
                )

                val overlayArgb = advancedConfig.photographicStyle.previewOverlayArgb
                if (overlayArgb != 0L && advancedConfig.styleIntensity > 0.05f) {
                    val baseColor = Color(overlayArgb)
                    val scaledAlpha = (baseColor.alpha * advancedConfig.styleIntensity.coerceIn(0f, 1.5f)).coerceIn(0f, 0.28f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(baseColor.copy(alpha = scaledAlpha))
                    )
                }

                if (advancedConfig.showFocusPeaking || advancedConfig.showZebraClipping || advancedConfig.aiSceneRecognitionEnabled) {
                    ProViewfinderHud(
                        showHistogram = false,
                        showZebraClipping = advancedConfig.showZebraClipping,
                        showFocusPeaking = advancedConfig.showFocusPeaking,
                        showSceneBadge = advancedConfig.aiSceneRecognitionEnabled,
                        telemetry = proTelemetry
                    )
                }

                val countdown = captureState as? CaptureProgressState.Countdown
                if (countdown != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.3f))
                    ) {
                        Text(
                            text = countdown.remainingSeconds.toString(),
                            color = AccentBlue,
                            fontSize = 68.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 6.dp)
        ) {
            AiCoachSuggestionBar(
                coachState = coachState,
                captureState = captureState
            )

            CameraModeSelectorRow(
                selectedMode = cameraMode,
                onSelectMode = { mode ->
                    if (captureState is CaptureProgressState.Idle) {
                        cameraMode = mode
                    }
                }
            )

            QuickActionRow(
                timerMode = timerMode,
                hasActiveEffect = selectedEffect != CinematicEffect.ORIGINAL,
                onCycleTimer = {
                    val entries = TimerMode.entries
                    timerMode = entries[(timerMode.ordinal + 1) % entries.size]
                    prefs.edit().putString(KEY_TIMER_MODE, timerMode.name).apply()
                },
                onOpenEffectsPanel = { showEffectsPanel = !showEffectsPanel },
                onFlipCamera = { useFrontCamera = !useFrontCamera }
            )

            ShutterControlRow(
                cameraMode = cameraMode,
                lastPhoto = lastPhoto,
                captureState = captureState,
                hasManualBox = subjectState.isManualOverride,
                onOpenLastPhoto = {
                    if (lastPhoto != null) showPhotoPreview = true
                },
                onShutterClick = { handleShutterClick() },
                onSecondaryActionClick = {
                    if (subjectState.isManualOverride) {
                        subjectState = SubjectTrackState()
                    } else {
                        useFrontCamera = !useFrontCamera
                    }
                }
            )
        }
    }

    CinematicEffectPanel(
        visible = showEffectsPanel,
        selectedEffect = selectedEffect,
        onSelectEffect = { fx ->
            selectedEffect = fx
            prefs.edit().putString(KEY_CINEMATIC_EFFECT, fx.id).apply()
        },
        onDismiss = { showEffectsPanel = false },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
    )
    }

    if (showSettings) {
        SettingsModalDialog(
            showGrid = showGrid,
            isFrontCamera = useFrontCamera,
            sensorCaps = sensorCaps,
            libPatcher = libPatcher,
            exposureCompNormalized = exposureCompNormalized,
            manualExposureEnabled = manualExposureEnabled,
            manualIso = manualIso,
            manualShutterMs = manualShutterMs,
            rootCameraEnabled = rootCameraEnabled,
            rootStatus = rootStatus,
            advancedConfig = advancedConfig,
            xmlProfiles = xmlProfiles,
            onToggleGrid = { showGrid = it; prefs.edit().putBoolean(KEY_SHOW_GRID, it).apply() },
            onUpdateLibPatcher = { updated ->
                libPatcher = updated
                LibPatcherConfig.save(prefs, useFrontCamera, updated)
            },
            onResetLibPatcher = {
                val defaults = if (useFrontCamera) LibPatcherConfig.defaultForFront() else LibPatcherConfig.defaultForBack()
                libPatcher = defaults
                LibPatcherConfig.save(prefs, useFrontCamera, defaults)
            },
            onChangeExposureComp = { ev ->
                exposureCompNormalized = ev
                prefs.edit().putFloat(KEY_EXPOSURE_COMP, ev).apply()
                cameraController.setExposureCompensationNormalized(ev)
            },
            onToggleManualExposure = { manualExposureEnabled = it; prefs.edit().putBoolean(KEY_MANUAL_EXP_ENABLED, it).apply() },
            onChangeManualIso = { manualIso = it; prefs.edit().putInt(KEY_MANUAL_ISO, it).apply() },
            onChangeManualShutterMs = { manualShutterMs = it; prefs.edit().putFloat(KEY_MANUAL_SHUTTER_MS, it).apply() },
            onToggleRootCamera = { enabled ->
                rootCameraEnabled = enabled
                prefs.edit().putBoolean(KEY_ROOT_CAMERA_ENABLED, enabled).apply()
            },
            onUpdateAdvancedConfig = { updated ->
                advancedConfig = updated
                AdvancedCompPhotoConfig.save(prefs, updated)
            },
            onApplyXmlProfile = { profile ->
                val nextAdv = profile.applyToAdvancedConfig(advancedConfig)
                advancedConfig = nextAdv
                AdvancedCompPhotoConfig.save(prefs, nextAdv)
                val nextLib = profile.applyToLibPatcher(libPatcher)
                libPatcher = nextLib
                LibPatcherConfig.save(prefs, useFrontCamera, nextLib)
            },
            onRefreshXmlProfiles = { updatedList ->
                xmlProfiles = updatedList
            },
            onDismiss = { showSettings = false }
        )
    }

    val previewPhoto = lastPhoto
    if (showPhotoPreview && previewPhoto != null) {
        PhotoPreviewDialog(
            photo = previewPhoto,
            onPhotoUpdated = { updated -> lastPhoto = updated },
            onPhotoDeleted = {
                lastPhoto = null
                showPhotoPreview = false
            },
            onDismiss = { showPhotoPreview = false }
        )
    }
}
