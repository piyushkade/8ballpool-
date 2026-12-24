package com.practice.pooloverlay

/** Converts the legacy independent-axis table-normalized direction into physics world units. */
internal object AimDirectionCoordinates {
    fun toWorldUnit(tableNormalized: Vec2, aspectRatio: Double): Vec2? {
        if (!aspectRatio.isFinite() || aspectRatio <= 0.0 ||
            !tableNormalized.x.isFinite() || !tableNormalized.y.isFinite()) return null
        return Vec2(tableNormalized.x, tableNormalized.y / aspectRatio).normalized()
    }

    /** Converts a unit table-world vector to a direction in independent normalized table axes. */
    fun toTableNormalized(unitWorld: Vec2, aspectRatio: Double): Vec2? {
        if (!aspectRatio.isFinite() || aspectRatio <= 0.0) return null
        val unit = unitWorld.normalized() ?: return null
        return Vec2(unit.x, unit.y * aspectRatio)
    }
}
