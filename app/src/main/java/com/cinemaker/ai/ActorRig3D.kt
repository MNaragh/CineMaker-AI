package com.cinemaker.ai

import kotlin.math.sqrt

/**
 * 3D joint/bone representation derived from MediaPipe's normalized landmark
 * coordinates. Z is relative model depth, not calibrated metric distance.
 * This is a rig data layer only; it does not claim a volumetric body or animation.
 */
internal data class ActorJoint3D(
    val landmarkIndex: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val confidence: Float
)

internal data class ActorBone3D(
    val name: String,
    val from: Int,
    val to: Int,
    val lengthRelative: Float,
    val directionX: Float,
    val directionY: Float,
    val directionZ: Float,
    val confidence: Float
)

internal data class ActorRig3D(
    val joints: List<ActorJoint3D>,
    val bones: List<ActorBone3D>,
    val coordinateSemantics: CoordinateSemantics
) {
    enum class CoordinateSemantics { NORMALIZED_RELATIVE_LANDMARKS }

    companion object {
        fun from(source: ActorRigModel): ActorRig3D {
            val joints = source.joints.map { joint ->
                require(joint.x.isFinite() && joint.y.isFinite() && joint.depth.isFinite()) {
                    "3D actor rig contains a non-finite landmark."
                }
                ActorJoint3D(
                    landmarkIndex = joint.landmarkIndex,
                    x = joint.x,
                    y = joint.y,
                    z = joint.depth,
                    confidence = joint.confidence.coerceIn(0f, 1f)
                )
            }
            val byIndex = joints.associateBy { it.landmarkIndex }
            val bones = source.bones.mapNotNull { bone ->
                val from = byIndex[bone.from] ?: return@mapNotNull null
                val to = byIndex[bone.to] ?: return@mapNotNull null
                val dx = to.x - from.x
                val dy = to.y - from.y
                val dz = to.z - from.z
                val length = sqrt(dx * dx + dy * dy + dz * dz)
                val confidence = minOf(from.confidence, to.confidence, bone.confidence)
                ActorBone3D(
                    name = bone.name,
                    from = bone.from,
                    to = bone.to,
                    lengthRelative = length,
                    directionX = if (length > 1e-6f) dx / length else 0f,
                    directionY = if (length > 1e-6f) dy / length else 0f,
                    directionZ = if (length > 1e-6f) dz / length else 0f,
                    confidence = confidence
                )
            }
            return ActorRig3D(
                joints = joints,
                bones = bones,
                coordinateSemantics = CoordinateSemantics.NORMALIZED_RELATIVE_LANDMARKS
            )
        }
    }
}
