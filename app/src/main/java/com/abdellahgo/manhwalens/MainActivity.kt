package com.abdellahgo.manhwalens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.abdellahgo.manhwalens.learning.FrenchSpeech
import com.abdellahgo.manhwalens.learning.TranslationModels
import com.abdellahgo.manhwalens.scanner.ScannerService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var model: OcrViewModel
    private val speech by lazy { FrenchSpeech(this) }
    private var advanced by mutableStateOf(false)
    private var canShowOverlay by mutableStateOf(false)
    private val pickImage = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) model.importImage(uri)
    }
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        enableScanner()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        advanced = intent.getBooleanExtra("learning",false)
        model = ViewModelProvider(this)[OcrViewModel::class.java]
        setContent {
            val scannerEnabled by ScannerService.enabled.collectAsState()
            OcrScreen(
                model.state,
                advanced = advanced,
                leaveAdvanced = {
                    advanced = false
                    intent.removeExtra("learning")
                    moveTaskToBack(true)
                },
                canShowOverlay = canShowOverlay,
                scannerEnabled = scannerEnabled,
                toggleScanner = { toggleScanner(scannerEnabled) },
                chooseImage = { pickImage.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                speech = speech,
                prepareModels = { lifecycleScope.launch { TranslationModels.prepare(applicationContext) } },
            )
        }
        if (savedInstanceState == null) importShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        advanced = intent.getBooleanExtra("learning",false)
        importShare(intent)
    }

    override fun onResume() {
        super.onResume()
        canShowOverlay = Settings.canDrawOverlays(this)
        lifecycleScope.launch { TranslationModels.refresh() }
        if (!canShowOverlay && ScannerService.enabled.value) {
            stopService(Intent(this, ScannerService::class.java))
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && ScannerService.enabled.value) {
            runCatching { startService(Intent(this,ScannerService::class.java).setAction(ScannerService.ACTION_RETURN)) }
        }
    }

    override fun onDestroy() {
        speech.close()
        super.onDestroy()
    }

    private fun toggleScanner(enabled: Boolean) {
        if (enabled) {
            stopService(Intent(this, ScannerService::class.java))
        } else if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("asked_notifications", false)
        ) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notifications", true).apply()
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            enableScanner()
        }
    }

    private fun enableScanner() {
        if (!Settings.canDrawOverlays(this)) return
        try {
            ContextCompat.startForegroundService(
                this, Intent(this, ScannerService::class.java).setAction(ScannerService.ACTION_ENABLE)
            )
        } catch (_: RuntimeException) {
            Toast.makeText(this, R.string.scanner_start_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun importShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || intent.type?.startsWith("image/") != true) {
            return
        }
        model.importImage(runCatching { intent.sharedImage() }.getOrNull())
    }
}

@Suppress("DEPRECATION")
private fun Intent.sharedImage(): Uri? {
    val stream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
        getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
    }
    return stream ?: clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
}
