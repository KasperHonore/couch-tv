package dev.couchtv.ontv

/**
 * Family fork, issue #1: never switch the home alias off while Couch TV is the only home on the TV. On the owner's
 * Chromecast with Google TV (Android 14) Google's home (launcherx) and its setup app (setupwraith) are switched off,
 * so .HomeAlias is the only real HOME. With it off too, Android has only Settings' FallbackHome (a blank screen that
 * waits for a real home), and Wireless debugging is off again after a restart, so nobody could reach the TV to fix it.
 * Switching the alias on is never refused. Plain decisions, so HomeGuardTest checks them on a computer.
 */
object HomeGuard {
    /** The reason App.setHomeEnabled(off) was refused, for logs and the phone API (409, with SetupWords.ONLY_HOME). */
    const val ONLY_HOME = "only_home"

    /**
     * Not a home a person can use: Settings' boot placeholder, and setup wizards (a setup app's HOME only runs the
     * first-time setup again). Counting them as a home could leave the TV with no home at all, so they are left out.
     */
    private val NOT_A_HOME_PACKAGES = setOf("com.android.provision", "com.google.android.setupwizard",
        "com.google.android.tungsten.setupwraith", "com.google.android.tv.setupwraith", "com.amazon.tv.oobe")

    fun notAHome(component: String): Boolean {
        val pkg = component.substringBefore('/')
        val cls = component.substringAfter('/', "").substringAfterLast('.')
        return cls == "FallbackHome" || pkg in NOT_A_HOME_PACKAGES
    }

    /**
     * Whether the alias may go off. [homes]: the enabled HOME activities Android lists ("package/class"), or null
     * when the list could not be read (then it stays on: unsure means refuse). [own]: this app's package; none of
     * its own activities count, they all go with the alias.
     */
    fun mayTurnOff(homes: List<String>?, own: String): Boolean =
        homes != null && homes.any { it.substringBefore('/') != own && !notAHome(it) }
}
