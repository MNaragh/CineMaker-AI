package com.cinemaker.ai

import android.graphics.Bitmap
import android.media.MediaCodec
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
        var session: SurfaceAvcEncoderSession? = null
        var renderer: EglOffscreenRenderer? = null
        try {
            val activeSession = SurfaceAvcEncoderSession.create(width, height, 30, 1_500_000)
            session = activeSession
            val activeCodec = activeSession.codec
            val activeSurface = activeSession.inputSurface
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
                val depthBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                try {
                    val depthPixels = IntArray(64 * 64)
                    for (y in 0 until 64) for (x in 0 until 64) {
                        val alpha = (46 + x * 2 + y).coerceIn(0, 255)
                        depthPixels[y * 64 + x] = (alpha shl 24) or 0x00FFFFFF
                    }
                    depthBitmap.setPixels(depthPixels, 0, 64, 0, 0, 64, 64)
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
                    val plan = DepthMeshFramePlan.create(
                        depthBitmap = depthBitmap,
                        columns = 33,
                        rows = 33,
                        cameraPath = CameraPath.ORBIT_360,
                        progress = progress,
                        depthScale = 0.9f,
                        sourceAspectRatio = 1f,
                        worldHeight = 3.2f
                    )
                    activeRenderer.renderDepthFrame(
                        texture,
                        plan.mesh,
                        plan.cameraPose,
                        frame * 1_000_000_000L / 30L,
                        textureRevision = frame.toLong()
                    )
                    }
                } finally {
                    if (!depthBitmap.isRecycled) depthBitmap.recycle()
                }
            } finally {
                if (!texture.isRecycled) texture.recycle()
            }
            renderer.close()
            renderer = null
            activeSession.signalEndOfInputStream()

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
            try { session?.close() } catch (_: Exception) {}
        }
    }
}
