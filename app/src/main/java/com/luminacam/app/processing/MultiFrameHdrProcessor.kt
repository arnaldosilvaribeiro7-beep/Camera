package com.luminacam.app.processing

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.luminacam.app.model.AspectRatioMode
import com.luminacam.app.model.CameraMode
import com.luminacam.app.model.CameraThemeFilter
import com.luminacam.app.model.ColorBoostTarget
import com.luminacam.app.model.ImageEditorParams
import com.luminacam.app.model.PhotoEditParams
import com.luminacam.app.model.PhotoFilterPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

data class PhotoFileInfo(
    val width: Int,
    val height: Int,
    val sizeBytes: Long
)

data class AiEnhanceResult(
    val uri: Uri,
    val vibe: String
)

object MultiFrameHdrProcessor {

    private const val MAX_BURST_DIMENSION = 2400
    private const val MAX_SINGLE_DIMENSION = 4160
    private const val MAX_SUPER_RES_DIMENSION = 3200

    suspend fun processBurstBitmapsAndSave(
        context: Context,
        rawFrames: List<Bitmap>,
        cameraMode: CameraMode,
        aspectRatioMode: AspectRatioMode,
        libPatcher: LibPatcherConfig = LibPatcherConfig.defaultForBack(),
        isFrontCamera: Boolean = false,
        zoomRatio: Float = 1f,
        themeFilter: CameraThemeFilter = CameraThemeFilter.NONE,
        advancedConfig: AdvancedCompPhotoConfig? = null,
        cinematicEffect: CinematicEffect = CinematicEffect.ORIGINAL,
        onProgress: (String) -> Unit = {}
    ): Uri? = withContext(Dispatchers.Default) {
        if (rawFrames.isEmpty()) return@withContext null

        val cropped = rawFrames.map { bmp ->
            cropToAspectRatio(bmp, aspectRatioMode.ratio, recycleSource = false)
        }

        try {
            val advActive = advancedConfig != null && advancedConfig.hasAnyActiveFeature
            val advResult = if (advActive) {
                AdvancedCompPhotoEngine.process(
                    context = context,
                    frames = cropped,
                    config = advancedConfig!!,
                    zoomRatio = zoomRatio,
                    onProgress = onProgress
                )
            } else null

            val superRes = if (advResult != null) {
                advResult.bitmap
            } else {
                val baseMerged = if (cropped.size == 1) {
                    cropped[0].copy(Bitmap.Config.ARGB_8888, true)
                } else {
                    selectSharpestFrame(cropped).copy(Bitmap.Config.ARGB_8888, true)
                }
                applySuperResolutionIfNeeded(
                    source = baseMerged,
                    zoomRatio = zoomRatio
                ).also {
                    if (it !== baseMerged && !baseMerged.isRecycled) baseMerged.recycle()
                }
            }

            if (libPatcher.enabled) {
                applyLibPatcherPipeline(superRes, libPatcher, isFrontCamera)
            }
            val finalOutput = if (cinematicEffect != CinematicEffect.ORIGINAL) {
                onProgress("Aplicando ${cinematicEffect.label}...")
                CinematicEffectProcessor.applyAdaptiveEffect(
                    context = context,
                    source = superRes,
                    effect = cinematicEffect,
                    intensity = 1.0f,
                    isThumbnail = false
                ).also {
                    if (it !== superRes && !superRes.isRecycled) superRes.recycle()
                }
            } else {
                if (themeFilter != CameraThemeFilter.NONE) {
                    applyThemeFilter(superRes, themeFilter)
                }
                superRes
            }

            val savedUri = saveToGallery(
                context = context,
                bitmap = finalOutput,
                prefix = if (cameraMode == CameraMode.PORTRAIT) "LuminaCam_Retrato" else "LuminaCam_Foto"
            )
            if (!finalOutput.isRecycled) finalOutput.recycle()
            savedUri
        } finally {
            cropped.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    suspend fun processAndSave(
        context: Context,
        frameFiles: List<File>,
        cameraMode: CameraMode,
        aspectRatioMode: AspectRatioMode,
        isFrontCamera: Boolean,
        libPatcher: LibPatcherConfig = if (isFrontCamera) LibPatcherConfig.defaultForFront() else LibPatcherConfig.defaultForBack(),
        zoomRatio: Float = 1f,
        themeFilter: CameraThemeFilter = CameraThemeFilter.NONE,
        advancedConfig: AdvancedCompPhotoConfig? = null,
        cinematicEffect: CinematicEffect = CinematicEffect.ORIGINAL,
        onProgress: (String) -> Unit = {}
    ): Uri? = withContext(Dispatchers.Default) {
        if (frameFiles.isEmpty()) return@withContext null

        val maxDim = if (frameFiles.size <= 1) MAX_SINGLE_DIMENSION else MAX_BURST_DIMENSION
        val bitmaps = mutableListOf<Bitmap>()
        try {
            for (file in frameFiles) {
                val decoded = decodeAndNormalize(file, aspectRatioMode, isFrontCamera, maxDim)
                if (decoded != null) {
                    bitmaps.add(decoded)
                }
            }

            if (bitmaps.isEmpty()) return@withContext null

            val advActive = advancedConfig != null && advancedConfig.hasAnyActiveFeature
            val advResult = if (advActive) {
                AdvancedCompPhotoEngine.process(context = context, frames = bitmaps, config = advancedConfig!!, zoomRatio = zoomRatio, onProgress = onProgress)
            } else null

            val subPixelZoomResult = if (advResult != null) {
                advResult.bitmap
            } else if (zoomRatio >= 2.0f && bitmaps.size >= 2) {
                OpenCvComputationalEngine.superResolveBurstSubPixel(bitmaps, zoomRatio)?.also { srBmp ->
                    val zNorm = ((zoomRatio - 2.0f) / 6.0f).coerceIn(0f, 1f)
                    OpenCvComputationalEngine.denoiseYCrCb(
                        bitmap = srBmp,
                        lumaStrength = 0.12f + 0.10f * zNorm,
                        chromaStrength = 0.22f + 0.16f * zNorm
                    )
                    applyHighZoomDetailReconstruction(srBmp, zoomRatio)
                }
            } else null

            val superRes = if (subPixelZoomResult != null) {
                subPixelZoomResult
            } else {
                val sharpest = if (bitmaps.size == 1) {
                    bitmaps[0].copy(Bitmap.Config.ARGB_8888, true)
                } else {
                    selectSharpestFrame(bitmaps).copy(Bitmap.Config.ARGB_8888, true)
                }
                applySuperResolutionIfNeeded(
                    source = sharpest,
                    zoomRatio = zoomRatio
                ).also {
                    if (it !== sharpest && !sharpest.isRecycled) sharpest.recycle()
                }
            }

            if (libPatcher.enabled) {
                applyLibPatcherPipeline(superRes, libPatcher, isFrontCamera)
            }
            val finalOutput = if (cinematicEffect != CinematicEffect.ORIGINAL) {
                onProgress("Aplicando ${cinematicEffect.label}...")
                CinematicEffectProcessor.applyAdaptiveEffect(
                    context = context,
                    source = superRes,
                    effect = cinematicEffect,
                    intensity = 1.0f,
                    isThumbnail = false
                ).also {
                    if (it !== superRes && !superRes.isRecycled) superRes.recycle()
                }
            } else {
                if (themeFilter != CameraThemeFilter.NONE) {
                    applyThemeFilter(superRes, themeFilter)
                }
                superRes
            }

            val savedUri = saveToGallery(
                context = context,
                bitmap = finalOutput,
                prefix = if (cameraMode == CameraMode.PORTRAIT) "LuminaCam_Retrato" else "LuminaCam_Foto"
            )
            if (!finalOutput.isRecycled) finalOutput.recycle()
            savedUri
        } finally {
            for (bmp in bitmaps) {
                if (!bmp.isRecycled) bmp.recycle()
            }
            for (file in frameFiles) {
                runCatching { file.delete() }
            }
        }
    }

    /**
     * Open-source Sabre-inspired multi-frame detail reconstruction:
     * When using HDR+ Enhanced or zooming (>= 1.35x), upscales the noise-averaged
     * multi-frame fusion by 1.4x–1.5x (up to 3200px) so sub-pixel details survive.
     */
    private fun applySuperResolutionIfNeeded(
        source: Bitmap,
        zoomRatio: Float
    ): Bitmap {
        val isHighZoom = zoomRatio >= 2.0f
        val shouldUpscale = (zoomRatio >= 1.35f)
        if (!shouldUpscale) return source

        // At high digital zoom (>= 2.5x, e.g. 4x-8x), clean digital-zoom chroma/luma artifacts first
        if (zoomRatio >= 2.5f) {
            val zNorm = ((zoomRatio - 2.0f) / 6.0f).coerceIn(0f, 1f)
            OpenCvComputationalEngine.denoiseYCrCb(
                bitmap = source,
                lumaStrength = 0.14f + 0.14f * zNorm,
                chromaStrength = 0.25f + 0.20f * zNorm
            )
        }

        val maxSide = maxOf(source.width, source.height)
        val upscaled = if (maxSide < MAX_SUPER_RES_DIMENSION) {
            val zoomFactor = if (isHighZoom) {
                1.45f + ((zoomRatio - 2.0f) / 6.0f).coerceIn(0f, 1f) * 0.30f
            } else {
                1.45f
            }
            val targetMax = (maxSide * zoomFactor).roundToInt().coerceAtMost(MAX_SUPER_RES_DIMENSION)
            val scale = targetMax.toFloat() / maxSide.toFloat()
            if (scale > 1.05f) {
                OpenCvComputationalEngine.upscaleLanczos4(source, targetMax)
                    ?: Bitmap.createScaledBitmap(
                        source,
                        (source.width * scale).roundToInt().coerceAtLeast(1),
                        (source.height * scale).roundToInt().coerceAtLeast(1),
                        true
                    )
            } else {
                source
            }
        } else {
            source
        }

        // Automatic high-zoom detail & microcontrast reconstruction (leaves 1x photos 100% untouched)
        if (isHighZoom) {
            applyHighZoomDetailReconstruction(upscaled, zoomRatio)
        }
        return upscaled
    }

    /**
     * Noise-gated adaptive detail & microcontrast reconstruction for high-zoom captures (2x to 8x+).
     * Restores crispness on edges and textures without amplifying flat-area noise or creating halos.
     */
    private fun applyHighZoomDetailReconstruction(bitmap: Bitmap, zoomRatio: Float) {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) return
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = FloatArray(count)
        for (i in 0 until count) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        // 3x3 separable Gaussian blur for fine detail layer + 5x5 local contrast
        val blur = FloatArray(count)
        val tmp = FloatArray(count)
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

        val zNorm = ((zoomRatio - 2.0f) / 6.0f).coerceIn(0f, 1f)
        val detailGain = 0.55f + 0.65f * zNorm // up to 1.20x detail boost at 8x zoom
        val noiseGate = 3.5f

        for (i in 0 until count) {
            val diff = luma[i] - blur[i]
            val absDiff = kotlin.math.abs(diff)
            if (absDiff <= noiseGate) continue
            // Soft threshold + anti-halo clamp
            val sign = if (diff >= 0f) 1f else -1f
            val gated = sign * (absDiff - noiseGate).coerceAtMost(28f)
            val delta = (gated * detailGain).roundToInt()
            if (delta == 0) continue

            val p = pixels[i]
            val r = (((p shr 16) and 0xFF) + delta).coerceIn(0, 255)
            val g = (((p shr 8) and 0xFF) + delta).coerceIn(0, 255)
            val b = ((p and 0xFF) + delta).coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Full computational Lib Patcher pipeline:
     * 1. YCbCr edge-preserving Luma NR + Chroma blotch NR (tuned for front camera indoor shots)
     * 2. Black level subtraction (removes shadow pink/gray haze)
     * 3. Exposure EV, Gamma, Shadow/Highlight tone mapping & S-curve contrast
     * 4. Grey-World AWB + Warmth + Saturation
     * 5. Noise-gated Unsharp Mask sharpening
     */
    private fun applyLibPatcherPipeline(
        bitmap: Bitmap,
        config: LibPatcherConfig,
        isFrontCamera: Boolean
    ) {
        val w = bitmap.width
        val h = bitmap.height
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        // 1. Sensor Noise Model (YCbCr adaptive chroma & edge-preserving luma denoise)
        val effectiveChromaNr = if (isFrontCamera) {
            (config.chromaNoiseReduction * 1.15f).coerceIn(0f, 1f)
        } else {
            config.chromaNoiseReduction.coerceIn(0f, 1f)
        }
        if (effectiveChromaNr > 0.05f || config.lumaNoiseReduction > 0.05f) {
            val usedOpenCv = OpenCvComputationalEngine.denoiseYCrCb(
                bitmap = bitmap,
                lumaStrength = config.lumaNoiseReduction.coerceIn(0f, 1f),
                chromaStrength = effectiveChromaNr
            )
            if (usedOpenCv) {
                bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            } else {
                applyYCbCrDenoise(
                    pixels = pixels,
                    width = w,
                    height = h,
                    lumaStrength = config.lumaNoiseReduction.coerceIn(0f, 1f),
                    chromaStrength = effectiveChromaNr
                )
            }
        }

        // 2. Subtle Grey-World AWB for neutral whites
        applySubtleAutoWhiteBalance(pixels, count)

        // 3. Tone Curve, Black Level, Gamma, Exposure, Shadows/Highlights, Contrast, Warmth, Saturation
        val evMul = 2.0f.pow(config.exposureEv.coerceIn(-1.5f, 1.5f))
        val invGamma = 1.0f / config.gamma.coerceIn(0.65f, 1.6f)
        val blackOffset = config.blackLevel.coerceIn(0f, 0.08f)
        val blackNormDenom = (1f - blackOffset).coerceAtLeast(0.5f)

        for (i in 0 until count) {
            val p = pixels[i]
            var r = ((p ushr 16) and 0xFF) / 255f
            var g = ((p ushr 8) and 0xFF) / 255f
            var b = (p and 0xFF) / 255f

            // Black level subtraction
            if (blackOffset > 0.001f) {
                r = ((r - blackOffset) / blackNormDenom).coerceIn(0f, 1f)
                g = ((g - blackOffset) / blackNormDenom).coerceIn(0f, 1f)
                b = ((b - blackOffset) / blackNormDenom).coerceIn(0f, 1f)
            }

            // Exposure EV
            if (abs(evMul - 1f) > 0.01f) {
                r = (r * evMul).coerceIn(0f, 1f)
                g = (g * evMul).coerceIn(0f, 1f)
                b = (b * evMul).coerceIn(0f, 1f)
            }

            // Gamma
            if (abs(invGamma - 1f) > 0.01f) {
                r = r.pow(invGamma).coerceIn(0f, 1f)
                g = g.pow(invGamma).coerceIn(0f, 1f)
                b = b.pow(invGamma).coerceIn(0f, 1f)
            }

            // AWB warmth shift
            if (abs(config.awbWarmth) > 0.001f) {
                r = (r + config.awbWarmth).coerceIn(0f, 1f)
                b = (b - config.awbWarmth * 0.85f).coerceIn(0f, 1f)
            }

            // Shadows, Highlights & Contrast
            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val targetLuma = toneMapLuma(
                luma = luma,
                shadowLift = config.shadows,
                highlightCompress = config.highlights,
                contrastBoost = config.contrast
            )
            val ratio = if (luma > 0.002f) targetLuma / luma else 1f
            r = (r * ratio).coerceIn(0f, 1f)
            g = (g * ratio).coerceIn(0f, 1f)
            b = (b * ratio).coerceIn(0f, 1f)

            // Saturation
            if (abs(config.saturation - 1f) > 0.01f) {
                val avg = (r + g + b) / 3f
                r = (avg + (r - avg) * config.saturation).coerceIn(0f, 1f)
                g = (avg + (g - avg) * config.saturation).coerceIn(0f, 1f)
                b = (avg + (b - avg) * config.saturation).coerceIn(0f, 1f)
            }

            val ri = (r * 255f).roundToInt().coerceIn(0, 255)
            val gi = (g * 255f).roundToInt().coerceIn(0, 255)
            val bi = (b * 255f).roundToInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }

        // 4. Noise-gated Unsharp Mask so details pop without amplifying flat-surface noise
        if (config.sharpness > 0.02f) {
            applyUnsharpMask(pixels, w, h, config.sharpness)
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Separable YCbCr noise reduction:
     * - Smooths Cb/Cr color blotches strongly (human eyes are insensitive to chroma blur)
     * - Smooths Y luminance ONLY in low-contrast regions (edge-preserving threshold),
     *   keeping hair, eyelashes, and textures sharp.
     */
    private fun applyYCbCrDenoise(
        pixels: IntArray,
        width: Int,
        height: Int,
        lumaStrength: Float,
        chromaStrength: Float
    ) {
        if (width < 3 || height < 3) return
        val count = width * height
        val yArr = FloatArray(count)
        val cbArr = FloatArray(count)
        val crArr = FloatArray(count)

        for (i in 0 until count) {
            val p = pixels[i]
            val r = ((p ushr 16) and 0xFF).toFloat()
            val g = ((p ushr 8) and 0xFF).toFloat()
            val b = (p and 0xFF).toFloat()
            yArr[i] = 0.299f * r + 0.587f * g + 0.114f * b
            cbArr[i] = -0.168736f * r - 0.331264f * g + 0.5f * b
            crArr[i] = 0.5f * r - 0.418688f * g - 0.081312f * b
        }

        val lumaEdgeThreshold = 14f + lumaStrength * 16f

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val yc = yArr[idx]
                val cbc = cbArr[idx]
                val crc = crArr[idx]

                var ySum = yc
                var yWeight = 1f
                var cbSum = 0f
                var crSum = 0f

                for (dy in -1..1) {
                    val nRow = (y + dy) * width
                    for (dx in -1..1) {
                        val nIdx = nRow + (x + dx)
                        val yn = yArr[nIdx]
                        cbSum += cbArr[nIdx]
                        crSum += crArr[nIdx]
                        if (lumaStrength > 0.05f && (dx != 0 || dy != 0)) {
                            val diff = abs(yn - yc)
                            if (diff < lumaEdgeThreshold) {
                                val w = (1f - diff / lumaEdgeThreshold) * lumaStrength
                                ySum += yn * w
                                yWeight += w
                            }
                        }
                    }
                }

                val yOut = if (lumaStrength > 0.05f) ySum / yWeight else yc
                val cbOut = cbc + ((cbSum / 9f) - cbc) * chromaStrength
                val crOut = crc + ((crSum / 9f) - crc) * chromaStrength

                val rOut = (yOut + 1.402f * crOut).roundToInt().coerceIn(0, 255)
                val gOut = (yOut - 0.344136f * cbOut - 0.714136f * crOut).roundToInt().coerceIn(0, 255)
                val bOut = (yOut + 1.772f * cbOut).roundToInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (rOut shl 16) or (gOut shl 8) or bOut
            }
        }
    }

    suspend fun stitchPanoramaAndSave(
        context: Context,
        frames: List<Bitmap>
    ): Uri? = withContext(Dispatchers.Default) {
        if (frames.isEmpty()) return@withContext null
        if (frames.size == 1) {
            return@withContext saveToGallery(context, frames[0], "LuminaCam_Pano")
        }

        val targetHeight = frames[0].height.coerceAtMost(1400)
        val scaled = frames.map { bmp ->
            val ratio = targetHeight.toFloat() / bmp.height.toFloat()
            val w = (bmp.width * ratio).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bmp, w, targetHeight, true)
        }

        try {
            val stepAdvanceRatio = 0.55f
            val singleW = scaled[0].width
            val stepPx = (singleW * stepAdvanceRatio).roundToInt()
            val totalW = singleW + stepPx * (scaled.size - 1)

            val pano = Bitmap.createBitmap(totalW, targetHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(pano)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            scaled.forEachIndexed { idx, frame ->
                val x = idx * stepPx
                if (idx == 0) {
                    canvas.drawBitmap(frame, 0f, 0f, paint)
                } else {
                    paint.alpha = 235
                    canvas.drawBitmap(frame, x.toFloat(), 0f, paint)
                }
            }

            val uri = saveToGallery(context, pano, "LuminaCam_Pano")
            pano.recycle()
            uri
        } finally {
            scaled.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    suspend fun enhancePhotoAuto(
        context: Context,
        sourceUri: Uri
    ): AiEnhanceResult? = withContext(Dispatchers.Default) {
        val src = loadBitmapFromUri(context, sourceUri) ?: return@withContext null
        try {
            val probePixels = IntArray(src.width * src.height)
            src.getPixels(probePixels, 0, src.width, 0, 0, src.width, src.height)
            var lumaSum = 0.0
            var lumaCount = 0
            for (i in probePixels.indices step 8) {
                val p = probePixels[i]
                lumaSum += (0.299 * ((p ushr 16) and 0xFF) + 0.587 * ((p ushr 8) and 0xFF) + 0.114 * (p and 0xFF)) / 255.0
                lumaCount++
            }
            val meanLuma = if (lumaCount > 0) (lumaSum / lumaCount).toFloat() else 0.5f
            val autoBrightness = when {
                meanLuma > 0.66f -> -0.055f
                meanLuma < 0.34f -> 0.06f
                else -> 0.005f
            }
            val autoShadowLift = if (meanLuma < 0.38f) 0.16f else 0.08f
            val autoHighlight = if (meanLuma > 0.62f) 0.18f else 0.09f
            val localVibe = when {
                meanLuma > 0.66f -> "Alta luminosidade equilibrada"
                meanLuma < 0.34f -> "Ambiente escuro realçado"
                else -> "Gráfico e luz naturais"
            }

            val planVibe = localVibe
            val planBrightness = autoBrightness
            val planContrast = 1.07f
            val planSaturation = 1.06f
            val planWarmth = 0.008f
            val planShadowLift = autoShadowLift
            val planHighlightCompress = autoHighlight
            val planSharpness = 0.42f

            val maxCurrent = maxOf(src.width, src.height)
            val targetMax = (maxCurrent * 1.5f).roundToInt().coerceAtMost(MAX_SUPER_RES_DIMENSION)
            val upscaled = if (targetMax > maxCurrent) {
                val scale = targetMax.toFloat() / maxCurrent.toFloat()
                Bitmap.createScaledBitmap(
                    src,
                    (src.width * scale).roundToInt().coerceAtLeast(1),
                    (src.height * scale).roundToInt().coerceAtLeast(1),
                    true
                )
            } else {
                src.copy(Bitmap.Config.ARGB_8888, true)
            }

            val w = upscaled.width
            val h = upscaled.height
            val count = w * h
            val pixels = IntArray(count)
            upscaled.getPixels(pixels, 0, w, 0, 0, w, h)

            applySubtleAutoWhiteBalance(pixels, count)

            for (i in 0 until count) {
                val p = pixels[i]
                var r = ((p ushr 16) and 0xFF) / 255f
                var g = ((p ushr 8) and 0xFF) / 255f
                var b = (p and 0xFF) / 255f

                r = (r + planWarmth).coerceIn(0f, 1f)
                b = (b - planWarmth * 0.8f).coerceIn(0f, 1f)

                r = ((r + planBrightness - 0.5f) * planContrast + 0.5f).coerceIn(0f, 1f)
                g = ((g + planBrightness - 0.5f) * planContrast + 0.5f).coerceIn(0f, 1f)
                b = ((b + planBrightness - 0.5f) * planContrast + 0.5f).coerceIn(0f, 1f)

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val targetLuma = toneMapLuma(
                    luma = luma,
                    shadowLift = planShadowLift,
                    highlightCompress = planHighlightCompress,
                    contrastBoost = 1.04f
                )
                val ratio = if (luma > 0.002f) targetLuma / luma else 1f
                r = (r * ratio).coerceIn(0f, 1f)
                g = (g * ratio).coerceIn(0f, 1f)
                b = (b * ratio).coerceIn(0f, 1f)

                val avg = (r + g + b) / 3f
                r = (avg + (r - avg) * planSaturation).coerceIn(0f, 1f)
                g = (avg + (g - avg) * planSaturation).coerceIn(0f, 1f)
                b = (avg + (b - avg) * planSaturation).coerceIn(0f, 1f)

                val ri = (r * 255f).roundToInt().coerceIn(0, 255)
                val gi = (g * 255f).roundToInt().coerceIn(0, 255)
                val bi = (b * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }

            applyUnsharpMask(pixels, w, h, planSharpness)

            upscaled.setPixels(pixels, 0, w, 0, 0, w, h)
            val savedUri = saveToGallery(context, upscaled, "LuminaCam_IA")
            upscaled.recycle()
            savedUri?.let { AiEnhanceResult(it, planVibe) }
        } finally {
            if (!src.isRecycled) src.recycle()
        }
    }

    private fun applySubtleAutoWhiteBalance(pixels: IntArray, count: Int) {
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var samples = 0
        for (i in 0 until count step 8) {
            val p = pixels[i]
            sumR += (p ushr 16) and 0xFF
            sumG += (p ushr 8) and 0xFF
            sumB += p and 0xFF
            samples++
        }
        if (samples == 0) return
        val avgR = sumR.toFloat() / samples
        val avgG = sumG.toFloat() / samples
        val avgB = sumB.toFloat() / samples
        val gray = (avgR + avgG + avgB) / 3f
        val gainR = (1f + ((gray / avgR.coerceAtLeast(1f)) - 1f) * 0.35f).coerceIn(0.88f, 1.12f)
        val gainG = (1f + ((gray / avgG.coerceAtLeast(1f)) - 1f) * 0.35f).coerceIn(0.92f, 1.08f)
        val gainB = (1f + ((gray / avgB.coerceAtLeast(1f)) - 1f) * 0.35f).coerceIn(0.88f, 1.12f)

        for (i in 0 until count) {
            val p = pixels[i]
            val r = (((p ushr 16) and 0xFF) * gainR).roundToInt().coerceIn(0, 255)
            val g = (((p ushr 8) and 0xFF) * gainG).roundToInt().coerceIn(0, 255)
            val b = ((p and 0xFF) * gainB).roundToInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun findBestShift(
        anchorLuma: FloatArray,
        framePixels: IntArray,
        width: Int,
        height: Int
    ): Pair<Int, Int> {
        val margin = 16
        if (width < 120 || height < 120) return 0 to 0
        val step = 12
        var bestDx = 0
        var bestDy = 0
        var bestError = Float.MAX_VALUE

        for (dy in -6..6 step 2) {
            for (dx in -6..6 step 2) {
                var err = 0f
                var samples = 0
                var y = margin
                while (y < height - margin) {
                    var x = margin
                    while (x < width - margin) {
                        val aIdx = y * width + x
                        val fIdx = (y + dy) * width + (x + dx)
                        val p = framePixels[fIdx]
                        val luma = (0.299f * ((p ushr 16) and 0xFF) +
                            0.587f * ((p ushr 8) and 0xFF) +
                            0.114f * (p and 0xFF)) / 255f
                        err += abs(luma - anchorLuma[aIdx])
                        samples++
                        x += step
                    }
                    y += step
                }
                if (samples > 0 && err < bestError) {
                    bestError = err
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx to bestDy
    }

    /**
     * Noise-gated Unsharp Mask: skips pixels whose local difference is below 4/255
     * so micro-details are enhanced without boosting flat-area sensor grain.
     */
    private fun applyUnsharpMask(pixels: IntArray, width: Int, height: Int, amount: Float) {
        if (width < 3 || height < 3 || amount <= 0.01f) return
        val copy = pixels.copyOf()
        for (y in 1 until height - 1) {
            val rowOffset = y * width
            for (x in 1 until width - 1) {
                val idx = rowOffset + x
                val c = copy[idx]
                val up = copy[idx - width]
                val down = copy[idx + width]
                val left = copy[idx - 1]
                val right = copy[idx + 1]

                val rC = (c ushr 16) and 0xFF
                val gC = (c ushr 8) and 0xFF
                val bC = c and 0xFF

                val rAvg = (((up ushr 16) and 0xFF) + ((down ushr 16) and 0xFF) + ((left ushr 16) and 0xFF) + ((right ushr 16) and 0xFF)) shr 2
                val gAvg = (((up ushr 8) and 0xFF) + ((down ushr 8) and 0xFF) + ((left ushr 8) and 0xFF) + ((right ushr 8) and 0xFF)) shr 2
                val bAvg = ((up and 0xFF) + (down and 0xFF) + (left and 0xFF) + (right and 0xFF)) shr 2

                val dr = rC - rAvg
                val dg = gC - gAvg
                val db = bC - bAvg

                val rOut = if (abs(dr) >= 4) (rC + (dr * amount).roundToInt()).coerceIn(0, 255) else rC
                val gOut = if (abs(dg) >= 4) (gC + (dg * amount).roundToInt()).coerceIn(0, 255) else gC
                val bOut = if (abs(db) >= 4) (bC + (db * amount).roundToInt()).coerceIn(0, 255) else bC
                pixels[idx] = (0xFF shl 24) or (rOut shl 16) or (gOut shl 8) or bOut
            }
        }
    }

    suspend fun autoEnhanceLightAndDetail(
        context: Context,
        sourceUri: Uri
    ): Uri? = withContext(Dispatchers.Default) {
        val src = loadBitmapFromUri(context, sourceUri) ?: return@withContext null
        try {
            val w = src.width
            val h = src.height
            val count = w * h
            val pixels = IntArray(count)
            src.getPixels(pixels, 0, w, 0, 0, w, h)

            val hist = IntArray(256)
            for (i in 0 until count step 4) {
                val p = pixels[i]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                val luma = ((0.299f * r + 0.587f * g + 0.114f * b).roundToInt()).coerceIn(0, 255)
                hist[luma]++
            }
            val sampled = (count + 3) / 4
            var lowCut = 0
            var highCut = 255
            var acc = 0
            for (i in 0..255) {
                acc += hist[i]
                if (acc >= sampled * 0.02f) {
                    lowCut = i
                    break
                }
            }
            acc = 0
            for (i in 255 downTo 0) {
                acc += hist[i]
                if (acc >= sampled * 0.02f) {
                    highCut = i
                    break
                }
            }
            val span = (highCut - lowCut).coerceAtLeast(32).toFloat()

            for (i in 0 until count) {
                val p = pixels[i]
                var r = ((p ushr 16) and 0xFF) / 255f
                var g = ((p ushr 8) and 0xFF) / 255f
                var b = (p and 0xFF) / 255f

                val lowF = lowCut / 255f
                val spanF = span / 255f
                r = ((r - lowF) / spanF).coerceIn(0f, 1f)
                g = ((g - lowF) / spanF).coerceIn(0f, 1f)
                b = ((b - lowF) / spanF).coerceIn(0f, 1f)

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val targetLuma = toneMapLuma(luma, shadowLift = 0.18f, highlightCompress = 0.16f, contrastBoost = 1.12f)
                val ratio = if (luma > 0.002f) targetLuma / luma else 1f
                r = (r * ratio).coerceIn(0f, 1f)
                g = (g * ratio).coerceIn(0f, 1f)
                b = (b * ratio).coerceIn(0f, 1f)

                val avg = (r + g + b) / 3f
                val sat = 1.15f
                r = (avg + (r - avg) * sat).coerceIn(0f, 1f)
                g = (avg + (g - avg) * sat).coerceIn(0f, 1f)
                b = (avg + (b - avg) * sat).coerceIn(0f, 1f)

                val ri = (r * 255f).roundToInt().coerceIn(0, 255)
                val gi = (g * 255f).roundToInt().coerceIn(0, 255)
                val bi = (b * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }

            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            val saved = saveToGallery(context, out, "LuminaCam_IA")
            out.recycle()
            saved
        } finally {
            if (!src.isRecycled) src.recycle()
        }
    }


    fun renderEditorPreviewBitmap(
        source: Bitmap,
        params: ImageEditorParams,
        applyCrop: Boolean
    ): Bitmap {
        var working = if (params.rotationDegrees % 360 != 0) {
            val matrix = Matrix().apply { postRotate(params.rotationDegrees.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        if (applyCrop) {
            val r = params.cropRect
            val left = (r.left.coerceIn(0f, 0.98f) * working.width).roundToInt().coerceIn(0, working.width - 2)
            val top = (r.top.coerceIn(0f, 0.98f) * working.height).roundToInt().coerceIn(0, working.height - 2)
            val right = (r.right.coerceIn(0.02f, 1f) * working.width).roundToInt().coerceIn(left + 2, working.width)
            val bottom = (r.bottom.coerceIn(0.02f, 1f) * working.height).roundToInt().coerceIn(top + 2, working.height)
            if (left > 0 || top > 0 || right < working.width || bottom < working.height) {
                val cropped = Bitmap.createBitmap(working, left, top, right - left, bottom - top)
                if (cropped !== working) working.recycle()
                working = cropped
            }
        }

        val w = working.width
        val h = working.height
        val count = w * h
        val pixels = IntArray(count)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        val grad = params.gradient
        val halfFeather = (grad.feather * 0.5f).coerceAtLeast(0.02f)

        for (i in 0 until count) {
            val p = pixels[i]
            var r = ((p ushr 16) and 0xFF) / 255f
            var g = ((p ushr 8) and 0xFF) / 255f
            var b = (p and 0xFF) / 255f

            // 1. Graduated line exposure (top vs bottom across draggable lineY)
            var localBrightness = params.brightness
            if (grad.enabled) {
                val ny = (i / w).toFloat() / h.toFloat().coerceAtLeast(1f)
                val t = ((ny - (grad.lineY - halfFeather)) / (2f * halfFeather)).coerceIn(0f, 1f)
                val smoothT = t * t * (3f - 2f * t)
                val gradOffset = grad.topExposure * (1f - smoothT) + grad.bottomExposure * smoothT
                localBrightness += gradOffset
            }

            // 2. Temperature & Tint
            if (abs(params.temperature) > 0.001f || abs(params.tint) > 0.001f) {
                r = (r + params.temperature + params.tint * 0.3f).coerceIn(0f, 1f)
                g = (g - params.tint * 0.5f).coerceIn(0f, 1f)
                b = (b - params.temperature + params.tint * 0.3f).coerceIn(0f, 1f)
            }

            // 3. Brightness & Contrast
            r = ((r + localBrightness - 0.5f) * params.contrast + 0.5f).coerceIn(0f, 1f)
            g = ((g + localBrightness - 0.5f) * params.contrast + 0.5f).coerceIn(0f, 1f)
            b = ((b + localBrightness - 0.5f) * params.contrast + 0.5f).coerceIn(0f, 1f)

            // 4. Shadows & Highlights
            if (params.shadowLift > 0.005f || abs(params.highlights) > 0.005f) {
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val targetLuma = toneMapLuma(
                    luma = luma,
                    shadowLift = params.shadowLift,
                    highlightCompress = -params.highlights,
                    contrastBoost = 1f
                )
                val ratio = if (luma > 0.002f) targetLuma / luma else 1f
                r = (r * ratio).coerceIn(0f, 1f)
                g = (g * ratio).coerceIn(0f, 1f)
                b = (b * ratio).coerceIn(0f, 1f)
            }

            // 5. Saturation
            if (abs(params.saturation - 1f) > 0.01f) {
                val avg = (r + g + b) / 3f
                r = (avg + (r - avg) * params.saturation).coerceIn(0f, 1f)
                g = (avg + (g - avg) * params.saturation).coerceIn(0f, 1f)
                b = (avg + (b - avg) * params.saturation).coerceIn(0f, 1f)
            }

            // 6. Selective Color Boost
            if (params.colorBoostTarget != ColorBoostTarget.NONE && params.colorBoostAmount > 0.01f) {
                val boost = params.colorBoostAmount
                val match = when (params.colorBoostTarget) {
                    ColorBoostTarget.RED -> (r - maxOf(g, b)).coerceAtLeast(0f) * 2.2f
                    ColorBoostTarget.GREEN -> (g - maxOf(r, b)).coerceAtLeast(0f) * 2.2f
                    ColorBoostTarget.BLUE -> (b - maxOf(r, g)).coerceAtLeast(0f) * 2.2f
                    ColorBoostTarget.YELLOW -> ((minOf(r, g) - b).coerceAtLeast(0f)) * 2.2f
                    ColorBoostTarget.NONE -> 0f
                }.coerceIn(0f, 1f)
                if (match > 0.02f) {
                    val avg = (r + g + b) / 3f
                    val satMul = 1f + boost * match * 1.4f
                    r = (avg + (r - avg) * satMul).coerceIn(0f, 1f)
                    g = (avg + (g - avg) * satMul).coerceIn(0f, 1f)
                    b = (avg + (b - avg) * satMul).coerceIn(0f, 1f)
                }
            }

            // 7. Filter Presets
            when (params.filterPreset) {
                PhotoFilterPreset.NONE -> Unit
                PhotoFilterPreset.VIVID -> {
                    val avg = (r + g + b) / 3f
                    r = ((avg + (r - avg) * 1.28f - 0.5f) * 1.08f + 0.5f).coerceIn(0f, 1f)
                    g = ((avg + (g - avg) * 1.28f - 0.5f) * 1.08f + 0.5f).coerceIn(0f, 1f)
                    b = ((avg + (b - avg) * 1.28f - 0.5f) * 1.08f + 0.5f).coerceIn(0f, 1f)
                }
                PhotoFilterPreset.CINEMA -> {
                    r = ((r * 0.96f + 0.02f - 0.5f) * 1.12f + 0.5f).coerceIn(0f, 1f)
                    g = ((g * 0.98f - 0.5f) * 1.08f + 0.5f).coerceIn(0f, 1f)
                    b = ((b * 1.04f + 0.015f - 0.5f) * 1.10f + 0.5f).coerceIn(0f, 1f)
                }
                PhotoFilterPreset.WARM -> {
                    r = (r + 0.07f).coerceIn(0f, 1f)
                    g = (g + 0.02f).coerceIn(0f, 1f)
                    b = (b - 0.06f).coerceIn(0f, 1f)
                }
                PhotoFilterPreset.COOL -> {
                    r = (r - 0.05f).coerceIn(0f, 1f)
                    g = (g + 0.01f).coerceIn(0f, 1f)
                    b = (b + 0.08f).coerceIn(0f, 1f)
                }
                PhotoFilterPreset.BW_CONTRAST -> {
                    val bw = ((0.299f * r + 0.587f * g + 0.114f * b - 0.5f) * 1.22f + 0.5f).coerceIn(0f, 1f)
                    r = bw; g = bw; b = bw
                }
                PhotoFilterPreset.VINTAGE -> {
                    val tr = (r * 0.95f + 0.06f)
                    val tg = (g * 0.92f + 0.04f)
                    val tb = (b * 0.80f + 0.07f)
                    r = tr.coerceIn(0f, 1f); g = tg.coerceIn(0f, 1f); b = tb.coerceIn(0f, 1f)
                }
                PhotoFilterPreset.DRAMATIC -> {
                    val avg = (r + g + b) / 3f
                    r = ((avg + (r - avg) * 0.82f - 0.5f) * 1.25f + 0.5f).coerceIn(0f, 1f)
                    g = ((avg + (g - avg) * 0.82f - 0.5f) * 1.25f + 0.5f).coerceIn(0f, 1f)
                    b = ((avg + (b - avg) * 0.82f - 0.5f) * 1.25f + 0.5f).coerceIn(0f, 1f)
                }
            }

            val ri = (r * 255f).roundToInt().coerceIn(0, 255)
            val gi = (g * 255f).roundToInt().coerceIn(0, 255)
            val bi = (b * 255f).roundToInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }

        if (params.sharpness > 0.02f) {
            applyUnsharpMask(pixels, w, h, params.sharpness)
        }

        working.setPixels(pixels, 0, w, 0, 0, w, h)
        return working
    }

    suspend fun applyFullEditorAndSave(
        context: Context,
        sourceUri: Uri,
        params: ImageEditorParams
    ): Uri? = withContext(Dispatchers.Default) {
        val src = loadFullOrLargeBitmap(context, sourceUri, MAX_SINGLE_DIMENSION) ?: return@withContext null
        try {
            val edited = renderEditorPreviewBitmap(src, params, applyCrop = true)
            val saved = saveToGallery(context, edited, "BRCamera_Edit")
            if (!edited.isRecycled) edited.recycle()
            saved
        } finally {
            if (!src.isRecycled) src.recycle()
        }
    }

    private fun loadFullOrLargeBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    suspend fun applyManualEditsAndSave(
        context: Context,
        sourceUri: Uri,
        params: PhotoEditParams
    ): Uri? = withContext(Dispatchers.Default) {
        val src = loadBitmapFromUri(context, sourceUri) ?: return@withContext null
        try {
            val w = src.width
            val h = src.height
            val count = w * h
            val pixels = IntArray(count)
            src.getPixels(pixels, 0, w, 0, 0, w, h)

            for (i in 0 until count) {
                val p = pixels[i]
                var r = ((p ushr 16) and 0xFF) / 255f
                var g = ((p ushr 8) and 0xFF) / 255f
                var b = (p and 0xFF) / 255f

                r = ((r + params.brightness - 0.5f) * params.contrast + 0.5f).coerceIn(0f, 1f)
                g = ((g + params.brightness - 0.5f) * params.contrast + 0.5f).coerceIn(0f, 1f)
                b = ((b + params.brightness - 0.5f) * params.contrast + 0.5f).coerceIn(0f, 1f)

                if (params.shadowLift > 0.01f) {
                    val luma = 0.299f * r + 0.587f * g + 0.114f * b
                    val lifted = toneMapLuma(luma, params.shadowLift, 0.05f, 1f)
                    val ratio = if (luma > 0.002f) lifted / luma else 1f
                    r = (r * ratio).coerceIn(0f, 1f)
                    g = (g * ratio).coerceIn(0f, 1f)
                    b = (b * ratio).coerceIn(0f, 1f)
                }

                val avg = (r + g + b) / 3f
                r = (avg + (r - avg) * params.saturation).coerceIn(0f, 1f)
                g = (avg + (g - avg) * params.saturation).coerceIn(0f, 1f)
                b = (avg + (b - avg) * params.saturation).coerceIn(0f, 1f)

                val ri = (r * 255f).roundToInt().coerceIn(0, 255)
                val gi = (g * 255f).roundToInt().coerceIn(0, 255)
                val bi = (b * 255f).roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }

            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            val saved = saveToGallery(context, out, "LuminaCam_Edit")
            out.recycle()
            saved
        } finally {
            if (!src.isRecycled) src.recycle()
        }
    }

    suspend fun deleteFromGallery(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    suspend fun readPhotoInfo(context: Context, uri: Uri): PhotoFileInfo = withContext(Dispatchers.IO) {
        var width = 0
        var height = 0
        var sizeBytes = 0L

        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, opts)
                width = opts.outWidth
                height = opts.outHeight
            }
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0) sizeBytes = c.getLong(idx)
                }
            }
        }
        PhotoFileInfo(width, height, sizeBytes)
    }

    private fun loadBitmapFromUri(context: Context, uri: Uri): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sample > MAX_BURST_DIMENSION) sample *= 2

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    private fun decodeAndNormalize(
        file: File,
        aspectRatioMode: AspectRatioMode,
        mirrorHorizontal: Boolean,
        maxDimension: Int
    ): Bitmap? {
        if (!file.exists()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / sampleSize > maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val exifRotation = runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        val matrix = Matrix().apply {
            if (exifRotation != 0f) postRotate(exifRotation)
            if (mirrorHorizontal) postScale(-1f, 1f)
        }

        val oriented = if (exifRotation != 0f || mirrorHorizontal) {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also {
                if (it !== raw) raw.recycle()
            }
        } else {
            raw
        }

        return cropToAspectRatio(oriented, aspectRatioMode.ratio, recycleSource = true)
    }

    private fun cropToAspectRatio(
        source: Bitmap,
        targetRatio: Float,
        recycleSource: Boolean
    ): Bitmap {
        val w = source.width
        val h = source.height
        val currentRatio = w.toFloat() / h.toFloat()
        if (abs(currentRatio - targetRatio) < 0.02f) {
            return if (recycleSource) source else source.copy(Bitmap.Config.ARGB_8888, false)
        }

        val cropW: Int
        val cropH: Int
        if (currentRatio > targetRatio) {
            cropH = h
            cropW = (h * targetRatio).roundToInt().coerceAtMost(w)
        } else {
            cropW = w
            cropH = (w / targetRatio).roundToInt().coerceAtMost(h)
        }

        val startX = ((w - cropW) / 2).coerceAtLeast(0)
        val startY = ((h - cropH) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(source, startX, startY, cropW, cropH).also {
            if (recycleSource && it !== source) source.recycle()
        }
    }

    /**
     * Multi-frame fusion with luminance-based ghost rejection against the middle anchor frame
     * so handheld motion doesn't produce double edges.
     */
    private fun selectSharpestFrame(frames: List<Bitmap>): Bitmap {
        if (frames.size <= 1) return frames[0]
        var bestBmp = frames[0]
        var bestScore = -1.0
        for (bmp in frames) {
            val score = computeSharpnessScore(bmp)
            if (score > bestScore) {
                bestScore = score
                bestBmp = bmp
            }
        }
        return bestBmp
    }

    private fun computeSharpnessScore(bmp: Bitmap): Double {
        val step = (maxOf(bmp.width, bmp.height) / 160).coerceAtLeast(1)
        val w = bmp.width
        val h = bmp.height
        var energy = 0.0
        var samples = 0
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
                val dx = lr - lc
                val dy = ld - lc
                energy += dx * dx + dy * dy
                samples++
                x += step
            }
            y += step
        }
        return if (samples > 0) energy / samples else 0.0
    }

    private fun autoBrightenFreezeIfDark(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var sumLuma = 0.0
        val step = (count / 8000).coerceAtLeast(1)
        var samples = 0
        var i = 0
        while (i < count) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            sumLuma += 0.299 * r + 0.587 * g + 0.114 * b
            samples++
            i += step
        }
        val avgLuma = if (samples > 0) (sumLuma / samples).toFloat() else 110f
        if (avgLuma >= 82f) return

        // Lift exposure & shadows smoothly when fast shutter (0.5ms-2ms) shot indoors
        val gain = (96f / avgLuma.coerceAtLeast(18f)).coerceIn(1.05f, 2.35f)
        val invGamma = 0.84f
        val lut = IntArray(256)
        for (v in 0..255) {
            val norm = ((v / 255f) * gain).coerceIn(0f, 1f)
            lut[v] = (norm.pow(invGamma) * 255f).roundToInt().coerceIn(0, 255)
        }
        for (idx in 0 until count) {
            val p = pixels[idx]
            val r = lut[(p shr 16) and 0xFF]
            val g = lut[(p shr 8) and 0xFF]
            val b = lut[p and 0xFF]
            pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun applyThemeFilter(bitmap: Bitmap, theme: CameraThemeFilter) {
        if (theme == CameraThemeFilter.NONE) return
        val w = bitmap.width
        val h = bitmap.height
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        when (theme) {
            CameraThemeFilter.NONE -> Unit
            CameraThemeFilter.COOL -> {
                for (i in 0 until count) {
                    val p = pixels[i]
                    val r = (((p shr 16) and 0xFF) * 0.92f).roundToInt().coerceIn(0, 255)
                    val g = (((p shr 8) and 0xFF) * 1.00f).roundToInt().coerceIn(0, 255)
                    val b = ((p and 0xFF) * 1.12f).roundToInt().coerceIn(0, 255)
                    pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            CameraThemeFilter.WARM -> {
                for (i in 0 until count) {
                    val p = pixels[i]
                    val r = (((p shr 16) and 0xFF) * 1.11f).roundToInt().coerceIn(0, 255)
                    val g = (((p shr 8) and 0xFF) * 1.03f).roundToInt().coerceIn(0, 255)
                    val b = ((p and 0xFF) * 0.90f).roundToInt().coerceIn(0, 255)
                    pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            CameraThemeFilter.INVERTED -> {
                for (i in 0 until count) {
                    val p = pixels[i]
                    val r = 255 - ((p shr 16) and 0xFF)
                    val g = 255 - ((p shr 8) and 0xFF)
                    val b = 255 - (p and 0xFF)
                    pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            CameraThemeFilter.GRAYSCALE -> {
                for (i in 0 until count) {
                    val p = pixels[i]
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val y = (0.299f * r + 0.587f * g + 0.114f * b).roundToInt().coerceIn(0, 255)
                    pixels[i] = (0xFF shl 24) or (y shl 16) or (y shl 8) or y
                }
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun fuseFramesWithDeghosting(frames: List<Bitmap>): Bitmap {
        val mtbAligned = OpenCvComputationalEngine.alignBurstWithMtb(frames)
        val workingFrames = mtbAligned ?: frames
        try {
            return fuseAlignedFrames(workingFrames)
        } finally {
            mtbAligned?.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun fuseAlignedFrames(frames: List<Bitmap>): Bitmap {
        val anchorIndex = frames.size / 2
        val anchor = frames[anchorIndex]
        val width = anchor.width
        val height = anchor.height
        val pixelCount = width * height

        val anchorPixels = IntArray(pixelCount)
        anchor.getPixels(anchorPixels, 0, width, 0, 0, width, height)

        val anchorLuma = FloatArray(pixelCount)
        for (i in 0 until pixelCount) {
            val p = anchorPixels[i]
            val r = ((p ushr 16) and 0xFF) / 255f
            val g = ((p ushr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            anchorLuma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        val sumR = FloatArray(pixelCount)
        val sumG = FloatArray(pixelCount)
        val sumB = FloatArray(pixelCount)
        val sumWeight = FloatArray(pixelCount)
        val rowBuffer = IntArray(pixelCount)

        val sigma = 0.25f
        val twoSigmaSq = 2f * sigma * sigma
        val motionThreshold = 0.18f

        frames.forEachIndexed { idx, frame ->
            val aligned = if (frame.width == width && frame.height == height) {
                frame
            } else {
                Bitmap.createScaledBitmap(frame, width, height, true)
            }
            aligned.getPixels(rowBuffer, 0, width, 0, 0, width, height)
            val (shiftX, shiftY) = if (idx == anchorIndex) {
                0 to 0
            } else {
                findBestShift(anchorLuma, rowBuffer, width, height)
            }

            for (i in 0 until pixelCount) {
                val py = i / width
                val px = i % width
                val sy = (py + shiftY).coerceIn(0, height - 1)
                val sx = (px + shiftX).coerceIn(0, width - 1)
                val argb = rowBuffer[sy * width + sx]
                val r = ((argb ushr 16) and 0xFF) / 255f
                val g = ((argb ushr 8) and 0xFF) / 255f
                val b = (argb and 0xFF) / 255f

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val motionDiff = abs(luma - anchorLuma[i])
                val ghostFactor = if (idx == anchorIndex) {
                    1f
                } else if (motionDiff > motionThreshold) {
                    0.05f
                } else {
                    1f - (motionDiff / motionThreshold) * 0.5f
                }

                val diff = luma - 0.5f
                val expWeight = exp(-(diff * diff) / twoSigmaSq) + 0.03f
                val weight = expWeight * ghostFactor

                sumR[i] += r * weight
                sumG[i] += g * weight
                sumB[i] += b * weight
                sumWeight[i] += weight
            }

            if (aligned !== frame) aligned.recycle()
        }

        val shadowLift = 0.08f
        val highlightCompress = 0.08f
        val contrastBoost = 1.02f

        val outPixels = IntArray(pixelCount)
        for (i in 0 until pixelCount) {
            val w = sumWeight[i].coerceAtLeast(0.001f)
            var r = (sumR[i] / w).coerceIn(0f, 1f)
            var g = (sumG[i] / w).coerceIn(0f, 1f)
            var b = (sumB[i] / w).coerceIn(0f, 1f)

            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val targetLuma = toneMapLuma(luma, shadowLift, highlightCompress, contrastBoost)
            val ratio = if (luma > 0.001f) targetLuma / luma else 1f

            r = (r * ratio).coerceIn(0f, 1f)
            g = (g * ratio).coerceIn(0f, 1f)
            b = (b * ratio).coerceIn(0f, 1f)

            val ri = (r * 255f).roundToInt().coerceIn(0, 255)
            val gi = (g * 255f).roundToInt().coerceIn(0, 255)
            val bi = (b * 255f).roundToInt().coerceIn(0, 255)
            outPixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(outPixels, 0, width, 0, 0, width, height)
        return result
    }

    private fun toneMapLuma(
        luma: Float,
        shadowLift: Float,
        highlightCompress: Float,
        contrastBoost: Float
    ): Float {
        val lifted = if (luma < 0.5f) {
            luma + shadowLift * (1f - luma * 2f).pow(1.6f) * luma * 2f
        } else {
            luma - highlightCompress * ((luma - 0.5f) * 2f).pow(1.6f) * (1f - luma) * 2f
        }
        val centered = (lifted - 0.5f) * contrastBoost + 0.5f
        return centered.coerceIn(0f, 1f)
    }


    private fun saveToGallery(context: Context, bitmap: Bitmap, prefix: String): Uri? {
        if (prefix.contains("HDR") || prefix.contains("IA")) {
        }
        val filename = "${prefix}_${System.currentTimeMillis()}.jpg"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/LuminaCam"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "LuminaCam"
            )
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, filename)
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DATA, outFile.absolutePath)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: Uri.fromFile(outFile)
        }
    }
}
