package com.luminacam.app.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.min
import kotlin.math.roundToInt

enum class NeuralRuntime {
    LITERT,
    ONNX_RUNTIME
}

/**
 * Arquitetura definitiva: EXATAMENTE SETE modelos neurais principais (100% offline, CPU-first):
 * 1. MobileNetV4 (LiteRT) — Reconhecimento de cenas e elementos
 * 2. MediaPipe Selfie Multiclass Segmenter (LiteRT) — Segmentação 6 classes
 * 3. Real-ESRGAN-x4plus (ONNX Runtime) — Super-resolução e recuperação de detalhes
 * 4. FBCNN Color (ONNX Runtime) — Redução de ruído e remoção de artefatos JPEG
 * 5. Retinexformer (ONNX Runtime) — Iluminação adaptativa e recuperação em baixa luz
 * 6. LuckyHDR (ONNX Runtime) — Alinhamento e fusão HDR neural (~66K params)
 * 7. RT-Focuser (ONNX Runtime) — Remoção automática de borrão de movimento (5,85M params / 15,76 GMACs)
 */
enum class NeuralModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val runtime: NeuralRuntime,
    val license: String,
    val approxSizeLabel: String,
    val defaultTileSize: Int,
    val tileOverlap: Int,
    val userToggleable: Boolean = true
) {
    MOBILENET_V4(
        id = "mobilenet_v4",
        displayName = "MobileNetV4 (Scene)",
        fileName = "mobilenet_v4.tflite",
        runtime = NeuralRuntime.LITERT,
        license = "Apache-2.0",
        approxSizeLabel = "~10–15 MB (FP32) / ~3–6 MB (INT8)",
        defaultTileSize = 224,
        tileOverlap = 0
    ),
    SELFIE_MULTICLASS(
        id = "selfie_multiclass_256x256",
        displayName = "MediaPipe Selfie Multiclass Segmenter",
        fileName = "selfie_multiclass_256x256.tflite",
        runtime = NeuralRuntime.LITERT,
        license = "Apache-2.0",
        approxSizeLabel = "~16,4 MB (FP32)",
        defaultTileSize = 256,
        tileOverlap = 0
    ),
    REAL_ESRGAN_X4PLUS(
        id = "realesrgan_x4plus",
        displayName = "Real-ESRGAN-x4plus",
        fileName = "RealESRGAN_x4plus.onnx",
        runtime = NeuralRuntime.ONNX_RUNTIME,
        license = "BSD-3-Clause",
        approxSizeLabel = "~63–67 MB (FP32) / ~33 MB (FP16)",
        defaultTileSize = 128,
        tileOverlap = 12
    ),
    FBCNN_COLOR(
        id = "fbcnn_color",
        displayName = "FBCNN Color",
        fileName = "fbcnn_color.onnx",
        runtime = NeuralRuntime.ONNX_RUNTIME,
        license = "Apache-2.0",
        approxSizeLabel = "~39 MB (release)",
        defaultTileSize = 256,
        tileOverlap = 16
    ),
    RETINEXFORMER(
        id = "retinexformer",
        displayName = "Retinexformer Adaptive Lighting",
        fileName = "retinexformer.onnx",
        runtime = NeuralRuntime.ONNX_RUNTIME,
        license = "MIT",
        approxSizeLabel = "~3,4 MB (compacto)",
        defaultTileSize = 256,
        tileOverlap = 16,
        userToggleable = false
    ),
    LUCKY_HDR(
        id = "lucky_hdr",
        displayName = "LuckyHDR",
        fileName = "lucky_hdr.onnx",
        runtime = NeuralRuntime.ONNX_RUNTIME,
        license = "Research / Verificar licença upstream",
        approxSizeLabel = "~66K params (~0,3–1 MB FP32)",
        defaultTileSize = 256,
        tileOverlap = 16,
        userToggleable = false
    ),
    RT_FOCUSER(
        id = "rt_focuser",
        displayName = "RT-Focuser (Motion Deblur)",
        fileName = "rt_focuser.onnx",
        runtime = NeuralRuntime.ONNX_RUNTIME,
        license = "ICTA 2025 / Verificar licença upstream",
        approxSizeLabel = "5,85M params (~6–12 MB INT8/FP16)",
        defaultTileSize = 256,
        tileOverlap = 16,
        userToggleable = false
    )
}

data class NeuralModelStatus(
    val spec: NeuralModelSpec,
    val isAvailableLocally: Boolean,
    val sourceLocation: String
)

/**
 * Máscara multiclasse do MediaPipe Selfie Multiclass Segmenter (256x256, 6 classes):
 * 0 = Fundo | 1 = Cabelo | 2 = Pele do corpo | 3 = Pele do rosto | 4 = Roupas | 5 = Outros/Acessórios
 */
data class MulticlassSegmentationMask(
    val width: Int,
    val height: Int,
    val classIds: ByteArray,
    val foregroundConfidence: FloatArray
)

/**
 * Gerenciador central de inferência neural local para os 7 modelos principais.
 *
 * Restrições reais para Motorola Moto G53 5G (Snapdragon 480+, Adreno 619, ~4 GB RAM):
 * - CPU obrigatório (sem delegates GPU instáveis).
 * - Zero downloads silenciosos em segundo plano / zero APIs externas.
 * - Um único modelo carregado por vez, com liberação imediata em finally.
 * - Processamento por blocos (tiling) com sobreposição para modelos pesados.
 * - Fallback transparente para algoritmos computacionais clássicos quando um peso .tflite/.onnx não estiver presente.
 */
object NeuralModelManager {

    private const val MIN_FREE_RAM_BYTES = 180L * 1024L * 1024L
    private const val MAX_NEURAL_OUTPUT_DIM = 4096

    @Volatile
    private var env: OrtEnvironment? = null

    fun inspectModels(context: Context): List<NeuralModelStatus> {
        return NeuralModelSpec.entries.map { spec ->
            val privateFile = File(File(context.filesDir, "models"), spec.fileName)
            when {
                privateFile.exists() && privateFile.length() > 1024L ->
                    NeuralModelStatus(spec, true, "Armazenamento local")
                hasAssetModel(context, spec.fileName) ->
                    NeuralModelStatus(spec, true, "Embutido (assets)")
                else ->
                    NeuralModelStatus(spec, false, "Peso não instalado")
            }
        }
    }

    fun isModelAvailable(context: Context, spec: NeuralModelSpec): Boolean {
        val privateFile = File(File(context.filesDir, "models"), spec.fileName)
        if (privateFile.exists() && privateFile.length() > 1024L) return true
        return hasAssetModel(context, spec.fileName)
    }

    fun hasEnoughMemoryForInference(): Boolean {
        val rt = Runtime.getRuntime()
        val used = rt.totalMemory() - rt.freeMemory()
        val remaining = rt.maxMemory() - used
        return remaining >= MIN_FREE_RAM_BYTES
    }

    /** IA 1 — MobileNetV4 (LiteRT) */
    fun runMobileNetV4SceneIndex(context: Context, source: Bitmap): Pair<Int, Float>? {
        val spec = NeuralModelSpec.MOBILENET_V4
        if (!hasEnoughMemoryForInference() || !isModelAvailable(context, spec)) return null
        val interpreter = openLiteRtInterpreter(context, spec) ?: return null
        return try {
            val inSize = spec.defaultTileSize
            val resized = Bitmap.createScaledBitmap(source, inSize, inSize, true)
            val inputBuffer = bitmapToRgbFloatBuffer(resized, normalizeNeg1To1 = false)
            if (resized !== source && !resized.isRecycled) resized.recycle()

            val outShape = interpreter.getOutputTensor(0).shape()
            val numClasses = outShape.lastOrNull()?.coerceAtLeast(2) ?: 1000
            val output = Array(1) { FloatArray(numClasses) }
            interpreter.run(inputBuffer, output)

            val scores = output[0]
            var bestIdx = 0
            var bestScore = Float.NEGATIVE_INFINITY
            for (i in scores.indices) {
                if (scores[i] > bestScore) {
                    bestScore = scores[i]
                    bestIdx = i
                }
            }
            bestIdx to bestScore.coerceIn(0f, 1f)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { interpreter.close() }
        }
    }

    /** IA 2 — MediaPipe Selfie Multiclass Segmenter (LiteRT, 256x256, 6 classes) */
    fun runSelfieMulticlassSegmentation(context: Context, source: Bitmap): MulticlassSegmentationMask? {
        val spec = NeuralModelSpec.SELFIE_MULTICLASS
        if (!hasEnoughMemoryForInference() || !isModelAvailable(context, spec)) return null
        val interpreter = openLiteRtInterpreter(context, spec) ?: return null
        return try {
            val s = spec.defaultTileSize
            val resized = Bitmap.createScaledBitmap(source, s, s, true)
            val inputBuffer = bitmapToRgbFloatBuffer(resized, normalizeNeg1To1 = false)
            if (resized !== source && !resized.isRecycled) resized.recycle()

            val output = Array(1) { Array(s) { Array(s) { FloatArray(6) } } }
            interpreter.run(inputBuffer, output)

            val total = s * s
            val classIds = ByteArray(total)
            val fgConf = FloatArray(total)
            for (y in 0 until s) {
                val rowOff = y * s
                for (x in 0 until s) {
                    val probs = output[0][y][x]
                    var bestC = 0
                    var bestP = probs[0]
                    for (c in 1 until 6) {
                        if (probs[c] > bestP) {
                            bestP = probs[c]
                            bestC = c
                        }
                    }
                    classIds[rowOff + x] = bestC.toByte()
                    fgConf[rowOff + x] = (1f - probs[0]).coerceIn(0f, 1f)
                }
            }
            MulticlassSegmentationMask(width = s, height = s, classIds = classIds, foregroundConfidence = fgConf)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { interpreter.close() }
        }
    }

    /** IA 3 — Real-ESRGAN-x4plus (ONNX Runtime Mobile, tiled 128x128 + overlap 12) */
    fun runRealEsrganX4PlusTiled(context: Context, source: Bitmap): Bitmap? {
        val spec = NeuralModelSpec.REAL_ESRGAN_X4PLUS
        if (!hasEnoughMemoryForInference() || !isModelAvailable(context, spec)) return null
        val work = downscaleIfNeeded(source, 640)
        val out = runOnnxTiled(context, spec, work, expectedScale = 4)
        if (work !== source && !work.isRecycled) work.recycle()
        return out
    }

    /** IA 4 — FBCNN Color (ONNX Runtime Mobile, tiled 256x256 + overlap 16) */
    fun runFbcnnDenoiseTiled(context: Context, source: Bitmap): Bitmap? {
        val spec = NeuralModelSpec.FBCNN_COLOR
        if (!hasEnoughMemoryForInference() || !isModelAvailable(context, spec)) return null
        val work = downscaleIfNeeded(source, 1600)
        val out = runOnnxTiled(context, spec, work, expectedScale = 1)
        if (work !== source && !work.isRecycled) work.recycle()
        return out
    }

    /** IA 5 — Retinexformer (ONNX Runtime Mobile, iluminação adaptativa) */
    fun runRetinexformerAdaptiveLight(context: Context, source: Bitmap): Bitmap? {
        val spec = NeuralModelSpec.RETINEXFORMER
        if (!hasEnoughMemoryForInference() || !isModelAvailable(context, spec)) return null
        val work = downscaleIfNeeded(source, 1024)
        val out = runOnnxTiled(context, spec, work, expectedScale = 1)
        if (work !== source && !work.isRecycled) work.recycle()
        return out
    }

    /**
     * IA 6 — LuckyHDR (ONNX Runtime Mobile):
     * Tenta executar alinhamento + fusão neural quando lucky_hdr.onnx está presente localmente.
     * Retorna null se o peso não existir ou for incompatível, permitindo fallback real
     * baseado em alinhamento + pesos de boa exposição (nunca média simples).
     */
    fun runLuckyHdrMerge(context: Context, reference: Bitmap, secondaryFrames: List<Bitmap>): Bitmap? {
        val spec = NeuralModelSpec.LUCKY_HDR
        if (secondaryFrames.isEmpty() || !hasEnoughMemoryForInference() || !isModelAvailable(context, spec)) {
            return null
        }
        val session = openOnnxSession(context, spec) ?: return null
        val ortEnv = env ?: return null
        return try {
            val inputs = session.inputNames.toList()
            if (inputs.isEmpty()) return null
            // Se o modelo exportado aceitar entrada única empilhada (N*3 canais) ou imagem única HDR,
            // executa de forma segura; caso contrário devolve null para o fallback computacional real.
            if (inputs.size == 1) {
                val workRef = downscaleIfNeeded(reference, 1280)
                val out = inferOnnxTile(ortEnv, session, inputs[0], workRef, expectedScale = 1)
                if (workRef !== reference && !workRef.isRecycled) workRef.recycle()
                out
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { session.close() }
        }
    }

    /**
     * IA 7 — RT-Focuser (ONNX Runtime Mobile, automático, sem botão obrigatório):
     * Remoção neural de borrão de movimento (5,85M params / 15,76 GMACs, entrada 256x256 por blocos).
     * Executado SOMENTE quando o detector de qualidade identificar borrão de movimento relevante.
     */
    fun runRtFocuserDeblurTiled(context: Context, source: Bitmap): Bitmap? {
        val spec = NeuralModelSpec.RT_FOCUSER
        if (!hasEnoughMemoryForInference() || !isModelAvailable(context, spec)) return null
        val work = downscaleIfNeeded(source, 1280)
        val out = runOnnxTiled(context, spec, work, expectedScale = 1)
        if (work !== source && !work.isRecycled) work.recycle()
        return out
    }

    private fun runOnnxTiled(
        context: Context,
        spec: NeuralModelSpec,
        input: Bitmap,
        expectedScale: Int
    ): Bitmap? {
        val session = openOnnxSession(context, spec) ?: return null
        val ortEnv = env ?: return null
        return try {
            val inputName = session.inputNames.firstOrNull() ?: return null
            val inW = input.width
            val inH = input.height
            val tile = spec.defaultTileSize
            val overlap = spec.tileOverlap

            val outW = (inW * expectedScale).coerceAtMost(MAX_NEURAL_OUTPUT_DIM)
            val outH = (inH * expectedScale).coerceAtMost(MAX_NEURAL_OUTPUT_DIM)
            val scaleX = outW.toFloat() / inW.toFloat()
            val scaleY = outH.toFloat() / inH.toFloat()

            val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)

            var y = 0
            while (y < inH) {
                val tileH = min(tile, inH - y)
                var x = 0
                while (x < inW) {
                    val tileW = min(tile, inW - x)
                    val crop = Bitmap.createBitmap(input, x, y, tileW, tileH)
                    val inferred = inferOnnxTile(ortEnv, session, inputName, crop, expectedScale)
                    if (!crop.isRecycled) crop.recycle()

                    if (inferred == null) {
                        if (!result.isRecycled) result.recycle()
                        return null
                    }
                    val dst = Rect(
                        (x * scaleX).roundToInt(),
                        (y * scaleY).roundToInt(),
                        ((x + tileW) * scaleX).roundToInt(),
                        ((y + tileH) * scaleY).roundToInt()
                    )
                    canvas.drawBitmap(inferred, null, dst, null)
                    if (!inferred.isRecycled) inferred.recycle()

                    x += (tile - overlap).coerceAtLeast(1)
                    if (tileW < tile) break
                }
                y += (tile - overlap).coerceAtLeast(1)
                if (tileH < tile) break
            }
            result
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { session.close() }
        }
    }

    private fun inferOnnxTile(
        ortEnv: OrtEnvironment,
        session: OrtSession,
        inputName: String,
        tile: Bitmap,
        expectedScale: Int
    ): Bitmap? {
        val w = tile.width
        val h = tile.height
        val plane = w * h
        val pixels = IntArray(plane)
        tile.getPixels(pixels, 0, w, 0, 0, w, h)

        val floatData = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = pixels[i]
            floatData[i] = ((p shr 16) and 0xFF) / 255f
            floatData[plane + i] = ((p shr 8) and 0xFF) / 255f
            floatData[2 * plane + i] = (p and 0xFF) / 255f
        }

        val shape = longArrayOf(1L, 3L, h.toLong(), w.toLong())
        var tensor: OnnxTensor? = null
        var results: OrtSession.Result? = null
        return try {
            tensor = OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(floatData), shape)
            results = session.run(mapOf(inputName to tensor))
            val outTensor = results[0] as? OnnxTensor ?: return null
            val outShape = outTensor.info.shape
            if (outShape.size != 4 || outShape[1] < 3L) return null
            val oh = outShape[2].toInt().coerceAtLeast(1)
            val ow = outShape[3].toInt().coerceAtLeast(1)
            val outPlane = oh * ow
            val buf = outTensor.floatBuffer
            buf.rewind()
            val outArr = FloatArray(3 * outPlane)
            buf.get(outArr, 0, min(buf.remaining(), outArr.size))

            val outPx = IntArray(outPlane)
            for (i in 0 until outPlane) {
                val r = (outArr[i].coerceIn(0f, 1f) * 255f).roundToInt()
                val g = (outArr[outPlane + i].coerceIn(0f, 1f) * 255f).roundToInt()
                val b = (outArr[2 * outPlane + i].coerceIn(0f, 1f) * 255f).roundToInt()
                outPx[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            val rawOut = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).apply {
                setPixels(outPx, 0, ow, 0, 0, ow, oh)
            }
            val tw = w * expectedScale
            val th = h * expectedScale
            if (ow != tw || oh != th) {
                val scaled = Bitmap.createScaledBitmap(rawOut, tw, th, true)
                rawOut.recycle()
                scaled
            } else {
                rawOut
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { results?.close() }
            runCatching { tensor?.close() }
        }
    }

    private fun openLiteRtInterpreter(context: Context, spec: NeuralModelSpec): Interpreter? {
        return try {
            val opts = Interpreter.Options().apply { setNumThreads(2) }
            val privateFile = File(File(context.filesDir, "models"), spec.fileName)
            when {
                privateFile.exists() && privateFile.length() > 1024L -> {
                    val mapped = FileInputStream(privateFile).use { fis ->
                        fis.channel.map(FileChannel.MapMode.READ_ONLY, 0, privateFile.length())
                    }
                    Interpreter(mapped, opts)
                }
                hasAssetModel(context, spec.fileName) -> {
                    val bytes = context.assets.open("models/${spec.fileName}").use { it.readBytes() }
                    val direct = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
                    direct.put(bytes)
                    direct.rewind()
                    Interpreter(direct, opts)
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun openOnnxSession(context: Context, spec: NeuralModelSpec): OrtSession? {
        return try {
            val ortEnv = env ?: OrtEnvironment.getEnvironment().also { env = it }
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            }
            val privateFile = File(File(context.filesDir, "models"), spec.fileName)
            when {
                privateFile.exists() && privateFile.length() > 1024L ->
                    ortEnv.createSession(privateFile.absolutePath, opts)
                hasAssetModel(context, spec.fileName) -> {
                    val bytes = context.assets.open("models/${spec.fileName}").use { it.readBytes() }
                    ortEnv.createSession(bytes, opts)
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun bitmapToRgbFloatBuffer(bitmap: Bitmap, normalizeNeg1To1: Boolean): ByteBuffer {
        val w = bitmap.width
        val h = bitmap.height
        val buf = ByteBuffer.allocateDirect(4 * w * h * 3).order(ByteOrder.nativeOrder())
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        for (p in pixels) {
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            if (normalizeNeg1To1) {
                buf.putFloat(r * 2f - 1f)
                buf.putFloat(g * 2f - 1f)
                buf.putFloat(b * 2f - 1f)
            } else {
                buf.putFloat(r)
                buf.putFloat(g)
                buf.putFloat(b)
            }
        }
        buf.rewind()
        return buf
    }

    private fun hasAssetModel(context: Context, fileName: String): Boolean {
        return runCatching {
            val list = context.assets.list("models") ?: emptyArray()
            list.contains(fileName)
        }.getOrDefault(false)
    }

    private fun downscaleIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val m = maxOf(src.width, src.height)
        if (m <= maxDim) return src
        val s = maxDim.toFloat() / m.toFloat()
        return Bitmap.createScaledBitmap(
            src,
            (src.width * s).roundToInt().coerceAtLeast(1),
            (src.height * s).roundToInt().coerceAtLeast(1),
            true
        )
    }
}
