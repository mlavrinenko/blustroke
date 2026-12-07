package com.blustroke.app.ui.sessions

import com.blustroke.app.DiarizationBundle
import com.blustroke.app.ModelEntry
import com.blustroke.app.SessionMeta
import java.text.DateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

// The pure Sessions-screen state model: which session is current, how a load,
// open, new or delete moves it, and the row's title, duration and engine
// labels.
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

/** How long the row picked from Dictate stays lit before it fades back. */
internal const val PICK_HIGHLIGHT_MILLIS = 3_000L

/** The picked row: the id to light and its position in the loaded list. */
internal data class SessionPick(
    val id: String,
    val index: Int,
)

internal fun sessionPick(
    sessions: List<SessionMeta>,
    pickedId: String?,
): SessionPick? {
    val id = pickedId ?: return null
    val index = sessions.indexOfFirst { it.id == id }
    return if (index >= 0) SessionPick(id, index) else null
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

internal fun transcribeModels(
    catalog: List<ModelEntry>,
    installed: Map<String, Boolean>,
): List<ModelEntry> = catalog.filter { !it.isStreaming && installed[it.id] == true }
