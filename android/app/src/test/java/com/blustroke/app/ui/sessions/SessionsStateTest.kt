package com.blustroke.app.ui.sessions

import com.blustroke.app.DiarizationBundle
import com.blustroke.app.Language
import com.blustroke.app.LanguageCoverage
import com.blustroke.app.ModelEntry
import com.blustroke.app.ModelFamily
import com.blustroke.app.ModelFile
import com.blustroke.app.ModelMode
import com.blustroke.app.SessionMeta
import com.blustroke.app.SessionSettings
import com.blustroke.app.SherpaSession
import java.time.ZoneId
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pins the Sessions screen's pure transitions and labels: what open, new and
 * delete do to the list and the current id, and how a row names its session,
 * its length and its engine — all on the JVM, without a store, a service or
 * Robolectric.
 */
class SessionsStateTest {
    private fun meta(
        id: String,
        started: Long = 1_000L,
        samples: Long = 32_000L,
        name: String? = null,
        engine: String? = null,
    ): SessionMeta =
        SessionMeta(
            id = id,
            startedMillis = started,
            sampleRate = SherpaSession.SAMPLE_RATE,
            samples = samples,
            name = name,
            settings = engine?.let { SessionSettings(null, it, 8, "text") },
        )

    private fun bundle(
        id: String,
        name: String,
    ): DiarizationBundle =
        DiarizationBundle(
            id = id,
            name = name,
            sizeMb = 1,
            rtf = 0.5,
            memoryMb = 100,
            files = listOf(ModelFile("segmentation", "seg.onnx", "sha", "url")),
        )

    @Test
    fun `opening a session makes it current`() {
        val state = SessionsState(sessions = listOf(meta("a"), meta("b")))

        val opened = state.opened("b")

        assertEquals("b", opened.currentId)
        assertEquals(state.sessions, opened.sessions)
    }

    @Test
    fun `a new session drops the current id and keeps the list`() {
        val state = SessionsState(sessions = listOf(meta("a")), currentId = "a")

        val fresh = state.startedNew()

        assertNull(fresh.currentId)
        assertEquals(listOf("a"), fresh.sessions.map { it.id })
    }

    @Test
    fun `closing a session keeps the list and drops the current id`() {
        val state = SessionsState(sessions = listOf(meta("a"), meta("b")), currentId = "a")

        val after = state.closed()

        assertNull(after.currentId)
        assertEquals(listOf("a", "b"), after.sessions.map { it.id })
    }

    @Test
    fun `deleting the current session unbinds it`() {
        val state = SessionsState(sessions = listOf(meta("a"), meta("b")), currentId = "a")

        val after = state.deleted("a")

        assertNull(after.currentId)
        assertEquals(listOf("b"), after.sessions.map { it.id })
    }

    @Test
    fun `deleting another session keeps the current one`() {
        val state = SessionsState(sessions = listOf(meta("a"), meta("b")), currentId = "a")

        val after = state.deleted("b")

        assertEquals("a", after.currentId)
        assertEquals(listOf("a"), after.sessions.map { it.id })
    }

    @Test
    fun `clearing all empties the list and drops the current id`() {
        val state = SessionsState(sessions = listOf(meta("a"), meta("b")), currentId = "a")

        val after = state.cleared()

        assertTrue(after.sessions.isEmpty())
        assertNull(after.currentId)
    }

    @Test
    fun `a reload drops a current id whose session is gone`() {
        val state = SessionsState(sessions = listOf(meta("a")), currentId = "a")

        val reloaded = state.loaded(listOf(meta("b")))

        assertNull(reloaded.currentId)
        assertEquals(listOf("b"), reloaded.sessions.map { it.id })
    }

    @Test
    fun `a reload keeps a current id that is still listed`() {
        val state = SessionsState(sessions = listOf(meta("a")), currentId = "a")

        val reloaded = state.loaded(listOf(meta("a"), meta("b")))

        assertEquals("a", reloaded.currentId)
    }

    @Test
    fun `a pick resolves to the listed row and its position`() {
        val sessions = listOf(meta("a"), meta("b"), meta("c"))

        assertEquals(SessionPick("b", 1), sessionPick(sessions, "b"))
    }

    @Test
    fun `a direct open picks nothing`() {
        assertNull(sessionPick(listOf(meta("a")), null))
    }

    @Test
    fun `a pick whose session is not listed resolves to nothing`() {
        assertNull(sessionPick(listOf(meta("a")), "gone"))
        assertNull(sessionPick(emptyList(), "a"))
    }

    @Test
    fun `the highlight window is a few seconds`() {
        assertTrue(PICK_HIGHLIGHT_MILLIS in 1_000L..10_000L)
    }

    @Test
    fun `the title prefers the name and falls back to the date`() {
        val zone = ZoneId.of("UTC")

        assertEquals("Standup", sessionTitle(meta("a", name = "Standup"), Locale.US, zone))
        assertEquals(sessionDate(1_000L, Locale.US, zone), sessionTitle(meta("a"), Locale.US, zone))
    }

    @Test
    fun `only an unnamed session needs the date in the subtitle`() {
        assertFalse(sessionNamed(meta("a")))
        assertTrue(sessionNamed(meta("a", name = "Standup")))
        assertFalse(sessionNamed(meta("a", name = "   ")))
    }

    @Test
    fun `the duration is a compact rounded clock`() {
        assertEquals("0:32", sessionDuration(31.8f))
        assertEquals("1:01", sessionDuration(60.6f))
        assertEquals("1:02:03", sessionDuration(3723f))
        assertEquals("0:00", sessionDuration(-4f))
    }

    @Test
    fun `the engine falls back from the bundle name to its id`() {
        val bundles = listOf(bundle("engine-a", "Engine A"))

        assertEquals("Engine A", sessionEngine("engine-a", bundles))
        assertEquals("engine-b", sessionEngine("engine-b", bundles))
        assertNull(sessionEngine(null, bundles))
    }

    @Test
    fun `transcribe models keep installed offline entries in catalog order`() {
        val catalog =
            listOf(
                entry("zipformer-en-int8", streaming = true),
                entry("whisper-base-en-int8", streaming = false),
                entry("whisper-small-multi-int8", streaming = false),
            )
        val installed =
            mapOf(
                "zipformer-en-int8" to true,
                "whisper-base-en-int8" to true,
                "whisper-small-multi-int8" to false,
            )

        val models = transcribeModels(catalog, installed)

        assertEquals(listOf("whisper-base-en-int8"), models.map { it.id })
    }

    @Test
    fun `an unverified model is not offered for transcription`() {
        val whisper = entry("whisper-base-en-int8", streaming = false)

        assertTrue(transcribeModels(listOf(whisper), emptyMap()).isEmpty())
    }

    private fun entry(
        id: String,
        streaming: Boolean,
    ) = ModelEntry(
        id = id,
        name = id,
        sizeMb = 100,
        mode = if (streaming) ModelMode.STREAMING else ModelMode.OFFLINE,
        family = if (streaming) ModelFamily.TRANSDUCER else ModelFamily.WHISPER,
        languages = LanguageCoverage(listOf(Language.parse("en")), mixing = false),
        rtf = 0.1,
        memoryMb = 300,
        isDefault = false,
        files = emptyList(),
    )
}
