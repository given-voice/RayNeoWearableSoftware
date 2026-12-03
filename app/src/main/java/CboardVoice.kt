package com.givenvoice.wearable

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.lifecycle.LifecycleCoroutineScope
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * TEST ONLY — speaks Cboard's text in Gabe's voice.
 *
 * assets/gv_voice.js replaces the page's speechSynthesis (the glasses have
 * no speech engine) and forwards every speak() here as window.GabeVoice.
 * Audio comes from ElevenLabsTts — the same voice, model and settings as
 * our custom app — and is cached per text, so a repeated tile or sentence
 * plays instantly and offline. New text needs Wi-Fi the first time.
 *
 * Stored phrases (and sentences made only of them) are spoken by the ESP32 speaker box; any other
 * text plays on the glasses (or whatever Bluetooth audio they are paired with). See speak().
 */
class CboardVoice(
    private val context: Context,
    private val web: WebView,
    private val scope: LifecycleCoroutineScope
) {
    private val mutex = Mutex()
    private var player: MediaPlayer? = null

    /** Installs the bridge + script. Call before web.loadUrl(). */
    fun attach() {
        web.addJavascriptInterface(this, "GabeVoice")
        val js = context.assets.open("gv_voice.js").bufferedReader().use { it.readText() }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, js, setOf("*"))
            Log.i(TAG, "voice script installed at document start")
        } else {
            startScriptFallback = js   // CboardWeb runs it in onPageStarted instead
            Log.w(TAG, "DOCUMENT_START_SCRIPT not supported; using onPageStarted fallback")
        }
    }

    // BAR + JBL BRANCH: stored phrases are spoken by the ESP32 speaker box. The phrase number goes out
    // over Bluetooth LE, like in the main app (BlePhraseSender). The sentence bar joins several phrases
    // into one string, so the text is split back into stored phrases and they are sent one after
    // another, each after the previous clip has had time to play. Text that is not made only of stored
    // phrases, or a failed hand-off, is spoken on the glasses as before.
    private val phraseSender by lazy { BlePhraseSender(context) }
    private var boxJob: Job? = null

    @JavascriptInterface
    fun speak(id: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) { done(id, failed = false); return }
        val phrases = PhraseTimings.splitIntoPhrases(clean)
        scope.launch {
            boxJob?.cancel()
            if (phrases != null) {
                boxJob = launch { speakOnBox(id, clean, phrases) }
            } else {
                speakOnGlasses(id, clean)
            }
        }
    }

    private suspend fun speakOnBox(id: String, clean: String, phrases: List<Phrase>) {
        for ((i, p) in phrases.withIndex()) {
            if (!phraseSender.send(p.id)) {
                speakOnGlasses(id, clean)          // Bluetooth not available: use the glasses instead
                return
            }
            Log.i(TAG, "speak via speaker box [${i + 1}/${phrases.size}]: #${p.id} \"${p.text}\"")
            if (i < phrases.lastIndex) delay(PhraseTimings.ms(p.id) + BOX_LATENCY_MS)
        }
        done(id, failed = false)
    }

    private suspend fun speakOnGlasses(id: String, clean: String) {
        try {
            val file = File(context.filesDir, "tts/cboard_%08x.mp3".format(clean.hashCode()))
            mutex.withLock { if (!file.exists()) ElevenLabsTts.synthesize(clean, file) }
            play(file) { done(id, failed = false) }
            Log.i(TAG, "speak ok: \"$clean\"")
        } catch (e: Exception) {
            Log.e(TAG, "speak failed: \"$clean\" (${e.message})")
            done(id, failed = true)
        }
    }

    @JavascriptInterface
    fun cancel() {
        scope.launch { boxJob?.cancel(); boxJob = null }
        web.post { player?.release(); player = null }
    }

    private fun play(file: File, onDone: () -> Unit) {
        player?.release()
        player = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            setOnCompletionListener { onDone() }
            prepare()
            start()
        }
    }

    private fun done(id: String, failed: Boolean) {
        web.post { web.evaluateJavascript("window.__gvDone && window.__gvDone('$id', $failed);", null) }
    }

    fun release() { player?.release(); player = null }

    companion object {
        private const val TAG = "CboardTest"
        /**
         * Extra wait after each clip before the next phrase is sent. The ESP32 hears a request
         * 0.7-1.9 s after it is sent (3 measurements), so waiting clip length + 2.3 s means the next
         * request can never cut the clip off. It leaves pauses between phrases; a queue in the ESP32
         * firmware would remove them.
         */
        private const val BOX_LATENCY_MS = 2300L
        /** Set only when the WebView can't run a script at document start. */
        var startScriptFallback: String? = null
    }
}
