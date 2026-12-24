package com.practice.pooloverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import java.util.Locale
import kotlin.math.roundToInt

class PredictionRenderer(context: Context) : View(context) {
    private data class RenderFrame(
        val analysis: FrameAnalysis,
        val sourceWidth: Int,
        val sourceHeight: Int,
        val displayWidth: Int,
        val displayHeight: Int,
        val sourceOffsetX: Int,
        val sourceOffsetY: Int,
        val transform: CaptureToOverlayTransform
    )

    @Volatile private var frame: RenderFrame? = null
    @Volatile private var captureError: String? = null
    @Volatile var debugEnabled = false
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
        sourceOffsetY: Int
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
            sourceOffsetX, sourceOffsetY, transform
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
        draw(canvas)
        canvas.restore()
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
            drawStatus(canvas, analysis.status)
            if (debugEnabled) drawPipelinePanel(canvas, rendered, analysis)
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
            if (debugEnabled) {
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
            drawPath(canvas, table, transform, prediction.cueInitialPath, Color.rgb(0, 255, 95), 3.6f, prediction.confidence)
            prediction.objectPath?.let { drawPath(canvas, table, transform, it, Color.rgb(255, 245, 0), 3.6f, prediction.confidence) }
            prediction.cueAfterPath?.let { drawPath(canvas, table, transform, it, Color.rgb(255, 70, 220), 3.6f, prediction.confidence) }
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
        canvas.restore()
        drawStatus(canvas, analysis.status)
        if (debugEnabled) drawPipelinePanel(canvas, rendered, analysis, transform)
    }

    private fun drawPath(
        canvas: Canvas,
        table: TableGeometry,
        transform: CaptureToOverlayTransform,
        trajectory: TrajectoryPath,
        color: Int,
        width: Float,
        confidence: Double
    ) {
        if (trajectory.points.size < 2) return
        val path = Path()
        trajectory.points.forEachIndexed { index, point ->
            val local = mapPoint(table.toScreen(point), transform)
            if (index == 0) path.moveTo(local.x.toFloat(), local.y.toFloat())
            else path.lineTo(local.x.toFloat(), local.y.toFloat())
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(width)
        paint.color = color
        paint.alpha = (185 + confidence.coerceIn(0.0, 1.0) * 70).toInt().coerceIn(185, 255)
        canvas.drawPath(path, paint)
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
            val end = mapPoint(table.toScreen(cue.position + aim.direction * 0.18), transform)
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
        transform: CaptureToOverlayTransform? = null
    ) {
        val prediction = analysis?.prediction
        val cue = analysis?.balls?.firstOrNull { it.kind == BallKind.CUE }
        val targetSelected = prediction?.objectBallId != null
        val cushionCount = prediction?.objectPath?.cushionContacts.orEmpty().size +
            prediction?.cueAfterPath?.cushionContacts.orEmpty().size
        val reason = captureError ?: analysis?.status ?: "Waiting for the first captured frame."
        val lines = mutableListOf(
            "Capture frame: ${if (rendered == null) "NO" else "YES"} · bitmap: ${if (rendered == null) "NO" else "YES"} · analysis: ${if (analysis == null) "NO" else "YES"}",
            "Table: ${if (analysis?.table != null) "YES" else "NO"} · balls: ${analysis?.balls?.size ?: 0} · cue: ${if (cue == null) "NO" else "YES"}",
            "Cue direction: ${if (analysis?.aim == null) "NO" else "YES"} · target: ${if (targetSelected) "YES" else "NO"} · prediction: ${if (prediction == null) "NO" else "YES"}",
            "Cue points: ${prediction?.cueInitialPath?.points?.size ?: 0}+${prediction?.cueAfterPath?.points?.size ?: 0} · object points: ${prediction?.objectPath?.points?.size ?: 0}",
            "Prediction confidence: ${prediction?.confidence?.let(::decimal) ?: "n/a"} · cushions: $cushionCount · overlay drawing executed: YES",
            if (rendered != null && transform != null) {
                "Image ${rendered.sourceWidth}x${rendered.sourceHeight} · crop ${rendered.sourceOffsetX},${rendered.sourceOffsetY} · display ${rendered.displayWidth}x${rendered.displayHeight} · ${resources.displayMetrics.densityDpi}dpi"
            } else "Capture/overlay map: waiting for first analyzed frame",
            "Reason: ${reason.take(90)}"
        )
        val table = analysis?.table
        if (table != null && rendered != null && transform != null) {
            val offsetX = transform.sourceOffsetX
            val offsetY = transform.sourceOffsetY
            lines += "TABLE raw capture px L${table.bounds.left + offsetX} T${table.bounds.top + offsetY} R${table.bounds.right + offsetX} B${table.bounds.bottom + offsetY}"
            lines += "TABLE table-local norm L=0.000 T=0.000 R=1.000 B=1.000 · overlay origin ${transform.overlayOriginX},${transform.overlayOriginY}"
            lines += "PREDICTION TARGET id=${prediction?.objectBallId ?: "none"}"
            analysis.balls.forEach { ball ->
                val label = if (ball.kind == BallKind.CUE) "CUE B${ball.id}" else "BALL B${ball.id}"
                lines += coordinateLine(label, ball.position, ball.radius * table.bounds.width(), table, transform)
            }
            analysis.aim?.let { aim ->
                lines += "AIM norm x=${decimal(aim.direction.x)} y=${decimal(aim.direction.y)} conf=${decimal(aim.confidence)} target=B${aim.targetBallId ?: "?"}"
            }
            prediction?.ghostBallPoint?.let { lines += coordinateLine("GHOST", it, table.ballRadiusPx, table, transform) }
            prediction?.collisionPoint?.let { lines += coordinateLine("HIT", it, null, table, transform) }
            prediction?.objectPath?.cushionContacts.orEmpty().forEachIndexed { index, point ->
                lines += coordinateLine("C${index + 1}", point, null, table, transform)
            }
            prediction?.cueAfterPath?.cushionContacts.orEmpty().forEachIndexed { index, point ->
                lines += coordinateLine("Q${index + 1}", point, null, table, transform)
            }
        }
        paint.textSize = dp(8.5f)
        paint.style = Paint.Style.FILL
        val lineHeight = dp(10.5f)
        val top = (height - dp(8f) - lineHeight * lines.size).coerceAtLeast(dp(4f))
        val boxWidth = (lines.maxOf { paint.measureText(it) } + dp(12f)).coerceAtMost(width - dp(4f))
        paint.color = Color.BLACK
        paint.alpha = 190
        canvas.drawRoundRect(dp(4f), top - dp(3f), boxWidth, height - dp(4f), dp(4f), dp(4f), paint)
        paint.color = Color.WHITE
        paint.alpha = 245
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, dp(8f), top + lineHeight * (index + 1) - dp(2f), paint)
        }
    }

    private fun coordinateLine(
        label: String,
        normalized: Vec2,
        radiusImagePx: Double?,
        table: TableGeometry,
        transform: CaptureToOverlayTransform
    ): String {
        val frame = table.toScreen(normalized)
        val imageX = (frame.x + transform.sourceOffsetX).roundToInt()
        val imageY = (frame.y + transform.sourceOffsetY).roundToInt()
        val overlay = transform.map(frame)
        val radius = radiusImagePx?.let { " r=${it.roundToInt()}px/${decimal(it / table.bounds.width())}" } ?: ""
        return "$label rawPx($imageX,$imageY) tableNorm(${decimal(normalized.x)},${decimal(normalized.y)}) overlayPx(${overlay.x.roundToInt()},${overlay.y.roundToInt()})$radius"
    }

    private fun decimal(value: Double) = String.format(Locale.US, "%.3f", value)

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
