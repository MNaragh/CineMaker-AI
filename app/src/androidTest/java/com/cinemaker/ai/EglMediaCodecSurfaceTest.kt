package com.cinemaker.ai

import android.graphics.Bitmap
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

            // Use an asymmetric texture so the path exercises real UV sampling,
            // not only the renderer's diagnostic cube.
            val texture = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            try {
                val pixels = IntArray(256 * 256)
                for (y in 0 until 256) for (x in 0 until 256) {
                    val red = (x * 255 / 255)
                    val blue = (y * 255 / 255)
                    val green = if ((x / 24 + y / 24) % 2 == 0) 220 else 45
                    pixels[y * 256 + x] = android.graphics.Color.rgb(red, green, blue)
                }
                texture.setPixels(pixels, 0, 256, 0, 0, 256, 256)
                val depth = FloatArray(33 * 33) { index ->
                    val x = index % 33
                    val y = index / 33
                    (0.18f + x / 32f * 0.48f + y / 32f * 0.22f).coerceIn(0f, 1f)
                }
                val mesh = DepthSceneMeshBuilder.build(depth, 33, 33, depthScale = 0.9f)
                repeat(frameCount) { frame ->
                    val progress = frame.toFloat() / (frameCount - 1).coerceAtLeast(1)
                    // Reuse the same Bitmap object but mutate its pixels each frame.
                    // The monotonically increasing revision must force a fresh GPU upload.
                    val framePixels = IntArray(256 * 256)
                    for (y in 0 until 256) for (x in 0 until 256) {
                        val red = ((x + frame * 5) % 256)
                        val blue = ((y + frame * 3) % 256)
                        val green = if ((x / 24 + y / 24 + frame / 3) % 2 == 0) 220 else 45
                        framePixels[y * 256 + x] = android.graphics.Color.rgb(red, green, blue)
                    }
                    texture.setPixels(framePixels, 0, 256, 0, 0, 256, 256)
                    activeRenderer.renderDepthFrame(
                        texture,
                        mesh,
                        CameraTrajectory.sample(CameraPath.ORBIT_360, progress),
                        frame * 1_000_000_000L / 30L,
                        textureRevision = frame.toLong()
                    )
                }
            } finally {
                if (!texture.isRecycled) texture.recycle()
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
