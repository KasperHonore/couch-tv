package dev.couchtv.ontv

import org.json.JSONArray
import org.json.JSONObject

/**
 * The household and its people on this TV, in one versioned file, data/household.json:
 *
 *     {"schema": 2, "revision": 7,
 *      "household": {"id", "name", "photo_source": {"provider", "instance", "album_ids", "credential_ref"}, "defaults": {"dock": {order, line}, ...}},
 *      "device": {"id", "name", "last_profile", "overrides": {...}},
 *      "profiles": [{"id", "name", "colour", "kid", "guest", "dock": {order, line}, "photo_source", "links": {}}]}
 *
 * Effective.kt works out what each person gets from it. No key, token or password is ever in this file: a
 * link names its secret only by credential_ref (a name in Secrets.kt), and [cleanLink] drops anything else.
 *
 * The older settings stay where they were and stay in charge of what they always held, so the phone remote,
 * kids mode and an older couch-tv after a downgrade all read what they always read:
 * - the people pref is still the list everyone reads (/api/people, Kids.kt, PeopleClean); the profiles here
 *   follow it ([syncPeople]) and add what a person has of their own (their dock, their links);
 * - the who pref is still saved; device.last_profile follows it;
 * - data/app-order.json still holds the dock of whoever is on the couch now, resolved, so Tv.tvLaunchables()
 *   and the phone's Arrange apps keep working; it is written again on every switch;
 * - the immich_* prefs are still Immich.kt's; household.photo_source follows them.
 *
 * Pure functions here, for HouseholdTest; [HouseholdStore] reads and writes the files.
 */
object Household {
    const val FILE = "household.json"
    const val ORDER_FILE = "app-order.json"
    const val SCHEMA = 2
    const val HOUSEHOLD_ID = "hh-home"
    const val IMMICH_REF = "cred:immich:hh"
    private val SECRET_KEY = Regex("token|secret|password|passwd|api_?key|^key$", RegexOption.IGNORE_CASE)

    /** What an install had before household.json. */
    data class Legacy(
        val people: JSONArray,
        val who: String?,
        val appOrder: JSONObject?,
        val tvName: String,
        val immichInstance: String?,
        val immichAlbum: String?,
    )

    /** A household.json read back, or null when it is not one this version understands. */
    fun valid(v: Any?): JSONObject? {
        val h = v as? JSONObject ?: return null
        if (h.optInt("schema", 0) != SCHEMA) return null
        if (h.optJSONArray("profiles") == null || h.optJSONObject("household") == null || h.optJSONObject("device") == null) return null
        return h
    }

    /** The first household.json of an install that already has people, a who, an app order and maybe Immich. */
    fun fromLegacy(l: Legacy): JSONObject {
        val dock = l.appOrder?.let { Effective.dockOf(it) }
        val defaults = JSONObject()
        if (dock != null) defaults.put("dock", dock.toJson())
        val h = JSONObject()
            .put("schema", SCHEMA)
            .put("revision", 1)
            .put("household", JSONObject().put("id", HOUSEHOLD_ID).put("name", "Home")
                .put("photo_source", photoSource(l.immichInstance, l.immichAlbum) ?: JSONObject.NULL)
                .put("defaults", defaults))
            .put("device", JSONObject().put("id", Store.TV_ID).put("name", l.tvName)
                .put("last_profile", l.who ?: JSONObject.NULL).put("overrides", JSONObject()))
            .put("profiles", JSONArray())
        syncPeople(h, l.people)
        // each person starts with the dock this TV had (D4: one dock per person, seeded from the TV's)
        if (dock != null) eachProfile(h) { it.put("dock", dock.toJson()) }
        return h
    }

    /** Immich's settings as the household's photo source; null while there is none. */
    fun photoSource(instance: String?, album: String?): JSONObject? {
        if (instance.isNullOrEmpty() && album.isNullOrEmpty()) return null
        return JSONObject().put("provider", "immich").put("instance", instance ?: JSONObject.NULL)
            .put("album_ids", JSONArray().also { a -> album?.takeIf { it.isNotEmpty() }?.let { a.put(it) } })
            .put("credential_ref", IMMICH_REF)
    }

    /**
     * Brings the profiles in step with the people list: the same people in the same order, with their names,
     * colours and kid and guest flags, each keeping its dock, photo source and links. True when anything changed.
     */
    fun syncPeople(h: JSONObject, people: JSONArray): Boolean {
        val old = h.optJSONArray("profiles") ?: JSONArray()
        val by = HashMap<String, JSONObject>()
        for (i in 0 until old.length()) old.optJSONObject(i)?.let { by[it.optString("id")] = it }
        val out = JSONArray(); val seen = HashSet<String>()
        for (i in 0 until people.length()) {
            val p = people.optJSONObject(i) ?: continue
            val id = p.optString("id")
            if (id.isEmpty() || !seen.add(id)) continue
            val prof = by[id]?.let { JSONObject(it.toString()) } ?: JSONObject().put("id", id).put("links", JSONObject())
            prof.put("name", p.optString("name"))
            if (p.has("colour")) prof.put("colour", p.optString("colour")) else prof.remove("colour")
            prof.put("kid", p.optBoolean("kid", false)).put("guest", p.optBoolean("guest", false))
            if (!prof.has("links")) prof.put("links", JSONObject())
            out.put(prof)
        }
        val changed = canon(out) != canon(old)
        if (changed) h.put("profiles", out)
        return changed
    }

    /** JSON as text with its keys sorted, so two copies compare equal whatever order their keys were put in. */
    fun canon(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canon(v.opt(it)) }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canon(v.opt(it)) }
        is String -> JSONObject.quote(v)
        else -> v.toString()
    }

    fun eachProfile(h: JSONObject, fn: (JSONObject) -> Unit) {
        val ps = h.optJSONArray("profiles") ?: return
        for (i in 0 until ps.length()) ps.optJSONObject(i)?.let(fn)
    }

    /** people[] as the phone remote and /api/people know it, from the profiles. */
    fun projection(h: JSONObject): JSONArray {
        val out = JSONArray()
        eachProfile(h) { p ->
            val o = JSONObject().put("id", p.optString("id")).put("name", p.optString("name"))
            p.optString("colour").takeIf { it.isNotEmpty() }?.let { o.put("colour", it) }
            if (p.optBoolean("kid", false)) o.put("kid", true)
            if (p.optBoolean("guest", false)) o.put("guest", true)
            out.put(o)
        }
        return out
    }

    /** Saves a dock: a known person's own, or the household's default for nobody (or someone not in the list). */
    fun setDock(h: JSONObject, who: String?, dock: Effective.Dock) {
        val p = Effective.profile(h, who)
        if (p != null) p.put("dock", dock.toJson())
        else (h.optJSONObject("household") ?: JSONObject().also { h.put("household", it) })
            .let { hh -> (hh.optJSONObject("defaults") ?: JSONObject().also { hh.put("defaults", it) }).put("dock", dock.toJson()) }
    }

    /** Every dock kept here, the household default and each person's, each changed by [fn]. */
    fun editAllDocks(h: JSONObject, fn: (Effective.Dock) -> Effective.Dock) {
        h.optJSONObject("household")?.optJSONObject("defaults")?.let { d -> Effective.dockOf(d.opt("dock"))?.let { d.put("dock", fn(it).toJson()) } }
        eachProfile(h) { p -> Effective.dockOf(p.opt("dock"))?.let { p.put("dock", fn(it).toJson()) } }
    }

    /**
     * Pinned HDMI inputs ("input:<id>") in a dock: the ones not pinned any more come out, new ones go in just
     * above the line; a full dock (10) gives them the last places, and the apps there move behind More apps.
     */
    fun pinInputs(d: Effective.Dock, want: List<String>): Effective.Dock {
        var line = d.line
        val order = ArrayList<String>()
        d.order.forEachIndexed { i, p ->
            if (p.startsWith("input:") && p !in want) { if (i < d.line) line--; return@forEachIndexed }
            order += p
        }
        var at = minOf(line, 10 - want.size).coerceIn(0, order.size)
        for (p in want) if (p !in order) { order.add(at++, p); line++ }
        return Effective.Dock(order, line.coerceIn(0, 10))
    }

    /** A provider link with only what may be kept here: never a secret, only a credential_ref name. */
    fun cleanLink(link: JSONObject): JSONObject {
        val out = JSONObject()
        for (k in link.keys()) if (k == "credential_ref" || !SECRET_KEY.containsMatchIn(k)) out.put(k, link.get(k))
        out.optString("credential_ref").takeIf { it.isNotEmpty() && !it.startsWith("cred:") }?.let { out.remove("credential_ref") }
        return out
    }
}

/**
 * household.json on disk, made once from an older install's settings ([Household.fromLegacy]) and kept in step
 * with them. Every method takes one lock, so a phone and the home changing it at once both stay.
 */
class HouseholdStore(private val env: Env) {
    /** The TV around it: Store on a TV, a few maps in HouseholdTest. */
    interface Env {
        fun str(k: String): String?
        fun putStr(k: String, v: String?)
        fun readJson(name: String): Any?
        fun writeJson(name: String, v: Any)
        fun deleteJson(name: String)
        /** Immich's address and album now (Immich.kt owns them). */
        fun immich(): Pair<String?, String?>
        fun tvName(): String
    }

    private var cached: JSONObject? = null

    /** The people pref, or the two sample people a new TV starts with (Store.people). */
    private fun people(): JSONArray = env.str("people")?.let { runCatching { JSONArray(it) }.getOrNull() }
        ?: JSONArray().put(JSONObject().put("id", "person1").put("name", "Person 1")).put(JSONObject().put("id", "person2").put("name", "Person 2"))

    /**
     * household.json, made the first time from what the install already has. The older files are only read,
     * never changed, so a failure here leaves the TV as it was; the next call tries again.
     */
    @Synchronized fun load(): JSONObject {
        cached?.let { return sync(it) }
        val h = Household.valid(env.readJson(Household.FILE)) ?: run {
            val (inst, album) = runCatching { env.immich() }.getOrDefault(null to null)
            Household.fromLegacy(Household.Legacy(people(), env.str("who"), env.readJson(Household.ORDER_FILE) as? JSONObject,
                env.tvName(), inst, album)).also { env.writeJson(Household.FILE, it) }
        }
        cached = h
        return sync(h)
    }

    /** Follows the people pref, Immich's settings and the who pref; writes only when something changed. */
    private fun sync(h: JSONObject): JSONObject {
        var changed = Household.syncPeople(h, people())
        val (inst, album) = runCatching { env.immich() }.getOrDefault(null to null)
        val hh = h.optJSONObject("household")!!
        val src = Household.photoSource(inst, album)
        if (Household.canon(src) != Household.canon(hh.optJSONObject("photo_source"))) {
            hh.put("photo_source", src ?: JSONObject.NULL); changed = true
        }
        val who = env.str("who")
        val dev = h.optJSONObject("device")!!
        if ((who ?: "") != (if (dev.isNull("last_profile")) "" else dev.optString("last_profile"))) { dev.put("last_profile", who ?: JSONObject.NULL); changed = true }
        if (changed) save(h)
        return h
    }

    private fun save(h: JSONObject) {
        h.put("revision", h.optInt("revision", 0) + 1)
        env.writeJson(Household.FILE, h)
        cached = h
    }

    @Synchronized fun effective(who: String?): Effective.Result = Effective.resolve(load(), who)

    /** One person's dock as it shows (their own, else the household's); null when nobody has arranged one. */
    @Synchronized fun dock(who: String?): Effective.Dock? = effective(who).dock

    /**
     * Saves [who]'s dock (null: the household's default). When it is the dock of whoever is on the couch now
     * ([current]), app-order.json gets it too.
     */
    @Synchronized fun saveDock(who: String?, current: String?, d: Effective.Dock) {
        val h = load()
        Household.setDock(h, who, d)
        save(h)
        if (sameDock(h, who, current)) writeOrder(current)
    }

    /** Whether [a]'s and [b]'s saved docks are one and the same entry (two people without their own share the default). */
    private fun sameDock(h: JSONObject, a: String?, b: String?): Boolean {
        val pa = Effective.profile(h, a)?.takeIf { it.has("dock") }?.optString("id")
        val pb = Effective.profile(h, b)?.takeIf { it.has("dock") }?.optString("id")
        return pa == pb
    }

    /** The person changed: app-order.json now holds their dock (or goes, when nobody has arranged one). */
    @Synchronized fun switched(who: String?) {
        load()
        writeOrder(who)
    }

    private fun writeOrder(who: String?) {
        val d = Effective.resolve(load(), who).dock
        if (d == null) env.deleteJson(Household.ORDER_FILE) else env.writeJson(Household.ORDER_FILE, d.toJson())
    }

    /** Pinned inputs changed: every dock kept here takes them in, and app-order.json for [current]. */
    @Synchronized fun pinInputs(want: List<String>, current: String?) {
        val h = load()
        if (Effective.resolve(h, current).dock == null) return   // without a saved order the home keeps inputs in the dock itself
        Household.editAllDocks(h) { Household.pinInputs(it, want) }
        save(h)
        writeOrder(current)
    }

    /** A provider's link for one person (Plex), only names and flags: [Household.cleanLink]. Null takes it off. */
    @Synchronized fun setLink(who: String, provider: String, link: JSONObject?) {
        val h = load()
        val p = Effective.profile(h, who) ?: throw ApiError(404, "no such person")
        val links = p.optJSONObject("links") ?: JSONObject().also { p.put("links", it) }
        if (link == null) links.remove(provider) else links.put(provider, Household.cleanLink(link))
        save(h)
    }

    @Synchronized fun link(who: String?, provider: String): JSONObject? =
        Effective.profile(load(), who)?.optJSONObject("links")?.optJSONObject(provider)?.let { JSONObject(it.toString()) }

    /** For the tests: forget the copy in memory, as a restart does. */
    @Synchronized fun forget() { cached = null }
}
