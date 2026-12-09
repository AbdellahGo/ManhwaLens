package com.paddle.ocr.benchmark

import android.graphics.BitmapFactory
import android.os.Debug
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.util.OpenCVUtils
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BenchmarkTest {
    @Test fun runModels() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(OpenCVUtils.init(ctx)) { "OpenCV JNI did not initialize" }
        val run = InstrumentationRegistry.getArguments().getString("variant") ?: "v6"
        val side = InstrumentationRegistry.getArguments().getString("maxSide")?.toInt()
        val tiny = run == "v6"
        val v5 = run == "v5"
        val config = PaddleOCRConfig(
            detLimitSideLen = side ?: 64,
            detLimitType = if (side == null) "min" else "max",
            detThresh = if (v5) 0.3f else 0.2f,
            detBoxThresh = if (v5) 0.6f else if (tiny) 0.4f else 0.45f,
            detUnclipRatio = if (v5) 1.5f else 1.4f,
        )
        val root = File(ctx.filesDir, "input")
        val files = root.walkTopDown().filter { it.isFile && it.extension == "png" }
            .sortedWith(compareBy<File> { it.parentFile?.name != "full" }.thenBy { it.path }).toList()
        check(files.isNotEmpty())
        val engine = PaddleOCR.create(ctx, config, EngineConfig(), "models/$run/det.onnx",
            "models/$run/rec.onnx", "models/$run/rec.yml")
        try {
            File(ctx.filesDir, "$run.jsonl").bufferedWriter().use { out ->
                for (file in files) {
                    val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path))
                    try {
                        val result = engine.recognize(bitmap)
                        val lines = result.results.map { line ->
                            val p = line.box.points
                            JSONObject().put("text", line.text).put("box", JSONArray(listOf(
                                p.minOf { it.x }, p.minOf { it.y }, p.maxOf { it.x }, p.maxOf { it.y },
                            )))
                        }
                        out.appendLine(JSONObject().put("file", file.relativeTo(root).invariantSeparatorsPath)
                            .put("text", result.results.joinToString("\n") { it.text })
                            .put("lines", JSONArray(lines)).put("ms", result.totalTimeMs)
                            .put("coldLoad", engine.coldLoadTimeMs).put("pssKB", Debug.getPss()).toString())
                        out.flush()
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        } finally {
            engine.release()
        }
    }
}
