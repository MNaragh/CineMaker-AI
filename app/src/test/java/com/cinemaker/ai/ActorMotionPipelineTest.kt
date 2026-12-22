package com.cinemaker.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class ActorMotionPipelineTest {

    @Test
    fun neutralMeshPreservesEverySourceVertex() {
        val rest = listOf(ActorRigJoint(0, 0.5f, 0.5f, 0f, 1f))
        val output = FloatArray(9 * 9 * 2)
        val settings = ActorMeshDeformer.Settings(columns = 8, rows = 8)
        val vertices = ActorMeshDeformer.buildVertices(
            160, 240, rest, rest, settings, output
        )

        assertSame(output, vertices)
        assertEquals(0f, vertices[0], 0.0001f)
        assertEquals(160f, vertices[16], 0.0001f)
        assertEquals(240f, vertices[vertices.lastIndex], 0.0001f)
    }

    @Test
    fun meshDisplacementStaysWithinConfiguredBound() {
        val rest = listOf(ActorRigJoint(0, 0.5f, 0.5f, 0f, 1f))
        val target = listOf(ActorRigJoint(0, 0.56f, 0.5f, 0f, 1f))
        val settings = ActorMeshDeformer.Settings(
            columns = 8,
            rows = 8,
            influenceRadius = 0.2f,
            maxDisplacement = 0.025f
        )
        val vertices = ActorMeshDeformer.buildVertices(200, 200, rest, target, settings)
        val maxAllowed = settings.maxDisplacement + 0.0001f

        for (index in vertices.indices step 2) {
            val x = vertices[index] / 200f
            val y = vertices[index + 1] / 200f
            val gridIndex = index / 2
            val column = gridIndex % 9
            val row = gridIndex / 9
            val sourceX = column / 8f
            val sourceY = row / 8f
            assertTrue(hypot(x - sourceX, y - sourceY) <= maxAllowed)
        }
    }

    @Test
    fun walkPlannerProducesBoundedPoseForReliableFullBodyRig() {
        val joints = MutableList(33) { index ->
            ActorRigJoint(index, 0.5f, 0.5f, 0f, 1f)
        }.toMutableList()
        fun set(index: Int, x: Float, y: Float) {
            joints[index] = joints[index].copy(x = x, y = y)
        }
        set(11, 0.40f, 0.20f)
        set(12, 0.60f, 0.20f)
        set(13, 0.35f, 0.32f)
        set(14, 0.65f, 0.32f)
        set(15, 0.30f, 0.44f)
        set(16, 0.70f, 0.44f)
        set(23, 0.43f, 0.50f)
        set(24, 0.57f, 0.50f)
        set(25, 0.42f, 0.70f)
        set(26, 0.58f, 0.70f)
        set(27, 0.41f, 0.90f)
        set(28, 0.59f, 0.90f)

        val boneSpecs = listOf(
            Triple("left_upper_arm", 11, 13),
            Triple("left_forearm", 13, 15),
            Triple("right_upper_arm", 12, 14),
            Triple("right_forearm", 14, 16),
            Triple("left_thigh", 23, 25),
            Triple("left_shin", 25, 27),
            Triple("right_thigh", 24, 26),
            Triple("right_shin", 26, 28),
            Triple("left_torso", 11, 23),
            Triple("right_torso", 12, 24),
            Triple("shoulders", 11, 12),
            Triple("hips", 23, 24)
        )
        val bones = boneSpecs.map { (name, from, to) ->
            val a = joints[from]
            val b = joints[to]
            ActorRigBone(
                name, from, to,
                hypot(b.x - a.x, b.y - a.y),
                1f,
                true
            )
        }
        val rig = ActorRigModel(
            joints = joints,
            bones = bones,
            shoulderWidth = 0.20f,
            torsoLength = 0.30f,
            leftLegLength = 0.40f,
            rightLegLength = 0.40f,
            isReadyForArticulation = true
        )
        val constraints = ActorMotionConstraints.from(rig)
        assertTrue(constraints.isSafeToPlan)

        val pose = ActorMotionPlanner.poseAt(rig, constraints, ActorMotionStyle.WALK, 0.25f)
        assertTrue(pose.isUsable)
        assertNotSame(rig.joints, pose.joints)
        assertTrue(pose.joints[25].y != rig.joints[25].y || pose.joints[26].y != rig.joints[26].y)
    }
}
