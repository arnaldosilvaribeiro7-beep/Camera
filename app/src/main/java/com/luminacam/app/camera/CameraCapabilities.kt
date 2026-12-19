package com.luminacam.app.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.util.Range

data class SensorCapabilities(
    val cameraId: String,
    val isFront: Boolean,
    val hardwareLevelLabel: String,
    val supportsRawSensor: Boolean,
    val supportsRaw10: Boolean,
    val supportsYuv420: Boolean,
    val supportsYuvReprocessing: Boolean,
    val supportsZsl: Boolean,
    val supportsManualSensor: Boolean,
    val supportsHighQualityNoiseReduction: Boolean,
    val supportsHighQualityEdge: Boolean,
    val supportsOis: Boolean,
    val isoRange: Range<Int>?,
    val exposureTimeRangeNs: Range<Long>?,
    val maxOutputSizeLabel: String
)

object CameraCapabilities {

    fun inspect(context: Context, isFront: Boolean): SensorCapabilities? {
        return runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val targetFacing = if (isFront) {
                CameraCharacteristics.LENS_FACING_FRONT
            } else {
                CameraCharacteristics.LENS_FACING_BACK
            }
            val camId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == targetFacing
            } ?: return null

            val chars = manager.getCameraCharacteristics(camId)
            val hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
            val hwLabel = when (hwLevel) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                else -> "EXTERNAL"
            }

            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            val supportsRawCap = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
            val supportsManual = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
            val supportsYuvReproc = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING)

            val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val formats = streamMap?.outputFormats ?: IntArray(0)
            val supportsRawSensor = supportsRawCap && formats.contains(ImageFormat.RAW_SENSOR)
            val supportsRaw10 = supportsRawCap && formats.contains(ImageFormat.RAW10)
            val supportsYuv420 = formats.contains(ImageFormat.YUV_420_888)

            val jpegSizes = streamMap?.getOutputSizes(ImageFormat.JPEG)
            val maxSize = jpegSizes?.maxByOrNull { it.width.toLong() * it.height.toLong() }
            val maxSizeLabel = if (maxSize != null) "${maxSize.width}×${maxSize.height}" else "—"

            val nrModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: IntArray(0)
            val edgeModes = chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: IntArray(0)
            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)

            val supportsZsl = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING) ||
                    supportsYuvReproc
            } else {
                false
            }

            SensorCapabilities(
                cameraId = camId,
                isFront = isFront,
                hardwareLevelLabel = hwLabel,
                supportsRawSensor = supportsRawSensor,
                supportsRaw10 = supportsRaw10,
                supportsYuv420 = supportsYuv420,
                supportsYuvReprocessing = supportsYuvReproc,
                supportsZsl = supportsZsl,
                supportsManualSensor = supportsManual,
                supportsHighQualityNoiseReduction = nrModes.contains(CameraCharacteristics.NOISE_REDUCTION_MODE_HIGH_QUALITY),
                supportsHighQualityEdge = edgeModes.contains(CameraCharacteristics.EDGE_MODE_HIGH_QUALITY),
                supportsOis = oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON),
                isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE),
                exposureTimeRangeNs = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE),
                maxOutputSizeLabel = maxSizeLabel
            )
        }.getOrNull()
    }
}
