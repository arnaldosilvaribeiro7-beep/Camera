package com.luminacam.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminacam.app.model.CameraMode
import com.luminacam.app.model.CaptureProgressState
import com.luminacam.app.model.NormalizedRect
import com.luminacam.app.model.SubjectTrackState
import com.luminacam.app.ui.theme.AccentBlue
import com.luminacam.app.ui.theme.AccentYellow
import com.luminacam.app.ui.theme.OverlayPillDark
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun ViewfinderOverlays(
    showGrid: Boolean,
    rollDegrees: Float,
    cameraMode: CameraMode,
    captureState: CaptureProgressState,
    subjectState: SubjectTrackState,
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float,
    onTapToFocusOrMark: (normX: Float, normY: Float) -> Unit,
    onAdjustBox: (NormalizedRect) -> Unit,
    onSelectZoom: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val rawBox = subjectState.box
    val rawFocal = subjectState.targetFocalPoint

    // Smooth spring animations so bounding box and alignment line glide fluidly instead of snapping
    val animLeft by animateFloatAsState(
        targetValue = rawBox?.left ?: 0.3f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "boxLeft"
    )
    val animTop by animateFloatAsState(
        targetValue = rawBox?.top ?: 0.3f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "boxTop"
    )
    val animRight by animateFloatAsState(
        targetValue = rawBox?.right ?: 0.7f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "boxRight"
    )
    val animBottom by animateFloatAsState(
        targetValue = rawBox?.bottom ?: 0.7f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "boxBottom"
    )
    val animFocalX = 0.5f
    val animFocalY = 0.5f

    val isLevel = abs(rollDegrees) < 1.6f
    val animRoll by animateFloatAsState(
        targetValue = if (isLevel) 0f else rollDegrees,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "horizonRoll"
    )
    val horizonLineAlpha by animateFloatAsState(
        targetValue = if (isLevel) 0f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "horizonAlpha"
    )

    val smoothBox = if (rawBox != null) {
        NormalizedRect(animLeft, animTop, animRight, animBottom).clamped()
    } else null

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    onTapToFocusOrMark(offset.x / w, offset.y / h)
                }
            }
    ) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val density = LocalDensity.current

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (showGrid) {
                val gridColor = Color.White.copy(alpha = 0.28f)
                val stroke = 1.dp.toPx()
                drawLine(
                    color = gridColor,
                    start = Offset(size.width / 3f, 0f),
                    end = Offset(size.width / 3f, size.height),
                    strokeWidth = stroke
                )
                drawLine(
                    color = gridColor,
                    start = Offset(size.width * 2f / 3f, 0f),
                    end = Offset(size.width * 2f / 3f, size.height),
                    strokeWidth = stroke
                )
                drawLine(
                    color = gridColor,
                    start = Offset(0f, size.height / 3f),
                    end = Offset(size.width, size.height / 3f),
                    strokeWidth = stroke
                )
                drawLine(
                    color = gridColor,
                    start = Offset(0f, size.height * 2f / 3f),
                    end = Offset(size.width, size.height * 2f / 3f),
                    strokeWidth = stroke
                )
            }

            // Center fixed vertical white tick (always visible as fixed camera center reference)
            val cx = size.width / 2f
            val cy = size.height / 2f
            val tickLen = 9.dp.toPx()
            drawLine(
                color = Color.White.copy(alpha = 0.92f),
                start = Offset(cx, cy + 3.dp.toPx()),
                end = Offset(cx, cy + 3.dp.toPx() + tickLen),
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Horizon level: 2 fixed white side lines + rotating yellow center bar that turns white and fades out when level
            if (horizonLineAlpha > 0.02f) {
                val innerGap = 54.dp.toPx()
                val sideLen = 28.dp.toPx()
                val levelStroke = 2.8.dp.toPx()

                drawLine(
                    color = Color.White.copy(alpha = 0.92f * horizonLineAlpha),
                    start = Offset(cx - innerGap - sideLen, cy),
                    end = Offset(cx - innerGap, cy),
                    strokeWidth = levelStroke,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.92f * horizonLineAlpha),
                    start = Offset(cx + innerGap, cy),
                    end = Offset(cx + innerGap + sideLen, cy),
                    strokeWidth = levelStroke,
                    cap = StrokeCap.Round
                )

                val rad = Math.toRadians(animRoll.toDouble())
                val halfBar = innerGap - 3.dp.toPx()
                val dx = (halfBar * cos(rad)).toFloat()
                val dy = (halfBar * sin(rad)).toFloat()
                val barColor = if (isLevel) Color.White else AccentYellow
                drawLine(
                    color = barColor.copy(alpha = 0.95f * horizonLineAlpha),
                    start = Offset(cx - dx, cy - dy),
                    end = Offset(cx + dx, cy + dy),
                    strokeWidth = levelStroke,
                    cap = StrokeCap.Round
                )
            }

            if (smoothBox != null && rawFocal != null) {
                val boxCenter = Offset(smoothBox.centerX * size.width, smoothBox.centerY * size.height)
                val targetCenter = Offset(animFocalX * size.width, animFocalY * size.height)

                val guideColor = if (subjectState.isAligned) {
                    Color(0xFF9DF068)
                } else {
                    AccentYellow
                }

                if (!subjectState.isAligned) {
                    drawLine(
                        color = guideColor.copy(alpha = 0.9f),
                        start = boxCenter,
                        end = targetCenter,
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                    )
                }

                val arm = 9.dp.toPx()
                drawLine(
                    color = guideColor,
                    start = Offset(targetCenter.x - arm, targetCenter.y),
                    end = Offset(targetCenter.x + arm, targetCenter.y),
                    strokeWidth = 2.dp.toPx()
                )
                drawLine(
                    color = guideColor,
                    start = Offset(targetCenter.x, targetCenter.y - arm),
                    end = Offset(targetCenter.x, targetCenter.y + arm),
                    strokeWidth = 2.dp.toPx()
                )
                drawCircle(
                    color = guideColor.copy(alpha = 0.45f),
                    radius = if (subjectState.isAligned) 7.dp.toPx() else 4.dp.toPx(),
                    center = targetCenter,
                    style = Stroke(width = 1.4.dp.toPx())
                )
            } else if (rawFocal != null && cameraMode != CameraMode.PANORAMA) {
                val targetCenter = Offset(animFocalX * size.width, animFocalY * size.height)
                val arm = 8.dp.toPx()
                drawLine(
                    color = AccentYellow.copy(alpha = 0.65f),
                    start = Offset(targetCenter.x - arm, targetCenter.y),
                    end = Offset(targetCenter.x + arm, targetCenter.y),
                    strokeWidth = 1.6.dp.toPx()
                )
                drawLine(
                    color = AccentYellow.copy(alpha = 0.65f),
                    start = Offset(targetCenter.x, targetCenter.y - arm),
                    end = Offset(targetCenter.x, targetCenter.y + arm),
                    strokeWidth = 1.6.dp.toPx()
                )
            }

            // Always draw the normal yellow (or green when aligned) rounded rectangle box
            if (smoothBox != null) {
                val boxColor = if (subjectState.isAligned) Color(0xFF9DF068) else AccentYellow
                val left = smoothBox.left * size.width
                val top = smoothBox.top * size.height
                val bw = smoothBox.width * size.width
                val bh = smoothBox.height * size.height
                val corner = 12.dp.toPx()

                drawRoundRect(
                    color = boxColor,
                    topLeft = Offset(left, top),
                    size = Size(bw, bh),
                    cornerRadius = CornerRadius(corner, corner),
                    style = Stroke(width = 2.6.dp.toPx())
                )
            }
        }

        // Draggable / Resizable Subject Box + Floating Label Pill
        if (smoothBox != null) {
            val boxLeftPx = (smoothBox.left * widthPx).roundToInt()
            val boxTopPx = (smoothBox.top * heightPx).roundToInt()
            val boxWidthPx = (smoothBox.width * widthPx).roundToInt()
            val boxHeightPx = (smoothBox.height * heightPx).roundToInt()

            val labelOffsetY = (boxTopPx - with(density) { 36.dp.roundToPx() }).coerceAtLeast(8)
            val labelOffsetX = boxLeftPx.coerceIn(8, (widthPx - 240).roundToInt().coerceAtLeast(8))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .offset { IntOffset(labelOffsetX, labelOffsetY) }
                    .clip(RoundedCornerShape(8.dp))
                    .background(OverlayPillDark)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = subjectState.label,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.SouthWest,
                    contentDescription = "Alinhamento",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(13.dp)
                )
            }

            Box(
                modifier = Modifier
                    .offset { IntOffset(boxLeftPx, boxTopPx) }
                    .size(
                        width = with(density) { boxWidthPx.toDp() },
                        height = with(density) { boxHeightPx.toDp() }
                    )
                    .pointerInput(rawBox) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val current = rawBox ?: return@detectDragGestures
                            val dx = dragAmount.x / widthPx
                            val dy = dragAmount.y / heightPx
                            onAdjustBox(
                                NormalizedRect(
                                    left = current.left + dx,
                                    top = current.top + dy,
                                    right = current.right + dx,
                                    bottom = current.bottom + dy
                                ).clamped()
                            )
                        }
                    }
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(26.dp)
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(AccentYellow.copy(alpha = 0.9f))
                        .pointerInput(rawBox) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val current = rawBox ?: return@detectDragGestures
                                val dx = dragAmount.x / widthPx
                                val dy = dragAmount.y / heightPx
                                onAdjustBox(
                                    NormalizedRect(
                                        left = current.left,
                                        top = current.top,
                                        right = (current.right + dx).coerceAtLeast(current.left + 0.12f),
                                        bottom = (current.bottom + dy).coerceAtLeast(current.top + 0.12f)
                                    ).clamped()
                                )
                            }
                        }
                )
            }
        }

        // Panorama capture progress bar
        if (captureState is CaptureProgressState.CapturingPanorama) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(OverlayPillDark)
                    .padding(12.dp)
            ) {
                Text(
                    text = "Panorama: gire devagar (${captureState.stepsDone}/${captureState.totalSteps})",
                    color = AccentYellow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = {
                        captureState.stepsDone.toFloat() / captureState.totalSteps.coerceAtLeast(1)
                    },
                    color = AccentYellow,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Bottom controls inside viewfinder: Smart Zoom suggestion chip + Zoom pill bar
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
        ) {
            val smartZoom = subjectState.suggestedZoom
            if (smartZoom != null && smartZoom <= maxZoom) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(OverlayPillDark)
                        .clickable { onSelectZoom(smartZoom.coerceIn(minZoom, maxZoom)) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ZoomIn,
                        contentDescription = null,
                        tint = AccentYellow,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Enquadrar assunto (${String.format("%.1f", smartZoom)}x)",
                        color = AccentYellow,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                val zoomSteps = listOf(0.5f, 1f, 2f, 4f, 8f)
                    .filter { it >= minZoom - 0.05f && it <= maxZoom + 0.05f }
                    .ifEmpty { listOf(1f, 2f, 4f) }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(OverlayPillDark)
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    zoomSteps.forEach { zoom ->
                        val clampedZoom = zoom.coerceIn(minZoom, maxZoom)
                        val isSelected = abs(currentZoom - clampedZoom) < 0.25f
                        val label = if (zoom < 1f) ".5x" else "${zoom.toInt()}x"
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) Color.White.copy(alpha = 0.22f)
                                    else Color.Transparent
                                )
                                .clickable { onSelectZoom(clampedZoom) }
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) AccentBlue else Color.White,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

            }
        }
    }
}
