package com.blustroke.app.ui.models

import com.blustroke.app.DownloadState
import com.blustroke.app.ModelEntry
import com.blustroke.app.ModelMeasurement
import com.blustroke.app.ModelMode
import com.blustroke.app.R
import com.blustroke.app.ui.UiText

// The pure Models-screen state model: a catalog row to its visual state, which
// action it offers, the download progress text and the delete-confirmation
// wording. No Compose and no Android types, so the JVM tests pin the precedence
// and actions without Robolectric.

/** The visual state of a catalog row, in precedence order. */
enum class ModelRowState { NOT_DOWNLOADED, DOWNLOADING, VERIFYING, READY, ERROR }

/** The action a row offers; the screen maps each to a control. */
enum class ModelAction { DOWNLOAD, RETRY, DELETE }

/** One row's complete render state: what to show and what to offer. */
data class ModelRowUi(
    val state: ModelRowState,
    val active: Boolean,
    val progressPercent: Int?,
    val bytes: String?,
    val actions: List<ModelAction>,
    /** True when the leading radio may be picked: a verified install. */
    val selectable: Boolean,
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
                ModelRowState.READY, ModelRowState.DOWNLOADING, ModelRowState.VERIFYING -> Unit
            }
            if (deletable(entry, state)) add(ModelAction.DELETE)
        }
    return ModelRowUi(
        state = state,
        active = active,
        progressPercent = percent,
        bytes = bytes,
        actions = actions,
        selectable = state == ModelRowState.READY,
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

/**
 * The catalog split into the groups the screen draws: the live streaming
 * entries first, then the offline 2-pass entries, each keeping catalog order.
 */
fun modelGroups(catalog: List<ModelEntry>): Pair<List<ModelEntry>, List<ModelEntry>> = catalog.partition { it.mode == ModelMode.STREAMING }

/**
 * The RTF and RAM one row shows: this phone's own measurement once it has one,
 * else the catalog's numbers, with [measured] naming the source so the row can
 * label it. A measurement missing its peak RSS keeps the catalog RAM.
 */
data class ModelNumbers(
    val rtf: Double,
    val rssMb: Double,
    val measured: Boolean,
)

fun modelNumbers(
    entry: ModelEntry,
    measured: ModelMeasurement?,
): ModelNumbers =
    if (measured != null && measured.rtf > 0.0) {
        ModelNumbers(
            rtf = measured.rtf,
            rssMb = measured.peakRssMb.takeIf { it > 0.0 } ?: entry.memoryMb.toDouble(),
            measured = true,
        )
    } else {
        ModelNumbers(entry.rtf, entry.memoryMb.toDouble(), measured = false)
    }

/** The note under the list, given whether any entry verifies clean. */
fun modelsNote(anyReady: Boolean): Int = if (anyReady) R.string.models_note_ready else R.string.models_note_none

/** The delete dialog's title. */
val DELETE_TITLE: Int = R.string.model_delete_title

/** The delete dialog's body, naming the entry. */
fun deleteMessage(name: String): UiText = UiText(R.string.model_delete_message, name)
