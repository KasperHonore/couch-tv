package dev.couchtv.ontv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** household.json made from an older install (Household.kt), and one dock per person kept in step with app-order.json. */
class HouseholdTest {
    /** An install's prefs and data files, as plain maps. */
    private class FakeTv : HouseholdStore.Env {
        val prefs = HashMap<String, String>()
        val files = HashMap<String, String>()
        var immichInstance: String? = null
        var immichAlbum: String? = null
        var writes = 0
        override fun str(k: String) = prefs[k]
        override fun putStr(k: String, v: String?) { if (v == null) prefs.remove(k) else prefs[k] = v }
        override fun readJson(name: String): Any? = files[name]?.let { if (it.startsWith("[")) JSONArray(it) else JSONObject(it) }
        override fun writeJson(name: String, v: Any) { files[name] = v.toString(); writes++ }
        override fun deleteJson(name: String) { files.remove(name) }
        override fun immich() = immichInstance to immichAlbum
        override fun tvName() = "Living room"
        fun json(name: String) = JSONObject(files[name]!!)
    }

    private val people = JSONArray()
        .put(JSONObject().put("id", "anna").put("name", "Anna").put("colour", "#ff8800"))
        .put(JSONObject().put("id", "ben").put("name", "Ben").put("kid", true))
        .put(JSONObject().put("id", "visitor").put("name", "Visitor").put("guest", true))
    private val order = JSONObject().put("order", JSONArray(listOf("com.plexapp.android", "com.netflix.ninja", "input:hdmi1", "com.spotify.tv.android"))).put("line", 3)

    private fun oldInstall() = FakeTv().apply {
        prefs["people"] = people.toString()
        prefs["who"] = "ben"
        files["app-order.json"] = order.toString()
        files["home-settings.json"] = JSONObject().put("look", "night").toString()
        immichInstance = "https://photos.example"
        immichAlbum = "0f8fad5b-d9cb-469f-a165-70867728950e"
    }

    @Test fun anUpgradeKeepsPeopleWhoDockAndImmich() {
        val tv = oldInstall()
        val before = HashMap(tv.files) to HashMap(tv.prefs)
        val store = HouseholdStore(tv)
        val h = store.load()

        assertEquals(Household.SCHEMA, h.getInt("schema"))
        assertEquals(Household.canon(people), Household.canon(Household.projection(h)))
        assertEquals("ben", h.getJSONObject("device").getString("last_profile"))
        assertEquals("Living room", h.getJSONObject("device").getString("name"))
        for (who in listOf("anna", "ben", "visitor", null)) {
            val d = store.dock(who)!!
            assertEquals(listOf("com.plexapp.android", "com.netflix.ninja", "input:hdmi1", "com.spotify.tv.android"), d.order)
            assertEquals(3, d.line)
        }
        val src = h.getJSONObject("household").getJSONObject("photo_source")
        assertEquals("immich", src.getString("provider"))
        assertEquals("https://photos.example", src.getString("instance"))
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", src.getJSONArray("album_ids").getString(0))
        assertEquals(Household.IMMICH_REF, src.getString("credential_ref"))

        // the older files and prefs are left exactly as they were
        before.first.forEach { (k, v) -> assertEquals(v, tv.files[k]) }
        assertEquals(before.second, tv.prefs)
    }

    @Test fun theMigrationRunsOnce() {
        val tv = oldInstall()
        HouseholdStore(tv).load()
        val first = tv.files["household.json"]
        // a restart: read back, not made again
        val again = HouseholdStore(tv)
        again.load(); again.load()
        assertEquals(first, tv.files["household.json"])
        assertEquals(1, JSONObject(tv.files["household.json"]!!).getInt("revision"))
    }

    @Test fun aBrokenOrOlderFileIsMadeAgain() {
        val tv = oldInstall()
        tv.files["household.json"] = JSONObject().put("schema", 1).toString()
        assertEquals(Household.SCHEMA, HouseholdStore(tv).load().getInt("schema"))
    }

    @Test fun aNewInstallHasNoDockAndNoPhotos() {
        val tv = FakeTv()
        val store = HouseholdStore(tv)
        val h = store.load()
        assertEquals(listOf("person1", "person2"), (0 until Household.projection(h).length()).map { Household.projection(h).getJSONObject(it).getString("id") })
        assertNull(store.dock("person1"))
        assertTrue(h.getJSONObject("household").isNull("photo_source"))
        // a switch with no dock anywhere leaves app-order.json out, as before
        store.switched("person1")
        assertFalse(tv.files.containsKey("app-order.json"))
    }

    @Test fun eachPersonHasTheirOwnDock() {
        val tv = oldInstall()
        val store = HouseholdStore(tv)
        store.load()
        // Ben is on the couch and arranges his apps: his dock and app-order.json change, Anna's does not
        store.saveDock("ben", "ben", Effective.Dock(listOf("com.netflix.ninja"), 1))
        assertEquals(listOf("com.netflix.ninja"), store.dock("ben")!!.order)
        assertEquals(listOf("com.netflix.ninja"), (0 until 1).map { tv.json("app-order.json").getJSONArray("order").getString(it) })
        assertEquals(4, store.dock("anna")!!.order.size)

        // Anna's own dock changed from the phone while Ben is on: app-order.json stays Ben's
        store.saveDock("anna", "ben", Effective.Dock(listOf("com.plexapp.android", "com.disney.disneyplus"), 2))
        assertEquals(1, tv.json("app-order.json").getJSONArray("order").length())

        // the switch to Anna writes hers
        store.switched("anna")
        assertEquals("com.disney.disneyplus", tv.json("app-order.json").getJSONArray("order").getString(1))
        assertEquals(2, tv.json("app-order.json").getInt("line"))
        // and back to Ben
        store.switched("ben")
        assertEquals(1, tv.json("app-order.json").getInt("line"))
        // kept across a restart
        val again = HouseholdStore(tv)
        assertEquals(listOf("com.netflix.ninja"), again.dock("ben")!!.order)
    }

    @Test fun aNewPersonStartsWithTheHouseholdsDock() {
        val tv = oldInstall()
        val store = HouseholdStore(tv)
        store.load()
        store.saveDock("ben", "ben", Effective.Dock(listOf("com.netflix.ninja"), 1))
        tv.prefs["people"] = JSONArray(people.toString()).put(JSONObject().put("id", "cleo").put("name", "Cleo")).toString()
        assertEquals(4, store.dock("cleo")!!.order.size)
        // nobody on the couch saves the household's default, which Cleo then follows
        store.saveDock(null, "cleo", Effective.Dock(listOf("com.google.android.youtube.tv"), 1))
        assertEquals(listOf("com.google.android.youtube.tv"), store.dock("cleo")!!.order)
        assertEquals("com.google.android.youtube.tv", tv.json("app-order.json").getJSONArray("order").getString(0))
        assertEquals(listOf("com.netflix.ninja"), store.dock("ben")!!.order)
    }

    @Test fun profilesFollowThePeopleListAndKeepTheirOwn() {
        val tv = oldInstall()
        val store = HouseholdStore(tv)
        store.load()
        store.setLink("anna", "plex", JSONObject().put("user_title", "Anna").put("credential_ref", "cred:plex:anna"))
        // renamed, reordered, Ben taken out
        tv.prefs["people"] = JSONArray()
            .put(JSONObject().put("id", "visitor").put("name", "Visitor").put("guest", true))
            .put(JSONObject().put("id", "anna").put("name", "Annie")).toString()
        val h = store.load()
        assertEquals(listOf("visitor", "anna"), (0 until 2).map { Household.projection(h).getJSONObject(it).getString("id") })
        assertEquals("Annie", Effective.profile(h, "anna")!!.getString("name"))
        assertFalse(Effective.profile(h, "anna")!!.has("colour"))
        assertNull(Effective.profile(h, "ben"))
        assertEquals("cred:plex:anna", store.link("anna", "plex")!!.getString("credential_ref"))
        // the who pref follows too
        tv.prefs["who"] = "anna"
        assertEquals("anna", store.load().getJSONObject("device").getString("last_profile"))
    }

    @Test fun immichSettingsFollow() {
        val tv = oldInstall()
        val store = HouseholdStore(tv)
        store.load()
        tv.immichAlbum = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
        assertEquals("7c9e6679-7425-40de-944b-e07fc1f90ae7",
            store.load().getJSONObject("household").getJSONObject("photo_source").getJSONArray("album_ids").getString(0))
        tv.immichInstance = null; tv.immichAlbum = null
        assertTrue(store.load().getJSONObject("household").isNull("photo_source"))
    }

    @Test fun aLinkNeverKeepsASecret() {
        val tv = oldInstall()
        val store = HouseholdStore(tv)
        store.setLink("anna", "plex", JSONObject().put("user_title", "Anna").put("token", "abc").put("authToken", "abc")
            .put("x_api_key", "abc").put("password", "abc").put("credential_ref", "cred:plex:anna"))
        val kept = tv.files["household.json"]!!
        assertFalse(kept.contains("\"abc\""))
        assertTrue(kept.contains("cred:plex:anna"))
        // a credential_ref that is not a name is dropped too
        store.setLink("anna", "plex", JSONObject().put("credential_ref", "plain-secret"))
        assertFalse(tv.files["household.json"]!!.contains("plain-secret"))
        store.setLink("anna", "plex", null)
        assertNull(store.link("anna", "plex"))
    }

    @Test fun pinnedInputsReachEveryDock() {
        val tv = oldInstall()
        val store = HouseholdStore(tv)
        store.saveDock("anna", "ben", Effective.Dock(listOf("com.plexapp.android"), 1))
        store.pinInputs(listOf("input:hdmi2"), "ben")
        // Ben's (on the couch): hdmi1 out, hdmi2 in just above the line
        val ben = store.dock("ben")!!
        assertEquals(listOf("com.plexapp.android", "com.netflix.ninja", "input:hdmi2", "com.spotify.tv.android"), ben.order)
        assertEquals(3, ben.line)
        assertEquals(ben.toJson().toString(), tv.json("app-order.json").toString())
        assertEquals(listOf("com.plexapp.android", "input:hdmi2"), store.dock("anna")!!.order)
    }

    @Test fun pinInputsMatchesTheOlderRule() {
        // a full dock: the input takes the last place, and the app there moves behind More apps
        val full = Effective.Dock((1..10).map { "app$it" }, 10)
        val out = Household.pinInputs(full, listOf("input:a"))
        assertEquals("input:a", out.order[9])
        assertEquals(10, out.line)
        assertEquals("app10", out.order[10])
    }
}
