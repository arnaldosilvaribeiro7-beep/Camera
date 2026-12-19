package com.luminacam.app.processing

import android.graphics.Bitmap
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 16 perfis fotográficos (sem modo HDR) com controle independente de intensidade
 * e ajustes sutis que preservam texturas e naturalidade.
 */
enum class PhotographicStyle(
    val label: String,
    val contrast: Float,
    val saturation: Float,
    val brightness: Float,
    val warmth: Float,
    val gamma: Float,
    val blackLift: Float,
    val previewOverlayArgb: Long = 0x00000000L
) {
    NATURAL("Natural", 1.00f, 1.00f, 0.00f, 0.00f, 1.00f, 0.00f),
    NATURAL_ENHANCED("Natural aprimorado", 1.06f, 1.08f, 0.01f, 0.01f, 1.02f, 0.00f),
    CINEMA("Cinema", 1.14f, 0.88f, -0.02f, 0.04f, 0.96f, 0.03f, 0x18102028L),
    PORTRAIT("Retrato", 0.98f, 1.02f, 0.02f, 0.03f, 1.05f, 0.01f, 0x10281810L),
    LANDSCAPE("Paisagem", 1.10f, 1.18f, 0.00f, -0.01f, 1.01f, 0.00f),
    NIGHT("Noturno", 1.08f, 0.94f, 0.05f, -0.04f, 1.14f, 0.00f, 0x1A0B1830L),
    COOL("Frio", 1.03f, 0.98f, 0.00f, -0.09f, 1.00f, 0.00f, 0x1A0A2848L),
    WARM("Quente", 1.03f, 1.06f, 0.01f, 0.09f, 1.01f, 0.00f, 0x1A482808L),
    VINTAGE("Vintage", 0.95f, 0.78f, 0.01f, 0.07f, 0.98f, 0.05f, 0x22382812L),
    ANALOG("Analógico", 1.06f, 0.84f, 0.00f, 0.05f, 0.97f, 0.04f, 0x1C302418L),
    BW("Preto e branco", 1.15f, 0.00f, 0.00f, 0.00f, 1.00f, 0.00f, 0x33000000L),
    DRAMATIC("Dramático", 1.28f, 0.86f, -0.03f, -0.02f, 0.94f, 0.00f, 0x20000000L),
    VIVID("Vívido", 1.12f, 1.28f, 0.01f, 0.02f, 1.02f, 0.00f),
    SOFT("Suave", 0.90f, 0.92f, 0.03f, 0.02f, 1.06f, 0.04f),
    HIGH_CONTRAST("Alto contraste", 1.32f, 1.04f, -0.01f, 0.00f, 0.98f, 0.00f),
    LOW_CONTRAST("Baixo contraste", 0.82f, 0.95f, 0.02f, 0.00f, 1.04f, 0.03f);

    fun applyToBitmap(bitmap: Bitmap, intensity: Float = 1.0f) {
        if (this == NATURAL || intensity <= 0.02f) return
        val t = intensity.coerceIn(0f, 1.5f)
        val c = 1f + (contrast - 1f) * t
        val sat = (1f + (saturation - 1f) * t).coerceIn(0f, 2f)
        val bright = brightness * t
        val wShift = warmth * t
        val invGamma = 1f / (1f + (gamma - 1f) * t).coerceIn(0.65f, 1.5f)
        val lift = (blackLift * t).coerceIn(0f, 0.12f)

        val w = bitmap.width
        val h = bitmap.height
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val lut = FloatArray(256)
        for (v in 0..255) {
            var x = (v / 255f) + bright
            x = x.coerceIn(0f, 1f).pow(invGamma)
            x = (x - 0.5f) * c + 0.5f
            x = lift + x * (1f - lift)
            lut[v] = x.coerceIn(0f, 1f)
        }

        val rMul = (1f + wShift).coerceIn(0.75f, 1.25f)
        val bMul = (1f - wShift).coerceIn(0.75f, 1.25f)

        for (i in 0 until count) {
            val p = pixels[i]
            var r = lut[(p shr 16) and 0xFF] * rMul
            var g = lut[(p shr 8) and 0xFF]
            var b = lut[p and 0xFF] * bMul
            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            r = (luma + (r - luma) * sat).coerceIn(0f, 1f)
            g = (luma + (g - luma) * sat).coerceIn(0f, 1f)
            b = (luma + (b - luma) * sat).coerceIn(0f, 1f)
            pixels[i] = (0xFF shl 24) or
                ((r * 255f).roundToInt() shl 16) or
                ((g * 255f).roundToInt() shl 8) or
                (b * 255f).roundToInt()
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }
}
