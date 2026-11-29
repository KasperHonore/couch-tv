package dev.couchtv.ontv

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * Plex.kt against a fake TV, a fake plex.tv and a fake Plex Media Server: linking with a PIN, a list per person and
 * token, a refused token, the cards' shape (contract C2), the pictures' ids and the order Keep watching puts them in.
 */
class PlexTest {
    @get:Rule val tmp = TemporaryFolder()

    private val machine = "abc123machine"
    private val tokA = "TOKEN-ANNA-0123456789"
    private val tokB = "TOKEN-BEN-9876543210"
    private val acctA = "ACCOUNT-ANNA-xyz"
    private val local = "https://192-168-0-9.abc.plex.direct:32400"
    private val remote = "https://1-2-3-4.abc.plex.direct:32400"

    inner class FakeEnv : Plex.Env {
        val prefs = HashMap<String, String>()
        val links = HashMap<String, JSONObject>()
        val kv = ImmichFlowTest.MapKv()
        val secrets = Secrets(kv) { ImmichFlowTest.FakeCrypto() }
        val people = JSONArray().put(JSONObject().put("id", "anna").put("name", "Anna"))
            .put(JSONObject().put("id", "ben").put("name", "Ben")).put(JSONObject().put("id", "guest").put("name", "Guest").put("guest", true))
        var who: String? = "anna"
        var now = 1_000_000_000L
        val jobs = ArrayList<() -> Unit>()
        var refreshes = 0
        var launches = 0
        val dir: File = tmp.newFolder("plex")
        override fun str(k: String) = prefs[k]
        override fun putStr(k: String, v: String?) { if (v == null) prefs.remove(k) else prefs[k] = v }
        override fun secrets() = secrets
        override fun link(who: String) = links[who]?.let { JSONObject(it.toString()) }
        override fun setLink(who: String, link: JSONObject?) { if (link == null) links.remove(who) else links[who] = Household.cleanLink(link) }
        override fun person(who: String) = (0 until people.length()).map { people.getJSONObject(it) }.firstOrNull { it.optString("id") == who }
        override fun people() = people
        override fun personalShelf(who: String) = person(who)?.optBoolean("guest", false) != true
        override fun who() = who
        override fun cacheDir() = dir
        override fun now() = now
        override fun background(job: () -> Unit) { jobs += job }
        override fun sleep(ms: Long) {}
        override fun await(ms: Long, done: () -> Boolean) { runJobs() }
        override fun refreshHome() { refreshes++ }
        override fun app() = JSONObject().put("id", "plex").put("name", "Plex").put("package", Plex.PKG)
        override fun launch(): String { launches++; return "intent" }
        override fun deviceName() = "Living room"
        override fun version() = "0.0-test"
        fun runJobs() { while (jobs.isNotEmpty()) jobs.removeAt(0)() }
    }

    /** One request as the fake network saw it. */
    data class Req(val method: String, val url: String, val headers: Map<String, String>)

    inner class FakeHttp : Plex.Http {
        val seen = ArrayList<Req>()
        var pinToken: String? = null
        var resourceToken = tokA
        val down = HashSet<String>()           // addresses that cannot be reached
        val hubCode = HashMap<String, Int>()   // path to status, for the hub fallback
        val lists = HashMap<String, JSONObject>()   // token to hub answer
        val refused = HashSet<String>()        // tokens the server answers 401 for
        var homeUsers: String = HOME_JSON      // plex.tv/api/home/users, as plex.tv answers it
        var homeCode = 200
        var switchCode: Int? = null            // a forced answer for a switch
        var switchXml = false
        override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?, cap: Int): Plex.Resp {
            seen += Req(method, url, headers)
            fun ok(j: Any) = Plex.Resp(200, "application/json", j.toString().toByteArray())
            if (url.startsWith(Plex.PLEX_TV)) {
                val path = url.removePrefix(Plex.PLEX_TV)
                return when {
                    method == "POST" && path == "/api/v2/pins" -> ok(JSONObject().put("id", 4242).put("code", "WXYZ").put("expiresIn", 900))
                    path.startsWith("/api/v2/pins/4242") -> ok(JSONObject().put("id", 4242).put("code", "WXYZ").put("authToken", pinToken ?: JSONObject.NULL))
                    method == "GET" && path == "/api/home/users" ->
                        if (homeCode != 200) Plex.Resp(homeCode, "text/plain", ByteArray(0))
                        else Plex.Resp(200, if (homeUsers.startsWith("<")) "application/xml" else "application/json", homeUsers.toByteArray())
                    method == "POST" && path.startsWith("/api/home/users/") && path.substringBefore('?').endsWith("/switch") -> {
                        val id = path.removePrefix("/api/home/users/").substringBefore('/')
                        val pin = Regex("[?&]pin=([^&]*)").find(path)?.groupValues?.get(1)
                        switchCode?.let { return Plex.Resp(it, "text/plain", ByteArray(0)) }
                        if (headers["X-Plex-Token"] == null) return Plex.Resp(401, "text/plain", ByteArray(0))
                        if (id == "33" && pin != "4071") return Plex.Resp(401, "application/json", "{\"errors\":[{\"code\":1041,\"message\":\"Invalid PIN\"}]}".toByteArray())
                        val tok = "USER-$id-TOKEN"
                        if (switchXml) Plex.Resp(201, "application/xml", "<?xml version=\"1.0\"?><user id=\"$id\" title=\"Kid\" authenticationToken=\"$tok\" />".toByteArray())
                        else ok(JSONObject().put("id", id.toLong()).put("title", "Kid").put("authToken", tok))
                    }
                    path == "/api/v2/user" -> ok(JSONObject().put("id", 7).put("username", "anna_p").put("friendlyName", "Anna P"))
                    path.startsWith("/api/v2/resources") -> ok(JSONArray()
                        .put(JSONObject().put("name", "Phone").put("provides", "client,player").put("clientIdentifier", "phone1"))
                        .put(JSONObject().put("name", "Shared").put("provides", "server").put("owned", false).put("clientIdentifier", "other99").put("accessToken", "OTHER")
                            .put("connections", JSONArray().put(JSONObject().put("uri", "https://x.plex.direct:32400").put("local", false))))
                        .put(JSONObject().put("name", "Home server").put("provides", "server").put("owned", true).put("clientIdentifier", machine).put("accessToken", headers["X-Plex-Token"]?.takeIf { it.startsWith("USER-") }?.let { "SERVER-$it" } ?: resourceToken)
                            .put("connections", JSONArray()
                                .put(JSONObject().put("uri", "https://relay.plex.direct:8443").put("local", false).put("relay", true))
                                .put(JSONObject().put("uri", remote).put("local", false))
                                .put(JSONObject().put("uri", "http://192.168.0.9:32400").put("local", true))
                                .put(JSONObject().put("uri", local).put("local", true)))))
                    else -> Plex.Resp(404, "text/plain", ByteArray(0))
                }
            }
            val base = listOf(local, remote, "https://relay.plex.direct:8443", "http://192.168.0.9:32400").firstOrNull { url.startsWith(it) }
                ?: throw IOException("unknown host")
            if (base in down) throw IOException("unreachable")
            val token = headers["X-Plex-Token"]
            if (token in refused) return Plex.Resp(401, "text/plain", ByteArray(0))
            val path = url.removePrefix(base)
            if (path.startsWith("/photo/:/transcode")) return Plex.Resp(200, "image/jpeg", byteArrayOf(1, 2, 3, 4))
            val hub = Plex.HUBS.firstOrNull { path.startsWith("$it?") } ?: return Plex.Resp(404, "text/plain", ByteArray(0))
            hubCode[hub]?.let { if (it != 200) return Plex.Resp(it, "text/plain", ByteArray(0)) }
            return ok(lists[token] ?: JSONObject().put("MediaContainer", JSONObject()))
        }
    }

    private lateinit var env: FakeEnv
    private lateinit var http: FakeHttp

    @Before fun setUp() { env = FakeEnv(); http = FakeHttp(); Plex.useForTests(env, http) }
    @After fun tearDown() { Plex.useForTests(null, null) }

    private fun episode(rk: String, show: String, offset: Long?, duration: Long?, viewed: Long, season: Int = 1, ep: Int = 2) = JSONObject()
        .put("type", "episode").put("ratingKey", rk).put("grandparentTitle", show).put("title", "Ep $ep")
        .put("parentIndex", season).put("index", ep).put("lastViewedAt", viewed)
        .put("grandparentThumb", "/library/metadata/$rk/thumb/1").put("grandparentArt", "/library/metadata/$rk/art/1")
        .also { if (offset != null) it.put("viewOffset", offset); if (duration != null) it.put("duration", duration) }

    private fun movie(rk: String, title: String, offset: Long?, duration: Long?, viewed: Long) = JSONObject()
        .put("type", "movie").put("ratingKey", rk).put("title", title).put("year", 2021).put("lastViewedAt", viewed)
        .put("thumb", "/library/metadata/$rk/thumb/9").put("art", "/library/metadata/$rk/art/9")
        .also { if (offset != null) it.put("viewOffset", offset); if (duration != null) it.put("duration", duration) }

    private fun hub(vararg items: JSONObject) = JSONObject().put("MediaContainer",
        JSONObject().put("Hub", JSONArray().put(JSONObject().put("Metadata", JSONArray(items.toList())))))

    /** Links [who] by hand, as finish() leaves it, with [token] as the server token. */
    private fun linkByHand(who: String, token: String) {
        env.secrets.put(Plex.credentialRef(who), JSONObject().put("server", token).put("account", "acct-$who").toString())
        env.setLink(who, JSONObject().put("server_id", machine).put("server_name", "Home server").put("user_title", who.uppercase())
            .put("connections", JSONArray().put(local).put(remote)).put("credential_ref", Plex.credentialRef(who)).put("status", "ok"))
    }

    @Test fun linkingWithAPinKeepsOnlyNamesInTheHouseholdAndTheTokenSealed() {
        val start = Plex.startLink("anna")
        assertEquals("WXYZ", start.getString("code"))
        assertEquals("https://plex.tv/link", start.getString("url"))
        assertTrue(start.getString("qr_svg").startsWith("<svg"))
        assertTrue(start.getInt("expires_s") in 800..900)
        // asking again while it waits gives the same code, no second PIN
        assertEquals("WXYZ", Plex.startLink("anna").getString("code"))
        assertEquals(1, http.seen.count { it.method == "POST" })
        val pinPost = http.seen.first { it.method == "POST" }
        assertEquals("Couch TV", pinPost.headers["X-Plex-Product"])
        assertEquals(Plex.clientId(), pinPost.headers["X-Plex-Client-Identifier"])

        assertTrue(Plex.pollOnce("anna"))       // nobody typed it yet
        assertEquals("waiting", Plex.linkState("anna").getString("state"))
        http.pinToken = acctA
        assertFalse(Plex.pollOnce("anna"))
        val st = Plex.linkState("anna")
        assertEquals("linked", st.getString("state"))
        assertEquals("Anna P", st.getString("user"))

        val link = env.links["anna"]!!
        assertEquals(machine, link.getString("server_id"))          // the owned server, not the shared one
        assertEquals("Home server", link.getString("server_name"))
        assertEquals(listOf(local, remote, "https://relay.plex.direct:8443", "http://192.168.0.9:32400"),
            (0 until link.getJSONArray("connections").length()).map { link.getJSONArray("connections").getString(it) })
        val text = link.toString()
        assertFalse(text.contains(tokA)); assertFalse(text.contains(acctA))
        assertTrue(env.kv.m.values.none { it.contains(tokA) || it.contains(acctA) })   // sealed, never plain
        assertTrue(JSONObject(env.secrets.get("cred:plex:anna")!!).getString("server") == tokA)
        // the token went to plex.tv only in a header, never in a URL
        assertTrue(http.seen.none { it.url.contains(acctA) || it.url.contains(tokA) })
        val p = Plex.profiles().getJSONObject("anna")
        assertTrue(p.getBoolean("linked")); assertEquals("ok", p.getString("status")); assertEquals("Anna P", p.getString("user"))
        assertEquals("none", Plex.profiles().getJSONObject("ben").getString("status"))
    }

    @Test fun aPinNobodyTypedExpires() {
        Plex.startLink("ben")
        env.now += 901_000
        assertFalse(Plex.pollOnce("ben"))
        assertEquals("expired", Plex.linkState("ben").getString("state"))
        assertTrue(env.links["ben"] == null)
    }

    @Test(expected = Plex.PlexError::class) fun noLinkForSomeoneNotInTheList() { Plex.startLink("nobody") }

    @Test fun twoTokensGiveTwoListsWithServerScopedIds() {
        linkByHand("anna", tokA); linkByHand("ben", tokB)
        http.lists[tokA] = hub(episode("101", "The Bear", 600_000, 1_800_000, 300))
        http.lists[tokB] = hub(movie("202", "Dune", 1_000_000, 9_000_000, 200))
        val a = Plex.items("anna"); val b = Plex.items("ben")
        assertEquals(listOf("plex:$machine:101"), a.map { it.getString("id") })
        assertEquals(listOf("plex:$machine:202"), b.map { it.getString("id") })
        assertEquals("ANNA", a[0].getString("plex_user")); assertEquals("BEN", b[0].getString("plex_user"))
        assertEquals("plex", a[0].getString("source"))
        // each read went with that person's own token
        assertTrue(http.seen.filter { it.url.contains("/hubs/") }.map { it.headers["X-Plex-Token"] }.toSet() == setOf(tokA, tokB))
    }

    @Test fun aRefusedTokenAsksToLinkAgainAndShowsNothing() {
        linkByHand("anna", tokA)
        http.lists[tokA] = hub(episode("101", "The Bear", 600_000, 1_800_000, 300))
        assertEquals(1, Plex.items("anna").size)
        http.refused += tokA
        env.now += Plex.REFRESH_MS
        Plex.items("anna"); env.runJobs()
        assertEquals(emptyList<JSONObject>(), Plex.items("anna"))
        assertEquals("relink", Plex.status("anna"))
        assertEquals("relink", env.links["anna"]!!.getString("status"))
        assertNull(env.secrets.get("cred:plex:anna"))
        assertTrue(Plex.profiles().getJSONObject("anna").getBoolean("linked"))
    }

    @Test fun nextAndContinueAndProgressIsClamped() {
        linkByHand("anna", tokA)
        http.lists[tokA] = hub(
            episode("1", "Started", 300_000, 1_200_000, 50),
            episode("2", "Not started", null, 1_500_000, 40, 2, 1),
            movie("3", "Over", 9_000_000, 6_000_000, 30),
            movie("4", "No length", 1000, null, 20),
            JSONObject().put("type", "track").put("ratingKey", "5").put("title", "A song"))
        val by = Plex.items("anna").associateBy { it.getString("id").substringAfterLast(':') }
        assertEquals(setOf("1", "2", "3", "4"), by.keys)
        assertEquals("continue", by["1"]!!.getString("kind")); assertEquals(0.25, by["1"]!!.getDouble("progress"), 1e-9)
        assertEquals(900_000L, by["1"]!!.getLong("remaining_ms")); assertEquals("episode", by["1"]!!.getString("media_type"))
        assertEquals("Started", by["1"]!!.getString("title")); assertEquals(1, by["1"]!!.getInt("season")); assertEquals(2, by["1"]!!.getInt("episode"))
        assertEquals("next", by["2"]!!.getString("kind")); assertTrue(by["2"]!!.isNull("progress")); assertEquals(1_500_000L, by["2"]!!.getLong("remaining_ms"))
        assertEquals(1.0, by["3"]!!.getDouble("progress"), 1e-9); assertEquals(0L, by["3"]!!.getLong("remaining_ms"))
        assertEquals("movie", by["3"]!!.getString("media_type"))
        assertTrue(by["4"]!!.isNull("progress")); assertTrue(by["4"]!!.isNull("remaining_ms")); assertTrue(by["4"]!!.isNull("duration_ms"))
        val cap = by["1"]!!.getJSONObject("capability")
        assertTrue(cap.getBoolean("native_launch")); assertFalse(cap.getBoolean("item_deeplink")); assertFalse(cap.getBoolean("verified_handoff"))
        assertEquals(Plex.PKG, by["1"]!!.getJSONObject("app").getString("package"))
        // newest play first
        assertEquals(listOf("1", "2", "3", "4"), Plex.items("anna").map { it.getString("id").substringAfterLast(':') })
    }

    @Test fun aServerWithoutTheHubFallsBackToOnDeck() {
        linkByHand("anna", tokA)
        http.hubCode["/hubs/continueWatching"] = 404
        http.hubCode["/hubs/home/continueWatching"] = 500
        http.lists[tokA] = JSONObject().put("MediaContainer", JSONObject().put("Metadata", JSONArray().put(movie("7", "Flat", 10, 100, 1))))
        assertEquals(listOf("plex:$machine:7"), Plex.items("anna").map { it.getString("id") })
        assertTrue(http.seen.any { it.url.contains("/library/onDeck?") })
    }

    @Test fun picturesHaveOpaqueIdsAndNoTokenReachesThePage() {
        linkByHand("anna", tokA)
        http.lists[tokA] = hub(episode("101", "The Bear", 600_000, 1_800_000, 300))
        val it = Plex.items("anna")[0]
        val poster = it.getString("poster"); val backdrop = it.getString("backdrop")
        assertTrue(poster.matches(Regex("http://tvos\\.invalid/plex/[0-9a-f]{32}")))
        assertTrue(backdrop.matches(Regex("http://tvos\\.invalid/plex/[0-9a-f]{32}")))
        assertTrue(poster != backdrop)
        val page = it.toString()
        assertFalse(page.contains(tokA)); assertFalse(page.contains("plex.direct")); assertFalse(page.contains("/library/metadata"))
        val got = Plex.picture(poster.substringAfterLast('/'))
        assertNotNull(got); assertEquals("image/jpeg", got!!.second)
        val photoReq = http.seen.last { it.url.contains("/photo/:/transcode") }
        assertEquals(tokA, photoReq.headers["X-Plex-Token"])
        assertFalse(photoReq.url.contains(tokA))
        // cached: no second fetch
        val n = http.seen.size
        assertNotNull(Plex.picture(poster.substringAfterLast('/')))
        assertEquals(n, http.seen.size)
        // an id no card named is nothing
        assertNull(Plex.picture("0".repeat(32)))
        assertTrue(http.seen.none { it.url.contains(tokA) })
    }

    @Test fun anUnreachableServerKeepsTheLastListMarkedStale() {
        linkByHand("anna", tokA)
        http.lists[tokA] = hub(episode("101", "The Bear", 600_000, 1_800_000, 300))
        assertEquals(1, Plex.items("anna").size)
        assertFalse(Plex.stale("anna"))
        http.down += local; http.down += remote
        env.now += Plex.REFRESH_MS
        assertEquals(1, Plex.items("anna").size); env.runJobs()
        assertTrue(Plex.stale("anna"))
        assertEquals("offline", Plex.status("anna"))
        assertEquals(1, Plex.items("anna").size)
        // after a restart with the server still away, the list from disk
        Plex.useForTests(env, http)
        assertEquals(listOf("plex:$machine:101"), Plex.items("anna").map { it.getString("id") })
    }

    @Test fun theNextAddressIsTriedWhenTheFirstIsAway() {
        linkByHand("anna", tokA)
        http.lists[tokA] = hub(movie("9", "Far", 10, 100, 1))
        http.down += local
        assertEquals(1, Plex.items("anna").size)
        assertFalse(Plex.stale("anna"))
    }

    @Test fun unlinkTakesTheTokenTheLinkAndTheCache() {
        linkByHand("anna", tokA)
        http.lists[tokA] = hub(episode("101", "The Bear", 600_000, 1_800_000, 300))
        val poster = Plex.items("anna")[0].getString("poster").substringAfterLast('/')
        assertNotNull(Plex.picture(poster))
        assertTrue(env.dir.walkTopDown().any { it.isFile })
        Plex.unlink("anna")
        assertNull(env.links["anna"]); assertFalse(env.secrets.has("cred:plex:anna"))
        assertTrue(env.dir.walkTopDown().none { it.isFile })
        assertEquals(emptyList<JSONObject>(), Plex.items("anna"))
        assertNull(Plex.picture(poster))
        assertEquals("none", Plex.status("anna"))
    }

    @Test fun aGuestGetsNoPlexShelfAndNobodyLinkedGetsNone() {
        linkByHand("guest", tokA)
        http.lists[tokA] = hub(movie("9", "Far", 10, 100, 1))
        assertEquals(emptyList<JSONObject>(), Plex.items("guest"))
        assertEquals(emptyList<JSONObject>(), Plex.items("ben"))
        assertTrue(http.seen.isEmpty())
    }

    @Test fun aListIsReadAtMostOnceAMinute() {
        linkByHand("anna", tokA)
        http.lists[tokA] = hub(movie("9", "Far", 10, 100, 1))
        Plex.items("anna"); Plex.items("anna"); env.runJobs()
        assertEquals(1, http.seen.count { it.url.contains("/hubs/") })
        env.now += Plex.REFRESH_MS
        Plex.items("anna"); env.runJobs()
        assertEquals(2, http.seen.count { it.url.contains("/hubs/") })
    }

    @Test fun openingAPlexCardOpensThePlexApp() {
        assertEquals("intent", Plex.open("plex:$machine:101"))
        assertEquals(1, env.launches)
    }

    @Test fun keepWatchingPutsPlexFirstThenOtherAppsAndDropsPlexHistory() {
        // D11: Plex's list first, then this TV's own history for other apps; Plex's own history cards go
        linkByHand("anna", tokA)
        http.lists[tokA] = hub(episode("101", "The Bear", 600_000, 1_800_000, 300), movie("202", "Dune", 10, 100, 200))
        val plex = Plex.items("anna").map { KeepMerge.Card(it.getString("title").lowercase(), it.getJSONObject("app").getString("package"), 0L, false, it.getString("id")) }
        val rest = listOf(
            KeepMerge.Card("ozark", "com.netflix.ninja", 500L, false, "history ozark"),
            KeepMerge.Card("the bear", Plex.PKG, 400L, false, "history the bear"),
            KeepMerge.Card("severance", Plex.PKG, 300L, false, "history severance"),
            KeepMerge.Card("bluey", "au.net.abc.iview", 100L, false, "history bluey"))
        val out = KeepMerge.withProvider(plex, rest, KeepMerge.PLEX_PKG, 10).map { it.item }
        assertEquals(listOf("plex:$machine:101", "plex:$machine:202", "history ozark", "history bluey"), out)
    }

    @Test fun connectionsAreLocalHttpsThenRemoteThenRelayThenPlainHttp() {
        val cs = JSONArray()
            .put(JSONObject().put("uri", "http://10.0.0.2:32400").put("local", true))
            .put(JSONObject().put("uri", "https://relay:8443").put("relay", true))
            .put(JSONObject().put("uri", "https://far:32400").put("local", false))
            .put(JSONObject().put("uri", "https://v6near:32400").put("local", true).put("IPv6", true))
            .put(JSONObject().put("uri", "https://near:32400").put("local", true))
            .put(JSONObject().put("uri", "ftp://odd"))
            .put(JSONObject().put("uri", "http://203.0.113.7:32400").put("local", false))   // plain http over the internet: never
        assertEquals(listOf("https://near:32400", "https://v6near:32400", "https://far:32400", "https://relay:8443", "http://10.0.0.2:32400"),
            Plex.orderConnections(cs))
    }

    // ------------------------------------------------------------------ Plex Home users

    /** Anna linked with her own account (acct-anna, as linkByHand leaves it); Ben gets a Home user through her. */
    private fun annaLinked() = linkByHand("anna", tokA)

    private fun fails(key: String, job: () -> Unit): Plex.PlexError {
        try { job() } catch (e: Plex.PlexError) { assertEquals(key, e.key); return e }
        throw AssertionError("expected PlexError $key")
    }

    @Test fun homeUsersAreParsedFromJsonAndXml() {
        val j = Plex.parseHomeUsers(HOME_JSON)
        assertEquals(listOf(11L, 22L, 33L), j.map { it.id })
        val (admin, teen, kid) = j
        assertTrue(admin.admin); assertFalse(admin.managed); assertTrue(admin.protected)
        assertFalse(teen.admin); assertFalse(teen.protected); assertTrue(teen.managed)
        assertTrue(kid.protected); assertTrue(kid.managed); assertEquals("Kid", kid.title); assertEquals("u-33", kid.uuid)
        val x = Plex.parseHomeUsers(HOME_XML)
        assertEquals(listOf(11L, 22L, 33L), x.map { it.id })
        assertEquals(listOf(true, false, false), x.map { it.admin })
        assertEquals(listOf(true, false, true), x.map { it.protected })
        assertEquals(listOf(false, true, true), x.map { it.managed })
        assertEquals("Kid & co", x[2].title)
        assertEquals(emptyList<Plex.HomeUser>(), Plex.parseHomeUsers("not an answer"))
        assertEquals("T1", Plex.switchToken("{\"authToken\":\"T1\"}"))
        assertEquals("T2", Plex.switchToken("<user authenticationToken=\"T2\"/>"))
        assertEquals("T3", Plex.switchToken("{\"user\":{\"authenticationToken\":\"T3\"}}"))
        assertNull(Plex.switchToken("{}"))
    }

    @Test fun theHomeListComesWithTheLinkedPersonsAccountTokenAndMarksWhoIsLinked() {
        annaLinked()
        env.links["anna"] = env.links["anna"]!!.put("plex_user_id", 11)
        val out = Plex.homeUsers("anna")
        val users = out.getJSONArray("users")
        assertEquals(3, users.length())
        assertEquals("anna", users.getJSONObject(0).getString("linked_to"))     // Anna's own account
        assertTrue(users.getJSONObject(0).getBoolean("admin"))
        assertTrue(users.getJSONObject(2).getBoolean("protected"))
        assertTrue(users.getJSONObject(2).getBoolean("managed"))
        assertFalse(users.getJSONObject(1).has("linked_to"))
        val req = http.seen.last { it.url.endsWith("/api/home/users") }
        assertEquals("acct-anna", req.headers["X-Plex-Token"])
        assertEquals("Couch TV", req.headers["X-Plex-Product"])
        assertEquals(Plex.clientId(), req.headers["X-Plex-Client-Identifier"])
        assertFalse(out.toString().contains("acct-anna"))
        fails("from_none") { Plex.homeUsers("ben") }   // nobody linked there: no list
    }

    @Test fun aHomeUserWithoutAPinIsLinkedAndKeepWatchingUsesTheirToken() {
        annaLinked()
        val r = Plex.useHomeUser("ben", "anna", 22L, null)
        assertTrue(r.getBoolean("ok")); assertEquals("Teen", r.getString("user"))
        val sw = http.seen.single { it.url.contains("/switch") }
        assertEquals("POST", sw.method)
        assertEquals("${Plex.PLEX_TV}/api/home/users/22/switch", sw.url)    // no ?pin= without a PIN
        assertEquals("acct-anna", sw.headers["X-Plex-Token"])
        val link = env.links["ben"]!!
        assertEquals(22L, link.getLong("home_user_id")); assertEquals("anna", link.getString("via"))
        assertEquals("Teen", link.getString("user_title")); assertEquals(machine, link.getString("server_id"))
        assertEquals("cred:plex:ben", link.getString("credential_ref"))
        val sealed = JSONObject(env.secrets.get("cred:plex:ben")!!)
        assertEquals("SERVER-USER-22-TOKEN", sealed.getString("server")); assertEquals("USER-22-TOKEN", sealed.getString("account"))
        assertFalse(link.toString().contains("USER-22-TOKEN"))
        assertTrue(env.kv.m.values.none { it.contains("USER-22-TOKEN") })
        // the resources were asked with the Home user's own token
        assertEquals("USER-22-TOKEN", http.seen.last { it.url.contains("/api/v2/resources") }.headers["X-Plex-Token"])
        // Keep watching for Ben: his own server token
        http.lists["SERVER-USER-22-TOKEN"] = hub(movie("77", "Teen film", 10, 100, 5))
        env.runJobs()
        assertEquals(listOf("plex:$machine:77"), Plex.items("ben").map { it.getString("id") })
        assertTrue(http.seen.filter { it.url.contains("/hubs/") }.all { it.headers["X-Plex-Token"] == "SERVER-USER-22-TOKEN" })
        val p = Plex.profiles().getJSONObject("ben")
        assertEquals("ok", p.getString("status")); assertTrue(p.getBoolean("home")); assertEquals("anna", p.getString("via"))
        // and the list now says Teen is Ben
        assertEquals("ben", Plex.homeUsers("anna").getJSONArray("users").getJSONObject(1).getString("linked_to"))
    }

    @Test fun theSwitchAnswerAsXmlWorksToo() {
        annaLinked(); http.switchXml = true; http.homeUsers = HOME_XML
        Plex.useHomeUser("ben", "anna", 22L, null)
        assertEquals("USER-22-TOKEN", JSONObject(env.secrets.get("cred:plex:ben")!!).getString("account"))
    }

    @Test fun aProtectedHomeUserNeedsThePinWhichIsSentOnceAndKeptNowhere() {
        annaLinked()
        // no PIN for a protected user: asked for, nothing sent
        fails("pin_required") { Plex.useHomeUser("ben", "anna", 33L, null) }
        assertTrue(http.seen.none { it.url.contains("/switch") })
        // a wrong PIN
        val wrong = "5930".toCharArray()
        val e = fails("pin") { Plex.useHomeUser("ben", "anna", 33L, wrong) }
        assertEquals(403, e.status); assertFalse(e.message!!.contains("5930"))
        assertTrue(wrong.all { it == '\u0000' })   // wiped
        assertNull(env.links["ben"])
        // the right one
        val pin = "4071".toCharArray()
        val r = Plex.useHomeUser("ben", "anna", 33L, pin)
        assertTrue(pin.all { it == '\u0000' })
        assertEquals("Kid", r.getString("user"))
        assertEquals("${Plex.PLEX_TV}/api/home/users/33/switch?pin=4071", http.seen.last { it.url.contains("/switch") }.url)
        // the PIN went in that one request only, and is nowhere on the TV or in an answer
        assertEquals(1, http.seen.count { it.url.contains("4071") })
        assertTrue(http.seen.none { q -> q.headers.values.any { it.contains("4071") } })
        assertFalse(r.toString().contains("4071"))
        assertFalse(Plex.profiles().toString().contains("4071"))
        assertFalse(Plex.linkState("ben").toString().contains("4071"))
        assertTrue(env.prefs.values.none { it.contains("4071") || it.contains("5930") })
        assertTrue(env.links.values.none { it.toString().contains("4071") || it.toString().contains("5930") })
        assertTrue(env.kv.m.keys.none { it.contains("4071") })
        assertTrue(listOf("cred:plex:anna", "cred:plex:ben").mapNotNull { env.secrets.get(it) }.none { it.contains("4071") || it.contains("5930") })
        assertEquals(33L, env.links["ben"]!!.getLong("home_user_id"))
    }

    @Test fun fiveTriesInTenMinutesThenAWait() {
        annaLinked()
        repeat(5) { fails("pin") { Plex.useHomeUser("ben", "anna", 33L, "000$it".toCharArray()) } }
        val before = http.seen.count { it.url.contains("/switch") }
        val e = fails("wait") { Plex.useHomeUser("ben", "anna", 33L, "4071".toCharArray()) }
        assertEquals(429, e.status); assertTrue(e.message, e.message!!.contains("10 min"))
        assertEquals(before, http.seen.count { it.url.contains("/switch") })   // not even sent
        // per person: someone else may still try
        env.people.put(JSONObject().put("id", "cleo").put("name", "Cleo"))
        assertEquals("Kid", Plex.useHomeUser("cleo", "anna", 33L, "4071".toCharArray()).getString("user"))
        // ten minutes on, Ben may try again (once Cleo has let go of Kid: one Plex user per person)
        env.now += Plex.HOME_WINDOW_MS
        Plex.unlink("cleo")
        assertEquals("Kid", Plex.useHomeUser("ben", "anna", 33L, "4071".toCharArray()).getString("user"))
    }

    @Test fun someoneElsesPlexUserAndAMissingUserAreRefused() {
        annaLinked()
        env.setLink("anna", env.link("anna")!!.put("plex_user_id", 11L))
        fails("taken") { Plex.useHomeUser("ben", "anna", 11L, "4071".toCharArray()) }   // Anna's own Plex user is Anna's
        fails("no_user") { Plex.useHomeUser("ben", "anna", 99L, null) }
        try { Plex.useHomeUser("nobody", "anna", 22L, null); throw AssertionError() } catch (e: Plex.PlexError) { assertEquals(404, e.status) }
        assertTrue(http.seen.none { it.url.contains("/switch") })
    }

    @Test fun aPersonSwitchesThemselfToAHomeUserAndBack() {
        annaLinked()
        env.setLink("anna", env.link("anna")!!.put("plex_user_id", 11L))
        assertEquals("Kid", Plex.useHomeUser("anna", "anna", 33L, "4071".toCharArray()).getString("user"))
        val l = env.link("anna")!!
        assertEquals(33L, l.getLong("home_user_id")); assertEquals("anna", l.getString("via"))
        assertEquals("ANNA", l.getString("owner_title")); assertEquals(11L, l.getLong("owner_user_id"))
        val sealed = JSONObject(env.secrets.get(Plex.credentialRef("anna"))!!)
        assertEquals("USER-33-TOKEN", sealed.getString("account")); assertEquals("acct-anna", sealed.getString("owner"))
        // the Plex Home is still listed with the own sign-in
        Plex.homeUsers("anna")
        assertEquals("acct-anna", http.seen.last { it.url.endsWith("/api/home/users") }.headers["X-Plex-Token"])
        assertEquals("Teen", Plex.useHomeUser("anna", "anna", 22L, null).getString("user"))
        assertEquals("ANNA", env.link("anna")!!.getString("owner_title"))
        assertEquals("acct-anna", JSONObject(env.secrets.get(Plex.credentialRef("anna"))!!).getString("owner"))
        // nobody else may take Anna's own Plex user meanwhile
        env.people.put(JSONObject().put("id", "ben").put("name", "Ben"))
        fails("taken") { Plex.useHomeUser("ben", "anna", 11L, "4071".toCharArray()) }
        // back to her own Plex user: chosen in the same list, with its PIN (sent to plex.tv as a switch)
        val n = http.seen.count { it.url.contains("/switch") }
        assertEquals("Anna P", Plex.useHomeUser("anna", "anna", 11L, "1234".toCharArray()).getString("user"))
        assertEquals(n + 1, http.seen.count { it.url.contains("/switch") })
        val back = env.link("anna")!!
        assertFalse(back.has("home_user_id")); assertEquals(11L, back.getLong("plex_user_id"))
        val own = JSONObject(env.secrets.get(Plex.credentialRef("anna"))!!)
        assertEquals("USER-11-TOKEN", own.getString("account")); assertFalse(own.has("owner"))
    }

    @Test fun aRefusedAccountTokenSaysTheLinkedPersonMustLinkAgain() {
        annaLinked(); http.homeCode = 401
        fails("from_relink") { Plex.homeUsers("anna") }
        http.homeCode = 200; http.switchCode = 401
        fails("from_relink") { Plex.useHomeUser("ben", "anna", 22L, null) }
        http.switchCode = null; http.homeCode = 404
        fails("no_home") { Plex.homeUsers("anna") }
        env.links["anna"] = env.links["anna"]!!.put("status", "relink")
        fails("from_relink") { Plex.homeUsers("anna") }
    }

    @Test fun theServerTheLinkedPersonUsesIsPreferred() {
        annaLinked()
        env.links["anna"] = env.links["anna"]!!.put("server_id", "other99")
        Plex.useHomeUser("ben", "anna", 22L, null)
        assertEquals("other99", env.links["ben"]!!.getString("server_id"))
    }

    @Test fun aHomeUserTokenRefusedLaterAsksToChooseAgainThroughTheLinkedPerson() {
        annaLinked()
        Plex.useHomeUser("ben", "anna", 22L, null)
        http.lists["SERVER-USER-22-TOKEN"] = hub(movie("77", "Teen film", 10, 100, 5))
        env.runJobs()
        assertEquals(1, Plex.items("ben").size)
        http.refused += "SERVER-USER-22-TOKEN"
        env.now += Plex.REFRESH_MS
        Plex.items("ben"); env.runJobs()
        assertEquals(emptyList<JSONObject>(), Plex.items("ben"))
        val p = Plex.profiles().getJSONObject("ben")
        assertEquals("relink", p.getString("status")); assertTrue(p.getBoolean("home")); assertEquals("anna", p.getString("via"))
        assertNull(env.secrets.get("cred:plex:ben"))
        assertEquals("ok", Plex.status("anna"))                 // Anna's own link is untouched
        Plex.useHomeUser("ben", "anna", 22L, null)              // chosen again through Anna
        assertEquals("ok", Plex.status("ben"))
        Plex.unlink("ben")                                      // unlink as before
        assertNull(env.links["ben"]); assertFalse(env.secrets.has("cred:plex:ben")); assertEquals("ok", Plex.status("anna"))
    }

    @Test fun aLinkWithACodeKeepsThePlexUserIdForTheHomeList() {
        Plex.startLink("anna"); http.pinToken = acctA; Plex.pollOnce("anna")
        assertEquals(7L, env.links["anna"]!!.getLong("plex_user_id"))
    }

    @Test fun theQrCodeIsAnSvg() {
        val svg = Qr.svg("https://plex.tv/link/?pin=WXYZ")
        assertTrue(svg.startsWith("<svg") && svg.endsWith("</svg>") && svg.contains("<path"))
    }
}

private val HOME_JSON = """{"id":5,"name":"Home","users":[
 {"id":11,"uuid":"u-11","title":"Anna P","username":"anna_p","email":"a@example.com","restricted":false,"protected":true,"admin":true,"guest":false,"hasPassword":true},
 {"id":22,"uuid":"u-22","title":"Teen","username":"","email":"","restricted":true,"protected":false,"admin":false,"guest":false},
 {"id":33,"uuid":"u-33","title":"Kid","restricted":true,"protected":true,"admin":false,"guest":false}]}"""

private val HOME_XML = """<?xml version="1.0" encoding="UTF-8"?>
<MediaContainer friendlyName="myPlex" identifier="com.plexapp.plugins.myplex" machineIdentifier="x" totalSize="3" size="3">
<User id="11" uuid="u-11" admin="1" guest="0" restricted="0" protected="1" title="Anna P" username="anna_p" email="a@example.com" thumb="https://plex.tv/users/x/avatar">
</User>
<User id="22" uuid="u-22" admin="0" guest="0" restricted="1" protected="0" title="Teen" username="" email="" thumb="">
</User>
<User id="33" uuid="u-33" admin="0" guest="0" restricted="1" protected="1" title="Kid &amp; co" username="" email="" thumb="" />
</MediaContainer>"""
