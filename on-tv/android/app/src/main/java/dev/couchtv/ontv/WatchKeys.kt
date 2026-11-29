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

    enum class Act { PASS, SWALLOW, OPEN_HOME, OPEN_YOUTUBE, MAPPED }

    /**
     * Whether the watch asks Android for key events at all (off on every other TV: no key passes through it).
     * [remap]: Remote buttons (#9) has a button set, or is learning one. Some TVs break volume while any key filter
     * is on (Hisense, TCL), so it is asked for only then.
     */
    fun wantsKeys(replacePatchWall: Boolean, hisense: Boolean, launcherxOff: Boolean, remap: Boolean = false) =
        replacePatchWall || hisense || launcherxOff || remap

    /**
     * One key event: PASS lets it go on; the others swallow it. A caught key acts once, on a release
     * that was not cancelled; its press and a long press's repeats are only swallowed.
     */
    fun decide(keyCode: Int, action: Int, canceled: Boolean, catchesHome: Boolean, replacePatchWall: Boolean, launcherxOff: Boolean,
               mapped: String? = null): Act {
        val open = when {
            mapped != null -> Act.MAPPED                                               // Remote buttons (#9) first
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

    /**
     * Family fork (#8): catch the YouTube button only where Android would have handed BUTTON_3 to launcherx.
     * On a BenQ GP520 (MediaTek) BUTTON_3 belongs to MediaTek's hotkey dispatcher and the YouTube button works
     * with launcherx off, so catching it there would take that key from MediaTek. [owner] is the package that
     * the TV's global-key table gives BUTTON_3 (null: the table could not be read, or BUTTON_3 is not in it).
     * Unknown owner: only a Chromecast with Google TV keeps the #3 behaviour, where the owner is known to be launcherx.
     */
    fun catchesYouTube(launcherxOff: Boolean, owner: String?, chromecast: Boolean) =
        launcherxOff && (if (owner != null) owner == LAUNCHERX else chromecast)

    /** One `<key keyCode="KEYCODE_..." component="pkg/cls"/>` of the global-key table: the package for [keyName], or null. */
    fun ownerIn(entries: List<Pair<String?, String?>>, keyName: String = "KEYCODE_BUTTON_3"): String? =
        entries.lastOrNull { it.first == keyName }?.second?.substringBefore('/')?.takeIf { it.isNotBlank() }

    /** BUTTON_3's owner, read once ("" = unknown). The table is part of the firmware, so it does not change. */
    @Volatile private var owner3: String? = null

    /** The YouTube button is caught on this TV right now (#3, #8). One binder call; the global-key table is read once. */
    fun youTubeCaught(c: android.content.Context): Boolean {
        val owner = owner3 ?: (button3Owner(c) ?: "").also {
            owner3 = it; android.util.Log.i("couchtv.watch", "BUTTON_3 global key owner: ${it.ifEmpty { "unknown" }}")
        }
        return catchesYouTube(launcherxOff(c.packageManager), owner.ifEmpty { null },
            isChromecast(android.os.Build.MANUFACTURER, android.os.Build.MODEL))
    }

    /** A Google Chromecast with Google TV (4K "sabrina", HD "boreal"). */
    fun isChromecast(manufacturer: String, model: String) =
        manufacturer.equals("Google", ignoreCase = true) && model.startsWith("Chromecast", ignoreCase = true)

    /**
     * Reads BUTTON_3's owner from the framework's global-key table (`config_globalKeys`, the device's global_keys.xml,
     * overlays included), as Android's GlobalKeyManager does. Once per connect, never per key. Null when unreadable.
     */
    fun button3Owner(c: android.content.Context): String? = runCatching {
        val res = c.resources
        val id = res.getIdentifier("config_globalKeys", "xml", "android")
        if (id == 0) return null
        val entries = ArrayList<Pair<String?, String?>>()
        res.getXml(id).use { p ->
            var ev = p.eventType
            while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (ev == org.xmlpull.v1.XmlPullParser.START_TAG && p.name == "key")
                    entries += p.getAttributeValue(null, "keyCode") to p.getAttributeValue(null, "component")
                ev = p.next()
            }
        }
        ownerIn(entries)
    }.getOrNull()
}
