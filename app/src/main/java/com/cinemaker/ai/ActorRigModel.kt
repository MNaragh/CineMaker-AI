package com.cinemaker.ai

import kotlin.math.hypot

/**
 * Confidence-aware 2D actor rig extracted from MediaPipe pose landmarks.
 *
 * This is a geometry/validation layer for a future articulated renderer. It
 * deliberately does not deform pixels or claim to animate a still photograph.
 */
data class ActorRigJoint(
    val landmarkIndex: Int,
    val x: Float,
    val y: Float,
    val depth: Float,
    val confidence: Float
)

data class ActorRigBone(
    val name: String,
    val from: Int,
    val to: Int,
    val lengthNormalized: Float,
    val confidence: Float,
    val usable: Boolean
)

data class ActorRigModel(
    val joints: List<ActorRigJoint>,
    val bones: List<ActorRigBone>,
    val shoulderWidth: Float,
    val torsoLength: Float,
    val leftLegLength: Float,
    val rightLegLength: Float,
    val isReadyForArticulation: Boolean
) {
    companion object {
        private data class BoneSpec(val name: String, val from: Int, val to: Int)

        // MediaPipe Pose landmark indices. Keep left/right explicit so later
        // motion constraints can preserve limb identity and avoid swapping.
        private val boneSpecs = listOf(
            BoneSpec("left_upper_arm", 11, 13),
            BoneSpec("left_forearm", 13, 15),
            BoneSpec("right_upper_arm", 12, 14),
            BoneSpec("right_forearm", 14, 16),
            BoneSpec("left_torso", 11, 23),
            BoneSpec("right_torso", 12, 24),
            BoneSpec("shoulders", 11, 12),
            BoneSpec("hips", 23, 24),
            BoneSpec("left_thigh", 23, 25),
            BoneSpec("left_shin", 25, 27),
            BoneSpec("right_thigh", 24, 26),
            BoneSpec("right_shin", 26, 28)
        )

        fun from(summary: ActorPoseSummary): ActorRigModel {
            val joints = summary.points.mapIndexed { index, point ->
                ActorRigJoint(
                    landmarkIndex = index,
                    x = point.x,
                    y = point.y,
                    depth = point.z,
                    confidence = point.visibility.coerceIn(0f, 1f)
                )
            }

            fun joint(index: Int) = joints.getOrNull(index)
            fun distance(a: Int, b: Int): Float {
                val first = joint(a) ?: return 0f
                val second = joint(b) ?: return 0f
                return hypot(second.x - first.x, second.y - first.y)
            }
            fun confidence(a: Int, b: Int): Float =
                minOf(joint(a)?.confidence ?: 0f, joint(b)?.confidence ?: 0f)

            val bones = boneSpecs.map { spec ->
                val score = confidence(spec.from, spec.to)
                ActorRigBone(
                    name = spec.name,
                    from = spec.from,
                    to = spec.to,
                    lengthNormalized = distance(spec.from, spec.to),
                    confidence = score,
                    usable = score >= 0.5f
                )
            }

            val shoulderWidth = distance(11, 12)
            val torsoLength = (distance(11, 23) + distance(12, 24)) / 2f
            val leftLeg = distance(23, 25) + distance(25, 27)
            val rightLeg = distance(24, 26) + distance(26, 28)
            val keyAnchors = listOf(11, 12, 23, 24, 27, 28)
            val anchorsReady = keyAnchors.all { (joint(it)?.confidence ?: 0f) >= 0.5f }
            val usableCoreBones = bones.count {
                it.name in setOf("left_torso", "right_torso", "left_thigh", "left_shin", "right_thigh", "right_shin") && it.usable
            }

            return ActorRigModel(
                joints = joints,
                bones = bones,
                shoulderWidth = shoulderWidth,
                torsoLength = torsoLength,
                leftLegLength = leftLeg,
                rightLegLength = rightLeg,
                isReadyForArticulation = anchorsReady && usableCoreBones >= 5 &&
                    shoulderWidth > 0.01f && torsoLength > 0.01f
            )
        }
    }
}
