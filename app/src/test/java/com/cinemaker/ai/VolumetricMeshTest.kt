package com.cinemaker.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VolumetricMeshTest {
    private fun cube(indices: IntArray = intArrayOf(
        0, 2, 1, 0, 3, 2,
        4, 5, 6, 4, 6, 7,
        0, 1, 5, 0, 5, 4,
        3, 7, 6, 3, 6, 2,
        0, 4, 7, 0, 7, 3,
        1, 2, 6, 1, 6, 5
    )) = VolumetricMesh(
        positions = floatArrayOf(
            -1f, -1f, -1f,  1f, -1f, -1f,
             1f,  1f, -1f, -1f,  1f, -1f,
            -1f, -1f,  1f,  1f, -1f,  1f,
             1f,  1f,  1f, -1f,  1f,  1f
        ),
        triangleIndices = indices
    )

    @Test
    fun acceptsClosedThreeDimensionalCube() {
        val mesh = cube()
        mesh.validate(requireClosedSurface = true)
        assertEquals(8, mesh.vertexCount)
        assertEquals(12, mesh.triangleCount)
    }

    @Test
    fun rejectsOpenSurfaceWhenClosedVolumeIsRequired() {
        val openCube = cube(intArrayOf(
            0, 2, 1, 0, 3, 2,
            0, 1, 5, 0, 5, 4,
            3, 7, 6, 3, 6, 2,
            0, 4, 7, 0, 7, 3,
            1, 2, 6, 1, 6, 5
        ))
        assertThrows(IllegalArgumentException::class.java) {
            openCube.validate(requireClosedSurface = true)
        }
    }


    @Test
    fun rejectsClosedMeshWithInconsistentTriangleWinding() {
        val flippedFace = cube(intArrayOf(
            0, 1, 2, 0, 3, 2,
            4, 5, 6, 4, 6, 7,
            0, 1, 5, 0, 5, 4,
            3, 7, 6, 3, 6, 2,
            0, 4, 7, 0, 7, 3,
            1, 2, 6, 1, 6, 5
        ))
        assertThrows(IllegalArgumentException::class.java) {
            flippedFace.validate(requireClosedSurface = true)
        }
    }


    @Test
    fun rejectsConsistentlyInwardFacingClosedMesh() {
        val outward = cube()
        val inward = outward.copy(
            triangleIndices = outward.triangleIndices.toList()
                .chunked(3).flatMap { listOf(it[0], it[2], it[1]) }.toIntArray()
        )
        assertThrows(IllegalArgumentException::class.java) {
            inward.validate(requireClosedSurface = true)
        }
    }

    @Test
    fun rejectsNonFiniteWorldCoordinates() {
        val mesh = cube().copy(positions = cube().positions.copyOf().also { it[0] = Float.NaN })
        assertThrows(IllegalArgumentException::class.java) { mesh.validate() }
    }

    @Test
    fun rejectsDegenerateTriangles() {
        val mesh = cube().copy(triangleIndices = intArrayOf(0, 1, 1))
        assertThrows(IllegalArgumentException::class.java) { mesh.validate(requireClosedSurface = false) }
    }
}
