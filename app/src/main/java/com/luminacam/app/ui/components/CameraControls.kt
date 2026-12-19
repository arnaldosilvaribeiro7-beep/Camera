package com.luminacam.app.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropPortrait
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.luminacam.app.camera.RootCameraStatus
import com.luminacam.app.camera.SensorCapabilities
import com.luminacam.app.processing.AdvancedCompPhotoConfig
import com.luminacam.app.processing.LibPatcherConfig
import com.luminacam.app.processing.ProcessingXmlProfile
import com.luminacam.app.model.AspectRatioMode
import com.luminacam.app.model.CameraMode
import com.luminacam.app.model.CaptureProgressState
import com.luminacam.app.model.CapturedPhoto
import com.luminacam.app.model.CompositionCoachState
import com.luminacam.app.model.FlashMode
import com.luminacam.app.model.CameraThemeFilter
import com.luminacam.app.model.TimerMode
import com.luminacam.app.processing.MultiFrameHdrProcessor
import com.luminacam.app.processing.PhotoFileInfo
import com.luminacam.app.ui.theme.AccentBlue
import com.luminacam.app.ui.theme.CameraBgDeep
import com.luminacam.app.ui.theme.CameraSurface
import com.luminacam.app.ui.theme.CameraSurfaceElevated
import com.luminacam.app.ui.theme.TextPrimary
import com.luminacam.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CameraTopBar(
    aspectRatio: AspectRatioMode,
    flashMode: FlashMode,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onCycleFlash: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showRatioMenu by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showRatioMenu = true }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CropPortrait,
                    contentDescription = "Proporção",
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = aspectRatio.label,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            DropdownMenu(
                expanded = showRatioMenu,
                onDismissRequest = { showRatioMenu = false },
                modifier = Modifier.background(CameraSurfaceElevated)
            ) {
                AspectRatioMode.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = mode.label,
                                color = if (mode == aspectRatio) AccentBlue else TextPrimary,
                                fontWeight = if (mode == aspectRatio) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            onSelectAspectRatio(mode)
                            showRatioMenu = false
                        }
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconButton(
                onClick = onCycleFlash,
                modifier = Modifier.size(32.dp)
            ) {
                val flashIcon = when (flashMode) {
                    FlashMode.OFF -> Icons.Rounded.FlashOff
                    FlashMode.AUTO -> Icons.Rounded.FlashAuto
                    FlashMode.ON -> Icons.Rounded.FlashOn
                }
                Icon(
                    imageVector = flashIcon,
                    contentDescription = "Flash: ${flashMode.label}",
                    tint = if (flashMode == FlashMode.ON) AccentBlue else TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }


            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "Configurações",
                    tint = TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun AiCoachSuggestionBar(
    coachState: CompositionCoachState,
    captureState: CaptureProgressState,
    modifier: Modifier = Modifier
) {
    val displayText = when (captureState) {
        is CaptureProgressState.CapturingFrames ->
            "${captureState.stageLabel} (${captureState.capturedCount}/${captureState.totalFrames})..."
        is CaptureProgressState.ProcessingPhoto ->
            captureState.stageLabel
        is CaptureProgressState.Countdown ->
            "Capturando em ${captureState.remainingSeconds}s..."
        is CaptureProgressState.RecordingVideo -> {
            val mins = captureState.elapsedSeconds / 60
            val secs = captureState.elapsedSeconds % 60
            "Gravando vídeo • ${String.format("%02d:%02d", mins, secs)}"
        }
        is CaptureProgressState.CapturingPanorama ->
            "Panorama ${captureState.stepsDone}/${captureState.totalSteps} — gire devagar"
        is CaptureProgressState.Error ->
            captureState.message
        CaptureProgressState.Idle ->
            coachState.suggestion
    }

    val textColor = when (captureState) {
        is CaptureProgressState.CapturingFrames,
        is CaptureProgressState.ProcessingPhoto,
        is CaptureProgressState.Countdown,
        is CaptureProgressState.CapturingPanorama -> AccentBlue
        is CaptureProgressState.RecordingVideo,
        is CaptureProgressState.Error -> Color(0xFFFF6B6B)
        CaptureProgressState.Idle -> TextSecondary
    }

    Text(
        text = displayText,
        color = textColor,
        fontSize = 13.sp,
        fontWeight = if (captureState is CaptureProgressState.Idle) FontWeight.Normal else FontWeight.Medium,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp)
    )
}

@Composable
fun CameraModeSelectorRow(
    selectedMode: CameraMode,
    onSelectMode: (CameraMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(vertical = 4.dp)
    ) {
        CameraMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            Text(
                text = mode.label,
                color = if (selected) AccentBlue else TextSecondary,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onSelectMode(mode) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
fun QuickActionRow(
    timerMode: TimerMode,
    hasActiveEffect: Boolean,
    onCycleTimer: () -> Unit,
    onOpenEffectsPanel: () -> Unit,
    onFlipCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        modifier = modifier.padding(vertical = 2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .clickable { onCycleTimer() }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = "Temporizador",
                tint = if (timerMode != TimerMode.OFF) AccentBlue else TextPrimary,
                modifier = Modifier.size(20.dp)
            )
            if (timerMode != TimerMode.OFF) {
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = timerMode.label,
                    color = AccentBlue,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        IconButton(
            onClick = onOpenEffectsPanel,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Palette,
                contentDescription = "Efeitos fotográficos",
                tint = if (hasActiveEffect) AccentBlue else TextPrimary,
                modifier = Modifier.size(21.dp)
            )
        }

        IconButton(
            onClick = onFlipCamera,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.FlipCameraAndroid,
                contentDescription = "Trocar câmera frontal/traseira",
                tint = TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun ShutterControlRow(
    cameraMode: CameraMode,
    lastPhoto: CapturedPhoto?,
    captureState: CaptureProgressState,
    hasManualBox: Boolean,
    onOpenLastPhoto: () -> Unit,
    onShutterClick: () -> Unit,
    onSecondaryActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 34.dp, vertical = 10.dp)
    ) {
        PhotoThumbnailButton(
            lastPhoto = lastPhoto,
            onClick = onOpenLastPhoto
        )

        val isBusy = captureState is CaptureProgressState.CapturingFrames ||
            captureState is CaptureProgressState.ProcessingPhoto
        val isRecording = captureState is CaptureProgressState.RecordingVideo

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .clickable(enabled = !isBusy) { onShutterClick() }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = if (cameraMode == CameraMode.VIDEO) Color(0xFFFF5252) else Color.White.copy(alpha = 0.9f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx())
                )
            }

            if (captureState is CaptureProgressState.CapturingFrames) {
                val progress = captureState.capturedCount.toFloat() /
                    captureState.totalFrames.coerceAtLeast(1).toFloat()
                CircularProgressIndicator(
                    progress = { progress },
                    color = AccentBlue,
                    trackColor = Color.White.copy(alpha = 0.2f),
                    strokeWidth = 4.dp,
                    modifier = Modifier.size(74.dp)
                )
            } else if (captureState is CaptureProgressState.ProcessingPhoto) {
                CircularProgressIndicator(
                    color = AccentBlue,
                    strokeWidth = 4.dp,
                    modifier = Modifier.size(74.dp)
                )
            }

            if (cameraMode == CameraMode.VIDEO) {
                Box(
                    modifier = Modifier
                        .size(if (isRecording) 28.dp else 56.dp)
                        .clip(if (isRecording) RoundedCornerShape(6.dp) else CircleShape)
                        .background(Color(0xFFFF4040))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(if (isBusy) AccentBlue.copy(alpha = 0.85f) else Color.White)
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(CameraSurfaceElevated)
                .clickable { onSecondaryActionClick() }
        ) {
            Icon(
                imageVector = if (hasManualBox) Icons.Rounded.Close else Icons.Rounded.FlipCameraAndroid,
                contentDescription = if (hasManualBox) "Limpar seleção" else "Trocar câmera",
                tint = TextPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun PhotoThumbnailButton(
    lastPhoto: CapturedPhoto?,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var thumbBitmap by remember(lastPhoto?.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(lastPhoto?.uri, lastPhoto?.isVideo) {
        val uri = lastPhoto?.uri
        if (uri == null || lastPhoto.isVideo) {
            thumbBitmap = null
            return@LaunchedEffect
        }
        thumbBitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(CameraSurfaceElevated)
            .clickable(enabled = lastPhoto != null) { onClick() }
    ) {
        val bmp = thumbBitmap
        if (lastPhoto?.isVideo == true) {
            Icon(
                imageVector = Icons.Rounded.Videocam,
                contentDescription = "Último vídeo",
                tint = AccentBlue,
                modifier = Modifier.size(22.dp)
            )
        } else if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Última foto",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Camera,
                contentDescription = "Galeria",
                tint = TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun SettingsModalDialog(
    showGrid: Boolean,
    isFrontCamera: Boolean,
    sensorCaps: SensorCapabilities?,
    libPatcher: LibPatcherConfig,
    exposureCompNormalized: Float,
    manualExposureEnabled: Boolean,
    manualIso: Int,
    manualShutterMs: Float,
    rootCameraEnabled: Boolean,
    rootStatus: RootCameraStatus?,
    advancedConfig: AdvancedCompPhotoConfig,
    xmlProfiles: List<ProcessingXmlProfile>,
    onToggleGrid: (Boolean) -> Unit,
    onUpdateLibPatcher: (LibPatcherConfig) -> Unit,
    onResetLibPatcher: () -> Unit,
    onChangeExposureComp: (Float) -> Unit,
    onToggleManualExposure: (Boolean) -> Unit,
    onChangeManualIso: (Int) -> Unit,
    onChangeManualShutterMs: (Float) -> Unit,
    onToggleRootCamera: (Boolean) -> Unit,
    onUpdateAdvancedConfig: (AdvancedCompPhotoConfig) -> Unit,
    onApplyXmlProfile: (ProcessingXmlProfile) -> Unit,
    onRefreshXmlProfiles: (List<ProcessingXmlProfile>) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(CameraBgDeep)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar da aba de Configurações
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CameraSurface)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowBack,
                            contentDescription = "Voltar",
                            tint = TextPrimary
                        )
                    }
                    Text(
                        text = "Configurações",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("Concluído", color = AccentBlue, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grade (Regra dos Terços)", color = TextPrimary, fontSize = 14.sp)
                    Switch(
                        checked = showGrid,
                        onCheckedChange = onToggleGrid,
                        colors = SwitchDefaults.colors(checkedThumbColor = AccentBlue)
                    )
                }

                // Controle Manual (Camera2)
                Text(
                    text = "Exposição & Controle Manual",
                    color = AccentBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                PatcherSlider(
                    label = "Compensação EV",
                    value = exposureCompNormalized,
                    range = -1f..1f,
                    valueFormat = "%.2f",
                    onValueChange = onChangeExposureComp
                )

                if (sensorCaps?.supportsManualSensor == true) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("ISO & Obturador Manual", color = TextPrimary, fontSize = 13.sp)
                        Switch(
                            checked = manualExposureEnabled,
                            onCheckedChange = onToggleManualExposure,
                            colors = SwitchDefaults.colors(checkedThumbColor = AccentBlue)
                        )
                    }
                    if (manualExposureEnabled) {
                        val minIso = (sensorCaps.isoRange?.lower ?: 100).toFloat()
                        val maxIso = (sensorCaps.isoRange?.upper ?: 3200).coerceAtMost(6400).toFloat()
                            .coerceAtLeast(minIso + 100f)
                        PatcherSlider(
                            label = "ISO",
                            value = manualIso.toFloat().coerceIn(minIso, maxIso),
                            range = minIso..maxIso,
                            valueFormat = "%.0f",
                            onValueChange = { onChangeManualIso(it.toInt()) }
                        )
                        PatcherSlider(
                            label = "Obturador (ms)",
                            value = manualShutterMs.coerceIn(1f, 250f),
                            range = 1f..250f,
                            valueFormat = "%.0f ms",
                            onValueChange = onChangeManualShutterMs
                        )
                    }
                }




                // Advanced Computational Photography & Configurações XML (opcionais)
                AdvancedCompPhotoSettingsSection(
                    config = advancedConfig,
                    libPatcher = libPatcher,
                    sensorCaps = sensorCaps,
                    xmlProfiles = xmlProfiles,
                    onUpdateConfig = onUpdateAdvancedConfig,
                    onApplyXmlProfile = onApplyXmlProfile,
                    onRefreshXmlProfiles = onRefreshXmlProfiles
                )

                // Modo Root (su / Magisk / KernelSU)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Suporte Root (HAL3 opcional)",
                            color = TextPrimary,
                            fontSize = 13.sp
                        )
                        Text(
                            text = rootStatus?.statusMessage
                                ?: "Usa permissão su para ajustes HAL3 (opcional; IA não exige root)",
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                    Switch(
                        checked = rootCameraEnabled,
                        onCheckedChange = onToggleRootCamera,
                        colors = SwitchDefaults.colors(checkedThumbColor = AccentBlue)
                    )
                }

                // Créditos
                val settingsContext = LocalContext.current
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CameraSurfaceElevated)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Créditos",
                        color = AccentBlue,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        onClick = {
                            runCatching {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://www.instagram.com/marcos.venicios.0017/")
                                )
                                settingsContext.startActivity(intent)
                            }.onFailure {
                                Toast.makeText(
                                    settingsContext,
                                    "Não foi possível abrir o Instagram",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentBlue,
                            contentColor = Color(0xFF061321)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Instagram @marcos.venicios.0017",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
fun PhotoPreviewDialog(
    photo: CapturedPhoto,
    onPhotoUpdated: (CapturedPhoto) -> Unit,
    onPhotoDeleted: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentPhoto by remember(photo) { mutableStateOf(photo) }
    var bitmap by remember(currentPhoto.uri) { mutableStateOf<Bitmap?>(null) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showImageEditor by remember { mutableStateOf(false) }
    var fileInfo by remember { mutableStateOf<PhotoFileInfo?>(null) }

    LaunchedEffect(currentPhoto.uri, currentPhoto.isVideo) {
        if (currentPhoto.isVideo) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(currentPhoto.uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
        }
        fileInfo = MultiFrameHdrProcessor.readPhotoInfo(context, currentPhoto.uri)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Column {
                    Text(
                        text = currentPhoto.modeLabel,
                        color = AccentBlue,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (currentPhoto.isVideo) {
                            "Vídeo salvo na Galeria"
                        } else {
                            "Empilhamento de ${currentPhoto.frameCount} quadros salvo na Galeria"
                        },
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Fechar",
                        tint = Color.White
                    )
                }
            }

            // Main photo preview
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val bmp = bitmap
                if (currentPhoto.isVideo) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Videocam,
                            contentDescription = null,
                            tint = AccentBlue,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Vídeo MP4 salvo em Movies/LuminaCam", color = TextPrimary, fontSize = 14.sp)
                    }
                } else if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Foto capturada",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp)
                    )
                } else {
                    CircularProgressIndicator(color = AccentBlue)
                }


            }


            // Bottom action bar: Apagar, Compartilhar, Editar, Informações
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CameraSurface)
                    .padding(vertical = 10.dp, horizontal = 8.dp)
            ) {
                ViewerActionButton(
                    icon = Icons.Rounded.Delete,
                    label = "Apagar",
                    tint = TextPrimary
                ) {
                    scope.launch {
                        val deleted = MultiFrameHdrProcessor.deleteFromGallery(context, currentPhoto.uri)
                        if (deleted) {
                            Toast.makeText(context, "Foto apagada", Toast.LENGTH_SHORT).show()
                            onPhotoDeleted()
                        } else {
                            Toast.makeText(context, "Não foi possível apagar", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                ViewerActionButton(
                    icon = Icons.Rounded.Share,
                    label = "Compartilhar",
                    tint = TextPrimary
                ) {
                    val mime = if (currentPhoto.isVideo) "video/mp4" else "image/jpeg"
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, currentPhoto.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Compartilhar com"))
                }

                ViewerActionButton(
                    icon = Icons.Rounded.Tune,
                    label = "Editar",
                    tint = AccentBlue,
                    enabled = !currentPhoto.isVideo
                ) {
                    showImageEditor = true
                }

                ViewerActionButton(
                    icon = Icons.Rounded.Info,
                    label = "Info",
                    tint = TextPrimary
                ) {
                    showInfoDialog = true
                }
            }
        }
    }

    if (showImageEditor && !currentPhoto.isVideo) {
        ImageEditorDialog(
            sourceUri = currentPhoto.uri,
            onSaved = { newUri ->
                val updated = currentPhoto.copy(
                    uri = newUri,
                    modeLabel = "Editado",
                    timestampMillis = System.currentTimeMillis()
                )
                currentPhoto = updated
                onPhotoUpdated(updated)
                showImageEditor = false
            },
            onDismiss = { showImageEditor = false }
        )
    }

    if (showInfoDialog) {
        val dateStr = remember(currentPhoto.timestampMillis) {
            SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                .format(Date(currentPhoto.timestampMillis))
        }
        val info = fileInfo
        val sizeText = if (info != null && info.sizeBytes > 0) {
            val kb = info.sizeBytes / 1024.0
            if (kb > 1024) String.format(Locale.getDefault(), "%.2f MB", kb / 1024.0)
            else String.format(Locale.getDefault(), "%.0f KB", kb)
        } else "—"

        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = CameraSurface,
            title = { Text("Informações da Mídia", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Modo: ${currentPhoto.modeLabel}", color = TextPrimary, fontSize = 13.sp)
                    Text("Quadros empilhados: ${currentPhoto.frameCount}", color = TextPrimary, fontSize = 13.sp)
                    if (info != null && info.width > 0) {
                        Text("Resolução: ${info.width} × ${info.height} px", color = TextPrimary, fontSize = 13.sp)
                    }
                    Text("Tamanho: $sizeText", color = TextPrimary, fontSize = 13.sp)
                    Text("Data: $dateStr", color = TextSecondary, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text("Fechar", color = AccentBlue)
                }
            }
        )
    }
}

@Composable
private fun ViewerActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = if (enabled) tint else tint.copy(alpha = 0.35f),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun PatcherSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueFormat: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = label, color = TextPrimary, fontSize = 12.sp)
            Text(
                text = String.format(Locale.getDefault(), valueFormat, value),
                color = AccentBlue,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AccentBlue,
                activeTrackColor = AccentBlue
            )
        )
    }
}
