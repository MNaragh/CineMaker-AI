package com.cinemaker.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EglRendererMathTest {
    @Test
    fun perspectiveProducesFinitePerspectiveProjection() {
        val matrix = Matrix4.perspective(48f, 9f / 16f, 0.1f, 30f)
        assertEquals(16, matrix.size)
        assertTrue(matrix.all { it.isFinite() })
        assertTrue(matrix[0] > 0f)
        assertTrue(matrix[5] > 0f)
        assertEquals(-1f, matrix[11], 0.00001f)
    }

    @Test
    fun identityMultiplicationPreservesMatrix() {
        val identity = floatArrayOf(1f,0f,0f,0f, 0f,1f,0f,0f, 0f,0f,1f,0f, 0f,0f,0f,1f)
        val view = Matrix4.lookAt(0f, 1f, 5f, 0f, 0f, 0f, 0f, 1f, 0f)
        val actual = Matrix4.multiply(identity, view)
        actual.indices.forEach { assertEquals(view[it], actual[it], 0.00001f) }
    }


    @Test
    fun lookAtMapsEyeToOriginAndTargetToNegativeZ() {
        val view = Matrix4.lookAt(2f, 1f, 5f, 0f, 0f, 0f, 0f, 1f, 0f)
        fun transform(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
            view[0] * x + view[4] * y + view[8] * z + view[12],
            view[1] * x + view[5] * y + view[9] * z + view[13],
            view[2] * x + view[6] * y + view[10] * z + view[14],
            view[3] * x + view[7] * y + view[11] * z + view[15]
        )
        val eyeInView = transform(2f, 1f, 5f)
        assertEquals(0f, eyeInView[0], 0.0001f)
        assertEquals(0f, eyeInView[1], 0.0001f)
        assertEquals(0f, eyeInView[2], 0.0001f)
        val targetInView = transform(0f, 0f, 0f)
        assertEquals(0f, targetInView[0], 0.0001f)
        assertEquals(0f, targetInView[1], 0.0001f)
        assertTrue("Target must be in front of the camera.", targetInView[2] < 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun perspectiveRejectsInvalidNearFarRange() {
        Matrix4.perspective(48f, 1f, 2f, 1f)
    }
}
