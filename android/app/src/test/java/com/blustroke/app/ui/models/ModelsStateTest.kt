package com.blustroke.app.ui.models

import com.blustroke.app.DownloadState
import com.blustroke.app.Language
import com.blustroke.app.LanguageCatalog
import com.blustroke.app.LanguageCoverage
import com.blustroke.app.ModelEntry
import com.blustroke.app.ModelFamily
import com.blustroke.app.ModelMode
import com.blustroke.app.R
import com.blustroke.app.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the pure mapping the Models screen renders, without Robolectric. */
class ModelsStateTest {
    private fun entry(
        id: String = "zipformer-en-int8",
        default: Boolean = false,
    ) = ModelEntry(
        id = id,
        name = "Streaming English zipformer int8",
        sizeMb = 73,
        mode = ModelMode.STREAMING,
        family = ModelFamily.TRANSDUCER,
        languages = LanguageCoverage(listOf(Language.parse("en")), mixing = false),
        rtf = 0.09,
        memoryMb = 320,
        isDefault = default,
        files = emptyList(),
    )

    private fun download(
        entry: ModelEntry,
        verifying: Boolean = false,
    ) = DownloadState(entry.id, "encoder.onnx", 10, 100, verifying)

    @Test
    fun `state precedence runs verifying downloading error ready missing`() {
        val e = entry()
        assertEquals(
            ModelRowState.VERIFYING,
            modelRow(e, installed = false, active = false, download = download(e, true), error = null).state,
        )
        assertEquals(
            ModelRowState.DOWNLOADING,
            modelRow(e, installed = false, active = false, download = download(e), error = "boom").state,
        )
        assertEquals(
            ModelRowState.ERROR,
            modelRow(e, installed = false, active = false, download = null, error = "boom").state,
        )
        assertEquals(
            ModelRowState.READY,
            modelRow(e, installed = true, active = false, download = null, error = null).state,
        )
        assertEquals(
            ModelRowState.NOT_DOWNLOADED,
            modelRow(e, installed = false, active = false, download = null, error = null).state,
        )
    }

    @Test
    fun `actions follow the state and never run mid-transfer`() {
        val e = entry()
        assertEquals(
            listOf(ModelAction.DOWNLOAD, ModelAction.DELETE),
            modelRow(e, installed = false, active = false, download = null, error = null).actions,
        )
        assertEquals(
            listOf(ModelAction.RETRY, ModelAction.DELETE),
            modelRow(e, installed = false, active = false, download = null, error = "x").actions,
        )
        assertEquals(
            listOf(ModelAction.ACTIVATE, ModelAction.DELETE),
            modelRow(e, installed = true, active = false, download = null, error = null).actions,
        )
        assertEquals(
            listOf(ModelAction.DELETE),
            modelRow(e, installed = true, active = true, download = null, error = null).actions,
        )
        assertEquals(
            emptyList<ModelAction>(),
            modelRow(e, installed = false, active = false, download = download(e), error = null).actions,
        )
        assertEquals(
            emptyList<ModelAction>(),
            modelRow(e, installed = false, active = false, download = download(e, true), error = null).actions,
        )
    }

    @Test
    fun `the default entry never offers delete`() {
        val d = entry(default = true)
        assertFalse(modelRow(d, installed = false, active = false, download = null, error = null).actions.contains(ModelAction.DELETE))
        assertFalse(modelRow(d, installed = true, active = false, download = null, error = null).actions.contains(ModelAction.DELETE))
        assertFalse(modelRow(d, installed = false, active = false, download = null, error = "x").actions.contains(ModelAction.DELETE))
    }

    @Test
    fun `the active flag is separate from the state`() {
        val e = entry()
        val row = modelRow(e, installed = false, active = true, download = null, error = null)
        assertEquals(ModelRowState.NOT_DOWNLOADED, row.state)
        assertTrue(row.active)
    }

    @Test
    fun `progress percent clamps and tolerates an unknown total`() {
        assertEquals(50, progressPercent(1_500_000, 3_000_000))
        assertEquals(100, progressPercent(5, 2))
        assertEquals(0, progressPercent(0, 3_000_000))
        assertNull(progressPercent(10, 0))
    }

    @Test
    fun `bytes label shows the total only when known`() {
        assertEquals("1.5 / 3.0 MB", modelBytes(1_500_000, 3_000_000))
        assertEquals("1.5 MB", modelBytes(1_500_000, 0))
    }

    @Test
    fun `labels glyphs and tones are stable`() {
        assertEquals(R.string.model_state_not_downloaded, modelLabel(ModelRowState.NOT_DOWNLOADED))
        assertEquals(R.string.model_state_downloading, modelLabel(ModelRowState.DOWNLOADING))
        assertEquals(R.string.model_state_verifying, modelLabel(ModelRowState.VERIFYING))
        assertEquals(R.string.model_state_ready, modelLabel(ModelRowState.READY))
        assertEquals(R.string.model_state_error, modelLabel(ModelRowState.ERROR))

        assertEquals("–", modelGlyph(ModelRowState.NOT_DOWNLOADED))
        assertEquals("↓", modelGlyph(ModelRowState.DOWNLOADING))
        assertEquals("i", modelGlyph(ModelRowState.VERIFYING))
        assertEquals("✓", modelGlyph(ModelRowState.READY))
        assertEquals("!", modelGlyph(ModelRowState.ERROR))

        assertEquals(ModelTone.NEUTRAL, modelTone(ModelRowState.NOT_DOWNLOADED))
        assertEquals(ModelTone.INFO, modelTone(ModelRowState.DOWNLOADING))
        assertEquals(ModelTone.INFO, modelTone(ModelRowState.VERIFYING))
        assertEquals(ModelTone.SUCCESS, modelTone(ModelRowState.READY))
        assertEquals(ModelTone.ERROR, modelTone(ModelRowState.ERROR))
    }

    @Test
    fun `meta line names size mode language rtf and ram`() {
        val names = LanguageCatalog.parse("en English")
        assertEquals(
            UiText(R.string.models_meta, 73, "streaming", "English", 0.09, 320),
            modelMeta(entry(), names),
        )
    }

    @Test
    fun `delete wording names the entry`() {
        assertEquals(R.string.model_delete_title, DELETE_TITLE)
        assertEquals(UiText(R.string.model_delete_message, "Zipformer"), deleteMessage("Zipformer"))
    }

    @Test
    fun `the note tracks whether a model is ready`() {
        assertEquals(R.string.models_note_ready, modelsNote(anyReady = true))
        assertEquals(R.string.models_note_none, modelsNote(anyReady = false))
    }

    @Test
    fun `a second-pass entry can be deleted but never activated`() {
        val pass =
            entry(id = "moonshine-base-en-v2").copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )
        val row = modelRow(pass, installed = true, active = false, download = null, error = null)

        assertEquals(ModelRowState.READY, row.state)
        assertFalse(row.actions.contains(ModelAction.ACTIVATE))
        assertTrue(row.actions.contains(ModelAction.DELETE))
    }
}
