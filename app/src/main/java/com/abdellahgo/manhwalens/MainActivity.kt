package com.abdellahgo.manhwalens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.lifecycle.ViewModelProvider

class MainActivity : ComponentActivity() {
    private lateinit var model: OcrViewModel
    private val pickImage = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) model.importImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model = ViewModelProvider(this)[OcrViewModel::class.java]
        setContent {
            OcrScreen(model.state) {
                pickImage.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }
        }
        if (savedInstanceState == null) importShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        importShare(intent)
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
