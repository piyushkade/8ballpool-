package com.practice.pooloverlay

import kotlin.math.hypot

/** Stable nearest-neighbour tracks with bounded smoothing; observations remain the source of truth. */
class BallTrackingEngine(
    private val maxMissedFrames: Int = 2,
    private val smoothing: Double = 0.65
) {
    private data class Track(
        val id: Int,
        var position: Vec2,
        var radius: Double,
        var confidence: Double,
        var kind: BallKind,
        var number: Int?,
        var velocity: Vec2,
        var lastSeen: Long,
        var age: Int,
        var missed: Int
    )

    private val tracks = mutableListOf<Track>()
    private var nextId = 1

    @Synchronized
    fun update(observations: List<DetectedBall>, timestampMillis: Long): List<TrackedBall> {
        val matched = mutableSetOf<Track>()
        for (observation in observations.sortedByDescending { it.confidence }) {
            val candidate = tracks.asSequence()
                .filter { it !in matched }
                .filter { track ->
                    observation.kind == BallKind.UNKNOWN || track.kind == BallKind.UNKNOWN ||
                        (observation.kind == BallKind.CUE) == (track.kind == BallKind.CUE)
                }
                .map { track ->
                    val elapsedSeconds = ((timestampMillis - track.lastSeen).coerceAtLeast(1) / 1000.0)
                    val predicted = track.position + track.velocity * elapsedSeconds
                    track to hypot(predicted.x - observation.position.x, predicted.y - observation.position.y)
                }
                .filter { (track, distance) -> distance <= maxOf(track.radius, observation.radius) * 2.6 }
                .minByOrNull { it.second }
            if (candidate == null) {
                val created = Track(
                    nextId++, observation.position, observation.radius, observation.confidence,
                    observation.kind, observation.number, Vec2(0.0, 0.0), timestampMillis, 1, 0
                )
                tracks += created
                matched += created
            } else {
                val track = candidate.first
                val deltaMs = (timestampMillis - track.lastSeen).coerceAtLeast(1)
                val instantaneous = (observation.position - track.position) * (1000.0 / deltaMs)
                val alpha = smoothing.coerceIn(0.0, 1.0)
                track.velocity = track.velocity * (1.0 - alpha) + instantaneous * alpha
                track.position = track.position * (1.0 - alpha) + observation.position * alpha
                track.radius = track.radius * (1.0 - alpha) + observation.radius * alpha
                track.confidence = observation.confidence
                if (observation.kind != BallKind.UNKNOWN) track.kind = observation.kind
                if (observation.number != null) track.number = observation.number
                track.lastSeen = timestampMillis
                track.age += 1
                track.missed = 0
                matched += track
            }
        }
        for (track in tracks) if (track !in matched && track.lastSeen < timestampMillis) track.missed += 1
        tracks.removeAll { it.missed > maxMissedFrames }
        // A missed detection is not a current observation. Keep the short-lived internal
        // track for ID recovery, but never expose it as a detected ball this frame.
        return tracks.filter { it in matched }.map {
            TrackedBall(it.id, it.position, it.radius, it.confidence, it.kind, it.number, it.velocity, it.age)
        }
    }

    @Synchronized
    fun clear() {
        tracks.clear()
        nextId = 1
    }
}
