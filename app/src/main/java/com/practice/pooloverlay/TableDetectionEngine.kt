package com.practice.pooloverlay

import android.graphics.Rect
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs

class TableDetectionEngine(private val pocketDetector: PocketDetectionEngine = PocketDetectionEngine()) {
    fun detect(rgba: Mat): TableGeometry? {
        if (rgba.empty()) return null
        val hsv = Mat()
        val mask = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0))
        val hierarchy = Mat()
        val contours = mutableListOf<MatOfPoint>()
        try {
            Imgproc.cvtColor(rgba, hsv, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(hsv, hsv, Imgproc.COLOR_RGB2HSV)
            Core.inRange(hsv, Scalar(28.0, 38.0, 28.0), Scalar(102.0, 255.0, 255.0), mask)
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_OPEN, kernel)
            Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

            val frameArea = rgba.rows().toDouble() * rgba.cols()
            val candidates = contours.mapNotNull { contour ->
                val area = Imgproc.contourArea(contour)
                val cvBounds = Imgproc.boundingRect(contour)
                val bounds = Rect(cvBounds.x, cvBounds.y, cvBounds.x + cvBounds.width, cvBounds.y + cvBounds.height)
                val ratio = cvBounds.width.toDouble() / cvBounds.height.coerceAtLeast(1)
                val coverage = area / frameArea
                if (coverage < 0.12 || cvBounds.width < rgba.cols() * 0.40 ||
                    cvBounds.height < rgba.rows() * 0.20 || ratio !in 1.30..2.55) return@mapNotNull null

                val contour2f = MatOfPoint2f(*contour.toArray())
                val approx = MatOfPoint2f()
                val perimeter = Imgproc.arcLength(contour2f, true)
                Imgproc.approxPolyDP(contour2f, approx, perimeter * 0.025, true)
                val polygon = approx.toArray()
                val rectangularity = (area / (cvBounds.width.toDouble() * cvBounds.height)).coerceIn(0.0, 1.0)
                val quadScore = if (polygon.size == 4) 1.0 else (1.0 - abs(polygon.size - 4) * 0.12).coerceIn(0.25, 0.85)
                contour2f.release()
                approx.release()
                val coverageScore = (coverage / 0.42).coerceIn(0.0, 1.0)
                val confidence = (0.32 * coverageScore + 0.42 * rectangularity + 0.26 * quadScore)
                    .coerceIn(0.0, 0.95)
                Triple(bounds, confidence, area)
            }
            val best = candidates.maxByOrNull { it.third } ?: return null
            val bounds = best.first
            val radius = bounds.width() / 56.0
            val pockets = pocketDetector.detect(rgba, bounds, radius)
            return TableGeometry(bounds, radius, best.second, pockets)
        } finally {
            contours.forEach { it.release() }
            hsv.release()
            mask.release()
            kernel.release()
            hierarchy.release()
        }
    }
}

class PocketDetectionEngine {
    fun detect(rgba: Mat, table: Rect, ballRadiusPx: Double): List<TablePocket> {
        val gray = Mat()
        try {
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            val expected = listOf(
                0.012 to 0.018, 0.5 to 0.012, 0.988 to 0.018,
                0.012 to 0.982, 0.5 to 0.988, 0.988 to 0.982
            )
            return expected.mapIndexedNotNull { id, (nx, ny) ->
                val cx = table.left + nx * table.width()
                val cy = table.top + ny * table.height()
                val sampleRadius = (ballRadiusPx * 1.8).toInt().coerceAtLeast(5)
                var samples = 0
                var dark = 0
                for (y in (cy - sampleRadius).toInt()..(cy + sampleRadius).toInt()) {
                    for (x in (cx - sampleRadius).toInt()..(cx + sampleRadius).toInt()) {
                        if (x !in 0 until gray.cols() || y !in 0 until gray.rows()) continue
                        val dx = x - cx
                        val dy = y - cy
                        if (dx * dx + dy * dy > sampleRadius * sampleRadius) continue
                        val value = gray.get(y, x)?.firstOrNull() ?: continue
                        samples++
                        if (value < 92.0) dark++
                    }
                }
                val darkFraction = if (samples == 0) 0.0 else dark.toDouble() / samples
                if (darkFraction < 0.13) null else TablePocket(
                    id = id,
                    center = Vec2(nx, ny),
                    captureRadius = ballRadiusPx * 1.35 / table.width().coerceAtLeast(1),
                    confidence = (0.30 + darkFraction * 0.65).coerceIn(0.0, 0.92)
                )
            }
        } finally {
            gray.release()
        }
    }
}
