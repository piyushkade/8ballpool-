package com.practice.pooloverlay

import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt

data class PhysicsBall(
    val id: Int,
    val position: Vec2,
    val radius: Double,
    val confidence: Double = 1.0,
    val kind: BallKind = BallKind.UNKNOWN
)

data class PhysicsPocket(val id: Int, val position: Vec2, val captureRadius: Double, val confidence: Double)

data class PhysicsTable(
    /** Width / height. Points use independent normalized screen X/Y coordinates. */
    val aspectRatio: Double,
    val ballRadius: Double,
    val pockets: List<PhysicsPocket>,
    val confidence: Double = 1.0
)

data class PhysicsConfig(
    /** Provisional app model value; not extracted from the reference APK or calibrated to real shots. */
    val initialSpeedWidthsPerSecond: Double = 1.35,
    /** Constant rolling deceleration in table-widths/s²; provisional until measured outcomes exist. */
    val rollingDeceleration: Double = 0.78,
    /** Normal restitution for the generic ball impulse model; provisional, not reference-derived. */
    val ballRestitution: Double = 0.92,
    /** Normal cushion restitution; provisional, not reference-derived. */
    val cushionRestitution: Double = 0.84,
    val maxCushionContacts: Int = 3,
    val timeStep: Double = 1.0 / 120.0,
    val maxSimulationSeconds: Double = 8.0
)

data class CollisionVelocities(val first: Vec2, val second: Vec2, val impulse: Double)

class PoolPhysicsEngine(val config: PhysicsConfig = PhysicsConfig()) {
    fun ghostBallPosition(target: Vec2, pocket: Vec2, radius: Double, aspectRatio: Double): Vec2? {
        val direction = (toWorld(pocket, aspectRatio) - toWorld(target, aspectRatio)).normalized() ?: return null
        val ghost = toWorld(target, aspectRatio) - direction * (2.0 * radius)
        return fromWorld(ghost, aspectRatio)
    }

    /** Equal/general mass normal impulse. normal points from first ball toward second. */
    fun resolveCollision(
        firstVelocity: Vec2,
        secondVelocity: Vec2,
        normal: Vec2,
        firstMass: Double = 1.0,
        secondMass: Double = 1.0,
        restitution: Double = config.ballRestitution
    ): CollisionVelocities {
        val n = normal.normalized() ?: return CollisionVelocities(firstVelocity, secondVelocity, 0.0)
        val relativeNormalSpeed = (secondVelocity - firstVelocity).dot(n)
        if (relativeNormalSpeed >= 0.0) return CollisionVelocities(firstVelocity, secondVelocity, 0.0)
        val m1 = firstMass.coerceAtLeast(1e-9)
        val m2 = secondMass.coerceAtLeast(1e-9)
        val impulse = -(1.0 + restitution.coerceIn(0.0, 1.0)) * relativeNormalSpeed / (1.0 / m1 + 1.0 / m2)
        return CollisionVelocities(
            firstVelocity - n * (impulse / m1),
            secondVelocity + n * (impulse / m2),
            impulse
        )
    }

    /** Simulates an observed ball direction without choosing a target or drawing a synthetic aim line. */
    fun simulateFreePath(
        start: Vec2,
        direction: Vec2,
        speed: Double,
        ballRadius: Double,
        table: PhysicsTable,
        obstacles: List<PhysicsBall> = emptyList()
    ): TrajectoryPath {
        val aspect = table.aspectRatio
        val worldDirection = toWorld(direction, aspect).normalized() ?: return TrajectoryPath(listOf(start))
        val worldTable = table.copy(pockets = table.pockets.map { it.copy(position = toWorld(it.position, aspect)) })
        val worldObstacles = obstacles.map { it.id to (toWorld(it.position, aspect) to it.radius) }
        return simulate(
            toWorld(start, aspect), worldDirection * speed.coerceAtLeast(0.0), ballRadius,
            worldTable, worldObstacles
        ).toNormalized(aspect)
    }

    fun predictShot(
        cueBall: PhysicsBall,
        objectBalls: List<PhysicsBall>,
        table: PhysicsTable,
        aimDirection: Vec2,
        aimConfidence: Double,
        expectedTargetId: Int? = null,
        initialSpeedWidthsPerSecond: Double? = config.initialSpeedWidthsPerSecond
    ): ShotPrediction? {
        val aspect = table.aspectRatio
        if (aspect <= 0.5 || aspect >= 3.0 || cueBall.radius <= 0.0) return null
        // AimEstimate.direction is a unit vector in table-world units (both axes scaled by table width).
        val directionMagnitude = aimDirection.length()
        if (!directionMagnitude.isFinite() || directionMagnitude !in 0.85..1.15) return null
        val direction = aimDirection * (1.0 / directionMagnitude)
        if (aimConfidence < 0.30) return null
        val cueWorld = toWorld(cueBall.position, aspect)
        val targets = objectBalls.filter { it.id != cueBall.id && it.confidence >= 0.45 }
        val impacts = targets.mapNotNull { target ->
            val targetWorld = toWorld(target.position, aspect)
            val relative = targetWorld - cueWorld
            val along = relative.dot(direction)
            val combinedRadius = cueBall.radius + target.radius
            val perpendicularSq = max(0.0, relative.dot(relative) - along * along)
            if (along <= 0.0 || perpendicularSq > combinedRadius * combinedRadius) return@mapNotNull null
            val travel = along - sqrt(max(0.0, combinedRadius * combinedRadius - perpendicularSq))
            if (travel < 0.0) return@mapNotNull null
            Triple(target, travel, targetWorld)
        }
        val nearestImpact = impacts.minByOrNull { it.second }
        val selectedImpact = if (expectedTargetId == null) nearestImpact else
            impacts.firstOrNull { it.first.id == expectedTargetId }
        val targetMismatch = expectedTargetId != null && selectedImpact != null &&
            nearestImpact?.first?.id != expectedTargetId

        val worldTable = table.copy(pockets = table.pockets.map { it.copy(position = toWorld(it.position, aspect)) })
        if (initialSpeedWidthsPerSecond != null &&
            (!initialSpeedWidthsPerSecond.isFinite() || initialSpeedWidthsPerSecond <= 0.0)) return null
        // Unit speed is used only to resolve collision geometry when power is unknown; no travel distance
        // is simulated or presented in that case.
        val initialVelocity = direction * (initialSpeedWidthsPerSecond ?: 1.0)
        if (expectedTargetId != null && (selectedImpact == null || targetMismatch)) {
            val reason = if (selectedImpact == null) {
                "Selected target $expectedTargetId no longer intersects the aim line; target switching was suppressed."
            } else {
                "Selected target $expectedTargetId is shadowed by nearer ball ${nearestImpact?.first?.id}; prediction suppressed instead of switching targets."
            }
            return ShotPrediction(
                cueInitialPath = TrajectoryPath(listOf(cueBall.position)), objectBallId = null,
                objectPath = null, cueAfterPath = null, collisionPoint = null, ghostBallPoint = null,
                confidence = 0.0, cutAngleDegrees = null, warning = reason
            )
        }
        val impact = selectedImpact
        if (impact == null) {
            val path = simulate(cueWorld, initialVelocity, cueBall.radius, worldTable, emptyList())
            return ShotPrediction(
                cueInitialPath = path.toNormalized(aspect), objectBallId = null, objectPath = null,
                cueAfterPath = null, collisionPoint = null, ghostBallPoint = null,
                confidence = (table.confidence * aimConfidence * 0.55).coerceIn(0.0, 0.70),
                cutAngleDegrees = null,
                warning = "Aim line does not intersect a detected ball."
            )
        }

        val (target, travel, targetWorld) = impact
        val collisionWorld = cueWorld + direction * travel
        val normal = (targetWorld - collisionWorld).normalized() ?: return null
        val collision = resolveCollision(initialVelocity, Vec2(0.0, 0.0), normal)
        val cueInitial = TrajectoryPath(listOf(fromWorld(cueWorld, aspect), fromWorld(collisionWorld, aspect)))
        if (initialSpeedWidthsPerSecond == null) {
            return ShotPrediction(
                cueInitialPath = cueInitial,
                objectBallId = target.id,
                objectPath = null,
                cueAfterPath = null,
                collisionPoint = fromWorld(collisionWorld, aspect),
                ghostBallPoint = fromWorld(targetWorld - normal * (cueBall.radius + target.radius), aspect),
                confidence = (table.confidence * cueBall.confidence * target.confidence * aimConfidence).coerceIn(0.0, 0.96),
                cutAngleDegrees = Math.toDegrees(acos(direction.dot(normal).coerceIn(-1.0, 1.0))),
                warning = "POWER NOT DETECTED: direction and collision geometry are available; travel and stopping paths are withheld."
            )
        }
        val others = targets.filter { it.id != target.id }.map { it.id to (toWorld(it.position, aspect) to it.radius) }
        val objectPathWorld = simulate(targetWorld, collision.second, target.radius, worldTable, others)
        val cuePathWorld = if (collision.first.length() > config.initialSpeedWidthsPerSecond * 0.06) {
            simulate(collisionWorld, collision.first, cueBall.radius, worldTable, others)
        } else null
        val angle = Math.toDegrees(acos(direction.dot(normal).coerceIn(-1.0, 1.0)))
        val confidence = (
            table.confidence * cueBall.confidence * target.confidence * aimConfidence *
                (0.75 - (1.0 - config.ballRestitution) * 0.10)
            ).coerceIn(0.0, 0.96)
        val warning = when {
            confidence < 0.42 -> "Low confidence: detections or aim direction are uncertain."
            objectPathWorld.blockedByBallId != null -> "Object-ball path is blocked by ball ${objectPathWorld.blockedByBallId}."
            objectPathWorld.pocketId == null -> "No pocket capture was found on the calculated object-ball path."
            else -> "Zero-spin approximation; power and cushion response are not calibrated."
        }
        return ShotPrediction(
            cueInitialPath = cueInitial,
            objectBallId = target.id,
            objectPath = objectPathWorld.toNormalized(aspect),
            cueAfterPath = cuePathWorld?.toNormalized(aspect),
            collisionPoint = fromWorld(collisionWorld, aspect),
            ghostBallPoint = fromWorld(targetWorld - normal * (cueBall.radius + target.radius), aspect),
            confidence = confidence,
            cutAngleDegrees = angle,
            warning = warning
        )
    }

    private data class WorldPath(
        val points: MutableList<Vec2> = mutableListOf(),
        val cushions: MutableList<Vec2> = mutableListOf(),
        var pocketId: Int? = null,
        var blockedByBallId: Int? = null
    ) {
        fun toNormalized(aspect: Double) = TrajectoryPath(
            points.map { fromWorld(it, aspect) }, cushions.map { fromWorld(it, aspect) }, pocketId, blockedByBallId
        )
    }

    private fun simulate(
        start: Vec2,
        initialVelocity: Vec2,
        radius: Double,
        table: PhysicsTable,
        obstacles: List<Pair<Int, Pair<Vec2, Double>>>
    ): WorldPath {
        val result = WorldPath()
        val top = radius
        val bottom = 1.0 / table.aspectRatio - radius
        val left = radius
        val right = 1.0 - radius
        if (bottom <= top || right <= left || initialVelocity.length() <= 1e-8) {
            result.points += start
            return result
        }
        var position = Vec2(start.x.coerceIn(left, right), start.y.coerceIn(top, bottom))
        var velocity = initialVelocity
        // Keep every point in world space until WorldPath.toNormalized(). Converting here
        // and again in toNormalized() multiplied Y by the table aspect ratio twice.
        result.points += position
        val steps = (config.maxSimulationSeconds / config.timeStep).toInt().coerceIn(1, 2400)
        for (step in 0 until steps) {
            val speed = velocity.length()
            if (speed < 0.025) break
            val decelerated = (speed - config.rollingDeceleration * config.timeStep).coerceAtLeast(0.0)
            velocity = velocity * (decelerated / speed)
            val next = position + velocity * config.timeStep

            val pocket = table.pockets.firstOrNull { p -> distanceToSegment(p.position, position, next) <= p.captureRadius }
            if (pocket != null) {
                result.points += next
                result.pocketId = pocket.id
                break
            }

            val blocker = obstacles.firstOrNull { (_, obstacle) ->
                distanceToSegment(obstacle.first, position, next) <= radius + obstacle.second
            }
            if (blocker != null) {
                result.points += next
                result.blockedByBallId = blocker.first
                break
            }

            var bounced = false
            var contact = next
            var vx = velocity.x
            var vy = velocity.y
            if (next.x < left || next.x > right) {
                contact = Vec2(next.x.coerceIn(left, right), contact.y)
                vx = -vx * config.cushionRestitution
                bounced = true
            }
            if (next.y < top || next.y > bottom) {
                contact = Vec2(contact.x, next.y.coerceIn(top, bottom))
                vy = -vy * config.cushionRestitution
                bounced = true
            }
            position = contact
            if ((position - result.points.last()).length() > 0.004 || bounced) {
                result.points += position
            }
            if (bounced) {
                result.cushions += position
                if (result.cushions.size >= config.maxCushionContacts) break
                velocity = Vec2(vx, vy)
            }
        }
        return result
    }

    private fun distanceToSegment(point: Vec2, a: Vec2, b: Vec2): Double {
        val ab = b - a
        val denom = ab.dot(ab)
        if (denom <= 1e-12) return (point - a).length()
        val t = ((point - a).dot(ab) / denom).coerceIn(0.0, 1.0)
        return (point - (a + ab * t)).length()
    }

    companion object {
        fun toWorld(normalized: Vec2, aspectRatio: Double) = Vec2(normalized.x, normalized.y / aspectRatio)
        fun fromWorld(world: Vec2, aspectRatio: Double) = Vec2(world.x, world.y * aspectRatio)
    }
}
