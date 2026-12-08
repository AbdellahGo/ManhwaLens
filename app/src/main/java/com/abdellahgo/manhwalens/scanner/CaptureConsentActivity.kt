package com.abdellahgo.manhwalens.scanner

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/** Keeps Android's consent UI anchored to an activity, including across rotation. */
class CaptureConsentActivity : ComponentActivity() {
    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (ScannerService.enabled.value) {
            startService(
                Intent(this, ScannerService::class.java).setAction(ScannerService.ACTION_CONSENT)
                    .putExtra(ScannerService.EXTRA_REQUEST, intent.getLongExtra(ScannerService.EXTRA_REQUEST, 0))
                    .putExtra(ScannerService.EXTRA_RESULT, result.resultCode)
                    .putExtra(ScannerService.EXTRA_CONSENT, result.data)
            )
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (!ScannerService.enabled.value) {
            finish()
            return
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        consent.launch(manager.createScreenCaptureIntent())
    }
}
