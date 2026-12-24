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
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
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
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var bubble: TextView? = null
    private var touchThroughLayer: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var captureEnabled = true
    private var lastSavedAt = 0L
    private var stopped = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        workerThread = HandlerThread("PoolCapture").apply { start() }
        worker = Handler(workerThread.looper)
        registerComponentCallbacks(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (projection != null) {
                    publishStatus("Overlay is already running.")
                    return START_NOT_STICKY
                }
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val resultData = getProjectionIntent(intent) ?: run {
                    publishStatus("Android did not provide screen capture permission data.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat()
                try {
                    val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    val mediaProjection = manager.getMediaProjection(resultCode, resultData)
                    projection = mediaProjection
                    mediaProjection.registerCallback(projectionCallback, worker)
                    addOverlayWindows()
                    startCapture(mediaProjection)
                    publishStatus("Capture running. Move the POOL bubble; tap it to pause or resume frame capture.")
                } catch (error: Exception) {
                    publishStatus("Could not start capture: ${error.message ?: error.javaClass.simpleName}")
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun getProjectionIntent(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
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
        if (!android.provider.Settings.canDrawOverlays(this)) {
            error("Overlay permission was removed before startup.")
        }

        val layer = object : View(this) {
            override fun onDraw(canvas: Canvas) {
                // Intentionally empty until detected input and calculated trajectories exist.
            }
        }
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
            title = "Pool Live Trainer transparent layer"
        }
        windowManager.addView(layer, layerParams)
        touchThroughLayer = layer

        val chip = TextView(this).apply {
            text = "POOL"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = bubbleBackground(enabled = true)
            elevation = dp(8).toFloat()
            contentDescription = "Pool Live Trainer capture control. Drag to move; tap to pause or resume capture."
        }
        val params = WindowManager.LayoutParams(
            dp(62),
            dp(62),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(150)
            title = "Pool Live Trainer bubble"
        }
        chip.setOnTouchListener(BubbleTouchListener(chip, params))
        windowManager.addView(chip, params)
        bubble = chip
        bubbleParams = params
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
                        params.x = (startX + dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        try { windowManager.updateViewLayout(view, params) } catch (_: Exception) { }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) toggleCapture()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> return true
            }
            return false
        }
    }

    private fun toggleCapture() {
        captureEnabled = !captureEnabled
        bubble?.apply {
            text = if (captureEnabled) "POOL" else "PAUSE"
            background = bubbleBackground(captureEnabled)
        }
        publishStatus(if (captureEnabled) "Frame capture resumed." else "Frame capture paused.")
    }

    private fun bubbleBackground(enabled: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (enabled) Color.rgb(20, 132, 72) else Color.rgb(92, 103, 96))
        setStroke(dp(2), Color.WHITE)
    }

    private fun startCapture(mediaProjection: MediaProjection) {
        val metrics = captureMetrics()
        val reader = newImageReader(metrics.widthPixels, metrics.heightPixels)
        imageReader = reader
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "PoolLiveTrainerCapture",
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            worker
        ) ?: error("Android did not create a virtual display.")
    }

    private fun newImageReader(width: Int, height: Int): ImageReader =
        ImageReader.newInstance(width.coerceAtLeast(1), height.coerceAtLeast(1), PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ source -> handleFrame(source) }, worker)
        }

    private fun captureMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        return metrics
    }

    private fun handleFrame(source: ImageReader) {
        val image = try { source.acquireLatestImage() } catch (_: Exception) { null } ?: return
        image.use {
            if (!captureEnabled) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastSavedAt < PREVIEW_INTERVAL_MS) return
            lastSavedAt = now
            try {
                savePreview(image)
            } catch (error: Exception) {
                publishStatus("Frame received, but preview save failed: ${error.message ?: "unknown error"}")
            }
        }
    }

    private fun savePreview(image: Image) {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val paddedWidth = rowStride / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        if (cropped !== padded) padded.recycle()
        val maxDimension = 900
        val scale = minOf(1f, maxDimension.toFloat() / maxOf(cropped.width, cropped.height))
        val output = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                cropped,
                (cropped.width * scale).toInt().coerceAtLeast(1),
                (cropped.height * scale).toInt().coerceAtLeast(1),
                true
            ).also { if (it !== cropped) cropped.recycle() }
        } else cropped

        val destination = File(filesDir, PREVIEW_FILE)
        val temporary = File(filesDir, "$PREVIEW_FILE.tmp")
        FileOutputStream(temporary).use { stream ->
            output.compress(Bitmap.CompressFormat.JPEG, 72, stream)
            stream.flush()
        }
        output.recycle()
        if (!temporary.renameTo(destination)) {
            temporary.copyTo(destination, overwrite = true)
            temporary.delete()
        }
        publishStatus("Capture running. Latest frame saved.", destination.absolutePath)
    }

    private fun publishStatus(message: String, previewPath: String? = null) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit().putString(PREF_STATUS, message).putBoolean(PREF_RUNNING, projection != null)
        if (previewPath != null) editor.putString(PREF_PREVIEW_PATH, previewPath)
        editor.apply()

        val update = Intent(ACTION_STATUS)
            .setPackage(packageName)
            .putExtra(EXTRA_STATUS, message)
        if (previewPath != null) update.putExtra(EXTRA_PREVIEW_PATH, previewPath)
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
            val oldReader = imageReader
            val newReader = newImageReader(metrics.widthPixels, metrics.heightPixels)
            imageReader = newReader
            display.resize(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
            display.surface = newReader.surface
            oldReader?.setOnImageAvailableListener(null, null)
            oldReader?.close()
            publishStatus("Screen orientation changed. Capture resized to ${metrics.widthPixels}×${metrics.heightPixels}.")
        } catch (error: Exception) {
            publishStatus("Could not resize capture after orientation change: ${error.message ?: "unknown error"}")
        }
    }

    override fun onLowMemory() = Unit
    override fun onTrimMemory(level: Int) = Unit

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pool Live Trainer capture",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Shown while the pool overlay and screen capture are running." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Pool Live Trainer is running")
            .setContentText("Screen capture and floating bubble are active.")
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
        removeWindow(touchThroughLayer)
        touchThroughLayer = null
        removeWindow(bubble)
        bubble = null
        workerThread.quitSafely()
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(PREF_RUNNING, false)
            .putString(PREF_STATUS, "Overlay stopped.")
            .apply()
        super.onDestroy()
    }

    private fun removeWindow(view: View?) {
        if (view == null) return
        try { windowManager.removeView(view) } catch (_: Exception) { }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.practice.pooloverlay.action.START"
        const val ACTION_STOP = "com.practice.pooloverlay.action.STOP"
        const val ACTION_STATUS = "com.practice.pooloverlay.action.STATUS"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        const val EXTRA_STATUS = "status"
        const val EXTRA_PREVIEW_PATH = "preview_path"
        const val PREFS = "pool_live_trainer"
        const val PREF_STATUS = "status"
        const val PREF_RUNNING = "running"
        const val PREF_PREVIEW_PATH = "preview_path"
        private const val CHANNEL_ID = "pool_capture"
        private const val NOTIFICATION_ID = 41
        private const val PREVIEW_FILE = "latest-screen-capture.jpg"
        private const val PREVIEW_INTERVAL_MS = 1_000L
    }
}
