package com.cinemaker.ai

/**
 * Indexed, world-space triangle geometry for genuinely volumetric scene assets.
 *
 * Unlike a depth-relief image grid, this mesh has independent XYZ vertices and
 * explicit triangle topology. A closed manifold can represent front, side and
 * rear surfaces. Geometry must come from a reconstruction/model or authored asset;
 * this class deliberately does not fabricate unseen surfaces from one photograph.
 */
internal data class VolumetricMesh(
    val positions: FloatArray,
    val triangleIndices: IntArray,
    val uvs: FloatArray? = null
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = triangleIndices.size / 3

    fun validate(requireClosedSurface: Boolean = true) {
        require(positions.isNotEmpty() && positions.size % 3 == 0) {
            "Volumetric positions must contain complete XYZ vertices."
        }
        require(positions.all(Float::isFinite)) { "Volumetric positions contain non-finite values." }
        require(triangleIndices.isNotEmpty() && triangleIndices.size % 3 == 0) {
            "Volumetric geometry must contain indexed triangles."
        }
        require(triangleIndices.all { it in 0 until vertexCount }) {
            "Volumetric geometry contains an out-of-range vertex index."
        }
        require(uvs == null || (uvs.size == vertexCount * 2 && uvs.all(Float::isFinite))) {
            "UV coordinates must contain one finite pair per vertex."
        }

        val edgeCounts = HashMap<Long, Int>()
        val edgeOrientation = HashMap<Long, Int>()
        var signedVolumeTimesSix = 0.0
        for (triangle in 0 until triangleCount) {
            val offset = triangle * 3
            val a = triangleIndices[offset]
            val b = triangleIndices[offset + 1]
            val c = triangleIndices[offset + 2]
            require(a != b && b != c && c != a) { "Triangle $triangle repeats a vertex." }
            val ab = squaredDistance(a, b)
            val bc = squaredDistance(b, c)
            val ca = squaredDistance(c, a)
            val areaVectorX = (positions[b * 3 + 1] - positions[a * 3 + 1]) *
                (positions[c * 3 + 2] - positions[a * 3 + 2]) -
                (positions[b * 3 + 2] - positions[a * 3 + 2]) *
                (positions[c * 3 + 1] - positions[a * 3 + 1])
            val areaVectorY = (positions[b * 3 + 2] - positions[a * 3 + 2]) *
                (positions[c * 3] - positions[a * 3]) -
                (positions[b * 3] - positions[a * 3]) *
                (positions[c * 3 + 2] - positions[a * 3 + 2])
            val areaVectorZ = (positions[b * 3] - positions[a * 3]) *
                (positions[c * 3 + 1] - positions[a * 3 + 1]) -
                (positions[b * 3 + 1] - positions[a * 3 + 1]) *
                (positions[c * 3] - positions[a * 3])
            val areaSquared = areaVectorX * areaVectorX + areaVectorY * areaVectorY + areaVectorZ * areaVectorZ
            require(ab > 1e-12f && bc > 1e-12f && ca > 1e-12f && areaSquared > 1e-12f) {
                "Triangle $triangle is degenerate."
            }
            val ax = positions[a * 3].toDouble()
            val ay = positions[a * 3 + 1].toDouble()
            val az = positions[a * 3 + 2].toDouble()
            val bx = positions[b * 3].toDouble()
            val by = positions[b * 3 + 1].toDouble()
            val bz = positions[b * 3 + 2].toDouble()
            val cx = positions[c * 3].toDouble()
            val cy = positions[c * 3 + 1].toDouble()
            val cz = positions[c * 3 + 2].toDouble()
            signedVolumeTimesSix += ax * (by * cz - bz * cy) +
                ay * (bz * cx - bx * cz) + az * (bx * cy - by * cx)
            addEdge(edgeCounts, edgeOrientation, a, b)
            addEdge(edgeCounts, edgeOrientation, b, c)
            addEdge(edgeCounts, edgeOrientation, c, a)
        }
        if (requireClosedSurface) {
            require(edgeCounts.values.all { it == 2 }) {
                "Volumetric surface is not closed: every undirected edge must belong to exactly two triangles."
            }
            require(edgeOrientation.values.all { it == 0 }) {
                "Volumetric surface has inconsistent winding: shared edges must be traversed in opposite directions."
            }
            require(signedVolumeTimesSix > 1e-9) {
                "Volumetric surface must have non-zero volume and outward-facing triangle winding."
            }
        }
    }

    private fun squaredDistance(a: Int, b: Int): Float {
        val dx = positions[a * 3] - positions[b * 3]
        val dy = positions[a * 3 + 1] - positions[b * 3 + 1]
        val dz = positions[a * 3 + 2] - positions[b * 3 + 2]
        return dx * dx + dy * dy + dz * dz
    }

    private fun addEdge(
        counts: MutableMap<Long, Int>,
        orientation: MutableMap<Long, Int>,
        from: Int,
        to: Int
    ) {
        val low = minOf(from, to)
        val high = maxOf(from, to)
        val key = (low.toLong() shl 32) or (high.toLong() and 0xffffffffL)
        counts[key] = (counts[key] ?: 0) + 1
        orientation[key] = (orientation[key] ?: 0) + if (from == low) 1 else -1
    }
}
