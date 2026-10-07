package com.blustroke.app.ui.models

import com.blustroke.app.DownloadState
import com.blustroke.app.Language
import com.blustroke.app.LanguageCoverage
import com.blustroke.app.ModelEntry
import com.blustroke.app.ModelFamily
import com.blustroke.app.ModelMeasurement
import com.blustroke.app.ModelMeasurements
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
    fun `the catalog splits into streaming then offline, order kept`() {
        val first = entry(id = "live-a")
        val pass =
            entry(id = "pass-b").copy(
                mode = ModelMode.OFFLINE,
                family = ModelFamily.WHISPER,
            )
        val second = entry(id = "live-c")
        val (streaming, offline) = modelGroups(listOf(first, pass, second))

        assertEquals(listOf("live-a", "live-c"), streaming.map { it.id })
        assertEquals(listOf("pass-b"), offline.map { it.id })
    }

    @Test
    fun `rtf lines keep the live and probe numbers apart`() {
        val both =
            rtfLines(
                entry(),
                ModelMeasurements(
                    live = ModelMeasurement(rtf = 0.26, peakRssMb = 645.0),
                    probe = ModelMeasurement(rtf = 0.11, peakRssMb = 345.0),
                ),
            )
        assertEquals(listOf(RtfSource.LIVE, RtfSource.PROBE), both.map { it.source })
        assertEquals(0.26, both[0].rtf, 1e-9)
        assertEquals(0.11, both[1].rtf, 1e-9)

        val probeOnly = rtfLines(entry(), ModelMeasurements(probe = ModelMeasurement(rtf = 0.11, peakRssMb = 345.0)))
        assertEquals(listOf(RtfSource.PROBE), probeOnly.map { it.source })
    }

    @Test
    fun `rtf lines fall back to the catalog reference`() {
        val none = rtfLines(entry(), measurements = null)
        assertEquals(listOf(RtfSource.CATALOG), none.map { it.source })
        assertEquals(0.09, none.single().rtf, 1e-9)

        val empty = rtfLines(entry(), ModelMeasurements())
        assertEquals(listOf(RtfSource.CATALOG), empty.map { it.source })
    }

    @Test
    fun `ram prefers the live peak then the probe then the catalog`() {
        val both =
            ModelMeasurements(
                live = ModelMeasurement(rtf = 0.26, peakRssMb = 645.0),
                probe = ModelMeasurement(rtf = 0.11, peakRssMb = 345.0),
            )
        assertEquals(645.0, ramMb(entry(), both), 1e-9)
        assertEquals(345.0, ramMb(entry(), ModelMeasurements(probe = ModelMeasurement(rtf = 0.11, peakRssMb = 345.0))), 1e-9)
        assertEquals(320.0, ramMb(entry(), null), 1e-9)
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
    fun `an offline entry keeps its row state and delete action`() {
        val pass =
            entry(id = "moonshine-base-en-v2").copy(
                mode = ModelMode.OFFLINE,
                family = ModelFamily.MOONSHINE,
            )

        assertFalse(modelRow(pass, installed = false, active = false, download = null, error = null).selectable)
        val row = modelRow(pass, installed = true, active = false, download = null, error = null)
        assertTrue(row.selectable)
        assertTrue(row.actions.contains(ModelAction.DELETE))
    }
}
