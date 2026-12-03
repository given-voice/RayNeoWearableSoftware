package com.givenvoice.wearable

import android.os.Bundle
import android.view.MotionEvent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ffalcon.mercury.android.sdk.touch.TempleAction
import com.ffalcon.mercury.android.sdk.ui.activity.BaseEventActivity
import kotlinx.coroutines.launch
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.WebView
import com.ffalcon.mercury.android.sdk.ui.wiget.MirroringView

/**
 * TEST ONLY — Approach A: ONE Cboard instance in the left half of the
 * 1280x480 screen; the SDK's MirroringView copies its pixels to the right
 * half. Avoids keeping two Cboard copies in sync.
 *
 * Launch: adb shell am start -n com.givenvoice.wearable/.CboardSingleActivity
 * Optional: --es url http://...
 */
class CboardSingleActivity : BaseEventActivity() {
    private lateinit var web: WebView
    private var voice: CboardVoice? = null

    // Reddy's ESP32 switch box (Bluetooth LE advertising) drives Cboard's scanner directly.
    private val bleSwitches by lazy {
        BleSwitchSource(
            this,
            onButton = { b ->
                android.util.Log.i(CboardWeb.TAG, "switch: $b")
                runOnUiThread { CboardWeb.sendKey(web, CboardWeb.keyFor(b)) }
            },
            // Same status messages as the custom app (e.g. Bluetooth off, permission missing).
            onStatus = { status ->
                android.util.Log.i(CboardWeb.TAG, "switch status: $status")
                runOnUiThread { android.widget.Toast.makeText(this, status, android.widget.Toast.LENGTH_LONG).show() }
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_cboard_single)
        web = findViewById(R.id.cboardWeb)
        CboardWeb.configure(web, "single", mute = false)
        voice = CboardVoice(this, web, lifecycleScope).also { it.attach() }   // Gabe's voice
        web.loadUrl(intent.getStringExtra("url") ?: CboardWeb.DEFAULT_URL)
        findViewById<MirroringView>(R.id.cboardMirror).apply {
            setSource(web)
            startMirroring()
        }
        CboardAutoTest(listOf("single" to web), assets.open("gv_board.json").bufferedReader().use { it.readText() }).start()
        CboardWeb.requestBluetoothPermission(this)
        // Temple gestures (same mapping as Test B). Double-tap = exit.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                templeActionViewModel.state.collect { action ->
                    val name = action.javaClass.simpleName
                    if (name != "Idle" && name != "ActionDown" && name != "ActionUp" && name != "MoveUp")
                        android.util.Log.i(CboardWeb.TAG, "temple: $name")
                    when (action) {
                        is TempleAction.SlideForward, is TempleAction.SlideUpwards -> templeKey(KeyEvent.KEYCODE_TAB)
                        is TempleAction.SlideBackward, is TempleAction.SlideDownwards -> templeKey(KeyEvent.KEYCODE_DPAD_UP)
                        is TempleAction.Click -> templeKey(KeyEvent.KEYCODE_ENTER)
                        is TempleAction.DoubleClick -> finish()
                        else -> Unit
                    }
                }
            }
        }
    }

    // One swipe can arrive as more than one slide event (e.g. SlideForward +
    // SlideUpwards). On a screen with only two scan groups, two "next" steps
    // land back where they started, so focus looks stuck. Accept at most one
    // temple key per 400 ms, and log where the focus ended up.
    private var lastTempleKeyAt = 0L
    private fun templeKey(keyCode: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastTempleKeyAt < 400) {
            android.util.Log.i(CboardWeb.TAG, "temple key $keyCode ignored (duplicate)")
            return
        }
        lastTempleKeyAt = now
        CboardWeb.sendKey(web, keyCode)
        web.postDelayed({
            web.evaluateJavascript(
                "(function(){var f=document.querySelector('.scanner__focused');" +
                "return f?f.innerText.replace(/\\s+/g,' ').slice(0,40):'(nothing)';})();"
            ) { r -> android.util.Log.i(CboardWeb.TAG, "key $keyCode -> focus: $r") }
        }, 300)
    }

    override fun onDestroy() { voice?.release(); super.onDestroy() }

    override fun onResume() { super.onResume(); bleSwitches.start() }
    override fun onPause() { bleSwitches.stop(); super.onPause() }
    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r); bleSwitches.start()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // HID version of the switch box sends Tab / Enter / Esc (see SwitchInput.fromKeyCode).
        val button = SwitchInput.fromKeyCode(event.keyCode)
        if (button != null || CboardWeb.isScanKey(event.keyCode)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0)
                CboardWeb.sendKey(web, button?.let { CboardWeb.keyFor(it) } ?: event.keyCode)
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) { finish(); return true }
        return super.dispatchKeyEvent(event)
    }

    // The WebView was swallowing temple touches, so the SDK never saw them
    // (no double-tap exit). Send every touch to the SDK's gesture detector
    // instead; Cboard is driven only by injected keys anyway.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = onTouchEvent(ev)
}
