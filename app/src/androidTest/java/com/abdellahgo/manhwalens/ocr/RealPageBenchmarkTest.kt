package com.abdellahgo.manhwalens.ocr

import android.graphics.BitmapFactory
import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mlkit.common.MlKitException
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in benchmark. Images and recognized text stay in the debug app's private directory. */
@RunWith(AndroidJUnit4::class)
class RealPageBenchmarkTest {
    @Test
    fun recognizeLocalPages() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realPageBenchmark") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val args = InstrumentationRegistry.getArguments()
        val directory = File(context.filesDir, if (args.getString("held") == "true") "held" else "ocr-lab")
        val images = File(directory, "input").walkTopDown()
            .filter { it.isFile && it.extension in setOf("png", "jpg") }
            .sortedWith(compareBy<File> { it.parentFile?.name != "full" }.thenBy { it.path }).toList()
        assertTrue("No local benchmark images", images.isNotEmpty())
        val production = InstrumentationRegistry.getArguments().getString("engine") == "production"
        val outputName = if (production) "production" else "mlkit"
        val tiny = args.getString("tiny") == "true"
        val side = args.getString("side")?.toInt() ?: if (tiny) 1600 else 2400
        require(side in 960..2400)
        val page = PageRecognizer(context, side, tiny)
        val latin = LatinTextRecognizer()
        val sampler = if (production) kotlin.concurrent.thread(isDaemon = true) {
            File(directory, "pss.txt").printWriter().use { out ->
                try {
                    while (!Thread.currentThread().isInterrupted) {
                        out.println(Debug.getPss())
                        out.flush()
                        Thread.sleep(100)
                    }
                } catch (_: InterruptedException) { /* finished */ }
            }
        } else null
        try {
            File(directory, "$outputName.jsonl").bufferedWriter().use { output ->
                for (file in images) {
                    val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path)) { file.name }
                    try {
                        if (production && file.parentFile?.name != "full") continue
                        val result = if (production) page.recognize(bitmap) else latin.recognize(bitmap)
                        if (production) check(result.engine == page.modelName)
                        val groups = classifyDialogues(groupDialogues(result), bitmap.width, bitmap.height,
                            pixel = bitmap::getPixel)
                        val entry = JSONObject().put("file", file.relativeTo(File(directory, "input")).invariantSeparatorsPath)
                            .put("text", result.text).put("engine", result.engine).put("ms", result.durationMillis)
                            .put("lines", JSONArray(result.blocks.flatMap { it.lines }.map(::lineJson)))
                            .put("groups", JSONArray(groups.map { group ->
                                JSONObject().put("kind", group.kind.name)
                                    .put("lines", JSONArray(group.dialogue.lines.map(::lineJson)))
                            }))
                        if (file.parentFile?.name == "full") entry.put("pssKB", Debug.getPss())
                        output.appendLine(entry.toString())
                        output.flush()
                    } catch (failure: MlKitException) {
                        if (bitmap.width >= 32 && bitmap.height >= 32) throw failure
                        val fileKey = file.relativeTo(File(directory, "input")).invariantSeparatorsPath
                        output.appendLine(JSONObject().put("file", fileKey).put("text", "").put("ms", 0)
                            .put("error", failure.message).put("lines", JSONArray()).toString())
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        } finally {
            sampler?.interrupt()
            page.close()
            latin.close()
        }
    }

    private fun lineJson(line: OcrLine): JSONObject {
        val box = line.bounds?.let { JSONArray(listOf(it.left, it.top, it.right, it.bottom)) }
        return JSONObject().put("text", line.text).put("box", box).put("confidence", line.confidence)
    }
}
