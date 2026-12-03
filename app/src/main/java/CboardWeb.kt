package com.givenvoice.wearable

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import android.util.Log
import android.view.KeyEvent
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.graphics.Bitmap

/**
 * TEST ONLY — shared WebView setup for the Cboard feasibility test.
 * Not used by MainActivity. Safe to delete after the test.
 *
 * Filter Logcat by "CboardTest" to see page loads, errors and Cboard's
 * own console messages.
 */
object CboardWeb {
    const val TAG = "CboardTest"
    const val DEFAULT_URL = "https://app.cboard.io/"

    // Blocks speech and audio in a WebView, so a second (mirrored) copy of
    // Cboard does not speak every phrase twice.
    private const val MUTE_JS =
        "(function(){try{window.speechSynthesis.speak=function(){};}catch(e){}" +
        "HTMLMediaElement.prototype.play=function(){return Promise.resolve();};})();"

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(web: WebView, label: String, mute: Boolean) {
        WebView.setWebContentsDebuggingEnabled(true) // lets chrome://inspect on the Mac see the page
        web.settings.apply {
            javaScriptEnabled = true          // off by default; Cboard is a React app
            domStorageEnabled = true          // off by default; Cboard keeps settings/boards here
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                CboardVoice.startScriptFallback?.let { view.evaluateJavascript(it, null) }
            }
            override fun onPageFinished(view: WebView, url: String) {
                Log.i(TAG, "[$label] page finished: $url")
                if (mute) view.evaluateJavascript(MUTE_JS, null)
            }
            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                if (req.isForMainFrame) Log.e(TAG, "[$label] load error ${err.errorCode}: ${err.description} (${req.url})")
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                Log.d(TAG, "[$label] console ${m.messageLevel()}: ${m.message()}")
                return true
            }
        }
    }

    /** Sends a key to the page with JavaScript (works whether or not the
     * WebView has focus). Cboard's scanner listens for keydown keyCodes:
     * Tab/Space = next, Enter = select. */
    fun sendKey(web: WebView, keyCode: Int) {
        val (key, code) = when (keyCode) {
            KeyEvent.KEYCODE_TAB -> "Tab" to 9
            KeyEvent.KEYCODE_SPACE -> " " to 32
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> "Enter" to 13
            KeyEvent.KEYCODE_ESCAPE -> "Escape" to 27
            KeyEvent.KEYCODE_DPAD_LEFT -> "ArrowLeft" to 37
            KeyEvent.KEYCODE_DPAD_UP -> "ArrowUp" to 38
            KeyEvent.KEYCODE_DPAD_RIGHT -> "ArrowRight" to 39
            KeyEvent.KEYCODE_DPAD_DOWN -> "ArrowDown" to 40
            else -> return
        }
        val js = "(function(){var t=document.activeElement||document.body;" +
            "['keydown','keyup'].forEach(function(type){" +
            "var e=new KeyboardEvent(type,{key:'$key',bubbles:true,cancelable:true});" +
            "Object.defineProperty(e,'keyCode',{get:function(){return $code;}});" +
            "Object.defineProperty(e,'which',{get:function(){return $code;}});" +
            "t.dispatchEvent(e);});})();"
        web.evaluateJavascript(js, null)
    }

    fun isScanKey(keyCode: Int) = keyCode in setOf(
        KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN
    )

    /** Reddy's 3-button switch -> Cboard scanner keys.
     * NEXT = Tab (next item), SELECT = Enter, PREVIOUS = ArrowUp (Cboard's "move back";
     * Esc is NOT used because 4x Esc turns Cboard's scanner off). */
    fun keyFor(button: SwitchButton): Int = when (button) {
        SwitchButton.NEXT -> KeyEvent.KEYCODE_TAB
        SwitchButton.SELECT -> KeyEvent.KEYCODE_ENTER
        SwitchButton.PREVIOUS -> KeyEvent.KEYCODE_DPAD_UP
    }

    /** Same Bluetooth permissions MainActivity asks for, so the switch box can be heard here too. */
    fun requestBluetoothPermission(activity: Activity) {
        val wanted = arrayOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_ADVERTISE)
        val missing = wanted.filter { ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(activity, missing.toTypedArray(), 1)
    }
}
