package com.abdellahgo.manhwalens.cloud

import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.abdellahgo.manhwalens.ocr.*
import java.io.File
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

class HybridTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val config = CloudSettings(context, "hybrid-test")
    private val deep = Provider.DEEPL
    private val ocr = Provider.OCR
    private val usage = JSONObject("""{"character_count":10,"character_limit":1000}""")
    private val page = JSONObject("""{"OCRExitCode":1,"ParsedResults":[{"FileParseExitCode":1,
        "ParsedText":"cœur","TextOverlay":{"Lines":[{"LineText":"cœur","Words":[
        {"Left":1,"Top":2,"Width":40,"Height":20,"WordText":"cœur"}]}]}}]}""")

    @Before @After fun reset() {
        config.prefs.edit().clear().commit()
        CloudSettings.clearCache()
    }

    @Test fun encryptedReplacementAndRemoval() = runBlocking {
        val api = ProviderApi(config) { _,key,_ -> if (key == "bad") throw httpFailure(403) else usage }
        api.validate(deep,"test-only-credential")
        assertFalse(config.enabled(deep))
        assertFalse(config.prefs.all.values.contains("test-only-credential"))
        config.toggle(deep.name,true)
        assertTrue(runCatching { api.validate(deep,"bad") }.exceptionOrNull() is CloudError)
        assertEquals("test-only-credential",config.key(deep))
        api.validate(deep,"replacement")
        val next = CloudSettings(context,"hybrid-test")
        assertEquals("replacement",next.key(deep))
        assertTrue(next.enabled(deep))
        next.remove(deep)
        assertFalse(config.enabled(deep))
        assertFalse(config.configured(deep))
    }

    @Test fun onlyRequestedTextAndCache() = runBlocking {
        var calls = 0
        val api = ProviderApi(config) { endpoint,_,body ->
            if (endpoint == Endpoint.USAGE) usage else {
                val json = JSONObject(body!!.decodeToString())
                assertEquals(1,json.getJSONArray("text").length())
                assertEquals("Si ça vous chante.",json.getJSONArray("text").getString(0))
                assertEquals("AR",json.getString("target_lang"))
                assertEquals("FR",json.getString("source_lang"))
                assertFalse(json.has("context"))
                calls++
                JSONObject("""{"translations":[{"text":"إذا كنت ترغب في ذلك.","billed_characters":18}]}""")
            }
        }
        api.validate(deep,"sample")
        config.toggle(deep.name,true)
        HybridTranslation(context,api).use { client ->
            repeat(2) { assertTrue(client.translate("Si ça vous chante.") {}!!.startsWith("DeepL")) }
            assertEquals(1,calls)
            config.toggle("cache",false)
            repeat(2) { client.translate("Si ça vous chante.") {} }
            assertEquals(3,calls)
            assertEquals(54L,config.prefs.getLong("pending",0))
        }
    }

    @Test fun imageCropMappingAndIndependentModes() = runBlocking {
        val api = ProviderApi(config) { _,_,body ->
            val start = body!!.indices.first { body[it] == (-1).toByte() }
            val decoded = BitmapFactory.decodeByteArray(body,start,body.size-start)
            assertEquals(100,decoded.width)
            assertEquals(60,decoded.height)
            page
        }
        config.store(ocr,"mock")
        config.toggle(ocr.name,true)
        val result = api.scan(testBitmap(),PixelBounds(20,30,120,90)) { error("unexpected fallback") }
        assertEquals("cœur",result.text)
        assertEquals(PixelBounds(21,32,61,52),result.blocks.single().bounds)
        assertFalse(config.useRemote(deep))
        config.prefs.edit().putString("OCR.mode","LOCAL").apply()
        assertFalse(CloudSettings(context,"hybrid-test").useRemote(ocr))
        assertTrue(config.ocrUsage(false).contains("1/500"))
    }

    @Test fun failuresBackoffAndNoSilentSwitch() = runBlocking {
        for (error in listOf(httpFailure(429,15),httpFailure(503),SocketTimeoutException(),java.io.IOException(),httpFailure(401))) {
            reset()
            var calls = 0
            val api = ProviderApi(config) { _,_,_ -> calls++; throw error }
            config.store(ocr,"sample")
            config.toggle(ocr.name,true)
            val result = api.scan(testBitmap(),null) { OcrResult("",emptyList(),1,1,1) }
            assertTrue(result.engine.contains("fallback"))
            config.toggle("fallback",false)
            assertTrue(runCatching { api.scan(testBitmap(),null) { error("forbidden") } }.exceptionOrNull() is CloudError)
            assertEquals(1,calls)
        }
    }

    @Test fun translationExhausted() = runBlocking {
        var calls = 0
        val api = ProviderApi(config) { endpoint,_,_ ->
            if (endpoint == Endpoint.USAGE) usage else { calls++; throw httpFailure(456) }
        }
        api.validate(deep,"mock")
        config.toggle(deep.name,true)
        HybridTranslation(context,api).use {
            config.toggle("fallback",false)
            assertEquals("DeepL · Quota exhausted",it.translate("Il est solide.") {})
            config.toggle("fallback",true)
            assertTrue(it.translate("Il est solide.") {}?.startsWith("ML Kit · fallback") == true)
            assertEquals(1,calls)
        }
    }

    @Test fun providerLimitsAreIndependent() = runBlocking {
        val api = ProviderApi(config) { _,_,_ -> error("must not send") }
        config.store(ocr,"mock")
        config.toggle(ocr.name,true)
        config.prefs.edit().putString("requests",List(500) { System.currentTimeMillis() }.joinToString(",")).apply()
        val result = api.scan(testBitmap(),null) { OcrResult("",emptyList(),1,1,1) }
        assertTrue(result.engine.contains("Local OCR request limit"))
        assertFalse(config.useRemote(deep))
        assertTrue(config.ocrUsage(false).contains("500/500"))
        config.remove(ocr)
        assertTrue(config.ocrUsage(false).contains("500/500"))
    }

    @Test fun malformedAndCancelled() = runBlocking {
        val api = ProviderApi(config) { _,key,_ -> if (key == "slow") awaitCancellation() else JSONObject() }
        assertTrue(runCatching { api.validate(deep,"broken") }.exceptionOrNull() is CloudError)
        val task = launch { api.validate(deep,"slow") }
        delay(100)
        task.cancelAndJoin()
        assertFalse(config.configured(deep))
    }

    @Test fun replayPublicResponses() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("hybrid") == "true")
        val dir = File(context.filesDir,"hybrid")
        val files = dir.listFiles()!!.filter { it.name.startsWith("ocr2-") }
        assertEquals(20,files.size)
        files.forEach { file ->
            val obj = JSONObject(file.readText())
            val result = parseImage(obj,obj.getInt("width"),obj.getInt("height"),null)
            assertTrue(groupDialogues(result).isNotEmpty())
        }
    }
}
