package com.cinemaker.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Yuv420FrameConverterTest {

    @Test
    fun semiPlanarConversionHonorsPaddedStrideAndSliceHeight() {
        val red = 0xFFFF0000.toInt()
        val pixels = IntArray(4) { red }
        val output = ByteArray(24)

        val written = Yuv420FrameConverter.convert(
            pixels, width = 2, height = 2, stride = 4, sliceHeight = 4,
            semiPlanar = true, output = output
        )

        assertEquals(24, written)
        assertEquals(82, output[0].toInt() and 0xFF)
        assertEquals(82, output[1].toInt() and 0xFF)
        assertEquals(82, output[4].toInt() and 0xFF)
        assertEquals(82, output[5].toInt() and 0xFF)
        assertEquals(16, output[2].toInt() and 0xFF)
        assertEquals(16, output[7].toInt() and 0xFF)
        assertEquals(90, output[16].toInt() and 0xFF)
        assertEquals(240, output[17].toInt() and 0xFF)
        assertEquals(128, output[20].toInt() and 0xFF)
    }

    @Test
    fun planarConversionWritesSeparateChromaPlanesWithPadding() {
        val red = 0xFFFF0000.toInt()
        val output = ByteArray(24)

        Yuv420FrameConverter.convert(
            IntArray(4) { red }, width = 2, height = 2, stride = 4, sliceHeight = 4,
            semiPlanar = false, output = output
        )

        assertEquals(90, output[16].toInt() and 0xFF)
        assertEquals(240, output[20].toInt() and 0xFF)
        assertEquals(128, output[17].toInt() and 0xFF)
        assertEquals(128, output[21].toInt() and 0xFF)
    }

    @Test
    fun blackFrameUsesLegalLimitedRangeLumaAndNeutralChroma() {
        val output = ByteArray(6)

        Yuv420FrameConverter.convert(
            IntArray(4), width = 2, height = 2, stride = 2, sliceHeight = 2,
            semiPlanar = true, output = output
        )

        assertTrue(output.take(4).all { (it.toInt() and 0xFF) == 16 })
        assertEquals(128, output[4].toInt() and 0xFF)
        assertEquals(128, output[5].toInt() and 0xFF)
    }
}
