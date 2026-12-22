package com.cinemaker.ai

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface

/**
 * Owns an AVC encoder configured for EGL Surface input.
 * The caller owns the returned input Surface and must release it after EGL closes.
 */
internal class SurfaceAvcEncoderSession private constructor(
    val codec: MediaCodec,
    val inputSurface: Surface
) : AutoCloseable {
    private var started = true
    private var closed = false

    fun signalEndOfInputStream() {
        check(!closed && started) { "Surface AVC encoder is not running." }
        codec.signalEndOfInputStream()
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            if (started) codec.stop()
        } catch (_: Exception) {
            // Release remains mandatory even if a vendor codec rejects stop().
        } finally {
            started = false
            try { inputSurface.release() } finally { codec.release() }
        }
    }

    companion object {
        fun create(width: Int, height: Int, frameRate: Int, bitRate: Int): SurfaceAvcEncoderSession {
            require(width > 0 && height > 0 && frameRate > 0 && bitRate > 0) {
                "Surface encoder dimensions, frame rate and bitrate must be positive."
            }
            val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info ->
                    if (!info.isEncoder || info.supportedTypes.none { it.equals("video/avc", true) }) {
                        false
                    } else {
                        try {
                            val caps = info.getCapabilitiesForType("video/avc")
                            val video = caps.videoCapabilities
                            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in caps.colorFormats &&
                                video.areSizeAndRateSupported(width, height, frameRate.toDouble())
                        } catch (_: Exception) {
                            false
                        }
                    }
                }
                .sortedByDescending { info ->
                    android.os.Build.VERSION.SDK_INT >= 29 && info.isHardwareAccelerated
                }

            var lastFailure: Throwable? = null
            for (info in candidates) {
                var codec: MediaCodec? = null
                var surface: Surface? = null
                try {
                    codec = MediaCodec.createByCodecName(info.name)
                    val format = MediaFormat.createVideoFormat("video/avc", width, height).apply {
                        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                        setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                        setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    }
                    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    surface = codec.createInputSurface()
                    check(surface.isValid) { "Encoder returned an invalid input Surface." }
                    codec.start()
                    return SurfaceAvcEncoderSession(codec, surface)
                } catch (failure: Throwable) {
                    lastFailure = failure
                    try { surface?.release() } catch (_: Exception) {}
                    try { codec?.stop() } catch (_: Exception) {}
                    try { codec?.release() } catch (_: Exception) {}
                }
            }
            throw IllegalStateException(
                "No compatible AVC encoder with COLOR_FormatSurface could be started for ${width}x${height}@${frameRate}.",
                lastFailure
            )
        }
    }
}
