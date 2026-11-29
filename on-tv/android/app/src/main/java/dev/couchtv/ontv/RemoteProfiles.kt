package dev.couchtv.ontv

import android.content.Context
import android.view.KeyEvent

/**
 * Family fork (#9): the remotes Couch TV knows by name, so Remote buttons can say "Prime Video" instead of
 * "KEYCODE_F5". A remote it does not know still works: learn mode lists its buttons by key.
 *
 * Chromecast with Google TV remote (18d1:9450): its global-key table and a getevent capture (issue #9), and
 * Unfolded Circle's Chromecast notes (YouTube BUTTON_3, Netflix BUTTON_4).
 * BenQ GP520 remote RCI078/079 (1d5a:c080): recorded button by button on the projector against the manual's
 * numbering (issue #9, the BenQ comment). Its scan codes are the Linux keys its key layout gives (KEY_F5 is 63).
 * YouTube and Netflix both arrive as KEY_UNKNOWN (240), so only the Android key tells them apart; Netflix is
 * STEM_1 there and YouTube is BUTTON_3 (both seen on the projector). Voice search (KEY_SEARCH) never reaches Couch TV:
 * Android hands it to Google's Assistant first.
 */
object RemoteProfiles {
    const val CHROMECAST = "18d1:9450"
    const val BENQ = "1d5a:c080"

    /** Names by Android key code, for remotes where every button has its own. */
    private val CHROMECAST_KEYS = mapOf(
        KeyEvent.KEYCODE_BUTTON_3 to "YouTube",
        KeyEvent.KEYCODE_BUTTON_4 to "Netflix",
        KeyEvent.KEYCODE_TV_INPUT to "Input",
        KeyEvent.KEYCODE_PAIRING to "Pairing")

    /** Names by scan code (the Linux key), as the BenQ's key layout sends them. */
    private val BENQ_SCANS = mapOf(
        433 to "Profiles",            // KEY_LOGOFF, HID 0x0C019C
        187 to "Zoom in",             // KEY_F17, 0x07006C
        188 to "Zoom out",            // KEY_F18, 0x07006D
        63 to "Prime Video",          // KEY_F5, 0x07003E; Android key 249 (TV_INPUT_COMPONENT_1), seen on the projector
        66 to "Source",               // KEY_F8, 0x070041
        189 to "Dashboard",           // KEY_F19, 0x07006E
        217 to "Voice search",        // KEY_SEARCH, 0x0C0221
        362 to "HDMI source",         // KEY_PROGRAM, 0x0C008D
        190 to "Screen adjustment",   // KEY_F20, 0x07006F
        67 to "Projector Assistant")  // KEY_F9, 0x070042

    /** The button's name on a known remote, or null. */
    fun label(b: RemoteButtonsRules.Button): String? = label(b.remote, b.keyCode, b.scanCode)

    fun label(remote: String, keyCode: Int, scanCode: Int): String? = when (remote) {
        CHROMECAST -> CHROMECAST_KEYS[keyCode]
        BENQ -> BENQ_SCANS[scanCode] ?: when (keyCode) {
            KeyEvent.KEYCODE_STEM_1 -> "Netflix"
            KeyEvent.KEYCODE_BUTTON_3 -> "YouTube"
            else -> null
        }
        else -> null
    }

    /** "chromecast" or "benq" for the drawing on the page, by the remote that is connected. Null: none known. */
    fun profileOf(remotes: Collection<String>): String? = when {
        CHROMECAST in remotes -> "chromecast"
        BENQ in remotes -> "benq"
        else -> null
    }

    private const val SEEN = "remote_profile"

    /**
     * The known remote of this TV: one connected now, else one a set button came from, else the last one seen. A
     * Bluetooth remote can be asleep or not yet reconnected after a restart (seen on the BenQ GP520), and the drawing
     * should not come and go with it.
     */
    fun current(c: Context, setRemotes: Collection<String> = emptyList()): String? {
        val now = runCatching {
            val ids = (android.view.InputDevice.getDeviceIds() ?: IntArray(0)).toList()
                .mapNotNull { id -> android.view.InputDevice.getDevice(id) }
                .map { d -> RemoteButtonsRules.remoteId(d.vendorId, d.productId) }
            profileOf(ids)
        }.getOrNull()
        if (now != null) { if (Store.str(SEEN) != now) Store.putStr(SEEN, now); return now }
        return profileOf(setRemotes) ?: Store.str(SEEN)?.takeIf { it == "chromecast" || it == "benq" }
    }
}
