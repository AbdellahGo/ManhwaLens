package com.abdellahgo.manhwalens.learning

import androidx.test.platform.app.InstrumentationRegistry
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.Assume.assumeTrue

class ReadingSpeechTest {
    @Test fun session() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("readingSpeech") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val client = FrenchSpeech(context)
        try {
            withContext(Dispatchers.Main) { client.prepareSession(SystemClock.elapsedRealtime()) }
            val voice = withTimeout(12000) { client.voices.first { !it.loading } }
            check(voice.selected == FrenchSpeech.SIWIS_VOICE)
            delay(7000)
            suspend fun play(label: String, text: String) {
                Log.i("ReadingTest", label)
                withContext(Dispatchers.Main) { client.speak(text) }
                withTimeout(30000) { client.playback.first { it == FrenchSpeech.Playback.IDLE } }
                delay(300)
            }
            play("word","solide")
            play("repeat","solide")
            play("short","Il est solide.")
            play("short-repeat","Il est solide.")
            play("long","Impossible de briser ça avec une force normale.")
            withContext(Dispatchers.Main) {
                client.speak("Il faut que je sois plus fort.")
                client.speak("solide")
            }
            withTimeout(15000) { client.playback.first { it == FrenchSpeech.Playback.IDLE } }
            if (args.getString("idle") == "true") {
                for ((i,seconds) in listOf(31,61,181).withIndex()) {
                    delay(seconds * 1000L)
                    play("idle-$seconds", listOf("bonjour","salut","demain")[i])
                }
            }
        } finally {
            withContext(Dispatchers.Main) { client.close() }
        }
    }
}
