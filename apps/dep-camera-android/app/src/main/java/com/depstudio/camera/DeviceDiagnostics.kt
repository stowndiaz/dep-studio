package com.depstudio.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build

data class DeviceDiagnostics(
    val cameras: List<CameraCapability>,
    val encoders: List<EncoderCapability>,
) {
    fun shortSummary(lens: CameraLens): String {
        val camera = cameras.firstOrNull { it.lens == lens }
        val avc = encoders.firstOrNull { it.mime == "video/avc" }
        val hevc = encoders.firstOrNull { it.mime == "video/hevc" }
        return listOfNotNull(
            camera?.let { "${it.label}: ${it.previewSizes.take(3).joinToString()}" },
            camera?.let { "FPS: ${it.fpsRanges.takeLast(4).joinToString()}" },
            avc?.let { "H.264: ${it.name}${if (it.hardwareAccelerated == true) " HW" else ""}" },
            hevc?.let { "H.265: ${it.name}${if (it.hardwareAccelerated == true) " HW" else ""}" },
        ).joinToString(" | ")
    }

    fun profileSupport(lens: CameraLens, profile: StreamProfile): ProfileSupport {
        val camera = cameras.firstOrNull { it.lens == lens }
            ?: return ProfileSupport(false, "Camara no encontrada")
        if ("${profile.width}x${profile.height}" !in camera.previewSizes) {
            return ProfileSupport(false, "Resolucion no soportada")
        }
        val normalFps = camera.normalFpsRanges.any { range ->
            range.lower <= profile.fps && range.upper >= profile.fps
        }
        if (normalFps) return ProfileSupport(true, "OK")

        val highSpeedFps = camera.highSpeedProfiles.any { it.width == profile.width && it.height == profile.height && it.fps >= profile.fps }
        return if (highSpeedFps) {
            ProfileSupport(false, "60 FPS requiere modo high-speed pendiente")
        } else {
            ProfileSupport(false, "Max ${camera.maxNormalFps()} FPS")
        }
    }
}

data class CameraCapability(
    val id: String,
    val lens: CameraLens?,
    val label: String,
    val previewSizes: List<String>,
    val fpsRanges: List<String>,
    val normalFpsRanges: List<FpsRange>,
    val highSpeedProfiles: List<HighSpeedProfile>,
)

data class FpsRange(
    val lower: Int,
    val upper: Int,
)

data class HighSpeedProfile(
    val width: Int,
    val height: Int,
    val fps: Int,
)

data class ProfileSupport(
    val supported: Boolean,
    val message: String,
)

data class EncoderCapability(
    val name: String,
    val mime: String,
    val hardwareAccelerated: Boolean?,
)

fun readDeviceDiagnostics(context: Context): DeviceDiagnostics {
    val cameraManager = context.getSystemService(CameraManager::class.java)
    val cameras = cameraManager.cameraIdList.mapNotNull { cameraId ->
        val characteristics = cameraManager.getCameraCharacteristics(cameraId)
        val lensFacing = characteristics.get(CameraCharacteristics.LENS_FACING)
        val lens = when (lensFacing) {
            CameraCharacteristics.LENS_FACING_BACK -> CameraLens.Back
            CameraCharacteristics.LENS_FACING_FRONT -> CameraLens.Front
            else -> null
        }
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map
            ?.getOutputSizes(ImageFormat.YUV_420_888)
            ?.sortedWith(compareByDescending<android.util.Size> { it.width * it.height }.thenByDescending { it.width })
            ?.map { "${it.width}x${it.height}" }
            .orEmpty()
        val normalFpsRanges = characteristics
            .get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.sortedBy { it.lower }
            ?.map { FpsRange(lower = it.lower, upper = it.upper) }
            .orEmpty()
        val fpsRanges = normalFpsRanges.map { "${it.lower}-${it.upper}" }
        val highSpeedProfiles = map
            ?.highSpeedVideoSizes
            ?.flatMap { size ->
                map.getHighSpeedVideoFpsRangesFor(size)
                    .map { range -> HighSpeedProfile(width = size.width, height = size.height, fps = range.upper) }
            }
            ?.distinct()
            ?.sortedWith(compareByDescending<HighSpeedProfile> { it.fps }.thenByDescending { it.width * it.height })
            .orEmpty()

        CameraCapability(
            id = cameraId,
            lens = lens,
            label = lens?.label ?: "Camera $cameraId",
            previewSizes = sizes,
            fpsRanges = fpsRanges,
            normalFpsRanges = normalFpsRanges,
            highSpeedProfiles = highSpeedProfiles,
        )
    }

    val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
    val encoders = codecs
        .filter { it.isEncoder }
        .flatMap { codec ->
            codec.supportedTypes
                .filter { it == "video/avc" || it == "video/hevc" }
                .map { mime ->
                    EncoderCapability(
                        name = codec.name,
                        mime = mime,
                        hardwareAccelerated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            codec.isHardwareAccelerated
                        } else {
                            null
                        },
                    )
                }
        }

    return DeviceDiagnostics(cameras = cameras, encoders = encoders)
}

fun selectH264ColorFormat(codecInfo: MediaCodecInfo): Int {
    val capabilities = codecInfo.getCapabilitiesForType("video/avc")
    val preferred = listOf(
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
    )
    return preferred.firstOrNull { it in capabilities.colorFormats }
        ?: capabilities.colorFormats.first()
}

private fun CameraCapability.maxNormalFps(): Int = normalFpsRanges.maxOfOrNull { it.upper } ?: 0
