package dev.couchtv.ontv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Family fork (#2): Google home off (GoogleHomeRules.kt): when it is offered, the tested order, the rollback and the words. */
class GoogleHomeRulesTest {
    private fun view(off: Boolean = false, googleTv: Boolean = true, watch: Boolean = true, link: Boolean = true,
                     alias: Boolean = true, held: Boolean = true, busy: Boolean = false) =
        GoogleHomeRules.view(off, googleTv, watch, link, alias, held, busy)

    @Test fun offeredOnlyWhereItWasTested() {
        assertEquals("ready", view())
        // not a Google TV (plain Android TV, a maker's home, Fire TV), the phone only build, no link, Couch TV not the home
        assertEquals("hidden", view(googleTv = false))
        assertEquals("hidden", view(watch = false))
        assertEquals("hidden", view(link = false))
        assertEquals("hidden", view(alias = false))
        assertEquals("hidden", view(held = false))
        assertFalse(GoogleHomeRules.offered(googleTv = true, watchBuild = true, link = true, aliasOn = true, held = false))
    }

    @Test fun theUndoIsAlwaysThereWhileItIsOff() {
        assertEquals("off", view(off = true))
        // even with no link, on another build, or with nothing else true: the person can always ask for it back
        assertEquals("off", view(off = true, googleTv = false, watch = false, link = false, alias = false, held = false))
        assertEquals("busy", view(busy = true))
        assertEquals("busy", view(off = true, busy = true))
    }

    @Test fun theTestedOrder() {
        val steps = GoogleHomeRules.offSteps("dev.couchtv.ontv")
        assertEquals(listOf(
            "cmd package set-home-activity dev.couchtv.ontv/.HomeAlias",
            "pm disable-user --user 0 com.google.android.tungsten.setupwraith",
            "pm disable-user --user 0 com.google.android.apps.tv.launcherx"), steps.map { it.cmd })
        assertEquals(listOf(null, GoogleHomeRules.SETUP, GoogleHomeRules.LAUNCHER), steps.map { it.disables })
        // the real package name at runtime (a renamed build keeps its own)
        assertTrue(GoogleHomeRules.offSteps("dev.couchtv.ontv.debug")[0].cmd.endsWith("dev.couchtv.ontv.debug/.HomeAlias"))
        assertThrows { GoogleHomeRules.offSteps("dev.couchtv.ontv; reboot") }
    }

    @Test fun neverAnyOtherPackage() {
        val all = GoogleHomeRules.offSteps("dev.couchtv.ontv").mapNotNull { it.disables } + GoogleHomeRules.onCommands() +
            GoogleHomeRules.rollback(listOf("com.google.android.tvlauncher", "com.example.app", GoogleHomeRules.SETUP))
        all.forEach { assertTrue(it, it == GoogleHomeRules.SETUP || it == GoogleHomeRules.LAUNCHER || it.endsWith(GoogleHomeRules.SETUP) || it.endsWith(GoogleHomeRules.LAUNCHER)) }
        assertEquals(listOf("pm enable --user 0 ${GoogleHomeRules.SETUP}"),
            GoogleHomeRules.rollback(listOf("com.google.android.tvlauncher", "com.example.app", GoogleHomeRules.SETUP)))
    }

    @Test fun aStopPartWaySwitchesBackOnWhatItSwitchedOff() {
        assertEquals(emptyList<String>(), GoogleHomeRules.rollback(emptyList()))
        // the Google home failed after the setup app went off: only the setup app goes back on
        assertEquals(listOf("pm enable --user 0 com.google.android.tungsten.setupwraith"), GoogleHomeRules.rollback(listOf(GoogleHomeRules.SETUP)))
        // both (a check after the last step): the last one first
        assertEquals(listOf("pm enable --user 0 com.google.android.apps.tv.launcherx", "pm enable --user 0 com.google.android.tungsten.setupwraith"),
            GoogleHomeRules.rollback(listOf(GoogleHomeRules.SETUP, GoogleHomeRules.LAUNCHER)))
        // the undo: both on, the Google home first
        assertEquals(listOf("pm enable --user 0 com.google.android.apps.tv.launcherx", "pm enable --user 0 com.google.android.tungsten.setupwraith"),
            GoogleHomeRules.onCommands())
    }

    @Test fun whatAndroidPrints() {
        assertTrue(GoogleHomeRules.worked("cmd package set-home-activity dev.couchtv.ontv/.HomeAlias", "Success\n"))
        assertFalse(GoogleHomeRules.worked("cmd package set-home-activity dev.couchtv.ontv/.HomeAlias", "Error: component not found\n"))
        assertTrue(GoogleHomeRules.worked("pm disable-user --user 0 com.google.android.apps.tv.launcherx",
            "Package com.google.android.apps.tv.launcherx new state: disabled-user\n"))
        assertFalse(GoogleHomeRules.worked("pm disable-user --user 0 com.google.android.apps.tv.launcherx",
            "Exception occurred while executing 'disable-user':\njava.lang.SecurityException: Shell cannot change component state"))
        assertFalse(GoogleHomeRules.worked("pm disable-user --user 0 com.google.android.apps.tv.launcherx", ""))
        assertTrue(GoogleHomeRules.worked("pm enable --user 0 com.google.android.apps.tv.launcherx",
            "Package com.google.android.apps.tv.launcherx new state: enabled\n"))
        assertFalse(GoogleHomeRules.worked("pm enable --user 0 com.example", "Unknown package: com.example"))
        assertFalse(GoogleHomeRules.worked("reboot", "Success"))
    }

    @Test fun theWordsSayWhatItCosts() {
        assertTrue(GoogleHomeRules.COST.contains("voice button"))
        assertTrue(GoogleHomeRules.COST.contains("phone remote's search or Ask"))
        // Couch TV handles the YouTube button itself (#3): not a cost
        assertFalse(GoogleHomeRules.COST.contains("YouTube"))
        assertEquals("", GoogleHomeRules.errorWords(""))
        assertEquals(GoogleHomeRules.ERR_ON, GoogleHomeRules.errorWords("on_failed"))
        assertEquals(GoogleHomeRules.ERR_OFF, GoogleHomeRules.errorWords("off_failed"))
        listOf(GoogleHomeRules.READY, GoogleHomeRules.IS_OFF, GoogleHomeRules.COST, GoogleHomeRules.ERR_OFF, GoogleHomeRules.ERR_ON)
            .forEach { assertFalse(it, Regex("[–—]").containsMatchIn(it)) }
    }

    private fun assertThrows(f: () -> Unit) {
        val threw = try { f(); false } catch (e: IllegalArgumentException) { true }
        assertTrue("expected IllegalArgumentException", threw)
    }
}
