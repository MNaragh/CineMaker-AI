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
) {
    // Core joints needed before attempting a full-body motion rig.
    private val bodyJoints = listOf(11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28)
    val fullBodyVisibleCount: Int
        get() = bodyJoints.count { points.getOrNull(it)?.visibility?.let { score -> score >= 0.5f } == true }

    val isFullBodyUsable: Boolean
        get() {
            val required = listOf(11, 12, 23, 24, 27, 28)
            val anchorsVisible = required.all {
                points.getOrNull(it)?.visibility?.let { score -> score >= 0.5f } == true
            }
            return anchorsVisible && fullBodyVisibleCount >= 9
        }
}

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
