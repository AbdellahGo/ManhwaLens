package com.abdellahgo.manhwalens.cloud

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import com.abdellahgo.manhwalens.ocr.*
import java.io.ByteArrayOutputStream
import org.json.JSONObject

internal const val BOUNDARY = "ManhwaLens-42e5d91e38"

internal fun testBitmap() = Bitmap.createBitmap(420,120,Bitmap.Config.ARGB_8888).also {
    it.eraseColor(Color.WHITE)
    Canvas(it).drawText("Bonjour",20f,85f,Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 64f })
}

internal fun prepareImage(bitmap: Bitmap, area: PixelBounds?): ByteArray {
    val crop = area?.let { Bitmap.createBitmap(bitmap,it.left,it.top,it.width,it.height) } ?: bitmap
    val file = ByteArrayOutputStream()
    try {
        for (quality in listOf(94,88,82)) {
            file.reset()
            check(crop.compress(Bitmap.CompressFormat.JPEG,quality,file))
            if (file.size() < 995000) break
        }
        if (file.size() >= 995000) throw CloudError("Image too large. Select a smaller area")
    } finally {
        if (crop !== bitmap) crop.recycle()
    }
    val prefix = buildString {
        for ((name,value) in mapOf("OCREngine" to "2", "language" to "auto", "isOverlayRequired" to "true")) {
            append("--$BOUNDARY\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
        }
        append("--$BOUNDARY\r\nContent-Disposition: form-data; name=\"file\"; filename=\"area.jpg\"\r\n")
        append("Content-Type: image/jpeg\r\n\r\n")
    }
    return ByteArrayOutputStream(file.size()+600).apply {
        write(prefix.toByteArray())
        file.writeTo(this)
        write("\r\n--$BOUNDARY--\r\n".toByteArray())
    }.toByteArray()
}

internal fun parseImage(reply: JSONObject, width: Int, height: Int, area: PixelBounds?): OcrResult {
    if (reply.optBoolean("IsErroredOnProcessing") || reply.optInt("OCRExitCode") != 1) {
        val message = reply.optString("ErrorMessage").lowercase()
        throw when {
            "limit" in message || "quota" in message -> CloudError("OCR limit reached",3600)
            "key" in message -> CloudError("Key rejected",300)
            else -> CloudError("OCR failed or incomplete")
        }
    }
    val region = area ?: PixelBounds(0,0,width,height)
    val page = reply.getJSONArray("ParsedResults").getJSONObject(0)
    check(page.getInt("FileParseExitCode") == 1)
    val lines = page.getJSONObject("TextOverlay").getJSONArray("Lines")
    if (lines.length() == 0) throw CloudError("No located text")
    val blocks = List(lines.length()) { i ->
        val item = lines.getJSONObject(i)
        val words = item.getJSONArray("Words")
        val elements = List(words.length()) { j ->
            val w = words.getJSONObject(j)
            val x = w.getInt("Left") + region.left
            val y = w.getInt("Top") + region.top
            val b = PixelBounds(x,y,x+w.getInt("Width"),y+w.getInt("Height"))
            check(b.width > 0 && b.height > 0 && x >= region.left && y >= region.top &&
                b.right <= region.right && b.bottom <= region.bottom)
            OcrElement(w.get("WordText") as String,b,null)
        }
        val boxes = elements.map { checkNotNull(it.bounds) }
        val bounds = PixelBounds(boxes.minOf { it.left },boxes.minOf { it.top },
            boxes.maxOf { it.right },boxes.maxOf { it.bottom })
        val text = item.get("LineText") as String
        check(text.isNotBlank())
        OcrBlock(text,bounds,listOf(OcrLine(text,bounds,elements)))
    }
    return OcrResult(page.get("ParsedText") as String,blocks,width,height,0,engine=Provider.OCR.title)
}

internal suspend fun ProviderApi.scan(bitmap: Bitmap, area: PixelBounds?, local: suspend () -> OcrResult): OcrResult {
    val p = Provider.OCR
    if (!settings.useRemote(p)) return local()
    val start = SystemClock.elapsedRealtime()
    return try {
        val result = request(p) { image(it,bitmap,area) }
        result.copy(durationMillis = SystemClock.elapsedRealtime()-start)
    } catch (failure: CloudError) {
        currentCoroutineContext().ensureActive()
        if (!settings.fallback) throw failure
        val result = local()
        result.copy(engine = result.engine + " · fallback (" + failure.reason + ")")
    }
}
