package com.practice.pooloverlay

import android.graphics.Rect
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Rect as CvRect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class BallDetectionEngine {
    fun detect(rgba: Mat, table: TableGeometry): List<DetectedBall> {
        val gray = Mat()
        val hsv = Mat()
        val circles = Mat()
        val kernelSize = (table.ballRadiusPx / 5.0).toInt().coerceAtLeast(3).let { if (it % 2 == 0) it + 1 else it }
        val inset = (table.ballRadiusPx * 0.85).toInt().coerceAtLeast(2)
        val roiLeft = (table.bounds.left + inset).coerceIn(0, rgba.cols() - 1)
        val roiTop = (table.bounds.top + inset).coerceIn(0, rgba.rows() - 1)
        val roiRight = (table.bounds.right - inset).coerceIn(roiLeft + 1, rgba.cols())
        val roiBottom = (table.bounds.bottom - inset).coerceIn(roiTop + 1, rgba.rows())
        val roiRect = CvRect(
            roiLeft,
            roiTop,
            roiRight - roiLeft,
            roiBottom - roiTop
        )
        val roi = rgba.submat(roiRect)
        try {
            Imgproc.cvtColor(roi, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.cvtColor(roi, hsv, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)
            Imgproc.GaussianBlur(gray, gray, Size(kernelSize.toDouble(), kernelSize.toDouble()), 1.4)
            val minRadius = (table.ballRadiusPx * 0.72).toInt().coerceAtLeast(3)
            val maxRadius = (table.ballRadiusPx * 1.35).toInt().coerceAtLeast(minRadius + 1)
            Imgproc.HoughCircles(
                gray, circles, Imgproc.HOUGH_GRADIENT, 1.15,
                table.ballRadiusPx * 1.65, 105.0, 24.0, minRadius, maxRadius
            )
            val result = mutableListOf<DetectedBall>()
            for (i in 0 until circles.cols()) {
                val values = circles.get(0, i) ?: continue
                if (values.size < 3) continue
                val localX = values[0]
                val localY = values[1]
                val radius = values[2]
                val globalX = localX + roiRect.x
                val globalY = localY + roiRect.y
                if (globalX < table.bounds.left + table.ballRadiusPx * 0.9 ||
                    globalX > table.bounds.right - table.ballRadiusPx * 0.9 ||
                    globalY < table.bounds.top + table.ballRadiusPx * 0.9 ||
                    globalY > table.bounds.bottom - table.ballRadiusPx * 0.9) continue
                if (radius / table.ballRadiusPx !in 0.72..1.35) continue
                val profile = inspectCircle(hsv, localX, localY, radius)
                if (profile == null || !BallCandidateRules.isPlausibleAppearance(
                        profile.validFraction, profile.clothFraction, profile.whiteFraction,
                        profile.blackFraction, profile.hueSamples.toDouble() / profile.totalSamples
                    )) continue
                if (result.any { (it.position.x * table.bounds.width() - (globalX - table.bounds.left)).let { dx ->
                        val dy = it.position.y * table.bounds.height() - (globalY - table.bounds.top)
                        kotlin.math.hypot(dx, dy) < maxOf(radius, it.radius * table.bounds.width()) * 1.35
                    } }) continue

                val identity = classify(profile)
                val circularityScore = (1.0 - kotlin.math.abs(radius - table.ballRadiusPx) / table.ballRadiusPx).coerceIn(0.0, 1.0)
                val appearanceScore = maxOf(profile.whiteFraction, profile.blackFraction,
                    profile.hueSamples.toDouble() / profile.totalSamples).coerceIn(0.0, 1.0)
                val confidence = (0.18 + 0.25 * profile.validFraction + 0.22 * (1.0 - profile.clothFraction) +
                    0.15 * circularityScore + 0.20 * appearanceScore).coerceIn(0.0, 0.96)
                result += DetectedBall(
                    position = Vec2((globalX - table.bounds.left) / table.bounds.width().coerceAtLeast(1),
                        (globalY - table.bounds.top) / table.bounds.height().coerceAtLeast(1)),
                    radius = radius / table.bounds.width().coerceAtLeast(1),
                    confidence = confidence,
                    kind = identity.first,
                    number = identity.second
                )
            }
            // Keep every ball-like candidate after geometric, appearance and duplicate rejection.
            // LiveAnalysisEngine rejects an overfull scene with an explicit reason instead of truncating it.
            return result.sortedByDescending { it.confidence }
        } finally {
            roi.release()
            gray.release()
            hsv.release()
            circles.release()
        }
    }

    private data class CircleProfile(
        val validFraction: Double,
        val clothFraction: Double,
        val whiteFraction: Double,
        val blackFraction: Double,
        val hueCounts: IntArray,
        val hueSamples: Int,
        val totalSamples: Int
    )

    private fun inspectCircle(hsv: Mat, cx: Double, cy: Double, radius: Double): CircleProfile? {
        val bins = IntArray(180)
        var total = 0
        var valid = 0
        var cloth = 0
        var white = 0
        var black = 0
        var hueSamples = 0
        val r = radius.toInt().coerceAtLeast(3)
        for (y in (cy - r).toInt()..(cy + r).toInt()) {
            for (x in (cx - r).toInt()..(cx + r).toInt()) {
                if (x !in 0 until hsv.cols() || y !in 0 until hsv.rows()) continue
                val dx = x - cx
                val dy = y - cy
                val dist = dx * dx + dy * dy
                if (dist > radius * radius) continue
                val sample = hsv.get(y, x) ?: continue
                if (sample.size < 3) continue
                val h = sample[0].toInt().coerceIn(0, 179)
                val s = sample[1]
                val v = sample[2]
                total++
                if (v > 48.0) valid++
                if (h in 28..102 && s > 55.0 && v > 45.0) cloth++
                if (s < 48.0 && v > 180.0) white++
                if (v < 65.0) black++
                if (s > 65.0 && v > 45.0) {
                    bins[h]++
                    hueSamples++
                }
            }
        }
        if (total == 0) return null
        return CircleProfile(
            validFraction = valid.toDouble() / total,
            clothFraction = cloth.toDouble() / total,
            whiteFraction = white.toDouble() / total,
            blackFraction = black.toDouble() / total,
            hueCounts = bins,
            hueSamples = hueSamples,
            totalSamples = total
        )
    }

    private fun classify(profile: CircleProfile): Pair<BallKind, Int?> {
        if (profile.whiteFraction >= 0.70 && profile.blackFraction < 0.08) return BallKind.CUE to null
        if (profile.blackFraction >= 0.58) return BallKind.EIGHT to 8
        if (profile.hueSamples < 6) return BallKind.UNKNOWN to null
        val hue = profile.hueCounts.indices.maxByOrNull { profile.hueCounts[it] } ?: return BallKind.UNKNOWN to null
        val colorNumber = when {
            hue in 18..38 -> 1
            hue in 92..132 -> 2
            hue <= 8 || hue >= 171 -> if (profile.whiteFraction > 0.34) 3 else 7
            hue in 132..170 -> 4
            hue in 9..17 -> 5
            hue in 39..91 -> 6
            else -> return BallKind.UNKNOWN to null
        }
        val stripe = profile.whiteFraction in 0.22..0.69
        val number = colorNumber + if (stripe) 8 else 0
        val kind = if (stripe) BallKind.STRIPED else BallKind.SOLID
        return kind to number
    }
}

internal object BallCandidateRules {
    fun isPlausibleAppearance(
        validFraction: Double,
        clothFraction: Double,
        whiteFraction: Double,
        blackFraction: Double,
        saturatedFraction: Double
    ): Boolean {
        if (validFraction < 0.68 || clothFraction > 0.34) return false
        return whiteFraction >= 0.24 || blackFraction >= 0.42 || saturatedFraction >= 0.22
    }

    fun isReliableFrameCount(count: Int): Boolean = count in 1..16
}
