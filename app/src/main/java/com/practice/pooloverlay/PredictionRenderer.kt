package com.practice.pooloverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import java.util.Locale

class PredictionRenderer(context: Context) : View(context) {
    private data class PathDrawTrace(
        val points: Int = 0,
        val canvasCalled: Boolean = false,
        val visiblePoints: Int = 0
    )

    private data class PredictionDrawTrace(
        val cueInitial: PathDrawTrace = PathDrawTrace(),
        val objectBall: PathDrawTrace = PathDrawTrace(),
        val cueAfter: PathDrawTrace = PathDrawTrace(),
        val testLine: PathDrawTrace = PathDrawTrace()
    )

    private data class RenderFrame(
        val analysis: FrameAnalysis,
        val sourceWidth: Int,
        val sourceHeight: Int,
        val displayWidth: Int,
        val displayHeight: Int,
        val sourceOffsetX: Int,
        val sourceOffsetY: Int,
        val transform: CaptureToOverlayTransform,
        val recordRenderDiagnostics: Boolean
    )

    @Volatile private var frame: RenderFrame? = null
    @Volatile private var captureError: String? = null
    @Volatile private var suppressRenderReport = false
    @Volatile var onRenderReport: ((OverlayRenderReport) -> Unit)? = null
    @Volatile var debugEnabled = false
        set(value) {
            field = value
            postInvalidateOnAnimation()
        }
    @Volatile var overlayTestLineEnabled = false
        set(value) {
            field = value
            postInvalidateOnAnimation()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun submit(
        analysis: FrameAnalysis,
        sourceWidth: Int,
        sourceHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
        sourceOffsetX: Int,
        sourceOffsetY: Int,
        recordRenderDiagnostics: Boolean = false
    ): CaptureToOverlayTransform {
        val location = IntArray(2)
        getLocationOnScreen(location)
        val transform = CaptureToOverlayTransform(
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            overlayOriginX = location[0],
            overlayOriginY = location[1],
            sourceOffsetX = sourceOffsetX,
            sourceOffsetY = sourceOffsetY
        )
        captureError = null
        frame = RenderFrame(
            analysis, sourceWidth, sourceHeight, displayWidth, displayHeight,
            sourceOffsetX, sourceOffsetY, transform, recordRenderDiagnostics
        )
        postInvalidateOnAnimation()
        return transform
    }

    fun reportCaptureError(message: String) {
        captureError = message
        postInvalidateOnAnimation()
    }

    /** Builds one selected capture plus the exact current overlay layer; never called for routine frames. */
    fun renderDiagnosticScreenshot(capturedCrop: Bitmap): Bitmap? {
        val rendered = frame ?: return null
        val transform = rendered.transform
        val output = Bitmap.createBitmap(rendered.displayWidth, rendered.displayHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val destination = RectF(
            (transform.sourceOffsetX * transform.scaleX).toFloat(),
            (transform.sourceOffsetY * transform.scaleY).toFloat(),
            ((transform.sourceOffsetX + capturedCrop.width) * transform.scaleX).toFloat(),
            ((transform.sourceOffsetY + capturedCrop.height) * transform.scaleY).toFloat()
        )
        paint.reset()
        paint.isFilterBitmap = true
        canvas.drawBitmap(capturedCrop, null, destination, paint)
        canvas.save()
        canvas.translate(transform.overlayOriginX.toFloat(), transform.overlayOriginY.toFloat())
        suppressRenderReport = true
        try {
            draw(canvas)
        } finally {
            suppressRenderReport = false
            canvas.restore()
        }
        return output
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rendered = frame
        if (rendered == null) {
            if (debugEnabled) drawPipelinePanel(canvas, null, null)
            return
        }
        val analysis = rendered.analysis
        val transform = rendered.transform
        val table = analysis.table
        if (table == null) {
            if (debugEnabled) drawPipelinePanel(canvas, rendered, analysis)
            else drawStatus(canvas, analysis.status)
            emitRenderReport(rendered, analysis, PredictionDrawTrace())
            return
        }

        val topLeft = mapPoint(Vec2(table.bounds.left.toDouble(), table.bounds.top.toDouble()), transform)
        val bottomRight = mapPoint(Vec2(table.bounds.right.toDouble(), table.bounds.bottom.toDouble()), transform)
        val tableClip = RectF(
            minOf(topLeft.x, bottomRight.x).toFloat(),
            minOf(topLeft.y, bottomRight.y).toFloat(),
            maxOf(topLeft.x, bottomRight.x).toFloat(),
            maxOf(topLeft.y, bottomRight.y).toFloat()
        )

        canvas.save()
        canvas.clipRect(tableClip)
        var trace = PredictionDrawTrace()
        val targetId = analysis.prediction?.objectBallId
        for (ball in analysis.balls) {
            if (ball.confidence < 0.35) continue
            val center = mapPoint(table.toScreen(ball.position), transform)
            val sourceRadius = (ball.radius * table.bounds.width()).takeIf { it > 0.0 } ?: table.ballRadiusPx
            val radiusX = transform.mapRadiusX(sourceRadius)
            val radiusY = transform.mapRadiusY(sourceRadius)
            paint.color = when (ball.kind) {
                BallKind.CUE -> Color.WHITE
                BallKind.EIGHT -> Color.BLACK
                BallKind.STRIPED -> Color.YELLOW
                BallKind.SOLID -> Color.GREEN
                BallKind.UNKNOWN -> Color.LTGRAY
            }
            paint.alpha = (ball.confidence * 220).toInt().coerceIn(55, 220)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1.5f)
            canvas.drawOval(
                RectF(
                    (center.x - radiusX).toFloat(), (center.y - radiusY).toFloat(),
                    (center.x + radiusX).toFloat(), (center.y + radiusY).toFloat()
                ),
                paint
            )
            if (debugEnabled && (ball.kind == BallKind.CUE || ball.id == targetId)) {
                paint.style = Paint.Style.FILL
                paint.color = Color.CYAN
                canvas.drawCircle(center.x.toFloat(), center.y.toFloat(), dp(2f), paint)
                paint.textSize = dp(8f)
                canvas.drawText("B${ball.id} r=${"%.3f".format(ball.radius)}", center.x.toFloat() + dp(4f), center.y.toFloat(), paint)
            }
        }

        val prediction = analysis.prediction
        if (prediction != null) {
            // Confidence is reported in the panel/status, but it never suppresses a calculated path.
            trace = trace.copy(cueInitial = drawPath(
                canvas, table, transform, prediction.cueInitialPath, Color.rgb(0, 255, 95), 4.0f,
                prediction.confidence, tableClip
            ))
            prediction.objectPath?.let {
                trace = trace.copy(objectBall = drawPath(
                    canvas, table, transform, it, Color.rgb(255, 245, 0), 4.0f,
                    prediction.confidence, tableClip
                ))
            }
            prediction.cueAfterPath?.let {
                trace = trace.copy(cueAfter = drawPath(
                    canvas, table, transform, it, Color.rgb(255, 70, 220), 4.0f,
                    prediction.confidence, tableClip
                ))
            }
            prediction.collisionPoint?.let { point ->
                drawMarker(canvas, mapPoint(table.toScreen(point), transform), Color.RED, dp(4f))
            }
            prediction.ghostBallPoint?.let { point ->
                val center = mapPoint(table.toScreen(point), transform)
                val rx = transform.mapRadiusX(table.ballRadiusPx)
                val ry = transform.mapRadiusY(table.ballRadiusPx)
                paint.color = Color.CYAN
                paint.alpha = 235
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(1.5f)
                canvas.drawOval(
                    RectF((center.x - rx).toFloat(), (center.y - ry).toFloat(),
                        (center.x + rx).toFloat(), (center.y + ry).toFloat()), paint
                )
            }
            drawCushionContacts(canvas, table, transform, prediction.objectPath, "C", Color.WHITE, tableClip)
            drawCushionContacts(canvas, table, transform, prediction.cueAfterPath, "Q", Color.CYAN, tableClip)
            prediction.objectPath?.pocketId?.let { pocketId ->
                table.pockets.firstOrNull { it.id == pocketId }?.center?.let { point ->
                    val center = mapPoint(table.toScreen(point), transform)
                    paint.color = Color.rgb(255, 140, 0)
                    paint.alpha = 240
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(2f)
                    canvas.drawCircle(center.x.toFloat(), center.y.toFloat(), dp(9f), paint)
                }
            }
        }

        if (debugEnabled) drawDebugGeometry(canvas, analysis, table, transform, tableClip)
        if (overlayTestLineEnabled) {
            trace = trace.copy(testLine = drawOverlayTestLine(canvas, table, transform, tableClip))
        }
        canvas.restore()
        if (debugEnabled) drawPipelinePanel(canvas, rendered, analysis, transform, trace)
        else drawStatus(canvas, analysis.status)
        emitRenderReport(rendered, analysis, trace)
    }

    private fun drawPath(
        canvas: Canvas,
        table: TableGeometry,
        transform: CaptureToOverlayTransform,
        trajectory: TrajectoryPath,
        color: Int,
        lineWidth: Float,
        confidence: Double,
        tableClip: RectF
    ): PathDrawTrace {
        if (trajectory.points.size < 2) return PathDrawTrace(points = trajectory.points.size)
        val path = Path()
        val mapped = trajectory.points.map { point -> mapPoint(table.toScreen(point), transform) }
        if (mapped.any { !it.x.isFinite() || !it.y.isFinite() }) {
            return PathDrawTrace(points = trajectory.points.size)
        }
        mapped.forEachIndexed { index, local ->
            if (index == 0) path.moveTo(local.x.toFloat(), local.y.toFloat())
            else path.lineTo(local.x.toFloat(), local.y.toFloat())
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(lineWidth)
        paint.color = color
        paint.alpha = (185 + confidence.coerceIn(0.0, 1.0) * 70).toInt().coerceIn(185, 255)
        canvas.drawPath(path, paint)
        val visible = mapped.count { point ->
            tableClip.contains(point.x.toFloat(), point.y.toFloat()) &&
                point.x >= 0.0 && point.y >= 0.0 && point.x < this.width && point.y < this.height
        }
        return PathDrawTrace(trajectory.points.size, canvasCalled = true, visiblePoints = visible)
    }

    private fun drawOverlayTestLine(
        canvas: Canvas,
        table: TableGeometry,
        transform: CaptureToOverlayTransform,
        tableClip: RectF
    ): PathDrawTrace {
        val start = mapPoint(table.toScreen(Vec2(0.18, 0.5)), transform)
        val end = mapPoint(table.toScreen(Vec2(0.82, 0.5)), transform)
        if (!start.x.isFinite() || !start.y.isFinite() || !end.x.isFinite() || !end.y.isFinite()) {
            return PathDrawTrace(points = 2)
        }
        paint.color = Color.rgb(0, 220, 255)
        paint.alpha = 255
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(3.5f)
        paint.pathEffect = DashPathEffect(floatArrayOf(dp(14f), dp(8f)), 0f)
        canvas.drawLine(start.x.toFloat(), start.y.toFloat(), end.x.toFloat(), end.y.toFloat(), paint)
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
        paint.textSize = dp(10f)
        paint.color = Color.BLACK
        paint.alpha = 220
        val label = "OVERLAY TEST LINE · NOT A PREDICTION"
        val labelWidth = paint.measureText(label)
        val labelLeft = ((start.x + end.x) / 2.0 - labelWidth / 2.0).toFloat()
        val labelTop = (start.y - dp(20f)).toFloat()
        canvas.drawRoundRect(labelLeft - dp(5f), labelTop - dp(12f), labelLeft + labelWidth + dp(5f),
            labelTop + dp(3f), dp(4f), dp(4f), paint)
        paint.color = Color.WHITE
        paint.alpha = 255
        canvas.drawText(label, labelLeft, labelTop, paint)
        val visible = listOf(start, end).count { point ->
            tableClip.contains(point.x.toFloat(), point.y.toFloat()) &&
                point.x >= 0.0 && point.y >= 0.0 && point.x < width && point.y < height
        }
        return PathDrawTrace(points = 2, canvasCalled = true, visiblePoints = visible)
    }

    private fun drawCushionContacts(
        canvas: Canvas,
        table: TableGeometry,
        transform: CaptureToOverlayTransform,
        trajectory: TrajectoryPath?,
        prefix: String,
        color: Int,
        tableClip: RectF
    ) {
        trajectory?.cushionContacts.orEmpty().forEachIndexed { index, point ->
            val local = mapPoint(table.toScreen(point), transform)
            paint.color = color
            paint.alpha = 245
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1.8f)
            canvas.drawCircle(local.x.toFloat(), local.y.toFloat(), dp(6f), paint)
            paint.style = Paint.Style.FILL
            paint.textSize = dp(9f)
            val labelX = if (local.x > tableClip.right - dp(28f)) local.x - dp(26f) else local.x + dp(8f)
            val labelY = if (local.y < tableClip.top + dp(14f)) local.y + dp(14f) else local.y - dp(4f)
            canvas.drawText("$prefix${index + 1}", labelX.toFloat(), labelY.toFloat(), paint)
        }
    }

    private fun drawDebugGeometry(
        canvas: Canvas,
        analysis: FrameAnalysis,
        table: TableGeometry,
        transform: CaptureToOverlayTransform,
        tableClip: RectF
    ) {
        paint.color = Color.MAGENTA
        paint.alpha = 220
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.5f)
        canvas.drawRect(tableClip, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = dp(9f)
        canvas.drawText(
            "TABLE ${table.bounds.left},${table.bounds.top} - ${table.bounds.right},${table.bounds.bottom}",
            tableClip.left + dp(3f), tableClip.top + dp(12f), paint
        )

        val cue = analysis.balls.firstOrNull { it.kind == BallKind.CUE }
        val aim = analysis.aim
        if (cue != null && aim != null) {
            val start = mapPoint(table.toScreen(cue.position), transform)
            val tableDirection = AimDirectionCoordinates.toTableNormalized(aim.direction, table.aspectRatio) ?: return
            val end = mapPoint(table.toScreen(cue.position + tableDirection * 0.18), transform)
            paint.color = Color.CYAN
            paint.alpha = 240
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1.5f)
            canvas.drawLine(start.x.toFloat(), start.y.toFloat(), end.x.toFloat(), end.y.toFloat(), paint)
        }
    }

    private fun drawPipelinePanel(
        canvas: Canvas,
        rendered: RenderFrame?,
        analysis: FrameAnalysis?,
        transform: CaptureToOverlayTransform? = null,
        trace: PredictionDrawTrace = PredictionDrawTrace()
    ) {
        val prediction = analysis?.prediction
        val cue = analysis?.balls?.firstOrNull { it.kind == BallKind.CUE }
        val aim = analysis?.aim
        val cueVisible = trace.cueInitial.canvasCalled && trace.cueInitial.visiblePoints > 0
        val objectVisible = trace.objectBall.canvasCalled && trace.objectBall.visiblePoints > 0
        val hasTarget = prediction?.objectBallId != null
        val hasObjectPath = (prediction?.objectPath?.points?.size ?: 0) >= 2
        val mappedFailure = prediction != null && hasTarget && hasObjectPath && (!cueVisible || !objectVisible)
        val blocked = prediction?.warning?.contains("blocked", ignoreCase = true) == true
        val lowConfidence = (prediction?.confidence ?: 0.0) < 0.55
        val state = when {
            prediction == null -> "RED · PREDICTION UNAVAILABLE"
            !hasTarget -> "RED · NO VALID TARGET COLLISION"
            mappedFailure -> "RED · PATH CLIPPED OR MAPPING INVALID"
            !hasObjectPath && analysis?.power == null -> "YELLOW · COLLISION GEOMETRY ONLY · POWER NOT DETECTED"
            lowConfidence || blocked || !hasObjectPath -> "YELLOW · CALCULATED, LOW CONFIDENCE / SHORT PATH"
            else -> "GREEN · PREDICTION PATHS DRAWN"
        }
        val reason = captureError ?: prediction?.warning ?: analysis?.status ?: "Waiting for the first captured frame."
        val mapped = if (rendered != null && transform != null) {
            "map=${decimal(transform.scaleX)},${decimal(transform.scaleY)} origin=${transform.overlayOriginX},${transform.overlayOriginY} image=${rendered.sourceWidth}x${rendered.sourceHeight} display=${rendered.displayWidth}x${rendered.displayHeight}"
        } else "map unavailable: waiting for a captured frame"
        val aimText = if (aim == null) "missing" else "valid m=${decimal(aim.direction.length())}"
        val calls = "Canvas cue=${trace.cueInitial.canvasCalled}/${trace.cueInitial.visiblePoints} object=${trace.objectBall.canvasCalled}/${trace.objectBall.visiblePoints} after=${trace.cueAfter.canvasCalled}/${trace.cueAfter.visiblePoints} test=${trace.testLine.canvasCalled}/${trace.testLine.visiblePoints}"
        val lines = listOf(
            state,
            "cue=${cue?.id ?: "missing"} aim=$aimText target=${prediction?.objectBallId ?: "none"} candidates=${analysis?.detectedCandidateCount ?: 0} accepted=${analysis?.balls?.size ?: 0}",
            "path points cue=${prediction?.cueInitialPath?.points?.size ?: 0} object=${prediction?.objectPath?.points?.size ?: 0} after=${prediction?.cueAfterPath?.points?.size ?: 0}",
            calls,
            mapped,
            "Power=${analysis?.power?.let { "${decimal(it.percentage)}% ${decimal(it.confidence * 100)}% confidence" } ?: "NOT DETECTED"}",
            "Static TEST LINE ${if (overlayTestLineEnabled) "ON · NOT A PREDICTION" else "off"}${if (analysis?.table == null) " · table bounds unavailable" else ""}",
            "Reason: ${reason.take(82)}"
        )
        paint.textSize = dp(8.5f)
        paint.style = Paint.Style.FILL
        val lineHeight = dp(10.5f)
        val top = dp(7f)
        val boxWidth = (lines.maxOf { paint.measureText(it) } + dp(12f)).coerceAtMost(width - dp(4f))
        val statusColor = when {
            state.startsWith("GREEN") -> Color.rgb(0, 90, 30)
            state.startsWith("YELLOW") -> Color.rgb(116, 83, 0)
            else -> Color.rgb(140, 0, 0)
        }
        paint.color = statusColor
        paint.alpha = 225
        canvas.drawRoundRect(dp(4f), top - dp(3f), boxWidth, top + lineHeight * lines.size, dp(4f), dp(4f), paint)
        paint.color = Color.WHITE
        paint.alpha = 250
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, dp(8f), top + lineHeight * (index + 1) - dp(2f), paint)
        }
    }

    private fun decimal(value: Double) = String.format(Locale.US, "%.3f", value)

    private fun emitRenderReport(rendered: RenderFrame, analysis: FrameAnalysis, trace: PredictionDrawTrace) {
        if (suppressRenderReport || !rendered.recordRenderDiagnostics) return
        val report = OverlayRenderReport(
            capturedAtMillis = analysis.capturedAtMillis,
            tableAvailable = analysis.table != null,
            cueBallId = analysis.balls.firstOrNull { it.kind == BallKind.CUE }?.id,
            aimMagnitude = analysis.aim?.direction?.length(),
            targetBallId = analysis.prediction?.objectBallId,
            cueInitial = PathRenderReport(trace.cueInitial.points, trace.cueInitial.canvasCalled, trace.cueInitial.visiblePoints),
            objectBall = PathRenderReport(trace.objectBall.points, trace.objectBall.canvasCalled, trace.objectBall.visiblePoints),
            cueAfter = PathRenderReport(trace.cueAfter.points, trace.cueAfter.canvasCalled, trace.cueAfter.visiblePoints),
            testLine = PathRenderReport(trace.testLine.points, trace.testLine.canvasCalled, trace.testLine.visiblePoints),
            testLineEnabled = overlayTestLineEnabled,
            powerPercentage = analysis.power?.percentage,
            powerConfidence = analysis.power?.confidence,
            powerSpeedWidthsPerSecond = analysis.power?.initialSpeedWidthsPerSecond,
            message = captureError ?: analysis.status
        )
        onRenderReport?.invoke(report)
    }

    private fun mapPoint(capturePoint: Vec2, transform: CaptureToOverlayTransform): Vec2 =
        transform.map(capturePoint)

    private fun drawMarker(canvas: Canvas, point: Vec2, color: Int, radius: Float) {
        paint.color = color
        paint.alpha = 245
        paint.style = Paint.Style.FILL
        canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), radius, paint)
    }

    private fun drawStatus(canvas: Canvas, status: String) {
        if (status.isBlank()) return
        val message = status.take(110)
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        paint.alpha = 145
        paint.textSize = dp(11f)
        val width = paint.measureText(message)
        canvas.drawRoundRect(dp(8f), dp(8f), width + dp(20f), dp(29f), dp(4f), dp(4f), paint)
        paint.color = Color.WHITE
        paint.alpha = 240
        canvas.drawText(message, dp(14f), dp(23f), paint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
