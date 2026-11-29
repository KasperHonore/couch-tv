package dev.couchtv.ontv

import android.content.pm.PackageManager
import android.view.KeyEvent

/**
 * Which keys the Home button watch (WatchService) catches, with no Android in the decision, so
 * WatchKeysTest checks it on a computer.
 *
 * Family fork (#3): with Google TV's home (launcherx) switched off, as on the owner's Chromecast with
 * Google TV, the remote's YouTube button did nothing. It arrives as KEYCODE_BUTTON_3 (HID 0x0C0077), and
 * Android's global keys hand it to launcherx's GlobalKeyListener_Receiver, which is off. While launcherx is
 * off the watch catches that key and opens YouTube itself. While launcherx is on nothing changes.
 * KEYCODE_MACRO_1 also goes to launcherx, but which button sends it is unknown, so it is left alone.
 */
object WatchKeys {
    const val LAUNCHERX = "com.google.android.apps.tv.launcherx"
    const val YOUTUBE = "com.google.android.youtube.tv"

    enum class Act { PASS, SWALLOW, OPEN_HOME, OPEN_YOUTUBE }

    /** Whether the watch asks Android for key events at all (off on every other TV: no key passes through it). */
    fun wantsKeys(replacePatchWall: Boolean, hisense: Boolean, launcherxOff: Boolean) = replacePatchWall || hisense || launcherxOff

    /**
     * One key event: PASS lets it go on; the others swallow it. A caught key acts once, on a release
     * that was not cancelled; its press and a long press's repeats are only swallowed.
     */
    fun decide(keyCode: Int, action: Int, canceled: Boolean, catchesHome: Boolean, replacePatchWall: Boolean, launcherxOff: Boolean): Act {
        val open = when {
            keyCode == KeyEvent.KEYCODE_HOME && catchesHome -> Act.OPEN_HOME          // Hisense (#202)
            keyCode == KeyEvent.KEYCODE_BUTTON_5 && replacePatchWall -> Act.OPEN_HOME // Xiaomi PatchWall
            keyCode == KeyEvent.KEYCODE_BUTTON_3 && launcherxOff -> Act.OPEN_YOUTUBE  // YouTube button, launcherx off
            else -> return Act.PASS
        }
        return if (action == KeyEvent.ACTION_UP && !canceled) open else Act.SWALLOW
    }

    /** launcherx is installed and switched off (by the TV's owner, or `pm disable-user`). Missing or on: false. */
    fun isOff(enabledSetting: Int?) = enabledSetting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
        enabledSetting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER ||
        enabledSetting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED

    /** Reads launcherx's switch (null when it is not installed or not visible). One binder call, never per key. */
    fun launcherxOff(pm: PackageManager) = isOff(runCatching { pm.getApplicationEnabledSetting(LAUNCHERX) }.getOrNull())
}
