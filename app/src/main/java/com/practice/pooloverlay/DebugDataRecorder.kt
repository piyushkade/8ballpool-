package com.practice.pooloverlay

import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Opt-in, on-device structured diagnostics. Nothing from this directory is uploaded automatically. */
class DebugDataRecorder internal constructor(private val root: File) {
    constructor(context: Context) : this(File(
        context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
        "PoolLiveTrainer/debug-data"
    ))
    private var sessionDirectory: File? = null
    private var frameCount = 0L
    private var screenshotCount = 0L

    val exportDirectory: File get() = root

    fun coordinateSummary(
        analysis: FrameAnalysis,
        transform: CaptureToOverlayTransform,
        densityDpi: Int
    ): String = buildString {
        appendLine("frameElapsedMs=${analysis.capturedAtMillis}")
        appendLine("ballCandidates=${analysis.detectedCandidateCount} validatedTracks=${analysis.balls.size}")
        appendLine("captureImage=${transform.sourceWidth}x${transform.sourceHeight} display=${transform.displayWidth}x${transform.displayHeight} densityDpi=$densityDpi")
        appendLine("overlayOrigin=${transform.overlayOriginX},${transform.overlayOriginY} scale=${number(transform.scaleX)},${number(transform.scaleY)}")
        val table = analysis.table
        if (table == null) {
            appendLine("TABLE: not detected")
        } else {
            appendLine("TABLE capturePx L=${table.bounds.left + transform.sourceOffsetX} T=${table.bounds.top + transform.sourceOffsetY} R=${table.bounds.right + transform.sourceOffsetX} B=${table.bounds.bottom + transform.sourceOffsetY}")
            appendLine("TABLE normalized [0.000,0.000]-[1.000,1.000] aspect=${number(table.aspectRatio)} confidence=${number(table.confidence)}")
            analysis.balls.forEach { ball ->
                val pixel = table.toScreen(ball.position)
                val overlay = transform.map(pixel)
                appendLine(
                    "${ball.kind} B${ball.id} capturePx=${(pixel.x + transform.sourceOffsetX).toInt()},${(pixel.y + transform.sourceOffsetY).toInt()} " +
                        "tableNorm=${number(ball.position.x)},${number(ball.position.y)} overlayPx=${overlay.x.toInt()},${overlay.y.toInt()} " +
                        "radiusImagePx=${number(ball.radius * table.bounds.width())} radiusNorm=${number(ball.radius)} conf=${number(ball.confidence)}"
                )
            }
            analysis.aim?.let { aim ->
                appendLine("AIM tableWorldUnit=${number(aim.direction.x)},${number(aim.direction.y)} magnitude=${number(aim.direction.length())} confidence=${number(aim.confidence)} guideTargetId=${aim.targetBallId ?: "none"}")
            } ?: appendLine("AIM: not detected")
            analysis.power?.let { power ->
                appendLine("POWER percent=${number(power.percentage)} confidence=${number(power.confidence)} initialSpeedWidthsPerSecond=${number(power.initialSpeedWidthsPerSecond)} calibration=${power.calibrationId}")
            } ?: appendLine("POWER NOT DETECTED; no power-derived travel/stopping path was calculated")
            val prediction = analysis.prediction
            appendLine("TARGET id=${prediction?.objectBallId ?: "none"} prediction=${prediction != null}")
            prediction?.ghostBallPoint?.let { appendLine("GHOST ${coordinateText(it, table, transform)}") }
            prediction?.collisionPoint?.let { appendLine("COLLISION ${coordinateText(it, table, transform)}") }
            prediction?.objectPath?.cushionContacts.orEmpty().forEachIndexed { index, point ->
                appendLine("C${index + 1} ${coordinateText(point, table, transform)}")
            }
            prediction?.cueAfterPath?.cushionContacts.orEmpty().forEachIndexed { index, point ->
                appendLine("Q${index + 1} ${coordinateText(point, table, transform)}")
            }
        }
        appendLine("cueInitialPoints=${analysis.prediction?.cueInitialPath?.points?.size ?: 0}")
        appendLine("objectPoints=${analysis.prediction?.objectPath?.points?.size ?: 0}")
        appendLine("cueAfterPoints=${analysis.prediction?.cueAfterPath?.points?.size ?: 0}")
        appendLine("status=${analysis.status}")
    }

    @Synchronized
    fun recordFrame(
        analysis: FrameAnalysis,
        transform: CaptureToOverlayTransform,
        densityDpi: Int,
        physics: PhysicsConfig,
        screenshotSelected: Boolean
    ): Long? {
        if (frameCount >= MAX_FRAMES_PER_SESSION) {
            updateSummary("Recording stopped at the $MAX_FRAMES_PER_SESSION frame safety limit.")
            return null
        }
        val directory = ensureSession()
        val frameId = ++frameCount
        val timestamp = System.currentTimeMillis()
        val table = analysis.table
        val cueBall = analysis.balls.firstOrNull { it.kind == BallKind.CUE }
        val prediction = analysis.prediction

        appendLine(File(directory, "frames.jsonl"), buildString {
            append('{')
            append("\"frameId\":$frameId,")
            append("\"timestampEpochMs\":$timestamp,")
            append("\"captureElapsedMs\":${analysis.capturedAtMillis},")
            append("\"capture\":{\"imageWidth\":${transform.sourceWidth},\"imageHeight\":${transform.sourceHeight},")
            append("\"cropOffsetX\":${transform.sourceOffsetX},\"cropOffsetY\":${transform.sourceOffsetY},")
            append("\"displayWidth\":${transform.displayWidth},\"displayHeight\":${transform.displayHeight},\"densityDpi\":$densityDpi},")
            append("\"coordinateTransform\":{\"scaleX\":${number(transform.scaleX)},\"scaleY\":${number(transform.scaleY)},")
            append("\"overlayOriginX\":${transform.overlayOriginX},\"overlayOriginY\":${transform.overlayOriginY}},")
            append("\"table\":${tableJson(table, transform)},")
            append("\"detectedCandidateCount\":${analysis.detectedCandidateCount},\"ballCount\":${analysis.balls.size},\"balls\":[")
            append(analysis.balls.joinToString(",") { ballJson(it, table, transform) })
            append("],\"cueBall\":${cueBall?.let { ballJson(it, table, transform) } ?: "null"},")
            append("\"aim\":${analysis.aim?.let {
                "{\"direction\":${vecJson(it.direction)},\"confidence\":${number(it.confidence)},\"targetBallId\":${it.targetBallId ?: "null"}}"
            } ?: "null"},")
            append("\"shotPower\":${analysis.power?.let {
                "{\"percentage\":${number(it.percentage)},\"confidence\":${number(it.confidence)},\"initialSpeedWidthsPerSecond\":${number(it.initialSpeedWidthsPerSecond)},\"calibrationId\":${quote(it.calibrationId)}}"
            } ?: "null"},")
            append("\"prediction\":${prediction?.let { predictionJson(it, table, transform) } ?: "null"},")
            append("\"physics\":{\"initialSpeedWidthsPerSecond\":${number(physics.initialSpeedWidthsPerSecond)},")
            append("\"rollingDeceleration\":${number(physics.rollingDeceleration)},\"ballRestitution\":${number(physics.ballRestitution)},")
            append("\"cushionRestitution\":${number(physics.cushionRestitution)},\"maxCushionContacts\":${physics.maxCushionContacts},")
            append("\"timeStepSeconds\":${number(physics.timeStep)},\"maxSimulationSeconds\":${number(physics.maxSimulationSeconds)}},")
            append("\"diagnostics\":{\"tableDetected\":${table != null},\"cueBallDetected\":${cueBall != null},")
            append("\"detectedCandidateCount\":${analysis.detectedCandidateCount},\"validatedTrackCount\":${analysis.balls.size},")
            append("\"cueDirectionDetected\":${analysis.aim != null},\"targetBallSelected\":${prediction?.objectBallId != null},")
            append("\"predictionCalculated\":${prediction != null},\"cueInitialPathPoints\":${prediction?.cueInitialPath?.points?.size ?: 0},")
            append("\"cueAfterPathPoints\":${prediction?.cueAfterPath?.points?.size ?: 0},\"objectPathPoints\":${prediction?.objectPath?.points?.size ?: 0},")
            append("\"cushionContactCount\":${(prediction?.objectPath?.cushionContacts?.size ?: 0) + (prediction?.cueAfterPath?.cushionContacts?.size ?: 0)},")
            append("\"screenshotSelected\":$screenshotSelected,\"reason\":${quote(analysis.status)}}}")
        })

        analysis.balls.forEach { ball ->
            val pixel = table?.toScreen(ball.position)
            val imageX = pixel?.x?.plus(transform.sourceOffsetX)
            val imageY = pixel?.y?.plus(transform.sourceOffsetY)
            appendLine(
                File(directory, "balls.csv"),
                listOf(
                    frameId.toString(), timestamp.toString(), ball.id.toString(), number(ball.position.x), number(ball.position.y),
                    imageX?.let(::number) ?: "", imageY?.let(::number) ?: "", number(ball.radius),
                    table?.let { number(ball.radius * it.bounds.width()) } ?: "", number(ball.confidence),
                    ball.kind.name, ball.number?.toString() ?: "", number(ball.velocity.x), number(ball.velocity.y)
                ).joinToString(",")
            )
        }
        prediction?.let { shot ->
            appendPathRows(File(directory, "trajectories.csv"), frameId, timestamp, "cue_initial", shot.cueInitialPath, table, transform)
            appendPathRows(File(directory, "trajectories.csv"), frameId, timestamp, "object", shot.objectPath, table, transform)
            appendPathRows(File(directory, "trajectories.csv"), frameId, timestamp, "cue_after", shot.cueAfterPath, table, transform)
        }
        if (frameCount == 1L || frameCount % SUMMARY_UPDATE_INTERVAL == 0L) {
            updateSummary("Recorded $frameCount structured frames. Selected diagnostic screenshots: $screenshotCount.")
        }
        return frameId
    }

    @Synchronized
    fun recordRenderReport(report: OverlayRenderReport) {
        val directory = ensureSession()
        appendLine(File(directory, "render_diagnostics.jsonl"), buildString {
            append("{\"captureElapsedMs\":${report.capturedAtMillis},\"tableAvailable\":${report.tableAvailable},")
            append("\"cueBallId\":${report.cueBallId ?: "null"},\"aimMagnitude\":${report.aimMagnitude?.let(::number) ?: "null"},")
            append("\"targetBallId\":${report.targetBallId ?: "null"},")
            append("\"cueInitial\":${renderPathJson(report.cueInitial)},\"objectBall\":${renderPathJson(report.objectBall)},")
            append("\"cueAfter\":${renderPathJson(report.cueAfter)},\"testLine\":${renderPathJson(report.testLine)},")
            append("\"testLineEnabled\":${report.testLineEnabled},")
            append("\"powerPercentage\":${report.powerPercentage?.let(::number) ?: "null"},")
            append("\"powerConfidence\":${report.powerConfidence?.let(::number) ?: "null"},")
            append("\"powerSpeedWidthsPerSecond\":${report.powerSpeedWidthsPerSecond?.let(::number) ?: "null"},")
            append("\"message\":${quote(report.message)}}")
        })
    }

    @Synchronized
    fun saveScreenshot(frameId: Long, bitmap: Bitmap) {
        val directory = sessionDirectory ?: return
        val screenshots = File(directory, "screenshots").apply { mkdirs() }
        val file = File(screenshots, "frame-${frameId.toString().padStart(6, '0')}.png")
        FileOutputStream(file).use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Could not encode diagnostic screenshot." }
        }
        screenshotCount++
        updateSummary("Recorded $frameCount structured frames. Selected diagnostic screenshots: $screenshotCount.")
    }

    @Synchronized
    fun exportTo(output: OutputStream): Int {
        root.mkdirs()
        writeRootReadme()
        val files = root.walkTopDown().filter { it.isFile }.toList()
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            for (file in files) {
                val relative = file.relativeTo(root).invariantSeparatorsPath
                zip.putNextEntry(ZipEntry(relative))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return files.size
    }

    private fun ensureSession(): File {
        sessionDirectory?.let { return it }
        root.mkdirs()
        val time = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        val directory = File(root, "session-$time").apply { mkdirs() }
        sessionDirectory = directory
        File(directory, "balls.csv").writeText(BALLS_HEADER + "\n")
        File(directory, "trajectories.csv").writeText(PATHS_HEADER + "\n")
        File(directory, "actual_outcomes.csv").writeText(ACTUAL_OUTCOMES_HEADER + "\n")
        updateSummary("Structured diagnostics only by default. Predictions are calculations, not observed outcomes. Actual outcome CSV is an empty calibration template; no screen capture is uploaded automatically.")
        writeRootReadme()
        return directory
    }

    private fun tableJson(table: TableGeometry?, transform: CaptureToOverlayTransform): String {
        if (table == null) return "null"
        val bounds = table.bounds
        val left = bounds.left + transform.sourceOffsetX
        val top = bounds.top + transform.sourceOffsetY
        val right = bounds.right + transform.sourceOffsetX
        val bottom = bounds.bottom + transform.sourceOffsetY
        return buildString {
            append("{\"boundsImagePx\":{\"left\":$left,\"top\":$top,\"right\":$right,\"bottom\":$bottom},")
            append("\"widthPx\":${bounds.width()},\"heightPx\":${bounds.height()},\"aspectRatio\":${number(table.aspectRatio)},")
            append("\"ballRadiusPx\":${number(table.ballRadiusPx)},\"confidence\":${number(table.confidence)},\"pockets\":[")
            append(table.pockets.joinToString(",") { pocket ->
                val point = table.toScreen(pocket.center)
                "{\"id\":${pocket.id},\"position\":${coordinateJson(point, transform)},\"captureRadius\":${number(pocket.captureRadius)},\"confidence\":${number(pocket.confidence)}}"
            })
            append("]}")
        }
    }

    private fun ballJson(ball: TrackedBall, table: TableGeometry?, transform: CaptureToOverlayTransform): String {
        val point = table?.toScreen(ball.position)
        val radiusPx = table?.let { ball.radius * it.bounds.width() }
        return buildString {
            append("{\"id\":${ball.id},\"xNorm\":${number(ball.position.x)},\"yNorm\":${number(ball.position.y)},")
            append("\"center\":${point?.let { coordinateJson(it, transform) } ?: "null"},")
            append("\"radiusNorm\":${number(ball.radius)},\"radiusImagePx\":${radiusPx?.let(::number) ?: "null"},")
            append("\"radiusOverlayPx\":${radiusPx?.let { "{\"x\":${number(transform.mapRadiusX(it))},\"y\":${number(transform.mapRadiusY(it))}}" } ?: "null"},")
            append("\"confidence\":${number(ball.confidence)},\"kind\":${quote(ball.kind.name)},\"number\":${ball.number ?: "null"},")
            append("\"velocityNormPerSecond\":${vecJson(ball.velocity)},\"ageFrames\":${ball.ageFrames}}")
        }
    }

    private fun predictionJson(
        prediction: ShotPrediction,
        table: TableGeometry?,
        transform: CaptureToOverlayTransform
    ) = buildString {
        append("{\"targetBallId\":${prediction.objectBallId ?: "null"},\"confidence\":${number(prediction.confidence)},")
        append("\"cutAngleDegrees\":${prediction.cutAngleDegrees?.let(::number) ?: "null"},\"warning\":${prediction.warning?.let(::quote) ?: "null"},")
        append("\"ghostBall\":${prediction.ghostBallPoint?.let { normalizedPointJson(it, table, transform) } ?: "null"},")
        append("\"collisionPoint\":${prediction.collisionPoint?.let { normalizedPointJson(it, table, transform) } ?: "null"},")
        append("\"cueInitialPath\":${pathJson(prediction.cueInitialPath, table, transform)},")
        append("\"objectPath\":${pathJson(prediction.objectPath, table, transform)},")
        append("\"cueAfterPath\":${pathJson(prediction.cueAfterPath, table, transform)}}")
    }

    private fun pathJson(path: TrajectoryPath?, table: TableGeometry?, transform: CaptureToOverlayTransform): String {
        if (path == null) return "null"
        return "{\"points\":[${path.points.joinToString(",") { normalizedPointJson(it, table, transform) }}]," +
            "\"cushionContacts\":[${path.cushionContacts.joinToString(",") { normalizedPointJson(it, table, transform) }}]," +
            "\"pocketId\":${path.pocketId ?: "null"},\"blockedByBallId\":${path.blockedByBallId ?: "null"}}"
    }

    private fun normalizedPointJson(point: Vec2, table: TableGeometry?, transform: CaptureToOverlayTransform): String {
        val capturePoint = table?.toScreen(point)
        return if (capturePoint == null) vecJson(point) else
            "{\"xNorm\":${number(point.x)},\"yNorm\":${number(point.y)},\"position\":${coordinateJson(capturePoint, transform)}}"
    }

    private fun coordinateJson(framePoint: Vec2, transform: CaptureToOverlayTransform): String {
        val imageX = framePoint.x + transform.sourceOffsetX
        val imageY = framePoint.y + transform.sourceOffsetY
        val displayX = imageX * transform.scaleX
        val displayY = imageY * transform.scaleY
        val overlay = transform.map(framePoint)
        return "{\"frameX\":${number(framePoint.x)},\"frameY\":${number(framePoint.y)}," +
            "\"imageX\":${number(imageX)},\"imageY\":${number(imageY)},\"displayX\":${number(displayX)},\"displayY\":${number(displayY)}," +
            "\"overlayX\":${number(overlay.x)},\"overlayY\":${number(overlay.y)}}"
    }

    private fun coordinateText(point: Vec2, table: TableGeometry, transform: CaptureToOverlayTransform): String {
        val framePoint = table.toScreen(point)
        val overlay = transform.map(framePoint)
        return "capturePx=${(framePoint.x + transform.sourceOffsetX).toInt()},${(framePoint.y + transform.sourceOffsetY).toInt()} " +
            "tableNorm=${number(point.x)},${number(point.y)} overlayPx=${overlay.x.toInt()},${overlay.y.toInt()}"
    }

    private fun appendPathRows(
        file: File,
        frameId: Long,
        timestamp: Long,
        type: String,
        path: TrajectoryPath?,
        table: TableGeometry?,
        transform: CaptureToOverlayTransform
    ) {
        if (path == null) return
        path.points.forEachIndexed { index, point ->
            val pixel = table?.toScreen(point)
            val contactIndex = path.cushionContacts.indexOfFirst { (it - point).length() < 1e-6 }
            val imageX = pixel?.x?.plus(transform.sourceOffsetX)
            val imageY = pixel?.y?.plus(transform.sourceOffsetY)
            appendLine(
                file,
                listOf(
                    frameId.toString(), timestamp.toString(), type, index.toString(), number(point.x), number(point.y),
                    imageX?.let(::number) ?: "", imageY?.let(::number) ?: "",
                    pixel?.let { number(transform.map(it).x) } ?: "", pixel?.let { number(transform.map(it).y) } ?: "",
                    if (contactIndex >= 0) "C${contactIndex + 1}" else "", path.pocketId?.toString() ?: ""
                ).joinToString(",")
            )
        }
    }

    private fun updateSummary(latest: String) {
        val directory = sessionDirectory ?: return
        File(directory, "summary.txt").writeText(
            "Pool Live Trainer debug data\n" +
                "Latest: $latest\n\n" +
                "frames.jsonl contains capture geometry, detections, aim, prediction paths, physics parameters and status.\n" +
                "balls.csv contains one observed/tracked ball row per recorded frame.\n" +
                "trajectories.csv contains calculated path points, not ground-truth movement.\n" +
                "render_diagnostics.jsonl records mapped points, Canvas path calls, visible points, and the selected test-line state.\n" +
                "actual_outcomes.csv is a blank template for later manually observed/calibration outcomes.\n" +
                "PNG screenshots are created only after SAVE DEBUG DATA is requested. No files are uploaded automatically.\n"
        )
    }

    private fun writeRootReadme() {
        root.mkdirs()
        val file = File(root, "README.txt")
        if (!file.exists()) file.writeText(
            "Pool Live Trainer debug exports are created only on this device. Use Export Debug Data to copy a ZIP to a location you choose.\n" +
                "Predicted paths are calculations and are not observed shot outcomes. Full-resolution screen recordings are not saved.\n"
        )
        val summary = File(root, "summary.txt")
        if (!summary.exists()) summary.writeText(
            "No debug frames have been recorded yet. Enable structured debug recording or tap SAVE DEBUG DATA during gameplay.\n" +
                "Recording is off by default. Screen captures are saved only for an explicit SAVE DEBUG DATA request.\n"
        )
    }

    private fun appendLine(file: File, line: String) {
        FileOutputStream(file, true).bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(line)
            writer.newLine()
        }
    }

    private fun vecJson(vector: Vec2) = "{\"x\":${number(vector.x)},\"y\":${number(vector.y)}}"
    private fun renderPathJson(path: PathRenderReport) =
        "{\"inputPointCount\":${path.inputPointCount},\"canvasCallMade\":${path.canvasCallMade},\"visiblePointCount\":${path.visiblePointCount}}"
    private fun number(value: Double): String = if (value.isFinite()) String.format(Locale.US, "%.8f", value) else "null"
    private fun quote(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""

    companion object {
        private const val MAX_FRAMES_PER_SESSION = 20_000L
        private const val SUMMARY_UPDATE_INTERVAL = 25L
        private const val BALLS_HEADER = "frame_id,timestamp_epoch_ms,ball_id,x_norm,y_norm,image_x_px,image_y_px,radius_norm,radius_image_px,confidence,kind,number,velocity_x_norm_s,velocity_y_norm_s"
        private const val PATHS_HEADER = "frame_id,timestamp_epoch_ms,path_type,point_index,x_norm,y_norm,image_x_px,image_y_px,overlay_x_px,overlay_y_px,cushion_contact,pocket_id"
        private const val ACTUAL_OUTCOMES_HEADER = "frame_id,observed_epoch_ms,ball_id,x_norm,y_norm,notes"
    }
}
