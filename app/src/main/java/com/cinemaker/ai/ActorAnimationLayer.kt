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
            val cropView = Bitmap.createBitmap(transparentCutout, cropRect.left, cropRect.top, cropRect.width(), cropRect.height())
            // Android may return the original bitmap for a full-bounds crop.
            // Keep an independently owned copy because the caller recycles its input.
            val cropped = if (cropView === transparentCutout) {
                cropView.copy(Bitmap.Config.ARGB_8888, true)
                    ?: throw IllegalStateException("کپی مستقل لایه سوژه ساخته نشد.")
            } else cropView
            val transformedPoints = sourceRig.joints.map { joint ->
                val x = (joint.x * transparentCutout.width - cropRect.left) / cropRect.width().toFloat()
                val y = (joint.y * transparentCutout.height - cropRect.top) / cropRect.height().toFloat()
                val insideCrop = x in 0f..1f && y in 0f..1f
                ActorPosePoint(
                    x = x,
                    y = y,
                    z = joint.depth,
                    visibility = if (insideCrop) joint.confidence else 0f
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
