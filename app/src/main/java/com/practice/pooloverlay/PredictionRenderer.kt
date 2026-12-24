package com.practice.pooloverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

class PredictionRenderer(context: Context) : View(context) {
    @Volatile private var frame: FrameAnalysis? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun submit(analysis: FrameAnalysis) {
        frame = analysis
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val analysis = frame ?: return
        val table = analysis.table ?: return drawStatus(canvas, analysis.status)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.5f)
        for (ball in analysis.balls) {
            if (ball.confidence < 0.35) continue
            val screen = table.toScreen(ball.position)
            paint.color = when (ball.kind) {
                BallKind.CUE -> Color.WHITE
                BallKind.EIGHT -> Color.BLACK
                BallKind.STRIPED -> Color.YELLOW
                BallKind.SOLID -> Color.GREEN
                BallKind.UNKNOWN -> Color.LTGRAY
            }
            paint.alpha = (ball.confidence * 220).toInt().coerceIn(55, 220)
            canvas.drawCircle(screen.x.toFloat(), screen.y.toFloat(), table.ballRadiusPx.toFloat(), paint)
        }

        val prediction = analysis.prediction
        if (prediction != null && prediction.confidence >= 0.24) {
            drawPath(canvas, table, prediction.cueInitialPath, Color.rgb(35, 230, 90), 2.2f)
            prediction.objectPath?.let { drawPath(canvas, table, it, Color.rgb(250, 218, 32), 2.2f) }
            prediction.cueAfterPath?.let { drawPath(canvas, table, it, Color.rgb(40, 135, 255), 2.2f) }
            prediction.collisionPoint?.let { point ->
                val screen = table.toScreen(point)
                paint.color = Color.RED
                paint.alpha = 245
                paint.style = Paint.Style.FILL
                canvas.drawCircle(screen.x.toFloat(), screen.y.toFloat(), dp(4f), paint)
            }
            prediction.objectPath?.cushionContacts.orEmpty().forEach { point ->
                val screen = table.toScreen(point)
                paint.color = Color.WHITE
                paint.alpha = 230
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(screen.x.toFloat(), screen.y.toFloat(), dp(5f), paint)
            }
            prediction.objectPath?.pocketId?.let { pocketId ->
                table.pockets.firstOrNull { it.id == pocketId }?.center?.let { point ->
                    val screen = table.toScreen(point)
                    paint.color = Color.rgb(255, 140, 0)
                    paint.alpha = 240
                    paint.style = Paint.Style.STROKE
                    canvas.drawCircle(screen.x.toFloat(), screen.y.toFloat(), dp(9f), paint)
                }
            }
        }
        drawStatus(canvas, analysis.status)
    }

    private fun drawPath(canvas: Canvas, table: TableGeometry, trajectory: TrajectoryPath, color: Int, width: Float) {
        if (trajectory.points.size < 2) return
        val path = Path()
        trajectory.points.forEachIndexed { index, point ->
            val screen = table.toScreen(point)
            if (index == 0) path.moveTo(screen.x.toFloat(), screen.y.toFloat())
            else path.lineTo(screen.x.toFloat(), screen.y.toFloat())
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(width)
        paint.color = color
        paint.alpha = 205
        canvas.drawPath(path, paint)
    }

    private fun drawStatus(canvas: Canvas, status: String) {
        if (status.isBlank()) return
        val message = status.take(110)
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        paint.alpha = 135
        val size = dp(11f)
        paint.textSize = size
        val width = paint.measureText(message)
        canvas.drawRoundRect(dp(8f), dp(8f), width + dp(20f), dp(29f), dp(4f), dp(4f), paint)
        paint.color = Color.WHITE
        paint.alpha = 240
        canvas.drawText(message, dp(14f), dp(23f), paint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
