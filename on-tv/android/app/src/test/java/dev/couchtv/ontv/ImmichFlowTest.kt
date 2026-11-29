package dev.couchtv.ontv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/**
 * Immich.kt against a fake TV and a fake Immich: the first run's migration, the sealed key, revocation,
 * the refresh and choose race, the cache's limits and checks, and what the page is handed.
 */
class ImmichFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private val album1 = "0f8fad5b-d9cb-469f-a165-70867728950e"
    private val album2 = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
    private val p1 = "1b4e28ba-2fa1-41d2-883f-0016d3cca427"
    private val p2 = "2b4e28ba-2fa1-41d2-883f-0016d3cca427"
    private val p3 = "3b4e28ba-2fa1-41d2-883f-0016d3cca427"
    private val key = "k3yk3yk3yk3yk3yk3yk3yk3yk3y"
    private val server = "https://immich.example.org"

    /** Seals by turning every byte around, so a sealed value is never the plain one; fails while [failing]. */
    class FakeCrypto : Secrets.Crypto {
        var failing = false
        override fun seal(plain: ByteArray): ByteArray { if (failing) throw IllegalStateException("no key store"); return plain.map { (it.toInt() xor 0x5a).toByte() }.toByteArray() }
        override fun open(sealed: ByteArray): ByteArray { if (failing) throw IllegalStateException("no key store"); return sealed.map { (it.toInt() xor 0x5a).toByte() }.toByteArray() }
    }

    class MapKv : AccountLink.Kv {
        val m = HashMap<String, String>()
        override fun get(k: String) = m[k]
        override fun put(k: String, v: String?) { if (v == null) m.remove(k) else m[k] = v }
    }

    inner class FakeEnv : Immich.Env {
        val prefs = HashMap<String, String>()
        val files = HashMap<String, String>()
        val secretKv = MapKv()
        val crypto = FakeCrypto()
        val secrets = Secrets(secretKv) { crypto }
        var who: String? = null
        val guests = HashSet<String>()
        var refreshes = 0
        var later: (() -> Unit)? = null
        var deferJobs = false
        var now = 1_000_000_000L
        val dir: File by lazy { tmp.newFolder("immich") }
        override fun str(k: String) = prefs[k]
        override fun putStr(k: String, v: String?) { if (v == null) prefs.remove(k) else prefs[k] = v }
        override fun readJson(name: String): Any? = files[name]?.let { if (it.startsWith("[")) JSONArray(it) else JSONObject(it) }
        override fun writeJson(name: String, v: Any) { files[name] = v.toString() }
        override fun cacheDir() = dir
        override fun secrets() = secrets
        override fun who() = who
        override fun isGuest(who: String?) = who != null && who in guests
        override fun refreshHome() { refreshes++ }
        override fun background(job: () -> Unit) { if (deferJobs) later = job else job() }
        override fun decodes(f: File, type: String) = f.readBytes().let { it.size >= 3 && it[0] == 0xFF.toByte() && it[1] == 0xD8.toByte() }
        override fun now() = now
        var warm = false
        var limit = Immich.CACHE_FILES to Immich.CACHE_BYTES
        override fun warmAhead() = warm
        override fun cacheLimit() = limit
    }

    /** A pretend Immich: answers by "METHOD /path", records every call and which key it carried. */
    class FakeImmich : Immich.Http {
        val routes = HashMap<String, () -> Immich.Resp>()
        val calls = ArrayList<String>()
        val keys = ArrayList<String?>()
        val bodies = ArrayList<String?>()
        fun on(route: String, code: Int, body: String, type: String = "application/json") { routes[route] = { Immich.Resp(code, type, ByteArrayInputStream(body.toByteArray())) } }
        fun down(route: String) { routes[route] = { throw IOException("unreachable") } }
        override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): Immich.Resp {
            val path = java.net.URI(url).rawPath
            calls.add("$method $path"); keys.add(headers["x-api-key"]); bodies.add(body?.let { String(it) })
            val r = routes["$method $path"] ?: return Immich.Resp(404, "application/json", ByteArrayInputStream("{}".toByteArray()))
            return r()
        }
    }

    private lateinit var env: FakeEnv
    private lateinit var net: FakeImmich

    @Before fun setUp() { env = FakeEnv(); net = FakeImmich(); Immich.useForTests(env, net) }
    @After fun tearDown() { Immich.useForTests(null, null) }

    private fun page(vararg ids: String, next: Any? = null): String = JSONObject().put("assets", JSONObject()
        .put("items", JSONArray().apply { ids.forEach { put(JSONObject().put("id", it).put("type", "IMAGE")) } })
        .put("nextPage", next ?: JSONObject.NULL)).toString()

    /** A TV signed in with [key] to [server], showing album1 with p1 and p2, one picture cached. */
    private fun linked(): File {
        env.prefs["immich_v2"] = "1"
        env.prefs["immich_instance"] = server
        env.secrets.put("immich_token", key)
        env.prefs["immich_album"] = album1; env.prefs["immich_album_name"] = "Summer"
        env.prefs["immich_refreshed"] = "0"
        env.files["immich-photos.json"] = JSONArray(listOf(p1, p2)).toString()
        return File(env.dir, "$p1.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2)) }
    }

    // ------------------------------------------------------------------ the first run

    @Test fun anUpgradeKeepsTheOldServerAndSealsTheKey() {
        env.prefs["immich_token"] = key
        env.prefs["immich_album"] = album1
        val st = Immich.state()
        assertEquals("https://photo.kasperhonore.dk", st.getString("server"))
        assertTrue(st.getBoolean("signed_in"))
        assertNull("the plain copy is gone", env.prefs["immich_token"])
        val sealed = env.secretKv.m["immich_token"]!!
        assertFalse("never kept in plain text", sealed.contains(key))
        assertEquals("1", env.prefs["immich_v2"])
    }

    @Test fun aNewTvHasNoServerBuiltIn() {
        val st = Immich.state()
        assertEquals("", st.getString("server"))
        assertFalse(st.getBoolean("instance_set"))
        assertNull(env.prefs["immich_instance"])
    }

    @Test fun aSavedServerIsNeverReplacedByTheOldOne() {
        env.prefs["immich_token"] = key
        env.prefs["immich_instance"] = server
        assertEquals(server, Immich.instance())
    }

    @Test fun aBrokenKeyStoreAsksToLinkAgainAndKeepsNoPlainCopy() {
        env.crypto.failing = true
        env.prefs["immich_token"] = key
        env.prefs["immich_album"] = album1
        val st = Immich.state()
        assertFalse(st.getBoolean("signed_in"))
        assertTrue(st.getBoolean("relink"))
        assertNull(env.prefs["immich_token"])
        assertTrue(env.secretKv.m.isEmpty())
        assertEquals("https://photo.kasperhonore.dk", st.getString("server"))
    }

    @Test fun aSealedKeyThatCannotBeOpenedAsksToLinkAgain() {
        linked()
        env.crypto.failing = true
        assertFalse(Immich.signedIn())
        assertTrue(Immich.state().getBoolean("relink"))
        assertNull(Immich.forPage())
    }

    // ------------------------------------------------------------------ the address

    @Test fun onlyHttpsOrAPrivateAddressAtHome() {
        assertEquals("https://photos.example.com", Immich.cleanInstance(" https://Photos.Example.com/ "))
        assertEquals("https://photos.example.com", Immich.cleanInstance("https://photos.example.com/api"))
        assertEquals("https://example.com:8443/immich", Immich.cleanInstance("https://example.com:8443/immich/"))
        assertEquals("http://192.168.1.20:2283", Immich.cleanInstance("http://192.168.1.20:2283"))
        assertEquals("http://10.0.0.5", Immich.cleanInstance("http://10.0.0.5"))
        assertEquals("http://172.20.1.1:2283", Immich.cleanInstance("http://172.20.1.1:2283"))
        assertNull(Immich.cleanInstance("http://photos.example.com"))
        assertNull(Immich.cleanInstance("http://172.32.0.1"))
        assertNull(Immich.cleanInstance("http://8.8.8.8"))
        assertNull(Immich.cleanInstance("ftp://192.168.1.2"))
        assertNull(Immich.cleanInstance("https://user:pw@example.com"))
        assertNull(Immich.cleanInstance("https://example.com/?x=1"))
        assertNull(Immich.cleanInstance("https://example.com/a b"))
        assertNull(Immich.cleanInstance("photos.example.com"))
        assertNull(Immich.cleanInstance(""))
        assertNull(Immich.cleanInstance(null))
    }

    @Test fun aNewServerIsCheckedAndForgetsTheOldLink() {
        linked()
        val other = "http://192.168.1.20:2283"
        net.on("GET /api/server/ping", 200, "{\"res\":\"pong\"}")
        net.on("GET /api/server/version", 200, "{\"major\":1,\"minor\":132,\"patch\":3}")
        val st = Immich.setInstance(other)
        assertEquals(other, st.getString("server"))
        assertTrue(st.getBoolean("insecure"))
        assertEquals("1.132.3", st.getString("version"))
        assertFalse(st.getBoolean("signed_in"))
        assertTrue(st.isNull("album"))
        assertTrue(env.dir.listFiles()!!.isEmpty())
    }

    @Test fun anAddressThatIsNotImmichIsRefused() {
        net.on("GET /api/server/ping", 200, "<html>router</html>", "text/html")
        try { Immich.setInstance("https://router.example.com"); fail() } catch (e: Immich.ImmichError) { assertEquals(502, e.status) }
        assertNull(Immich.instance())
    }

    // ------------------------------------------------------------------ revocation

    @Test fun aDeletedKeyDropsEverythingAndTheHomeFallsBack() {
        val cached = linked()
        net.on("POST /api/search/metadata", 401, "{\"message\":\"Invalid API key\"}")
        assertNull(Immich.forPage())   // the refresh runs at once here (the fake runs background jobs straight away)
        assertFalse(Immich.signedIn())
        assertTrue(Immich.photoIds().isEmpty())
        assertFalse(cached.exists())
        assertTrue(env.refreshes > 0)
        assertNull(Immich.forPage())
    }

    @Test fun anAlbumNoLongerSharedDropsThePhotosButKeepsTheKey() {
        val cached = linked()
        net.on("POST /api/search/metadata", 400, "{\"message\":\"Not found or no album.read access\"}")
        net.on("GET /api/albums/$album1", 403, "{}")
        Immich.refreshSoon(force = true)
        assertTrue(Immich.signedIn())
        assertNull(Immich.albumId())
        assertTrue(Immich.photoIds().isEmpty())
        assertFalse(cached.exists())
        assertTrue(env.refreshes > 0)
    }

    @Test fun aDeletedAlbumDropsThePhotos() {
        linked()
        net.on("POST /api/search/metadata", 404, "{}")
        net.on("GET /api/albums/$album1", 404, "{}")
        Immich.refreshSoon(force = true)
        assertNull(Immich.albumId())
    }

    @Test fun aRefusedSearchOnAReadableAlbumKeepsTheCache() {
        val cached = linked()
        net.on("POST /api/search/metadata", 400, "{\"message\":\"property albumIds should not exist\"}")
        net.on("GET /api/albums/$album1", 200, "{\"id\":\"$album1\"}")
        Immich.refreshSoon(force = true)
        assertEquals(listOf(p1, p2), Immich.photoIds())
        assertTrue(cached.exists())
    }

    @Test fun noNetworkKeepsTheCache() {
        val cached = linked()
        net.down("POST /api/search/metadata")
        Immich.refreshSoon(force = true)
        assertTrue(Immich.signedIn())
        assertEquals(listOf(p1, p2), Immich.photoIds())
        assertTrue(cached.exists())
        assertEquals("the home is told once: it shows what is on the TV now", 1, env.refreshes)
        assertNotNull(Immich.photo(p1))
    }

    // ------------------------------------------------------------------ offline, fetching ahead, the cache's size

    private fun jpeg(id: String) { net.routes["GET /api/assets/$id/thumbnail"] = { Immich.Resp(200, "image/jpeg", ByteArrayInputStream(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 7, 7))) } }

    @Test fun offlineTheHomeGetsOnlyThePhotosOnTheTvAndTheWholeAlbumWhenImmichAnswers() {
        linked()   // p1 cached, p2 not
        env.prefs["immich_refreshed"] = env.now.toString()   // just read: no refresh on the first look
        env.files["immich-photos.json"] = JSONArray(listOf(p1, p2, p3)).toString()
        val online = Immich.sig()
        assertEquals(listOf(p1, p2, p3), (0 until 3).map { Immich.forPage()!!.getJSONArray("photos").optString(it) })
        net.down("POST /api/search/metadata")
        Immich.refreshSoon(force = true)
        assertTrue(Immich.offline())
        val off = Immich.forPage()!!
        assertTrue(off.getBoolean("offline"))
        assertEquals("only what is on the TV", JSONArray(listOf(p1)).toString(), off.getJSONArray("photos").toString())
        assertNotEquals("the home starts again with the shorter list", online, Immich.sig())
        // a photo not on the TV is not even asked for while offline
        val before = net.calls.size
        assertNull(Immich.photo(p2))
        assertEquals(before, net.calls.size)
        // Immich answers again (asked again after a few minutes, from the home's own check): the whole album
        net.on("POST /api/search/metadata", 200, page(p1, p2, p3))
        env.now += 3 * 60_000L
        Immich.state()
        assertFalse(Immich.offline())
        assertEquals(3, Immich.forPage()!!.getJSONArray("photos").length())
        assertEquals(online, Immich.sig())
    }

    @Test fun nothingOnTheTvOfflineStillHandsTheHomeTheAlbum() {
        linked(); File(env.dir, "$p1.jpg").delete()
        net.down("POST /api/search/metadata")
        Immich.refreshSoon(force = true)
        assertEquals("the home falls back to its built-in scenes by itself", 2, Immich.forPage()!!.getJSONArray("photos").length())
    }

    @Test fun whatTheHomeShowsNextIsFetchedFirstThenTheAlbumUpToMostOfTheCache() {
        linked(); File(env.dir, "$p1.jpg").delete()
        val ids = (1..10).map { "%08x-0000-4000-8000-000000000000".format(it) }
        env.files["immich-photos.json"] = JSONArray(ids).toString()
        ids.forEach { jpeg(it) }
        env.warm = true; env.limit = 6 to 1_000_000L
        Immich.ahead(listOf(ids[7], ids[3], "not-an-id"))
        val fetched = net.calls.filter { it.endsWith("/thumbnail") }.map { it.removePrefix("GET /api/assets/").removeSuffix("/thumbnail") }
        assertEquals("the next ones first, in the home's order", listOf(ids[7], ids[3]), fetched.take(2))
        assertEquals("then the album from there, to 80% of the cache (4 of 6)", 4, Immich.cachedOf(ids).size)
        assertEquals(ids[4], fetched[2])
    }

    @Test fun fetchingAheadNeverDropsTheAlbumOnARefusal() {
        linked()
        env.files["immich-photos.json"] = JSONArray(listOf(p1, p2, p3)).toString()
        net.on("GET /api/assets/$p2/thumbnail", 404, "{}")
        net.on("GET /api/assets/$p3/thumbnail", 401, "{}")
        env.warm = true
        Immich.ahead(listOf(p2, p3))
        assertTrue(Immich.signedIn())
        assertEquals(listOf(p1, p2, p3), Immich.photoIds())
        assertTrue(net.calls.none { it.startsWith("GET /api/albums/") })
    }

    @Test fun fetchingAheadStopsWhenTheServerIsAway() {
        linked()
        env.files["immich-photos.json"] = JSONArray(listOf(p1, p2, p3)).toString()
        net.down("GET /api/assets/$p2/thumbnail"); jpeg(p3)
        env.warm = true
        Immich.ahead(listOf(p2, p3))
        assertTrue(Immich.offline())
        assertTrue(net.calls.none { it == "GET /api/assets/$p3/thumbnail" })
    }

    @Test fun theStateSaysWhatTheCacheHolds() {
        linked(); env.limit = 300 to 120L * 1024 * 1024
        val st = Immich.state()
        assertEquals(1, st.getInt("cached")); assertEquals(120, st.getInt("cache_mb")); assertFalse(st.getBoolean("offline"))
    }

    @Test fun aPreviewRefusedWithA401DropsEverything() {
        linked()
        net.on("GET /api/assets/$p2/thumbnail", 401, "{}")
        assertNull(Immich.photo(p2))
        assertFalse(Immich.signedIn())
        assertTrue(Immich.photoIds().isEmpty())
    }

    @Test fun aPhotoGoneFromAReadableAlbumGoesAlone() {
        linked()
        net.on("GET /api/assets/$p2/thumbnail", 404, "{}")
        net.on("GET /api/albums/$album1", 200, "{}")
        assertNull(Immich.photo(p2))
        assertEquals(listOf(p1), Immich.photoIds())
        assertTrue(Immich.signedIn())
    }

    // ------------------------------------------------------------------ the race

    @Test fun aSlowRefreshNeverWritesOverANewlyChosenAlbum() {
        linked()
        env.deferJobs = true
        net.on("POST /api/search/metadata", 200, page(p1, p2))
        Immich.refreshSoon(force = true)               // reads album1 later
        val job = env.later!!
        net.on("GET /api/albums", 200, JSONArray().put(JSONObject().put("id", album2).put("albumName", "Winter")).toString())
        net.on("POST /api/search/metadata", 200, page(p3))
        Immich.choose(album2)
        assertEquals(listOf(p3), Immich.photoIds())
        net.on("POST /api/search/metadata", 200, page(p1, p2))
        job()                                          // the old refresh ends now, with album1's photos
        assertEquals(album2, Immich.albumId())
        assertEquals(listOf(p3), Immich.photoIds())
    }

    @Test fun aSignOutDuringARefreshStaysSignedOut() {
        linked()
        env.deferJobs = true
        net.on("POST /api/search/metadata", 200, page(p1, p2, p3))
        Immich.refreshSoon(force = true)
        Immich.signOut()
        env.later!!()
        assertTrue(Immich.photoIds().isEmpty())
        assertNull(Immich.albumId())
    }

    // ------------------------------------------------------------------ the cache

    @Test fun aCachedPictureIsNotShownAfterASignOutOrForAnotherAlbum() {
        val cached = linked()
        assertNotNull(Immich.photo(p1))
        env.secrets.put("immich_token", null)
        assertNull("signed out: the cache is not a way round", Immich.photo(p1))
        env.secrets.put("immich_token", key)
        env.files["immich-photos.json"] = JSONArray(listOf(p2)).toString()
        assertTrue(cached.exists())
        assertNull("not in the album now", Immich.photo(p1))
    }

    @Test fun aHiddenPhotoIsNeverShownOrHandedToThePage() {
        linked()
        env.prefs["immich_refreshed"] = env.now.toString()
        Immich.hide(p1)
        assertNull(Immich.photo(p1))
        assertFalse(File(env.dir, "$p1.jpg").exists())
        val page = Immich.forPage()!!
        assertEquals(listOf(p2), (0 until page.getJSONArray("photos").length()).map { page.getJSONArray("photos").getString(it) })
        assertEquals(1, Immich.state().getInt("hidden"))
        assertTrue("never written to Immich", net.calls.none { it.startsWith("PUT") || it.startsWith("PATCH") || it.startsWith("DELETE") })
        try { Immich.hide("../x"); fail() } catch (e: Immich.ImmichError) { }
    }

    @Test fun aFetchedPreviewIsKeptOnlyWhenItIsAPicture() {
        linked()
        net.on("GET /api/assets/$p2/thumbnail", 200, "<html>login</html>", "image/jpeg")
        assertNull(Immich.photo(p2))
        assertTrue("no part file left", env.dir.listFiles()!!.none { it.name.startsWith(p2) })
        net.routes["GET /api/assets/$p2/thumbnail"] = { Immich.Resp(200, "image/jpeg", ByteArrayInputStream(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 9, 9))) }
        val (f, type) = Immich.photo(p2)!!
        assertEquals("$p2.jpg", f.name)
        assertEquals("image/jpeg", type)
        assertEquals(key, net.keys.last())
        net.calls.clear()
        assertNotNull(Immich.photo(p2))
        assertTrue("the second time comes from the cache", net.calls.isEmpty())
    }

    @Test fun theCacheKeepsToItsCountAndBytes() {
        val dir = tmp.newFolder("trim")
        val files = (0 until 6).map { i -> File(dir, "f$i.jpg").apply { writeBytes(ByteArray(100)); setLastModified(1_000_000L + i * 1000) } }
        val part = File(dir, "x.123.part").apply { writeBytes(ByteArray(10)); setLastModified(1_000L) }
        Immich.trim(dir, maxFiles = 4, maxBytes = 10_000)
        assertEquals(listOf(false, false, true, true, true, true), files.map { it.exists() })
        assertFalse("an old part file goes", part.exists())
        Immich.trim(dir, maxFiles = 10, maxBytes = 250)
        assertEquals(listOf(false, false, false, false, true, true), files.map { it.exists() })
    }

    // ------------------------------------------------------------------ what the page is handed

    @Test fun thePageGetsIdsAndMetaButNeverTheKeyOrServer() {
        linked()
        env.files["immich-meta.json"] = JSONObject().put(p1, JSONObject().put("city", "Aarhus")).toString()
        env.prefs["immich_refreshed"] = env.now.toString()
        val page = Immich.forPage()!!
        assertEquals("Summer", page.getString("album"))
        assertEquals("Aarhus", page.getJSONObject("meta").getJSONObject(p1).getString("city"))
        assertFalse(page.getJSONObject("meta").has(p2))
        assertFalse(page.toString().contains(key))
        assertFalse(page.toString().contains(server))
        assertEquals(Immich.state().getString("sig"), page.getString("sig"))
    }

    @Test fun aGuestGetsTheBuiltInScenes() {
        linked()
        env.prefs["immich_refreshed"] = env.now.toString()
        env.guests.add("guest1")
        env.who = "guest1"
        assertNull(Immich.forPage())
        env.who = "person1"
        assertNotNull(Immich.forPage())
    }

    @Test fun choosingReadsEveryPageWithExifAndKeepsTheMeta() {
        linked()
        net.on("GET /api/albums", 200, JSONArray().put(JSONObject().put("id", album2).put("albumName", "Winter")).toString())
        var n = 0
        net.routes["POST /api/search/metadata"] = {
            n++
            val body = if (n == 1) JSONObject().put("assets", JSONObject().put("items", JSONArray()
                .put(JSONObject().put("id", p1).put("type", "IMAGE").put("exifInfo", JSONObject().put("city", "Aarhus").put("country", "Denmark")
                    .put("exifImageWidth", 4000).put("exifImageHeight", 3000).put("orientation", "6").put("latitude", 56.1)))).put("nextPage", "2"))
            else JSONObject().put("assets", JSONObject().put("items", JSONArray().put(JSONObject().put("id", p2).put("type", "IMAGE"))).put("nextPage", JSONObject.NULL))
            Immich.Resp(200, "application/json", ByteArrayInputStream(body.toString().toByteArray()))
        }
        val st = Immich.choose(album2)
        assertEquals(2, st.getInt("count"))
        assertEquals(2, n)
        val sent = JSONObject(net.bodies[net.calls.indexOf("POST /api/search/metadata")]!!)
        assertTrue(sent.getBoolean("withExif"))
        val meta = JSONObject(env.files["immich-meta.json"]!!)
        val m1 = meta.getJSONObject(p1)
        assertEquals("Aarhus", m1.getString("city"))
        assertEquals(3000, m1.getInt("w"))   // turned: orientation 6 is a portrait
        assertEquals(4000, m1.getInt("h"))
        assertEquals("Winter", m1.getString("album"))
        assertFalse("never the GPS position", m1.toString().contains("56.1"))
        assertEquals("Winter", meta.getJSONObject(p2).getString("album"))
    }

    // ------------------------------------------------------------------ several albums

    /** The search answers by the album in the body: album1 has p1 and p2, album2 has p2 (in both) and p3. */
    private fun twoAlbums() {
        net.on("GET /api/albums", 200, JSONArray()
            .put(JSONObject().put("id", album1).put("albumName", "Summer"))
            .put(JSONObject().put("id", album2).put("albumName", "Winter")).toString())
        net.routes["POST /api/search/metadata"] = {
            val body = JSONObject(net.bodies.last()!!)
            val ids = if (body.getJSONArray("albumIds").getString(0) == album1) arrayOf(p1, p2) else arrayOf(p2, p3)
            Immich.Resp(200, "application/json", ByteArrayInputStream(page(*ids).toByteArray()))
        }
    }

    @Test fun severalAlbumsTakeTurnsAndAPhotoInTwoIsShownOnce() {
        linked(); twoAlbums()
        val st = Immich.choose(listOf(album1, album2, "not-an-id"))
        assertEquals(listOf(p1, p2, p3), Immich.photoIds())
        assertEquals(3, st.getInt("count"))
        assertEquals("Summer, Winter", st.getJSONObject("album").getString("name"))
        assertEquals(listOf(album1, album2), (0 until 2).map { st.getJSONArray("albums").getJSONObject(it).getString("id") })
        val meta = JSONObject(env.files["immich-meta.json"]!!)
        assertEquals("each photo keeps its own album", "Winter", meta.getJSONObject(p3).getString("album"))
        assertEquals("Summer, Winter", Immich.forPage()!!.getString("album"))
        // a refresh reads every album again
        net.calls.clear()
        Immich.refreshSoon(force = true)
        assertEquals(2, net.calls.count { it == "POST /api/search/metadata" })
        assertEquals(listOf(p1, p2, p3), Immich.photoIds())
    }

    @Test fun oneOfSeveralAlbumsGoneLeavesTheOthers() {
        linked(); twoAlbums()
        Immich.choose(listOf(album1, album2))
        net.routes["POST /api/search/metadata"] = {
            val body = JSONObject(net.bodies.last()!!)
            if (body.getJSONArray("albumIds").getString(0) == album2) Immich.Resp(400, "application/json", ByteArrayInputStream("{\"message\":\"no access\"}".toByteArray()))
            else Immich.Resp(200, "application/json", ByteArrayInputStream(page(p1, p2).toByteArray()))
        }
        net.on("GET /api/albums/$album2", 404, "{}")
        Immich.refreshSoon(force = true)
        assertTrue(Immich.signedIn())
        assertEquals(listOf(album1), Immich.chosenAlbums().map { it.id })
        assertEquals("Summer", Immich.state().getJSONObject("album").getString("name"))
        // read again on the next look: only Summer's photos
        Immich.refreshSoon(force = true)
        assertEquals(listOf(p1, p2), Immich.photoIds())
    }

    @Test fun eachPhotoSaysWhoAddedIt() {
        linked()
        net.on("GET /api/albums", 200, JSONArray().put(JSONObject().put("id", album2).put("albumName", "Winter")).toString())
        net.on("GET /api/albums/$album2", 200, JSONObject().put("id", album2)
            .put("owner", JSONObject().put("id", "u1").put("name", "Kasper").put("email", "k@example.org"))
            .put("albumUsers", JSONArray().put(JSONObject().put("user", JSONObject().put("id", "u2").put("name", "").put("email", "lene@example.org")))).toString())
        net.on("POST /api/search/metadata", 200, JSONObject().put("assets", JSONObject().put("items", JSONArray()
            .put(JSONObject().put("id", p1).put("type", "IMAGE").put("ownerId", "u1"))
            .put(JSONObject().put("id", p2).put("type", "IMAGE").put("ownerId", "u2"))
            .put(JSONObject().put("id", p3).put("type", "IMAGE").put("ownerId", "u9"))).put("nextPage", JSONObject.NULL)).toString())
        Immich.choose(album2)
        val meta = JSONObject(env.files["immich-meta.json"]!!)
        assertEquals("Kasper", meta.getJSONObject(p1).getString("by"))
        assertEquals("no name: the start of the email, never the whole address", "lene", meta.getJSONObject(p2).getString("by"))
        assertFalse("someone not in the album: no name", meta.getJSONObject(p3).has("by"))
        assertFalse(meta.toString().contains("@"))
    }

    @Test fun theAlbumsPeopleAreReadFromEitherImmich() {
        val old = JSONObject().put("owner", JSONObject().put("id", "a").put("name", "Ann")).put("sharedUsers", JSONArray().put(JSONObject().put("id", "b").put("name", "Bo")))
        assertEquals(mapOf("a" to "Ann", "b" to "Bo"), Immich.albumUsers(old))
    }

    @Test fun aTvWithOneAlbumFromBeforeKeepsIt() {
        linked()
        assertEquals(listOf(Immich.Album(album1, "Summer")), Immich.chosenAlbums())
        assertEquals("Summer", Immich.state().getJSONObject("album").getString("name"))
    }

    @Test fun albumNamesOnTheHome() {
        val a = listOf(Immich.Album(album1, "Summer"), Immich.Album(album2, "Winter"), Immich.Album(p1, "Spring"), Immich.Album(p2, ""))
        assertEquals("Summer", Immich.albumsName(a.take(1)))
        assertEquals("Summer, Winter", Immich.albumsName(a.take(2)))
        assertEquals("Summer, Winter +2", Immich.albumsName(a))
    }

    // ------------------------------------------------------------------ signing in

    @Test fun anAllPowerfulPastedKeyIsRefused() {
        env.prefs["immich_instance"] = server
        net.on("GET /api/api-keys/me", 200, "{\"id\":\"x\",\"permissions\":[\"all\"]}")
        try { Immich.useKey(key); fail() } catch (e: Immich.ImmichError) { assertTrue(e.message!!.contains("everything")) }
        assertFalse(Immich.signedIn())
    }

    @Test fun aPastedKeyIsCheckedByItsAlbumsWhenItCannotReadItself() {
        env.prefs["immich_instance"] = server
        net.on("GET /api/api-keys/me", 403, "{}")
        net.on("GET /api/albums", 200, "[]")
        Immich.useKey(key)
        assertTrue(Immich.signedIn())
        assertFalse(env.secretKv.m.values.any { it.contains(key) })
    }

    @Test fun aPastedKeyNeedsAServerFirst() {
        try { Immich.useKey(key); fail() } catch (e: Immich.ImmichError) { assertEquals(409, e.status) }
    }

    @Test fun signingInAgainDeletesTheTvsOldKey() {
        val oldId = "9b4e28ba-2fa1-41d2-883f-0016d3cca427"
        val newId = "8b4e28ba-2fa1-41d2-883f-0016d3cca427"
        linked()
        env.prefs["immich_key_id"] = oldId
        net.on("POST /api/auth/login", 200, "{\"accessToken\":\"sess\",\"name\":\"Mia\"}")
        net.on("POST /api/api-keys", 201, JSONObject().put("secret", "n3wn3wn3wn3wn3wn3wn3wn3w").put("apiKey", JSONObject().put("id", newId)).toString())
        net.on("DELETE /api/api-keys/$oldId", 204, "")
        net.on("POST /api/auth/logout", 200, "{}")
        assertEquals("Mia", Immich.login("mia@example.org", "pw"))
        assertTrue(net.calls.contains("DELETE /api/api-keys/$oldId"))
        assertEquals(newId, env.prefs["immich_key_id"])
        assertTrue(net.calls.last() == "POST /api/auth/logout")
        assertTrue(Immich.signedIn())
    }

    @Test fun keyPermissionsAreRead() {
        assertNull(Immich.keyProblem(JSONObject().put("permissions", JSONArray(listOf("album.read", "asset.read", "asset.view")))))
        assertNotNull(Immich.keyProblem(JSONObject().put("permissions", JSONArray(listOf("all")))))
        assertTrue(Immich.keyProblem(JSONObject().put("permissions", JSONArray(listOf("album.read"))))!!.contains("asset.read"))
        assertNull(Immich.keyProblem(JSONObject()))
    }

    // ------------------------------------------------------------------ the secret store

    @Test fun secretsAreSealedAndOpenAgain() {
        val kv = MapKv(); val c = FakeCrypto()
        val s = Secrets(kv) { c }
        s.put("a", "hello")
        assertNotEquals("hello", kv.m["a"])
        assertEquals("hello", s.get("a"))
        s.put("a", null)
        assertNull(s.get("a"))
        assertFalse(s.broken)
        c.failing = true
        try { s.put("b", "x"); fail() } catch (e: Secrets.Unavailable) { }
        assertNull("nothing written in plain text", kv.m["b"])
        assertTrue(s.broken)
    }

    @Test fun aKeyStoreThatFailsOnceKeepsTheSealedValue() {
        val kv = MapKv(); val c = FakeCrypto()
        val s = Secrets(kv) { c }
        s.put("a", "hello")
        c.failing = true
        assertNull(s.get("a"))
        assertTrue(s.broken)
        assertNotNull("kept for the next run", kv.m["a"])
        c.failing = false
        assertEquals("hello", s.get("a"))
    }

    @Test fun aValueThatCanNeverOpenIsDropped() {
        val kv = MapKv(); val c = FakeCrypto()
        val s = Secrets(kv) { c }
        kv.m["a"] = "plain text"
        assertNull(s.get("a"))
        assertNull(kv.m["a"])
    }
}
