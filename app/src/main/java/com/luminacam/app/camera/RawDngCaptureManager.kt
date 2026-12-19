package com.luminacam.app.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.view.Surface
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream

/**
 * Native Camera2 + DngCreator RAW_SENSOR (.dng) capture manager.
 * Includes AE/AF convergence warmup and proper EXIF orientation in DngCreator
 * so RAW DNG files are upright and properly exposed.
 */
object RawDngCaptureManager {

    @SuppressLint("MissingPermission")
    suspend fun captureRawDng(
        context: Context,
        cameraId: String,
        displayRotation: Int = Surface.ROTATION_0,
        manualExposureEnabled: Boolean = false,
        manualIso: Int? = null,
        manualShutterNs: Long? = null
    ): Uri? = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val chars = runCatching { manager.getCameraCharacteristics(cameraId) }.getOrNull()
            ?: return@withContext null
        val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: return@withContext null
        val rawSizes = streamMap.getOutputSizes(ImageFormat.RAW_SENSOR)
        val rawSize = rawSizes?.maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: return@withContext null

        val thread = HandlerThread("LuminaRawDngThread").apply { start() }
        val handler = Handler(thread.looper)
        val reader = ImageReader.newInstance(rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, 2)

        var cameraDevice: CameraDevice? = null
        var captureSession: CameraCaptureSession? = null

        try {
            val deviceDeferred = CompletableDeferred<CameraDevice?>()
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    deviceDeferred.complete(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (!deviceDeferred.isCompleted) deviceDeferred.complete(null)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (!deviceDeferred.isCompleted) deviceDeferred.complete(null)
                }
            }, handler)

            cameraDevice = withTimeoutOrNull(4000L) { deviceDeferred.await() }
                ?: return@withContext null

            val sessionDeferred = CompletableDeferred<CameraCaptureSession?>()
            @Suppress("DEPRECATION")
            cameraDevice.createCaptureSession(
                listOf(reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        sessionDeferred.complete(session)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        if (!sessionDeferred.isCompleted) sessionDeferred.complete(null)
                    }
                },
                handler
            )

            captureSession = withTimeoutOrNull(4000L) { sessionDeferred.await() }
                ?: return@withContext null

            // 1. AE/AF warmup frames (discarded) so sensor doesn't fire dark/unfocused on frame 0
            if (!manualExposureEnabled) {
                val warmupReady = CompletableDeferred<Unit>()
                reader.setOnImageAvailableListener({ r ->
                    runCatching { r.acquireLatestImage()?.close() }
                }, handler)

                val warmupRequest = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(reader.surface)
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                }.build()

                var warmupCount = 0
                captureSession.setRepeatingRequest(
                    warmupRequest,
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(
                            session: CameraCaptureSession,
                            request: CaptureRequest,
                            result: TotalCaptureResult
                        ) {
                            warmupCount++
                            val aeState = result.get(CaptureResult.CONTROL_AE_STATE)
                            val converged = aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                                aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED ||
                                warmupCount >= 10
                            if (converged && !warmupReady.isCompleted) {
                                warmupReady.complete(Unit)
                            }
                        }
                    },
                    handler
                )
                withTimeoutOrNull(900L) { warmupReady.await() }
                runCatching { captureSession.stopRepeating() }
            }

            // 2. Capture final RAW_SENSOR still frame
            val imageDeferred = CompletableDeferred<android.media.Image?>()
            val resultDeferred = CompletableDeferred<TotalCaptureResult?>()

            reader.setOnImageAvailableListener({ r ->
                val img = runCatching { r.acquireLatestImage() }.getOrNull()
                if (!imageDeferred.isCompleted) imageDeferred.complete(img)
                else img?.close()
            }, handler)

            val requestBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                if (manualExposureEnabled && manualIso != null && manualShutterNs != null) {
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.SENSOR_SENSITIVITY, manualIso)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, manualShutterNs)
                } else {
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                }
            }

            captureSession.capture(
                requestBuilder.build(),
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        if (!resultDeferred.isCompleted) resultDeferred.complete(result)
                    }
                },
                handler
            )

            val rawImage = withTimeoutOrNull(5000L) { imageDeferred.await() }
            val totalResult = withTimeoutOrNull(5000L) { resultDeferred.await() }

            if (rawImage == null || totalResult == null) {
                rawImage?.close()
                return@withContext null
            }

            val exifOrientation = computeExifOrientation(chars, displayRotation)
            return@withContext rawImage.use { img ->
                saveDngToGallery(context, chars, totalResult, img, exifOrientation)
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { captureSession?.close() }
            runCatching { cameraDevice?.close() }
            runCatching { reader.close() }
            runCatching { thread.quitSafely() }
        }
    }

    private fun computeExifOrientation(
        chars: CameraCharacteristics,
        displayRotation: Int
    ): Int {
        val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val isFront = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        val deviceDegrees = when (displayRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val jpegRotation = if (isFront) {
            (sensorOrientation + deviceDegrees) % 360
        } else {
            (sensorOrientation - deviceDegrees + 360) % 360
        }
        return when (jpegRotation) {
            90 -> ExifInterface.ORIENTATION_ROTATE_90
            180 -> ExifInterface.ORIENTATION_ROTATE_180
            270 -> ExifInterface.ORIENTATION_ROTATE_270
            else -> ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun saveDngToGallery(
        context: Context,
        chars: CameraCharacteristics,
        result: TotalCaptureResult,
        image: android.media.Image,
        exifOrientation: Int
    ): Uri? {
        val filename = "LuminaCam_RAW_${System.currentTimeMillis()}.dng"
        val dngCreator = DngCreator(chars, result).apply {
            setOrientation(exifOrientation)
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/x-adobe-dng")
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
                    dngCreator.writeImage(out, image)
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
                    dngCreator.writeImage(out, image)
                }
                Uri.fromFile(outFile)
            }
        } finally {
            runCatching { dngCreator.close() }
        }
    }
}
