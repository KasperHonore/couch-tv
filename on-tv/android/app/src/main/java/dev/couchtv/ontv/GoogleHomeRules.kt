package dev.couchtv.ontv

/**
 * Family fork only (KasperHonore/couch-tv issue #2): "Google home off", the plain rules behind GoogleHome.kt with no
 * Android in them, so GoogleHomeRulesTest checks them on a computer.
 *
 * Upstream's rule stays the default: never switch off the Google TV home (a Sony looped at every restart with
 * couch-tv 0.10). On the owner's Chromecast with Google TV 4K (Android 14) the opposite was tested: with
 * launcherx and setupwraith switched off for user 0, Couch TV's HomeAlias is the only real home, two cold
 * reboots went FallbackHome, then Couch TV, the crash buffer stayed empty, and about 200 MB more memory was free.
 * So it is an action a person chooses, offered only where that was tested: a Google TV whose home is launcherx,
 * the Home button version, the app's own ADB link up and Couch TV already the home.
 *
 * The cost: the remote's voice button stops working. Google's assistant (katniss) logs AccountIdMissing and ends
 * the session at once with launcherx off (issue #4), so voice goes through the phone remote's search or Ask.
 */
object GoogleHomeRules {
    /** The stored setting (Store): while true, BridgeService.reenableStockHome() leaves the two packages alone. */
    const val KEY = "google_home_off"
    const val LAUNCHER = "com.google.android.apps.tv.launcherx"
    const val SETUP = "com.google.android.tungsten.setupwraith"
    /** Google's voice assistant: only restarted after the undo (#4), never switched off. */
    const val VOICE = "com.google.android.katniss"
    /** Only these two, ever. */
    val PACKAGES = listOf(SETUP, LAUNCHER)
    private val PKG = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")

    /**
     * What Home settings and Setup show. hidden: nothing (another TV, the phone only build, no link yet, or Couch
     * TV is not the home). ready: the switch off press. busy: a switch off or undo running. off: the Google home is
     * off, with the undo. off wins over everything else, so the undo is always there while it is off.
     */
    fun view(off: Boolean, googleTv: Boolean, watchBuild: Boolean, link: Boolean, aliasOn: Boolean, held: Boolean, busy: Boolean): String = when {
        busy -> "busy"
        off -> "off"
        offered(googleTv, watchBuild, link, aliasOn, held) -> "ready"
        else -> "hidden"
    }

    /** When "Switch the Google home off" is offered at all. */
    fun offered(googleTv: Boolean, watchBuild: Boolean, link: Boolean, aliasOn: Boolean, held: Boolean) =
        googleTv && watchBuild && link && aliasOn && held

    /** One shell line, and the package it switches off (null: it switches nothing off). */
    data class Step(val cmd: String, val disables: String?)

    /** The tested order: Couch TV made the home by name first, then the setup app, then the Google home. */
    fun offSteps(pkg: String): List<Step> {
        require(PKG.matches(pkg)) { "not a package name" }
        return listOf(
            Step("cmd package set-home-activity $pkg/.HomeAlias", null),
            Step("pm disable-user --user 0 $SETUP", SETUP),
            Step("pm disable-user --user 0 $LAUNCHER", LAUNCHER),
        )
    }

    /** The undo: both back on, the Google home first. */
    fun onCommands(): List<String> = listOf(LAUNCHER, SETUP).map { enable(it) }

    /** A switch off that stopped part way: whatever it already switched off goes back on, the last one first. */
    fun rollback(done: List<String>): List<String> = done.filter { it in PACKAGES }.reversed().map { enable(it) }

    private fun enable(p: String) = "pm enable --user 0 $p"

    /** Whether a shell line did what it says, from what it printed (Android prints an error but still exits 0 over ADB). */
    fun worked(cmd: String, out: String): Boolean {
        val o = out.trim()
        if (o.contains("Error", ignoreCase = true) || o.contains("Exception") || o.contains("Unknown package")) return false
        return when {
            cmd.startsWith("cmd package set-home-activity") -> o.contains("Success")
            cmd.startsWith("pm disable-user") -> o.contains("new state: disabled-user")
            cmd.startsWith("pm enable") -> o.contains("new state: enabled")
            else -> false
        }
    }

    // ------------------------------------------------------------ the words (the setup screen and the phone page; English, as SetupWords)

    const val TITLE = "Google home"
    const val OFF_BUTTON = "Switch the Google home off"
    const val CONFIRM_BUTTON = "Press again to switch it off"
    const val ON_BUTTON = "Switch the Google home back on"
    const val READY = "Couch TV becomes the only home on this TV, and the TV has more memory free."
    const val IS_OFF = "The Google home is off, so Couch TV is the only home on this TV."
    /** The one line on what it costs (#4). Not the YouTube button: Couch TV handles that itself (#3). */
    const val COST = "The cost: the remote's voice button stops working, because Google's assistant needs the Google home. Use the phone remote's search or Ask instead."
    const val WORKING = "Working on it…"
    const val ERR_OFF = "That did not work, and nothing was left switched off. Check that Couch TV can still press keys on this TV, then try again."
    const val ERR_ON = "The Google home did not come back on. Check that Couch TV can still press keys on this TV, then try again."

    fun errorWords(error: String): String = when (error) {
        "" -> ""
        "on_failed" -> ERR_ON
        else -> ERR_OFF
    }
}
