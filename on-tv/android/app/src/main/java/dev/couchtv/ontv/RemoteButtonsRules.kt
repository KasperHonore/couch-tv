package dev.couchtv.ontv

import android.view.KeyEvent

/**
 * Family fork (#9): Remote buttons. Each household chooses what a button on its remote does, for example the
 * BenQ GP520's Prime Video button opening Plex. No Android in the decisions, so RemoteButtonsRulesTest checks them
 * on a computer.
 *
 * A button is (remote, key code, scan code): the remote as "vendor:product" in hex (InputDevice ids, "" when the key
 * has no device), because on some remotes several buttons share one key code and only the scan code tells them apart
 * (Sony BRAVIA's app buttons all send BUTTON_9, free-my-tv's notes). A button learned with scan code 0 matches any
 * scan code of that key on that remote.
 *
 * The map is kept as lines "remote/keyCode/scanCode=action" (one Store string, so it survives an update and a
 * reboot like every other setting). Actions:
 *   "app:<package>"  open that app
 *   "home"           open the Couch TV home
 *   "home_settings"  open Home settings
 *   "tv_settings"    open the TV's own settings
 *   "nothing"        the button does nothing
 * A button with no line is Default: the key goes on, and the TV does what it always did.
 *
 * Never remapped, so a bad choice can never trap the remote (tv-remote-remap's rule): Home, Back, the arrows, OK,
 * power and volume.
 */
object RemoteButtonsRules {
    const val KEY = "remote_buttons"
    val ACTIONS = listOf("home", "home_settings", "tv_settings", "nothing")
    private val PKG = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val REMOTE = Regex("^([0-9a-f]{4}:[0-9a-f]{4})?$")
    /** The most buttons one TV keeps: a remote has about 20. */
    const val MAX = 64

    data class Button(val remote: String, val keyCode: Int, val scanCode: Int) {
        val id: String get() = "$remote/$keyCode/$scanCode"
    }

    /** "vendor:product" in hex, as kept in the map ("" when the key came from no device, or the ids are 0). */
    fun remoteId(vendorId: Int, productId: Int) =
        if (vendorId <= 0 && productId <= 0) "" else "%04x:%04x".format(vendorId and 0xffff, productId and 0xffff)

    private val REFUSED = setOf(
        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_TV_POWER,
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)

    /** The keys that can never be changed. */
    fun refused(keyCode: Int) = keyCode in REFUSED

    fun validAction(a: String) = a in ACTIONS || (a.startsWith("app:") && PKG.matches(a.removePrefix("app:")))

    /** One map line's button, or null when the line is not one this code wrote. */
    fun parseButton(id: String): Button? {
        val p = id.split('/')
        if (p.size != 3 || !REMOTE.matches(p[0])) return null
        val k = p[1].toIntOrNull() ?: return null
        val s = p[2].toIntOrNull() ?: return null
        if (k <= 0 || s < 0 || refused(k)) return null
        return Button(p[0], k, s)
    }

    /** The stored map. Lines that do not check out (a refused key, an unknown action) are dropped, never acted on. */
    fun parse(text: String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (line in (text ?: "").lineSequence()) {
            val i = line.indexOf('='); if (i <= 0) continue
            val b = parseButton(line.substring(0, i).trim()) ?: continue
            val a = line.substring(i + 1).trim()
            if (validAction(a) && out.size < MAX) out[b.id] = a
        }
        return out
    }

    fun format(map: Map<String, String>) = map.entries.joinToString("\n") { "${it.key}=${it.value}" }

    /**
     * The map with one button set. "default" (or an empty action) takes the button out. Null when it is refused:
     * a key that can never be changed, an action that does not check out, or a full map.
     */
    fun set(map: Map<String, String>, b: Button, action: String): Map<String, String>? {
        if (refused(b.keyCode) || parseButton(b.id) == null) return null
        val out = LinkedHashMap(map)
        if (action.isEmpty() || action == "default") { out.remove(b.id); return out }
        if (!validAction(action)) return null
        if (b.id !in out && out.size >= MAX) return null
        out[b.id] = action
        return out
    }

    /** What a key does: the line for this exact button, else for that key on that remote with any scan code. Null: Default. */
    fun lookup(map: Map<String, String>, remote: String, keyCode: Int, scanCode: Int): String? {
        if (map.isEmpty() || refused(keyCode)) return null
        return map["$remote/$keyCode/$scanCode"] ?: map["$remote/$keyCode/0"]
    }

    /** The package an "app:" action opens, or null for the others. */
    fun appOf(action: String): String? = action.takeIf { it.startsWith("app:") }?.removePrefix("app:")

    // ------------------------------------------------------------------------------------------------- learn mode

    /** How long learn mode waits for a press before it gives up. */
    const val LEARN_MS = 20_000L

    /**
     * Learn mode, one key event: "learned" (a release of a button that can be changed: report it), "refused" (a
     * release of a key that can never be changed: say so, the key still works), "swallow" (its press, its repeats),
     * or "pass" (a refused key's press and repeats go on, so Back and the arrows keep working while it waits).
     */
    fun learnStep(keyCode: Int, action: Int, canceled: Boolean): String = when {
        refused(keyCode) -> if (action == KeyEvent.ACTION_UP && !canceled) "refused" else "pass"
        action == KeyEvent.ACTION_UP && !canceled -> "learned"
        else -> "swallow"
    }
}
