package com.cinemaker.ai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TemporalDepthStabilizerTest {
    @Test
    fun firstFrameIsCopiedWithoutMutatingInput() {
        val current = floatArrayOf(0.2f, 0.8f)
        val result = TemporalDepthStabilizer.smooth(null, current, floatArrayOf(1f, 1f))
        assertArrayEquals(current, result, 0f)
        result[0] = 0.9f
        assertEquals(0.2f, current[0], 0f)
    }

    @Test
    fun highAgreementUsesHistoryToReduceDepthJitter() {
        val result = TemporalDepthStabilizer.smooth(
            floatArrayOf(0.4f), floatArrayOf(0.8f), floatArrayOf(1f), 0.5f
        )
        assertEquals(0.6f, result[0], 0.0001f)
    }

    @Test
    fun lowAgreementPrefersCurrentDepth() {
        val result = TemporalDepthStabilizer.smooth(
            floatArrayOf(0.1f), floatArrayOf(0.9f), floatArrayOf(0f), 0.8f
        )
        assertEquals(0.9f, result[0], 0.0001f)
    }

    @Test
    fun agreementIsClampedAndHistoryNeverExceedsConfiguredWeight() {
        val result = TemporalDepthStabilizer.smooth(
            floatArrayOf(0f, 1f), floatArrayOf(1f, 0f), floatArrayOf(2f, -1f), 0.9f
        )
        assertArrayEquals(floatArrayOf(0.1f, 0.9f), result, 0.0001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonFiniteAgreement() {
        TemporalDepthStabilizer.smooth(null, floatArrayOf(0.5f), floatArrayOf(Float.NaN))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsExcessiveHistoryWeight() {
        TemporalDepthStabilizer.smooth(floatArrayOf(0.5f), floatArrayOf(0.6f), floatArrayOf(1f), 0.95f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedAgreementDimensions() {
        TemporalDepthStabilizer.smooth(null, floatArrayOf(0.1f, 0.2f), floatArrayOf(1f))
    }
}
