package com.cinemaker.ai

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class ActorMotionStyle {
    IDLE, WALK, TURN, WAVE
}

data class ActorMotionPose(
    val joints: List<ActorRigJoint>,
    val progress: Float,
    val style: ActorMotionStyle,
    val isUsable: Boolean,
    val warning: String?
)

/**
 * Produces confidence-bounded 2D joint targets from a detected reference pose.
 * The offline MP4 renderer consumes these targets through ActorMeshDeformer
 * and applies a conservative image-space warp to the segmented actor layer.
 * This remains 2D deformation, not volumetric or generative 3D animation.
 */
object ActorMotionPlanner {
    private data class Rotation(val pivot: Int, val child: Int, val angle: Float)

    private val chains = listOf(
        Triple(11, 13, 15), Triple(12, 14, 16),
        Triple(23, 25, 27), Triple(24, 26, 28)
    )

    fun poseAt(
        rig: ActorRigModel,
        constraints: ActorMotionConstraints,
        style: ActorMotionStyle,
        progress: Float
    ): ActorMotionPose {
        val t = progress.coerceIn(0f, 1f)
        if (!constraints.isSafeToPlan || rig.joints.size < 29) {
            return ActorMotionPose(
                joints = rig.joints,
                progress = t,
                style = style,
                isUsable = false,
                warning = constraints.disabledReason ?: "اسکلت برای برنامه‌ریزی حرکت کافی نیست."
            )
        }

        val points = rig.joints.toMutableList()
        val phase = t * (2f * PI.toFloat())
        val amplitude = when (style) {
            ActorMotionStyle.IDLE -> 0.035f
            ActorMotionStyle.WALK -> 0.22f
            ActorMotionStyle.TURN -> 0.13f
            ActorMotionStyle.WAVE -> 0.06f
        }

        val requested = when (style) {
            ActorMotionStyle.IDLE -> listOf(
                Rotation(11, 13, sin(phase) * amplitude),
                Rotation(12, 14, -sin(phase) * amplitude),
                Rotation(23, 25, sin(phase) * amplitude * 0.25f),
                Rotation(24, 26, -sin(phase) * amplitude * 0.25f)
            )
            ActorMotionStyle.WALK -> listOf(
                Rotation(23, 25, sin(phase) * amplitude),
                Rotation(24, 26, sin(phase + PI.toFloat()) * amplitude),
                Rotation(11, 13, sin(phase + PI.toFloat()) * amplitude * 0.72f),
                Rotation(12, 14, sin(phase) * amplitude * 0.72f),
                Rotation(25, 27, maxOf(0f, -sin(phase)) * amplitude * 0.55f),
                Rotation(26, 28, maxOf(0f, -sin(phase + PI.toFloat())) * amplitude * 0.55f)
            )
            ActorMotionStyle.TURN -> listOf(
                Rotation(11, 13, sin(phase) * amplitude),
                Rotation(12, 14, sin(phase) * amplitude),
                Rotation(23, 25, sin(phase) * amplitude * 0.35f),
                Rotation(24, 26, sin(phase) * amplitude * 0.35f)
            )
            ActorMotionStyle.WAVE -> listOf(
                Rotation(11, 13, -0.55f * (0.5f + 0.5f * sin(phase))),
                Rotation(13, 15, 0.30f * sin(phase * 2f))
            )
        }

        // Rotate distal joints around each pivot. The limits are derived from
        // confidence and original bone lengths; uncertain limbs stay unchanged.
        requested.forEach { rotation ->
            val limit = constraints.joints.firstOrNull { it.landmarkIndex == rotation.child }
            val bone = constraints.bones.firstOrNull {
                it.name == boneName(rotation.pivot, rotation.child)
            }
            if (limit?.enabled != true || bone?.enabled != true) return@forEach
            val angle = rotation.angle.coerceIn(-limit.maxRotationRadians, limit.maxRotationRadians)
            rotateSubtree(points, rotation.pivot, rotation.child, angle)
        }

        return ActorMotionPose(
            joints = points,
            progress = t,
            style = style,
            isUsable = true,
            warning = "مسیر مفصلی دوبعدی برای تغییرشکل محدود لایهٔ سوژه به موتور خروجی MP4 تحویل می‌شود؛ این روش بازسازی سه‌بعدی یا اندام‌های پنهان نیست."
        )
    }

    private fun boneName(parent: Int, child: Int): String = when {
        parent == 11 && child == 13 -> "left_upper_arm"
        parent == 13 && child == 15 -> "left_forearm"
        parent == 12 && child == 14 -> "right_upper_arm"
        parent == 14 && child == 16 -> "right_forearm"
        parent == 23 && child == 25 -> "left_thigh"
        parent == 25 && child == 27 -> "left_shin"
        parent == 24 && child == 26 -> "right_thigh"
        parent == 26 && child == 28 -> "right_shin"
        else -> ""
    }

    private fun rotateSubtree(
        points: MutableList<ActorRigJoint>,
        pivotIndex: Int,
        childIndex: Int,
        angle: Float
    ) {
        val pivot = points.getOrNull(pivotIndex) ?: return
        val child = points.getOrNull(childIndex) ?: return
        val c = cos(angle)
        val s = sin(angle)
        val descendants = when (childIndex) {
            13 -> listOf(13, 15)
            14 -> listOf(14, 16)
            25 -> listOf(25, 27)
            26 -> listOf(26, 28)
            else -> listOf(childIndex)
        }
        descendants.forEach { index ->
            val point = points.getOrNull(index) ?: return@forEach
            val dx = point.x - pivot.x
            val dy = point.y - pivot.y
            points[index] = point.copy(
                x = pivot.x + dx * c - dy * s,
                y = pivot.y + dx * s + dy * c
            )
        }
    }
}
