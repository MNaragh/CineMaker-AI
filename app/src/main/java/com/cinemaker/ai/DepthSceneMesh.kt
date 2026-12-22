package com.cinemaker.ai

/**
 * CPU-side perspective scene mesh generated from a normalized monocular depth map.
 * Coordinates are camera-facing: X right, Y up, Z toward/away from the camera.
 * This is a geometric scene representation; metric scale and unseen surfaces still
 * require reconstruction/inference and are deliberately not fabricated here.
 */
internal data class DepthSceneMesh(
    val positions: FloatArray,
    val indices: IntArray,
    /** Top-left-origin UVs matching the source photo's bitmap coordinates. */
    val textureCoordinates: FloatArray,
    val columns: Int,
    val rows: Int
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = indices.size / 3
}

internal object DepthSceneMeshBuilder {
    fun build(
        depth: FloatArray,
        columns: Int,
        rows: Int,
        depthScale: Float = 0.65f,
        discontinuityThreshold: Float = 0.22f,
        sourceAspectRatio: Float = 9f / 16f,
        worldHeight: Float = 3.2f
    ): DepthSceneMesh {
        require(columns >= 2 && rows >= 2) { "Depth map must be at least 2x2." }
        require(depth.size == columns * rows) { "Depth map dimensions do not match its samples." }
        require(depthScale.isFinite() && depthScale >= 0f) { "Depth scale must be finite and non-negative." }
        require(discontinuityThreshold.isFinite() && discontinuityThreshold >= 0f) {
            "Depth discontinuity threshold must be finite and non-negative."
        }
        require(sourceAspectRatio.isFinite() && sourceAspectRatio > 0f) {
            "Source aspect ratio must be finite and positive."
        }
        require(worldHeight.isFinite() && worldHeight > 0f) {
            "World-space image height must be finite and positive."
        }
        require(depth.all { it.isFinite() }) { "Depth map contains non-finite samples." }

        val positions = FloatArray(columns * rows * 3)
        val textureCoordinates = FloatArray(columns * rows * 2)
        for (y in 0 until rows) for (x in 0 until columns) {
            val i = y * columns + x
            val normalizedDepth = depth[i].coerceIn(0f, 1f)
            val offset = i * 3
            // Keep the source image's physical proportions in the 3D plane.
            // Portrait images use a narrow X span; landscape images expand X.
            // worldHeight is the FULL image height, not its half-extent. Using it
            // directly as the coordinate radius doubled the scene and cropped portrait
            // subjects with the current 48-degree perspective camera.
            val halfHeight = worldHeight * 0.5f
            val halfWidth = if (sourceAspectRatio <= 1f) halfHeight * sourceAspectRatio else halfHeight
            val halfLandscapeHeight = if (sourceAspectRatio <= 1f) halfHeight else halfHeight / sourceAspectRatio
            positions[offset] = (x.toFloat() / (columns - 1) * 2f - 1f) * halfWidth
            positions[offset + 1] = (1f - y.toFloat() / (rows - 1) * 2f) * halfLandscapeHeight
            positions[offset + 2] = (normalizedDepth - 0.5f) * depthScale
            val uvOffset = i * 2
            textureCoordinates[uvOffset] = x.toFloat() / (columns - 1)
            textureCoordinates[uvOffset + 1] = y.toFloat() / (rows - 1)
        }

        val indices = ArrayList<Int>((columns - 1) * (rows - 1) * 6)
        for (y in 0 until rows - 1) for (x in 0 until columns - 1) {
            val a = y * columns + x
            val b = a + 1
            val c = a + columns
            val d = c + 1
            val minDepth = minOf(depth[a], depth[b], depth[c], depth[d])
            val maxDepth = maxOf(depth[a], depth[b], depth[c], depth[d])
            // Avoid stretching triangles across strong foreground/background edges.
            if (maxDepth - minDepth <= discontinuityThreshold) {
                indices.add(a); indices.add(c); indices.add(b)
                indices.add(b); indices.add(c); indices.add(d)
            }
        }
        return DepthSceneMesh(positions, indices.toIntArray(), textureCoordinates, columns, rows)
    }
}
