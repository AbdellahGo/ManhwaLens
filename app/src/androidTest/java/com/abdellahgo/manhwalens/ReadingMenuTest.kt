package com.abdellahgo.manhwalens

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.abdellahgo.manhwalens.scanner.ScannerService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Only inspects the target app's own windows. Never opens projection or sends touch input. */
@SdkSuppress(minSdkVersion = 29)
class ReadingMenuTest {
    @Test fun ownOverlayNavigation() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("readingMenu") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context,ScannerService::class.java).setAction(ScannerService.ACTION_ENABLE)
        check(!ScannerService.enabled.value)
        fun locate(v: View, name: String): View? {
            if (v.isShown && v.contentDescription?.toString() == name) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) {
                locate(v.getChildAt(i),name)?.let { return it }
            }
            return null
        }
        suspend fun control(name: String): View = withTimeout(7000) {
            var result: View? = null
            while (result == null) {
                delay(100)
                result = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { locate(it,name) }
            }
            result
        }
        try {
            context.startForegroundService(intent)
            withTimeout(8000) { ScannerService.enabled.first { it } }
            withContext(Dispatchers.Main) {
                check(control("Reading tools").performClick())
                val row = listOf("Scan all","Select region","Quick settings","Stop scanner","Collapse").map { control(it) }
                check(row.map { it.top }.distinct().size == 1)
                check(row.zipWithNext().all { (left,right) -> left.right <= right.left })
                check(row[2].performClick())
                control("Advanced settings")
                check(control("Back").performClick())
                check(control("Collapse").performClick())
                check(control("Reading tools").performClick())
                check(control("Stop scanner").performClick())
            }
            withTimeout(5000) { ScannerService.enabled.first { !it } }
            Unit
        } finally { context.stopService(intent) }
    }
}
