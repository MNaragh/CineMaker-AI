package com.cinemaker.ai

/**
 * Converts ARGB pixels into encoder-ready 4:2:0 byte-buffer layouts.
 * Padding rows and columns are initialized to neutral black/chroma values so
 * codecs that expose aligned stride/slice-height never read uninitialized bytes.
 */
internal object Yuv420FrameConverter {
    fun convert(
        pixels: IntArray,
        width: Int,
        height: Int,
        stride: Int,
        sliceHeight: Int,
        semiPlanar: Boolean,
        output: ByteArray
    ): Int {
        require(width > 0 && height > 0 && width % 2 == 0 && height % 2 == 0)
        require(stride >= width && sliceHeight >= height && stride % 2 == 0 && sliceHeight % 2 == 0)
        require(pixels.size.toLong() >= width.toLong() * height.toLong())
        val ySizeLong = stride.toLong() * sliceHeight.toLong()
        val chromaStride = if (semiPlanar) stride else stride / 2
        val chromaHeight = sliceHeight / 2
        val chromaSizeLong = chromaStride.toLong() * chromaHeight.toLong()
        val requiredLong = ySizeLong + chromaSizeLong * if (semiPlanar) 1L else 2L
        require(requiredLong <= output.size.toLong() && requiredLong <= Int.MAX_VALUE)
        val ySize = ySizeLong.toInt()
        val chromaSize = chromaSizeLong.toInt()
        val required = requiredLong.toInt()

        output.fill(16.toByte(), 0, ySize)
        output.fill(128.toByte(), ySize, required)

        for (row in 0 until height) {
            val sourceRow = row * width
            val targetRow = row * stride
            for (col in 0 until width) {
                val pixel = pixels[sourceRow + col]
                val r = (pixel ushr 16) and 255
                val g = (pixel ushr 8) and 255
                val b = pixel and 255
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                output[targetRow + col] = y.coerceIn(0, 255).toByte()
            }
        }

        for (row in 0 until height step 2) {
            for (col in 0 until width step 2) {
                val p00 = pixels[row * width + col]
                val p01 = pixels[row * width + col + 1]
                val p10 = pixels[(row + 1) * width + col]
                val p11 = pixels[(row + 1) * width + col + 1]
                val avgR = (((p00 ushr 16) and 255) + ((p01 ushr 16) and 255) +
                    ((p10 ushr 16) and 255) + ((p11 ushr 16) and 255)) / 4
                val avgG = (((p00 ushr 8) and 255) + ((p01 ushr 8) and 255) +
                    ((p10 ushr 8) and 255) + ((p11 ushr 8) and 255)) / 4
                val avgB = ((p00 and 255) + (p01 and 255) +
                    (p10 and 255) + (p11 and 255)) / 4
                val u = (((-38 * avgR - 74 * avgG + 112 * avgB + 128) shr 8) + 128)
                    .coerceIn(0, 255).toByte()
                val v = (((112 * avgR - 94 * avgG - 18 * avgB + 128) shr 8) + 128)
                    .coerceIn(0, 255).toByte()
                val chromaRow = (row / 2) * chromaStride
                if (semiPlanar) {
                    val offset = ySize + chromaRow + col
                    output[offset] = u
                    output[offset + 1] = v
                } else {
                    val offset = chromaRow + col / 2
                    output[ySize + offset] = u
                    output[ySize + chromaSize + offset] = v
                }
            }
        }
        return required
    }
}
