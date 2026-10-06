package com.blustroke.app.ui.models

import com.blustroke.app.DownloadState
import com.blustroke.app.Language
import com.blustroke.app.LanguageCoverage
import com.blustroke.app.ModelEntry
import com.blustroke.app.ModelFamily
import com.blustroke.app.ModelMeasurement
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
        name = "Zipformer int8",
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
            listOf(ModelAction.DELETE),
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
    fun `the catalog splits into streaming then 2-pass, order kept`() {
        val first = entry(id = "live-a")
        val pass =
            entry(id = "pass-b").copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.WHISPER,
            )
        val second = entry(id = "live-c")
        val (streaming, offline) = modelGroups(listOf(first, pass, second))

        assertEquals(listOf("live-a", "live-c"), streaming.map { it.id })
        assertEquals(listOf("pass-b"), offline.map { it.id })
    }

    @Test
    fun `numbers prefer this phone's measurement and fall back to the catalog`() {
        val reference = modelNumbers(entry(), measured = null)
        assertEquals(0.09, reference.rtf, 1e-9)
        assertEquals(320.0, reference.rssMb, 1e-9)
        assertFalse(reference.measured)

        val here = modelNumbers(entry(), ModelMeasurement(rtf = 0.12, peakRssMb = 340.0))
        assertEquals(0.12, here.rtf, 1e-9)
        assertEquals(340.0, here.rssMb, 1e-9)
        assertTrue(here.measured)
    }

    @Test
    fun `a measurement without its own numbers falls back field by field`() {
        val noRss = modelNumbers(entry(), ModelMeasurement(rtf = 0.12, peakRssMb = 0.0))
        assertEquals(0.12, noRss.rtf, 1e-9)
        assertEquals(320.0, noRss.rssMb, 1e-9)
        assertTrue(noRss.measured)

        val noRtf = modelNumbers(entry(), ModelMeasurement(rtf = 0.0, peakRssMb = 340.0))
        assertEquals(0.09, noRtf.rtf, 1e-9)
        assertEquals(320.0, noRtf.rssMb, 1e-9)
        assertFalse(noRtf.measured)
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
    fun `only a verified install is selectable`() {
        val e = entry()
        assertTrue(modelRow(e, installed = true, active = false, download = null, error = null).selectable)
        assertFalse(modelRow(e, installed = false, active = false, download = null, error = null).selectable)
        assertFalse(modelRow(e, installed = false, active = false, download = download(e), error = null).selectable)
        assertFalse(modelRow(e, installed = true, active = false, download = null, error = "x").selectable)
    }

    @Test
    fun `a second-pass entry is selectable once installed`() {
        val pass =
            entry(id = "moonshine-base-en-v2").copy(
                mode = ModelMode.TWO_PASS,
                family = ModelFamily.MOONSHINE,
            )

        assertFalse(modelRow(pass, installed = false, active = false, download = null, error = null).selectable)
        val row = modelRow(pass, installed = true, active = false, download = null, error = null)
        assertTrue(row.selectable)
        assertTrue(row.actions.contains(ModelAction.DELETE))
    }
}
