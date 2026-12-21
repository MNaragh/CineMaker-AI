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
        val inputBitmap = Bitmap.createScaledBitmap(source, INPUT_SIZE, INPUT_SIZE, true)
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
            environment,
            inputBuffer,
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
                outputBuffer.get(raw, 0, minOf(raw.size, outputBuffer.remaining()))
                val depth = Bitmap.createBitmap(OUTPUT_SIZE, OUTPUT_SIZE, Bitmap.Config.ALPHA_8)
                depth.copyPixelsFromBuffer(ByteBuffer.wrap(raw))
                val rotated = Bitmap.createBitmap(
                    depth, 0, 0, depth.width, depth.height,
                    Matrix().apply { postRotate(90f) }, false
                )
                val scaled = Bitmap.createScaledBitmap(rotated, source.width, source.height, true)
                if (depth !== rotated) depth.recycle()
                if (rotated !== scaled) rotated.recycle()
                scaled
            } finally {
                result.close()
            }
        } finally {
            tensor.close()
            inputBitmap.recycle()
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
