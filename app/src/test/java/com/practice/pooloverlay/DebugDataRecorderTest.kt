package com.practice.pooloverlay

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugDataRecorderTest {
    @Test
    fun recordsStructuredFrameCsvAndExportZipWithoutInventingMissingDetections() {
        val root = Files.createTempDirectory("pool-debug-recorder-test-").toFile()
        try {
            val recorder = DebugDataRecorder(root)
            val analysis = FrameAnalysis(
                table = null,
                balls = emptyList(),
                aim = null,
                prediction = ShotPrediction(
                    cueInitialPath = TrajectoryPath(listOf(Vec2(0.2, 0.3), Vec2(0.5, 0.4))),
                    objectBallId = null,
                    objectPath = null,
                    cueAfterPath = null,
                    collisionPoint = null,
                    ghostBallPoint = null,
                    confidence = 0.0,
                    cutAngleDegrees = null,
                    warning = "No table detected"
                ),
                status = "No table detected\nwaiting",
                capturedAtMillis = 1234L
            )
            val transform = CaptureToOverlayTransform(1080, 2400, 1080, 2400, 0, 24)

            val frameId = recorder.recordFrame(analysis, transform, 420, PhysicsConfig(), false)

            assertEquals(1L, frameId)
            val session = root.listFiles()!!.single { it.isDirectory }
            val json = File(session, "frames.jsonl").readText()
            assertTrue(json.contains("\"frameId\":1"))
            assertTrue(json.contains("\"table\":null"))
            assertTrue(json.contains("\"cueBall\":null"))
            assertTrue(json.contains("\"predictionCalculated\":true"))
            assertTrue(json.contains("No table detected\\nwaiting"))
            assertEquals(
                "frame_id,observed_epoch_ms,ball_id,x_norm,y_norm,notes\n",
                File(session, "actual_outcomes.csv").readText()
            )
            assertTrue(File(session, "trajectories.csv").readText().contains("cue_initial,0,0.20000000,0.30000000"))
            recorder.recordRenderReport(
                OverlayRenderReport(
                    capturedAtMillis = 1234L,
                    tableAvailable = false,
                    cueBallId = null,
                    aimMagnitude = null,
                    targetBallId = null,
                    cueInitial = PathRenderReport(2, true, 0),
                    objectBall = PathRenderReport(0, false, 0),
                    cueAfter = PathRenderReport(0, false, 0),
                    testLine = PathRenderReport(2, true, 2),
                    testLineEnabled = true,
                    powerPercentage = null,
                    powerConfidence = null,
                    powerSpeedWidthsPerSecond = null,
                    message = "Path clipped"
                )
            )
            val renderReport = File(session, "render_diagnostics.jsonl").readText()
            assertTrue(renderReport.contains("\"canvasCallMade\":true"))
            assertTrue(renderReport.contains("\"visiblePointCount\":0"))
            assertTrue(renderReport.contains("\"testLineEnabled\":true"))
            assertTrue(renderReport.contains("\"powerPercentage\":null"))
            assertTrue(File(session, "frames.jsonl").readText().contains("\"shotPower\":null"))

            val archive = ByteArrayOutputStream()
            assertTrue(recorder.exportTo(archive) > 0)
            val entries = ZipInputStream(ByteArrayInputStream(archive.toByteArray())).use { zip ->
                buildSet {
                    while (true) add(zip.nextEntry?.name ?: break)
                }
            }
            assertTrue(entries.any { it.endsWith("/frames.jsonl") })
            assertTrue(entries.any { it.endsWith("/actual_outcomes.csv") })
            assertTrue(entries.contains("README.txt"))
            assertTrue(File(root, "summary.txt").isFile)
        } finally {
            root.deleteRecursively()
        }
    }
}
