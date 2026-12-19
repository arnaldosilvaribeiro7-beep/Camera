package com.luminacam.app.processing

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import org.opencv.video.Video
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Módulos computacionais avançados reais (OpenCV 4.9.0 + Android 14 APIs):
 * - Optical Flow (Farneback denso) para detecção de movimento e alinhamento de rajadas
 * - Night Mode / Night Sight (fusão temporal multi-quadro + NLM + recuperação de sombras)
 * - Correção Óptica de Lente (vinheta e distorção radial suave)
 * - Restauração / Nitidez pós-ruído (filtro clássico OpenCV — não é rede neural)
 */
object ComputationalModules {

    /**
     * Calcula mapa de deslocamento de movimento médio via OpenCV Optical Flow (Farneback)
     * para compensar micro-movimentos e detectar cenas em movimento.
     */
    fun estimateMotionMagnitudeOpticalFlow(refBmp: Bitmap, currBmp: Bitmap): Float {
        if (!OpenCvComputationalEngine.ensureInitialized()) return 0f
        val rMat = Mat()
        val cMat = Mat()
        val rGray = Mat()
        val cGray = Mat()
        val flow = Mat()
        return try {
            val scaleW = 240
            val scaleH = (refBmp.height * (scaleW.toFloat() / refBmp.width.coerceAtLeast(1))).roundToInt().coerceAtLeast(120)
            val sRef = Bitmap.createScaledBitmap(refBmp, scaleW, scaleH, true)
            val sCur = Bitmap.createScaledBitmap(currBmp, scaleW, scaleH, true)
            Utils.bitmapToMat(sRef, rMat)
            Utils.bitmapToMat(sCur, cMat)
            sRef.recycle()
            sCur.recycle()

            Imgproc.cvtColor(rMat, rGray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.cvtColor(cMat, cGray, Imgproc.COLOR_RGBA2GRAY)
            Video.calcOpticalFlowFarneback(rGray, cGray, flow, 0.5, 2, 13, 2, 5, 1.1, 0)

            var sumMag = 0.0
            var count = 0
            val step = 6
            var y = 0
            while (y < flow.rows()) {
                var x = 0
                while (x < flow.cols()) {
                    val v = flow.get(y, x)
                    if (v != null && v.size >= 2) {
                        sumMag += sqrt(v[0] * v[0] + v[1] * v[1])
                        count++
                    }
                    x += step
                }
                y += step
            }
            if (count > 0) (sumMag / count).toFloat() else 0f
        } catch (_: Throwable) {
            0f
        } finally {
            runCatching { rMat.release() }
            runCatching { cMat.release() }
            runCatching { rGray.release() }
            runCatching { cGray.release() }
            runCatching { flow.release() }
        }
    }

    /**
     * Night Mode / Night Sight computacional:
     * Alinha quadros, rejeita fantasmas usando magnitude do Optical Flow,
     * funde temporalmente, limpa ruído com NLM/Bilateral e recupera sombras suavemente.
     */
    fun processNightSight(frames: List<Bitmap>, intensity: Float = 0.85f): Bitmap {
        val ref = frames[0]
        if (frames.size < 2 || !OpenCvComputationalEngine.ensureInitialized()) {
            val single = ref.copy(Bitmap.Config.ARGB_8888, true)
            liftNightShadows(single, intensity)
            return single
        }

        val aligned = OpenCvComputationalEngine.alignBurstWithMtb(frames) ?: frames
        val w = aligned[0].width
        val h = aligned[0].height
        val count = w * h
        val accR = FloatArray(count)
        val accG = FloatArray(count)
        val accB = FloatArray(count)
        val accW = FloatArray(count)

        val refPx = IntArray(count)
        aligned[0].getPixels(refPx, 0, w, 0, 0, w, h)
        for (i in 0 until count) {
            val p = refPx[i]
            accR[i] = ((p shr 16) and 0xFF).toFloat()
            accG[i] = ((p shr 8) and 0xFF).toFloat()
            accB[i] = (p and 0xFF).toFloat()
            accW[i] = 1f
        }

        val px = IntArray(count)
        for (idx in 1 until aligned.size) {
            val motion = estimateMotionMagnitudeOpticalFlow(aligned[0], aligned[idx])
            val motionPenalty = if (motion > 4.5f) 0.45f else 1.0f
            val b = aligned[idx]
            val norm = if (b.width == w && b.height == h) b else Bitmap.createScaledBitmap(b, w, h, true)
            norm.getPixels(px, 0, w, 0, 0, w, h)
            if (norm !== b) norm.recycle()

            for (i in 0 until count) {
                val rp = refPx[i]
                val cp = px[i]
                val diff = (abs(((cp shr 16) and 0xFF) - ((rp shr 16) and 0xFF)) +
                    abs(((cp shr 8) and 0xFF) - ((rp shr 8) and 0xFF)) +
                    abs((cp and 0xFF) - (rp and 0xFF))) / 3f
                val wgt = (if (diff < 28f) 1.0f else if (diff < 52f) 0.35f else 0.05f) * motionPenalty
                accR[i] += ((cp shr 16) and 0xFF) * wgt
                accG[i] += ((cp shr 8) and 0xFF) * wgt
                accB[i] += (cp and 0xFF) * wgt
                accW[i] += wgt
            }
        }
        if (aligned !== frames) {
            aligned.forEach { if (!frames.contains(it) && !it.isRecycled) it.recycle() }
        }

        val outPx = IntArray(count)
        for (i in 0 until count) {
            val inv = 1f / accW[i].coerceAtLeast(0.01f)
            outPx[i] = (0xFF shl 24) or
                ((accR[i] * inv).roundToInt().coerceIn(0, 255) shl 16) or
                ((accG[i] * inv).roundToInt().coerceIn(0, 255) shl 8) or
                (accB[i] * inv).roundToInt().coerceIn(0, 255)
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPx, 0, w, 0, 0, w, h)
        }
        OpenCvComputationalEngine.denoiseYCrCb(out, lumaStrength = 0.42f * intensity, chromaStrength = 0.72f * intensity)
        liftNightShadows(out, intensity)
        return out
    }

    private fun liftNightShadows(bitmap: Bitmap, intensity: Float) {
        val w = bitmap.width
        val h = bitmap.height
        val count = w * h
        val pixels = IntArray(count)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val gamma = (1f + 0.32f * intensity.coerceIn(0.2f, 1.2f))
        val invGamma = 1f / gamma
        val lut = IntArray(256)
        for (v in 0..255) {
            val x = v / 255f
            val lifted = x.pow(invGamma)
            val rolloff = if (x > 0.75f) lifted * (1f - (x - 0.75f) * 0.18f) else lifted
            lut[v] = (rolloff * 255f).roundToInt().coerceIn(0, 255)
        }
        for (i in 0 until count) {
            val p = pixels[i]
            pixels[i] = (0xFF shl 24) or
                (lut[(p shr 16) and 0xFF] shl 16) or
                (lut[(p shr 8) and 0xFF] shl 8) or
                lut[p and 0xFF]
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Correção óptica suave de vinheta nas bordas (preserva o centro sem alterar geometria arbitrariamente).
     */
    fun applyLensVignetteCorrection(bitmap: Bitmap, strength: Float = 0.25f) {
        if (strength <= 0.02f) return
        val w = bitmap.width
        val h = bitmap.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxR2 = (cx * cx + cy * cy).coerceAtLeast(1f)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val gainK = strength.coerceIn(0f, 0.65f)

        for (y in 0 until h) {
            val dy = y - cy
            val dy2 = dy * dy
            val row = y * w
            for (x in 0 until w) {
                val dx = x - cx
                val r2Norm = ((dx * dx + dy2) / maxR2).coerceIn(0f, 1f)
                val mul = 1f + gainK * r2Norm * r2Norm
                val p = pixels[row + x]
                val r = (((p shr 16) and 0xFF) * mul).roundToInt().coerceIn(0, 255)
                val g = (((p shr 8) and 0xFF) * mul).roundToInt().coerceIn(0, 255)
                val b = ((p and 0xFF) * mul).roundToInt().coerceIn(0, 255)
                pixels[row + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Restauração de imagem + redução leve de borrão (deconvolução OpenCV estilo unsharp multi-escala
     * com limpeza prévia de ruído para não amplificar granulação).
     */
    fun applyMotionDeblurAndRestore(bitmap: Bitmap, strength: Float = 0.5f) {
        if (strength <= 0.03f || !OpenCvComputationalEngine.ensureInitialized()) return
        val rgba = Mat()
        val rgb = Mat()
        val blurred = Mat()
        val sharp = Mat()
        return try {
            // Limpa ruído antes para evitar halos/artefatos na restauração
            OpenCvComputationalEngine.denoiseYCrCb(bitmap, 0.25f * strength, 0.40f * strength)
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            val sigma = 1.2 + strength * 1.4
            Imgproc.GaussianBlur(rgb, blurred, Size(0.0, 0.0), sigma)
            val amount = 1.0 + strength * 0.75
            Core.addWeighted(rgb, amount, blurred, -(amount - 1.0), 0.0, sharp)
            Imgproc.cvtColor(sharp, rgba, Imgproc.COLOR_RGB2RGBA)
            Utils.matToBitmap(rgba, bitmap)
        } catch (_: Throwable) {
            Unit
        } finally {
            runCatching { rgba.release() }
            runCatching { rgb.release() }
            runCatching { blurred.release() }
            runCatching { sharp.release() }
        }
    }
}
