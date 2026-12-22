package com.cinemaker.ai

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device-level proof that GLES can render timestamped frames directly to an AVC
 * encoder input Surface. This validates the transport path only, not 3D photo
 * reconstruction or human animation.
 */
@RunWith(AndroidJUnit4::class)
class EglMediaCodecSurfaceTest {
    @Test
    fun rendersTimestampedFramesIntoAvcEncoderSurface() {
        val width = 360
        val height = 640
        val frameCount = 45
        var codec: MediaCodec? = null
        var inputSurface: Surface? = null
        var renderer: EglOffscreenRenderer? = null
        try {
            val activeCodec = MediaCodec.createEncoderByType("video/avc")
            codec = activeCodec
            val format = MediaFormat.createVideoFormat("video/avc", width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            activeCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val activeSurface = activeCodec.createInputSurface()
            inputSurface = activeSurface
            activeCodec.start()
            val activeRenderer = EglOffscreenRenderer(activeSurface, width, height)
            renderer = activeRenderer

            repeat(frameCount) { frame ->
                activeRenderer.renderFrame(frame * 1_000_000_000L / 30L, frame * 8f)
            }
            renderer.close()
            renderer = null
            activeCodec.signalEndOfInputStream()

            val info = MediaCodec.BufferInfo()
            var outputFrames = 0
            var endOfStream = false
            val deadline = System.nanoTime() + 15_000_000_000L
            while (!endOfStream && System.nanoTime() < deadline) {
                when (val index = activeCodec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    else -> if (index >= 0) {
                        if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            outputFrames++
                        }
                        endOfStream = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        activeCodec.releaseOutputBuffer(index, false)
                    }
                }
            }
            assertTrue("AVC encoder did not reach end-of-stream.", endOfStream)
            assertTrue("Expected encoded frames from EGL Surface, got $outputFrames.", outputFrames >= frameCount / 2)
        } finally {
            try { renderer?.close() } catch (_: Exception) {}
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { inputSurface?.release() } catch (_: Exception) {}
        }
    }
}
