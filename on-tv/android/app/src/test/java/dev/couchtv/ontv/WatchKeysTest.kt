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

    @Test fun keysAreRequestedOnlyWhenSomethingIsCaught() {
        assertFalse(WatchKeys.wantsKeys(false, false, false))
        assertTrue(WatchKeys.wantsKeys(false, false, true))
        assertTrue(WatchKeys.wantsKeys(true, false, false))
        assertTrue(WatchKeys.wantsKeys(false, true, false))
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
