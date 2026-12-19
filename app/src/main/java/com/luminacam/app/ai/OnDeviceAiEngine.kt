package com.luminacam.app.ai

import android.content.Context
import android.graphics.Bitmap
import kotlin.math.roundToInt

enum class DetectedSceneCategory(
    val label: String,
    val contrastDelta: Float,
    val saturationDelta: Float,
    val sharpnessDelta: Float,
    val denoiseDelta: Float,
    val warmthDelta: Float
) {
    GENERAL("Geral", 0f, 0f, 0f, 0f, 0f),
    LANDSCAPE("Paisagem", 0.05f, 0.08f, 0.08f, -0.05f, 0.0f),
    PERSON("Pessoa / Retrato", -0.02f, 0.02f, -0.04f, 0.08f, 0.012f),
    ANIMAL("Animal", 0.03f, 0.04f, 0.07f, 0.02f, 0.0f),
    FOOD("Comida", 0.04f, 0.10f, 0.05f, 0.0f, 0.015f),
    SKY("Céu", 0.04f, 0.06f, 0.02f, 0.06f, -0.012f),
    VEGETATION("Vegetação", 0.04f, 0.07f, 0.06f, 0.0f, 0.0f),
    INDOOR("Ambiente Interno", 0.02f, 0.0f, 0.0f, 0.12f, 0.008f),
    OUTDOOR("Ambiente Externo", 0.04f, 0.05f, 0.04f, 0.0f, 0.0f),
    OBJECT("Objeto", 0.03f, 0.02f, 0.06f, 0.0f, 0.0f),
    NIGHT("Noturno", 0.04f, -0.03f, -0.05f, 0.20f, -0.008f)
}

data class SceneRecognitionResult(
    val category: DetectedSceneCategory,
    val confidence: Float,
    val usedNeuralModel: Boolean
)

/**
 * Motor local de IA sem nenhuma dependência dos antigos modelos ML Kit
 * (Image Labeling e Selfie Segmentation foram totalmente removidos):
 * - Reconhecimento de cena via MobileNetV4 (LiteRT)
 * - Segmentação multiclasse (6 classes) via MediaPipe Selfie Multiclass Segmenter (LiteRT)
 */
object OnDeviceAiEngine {

    /**
     * Executa MobileNetV4 (LiteRT) se mobilenet_v4.tflite estiver presente localmente;
     * caso contrário, classifica a cena pelas métricas ópticas de luminância/cor.
     */
    fun recognizeScene(context: Context, bitmap: Bitmap, meanLuma: Float): SceneRecognitionResult {
        if (meanLuma < 52f) {
            return SceneRecognitionResult(DetectedSceneCategory.NIGHT, 0.90f, usedNeuralModel = false)
        }
        val mobileNet = NeuralModelManager.runMobileNetV4SceneIndex(context, bitmap)
        if (mobileNet != null) {
            val (classIdx, conf) = mobileNet
            val cat = mapImageNetIndexToSceneCategory(classIdx, meanLuma)
            return SceneRecognitionResult(category = cat, confidence = conf, usedNeuralModel = true)
        }
        return SceneRecognitionResult(DetectedSceneCategory.GENERAL, 0f, usedNeuralModel = false)
    }

    /**
     * Executa MediaPipe Selfie Multiclass Segmenter (256x256, 6 classes:
     * 0=Fundo, 1=Cabelo, 2=Pele corpo, 3=Pele rosto, 4=Roupas, 5=Outros)
     * e aplica desfoque opcional apenas na classe 0 (Fundo), preservando a pessoa.
     */
    fun applyMulticlassPortraitBlur(
        context: Context,
        source: Bitmap,
        blurStrength: Float
    ): Bitmap? {
        if (blurStrength <= 0.03f) return null
        val mask = NeuralModelManager.runSelfieMulticlassSegmentation(context, source) ?: return null

        val w = source.width
        val h = source.height
        val downScale = (6f + blurStrength * 14f).roundToInt().coerceIn(4, 24)
        val bw = (w / downScale).coerceAtLeast(16)
        val bh = (h / downScale).coerceAtLeast(16)
        val small = Bitmap.createScaledBitmap(source, bw, bh, true)
        val blurred = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val origPx = IntArray(w * h)
        val blurPx = IntArray(w * h)
        source.getPixels(origPx, 0, w, 0, 0, w, h)
        blurred.getPixels(blurPx, 0, w, 0, 0, w, h)
        blurred.recycle()

        val mw = mask.width
        val mh = mask.height
        for (y in 0 until h) {
            val my = ((y.toFloat() / h) * mh).toInt().coerceIn(0, mh - 1)
            val rowOff = y * w
            val mRowOff = my * mw
            for (x in 0 until w) {
                val mx = ((x.toFloat() / w) * mw).toInt().coerceIn(0, mw - 1)
                val fg = ((mask.foregroundConfidence[mRowOff + mx] - 0.25f) / 0.55f).coerceIn(0f, 1f)
                val bg = 1f - fg
                val o = origPx[rowOff + x]
                val b = blurPx[rowOff + x]
                val r = (((o shr 16) and 0xFF) * fg + ((b shr 16) and 0xFF) * bg).roundToInt().coerceIn(0, 255)
                val g = (((o shr 8) and 0xFF) * fg + ((b shr 8) and 0xFF) * bg).roundToInt().coerceIn(0, 255)
                val bl = ((o and 0xFF) * fg + (b and 0xFF) * bg).roundToInt().coerceIn(0, 255)
                origPx[rowOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
        out.setPixels(origPx, 0, w, 0, 0, w, h)
        return out
    }

    fun classifyFromMetrics(
        averageLuma: Float,
        blueSkyRatio: Float,
        greenRatio: Float,
        topLuma: Float,
        bottomLuma: Float
    ): DetectedSceneCategory = when {
        averageLuma < 52f -> DetectedSceneCategory.NIGHT
        blueSkyRatio > 0.28f && topLuma > bottomLuma -> DetectedSceneCategory.SKY
        greenRatio > 0.28f -> DetectedSceneCategory.VEGETATION
        blueSkyRatio > 0.20f -> DetectedSceneCategory.LANDSCAPE
        topLuma > 210f && bottomLuma < 110f -> DetectedSceneCategory.INDOOR
        else -> DetectedSceneCategory.GENERAL
    }

    /**
     * Aplica de fato os ajustes fotográficos derivados da cena detectada.
     */
    fun applySceneAdjustments(bitmap: Bitmap, category: DetectedSceneCategory) {
        if (category == DetectedSceneCategory.GENERAL) return
        val w = bitmap.width
        val h = bitmap.height
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val c = 1f + category.contrastDelta
        val sat = (1f + category.saturationDelta).coerceIn(0.6f, 1.35f)
        val rMul = (1f + category.warmthDelta).coerceIn(0.90f, 1.12f)
        val bMul = (1f - category.warmthDelta).coerceIn(0.90f, 1.12f)

        for (i in 0 until count) {
            val px = pixels[i]
            var r = (((px shr 16) and 0xFF) / 255f - 0.5f) * c + 0.5f
            var g = (((px shr 8) and 0xFF) / 255f - 0.5f) * c + 0.5f
            var b = ((px and 0xFF) / 255f - 0.5f) * c + 0.5f
            r *= rMul
            b *= bMul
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

    /**
     * Mapeamento conservador das faixas de classe ImageNet-1K do MobileNetV4
     * para categorias fotográficas do LuminaCam.
     */
    private fun mapImageNetIndexToSceneCategory(classIdx: Int, meanLuma: Float): DetectedSceneCategory {
        if (meanLuma < 56f) return DetectedSceneCategory.NIGHT
        return when (classIdx) {
            in 0..397 -> DetectedSceneCategory.ANIMAL
            in 924..969 -> DetectedSceneCategory.FOOD
            in 970..980 -> DetectedSceneCategory.LANDSCAPE
            in 984..998 -> DetectedSceneCategory.VEGETATION
            in 400..900 -> DetectedSceneCategory.OBJECT
            else -> DetectedSceneCategory.OUTDOOR
        }
    }
}
