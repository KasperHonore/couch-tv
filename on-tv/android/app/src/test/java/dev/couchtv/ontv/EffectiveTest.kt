package dev.couchtv.ontv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What one person gets from household.json (Effective.kt): looks and docks by precedence, photos by intersection. */
class EffectiveTest {
    private fun ids(vararg s: String) = JSONArray(s.toList())

    private fun house(): JSONObject = JSONObject()
        .put("schema", 2).put("revision", 1)
        .put("household", JSONObject().put("id", "hh").put("name", "Home")
            .put("photo_source", JSONObject().put("provider", "immich").put("instance", "https://photos.example")
                .put("album_ids", ids("a1", "a2", "a3")).put("credential_ref", "cred:immich:hh"))
            .put("defaults", JSONObject().put("scene_seconds", 60).put("look", "night")
                .put("dock", JSONObject().put("order", ids("plex", "youtube")).put("line", 2))))
        .put("device", JSONObject().put("id", "this-tv").put("name", "Living room").put("overrides", JSONObject()))
        .put("profiles", JSONArray()
            .put(JSONObject().put("id", "anna").put("name", "Anna").put("appearance", JSONObject().put("scene_seconds", 30)))
            .put(JSONObject().put("id", "ben").put("name", "Ben")
                .put("dock", JSONObject().put("order", ids("netflix")).put("line", 1))
                .put("photo_source", JSONObject().put("inherit", true).put("album_ids", ids("a2", "a3", "zz"))))
            .put(JSONObject().put("id", "guest").put("name", "Guest").put("guest", true)))

    @Test fun builtInThenHouseholdThenPersonThenThisTv() {
        val h = house()
        assertEquals(20, Effective.resolve(JSONObject().put("profiles", JSONArray()), null).appearance.getInt("scene_seconds"))
        assertEquals(60, Effective.resolve(h, "ben").appearance.getInt("scene_seconds"))
        assertEquals(30, Effective.resolve(h, "anna").appearance.getInt("scene_seconds"))
        assertTrue(Effective.resolve(h, "anna").appearance.getBoolean("photo_meta_line"))   // built in, never overridden
        assertEquals("night", Effective.resolve(h, "anna").appearance.getString("look"))

        val over = h.getJSONObject("device").getJSONObject("overrides")
        over.put("scene_seconds", 90)
        assertEquals(90, Effective.resolve(h, "anna").appearance.getInt("scene_seconds"))
        over.put("profiles", JSONObject().put("anna", JSONObject().put("scene_seconds", 45)))
        assertEquals(45, Effective.resolve(h, "anna").appearance.getInt("scene_seconds"))
        assertEquals(90, Effective.resolve(h, "ben").appearance.getInt("scene_seconds"))
        // a dock or an album list is never a look
        assertFalse(Effective.resolve(h, "anna").appearance.has("dock"))
    }

    @Test fun aPersonsDockWinsOverTheHouseholds() {
        val h = house()
        assertEquals(listOf("netflix"), Effective.resolve(h, "ben").dock!!.order)
        assertEquals(listOf("plex", "youtube"), Effective.resolve(h, "anna").dock!!.order)
        assertEquals(2, Effective.resolve(h, null).dock!!.line)
        h.getJSONObject("device").getJSONObject("overrides").put("profiles", JSONObject().put("ben", JSONObject().put("dock", ids("tv1", "tv2"))))
        val d = Effective.resolve(h, "ben").dock!!
        assertEquals(listOf("tv1", "tv2"), d.order)
        assertEquals(2, d.line)   // a plain list: the line after all of them
    }

    @Test fun theLineStaysBetweenNoneAndTen() {
        assertEquals(10, Effective.dockOf(JSONObject().put("order", ids("a")).put("line", 40))!!.line)
        assertEquals(0, Effective.dockOf(JSONObject().put("order", ids("a")).put("line", -3))!!.line)
        assertNull(Effective.dockOf("nonsense"))
        assertNull(Effective.dockOf(JSONObject().put("line", 3)))
    }

    @Test fun albumsOnlyNarrow() {
        val h = house()
        assertEquals(listOf("a1", "a2", "a3"), list(Effective.resolve(h, "anna").photoSource!!.getJSONArray("album_ids")))
        // Ben narrows to a2 and a3; zz is not the household's, so it is dropped, never added
        assertEquals(listOf("a2", "a3"), list(Effective.resolve(h, "ben").photoSource!!.getJSONArray("album_ids")))
        // this TV narrows again; an album nobody allowed stays out
        h.getJSONObject("device").getJSONObject("overrides").put("album_ids", ids("a3", "a9"))
        assertEquals(listOf("a3"), list(Effective.resolve(h, "ben").photoSource!!.getJSONArray("album_ids")))
        assertEquals(listOf("a3"), list(Effective.resolve(h, "anna").photoSource!!.getJSONArray("album_ids")))
        // nothing left: the built-in scenes
        h.getJSONObject("device").getJSONObject("overrides").put("album_ids", ids("a9"))
        assertNull(Effective.resolve(h, "anna").photoSource)
    }

    @Test fun aGuestNeverInheritsAndHasNoShelf() {
        val h = house()
        val g = Effective.resolve(h, "guest")
        assertTrue(g.guest)
        assertNull(g.photoSource)
        assertFalse(g.personalShelf)
        assertTrue(Effective.resolve(h, "anna").personalShelf)
        // even "inherit" on a guest does not reach the household's photos
        Effective.profile(h, "guest")!!.put("photo_source", JSONObject().put("inherit", true).put("album_ids", ids("a1")))
        assertNull(Effective.resolve(h, "guest").photoSource)
        // a guest's own source only
        Effective.profile(h, "guest")!!.put("photo_source", JSONObject().put("inherit", false).put("provider", "immich").put("album_ids", ids("g1")))
        assertEquals(listOf("g1"), list(Effective.resolve(h, "guest").photoSource!!.getJSONArray("album_ids")))
        // a device override still only narrows the guest's
        h.getJSONObject("device").getJSONObject("overrides").put("album_ids", ids("a1"))
        assertNull(Effective.resolve(h, "guest").photoSource)
    }

    @Test fun thePageSeesNoAddressOrCredential() {
        val page = Effective.forPage(Effective.resolve(house(), "anna")).toString()
        assertFalse(page.contains("photos.example"))
        assertFalse(page.contains("cred:"))
        assertTrue(page.contains("\"albums\":3"))
    }

    @Test fun nobodyOrAStrangerGetsTheHouseholds() {
        val h = house()
        val r = Effective.resolve(h, "nobody-here")
        assertNull(r.profile)
        assertEquals("nobody-here", r.who)
        assertEquals(listOf("plex", "youtube"), r.dock!!.order)
        assertEquals(3, r.photoSource!!.getJSONArray("album_ids").length())
    }

    private fun list(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
}
