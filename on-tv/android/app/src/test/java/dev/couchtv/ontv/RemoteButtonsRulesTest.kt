package dev.couchtv.ontv

import android.view.KeyEvent
import dev.couchtv.ontv.RemoteButtonsRules.Button
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Remote buttons (#9): the stored map, the keys that never change, and learn mode. */
class RemoteButtonsRulesTest {
    private val chromecast = "18d1:9450"
    private val youTube = Button(chromecast, KeyEvent.KEYCODE_BUTTON_3, 0)

    @Test fun theRemoteIsVendorAndProductInHex() {
        assertEquals("18d1:9450", RemoteButtonsRules.remoteId(0x18d1, 0x9450))
        assertEquals("1d5a:c080", RemoteButtonsRules.remoteId(0x1d5a, 0xc080))
        assertEquals("", RemoteButtonsRules.remoteId(0, 0))
    }

    @Test fun aMappedButtonActsAndAnUnmappedOneGoesOn() {
        val m = RemoteButtonsRules.set(emptyMap(), youTube, "app:com.plexapp.android")!!
        assertEquals("app:com.plexapp.android", RemoteButtonsRules.lookup(m, chromecast, KeyEvent.KEYCODE_BUTTON_3, 0))
        // learned with scan code 0: any scan code of that key on that remote
        assertEquals("app:com.plexapp.android", RemoteButtonsRules.lookup(m, chromecast, KeyEvent.KEYCODE_BUTTON_3, 0x77))
        assertNull(RemoteButtonsRules.lookup(m, chromecast, KeyEvent.KEYCODE_BUTTON_4, 0))   // Netflix: Default
        assertNull(RemoteButtonsRules.lookup(m, "1d5a:c080", KeyEvent.KEYCODE_BUTTON_3, 0))  // another remote
        assertEquals("com.plexapp.android", RemoteButtonsRules.appOf("app:com.plexapp.android"))
        assertNull(RemoteButtonsRules.appOf("home"))
    }

    @Test fun buttonsThatShareAKeyAreToldApartByScanCode() {
        val sony = "054c:0001"
        var m = RemoteButtonsRules.set(emptyMap(), Button(sony, KeyEvent.KEYCODE_BUTTON_9, 0x501), "home")!!
        m = RemoteButtonsRules.set(m, Button(sony, KeyEvent.KEYCODE_BUTTON_9, 0x502), "nothing")!!
        assertEquals("home", RemoteButtonsRules.lookup(m, sony, KeyEvent.KEYCODE_BUTTON_9, 0x501))
        assertEquals("nothing", RemoteButtonsRules.lookup(m, sony, KeyEvent.KEYCODE_BUTTON_9, 0x502))
        assertNull(RemoteButtonsRules.lookup(m, sony, KeyEvent.KEYCODE_BUTTON_9, 0x503))
    }

    @Test fun defaultTakesTheButtonOut() {
        val m = RemoteButtonsRules.set(emptyMap(), youTube, "home")!!
        assertEquals(emptyMap<String, String>(), RemoteButtonsRules.set(m, youTube, "default"))
        assertEquals(emptyMap<String, String>(), RemoteButtonsRules.set(m, youTube, ""))
    }

    @Test fun homeBackArrowsOkPowerAndVolumeAreRefused() {
        for (k in listOf(KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)) {
            assertTrue("key $k", RemoteButtonsRules.refused(k))
            assertNull("key $k", RemoteButtonsRules.set(emptyMap(), Button(chromecast, k, 0), "home"))
            // a line someone wrote by hand is dropped, never acted on
            assertEquals("key $k", emptyMap<String, String>(), RemoteButtonsRules.parse("$chromecast/$k/0=home"))
            assertNull("key $k", RemoteButtonsRules.lookup(mapOf("$chromecast/$k/0" to "home"), chromecast, k, 0))
        }
        assertFalse(RemoteButtonsRules.refused(KeyEvent.KEYCODE_BUTTON_3))
    }

    @Test fun onlyKnownActionsAndRealPackageNames() {
        assertTrue(RemoteButtonsRules.validAction("tv_settings"))
        assertTrue(RemoteButtonsRules.validAction("app:com.plexapp.android"))
        assertFalse(RemoteButtonsRules.validAction("app:"))
        assertFalse(RemoteButtonsRules.validAction("app:plex"))
        assertFalse(RemoteButtonsRules.validAction("app:com.plex; rm -rf /"))
        assertFalse(RemoteButtonsRules.validAction("shell"))
        assertNull(RemoteButtonsRules.set(emptyMap(), youTube, "shell"))
    }

    @Test fun theMapSurvivesBeingWrittenAndReadBack() {
        var m = RemoteButtonsRules.set(emptyMap(), youTube, "app:com.plexapp.android")!!
        m = RemoteButtonsRules.set(m, Button("1d5a:c080", KeyEvent.KEYCODE_BUTTON_8, 0), "home_settings")!!
        assertEquals(m, RemoteButtonsRules.parse(RemoteButtonsRules.format(m)))
        // junk and half lines are dropped
        assertEquals(m, RemoteButtonsRules.parse(RemoteButtonsRules.format(m) + "\nnonsense\n=home\nzz:zz/190/0=home\n18d1:9450/x/0=home"))
        assertEquals(emptyMap<String, String>(), RemoteButtonsRules.parse(null))
    }

    @Test fun theMapHasAnEnd() {
        var m: Map<String, String> = emptyMap()
        for (i in 1..RemoteButtonsRules.MAX) m = RemoteButtonsRules.set(m, Button(chromecast, 1000 + i, 0), "nothing")!!
        assertNull(RemoteButtonsRules.set(m, Button(chromecast, 2000, 0), "nothing"))
        // changing one that is there still works
        assertEquals("home", RemoteButtonsRules.set(m, Button(chromecast, 1001, 0), "home")!!["$chromecast/1001/0"])
    }

    @Test fun learnModeReportsAReleaseAndLetsTheFixedKeysWork() {
        val up = KeyEvent.ACTION_UP; val down = KeyEvent.ACTION_DOWN
        assertEquals("swallow", RemoteButtonsRules.learnStep(KeyEvent.KEYCODE_BUTTON_3, down, false))
        assertEquals("learned", RemoteButtonsRules.learnStep(KeyEvent.KEYCODE_BUTTON_3, up, false))
        assertEquals("swallow", RemoteButtonsRules.learnStep(KeyEvent.KEYCODE_BUTTON_3, up, true))
        assertEquals("pass", RemoteButtonsRules.learnStep(KeyEvent.KEYCODE_BACK, down, false))
        assertEquals("refused", RemoteButtonsRules.learnStep(KeyEvent.KEYCODE_BACK, up, false))
        assertEquals("pass", RemoteButtonsRules.learnStep(KeyEvent.KEYCODE_DPAD_DOWN, down, false))
    }
}
