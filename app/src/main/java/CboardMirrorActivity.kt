package com.givenvoice.wearable

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ffalcon.mercury.android.sdk.touch.TempleAction
import com.ffalcon.mercury.android.sdk.ui.activity.BaseMirrorActivity
import com.givenvoice.wearable.databinding.ActivityCboardMirrorBinding
import kotlinx.coroutines.launch

/**
 * TEST ONLY — Approach B: the SDK's standard pattern. BaseMirrorActivity
 * inflates the layout twice, so there are TWO Cboard instances (one per
 * eye). Every key is sent to both; the right one is muted.
 *
 * Launch: adb shell am start -n com.givenvoice.wearable/.CboardMirrorActivity
 * Temple: slide forward = next, tap = select, double-tap = exit.
 */
class CboardMirrorActivity : BaseMirrorActivity<ActivityCboardMirrorBinding>() {

    private val bleSwitches by lazy {
        BleSwitchSource(this, onButton = { b -> runOnUiThread { sendToBoth(CboardWeb.keyFor(b)) } })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val url = intent.getStringExtra("url") ?: CboardWeb.DEFAULT_URL
        mBindingPair.updateView {
            val isLeft = mBindingPair.checkIsLeft(this)
            CboardWeb.configure(cboardWeb, if (isLeft) "L" else "R", mute = !isLeft)
            cboardWeb.loadUrl(url)
        }
        CboardAutoTest(listOf("L" to mBindingPair.left.cboardWeb, "R" to mBindingPair.right.cboardWeb)).start()
        CboardWeb.requestBluetoothPermission(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                templeActionViewModel.state.collect { action ->
                    when (action) {
                        is TempleAction.SlideForward, is TempleAction.SlideUpwards -> sendToBoth(KeyEvent.KEYCODE_TAB)
                        is TempleAction.SlideBackward, is TempleAction.SlideDownwards -> sendToBoth(KeyEvent.KEYCODE_DPAD_UP)
                        is TempleAction.Click -> sendToBoth(KeyEvent.KEYCODE_ENTER)
                        is TempleAction.DoubleClick -> finish()
                        else -> Unit
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); bleSwitches.start() }
    override fun onPause() { bleSwitches.stop(); super.onPause() }
    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r); bleSwitches.start()
    }

    private fun sendToBoth(keyCode: Int) {
        mBindingPair.updateView { CboardWeb.sendKey(cboardWeb, keyCode) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val button = SwitchInput.fromKeyCode(event.keyCode)
        if (button != null || CboardWeb.isScanKey(event.keyCode)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0)
                sendToBoth(button?.let { CboardWeb.keyFor(it) } ?: event.keyCode)
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) { finish(); return true }
        return super.dispatchKeyEvent(event)
    }

    // Keep temple touches away from the WebViews so the SDK detects gestures.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = onTouchEvent(ev)
}
