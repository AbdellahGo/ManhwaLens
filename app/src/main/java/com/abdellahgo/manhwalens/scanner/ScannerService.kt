package com.abdellahgo.manhwalens.scanner

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import com.abdellahgo.manhwalens.MainActivity
import com.abdellahgo.manhwalens.R
import com.abdellahgo.manhwalens.ocr.Dialogue
import com.abdellahgo.manhwalens.ocr.LatinTextRecognizer
import com.abdellahgo.manhwalens.ocr.groupDialogues
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScannerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val recognizerResource = lazy { LatinTextRecognizer() }
    private val recognizer by recognizerResource
    private lateinit var windows: ScannerWindows
    private var frames: ProjectionFrames? = null
    private var scan: Job? = null
    private var consentRequest: Long? = null
    private var consentTimeout: Job? = null
    private var lastFrame: Bitmap? = null
    private var lastResult: ScanResult? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windows = ScannerWindows(this, ::requestScan, ::dismiss, { stopSelf() })
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.scanner_channel), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_ENABLE -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                } else if (!running.value) {
                    startScanner()
                }
            }
            ACTION_CONSENT -> receiveConsent(intent)
            else -> if (!running.value) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startScanner() {
        try {
            foreground(projecting = false)
            windows.showButton()
            running.value = true
        } catch (_: RuntimeException) {
            stopSelf()
        }
    }

    private fun requestScan() {
        if (scan?.isActive == true || consentRequest != null) return
        lastFrame = null
        lastResult = null
        val active = frames
        if (active != null) {
            capture(active)
        } else {
            val request = SystemClock.elapsedRealtimeNanos()
            consentRequest = request
            consentTimeout = scope.launch {
                delay(120_000L)
                consentRequest = null
                draw { windows.showMessage(R.string.capture_denied) }
            }
            try {
                startActivity(
                    Intent(this, CaptureConsentActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(EXTRA_REQUEST, request)
                )
            } catch (_: RuntimeException) {
                clearConsent()
                draw { windows.showMessage(R.string.capture_unavailable) }
            }
        }
    }

    private fun receiveConsent(intent: Intent) {
        if (!running.value || consentRequest != intent.getLongExtra(EXTRA_REQUEST, 0L)) return
        clearConsent()
        val code = intent.getIntExtra(EXTRA_RESULT, Activity.RESULT_CANCELED)
        val consent = consentIntent(intent)
        if (code != Activity.RESULT_OK || consent == null) {
            draw { windows.showMessage(R.string.capture_denied) }
            return
        }
        val active = try {
            foreground(projecting = true)
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = checkNotNull(manager.getMediaProjection(code, consent))
            try {
                ProjectionFrames(this, projection, ::projectionStopped)
            } catch (error: RuntimeException) {
                projection.stop()
                throw error
            }
        } catch (_: RuntimeException) {
            foreground(projecting = false)
            draw { windows.showMessage(R.string.capture_unavailable) }
            return
        }
        frames = active
        capture(active)
    }

    private fun capture(active: ProjectionFrames) {
        scan = scope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            try {
                windows.hide()
                // Allow WindowManager's removal and the consent activity transition to be composed.
                delay(240)
                val frame = active.takeFrame()
                if (frame == null) {
                    draw { windows.showMessage(R.string.capture_unavailable) }
                } else {
                    val readerFrame = windows.readerArea(frame)
                    lastFrame = readerFrame
                    analyze(readerFrame, startedAt, frame.width, frame.height)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: CaptureNotVisible) {
                draw { windows.showMessage(R.string.capture_not_visible) }
            } catch (_: SecurityException) {
                endProjection()
                draw { windows.showMessage(R.string.capture_unavailable) }
            } catch (_: RuntimeException) {
                draw { windows.showMessage(R.string.capture_unavailable) }
            }
        }
    }

    private suspend fun analyze(
        bitmap: Bitmap,
        startedAt: Long,
        sourceWidth: Int = bitmap.width,
        sourceHeight: Int = bitmap.height,
    ) {
        draw { windows.showMessage(R.string.scanning_dialogue, busy = true) }
        val (groups, ocrTime) = try {
            withContext(Dispatchers.Default) {
                val result = recognizer.recognize(bitmap, sourceWidth, sourceHeight)
                groupDialogues(result) to result.durationMillis
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            draw { windows.showMessage(R.string.recognition_failed) }
            return
        }
        val scanTime = SystemClock.elapsedRealtime() - startedAt
        lastResult = ScanResult(groups, ocrTime, scanTime)
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Log.i("ManhwaScan", "cards=${groups.size} OCR=${ocrTime}ms scan=${scanTime}ms source=${sourceWidth}x$sourceHeight")
        }
        renderResults()
    }

    private fun renderResults() {
        val result = lastResult ?: return
        draw { windows.showResults(result.groups, result.ocrTime, result.scanTime, ::chooseRegion) }
    }

    private fun chooseRegion() {
        val image = lastFrame ?: return
        draw {
            windows.showRegion(image, ::renderResults) { crop ->
                if (scan?.isActive != true) {
                    scan = scope.launch { analyze(crop, SystemClock.elapsedRealtime()) }
                }
            }
        }
    }

    private fun dismiss() {
        lastFrame = null
        lastResult = null
        draw { windows.showButton() }
    }

    private fun projectionStopped() {
        scan?.cancel()
        endProjection()
        lastFrame = null
        lastResult = null
        draw { windows.showMessage(R.string.capture_stopped) }
    }

    private fun endProjection() {
        frames?.close()
        frames = null
        foreground(projecting = false)
    }

    private fun clearConsent() {
        consentTimeout?.cancel()
        consentTimeout = null
        consentRequest = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        frames?.onConfigurationChanged()
        draw { windows.fitToScreen() }
    }

    override fun onDestroy() {
        running.value = false
        clearConsent()
        scope.cancel()
        frames?.close()
        frames = null
        lastFrame = null
        lastResult = null
        runCatching { windows.hide() }
        if (recognizerResource.isInitialized()) recognizer.close()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private inline fun draw(update: () -> Unit) {
        if (!running.value) return
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        try {
            update()
        } catch (_: SecurityException) {
            stopSelf()
        } catch (_: WindowManager.BadTokenException) {
            stopSelf()
        }
    }

    private fun foreground(projecting: Boolean) {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ScannerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(if (projecting) R.string.scanner_session_active else R.string.scanner_waiting))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop_scanner), stop).build())
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = when {
                projecting -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                else -> 0
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private data class ScanResult(val groups: List<Dialogue>, val ocrTime: Long, val scanTime: Long)

    companion object {
        private const val CHANNEL_ID = "floating_scanner"
        private const val NOTIFICATION_ID = 1
        private val running = MutableStateFlow(false)
        val enabled = running.asStateFlow()
        const val ACTION_ENABLE = "com.abdellahgo.manhwalens.ENABLE_SCANNER"
        const val ACTION_STOP = "com.abdellahgo.manhwalens.STOP_SCANNER"
        internal const val ACTION_CONSENT = "com.abdellahgo.manhwalens.CAPTURE_CONSENT"
        internal const val EXTRA_REQUEST = "request"
        internal const val EXTRA_RESULT = "result"
        internal const val EXTRA_CONSENT = "consent"
    }
}

@Suppress("DEPRECATION")
private fun consentIntent(intent: Intent): Intent? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(ScannerService.EXTRA_CONSENT, Intent::class.java)
    } else {
        intent.getParcelableExtra(ScannerService.EXTRA_CONSENT)
    }
