package com.blustroke.app.ui.models

import com.blustroke.app.DownloadState
import com.blustroke.app.LanguageCatalog
import com.blustroke.app.ModelEntry

// The pure Models-screen state model: a catalog row to its visual state, the
// status label and tone, which action it offers, the download progress text and
// the delete-confirmation wording. No Compose and no Android types, so the JVM
// tests pin the precedence and actions without Robolectric.

/** The visual state of a catalog row, in precedence order. */
enum class ModelRowState { NOT_DOWNLOADED, DOWNLOADING, VERIFYING, READY, ERROR }

/** The semantic colour role a row's status badge paints itself with. */
enum class ModelTone { NEUTRAL, INFO, SUCCESS, ERROR }

/** The action a row offers; the screen maps each to a control. */
enum class ModelAction { DOWNLOAD, RETRY, ACTIVATE, DELETE }

/** One row's complete render state: what to show and what to offer. */
data class ModelRowUi(
    val state: ModelRowState,
    val active: Boolean,
    val label: String,
    val glyph: String,
    val tone: ModelTone,
    val progressPercent: Int?,
    val bytes: String?,
    val actions: List<ModelAction>,
)

/**
 * Maps one catalog [entry] and its live state to the row the screen renders.
 *
 * [download] is the running download only when it belongs to this entry, and
 * [error] is this entry's failure message (both null otherwise). A running
 * verification outranks a transfer, which outranks an error, which outranks a
 * clean install. The default entry never offers Delete, and an in-flight row
 * offers nothing, so a download cannot be deleted out from under itself.
 */
fun modelRow(
    entry: ModelEntry,
    installed: Boolean,
    active: Boolean,
    download: DownloadState?,
    error: String?,
): ModelRowUi {
    val state =
        when {
            download?.verifying == true -> ModelRowState.VERIFYING
            download != null -> ModelRowState.DOWNLOADING
            error != null -> ModelRowState.ERROR
            installed -> ModelRowState.READY
            else -> ModelRowState.NOT_DOWNLOADED
        }
    val percent = download?.let { progressPercent(it.done, it.total) }
    val bytes = download?.let { modelBytes(it.done, it.total) }
    val actions =
        buildList {
            when (state) {
                ModelRowState.NOT_DOWNLOADED -> add(ModelAction.DOWNLOAD)
                ModelRowState.ERROR -> add(ModelAction.RETRY)
                ModelRowState.READY -> if (!active) add(ModelAction.ACTIVATE)
                ModelRowState.DOWNLOADING, ModelRowState.VERIFYING -> Unit
            }
            if (deletable(entry, state)) add(ModelAction.DELETE)
        }
    return ModelRowUi(
        state = state,
        active = active,
        label = modelLabel(state),
        glyph = modelGlyph(state),
        tone = modelTone(state),
        progressPercent = percent,
        bytes = bytes,
        actions = actions,
    )
}

/** The percentage copied, or null when the server sent no content length. */
fun progressPercent(
    done: Long,
    total: Long,
): Int? = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else null

/** The transfer size: `done / total MB`, or just `done MB` when total is unknown. */
fun modelBytes(
    done: Long,
    total: Long,
): String = if (total > 0) "${mb(done)} / ${mb(total)} MB" else "${mb(done)} MB"

private fun mb(bytes: Long): String = "%.1f".format(bytes / 1_000_000.0)

/** Delete is offered for a non-default entry that is not mid-transfer. */
private fun deletable(
    entry: ModelEntry,
    state: ModelRowState,
): Boolean =
    !entry.isDefault &&
        when (state) {
            ModelRowState.NOT_DOWNLOADED, ModelRowState.READY, ModelRowState.ERROR -> true
            ModelRowState.DOWNLOADING, ModelRowState.VERIFYING -> false
        }

/** The status word the badge shows; the active marker is separate. */
fun modelLabel(state: ModelRowState): String =
    when (state) {
        ModelRowState.NOT_DOWNLOADED -> "not downloaded"
        ModelRowState.DOWNLOADING -> "downloading"
        ModelRowState.VERIFYING -> "verifying"
        ModelRowState.READY -> "ready"
        ModelRowState.ERROR -> "error"
    }

/** The glyph that pairs with the tone, so state is never colour alone. */
fun modelGlyph(state: ModelRowState): String =
    when (state) {
        ModelRowState.NOT_DOWNLOADED -> "–"
        ModelRowState.DOWNLOADING -> "↓"
        ModelRowState.VERIFYING -> "i"
        ModelRowState.READY -> "✓"
        ModelRowState.ERROR -> "!"
    }

/** The semantic colour role for the status badge. */
fun modelTone(state: ModelRowState): ModelTone =
    when (state) {
        ModelRowState.NOT_DOWNLOADED -> ModelTone.NEUTRAL
        ModelRowState.DOWNLOADING, ModelRowState.VERIFYING -> ModelTone.INFO
        ModelRowState.READY -> ModelTone.SUCCESS
        ModelRowState.ERROR -> ModelTone.ERROR
    }

/** The row's measurement line: size, mode, languages, RTF and measured RAM. */
fun modelMeta(
    entry: ModelEntry,
    languages: LanguageCatalog,
): String =
    "%d MB · %s · %s · RTF %.2f · ~%d MB RAM"
        .format(entry.sizeMb, entry.mode.label, languages.label(entry.languages), entry.rtf, entry.memoryMb)

/** The note under the list, given whether any entry verifies clean. */
fun modelsNote(anyReady: Boolean): String =
    if (anyReady) {
        "The active model is what the active profile dictates with. Deleting a pinned " +
            "model falls back to one covering the profile's language."
    } else {
        "No verified model is installed. Download one to enable dictation."
    }

/** The delete dialog's title. */
const val DELETE_TITLE: String = "Delete model"

/** The delete dialog's body, naming the entry. */
fun deleteMessage(name: String): String = "Delete \u201C$name\u201D from this device?"
