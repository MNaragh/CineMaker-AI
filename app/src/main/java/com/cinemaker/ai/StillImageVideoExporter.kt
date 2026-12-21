package com.cinemaker.ai

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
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

    suspend fun export(context: Context, source: Uri, durationSeconds: Int): Uri = withContext(Dispatchers.IO) {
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
                render(bitmap, pfd.fileDescriptor, durationSeconds)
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

    private fun render(bitmap: Bitmap, descriptor: java.io.FileDescriptor, durationSeconds: Int) {
        val format = MediaFormat.createVideoFormat(MIME, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val encoder = MediaCodec.createEncoderByType(MIME)
        val muxer = MediaMuxer(descriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        var track = -1
        val info = MediaCodec.BufferInfo()
        var frameBitmap: Bitmap? = null
        try {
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
                        drawFrame(canvas, paint, bitmap, frame, total)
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
                        track = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        started = true
                    }
                    outputIndex >= 0 -> {
                        val output = encoder.getOutputBuffer(outputIndex)
                        if (info.size > 0 && output != null) {
                            if (!started) throw IllegalStateException("فرمت ویدئو آماده نشد.")
                            output.position(info.offset)
                            output.limit(info.offset + info.size)
                            muxer.writeSampleData(track, output, info)
                        }
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputEnded = true
                        }
                        encoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            if (!started) throw IllegalStateException("انکودر نتوانست ویدئو بسازد.")
        } finally {
            frameBitmap?.recycle()
            try { encoder.stop() } catch (_: Exception) {}
            encoder.release()
            if (started) try { muxer.stop() } catch (_: Exception) {}
            muxer.release()
        }
    }

    private fun drawFrame(
        canvas: Canvas, paint: Paint, source: Bitmap, frame: Int, total: Int
    ) {
        canvas.drawColor(android.graphics.Color.BLACK)
        val scale = maxOf(WIDTH.toFloat() / source.width, HEIGHT.toFloat() / source.height)
        val zoom = 1f + 0.12f * frame / (total - 1).coerceAtLeast(1)
        val w = source.width * scale * zoom
        val h = source.height * scale * zoom
        val left = (WIDTH - w) / 2f
        val top = (HEIGHT - h) / 2f
        canvas.drawBitmap(source, null, android.graphics.RectF(left, top, left + w, top + h), paint)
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
