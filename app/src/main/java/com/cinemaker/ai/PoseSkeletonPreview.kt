package com.cinemaker.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Diagnostic visualization of MediaPipe's 33 normalized pose landmarks.
 * This is a quality-inspection overlay only; it does not deform or animate pixels.
 */
@Composable
fun PoseSkeletonPreview(points: List<ActorPosePoint>, aspectRatio: Float) {
    val connections = listOf(
        11 to 12,
        11 to 13, 13 to 15,
        12 to 14, 14 to 16,
        11 to 23, 12 to 24, 23 to 24,
        23 to 25, 25 to 27,
        24 to 26, 26 to 28,
        27 to 29, 29 to 31,
        28 to 30, 30 to 32,
        0 to 1, 1 to 2, 2 to 3, 3 to 7,
        0 to 4, 4 to 5, 5 to 6, 6 to 8,
        9 to 10
    )

    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio.coerceIn(0.45f, 2.2f))
    ) {
        drawRect(Color(0xFF171922))
        val lineWidth = 3.dp.toPx()
        val pointRadius = 4.dp.toPx()

        connections.forEach { (fromIndex, toIndex) ->
            val from = points.getOrNull(fromIndex)
            val to = points.getOrNull(toIndex)
            if (from != null && to != null &&
                from.visibility >= 0.35f && to.visibility >= 0.35f
            ) {
                drawLine(
                    color = Color(0xFFE0B66D),
                    start = Offset(from.x * size.width, from.y * size.height),
                    end = Offset(to.x * size.width, to.y * size.height),
                    strokeWidth = lineWidth
                )
            }
        }

        points.forEach { point ->
            if (point.visibility >= 0.35f) {
                drawCircle(
                    color = Color(0xFFF7E4C0),
                    radius = pointRadius,
                    center = Offset(point.x * size.width, point.y * size.height)
                )
            }
        }
    }
}
