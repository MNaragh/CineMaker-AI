package com.cinemaker.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActorRig3DTest {
    @Test
    fun boneLengthIncludesRelativeDepthComponent() {
        val joints = listOf(
            ActorRigJoint(0, 0f, 0f, 0f, 1f),
            ActorRigJoint(1, 0.3f, 0.4f, 0.5f, 1f)
        )
        val source = ActorRigModel(
            joints = joints,
            bones = listOf(ActorRigBone("test", 0, 1, 0.5f, 1f, true)),
            shoulderWidth = 0f,
            torsoLength = 0f,
            leftLegLength = 0f,
            rightLegLength = 0f,
            isReadyForArticulation = false
        )
        val rig = ActorRig3D.from(source)
        assertEquals(1, rig.bones.size)
        assertEquals(0.7071067f, rig.bones.single().lengthRelative, 0.0001f)
        assertEquals(ActorRig3D.CoordinateSemantics.NORMALIZED_RELATIVE_LANDMARKS,
            rig.coordinateSemantics)
        assertTrue(rig.bones.single().directionZ > 0f)
    }

    @Test
    fun missingBoneEndpointsAreNotFabricated() {
        val source = ActorRigModel(
            joints = listOf(ActorRigJoint(0, 0f, 0f, 0f, 1f)),
            bones = listOf(ActorRigBone("missing", 0, 5, 0f, 0f, false)),
            shoulderWidth = 0f,
            torsoLength = 0f,
            leftLegLength = 0f,
            rightLegLength = 0f,
            isReadyForArticulation = false
        )
        assertTrue(ActorRig3D.from(source).bones.isEmpty())
    }
}
