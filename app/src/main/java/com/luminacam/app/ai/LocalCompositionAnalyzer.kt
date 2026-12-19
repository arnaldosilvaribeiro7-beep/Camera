package com.luminacam.app.ai

import android.graphics.Bitmap
import com.luminacam.app.model.CameraMode
import com.luminacam.app.model.NormalizedPoint
import com.luminacam.app.model.NormalizedRect
import com.luminacam.app.model.SceneType
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

object LocalCompositionAnalyzer {

    val fixedCenterPoint = NormalizedPoint(0.5f, 0.5f)

    data class SceneMetrics(
        val averageLuma: Float,
        val topLuma: Float,
        val bottomLuma: Float,
        val greenRatio: Float,
        val blueSkyRatio: Float
    )

    data class AnalysisResult(
        val sceneType: SceneType,
        val focalPoint: NormalizedPoint,
        val isAligned: Boolean,
        val suggestedZoom: Float?,
        val suggestion: String
    )

    data class LandscapeSpotResult(
        val targetBox: NormalizedRect,
        val targetCenter: NormalizedPoint,
        val suggestedZoom: Float,
        val suggestion: String
    )

    fun classifyScene(
        metrics: SceneMetrics,
        hasDetectedObject: Boolean,
        cameraMode: CameraMode
    ): SceneType {
        if (cameraMode == CameraMode.PORTRAIT) return SceneType.PORTRAIT
        if (metrics.averageLuma < 42f) return SceneType.LOW_LIGHT
        if (metrics.blueSkyRatio > 0.20f && metrics.topLuma > metrics.bottomLuma + 16f) {
            return SceneType.LANDSCAPE
        }
        if (metrics.greenRatio > 0.26f && !hasDetectedObject) {
            return SceneType.NATURE
        }
        if (!hasDetectedObject && metrics.topLuma > 135f && abs(metrics.topLuma - metrics.bottomLuma) > 22f) {
            return SceneType.LANDSCAPE
        }
        return SceneType.GENERAL
    }

    /**
     * Scans a preview bitmap locally to find the richest, most scenic region of a landscape
     * (combining edge detail, color vibrancy, and Rule-of-Thirds balance).
     */
    fun findBestLandscapeSpot(bitmap: Bitmap): LandscapeSpotResult {
        val smallW = 96
        val smallH = 96
        val small = Bitmap.createScaledBitmap(bitmap, smallW, smallH, true)
        val pixels = IntArray(smallW * smallH)
        small.getPixels(pixels, 0, smallW, 0, 0, smallW, smallH)
        small.recycle()

        val gridCols = 4
        val gridRows = 4
        val cellW = smallW / gridCols
        val cellH = smallH / gridRows

        var bestCol = 1
        var bestRow = 1
        var bestScore = -1f

        for (r in 0 until gridRows) {
            for (c in 0 until gridCols) {
                var edgeSum = 0f
                var satSum = 0f
                var count = 0

                val yStart = (r * cellH).coerceAtLeast(1)
                val yEnd = ((r + 1) * cellH).coerceAtMost(smallH - 1)
                val xStart = (c * cellW).coerceAtLeast(1)
                val xEnd = ((c + 1) * cellW).coerceAtMost(smallW - 1)

                for (y in yStart until yEnd) {
                    for (x in xStart until xEnd) {
                        val p = pixels[y * smallW + x]
                        val pRight = pixels[y * smallW + x + 1]
                        val pDown = pixels[(y + 1) * smallW + x]

                        val rC = (p ushr 16) and 0xFF
                        val gC = (p ushr 8) and 0xFF
                        val bC = p and 0xFF
                        val luma = 0.299f * rC + 0.587f * gC + 0.114f * bC
                        val lumaR = 0.299f * ((pRight ushr 16) and 0xFF) + 0.587f * ((pRight ushr 8) and 0xFF) + 0.114f * (pRight and 0xFF)
                        val lumaD = 0.299f * ((pDown ushr 16) and 0xFF) + 0.587f * ((pDown ushr 8) and 0xFF) + 0.114f * (pDown and 0xFF)

                        edgeSum += abs(luma - lumaR) + abs(luma - lumaD)
                        val maxC = maxOf(rC, maxOf(gC, bC))
                        val minC = minOf(rC, minOf(gC, bC))
                        satSum += (maxC - minC)
                        count++
                    }
                }

                if (count > 0) {
                    // Slight preference for middle rows (horizon / scenic subjects)
                    val rowBonus = if (r in 1..2) 1.25f else 0.9f
                    val score = ((edgeSum / count) * 0.65f + (satSum / count) * 0.35f) * rowBonus
                    if (score > bestScore) {
                        bestScore = score
                        bestCol = c
                        bestRow = r
                    }
                }
            }
        }

        val cx = (bestCol + 0.5f) / gridCols
        val cy = (bestRow + 0.5f) / gridRows
        val box = NormalizedRect(
            left = cx - 0.18f,
            top = cy - 0.18f,
            right = cx + 0.18f,
            bottom = cy + 0.18f
        ).clamped()

        return LandscapeSpotResult(
            targetBox = box,
            targetCenter = NormalizedPoint(box.centerX, box.centerY),
            suggestedZoom = 1.6f,
            suggestion = "Melhor ângulo da paisagem marcado — mire o centro até lá"
        )
    }

    fun analyze(
        box: NormalizedRect?,
        subjectLabel: String,
        metrics: SceneMetrics,
        cameraMode: CameraMode,
        currentZoom: Float,
        isLandscapeTarget: Boolean = false
    ): AnalysisResult {
        val sceneType = classifyScene(metrics, hasDetectedObject = box != null, cameraMode = cameraMode)

        if (cameraMode == CameraMode.PANORAMA) {
            return AnalysisResult(
                sceneType = SceneType.LANDSCAPE,
                focalPoint = fixedCenterPoint,
                isAligned = true,
                suggestedZoom = null,
                suggestion = "Toque no obturador e gire a câmera devagar na horizontal"
            )
        }

        if (box == null) {
            val hint = when (sceneType) {
                SceneType.LANDSCAPE -> "Paisagem detectada — toque no ícone de Paisagem para enquadrar"
                SceneType.NATURE -> "Natureza detectada — toque no ícone de Paisagem para buscar o melhor ponto"
                SceneType.LOW_LIGHT -> "Pouca luz detectada — mantenha firme ao capturar"
                SceneType.PORTRAIT -> "Modo Retrato — centralize a pessoa na mira"
                else -> if (metrics.averageLuma > 215f) {
                    "Cena muito clara — HDR ativo para preservar realces"
                } else {
                    "Aponte para um objeto ou toque na tela para marcar"
                }
            }
            return AnalysisResult(
                sceneType = sceneType,
                focalPoint = fixedCenterPoint,
                isAligned = false,
                suggestedZoom = null,
                suggestion = hint
            )
        }

        // Fixed center crosshair at (0.5, 0.5): moving the camera brings the yellow box to the center!
        val dx = fixedCenterPoint.x - box.centerX
        val dy = fixedCenterPoint.y - box.centerY
        val distance = hypot(dx, dy)
        val aligned = distance < 0.065f
        val area = box.width * box.height

        val recommendedZoom = when {
            isLandscapeTarget && aligned -> 1.6f
            !isLandscapeTarget && area < 0.045f && currentZoom < 2.5f -> (currentZoom * 2.0f).coerceIn(1.5f, 4f)
            !isLandscapeTarget && area < 0.085f && currentZoom < 1.5f -> (currentZoom * 1.5f).coerceIn(1.3f, 2.5f)
            else -> null
        }

        val suggestion = when {
            isLandscapeTarget && aligned ->
                "Paisagem centralizada — zoom ajustado para o melhor enquadramento"
            isLandscapeTarget ->
                "Mova a câmera até levar o ponto da paisagem ao centro"
            aligned && recommendedZoom != null ->
                "Centralizado — aproxime (${String.format("%.1f", recommendedZoom)}x) para destacar $subjectLabel"
            aligned ->
                "$subjectLabel no centro — pronto para capturar com fundo desfocado"
            else ->
                buildDirectionHint(dx, dy)
        }

        return AnalysisResult(
            sceneType = sceneType,
            focalPoint = fixedCenterPoint,
            isAligned = aligned,
            suggestedZoom = recommendedZoom,
            suggestion = suggestion
        )
    }

    private fun buildDirectionHint(dx: Float, dy: Float): String {
        val horizontal = when {
            dx > 0.045f -> "para a esquerda"
            dx < -0.045f -> "para a direita"
            else -> ""
        }
        val vertical = when {
            dy > 0.045f -> "para cima"
            dy < -0.045f -> "para baixo"
            else -> ""
        }
        val direction = listOf(horizontal, vertical)
            .filter { it.isNotEmpty() }
            .joinToString(" e ")

        return if (direction.isNotEmpty()) {
            "Leve o centro até o objeto ($direction)"
        } else {
            "Ajuste levemente até encaixar no centro"
        }
    }
}
