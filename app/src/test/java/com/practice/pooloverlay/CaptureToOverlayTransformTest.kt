package com.practice.pooloverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureToOverlayTransformTest {
    @Test fun convertsTheRecordedTinyTableNormalizedAimIntoAUnitPhysicsDirection() {
        // Recorded frame 1213: direction was normalized independently by the 1774x919 table axes.
        val aspectRatio = 1774.0 / 919.0
        val oldDirection = Vec2(-0.00121135, -0.00214743)

        val world = AimDirectionCoordinates.toWorldUnit(oldDirection, aspectRatio)!!
        val roundTrip = AimDirectionCoordinates.toTableNormalized(world, aspectRatio)!!

        assertEquals(1.0, world.length(), 1e-9)
        assertEquals(oldDirection.x / oldDirection.y, roundTrip.x / roundTrip.y, 1e-9)
    }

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

    @Test fun mapsLandscapeFrameWithTheRecordedOneHundredTwentyPixelOverlayOriginOnce() {
        val transform = CaptureToOverlayTransform(
            sourceWidth = 2800,
            sourceHeight = 1260,
            displayWidth = 2800,
            displayHeight = 1260,
            overlayOriginX = 120,
            overlayOriginY = 0
        )
        assertEquals(Vec2(1280.0, 630.0), transform.map(Vec2(1400.0, 630.0)))
    }

    @Test fun ballCandidateRulesRejectTheRecordedFortySixToEightyThreeBallFrames() {
        for (count in listOf(42, 46, 50, 73, 83)) {
            assertFalse("$count candidates must invalidate the frame", BallCandidateRules.isReliableFrameCount(count))
        }
        assertTrue(BallCandidateRules.isReliableFrameCount(16))
    }

    @Test fun ballAppearanceRulesRejectTableClothAndAcceptBallColorFamilies() {
        assertFalse(BallCandidateRules.isPlausibleAppearance(0.95, 0.80, 0.02, 0.01, 0.12))
        assertTrue(BallCandidateRules.isPlausibleAppearance(0.93, 0.05, 0.80, 0.02, 0.10))
        assertTrue(BallCandidateRules.isPlausibleAppearance(0.90, 0.07, 0.08, 0.65, 0.16))
        assertTrue(BallCandidateRules.isPlausibleAppearance(0.90, 0.08, 0.12, 0.06, 0.68))
    }
}
