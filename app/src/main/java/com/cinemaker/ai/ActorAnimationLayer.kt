package com.cinemaker.ai

import android.graphics.Bitmap
import android.graphics.Rect

/**
 * Cropped transparent actor layer plus a pose rig expressed in the same crop space.
 * This enables per-frame 2D mesh warping over a separately rendered environment.
 */
data class ActorAnimationLayer(
    val bitmap: Bitmap,
    val rig: ActorRigModel,
    val constraints: ActorMotionConstraints
) {
    companion object {
        fun create(
            transparentCutout: Bitmap,
            sourceRig: ActorRigModel
        ): ActorAnimationLayer? {
            if (transparentCutout.isRecycled || transparentCutout.width < 32 || transparentCutout.height < 32) return null
            val pixels = IntArray(transparentCutout.width * transparentCutout.height)
            transparentCutout.getPixels(pixels, 0, transparentCutout.width, 0, 0, transparentCutout.width, transparentCutout.height)
            var left = transparentCutout.width
            var top = transparentCutout.height
            var right = -1
            var bottom = -1
            for (y in 0 until transparentCutout.height) {
                for (x in 0 until transparentCutout.width) {
                    if ((pixels[y * transparentCutout.width + x] ushr 24) > 24) {
                        left = minOf(left, x)
                        top = minOf(top, y)
                        right = maxOf(right, x)
                        bottom = maxOf(bottom, y)
                    }
                }
            }
            if (right <= left || bottom <= top) return null

            val cropRect = Rect(left, top, right + 1, bottom + 1)
            val cropped = Bitmap.createBitmap(transparentCutout, cropRect.left, cropRect.top, cropRect.width(), cropRect.height())
            val transformedPoints = sourceRig.joints.map { joint ->
                ActorPosePoint(
                    x = (joint.x * transparentCutout.width - cropRect.left) / cropRect.width().toFloat(),
                    y = (joint.y * transparentCutout.height - cropRect.top) / cropRect.height().toFloat(),
                    z = joint.depth,
                    visibility = joint.confidence
                )
            }
            val cropRig = ActorRigModel.from(
                ActorPoseSummary(
                    points = transformedPoints,
                    visiblePointCount = transformedPoints.count { it.visibility >= 0.5f }
                )
            )
            return ActorAnimationLayer(cropped, cropRig, ActorMotionConstraints.from(cropRig))
        }
    }
}
