package com.luminacam.app.processing

import android.content.Context
import android.graphics.Bitmap
import com.luminacam.app.ai.DetectedSceneCategory
import com.luminacam.app.ai.NeuralModelManager
import com.luminacam.app.ai.OnDeviceAiEngine
import kotlinx.coroutines.ensureActive
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt

data class AdvancedProcessResult(
    val bitmap: Bitmap,
    val nativeWidth: Int,
    val nativeHeight: Int,
    val outputWidth: Int,
    val outputHeight: Int,
    val usedNeuralModel: Boolean,
    val usedInterpolationOnly: Boolean,
    val summaryLabel: String
)

/**
 * Motor automático de fotografia computacional e IA local (sem HDR / sem Gainmap):
 * - Alinhamento MTB/ECC e fusão multi-quadro não-HDR
 * - Reconhecimento de cena (ML Kit) que aplica ajustes reais à foto
 * - Inferência neural real via ONNX Runtime Mobile (CPU-first) quando os pesos
 *   .onnx estão presentes localmente (Real-ESRGAN, FBCNN, Zero-DCE++)
 * - Fallback automático e honesto para algoritmos clássicos OpenCV (sem simular IA)
 */
object AdvancedCompPhotoEngine {

    private const val MAX_SAFE_DIM = 4096

    suspend fun process(
        context: Context,
        frames: List<Bitmap>,
        config: AdvancedCompPhotoConfig,
        zoomRatio: Float = 1.0f,
        onProgress: (String) -> Unit = {}
    ): AdvancedProcessResult {
        val ref = frames[0]
        val nativeW = ref.width
        val nativeH = ref.height
        val tags = mutableListOf<String>()
        var usedNeural = false
        var usedInterpolationOnly = false

        coroutineContext.ensureActive()
        val hasCv = OpenCvComputationalEngine.ensureInitialized()
        val meanLuma = estimateMeanLuma(ref)
        val isDarkScene = meanLuma < 72f

        // 1. Seleção automática do melhor quadro da sequência
        val bestIdx = BestFrameSelector.selectBestIndex(frames)
        val bestRef = frames[bestIdx]

        // 2. Alinhamento e fusão HDR (IA 6 — LuckyHDR) OU Night Fusion aprimorado
        var working: Bitmap = when {
            config.hdrMode != HdrMode.OFF && frames.size >= 2 -> {
                onProgress("Fundindo ${config.hdrMode.label}...")
                val secondaries = frames.filterIndexed { i, _ -> i != bestIdx }
                val neuralHdr = NeuralModelManager.runLuckyHdrMerge(context, bestRef, secondaries)
                if (neuralHdr != null) {
                    usedNeural = true
                    tags.add("LuckyHDR(ONNX):${config.hdrMode.label}")
                    neuralHdr
                } else {
                    tags.add("${config.hdrMode.label}(Fusão)")
                    LuckyHdrFallbackProcessor.merge(frames, bestIdx, config.hdrMode)
                }
            }
            config.aiLowLightEnabled && isDarkScene && frames.size >= 2 -> {
                onProgress("Fundindo quadros noturnos...")
                tags.add("Noite-Fusão")
                ComputationalModules.processNightSight(frames, 0.85f)
            }
            config.aiSuperResEnabled && frames.size >= 2 && hasCv -> {
                onProgress("Alinhando quadros (ECC)...")
                val sr = OpenCvComputationalEngine.superResolveBurstSubPixel(frames, zoomRatio = maxOf(zoomRatio, 2.0f))
                if (sr != null) {
                    tags.add("MF-SR-ECC")
                    sr
                } else {
                    selectAndFuseBestBurst(frames, align = true)
                }
            }
            config.burstFusionEnabled && frames.size >= 2 -> {
                onProgress("Fundindo melhores quadros...")
                tags.add("Fusão")
                selectAndFuseBestBurst(frames, align = hasCv)
            }
            else -> bestRef.copy(Bitmap.Config.ARGB_8888, true)
        }

        // 3. Detector automático de qualidade + Balanço de branco inteligente (preserva pôr do sol)
        val quality = CaptureQualityDetector.analyze(working, zoomRatio)
        SmartWhiteBalanceAnalyzer.applyConservativeBalance(working)

        coroutineContext.ensureActive()

        // 2. Reconhecimento de cena (ML Kit local) — influencia diretamente os pixels da foto
        var detectedCategory = DetectedSceneCategory.GENERAL
        if (config.aiSceneRecognitionEnabled) {
            onProgress("Analisando cena (IA local)...")
            val scene = OnDeviceAiEngine.recognizeScene(context, working, estimateMeanLuma(working))
            detectedCategory = scene.category
            if (detectedCategory != DetectedSceneCategory.GENERAL) {
                OnDeviceAiEngine.applySceneAdjustments(working, detectedCategory)
                tags.add(if (scene.usedNeuralModel) "MobileNetV4:${detectedCategory.label}" else "Cena:${detectedCategory.label}")
            }
        }

        coroutineContext.ensureActive()

        // 5. Iluminação adaptativa (IA 5 — Retinexformer ONNX se presente; fallback OpenCV)
        if ((config.aiLowLightEnabled || quality.needsLowLight) &&
            (isDarkScene || detectedCategory == DetectedSceneCategory.NIGHT || quality.shadowClipRatio > 0.38f)
        ) {
            onProgress("Recuperando iluminação...")
            val retinexOut = NeuralModelManager.runRetinexformerAdaptiveLight(context, working)
            if (retinexOut != null) {
                if (!working.isRecycled) working.recycle()
                working = retinexOut
                usedNeural = true
                tags.add("Retinexformer(ONNX)")
            } else if (config.aiLowLightEnabled && frames.size < 2) {
                val lifted = ComputationalModules.processNightSight(listOf(working), 0.72f)
                if (!working.isRecycled) working.recycle()
                working = lifted
                tags.add("Noite(OpenCV)")
            }
        }

        // 6. Remoção automática de borrão de movimento (IA 7 — RT-Focuser, sem botão obrigatório)
        if (quality.needsMotionDeblur) {
            onProgress("Recuperando nitidez de movimento...")
            val deblurred = NeuralModelManager.runRtFocuserDeblurTiled(context, working)
            if (deblurred != null) {
                if (!working.isRecycled) working.recycle()
                working = deblurred
                usedNeural = true
                tags.add("RT-Focuser(ONNX)")
            } else {
                ConservativeDeblurFallback.applyMild(working)
                tags.add("Deblur(Conservador)")
            }
        }

        coroutineContext.ensureActive()

        // 4. Redução de ruído inteligente (FBCNN ONNX se presente; fallback OpenCV NLM / YCrCb)
        if (config.aiDenoisingEnabled || detectedCategory == DetectedSceneCategory.NIGHT || detectedCategory == DetectedSceneCategory.INDOOR) {
            onProgress("Reduzindo ruído...")
            val neuralDenoised = if (config.aiDenoisingEnabled) {
                NeuralModelManager.runFbcnnDenoiseTiled(context, working)
            } else null

            if (neuralDenoised != null) {
                if (!working.isRecycled) working.recycle()
                working = neuralDenoised
                usedNeural = true
                tags.add("FBCNN(ONNX)")
            } else {
                val lowBoost = if (isDarkScene) 0.65f else 0.40f
                val applied = if (hasCv && isDarkScene && maxOf(working.width, working.height) <= 2200) {
                    applyFastNlMeansDenoising(working, lowBoost)
                } else {
                    OpenCvComputationalEngine.denoiseYCrCb(
                        bitmap = working,
                        lumaStrength = (lowBoost * 0.60f).coerceIn(0f, 0.8f),
                        chromaStrength = (lowBoost * 0.85f).coerceIn(0f, 0.9f)
                    )
                }
                if (applied) tags.add("Denoise(OpenCV)")
            }
        }

        coroutineContext.ensureActive()

        // 5. Super-resolução neural (Real-ESRGAN ONNX se presente e benéfico; fallback Lanczos4)
        if (config.aiSuperResEnabled && (zoomRatio >= 1.5f || maxOf(working.width, working.height) < 1800)) {
            onProgress("Aplicando super-resolução...")
            val neuralSr = NeuralModelManager.runRealEsrganX4PlusTiled(context, working)
            if (neuralSr != null) {
                if (!working.isRecycled) working.recycle()
                working = neuralSr
                usedNeural = true
                tags.add("Real-ESRGAN-x4plus(ONNX)")
            } else if (zoomRatio >= 1.8f && maxOf(working.width, working.height) < MAX_SAFE_DIM) {
                val targetMax = (maxOf(working.width, working.height) * 1.6f)
                    .roundToInt().coerceAtMost(MAX_SAFE_DIM)
                val up = OpenCvComputationalEngine.upscaleLanczos4(working, targetMax)
                if (up != null) {
                    if (up !== working && !working.isRecycled) working.recycle()
                    working = up
                    usedInterpolationOnly = true
                    tags.add("Lanczos4(Interp.)")
                }
            }
        }

        coroutineContext.ensureActive()

        // 6. Segmentação neural de pessoas (ML Kit Selfie Segmentation)
        if (config.aiPortraitSegEnabled && config.portraitBlurStrength > 0.03f) {
            onProgress("Segmentando pessoa (MediaPipe Multiclass)...")
            val segmented = OnDeviceAiEngine.applyMulticlassPortraitBlur(context, working, config.portraitBlurStrength)
            if (segmented != null) {
                if (!working.isRecycled) working.recycle()
                working = segmented
                usedNeural = true
                tags.add("Retrato(Multiclass)")
            }
        }

        coroutineContext.ensureActive()

        // 7. Nitidez adaptativa por bordas (automática, com limite anti-halo)
        if (config.adaptiveSharpeningEnabled || detectedCategory.sharpnessDelta > 0.05f) {
            val sharpAmount = if (config.adaptiveSharpeningEnabled) 0.45f else 0.28f
            applyAdaptiveSharpening(working, sharpAmount)
            tags.add("Nitidez")
        }

        // 8. Correção suave de vinheta da lente
        if (config.lensCorrectionEnabled) {
            ComputationalModules.applyLensVignetteCorrection(working, 0.24f)
            tags.add("Lente")
        }

        // 9. Estilo fotográfico (16 perfis não-HDR)
        if (config.photographicStyle != PhotographicStyle.NATURAL) {
            onProgress("Aplicando estilo...")
            config.photographicStyle.applyToBitmap(working, config.styleIntensity)
            tags.add(config.photographicStyle.label)
        }

        onProgress("Finalizando fotografia...")
        val summary = if (tags.isEmpty()) "Nativo" else tags.joinToString(" + ")
        return AdvancedProcessResult(
            bitmap = working,
            nativeWidth = nativeW,
            nativeHeight = nativeH,
            outputWidth = working.width,
            outputHeight = working.height,
            usedNeuralModel = usedNeural,
            usedInterpolationOnly = usedInterpolationOnly,
            summaryLabel = summary
        )
    }

    private fun alignFramesMtb(frames: List<Bitmap>): List<Bitmap> {
        OpenCvComputationalEngine.alignBurstWithMtb(frames)?.let { return it }
        return frames
    }

    private fun selectAndFuseBestBurst(frames: List<Bitmap>, align: Boolean): Bitmap {
        val ranked = frames.sortedByDescending { computeLaplacianVariance(it) }
        val keepCount = (ranked.size * 0.7f).roundToInt().coerceIn(2, ranked.size)
        val best = ranked.take(keepCount)
        val aligned = if (align) alignFramesMtb(best) else best

        val ref = aligned[0]
        val w = ref.width
        val h = ref.height
        val count = w * h
        val accR = FloatArray(count)
        val accG = FloatArray(count)
        val accB = FloatArray(count)
        val accW = FloatArray(count)

        val refPx = IntArray(count)
        ref.getPixels(refPx, 0, w, 0, 0, w, h)
        for (i in 0 until count) {
            val p = refPx[i]
            accR[i] = ((p shr 16) and 0xFF) * 1.4f
            accG[i] = ((p shr 8) and 0xFF) * 1.4f
            accB[i] = (p and 0xFF) * 1.4f
            accW[i] = 1.4f
        }

        val px = IntArray(count)
        for (idx in 1 until aligned.size) {
            val b = aligned[idx]
            val norm = if (b.width == w && b.height == h) b
            else Bitmap.createScaledBitmap(b, w, h, true)
            norm.getPixels(px, 0, w, 0, 0, w, h)
            if (norm !== b) norm.recycle()

            for (i in 0 until count) {
                val rp = refPx[i]
                val cp = px[i]
                val dr = abs(((cp shr 16) and 0xFF) - ((rp shr 16) and 0xFF))
                val dg = abs(((cp shr 8) and 0xFF) - ((rp shr 8) and 0xFF))
                val db = abs((cp and 0xFF) - (rp and 0xFF))
                val diff = (dr + dg + db) / 3f
                val wgt = if (diff < 24f) 1.0f else if (diff < 48f) 0.35f else 0.05f
                accR[i] += ((cp shr 16) and 0xFF) * wgt
                accG[i] += ((cp shr 8) and 0xFF) * wgt
                accB[i] += (cp and 0xFF) * wgt
                accW[i] += wgt
            }
        }

        if (aligned !== best) {
            aligned.forEach { if (!frames.contains(it) && !it.isRecycled) it.recycle() }
        }

        val outPx = IntArray(count)
        for (i in 0 until count) {
            val inv = 1f / accW[i].coerceAtLeast(0.01f)
            val r = (accR[i] * inv).roundToInt().coerceIn(0, 255)
            val g = (accG[i] * inv).roundToInt().coerceIn(0, 255)
            val b = (accB[i] * inv).roundToInt().coerceIn(0, 255)
            outPx[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPx, 0, w, 0, 0, w, h)
        }
    }

    private fun applyFastNlMeansDenoising(bitmap: Bitmap, strength: Float): Boolean {
        val rgba = Mat()
        val rgb = Mat()
        val dst = Mat()
        return try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            val hLuma = (3.5f + strength * 6.5f)
            val hColor = (4.5f + strength * 7.5f)
            Photo.fastNlMeansDenoisingColored(rgb, dst, hLuma, hColor, 5, 11)
            Imgproc.cvtColor(dst, rgba, Imgproc.COLOR_RGB2RGBA)
            Utils.matToBitmap(rgba, bitmap)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { rgba.release() }
            runCatching { rgb.release() }
            runCatching { dst.release() }
        }
    }

    private fun applyAdaptiveSharpening(bitmap: Bitmap, intensity: Float) {
        if (intensity <= 0.03f) return
        val w = bitmap.width
        val h = bitmap.height
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = FloatArray(count)
        for (i in 0 until count) {
            val p = pixels[i]
            luma[i] = 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
        }

        val tmp = FloatArray(count)
        val blur = FloatArray(count)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val xm = (x - 1).coerceAtLeast(0)
                val xp = (x + 1).coerceAtMost(w - 1)
                tmp[row + x] = (luma[row + xm] + 2f * luma[row + x] + luma[row + xp]) * 0.25f
            }
        }
        for (y in 0 until h) {
            val ym = (y - 1).coerceAtLeast(0) * w
            val y0 = y * w
            val yp = (y + 1).coerceAtMost(h - 1) * w
            for (x in 0 until w) {
                blur[y0 + x] = (tmp[ym + x] + 2f * tmp[y0 + x] + tmp[yp + x]) * 0.25f
            }
        }

        val noiseThreshold = 3.2f
        val haloCap = 24f
        val gain = 0.45f + intensity * 1.15f

        for (i in 0 until count) {
            val diff = luma[i] - blur[i]
            val ad = abs(diff)
            if (ad <= noiseThreshold) continue
            val sign = if (diff >= 0f) 1f else -1f
            val gated = sign * (ad - noiseThreshold).coerceAtMost(haloCap)
            val delta = (gated * gain).roundToInt()
            if (delta == 0) continue

            val p = pixels[i]
            val r = (((p shr 16) and 0xFF) + delta).coerceIn(0, 255)
            val g = (((p shr 8) and 0xFF) + delta).coerceIn(0, 255)
            val b = ((p and 0xFF) + delta).coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun computeLaplacianVariance(bmp: Bitmap): Double {
        val step = (maxOf(bmp.width, bmp.height) / 160).coerceAtLeast(1)
        val w = bmp.width
        val h = bmp.height
        var sum = 0.0
        var n = 0
        var y = step
        while (y < h - step) {
            var x = step
            while (x < w - step) {
                val c = bmp.getPixel(x, y)
                val r = bmp.getPixel(x + step, y)
                val d = bmp.getPixel(x, y + step)
                val lc = 0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)
                val lr = 0.299 * ((r shr 16) and 0xFF) + 0.587 * ((r shr 8) and 0xFF) + 0.114 * (r and 0xFF)
                val ld = 0.299 * ((d shr 16) and 0xFF) + 0.587 * ((d shr 8) and 0xFF) + 0.114 * (d and 0xFF)
                val gx = lr - lc
                val gy = ld - lc
                sum += gx * gx + gy * gy
                n++
                x += step
            }
            y += step
        }
        return if (n > 0) sum / n else 0.0
    }

    private fun estimateMeanLuma(bmp: Bitmap): Float {
        val step = (maxOf(bmp.width, bmp.height) / 64).coerceAtLeast(1)
        var sum = 0.0
        var n = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val p = bmp.getPixel(x, y)
                sum += 0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF)
                n++
                x += step
            }
            y += step
        }
        return if (n > 0) (sum / n).toFloat() else 128f
    }
}
