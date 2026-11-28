package dev.couchtv.ontv

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Photos from one Immich album as the Night look's backgrounds, in place of the built-in scenes.
 *
 * The page (http://127.0.0.1:5400/tv/) cannot call Immich itself: Immich sends no CORS headers, and the
 * login must not sit in the page. So this app does every Immich call, and the page only sees asset ids:
 * it draws http://tvos.invalid/immich/<id>, which HomeActivity answers from [photo] (a disk cache).
 *
 * How the TV signs in follows Immich's own advice for third-party apps (api.immich.app, Authentication): an
 * API key limited to what it needs, sent as x-api-key. Signing in on the phone with email and password makes a
 * short session that only creates that key ("Couch TV", album.read + asset.read + asset.view: it can look at
 * albums and photos, never change, delete, upload or download originals) and is then logged out again. The
 * password is never kept. She can also paste a key she made herself in Immich (Account Settings, API Keys).
 * The key is listed there, so she can take the TV's access away at any time.
 *
 * Kept on the TV (SharedPreferences, never in home-settings.json, which goes to the page and the phone):
 * immich_token (the API key's secret), immich_user, immich_album, immich_album_name.
 * The list of photo ids is data/immich-photos.json.
 *
 * Signing in happens on the phone (/immich/?k=<key>, [Phone]), from a QR code in Home settings,
 * Backgrounds: typing an email and password with a TV remote is too hard.
 */
object Immich {
    private const val TAG = "Immich"
    /** This household's own server. Built in on purpose (one family's build); a general version would ask. */
    const val SERVER = "https://photo.kasperhonore.dk"
    private const val K_TOKEN = "immich_token"
    private const val K_USER = "immich_user"
    private const val K_ALBUM = "immich_album"
    private const val K_ALBUM_NAME = "immich_album_name"
    private const val K_REFRESHED = "immich_refreshed"
    private const val PHOTOS = "immich-photos.json"
    /** At most this many photos are taken from an album (a 20 s scene each is almost three hours). */
    const val MAX_PHOTOS = 500
    /** Pictures kept on disk; the oldest are dropped past this. A preview is about 150 to 400 KB. */
    private const val CACHE_FILES = 300
    private const val REFRESH_MS = 30 * 60_000L
    /** Everything the TV may do with her account: list albums, find their photos, view a photo's preview. */
    val PERMISSIONS = listOf("album.read", "asset.read", "asset.view")
    const val KEY_NAME = "Couch TV"

    class ImmichError(msg: String, val status: Int = 400) : Exception(msg)

    private val ID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    fun validId(id: String?) = id != null && ID.matches(id)

    // ------------------------------------------------------------------ state

    private fun token() = Store.str(K_TOKEN)
    fun signedIn() = token() != null
    fun albumId() = Store.str(K_ALBUM)

    fun photoIds(): List<String> {
        val a = Store.readJson(PHOTOS) as? JSONArray ?: return emptyList()
        return (0 until a.length()).map { a.optString(it) }.filter { validId(it) }
    }

    /** Changes when the album or its photos change: the home page compares it to start again (app.js immichCheck). */
    fun sig(): String = if (albumId() == null || photoIds().isEmpty()) "" else (albumId() + ":" + photoIds().joinToString(",")).hashCode().toString()

    /** What Home settings, Backgrounds and the phone page show. Never the token. */
    fun state(): JSONObject = JSONObject()
        .put("server", SERVER)
        .put("signed_in", signedIn())
        .put("user", Store.str(K_USER) ?: "")
        .put("album", albumId()?.let { JSONObject().put("id", it).put("name", Store.str(K_ALBUM_NAME) ?: "") } ?: JSONObject.NULL)
        .put("count", photoIds().size)
        .put("sig", sig())
        .put("refreshed", Store.str(K_REFRESHED)?.toLongOrNull() ?: 0L)

    /** The part the home page reads from /tv/config.js: the photo ids, only while an album is chosen. */
    fun forPage(): JSONObject? {
        if (!signedIn() || albumId() == null) return null
        val ids = photoIds()
        refreshSoon()
        if (ids.isEmpty()) return null
        return JSONObject().put("album", Store.str(K_ALBUM_NAME) ?: "").put("photos", JSONArray(ids)).put("sig", sig())
    }

    // ------------------------------------------------------------------ Immich calls

    private fun call(method: String, path: String, body: JSONObject? = null, auth: Boolean = true, session: String? = null): Pair<Int, String> {
        val c = URL(SERVER + path).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false   // the token only ever goes to SERVER
            c.connectTimeout = 10_000; c.readTimeout = 20_000
            c.requestMethod = method
            c.setRequestProperty("Accept", "application/json")
            if (session != null) c.setRequestProperty("Authorization", "Bearer $session")
            else if (auth) token()?.let { c.setRequestProperty("x-api-key", it) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { s ->
                s.readBytes().let { b -> String(b, 0, minOf(b.size, 4_000_000), Charsets.UTF_8) }
            } ?: ""
            if (code == 401 && auth && session == null) forgetLogin()   // the key was deleted in Immich: sign in again
            return code to text
        } finally { c.disconnect() }
    }

    private fun failed(code: Int, text: String): ImmichError {
        val msg = runCatching { JSONObject(text).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
        return when (code) {
            401 -> ImmichError(if (msg != null && msg.contains("credentials", true)) "That email or password is not right." else "Please sign in to Immich again.", 401)
            403 -> ImmichError("Immich did not allow that${msg?.let { ": $it" } ?: ""}", 403)
            else -> ImmichError("Immich answered $code${msg?.let { ": $it" } ?: ""}", 502)
        }
    }

    /**
     * Signs in with her own Immich account, makes the TV's limited API key with that session, and logs the
     * session out again. Returns her name. The password and the session are never kept.
     */
    fun login(email: String, password: String): String {
        if (email.isBlank() || password.isEmpty()) throw ImmichError("Type your email and password.")
        val (code, text) = try { call("POST", "/api/auth/login", JSONObject().put("email", email.trim()).put("password", password), auth = false) }
            catch (e: java.io.IOException) { throw ImmichError("Could not reach $SERVER from the TV.", 504) }
        if (code !in 200..299) throw failed(code, text)
        val j = JSONObject(text)
        val session = j.optString("accessToken").takeIf { it.isNotEmpty() } ?: throw ImmichError("Immich sent no session.", 502)
        try {
            val (kc, kt) = call("POST", "/api/api-keys", keyRequest(), session = session)
            if (kc !in 200..299) throw failed(kc, kt)
            val secret = JSONObject(kt).optString("secret").takeIf { it.isNotEmpty() } ?: throw ImmichError("Immich made no key.", 502)
            keep(secret, j.optString("name").ifEmpty { j.optString("userEmail") })
        } finally {
            runCatching { call("POST", "/api/auth/logout", session = session) }   // the session was only for making the key
        }
        return Store.str(K_USER) ?: ""
    }

    /** The body of POST /api/api-keys: the TV's name and its three read-only permissions. Pure, for ImmichTest. */
    fun keyRequest(): JSONObject = JSONObject().put("name", KEY_NAME).put("permissions", JSONArray(PERMISSIONS))

    /**
     * An API key she made herself in Immich and pasted on the phone page. Checked by listing her albums
     * (it needs album.read, asset.read and asset.view; the phone page says so).
     */
    fun useKey(secret: String) {
        val key = secret.trim()
        if (!Regex("^[A-Za-z0-9_-]{20,200}$").matches(key)) throw ImmichError("That does not look like an Immich API key.")
        val c = URL("$SERVER/api/albums").openConnection() as HttpURLConnection
        val code = try {
            c.instanceFollowRedirects = false; c.connectTimeout = 10_000; c.readTimeout = 20_000
            c.setRequestProperty("x-api-key", key); c.responseCode
        } catch (e: java.io.IOException) { throw ImmichError("Could not reach $SERVER from the TV.", 504) } finally { c.disconnect() }
        if (code == 401) throw ImmichError("Immich does not know that key.", 401)
        if (code == 403) throw ImmichError("That key may not read albums. Give it album.read, asset.read and asset.view.", 403)
        if (code !in 200..299) throw ImmichError("Immich answered $code", 502)
        keep(key, "API key")
    }

    private fun keep(secret: String, name: String) {
        Store.putStr(K_TOKEN, secret); Store.putStr(K_USER, name)
        // maybe a different account: the old album is not this one's
        Store.putStr(K_ALBUM, null); Store.putStr(K_ALBUM_NAME, null); Store.putStr(K_REFRESHED, null)
        Store.writeJson(PHOTOS, JSONArray())
    }

    /** Her albums (her own and the ones shared with her), newest change first: [{id, name, count, cover}]. */
    fun albums(): JSONArray {
        if (!signedIn()) throw ImmichError("Please sign in to Immich first.", 401)
        val (code, text) = try { call("GET", "/api/albums") } catch (e: java.io.IOException) { throw ImmichError("Could not reach Immich.", 504) }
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
    fun choose(id: String): JSONObject {
        if (!validId(id)) throw ImmichError("That is not an album.")
        val name = albums().let { l -> (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.optString("id") == id } }
            ?.optString("name") ?: throw ImmichError("That album is not in your Immich.", 404)
        val ids = photosOf(id)
        Store.putStr(K_ALBUM, id); Store.putStr(K_ALBUM_NAME, name)
        Store.writeJson(PHOTOS, JSONArray(ids)); Store.putStr(K_REFRESHED, System.currentTimeMillis().toString())
        return state()
    }

    /** The album's photos (no videos), up to [MAX_PHOTOS], via search (Immich 2 and newer list no assets on an album). */
    private fun photosOf(album: String): List<String> {
        val out = ArrayList<String>()
        var page = 1
        while (out.size < MAX_PHOTOS && page <= 10) {
            val body = JSONObject().put("albumIds", JSONArray().put(album)).put("type", "IMAGE").put("size", 250).put("page", page)
            val (code, text) = call("POST", "/api/search/metadata", body)
            if (code !in 200..299) throw failed(code, text)
            val (ids, next) = searchPage(JSONObject(text))
            out.addAll(ids)
            if (next == null) break
            page = next
        }
        return out.distinct().take(MAX_PHOTOS)
    }

    /** One page of /api/search/metadata: the image ids and the next page, if any. Pure, for ImmichTest. */
    fun searchPage(j: JSONObject): Pair<List<String>, Int?> {
        val a = j.optJSONObject("assets") ?: return emptyList<String>() to null
        val items = a.optJSONArray("items") ?: JSONArray()
        val ids = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .filter { it.optString("type", "IMAGE") == "IMAGE" && !it.optBoolean("isTrashed", false) }
            .map { it.optString("id") }.filter { validId(it) }
        val next = if (a.isNull("nextPage")) null else a.optString("nextPage").toIntOrNull()
        return ids to next
    }

    @Volatile private var refreshing = false
    /** New photos in the album show up by themselves: read the list again every 30 minutes, in the background. */
    fun refreshSoon(force: Boolean = false) {
        val album = albumId() ?: return
        if (!signedIn() || refreshing) return
        val last = Store.str(K_REFRESHED)?.toLongOrNull() ?: 0L
        if (!force && System.currentTimeMillis() - last < REFRESH_MS) return
        refreshing = true
        Thread {
            try {
                val before = photoIds()
                val ids = photosOf(album)
                Store.writeJson(PHOTOS, JSONArray(ids)); Store.putStr(K_REFRESHED, System.currentTimeMillis().toString())
                if (ids != before) HomeActivity.refresh()
            } catch (e: Exception) {
                Log.w(TAG, "refresh: ${e.message}")
                Store.putStr(K_REFRESHED, System.currentTimeMillis().toString())   // try again in 30 minutes, not on every page load
            } finally { refreshing = false }
        }.start()
    }

    private fun forgetLogin() {
        Store.putStr(K_TOKEN, null); Store.putStr(K_USER, null)
    }

    /**
     * Back to the built-in scenes: forgets the key, the album and the cached photos. The key itself stays listed
     * in Immich (it has no permission to delete itself, on purpose); the TV can no longer use it, and she can
     * delete it there, Account Settings, API Keys, "Couch TV".
     */
    fun signOut() {
        forgetLogin()
        Store.putStr(K_ALBUM, null); Store.putStr(K_ALBUM_NAME, null); Store.putStr(K_REFRESHED, null)
        Store.writeJson(PHOTOS, JSONArray())
        cacheDir().listFiles()?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------ pictures

    private fun cacheDir() = File(Store.context().cacheDir, "immich").apply { mkdirs() }

    /** One photo as a screen sized preview, from the disk cache or fetched once. Null when it cannot be had. */
    fun photo(id: String): Pair<File, String>? {
        if (!validId(id)) return null
        val dir = cacheDir()
        dir.listFiles { f -> f.name.startsWith("$id.") && !f.name.endsWith(".tmp") }?.firstOrNull()?.let { f ->
            f.setLastModified(System.currentTimeMillis())
            return f to mimeOf(f.name)
        }
        if (!signedIn() || id !in photoIds()) return null   // only this album's photos, never any asset by id
        val c = URL("$SERVER/api/assets/$id/thumbnail?size=preview").openConnection() as HttpURLConnection
        return try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 10_000; c.readTimeout = 30_000
            token()?.let { c.setRequestProperty("x-api-key", it) }
            if (c.responseCode == 401) { forgetLogin(); return null }
            if (c.responseCode !in 200..299) return null
            val type = (c.contentType ?: "image/jpeg").substringBefore(';').trim().lowercase()
            val ext = when (type) { "image/webp" -> "webp"; "image/png" -> "png"; "image/avif" -> "avif"; else -> "jpg" }
            val tmp = File(dir, "$id.tmp")
            c.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
            val f = File(dir, "$id.$ext")
            if (!tmp.renameTo(f)) { tmp.delete(); return null }
            trim(dir)
            f to mimeOf(f.name)
        } catch (e: Exception) {
            Log.w(TAG, "photo $id: ${e.message}"); null
        } finally { c.disconnect() }
    }

    private fun mimeOf(name: String) = when (name.substringAfterLast('.')) {
        "webp" -> "image/webp"; "png" -> "image/png"; "avif" -> "image/avif"; else -> "image/jpeg"
    }

    private fun trim(dir: File) {
        val files = dir.listFiles { f -> !f.name.endsWith(".tmp") } ?: return
        if (files.size <= CACHE_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - CACHE_FILES).forEach { it.delete() }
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
