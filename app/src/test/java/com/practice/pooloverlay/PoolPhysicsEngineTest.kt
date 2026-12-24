package com.practice.pooloverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoolPhysicsEngineTest {
    private fun table(maxBounces: Int = 3, pockets: List<PhysicsPocket> = emptyList()) = PhysicsTable(
        aspectRatio = 2.0,
        ballRadius = 0.02,
        pockets = pockets,
        confidence = 0.95
    )

    @Test fun ghostBallSitsTwoRadiiBehindTarget() {
        val ghost = PoolPhysicsEngine().ghostBallPosition(
            target = Vec2(0.5, 0.5), pocket = Vec2(0.9, 0.5), radius = 0.02, aspectRatio = 2.0
        )
        assertNotNull(ghost)
        assertEquals(0.46, ghost!!.x, 1e-6)
        assertEquals(0.5, ghost.y, 1e-6)
    }

    @Test fun equalMassCenterCollisionTransfersNormalVelocity() {
        val result = PoolPhysicsEngine().resolveCollision(Vec2(1.0, 0.0), Vec2(0.0, 0.0), Vec2(1.0, 0.0))
        assertEquals(0.04, result.first.x, 1e-6)
        assertEquals(0.96, result.second.x, 1e-6)
        assertEquals(1.0, result.first.x + result.second.x, 1e-6)
    }

    @Test fun separatingBallsReceiveNoImpulse() {
        val result = PoolPhysicsEngine().resolveCollision(Vec2(-1.0, 0.0), Vec2(0.0, 0.0), Vec2(1.0, 0.0))
        assertEquals(0.0, result.impulse, 1e-9)
        assertEquals(-1.0, result.first.x, 1e-9)
        assertEquals(0.0, result.second.x, 1e-9)
    }

    @Test fun directHitPredictsTargetAndCueSeparation() {
        val engine = PoolPhysicsEngine()
        val prediction = engine.predictShot(
            cueBall = PhysicsBall(1, Vec2(0.2, 0.5), 0.02, 0.95, BallKind.CUE),
            objectBalls = listOf(PhysicsBall(2, Vec2(0.45, 0.5), 0.02, 0.92, BallKind.SOLID)),
            table = table(pockets = listOf(PhysicsPocket(3, Vec2(0.98, 0.5), 0.045, 0.9))),
            aimDirection = Vec2(1.0, 0.0), aimConfidence = 0.9
        )
        assertNotNull(prediction)
        assertEquals(2, prediction!!.objectBallId)
        assertNull(prediction.cueAfterPath)
        assertEquals(3, prediction.objectPath?.pocketId)
        assertTrue(prediction.confidence < 1.0)
    }

    @Test fun cutHitProducesCueBallPostCollisionPath() {
        val prediction = PoolPhysicsEngine().predictShot(
            cueBall = PhysicsBall(1, Vec2(0.2, 0.5), 0.02, 0.9, BallKind.CUE),
            objectBalls = listOf(PhysicsBall(2, Vec2(0.42, 0.535), 0.02, 0.9, BallKind.SOLID)),
            table = table(), aimDirection = Vec2(1.0, 0.0), aimConfidence = 0.8
        )
        assertNotNull(prediction)
        assertNotNull(prediction!!.cueAfterPath)
        assertTrue(prediction.cutAngleDegrees!! > 0.0)
        assertTrue(prediction.objectPath!!.points.size >= 2)
    }

    @Test fun oneCushionLimitRecordsOneContact() {
        val engine = PoolPhysicsEngine(PhysicsConfig(maxCushionContacts = 1, rollingDeceleration = 0.05))
        val path = engine.simulateFreePath(Vec2(0.5, 0.5), Vec2(1.0, 0.0), 1.4, 0.02, table())
        assertEquals(1, path.cushionContacts.size)
        assertTrue(path.cushionContacts.single().x > 0.95)
    }

    @Test fun twoCushionLimitRecordsTwoContacts() {
        val engine = PoolPhysicsEngine(PhysicsConfig(maxCushionContacts = 2, rollingDeceleration = 0.01))
        val path = engine.simulateFreePath(Vec2(0.5, 0.5), Vec2(1.0, 0.8), 2.2, 0.02, table())
        assertEquals(2, path.cushionContacts.size)
    }

    @Test fun threeCushionLimitRecordsThreeContacts() {
        val engine = PoolPhysicsEngine(PhysicsConfig(maxCushionContacts = 3, rollingDeceleration = 0.01))
        val path = engine.simulateFreePath(Vec2(0.5, 0.5), Vec2(1.0, 0.8), 2.2, 0.02, table())
        assertEquals(3, path.cushionContacts.size)
    }

    @Test fun measuredPowerSpeedCalibrationChangesStoppingDistanceWithoutAssumingPercentEqualsSpeed() {
        val calibration = ShotPowerCalibration(
            listOf(
                ShotPowerCalibrationPoint(20.0, 0.35),
                ShotPowerCalibrationPoint(80.0, 0.70)
            )
        )
        val engine = PoolPhysicsEngine(PhysicsConfig(rollingDeceleration = 0.28))
        val lowSpeed = calibration.speedFor(20.0)!!
        val highSpeed = calibration.speedFor(80.0)!!
        val lowPath = engine.simulateFreePath(Vec2(0.06, 0.5), Vec2(1.0, 0.0), lowSpeed, 0.02, table())
        val highPath = engine.simulateFreePath(Vec2(0.06, 0.5), Vec2(1.0, 0.0), highSpeed, 0.02, table())
        val lowDistance = lowPath.points.last().x - 0.06
        val highDistance = highPath.points.last().x - 0.06

        assertTrue(highDistance > lowDistance * 3.5)
        assertTrue(highDistance < lowDistance * 4.5)
    }

    @Test fun verticalCushionContactIsConvertedBackToScreenCoordinatesOnce() {
        val engine = PoolPhysicsEngine(PhysicsConfig(
            maxCushionContacts = 1,
            rollingDeceleration = 0.01
        ))
        val path = engine.simulateFreePath(Vec2(0.5, 0.5), Vec2(0.0, 1.0), 1.4, 0.02, table())

        assertEquals(1, path.cushionContacts.size)
        assertEquals(0.96, path.cushionContacts.single().y, 1e-6)
    }

    @Test fun threeCushionPathAndContactsStayInsidePlayableBounds() {
        val radius = 0.02
        val aspect = 2.0
        val path = PoolPhysicsEngine(PhysicsConfig(
            maxCushionContacts = 3,
            rollingDeceleration = 0.01
        )).simulateFreePath(Vec2(0.5, 0.5), Vec2(1.0, 0.8), 2.2, radius, table())

        assertEquals(3, path.cushionContacts.size)
        for (point in path.points + path.cushionContacts) {
            assertTrue("x=${point.x}", point.x in radius - 1e-6..1.0 - radius + 1e-6)
            assertTrue("y=${point.y}", point.y in radius * aspect - 1e-6..1.0 - radius * aspect + 1e-6)
        }
        for (contact in path.cushionContacts) {
            val onVerticalCushion = kotlin.math.abs(contact.x - radius) < 1e-6 ||
                kotlin.math.abs(contact.x - (1.0 - radius)) < 1e-6
            val onHorizontalCushion = kotlin.math.abs(contact.y - radius * aspect) < 1e-6 ||
                kotlin.math.abs(contact.y - (1.0 - radius * aspect)) < 1e-6
            assertTrue("contact=$contact", onVerticalCushion || onHorizontalCushion)
        }
    }

    @Test fun pocketCaptureStopsBall() {
        val engine = PoolPhysicsEngine(PhysicsConfig(rollingDeceleration = 0.05))
        val path = engine.simulateFreePath(
            Vec2(0.70, 0.5), Vec2(1.0, 0.0), 1.4, 0.02,
            table(pockets = listOf(PhysicsPocket(4, Vec2(0.94, 0.5), 0.045, 0.9)))
        )
        assertEquals(4, path.pocketId)
    }

    @Test fun blockedPathReportsTheBlockingBall() {
        val engine = PoolPhysicsEngine(PhysicsConfig(rollingDeceleration = 0.05))
        val path = engine.simulateFreePath(
            Vec2(0.20, 0.5), Vec2(1.0, 0.0), 1.0, 0.02, table(),
            obstacles = listOf(PhysicsBall(12, Vec2(0.55, 0.5), 0.02))
        )
        assertEquals(12, path.blockedByBallId)
    }

    @Test fun lowConfidenceAimDoesNotProducePrediction() {
        val prediction = PoolPhysicsEngine().predictShot(
            PhysicsBall(1, Vec2(0.2, 0.5), 0.02),
            listOf(PhysicsBall(2, Vec2(0.5, 0.5), 0.02)),
            table(), Vec2(1.0, 0.0), aimConfidence = 0.2
        )
        assertNull(prediction)
    }

    @Test fun rejectsLoggedTablePixelDirectionAsAnUnnormalizedPhysicsVector() {
        val prediction = PoolPhysicsEngine().predictShot(
            PhysicsBall(1, Vec2(0.2, 0.5), 0.02),
            listOf(PhysicsBall(2, Vec2(0.5, 0.5), 0.02)),
            table(), Vec2(-0.00121135, -0.00214743), aimConfidence = 0.87
        )
        assertNull(prediction)
    }

    @Test fun unknownPowerKeepsOnlyCollisionGeometryAndDoesNotInventTravelDistance() {
        val prediction = PoolPhysicsEngine().predictShot(
            cueBall = PhysicsBall(1, Vec2(0.2, 0.5), 0.02, 0.9, BallKind.CUE),
            objectBalls = listOf(PhysicsBall(2, Vec2(0.5, 0.5), 0.02, 0.9, BallKind.SOLID)),
            table = table(), aimDirection = Vec2(1.0, 0.0), aimConfidence = 0.9,
            initialSpeedWidthsPerSecond = null
        )
        assertNotNull(prediction)
        assertEquals(2, prediction!!.cueInitialPath.points.size)
        assertNotNull(prediction.collisionPoint)
        assertNull(prediction.objectPath)
        assertNull(prediction.cueAfterPath)
        assertTrue(prediction.warning!!.contains("POWER NOT DETECTED"))
    }

    @Test fun physicsRejectsASelectedTargetShadowedByANearerBallInsteadOfSwitching() {
        val prediction = PoolPhysicsEngine().predictShot(
            cueBall = PhysicsBall(1, Vec2(0.2, 0.5), 0.02, 0.9, BallKind.CUE),
            objectBalls = listOf(
                PhysicsBall(77, Vec2(0.48, 0.5), 0.02, 0.9, BallKind.SOLID),
                PhysicsBall(54, Vec2(0.32, 0.5), 0.02, 0.9, BallKind.STRIPED)
            ),
            table = table(), aimDirection = Vec2(1.0, 0.0), aimConfidence = 0.9,
            expectedTargetId = 77
        )

        assertNotNull(prediction)
        assertNull(prediction!!.objectBallId)
        assertEquals(1, prediction.cueInitialPath.points.size)
        assertTrue(prediction.warning!!.contains("shadowed by nearer ball 54"))
    }

    @Test fun missingSelectedTargetDoesNotSilentlySwitchToAnotherBall() {
        val prediction = PoolPhysicsEngine().predictShot(
            cueBall = PhysicsBall(1, Vec2(0.2, 0.5), 0.02),
            objectBalls = listOf(PhysicsBall(54, Vec2(0.4, 0.5), 0.02)),
            table = table(), aimDirection = Vec2(1.0, 0.0), aimConfidence = 0.9,
            expectedTargetId = 77
        )
        assertNotNull(prediction)
        assertNull(prediction!!.objectBallId)
        assertTrue(prediction.warning!!.contains("switching was suppressed"))
    }

    @Test fun cushionContactsNeverExceedConfiguredMaximum() {
        val path = PoolPhysicsEngine(PhysicsConfig(maxCushionContacts = 3, rollingDeceleration = 0.001))
            .simulateFreePath(Vec2(0.5, 0.5), Vec2(1.0, 0.8), 8.0, 0.02, table())
        assertTrue(path.cushionContacts.size <= 3)
        assertFalse(path.points.isEmpty())
    }
}
