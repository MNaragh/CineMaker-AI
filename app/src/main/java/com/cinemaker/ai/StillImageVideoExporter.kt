package com.cinemaker.ai

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Offline 5-second H.264 video from a still image, with a gentle zoom. */
object StillImageVideoExporter {
    private const val WIDTH = 720
    private const val HEIGHT = 1280
    private const val FPS = 30
    private const val MIME = "video/avc"

    suspend fun export(context: Context, source: Uri, durationSeconds: Int, audioSource: Uri? = null, preset: String = "Epic Shot"): Uri = withContext(Dispatchers.IO) {
        require(durationSeconds in 5..30) { "مدت ویدئو باید بین ۵ تا ۳۰ ثانیه باشد." }
        require(Build.VERSION.SDK_INT >= 29) {
            "ذخیره مستقیم در گالری در این نسخه به اندروید ۱۰ یا بالاتر نیاز دارد."
        }
        val bitmap = context.contentResolver.openInputStream(source).use { stream ->
            requireNotNull(stream) { "فایل عکس باز نشد." }
            android.graphics.BitmapFactory.decodeStream(stream)
                ?: throw IllegalArgumentException("فرمت عکس پشتیبانی نشد.")
        }
        val name = "CineMaker_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CineMaker")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("ساخت فایل خروجی در گالری ناموفق بود.")
        try {
            resolver.openFileDescriptor(uri, "w").use { pfd ->
                requireNotNull(pfd) { "فایل خروجی باز نشد." }
                render(context, bitmap, pfd.fileDescriptor, durationSeconds, audioSource, preset)
            }
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }, null, null)
            uri
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        } finally {
            bitmap.recycle()
        }
    }

    private fun render(context: Context, bitmap: Bitmap, descriptor: java.io.FileDescriptor, durationSeconds: Int, audioSource: Uri?, preset: String) {
        val format = MediaFormat.createVideoFormat(MIME, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val encoder = MediaCodec.createEncoderByType(MIME)
        val muxer = MediaMuxer(descriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val extractor = if (audioSource != null) MediaExtractor() else null
        var audioTrack = -1
        var audioTrackFormat: MediaFormat? = null
        if (extractor != null) {
            try {
                extractor.setDataSource(context, audioSource!!, null)
                for (i in 0 until extractor.trackCount) {
                    val candidate = extractor.getTrackFormat(i)
                    if (candidate.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        audioTrack = i
                        audioTrackFormat = candidate
                        extractor.selectTrack(i)
                        break
                    }
                }
                if (audioTrack < 0) throw IllegalArgumentException("فایل انتخاب‌شده ترک صوتی قابل استفاده ندارد.")
            } catch (error: Throwable) {
                extractor.release()
                encoder.release()
                muxer.release()
                throw IllegalArgumentException("خواندن فایل صوتی ممکن نشد: " + (error.message ?: "خطای نامشخص"), error)
            }
        }
        var started = false
        var videoTrack = -1
        val info = MediaCodec.BufferInfo()
        var frameBitmap: Bitmap? = null
        try {
            if (audioTrackFormat != null) audioTrack = muxer.addTrack(audioTrackFormat!!)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            frameBitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(frameBitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val total = FPS * durationSeconds
            var frame = 0
            var inputEnded = false
            var outputEnded = false
            while (!outputEnded) {
                if (frame < total) {
                    val index = encoder.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val input = encoder.getInputBuffer(index)
                            ?: throw IllegalStateException("ورودی انکودر در دسترس نیست.")
                        input.clear()
                        drawFrame(canvas, paint, bitmap, frame, total, preset)
                        input.put(toNv12(frameBitmap))
                        encoder.queueInputBuffer(index, 0, input.position(),
                            frame * 1_000_000L / FPS, 0)
                        frame++
                    }
                } else if (!inputEnded) {
                    val index = encoder.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        encoder.queueInputBuffer(index, 0, 0,
                            total * 1_000_000L / FPS, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded = true
                    }
                }
                val outputIndex = encoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (started) throw IllegalStateException("فرمت خروجی دوباره تغییر کرد.")
                        videoTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        started = true
                    }
                    outputIndex >= 0 -> {
                        val output = encoder.getOutputBuffer(outputIndex)
                        if (info.size > 0 && output != null) {
                            if (!started) throw IllegalStateException("فرمت ویدئو آماده نشد.")
                            output.position(info.offset)
                            output.limit(info.offset + info.size)
                            muxer.writeSampleData(videoTrack, output, info)
                        }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputEnded = true
                        }
                        encoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            if (!started) throw IllegalStateException("انکودر نتوانست ویدئو بسازد.")
            if (extractor != null && audioTrackFormat != null) {
                val maxInput = if (audioTrackFormat!!.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                    audioTrackFormat!!.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
                else 1024 * 1024
                val audioBuffer = java.nio.ByteBuffer.allocateDirect(maxInput.coerceAtMost(4 * 1024 * 1024))
                val audioInfo = MediaCodec.BufferInfo()
                val maxDurationUs = durationSeconds * 1_000_000L
                while (true) {
                    audioBuffer.clear()
                    val size = extractor.readSampleData(audioBuffer, 0)
                    if (size < 0) break
                    val pts = extractor.sampleTime
                    if (pts < 0 || pts >= maxDurationUs) break
                    audioInfo.set(0, size, pts, extractor.sampleFlags)
                    audioBuffer.position(0)
                    audioBuffer.limit(size)
                    muxer.writeSampleData(audioTrack, audioBuffer, audioInfo)
                    if (!extractor.advance()) break
                }
            }
        } finally {
            frameBitmap?.recycle()
            try { extractor?.release() } catch (_: Exception) {}
            try { encoder.stop() } catch (_: Exception) {}
            encoder.release()
            if (started) try { muxer.stop() } catch (_: Exception) {}
            muxer.release()
        }
    }

    private fun drawFrame(canvas: Canvas, paint: Paint, source: Bitmap, frame: Int, total: Int, preset: String) {
        canvas.drawColor(android.graphics.Color.BLACK)
        val progress = frame.toFloat() / (total - 1).coerceAtLeast(1)
        val base = maxOf(WIDTH.toFloat() / source.width, HEIGHT.toFloat() / source.height)
        // Offline 2D camera moves; these are not AI-generated 3D camera paths.
        val zoom = when (preset) {
            "Earth Zoom-Out" -> 1.55f - 0.55f * progress
            "Drone Fly-In" -> 1.35f - 0.22f * progress
            "Orbit 360°" -> 1.12f + 0.06f * kotlin.math.sin(progress * Math.PI * 2).toFloat()
            else -> 1.0f + 0.18f * progress
        }
        val driftX = when (preset) {
            "Orbit 360°" -> kotlin.math.sin(progress * Math.PI * 2).toFloat() * WIDTH * 0.035f
            "Epic Shot" -> -WIDTH * 0.025f * progress
            else -> 0f
        }
        val driftY = if (preset == "Drone Fly-In") HEIGHT * 0.10f * (1f - progress) else 0f
        val w = source.width * base * zoom
        val h = source.height * base * zoom
        val left = (WIDTH - w) / 2f + driftX
        val top = (HEIGHT - h) / 2f + driftY
        canvas.save()
        if (preset == "Orbit 360°") canvas.rotate(1.2f * kotlin.math.sin(progress * Math.PI * 2).toFloat(), WIDTH / 2f, HEIGHT / 2f)
        canvas.drawBitmap(source, null, android.graphics.RectF(left, top, left + w, top + h), paint)
        canvas.restore()
    }

    private fun toNv12(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val bytes = ByteArray(width * height * 3 / 2)
        var yPos = 0
        var uvPos = width * height
        for (row in 0 until height) {
            for (col in 0 until width) {
                val p = pixels[row * width + col]
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                bytes[yPos++] = y.coerceIn(0, 255).toByte()
                if (row % 2 == 0 && col % 2 == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    bytes[uvPos++] = u.coerceIn(0, 255).toByte()
                    bytes[uvPos++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        return bytes
    }
}
