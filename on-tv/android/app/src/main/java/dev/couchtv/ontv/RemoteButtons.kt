package dev.couchtv.ontv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject

/**
 * Family fork (#9): Remote buttons. What each button on this TV's remote does, chosen in Home settings
 * (RemoteButtonsRules has the rules). The Home button watch (WatchService) catches the keys: it asks Android for
 * key events only while a button is set or one is being learned, and an unmapped key goes on untouched.
 *
 * Learn mode: Home settings asks for "the button you want to change"; the next release of a button that can be
 * changed is reported (its remote, key code and scan code) and swallowed, so pressing it does not also do what it
 * did before. Back, Home, the arrows, OK, power and volume keep working and are reported as "can't be changed".
 * A button that never arrives (the mic on a Chromecast remote, keys the TV handles before any app) simply times out.
 */
object RemoteButtons {
    private const val TAG = "couchtv.remote"
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var cache: Map<String, String>? = null
    /** Learn mode is on until this time (0: off). */
    @Volatile private var learnUntil = 0L
    /** The last thing learn mode heard: "" (nothing yet), "learned", "refused", "timeout". */
    @Volatile private var heard = ""
    @Volatile private var learned: RemoteButtonsRules.Button? = null
    @Volatile private var learnedName = ""
    @Volatile var listener: (() -> Unit)? = null

    fun map(): Map<String, String> = cache ?: RemoteButtonsRules.parse(Store.str(RemoteButtonsRules.KEY)).also { cache = it }

    val learning: Boolean get() = learnUntil != 0L && System.currentTimeMillis() < learnUntil

    /** The watch asks for keys while a button is set or one is being learned. */
    fun wantsKeys() = learning || map().isNotEmpty()

    /** Sets one button ("default" takes it out). False when it is refused (RemoteButtonsRules.set). */
    fun set(id: String, action: String): Boolean {
        val b = RemoteButtonsRules.parseButton(id) ?: return false
        val next = RemoteButtonsRules.set(map(), b, action) ?: return false
        Store.putStr(RemoteButtonsRules.KEY, RemoteButtonsRules.format(next).ifEmpty { null })
        cache = next
        Log.i(TAG, "button $id: ${action.ifEmpty { "default" }}")
        WatchService.keyFilterChanged(); changed()
        return true
    }

    /** Every button back to Default. */
    fun clear() {
        Store.putStr(RemoteButtonsRules.KEY, null); cache = emptyMap()
        WatchService.keyFilterChanged(); changed()
    }

    fun startLearning() {
        learnUntil = System.currentTimeMillis() + RemoteButtonsRules.LEARN_MS
        heard = ""; learned = null; learnedName = ""
        WatchService.keyFilterChanged(); changed()
        main.removeCallbacks(timeout); main.postDelayed(timeout, RemoteButtonsRules.LEARN_MS + 200)
    }

    fun stopLearning() {
        if (learnUntil == 0L) return
        learnUntil = 0L; main.removeCallbacks(timeout)
        WatchService.keyFilterChanged(); changed()
    }

    private val timeout = Runnable { if (learnUntil != 0L) { learnUntil = 0L; heard = "timeout"; WatchService.keyFilterChanged(); changed() } }

    /**
     * One key event while learning (WatchService.onKeyEvent). True: swallowed. Called on the watch's thread; it only
     * notes what it heard and hands the rest to the main thread.
     */
    fun learnKey(e: KeyEvent): Boolean {
        return when (RemoteButtonsRules.learnStep(e.keyCode, e.action, e.isCanceled)) {
            "learned" -> {
                val d = e.device
                learned = RemoteButtonsRules.Button(RemoteButtonsRules.remoteId(d?.vendorId ?: 0, d?.productId ?: 0), e.keyCode, e.scanCode)
                learnedName = d?.name ?: ""
                heard = "learned"; learnUntil = 0L
                Log.i(TAG, "learned ${learned?.id} (${KeyEvent.keyCodeToString(e.keyCode)}, ${learnedName})")
                main.removeCallbacks(timeout); main.post { WatchService.keyFilterChanged(); changed() }
                true
            }
            "refused" -> { heard = "refused"; main.post { changed() }; false }
            "swallow" -> true
            else -> false
        }
    }

    /** What a key does, for the watch: an action, or null (Default, the key goes on). One map read, no binder call. */
    fun lookup(e: KeyEvent): String? {
        val m = map(); if (m.isEmpty()) return null
        val d = e.device
        return RemoteButtonsRules.lookup(m, RemoteButtonsRules.remoteId(d?.vendorId ?: 0, d?.productId ?: 0), e.keyCode, e.scanCode)
    }

    /** Does what a mapped button was set to (on a release that was not cancelled). */
    fun act(c: Context, action: String) {
        Log.i(TAG, "button: $action")
        val app = RemoteButtonsRules.appOf(action)
        when {
            app != null -> Thread { runCatching { Tv.launchPackage(app) }.onFailure { Log.w(TAG, "open $app: ${it.message}") } }.start()
            action == "home" -> App.openHome()
            action == "home_settings" -> App.openHomeSettings()
            action == "tv_settings" -> main.post { runCatching { Tv.openSettings() } }
            else -> {}   // "nothing"
        }
    }

    private fun changed() { main.post { listener?.let { runCatching { it() } } } }

    /** Home settings, Remote buttons (window.TVRB). Only the home page itself may change anything. */
    class Page(c: Context, private val web: android.webkit.WebView, private val base: String) {
        private val app = c.applicationContext
        init { listener = { runCatching { web.evaluateJavascript("window.tv && tv.remotebuttons && tv.remotebuttons()", null) } } }
        private fun mine() = web.url?.startsWith("$base/tv/") == true
        @android.webkit.JavascriptInterface fun state(): String = state(app)
        @android.webkit.JavascriptInterface fun learn() { main.post { if (mine()) startLearning() } }
        @android.webkit.JavascriptInterface fun stop() { main.post { if (mine()) stopLearning() } }
        /** Blocking, so the page knows at once whether it was taken: the WebView's JS thread, never the main one. */
        @android.webkit.JavascriptInterface fun set(id: String, action: String): Boolean = mineNow() && RemoteButtons.set(id, action)
        @android.webkit.JavascriptInterface fun clear() { main.post { if (mine()) RemoteButtons.clear() } }
        // web.url must be read on the main thread: ask it there and wait briefly
        private fun mineNow(): Boolean {
            val q = java.util.concurrent.ArrayBlockingQueue<Boolean>(1)
            main.post { q.offer(mine()) }
            return q.poll(2, java.util.concurrent.TimeUnit.SECONDS) ?: false
        }
    }

    /** For Home settings: the buttons set, learn mode and what it heard, and the watch. */
    fun state(c: Context): String {
        val buttons = JSONArray()
        for ((id, action) in map()) {
            val b = RemoteButtonsRules.parseButton(id) ?: continue
            buttons.put(JSONObject().put("id", id).put("remote", b.remote).put("key", KeyEvent.keyCodeToString(b.keyCode))
                .put("scan", b.scanCode).put("action", action).put("label", RemoteProfiles.label(b) ?: ""))
        }
        val l = learned
        return JSONObject()
            .put("watch_apk", Variant.hasWatch)
            .put("watch", WatchService.connected)
            .put("learning", learning)
            .put("heard", heard)
            .put("learned", if (l == null) null else JSONObject().put("id", l.id).put("remote", l.remote)
                .put("key", KeyEvent.keyCodeToString(l.keyCode)).put("scan", l.scanCode).put("device", learnedName)
                .put("label", RemoteProfiles.label(l) ?: "").put("action", map()[l.id] ?: "default"))
            .put("buttons", buttons)
            .put("profile", RemoteProfiles.current(c, map().keys.mapNotNull { RemoteButtonsRules.parseButton(it)?.remote }) ?: "")
            .toString()
    }
}
