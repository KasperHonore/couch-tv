package dev.couchtv.ontv

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * Keep watching from Plex, for each person on their own (roadmap 1.4, contract C2 and C3).
 *
 * Linking: a person links their own Plex account with plex.tv's PIN, the same way the Plex app on a TV does: the
 * home shows a four letter code and a QR code of plex.tv/link, they sign in to Plex on their phone and type the
 * code, and the TV, which asks plex.tv about the PIN every 2 s, gets a token for that account. couch-tv never asks
 * for a Plex password. A managed Plex Home user (no sign-in of their own) is linked through a person already linked
 * who is in the same Plex Home ([useHomeUser]): their Home PIN, if they have one, is asked once on the TV and only
 * passed on to plex.tv, never kept. Then the account's name (api/v2/user) and one Plex Media Server
 * (api/v2/resources: the account's own server, else the first one shared with it) with that server's own token and
 * its addresses. household.json keeps only the server's id and name, its addresses and the account's name
 * (links.plex); the tokens are sealed in Secrets.kt under credential_ref "cred:plex:<who>".
 *
 * The list: the server's Continue Watching for that token (/hubs/continueWatching, then /hubs/home/continueWatching,
 * then /library/onDeck when a server has no hub), made into cards like bridge/plex.py's, with ids that name the
 * server ("plex:<machineId>:<ratingKey>"). Pictures go to the page as http://tvos.invalid/plex/<id>, an id that
 * means nothing outside this app; HomeActivity hands them over from a small disk cache. No token ever reaches the
 * page, a URL or the log. A refused token (401) turns the link to "relink" and the person's Plex cards go; a server
 * that cannot be reached keeps that person's last list, marked stale.
 *
 * Asked at most every 60 s while the home asks (/api/continue), again on a switch of person and when the home
 * comes back on screen. Each list is kept per person, server and token, so nobody ever sees another person's cards.
 *
 * Opening a card opens the Plex app itself, no deep link yet: Plex plays as whoever is signed in to the Plex app,
 * which couch-tv cannot check (capability verified_handoff false), so the home says so before it opens.
 *
 * The network and the TV sit behind [Http] and [Env], so PlexTest runs it all with fakes.
 */
object Plex {
    const val PKG = "com.plexapp.android"
    const val PLEX_TV = "https://plex.tv"
    const val LINK_URL = "https://plex.tv/link"
    const val PRODUCT = "Couch TV"
    const val ID_PREFIX = "plex:"
    const val REFRESH_MS = 60_000L        // at most this often while the home asks
    const val RESUME_MS = 10_000L         // back on screen: again, unless it was read this recently
    const val POLL_MS = 2_000L            // the PIN, while someone is linking
    const val FIRST_WAIT_MS = 3_000L      // the first read for a person: waited for this long at most
    private const val COUNT = 30
    private const val MAX_JSON = 4_000_000
    private const val MAX_ART = 6_000_000
    private const val CACHE_FILES = 240
    private const val CACHE_BYTES = 48_000_000L
    private const val K_CLIENT = "plex_client_id"
    private const val K_SALT = "plex_art_salt"
    private const val TAG = "couchtv.plex"
    val HUBS = listOf("/hubs/continueWatching", "/hubs/home/continueWatching", "/library/onDeck")
    private val PICTURES = mapOf("poster" to (400 to 600), "backdrop" to (1280 to 720))
    private val KINDS = setOf("movie", "episode")
    private val RATING_KEY = Regex("[A-Za-z0-9_-]{1,40}")
    private val MACHINE = Regex("[A-Za-z0-9_-]{1,80}")

    /** [key]: a word the page can act on ("pin", "wait", "from_relink"...), for the Plex Home routes. */
    class PlexError(msg: String, val status: Int = 400, val key: String? = null) : Exception(msg)

    // ------------------------------------------------------------------ what Plex.kt stands on

    /** One answer, read whole (never more than the cap it was asked with). */
    class Resp(val code: Int, val type: String?, val body: ByteArray) {
        fun text() = String(body, Charsets.UTF_8)
    }

    /** The network. Throws IOException when the address cannot be reached. */
    interface Http {
        fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?, cap: Int): Resp
    }

    /** The TV around Plex.kt. PlexTest gives its own. */
    interface Env {
        fun str(k: String): String?
        fun putStr(k: String, v: String?)
        fun secrets(): Secrets
        /** links.plex for one person in household.json, or null. */
        fun link(who: String): JSONObject?
        fun setLink(who: String, link: JSONObject?)
        /** The person's entry in the people list, or null when there is no such person. */
        fun person(who: String): JSONObject?
        fun people(): JSONArray
        /** False for a guest (Effective.kt): no personal Keep watching. */
        fun personalShelf(who: String): Boolean
        fun who(): String?
        fun cacheDir(): File
        fun now(): Long
        fun background(job: () -> Unit)
        fun sleep(ms: Long)
        /** Waits until [done] or [ms] have passed (a background read finishing). */
        fun await(ms: Long, done: () -> Boolean)
        fun refreshHome()
        /** The Plex app as every other card names its app (Apps.describe). */
        fun app(): JSONObject?
        fun launch(): String
        fun deviceName(): String
        fun version(): String
    }

    private object UrlHttp : Http {
        override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?, cap: Int): Resp {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false   // a token only ever goes where it was meant to
                c.connectTimeout = 5_000; c.readTimeout = 10_000
                c.requestMethod = method
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body) } }
                val code = c.responseCode
                val s = (if (code in 200..299) c.inputStream else c.errorStream)
                val out = java.io.ByteArrayOutputStream()
                s?.use { inp ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > cap) throw IOException("too much")
                    }
                }
                return Resp(code, c.contentType, out.toByteArray())
            } finally { c.disconnect() }
        }
    }

    private object StoreEnv : Env {
        override fun str(k: String) = Store.str(k)
        override fun putStr(k: String, v: String?) = Store.putStr(k, v)
        override fun secrets() = Secrets.of(Store.context())
        override fun link(who: String) = Store.household.link(who, "plex")
        override fun setLink(who: String, link: JSONObject?) = Store.household.setLink(who, "plex", link)
        override fun person(who: String): JSONObject? {
            val p = Store.people()
            return (0 until p.length()).mapNotNull { p.optJSONObject(it) }.firstOrNull { it.optString("id") == who }
        }
        override fun people() = Store.people()
        override fun personalShelf(who: String) = runCatching { Store.household.effective(who).personalShelf }.getOrDefault(true)
        override fun who() = Now.who
        override fun cacheDir() = File(Store.context().cacheDir, "plex").apply { mkdirs() }
        override fun now() = System.currentTimeMillis()
        override fun background(job: () -> Unit) { Thread { runCatching(job).onFailure { warn("background: ${it.javaClass.simpleName}") } }.start() }
        override fun sleep(ms: Long) = Thread.sleep(ms)
        override fun await(ms: Long, done: () -> Boolean) {
            val until = System.currentTimeMillis() + ms
            while (!done() && System.currentTimeMillis() < until) Thread.sleep(50)
        }
        override fun refreshHome() = HomeActivity.refresh()
        override fun app() = Apps.describe(PKG)?.let { JSONObject(it) }
        override fun launch() = Tv.launchPackage(PKG)
        override fun deviceName() = Store.tvName()
        override fun version() = BuildConfig.VERSION_NAME
    }

    @Volatile private var env: Env = StoreEnv
    @Volatile private var http: Http = UrlHttp

    /** For the tests only: a fake TV and a fake Plex; null puts the TV's own back. */
    fun useForTests(e: Env?, h: Http?) {
        env = e ?: StoreEnv; http = h ?: UrlHttp
        pending.clear(); feeds.clear(); art.clear(); offline.clear(); busy.clear(); goodConn.clear(); linkGen.clear(); homeTries.clear()
    }

    private fun warn(m: String) { runCatching { android.util.Log.w(TAG, m) } }

    // ------------------------------------------------------------------ small helpers

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun sha(s: String) = hex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)))
    private fun random(n: Int) = hex(ByteArray(n).also { SecureRandom().nextBytes(it) })

    /** A random id for this install, made once: plex.tv lists the TV under it (Authorized Devices). */
    fun clientId(): String = env.str(K_CLIENT)?.takeIf { it.length >= 16 } ?: random(16).also { env.putStr(K_CLIENT, it) }
    private fun salt(): String = env.str(K_SALT)?.takeIf { it.length >= 16 } ?: random(16).also { env.putStr(K_SALT, it) }

    fun credentialRef(who: String) = "cred:plex:$who"

    private fun headers(token: String? = null): Map<String, String> {
        val h = linkedMapOf(
            "Accept" to "application/json",
            "X-Plex-Product" to PRODUCT,
            "X-Plex-Version" to env.version(),
            "X-Plex-Client-Identifier" to clientId(),
            "X-Plex-Device-Name" to env.deviceName(),
            "X-Plex-Platform" to "Android",
            "X-Plex-Device" to "Android TV",
        )
        if (token != null) h["X-Plex-Token"] = token   // a header, never in a URL
        return h
    }

    private fun json(r: Resp): Any? = runCatching { val t = r.text().trim(); if (t.startsWith("[")) JSONArray(t) else JSONObject(t) }.getOrNull()

    private fun iso(sec: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(sec * 1000))

    private fun intOf(o: JSONObject, k: String): Long? {
        if (!o.has(k) || o.isNull(k)) return null
        return when (val v = o.opt(k)) {
            is Boolean -> null
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull()
            else -> null
        }
    }

    private fun strOf(o: JSONObject, k: String): String? =
        o.takeIf { it.has(k) && !it.isNull(k) }?.optString(k)?.trim()?.takeIf { it.isNotEmpty() }

    // ------------------------------------------------------------------ linking a person (PIN)

    private class Pending(val who: String, val id: Long, val code: String, val expiresAt: Long) {
        @Volatile var state = "waiting"
        @Volatile var error: String? = null
    }
    private val pending = ConcurrentHashMap<String, Pending>()
    /** Goes up on every link and unlink of a person, so a list read for the old link is never kept for the new one. */
    private val linkGen = ConcurrentHashMap<String, Long>()
    private fun bump(who: String) = linkGen.merge(who, 1L, Long::plus)
    private fun genOf(who: String) = linkGen[who] ?: 0L

    /**
     * Starts linking [who] (POST /api/plex/link): a non-strong PIN from plex.tv and the code to type at plex.tv/link.
     * A PIN still waiting with more than a minute left is given again, so asking twice never swaps the code someone
     * is typing.
     */
    fun startLink(who: String): JSONObject {
        env.person(who) ?: throw PlexError("no such person", 404)
        val now = env.now()
        val p = pending[who]?.takeIf { it.state == "waiting" && it.expiresAt - now > 60_000 } ?: run {
            val r = try {
                http.send("POST", "$PLEX_TV/api/v2/pins", headers() + ("Content-Type" to "application/x-www-form-urlencoded"),
                    "strong=false".toByteArray(), MAX_JSON)
            } catch (e: IOException) { throw PlexError("Could not reach plex.tv from the TV.", 504, "down") }
            if (r.code !in 200..299) throw PlexError("plex.tv answered ${r.code}.", 502, "plextv")
            val j = json(r) as? JSONObject ?: throw PlexError("plex.tv's answer could not be read.", 502, "plextv")
            val id = intOf(j, "id") ?: throw PlexError("plex.tv gave no PIN.", 502, "plextv")
            val code = strOf(j, "code") ?: throw PlexError("plex.tv gave no PIN.", 502, "plextv")
            val secs = (intOf(j, "expiresIn") ?: 900L).coerceIn(60L, 3600L)
            Pending(who, id, code, now + secs * 1000).also { np ->
                pending[who] = np
                env.background { pollLoop(np) }
            }
        }
        val qr = "$LINK_URL/?pin=" + URLEncoder.encode(p.code, "UTF-8")
        return JSONObject().put("ok", true).put("code", p.code).put("url", LINK_URL)
            .put("qr_svg", runCatching { Qr.svg(qr) }.getOrDefault(""))
            .put("expires_s", ((p.expiresAt - now) / 1000).coerceAtLeast(0))
    }

    private fun pollLoop(p: Pending) {
        while (true) {
            env.sleep(POLL_MS)
            if (!pollOnce(p.who)) return
        }
    }

    /**
     * Asks plex.tv once about [who]'s waiting PIN. True while it is still worth asking again. When the PIN has a
     * token, the person is linked ([finish]).
     */
    fun pollOnce(who: String): Boolean {
        val p = pending[who]?.takeIf { it.state == "waiting" } ?: return false
        if (env.now() >= p.expiresAt) { p.state = "expired"; return false }
        val r = try {
            http.send("GET", "$PLEX_TV/api/v2/pins/${p.id}?code=" + URLEncoder.encode(p.code, "UTF-8"), headers(), null, MAX_JSON)
        } catch (e: IOException) { return true }
        if (r.code == 404) { p.state = "expired"; return false }
        if (r.code !in 200..299) return true
        val token = (json(r) as? JSONObject)?.let { strOf(it, "authToken") } ?: return true
        if (pending[who] !== p) return false   // a newer PIN took its place
        try {
            finish(who, token)
            p.state = "linked"
        } catch (e: PlexError) {
            p.state = "error"; p.error = e.message
        } catch (e: Exception) {
            p.state = "error"; p.error = "The link did not finish. Try again."
            warn("link: ${e.javaClass.simpleName}")
        }
        return false
    }

    data class Server(val id: String, val name: String, val token: String?, val connections: List<String>)

    /**
     * The server a person's Keep watching comes from: their own (owned), else the first one shared with them, of
     * the resources that provide "server". Null when there is none.
     */
    fun pickServer(resources: JSONArray): Server? {
        val servers = (0 until resources.length()).mapNotNull { resources.optJSONObject(it) }
            .filter { r -> r.optString("provides").split(',').map { it.trim() }.contains("server") }
            .filter { MACHINE.matches(it.optString("clientIdentifier")) }
        val r = servers.firstOrNull { it.optBoolean("owned", false) } ?: servers.firstOrNull() ?: return null
        return Server(r.optString("clientIdentifier"), r.optString("name").take(80),
            strOf(r, "accessToken"), orderConnections(r.optJSONArray("connections") ?: JSONArray()))
    }

    /** The server's addresses, best first: on this network over https, then over the internet, then Plex's relay, plain http at
     *  home last. Plain http over the internet is left out: the token would cross it readable. */
    fun orderConnections(cs: JSONArray): List<String> {
        data class C(val uri: String, val rank: Int, val v6: Boolean)
        val list = (0 until cs.length()).mapNotNull { cs.optJSONObject(it) }.mapNotNull { c ->
            val uri = c.optString("uri").trimEnd('/')
            if (!uri.startsWith("https://") && !uri.startsWith("http://")) return@mapNotNull null
            val https = uri.startsWith("https://")
            val local = c.optBoolean("local", false); val relay = c.optBoolean("relay", false)
            if (!https && (!local || relay)) return@mapNotNull null
            val rank = when {
                https && local && !relay -> 0
                https && !relay -> 1
                relay -> 2
                local -> 3
                else -> 4
            }
            C(uri, rank, c.optBoolean("IPv6", false))
        }
        return list.sortedWith(compareBy({ it.rank }, { it.v6 })).map { it.uri }.distinct().take(8)
    }

    /** The account token from the PIN: the account's name, its server and that server's token; then saved. */
    private fun finish(who: String, account: String) {
        val user = try { http.send("GET", "$PLEX_TV/api/v2/user", headers(account), null, MAX_JSON) }
            catch (e: IOException) { throw PlexError("Could not reach plex.tv from the TV.", 504, "down") }
        if (user.code !in 200..299) throw PlexError("plex.tv did not accept the link (${user.code}).", 502, "plextv")
        val u = json(user) as? JSONObject ?: throw PlexError("plex.tv's answer could not be read.", 502, "plextv")
        val title = (strOf(u, "friendlyName") ?: strOf(u, "title") ?: strOf(u, "username") ?: "Plex").take(80)
        val server = serverFor(account, null)
        // the account's own Plex user id, so the Plex Home list can say this person is that user already
        saveLink(who, account, server, title) { l -> intOf(u, "id")?.let { l.put("plex_user_id", it) } }
    }

    /** The server for an account token (api/v2/resources): [preferId] when the account has it, else [pickServer]. */
    private fun serverFor(token: String, preferId: String?): Server {
        val res = try { http.send("GET", "$PLEX_TV/api/v2/resources?includeHttps=1&includeRelay=1", headers(token), null, MAX_JSON) }
            catch (e: IOException) { throw PlexError("Could not reach plex.tv from the TV.", 504, "down") }
        if (res.code !in 200..299) throw PlexError("plex.tv answered ${res.code}.", 502, "plextv")
        val all = json(res) as? JSONArray ?: JSONArray()
        val server = preferId?.let { id ->
            (0 until all.length()).mapNotNull { all.optJSONObject(it) }.firstOrNull { it.optString("clientIdentifier") == id }
                ?.let { pickServer(JSONArray().put(it)) }
        } ?: pickServer(all) ?: throw PlexError("No Plex Media Server is shared with this Plex account.", 404, "no_server")
        if (server.connections.isEmpty()) throw PlexError("Plex gave no address for ${server.name}.", 502, "no_server")
        return server
    }

    /** Seals [account] and the server's token for [who] and writes links.plex (names and ids only). */
    private fun saveLink(who: String, account: String, server: Server, title: String, owner: String? = null, extra: (JSONObject) -> Unit) {
        val ref = credentialRef(who)
        forgetCache(who)
        try {
            env.secrets().put(ref, JSONObject().put("server", server.token ?: account).put("account", account)
                .also { o -> owner?.let { o.put("owner", it) } }.toString())
        } catch (e: Secrets.Unavailable) { throw PlexError(e.message ?: "This TV could not keep the key safely.", 500) }
        val link = JSONObject()
            .put("server_id", server.id).put("server_name", server.name)
            .put("connections", JSONArray(server.connections))
            .put("user_title", title).put("credential_ref", ref)
            .put("status", "ok").put("linked_at", iso(env.now() / 1000))
            .put("caps", JSONObject().put("resume_feed", true).put("item_deeplink", false).put("verified_handoff", false))
        extra(link)
        env.setLink(who, link)
        bump(who)
        runCatching { refreshLater(who, 0L) }
        runCatching { env.refreshHome() }
    }

    // ------------------------------------------------------------------ Plex Home users (managed, no sign-in of their own)

    /**
     * A Plex Home member as plex.tv lists it (GET plex.tv/api/home/users, the call Plex's own apps make for their user
     * switcher; not a published contract). [managed]: no Plex account of their own (restricted, or no username/email).
     */
    data class HomeUser(val id: Long, val uuid: String, val title: String, val protected: Boolean, val admin: Boolean,
                        val guest: Boolean, val managed: Boolean)

    private const val HOME_TRIES = 5
    const val HOME_WINDOW_MS = 10 * 60_000L
    private val PIN = Regex("[0-9]{4}")
    /** By person: when a Plex Home switch was tried, for the 5 tries in 10 minutes (a right one clears them). */
    private val homeTries = ConcurrentHashMap<String, MutableList<Long>>()

    private fun truthy(v: Any?): Boolean = when (v) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> v.trim().let { it == "1" || it.equals("true", true) }
        else -> false
    }

    private val XML_ATTR = Regex("([A-Za-z_][A-Za-z0-9_]*)=\"([^\"]*)\"")
    private fun xmlUnescape(s: String) = s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    /** The attributes of each <[tag] ...> in a small XML answer, one JSONObject each. */
    private fun xmlTags(text: String, tag: String): List<JSONObject> =
        Regex("<$tag\\b([^>]*)>").findAll(text).map { m ->
            JSONObject().also { o -> XML_ATTR.findAll(m.groupValues[1]).forEach { a -> o.put(a.groupValues[1], xmlUnescape(a.groupValues[2])) } }
        }.toList()

    /** plex.tv's list of Home users, as JSON ({users:[...]}, {MediaContainer:{User:[...]}} or a list) or as XML. */
    fun parseHomeUsers(text: String): List<HomeUser> {
        val t = text.trim()
        val rows: List<JSONObject> = when {
            t.startsWith("<") -> xmlTags(t, "User")
            t.startsWith("[") -> runCatching { JSONArray(t) }.getOrNull()?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
            else -> runCatching { JSONObject(t) }.getOrNull()?.let { o ->
                val a = o.optJSONArray("users") ?: o.optJSONObject("MediaContainer")?.let { it.optJSONArray("User") ?: it.optJSONArray("users") }
                a?.let { arr -> (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i) } }
            } ?: emptyList()
        }
        return rows.mapNotNull { r ->
            val id = intOf(r, "id")?.takeIf { it > 0 } ?: return@mapNotNull null
            val title = (strOf(r, "title") ?: strOf(r, "friendlyName") ?: strOf(r, "username") ?: return@mapNotNull null).take(80)
            HomeUser(id, strOf(r, "uuid") ?: "", title,
                protected = truthy(r.opt("protected")),
                admin = truthy(r.opt("admin")), guest = truthy(r.opt("guest")),
                managed = truthy(r.opt("restricted")) || (strOf(r, "username") == null && strOf(r, "email") == null))
        }
    }

    /** The token from a switch answer: JSON authToken (or authenticationToken, also under "user"), or the XML attribute. */
    fun switchToken(text: String): String? {
        val t = text.trim()
        if (t.startsWith("<")) return (xmlTags(t, "user") + xmlTags(t, "User")).firstNotNullOfOrNull { strOf(it, "authenticationToken") ?: strOf(it, "authToken") }
        val o = runCatching { JSONObject(t) }.getOrNull() ?: return null
        return listOfNotNull(o, o.optJSONObject("user")).firstNotNullOfOrNull { strOf(it, "authToken") ?: strOf(it, "authenticationToken") }
    }

    private fun fromEnded() = PlexError("That person's Plex sign-in ended. Link them again first.", 409, "from_relink")

    /** The account token [from] linked with (sealed in Secrets as "account"), with their link. */
    private fun accountOf(from: String): Pair<JSONObject, String> {
        val l = env.link(from) ?: throw PlexError("That person has not linked Plex.", 404, "from_none")
        if (l.optString("status") == "relink") throw fromEnded()
        val raw = env.secrets().get(l.optString("credential_ref").ifEmpty { credentialRef(from) }) ?: throw fromEnded()
        // a person switched to a Plex Home user still reaches their Plex Home with their own sign-in ("owner")
        val account = runCatching { JSONObject(raw).let { o -> o.optString("owner").ifEmpty { o.optString("account") } } }.getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: throw fromEnded()
        return l to account
    }

    private fun homeList(account: String): List<HomeUser> {
        val r = try { http.send("GET", "$PLEX_TV/api/home/users", headers(account), null, MAX_JSON) }
            catch (e: IOException) { throw PlexError("Could not reach plex.tv from the TV.", 504, "down") }
        if (r.code == 401) throw fromEnded()
        if (r.code == 403 || r.code == 404) throw PlexError("That Plex account is not in a Plex Home.", 404, "no_home")
        if (r.code !in 200..299) throw PlexError("plex.tv answered ${r.code}.", 502, "plextv")
        return parseHomeUsers(r.text())
    }

    /** Which person on this TV is Plex user [id] already (as a Home user, or with their own account), or null. */
    private fun linkedTo(id: Long): String? {
        val ps = env.people()
        for (i in 0 until ps.length()) {
            val pid = ps.optJSONObject(i)?.optString("id")?.takeIf { it.isNotEmpty() } ?: continue
            val l = env.link(pid) ?: continue
            if (l.optLong("home_user_id", -1L) == id || l.optLong("plex_user_id", -1L) == id || l.optLong("owner_user_id", -1L) == id) return pid
        }
        return null
    }

    /** GET /api/plex/home?from=: the Plex Home users of the account [from] linked with. Names and flags, never a token. */
    fun homeUsers(from: String): JSONObject {
        env.person(from) ?: throw PlexError("no such person", 404)
        val (_, account) = accountOf(from)
        val users = JSONArray()
        for (u in homeList(account)) {
            val o = JSONObject().put("id", u.id).put("title", u.title).put("protected", u.protected)
                .put("admin", u.admin).put("managed", u.managed).put("guest", u.guest)
            linkedTo(u.id)?.let { o.put("linked_to", it) }
            users.put(o)
        }
        return JSONObject().put("ok", true).put("from", from).put("users", users)
    }

    /**
     * POST /api/plex/home/use: [who] becomes Plex Home user [userId] of [from]'s Plex Home. plex.tv switches to that
     * user (POST plex.tv/api/home/users/<id>/switch, with ?pin= only when a PIN is given; the call Plex's own apps
     * make, not a published contract) and answers with that user's own token; then the server [from] uses (else the
     * one [pickServer] picks) with the token that server gives this user. The PIN goes to plex.tv in this one call and
     * nowhere else: never kept, logged or answered back, and [pin] is wiped here once used. 5 tries per person in 10
     * minutes. Keep watching then reads with this token exactly as for a link made with a code.
     */
    fun useHomeUser(who: String, from: String, userId: Long, pin: CharArray?): JSONObject {
        try {
            env.person(who) ?: throw PlexError("no such person", 404)
            env.person(from) ?: throw PlexError("no such person", 404)
            val now = env.now()
            val tries = homeTries.getOrPut(who) { ArrayList() }
            synchronized(tries) {
                tries.removeAll { now - it >= HOME_WINDOW_MS }
                if (tries.size >= HOME_TRIES) {
                    val wait = ((tries.minOrNull()!! + HOME_WINDOW_MS - now + 59_999L) / 60_000L).coerceAtLeast(1L)
                    throw PlexError("Too many tries. Wait $wait min, then try again.", 429, "wait")
                }
            }
            val (fromLink, account) = accountOf(from)
            val user = homeList(account).firstOrNull { it.id == userId } ?: throw PlexError("That Plex Home user is not there any more.", 404, "no_user")
            // one Plex user per person on this TV: someone else's Plex (the admin's own, too) is never taken over
            linkedTo(user.id)?.takeIf { it != who }?.let { throw PlexError("Already linked for another person.", 409, "taken") }
            val hasPin = pin != null && pin.isNotEmpty()
            if (user.protected && !hasPin) throw PlexError("This Plex Home user has a PIN.", 400, "pin_required")
            synchronized(tries) { tries.add(now) }
            if (hasPin && !PIN.matches(String(pin!!))) throw PlexError("Wrong PIN, try again.", 403, "pin")
            val url = "$PLEX_TV/api/home/users/${user.id}/switch" + (if (hasPin) "?pin=" + String(pin!!) else "")
            val r = try { http.send("POST", url, headers(account) + ("Content-Type" to "application/x-www-form-urlencoded"), ByteArray(0), MAX_JSON) }
                catch (e: IOException) { throw PlexError("Could not reach plex.tv from the TV.", 504, "down") }
            if (r.code == 401 || r.code == 403) {
                if (user.protected || hasPin) throw PlexError("Wrong PIN, try again.", 403, "pin")
                throw fromEnded()
            }
            if (r.code !in 200..299) throw PlexError("plex.tv answered ${r.code}.", 502, "plextv")
            val token = switchToken(r.text()) ?: throw PlexError("plex.tv's answer could not be read.", 502, "plextv")
            val server = serverFor(token, fromLink.optString("server_id").takeIf { MACHINE.matches(it) })
            pending.remove(who)
            val ownId = if (fromLink.has("owner_user_id")) fromLink.optLong("owner_user_id", -1L) else fromLink.optLong("plex_user_id", -1L)
            if (who == from && user.id == ownId) {
                // back to the person's own Plex user: like a link with a code (their PIN, if they have one, was asked)
                saveLink(who, token, server, user.title) { l -> l.put("plex_user_id", user.id) }
            } else if (who == from) {
                // the person switches themself: their own sign-in stays sealed beside the Home user's, to list the Plex Home again
                val ownTitle = fromLink.optString("owner_title").ifEmpty { fromLink.optString("user_title") }
                saveLink(who, token, server, user.title, account) { l ->
                    l.put("home_user_id", user.id).put("via", who).put("owner_title", ownTitle)
                    if (ownId >= 0) l.put("owner_user_id", ownId)
                }
            } else saveLink(who, token, server, user.title) { l -> l.put("home_user_id", user.id).put("via", from) }
            homeTries.remove(who)
            return JSONObject().put("ok", true).put("who", who).put("user", user.title).put("server", server.name)
        } finally {
            pin?.fill('\u0000')
        }
    }

    /** GET /api/plex/link?who=: how the PIN for [who] is going. */
    fun linkState(who: String): JSONObject {
        val p = pending[who]
        val linked = env.link(who) != null
        val out = JSONObject().put("ok", true).put("who", who)
        if (p == null) return out.put("state", if (linked) "linked" else "expired").also { if (linked) addLink(it, who) }
        if (p.state == "waiting" && env.now() >= p.expiresAt) p.state = "expired"
        out.put("state", if (p.state == "error") "expired" else p.state)
        p.error?.let { out.put("error", it) }
        if (p.state == "waiting") out.put("code", p.code).put("expires_s", ((p.expiresAt - env.now()) / 1000).coerceAtLeast(0))
        if (p.state == "linked") addLink(out, who)
        return out
    }

    private fun addLink(o: JSONObject, who: String) {
        env.link(who)?.let { o.put("user", it.optString("user_title")).put("server", it.optString("server_name")) }
    }

    /** POST /api/plex/unlink: the token, the link, the person's list and their pictures go. */
    fun unlink(who: String) {
        pending.remove(who)
        bump(who)
        runCatching { env.secrets().put(credentialRef(who), null) }
        env.link(who)?.optString("credential_ref")?.takeIf { it.startsWith("cred:plex:") && it != credentialRef(who) }
            ?.let { runCatching { env.secrets().put(it, null) } }
        if (env.person(who) != null) env.setLink(who, null)
        forgetCache(who)
        runCatching { env.refreshHome() }
    }

    /** GET /api/plex: each person's link as the page may know it (no address, no token). */
    fun profiles(): JSONObject {
        val out = JSONObject()
        val ps = env.people()
        for (i in 0 until ps.length()) {
            val id = ps.optJSONObject(i)?.optString("id")?.takeIf { it.isNotEmpty() } ?: continue
            val l = env.link(id)
            out.put(id, JSONObject().put("linked", l != null)
                .put("user", l?.optString("user_title")?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                .put("server", l?.optString("server_name")?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                .put("status", status(id))
                .also { o -> l?.takeIf { it.has("home_user_id") }?.optString("via")?.takeIf { it.isNotEmpty() }?.let { o.put("home", true).put("via", it) } })
        }
        return out
    }

    /** "none", "relink", "offline" or "ok". */
    fun status(who: String): String {
        val l = env.link(who) ?: return "none"
        if (l.optString("status") == "relink") return "relink"
        if (!env.secrets().has(l.optString("credential_ref").ifEmpty { credentialRef(who) })) return "relink"
        return if (offline[who] == true) "offline" else "ok"
    }

    // ------------------------------------------------------------------ the list

    /** A person's link with its token, for one read. key names the list: person, server and token. */
    private class Linked(val who: String, val serverId: String, val user: String, val connections: List<String>, val token: String, val gen: Long) {
        val credHash = sha("plex-cred|$token").take(16)
        val key = "$who|$serverId|$credHash"
    }

    private fun linked(who: String): Linked? {
        val l = env.link(who) ?: return null
        if (l.optString("status") == "relink") return null
        val serverId = l.optString("server_id").takeIf { MACHINE.matches(it) } ?: return null
        val conns = l.optJSONArray("connections")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.startsWith("http") } } ?: emptyList()
        if (conns.isEmpty()) return null
        val ref = l.optString("credential_ref").ifEmpty { credentialRef(who) }
        val raw = env.secrets().get(ref) ?: return null
        val token = runCatching { JSONObject(raw).optString("server") }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        return Linked(who, serverId, l.optString("user_title"), conns, token, genOf(who))
    }

    /** One person's list as last read, with the pictures its cards name (opaque id to the server's own path and kind). */
    private class Feed(val key: String, val items: List<JSONObject>, val pics: Map<String, Pair<String, String>>, val at: Long)

    private class ArtRef(val who: String, val key: String, val path: String, val kind: String)

    private val feeds = ConcurrentHashMap<String, Feed>()          // by Linked.key
    private val art = ConcurrentHashMap<String, ArtRef>()          // by opaque id
    private val offline = ConcurrentHashMap<String, Boolean>()     // by person: the last read could not reach the server
    private val busy = ConcurrentHashMap.newKeySet<String>()
    private val goodConn = ConcurrentHashMap<String, String>()     // by Linked.key: the address that answered last

    /** The folder for one person's list and pictures (per person, so taking the link off takes all of it). */
    private fun dirOf(who: String) = File(env.cacheDir(), sha("${salt()}|$who").take(24))

    private fun forgetCache(who: String) {
        feeds.keys.filter { it.startsWith("$who|") }.forEach { feeds.remove(it); goodConn.remove(it) }
        art.entries.removeIf { it.value.who == who }
        offline.remove(who)
        runCatching { dirOf(who).deleteRecursively() }
    }

    /**
     * Keep watching from Plex for [who] (Now.keepProvider): the cards from the last read, and a new read when that
     * one is older than a minute (in the background, so the home never waits long for Plex: the very first read
     * for a person, with nothing kept at all, is waited for up to [FIRST_WAIT_MS], and when it comes later the home
     * is told). Empty for a guest, a person not linked, or a link that needs doing again.
     */
    fun items(who: String): List<JSONObject> {
        if (!env.personalShelf(who)) return emptyList()
        val l = linked(who) ?: return emptyList()
        val f = feeds[l.key] ?: loadDisk(l)
        if (f == null) {
            refreshLater(who, 0L)
            env.await(FIRST_WAIT_MS) { feeds.containsKey(l.key) || !busy.contains(who) }
            return feeds[l.key]?.items?.map { JSONObject(it.toString()) } ?: emptyList()
        }
        if (env.now() - f.at >= REFRESH_MS) refreshLater(who, REFRESH_MS)
        return f.items.map { JSONObject(it.toString()) }
    }

    /** Whether [who]'s Plex cards are an old list (the server could not be reached on the last read). */
    fun stale(who: String): Boolean = offline[who] == true && linked(who)?.let { feeds.containsKey(it.key) } == true

    /** A switch of person (POST /api/who): their list is read again now. */
    fun switched(who: String?) { if (!who.isNullOrEmpty() && env.link(who) != null) refreshLater(who, 0L) }

    /** The home came back on screen: the person's list again, unless it was read in the last few seconds. */
    fun resumed() = env.background { env.who()?.takeIf { it.isNotEmpty() && env.link(it) != null }?.let { refreshLater(it, RESUME_MS) } }

    private fun refreshLater(who: String, minAge: Long) {
        val l = linked(who) ?: return
        val f = feeds[l.key]
        if (f != null && env.now() - f.at < minAge) return
        if (!busy.add(who)) return
        env.background {
            try {
                val before = feeds[l.key]?.items?.joinToString { it.optString("id") + it.optString("progress") }
                refresh(l)
                val after = feeds[l.key]?.items?.joinToString { it.optString("id") + it.optString("progress") }
                if (before != after) runCatching { env.refreshHome() }
            } finally { busy.remove(who) }
        }
    }

    private class Offline : Exception()
    private class Refused(val code: Int) : Exception()

    /** One GET to the person's server, trying its addresses best first (the one that answered last before the rest). */
    private fun serverGet(l: Linked, path: String, cap: Int): Resp {
        val order = goodConn[l.key]?.let { g -> listOf(g) + l.connections.filter { it != g } } ?: l.connections
        for (base in order) {
            val r = try { http.send("GET", base + path, headers(l.token), null, cap) } catch (e: IOException) { continue }
            goodConn[l.key] = base
            return r
        }
        throw Offline()
    }

    /** Reads [l]'s list once and keeps it. */
    fun refreshNow(who: String) { linked(who)?.let { refresh(it) } }

    private fun refresh(l: Linked) {
        try {
            var got: List<Pair<JSONObject, Map<String, Pair<String, String>>>>? = null
            for (hub in HUBS) {
                val r = serverGet(l, "$hub${if (hub.contains('?')) "&" else "?"}count=$COUNT", MAX_JSON)
                if (r.code == 401) throw Refused(401)
                if (r.code !in 200..299) continue                  // no such hub on this server: the next one
                got = itemsFrom(json(r) as? JSONObject ?: continue, l.serverId, l.user)
                break
            }
            // none answered with a list: keep what there is, and do not ask again for a minute
            val list = got ?: run { hold(l); return }
            if (genOf(l.who) != l.gen) return                       // linked again or taken off while it came
            val items = list.map { (item, pics) -> withArt(l, item, pics) }
            val pics = list.flatMap { it.second.entries }.associate { e -> opaque(l, e.value.first, e.key) to e.value }
            val f = Feed(l.key, items, pics, env.now())
            feeds[l.key] = f
            pics.forEach { (id, pk) -> art[id] = ArtRef(l.who, l.key, pk.first, pk.second) }
            offline.remove(l.who)
            saveDisk(l, f)
        } catch (e: Offline) {
            offline[l.who] = true
            hold(l)
            warn("plex: server not reachable for a linked person; keeping the last list")
        } catch (e: Refused) {
            if (genOf(l.who) != l.gen) return
            relink(l.who)
        }
    }

    /** The last list (or none) kept as it is, as if just read, so the home does not wait for the server again for a minute. */
    private fun hold(l: Linked) {
        if (genOf(l.who) != l.gen) return
        val f = feeds[l.key]
        feeds[l.key] = Feed(l.key, f?.items ?: emptyList(), f?.pics ?: emptyMap(), env.now())
    }

    /** The server refused the token: the link needs doing again. The token and the person's cards go now. */
    private fun relink(who: String) {
        warn("plex: the server refused a person's token; asking to link again")
        bump(who)
        runCatching { env.secrets().put(env.link(who)?.optString("credential_ref")?.ifEmpty { null } ?: credentialRef(who), null) }
        env.link(who)?.let { env.setLink(who, it.put("status", "relink")) }
        forgetCache(who)
        runCatching { env.refreshHome() }
    }

    private fun opaque(l: Linked, path: String, kind: String) = sha("${salt()}|${l.key}|$kind|$path").take(32)

    private fun withArt(l: Linked, item: JSONObject, pics: Map<String, Pair<String, String>>): JSONObject {
        for (kind in PICTURES.keys) {
            val path = pics[kind]?.first
            item.put(kind, if (path != null) "http://tvos.invalid/plex/" + opaque(l, path, kind) else JSONObject.NULL)
        }
        env.app()?.let { item.put("app", it) }
        return item
    }

    /**
     * The cards in one hub answer, in the server's order with the newest play first: films and episodes only, one
     * card per item. Each comes with the server's own picture paths (kind to (path, kind)), which never go to the page.
     */
    fun itemsFrom(j: JSONObject, machineId: String, user: String): List<Pair<JSONObject, Map<String, Pair<String, String>>>> {
        val c = j.optJSONObject("MediaContainer") ?: return emptyList()
        val rows = ArrayList<JSONObject>()
        c.optJSONArray("Hub")?.let { hubs ->
            for (i in 0 until hubs.length()) hubs.optJSONObject(i)?.optJSONArray("Metadata")?.let { m -> for (k in 0 until m.length()) m.optJSONObject(k)?.let(rows::add) } }
        c.optJSONArray("Metadata")?.let { m -> for (k in 0 until m.length()) m.optJSONObject(k)?.let(rows::add) }
        val seen = HashSet<String>()
        val out = ArrayList<Pair<Long, Pair<JSONObject, Map<String, Pair<String, String>>>>>()
        for (m in rows) {
            val it = item(m, machineId, user) ?: continue
            if (!seen.add(it.first.optString("id"))) continue
            out += (intOf(m, "lastViewedAt") ?: 0L) to it
        }
        // stable: two with no time keep the server's order
        return out.sortedByDescending { it.first }.map { it.second }
    }

    /** One hub item as a card (contract C2), or null when it is not a film or an episode. */
    fun item(m: JSONObject, machineId: String, user: String): Pair<JSONObject, Map<String, Pair<String, String>>>? {
        val type = m.optString("type")
        if (type !in KINDS) return null
        val rk = strOf(m, "ratingKey")?.takeIf { RATING_KEY.matches(it) } ?: return null
        val episode = type == "episode"
        val title = ((if (episode) strOf(m, "grandparentTitle") else null) ?: strOf(m, "title"))?.take(200) ?: return null
        val offset = intOf(m, "viewOffset")?.takeIf { it > 0 }
        val duration = intOf(m, "duration")?.takeIf { it > 0 }
        val progress = if (offset != null && duration != null) Math.round((offset.toDouble() / duration).coerceIn(0.0, 1.0) * 1000) / 1000.0 else null
        val remaining = duration?.let { (it - (offset ?: 0L)).coerceAtLeast(0L) }
        val pics = HashMap<String, Pair<String, String>>()
        ((if (episode) strOf(m, "grandparentThumb") else null) ?: strOf(m, "thumb"))?.takeIf { it.startsWith("/") }?.let { pics["poster"] = it to "poster" }
        ((if (episode) strOf(m, "grandparentArt") else null) ?: strOf(m, "art"))?.takeIf { it.startsWith("/") }?.let { pics["backdrop"] = it to "backdrop" }
        val viewed = intOf(m, "lastViewedAt")
        val o = JSONObject()
            .put("id", "$ID_PREFIX$machineId:$rk")
            .put("source", "plex")
            .put("plex_user", user)
            .put("kind", if (offset != null) "continue" else "next")
            .put("media_type", type)
            .put("title", title)
            .put("episode_title", if (episode) strOf(m, "title")?.take(200) ?: JSONObject.NULL else JSONObject.NULL)
            .put("season", if (episode) intOf(m, "parentIndex") ?: JSONObject.NULL else JSONObject.NULL)
            .put("episode", if (episode) intOf(m, "index") ?: JSONObject.NULL else JSONObject.NULL)
            .put("year", if (!episode) intOf(m, "year") ?: JSONObject.NULL else JSONObject.NULL)
            .put("progress", progress ?: JSONObject.NULL)
            .put("remaining_ms", remaining ?: JSONObject.NULL)
            .put("duration_ms", duration ?: JSONObject.NULL)
            .put("service", "plex")
            .put("last_played", viewed?.let { iso(it) } ?: JSONObject.NULL)
            .put("capability", JSONObject().put("native_launch", true).put("item_deeplink", false).put("verified_handoff", false))
        return o to pics
    }

    // ------------------------------------------------------------------ the list on disk (for a cold start with Plex away)

    private fun saveDisk(l: Linked, f: Feed) = runCatching {
        val d = dirOf(l.who).apply { mkdirs() }
        val pics = JSONObject(); f.pics.forEach { (id, pk) -> pics.put(id, JSONObject().put("path", pk.first).put("kind", pk.second)) }
        val tmp = File(d, "feed.json.part")
        tmp.writeText(JSONObject().put("key", sha("${salt()}|${l.key}")).put("at", f.at).put("items", JSONArray(f.items)).put("pics", pics).toString())
        tmp.renameTo(File(d, "feed.json"))
    }

    private fun loadDisk(l: Linked): Feed? = runCatching {
        val file = File(dirOf(l.who), "feed.json")
        if (!file.isFile) return null
        val j = JSONObject(file.readText())
        if (j.optString("key") != sha("${salt()}|${l.key}")) { file.delete(); return null }   // another server or token: never shown
        val items = j.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
        val pics = HashMap<String, Pair<String, String>>()
        j.optJSONObject("pics")?.let { p -> for (id in p.keys()) p.optJSONObject(id)?.let { pics[id] = it.optString("path") to it.optString("kind") } }
        Feed(l.key, items, pics, j.optLong("at", 0L)).also { f ->
            feeds[l.key] = f
            pics.forEach { (id, pk) -> art[id] = ArtRef(l.who, l.key, pk.first, pk.second) }
        }
    }.getOrNull()

    // ------------------------------------------------------------------ pictures

    /**
     * A card's picture for the home (tvos.invalid/plex/<id>), from the disk cache or the person's server, scaled by
     * the server's transcoder. Only an id a card of a person still linked named; null otherwise.
     */
    fun picture(id: String): Pair<File, String>? {
        if (!Regex("[0-9a-f]{32}").matches(id)) return null
        val ref = art[id] ?: return null
        val l = linked(ref.who)?.takeIf { it.key == ref.key } ?: return null
        val dir = dirOf(ref.who).apply { mkdirs() }
        dir.listFiles { f -> f.name.startsWith("$id.") && !f.name.endsWith(".part") }?.firstOrNull()?.let { f ->
            f.setLastModified(env.now()); return f to mimeOf(f.name)
        }
        val (w, h) = PICTURES[ref.kind] ?: return null
        val path = "/photo/:/transcode?width=$w&height=$h&minSize=1&upscale=1&url=" + URLEncoder.encode(ref.path, "UTF-8")
        val r = try { serverGet(l, path, MAX_ART) } catch (e: Offline) { return null } catch (e: IOException) { return null }
        if (r.code == 401) { relink(ref.who); return null }
        if (r.code !in 200..299 || r.body.isEmpty()) return null
        val type = (r.type ?: "image/jpeg").substringBefore(';').trim().lowercase()
        if (!type.startsWith("image/")) return null
        val ext = when (type) { "image/webp" -> "webp"; "image/png" -> "png"; else -> "jpg" }
        return runCatching {
            val tmp = File.createTempFile("$id.", ".part", dir)
            tmp.writeBytes(r.body)
            val f = File(dir, "$id.$ext")
            if (genOf(ref.who) != l.gen || !tmp.renameTo(f)) { tmp.delete(); return null }
            trim()
            f to mimeOf(f.name)
        }.getOrNull()
    }

    private fun mimeOf(name: String) = when (name.substringAfterLast('.')) { "webp" -> "image/webp"; "png" -> "image/png"; else -> "image/jpeg" }

    /** Keeps all the pictures within [CACHE_FILES] and [CACHE_BYTES], the least recently shown going first. */
    private fun trim() {
        val all = env.cacheDir().listFiles()?.filter { it.isDirectory }?.flatMap { d -> d.listFiles()?.filter { it.isFile && it.name != "feed.json" }.orEmpty() }.orEmpty()
            .sortedByDescending { it.lastModified() }
        var bytes = 0L
        all.forEachIndexed { i, f -> bytes += f.length(); if (i >= CACHE_FILES || bytes > CACHE_BYTES || f.name.endsWith(".part") && env.now() - f.lastModified() > 60_000) f.delete() }
    }

    // ------------------------------------------------------------------ opening a card

    /** POST /api/continue/open for a Plex card: the Plex app opens (no deep link yet, item_deeplink false). */
    fun open(id: String): String {
        if (!id.startsWith(ID_PREFIX)) throw PlexError("not a Plex card", 400)
        return env.launch()
    }
}
