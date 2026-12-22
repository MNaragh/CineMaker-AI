package com.cinemaker.ai

/** Rejects decoded frames that are effectively black even if a tiny watermark is visible. */
internal object FrameQualityGate {
    fun isAcceptable(sampleCount: Int, visibleCount: Int, lumaSum: Long): Boolean {
        if (sampleCount <= 0 || visibleCount < 0 || visibleCount > sampleCount || lumaSum < 0L) return false
        val averageLuma = lumaSum.toDouble() / sampleCount
        val visibleRatio = visibleCount.toDouble() / sampleCount
        return averageLuma >= 6.0 && visibleRatio >= 0.015
    }
}
