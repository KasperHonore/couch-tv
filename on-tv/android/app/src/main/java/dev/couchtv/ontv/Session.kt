package dev.couchtv.ontv

/**
 * Who is on the couch at this TV, with a generation that goes up on every switch (POST /api/who). Answers made
 * for a person carry both (/api/who, /api/continue), so the home can drop an answer that was started for the
 * person before and only came back after the switch. Plain Kotlin, for SessionTest.
 *
 * The generation is saved with the person, so it keeps going up across a restart and a page that still holds
 * an older number never takes a new answer for an old one.
 */
class Session(private val read: () -> Pair<String?, Long>, private val write: (String?, Long) -> Unit) {
    data class Now(val who: String?, val gen: Long)

    @Volatile private var now: Now? = null

    fun get(): Now = now ?: synchronized(this) { now ?: read().let { Now(it.first, maxOf(0L, it.second)) }.also { now = it } }

    /** A switch, even to the same person: the generation goes up by one. */
    @Synchronized fun switchTo(who: String?): Now {
        val n = Now(who?.takeIf { it.isNotEmpty() }, get().gen + 1)
        write(n.who, n.gen)
        now = n
        return n
    }
}
