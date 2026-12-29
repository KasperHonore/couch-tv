package dev.couchtv.ontv

import android.content.Intent

/**
 * Apps that start from their first screen every time Couch TV opens them (family fork). Moonfin asks who is
 * watching, and for a Plex PIN, only when it starts: brought back from the background it carries on as
 * whoever used it last.
 */
object LaunchRules {
    const val MOONFIN = "org.moonfin.androidtv"
    const val FRESH = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    private const val USUAL = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED

    /** front: the app on screen now, null when not known. An app already on screen is left as it is. */
    fun startsFresh(pkg: String, front: String?) = pkg == MOONFIN && front != pkg

    fun flags(fresh: Boolean) = if (fresh) FRESH else USUAL
}
