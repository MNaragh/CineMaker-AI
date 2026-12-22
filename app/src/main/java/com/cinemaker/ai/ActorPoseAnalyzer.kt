package com.cinemaker.ai

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker

data class ActorPosePoint(
    val x: Float,
    val y: Float,
    val z: Float,
    val visibility: Float
)

data class ActorPoseSummary(
    val points: List<ActorPosePoint>,
    val visiblePointCount: Int
)

/**
 * Offline single-image body pose extraction. This provides a measured joint map
 * for the later actor-motion rig; it does not animate or invent unseen body parts.
 */
class ActorPoseAnalyzer(context: Context) : AutoCloseable {
    private val landmarker = PoseLandmarker.createFromOptions(
        context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_lite.task")
                    .build()
            )
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(1)
            .build()
    )

    fun analyze(bitmap: Bitmap): ActorPoseSummary {
        require(!bitmap.isRecycled) { "تصویر سوژه معتبر نیست." }
        val result = landmarker.detect(BitmapImageBuilder(bitmap).build())
        val pose = result.landmarks().firstOrNull()
            ?: return ActorPoseSummary(emptyList(), 0)
        val points = pose.map { landmark ->
            val visibility = landmark.visibility().orElse(0f)
            ActorPosePoint(landmark.x(), landmark.y(), landmark.z(), visibility)
        }
        return ActorPoseSummary(points, points.count { it.visibility >= 0.5f })
    }

    override fun close() {
        landmarker.close()
    }
}
