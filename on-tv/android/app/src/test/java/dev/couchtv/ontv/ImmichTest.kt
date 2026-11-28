package dev.couchtv.ontv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading Immich's answers (Immich.kt): album lists, search pages and the phone page's host check. */
class ImmichTest {
    private val a = "0f8fad5b-d9cb-469f-a165-70867728950e"
    private val b = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
    private val c = "1b4e28ba-2fa1-41d2-883f-0016d3cca427"

    @Test fun searchPageKeepsImagesOnly() {
        val page = JSONObject().put("assets", JSONObject()
            .put("items", JSONArray()
                .put(JSONObject().put("id", a).put("type", "IMAGE"))
                .put(JSONObject().put("id", b).put("type", "VIDEO"))
                .put(JSONObject().put("id", c).put("type", "IMAGE").put("isTrashed", true))
                .put(JSONObject().put("id", "not-an-id").put("type", "IMAGE")))
            .put("nextPage", "2"))
        val (ids, next) = Immich.searchPage(page)
        assertEquals(listOf(a), ids)
        assertEquals(2, next)
    }

    @Test fun lastSearchPageHasNoNext() {
        val (ids, next) = Immich.searchPage(JSONObject().put("assets", JSONObject().put("items", JSONArray()).put("nextPage", JSONObject.NULL)))
        assertTrue(ids.isEmpty())
        assertNull(next)
        assertNull(Immich.searchPage(JSONObject()).second)
    }

    @Test fun albumsNewestFirstWithNamesAndCounts() {
        val raw = JSONArray()
            .put(JSONObject().put("id", a).put("albumName", "Summer").put("assetCount", 40).put("lastModifiedAssetTimestamp", "2026-06-01T10:00:00Z"))
            .put(JSONObject().put("id", b).put("albumName", "").put("assetCount", 3).put("shared", true).put("lastModifiedAssetTimestamp", "2026-11-01T10:00:00Z"))
            .put(JSONObject().put("id", "bad").put("albumName", "Broken"))
        val out = Immich.albumList(raw)
        assertEquals(2, out.length())
        assertEquals(b, out.getJSONObject(0).getString("id"))
        assertEquals("Untitled", out.getJSONObject(0).getString("name"))
        assertTrue(out.getJSONObject(0).getBoolean("shared"))
        assertEquals(40, out.getJSONObject(1).getInt("count"))
    }

    @Test fun theTvsKeyMayOnlyLook() {
        val r = Immich.keyRequest()
        assertEquals("Couch TV", r.getString("name"))
        val perms = (0 until r.getJSONArray("permissions").length()).map { r.getJSONArray("permissions").getString(it) }.toSet()
        assertEquals(setOf("album.read", "asset.read", "asset.view"), perms)
    }

    @Test fun onlyRealAssetIds() {
        assertTrue(Immich.validId(a))
        assertFalse(Immich.validId("../../etc/passwd"))
        assertFalse(Immich.validId(null))
        assertFalse(Immich.validId("$a/thumbnail"))
    }

    @Test fun phonePageOnlyByAddress() {
        assertTrue(Immich.Phone.hostOk("203.0.113.5:5400"))
        assertTrue(Immich.Phone.hostOk("tv" + ".local:5400"))
        assertFalse(Immich.Phone.hostOk("evil.example.com:5400"))
        assertFalse(Immich.Phone.hostOk(null))
    }
}
