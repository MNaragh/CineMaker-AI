package com.cinemaker.ai

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaExtractor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * End-to-end device test for depth-mesh GLES rendering through an AVC encoder
 * into a real MP4 container. It validates decodability and visible video frames;
 * it does not claim volumetric reconstruction or full human animation.
 */
@RunWith(AndroidJUnit4::class)
class EglMediaCodecSurfaceTest {
    @Test
    fun rendersDepthMeshIntoDecodableMp4WithVisibleFrames() {
        val width = 360
        val height = 640
        val frameCount = 45
        val outputFile = File.createTempFile("cinemaker-egl-", ".mp4",
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        var session: SurfaceAvcEncoderSession? = null
        var renderer: EglOffscreenRenderer? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            val activeSession = SurfaceAvcEncoderSession.create(width, height, 30, 1_500_000)
            session = activeSession
            val activeCodec = activeSession.codec
            val activeRenderer = EglOffscreenRenderer(activeSession.inputSurface, width, height)
            renderer = activeRenderer
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val texture = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val depthBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            val volumetricCube = VolumetricMesh(
                positions = floatArrayOf(
                    -1f,-1f,-1f, 1f,-1f,-1f, 1f,1f,-1f, -1f,1f,-1f,
                    -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f
                ),
                triangleIndices = intArrayOf(
                    0,2,1, 0,3,2, 4,5,6, 4,6,7,
                    0,1,5, 0,5,4, 3,7,6, 3,6,2,
                    0,4,7, 0,7,3, 1,2,6, 1,6,5
                ),
                // Per-vertex UVs exercise the textured volumetric material path.
                uvs = floatArrayOf(
                    0f,0f, 1f,0f, 1f,1f, 0f,1f,
                    0f,0f, 1f,0f, 1f,1f, 0f,1f
                )
            )
            try {
                val depthPixels = IntArray(64 * 64)
                for (y in 0 until 64) for (x in 0 until 64) {
                    val alpha = (46 + x * 2 + y).coerceIn(0, 255)
                    depthPixels[y * 64 + x] = (alpha shl 24) or 0x00FFFFFF
                }
                depthBitmap.setPixels(depthPixels, 0, 64, 0, 0, 64, 64)

                val info = MediaCodec.BufferInfo()
                var videoTrack = -1
                var encodedSamples = 0
                var endOfStream = false
                repeat(frameCount) { frame ->
                    val texturePixels = IntArray(256 * 256)
                    for (y in 0 until 256) for (x in 0 until 256) {
                        val red = (x + frame * 5) % 256
                        val blue = (y + frame * 3) % 256
                        val green = if ((x / 24 + y / 24 + frame / 3) % 2 == 0) 220 else 45
                        texturePixels[y * 256 + x] = android.graphics.Color.rgb(red, green, blue)
                    }
                    texture.setPixels(texturePixels, 0, 256, 0, 0, 256, 256)
                    val progress = frame.toFloat() / (frameCount - 1).coerceAtLeast(1)
                    val plan = DepthMeshFramePlan.create(
                        depthBitmap = depthBitmap,
                        columns = 33,
                        rows = 33,
                        cameraPath = CameraPath.EPIC_ARC,
                        progress = progress,
                        depthScale = 0.9f,
                        sourceAspectRatio = 1f,
                        worldHeight = 3.2f
                    )
                    val presentationTimeNs = frame * 1_000_000_000L / 30L
                    if (frame % 2 == 0) {
                        activeRenderer.renderDepthFrame(
                            texture, plan.mesh, plan.cameraPose,
                            presentationTimeNs,
                            textureRevision = frame.toLong()
                        )
                    } else {
                        // Exercise a closed XYZ volume through the same real
                        // EGL -> MediaCodec -> MP4 path, not only the depth-relief renderer.
                        activeRenderer.renderVolumetricMesh(
                            volumetricCube, presentationTimeNs,
                            rotationDegrees = progress * 24f,
                            texture = texture,
                            textureRevision = frame.toLong()
                        )
                    }

                    // Drain encoded output while frames are being submitted. Surface
                    // input queues are bounded; waiting until all frames are rendered
                    // can block eglSwapBuffers once the encoder output buffers fill.
                    while (true) {
                        when (val outputIndex = activeCodec.dequeueOutputBuffer(info, 0L)) {
                            MediaCodec.INFO_TRY_AGAIN_LATER -> break
                            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                assertTrue("AVC output format changed more than once.", videoTrack < 0)
                                videoTrack = muxer!!.addTrack(activeCodec.outputFormat)
                                muxer!!.start()
                                muxerStarted = true
                            }
                            else -> if (outputIndex >= 0) {
                                val encoded = activeCodec.getOutputBuffer(outputIndex)
                                if (info.size > 0 && encoded != null &&
                                    (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                    assertTrue("Muxer was not started before encoded samples.", muxerStarted)
                                    encoded.position(info.offset)
                                    encoded.limit(info.offset + info.size)
                                    muxer!!.writeSampleData(videoTrack, encoded, info)
                                    encodedSamples++
                                }
                                val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                                activeCodec.releaseOutputBuffer(outputIndex, false)
                                if (eos) endOfStream = true
                            }
                        }
                    }
                }
            } finally {
                if (!depthBitmap.isRecycled) depthBitmap.recycle()
                if (!texture.isRecycled) texture.recycle()
            }

            activeRenderer.close()
            renderer = null
            activeSession.signalEndOfInputStream()

            val deadline = System.nanoTime() + 30_000_000_000L
            while (!endOfStream && System.nanoTime() < deadline) {
                when (val index = activeCodec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        assertTrue("AVC output format changed more than once.", videoTrack < 0)
                        videoTrack = muxer!!.addTrack(activeCodec.outputFormat)
                        muxer!!.start()
                        muxerStarted = true
                    }
                    else -> if (index >= 0) {
                        val encoded = activeCodec.getOutputBuffer(index)
                        if (info.size > 0 && encoded != null &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            assertTrue("Muxer was not started before encoded samples.", muxerStarted)
                            encoded.position(info.offset)
                            encoded.limit(info.offset + info.size)
                            muxer!!.writeSampleData(videoTrack, encoded, info)
                            encodedSamples++
                        }
                        endOfStream = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        activeCodec.releaseOutputBuffer(index, false)
                    }
                }
            }
            assertTrue("AVC encoder did not reach end-of-stream.", endOfStream)
            assertTrue("Expected nearly all submitted frames to be encoded; got $encodedSamples of $frameCount.",
                encodedSamples >= (frameCount * 0.90f).toInt())
            assertTrue("MP4 muxer did not start.", muxerStarted)
            muxer!!.stop()
            muxerStarted = false
            muxer!!.release()
            muxer = null

            assertTrue("MP4 output file is empty.", outputFile.length() > 0L)
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(outputFile.absolutePath)
                val durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val decodedWidth = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val decodedHeight = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                assertTrue("MP4 duration is too short: ${durationMs}ms", durationMs >= 900L)
                assertTrue("Unexpected decoded video dimensions: ${decodedWidth}x${decodedHeight}",
                    decodedWidth == width && decodedHeight == height)
                // Inspect multiple points in time rather than one convenient frame.
                // This catches blank/corrupt intervals and severe framing loss.
                for (timeUs in listOf(200_000L, 700_000L, 1_200_000L)) {
                    val decodedFrame = retriever.getFrameAtTime(
                        timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    assertNotNull("MP4 has no decodable frame near " + timeUs + "us.", decodedFrame)
                    decodedFrame!!.let { bitmap ->
                        try {
                            var visible = 0
                            var sampled = 0
                            var totalLuma = 0L
                            val quantizedColors = HashSet<Int>()
                            val stepX = (bitmap.width / 32).coerceAtLeast(1)
                            val stepY = (bitmap.height / 32).coerceAtLeast(1)
                            var y = 0
                            while (y < bitmap.height) {
                                var x = 0
                                while (x < bitmap.width) {
                                    val pixel = bitmap.getPixel(x, y)
                                    val luma = (299 * android.graphics.Color.red(pixel) +
                                        587 * android.graphics.Color.green(pixel) +
                                        114 * android.graphics.Color.blue(pixel)) / 1000
                                    if (luma > 18) {
                                        visible++
                                        // Quantize decoded RGB values so compression noise does
                                        // not count as material detail. The odd 700 ms sample is
                                        // a volumetric-texture frame in this alternating test.
                                        val redBin = android.graphics.Color.red(pixel) shr 5
                                        val greenBin = android.graphics.Color.green(pixel) shr 5
                                        val blueBin = android.graphics.Color.blue(pixel) shr 5
                                        quantizedColors += (redBin shl 6) or (greenBin shl 3) or blueBin
                                    }
                                    totalLuma += luma
                                    sampled++
                                    x += stepX
                                }
                                y += stepY
                            }
                            assertTrue("Production frame-quality gate rejected decoded frame near " + timeUs + "us.",
                                FrameQualityGate.isAcceptable(sampled, visible, totalLuma))
                            assertTrue("Decoded frame near " + timeUs + "us is mostly black: " + visible + "/" + sampled,
                                visible > sampled / 8)
                            assertTrue("Decoded frame near " + timeUs + "us is too dark.",
                                totalLuma / sampled.coerceAtLeast(1) > 20L)
                            if (timeUs == 700_000L) {
                                assertTrue(
                                    "Textured volumetric frame lost visible material color variation; " +
                                        "only " + quantizedColors.size + " quantized colors survived MP4 encoding.",
                                    quantizedColors.size > 8
                                )
                            }
                        } finally {
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                    }
                }
            } finally {
                retriever.release()
            }

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(outputFile.absolutePath)
                assertTrue("Final MP4 has no video track.",
                    (0 until extractor.trackCount).any { index ->
                        extractor.getTrackFormat(index).getString("mime")?.startsWith("video/") == true
                    })
            } finally {
                extractor.release()
            }
        } finally {
            try { renderer?.close() } catch (_: Exception) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            try { session?.close() } catch (_: Exception) {}
            outputFile.delete()
        }
    }
}
