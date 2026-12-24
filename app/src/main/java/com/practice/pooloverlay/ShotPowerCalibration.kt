package com.practice.pooloverlay

data class ShotPowerCalibrationPoint(
    val percentage: Double,
    val observedInitialSpeedWidthsPerSecond: Double
)

/** Piecewise-linear mapping from observed HUD percentage to speed, fitted only from measured shots. */
class ShotPowerCalibration(points: List<ShotPowerCalibrationPoint>) {
    private val points = points.sortedBy { it.percentage }

    init {
        require(this.points.size >= 2) { "At least two observed power/speed samples are required." }
        require(this.points.all {
            it.percentage in 0.0..100.0 && it.observedInitialSpeedWidthsPerSecond > 0.0 &&
                it.observedInitialSpeedWidthsPerSecond.isFinite()
        })
        require(this.points.zipWithNext().all { (a, b) -> a.percentage < b.percentage }) {
            "Calibration power percentages must be unique."
        }
    }

    fun speedFor(percentage: Double): Double? {
        if (!percentage.isFinite() || percentage !in points.first().percentage..points.last().percentage) return null
        val (low, high) = points.zipWithNext().firstOrNull { (a, b) -> percentage in a.percentage..b.percentage }
            ?: return null
        val fraction = (percentage - low.percentage) / (high.percentage - low.percentage)
        return low.observedInitialSpeedWidthsPerSecond +
            (high.observedInitialSpeedWidthsPerSecond - low.observedInitialSpeedWidthsPerSecond) * fraction
    }
}
