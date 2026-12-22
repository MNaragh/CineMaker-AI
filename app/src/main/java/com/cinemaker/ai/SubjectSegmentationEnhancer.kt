package com.cinemaker.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Offline person/background separation for portrait-style images.
 *
 * Uses the pinned MediaPipe Selfie Segmenter TFLite model. When a confident,
 * non-trivial person mask is found, the background is softened and the sharp
 * subject is composited back on top. This is a lightweight depth-of-field
 * treatment, not generative background removal or scene reconstruction.
 */
class SubjectSegmentationEnhancer(context: Context) : Closeable {
    companion object {
        private const val INPUT = 256
        private const val MODEL_FILE = "selfie_segmenter.tflite"
    }

    // MediaPipe Tasks registers the MediaPipe-specific Convolution2DTransposeBias
    // operator used by the official selfie segmentation model. A bare TFLite
    // Interpreter cannot load this model and fails during AllocateTensors().
    private val imageSegmenter: ImageSegmenter

    init {
        val baseOptions = BaseOptions.builder().setModelAssetPath(MODEL_FILE).build()
        val options = ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setOutputCategoryMask(false)
            .setOutputConfidenceMasks(true)
            .build()
        imageSegmenter = ImageSegmenter.createFromOptions(context, options)
    }

    private fun runMask(inputBitmap: Bitmap): FloatArray {
        val mpImage = BitmapImageBuilder(inputBitmap).build()
        val result = imageSegmenter.segment(mpImage)
        val mask = result.confidenceMasks().orElseThrow {
            IllegalStateException("مدل جداسازی سوژه ماسک اطمینان تولید نکرد.")
        }.first()
        val buffer = ByteBufferExtractor.extract(mask)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        val maskWidth = mask.width
        val maskHeight = mask.height
        val values = FloatArray(INPUT * INPUT)
        for (y in 0 until INPUT) {
            val sourceY = (y * maskHeight / INPUT).coerceIn(0, maskHeight - 1)
            for (x in 0 until INPUT) {
                val sourceX = (x * maskWidth / INPUT).coerceIn(0, maskWidth - 1)
                values[y * INPUT + x] = buffer.get(sourceY * maskWidth + sourceX)
                    .coerceIn(0f, 1f)
            }
        }
        return values
    }

    /**
     * Returns a new bitmap only when a plausible person foreground is detected.
     * The caller owns the returned bitmap and remains responsible for recycling
     * the input if the returned instance differs.
     */
    fun enhance(source: Bitmap): Bitmap {
        if (source.isRecycled || source.width < 32 || source.height < 32) return source

        val scale = minOf(INPUT.toFloat() / source.width, INPUT.toFloat() / source.height)
        val fittedWidth = (source.width * scale).toInt().coerceIn(1, INPUT)
        val fittedHeight = (source.height * scale).toInt().coerceIn(1, INPUT)
        val offsetX = (INPUT - fittedWidth) / 2
        val offsetY = (INPUT - fittedHeight) / 2

        val inputBitmap = Bitmap.createBitmap(INPUT, INPUT, Bitmap.Config.ARGB_8888)
        try {
            val inputCanvas = Canvas(inputBitmap)
            inputCanvas.drawColor(Color.BLACK)
            val inputPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            inputCanvas.drawBitmap(
                source,
                null,
                android.graphics.RectF(
                    offsetX.toFloat(), offsetY.toFloat(),
                    (offsetX + fittedWidth).toFloat(), (offsetY + fittedHeight).toFloat()
                ),
                inputPaint
            )

            val maskValues = runMask(inputBitmap)

            val maskPixels = IntArray(INPUT * INPUT)
            var alphaSum = 0L
            var foregroundPixels = 0
            for (y in 0 until INPUT) {
                for (x in 0 until INPUT) {
                    val raw = maskValues[y * INPUT + x].coerceIn(0f, 1f)
                    // Smooth threshold keeps antialiased hair/shoulder boundaries.
                    val t = ((raw - 0.28f) / 0.44f).coerceIn(0f, 1f)
                    val alpha = (t * t * (3f - 2f * t) * 255f).toInt().coerceIn(0, 255)
                    maskPixels[y * INPUT + x] = (alpha shl 24) or 0x00FFFFFF
                    if (x in offsetX until offsetX + fittedWidth && y in offsetY until offsetY + fittedHeight) {
                        alphaSum += alpha.toLong()
                        if (alpha >= 128) foregroundPixels++
                    }
                }
            }

            val maskCoverage = alphaSum.toFloat() / (fittedWidth.toLong() * fittedHeight * 255f)
            val hardCoverage = foregroundPixels.toFloat() / (fittedWidth.toLong() * fittedHeight)
            // Avoid blurring landscapes, tiny false detections, or nearly full-frame masks.
            if (maskCoverage < 0.018f || hardCoverage < 0.012f || hardCoverage > 0.94f) return source

            val squareMask = Bitmap.createBitmap(INPUT, INPUT, Bitmap.Config.ARGB_8888)
            squareMask.setPixels(maskPixels, 0, INPUT, 0, 0, INPUT, INPUT)
            val croppedMask = Bitmap.createBitmap(squareMask, offsetX, offsetY, fittedWidth, fittedHeight)
            val fullMask = Bitmap.createScaledBitmap(croppedMask, source.width, source.height, true)
            if (croppedMask !== squareMask && croppedMask !== fullMask) croppedMask.recycle()
            if (squareMask !== croppedMask && squareMask !== fullMask) squareMask.recycle()

            val subjectCutout = source.copy(Bitmap.Config.ARGB_8888, true)
            try {
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                }
                Canvas(subjectCutout).drawBitmap(fullMask, 0f, 0f, maskPaint)
                maskPaint.xfermode = null

                // Two-scale reduction/upscale produces a fast, mobile-friendly soft background.
                val blurScale = 14
                val smallWidth = (source.width / blurScale).coerceAtLeast(1)
                val smallHeight = (source.height / blurScale).coerceAtLeast(1)
                val smallBackground = Bitmap.createScaledBitmap(source, smallWidth, smallHeight, true)
                val background = Bitmap.createScaledBitmap(smallBackground, source.width, source.height, true)
                if (background !== smallBackground) smallBackground.recycle()

                val compositeCanvas = Canvas(background)
                compositeCanvas.drawBitmap(
                    subjectCutout, 0f, 0f,
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )
                fullMask.recycle()
                subjectCutout.recycle()
                return background
            } catch (error: Throwable) {
                if (!subjectCutout.isRecycled) subjectCutout.recycle()
                fullMask.recycle()
                throw error
            }
        } finally {
            if (!inputBitmap.isRecycled) inputBitmap.recycle()
        }
    }

    /**
     * Extracts a foreground person as a transparent bitmap for compositing over
     * separately selected environment photographs. Returns null when the mask
     * is too uncertain; the caller must not silently treat that as a valid cutout.
     */
    fun extractForeground(source: Bitmap): Bitmap? {
        if (source.isRecycled || source.width < 32 || source.height < 32) return null
        val scale = minOf(INPUT.toFloat() / source.width, INPUT.toFloat() / source.height)
        val fittedWidth = (source.width * scale).toInt().coerceIn(1, INPUT)
        val fittedHeight = (source.height * scale).toInt().coerceIn(1, INPUT)
        val offsetX = (INPUT - fittedWidth) / 2
        val offsetY = (INPUT - fittedHeight) / 2
        val inputBitmap = Bitmap.createBitmap(INPUT, INPUT, Bitmap.Config.ARGB_8888)
        try {
            Canvas(inputBitmap).apply {
                drawColor(Color.BLACK)
                drawBitmap(source, null, android.graphics.RectF(
                    offsetX.toFloat(), offsetY.toFloat(),
                    (offsetX + fittedWidth).toFloat(), (offsetY + fittedHeight).toFloat()
                ), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            }
            val maskValues = runMask(inputBitmap)
            val maskPixels = IntArray(INPUT * INPUT)
            var alphaSum = 0L
            var foregroundPixels = 0
            for (y in 0 until INPUT) for (x in 0 until INPUT) {
                val raw = maskValues[y * INPUT + x].coerceIn(0f, 1f)
                val t = ((raw - 0.28f) / 0.44f).coerceIn(0f, 1f)
                val alpha = (t * t * (3f - 2f * t) * 255f).toInt().coerceIn(0, 255)
                maskPixels[y * INPUT + x] = (alpha shl 24) or 0x00FFFFFF
                if (x in offsetX until offsetX + fittedWidth && y in offsetY until offsetY + fittedHeight) {
                    alphaSum += alpha.toLong()
                    if (alpha >= 128) foregroundPixels++
                }
            }
            val coverage = alphaSum.toFloat() / (fittedWidth.toLong() * fittedHeight * 255f)
            val hardCoverage = foregroundPixels.toFloat() / (fittedWidth.toLong() * fittedHeight)
            if (coverage < 0.018f || hardCoverage < 0.012f || hardCoverage > 0.94f) return null

            var squareMask: Bitmap? = null
            var croppedMask: Bitmap? = null
            var fullMask: Bitmap? = null
            var cutout: Bitmap? = null
            try {
                val square = Bitmap.createBitmap(INPUT, INPUT, Bitmap.Config.ARGB_8888)
                squareMask = square
                square.setPixels(maskPixels, 0, INPUT, 0, 0, INPUT, INPUT)
                val crop = Bitmap.createBitmap(square, offsetX, offsetY, fittedWidth, fittedHeight)
                croppedMask = crop
                val scaledMask = Bitmap.createScaledBitmap(crop, source.width, source.height, true)
                fullMask = scaledMask
                val outputBitmap = source.copy(Bitmap.Config.ARGB_8888, true)
                    ?: throw IllegalStateException("ساخت لایه شفاف سوژه ناموفق بود.")
                cutout = outputBitmap
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                }
                Canvas(outputBitmap).drawBitmap(scaledMask, 0f, 0f, maskPaint)
                maskPaint.xfermode = null
                return outputBitmap.also { cutout = null }
            } finally {
                cutout?.let { if (!it.isRecycled) it.recycle() }
                fullMask?.let { if (!it.isRecycled && it !== croppedMask && it !== squareMask) it.recycle() }
                croppedMask?.let { if (!it.isRecycled && it !== squareMask) it.recycle() }
                squareMask?.let { if (!it.isRecycled) it.recycle() }
            }
        } finally {
            if (!inputBitmap.isRecycled) inputBitmap.recycle()
        }
    }

    override fun close() {
        imageSegmenter.close()
    }
}
