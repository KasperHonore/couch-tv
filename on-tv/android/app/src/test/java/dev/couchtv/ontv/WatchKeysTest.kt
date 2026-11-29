package dev.couchtv.ontv

import android.content.pm.PackageManager
import android.view.KeyEvent
import dev.couchtv.ontv.WatchKeys.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Home button watch's key rules: the YouTube button is caught only while launcherx is off (#3). */
class WatchKeysTest {
    private val down = KeyEvent.ACTION_DOWN
    private val up = KeyEvent.ACTION_UP
    private fun d(key: Int, action: Int, canceled: Boolean = false, home: Boolean = false, pw: Boolean = false, lx: Boolean = false) =
        WatchKeys.decide(key, action, canceled, home, pw, lx)

    @Test fun youTubeButtonOpensYouTubeOnlyWhileLauncherxIsOff() {
        assertEquals(Act.SWALLOW, d(KeyEvent.KEYCODE_BUTTON_3, down, lx = true))
        assertEquals(Act.OPEN_YOUTUBE, d(KeyEvent.KEYCODE_BUTTON_3, up, lx = true))
        assertEquals(Act.SWALLOW, d(KeyEvent.KEYCODE_BUTTON_3, up, canceled = true, lx = true))
        assertEquals(Act.PASS, d(KeyEvent.KEYCODE_BUTTON_3, down))
        assertEquals(Act.PASS, d(KeyEvent.KEYCODE_BUTTON_3, up))
        // the Hisense and PatchWall switches do not catch it
        assertEquals(Act.PASS, d(KeyEvent.KEYCODE_BUTTON_3, up, home = true, pw = true))
    }

    @Test fun otherKeysGoOn() {
        for (k in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_4,
                KeyEvent.KEYCODE_MACRO_1, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BUTTON_5, KeyEvent.KEYCODE_VOLUME_UP)) {
            assertEquals("key $k", Act.PASS, d(k, down, lx = true))
            assertEquals("key $k", Act.PASS, d(k, up, lx = true))
        }
    }

    @Test fun hisenseHomeAndPatchWallUnchanged() {
        assertEquals(Act.SWALLOW, d(KeyEvent.KEYCODE_HOME, down, home = true))
        assertEquals(Act.OPEN_HOME, d(KeyEvent.KEYCODE_HOME, up, home = true))
        assertEquals(Act.SWALLOW, d(KeyEvent.KEYCODE_HOME, up, canceled = true, home = true))
        assertEquals(Act.PASS, d(KeyEvent.KEYCODE_HOME, up))
        assertEquals(Act.SWALLOW, d(KeyEvent.KEYCODE_BUTTON_5, down, pw = true))
        assertEquals(Act.OPEN_HOME, d(KeyEvent.KEYCODE_BUTTON_5, up, pw = true))
        assertEquals(Act.PASS, d(KeyEvent.KEYCODE_BUTTON_5, up))
        assertEquals(Act.OPEN_HOME, d(KeyEvent.KEYCODE_HOME, up, home = true, lx = true))
    }

    // Remote buttons (#9): a mapped button acts on release and wins over the built-in rules
    @Test fun aMappedButtonActsOnReleaseAndSwallowsItsPress() {
        fun m(key: Int, action: Int, canceled: Boolean = false, lx: Boolean = false) =
            WatchKeys.decide(key, action, canceled, false, false, lx, mapped = "app:com.plexapp.android")
        assertEquals(Act.SWALLOW, m(KeyEvent.KEYCODE_BUTTON_3, down))
        assertEquals(Act.MAPPED, m(KeyEvent.KEYCODE_BUTTON_3, up))
        assertEquals(Act.SWALLOW, m(KeyEvent.KEYCODE_BUTTON_3, up, canceled = true))
        assertEquals(Act.MAPPED, m(KeyEvent.KEYCODE_BUTTON_3, up, lx = true))   // Plex, not YouTube
        assertEquals(Act.PASS, WatchKeys.decide(KeyEvent.KEYCODE_BUTTON_4, up, false, false, false, true, mapped = null))
        assertTrue(WatchKeys.wantsKeys(false, false, false, remap = true))
    }

    @Test fun keysAreRequestedOnlyWhenSomethingIsCaught() {
        assertFalse(WatchKeys.wantsKeys(false, false, false))
        assertTrue(WatchKeys.wantsKeys(false, false, true))
        assertTrue(WatchKeys.wantsKeys(true, false, false))
        assertTrue(WatchKeys.wantsKeys(false, true, false))
    }

    // #8: BUTTON_3 is caught only where the global-key table gives it to launcherx
    @Test fun youTubeButtonIsCaughtOnlyWhenLauncherxOwnsButton3() {
        val lx = WatchKeys.LAUNCHERX
        assertTrue(WatchKeys.catchesYouTube(true, lx, chromecast = false))       // owner launcherx, off
        assertFalse(WatchKeys.catchesYouTube(false, lx, chromecast = true))      // launcherx on
        assertFalse(WatchKeys.catchesYouTube(true, "com.mediatek.tv.service", chromecast = false))  // BenQ GP520
        assertFalse(WatchKeys.catchesYouTube(true, "com.mediatek.tv.service", chromecast = true))
        assertFalse(WatchKeys.catchesYouTube(true, null, chromecast = false))    // unknown owner: pass
        assertTrue(WatchKeys.catchesYouTube(true, null, chromecast = true))      // unknown on a Chromecast: as #3
    }

    @Test fun button3OwnerComesFromTheGlobalKeyTable() {
        val benq = listOf<Pair<String?, String?>>(
            "KEYCODE_BUTTON_3" to "com.mediatek.tv.service/com.mediatek.hotkey.dispatcher.GlobalKeyReceiver",
            "KEYCODE_BUTTON_4" to "com.mediatek.tv.service/com.mstar.netflixobserver.NetflixKeyReceiver",
            "KEYCODE_GUIDE" to "com.google.android.apps.tv.launcherx/.GlobalKeyListener_Receiver")
        assertEquals("com.mediatek.tv.service", WatchKeys.ownerIn(benq))
        val chromecast = listOf<Pair<String?, String?>>(
            "KEYCODE_BUTTON_3" to "com.google.android.apps.tv.launcherx/.GlobalKeyListener_Receiver",
            "KEYCODE_BUTTON_4" to "com.google.android.apps.tv.chromecastservice/.Netflix")
        assertEquals(WatchKeys.LAUNCHERX, WatchKeys.ownerIn(chromecast))
        assertEquals(null, WatchKeys.ownerIn(benq.drop(1)))                       // BUTTON_3 not in the table
        assertEquals(null, WatchKeys.ownerIn(listOf("KEYCODE_BUTTON_3" to null)))
        assertEquals(null, WatchKeys.ownerIn(emptyList()))
    }

    @Test fun chromecastIsTheGoogleDongleOnly() {
        assertTrue(WatchKeys.isChromecast("Google", "Chromecast"))
        assertTrue(WatchKeys.isChromecast("Google", "Chromecast HD"))
        assertFalse(WatchKeys.isChromecast("BenQ", "BenQGP01"))
        assertFalse(WatchKeys.isChromecast("Google", "Google TV Streamer"))
    }

    @Test fun launcherxCountsAsOffOnlyWhenSwitchedOff() {
        assertTrue(WatchKeys.isOff(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER))
        assertTrue(WatchKeys.isOff(PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
        assertTrue(WatchKeys.isOff(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED))
        assertFalse(WatchKeys.isOff(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT))
        assertFalse(WatchKeys.isOff(PackageManager.COMPONENT_ENABLED_STATE_ENABLED))
        assertFalse(WatchKeys.isOff(null))   // not installed: another TV
    }
}
