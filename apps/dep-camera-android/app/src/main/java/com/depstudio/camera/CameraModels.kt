package com.depstudio.camera

import androidx.camera.core.CameraSelector

enum class CameraLens(
    val label: String,
    val selector: CameraSelector,
) {
    Back("Trasera", CameraSelector.DEFAULT_BACK_CAMERA),
    Front("Frontal", CameraSelector.DEFAULT_FRONT_CAMERA),
}

data class StreamProfile(
    val label: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int,
) {
    val resolutionLabel: String = "${width}x$height"
}

val streamProfiles = listOf(
    StreamProfile(label = "1080p30", width = 1920, height = 1080, fps = 30, bitrate = 6_000_000),
    StreamProfile(label = "720p30 Eco", width = 1280, height = 720, fps = 30, bitrate = 3_500_000),
    StreamProfile(label = "720p60", width = 1280, height = 720, fps = 60, bitrate = 5_000_000),
    StreamProfile(label = "1080p60", width = 1920, height = 1080, fps = 60, bitrate = 8_000_000),
)
