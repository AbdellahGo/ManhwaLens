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
import com.abdellahgo.manhwalens.ocr.Dialogue
import com.abdellahgo.manhwalens.ocr.PageRecognizer
import com.abdellahgo.manhwalens.ocr.OcrResult
import com.abdellahgo.manhwalens.ocr.groupDialogues
import com.abdellahgo.manhwalens.ocr.importSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface OcrScreenState {
    data object Ready : OcrScreenState
    data object Processing : OcrScreenState
    data class Result(
        val image: Bitmap,
        val recognition: OcrResult,
        val dialogues: List<Dialogue>,
    ) : OcrScreenState
    data class Error(val message: Int) : OcrScreenState
}

class OcrViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val recognizer = PageRecognizer(application)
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
            val image = try {
                withContext(Dispatchers.IO) { decodeImage(resolver, uri) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state = OcrScreenState.Error(R.string.image_unavailable)
                return@launch
            }

            state = try {
                withContext(Dispatchers.Default) {
                    val recognition = recognizer.recognize(image.bitmap, image.width, image.height)
                    OcrScreenState.Result(image.bitmap, recognition, groupDialogues(recognition))
                }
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

private data class DecodedImage(val bitmap: Bitmap, val width: Int, val height: Int)

private fun decodeImage(resolver: ContentResolver, uri: Uri): DecodedImage {
    val source = ImageDecoder.createSource(resolver, uri)
    var width = 0
    var height = 0
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        width = info.size.width
        height = info.size.height
        val (targetWidth, targetHeight) = importSize(width, height)
        if (targetWidth != width || targetHeight != height) {
            decoder.setTargetSize(targetWidth, targetHeight)
        }
    }
    return DecodedImage(bitmap, width, height)
}
