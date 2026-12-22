package com.cinemaker.ai

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Builds a smooth destination mesh for a segmented actor cutout.
 *
 * The mesh follows confidence-weighted landmark displacement from the measured
 * rest pose to a planned pose. It is designed for Canvas.drawBitmapMesh and is
 * intentionally conservative: weak landmarks have little influence and every
 * vertex displacement is capped. The caller must render the cutout over a
 * separate clean environment; this class does not inpaint the original photo.
 */
object ActorMeshDeformer {
    data class Settings(
        val columns: Int = 32,
        val rows: Int = 32,
        val influenceRadius: Float = 0.14f,
        val maxDisplacement: Float = 0.075f,
        val confidenceFloor: Float = 0.55f
    ) {
        init {
            require(columns in 4..96 && rows in 4..96)
            require(influenceRadius in 0.04f..0.5f)
            require(maxDisplacement in 0.005f..0.15f)
            require(confidenceFloor in 0f..1f)
        }
    }

    /**
     * Returns interleaved destination x/y coordinates in source-bitmap pixels.
     * [rest] and [target] must use the same normalized image coordinate space.
     */
    fun buildVertices(
        sourceWidth: Int,
        sourceHeight: Int,
        rest: List<ActorRigJoint>,
        target: List<ActorRigJoint>,
        settings: Settings = Settings(),
        output: FloatArray? = null
    ): FloatArray {
        require(sourceWidth > 0 && sourceHeight > 0)
        require(rest.size == target.size)
        require(rest.isNotEmpty())

        val meshWidth = settings.columns + 1
        val meshHeight = settings.rows + 1
        val requiredSize = meshWidth * meshHeight * 2
        val vertices = output?.takeIf { it.size == requiredSize } ?: FloatArray(requiredSize)
        val sigma2 = settings.influenceRadius * settings.influenceRadius
        val maxShift = settings.maxDisplacement

        for (row in 0..settings.rows) {
            val y = row.toFloat() / settings.rows
            for (column in 0..settings.columns) {
                val x = column.toFloat() / settings.columns
                var weightedDx = 0f
                var weightedDy = 0f
                var totalWeight = 0f

                for (index in rest.indices) {
                    val from = rest[index]
                    val to = target[index]
                    val confidence = min(from.confidence, to.confidence)
                    if (confidence < settings.confidenceFloor) continue

                    val dx = to.x - from.x
                    val dy = to.y - from.y
                    val distance2 = (x - from.x) * (x - from.x) +
                        (y - from.y) * (y - from.y)
                    val gaussian = exp((-distance2 / (2f * sigma2)).toDouble()).toFloat()
                    val weight = gaussian * confidence.coerceIn(0f, 1f)
                    weightedDx += dx * weight
                    weightedDy += dy * weight
                    totalWeight += weight
                }

                // Normalize influence so nearby joints blend smoothly rather than
                // accumulating excessive displacement where several joints overlap.
                val influence = (totalWeight / (totalWeight + 0.35f)).coerceIn(0f, 1f)
                var dx = if (totalWeight > 1e-5f) weightedDx / totalWeight * influence else 0f
                var dy = if (totalWeight > 1e-5f) weightedDy / totalWeight * influence else 0f
                val magnitude = sqrt(dx * dx + dy * dy)
                if (magnitude > maxShift) {
                    val scale = maxShift / magnitude
                    dx *= scale
                    dy *= scale
                }

                val offset = (row * meshWidth + column) * 2
                vertices[offset] = (x + dx).coerceIn(-0.08f, 1.08f) * sourceWidth
                vertices[offset + 1] = (y + dy).coerceIn(-0.08f, 1.08f) * sourceHeight
            }
        }
        return vertices
    }

    /** Number of vertices expected by Android Canvas.drawBitmapMesh. */
    fun vertexCount(settings: Settings = Settings()): Int =
        (settings.columns + 1) * (settings.rows + 1)
}
