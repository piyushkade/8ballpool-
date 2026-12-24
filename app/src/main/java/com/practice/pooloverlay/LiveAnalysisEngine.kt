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
    private val centralDialogDetector = CentralDialogDetector()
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

            val fullTable = scaleTable(smallTable, 1.0 / scale)
            if (centralDialogDetector.isObscured(rgba, smallTable)) {
                tracker.clear()
                return FrameAnalysis(
                    fullTable, emptyList(), null, null,
                    "Central game dialog/menu obscures the table; shot analysis suppressed.",
                    capturedAtMillis
                )
            }
            val observations = ballDetector.detect(rgba, smallTable)
            if (observations.size > MAX_PHYSICAL_BALLS) {
                tracker.clear()
                return FrameAnalysis(
                    fullTable, emptyList(), null, null,
                    "Ball scene rejected: ${observations.size} ball-like candidates exceed the 16-ball table limit. Possible false circles or game UI/dialog; prediction disabled.",
                    capturedAtMillis, detectedCandidateCount = observations.size
                )
            }
            val tracked = tracker.update(observations, capturedAtMillis)
            val cue = tracked.filter { it.kind == BallKind.CUE }.maxByOrNull { it.confidence }
                ?: return FrameAnalysis(fullTable, tracked, null, null,
                    "Table found; cue ball is not confidently identified (${observations.size} ball candidates passed validation).", capturedAtMillis,
                    detectedCandidateCount = observations.size)
            val movingSpeed = hypot(cue.velocity.x, cue.velocity.y / smallTable.aspectRatio)
            if (cue.ageFrames >= 2 && movingSpeed > 0.075) {
                return FrameAnalysis(fullTable, tracked, null, null, "Ball motion detected; waiting for the table to settle.", capturedAtMillis,
                    detectedCandidateCount = observations.size)
            }
            val others = tracked.filter { it.id != cue.id && it.confidence >= 0.45 }
            val aim = cueDetector.detect(rgba, smallTable, cue, others)
                ?: return FrameAnalysis(fullTable, tracked, null, null,
                    "Table and balls found; a valid unit-length cue direction and first target intersection were not detected.", capturedAtMillis,
                    detectedCandidateCount = observations.size)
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
            val prediction = physics.predictShot(
                cuePhysics, objectPhysics, physicsTable, aim.direction, aim.confidence,
                expectedTargetId = aim.targetBallId,
                // No real power-bar reading or measured speed calibration is available yet.
                initialSpeedWidthsPerSecond = null
            )
            val status = when {
                prediction == null -> "No reliable shot prediction; direction magnitude or aim confidence failed validation."
                prediction.objectBallId == null -> prediction.warning ?: "No valid target collision was found."
                else -> "${tracked.size} balls · aim ${(aim.confidence * 100).roundToInt()}% · POWER NOT DETECTED · ${prediction.warning}"
            }
            return FrameAnalysis(fullTable, tracked, aim, prediction, status, capturedAtMillis,
                detectedCandidateCount = observations.size)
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

    companion object {
        private const val MAX_PHYSICAL_BALLS = 16
    }
}
