package com.practice.pooloverlay

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var statusText: TextView
    private lateinit var preview: ImageView
    private lateinit var debugRecorder: DebugDataRecorder
    private var receiverRegistered = false
    private var waitingForOverlaySettings = false

    private val captureReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == OverlayService.ACTION_STATUS) {
                renderStatus(
                    intent.getStringExtra(OverlayService.EXTRA_STATUS)
                        ?: "Capture status changed."
                )
                intent.getStringExtra(OverlayService.EXTRA_PREVIEW_PATH)?.let(::showPreview)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        debugRecorder = DebugDataRecorder(this)
        buildScreen()
        renderStatus("Overlay stopped.")
        restorePreview()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(OverlayService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(captureReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(captureReceiver, filter)
        }
        receiverRegistered = true
        restorePreview()
        sendVisibilityAction(OverlayService.ACTION_ACTIVITY_VISIBLE)
    }

    override fun onResume() {
        super.onResume()
        if (waitingForOverlaySettings) {
            waitingForOverlaySettings = false
            if (Settings.canDrawOverlays(this)) requestCapturePermission()
            else renderStatus("Overlay permission was not granted.")
        }
    }

    override fun onStop() {
        sendVisibilityAction(OverlayService.ACTION_ACTIVITY_HIDDEN)
        if (receiverRegistered) {
            unregisterReceiver(captureReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(24))
            setBackgroundColor(Color.rgb(244, 247, 244))
        }
        page.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            val bars = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars())
            } else null
            @Suppress("DEPRECATION")
            val top = bars?.top ?: insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            val bottom = bars?.bottom ?: insets.systemWindowInsetBottom
            view.setPadding(
                dp(22),
                dp(24) + top,
                dp(22),
                dp(24) + bottom
            )
            insets
        }

        val title = TextView(this).apply {
            text = "Pool Live Trainer"
            textSize = 26f
            setTextColor(Color.rgb(24, 36, 29))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        page.addView(title)

        page.addView(TextView(this).apply {
            text = "Live vision · collision physics · three-cushion paths"
            textSize = 14f
            setTextColor(Color.rgb(89, 103, 94))
            setPadding(0, dp(5), 0, dp(18))
        })

        val instructions = TextView(this).apply {
            text = "Start the overlay and approve Android’s screen capture prompt. Open 8 Ball Pool and aim normally. The app reports detections and draws calculated paths only when the table, balls and visible aim guide pass confidence checks. Tap POOL to pause analysis."
            textSize = 15f
            setTextColor(Color.rgb(45, 58, 49))
            setPadding(dp(16), dp(15), dp(16), dp(15))
            setBackgroundColor(Color.WHITE)
        }
        page.addView(instructions, matchWidth())

        val debugEnabled = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_DEBUG, false)
        page.addView(CheckBox(this).apply {
            text = "Show alignment diagnostics"
            isChecked = debugEnabled
            setOnCheckedChangeListener { _, enabled -> setAlignmentDebugEnabled(enabled) }
        }, matchWidth())

        val testLineEnabled = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_TEST_LINE, false)
        page.addView(CheckBox(this).apply {
            text = "Show independent OVERLAY TEST LINE (not a prediction)"
            isChecked = testLineEnabled
            setOnCheckedChangeListener { _, enabled -> setOverlayTestLineEnabled(enabled) }
        }, matchWidth())

        val recordDebug = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_RECORD_DEBUG, false)
        page.addView(CheckBox(this).apply {
            text = "Record structured debug data (no screenshots)"
            isChecked = recordDebug
            setOnCheckedChangeListener { _, enabled -> setDebugRecordingEnabled(enabled) }
        }, matchWidth())

        page.addView(Button(this).apply {
            text = "SAVE DEBUG DATA"
            setOnClickListener { requestDebugFrameSave() }
        }, matchWidth())
        page.addView(Button(this).apply {
            text = "Copy latest coordinates"
            setOnClickListener { copyLatestCoordinates() }
        }, matchWidth())
        page.addView(Button(this).apply {
            text = "Export debug ZIP"
            setOnClickListener { chooseDebugExportDestination() }
        }, matchWidth())

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(17), 0, dp(7))
        }
        val startButton = Button(this).apply {
            text = "Start overlay"
            setOnClickListener { startOverlayFlow() }
        }
        val stopButton = Button(this).apply {
            text = "Stop"
            setOnClickListener { stopOverlay() }
        }
        actions.addView(startButton, LinearLayout.LayoutParams(0, dp(50), 1f))
        actions.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        actions.addView(stopButton, LinearLayout.LayoutParams(0, dp(50), 1f))
        page.addView(actions)

        statusText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(52, 69, 57))
            setPadding(dp(2), dp(6), dp(2), dp(14))
        }
        page.addView(statusText)

        page.addView(TextView(this).apply {
            text = "Latest screen capture"
            textSize = 18f
            setTextColor(Color.rgb(24, 36, 29))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(5), 0, dp(8))
        })
        preview = ImageView(this).apply {
            contentDescription = "Latest captured screen frame"
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.rgb(225, 231, 226))
            adjustViewBounds = true
            minimumHeight = dp(180)
        }
        page.addView(preview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(260)
        ))

        page.addView(TextView(this).apply {
            text = "Predictions use a zero-spin model with initial friction and cushion values. Game power, spin and cushion response are not calibrated; the confidence/status label reports uncertainty."
            textSize = 13f
            setTextColor(Color.rgb(105, 83, 44))
            setPadding(0, dp(12), 0, dp(3))
        })

        setContentView(ScrollView(this).apply { addView(page) })
    }

    private fun startOverlayFlow() {
        if (!Settings.canDrawOverlays(this)) {
            renderStatus("Allow “Display over other apps”, then return and tap Start overlay again.")
            waitingForOverlaySettings = true
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(settingsIntent)
            return
        }

        requestCapturePermission()
    }

    private fun requestCapturePermission() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
        renderStatus("Waiting for Android’s screen capture approval.")
    }

    @Deprecated("Uses the platform MediaProjection consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT) {
            if (resultCode == RESULT_OK && data?.data != null) exportDebugData(data.data!!)
            else renderStatus("Debug ZIP export was cancelled.")
            return
        }
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            renderStatus("Screen capture was not approved. The overlay was not started.")
            return
        }

        val serviceIntent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START
            putExtra(OverlayService.EXTRA_RESULT_CODE, resultCode)
            putExtra(OverlayService.EXTRA_RESULT_DATA, data)
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent)
        else startService(serviceIntent)
        renderStatus("Starting capture and the POOL bubble…")
    }

    private fun stopOverlay() {
        stopService(Intent(this, OverlayService::class.java))
        renderStatus("Overlay stopped.")
    }

    private fun setAlignmentDebugEnabled(enabled: Boolean) {
        getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE).edit()
            .putBoolean(OverlayService.PREF_DEBUG, enabled).apply()
        val running = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_RUNNING, false)
        if (running) {
            startService(Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_SET_DEBUG
                putExtra(OverlayService.EXTRA_DEBUG_ENABLED, enabled)
            })
        }
    }

    private fun setOverlayTestLineEnabled(enabled: Boolean) {
        getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE).edit()
            .putBoolean(OverlayService.PREF_TEST_LINE, enabled).apply()
        val running = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_RUNNING, false)
        if (running) {
            startService(Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_SET_TEST_LINE
                putExtra(OverlayService.EXTRA_TEST_LINE_ENABLED, enabled)
            })
        }
        renderStatus(if (enabled) "Independent dashed test line enabled; it does not use balls or physics." else "Overlay test line disabled.")
    }

    private fun setDebugRecordingEnabled(enabled: Boolean) {
        getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE).edit()
            .putBoolean(OverlayService.PREF_RECORD_DEBUG, enabled).apply()
        val running = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_RUNNING, false)
        if (running) {
            startService(Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_SET_RECORDING
                putExtra(OverlayService.EXTRA_RECORD_DEBUG, enabled)
            })
        }
        renderStatus(if (enabled) "Structured debug recording enabled. Screenshots remain off unless SAVE DEBUG DATA is pressed." else "Structured debug recording paused.")
    }

    private fun requestDebugFrameSave() {
        val running = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_RUNNING, false)
        if (!running) {
            renderStatus("Start screen capture before saving a debug frame.")
            return
        }
        startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_SAVE_DEBUG_DATA))
        renderStatus("Saving the next analyzed frame and one annotated screenshot locally.")
    }

    private fun copyLatestCoordinates() {
        val coordinates = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getString(OverlayService.PREF_COORDINATES, null)
        if (coordinates.isNullOrBlank()) {
            renderStatus("No analyzed frame coordinates are available yet.")
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Pool Live Trainer coordinates", coordinates))
        renderStatus("Latest raw and normalized coordinates copied to clipboard.")
    }

    private fun chooseDebugExportDestination() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "PoolLiveTrainer-debug-data.zip")
        }
        startActivityForResult(intent, REQUEST_EXPORT)
    }

    private fun exportDebugData(destination: Uri) {
        val running = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_RUNNING, false)
        if (running) {
            startService(Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_EXPORT_DEBUG_DATA
                putExtra(OverlayService.EXTRA_EXPORT_URI, destination)
            })
            renderStatus("Exporting local debug data to the selected ZIP…")
            return
        }
        renderStatus("Exporting local debug data…")
        Thread {
            try {
                val output = contentResolver.openOutputStream(destination)
                    ?: error("Could not open the selected ZIP destination.")
                val count = debugRecorder.exportTo(output)
                runOnUiThread { renderStatus("Exported $count local debug files. Nothing was uploaded.") }
            } catch (error: Exception) {
                runOnUiThread { renderStatus("Debug export failed: ${error.message ?: error.javaClass.simpleName}") }
            }
        }.start()
    }

    private fun sendVisibilityAction(action: String) {
        val isRunning = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
            .getBoolean(OverlayService.PREF_RUNNING, false)
        if (!isRunning) return
        startService(Intent(this, OverlayService::class.java).setAction(action))
    }

    private fun restorePreview() {
        val prefs = getSharedPreferences(OverlayService.PREFS, MODE_PRIVATE)
        renderStatus(prefs.getString(OverlayService.PREF_STATUS, "Overlay stopped.") ?: "Overlay stopped.")
        prefs.getString(OverlayService.PREF_PREVIEW_PATH, null)?.let(::showPreview)
    }

    private fun showPreview(path: String) {
        val bitmap = BitmapFactory.decodeFile(path) ?: return
        preview.setImageBitmap(bitmap)
    }

    private fun renderStatus(message: String) {
        if (::statusText.isInitialized) statusText.text = message
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val REQUEST_CAPTURE = 401
        private const val REQUEST_EXPORT = 402
    }
}
