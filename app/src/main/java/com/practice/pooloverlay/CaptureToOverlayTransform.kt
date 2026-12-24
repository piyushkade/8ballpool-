package com.practice.pooloverlay

/** Maps coordinates in the captured Image/crop into a WindowManager overlay view's canvas. */
data class CaptureToOverlayTransform(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val displayWidth: Int,
    val displayHeight: Int,
    val overlayOriginX: Int,
    val overlayOriginY: Int,
    val sourceOffsetX: Int = 0,
    val sourceOffsetY: Int = 0
) {
    init {
        require(sourceWidth > 0 && sourceHeight > 0)
        require(displayWidth > 0 && displayHeight > 0)
    }

    val scaleX: Double get() = displayWidth.toDouble() / sourceWidth
    val scaleY: Double get() = displayHeight.toDouble() / sourceHeight

    fun map(point: Vec2) = Vec2(
        (point.x + sourceOffsetX) * scaleX - overlayOriginX,
        (point.y + sourceOffsetY) * scaleY - overlayOriginY
    )

    fun mapRadiusX(radius: Double) = radius * scaleX
    fun mapRadiusY(radius: Double) = radius * scaleY
}
