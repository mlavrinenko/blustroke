package com.blustroke.app.ui.dictate

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.getSelectedText
import androidx.compose.ui.text.style.TextDecoration
import com.blustroke.app.DiarizationFormat
import com.blustroke.app.DictationBus
import com.blustroke.app.LinkState
import com.blustroke.app.PAIRING_WINDOW_MS
import com.blustroke.app.PairingStatus
import com.blustroke.app.R
import com.blustroke.app.RecognizedWord
import com.blustroke.app.SendEvent
import com.blustroke.app.SendOutcome
import com.blustroke.app.SessionRef
import com.blustroke.app.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

private val SEND_BADGE = SendBadge(Color(0xFF332211), Color.White)

/** Two speakers and a send between them, the shape both styling tests need. */
private fun speakerDisplay(outcome: SendOutcome = SendOutcome.SENT): TranscriptDisplay =
    interleaveTranscript(
        "Hello there",
        listOf(
            RecognizedWord("HELLO", 0f, 1f, speaker = 1),
            RecognizedWord("THERE", 2f, 3f, speaker = 2),
        ),
        listOf(SendEvent(1.5f, "Enter", outcome)),
    )

/** Pins the pure mapping the Dictate screen renders, without Robolectric. */
class DictateStateTest {
    @Test
    fun `sharing keeps only the selected passage as dictation grows and clears it on revision`() {
        val selected = TextFieldValue("one two", TextRange(7, 4))
        val longer = selected.withTranscript(AnnotatedString("one two three"))
        assertEquals("two", longer.getSelectedText().text)
        assertEquals(TextRange.Zero, longer.withTranscript(AnnotatedString("one six three")).selection)
        assertEquals(TextRange.Zero, longer.withTranscript(AnnotatedString("")).selection)
    }

    @Test
    fun `the pairing card only shows progress during the pair flow`() {
        val waiting = pairingProgress(LinkState.AwaitingWindow)
        assertEquals(R.string.pairing_hold_sw1, waiting?.instruction)

        val pairing = pairingProgress(LinkState.Pairing(0L))
        assertEquals(R.string.pairing_confirm_phone, pairing?.instruction)
        assertEquals(PAIRING_WINDOW_MS, pairing?.windowMs)

        assertEquals(null, pairingProgress(LinkState.Idle))
        assertEquals(null, pairingProgress(LinkState.NeedsPairing(PairingStatus.UNBONDED)))
        assertEquals(null, pairingProgress(LinkState.Linked(protocolVersion = 4)))
    }

    @Test
    fun `the pairing countdown only runs while the window is open`() {
        val opened = 1_000L
        assertEquals(PAIRING_WINDOW_MS, pairingWindowRemainingMs(LinkState.Pairing(opened), opened))
        assertEquals(20_000L, pairingWindowRemainingMs(LinkState.Pairing(opened), opened + 10_000))
        assertEquals(0L, pairingWindowRemainingMs(LinkState.Pairing(opened), opened + 90_000))
        assertNull(pairingWindowRemainingMs(LinkState.Linked(protocolVersion = 4), opened))
        assertNull(pairingWindowRemainingMs(LinkState.AwaitingWindow, opened))
    }

    @Test
    fun `chip precedence runs no-dongle searching link firmware linked`() {
        assertEquals(ChipNoun.NO_DONGLE, chipState(LinkState.Idle).noun)
        assertEquals(ChipNoun.SEARCHING, chipState(LinkState.Scanning).noun)
        assertEquals(ChipNoun.SEARCHING, chipState(LinkState.Connecting).noun)
        assertEquals(ChipNoun.NO_LINK, chipState(LinkState.Pairing()).noun)
        assertEquals(ChipNoun.NO_LINK, chipState(LinkState.Failed(UiText(R.string.link_error_no_dongle))).noun)
        assertEquals(ChipNoun.OLD_FIRMWARE, chipState(LinkState.Linked(protocolVersion = 0)).noun)
        assertEquals(ChipNoun.LINKED, chipState(LinkState.Linked(protocolVersion = 1)).noun)
    }

    @Test
    fun `the pill tap follows the link state`() {
        assertEquals(PillTap.CONNECT, pillTap(LinkState.Idle))
        assertEquals(PillTap.CONNECT, pillTap(LinkState.Failed(UiText(R.string.link_error_timeout))))
        assertEquals(PillTap.DISCONNECT, pillTap(LinkState.Linked(4)))
        assertEquals(PillTap.PAIR, pillTap(LinkState.NeedsPairing(PairingStatus.UNBONDED, 4)))
        assertEquals(PillTap.NONE, pillTap(LinkState.Scanning))
        assertEquals(PillTap.NONE, pillTap(LinkState.AwaitingWindow))
        assertEquals(PillTap.NONE, pillTap(LinkState.Pairing()))
    }

    @Test
    fun `the pairing card shows the dongle's own state`() {
        assertEquals(ChipNoun.NO_DONGLE, pairingNoun(LinkState.Idle))
        assertEquals(ChipNoun.LINKED, pairingNoun(LinkState.Linked(4)))
        assertEquals(ChipNoun.PAIR_NEEDED, pairingNoun(LinkState.NeedsPairing(PairingStatus.UNBONDED, 4)))
        assertEquals(ChipNoun.NO_LINK, pairingNoun(LinkState.Failed(UiText(R.string.link_error_timeout))))
    }

    @Test
    fun `unload is enabled only for a held model with no live session`() {
        assertTrue(unloadEnabled(DictationBus.Phase.IDLE, modelHeld = true))
        assertTrue(unloadEnabled(DictationBus.Phase.ERROR, modelHeld = true))
        assertFalse(unloadEnabled(DictationBus.Phase.IDLE, modelHeld = false))
        assertFalse(unloadEnabled(DictationBus.Phase.STARTING, modelHeld = true))
        assertFalse(unloadEnabled(DictationBus.Phase.LISTENING, modelHeld = true))
    }

    @Test
    fun `the pair flow reads as no link while it runs`() {
        assertEquals(ChipNoun.PAIR_NEEDED, chipState(LinkState.NeedsPairing(PairingStatus.FOREIGN, 4)).noun)
        assertEquals(ChipNoun.NO_LINK, chipState(LinkState.AwaitingWindow).noun)
        assertEquals(ChipNoun.NO_LINK, chipState(LinkState.Pairing()).noun)
        assertEquals(R.string.link_word_no_link, linkWord(LinkState.AwaitingWindow))
        assertEquals(R.string.link_word_no_link, linkWord(LinkState.Pairing()))
    }

    @Test
    fun `only searching pulses`() {
        assertTrue(chipState(LinkState.Scanning).pulses)
        assertTrue(chipState(LinkState.Connecting).pulses)
        assertFalse(chipState(LinkState.Linked(1)).pulses)
        assertFalse(chipState(LinkState.Idle).pulses)
        assertFalse(chipState(LinkState.Linked(0)).pulses)
    }

    @Test
    fun `warning and error nouns use the triangle and bang`() {
        val old = chipState(LinkState.Linked(0))
        assertEquals(ChipShape.TRIANGLE, old.shape)
        assertEquals(ChipGlyph.BANG, old.glyph)
        assertEquals(ChipTone.WARNING, old.tone)
        val linked = chipState(LinkState.Linked(1))
        assertEquals(ChipShape.ROUND, linked.shape)
        assertEquals(ChipGlyph.CHECK, linked.glyph)
        assertEquals(ChipTone.SUCCESS, linked.tone)
    }

    @Test
    fun `delete last phrase is host-and-local, local or disabled`() {
        assertEquals(UndoMode.HOST_AND_LOCAL, undoMode(DictationBus.Phase.LISTENING, linked = true))
        assertEquals(UndoMode.LOCAL_ONLY, undoMode(DictationBus.Phase.LISTENING, linked = false))
        assertEquals(UndoMode.DISABLED, undoMode(DictationBus.Phase.PAUSED, linked = true))
        assertEquals(UndoMode.DISABLED, undoMode(DictationBus.Phase.IDLE, linked = true))
        assertTrue(undoEnabled(DictationBus.Phase.LISTENING, linked = false))
        assertFalse(undoEnabled(DictationBus.Phase.PAUSED, linked = true))
    }

    @Test
    fun `the paused delete row carries its reason`() {
        assertEquals(R.string.undo_phrase_paused, undoLabel(DictationBus.Phase.PAUSED))
        assertEquals(R.string.undo_phrase, undoLabel(DictationBus.Phase.LISTENING))
    }

    @Test
    fun `chip noun and listen verb never share a word`() {
        val nouns = ChipNoun.entries.map(::chipLabel).toSet()
        val verbs = ListenVerb.entries.map(::listenLabel).toSet()
        assertTrue((nouns intersect verbs).isEmpty())
    }

    @Test
    fun `listen verbs map the session phase`() {
        assertEquals(ListenVerb.LISTENING, listenVerb(DictationBus.Phase.LISTENING))
        assertEquals(ListenVerb.STARTING, listenVerb(DictationBus.Phase.STARTING))
        assertEquals(ListenVerb.LISTEN, listenVerb(DictationBus.Phase.IDLE))
        assertEquals(ListenVerb.PAUSED, listenVerb(DictationBus.Phase.PAUSED))
        assertEquals(ListenVerb.LISTEN, listenVerb(DictationBus.Phase.ERROR))
    }

    @Test
    fun `the live verb pauses and the paused verb resumes`() {
        assertEquals(R.string.pause, listenLabel(ListenVerb.LISTENING))
        assertEquals(R.string.resume, listenLabel(ListenVerb.PAUSED))
    }

    @Test
    fun `the starting wash fills only the starting verb`() {
        assertTrue(startingProgressVisible(ListenVerb.STARTING))
        assertFalse(startingProgressVisible(ListenVerb.LISTEN))
        assertFalse(startingProgressVisible(ListenVerb.LISTENING))
        assertFalse(startingProgressVisible(ListenVerb.PAUSED))
    }

    @Test
    fun `the starting fill is the measured fraction, or null to sweep`() {
        assertEquals(0.25f, startingFill(ListenVerb.STARTING, 0.25f))
        assertEquals(1f, startingFill(ListenVerb.STARTING, 1.4f))
        assertNull(startingFill(ListenVerb.STARTING, null))
        assertNull(startingFill(ListenVerb.LISTEN, 0.5f))
        assertNull(startingFill(ListenVerb.LISTENING, 0.5f))
    }

    @Test
    fun `audio is live only while starting or listening`() {
        assertTrue(audioLive(DictationBus.Phase.STARTING))
        assertTrue(audioLive(DictationBus.Phase.LISTENING))
        assertFalse(audioLive(DictationBus.Phase.IDLE))
        assertFalse(audioLive(DictationBus.Phase.PAUSED))
        assertFalse(audioLive(DictationBus.Phase.ERROR))
    }

    @Test
    fun `listen is enabled exactly when the model is ready`() {
        assertTrue(listenEnabled(modelReady = true))
        assertFalse(listenEnabled(modelReady = false))
    }

    @Test
    fun `follow buffer is inclusive at 150px`() {
        assertTrue(isFollowing(0))
        assertTrue(isFollowing(150))
        assertFalse(isFollowing(151))
        assertTrue(isFollowing(200, bufferPx = 250))
    }

    @Test
    fun `added words counts growth and ignores rewrites`() {
        assertEquals(2, addedWords("hello", "hello world again"))
        assertEquals(0, addedWords("hello world", "hello there"))
        assertEquals(0, addedWords("hello there", "hello"))
        assertEquals(0, addedWords("", ""))
    }

    @Test
    fun `scrolling away stops the follow and resets unseen at the bottom`() {
        val reading = onTranscriptScroll(TranscriptFollow(), distanceToBottomPx = 400)
        assertFalse(reading.following)
        assertEquals(0, reading.unseen)

        val back = onTranscriptScroll(reading.copy(unseen = 7), distanceToBottomPx = 20)
        assertTrue(back.following)
        assertEquals(0, back.unseen)
    }

    @Test
    fun `the jump pill follows the position, not the unseen count`() {
        assertFalse(jumpPillVisible(TranscriptFollow()))
        assertFalse(jumpPillVisible(TranscriptFollow(following = true, unseen = 4)))
        assertTrue(jumpPillVisible(TranscriptFollow(following = false)))
        assertTrue(jumpPillVisible(TranscriptFollow(following = false, unseen = 3)))
    }

    @Test
    fun `reading grows the unseen count while following never does`() {
        val reading = TranscriptFollow(following = false, previous = "hello")
        val first = onTranscriptText(reading, "hello world")
        assertEquals(1, first.unseen)
        assertEquals("hello world", first.previous)
        val second = onTranscriptText(first, "hello world again")
        assertEquals(2, second.unseen)

        val following = onTranscriptText(TranscriptFollow(previous = "hello"), "hello world")
        assertTrue(following.following)
        assertEquals(0, following.unseen)
    }

    @Test
    fun `clearing the transcript resets the follow and the unseen counter`() {
        val pill = TranscriptFollow(following = false, unseen = 9, previous = "hello world")
        val cleared = onTranscriptText(pill, "")
        assertTrue(cleared.following)
        assertEquals(0, cleared.unseen)
        assertEquals("", cleared.previous)
    }

    @Test
    fun `copy toast is skipped from android 13 up`() {
        assertTrue(copyNeedsToast(32))
        assertFalse(copyNeedsToast(33))
        assertFalse(copyNeedsToast(36))
    }

    @Test
    fun `the save name stamps the minute so saves never overwrite`() {
        val zone = ZoneId.of("UTC")
        assertEquals(
            "blustroke-transcript-20260101-0000.txt",
            transcriptFileName(Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(), zone),
        )
        assertEquals(
            "blustroke-transcript-20260919-1430.txt",
            transcriptFileName(Instant.parse("2026-09-19T14:30:59Z").toEpochMilli(), zone),
        )
    }

    @Test
    fun `sheet words follow the link state`() {
        assertEquals(R.string.link_word_linked, linkWord(LinkState.Linked(1)))
        assertEquals(R.string.link_word_searching, linkWord(LinkState.Scanning))
        assertEquals(R.string.link_word_no_dongle, linkWord(LinkState.Idle))
        assertEquals(R.string.link_word_no_link, linkWord(LinkState.Failed(UiText(R.string.link_error_timeout))))
        assertEquals(R.string.bond_word_bonded, bondWord(LinkState.Linked(1)))
        assertEquals(R.string.bond_word_not_bonded, bondWord(LinkState.NeedsPairing(PairingStatus.UNBONDED, 4)))
        assertEquals(UiText(R.string.firmware_word_all, 2), firmwareWord(LinkState.Linked(2)))
        assertEquals(UiText(R.string.firmware_word_chords, 1), firmwareWord(LinkState.Linked(1)))
        assertEquals(UiText(R.string.firmware_word_old), firmwareWord(LinkState.Linked(0)))
        assertEquals(UiText(R.string.firmware_word_old), firmwareWord(LinkState.Idle))
    }

    @Test
    fun `colouring paints labelled words and leaves the rest plain`() {
        val words =
            listOf(
                RecognizedWord("HELLO", 0f, 1f, speaker = 1),
                RecognizedWord("THERE", 1f, 2f, speaker = 1),
                RecognizedWord("BYE", 2.5f, 3f, speaker = 2),
                RecognizedWord("SOON", 3f, 3.5f, speaker = null),
            )

        val display = interleaveTranscript("Hello there bye soon", words, emptyList())
        val annotated = annotatedTranscript(display, listOf(Color.Red, Color.Green)) { SEND_BADGE }

        assertEquals("Hello there bye soon", annotated.text)
        assertEquals(
            listOf(
                Triple(0, 5, Color.Red),
                Triple(6, 11, Color.Red),
                Triple(12, 15, Color.Green),
            ),
            annotated.spanStyles.map { Triple(it.start, it.end, it.item.color) },
        )
    }

    @Test
    fun `colouring cycles the palette and needs words`() {
        val words = listOf(RecognizedWord("ONE", 0f, 1f, speaker = 3))

        val one = interleaveTranscript("One", words, emptyList())
        assertEquals(
            listOf(Color.Red),
            annotatedTranscript(one, listOf(Color.Red, Color.Green)) { SEND_BADGE }.spanStyles.map { it.item.color },
        )
        assertTrue(annotatedTranscript(one, emptyList()) { SEND_BADGE }.spanStyles.isEmpty())
        val empty = interleaveTranscript("", emptyList(), emptyList())
        assertTrue(annotatedTranscript(empty, listOf(Color.Red)) { SEND_BADGE }.spanStyles.isEmpty())
    }

    @Test
    fun `a send before the first word leads the display`() {
        val words = listOf(RecognizedWord("HELLO", 1f, 2f))
        val display = interleaveTranscript("Hello", words, listOf(SendEvent(0f, "Enter", SendOutcome.SENT)))

        assertEquals("$SEND_GLYPH Enter Hello", display.text)
        assertEquals(
            listOf("$SEND_GLYPH Enter", "Hello"),
            display.spans.map { display.text.substring(it.start, it.end) },
        )
    }

    @Test
    fun `a send between two words sits at its clock`() {
        val words = listOf(RecognizedWord("HELLO", 0f, 1f), RecognizedWord("THERE", 1f, 2f))
        val display = interleaveTranscript("Hello there", words, listOf(SendEvent(0.5f, "Tab", SendOutcome.SENT)))

        assertEquals("Hello $SEND_GLYPH Tab there", display.text)
    }

    @Test
    fun `a send after the last word trails the display`() {
        val words = listOf(RecognizedWord("HELLO", 0f, 1f))
        val display = interleaveTranscript("Hello", words, listOf(SendEvent(5f, "Enter", SendOutcome.SENT)))

        assertEquals("Hello $SEND_GLYPH Enter", display.text)
    }

    @Test
    fun `several sends in one gap keep clock then array order`() {
        val words = listOf(RecognizedWord("HELLO", 0f, 1f), RecognizedWord("THERE", 2f, 3f))
        val sends =
            listOf(
                SendEvent(1.5f, "B", SendOutcome.SENT),
                SendEvent(1.5f, "A", SendOutcome.SENT),
            )

        assertEquals(
            "Hello $SEND_GLYPH B $SEND_GLYPH A there",
            interleaveTranscript("Hello there", words, sends).text,
        )
    }

    @Test
    fun `sends order by clock before the ledger order`() {
        val words = listOf(RecognizedWord("HELLO", 0f, 1f), RecognizedWord("THERE", 3f, 4f))
        val sends =
            listOf(
                SendEvent(2f, "late", SendOutcome.SENT),
                SendEvent(1f, "early", SendOutcome.SENT),
            )

        assertEquals(
            "Hello $SEND_GLYPH early $SEND_GLYPH late there",
            interleaveTranscript("Hello there", words, sends).text,
        )
    }

    @Test
    fun `a send between words keeps each speaker span`() {
        val display = speakerDisplay()

        val speech = display.spans.filterIsInstance<SpeechSpan>()
        assertEquals(listOf(1, 2), speech.map { it.speaker })
        assertEquals(listOf("Hello", "there"), speech.map { display.text.substring(it.start, it.end) })
    }

    @Test
    fun `a send with no words still renders a badge`() {
        val display = interleaveTranscript("", emptyList(), listOf(SendEvent(0f, "Enter", SendOutcome.NO_LINK)))

        assertEquals("$SEND_GLYPH Enter", display.text)
        assertTrue(display.spans.single() is SendSpan)
    }

    @Test
    fun `no sends leaves the stored text untouched`() {
        val words =
            listOf(
                RecognizedWord("HELLO", 0f, 1f),
                RecognizedWord(",", 1f, 1.1f),
                RecognizedWord("WORLD", 1.1f, 2f),
            )

        assertEquals("Hello, world", interleaveTranscript("Hello, world", words, emptyList()).text)
    }

    @Test
    fun `send badges take their own style while words keep their colour`() {
        val display = speakerDisplay(SendOutcome.FAILED)
        val annotated = annotatedTranscript(display, listOf(Color.Red, Color.Green)) { SEND_BADGE }

        assertEquals(display.text, annotated.text)
        val badge = annotated.spanStyles.single { it.item.background == SEND_BADGE.background }
        assertEquals("$SEND_GLYPH Enter", annotated.text.substring(badge.start, badge.end))
        assertEquals(SEND_BADGE.tint, badge.item.color)
        assertEquals(
            listOf(Color.Red, Color.Green),
            annotated.spanStyles.filter { it.item.background == Color.Unspecified }.map { it.item.color },
        )
    }

    @Test
    fun `an overlap word is underlined and takes no palette colour`() {
        val words =
            listOf(
                RecognizedWord("BOTH", 0f, 1f, speaker = null, overlap = true),
                RecognizedWord("THERE", 1f, 2f, speaker = 2),
            )
        val display = interleaveTranscript("Both there", words, emptyList())
        assertEquals(listOf(true, false), display.spans.filterIsInstance<SpeechSpan>().map { it.overlap })

        val annotated = annotatedTranscript(display, listOf(Color.Red, Color.Green)) { SEND_BADGE }

        val overlap = annotated.spanStyles.single { it.start == 0 }
        assertEquals(TextDecoration.Underline, overlap.item.textDecoration)
        assertEquals(Color.Unspecified, overlap.item.color)
        val second = annotated.spanStyles.single { it.start == 5 }
        assertEquals(Color.Green, second.item.color)
    }

    @Test
    fun `speaker labels gate the diarization export`() {
        assertFalse(hasSpeakerLabels(listOf(RecognizedWord("ONE", 0f, 1f))))
        assertTrue(hasSpeakerLabels(listOf(RecognizedWord("ONE", 0f, 1f, speaker = 2))))
        assertTrue(hasSpeakerLabels(listOf(RecognizedWord("ONE", 0f, 1f, overlap = true))))
        assertFalse(hasSpeakerLabels(emptyList()))
    }

    @Test
    fun `the diarization name follows the chosen format`() {
        val zone = ZoneId.of("UTC")
        val at = Instant.parse("2026-09-19T14:30:59Z").toEpochMilli()

        assertEquals(
            "blustroke-diarization-20260919-1430.txt",
            diarizationFileName(at, DiarizationFormat.TEXT, zone),
        )
        assertEquals(
            "blustroke-diarization-20260919-1430.json",
            diarizationFileName(at, DiarizationFormat.JSON, zone),
        )
    }

    @Test
    fun `the session line hides until a session has spoken`() {
        val ref = SessionRef("session-1", null, 1_000L)
        assertFalse(sessionLineVisible(DictationBus.State()))
        assertFalse(sessionLineVisible(DictationBus.State(session = ref)))
        assertTrue(sessionLineVisible(DictationBus.State(session = ref, text = "hello")))
        assertFalse(sessionLineVisible(DictationBus.State(text = "hello")))
        assertTrue(
            sessionLineVisible(
                DictationBus.State(session = ref, sends = listOf(SendEvent(0f, "Enter", SendOutcome.SENT))),
            ),
        )
    }

    @Test
    fun `close is offered exactly while the session line is`() {
        val ref = SessionRef("session-1", null, 1_000L)
        assertFalse(closeOffered(DictationBus.State()))
        assertFalse(closeOffered(DictationBus.State(session = ref)))
        assertTrue(closeOffered(DictationBus.State(session = ref, text = "hello")))
        assertTrue(
            closeOffered(
                DictationBus.State(session = ref, sends = listOf(SendEvent(0f, "Enter", SendOutcome.SENT))),
            ),
        )
    }

    @Test
    fun `an unsaved transcript can still be closed`() {
        val state = DictationBus.State(session = SessionRef(null, null, 1_000L), text = "hello")
        assertTrue(closeOffered(state))
        assertFalse(closeOffered(clearedByClose(state)))
    }

    @Test
    fun `close stops the mic only while it is live`() {
        assertTrue(closeStopsMic(DictationBus.State(phase = DictationBus.Phase.STARTING)))
        assertTrue(closeStopsMic(DictationBus.State(phase = DictationBus.Phase.LISTENING)))
        assertFalse(closeStopsMic(DictationBus.State(phase = DictationBus.Phase.PAUSED)))
        assertFalse(closeStopsMic(DictationBus.State(phase = DictationBus.Phase.IDLE)))
        assertFalse(closeStopsMic(DictationBus.State(phase = DictationBus.Phase.ERROR)))
    }

    @Test
    fun `close clears the session and everything it put on screen`() {
        val state =
            DictationBus.State(
                phase = DictationBus.Phase.PAUSED,
                text = "hello there",
                words = listOf(RecognizedWord("HELLO", 0f, 1f, speaker = 1)),
                sends = listOf(SendEvent(0f, "Enter", SendOutcome.SENT)),
                sessionSeconds = 4.5f,
                link = LinkState.Linked(protocolVersion = 4),
                session = SessionRef("session-1", "Meeting", 1_000L),
                message = "note",
                metrics = DictationBus.Metrics(rtf = 1.0, peakRssMb = 512.0),
                startingProgress = 0.5f,
                modelHeld = true,
                diarizing = true,
                diarizeProgress = 0.25f,
            )

        val closed = clearedByClose(state)

        assertEquals(DictationBus.Phase.IDLE, closed.phase)
        assertEquals("", closed.text)
        assertTrue(closed.words.isEmpty())
        assertTrue(closed.sends.isEmpty())
        assertEquals(0f, closed.sessionSeconds)
        assertNull(closed.session)
        assertEquals("", closed.message)
        assertEquals(DictationBus.Metrics(), closed.metrics)
        assertNull(closed.startingProgress)
        assertFalse(closed.diarizing)
        assertNull(closed.diarizeProgress)
        // Close leaves the link and a held model alone.
        assertEquals(state.link, closed.link)
        assertTrue(closed.modelHeld)
    }

    @Test
    fun `close from a live or failed session still lands cold`() {
        assertEquals(
            DictationBus.Phase.IDLE,
            clearedByClose(DictationBus.State(phase = DictationBus.Phase.LISTENING)).phase,
        )
        assertEquals(
            DictationBus.Phase.IDLE,
            clearedByClose(DictationBus.State(phase = DictationBus.Phase.ERROR)).phase,
        )
    }

    @Test
    fun `the session dot is filled while live and hollow while paused`() {
        assertTrue(sessionDotFilled(DictationBus.Phase.STARTING))
        assertTrue(sessionDotFilled(DictationBus.Phase.LISTENING))
        assertFalse(sessionDotFilled(DictationBus.Phase.PAUSED))
        assertFalse(sessionDotFilled(DictationBus.Phase.IDLE))
        assertFalse(sessionDotFilled(DictationBus.Phase.ERROR))
    }

    @Test
    fun `the session identity prefers the stored name and dates the rest`() {
        val at = Instant.parse("2026-09-19T14:30:00Z").toEpochMilli()
        val zone = ZoneId.of("UTC")
        assertEquals("Meeting", sessionIdentity(SessionRef("id", "Meeting", at), Locale.US, zone))

        val dated = sessionIdentity(SessionRef("id", null, at), Locale.US, zone)
        assertTrue(dated.isNotEmpty())
        assertEquals(dated, sessionIdentity(SessionRef("id", "  ", at), Locale.US, zone))
    }

    @Test
    fun `the session age advances while paused and never goes negative`() {
        val at = Instant.parse("2026-09-19T14:30:00Z").toEpochMilli()
        val ref = SessionRef("id", null, at)
        assertEquals("0:05", sessionAge(ref, at + 5_000))
        assertEquals("1:00", sessionAge(ref, at + 60_000))
        assertEquals("0:00", sessionAge(ref, at - 1_000))
    }
}
