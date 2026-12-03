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
 * The 47 stored phrases are spoken by the ESP32 speaker box (see speak() below). Any other text
 * plays on the glasses (or whatever Bluetooth audio they are paired with).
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

    // NO-BAR BRANCH: the stored phrases are spoken by the ESP32 speaker box. The phrase number goes
    // out over Bluetooth LE, exactly like in the main app (BlePhraseSender). Anything that is not one
    // of the stored phrases, or a failed hand-off, is spoken on the glasses as before.
    private val phraseSender by lazy { BlePhraseSender(context) }

    @JavascriptInterface
    fun speak(id: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) { done(id, failed = false); return }
        val phrase = PhraseBank.all.firstOrNull { it.text.equals(clean, ignoreCase = true) }
        scope.launch {
            if (phrase != null && phraseSender.send(phrase.id)) {
                Log.i(TAG, "speak via speaker box: #${phrase.id} \"$clean\"")
                done(id, failed = false)
            } else {
                speakOnGlasses(id, clean)
            }
        }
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
        /** Set only when the WebView can't run a script at document start. */
        var startScriptFallback: String? = null
    }
}
