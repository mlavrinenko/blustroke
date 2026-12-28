package com.blustroke.app.ui.dictate

import android.content.Intent
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.getSelectedText
import com.blustroke.app.R
import com.blustroke.app.ui.BlustrokeType
import com.blustroke.app.ui.LocalBlustrokeColors

/** Keep a passage through new dictation, but never share a revision in its place. */
internal fun TextFieldValue.withTranscript(updated: AnnotatedString): TextFieldValue {
    val start = selection.min
    val unchanged = updated.text.regionMatches(start, text, start, selection.length)
    return TextFieldValue(updated, if (unchanged) selection else TextRange.Zero)
}

@Composable
internal fun SelectableTranscript(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    var previous by remember { mutableStateOf(TextFieldValue(text)) }
    val value = remember(previous, text) { previous.withTranscript(text) }
    androidx.compose.runtime.SideEffect { previous = value }
    val current by rememberUpdatedState(value)
    val toolbar = remember(view) { TranscriptToolbar(view) { current.getSelectedText().text } }
    DisposableEffect(toolbar) { onDispose { toolbar.hide() } }
    CompositionLocalProvider(LocalTextToolbar provides toolbar) {
        BasicTextField(
            value = value,
            onValueChange = { previous = it },
            readOnly = true,
            textStyle = BlustrokeType.page.copy(color = LocalBlustrokeColors.current.onSurface),
            modifier = modifier,
        )
    }
}

private class TranscriptToolbar(
    private val view: View,
    private val selectedText: () -> String,
) : ActionMode.Callback2(),
    TextToolbar {
    private var mode: ActionMode? = null
    private var bounds = Rect.Zero
    private var copy: (() -> Unit)? = null
    private var selectAll: (() -> Unit)? = null

    override val status: TextToolbarStatus
        get() = if (mode == null) TextToolbarStatus.Hidden else TextToolbarStatus.Shown

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        bounds = rect
        copy = onCopyRequested
        selectAll = onSelectAllRequested
        if (mode == null) {
            mode = view.startActionMode(this, ActionMode.TYPE_FLOATING)
        } else {
            mode?.invalidate()
            mode?.invalidateContentRect()
        }
    }

    override fun onCreateActionMode(
        mode: ActionMode,
        menu: Menu,
    ): Boolean {
        menu.add(Menu.NONE, R.string.action_copy, 0, R.string.action_copy)
        menu.add(Menu.NONE, R.string.action_share, 1, R.string.action_share)
        menu.add(Menu.NONE, R.string.action_select_all, 2, R.string.action_select_all)
        return true
    }

    override fun onPrepareActionMode(
        mode: ActionMode,
        menu: Menu,
    ): Boolean {
        menu.findItem(R.string.action_copy).isVisible = copy != null
        menu.findItem(R.string.action_share).isVisible = copy != null
        menu.findItem(R.string.action_select_all).isVisible = selectAll != null
        return true
    }

    override fun onGetContentRect(
        mode: ActionMode,
        view: View,
        outRect: android.graphics.Rect,
    ) {
        outRect.set(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
    }

    override fun onActionItemClicked(
        mode: ActionMode,
        item: MenuItem,
    ): Boolean {
        when (item.itemId) {
            R.string.action_copy -> {
                copy?.invoke()
            }

            R.string.action_share -> {
                share()
            }

            R.string.action_select_all -> {
                selectAll?.invoke()
                return true
            }

            else -> {
                return false
            }
        }
        mode.finish()
        return true
    }

    private fun share() {
        val passage = selectedText().ifEmpty { return }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, passage)
        view.context.startActivity(Intent.createChooser(send, null))
    }

    override fun hide() {
        mode?.finish()
    }

    override fun onDestroyActionMode(mode: ActionMode) {
        this.mode = null
    }
}
