package com.luminacam.app.model

import android.net.Uri

enum class CameraMode(val label: String) {
    PORTRAIT("Retrato"),
    PHOTO("Foto"),
    VIDEO("Vídeo"),
    PANORAMA("Panorama")
}

enum class CameraThemeFilter(val label: String) {
    NONE("Nenhum"),
    COOL("Um pouco frio"),
    WARM("Um pouco quente"),
    INVERTED("Invertido"),
    GRAYSCALE("Branco e cinza")
}

enum class SceneType(val label: String) {
    GENERAL("Assunto"),
    LANDSCAPE("Paisagem"),
    NATURE("Natureza"),
    PORTRAIT("Retrato"),
    LOW_LIGHT("Cena Noturna"),
    ARCHITECTURE("Arquitetura")
}

enum class AspectRatioMode(val label: String, val ratio: Float) {
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_1("1:1", 1f)
}

enum class FlashMode(val label: String) {
    OFF("Desligado"),
    AUTO("Automático"),
    ON("Ligado")
}

enum class TimerMode(val seconds: Int, val label: String) {
    OFF(0, "Desligado"),
    THREE(3, "3s"),
    FIVE(5, "5s"),
    TEN(10, "10s")
}

/**
 * Normalized bounding box in [0f..1f] coordinates relative to the viewfinder.
 */
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0.05f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.05f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun clamped(): NormalizedRect {
        val w = (right - left).coerceIn(0.10f, 0.94f)
        val h = (bottom - top).coerceIn(0.10f, 0.94f)
        val l = left.coerceIn(0.02f, 0.98f - w)
        val t = top.coerceIn(0.02f, 0.98f - h)
        return NormalizedRect(l, t, l + w, t + h)
    }

    fun lerpTo(target: NormalizedRect, alpha: Float): NormalizedRect {
        val a = alpha.coerceIn(0.05f, 1f)
        return NormalizedRect(
            left = left + (target.left - left) * a,
            top = top + (target.top - top) * a,
            right = right + (target.right - right) * a,
            bottom = bottom + (target.bottom - bottom) * a
        )
    }
}

data class NormalizedPoint(
    val x: Float,
    val y: Float
) {
    fun lerpTo(target: NormalizedPoint, alpha: Float): NormalizedPoint {
        val a = alpha.coerceIn(0.05f, 1f)
        return NormalizedPoint(
            x = x + (target.x - x) * a,
            y = y + (target.y - y) * a
        )
    }
}

data class SubjectTrackState(
    val isTracking: Boolean = false,
    val isManualOverride: Boolean = false,
    val label: String = "Assunto",
    val sceneType: SceneType = SceneType.GENERAL,
    val box: NormalizedRect? = null,
    val targetFocalPoint: NormalizedPoint? = null,
    val trackingId: Int? = null,
    val isAligned: Boolean = false,
    val isLandscapeTarget: Boolean = false,
    val suggestedZoom: Float? = null,
    val directionHint: String = ""
)

sealed class CaptureProgressState {
    data object Idle : CaptureProgressState()
    data class Countdown(val remainingSeconds: Int) : CaptureProgressState()
    data class CapturingFrames(
        val capturedCount: Int,
        val totalFrames: Int,
        val stageLabel: String = "Capturando"
    ) : CaptureProgressState()

    data class ProcessingPhoto(val stageLabel: String) : CaptureProgressState()
    data class RecordingVideo(val elapsedSeconds: Int) : CaptureProgressState()
    data class CapturingPanorama(val stepsDone: Int, val totalSteps: Int) : CaptureProgressState()
    data class Error(val message: String) : CaptureProgressState()
}

data class CapturedPhoto(
    val uri: Uri,
    val frameCount: Int,
    val timestampMillis: Long,
    val isVideo: Boolean = false,
    val modeLabel: String = "Foto"
)

data class CompositionCoachState(
    val suggestion: String = "Aponte para o assunto para analisar o enquadramento"
)

data class PhotoEditParams(
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val shadowLift: Float = 0f
)

enum class PhotoFilterPreset(val label: String) {
    NONE("Normal"),
    VIVID("Vívido"),
    CINEMA("Cinema"),
    WARM("Quente"),
    COOL("Frio"),
    BW_CONTRAST("P&B"),
    VINTAGE("Vintage"),
    DRAMATIC("Dramático")
}

enum class ColorBoostTarget(val label: String) {
    NONE("Nenhuma"),
    RED("Vermelho"),
    GREEN("Verde"),
    BLUE("Azul"),
    YELLOW("Amarelo")
}

data class GradientLineConfig(
    val enabled: Boolean = false,
    val lineY: Float = 0.5f,
    val topExposure: Float = -0.18f,
    val bottomExposure: Float = 0.14f,
    val feather: Float = 0.22f
)

data class ImageEditorParams(
    val cropRect: NormalizedRect = NormalizedRect(0f, 0f, 1f, 1f),
    val rotationDegrees: Int = 0,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val shadowLift: Float = 0f,
    val highlights: Float = 0f,
    val sharpness: Float = 0f,
    val saturation: Float = 1f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val colorBoostTarget: ColorBoostTarget = ColorBoostTarget.NONE,
    val colorBoostAmount: Float = 0.35f,
    val filterPreset: PhotoFilterPreset = PhotoFilterPreset.NONE,
    val gradient: GradientLineConfig = GradientLineConfig()
)
