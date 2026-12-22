package com.cinemaker.ai

/**
 * Confidence-weighted temporal smoothing for depth estimates of a static source scene.
 * Confidence is per-pixel agreement in [0,1], not model certainty. Moving subjects
 * must be handled by a motion-aware pipeline rather than blindly over-smoothed.
 */
internal object TemporalDepthStabilizer {
    fun smooth(
        previous: FloatArray?,
        current: FloatArray,
        agreement: FloatArray,
        historyWeight: Float = 0.65f
    ): FloatArray {
        require(current.isNotEmpty()) { "Current depth frame cannot be empty." }
        require(agreement.size == current.size) { "Agreement map must match the depth frame." }
        require(current.all { it.isFinite() } && agreement.all { it.isFinite() }) {
            "Depth and agreement samples must be finite."
        }
        require(historyWeight.isFinite() && historyWeight in 0f..0.9f) {
            "History weight must be between 0 and 0.9."
        }
        if (previous == null) return current.copyOf()
        require(previous.size == current.size) { "Previous and current depth frames must have equal dimensions." }
        require(previous.all { it.isFinite() }) { "Previous depth frame contains non-finite samples." }
        return FloatArray(current.size) { i ->
            val weight = historyWeight * agreement[i].coerceIn(0f, 1f)
            (previous[i] * weight + current[i] * (1f - weight)).coerceIn(0f, 1f)
        }
    }
}
