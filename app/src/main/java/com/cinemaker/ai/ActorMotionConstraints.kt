package com.cinemaker.ai

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.PI

/**
 * Confidence-aware articulation limits derived from one detected reference pose.
 *
 * This is a safety/geometry layer for a future pixel-deformation renderer.
 * It does not itself animate the source photograph.
 */
data class ActorJointLimit(
    val landmarkIndex: Int,
    val restAngleRadians: Float,
    val maxRotationRadians: Float,
    val confidence: Float,
    val enabled: Boolean
)

data class ActorBoneLimit(
    val name: String,
    val restLength: Float,
    val minimumLength: Float,
    val maximumLength: Float,
    val confidence: Float,
    val enabled: Boolean
)

data class ActorMotionConstraints(
    val joints: List<ActorJointLimit>,
    val bones: List<ActorBoneLimit>,
    val isSafeToPlan: Boolean,
    val disabledReason: String?
) {
    companion object {
        private data class Segment(
            val name: String,
            val from: Int,
            val to: Int,
            val minimumScale: Float,
            val maximumScale: Float
        )

        private val segments = listOf(
            Segment("left_upper_arm", 11, 13, 0.82f, 1.18f),
            Segment("left_forearm", 13, 15, 0.84f, 1.16f),
            Segment("right_upper_arm", 12, 14, 0.82f, 1.18f),
            Segment("right_forearm", 14, 16, 0.84f, 1.16f),
            Segment("left_thigh", 23, 25, 0.88f, 1.12f),
            Segment("left_shin", 25, 27, 0.88f, 1.12f),
            Segment("right_thigh", 24, 26, 0.88f, 1.12f),
            Segment("right_shin", 26, 28, 0.88f, 1.12f)
        )

        private val jointParents = mapOf(
            13 to 11, 15 to 13, 14 to 12, 16 to 14,
            25 to 23, 27 to 25, 26 to 24, 28 to 26
        )

        fun from(rig: ActorRigModel): ActorMotionConstraints {
            fun point(index: Int) = rig.joints.getOrNull(index)
            fun angle(parent: Int, child: Int): Float {
                val a = point(parent) ?: return 0f
                val b = point(child) ?: return 0f
                return atan2(b.y - a.y, b.x - a.x)
            }

            val joints = jointParents.map { (joint, parent) ->
                val confidence = minOf(
                    point(joint)?.confidence ?: 0f,
                    point(parent)?.confidence ?: 0f
                )
                ActorJointLimit(
                    landmarkIndex = joint,
                    restAngleRadians = angle(parent, joint),
                    maxRotationRadians = if (confidence >= 0.65f) (PI / 5.0).toFloat() else (PI / 12.0).toFloat(),
                    confidence = confidence,
                    enabled = confidence >= 0.65f
                )
            }

            val bones = segments.map { segment ->
                val source = rig.bones.firstOrNull { it.name == segment.name }
                val length = source?.lengthNormalized ?: 0f
                val confidence = source?.confidence ?: 0f
                val validLength = length in 0.015f..0.85f
                val enabled = source?.usable == true && validLength && confidence >= 0.65f
                ActorBoneLimit(
                    name = segment.name,
                    restLength = length,
                    minimumLength = length * segment.minimumScale,
                    maximumLength = length * segment.maximumScale,
                    confidence = confidence,
                    enabled = enabled
                )
            }

            val enabledCore = bones.count {
                it.enabled && (it.name.contains("thigh") || it.name.contains("shin"))
            }
            val safe = rig.isReadyForArticulation && enabledCore >= 3
            return ActorMotionConstraints(
                joints = joints,
                bones = bones,
                isSafeToPlan = safe,
                disabledReason = if (safe) null else
                    "برای برنامه‌ریزی حرکت ایمن، مفاصل و طول اندام‌های بیشتری باید واضح باشند."
            )
        }
    }
}
