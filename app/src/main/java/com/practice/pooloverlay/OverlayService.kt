package com.practice.pooloverlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

class OverlayService : Service(), ComponentCallbacks2 {
    private lateinit var windowManager: WindowManager
    private lateinit var workerThread: HandlerThread
    private lateinit var worker: Handler
    @Volatile private var analysisEngine = LiveAnalysisEngine()
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var renderer: PredictionRenderer? = null
    private var bubble: TextView? = null
    private var saveDataButton: TextView? = null
    private lateinit var debugRecorder: DebugDataRecorder
    private var analysisEnabled = true
    @Volatile private var activityVisible = true
    @Volatile private var debugRecordingEnabled = false
    @Volatile private var saveNextDebugFrame = false
    private var lastAnalysisAt = 0L
    private var lastPreviewAt = 0L
    private var lastStatusAt = 0L
    private var lastCoordinateSaveAt = 0L
    private var previewPath: String? = null
    private var stopped = false
    @Volatile private var captureDisplayWidth = 0
    @Volatile private var captureDisplayHeight = 0
    @Volatile private var captureDensityDpi = 0

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        workerThread = HandlerThread("PoolLiveTrainerVision").apply { start() }
        worker = Handler(workerThread.looper)
        debugRecorder = DebugDataRecorder(this)
        debugRecordingEnabled = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_RECORD_DEBUG, false)
        registerComponentCallbacks(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_ACTIVITY_VISIBLE -> {
                activityVisible = true
                renderer?.visibility = View.INVISIBLE
                return START_NOT_STICKY
            }
            ACTION_ACTIVITY_HIDDEN -> {
                activityVisible = false
                renderer?.visibility = View.VISIBLE
                return START_NOT_STICKY
            }
            ACTION_SET_DEBUG -> {
                val enabled = intent.getBooleanExtra(EXTRA_DEBUG_ENABLED, false)
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_DEBUG, enabled).apply()
                renderer?.debugEnabled = enabled
                return START_NOT_STICKY
            }
            ACTION_SET_TEST_LINE -> {
                val enabled = intent.getBooleanExtra(EXTRA_TEST_LINE_ENABLED, false)
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_TEST_LINE, enabled).apply()
                renderer?.overlayTestLineEnabled = enabled
                publishStatus(if (enabled) "Independent overlay test line enabled; it is not a prediction." else "Overlay test line disabled.")
                return START_NOT_STICKY
            }
            ACTION_SET_RECORDING -> {
                debugRecordingEnabled = intent.getBooleanExtra(EXTRA_RECORD_DEBUG, false)
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(PREF_RECORD_DEBUG, debugRecordingEnabled).apply()
                publishStatus(if (debugRecordingEnabled) "Structured debug data recording enabled locally." else "Structured debug data recording paused.")
                return START_NOT_STICKY
            }
            ACTION_SAVE_DEBUG_DATA -> {
                requestSaveDebugData()
                return START_NOT_STICKY
            }
            ACTION_EXPORT_DEBUG_DATA -> {
                val uri = getExportUri(intent)
                if (uri == null) {
                    publishStatus("Debug export destination was not provided.")
                    return START_NOT_STICKY
                }
                val shouldStopAfterExport = projection == null
                worker.post {
                    try {
                        val output = contentResolver.openOutputStream(uri)
                            ?: error("Android could not open the selected ZIP destination.")
                        val count = debugRecorder.exportTo(output)
                        publishStatus("Exported $count local debug files to the selected ZIP.")
                    } catch (error: Exception) {
                        publishStatus("Debug export failed: ${error.message ?: error.javaClass.simpleName}")
                    } finally {
                        if (shouldStopAfterExport) stopSelf()
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (projection != null) {
                    publishStatus("Overlay and capture are already running.")
                    return START_NOT_STICKY
                }
                val resultData = getProjectionIntent(intent) ?: run {
                    publishStatus("Android did not provide screen capture permission data.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!android.provider.Settings.canDrawOverlays(this)) {
                    publishStatus("Display over other apps permission is missing.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat()
                try {
                    val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    val mediaProjection = manager.getMediaProjection(
                        intent.getIntExtra(EXTRA_RESULT_CODE, 0), resultData
                    )
                    projection = mediaProjection
                    // Android 14+ requires this callback before createVirtualDisplay().
                    mediaProjection.registerCallback(projectionCallback, worker)
                    addOverlayWindows()
                    startCapture(mediaProjection)
                    publishStatus("Capture running. POOL bubble controls analysis; no line is shown without detections.")
                } catch (error: Exception) {
                    publishStatus("Could not start capture: ${error.message ?: error.javaClass.simpleName}")
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun getProjectionIntent(intent: Intent): Intent? = if (Build.VERSION.SDK_INT >= 33) {
        intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(EXTRA_RESULT_DATA)
    }

    private fun getExportUri(intent: Intent): Uri? = if (Build.VERSION.SDK_INT >= 33) {
        intent.getParcelableExtra(EXTRA_EXPORT_URI, Uri::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(EXTRA_EXPORT_URI)
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun addOverlayWindows() {
        val layer = PredictionRenderer(this)
        val layerParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 0.75f
            title = "Pool Live Trainer prediction layer"
        }
        windowManager.addView(layer, layerParams)
        renderer = layer
        layer.debugEnabled = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_DEBUG, false)
        layer.overlayTestLineEnabled = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_TEST_LINE, false)
        layer.onRenderReport = { report -> worker.post { debugRecorder.recordRenderReport(report) } }
        layer.visibility = if (activityVisible) View.INVISIBLE else View.VISIBLE

        val chip = TextView(this).apply {
            text = "POOL"
            textSize = 11f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = bubbleBackground(true)
            elevation = dp(8).toFloat()
            contentDescription = "Pool Live Trainer. Drag to move; tap to pause or resume analysis."
        }
        val bubbleParams = WindowManager.LayoutParams(
            dp(62), dp(62), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(150)
            title = "Pool Live Trainer bubble"
        }
        chip.setOnTouchListener(BubbleTouchListener(chip, bubbleParams))
        windowManager.addView(chip, bubbleParams)
        bubble = chip

        val saveChip = TextView(this).apply {
            text = "SAVE DATA"
            textSize = 10f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(android.graphics.Color.rgb(89, 54, 150))
                setStroke(dp(1), android.graphics.Color.WHITE)
            }
            elevation = dp(6).toFloat()
            contentDescription = "Save one structured debug frame and annotated screenshot locally."
            setOnClickListener { requestSaveDebugData() }
        }
        val saveParams = WindowManager.LayoutParams(
            dp(82), dp(38), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(216)
            title = "Pool Live Trainer save debug data button"
        }
        windowManager.addView(saveChip, saveParams)
        saveDataButton = saveChip
    }

    private fun requestSaveDebugData() {
        if (projection == null) {
            publishStatus("Start screen capture before saving debug data.")
            return
        }
        saveNextDebugFrame = true
        saveDataButton?.text = "WAIT…"
        publishStatus("Saving the next analyzed frame and one annotated screenshot on this device.")
    }

    private inner class BubbleTouchListener(
        private val view: View,
        private val params: WindowManager.LayoutParams
    ) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragged = false
        private val touchSlop = dp(7)

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragged = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) dragged = true
                    if (dragged) {
                        val maxX = (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0)
                        val maxY = (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0)
                        params.x = (startX + dx).coerceIn(0, maxX)
                        params.y = (startY + dy).coerceIn(0, maxY)
                        try { windowManager.updateViewLayout(view, params) } catch (_: Exception) { }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) toggleAnalysis()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> return true
            }
            return false
        }
    }

    private fun toggleAnalysis() {
        analysisEnabled = !analysisEnabled
        bubble?.apply {
            text = if (analysisEnabled) "POOL" else "PAUSE"
            background = bubbleBackground(analysisEnabled)
        }
        publishStatus(if (analysisEnabled) "Analysis resumed." else "Analysis paused; screen projection remains active.")
    }

    private fun bubbleBackground(enabled: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (enabled) android.graphics.Color.rgb(20, 132, 72) else android.graphics.Color.rgb(92, 103, 96))
        setStroke(dp(2), android.graphics.Color.WHITE)
    }

    private fun startCapture(mediaProjection: MediaProjection) {
        val metrics = captureMetrics()
        captureDisplayWidth = metrics.widthPixels
        captureDisplayHeight = metrics.heightPixels
        captureDensityDpi = metrics.densityDpi
        val reader = newImageReader(metrics.widthPixels, metrics.heightPixels)
        imageReader = reader
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "PoolLiveTrainerCapture", metrics.widthPixels, metrics.heightPixels, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, worker
        ) ?: error("Android did not create a virtual display.")
    }

    private fun newImageReader(width: Int, height: Int) =
        ImageReader.newInstance(width.coerceAtLeast(1), height.coerceAtLeast(1), PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener(::onImageAvailable, worker)
        }

    private fun captureMetrics(): android.util.DisplayMetrics {
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        return metrics
    }

    private fun onImageAvailable(source: ImageReader) {
        val image = try { source.acquireLatestImage() } catch (_: Exception) { null } ?: return
        var bitmap: Bitmap? = null
        try {
            if (!analysisEnabled || activityVisible) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastAnalysisAt < ANALYSIS_INTERVAL_MS) return
            lastAnalysisAt = now
            val captured = imageToBitmap(image)
            val frameBitmap = captured.bitmap
            bitmap = frameBitmap
            val analysis = analysisEngine.analyze(frameBitmap, now)
            val targetRenderer = renderer
            val displayWidth = captureDisplayWidth.takeIf { it > 0 } ?: captured.imageWidth
            val displayHeight = captureDisplayHeight.takeIf { it > 0 } ?: captured.imageHeight
            val saveSelected = saveNextDebugFrame
            if (saveSelected) saveNextDebugFrame = false
            val recordThisFrame = debugRecordingEnabled || saveSelected
            val screenshotSource = if (saveSelected) frameBitmap.copy(Bitmap.Config.ARGB_8888, false) else null
            val densityDpi = captureDensityDpi
            if (targetRenderer != null) targetRenderer.post {
                val transform = targetRenderer.submit(
                    analysis = analysis,
                    sourceWidth = captured.imageWidth,
                    sourceHeight = captured.imageHeight,
                    displayWidth = displayWidth,
                    displayHeight = displayHeight,
                    sourceOffsetX = captured.crop.left,
                    sourceOffsetY = captured.crop.top,
                    recordRenderDiagnostics = recordThisFrame
                )
                if (now - lastCoordinateSaveAt >= COORDINATE_SAVE_INTERVAL_MS) {
                    lastCoordinateSaveAt = now
                    val coordinates = debugRecorder.coordinateSummary(analysis, transform, densityDpi)
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_COORDINATES, coordinates).apply()
                }
                if (recordThisFrame) {
                    val annotatedScreenshot = screenshotSource?.let { targetRenderer.renderDiagnosticScreenshot(it) }
                    screenshotSource?.recycle()
                    worker.post {
                        try {
                            val frameId = debugRecorder.recordFrame(
                                analysis, transform, densityDpi, analysisEngine.physicsConfig, saveSelected
                            )
                            if (frameId != null && annotatedScreenshot != null) {
                                debugRecorder.saveScreenshot(frameId, annotatedScreenshot)
                            }
                            annotatedScreenshot?.recycle()
                            if (saveSelected) {
                                val message = if (frameId == null) "Debug recording reached its safety limit." else
                                    "Saved debug frame $frameId locally with its annotated screenshot."
                                publishStatus(message)
                                saveDataButton?.post {
                                    saveDataButton?.text = "SAVED"
                                    saveDataButton?.postDelayed({ saveDataButton?.text = "SAVE DATA" }, 1_500L)
                                }
                            }
                        } catch (error: Exception) {
                            annotatedScreenshot?.recycle()
                            val message = "Could not save debug data: ${error.message ?: error.javaClass.simpleName}"
                            publishStatus(message)
                            saveDataButton?.post { saveDataButton?.text = "SAVE DATA" }
                        }
                    }
                } else {
                    screenshotSource?.recycle()
                }
            } else {
                screenshotSource?.recycle()
            }
            val currentPreview = if (now - lastPreviewAt >= PREVIEW_INTERVAL_MS) {
                lastPreviewAt = now
                savePreview(frameBitmap).also { previewPath = it }
            } else null
            if (now - lastStatusAt >= STATUS_INTERVAL_MS || currentPreview != null) {
                lastStatusAt = now
                publishStatus(analysis.status, currentPreview)
            }
        } catch (error: Exception) {
            val message = "Screen frame processing failed: ${error.message ?: error.javaClass.simpleName}"
            publishStatus(message)
            val targetRenderer = renderer
            targetRenderer?.post { targetRenderer.reportCaptureError(message) }
        } finally {
            bitmap?.recycle()
            image.close()
        }
    }

    private data class CapturedFrame(
        val bitmap: Bitmap,
        val imageWidth: Int,
        val imageHeight: Int,
        val crop: Rect
    )

    private fun imageToBitmap(image: Image): CapturedFrame {
        val plane = image.planes.first()
        val pixelStride = plane.pixelStride
        val paddedWidth = plane.rowStride / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        val crop = Rect(image.cropRect)
        if (!crop.intersect(0, 0, image.width, image.height) || crop.isEmpty) {
            crop.set(0, 0, image.width, image.height)
        }
        val cropped = Bitmap.createBitmap(padded, crop.left, crop.top, crop.width(), crop.height())
        if (cropped !== padded) padded.recycle()
        return CapturedFrame(cropped, image.width, image.height, crop)
    }

    private fun savePreview(bitmap: Bitmap): String {
        val maxDimension = 900
        val scale = minOf(1.0, maxDimension.toDouble() / maxOf(bitmap.width, bitmap.height))
        val output = if (scale < 1.0) Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true
        ) else bitmap
        val destination = File(filesDir, PREVIEW_FILE)
        val temporary = File(filesDir, "$PREVIEW_FILE.tmp")
        try {
            FileOutputStream(temporary).use { stream ->
                output.compress(Bitmap.CompressFormat.JPEG, 72, stream)
                stream.flush()
            }
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }
        } finally {
            if (output !== bitmap) output.recycle()
        }
        return destination.absolutePath
    }

    private fun publishStatus(message: String, newPreviewPath: String? = null) {
        val path = newPreviewPath ?: previewPath
        val editor = getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PREF_STATUS, message)
            .putBoolean(PREF_RUNNING, projection != null)
        if (path != null) editor.putString(PREF_PREVIEW_PATH, path)
        editor.apply()
        val update = Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, message)
        if (path != null) update.putExtra(EXTRA_PREVIEW_PATH, path)
        sendBroadcast(update)
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (!stopped) {
                publishStatus("Android stopped screen capture. Start the overlay again to resume.")
                stopSelf()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val display = virtualDisplay ?: return
        try {
            val metrics = captureMetrics()
            captureDisplayWidth = metrics.widthPixels
            captureDisplayHeight = metrics.heightPixels
            captureDensityDpi = metrics.densityDpi
            val replacement = newImageReader(metrics.widthPixels, metrics.heightPixels)
            val old = imageReader
            imageReader = replacement
            display.resize(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
            display.surface = replacement.surface
            old?.setOnImageAvailableListener(null, null)
            old?.close()
            analysisEngine = LiveAnalysisEngine()
            publishStatus("Screen orientation changed; capture resized.")
        } catch (error: Exception) {
            publishStatus("Could not resize screen capture: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    override fun onLowMemory() = Unit
    override fun onTrimMemory(level: Int) = Unit

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Pool Live Trainer capture", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Shown while screen capture and the pool overlay are active."
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Pool Live Trainer is running")
            .setContentText("Screen analysis and floating POOL bubble are active.")
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    override fun onDestroy() {
        stopped = true
        unregisterComponentCallbacks(this)
        try { virtualDisplay?.release() } catch (_: Exception) { }
        virtualDisplay = null
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) { }
        try { imageReader?.close() } catch (_: Exception) { }
        imageReader = null
        try { projection?.unregisterCallback(projectionCallback) } catch (_: Exception) { }
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        renderer?.let { try { windowManager.removeView(it) } catch (_: Exception) { } }
        renderer = null
        bubble?.let { try { windowManager.removeView(it) } catch (_: Exception) { } }
        bubble = null
        saveDataButton?.let { try { windowManager.removeView(it) } catch (_: Exception) { } }
        saveDataButton = null
        workerThread.quitSafely()
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(PREF_RUNNING, false).putString(PREF_STATUS, "Overlay stopped.").apply()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.practice.pooloverlay.action.START"
        const val ACTION_STOP = "com.practice.pooloverlay.action.STOP"
        const val ACTION_STATUS = "com.practice.pooloverlay.action.STATUS"
        const val ACTION_ACTIVITY_VISIBLE = "com.practice.pooloverlay.action.ACTIVITY_VISIBLE"
        const val ACTION_ACTIVITY_HIDDEN = "com.practice.pooloverlay.action.ACTIVITY_HIDDEN"
        const val ACTION_SET_DEBUG = "com.practice.pooloverlay.action.SET_DEBUG"
        const val ACTION_SET_TEST_LINE = "com.practice.pooloverlay.action.SET_TEST_LINE"
        const val ACTION_SET_RECORDING = "com.practice.pooloverlay.action.SET_RECORDING"
        const val ACTION_SAVE_DEBUG_DATA = "com.practice.pooloverlay.action.SAVE_DEBUG_DATA"
        const val ACTION_EXPORT_DEBUG_DATA = "com.practice.pooloverlay.action.EXPORT_DEBUG_DATA"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val EXTRA_DEBUG_ENABLED = "debug_enabled"
        const val EXTRA_TEST_LINE_ENABLED = "test_line_enabled"
        const val EXTRA_RECORD_DEBUG = "record_debug"
        const val EXTRA_EXPORT_URI = "export_uri"
        const val EXTRA_STATUS = "status"
        const val EXTRA_PREVIEW_PATH = "preview_path"
        const val PREFS = "pool_live_trainer"
        const val PREF_STATUS = "status"
        const val PREF_RUNNING = "running"
        const val PREF_PREVIEW_PATH = "preview_path"
        const val PREF_DEBUG = "alignment_debug"
        const val PREF_TEST_LINE = "overlay_test_line"
        const val PREF_RECORD_DEBUG = "record_debug_data"
        const val PREF_COORDINATES = "latest_coordinates"
        private const val CHANNEL_ID = "pool_capture"
        private const val NOTIFICATION_ID = 41
        private const val PREVIEW_FILE = "latest-screen-capture.jpg"
        private const val ANALYSIS_INTERVAL_MS = 180L
        private const val PREVIEW_INTERVAL_MS = 1_000L
        private const val STATUS_INTERVAL_MS = 400L
        private const val COORDINATE_SAVE_INTERVAL_MS = 1_000L
    }
}
