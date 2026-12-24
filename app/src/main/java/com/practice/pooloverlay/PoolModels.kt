package com.practice.pooloverlay

import android.graphics.Rect

data class Vec2(val x: Double, val y: Double) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2) = Vec2(x - other.x, y - other.y)
    operator fun times(scale: Double) = Vec2(x * scale, y * scale)
    fun dot(other: Vec2) = x * other.x + y * other.y
    fun length() = kotlin.math.sqrt(x * x + y * y)
    fun normalized(): Vec2? = length().takeIf { it > 1e-9 }?.let { this * (1.0 / it) }
}

data class TablePocket(val id: Int, val center: Vec2, val captureRadius: Double, val confidence: Double)

data class TableGeometry(
    val bounds: Rect,
    val ballRadiusPx: Double,
    val confidence: Double,
    val pockets: List<TablePocket>
) {
    val aspectRatio: Double get() = bounds.width().toDouble() / bounds.height().coerceAtLeast(1)
    fun normalizeScreen(x: Double, y: Double) = Vec2(
        ((x - bounds.left) / bounds.width().coerceAtLeast(1)).coerceIn(0.0, 1.0),
        ((y - bounds.top) / bounds.height().coerceAtLeast(1)).coerceIn(0.0, 1.0)
    )
    fun toScreen(point: Vec2) = Vec2(
        bounds.left + point.x * bounds.width(),
        bounds.top + point.y * bounds.height()
    )
}

enum class BallKind { CUE, SOLID, STRIPED, EIGHT, UNKNOWN }

data class DetectedBall(
    val position: Vec2,
    val radius: Double,
    val confidence: Double,
    val kind: BallKind,
    val number: Int? = null
)

data class TrackedBall(
    val id: Int,
    val position: Vec2,
    val radius: Double,
    val confidence: Double,
    val kind: BallKind,
    val number: Int?,
    val velocity: Vec2,
    val ageFrames: Int
)

data class AimEstimate(
    val direction: Vec2,
    val confidence: Double,
    val source: String,
    val targetBallId: Int? = null
)

data class ShotPowerEstimate(
    val percentage: Double,
    val confidence: Double,
    val initialSpeedWidthsPerSecond: Double,
    val calibrationId: String
) {
    init {
        require(percentage in 0.0..100.0)
        require(confidence in 0.0..1.0)
        require(initialSpeedWidthsPerSecond > 0.0 && initialSpeedWidthsPerSecond.isFinite())
        require(calibrationId.isNotBlank())
    }
}

data class TrajectoryPath(
    val points: List<Vec2>,
    val cushionContacts: List<Vec2> = emptyList(),
    val pocketId: Int? = null,
    val blockedByBallId: Int? = null
)

data class ShotPrediction(
    val cueInitialPath: TrajectoryPath,
    val objectBallId: Int?,
    val objectPath: TrajectoryPath?,
    val cueAfterPath: TrajectoryPath?,
    val collisionPoint: Vec2?,
    val ghostBallPoint: Vec2?,
    val confidence: Double,
    val cutAngleDegrees: Double?,
    val warning: String?
)

data class FrameAnalysis(
    val table: TableGeometry?,
    val balls: List<TrackedBall>,
    val aim: AimEstimate?,
    val prediction: ShotPrediction?,
    val status: String,
    val capturedAtMillis: Long,
    val detectedCandidateCount: Int = balls.size,
    val power: ShotPowerEstimate? = null
)

data class PathRenderReport(
    val inputPointCount: Int,
    val canvasCallMade: Boolean,
    val visiblePointCount: Int
)

data class OverlayRenderReport(
    val capturedAtMillis: Long,
    val tableAvailable: Boolean,
    val cueBallId: Int?,
    val aimMagnitude: Double?,
    val targetBallId: Int?,
    val cueInitial: PathRenderReport,
    val objectBall: PathRenderReport,
    val cueAfter: PathRenderReport,
    val testLine: PathRenderReport,
    val testLineEnabled: Boolean,
    val powerPercentage: Double?,
    val powerConfidence: Double?,
    val powerSpeedWidthsPerSecond: Double?,
    val message: String
)
