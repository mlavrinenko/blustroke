package com.blustroke.app.ui.sessions

import com.blustroke.app.DiarizationBundle
import com.blustroke.app.SessionMeta
import java.text.DateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

// The pure Sessions-screen state model: which session is current, how a load,
// open, new or delete moves it, and the row's title, duration and engine
// labels. No Compose and no Android types, so the JVM tests pin the
// transitions without Robolectric.

/**
 * The Sessions screen's state: the stored sessions newest first and the id of
 * the one Listen continues, if any. Every mutation the screen makes returns a
 * new state, so a test can pin open, new, delete and delete-all without a
 * store or a service.
 */
internal data class SessionsState(
    val sessions: List<SessionMeta> = emptyList(),
    val currentId: String? = null,
) {
    /** Replaces the list; a current id whose session vanished is dropped. */
    fun loaded(list: List<SessionMeta>): SessionsState =
        copy(sessions = list, currentId = currentId?.takeIf { id -> list.any { it.id == id } })

    /** Opening [id] makes it the session Listen continues. */
    fun opened(id: String): SessionsState = copy(currentId = id)

    /** New session: the list stays, nothing is current. */
    fun startedNew(): SessionsState = copy(currentId = null)

    /** Close session: the list stays, nothing is current. */
    fun closed(): SessionsState = copy(currentId = null)

    /** Deletes [id] from the list; deleting the current one unbinds it. */
    fun deleted(id: String): SessionsState = copy(sessions = sessions.filterNot { it.id == id }, currentId = currentId.takeIf { it != id })

    /** Delete all: nothing is stored and nothing is current. */
    fun cleared(): SessionsState = SessionsState()
}

/** The row's title: the user's name, or the date and time it was recorded. */
internal fun sessionTitle(
    meta: SessionMeta,
    locale: Locale,
    zone: ZoneId,
): String = meta.name?.takeIf { it.isNotBlank() } ?: sessionDate(meta.startedMillis, locale, zone)

/** Whether the row's subtitle must carry the date, i.e. the title does not. */
internal fun sessionNamed(meta: SessionMeta): Boolean = !meta.name.isNullOrBlank()

/** [startedMillis] as a medium date and short time in [locale] and [zone]. */
internal fun sessionDate(
    startedMillis: Long,
    locale: Locale,
    zone: ZoneId,
): String {
    val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
    format.timeZone = TimeZone.getTimeZone(zone)
    return format.format(Date(startedMillis))
}

/**
 * The recorded length as a compact clock: `M:SS`, or `H:MM:SS` past an hour.
 * Rounded to the nearest second, so a 31.8 s session reads `0:32`.
 */
internal fun sessionDuration(seconds: Float): String {
    val total = seconds.roundToInt().coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val secs = total % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, secs)
    } else {
        "%d:%02d".format(Locale.ROOT, minutes, secs)
    }
}

/** The engine's display name from the catalog, or its id when unknown. */
internal fun sessionEngine(
    engineId: String?,
    bundles: List<DiarizationBundle>,
): String? = engineId?.let { id -> bundles.firstOrNull { it.id == id }?.name ?: id }
