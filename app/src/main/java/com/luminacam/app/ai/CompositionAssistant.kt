package com.luminacam.app.ai

import com.luminacam.app.model.NormalizedPoint
import com.luminacam.app.model.NormalizedRect
import com.luminacam.app.model.SceneType
import com.luminacam.app.model.SubjectTrackState
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Assistente Inteligente de Composição (inspirado no Framed, 100% offline).
 *
 * Transparência técnica:
 * Combina inferência neural local (ML Kit Object Detection quando presente)
 * com heurísticas matemáticas de composição (Regra dos Terços, centralização
 * equilibrada, área ideal do assunto e nivelamento do horizonte).
 * Aplica suavização exponencial (lerp) para evitar que a moldura pisque.
 */
object CompositionAssistant {

    private val thirdsPoints = listOf(
        NormalizedPoint(1f / 3f, 1f / 3f),
        NormalizedPoint(2f / 3f, 1f / 3f),
        NormalizedPoint(1f / 3f, 2f / 3f),
        NormalizedPoint(2f / 3f, 2f / 3f)
    )

    fun evaluate(
        detectedBox: NormalizedRect?,
        detectedLabel: String,
        metrics: LocalCompositionAnalyzer.SceneMetrics,
        rollDegrees: Float,
        currentZoom: Float,
        previousState: SubjectTrackState
    ): Pair<SubjectTrackState, String> {
        val rawBox = detectedBox ?: return SubjectTrackState() to when {
            abs(rollDegrees) > 4.5f -> "Endireite levemente o aparelho"
            metrics.averageLuma < 52f -> "Ambiente escuro — mantenha a mão firme"
            metrics.blueSkyRatio > 0.30f -> "Boa paisagem — alinhe o horizonte no terço superior ou inferior"
            else -> "Aponte para o assunto para sugerir enquadramento"
        }

        val clampedRaw = rawBox.clamped()
        val smoothBox = previousState.box?.lerpTo(clampedRaw, 0.28f)?.clamped() ?: clampedRaw

        // Escolhe o ponto forte da regra dos terços mais próximo do centro do assunto
        val target = thirdsPoints.minByOrNull { pt ->
            hypot(pt.x - smoothBox.centerX, pt.y - smoothBox.centerY)
        } ?: NormalizedPoint(0.5f, 0.5f)

        val dx = target.x - smoothBox.centerX
        val dy = target.y - smoothBox.centerY
        val dist = hypot(dx, dy)
        val isAligned = dist < 0.085f && abs(rollDegrees) < 3.0f

        val directionHint = when {
            isAligned -> "Enquadramento equilibrado"
            abs(dx) >= abs(dy) && dx > 0.06f -> "Mova a câmera para a esquerda"
            abs(dx) >= abs(dy) && dx < -0.06f -> "Mova a câmera para a direita"
            dy > 0.06f -> "Incline levemente para cima"
            dy < -0.06f -> "Incline levemente para baixo"
            abs(rollDegrees) > 3.5f -> "Nivele o horizonte"
            else -> "Ajuste fino no enquadramento"
        }

        val area = smoothBox.width * smoothBox.height
        val suggestedZoom = when {
            area < 0.07f && currentZoom < 2.2f -> (currentZoom * 1.6f).coerceAtMost(3.0f)
            area > 0.68f && currentZoom > 1.15f -> 1.0f
            else -> null
        }

        val sceneType = when {
            metrics.averageLuma < 52f -> SceneType.LOW_LIGHT
            metrics.blueSkyRatio > 0.25f || metrics.greenRatio > 0.28f -> SceneType.LANDSCAPE
            else -> SceneType.GENERAL
        }

        val nextState = SubjectTrackState(
            isTracking = true,
            isManualOverride = false,
            label = detectedLabel.ifBlank { "Assunto" },
            sceneType = sceneType,
            box = smoothBox,
            targetFocalPoint = target,
            isAligned = isAligned,
            isLandscapeTarget = sceneType == SceneType.LANDSCAPE,
            suggestedZoom = suggestedZoom,
            directionHint = directionHint
        )

        val coachMsg = if (suggestedZoom != null) {
            "$directionHint • Zoom sugerido: ${String.format("%.1f", suggestedZoom)}x"
        } else {
            directionHint
        }
        return nextState to coachMsg
    }
}
