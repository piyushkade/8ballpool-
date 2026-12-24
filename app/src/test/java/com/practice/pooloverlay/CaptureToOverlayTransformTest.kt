package com.practice.pooloverlay

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureToOverlayTransformTest {
    @Test fun mapsCapturePixelsIntoScaledOverlayCoordinatesAndInsets() {
        val transform = CaptureToOverlayTransform(
            sourceWidth = 2160,
            sourceHeight = 4800,
            displayWidth = 1080,
            displayHeight = 2400,
            overlayOriginX = 0,
            overlayOriginY = 24
        )

        assertEquals(Vec2(530.0, 576.0), transform.map(Vec2(1060.0, 1200.0)))
        assertEquals(5.0, transform.mapRadiusX(10.0), 1e-9)
        assertEquals(5.0, transform.mapRadiusY(10.0), 1e-9)
    }

    @Test fun mapsCroppedFrameThroughItsSourceOffset() {
        val transform = CaptureToOverlayTransform(
            sourceWidth = 1200,
            sourceHeight = 2400,
            displayWidth = 1200,
            displayHeight = 2400,
            overlayOriginX = 12,
            overlayOriginY = 30,
            sourceOffsetX = 40,
            sourceOffsetY = 90
        )

        assertEquals(Vec2(148.0, 260.0), transform.map(Vec2(120.0, 200.0)))
    }
}
