package dev.couchtv.ontv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Family fork only (issue #2): "Switch the Google home off" and its undo, from Setup (Settings, Undo Couch TV),
 * Home settings, About (window.TVGH) and the phone page (/api/googlehome). The rules and the why are in
 * GoogleHomeRules.kt. Everything runs over the app's own ADB link, on one thread, and touches only launcherx
 * and setupwraith.
 */
object GoogleHome {
    private const val TAG = "couchtv.googlehome"
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    // "" (nothing), "off" (switching it off), "on" (switching it back on)
    @Volatile private var phase = ""
    // "" or "off_failed", "on_failed"
    @Volatile private var error = ""
    @Volatile var listener: (() -> Unit)? = null

    val working: Boolean get() = phase.isNotEmpty()

    /** The setting, or the Google home found switched off now (the setting is lost with the app's data). */
    fun isOff(c: Context): Boolean = Store.bool(GoogleHomeRules.KEY) || launcherOff(c)
    private fun launcherOff(c: Context) =
        runCatching { !c.packageManager.getApplicationInfo(GoogleHomeRules.LAUNCHER, 0).enabled }.getOrDefault(false)

    fun view(c: Context): String {
        val app = c.applicationContext
        return GoogleHomeRules.view(isOff(app), HomeRole.googleTv(app), Variant.hasWatch && !Variant.play, Adb.connected,
            App.homeEnabled(app), HomeRole.held(app), working)
    }

    fun state(c: Context): JSONObject {
        val v = view(c)
        return JSONObject().put("view", v).put("phase", phase).put("error", error)
            .put("error_words", GoogleHomeRules.errorWords(error))
            .put("words", when (v) {
                "ready" -> GoogleHomeRules.READY + " " + GoogleHomeRules.COST
                "off" -> GoogleHomeRules.IS_OFF + " " + GoogleHomeRules.COST
                "busy" -> GoogleHomeRules.WORKING
                else -> ""
            })
            .put("button", when (v) { "ready" -> GoogleHomeRules.OFF_BUTTON; "off" -> GoogleHomeRules.ON_BUTTON; else -> "" })
    }

    /** Switches the Google home off, if it is offered now. */
    fun switchOff(c: Context) {
        val app = c.applicationContext
        if (working || view(app) != "ready") return
        phase = "off"; error = ""; tell()
        io.execute {
            try {
                error = try { if (offNow(app)) "" else "off_failed" } catch (x: RollbackFailed) { "on_failed" }
            } finally { phase = ""; tell() }
        }
    }

    /** Switches the Google home back on (the undo), and calls done(true) once both are on. */
    fun switchOn(c: Context, done: ((Boolean) -> Unit)? = null) {
        if (working) { done?.let { d -> main.post { d(false) } }; return }
        phase = "on"; error = ""; tell()
        io.execute {
            var ok = false
            try {
                ok = onNow()
                error = if (ok) "" else "on_failed"
            } finally { phase = ""; tell(); done?.let { d -> main.post { d(ok) } } }
        }
    }

    private fun link() = Adb.connected || ((Adb.everAllowed || Adb.paired) && runCatching { Adb.ensure() }.getOrDefault(false))

    private fun run(cmd: String): Boolean {
        val out = runCatching { Adb.shell(cmd, 15_000) }.getOrElse { Log.w(TAG, "$cmd: ${it.message}"); return false }
        val ok = GoogleHomeRules.worked(cmd, out)
        if (!ok) Log.w(TAG, "$cmd said: ${out.trim().take(200)}")
        return ok
    }

    private fun offNow(app: Context): Boolean {
        if (!link()) { Log.w(TAG, "no ADB link: nothing switched off"); return false }
        val done = ArrayList<String>()
        for (step in GoogleHomeRules.offSteps(app.packageName)) {
            if (!run(step.cmd)) {
                val back = GoogleHomeRules.rollback(done)
                val backOk = back.map { run(it) }.all { it }
                Log.w(TAG, "switching the Google home off stopped at \"${step.cmd}\"; switched back on: $done${if (backOk) "" else " (not all of it came back)"}")
                // "nothing was left switched off" is only said when the rollback worked; otherwise it reads as the undo failing
                if (!backOk) { Store.putBool(GoogleHomeRules.KEY, true); throw RollbackFailed() }
                return false
            }
            step.disables?.let { done += it }
        }
        Store.putBool(GoogleHomeRules.KEY, true)
        Log.i(TAG, "the Google home is off: Couch TV is the only home")
        return true
    }

    private class RollbackFailed : Exception()

    private fun onNow(): Boolean {
        if (!link()) { Log.w(TAG, "no ADB link: the Google home stays off"); return false }
        // both tried, even when the first one fails
        val ok = GoogleHomeRules.onCommands().map { run(it) }.all { it }
        // #4, seen on the Chromecast: the voice assistant (katniss) keeps saying AccountIdMissing after launcherx is back
        // until it starts again, so it is stopped here and Android starts it on the next mic press
        if (ok) runCatching { Adb.shell("am force-stop ${GoogleHomeRules.VOICE}", 10_000) }
        if (ok) { Store.putBool(GoogleHomeRules.KEY, false); Log.i(TAG, "the Google home is back on") }
        return ok
    }

    private fun tell() { listener?.let { l -> main.post { runCatching { l() } } } }

    /** window.TVGH for the home page's Home settings. Only the app's own page (base/tv/) may change anything. */
    class Page(c: Context, private val web: WebView, private val base: String) {
        private val app = c.applicationContext
        init { listener = { runCatching { web.evaluateJavascript("window.tv && tv.googlehome && tv.googlehome()", null) } } }
        @JavascriptInterface fun state(): String = GoogleHome.state(app).toString()
        @JavascriptInterface fun off() { main.post { if (web.url?.startsWith("$base/tv/") == true) GoogleHome.switchOff(app) } }
        @JavascriptInterface fun on() { main.post { if (web.url?.startsWith("$base/tv/") == true) GoogleHome.switchOn(app) } }
    }
}
