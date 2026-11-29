package dev.couchtv.ontv

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Sees Amazon's home come on screen, event for event, on Fire OS builds that give third-party
 * apps neither their own ADB nor usage events (both seen blocked on Fire OS 8.1.8.5 / RS8185).
 * FireHome switches this service on with the secure-settings grant, and Android keeps it bound
 * across reboots, so the Home key keeps landing on this app's home with no computer involved.
 *
 * On Xiaomi with "Couch TV in PatchWall's place" on, it also filters keys, for one key only (see
 * onKeyEvent). Key filtering is requested at run time only then, so on every other TV, and on a
 * Xiaomi with the switch off, no key passes through this app. The same goes for Hisense's Home key
 * and, family fork (#3), the YouTube button while Google TV's home (launcherx) is switched off (WatchKeys).
 */
class WatchService : AccessibilityService() {
    override fun onServiceConnected() {
        instance = this
        // Play: switched on without Agree on the disclosure: show it, and do nothing until Agree (PlayRules)
        if (!mayAct()) { DisclosureActivity.show(this); return }
        start()
    }
    private fun start() { connected = true; FireHome.readHomes(); watchLauncherx(); applyKeyFilter(); FireHome.onWatchConnected() }
    override fun onDestroy() {
        connected = false; if (instance === this) instance = null
        if (lxWatching) { lxWatching = false; runCatching { unregisterReceiver(lxChanged) } }
        super.onDestroy()
    }
    override fun onInterrupt() {}
    private fun mayAct() = PlayRules.watchMayAct(BuildConfig.FLAVOR, Variant.agreed())

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || !mayAct()) return
        val pkg = e.packageName?.toString(); val cls = e.className?.toString()
        FireHome.seen(pkg, cls)
        when {
            FireHome.isAmazonHome(pkg, cls) -> FireHome.onAmazonHome()
            FireHome.isPatchWall(pkg, cls) -> FireHome.onPatchWall()
            else -> FireHome.onOtherHome(pkg, cls)
        }
    }

    /**
     * Xiaomi remotes: the PatchWall button arrives as KEYCODE_BUTTON_5 (scan code 580 on the
     * MiTV-AXFR0's remote, whose layout also maps 150 to it), and the TV's partnercustomizer turns
     * it into a start of PatchWall by name. Here it opens Couch TV instead and is swallowed (a long
     * press's repeats too: one open, on release). Every other key goes straight on; the check costs
     * about 2 to 4 ms per key press on that TV.
     */
    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (!mayAct()) return false
        // Hisense Google TV (#202): Home from inside an app went app -> Google home -> couch-tv,
        // a few seconds of the Google home. Catch the key and open couch-tv directly (one open, on release).
        // Only checked for Home: catchesHome reads a setting, the other keys need no read.
        // Remote buttons (#9): learning a button, or a button the household set
        if (RemoteButtons.learning) return RemoteButtons.learnKey(e)
        val mapped = RemoteButtons.lookup(e)
        val home = e.keyCode == KeyEvent.KEYCODE_HOME && catchesHome()
        return when (WatchKeys.decide(e.keyCode, e.action, e.isCanceled, home, FireHome.replacePatchWall, launcherxOff, mapped)) {
            WatchKeys.Act.PASS -> false
            WatchKeys.Act.SWALLOW -> true
            WatchKeys.Act.OPEN_HOME -> { App.openHome(); true }
            WatchKeys.Act.OPEN_YOUTUBE -> { openYouTube(); true }
            WatchKeys.Act.MAPPED -> { RemoteButtons.act(this, mapped ?: ""); true }
        }
    }

    private fun catchesHome() = isHisense && App.homeEnabled(App.instance)

    /** Family fork (#3): the YouTube button while launcherx is off. YouTube missing: nothing happens. */
    private fun openYouTube() {
        runCatching {
            val i = packageManager.getLeanbackLaunchIntentForPackage(WatchKeys.YOUTUBE)
                ?: packageManager.getLaunchIntentForPackage(WatchKeys.YOUTUBE) ?: return
            startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** launcherx switched on or off (or installed, removed): read it again and ask for keys or stop. */
    private val lxChanged = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) { applyKeyFilter() }
    }
    private var lxWatching = false
    private fun watchLauncherx() {
        if (lxWatching) return
        val f = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_PACKAGE_CHANGED); addAction(android.content.Intent.ACTION_PACKAGE_ADDED)
            addAction(android.content.Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package"); addDataSchemeSpecificPart(WatchKeys.LAUNCHERX, android.os.PatternMatcher.PATTERN_LITERAL)
        }
        lxWatching = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(lxChanged, f, RECEIVER_NOT_EXPORTED) else registerReceiver(lxChanged, f)
            true
        }.getOrDefault(false)
    }

    private fun applyKeyFilter() {
        // #8: launcherx off only counts where BUTTON_3 is launcherx's global key (read once, cached)
        launcherxOff = WatchKeys.youTubeCaught(this)
        val info = serviceInfo ?: return
        val want = WatchKeys.wantsKeys(FireHome.replacePatchWall, isHisense, launcherxOff, RemoteButtons.wantsKeys())
        val has = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS != 0
        if (want == has) return
        info.flags = if (want) info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            else info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        serviceInfo = info
    }

    companion object {
        @Volatile var connected = false
        /**
         * The YouTube button is caught (#3, #8): launcherx is installed and switched off, and BUTTON_3 is launcherx's
         * global key on this TV. Read on connect and when launcherx changes, never per key.
         */
        @Volatile var launcherxOff = false; private set
        val isHisense =android.os.Build.MANUFACTURER.equals("Hisense", ignoreCase = true)
        @Volatile private var instance: WatchService? = null
        /** After "patchwall_replace" changes: start or stop filtering keys straight away. */
        /** Undo Couch TV (Settings): the running watch switches itself off in Android's own list. False when it is not running. */
        fun switchOff(): Boolean {
            val s = instance ?: return false
            if (android.os.Build.VERSION.SDK_INT < 24) return false
            return runCatching { s.disableSelf(); true }.getOrDefault(false)
        }
        /** Play: Agree on the disclosure while the watch was already switched on: it starts its job now. */
        fun agreedNow() {
            instance?.let { s -> android.os.Handler(android.os.Looper.getMainLooper()).post { if (!connected && s.mayAct()) s.start() } }
        }
        /** Play: the watch is switched on in Android's settings but waits for Agree (it reads nothing until then). */
        val waiting: Boolean get() = instance != null && !connected
        fun keyFilterChanged() {
            instance?.let { s -> android.os.Handler(android.os.Looper.getMainLooper()).post { s.applyKeyFilter() } }
        }
    }
}
