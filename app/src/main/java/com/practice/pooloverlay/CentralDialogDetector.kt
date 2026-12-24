package com.practice.pooloverlay

import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/** Finds a large dark obstruction centered over the table, such as a result or pause dialog. */
class CentralDialogDetector {
    fun isObscured(rgba: Mat, table: TableGeometry): Boolean {
        val width = table.bounds.width()
        val height = table.bounds.height()
        if (width < 16 || height < 16) return false
        val insetX = (width * 0.14).toInt()
        val insetY = (height * 0.19).toInt()
        val left = (table.bounds.left + insetX).coerceIn(0, rgba.cols() - 1)
        val top = (table.bounds.top + insetY).coerceIn(0, rgba.rows() - 1)
        val right = (table.bounds.right - insetX).coerceIn(left + 1, rgba.cols())
        val bottom = (table.bounds.bottom - insetY).coerceIn(top + 1, rgba.rows())
        val region = rgba.submat(org.opencv.core.Rect(left, top, right - left, bottom - top))
        val gray = Mat()
        val dark = Mat()
        try {
            Imgproc.cvtColor(region, gray, Imgproc.COLOR_RGBA2GRAY)
            Core.inRange(gray, Scalar(0.0), Scalar(DARK_PIXEL_MAX), dark)
            val fraction = Core.countNonZero(dark).toDouble() / (dark.rows().toLong() * dark.cols()).coerceAtLeast(1L)
            return CentralDialogRules.shouldSuppress(fraction)
        } finally {
            region.release()
            gray.release()
            dark.release()
        }
    }

    companion object {
        private const val DARK_PIXEL_MAX = 55.0
    }
}

internal object CentralDialogRules {
    private const val MIN_CENTRAL_DARK_FRACTION = 0.62

    fun shouldSuppress(darkFraction: Double): Boolean =
        darkFraction.isFinite() && darkFraction in MIN_CENTRAL_DARK_FRACTION..1.0
}
