package com.luminacam.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.luminacam.app.model.ColorBoostTarget
import com.luminacam.app.model.ImageEditorParams
import com.luminacam.app.model.NormalizedRect
import com.luminacam.app.model.PhotoFilterPreset
import com.luminacam.app.processing.MultiFrameHdrProcessor
import com.luminacam.app.ui.theme.AccentYellow
import com.luminacam.app.ui.theme.CameraSurface
import com.luminacam.app.ui.theme.CameraSurfaceElevated
import com.luminacam.app.ui.theme.TextPrimary
import com.luminacam.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

private enum class EditorTab(val label: String, val icon: ImageVector) {
    CROP("Cortar", Icons.Rounded.Crop),
    LIGHT("Luz", Icons.Rounded.Tune),
    COLOR("Cores", Icons.Rounded.Palette),
    EFFECTS("Efeitos", Icons.Rounded.AutoFixHigh),
    GRADIENT("Degradê", Icons.Rounded.Gradient)
}

@Composable
fun ImageEditorDialog(
    sourceUri: Uri,
    onSaved: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var basePreviewBitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var renderedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var params by remember { mutableStateOf(ImageEditorParams()) }
    var activeTab by remember { mutableStateOf(EditorTab.LIGHT) }
    var compareOriginal by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    // Load fast 960px working copy for smooth real-time editing
    LaunchedEffect(sourceUri) {
        basePreviewBitmap = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(sourceUri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                var sample = 1
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxSide / sample > 960) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(sourceUri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            }.getOrNull()
        }
    }

    // Re-render live preview whenever params or activeTab changes
    LaunchedEffect(basePreviewBitmap, params, activeTab, compareOriginal) {
        val base = basePreviewBitmap ?: return@LaunchedEffect
        if (compareOriginal) {
            renderedBitmap = base
            return@LaunchedEffect
        }
        val applyCrop = activeTab != EditorTab.CROP
        val result = withContext(Dispatchers.Default) {
            MultiFrameHdrProcessor.renderEditorPreviewBitmap(base, params, applyCrop = applyCrop)
        }
        renderedBitmap = result
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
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
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                IconButton(onClick = { if (!isSaving) onDismiss() }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = Color.White)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { compareOriginal = !compareOriginal }) {
                        Icon(
                            imageVector = Icons.Rounded.Compare,
                            contentDescription = "Comparar original",
                            tint = if (compareOriginal) AccentYellow else TextPrimary
                        )
                    }
                    IconButton(onClick = { params = ImageEditorParams() }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Resetar",
                            tint = TextPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Button(
                        enabled = !isSaving && basePreviewBitmap != null,
                        onClick = {
                            scope.launch {
                                isSaving = true
                                val savedUri = MultiFrameHdrProcessor.applyFullEditorAndSave(
                                    context = context,
                                    sourceUri = sourceUri,
                                    params = params
                                )
                                isSaving = false
                                if (savedUri != null) {
                                    Toast.makeText(context, "Imagem editada salva na Galeria!", Toast.LENGTH_SHORT).show()
                                    onSaved(savedUri)
                                } else {
                                    Toast.makeText(context, "Erro ao salvar imagem", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentYellow,
                            contentColor = Color.Black
                        )
                    ) {
                        Text("Salvar", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }

            // Preview area with interactive Crop or Gradient Line overlay
            BoxWithConstraints(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                val bmp = renderedBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Pré-visualização da edição",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator(color = AccentYellow)
                }

                // Interactive Crop Box when CROP tab is active
                if (activeTab == EditorTab.CROP && !compareOriginal) {
                    val crop = params.cropRect
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(crop) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val nx = change.position.x / w
                                    val ny = change.position.y / h
                                    val dx = dragAmount.x / w
                                    val dy = dragAmount.y / h

                                    val nearLeft = abs(nx - crop.left) < 0.09f
                                    val nearRight = abs(nx - crop.right) < 0.09f
                                    val nearTop = abs(ny - crop.top) < 0.09f
                                    val nearBottom = abs(ny - crop.bottom) < 0.09f

                                    val next = when {
                                        nearLeft || nearRight || nearTop || nearBottom -> {
                                            val nl = if (nearLeft) (crop.left + dx).coerceIn(0f, crop.right - 0.15f) else crop.left
                                            val nr = if (nearRight) (crop.right + dx).coerceIn(nl + 0.15f, 1f) else crop.right
                                            val nt = if (nearTop) (crop.top + dy).coerceIn(0f, crop.bottom - 0.15f) else crop.top
                                            val nb = if (nearBottom) (crop.bottom + dy).coerceIn(nt + 0.15f, 1f) else crop.bottom
                                            NormalizedRect(nl, nt, nr, nb)
                                        }
                                        else -> {
                                            val cw = crop.right - crop.left
                                            val ch = crop.bottom - crop.top
                                            val nl = (crop.left + dx).coerceIn(0f, 1f - cw)
                                            val nt = (crop.top + dy).coerceIn(0f, 1f - ch)
                                            NormalizedRect(nl, nt, nl + cw, nt + ch)
                                        }
                                    }
                                    params = params.copy(cropRect = next)
                                }
                            }
                    ) {
                        val l = crop.left * size.width
                        val t = crop.top * size.height
                        val r = crop.right * size.width
                        val b = crop.bottom * size.height

                        // Dim outside crop
                        drawRect(Color.Black.copy(alpha = 0.45f), Offset(0f, 0f), Size(size.width, t))
                        drawRect(Color.Black.copy(alpha = 0.45f), Offset(0f, b), Size(size.width, size.height - b))
                        drawRect(Color.Black.copy(alpha = 0.45f), Offset(0f, t), Size(l, b - t))
                        drawRect(Color.Black.copy(alpha = 0.45f), Offset(r, t), Size(size.width - r, b - t))

                        drawRect(
                            color = AccentYellow,
                            topLeft = Offset(l, t),
                            size = Size(r - l, b - t),
                            style = Stroke(width = 2.dp.toPx())
                        )

                        // Corner handles
                        val handleRadius = 6.dp.toPx()
                        listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { pt ->
                            drawCircle(color = AccentYellow, radius = handleRadius, center = pt)
                        }
                    }
                }

                // Interactive Graduated Line overlay when GRADIENT tab is active
                if (activeTab == EditorTab.GRADIENT && params.gradient.enabled && !compareOriginal) {
                    val grad = params.gradient
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(grad.lineY) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val newY = (grad.lineY + dragAmount.y / h).coerceIn(0.08f, 0.92f)
                                    params = params.copy(gradient = grad.copy(lineY = newY))
                                }
                            }
                    ) {
                        val cy = grad.lineY * size.height
                        val featherHalfPx = (grad.feather * 0.5f) * size.height
                        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)

                        // Top & bottom feather bounds
                        drawLine(
                            color = Color.White.copy(alpha = 0.5f),
                            start = Offset(0f, (cy - featherHalfPx).coerceIn(0f, size.height)),
                            end = Offset(size.width, (cy - featherHalfPx).coerceIn(0f, size.height)),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = dash
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.5f),
                            start = Offset(0f, (cy + featherHalfPx).coerceIn(0f, size.height)),
                            end = Offset(size.width, (cy + featherHalfPx).coerceIn(0f, size.height)),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = dash
                        )

                        // Main draggable center line
                        drawLine(
                            color = AccentYellow,
                            start = Offset(0f, cy),
                            end = Offset(size.width, cy),
                            strokeWidth = 2.6.dp.toPx()
                        )
                        drawCircle(
                            color = AccentYellow,
                            radius = 10.dp.toPx(),
                            center = Offset(size.width / 2f, cy)
                        )
                        drawCircle(
                            color = Color.Black,
                            radius = 4.dp.toPx(),
                            center = Offset(size.width / 2f, cy)
                        )
                    }
                }

                if (isSaving) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.6f))
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = AccentYellow)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Salvando em resolução máxima...", color = AccentYellow, fontSize = 13.sp)
                        }
                    }
                }
            }

            // Tool controls panel for the active tab
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CameraSurface)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                when (activeTab) {
                    EditorTab.CROP -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            EditorChip("Livre", false) {
                                params = params.copy(cropRect = NormalizedRect(0f, 0f, 1f, 1f))
                            }
                            EditorChip("1:1", false) {
                                params = params.copy(cropRect = centeredAspectCrop(basePreviewBitmap, 1f))
                            }
                            EditorChip("3:4", false) {
                                params = params.copy(cropRect = centeredAspectCrop(basePreviewBitmap, 3f / 4f))
                            }
                            EditorChip("4:3", false) {
                                params = params.copy(cropRect = centeredAspectCrop(basePreviewBitmap, 4f / 3f))
                            }
                            EditorChip("16:9", false) {
                                params = params.copy(cropRect = centeredAspectCrop(basePreviewBitmap, 16f / 9f))
                            }
                            TextButton(onClick = {
                                params = params.copy(rotationDegrees = (params.rotationDegrees + 90) % 360)
                            }) {
                                Icon(Icons.Rounded.RotateRight, contentDescription = null, tint = AccentYellow, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Girar 90°", color = AccentYellow, fontSize = 12.sp)
                            }
                        }
                        Text(
                            text = "Arraste as bordas ou o quadro amarelo na foto para cortar",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    EditorTab.LIGHT -> {
                        Column(
                            modifier = Modifier
                                .height(155.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            EditorValueSlider("Brilho", params.brightness, -0.30f..0.30f, "%.2f") {
                                params = params.copy(brightness = it)
                            }
                            EditorValueSlider("Contraste", params.contrast, 0.65f..1.55f, "%.2f") {
                                params = params.copy(contrast = it)
                            }
                            EditorValueSlider("Sombras", params.shadowLift, 0f..0.40f, "%.2f") {
                                params = params.copy(shadowLift = it)
                            }
                            EditorValueSlider("Altas Luzes", params.highlights, -0.35f..0.35f, "%.2f") {
                                params = params.copy(highlights = it)
                            }
                            EditorValueSlider("Nitidez", params.sharpness, 0f..0.85f, "%.2f") {
                                params = params.copy(sharpness = it)
                            }
                        }
                    }

                    EditorTab.COLOR -> {
                        Column(
                            modifier = Modifier
                                .height(175.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            EditorValueSlider("Saturação", params.saturation, 0.2f..1.8f, "%.2f") {
                                params = params.copy(saturation = it)
                            }
                            EditorValueSlider("Temperatura", params.temperature, -0.12f..0.12f, "%.2f") {
                                params = params.copy(temperature = it)
                            }
                            EditorValueSlider("Matiz", params.tint, -0.08f..0.08f, "%.2f") {
                                params = params.copy(tint = it)
                            }
                            Text(
                                text = "Realçar cor específica",
                                color = AccentYellow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                ColorBoostTarget.entries.forEach { target ->
                                    EditorChip(target.label, params.colorBoostTarget == target) {
                                        params = params.copy(colorBoostTarget = target)
                                    }
                                }
                            }
                            if (params.colorBoostTarget != ColorBoostTarget.NONE) {
                                EditorValueSlider("Intensidade", params.colorBoostAmount, 0f..0.85f, "%.2f") {
                                    params = params.copy(colorBoostAmount = it)
                                }
                            }
                        }
                    }

                    EditorTab.EFFECTS -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(vertical = 8.dp)
                        ) {
                            PhotoFilterPreset.entries.forEach { preset ->
                                EditorChip(preset.label, params.filterPreset == preset) {
                                    params = params.copy(filterPreset = preset)
                                }
                            }
                        }
                    }

                    EditorTab.GRADIENT -> {
                        val grad = params.gradient
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Linha de Degradê (arraste na foto)",
                                color = AccentYellow,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (grad.enabled) {
                                    IconButton(
                                        onClick = {
                                            params = params.copy(
                                                gradient = grad.copy(
                                                    topExposure = grad.bottomExposure,
                                                    bottomExposure = grad.topExposure
                                                )
                                            )
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.SwapVert,
                                            contentDescription = "Inverter lado",
                                            tint = AccentYellow,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Switch(
                                    checked = grad.enabled,
                                    onCheckedChange = {
                                        params = params.copy(gradient = grad.copy(enabled = it))
                                    },
                                    colors = SwitchDefaults.colors(checkedThumbColor = AccentYellow)
                                )
                            }
                        }
                        if (grad.enabled) {
                            Column(
                                modifier = Modifier
                                    .height(130.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                EditorValueSlider("Parte Superior", grad.topExposure, -0.45f..0.45f, "%.2f") {
                                    params = params.copy(gradient = grad.copy(topExposure = it))
                                }
                                EditorValueSlider("Parte Inferior", grad.bottomExposure, -0.45f..0.45f, "%.2f") {
                                    params = params.copy(gradient = grad.copy(bottomExposure = it))
                                }
                                EditorValueSlider("Suavidade", grad.feather, 0.08f..0.55f, "%.2f") {
                                    params = params.copy(gradient = grad.copy(feather = it))
                                }
                            }
                        }
                    }
                }
            }

            // Bottom editor tabs
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E0E10))
                    .padding(vertical = 8.dp)
            ) {
                EditorTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { activeTab = tab }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = if (selected) AccentYellow else TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            color = if (selected) AccentYellow else TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}

private fun centeredAspectCrop(bitmap: Bitmap?, targetRatio: Float): NormalizedRect {
    if (bitmap == null || bitmap.height <= 0) return NormalizedRect(0.1f, 0.1f, 0.9f, 0.9f)
    val currentRatio = bitmap.width.toFloat() / bitmap.height.toFloat()
    return if (currentRatio > targetRatio) {
        val normW = (targetRatio / currentRatio).coerceIn(0.15f, 1f)
        val margin = (1f - normW) / 2f
        NormalizedRect(margin, 0f, 1f - margin, 1f)
    } else {
        val normH = (currentRatio / targetRatio).coerceIn(0.15f, 1f)
        val margin = (1f - normH) / 2f
        NormalizedRect(0f, margin, 1f, 1f - margin)
    }
}

@Composable
private fun EditorChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) AccentYellow else CameraSurfaceElevated)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun EditorValueSlider(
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
                color = AccentYellow,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AccentYellow,
                activeTrackColor = AccentYellow
            )
        )
    }
}
