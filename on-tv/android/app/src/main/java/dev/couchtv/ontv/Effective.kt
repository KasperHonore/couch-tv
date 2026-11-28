package dev.couchtv.ontv

import org.json.JSONArray
import org.json.JSONObject

/**
 * What one person at this TV gets, worked out from household.json (Household.kt). Plain Kotlin with no
 * Android in it, so the rules have unit tests (EffectiveTest).
 *
 * Looks and the dock: the built-in value, then the household's defaults, then the person's own, then this
 * TV's override (first the one for every person, then the one for this person). The last one that says
 * something wins.
 *
 * What a person may see (the photo source) goes the other way: each step can only take away. A person's
 * album list can only narrow the household's, and this TV's album list can only narrow that again; an album
 * that is not already allowed is dropped, and when nothing is left the person gets the built-in scenes. A
 * guest never inherits: a guest gets only the guest profile's own photo source (none means the built-in
 * scenes) and no personal Keep watching shelf.
 *
 * Nothing here holds a key: a photo source names its secret only by credential_ref, which never leaves
 * native code (the page gets [forPage]).
 */
object Effective {
    /** The home's own values when nobody has set one. */
    val BUILT_IN: JSONObject get() = JSONObject().put("scene_seconds", 20).put("photo_meta_line", true)

    /** Keys that are never looks: they are handled on their own below. */
    private val NOT_APPEARANCE = setOf("dock", "album_ids", "photo_source", "profiles")

    data class Dock(val order: List<String>, val line: Int) {
        fun toJson(): JSONObject = JSONObject().put("order", JSONArray(order)).put("line", line)
    }

    data class Result(
        val who: String?,
        val profile: JSONObject?,
        val guest: Boolean,
        val appearance: JSONObject,
        val dock: Dock?,
        /** The resolved photo source, or null for the built-in scenes. */
        val photoSource: JSONObject?,
        val personalShelf: Boolean,
    )

    fun profile(h: JSONObject, who: String?): JSONObject? {
        if (who.isNullOrEmpty()) return null
        val ps = h.optJSONArray("profiles") ?: return null
        for (i in 0 until ps.length()) ps.optJSONObject(i)?.let { if (it.optString("id") == who) return it }
        return null
    }

    fun resolve(h: JSONObject, who: String?): Result {
        val p = profile(h, who)
        val guest = p?.optBoolean("guest", false) == true
        val household = h.optJSONObject("household") ?: JSONObject()
        val defaults = household.optJSONObject("defaults") ?: JSONObject()
        val device = h.optJSONObject("device") ?: JSONObject()
        val over = device.optJSONObject("overrides") ?: JSONObject()
        val overMine = p?.let { over.optJSONObject("profiles")?.optJSONObject(it.optString("id")) }

        val layers = listOfNotNull(defaults, p?.optJSONObject("appearance"), over, overMine)
        val look = BUILT_IN
        for (l in layers) for (k in l.keys()) if (k !in NOT_APPEARANCE) look.put(k, l.get(k))

        var dock: Dock? = dockOf(defaults.opt("dock"))
        for (d in listOf(p?.opt("dock"), over.opt("dock"), overMine?.opt("dock"))) dockOf(d)?.let { dock = it }

        val photo = photoSource(household.optJSONObject("photo_source"), p, guest,
            listOfNotNull(idsOf(over.opt("album_ids")), idsOf(overMine?.opt("album_ids"))))
        return Result(p?.optString("id") ?: who?.takeIf { it.isNotEmpty() }, p, guest, look, dock, photo, !guest)
    }

    /** {order, line}, or a plain list of packages (the line then sits after all of them). Null when it is neither. */
    fun dockOf(v: Any?): Dock? {
        val (arr, line) = when (v) {
            is JSONObject -> (v.optJSONArray("order") ?: return null) to (if (v.has("line")) v.optInt("line") else null)
            is JSONArray -> v to null
            else -> return null
        }
        val order = (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }
        return Dock(order, (line ?: order.size).coerceIn(0, 10))
    }

    private fun idsOf(v: Any?): List<String>? {
        val a = v as? JSONArray ?: return null
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }
    }

    private fun photoSource(household: JSONObject?, p: JSONObject?, guest: Boolean, narrow: List<List<String>>): JSONObject? {
        val own = p?.optJSONObject("photo_source")
        val base: JSONObject = when {
            // a guest never sees the household's photos: only the guest profile's own source, if it names one
            guest -> own?.takeIf { it.optString("provider").isNotEmpty() && !it.optBoolean("inherit", false) } ?: return null
            own != null && !own.optBoolean("inherit", true) -> own.takeIf { it.optString("provider").isNotEmpty() } ?: return null
            else -> household?.takeIf { it.optString("provider").isNotEmpty() } ?: return null
        }
        var ids = idsOf(base.opt("album_ids")) ?: emptyList()
        // a person who inherits may narrow the household's albums, never add to them
        if (!guest && own != null && own.optBoolean("inherit", true)) idsOf(own.opt("album_ids"))?.let { mine -> ids = ids.filter { it in mine } }
        for (n in narrow) ids = ids.filter { it in n }
        if (ids.isEmpty()) return null
        return JSONObject(base.toString()).put("album_ids", JSONArray(ids)).apply { remove("inherit") }
    }

    /** The part of [r] the home page may read: no address, no credential name, only what it draws with. */
    fun forPage(r: Result): JSONObject = JSONObject()
        .put("who", r.who ?: JSONObject.NULL)
        .put("guest", r.guest)
        .put("appearance", r.appearance)
        .put("photo_source", r.photoSource?.let { JSONObject().put("provider", it.optString("provider")).put("albums", it.optJSONArray("album_ids")?.length() ?: 0) } ?: JSONObject.NULL)
        .put("personal_shelf", r.personalShelf)
}
