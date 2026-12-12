package com.abdellahgo.manhwalens.cloud

import android.graphics.Bitmap
import com.abdellahgo.manhwalens.ocr.OcrResult
import com.abdellahgo.manhwalens.ocr.PixelBounds
import java.net.URL
import java.net.SocketTimeoutException
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal class CloudError(val reason: String, val cooldown: Long = 0) : Exception(reason)

internal enum class Endpoint(val address: String) {
    USAGE("https://api-free.deepl.com/v2/usage"),
    TRANSLATE("https://api-free.deepl.com/v2/translate"),
    IMAGE("https://api.ocr.space/parse/image")
}

internal fun interface Transport {
    suspend fun send(endpoint: Endpoint, key: String, body: ByteArray?): JSONObject
}

internal fun httpFailure(code: Int, retry: Long? = null): CloudError = when (code) {
    401, 403 -> CloudError("Key rejected", 300)
    413 -> CloudError("Request too large")
    429 -> CloudError("Rate limited", (retry ?: 60).coerceIn(1, 86400))
    456 -> CloudError("Quota exhausted", 3600)
    in 500..599 -> CloudError("Server unavailable", (retry ?: 30).coerceIn(1, 86400))
    else -> CloudError("Provider error ($code)")
}

// Fixed endpoints, no redirects, no logged bodies or provider-supplied error strings.
private object Https : Transport {
    override suspend fun send(endpoint: Endpoint, key: String, body: ByteArray?): JSONObject =
        suspendCancellableCoroutine { continuation ->
            val connection = URL(endpoint.address).openConnection() as HttpsURLConnection
            continuation.invokeOnCancellation {
                Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { connection.disconnect() })
            }
            Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable {
                try {
                    if (!continuation.isActive) return@Runnable
                    with(connection) {
                        connectTimeout = 4000
                        readTimeout = 9000
                        instanceFollowRedirects = false
                        useCaches = false
                        if (endpoint == Endpoint.IMAGE) {
                            setRequestProperty("apikey", key)
                            setRequestProperty("Content-Type","multipart/form-data; boundary=$BOUNDARY")
                        } else {
                            setRequestProperty("Authorization","DeepL-Auth-Key $key")
                            setRequestProperty("Content-Type","application/json")
                        }
                        if (body != null) {
                            doOutput = true
                            setFixedLengthStreamingMode(body.size)
                            outputStream.use { it.write(body) }
                        }
                        if (responseCode != 200) throw httpFailure(responseCode, getHeaderField("Retry-After")?.toLongOrNull())
                        val data = inputStream.bufferedReader().use { reader ->
                            val buf = CharArray(8192)
                            buildString {
                                while (length < 2_000_000) {
                                    val n = reader.read(buf)
                                    if (n < 0) break
                                    append(buf, 0, n)
                                }
                            }
                        }
                        check(!data.contains(key))
                        continuation.resume(JSONObject(data))
                    }
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                } finally {
                    connection.disconnect()
                }
            })
        }
}

internal class ProviderApi(val settings: CloudSettings, private val transport: Transport = Https) {
    private val prefs = settings.prefs
    private val deep = Provider.DEEPL
    private val ocr = Provider.OCR

    suspend fun <T> request(p: Provider, candidate: String? = null, test: Boolean = false,
                            run: suspend (String) -> T): T = withContext(Dispatchers.IO) {
        p.lock.withLock {
            if (!test && !settings.enabled(p)) throw CloudError("Cloud access disabled")
            if (prefs.getLong("$p.until",0) > System.currentTimeMillis() &&
                (!test || prefs.getString("$p.status", "") in listOf("Rate limited", "Server unavailable"))) {
                throw CloudError(prefs.getString("$p.status", null) ?: "Try later")
            }
            try {
                val key = candidate ?: settings.key(p)
                if (key.isEmpty() || key.any { it.code !in 33..126 }) throw CloudError("Invalid key format")
                val value = withTimeoutOrNull(13000) { run(key) } ?: throw CloudError("Timed out", 15)
                currentCoroutineContext().ensureActive()
                if (candidate != null) settings.store(p, candidate)
                prefs.edit().putString("$p.status","Connected").remove("$p.until").apply()
                value
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val failure = when(e) {
                    is CloudError -> e
                    is SocketTimeoutException -> CloudError("Timed out", 15)
                    is java.io.IOException -> CloudError("Network unavailable", 10)
                    is java.security.GeneralSecurityException -> CloudError("Key storage unavailable")
                    else -> CloudError("Invalid provider response")
                }
                if (candidate == null || !settings.configured(p) || failure.reason == "Rate limited") {
                    if (p == deep && failure.reason == "Quota exhausted") prefs.edit().putLong("remaining",0).apply()
                    prefs.edit().putString("$p.status",failure.reason)
                        .putLong("$p.until",System.currentTimeMillis()+failure.cooldown*1000).apply()
                }
                throw failure
            }
        }
    }

    suspend fun validate(p: Provider, candidate: String?) = request(p, candidate, test = true) { key ->
        if (p == deep) {
            val result = transport.send(Endpoint.USAGE,key,null)
            val used = result.getLong("character_count")
            val limit = result.getLong("character_limit")
            check(used >= 0 && limit >= 0)
            var remaining = (limit-used).coerceAtLeast(0)
            val keyLimit = result.optLong("api_key_character_limit",0)
            if (keyLimit > 0) remaining = minOf(remaining,(keyLimit-result.getLong("api_key_character_count")).coerceAtLeast(0))
            prefs.edit().putLong("used",used).putLong("limit",limit).putLong("remaining",remaining)
                .putLong("pending",0).apply()
        } else {
            image(key,testBitmap(),null)
        }
        Unit
    }

    suspend fun translate(text: String): String = request(deep) { key ->
        val count = text.codePointCount(0,text.length)
        val pending = prefs.getLong("pending",0)
        if (count > prefs.getLong("remaining",0)-pending) throw CloudError("Quota exhausted. Refresh usage")
        val body = JSONObject().put("source_lang","FR").put("target_lang","AR")
            .put("text",JSONArray().put(text)).put("show_billed_characters",true).toString().toByteArray()
        if (body.size > 131072) throw CloudError("Text too long")
        val item = transport.send(Endpoint.TRANSLATE,key,body).getJSONArray("translations").getJSONObject(0)
        val output = item.get("text") as String
        check(output.isNotBlank())
        prefs.edit().putLong("pending",pending+item.optLong("billed_characters",count.toLong())).apply()
        output
    }

    internal suspend fun image(key: String, bitmap: Bitmap,
                               area: PixelBounds?): OcrResult {
        val body = prepareImage(bitmap,area)
        currentCoroutineContext().ensureActive()
        settings.ocrUsage(true)
        return parseImage(transport.send(Endpoint.IMAGE,key,body), bitmap.width, bitmap.height, area)
    }
}
