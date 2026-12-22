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

    @Test(expected = IllegalArgumentException::class)
    fun perspectiveRejectsInvalidNearFarRange() {
        Matrix4.perspective(48f, 1f, 2f, 1f)
    }
}
