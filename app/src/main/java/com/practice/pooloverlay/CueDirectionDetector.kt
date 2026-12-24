package com.practice.pooloverlay

import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.core.Rect as CvRect
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.sqrt

/** Uses a visible in-game white guide/cue segment. It does not infer an aim direction from ball layout. */
class CueDirectionDetector {
    fun detect(rgba: Mat, table: TableGeometry, cue: TrackedBall, others: List<TrackedBall>): AimEstimate? {
        if (others.isEmpty()) return null
        val hsv = Mat()
        val mask = Mat()
        val lines = Mat()
        val roi = rgba.submat(CvRect(table.bounds.left, table.bounds.top, table.bounds.width(), table.bounds.height()))
        val cueX = cue.position.x * table.bounds.width()
        val cueY = cue.position.y * table.bounds.height()
        val radius = table.ballRadiusPx
        try {
            Imgproc.cvtColor(roi, hsv, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)
            Core.inRange(hsv, Scalar(0.0, 0.0, 205.0), Scalar(179.0, 72.0, 255.0), mask)
            val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel)
            kernel.release()
            Imgproc.HoughLinesP(
                mask, lines, 1.0, Math.PI / 180.0,
                (radius * 1.7).toInt().coerceAtLeast(10),
                radius * 3.2, radius * 1.25
            )
            if (lines.empty()) return null

            data class Candidate(val direction: Vec2, val score: Double, val target: Int?)
            var best: Candidate? = null
            for (i in 0 until lines.rows()) {
                val line = lines.get(i, 0) ?: continue
                if (line.size < 4) continue
                val a = Vec2(line[0], line[1])
                val b = Vec2(line[2], line[3])
                val length = hypot(b.x - a.x, b.y - a.y)
                if (length < radius * 3.2 || length > table.bounds.width() * 0.92) continue
                val da = hypot(a.x - cueX, a.y - cueY)
                val db = hypot(b.x - cueX, b.y - cueY)
                val nearDistance = minOf(da, db)
                if (nearDistance > radius * 2.3) continue
                val far = if (da <= db) b else a
                val raw = (far - Vec2(cueX, cueY)).normalized() ?: continue
                for (sign in listOf(1.0, -1.0)) {
                    val screenDirection = raw * sign
                    val normalizedDirection = Vec2(
                        screenDirection.x / table.bounds.width().coerceAtLeast(1),
                        screenDirection.y / table.bounds.height().coerceAtLeast(1)
                    )
                    val aspect = table.aspectRatio
                    val worldDirection = AimDirectionCoordinates.toWorldUnit(normalizedDirection, aspect) ?: continue
                    val firstHit = others.asSequence().filter { it.confidence >= 0.45 }.mapNotNull { ball ->
                        val ballWorld = Vec2(ball.position.x, ball.position.y / aspect)
                        val cueWorld = Vec2(cue.position.x, cue.position.y / aspect)
                        val delta = ballWorld - cueWorld
                        val along = delta.dot(worldDirection)
                        if (along <= 0.0) null else {
                            val miss = (delta - worldDirection * along).length()
                            val allowed = cue.radius + ball.radius
                            if (miss > allowed) null else {
                                val travel = along - sqrt((allowed * allowed - miss * miss).coerceAtLeast(0.0))
                                Triple(ball, travel, (1.0 - miss / allowed).coerceIn(0.0, 1.0))
                            }
                        }
                    }.minByOrNull { it.second }
                    val lineQuality = (length / (table.bounds.width() * 0.34)).coerceIn(0.0, 1.0)
                    val originQuality = (1.0 - nearDistance / (radius * 2.3)).coerceIn(0.0, 1.0)
                    val alignment = firstHit?.third ?: 0.0
                    val score = (0.18 + 0.22 * lineQuality + 0.22 * originQuality + 0.38 * alignment)
                        .coerceIn(0.0, 0.92)
                    if (best == null || score > best!!.score) best = Candidate(worldDirection, score, firstHit?.first?.id)
                }
            }
            val chosen = best ?: return null
            if (chosen.target == null || chosen.score < 0.33) return null
            return AimEstimate(
                chosen.direction,
                chosen.score,
                "unit table-world guide aligned to first ball ${chosen.target}",
                chosen.target
            )
        } finally {
            roi.release()
            hsv.release()
            mask.release()
            lines.release()
        }
    }
}
