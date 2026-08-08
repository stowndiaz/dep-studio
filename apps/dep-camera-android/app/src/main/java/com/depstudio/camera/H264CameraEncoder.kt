package com.depstudio.camera

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

data class EncoderStats(
    val active: Boolean = false,
    val framesIn: Long = 0,
    val framesOut: Long = 0,
    val bytesOut: Long = 0,
    val bitrateKbps: Long = 0,
    val message: String = "Encoder detenido",
)

class H264CameraEncoder(
    private val profile: StreamProfile,
    private val onStats: (EncoderStats) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var codec: MediaCodec? = null
    private var colorFormat: Int = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
    private var framesIn = 0L
    private var framesOut = 0L
    private var bytesOut = 0L
    private var startedAtNs = 0L

    fun start() {
        if (!running.compareAndSet(false, true)) return

        try {
            val codecInfo = MediaCodecList(MediaCodecList.REGULAR_CODECS)
                .codecInfos
                .first { codec -> codec.isEncoder && codec.supportedTypes.any { it == "video/avc" } }
            colorFormat = selectH264ColorFormat(codecInfo)

            val format = MediaFormat.createVideoFormat("video/avc", profile.width, profile.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
                setInteger(MediaFormat.KEY_BIT_RATE, recommendedBitrate(profile))
                setInteger(MediaFormat.KEY_FRAME_RATE, profile.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }

            codec = MediaCodec.createByCodecName(codecInfo.name).also {
                it.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                it.start()
            }
            framesIn = 0
            framesOut = 0
            bytesOut = 0
            startedAtNs = System.nanoTime()
            publish("H.264 listo")
        } catch (error: Exception) {
            running.set(false)
            codec?.release()
            codec = null
            onStats(EncoderStats(message = "Encoder error: ${error.message}"))
        }
    }

    fun encode(imageProxy: ImageProxy) {
        val currentCodec = codec
        if (!running.get() || currentCodec == null) {
            imageProxy.close()
            return
        }

        try {
            if (imageProxy.width != profile.width || imageProxy.height != profile.height) {
                publish("Frame ${imageProxy.width}x${imageProxy.height}, perfil ${profile.resolutionLabel}")
                return
            }

            drain(currentCodec)

            val inputIndex = currentCodec.dequeueInputBuffer(0)
            if (inputIndex >= 0) {
                val inputBuffer = currentCodec.getInputBuffer(inputIndex)
                if (inputBuffer != null) {
                    inputBuffer.clear()
                    writeImage(inputBuffer, imageProxy.image, colorFormat)
                    val presentationTimeUs = System.nanoTime() / 1_000L
                    currentCodec.queueInputBuffer(
                        inputIndex,
                        0,
                        inputBuffer.position(),
                        presentationTimeUs,
                        0,
                    )
                    framesIn++
                }
            }

            drain(currentCodec)
            if (framesIn % 15L == 0L) publish("Codificando H.264")
        } catch (error: Exception) {
            publish("Encoder error: ${error.message}")
        } finally {
            imageProxy.close()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            codec?.stop()
        } catch (_: Exception) {
        }
        codec?.release()
        codec = null
        publish("Encoder detenido")
    }

    private fun drain(currentCodec: MediaCodec) {
        val bufferInfo = MediaCodec.BufferInfo()
        while (true) {
            val outputIndex = currentCodec.dequeueOutputBuffer(bufferInfo, 0)
            if (outputIndex < 0) return
            if (bufferInfo.size > 0) {
                framesOut++
                bytesOut += bufferInfo.size
            }
            currentCodec.releaseOutputBuffer(outputIndex, false)
        }
    }

    private fun publish(message: String) {
        val elapsedSeconds = ((System.nanoTime() - startedAtNs).coerceAtLeast(1L)) / 1_000_000_000.0
        onStats(
            EncoderStats(
                active = running.get(),
                framesIn = framesIn,
                framesOut = framesOut,
                bytesOut = bytesOut,
                bitrateKbps = ((bytesOut * 8) / elapsedSeconds / 1_000).toLong(),
                message = message,
            ),
        )
    }
}

private fun recommendedBitrate(profile: StreamProfile): Int {
    return when (profile.label) {
        "1080p60" -> 12_000_000
        "1080p30" -> 8_000_000
        "720p60" -> 6_000_000
        else -> 6_000_000
    }
}

private fun writeImage(
    target: ByteBuffer,
    image: Image?,
    colorFormat: Int,
) {
    if (image == null) return
    val usePlanar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
    copyPlane(target, image.planes[0], image.width, image.height)

    if (usePlanar) {
        copyPlane(target, image.planes[1], image.width / 2, image.height / 2)
        copyPlane(target, image.planes[2], image.width / 2, image.height / 2)
    } else {
        interleaveChroma(target, image.planes[1], image.planes[2], image.width / 2, image.height / 2)
    }
}

private fun copyPlane(
    target: ByteBuffer,
    plane: Image.Plane,
    width: Int,
    height: Int,
) {
    val source = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    for (row in 0 until height) {
        val rowStart = row * rowStride
        for (col in 0 until width) {
            target.put(source.get(rowStart + col * pixelStride))
        }
    }
}

private fun interleaveChroma(
    target: ByteBuffer,
    uPlane: Image.Plane,
    vPlane: Image.Plane,
    width: Int,
    height: Int,
) {
    val u = uPlane.buffer
    val v = vPlane.buffer
    for (row in 0 until height) {
        val uRow = row * uPlane.rowStride
        val vRow = row * vPlane.rowStride
        for (col in 0 until width) {
            target.put(u.get(uRow + col * uPlane.pixelStride))
            target.put(v.get(vRow + col * vPlane.pixelStride))
        }
    }
}
