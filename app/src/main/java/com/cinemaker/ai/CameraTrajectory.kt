package com.cinemaker.ai

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** World-space camera pose for deterministic, time-continuous cinematic paths. */
internal data class CameraPose(
    val eyeX: Float, val eyeY: Float, val eyeZ: Float,
    val targetX: Float, val targetY: Float, val targetZ: Float
)

internal enum class CameraPath { ORBIT_360, DOLLY_IN, DOLLY_OUT, DRONE_FLY_IN, EPIC_ARC }

internal object CameraTrajectory {
    /** Maps the app's public preset labels to the world-space 3D camera paths. */
    fun pathForPreset(preset: String): CameraPath = when (preset.trim().lowercase()) {
        "orbit 360°", "orbit 360", "dynamic · orbit chase", "dynamic · rapid orbit chase", "cinematic · orbit arc" -> CameraPath.ORBIT_360
        "drone fly-in", "dynamic · drone chase", "dynamic · vertical chase", "dynamic · jib reveal" -> CameraPath.DRONE_FLY_IN
        "cinematic · dolly zoom" -> CameraPath.DOLLY_IN
        "outdoor · epic pullback", "earth zoom-out", "reverse dolly", "aerial · vertical pullback" -> CameraPath.DOLLY_OUT
        else -> CameraPath.EPIC_ARC
    }

    /** A single depth-from-one-photo mesh has no back surfaces for a true 360° orbit. */
    fun validateSingleViewPreset(preset: String) {
        require(pathForPreset(preset) != CameraPath.ORBIT_360) {
            "Orbit 360° هنوز برای عکس تک‌نما پشتیبانی واقعی ندارد؛ ابتدا بازسازی حجمی و سطوح پنهان لازم است."
        }
    }

    fun sample(path: CameraPath, progress: Float): CameraPose {
        require(progress.isFinite()) { "Camera progress must be finite." }
        val t = progress.coerceIn(0f, 1f)
        return when (path) {
            CameraPath.ORBIT_360 -> {
                val angle = (2.0 * PI * t).toFloat()
                CameraPose(
                    eyeX = 4.2f * sin(angle), eyeY = 1.15f + 0.22f * sin(angle * 2f),
                    eyeZ = 4.2f * cos(angle), targetX = 0f, targetY = 0.15f, targetZ = 0f
                )
            }
            CameraPath.DOLLY_IN -> CameraPose(
                0f, 1.05f, 6.0f - 2.2f * t, 0f, 0.1f, 0f
            )
            CameraPath.DOLLY_OUT -> CameraPose(
                0f, 1.05f, 3.8f + 4.2f * t, 0f, 0.1f, 0f
            )
            CameraPath.DRONE_FLY_IN -> CameraPose(
                0.15f * sin(t * PI.toFloat()), 4.8f - 3.2f * t, 7.0f - 3.0f * t,
                0f, 0.1f, 0f
            )
            CameraPath.EPIC_ARC -> {
                val angle = (-0.62f + 1.24f * t)
                CameraPose(
                    4.8f * sin(angle), 1.0f + 1.15f * sin(PI.toFloat() * t),
                    4.8f * cos(angle) - 0.7f * t,
                    0f, 0.15f, 0f
                )
            }
        }
    }
}
