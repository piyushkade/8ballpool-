package com.practice.pooloverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BallTrackingEngineTest {
    @Test fun positionsRemainTrackedAcrossSmallFrameChanges() {
        val tracker = BallTrackingEngine()
        val first = tracker.update(listOf(DetectedBall(Vec2(0.2, 0.4), 0.02, 0.9, BallKind.CUE)), 1000L)
        val second = tracker.update(listOf(DetectedBall(Vec2(0.205, 0.4), 0.02, 0.88, BallKind.CUE)), 1100L)
        assertEquals(first.single().id, second.single().id)
        assertTrue(second.single().velocity.x > 0.0)
    }

    @Test fun newBallsGetDifferentTrackIdsInOneFrame() {
        val tracker = BallTrackingEngine()
        val result = tracker.update(
            listOf(
                DetectedBall(Vec2(0.2, 0.4), 0.02, 0.9, BallKind.CUE),
                DetectedBall(Vec2(0.5, 0.4), 0.02, 0.8, BallKind.SOLID)
            ), 1000L
        )
        assertEquals(2, result.map { it.id }.distinct().size)
        assertNotEquals(result[0].id, result[1].id)
    }

    @Test fun staleTracksAreDroppedAfterMissLimit() {
        val tracker = BallTrackingEngine(maxMissedFrames = 2)
        tracker.update(listOf(DetectedBall(Vec2(0.2, 0.4), 0.02, 0.9, BallKind.CUE)), 1000L)
        tracker.update(emptyList(), 1100L)
        tracker.update(emptyList(), 1200L)
        val result = tracker.update(emptyList(), 1300L)
        assertTrue(result.isEmpty())
    }

    @Test fun missedObservationIsNotReportedAsACurrentBall() {
        val tracker = BallTrackingEngine()
        val first = tracker.update(listOf(DetectedBall(Vec2(0.2, 0.4), 0.02, 0.9, BallKind.CUE)), 1000L)
        val missing = tracker.update(emptyList(), 1180L)
        val reacquired = tracker.update(listOf(DetectedBall(Vec2(0.205, 0.4), 0.02, 0.9, BallKind.CUE)), 1360L)

        assertEquals(1, first.size)
        assertTrue(missing.isEmpty())
        assertEquals(first.single().id, reacquired.single().id)
    }
}
