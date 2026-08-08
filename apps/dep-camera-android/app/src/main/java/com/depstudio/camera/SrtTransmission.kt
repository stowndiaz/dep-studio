package com.depstudio.camera

import android.content.Context
import android.view.SurfaceView
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.library.generic.GenericStream

const val DepCameraSrtUrl = "srt://192.168.31.180:8890?streamid=publish:dep-camera-1&latency=50000"

data class TransmissionStats(
    val active: Boolean = false,
    val connected: Boolean = false,
    val bitrateKbps: Long = 0,
    val fps: Int = 0,
    val message: String = "Transmision detenida",
)

class SrtTransmission(
    context: Context,
    private val profile: StreamProfile,
    private val lens: CameraLens,
    private val onStats: (TransmissionStats) -> Unit,
) : ConnectChecker {
    private val cameraSource = Camera2Source(context)
    private val stream = GenericStream(context, this, cameraSource, NoAudioSource()).apply {
        getStreamClient().setReTries(5)
        getStreamClient().setOnlyVideo(true)
        forceFpsLimit(true)
        setFpsListener { fps ->
            onStats(
                TransmissionStats(
                    active = isStreaming,
                    connected = isStreaming,
                    bitrateKbps = lastBitrateKbps,
                    fps = fps,
                    message = if (isStreaming) "Transmitiendo a MediaMTX" else "Preview activo",
                ),
            )
        }
    }
    private var surfaceView: SurfaceView? = null
    private var prepared = false
    private var lastBitrateKbps = 0L

    fun prepare() {
        if (prepared) return
        cameraSource.setDynamicFps(false)
        val videoPrepared = stream.prepareVideo(
            width = profile.width,
            height = profile.height,
            bitrate = profile.bitrate,
            fps = profile.fps,
            iFrameInterval = 1,
            rotation = 0,
        )
        val audioPrepared = stream.prepareAudio(
            sampleRate = 44_100,
            isStereo = true,
            bitrate = 128_000,
        )
        prepared = videoPrepared && audioPrepared
        if (!prepared) {
            onStats(TransmissionStats(message = "Perfil no soportado: ${profile.label}"))
        }
    }

    fun attachPreview(surfaceView: SurfaceView) {
        this.surfaceView = surfaceView
        prepare()
        if (prepared && !stream.isOnPreview) {
            stream.startPreview(surfaceView, autoHandle = true)
            if (lens == CameraLens.Front) switchCamera()
        }
    }

    fun start() {
        prepare()
        if (!prepared || stream.isStreaming) return
        onStats(TransmissionStats(active = true, message = "Conectando SRT"))
        stream.startStream(DepCameraSrtUrl)
    }

    fun stop() {
        if (stream.isStreaming) stream.stopStream()
        onStats(TransmissionStats(message = "Transmision detenida"))
    }

    fun switchCamera() {
        runCatching { cameraSource.switchCamera() }
            .onFailure { onStats(TransmissionStats(message = "Camara no disponible: ${it.message}")) }
    }

    fun release() {
        runCatching { stream.release() }
    }

    override fun onConnectionStarted(url: String) {
        onStats(TransmissionStats(active = true, message = "Conectando a MediaMTX"))
    }

    override fun onConnectionSuccess() {
        onStats(TransmissionStats(active = true, connected = true, message = "Transmitiendo a MediaMTX"))
    }

    override fun onConnectionFailed(reason: String) {
        val retrying = stream.getStreamClient().reTry(3000, reason, null)
        onStats(
            TransmissionStats(
                active = retrying,
                connected = false,
                message = if (retrying) "Reintentando SRT" else "Fallo SRT: $reason",
            ),
        )
        if (!retrying && stream.isStreaming) stream.stopStream()
    }

    override fun onDisconnect() {
        onStats(TransmissionStats(message = "SRT desconectado"))
    }

    override fun onAuthError() {
        onStats(TransmissionStats(message = "Error de auth SRT"))
    }

    override fun onAuthSuccess() {
        onStats(TransmissionStats(active = true, connected = true, message = "Auth SRT OK"))
    }

    override fun onNewBitrate(bitrate: Long) {
        lastBitrateKbps = bitrate / 1_000
        onStats(
            TransmissionStats(
                active = stream.isStreaming,
                connected = true,
                bitrateKbps = lastBitrateKbps,
                message = "Transmitiendo a MediaMTX",
            ),
        )
    }
}
