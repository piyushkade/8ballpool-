package com.practice.pooloverlay

import android.graphics.Bitmap
import android.graphics.Rect
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import kotlin.math.hypot
import kotlin.math.roundToInt

class LiveAnalysisEngine {
    private val tableDetector = TableDetectionEngine()
    private val ballDetector = BallDetectionEngine()
    private val cueDetector = CueDirectionDetector()
    private val tracker = BallTrackingEngine()
    private val physics = PoolPhysicsEngine()
    private var lastBounds: Rect? = null
    private val openCvReady = OpenCVLoader.initLocal()
    val physicsConfig: PhysicsConfig get() = physics.config

    @Synchronized
    fun analyze(bitmap: Bitmap, capturedAtMillis: Long): FrameAnalysis {
        if (!openCvReady) return FrameAnalysis(null, emptyList(), null, null, "OpenCV native library failed to load.", capturedAtMillis)
        val scale = minOf(1.0, 960.0 / maxOf(bitmap.width, bitmap.height))
        val workBitmap = if (scale < 1.0) Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1),
            true
        ) else bitmap
        val rgba = Mat()
        try {
            Utils.bitmapToMat(workBitmap, rgba)
            val smallTable = tableDetector.detect(rgba) ?: run {
                tracker.clear()
                return FrameAnalysis(null, emptyList(), null, null, "Pool table not confidently detected.", capturedAtMillis)
            }
            val previous = lastBounds
            if (previous != null && (absRatio(previous.width(), smallTable.bounds.width()) > 0.08 ||
                    absRatio(previous.height(), smallTable.bounds.height()) > 0.08 ||
                    kotlin.math.abs(previous.left - smallTable.bounds.left) > smallTable.bounds.width() * 0.06 ||
                    kotlin.math.abs(previous.top - smallTable.bounds.top) > smallTable.bounds.height() * 0.06)) {
                tracker.clear()
            }
            lastBounds = Rect(smallTable.bounds)

            val observations = ballDetector.detect(rgba, smallTable)
            val tracked = tracker.update(observations, capturedAtMillis)
            val fullTable = scaleTable(smallTable, 1.0 / scale)
            val cue = tracked.filter { it.kind == BallKind.CUE }.maxByOrNull { it.confidence }
                ?: return FrameAnalysis(fullTable, tracked, null, null,
                    "Table found; cue ball is not confidently identified (${tracked.size} ball candidates).", capturedAtMillis)
            val movingSpeed = hypot(cue.velocity.x, cue.velocity.y / smallTable.aspectRatio)
            if (cue.ageFrames >= 2 && movingSpeed > 0.075) {
                return FrameAnalysis(fullTable, tracked, null, null, "Ball motion detected; waiting for the table to settle.", capturedAtMillis)
            }
            val others = tracked.filter { it.id != cue.id && it.confidence >= 0.25 }
            val aim = cueDetector.detect(rgba, smallTable, cue, others)
                ?: return FrameAnalysis(fullTable, tracked, null, null,
                    "Table and balls found; visible cue guide is not clear enough to calculate a shot.", capturedAtMillis)
            val physicsTable = PhysicsTable(
                aspectRatio = smallTable.aspectRatio,
                ballRadius = smallTable.ballRadiusPx / smallTable.bounds.width().coerceAtLeast(1),
                pockets = smallTable.pockets.map {
                    PhysicsPocket(it.id, it.center, it.captureRadius, it.confidence)
                },
                confidence = smallTable.confidence * if (smallTable.pockets.size >= 4) 1.0 else 0.72
            )
            val cuePhysics = trackedBall(cue)
            val objectPhysics = others.map(::trackedBall)
            val prediction = physics.predictShot(cuePhysics, objectPhysics, physicsTable, aim.direction, aim.confidence)
            val status = when {
                prediction == null -> "No reliable shot prediction; aim confidence is below threshold."
                prediction.objectBallId == null -> "Aim path has no detected ball intersection."
                else -> "${tracked.size} balls · aim ${(aim.confidence * 100).roundToInt()}% · prediction ${(prediction.confidence * 100).roundToInt()}% · ${prediction.warning}"
            }
            return FrameAnalysis(fullTable, tracked, aim, prediction, status, capturedAtMillis)
        } catch (error: Exception) {
            return FrameAnalysis(null, emptyList(), null, null,
                "Frame analysis error: ${error.message ?: error.javaClass.simpleName}", capturedAtMillis)
        } finally {
            rgba.release()
            if (workBitmap !== bitmap) workBitmap.recycle()
        }
    }

    private fun trackedBall(ball: TrackedBall) = PhysicsBall(
        id = ball.id,
        position = ball.position,
        radius = ball.radius,
        confidence = ball.confidence,
        kind = ball.kind
    )

    private fun scaleTable(table: TableGeometry, factor: Double): TableGeometry = TableGeometry(
        bounds = Rect(
            (table.bounds.left * factor).roundToInt(),
            (table.bounds.top * factor).roundToInt(),
            (table.bounds.right * factor).roundToInt(),
            (table.bounds.bottom * factor).roundToInt()
        ),
        ballRadiusPx = table.ballRadiusPx * factor,
        confidence = table.confidence,
        pockets = table.pockets
    )

    private fun absRatio(first: Int, second: Int): Double =
        kotlin.math.abs(first - second).toDouble() / maxOf(first, second, 1)
}
