package com.cinemaker.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameQualityGateTest {

    @Test
    fun fullyBlackDecodedFrameIsRejected() {
        assertFalse(FrameQualityGate.isAcceptable(1024, 0, 0L))
    }

    @Test
    fun tinyBrightWatermarkCannotMakeBlackFramePass() {
        // One bright sample in a 32x32 grid is not meaningful image content.
        assertFalse(FrameQualityGate.isAcceptable(1024, 1, 255L))
    }

    @Test
    fun visibleImageWithUsableLumaPasses() {
        assertTrue(FrameQualityGate.isAcceptable(1024, 800, 45_000L))
    }

    @Test
    fun invalidSamplingCountsAreRejected() {
        assertFalse(FrameQualityGate.isAcceptable(0, 0, 0L))
        assertFalse(FrameQualityGate.isAcceptable(10, 11, 100L))
    }
}
