package com.abdellahgo.manhwalens

import android.app.Application
import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.abdellahgo.manhwalens.ocr.LatinTextRecognizer
import com.abdellahgo.manhwalens.ocr.OcrResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal sealed interface OcrScreenState {
    data object Ready : OcrScreenState
    data object Processing : OcrScreenState
    data class Result(val image: Bitmap, val recognition: OcrResult) : OcrScreenState
    data class Error(val message: Int) : OcrScreenState
}

class OcrViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val recognizer = LatinTextRecognizer()
    private var scan: Job? = null

    internal var state by mutableStateOf<OcrScreenState>(OcrScreenState.Ready)
        private set

    fun importImage(uri: Uri?) {
        scan?.cancel()
        if (uri?.scheme != ContentResolver.SCHEME_CONTENT) {
            state = OcrScreenState.Error(R.string.image_unavailable)
            return
        }

        state = OcrScreenState.Processing
        scan = viewModelScope.launch {
            val bitmap = try {
                withContext(Dispatchers.IO) { decodeImage(resolver, uri) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state = OcrScreenState.Error(R.string.image_unavailable)
                return@launch
            }

            state = try {
                val recognition = withContext(Dispatchers.Default) { recognizer.recognize(bitmap) }
                OcrScreenState.Result(bitmap, recognition)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                OcrScreenState.Error(R.string.recognition_failed)
            }
        }
    }

    override fun onCleared() {
        recognizer.close()
        super.onCleared()
    }
}

private const val MAX_IMAGE_SIDE = 3200

private fun decodeImage(resolver: ContentResolver, uri: Uri): Bitmap {
    val source = ImageDecoder.createSource(resolver, uri)
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val (width, height) = info.size.let { it.width to it.height }
        val longestSide = maxOf(width, height)
        if (longestSide > MAX_IMAGE_SIDE) {
            val scale = MAX_IMAGE_SIDE.toDouble() / longestSide
            decoder.setTargetSize(
                (width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
}
