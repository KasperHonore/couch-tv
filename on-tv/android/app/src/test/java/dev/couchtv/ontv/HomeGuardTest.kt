package dev.couchtv.ontv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Family issue #1 (HomeGuard.kt): the home alias never goes off while Couch TV is the only home. The owner's Chromecast
 * with Google TV (Android 14) has launcherx and setupwraith switched off, so .HomeAlias is its only real HOME.
 */
class HomeGuardTest {
    private val own = "dev.couchtv.ontv"
    private val alias = "$own/$own.HomeAlias"
    private val fallback = "com.android.tv.settings/com.android.tv.settings.system.FallbackHome"
    private val launcherx = "com.google.android.apps.tv.launcherx/com.google.android.apps.tv.launcherx.home.HomeActivity"

    @Test fun refusedWhenCouchTvIsTheOnlyHome() {
        assertFalse("only Settings' FallbackHome left", HomeGuard.mayTurnOff(listOf(alias, fallback), own))
        assertFalse(HomeGuard.mayTurnOff(listOf(alias), own))
        assertFalse(HomeGuard.mayTurnOff(emptyList(), own))
        // the phone build's settings fallback, and a plain Android one
        assertFalse(HomeGuard.mayTurnOff(listOf(alias, "com.android.settings/com.android.settings.FallbackHome"), own))
        assertFalse(HomeGuard.mayTurnOff(listOf(alias, "com.android.settings/.FallbackHome"), own))
    }

    @Test fun allowedWhenAnotherLauncherIsEnabled() {
        assertTrue(HomeGuard.mayTurnOff(listOf(alias, fallback, launcherx), own))
        assertTrue(HomeGuard.mayTurnOff(listOf(alias, "com.google.android.tvlauncher/.MainActivity"), own))
        assertTrue("any other launcher counts", HomeGuard.mayTurnOff(listOf(alias, fallback, "com.example.dumbtv/.Home"), own))
        assertTrue("the tv-home launcher too", HomeGuard.mayTurnOff(listOf(alias, "app.couchtv.launcher/.MainActivity"), own))
    }

    @Test fun thisAppsOwnActivitiesNeverCount() {
        // they all go with the alias (or are not HOME at all), so they cannot be the home left behind
        assertFalse(HomeGuard.mayTurnOff(listOf(alias, "$own/$own.HomeActivity", "$own/.SetupActivity", fallback), own))
        // the debug build's own package is the one passed in
        assertFalse(HomeGuard.mayTurnOff(listOf("$own.debug/$own.HomeAlias", fallback), "$own.debug"))
    }

    @Test fun setupWizardsAreNotAHome() {
        // a setup app's HOME only runs first-time setup again: not a home to leave the TV with
        for (w in listOf("com.google.android.tungsten.setupwraith/.MainActivity", "com.android.provision/.DefaultActivity",
            "com.google.android.setupwizard/.SetupWizardActivity", "com.amazon.tv.oobe/.Main"))
            assertFalse(w, HomeGuard.mayTurnOff(listOf(alias, fallback, w), own))
        assertTrue(HomeGuard.notAHome(fallback))
        assertFalse(HomeGuard.notAHome(launcherx))
    }

    @Test fun unsureMeansItStaysOn() {
        assertFalse("the list could not be read", HomeGuard.mayTurnOff(null, own))
    }

    private val src = File("src/main/java/dev/couchtv/ontv")
    private fun read(f: String) = File(src, f).readText()

    @Test fun setHomeEnabledRefusesOffAndNeverOn() {
        val app = read("App.kt").substringAfter("fun setHomeEnabled(c: Context, on: Boolean): Boolean").substringBefore("private fun otherHomes")
        assertTrue(app.contains("if (!on && homeEnabled(c) && !HomeGuard.mayTurnOff(otherHomes(c), c.packageName))"))
        assertTrue(app.contains("return false"))
        // unsure means refuse: a failed query is null, never an empty "allowed" list
        val q = read("App.kt").substringAfter("private fun otherHomes").substringBefore("\n    }")
        assertTrue(q.contains("CATEGORY_HOME") && q.contains("runCatching") && q.contains(".getOrNull()"))
    }

    @Test fun everyCallerHandlesTheRefusal() {
        // the only way the app switches the alias is App.setHomeEnabled
        src.listFiles()!!.filter { it.extension == "kt" && it.name != "App.kt" }.forEach {
            assertFalse(it.name, it.readText().contains("setComponentEnabledSetting"))
        }
        val setup = read("SetupActivity.kt")
        assertFalse("every switch off checks the answer", Regex("""(?<!if \(|= !|onlyHome = !)App\.setHomeEnabled\(this, false\)""").containsMatchIn(setup))
        assertTrue(setup.contains("if (onlyHome) SetupWords.ONLY_HOME else SetupWords.homeStepLine("))
        assertTrue(setup.contains("if (onlyHome) screens.step(0, SetupWords.UNDO_KEPT_TITLE"))
        // the phone API answers 409, and undoHome still clears its flag
        assertTrue(read("Server.kt").contains("if (!App.setHomeEnabled(App.instance, on)) return json(409, err(SetupWords.ONLY_HOME).put(\"reason\", HomeGuard.ONLY_HOME))"))
        val undo = read("HomeKey.kt").substringAfter("private fun undoHome(app: Context)").substringBefore("private fun fail(")
        assertTrue(undo.contains("store(app).edit().remove(TURNED_ON).commit()"))
        assertTrue(undo.contains("HomeGuard.ONLY_HOME"))
    }

    @Test fun theManifestLetsTheAppSeeOtherHomes() {
        // Android 11+: without the HOME intent in <queries> (or QUERY_ALL_PACKAGES) only this app would be listed, and
        // the guard would always refuse. The Play build drops QUERY_ALL_PACKAGES, so the <queries> entry is what counts.
        val m = File("src/main/AndroidManifest.xml").readText().substringAfter("<queries>").substringBefore("</queries>")
        assertTrue(Regex("""<intent>\s*<action android:name="android.intent.action.MAIN" />\s*<category android:name="android.intent.category.HOME" />\s*</intent>""").containsMatchIn(m))
        for (f in listOf("play", "github", "watch")) {
            val o = File("src/$f/AndroidManifest.xml")
            if (o.exists()) assertFalse(f, Regex("""<queries[^>]*tools:node="(remove|replace)"""").containsMatchIn(o.readText()))
        }
    }
}
