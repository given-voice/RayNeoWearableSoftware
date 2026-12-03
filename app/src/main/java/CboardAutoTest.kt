package com.givenvoice.wearable

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.webkit.WebView

/**
 * TEST ONLY — drives Cboard by itself, so the test needs no typing:
 * skip login -> close tour -> enable MANUAL scanning -> back to the board
 * -> Tab, Enter, Enter, Enter (expected: "yes" lands in the output bar).
 * After each step it logs each WebView's state under the "CboardTest" tag.
 * With two WebViews (one per eye), compare the L and R lines to check sync.
 */
class CboardAutoTest(
    private val webs: List<Pair<String, WebView>>,
    private val boardJson: String? = null   // assets/gv_board.json: Gabe's 47-phrase board
) {
    private val handler = Handler(Looper.getMainLooper())
    private var t = 0L

    private fun at(delayMs: Long, step: String, action: (WebView) -> Unit) {
        t += delayMs
        handler.postDelayed({
            Log.i(CboardWeb.TAG, "STEP $step")
            webs.forEach { (_, w) -> action(w) }
        }, t)
    }

    // Logs what each script returned ("clicked X" / "not found X" / ...), so a failed step is visible.
    private val results = mutableListOf<String>()

    // In-app navigation (no page reload). A full reload right after "Save"
    // could drop the Manual scan setting before Cboard had stored it, which
    // left the cursor auto-advancing on the glasses.
    // Setup runs only until it has succeeded once (flag kept in the page's
    // storage). After that, opening the app goes straight to Gabe's board
    // instead of passing through Settings > Scanning every time.
    private fun once(code: String) =
        "if(localStorage.getItem('gvSetupDone')==='1'){'setup already done'}else{$code}"

    private fun nav(path: String) =
        "history.pushState({},'','$path');window.dispatchEvent(new PopStateEvent('popstate',{state:{}}));'$path';"
    private fun js(code: String): (WebView) -> Unit = { w ->
        w.evaluateJavascript(code) { r ->
            Log.i(CboardWeb.TAG, "   -> ${r.take(40)}")
            results += r.trim('"').take(30)
        }
    }

    private fun log(step: String) = at(1200, "$step / state") { }.also {
        handler.postDelayed({
            webs.forEach { (label, w) ->
                w.evaluateJavascript(STATE_JS) { r ->
                    // Short lines so they fit in the Logcat panel without scrolling sideways.
                    val v = r.trim('"').replace("\\n", " ").replace("\\\"", "")
                    v.chunked(40).take(8).forEachIndexed { i, part ->
                        Log.i(CboardWeb.TAG, "[$label] ${if (i == 0) step else "  ..."}: $part")
                    }
                }
            }
        }, t)
    }

    fun start() {
        log("loaded")                                    // after initial load wait below
        t = 9000; log("loaded+9s")
        at(500, "skip login", js(click("SKIP FOR NOW")))
        at(4000, "close tour", js(click("CLOSE TOUR")))
        log("board shown")
        at(1500, "open scanning settings", js(once(nav("/settings/scanning"))))
        at(4000, "enable scanning", js(once(ENABLE_JS)))
        at(1500, "open scan method", js(once(OPEN_SELECT_JS)))
        at(1500, "choose manual", js(once(click("MANUAL"))))
        at(1000, "check method", js(once(METHOD_JS)))
        at(1500, "save", js(once(SAVE_AND_MARK_JS)))
        // NO-BAR BRANCH: switch on Cboard's own "Hide the output bar" (Settings > Display), so the
        // sentence bar is gone and a selected tile just speaks itself. Runs once, like the steps above.
        at(2000, "open display settings", js(once(nav("/settings/display"))))
        at(3000, "hide output bar", js(once(HIDE_OUTPUT_JS)))
        at(1500, "save display", js(once(click("SAVE"))))
        if (boardJson != null) {
            // Imports Gabe's board once (same situations/phrases as our custom app);
            // after that it is kept in Cboard's storage and this step does nothing.
            at(2000, "open import", js(once(nav("/settings/import"))))
            at(6000, "import Gabe's board", js("(" + IMPORT_JS + ")(" + org.json.JSONObject.quote(boardJson) + ");"))
            at(4000, "home", js(once(nav("/") + MARK_DONE_JS)))
        } else {
            at(2000, "back to board", js(nav("/board/root")))
        }
        at(5000, "close tour again", js(click("CLOSE TOUR")))
        log("scanner ready")
        // No automatic key presses any more: after setup, the temple / switch is in the user's hands.
        // Repeat the step results at the very end, so they are visible
        // in the last few Logcat lines without scrolling.
        at(1000, "done") { _ -> results.joinToString("|").chunked(55).forEach { Log.i(CboardWeb.TAG, "R: $it") } }
    }

    companion object {
        // Clicks the first element whose visible text is exactly `text` (case-insensitive).
        fun click(text: String) = "(function(){var T='" + text.uppercase() + "';" +
            "var els=Array.prototype.slice.call(document.querySelectorAll('button,a,[role=button],[role=option],li,span'));" +
            "var e=els.find(function(x){return x.innerText&&x.innerText.trim().toUpperCase()===T;});" +
            "if(e){e.click();return 'clicked '+T;}return 'not found '+T;})();"

        private const val ENABLE_JS =
            "(function(){var c=document.querySelector('input[type=checkbox]');if(c&&!c.checked){c.click();}return c?c.checked:'no checkbox';})();"

        // Settings > Display > "Hide the output bar": finds that row (the smallest list item that
        // holds the text and a switch) and turns the switch on if it is off.
        private const val HIDE_OUTPUT_JS =
            "(function(){var items=Array.prototype.slice.call(document.querySelectorAll('li'))" +
            ".filter(function(x){return x.innerText&&x.innerText.indexOf('Hide the output bar')>=0" +
            "&&x.querySelector('input[type=checkbox]');});" +
            "if(!items.length)return 'no hide-output item';" +
            "items.sort(function(a,b){return a.innerText.length-b.innerText.length;});" +
            "var c=items[0].querySelector('input[type=checkbox]');" +
            "if(!c.checked){c.click();}" +
            "return c.checked?'hide-output on':'hide-output NOT on';})();"

        private const val OPEN_SELECT_JS =
            "(function(){var els=Array.prototype.slice.call(document.querySelectorAll('[aria-haspopup]'));" +
            "var e=els.find(function(x){return x.innerText&&x.innerText.trim()==='Automatic';});" +
            "if(e){['mousedown','mouseup','click'].forEach(function(t){e.dispatchEvent(new MouseEvent(t,{bubbles:true}));});return 'opened';}return 'no select';})();"

        // Saves the scanning settings; marks setup as done only if the
        // scan method really reads "Manual" at that moment.
        private val SAVE_AND_MARK_JS =
            "(function(){var m=Array.prototype.slice.call(document.querySelectorAll('[aria-haspopup]'))" +
            ".some(function(x){return x.innerText.trim()==='Manual';});" +
            "var r=" + click("SAVE").removeSuffix(";") + ";" +
            "if(m){window.__gvManualOk=true;}" +
            "return r+(m?' +marked':' (not manual)');})();"

        // Last setup step: remember that setup succeeded (Manual scanning
        // saved), so later launches skip it.
        private const val MARK_DONE_JS =
            "if(window.__gvManualOk){try{localStorage.setItem('gvSetupDone','1');}catch(e){}'setup marked done';}else{'setup NOT marked';}"

        // Feeds the board file to Cboard's own Import button (Settings > Import),
        // as if it had been picked in a file dialog. Runs only once per install.
        private const val IMPORT_JS =
            "function(boardJson){" +
            "try{if(localStorage.getItem('gvBoardImported')==='1')return 'already imported';}catch(e){}" +
            "var input=document.querySelector('input#file[type=file]');" +
            "if(!input)return 'no file input';" +
            "var dt=new DataTransfer();" +
            "dt.items.add(new File([boardJson],'gabe_phrases.json',{type:'application/json'}));" +
            "input.files=dt.files;" +
            "input.dispatchEvent(new Event('change',{bubbles:true}));" +
            "try{localStorage.setItem('gvBoardImported','1');}catch(e){}" +
            "return 'import started';}"

        // Reads the scan-method field shown on the settings page (expect "Manual").
        private const val METHOD_JS =
            "(function(){var e=Array.prototype.slice.call(document.querySelectorAll('[aria-haspopup],[role=button]'))" +
            ".map(function(x){return x.innerText.trim();}).filter(function(x){return /^(Manual|Automatic)$/.test(x);});" +
            "return 'method='+(e.join(',')||'?');})();"

        private const val STATE_JS =
            "(function(){var o=document.querySelector('[class*=Output]');" +
            "var out=o?o.innerText.replace(/\\s+/g,' ').trim():'-';" +
            "var t=document.body?document.body.innerText.slice(0,150).replace(/\\s+/g,' '):'-';" +
            "return 'OUTPUT=['+out+'] path='+location.pathname+' size='+innerWidth+'x'+innerHeight+' PAGE='+t;})();"
    }
}
