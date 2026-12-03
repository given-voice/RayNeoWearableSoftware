// Given Voice: makes Cboard speak in Gabe's ElevenLabs voice.
// Runs before Cboard's own scripts. The glasses' WebView has no speech engine,
// so we provide one: a single "GB Artificial Voice" whose speak() is handled by
// the Android app (window.GabeVoice), which generates/caches audio via ElevenLabs.
(function () {
  if (window.__gvVoiceInstalled || !window.GabeVoice) return;
  window.__gvVoiceInstalled = true;

  var VOICE = { name: 'GB Artificial Voice', lang: 'en-US', voiceURI: 'gv-gabe-elevenlabs',
                localService: true, default: true };
  var pending = {};
  var nextId = 1;

  function Utterance(text) {
    this.text = text || ''; this.voice = null; this.lang = 'en-US';
    this.rate = 1; this.pitch = 1; this.volume = 1;
    this.onstart = null; this.onend = null; this.onerror = null;
  }
  window.SpeechSynthesisUtterance = Utterance;

  var listeners = {};
  var synth = {
    speaking: false, pending: false, paused: false, onvoiceschanged: null,
    getVoices: function () { return [VOICE]; },
    speak: function (u) {
      var id = String(nextId++);
      pending[id] = u;
      synth.speaking = true;
      try { window.GabeVoice.speak(id, String(u.text || '')); }
      catch (e) { window.__gvDone(id, true); }
    },
    cancel: function () {
      try { window.GabeVoice.cancel(); } catch (e) {}
      Object.keys(pending).forEach(function (id) { window.__gvDone(id, false); });
    },
    pause: function () {}, resume: function () {},
    addEventListener: function (t, f) { (listeners[t] = listeners[t] || []).push(f); },
    removeEventListener: function (t, f) {
      listeners[t] = (listeners[t] || []).filter(function (g) { return g !== f; });
    }
  };

  // Called by the Android side when playback finishes (or fails).
  window.__gvDone = function (id, failed) {
    var u = pending[id]; delete pending[id];
    synth.speaking = Object.keys(pending).length > 0;
    if (!u) return;
    var ev = { type: failed ? 'error' : 'end', utterance: u };
    try { if (failed && u.onerror) u.onerror(ev); } catch (e) {}
    try { if (u.onend) u.onend(ev); } catch (e) {}
  };


  // Our boards are text-only (no symbols): let long phrase labels wrap
  // instead of being cut off with "...", and center them in the tile.
  var css = '.Symbol__image-container:not(:has(img)){display:none}' +
    '.Symbol:not(:has(img)){justify-content:center}' +
    '.Symbol .Symbol__label{white-space:normal!important;display:block!important;' +
    'overflow:visible!important;font-size:15px!important;line-height:1.15!important}';
  function addStyle() {
    var st = document.createElement('style'); st.textContent = css;
    (document.head || document.documentElement).appendChild(st);
  }
  if (document.head) addStyle(); else document.addEventListener('DOMContentLoaded', addStyle);

  Object.defineProperty(window, 'speechSynthesis', { value: synth, configurable: true, writable: true });

  setTimeout(function () {
    var ev = { type: 'voiceschanged' };
    try { if (synth.onvoiceschanged) synth.onvoiceschanged(ev); } catch (e) {}
    (listeners.voiceschanged || []).forEach(function (f) { try { f(ev); } catch (e) {} });
  }, 0);
})();
