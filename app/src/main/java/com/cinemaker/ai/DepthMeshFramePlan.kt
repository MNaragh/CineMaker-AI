package com.cinemaker.ai

import android.graphics.Bitmap

/**
 * Validated per-scene input for the EGL depth-mesh renderer.
 * Converts the estimator's grayscale relative-depth bitmap into normalized samples
 * and binds one deterministic world-space camera pose to an export frame.
 */
internal data class DepthMeshFramePlan(
    val mesh: DepthSceneMesh,
    val cameraPose: CameraPose
) {
    companion object {
        fun create(
            depthBitmap: Bitmap,
            columns: Int,
            rows: Int,
            cameraPath: CameraPath,
            progress: Float,
            depthScale: Float = 0.65f,
            discontinuityThreshold: Float = 0.22f,
            sourceAspectRatio: Float = 9f / 16f,
            worldHeight: Float = 3.2f
        ): DepthMeshFramePlan {
            require(!depthBitmap.isRecycled && depthBitmap.width >= 2 && depthBitmap.height >= 2) {
                "Depth bitmap is unavailable or too small."
            }
            require(progress.isFinite()) { "Frame progress must be finite." }
            require(columns >= 2 && rows >= 2) { "Mesh dimensions must be at least 2x2." }
            val pixels = IntArray(depthBitmap.width * depthBitmap.height)
            depthBitmap.getPixels(
                pixels, 0, depthBitmap.width, 0, 0, depthBitmap.width, depthBitmap.height
            )
            val samples = FloatArray(columns * rows)
            for (row in 0 until rows) {
                val sourceY = (row.toLong() * (depthBitmap.height - 1) / (rows - 1)).toInt()
                for (column in 0 until columns) {
                    val sourceX = (column.toLong() * (depthBitmap.width - 1) / (columns - 1)).toInt()
                    val color = pixels[sourceY * depthBitmap.width + sourceX]
                    samples[row * columns + column] = ((color ushr 24) and 0xFF) / 255f
                }
            }
            return DepthMeshFramePlan(
                mesh = DepthSceneMeshBuilder.build(
                    samples, columns, rows, depthScale, discontinuityThreshold, sourceAspectRatio, worldHeight
                ),
                cameraPose = try { CameraTrajectory.sample(cameraPath, progress) } catch (failure: Throwable) {
                    throw CineMakerActionException(
                        CineMakerErrorCode.forCameraPath(cameraPath),
                        "Camera path " + cameraPath.name + " failed: " +
                            (failure.message ?: failure.javaClass.simpleName),
                        failure
                    )
                }
            )
        }
    }
}
