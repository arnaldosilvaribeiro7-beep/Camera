package com.luminacam.app.processing

import android.content.Context
import android.graphics.Bitmap
import com.luminacam.app.ai.NeuralModelManager
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

enum class EffectCategory(val label: String) {
    NATURAL("Naturais"),
    CINEMATIC("Cinematográficos"),
    PORTRAIT("Retrato"),
    ATMOSPHERIC("Atmosféricos"),
    ARTISTIC("Artísticos")
}

/**
 * Biblioteca completa de 33 efeitos reais organizados em 5 categorias.
 * Cada efeito possui identidade visual própria e adapta contraste, sombras,
 * altas luzes, temperatura e atmosfera conforme a iluminação real da fotografia.
 */
enum class CinematicEffect(
    val id: String,
    val label: String,
    val category: EffectCategory,
    val contrast: Float,
    val saturation: Float,
    val brightness: Float,
    val warmth: Float,
    val gamma: Float,
    val blackLift: Float,
    val highlightRolloff: Float,
    val shadowTintR: Float = 0f,
    val shadowTintG: Float = 0f,
    val shadowTintB: Float = 0f,
    val highTintR: Float = 0f,
    val highTintG: Float = 0f,
    val highTintB: Float = 0f,
    val hazeAmount: Float = 0f,
    val skinProtect: Float = 0f,
    val mono: Boolean = false,
    val usesAdaptiveLightingAi: Boolean = false
) {
    // Naturais (6)
    ORIGINAL("original", "Original", EffectCategory.NATURAL, 1.00f, 1.00f, 0.00f, 0.00f, 1.00f, 0.00f, 0.00f),
    NATURAL("natural", "Natural", EffectCategory.NATURAL, 1.04f, 1.05f, 0.01f, 0.00f, 1.02f, 0.00f, 0.05f),
    VIVID("vivid", "Vívido", EffectCategory.NATURAL, 1.12f, 1.28f, 0.01f, 0.01f, 1.02f, 0.00f, 0.08f),
    SOFT("soft", "Suave", EffectCategory.NATURAL, 0.90f, 0.92f, 0.03f, 0.01f, 1.06f, 0.03f, 0.12f),
    NATURAL_CONTRAST("nat_contrast", "Contraste natural", EffectCategory.NATURAL, 1.16f, 1.04f, 0.00f, 0.00f, 0.99f, 0.00f, 0.10f),
    BALANCED_COLORS("balanced", "Cores equilibradas", EffectCategory.NATURAL, 1.03f, 1.08f, 0.01f, -0.01f, 1.03f, 0.01f, 0.08f),

    // Cinematográficos (10)
    TEAL_ORANGE("teal_orange", "Cinema Teal & Orange", EffectCategory.CINEMATIC, 1.18f, 1.08f, -0.01f, 0.03f, 0.97f, 0.02f, 0.18f, -0.08f, 0.04f, 0.10f, 0.10f, 0.03f, -0.07f, 0.04f, 0.65f, false, true),
    CINEMA_COOL("cinema_cool", "Cinema frio", EffectCategory.CINEMATIC, 1.14f, 0.90f, -0.01f, -0.07f, 0.98f, 0.02f, 0.16f, -0.05f, 0.01f, 0.09f, -0.02f, 0.01f, 0.05f, 0.05f, 0.50f, false, true),
    CINEMA_WARM("cinema_warm", "Cinema quente", EffectCategory.CINEMATIC, 1.13f, 1.04f, 0.01f, 0.08f, 1.01f, 0.02f, 0.14f, 0.04f, 0.01f, -0.04f, 0.09f, 0.04f, -0.05f, 0.04f, 0.55f, false, true),
    FILM_LOOK("film_look", "Film Look", EffectCategory.CINEMATIC, 1.09f, 0.88f, 0.00f, 0.03f, 0.98f, 0.05f, 0.22f, -0.02f, 0.02f, 0.03f, 0.05f, 0.02f, -0.03f, 0.06f, 0.60f, false, true),
    MOODY_CINEMA("moody_cinema", "Moody Cinema", EffectCategory.CINEMATIC, 1.24f, 0.78f, -0.05f, -0.02f, 0.92f, 0.03f, 0.24f, -0.04f, 0.01f, 0.05f, 0.04f, 0.02f, -0.02f, 0.07f, 0.55f, false, true),
    DRAMATIC_CINEMA("dramatic_cinema", "Dramatic Cinema", EffectCategory.CINEMATIC, 1.30f, 0.86f, -0.03f, 0.00f, 0.93f, 0.01f, 0.20f, -0.03f, 0.00f, 0.04f, 0.05f, 0.02f, -0.02f, 0.04f, 0.50f, false, true),
    NOIR_CINEMA("noir_cinema", "Noir Cinematográfico", EffectCategory.CINEMATIC, 1.36f, 0.00f, -0.04f, 0.00f, 0.92f, 0.03f, 0.25f, 0f, 0f, 0f, 0f, 0f, 0f, 0.05f, 0f, true, true),
    GOLDEN_HOUR("golden_hour", "Golden Hour Cinema", EffectCategory.CINEMATIC, 1.12f, 1.12f, 0.02f, 0.11f, 1.04f, 0.02f, 0.16f, 0.05f, 0.02f, -0.05f, 0.12f, 0.05f, -0.08f, 0.08f, 0.60f, false, true),
    BLUE_HOUR("blue_hour", "Blue Hour", EffectCategory.CINEMATIC, 1.14f, 0.94f, -0.02f, -0.10f, 0.97f, 0.02f, 0.18f, -0.07f, -0.01f, 0.12f, -0.03f, 0.02f, 0.08f, 0.06f, 0.45f, false, true),
    VINTAGE_CINEMA("vintage_cinema", "Vintage Cinema", EffectCategory.CINEMATIC, 1.02f, 0.76f, 0.01f, 0.06f, 0.98f, 0.07f, 0.22f, 0.03f, 0.02f, -0.02f, 0.07f, 0.04f, -0.05f, 0.07f, 0.50f, false, true),

    // Retrato (5)
    PORTRAIT_NATURAL("portrait_nat", "Portrait Natural", EffectCategory.PORTRAIT, 0.98f, 1.02f, 0.02f, 0.02f, 1.05f, 0.01f, 0.10f, 0f, 0f, 0f, 0.02f, 0.01f, -0.01f, 0.01f, 0.90f),
    PORTRAIT_WARM("portrait_warm", "Portrait Warm", EffectCategory.PORTRAIT, 1.00f, 1.06f, 0.03f, 0.06f, 1.06f, 0.01f, 0.12f, 0.02f, 0.01f, -0.02f, 0.06f, 0.03f, -0.04f, 0.02f, 0.90f),
    PORTRAIT_CINEMATIC("portrait_cine", "Portrait Cinematic", EffectCategory.PORTRAIT, 1.12f, 0.94f, 0.01f, 0.02f, 1.02f, 0.03f, 0.18f, -0.05f, 0.02f, 0.06f, 0.06f, 0.02f, -0.04f, 0.03f, 0.95f, false, true),
    SOFT_SKIN("soft_skin", "Soft Skin", EffectCategory.PORTRAIT, 0.94f, 0.96f, 0.03f, 0.02f, 1.08f, 0.03f, 0.14f, 0.01f, 0.01f, 0.00f, 0.02f, 0.01f, 0.00f, 0.04f, 0.95f),
    EDITORIAL("editorial", "Editorial Portrait", EffectCategory.PORTRAIT, 1.18f, 0.88f, 0.00f, -0.01f, 0.98f, 0.02f, 0.16f, -0.03f, 0.00f, 0.03f, 0.02f, 0.01f, 0.00f, 0.02f, 0.90f, false, true),

    // Atmosféricos (6)
    CINE_HAZE("cine_haze", "Névoa cinematográfica", EffectCategory.ATMOSPHERIC, 0.92f, 0.86f, 0.03f, -0.01f, 1.06f, 0.09f, 0.24f, -0.02f, 0.02f, 0.04f, 0.02f, 0.02f, 0.02f, 0.18f, 0.40f, false, true),
    GOLDEN_LIGHT("golden_light", "Luz dourada", EffectCategory.ATMOSPHERIC, 1.06f, 1.10f, 0.03f, 0.10f, 1.06f, 0.03f, 0.14f, 0.04f, 0.02f, -0.03f, 0.11f, 0.06f, -0.07f, 0.10f, 0.55f, false, true),
    SOFT_LIGHT("soft_light", "Luz suave", EffectCategory.ATMOSPHERIC, 0.90f, 0.94f, 0.04f, 0.02f, 1.10f, 0.04f, 0.18f, 0f, 0f, 0f, 0.03f, 0.02f, 0.00f, 0.12f, 0.55f),
    DRAMATIC_SHADOWS("dramatic_shadows", "Sombras dramáticas", EffectCategory.ATMOSPHERIC, 1.28f, 0.92f, -0.05f, 0.00f, 0.90f, 0.00f, 0.16f, -0.04f, 0.00f, 0.05f, 0.03f, 0.02f, -0.02f, 0.03f, 0.50f, false, true),
    COOL_ATMOS("cool_atmos", "Atmosfera fria", EffectCategory.ATMOSPHERIC, 1.04f, 0.90f, 0.00f, -0.09f, 1.01f, 0.04f, 0.16f, -0.06f, 0.01f, 0.10f, -0.04f, 0.02f, 0.08f, 0.10f, 0.40f, false, true),
    WARM_ATMOS("warm_atmos", "Atmosfera quente", EffectCategory.ATMOSPHERIC, 1.05f, 1.06f, 0.02f, 0.09f, 1.03f, 0.04f, 0.14f, 0.04f, 0.01f, -0.04f, 0.08f, 0.04f, -0.06f, 0.09f, 0.45f, false, true),

    // Artísticos (6)
    ANALOG_FILM("analog_film", "Analog Film", EffectCategory.ARTISTIC, 1.06f, 0.84f, 0.00f, 0.05f, 0.98f, 0.06f, 0.22f, 0.02f, 0.03f, -0.01f, 0.06f, 0.03f, -0.04f, 0.05f, 0.50f),
    VINTAGE("vintage", "Vintage", EffectCategory.ARTISTIC, 0.94f, 0.72f, 0.01f, 0.08f, 0.99f, 0.08f, 0.24f, 0.04f, 0.02f, -0.02f, 0.08f, 0.04f, -0.05f, 0.06f, 0.45f),
    MATTE("matte", "Matte", EffectCategory.ARTISTIC, 0.96f, 0.86f, 0.02f, 0.00f, 1.02f, 0.12f, 0.28f, -0.01f, 0.01f, 0.02f, 0.01f, 0.01f, 0.00f, 0.08f, 0.45f),
    MONOCHROME("monochrome", "Monochrome", EffectCategory.ARTISTIC, 1.18f, 0.00f, 0.00f, 0.00f, 1.00f, 0.02f, 0.14f, 0f, 0f, 0f, 0f, 0f, 0f, 0.02f, 0f, true),
    BW("bw", "Black & White", EffectCategory.ARTISTIC, 1.28f, 0.00f, -0.01f, 0.00f, 0.97f, 0.00f, 0.16f, 0f, 0f, 0f, 0f, 0f, 0f, 0.00f, 0f, true),
    FADED_FILM("faded_film", "Faded Film", EffectCategory.ARTISTIC, 0.86f, 0.68f, 0.04f, 0.03f, 1.06f, 0.14f, 0.30f, 0.02f, 0.02f, 0.01f, 0.04f, 0.03f, -0.02f, 0.10f, 0.40f);

    companion object {
        fun byId(id: String?): CinematicEffect =
            entries.firstOrNull { it.id == id } ?: ORIGINAL

        fun byCategory(category: EffectCategory): List<CinematicEffect> =
            entries.filter { it.category == category }
    }
}

private data class PhotoLightProfile(
    val meanLuma: Float,
    val highlightRatio: Float,
    val shadowRatio: Float,
    val contrastSpread: Float
)

object CinematicEffectProcessor {

    /**
     * Aplica o efeito de forma ADAPTATIVA:
     * 1) Se o efeito for cinematográfico/atmosférico e a cena tiver luz difícil,
     *    tenta executar automaticamente a 5ª IA (Retinexformer ONNX) sem botão em Settings.
     * 2) Analisa luminância, altas luzes, sombras e faixa dinâmica da imagem real.
     * 3) Adapta contraste, proteção de pele, split-toning e névoa sutil ao conteúdo da foto.
     */
    fun applyAdaptiveEffect(
        context: Context?,
        source: Bitmap,
        effect: CinematicEffect,
        intensity: Float = 1.0f,
        isThumbnail: Boolean = false
    ): Bitmap {
        if (effect == CinematicEffect.ORIGINAL || intensity <= 0.02f) {
            return source.copy(Bitmap.Config.ARGB_8888, true)
        }

        // Nunca executa IA apenas para gerar miniaturas da biblioteca
        var base: Bitmap = source.copy(Bitmap.Config.ARGB_8888, true)
        val profile = analyzeLightProfile(base)

        if (!isThumbnail && context != null && effect.usesAdaptiveLightingAi &&
            (profile.meanLuma < 0.36f || profile.shadowRatio > 0.40f)
        ) {
            val enhanced = NeuralModelManager.runRetinexformerAdaptiveLight(context, base)
            if (enhanced != null) {
                if (!base.isRecycled) base.recycle()
                base = enhanced
            }
        }

        applyAdaptiveGradeInPlace(base, effect, intensity, profile)
        return base
    }

    private fun analyzeLightProfile(bmp: Bitmap): PhotoLightProfile {
        val step = (maxOf(bmp.width, bmp.height) / 48).coerceAtLeast(1)
        var sum = 0.0
        var sumSq = 0.0
        var hi = 0
        var sh = 0
        var n = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val p = bmp.getPixel(x, y)
                val l = (0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)) / 255f
                sum += l
                sumSq += l * l
                if (l > 0.80f) hi++
                if (l < 0.22f) sh++
                n++
                x += step
            }
            y += step
        }
        if (n == 0) return PhotoLightProfile(0.5f, 0f, 0f, 0.2f)
        val mean = (sum / n).toFloat()
        val varL = (sumSq / n - mean * mean).coerceAtLeast(0.0)
        return PhotoLightProfile(
            meanLuma = mean,
            highlightRatio = hi.toFloat() / n.toFloat(),
            shadowRatio = sh.toFloat() / n.toFloat(),
            contrastSpread = kotlin.math.sqrt(varL).toFloat()
        )
    }

    private fun applyAdaptiveGradeInPlace(
        bitmap: Bitmap,
        fx: CinematicEffect,
        intensity: Float,
        profile: PhotoLightProfile
    ) {
        val t = intensity.coerceIn(0f, 1.5f)
        // Adaptação inteligente pela iluminação real da cena:
        // - Cena escura: reduz escurecimento e suaviza contraste para não matar sombras
        // - Cena muito clara: reforça proteção de altas luzes (rolloff)
        val darkAdapt = if (profile.meanLuma < 0.34f) 0.55f else 1.0f
        val brightAdapt = if (profile.highlightRatio > 0.18f) 1.35f else 1.0f
        val dynContrast = 1f + (fx.contrast - 1f) * t * darkAdapt
        val dynBrightness = (fx.brightness * t) + (if (profile.meanLuma < 0.30f) 0.045f * t else 0f)
        val dynLift = (fx.blackLift * t + if (profile.shadowRatio > 0.45f) 0.03f * t else 0f).coerceIn(0f, 0.18f)
        val invGamma = 1f / (1f + (fx.gamma - 1f) * t + if (profile.meanLuma < 0.32f) 0.08f * t else 0f).coerceIn(0.65f, 1.5f)
        val sat = (1f + (fx.saturation - 1f) * t).coerceIn(0f, 2f)
        val rWarm = (1f + fx.warmth * t).coerceIn(0.75f, 1.25f)
        val bWarm = (1f - fx.warmth * t).coerceIn(0.75f, 1.25f)
        val rolloff = (fx.highlightRolloff * t * brightAdapt).coerceIn(0f, 0.45f)
        val haze = (fx.hazeAmount * t).coerceIn(0f, 0.28f)

        val lut = FloatArray(256)
        for (v in 0..255) {
            var x = (v / 255f) + dynBrightness
            x = x.coerceIn(0f, 1f).pow(invGamma)
            x = (x - 0.5f) * dynContrast + 0.5f
            if (x > 0.72f && rolloff > 0f) {
                val excess = (x - 0.72f) / 0.28f
                x -= excess * excess * rolloff * 0.22f
            }
            x = dynLift + x * (1f - dynLift)
            lut[v] = x.coerceIn(0f, 1f)
        }

        val w = bitmap.width
        val h = bitmap.height
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        for (i in 0 until count) {
            val p = pixels[i]
            val or = ((p shr 16) and 0xFF) / 255f
            val og = ((p shr 8) and 0xFF) / 255f
            val ob = (p and 0xFF) / 255f

            var r = lut[(p shr 16) and 0xFF] * rWarm
            var g = lut[(p shr 8) and 0xFF]
            var b = lut[p and 0xFF] * bWarm
            val luma = 0.299f * r + 0.587f * g + 0.114f * b

            if (fx.mono) {
                val m = luma.coerceIn(0f, 1f)
                r = m; g = m; b = m
            } else {
                // Split toning localizado (sombras vs altas luzes)
                val shW = (1f - luma).coerceIn(0f, 1f).pow(1.6f) * t
                val hiW = luma.coerceIn(0f, 1f).pow(1.6f) * t
                r += fx.shadowTintR * shW + fx.highTintR * hiW
                g += fx.shadowTintG * shW + fx.highTintG * hiW
                b += fx.shadowTintB * shW + fx.highTintB * hiW

                // Saturação preservando pele
                val isSkinLike = fx.skinProtect > 0f &&
                    or > 0.28f && or > og && og > ob &&
                    (or - og) > 0.04f && (or - ob) > 0.10f
                val effSat = if (isSkinLike) 1f + (sat - 1f) * (1f - fx.skinProtect * 0.65f) else sat
                val l2 = 0.299f * r + 0.587f * g + 0.114f * b
                r = l2 + (r - l2) * effSat
                g = l2 + (g - l2) * effSat
                b = l2 + (b - l2) * effSat
            }

            // Névoa atmosférica sutil (mais presente em áreas médias/altas)
            if (haze > 0f) {
                val hAmt = haze * (0.35f + 0.65f * luma)
                r = r * (1f - hAmt) + 0.86f * hAmt
                g = g * (1f - hAmt) + 0.88f * hAmt
                b = b * (1f - hAmt) + 0.91f * hAmt
            }

            pixels[i] = (0xFF shl 24) or
                ((r.coerceIn(0f, 1f) * 255f).roundToInt() shl 16) or
                ((g.coerceIn(0f, 1f) * 255f).roundToInt() shl 8) or
                (b.coerceIn(0f, 1f) * 255f).roundToInt()
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }
}
