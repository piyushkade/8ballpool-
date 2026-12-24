package com.practice.pooloverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

class PredictionRenderer(context: Context) : View(context) {
    private data class RenderFrame(
        val analysis: FrameAnalysis,
        val sourceWidth: Int,
        val sourceHeight: Int,
        val displayWidth: Int,
        val displayHeight: Int,
        val sourceOffsetX: Int,
        val sourceOffsetY: Int
    )

    @Volatile private var frame: RenderFrame? = null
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
    ) {
        frame = RenderFrame(
            analysis, sourceWidth, sourceHeight, displayWidth, displayHeight, sourceOffsetX, sourceOffsetY
        )
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rendered = frame ?: return
        val analysis = rendered.analysis
        val location = IntArray(2)
        getLocationOnScreen(location)
        val transform = try {
            CaptureToOverlayTransform(
                sourceWidth = rendered.sourceWidth,
                sourceHeight = rendered.sourceHeight,
                displayWidth = rendered.displayWidth,
                displayHeight = rendered.displayHeight,
                overlayOriginX = location[0],
                overlayOriginY = location[1],
                sourceOffsetX = rendered.sourceOffsetX,
                sourceOffsetY = rendered.sourceOffsetY
            )
        } catch (_: IllegalArgumentException) {
            drawStatus(canvas, "Invalid capture/overlay geometry.")
            return
        }
        val table = analysis.table ?: return drawStatus(canvas, analysis.status)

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
        if (prediction != null && prediction.confidence >= 0.24) {
            drawPath(canvas, table, transform, prediction.cueInitialPath, Color.rgb(35, 230, 90), 2.2f)
            prediction.objectPath?.let { drawPath(canvas, table, transform, it, Color.rgb(250, 218, 32), 2.2f) }
            prediction.cueAfterPath?.let { drawPath(canvas, table, transform, it, Color.rgb(40, 135, 255), 2.2f) }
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
        if (debugEnabled) drawDebugPanel(canvas, rendered, transform, table)
    }

    private fun drawPath(
        canvas: Canvas,
        table: TableGeometry,
        transform: CaptureToOverlayTransform,
        trajectory: TrajectoryPath,
        color: Int,
        width: Float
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
        paint.alpha = 220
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

    private fun drawDebugPanel(
        canvas: Canvas,
        rendered: RenderFrame,
        transform: CaptureToOverlayTransform,
        table: TableGeometry
    ) {
        val lines = listOf(
            "capture ${rendered.sourceWidth}x${rendered.sourceHeight}  display ${rendered.displayWidth}x${rendered.displayHeight}",
            "overlay origin ${transform.overlayOriginX},${transform.overlayOriginY}  scale ${"%.4f".format(transform.scaleX)},${"%.4f".format(transform.scaleY)}",
            "table ${table.bounds.width()}x${table.bounds.height()}  confidence ${"%.2f".format(table.confidence)}"
        )
        paint.textSize = dp(9f)
        paint.style = Paint.Style.FILL
        val lineHeight = dp(13f)
        val top = (height - dp(8f) - lineHeight * lines.size).coerceAtLeast(dp(4f))
        val boxWidth = lines.maxOf { paint.measureText(it) } + dp(12f)
        paint.color = Color.BLACK
        paint.alpha = 190
        canvas.drawRoundRect(dp(4f), top - dp(3f), boxWidth, height - dp(4f), dp(4f), dp(4f), paint)
        paint.color = Color.WHITE
        paint.alpha = 245
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, dp(8f), top + lineHeight * (index + 1) - dp(2f), paint)
        }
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
