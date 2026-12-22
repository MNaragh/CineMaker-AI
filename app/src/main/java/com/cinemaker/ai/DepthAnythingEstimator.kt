package com.cinemaker.ai

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs Depth Anything V2 Small (fused UINT8 256 model) fully on-device.
 * The resulting grayscale map is relative depth, not metric geometry.
 */
class DepthAnythingEstimator(context: Context) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = context.assets.open(MODEL_FILE).use { input ->
        environment.createSession(input.readBytes())
    }
    private val inputName = session.inputNames.first()

    suspend fun estimate(source: Bitmap): Bitmap = withContext(Dispatchers.Default) {
        require(!source.isRecycled && source.width > 0 && source.height > 0) {
            "تصویر ورودی برای تحلیل عمق معتبر نیست."
        }
        val scale = minOf(
            INPUT_SIZE.toFloat() / source.width,
            INPUT_SIZE.toFloat() / source.height
        )
        val fittedWidth = (source.width * scale).toInt().coerceIn(1, INPUT_SIZE)
        val fittedHeight = (source.height * scale).toInt().coerceIn(1, INPUT_SIZE)
        val offsetX = (INPUT_SIZE - fittedWidth) / 2
        val offsetY = (INPUT_SIZE - fittedHeight) / 2
        val inputBitmap = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        var fitted: Bitmap? = null
        var depth: Bitmap? = null
        var rotatedFull: Bitmap? = null
        var contentDepth: Bitmap? = null
        var scaledDepth: Bitmap? = null
        try {
            android.graphics.Canvas(inputBitmap).apply {
                drawColor(android.graphics.Color.BLACK)
                fitted = Bitmap.createScaledBitmap(source, fittedWidth, fittedHeight, true)
                drawBitmap(requireNotNull(fitted), offsetX.toFloat(), offsetY.toFloat(), null)
            }
            val inputBuffer = ByteBuffer.allocateDirect(INPUT_SIZE * INPUT_SIZE * 3)
                .order(ByteOrder.nativeOrder())
            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            inputBitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            for (pixel in pixels) {
                inputBuffer.put(((pixel shr 16) and 0xFF).toByte())
                inputBuffer.put(((pixel shr 8) and 0xFF).toByte())
                inputBuffer.put((pixel and 0xFF).toByte())
            }
            inputBuffer.rewind()

            val tensor = OnnxTensor.createTensor(
                environment, inputBuffer,
                longArrayOf(1, INPUT_SIZE.toLong(), INPUT_SIZE.toLong(), 3),
                OnnxJavaType.UINT8
            )
            try {
                val result = session.run(mapOf(inputName to tensor))
                try {
                    val output = result[0] as OnnxTensor
                    val outputBuffer = output.byteBuffer
                    outputBuffer.rewind()
                    val raw = ByteArray(OUTPUT_SIZE * OUTPUT_SIZE)
                    val available = minOf(raw.size, outputBuffer.remaining())
                    require(available == raw.size) { "مدل عمق خروجی ناقص تولید کرد." }
                    outputBuffer.get(raw)
                    depth = Bitmap.createBitmap(OUTPUT_SIZE, OUTPUT_SIZE, Bitmap.Config.ALPHA_8)
                    requireNotNull(depth).copyPixelsFromBuffer(ByteBuffer.wrap(raw))

                    // Rotate the model output and its letterbox crop together.
                    val outputScale = OUTPUT_SIZE.toFloat() / INPUT_SIZE
                    val rotatedLeft = ((INPUT_SIZE - offsetY - fittedHeight) * outputScale)
                        .toInt().coerceIn(0, OUTPUT_SIZE - 1)
                    val rotatedTop = (offsetX * outputScale)
                        .toInt().coerceIn(0, OUTPUT_SIZE - 1)
                    val rotatedWidth = (fittedHeight * outputScale)
                        .toInt().coerceIn(1, OUTPUT_SIZE - rotatedLeft)
                    val rotatedHeight = (fittedWidth * outputScale)
                        .toInt().coerceIn(1, OUTPUT_SIZE - rotatedTop)
                    rotatedFull = Bitmap.createBitmap(
                        requireNotNull(depth), 0, 0, OUTPUT_SIZE, OUTPUT_SIZE,
                        Matrix().apply { postRotate(90f) }, false
                    )
                    contentDepth = Bitmap.createBitmap(
                        requireNotNull(rotatedFull), rotatedLeft, rotatedTop, rotatedWidth, rotatedHeight
                    )
                    scaledDepth = Bitmap.createScaledBitmap(
                        requireNotNull(contentDepth), source.width, source.height, true
                    )
                    val returned = requireNotNull(scaledDepth)
                    // createScaledBitmap may return contentDepth itself when sizes match.
                    // Transfer ownership in that case so the finally block does not recycle
                    // the bitmap that is being returned to the caller.
                    if (returned === contentDepth) contentDepth = null
                    scaledDepth = null
                    returned
                } finally {
                    result.close()
                }
            } finally {
                tensor.close()
            }
        } finally {
            fitted?.let { if (it !== source && !it.isRecycled) it.recycle() }
            scaledDepth?.let { if (!it.isRecycled) it.recycle() }
            contentDepth?.let { if (!it.isRecycled) it.recycle() }
            rotatedFull?.let { if (!it.isRecycled) it.recycle() }
            depth?.let { if (!it.isRecycled) it.recycle() }
            if (!inputBitmap.isRecycled) inputBitmap.recycle()
        }
    }

    override fun close() {
        session.close()
    }

    companion object {
        const val MODEL_FILE = "fused_model_uint8_256.onnx"
        private const val INPUT_SIZE = 256
        private const val OUTPUT_SIZE = 252
    }
}
