package dev.couchtv.ontv

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Photos from one Immich album as the Night look's backgrounds, in place of the built-in scenes.
 *
 * The page (http://127.0.0.1:5400/tv/) cannot call Immich itself: Immich sends no CORS headers, and the
 * key must not sit in the page. So this app does every Immich call, and the page only sees asset ids and a
 * little about each photo (place, date, camera): it draws http://tvos.invalid/immich/<id>, which HomeActivity
 * answers from [photo] (a disk cache).
 *
 * Which Immich: the household types its address on the phone page (https://, or plain http:// only for a
 * private address at home, with a warning). Nothing about one household's server is built in. A TV set up
 * before that keeps its server: [migrate] saves it as the address the first time this version runs.
 *
 * How the TV signs in follows Immich's own advice for third-party apps (api.immich.app, Authentication): an
 * API key limited to what it needs, sent as x-api-key. Signing in on the phone with email and password makes a
 * short session that only creates that key ("Couch TV", album.read + asset.read + asset.view: it can look at
 * albums and photos, never change, delete, upload or download originals), deletes the key the TV made last
 * time, and is then logged out again. The password is never kept. She can also paste a key she made herself in
 * Immich (Account Settings, API Keys); a key that may do everything is refused when Immich says so.
 *
 * Kept on the TV: the key's secret sealed in [Secrets] (never in plain text); immich_instance, immich_user,
 * immich_album, immich_album_name and immich_key_id in the plain settings. The photo ids are
 * data/immich-photos.json, what is known about each data/immich-meta.json, and the photos hidden on this TV
 * data/immich-hidden.json (a list on the TV only: nothing is ever changed in Immich).
 *
 * When Immich says the key is gone (401) or the album may no longer be read (403, 404), the ids and the cached
 * pictures go at once and the home shows the built-in scenes. Only a failed network keeps the cache.
 *
 * The cache (cacheDir/immich, screen sized previews): its size comes from the TV ([Env.cacheLimit]: a share of the
 * free storage, less on a low memory TV). The photos the home shows next are fetched ahead ([ahead], [warm]), and
 * while the server answers, the cache is filled to most of its size from the album, so the slideshow seldom waits
 * for the server and has photos to show without it. When Immich cannot be reached, the home is handed only the
 * photos already on the TV ([offline]); the server is asked again every few minutes, and the whole album comes
 * back once it answers.
 *
 * Signing in happens on the phone (/immich/?k=<key>, [Phone]), from a QR code in Home settings,
 * Backgrounds: typing an email and password with a TV remote is too hard.
 */
object Immich {
    private const val TAG = "Immich"
    private const val K_INSTANCE = "immich_instance"
    private const val K_VERSION = "immich_version"
    private const val K_TOKEN = "immich_token"          // the secret's name in Secrets (and the old plain copy)
    private const val K_KEY_ID = "immich_key_id"
    private const val K_USER = "immich_user"
    private const val K_ALBUM = "immich_album"
    private const val K_ALBUM_NAME = "immich_album_name"   // the albums' names as the home shows them ("Summer, Winter +1")
    private const val K_ALBUMS = "immich_albums"           // every album chosen, [{id, name}]; immich_album is the first
    private const val K_REFRESHED = "immich_refreshed"
    private const val K_RELINK = "immich_relink"
    private const val K_MIGRATED = "immich_v2"
    private const val PHOTOS = "immich-photos.json"
    private const val META = "immich-meta.json"
    private const val HIDDEN = "immich-hidden.json"
    /** At most this many photos are taken from the albums together (a 20 s scene each is about eleven hours). */
    const val MAX_PHOTOS = 2000
    /** Albums chosen at once. */
    const val MAX_ALBUMS = 20
    private const val PAGE_SIZE = 250
    /** Pictures kept on disk, and how many bytes they may take; the least recently shown go first. */
    const val CACHE_FILES = 300
    const val CACHE_BYTES = 200L * 1024 * 1024
    /** One preview larger than this is not kept (a screen sized preview is about 150 to 400 KB). */
    const val MAX_FILE = 25L * 1024 * 1024
    private const val MAX_HIDDEN = 5000
    private const val REFRESH_MS = 30 * 60_000L
    /** While Immich cannot be reached: asked again this often. */
    private const val OFFLINE_RETRY_MS = 3 * 60_000L
    /** Fetched ahead: this many of the photos the home shows next. */
    const val AHEAD = 24
    /** Filled from the album while the server answers: up to this share of the cache, so what the home shows next always fits. */
    const val FILL_SHARE = 0.8
    /** Between two photos fetched in the background, so a TV that is streaming hardly notices. */
    private const val WARM_PAUSE_MS = 1500L
    /** Everything the TV may do with her account: list albums, find their photos, view a photo's preview. */
    val PERMISSIONS = listOf("album.read", "asset.read", "asset.view")
    const val KEY_NAME = "Couch TV"

    class ImmichError(msg: String, val status: Int = 400) : Exception(msg)

    /** Android's log, never with a key or an address in it; quiet on a computer (the tests). */
    private fun warn(m: String) { runCatching { Log.w(TAG, m) } }

    private val ID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    fun validId(id: String?) = id != null && ID.matches(id)

    // ------------------------------------------------------------------ what Immich.kt stands on

    /** One answer: the status, its content type and the body (closed by [close]). */
    class Resp(val code: Int, val type: String?, val body: InputStream?, private val done: () -> Unit = {}) : java.io.Closeable {
        override fun close() { runCatching { body?.close() }; done() }
    }

    /** The network. A TV uses HttpURLConnection; ImmichTest a fake server. Throws IOException when Immich cannot be reached. */
    interface Http {
        fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): Resp
    }

    /** The TV around Immich.kt: settings, files, the secret store, who is watching, the home. ImmichTest gives its own. */
    interface Env {
        fun str(k: String): String?
        fun putStr(k: String, v: String?)
        fun readJson(name: String): Any?
        fun writeJson(name: String, v: Any)
        fun cacheDir(): File
        fun secrets(): Secrets
        fun who(): String?
        fun isGuest(who: String?): Boolean
        /** The home shows the change (the photos went, a new album came). */
        fun refreshHome()
        fun background(job: () -> Unit)
        /** Whether a fetched file is a picture the TV can draw. */
        fun decodes(f: File, type: String): Boolean
        fun now(): Long
        /** How many pictures the cache may keep, and how many bytes. */
        fun cacheLimit(): Pair<Int, Long> = CACHE_FILES to CACHE_BYTES
        /** Whether photos are fetched before the home asks for them (off in most tests). */
        fun warmAhead(): Boolean = true
        fun pause(ms: Long) {}
    }

    private object UrlHttp : Http {
        override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): Resp {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false   // the key only ever goes to the household's own Immich
                c.connectTimeout = 10_000; c.readTimeout = 30_000
                c.requestMethod = method
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body) } }
                val code = c.responseCode
                val s = if (code in 200..299) c.inputStream else c.errorStream
                return Resp(code, c.contentType, s) { c.disconnect() }
            } catch (e: IOException) { c.disconnect(); throw e }
        }
    }

    private object StoreEnv : Env {
        override fun str(k: String) = Store.str(k)
        override fun putStr(k: String, v: String?) = Store.putStr(k, v)
        override fun readJson(name: String) = Store.readJson(name)
        override fun writeJson(name: String, v: Any) = Store.writeJson(name, v)
        override fun cacheDir() = File(Store.context().cacheDir, "immich").apply { mkdirs() }
        override fun secrets() = Secrets.of(Store.context())
        override fun who() = Now.who
        override fun isGuest(who: String?): Boolean {
            if (who.isNullOrEmpty()) return false
            val p = Store.people()
            return (0 until p.length()).mapNotNull { p.optJSONObject(it) }.any { it.optString("id") == who && it.optBoolean("guest", false) }
        }
        override fun refreshHome() = HomeActivity.refresh()
        override fun background(job: () -> Unit) { Thread { job() }.start() }
        override fun decodes(f: File, type: String): Boolean {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(f.path, o)
            if (o.outWidth > 0 && o.outHeight > 0) return true
            // AVIF is drawn by the WebView but decoded by BitmapFactory only from Android 12: look at its header instead
            if (type == "image/avif") return runCatching { f.inputStream().use { s -> String(ByteArray(12).also { s.read(it) }, Charsets.ISO_8859_1).substring(4) } }
                .getOrNull()?.startsWith("ftypavi") == true
            return false
        }
        override fun now() = System.currentTimeMillis()
        /**
         * A TV with little storage or memory keeps fewer: an eighth of the free storage (counting what the cache
         * holds now), at most 300 MB, or 100 MB on a low memory TV (Android's own flag, or under about 1.7 GB);
         * never under 40 MB unless the storage is nearly full. About 400 KB a preview gives the count.
         */
        override fun cacheLimit(): Pair<Int, Long> {
            val mb = 1024L * 1024L
            val am = Store.context().getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val total = runCatching { android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }.totalMem }.getOrDefault(0L)
            val low = am?.isLowRamDevice == true || (total in 1 until 1_700L * mb)
            val dir = cacheDir()
            val room = dir.usableSpace + (dir.listFiles()?.sumOf { it.length() } ?: 0L)
            val bytes = minOf(if (low) 100L * mb else 300L * mb, room / 8).coerceAtLeast(minOf(40L * mb, room / 2))
            return (bytes / (400L * 1024L)).toInt().coerceIn(60, 600) to bytes
        }
        override fun pause(ms: Long) { runCatching { Thread.sleep(ms) } }
    }

    @Volatile private var env: Env = StoreEnv
    @Volatile private var http: Http = UrlHttp
    @Volatile private var migrated = false

    /** For the tests only: a fake TV and a fake Immich; null puts the TV's own back. */
    fun useForTests(e: Env?, h: Http?) {
        env = e ?: StoreEnv; http = h ?: UrlHttp; migrated = false; refreshing = false; gen = 0
        offlineSince = 0L; warming = false; nextIds = emptyList()
    }

    /** Changes (under [lock]) whenever the key, the server, the album or its photos change, so a refresh that
     *  started before never writes over what came after it. */
    private val lock = Any()
    @Volatile private var gen = 0L

    // ------------------------------------------------------------------ the address and the first run

    /**
     * Once, the first time this version runs: a TV linked before the address could be typed keeps its server,
     * and the key moves out of the plain settings into [Secrets]. If the secret store fails, the plain copy goes
     * all the same and Backgrounds asks to sign in again ("relink"); it never stays in plain text.
     */
    fun migrate() {
        if (migrated) return
        synchronized(lock) {
            if (migrated) return
            if (env.str(K_MIGRATED) != "1") {
                val plain = env.str(K_TOKEN)
                val linked = plain != null || env.str(K_ALBUM) != null || env.secrets().has(K_TOKEN)
                // the one server couch-tv had built in before 0.13.18.2; only for a TV that already used it
                if (env.str(K_INSTANCE) == null && linked) env.putStr(K_INSTANCE, "https://photo.kasperhonore.dk")
                if (plain != null) {
                    try { env.secrets().put(K_TOKEN, plain) } catch (e: Secrets.Unavailable) { env.putStr(K_RELINK, "1") }
                    env.putStr(K_TOKEN, null)
                }
                env.putStr(K_MIGRATED, "1")
            }
            migrated = true
        }
    }

    /**
     * The Immich address as typed on the phone, tidied: https://host[:port][/path], or http:// only for a
     * private address at home (10.x, 172.16 to 31.x, 192.168.x, or an IPv6 fc00::/7 address). Null when it
     * is not one. Pure, for ImmichTest.
     */
    fun cleanInstance(raw: String?): String? {
        var s = raw?.trim() ?: return null
        if (s.isEmpty() || s.length > 300) return null
        s = s.trimEnd('/')
        if (s.endsWith("/api")) s = s.removeSuffix("/api").trimEnd('/')
        val u = runCatching { java.net.URI(s) }.getOrNull() ?: return null
        val scheme = u.scheme?.lowercase() ?: return null
        val host = u.host?.lowercase() ?: return null
        if (scheme != "https" && !(scheme == "http" && privateHost(host))) return null
        if (u.rawUserInfo != null || u.rawQuery != null || u.rawFragment != null) return null
        if (u.port != -1 && u.port !in 1..65535) return null
        val path = u.rawPath ?: ""
        if (path.isNotEmpty() && !Regex("^(/[A-Za-z0-9._~-]+)+$").matches(path)) return null
        return scheme + "://" + host + (if (u.port != -1) ":${u.port}" else "") + path
    }

    /** A private address at home, typed as an IP. Pure, for ImmichTest. */
    fun privateHost(host: String): Boolean {
        val h = host.trim('[', ']').lowercase()
        val m = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").find(h)
        if (m != null) {
            val p = m.groupValues.drop(1).map { it.toInt() }
            if (p.any { it > 255 }) return false
            return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
        }
        return h.contains(':') && Regex("^f[cd][0-9a-f]{0,2}:").containsMatchIn(h)
    }

    fun instance(): String? { migrate(); return env.str(K_INSTANCE) }
    private fun server(): String = instance() ?: throw ImmichError("Type your Immich address first.", 409)

    /** The address the phone page sends. A different server forgets the key, the album and the photos. */
    fun setInstance(raw: String): JSONObject {
        val url = cleanInstance(raw)
            ?: throw ImmichError("Type the address of your Immich, starting with https:// (plain http:// only for an address at home, such as 192.168.1.20).")
        val pong = try {
            http.send("GET", "$url/api/server/ping", mapOf("Accept" to "application/json"), null).use { r ->
                r.code in 200..299 && runCatching { JSONObject(text(r)).optString("res") }.getOrNull() == "pong"
            }
        } catch (e: IOException) { throw ImmichError("Could not reach $url from the TV.", 504) }
        if (!pong) throw ImmichError("That address does not answer like an Immich server.", 502)
        val version = fetchVersion(url)
        synchronized(lock) {
            if (url != env.str(K_INSTANCE)) { forgetAll(); gen++ }
            env.putStr(K_INSTANCE, url)
            env.putStr(K_VERSION, version)
        }
        env.refreshHome()
        return state()
    }

    private fun fetchVersion(url: String): String? = runCatching {
        http.send("GET", "$url/api/server/version", mapOf("Accept" to "application/json"), null).use { r ->
            if (r.code !in 200..299) null else JSONObject(text(r)).let { "${it.optInt("major")}.${it.optInt("minor")}.${it.optInt("patch")}" }
        }
    }.getOrNull()

    /** "1.118.2" as numbers, for comparing; null when unknown. Pure, for ImmichTest. */
    fun versionOf(s: String?): List<Int>? = s?.split('.')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 }

    // ------------------------------------------------------------------ state

    private fun token(): String? {
        migrate()
        val s = env.secrets()
        val t = s.get(K_TOKEN)
        if (t == null && s.broken) env.putStr(K_RELINK, "1")
        return t
    }
    fun signedIn() = token() != null
    fun albumId() = env.str(K_ALBUM)

    /** One album chosen to show. */
    data class Album(val id: String, val name: String)

    /** Every album chosen, in the order chosen. A TV from before several albums has its one album here too. */
    fun chosenAlbums(): List<Album> {
        env.str(K_ALBUMS)?.let { raw ->
            val a = runCatching { JSONArray(raw) }.getOrNull()
            val list = a?.let { (0 until it.length()).mapNotNull { i -> it.optJSONObject(i) } }
                ?.filter { validId(it.optString("id")) }?.map { Album(it.optString("id"), it.optString("name")) }?.distinctBy { it.id }
            if (!list.isNullOrEmpty() && list.first().id == albumId()) return list
        }
        val id = albumId() ?: return emptyList()
        return listOf(Album(id, env.str(K_ALBUM_NAME) ?: ""))
    }
    private fun albumKey(): String? = chosenAlbums().joinToString(",") { it.id }.ifEmpty { null }

    /** How the albums are named on the home: "Summer", "Summer, Winter", "Summer, Winter +2". */
    fun albumsName(list: List<Album>): String {
        val names = list.map { it.name.ifEmpty { "Album" } }
        return if (names.size <= 2) names.joinToString(", ") else names.take(2).joinToString(", ") + " +" + (names.size - 2)
    }

    private fun saveAlbums(list: List<Album>) {
        env.putStr(K_ALBUM, list.firstOrNull()?.id)
        env.putStr(K_ALBUM_NAME, if (list.isEmpty()) null else albumsName(list))
        env.putStr(K_ALBUMS, if (list.isEmpty()) null else JSONArray().apply { list.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } }.toString())
    }

    fun photoIds(): List<String> {
        val a = env.readJson(PHOTOS) as? JSONArray ?: return emptyList()
        return (0 until a.length()).map { a.optString(it) }.filter { validId(it) }
    }

    /** The photos hidden on this TV (POST /api/immich/hide). */
    fun hiddenIds(): Set<String> {
        val a = env.readJson(HIDDEN) as? JSONArray ?: return emptySet()
        return (0 until a.length()).map { a.optString(it) }.filter { validId(it) }.toSet()
    }

    /** The album's photos the home may show: hidden ones left out. */
    fun visibleIds(): List<String> { val h = hiddenIds(); return photoIds().filter { it !in h } }

    /** Changes when the album or its shown photos change: the home page compares it to start again (app.js immichCheck). */
    fun sig(): String {
        val ids = visibleIds()
        val key = albumKey()
        if (key == null || ids.isEmpty()) return ""
        // offline, the home shows only what is on the TV: a different list, so the home starts again on going offline and back
        val off = if (offline()) "|off:" + cachedOf(ids).joinToString(",") else ""
        return (key + ":" + ids.joinToString(",") + off).hashCode().toString()
    }

    // ------------------------------------------------------------------ offline, and the cache

    /** When Immich last could not be reached (0: it answers). Kept in memory: a TV that starts again asks first. */
    @Volatile private var offlineSince = 0L
    fun offline() = offlineSince > 0L
    private fun wentOffline() { if (offlineSince == 0L) offlineSince = env.now() }
    private fun cameBack() {
        if (offlineSince == 0L) return
        offlineSince = 0L
        runCatching { env.refreshHome() }   // the whole album again
    }
    private fun cachedFile(id: String): File? =
        env.cacheDir().listFiles { f -> f.name.startsWith("$id.") && !f.name.endsWith(".part") }?.firstOrNull()
    /** The photos of [ids] that are on the TV, in the same order. */
    fun cachedOf(ids: List<String>): List<String> {
        val have = (env.cacheDir().listFiles { f -> !f.name.endsWith(".part") } ?: emptyArray()).map { it.name.substringBefore('.') }.toHashSet()
        return ids.filter { it in have }
    }
    private fun cacheSize(): Pair<Int, Long> {
        val fs = env.cacheDir().listFiles { f -> !f.name.endsWith(".part") } ?: emptyArray()
        return fs.size to fs.sumOf { it.length() }
    }

    /** What Home settings, Backgrounds and the phone page show. Never the key. */
    fun state(): JSONObject {
        val inst = instance()
        val signed = signedIn()
        return JSONObject()
            .put("server", inst ?: "")
            .put("instance_set", inst != null)
            .put("insecure", inst?.startsWith("http://") == true)
            .put("version", env.str(K_VERSION) ?: "")
            .put("signed_in", signed)
            .put("relink", !signed && env.str(K_RELINK) == "1")
            .put("user", env.str(K_USER) ?: "")
            .put("album", albumId()?.let { JSONObject().put("id", it).put("name", env.str(K_ALBUM_NAME) ?: "") } ?: JSONObject.NULL)
            .put("albums", JSONArray().apply { chosenAlbums().forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } })
            .put("count", visibleIds().size)
            .put("hidden", hiddenIds().size)
            .put("sig", sig())
            .put("refreshed", env.str(K_REFRESHED)?.toLongOrNull() ?: 0L)
            .put("offline", offline())
            .also { o -> val (n, b) = cacheSize(); o.put("cached", n).put("cached_mb", (b + 512L * 1024L) / (1024L * 1024L)).put("cache_mb", env.cacheLimit().second / (1024L * 1024L)) }
            .also { if (offline() && signed && albumId() != null) refreshSoon() }   // the home asks this on coming back: offline, Immich is tried again
    }

    /**
     * The part the home page reads from /tv/config.js: the photo ids and what is known about each (contract C4),
     * only while an album is chosen. Null for a guest profile: a guest gets the built-in scenes.
     */
    fun forPage(): JSONObject? {
        if (env.isGuest(env.who())) return null
        if (!signedIn() || albumId() == null) return null
        refreshSoon()   // in the background: a key taken away shows on the next page load
        var ids = visibleIds()
        if (ids.isEmpty()) return null
        warmSoon()
        // Immich cannot be reached: only the photos on the TV (all of them while none are)
        val off = offline()
        if (off) cachedOf(ids).takeIf { it.isNotEmpty() }?.let { ids = it }
        val all = env.readJson(META) as? JSONObject ?: JSONObject()
        val meta = JSONObject()
        ids.forEach { id -> all.optJSONObject(id)?.let { meta.put(id, it) } }
        return JSONObject().put("album", env.str(K_ALBUM_NAME) ?: "").put("photos", JSONArray(ids)).put("sig", sig()).put("meta", meta)
            .put("offline", off)
    }

    // ------------------------------------------------------------------ Immich calls

    private fun text(r: Resp, cap: Int = 16_000_000): String {
        val s = r.body ?: return ""
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = s.read(buf); if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > cap) throw ImmichError("Immich sent too much.", 502)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** One JSON call to the household's Immich with the TV's key (or a login session). */
    private fun call(method: String, path: String, body: JSONObject? = null, auth: Boolean = true, session: String? = null, key: String? = null): Pair<Int, String> {
        val h = HashMap<String, String>()
        h["Accept"] = "application/json"
        if (session != null) h["Authorization"] = "Bearer $session"
        else if (key != null) h["x-api-key"] = key
        else if (auth) token()?.let { h["x-api-key"] = it }
        if (body != null) h["Content-Type"] = "application/json"
        return http.send(method, server() + path, h, body?.toString()?.toByteArray(Charsets.UTF_8)).use { r -> r.code to text(r) }
    }

    private fun failed(code: Int, text: String): ImmichError {
        val msg = runCatching { JSONObject(text).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
        return when (code) {
            401 -> ImmichError(if (msg != null && msg.contains("credentials", true)) "That email or password is not right." else "Please sign in to Immich again.", 401)
            403 -> ImmichError("Immich did not allow that${msg?.let { ": $it" } ?: ""}", 403)
            404 -> ImmichError("Immich could not find that${msg?.let { ": $it" } ?: ""}", 404)
            else -> ImmichError("Immich answered $code${msg?.let { ": $it" } ?: ""}", 502)
        }
    }

    private fun unreachable(): ImmichError = ImmichError("Could not reach ${instance() ?: "Immich"} from the TV.", 504)

    /**
     * Signs in with her own Immich account, makes the TV's limited API key with that session, deletes the key the
     * TV made last time (when this account made it; another account's key answers 404 and is left), and logs the
     * session out again. Returns her name. The password and the session are never kept.
     */
    fun login(email: String, password: String): String {
        if (email.isBlank() || password.isEmpty()) throw ImmichError("Type your email and password.")
        server()
        val (code, text) = try { call("POST", "/api/auth/login", JSONObject().put("email", email.trim()).put("password", password), auth = false) }
            catch (e: IOException) { throw unreachable() }
        if (code !in 200..299) throw failed(code, text)
        val j = JSONObject(text)
        val session = j.optString("accessToken").takeIf { it.isNotEmpty() } ?: throw ImmichError("Immich sent no session.", 502)
        try {
            val (kc, kt) = try { call("POST", "/api/api-keys", keyRequest(), session = session) } catch (e: IOException) { throw unreachable() }
            if (kc !in 200..299) throw failed(kc, kt)
            val made = JSONObject(kt)
            val secret = made.optString("secret").takeIf { it.isNotEmpty() } ?: throw ImmichError("Immich made no key.", 502)
            val newId = made.optJSONObject("apiKey")?.optString("id")?.takeIf { validId(it) }
            val oldId = env.str(K_KEY_ID)?.takeIf { validId(it) && it != newId }
            keep(secret, j.optString("name").ifEmpty { j.optString("userEmail") }, newId)
            // the key from the last sign in is of no use now: take it out of her API Keys list
            if (oldId != null) runCatching { call("DELETE", "/api/api-keys/$oldId", session = session) }
        } finally {
            runCatching { call("POST", "/api/auth/logout", session = session) }   // the session was only for making the key
        }
        return env.str(K_USER) ?: ""
    }

    /** The body of POST /api/api-keys: the TV's name and its three read-only permissions. Pure, for ImmichTest. */
    fun keyRequest(): JSONObject = JSONObject().put("name", KEY_NAME).put("permissions", JSONArray(PERMISSIONS))

    /**
     * What GET /api/api-keys/me says about a pasted key: null when it is fine, else why it is refused. A key that
     * may do everything ("all") is refused, and so is one missing a permission the TV needs. Pure, for ImmichTest.
     */
    fun keyProblem(me: JSONObject): String? {
        val a = me.optJSONArray("permissions") ?: return null
        val perms = (0 until a.length()).map { a.optString(it) }.toSet()
        if ("all" in perms) return "That key may do everything in your Immich. Make a new one with only album.read, asset.read and asset.view."
        val missing = PERMISSIONS.filter { it !in perms }
        if (missing.isNotEmpty()) return "That key is missing ${missing.joinToString(", ")}. Give it album.read, asset.read and asset.view."
        return null
    }

    /**
     * An API key she made herself in Immich and pasted on the phone page. Its permissions are read with
     * GET /api/api-keys/me where Immich allows that (an all-permission key is refused); then it is checked by
     * listing her albums (it needs album.read, asset.read and asset.view; the phone page says so).
     */
    fun useKey(secret: String) {
        val key = secret.trim()
        if (!Regex("^[A-Za-z0-9_-]{20,200}$").matches(key)) throw ImmichError("That does not look like an Immich API key.")
        server()
        val (mc, mt) = try { call("GET", "/api/api-keys/me", key = key) } catch (e: IOException) { throw unreachable() }
        if (mc == 401) throw ImmichError("Immich does not know that key.", 401)
        if (mc in 200..299) runCatching { JSONObject(mt) }.getOrNull()?.let { keyProblem(it) }?.let { throw ImmichError(it, 403) }
        // an older Immich, or one that will not let a limited key read itself (403/404): the album list decides
        val (code, _) = try { call("GET", "/api/albums", key = key) } catch (e: IOException) { throw unreachable() }
        if (code == 401) throw ImmichError("Immich does not know that key.", 401)
        if (code == 403) throw ImmichError("That key may not read albums. Give it album.read, asset.read and asset.view.", 403)
        if (code !in 200..299) throw ImmichError("Immich answered $code", 502)
        keep(key, "API key", null)
    }

    private fun keep(secret: String, name: String, keyId: String?) {
        synchronized(lock) {
            try { env.secrets().put(K_TOKEN, secret) } catch (e: Secrets.Unavailable) { throw ImmichError(e.message ?: "This TV could not keep the key safely.", 500) }
            env.putStr(K_RELINK, null)
            env.putStr(K_USER, name)
            if (keyId != null) env.putStr(K_KEY_ID, keyId)   // a pasted key keeps the id, so the next email sign in still deletes the old one
            // maybe a different account: the old album is not this one's
            dropAlbum()
            gen++
        }
    }

    /** Her albums (her own and the ones shared with her), newest change first: [{id, name, count, cover}]. */
    fun albums(): JSONArray {
        if (!signedIn()) throw ImmichError("Please sign in to Immich first.", 401)
        val g = gen
        val (code, text) = try { call("GET", "/api/albums") } catch (e: IOException) { throw unreachable() }
        if (code == 401) revoked(401, g)
        if (code !in 200..299) throw failed(code, text)
        return albumList(JSONArray(text))
    }

    /** Immich's album list cut down to what the phone page needs. Pure, for ImmichTest. */
    fun albumList(raw: JSONArray): JSONArray {
        val items = (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }.filter { validId(it.optString("id")) }
            .sortedByDescending { it.optString("lastModifiedAssetTimestamp", it.optString("updatedAt")) }
        val out = JSONArray()
        items.forEach { a ->
            out.put(JSONObject().put("id", a.optString("id")).put("name", a.optString("albumName").ifEmpty { "Untitled" }.take(80))
                .put("count", a.optInt("assetCount", 0)).put("shared", a.optBoolean("shared", false)))
        }
        return out
    }

    /** Chooses the album and reads its photos at once, so the home can show them straight away. */
    fun choose(id: String): JSONObject = choose(listOf(id))

    /** Chooses one or more albums (their photos take turns) and reads their photos at once. */
    fun choose(ids: List<String>): JSONObject {
        val want = ids.filter { validId(it) }.distinct().take(MAX_ALBUMS)
        if (want.isEmpty()) throw ImmichError("That is not an album.")
        val l = albums()
        val names = (0 until l.length()).map { l.getJSONObject(it) }.associate { it.optString("id") to it.optString("name") }
        val list = want.map { Album(it, names[it] ?: throw ImmichError("That album is not in your Immich.", 404)) }
        val g = gen
        val (photos, meta) = try { photosOfAll(list) } catch (e: IOException) { throw unreachable() }
            catch (e: Refused) { if (e.code == 401) revoked(401, g); throw failed(e.code, e.text) }
        synchronized(lock) {
            saveAlbums(list)
            env.writeJson(PHOTOS, JSONArray(photos)); env.writeJson(META, meta)
            env.putStr(K_REFRESHED, env.now().toString())
            gen++
        }
        return state()
    }

    /** The search body for one page. withExif only where Immich has it (1.106 and newer, or unknown). Pure, for ImmichTest. */
    fun searchBody(album: String, page: Int, version: String?): JSONObject {
        val b = JSONObject().put("albumIds", JSONArray().put(album)).put("type", "IMAGE").put("size", PAGE_SIZE).put("page", page)
        val v = versionOf(version)
        if (v == null || compareVersions(v, listOf(1, 106, 0)) >= 0) b.put("withExif", true)
        return b
    }

    private fun compareVersions(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until 3) if (a[i] != b[i]) return a[i].compareTo(b[i])
        return 0
    }

    /** Thrown by [photosOf] when Immich said no (not a network failure). */
    private class Refused(val code: Int, val text: String, val album: String? = null) : Exception("Immich answered $code")

    /** The album's photos (no videos), up to [MAX_PHOTOS], and what is known about each, via search, every page. */
    /** Every chosen album's photos together (a photo in two albums once), each album's share of [MAX_PHOTOS]. */
    private fun photosOfAll(list: List<Album>): Pair<List<String>, JSONObject> {
        val cap = if (list.size <= 1) MAX_PHOTOS else maxOf(MAX_PHOTOS / list.size, 100)
        val out = LinkedHashSet<String>()
        val meta = JSONObject()
        for (a in list) {
            val (ids, m) = try { photosOf(a.id, a.name, cap) } catch (e: Refused) { throw Refused(e.code, e.text, a.id) }
            ids.forEach { if (out.size < MAX_PHOTOS && out.add(it)) m.optJSONObject(it)?.let { x -> meta.put(it, x) } }
        }
        return out.toList() to meta
    }

    private fun photosOf(album: String, albumName: String, cap: Int = MAX_PHOTOS): Pair<List<String>, JSONObject> {
        if (env.str(K_VERSION) == null) instance()?.let { fetchVersion(it) }?.let { env.putStr(K_VERSION, it) }
        val version = env.str(K_VERSION)
        val users = albumPeople(album)
        val out = LinkedHashSet<String>()
        val meta = JSONObject()
        var page = 1
        val maxPages = cap / PAGE_SIZE + 4   // a few more, for pages of videos left out
        while (out.size < cap && page <= maxPages) {
            val (code, text) = call("POST", "/api/search/metadata", searchBody(album, page, version))
            if (code !in 200..299) throw Refused(code, text)
            val j = JSONObject(text)
            val (ids, next) = searchPage(j)
            val m = searchMeta(j, albumName, users)
            ids.forEach { if (out.size < cap && out.add(it)) m[it]?.let { x -> meta.put(it, x) } }
            if (next == null || next <= page) break
            page = next
        }
        return out.toList() to meta
    }

    /** One page of /api/search/metadata: the image ids and the next page, if any. Pure, for ImmichTest. */
    fun searchPage(j: JSONObject): Pair<List<String>, Int?> {
        val a = j.optJSONObject("assets") ?: return emptyList<String>() to null
        val ids = items(a).map { it.optString("id") }
        val next = if (a.isNull("nextPage")) null else a.optString("nextPage").toIntOrNull()
        return ids to next
    }

    private fun items(a: JSONObject): List<JSONObject> {
        val items = a.optJSONArray("items") ?: JSONArray()
        return (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .filter { it.optString("type", "IMAGE") == "IMAGE" && !it.optBoolean("isTrashed", false) }
            .filter { it.optString("visibility", "timeline") !in setOf("hidden", "locked") }
            .filter { validId(it.optString("id")) }
    }

    /** What the page may know about each photo on one search page (contract C4). Pure, for ImmichTest. */
    fun searchMeta(j: JSONObject, albumName: String?, users: Map<String, String> = emptyMap()): Map<String, JSONObject> {
        val a = j.optJSONObject("assets") ?: return emptyMap()
        return items(a).associate { it.optString("id") to metaOf(it, albumName, users) }
    }

    /**
     * The people of an album by their Immich user id: its owner and the ones it is shared with (GET /api/albums/<id>,
     * which album.read allows), so a photo can say who added it (its ownerId). Names only. Nothing when Immich does
     * not say: the photos still come, without the name.
     */
    private fun albumPeople(album: String): Map<String, String> = try {
        val (code, text) = call("GET", "/api/albums/$album?withoutAssets=true")
        if (code in 200..299) albumUsers(JSONObject(text)) else emptyMap()
    } catch (e: Exception) { emptyMap() }

    /** An album's owner and shared users as id to name (albumUsers on Immich 1.105 and newer, sharedUsers before). Pure, for ImmichTest. */
    fun albumUsers(album: JSONObject): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun add(u: JSONObject?) {
            val id = u?.optString("id")?.takeIf { it.isNotEmpty() } ?: return
            val name = u.optString("name").trim().ifEmpty { u.optString("email").substringBefore('@').trim() }.take(60)
            if (name.isNotEmpty()) out.putIfAbsent(id, name)
        }
        add(album.optJSONObject("owner"))
        album.optJSONArray("albumUsers")?.let { a -> for (i in 0 until a.length()) add(a.optJSONObject(i)?.optJSONObject("user")) }
        album.optJSONArray("sharedUsers")?.let { a -> for (i in 0 until a.length()) add(a.optJSONObject(i)) }
        return out
    }

    /**
     * One asset's place, date and camera from its EXIF, with every missing part left out: city, state, country,
     * date (dateTimeOriginal, else the file's date), tz, w and h as the photo is shown (turned by orientation 5 to 8),
     * orientation, make, model, lens, the album's name and who added it ("by": the name of the asset's owner, from
     * [users]). Never the GPS position. Pure, for ImmichTest.
     */
    fun metaOf(asset: JSONObject, albumName: String?, users: Map<String, String> = emptyMap()): JSONObject {
        val ex = asset.optJSONObject("exifInfo")
        val o = JSONObject()
        fun s(src: JSONObject?, k: String): String? = src?.takeIf { it.has(k) && !it.isNull(k) }?.optString(k)?.trim()?.takeIf { it.isNotEmpty() }?.take(80)
        fun n(src: JSONObject?, k: String): Int? = src?.takeIf { it.has(k) && !it.isNull(k) }?.optString(k)?.trim()?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
        s(ex, "city")?.let { o.put("city", it) }
        s(ex, "state")?.let { o.put("state", it) }
        s(ex, "country")?.let { o.put("country", it) }
        (s(ex, "dateTimeOriginal") ?: s(asset, "fileCreatedAt"))?.let { o.put("date", it) }
        s(ex, "timeZone")?.let { o.put("tz", it) }
        val orient = n(ex, "orientation")
        var w = n(ex, "exifImageWidth"); var h = n(ex, "exifImageHeight")
        if (w != null && h != null && orient != null && orient in 5..8) { val t = w; w = h; h = t }
        if (w == null || h == null) { w = n(asset, "width"); h = n(asset, "height") }
        if (w != null && h != null) { o.put("w", w); o.put("h", h) }
        orient?.let { o.put("orientation", it) }
        s(ex, "make")?.let { o.put("make", it) }
        s(ex, "model")?.let { o.put("model", it) }
        s(ex, "lensModel")?.let { o.put("lens", it) }
        albumName?.trim()?.takeIf { it.isNotEmpty() }?.let { o.put("album", it.take(80)) }
        (users[asset.optString("ownerId")] ?: asset.optJSONObject("owner")?.optString("name")?.trim()?.takeIf { it.isNotEmpty() })
            ?.let { o.put("by", it.take(60)) }
        return o
    }

    @Volatile private var refreshing = false
    /** New photos in the album show up by themselves: read the list again every 30 minutes, in the background. */
    fun refreshSoon(force: Boolean = false) {
        val key = albumKey() ?: return
        if (!signedIn() || refreshing) return
        val last = env.str(K_REFRESHED)?.toLongOrNull() ?: 0L
        if (!force && env.now() - last < (if (offline()) OFFLINE_RETRY_MS else REFRESH_MS)) return
        refreshing = true
        val g = gen
        val list = chosenAlbums()
        env.background {
            try {
                val before = photoIds()
                val (ids, meta) = photosOfAll(list)
                var changed = false
                synchronized(lock) {
                    // a new album, key or server while this ran: what it read belongs to the old one
                    if (gen == g && albumKey() == key) {
                        env.writeJson(PHOTOS, JSONArray(ids)); env.writeJson(META, meta)
                        env.putStr(K_REFRESHED, env.now().toString())
                        if (ids != before) { gen++; changed = true }
                    }
                }
                val back = offline()
                if (back) cameBack() else if (changed) env.refreshHome()
                warmSoon()
            } catch (e: Refused) {
                handleRefused(e.code, e.album ?: list.first().id, g)
            } catch (e: Exception) {
                // the network: keep what is cached, try again in a few minutes, not on every page load; the home shows what is on the TV
                warn("refresh: ${e.javaClass.simpleName}")
                if (e is IOException || e.cause is IOException) { val was = offline(); wentOffline(); if (!was) runCatching { env.refreshHome() } }
                synchronized(lock) { if (gen == g) env.putStr(K_REFRESHED, env.now().toString()) }
            } finally { refreshing = false }
        }
    }

    /**
     * Immich said no to the search. 401: the key is gone. Otherwise the album itself decides: when Immich no
     * longer lets the key read it (401, 403, 404, 400 "no access"), the photos go; when it still can, the search
     * itself was refused (a newer Immich, say) and the cache stays until the next try.
     */
    private fun handleRefused(code: Int, album: String, g: Long) {
        if (code == 401) { revoked(401, g); return }
        val probe = try { call("GET", "/api/albums/$album?withoutAssets=true").first } catch (e: Exception) { -1 }
        when {
            probe == 401 -> revoked(401, g)
            probe in setOf(400, 403, 404) -> if (chosenAlbums().size > 1) dropAlbums(setOf(album), g) else revoked(probe, g)
            else -> synchronized(lock) { if (gen == g) env.putStr(K_REFRESHED, env.now().toString()) }
        }
    }

    /**
     * Some of several albums may no longer be read: those go, the others stay, and their photos are read again on the
     * home's next look (the photos of the gone ones are left out then). All of them gone is [revoked].
     */
    private fun dropAlbums(gone: Set<String>, g: Long) {
        val left = chosenAlbums().filter { it.id !in gone }
        if (left.isEmpty()) { revoked(404, g); return }
        synchronized(lock) {
            if (gen != g) return
            saveAlbums(left)
            env.putStr(K_REFRESHED, "0")
            gen++
        }
        env.refreshHome()
    }

    /**
     * The key or the album was taken away in Immich: the ids, what is known about them and the cached pictures
     * go now, and the home shows the built-in scenes. 401 forgets the key too. Nothing happens when the key,
     * album or server changed since [g] (that answer was about the old one).
     */
    private fun revoked(code: Int, g: Long) {
        synchronized(lock) {
            if (gen != g) return
            if (code == 401) forgetKey()
            dropAlbum()
            gen++
        }
        env.refreshHome()
    }

    private fun forgetKey() {
        runCatching { env.secrets().put(K_TOKEN, null) }
        env.putStr(K_USER, null); env.putStr(K_KEY_ID, null)
    }

    private fun dropAlbum() {
        saveAlbums(emptyList()); env.putStr(K_REFRESHED, null)
        env.writeJson(PHOTOS, JSONArray()); env.writeJson(META, JSONObject())
        env.cacheDir().listFiles()?.forEach { it.delete() }
    }

    private fun forgetAll() { forgetKey(); dropAlbum(); env.putStr(K_VERSION, null); env.putStr(K_RELINK, null) }

    /**
     * Back to the built-in scenes: forgets the key, the album and the cached photos. The key itself stays listed
     * in Immich (it has no permission to delete itself, on purpose); the TV can no longer use it, and she can
     * delete it there, Account Settings, API Keys, "Couch TV". Signing in with email again deletes it too.
     * The address stays, so signing in again is quick. The key's id is kept for that.
     */
    fun signOut() {
        synchronized(lock) {
            val keyId = env.str(K_KEY_ID)
            forgetKey(); dropAlbum(); env.putStr(K_RELINK, null)
            env.putStr(K_KEY_ID, keyId)
            gen++
        }
    }

    /** Hides one photo on this TV only (the ⓘ panel's Hide): Immich itself is never changed. */
    fun hide(id: String) {
        if (!validId(id)) throw ImmichError("That is not a photo.")
        synchronized(lock) {
            val a = env.readJson(HIDDEN) as? JSONArray ?: JSONArray()
            val list = (0 until a.length()).map { a.optString(it) }.filter { validId(it) && it != id }.toMutableList()
            list.add(id)
            env.writeJson(HIDDEN, JSONArray(list.takeLast(MAX_HIDDEN)))
            env.cacheDir().listFiles { f -> f.name.startsWith("$id.") }?.forEach { it.delete() }
        }
    }

    // ------------------------------------------------------------------ pictures

    /** One photo as a screen sized preview, from the disk cache or fetched once. Null when it cannot be had. */
    fun photo(id: String): Pair<File, String>? {
        if (!validId(id)) return null
        // only this album's shown photos, and only while signed in: never any asset by id, never a cached one after a sign out
        if (!signedIn() || id !in visibleIds()) return null
        cachedFile(id)?.let { f ->
            f.setLastModified(env.now())
            return f to mimeOf(f.name)
        }
        if (offline()) return null   // not on the TV, and Immich cannot be reached: the home is handed only what is here
        return fetch(id, refusals = true)
    }

    /**
     * One preview fetched into the cache. [refusals]: a refusal from Immich is acted on ([photoRefused]: the key or the
     * album may be gone); fetching ahead never does that, it only leaves the photo out.
     */
    private fun fetch(id: String, refusals: Boolean): Pair<File, String>? {
        val dir = env.cacheDir()
        val g = gen
        albumId() ?: return null
        val key = token() ?: return null
        val r = try {
            http.send("GET", server() + "/api/assets/$id/thumbnail?size=preview", mapOf("x-api-key" to key), null)
        } catch (e: Exception) {
            warn("photo: ${e.javaClass.simpleName}")
            if (e is IOException) { val was = offline(); wentOffline(); if (!was) runCatching { env.refreshHome() } }
            return null
        }
        r.use {
            if (r.code !in 200..299) { if (refusals) photoRefused(r.code, id, g); return null }
            cameBack()
            val type = (r.type ?: "image/jpeg").substringBefore(';').trim().lowercase()
            val ext = when (type) { "image/webp" -> "webp"; "image/png" -> "png"; "image/avif" -> "avif"; else -> "jpg" }
            // its own file for this one fetch: two fetches of the same photo never write into each other
            val tmp = File.createTempFile("$id.", ".part", dir)
            try {
                val ok = r.body?.let { copyCapped(it, tmp, MAX_FILE) } == true
                if (!ok || !env.decodes(tmp, type)) { tmp.delete(); return null }
                synchronized(lock) {
                    if (gen != g) { tmp.delete(); return null }   // signed out or a new album while it came
                    val f = File(dir, "$id.$ext")
                    if (!tmp.renameTo(f)) { tmp.delete(); return if (f.isFile) f to mimeOf(f.name) else null }
                    trim(dir)
                    return f to mimeOf(f.name)
                }
            } catch (e: Exception) {
                tmp.delete(); warn("photo: ${e.javaClass.simpleName}"); return null
            }
        }
    }

    // ------------------------------------------------------------------ fetching ahead

    /** The photos the home shows next, in its order (POST /api/immich/ahead). */
    @Volatile private var nextIds: List<String> = emptyList()
    @Volatile private var warming = false

    /** The home says what it shows next; those are fetched now, then the cache is filled from the album. */
    fun ahead(ids: List<String>) {
        nextIds = ids.filter { validId(it) }.distinct().take(AHEAD * 4)
        warmSoon()
    }

    fun warmSoon() {
        if (warming || offline() || !env.warmAhead() || !signedIn() || albumId() == null) return
        warming = true
        env.background { try { warm() } catch (e: Exception) { warn("warm: ${e.javaClass.simpleName}") } finally { warming = false } }
    }

    /** One photo at a time, a pause between: first what the home shows next, then the album from there until the cache is mostly full. */
    private fun warm() {
        val g = gen
        val shown = visibleIds()
        if (shown.isEmpty()) return
        val set = shown.toHashSet()
        val next = nextIds.filter { it in set }.take(AHEAD)
        for (id in next) {
            if (gen != g || offline() || !signedIn()) return
            if (cachedFile(id) == null) { fetch(id, refusals = false); env.pause(WARM_PAUSE_MS) }
        }
        val (maxFiles, maxBytes) = env.cacheLimit()
        val from = (next.lastOrNull()?.let { shown.indexOf(it) } ?: -1) + 1
        for (id in shown.drop(from) + shown.take(from)) {
            if (gen != g || offline() || !signedIn()) return
            val (n, b) = cacheSize()
            if (n >= (maxFiles * FILL_SHARE).toInt() || b >= (maxBytes * FILL_SHARE).toLong()) return
            if (cachedFile(id) == null) { fetch(id, refusals = false); env.pause(WARM_PAUSE_MS) }
        }
    }

    /** One preview refused. 401: the key is gone. Else the albums decide: still readable, only this photo went. */
    private fun photoRefused(code: Int, id: String, g: Long) {
        if (code >= 500) return
        if (code == 401) { revoked(401, g); return }
        val probes = chosenAlbums().map { a -> a.id to (try { call("GET", "/api/albums/${a.id}?withoutAssets=true").first } catch (e: Exception) { return }) }
        if (probes.isEmpty()) return
        val gone = probes.filter { it.second in setOf(400, 403, 404) }.map { it.first }.toSet()
        when {
            probes.any { it.second == 401 } -> revoked(401, g)
            gone.size == probes.size -> revoked(probes.first().second, g)
            gone.isNotEmpty() -> dropAlbums(gone, g)
            probes.all { it.second in 200..299 } && code in setOf(400, 403, 404) -> synchronized(lock) {
                if (gen != g) return
                env.writeJson(PHOTOS, JSONArray(photoIds().filter { it != id }))
                (env.readJson(META) as? JSONObject)?.let { m -> m.remove(id); env.writeJson(META, m) }
                gen++
            }
        }
    }

    private fun copyCapped(inp: InputStream, to: File, cap: Long): Boolean {
        var n = 0L
        to.outputStream().use { out ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val r = inp.read(buf); if (r < 0) break
                n += r
                if (n > cap) return false
                out.write(buf, 0, r)
            }
        }
        return n > 0
    }

    private fun mimeOf(name: String) = when (name.substringAfterLast('.')) {
        "webp" -> "image/webp"; "png" -> "image/png"; "avif" -> "image/avif"; else -> "image/jpeg"
    }

    /** Keeps the cache within its size ([Env.cacheLimit]); the least recently shown go first. Old part files go too. */
    fun trim(dir: File, maxFiles: Int = env.cacheLimit().first, maxBytes: Long = env.cacheLimit().second) {
        val now = env.now()
        dir.listFiles { f -> f.name.endsWith(".part") && now - f.lastModified() > 10 * 60_000L }?.forEach { it.delete() }
        val files = (dir.listFiles { f -> !f.name.endsWith(".part") } ?: return).sortedByDescending { it.lastModified() }
        var bytes = 0L
        files.forEachIndexed { i, f ->
            bytes += f.length()
            if (i >= maxFiles || bytes > maxBytes) f.delete()
        }
    }

    // ------------------------------------------------------------------ the phone page

    /**
     * /immich/?k=<key>: the phone page from the QR code. Like the Home Assistant page (HaPhone), it is open
     * to the home network but every call needs the key, which lives 30 minutes and is made new each time
     * Home settings asks for a code. The page itself is on-tv/web/immich.html.
     */
    object Phone {
        private const val LIFE_MS = 30 * 60_000L
        private class Session(val key: String, val until: Long)
        @Volatile private var session: Session? = null

        fun start(ip: String?, port: Int): JSONObject {
            val s = session?.takeIf { it.until - System.currentTimeMillis() > 5 * 60_000L }
                ?: Session(randomKey(), System.currentTimeMillis() + LIFE_MS).also { session = it }
            return JSONObject().put("url", if (ip == null) "" else "http://$ip:$port/immich/?k=${s.key}").put("until", s.until)
        }
        fun stop() { session = null }

        fun live(k: String?): Boolean {
            val s = session ?: return false
            if (System.currentTimeMillis() > s.until) { session = null; return false }
            return k != null && MessageDigest.isEqual(k.toByteArray(), s.key.toByteArray())
        }

        private fun randomKey(): String {
            val b = ByteArray(16); SecureRandom().nextBytes(b)
            return b.joinToString("") { "%02x".format(it) }
        }

        /** Only an address typed as an IP or a .local name (a page on another site naming this TV gets nothing). */
        fun hostOk(host: String?): Boolean {
            val h = (host ?: return false).substringBeforeLast(':').trim('[', ']').lowercase()
            return Regex("^[0-9.]+$").matches(h) || h.contains(':') || h.endsWith(".local") || h == "localhost"
        }
    }
}
