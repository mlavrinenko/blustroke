package com.blustroke.app.ui.dictate

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.blustroke.app.DiarizationExport
import com.blustroke.app.DiarizationFormat
import com.blustroke.app.DictationBus
import com.blustroke.app.EXTENDED_MODIFIER_VERSION
import com.blustroke.app.LinkState
import com.blustroke.app.PAIRING_WINDOW_MS
import com.blustroke.app.R
import com.blustroke.app.RecognizedWord
import com.blustroke.app.SendEvent
import com.blustroke.app.SendOutcome
import com.blustroke.app.SessionRef
import com.blustroke.app.WordTimeline
import com.blustroke.app.chordSupported
import com.blustroke.app.ui.UiText
import com.blustroke.app.ui.sessions.sessionDate
import com.blustroke.app.ui.sessions.sessionDuration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The pure Dictate-screen state model: the dongle pill's link noun, the Listen
// verb, the follow-bottom decision, the Delete last phrase rule, the copy
// confirmation rule, the save names and the colouring of the transcript. No
// Android framework or composition types, so the JVM tests pin the precedence
// the screen renders without Robolectric.

/**
 * The dongle pill is the link control: its noun never carries model readiness
 * (Listen does) and never the action verb. It is also the chip the pairing
 * card borrows.
 */
enum class ChipNoun { LINKED, SEARCHING, NO_DONGLE, NO_LINK, PAIR_NEEDED, OLD_FIRMWARE }

/** The dot's shape, paired with a glyph so state is never colour alone. */
enum class ChipShape { ROUND, SQUARE, TRIANGLE }

/** The glyph inside the dot. */
enum class ChipGlyph(
    val symbol: String,
) {
    CHECK("✓"),
    INFO("i"),
    DASH("–"),
    BANG("!"),
}

/** The semantic colour role the chip paints itself with. */
enum class ChipTone { SUCCESS, INFO, OUTLINE, ERROR, WARNING }

/** The chip's full visual state: noun, dot shape, glyph, tone and pulse. */
data class ChipState(
    val noun: ChipNoun,
    val shape: ChipShape,
    val glyph: ChipGlyph,
    val tone: ChipTone,
    val pulses: Boolean,
)

/**
 * Maps the link to the pill's precedence: no dongle, searching, a failed or
 * pairing link, old firmware, then linked. Model readiness is deliberately not
 * here — it gates Listen alone, so the pill never changes with the mic. Only
 * searching pulses: a pulse means work in progress, and the steady linked pill
 * no longer rides the dictation clock.
 */
fun chipState(link: LinkState): ChipState =
    when (link) {
        LinkState.Idle -> {
            ChipState(
                ChipNoun.NO_DONGLE,
                ChipShape.SQUARE,
                ChipGlyph.DASH,
                ChipTone.OUTLINE,
                pulses = false,
            )
        }

        LinkState.Scanning, LinkState.Connecting -> {
            ChipState(
                ChipNoun.SEARCHING,
                ChipShape.SQUARE,
                ChipGlyph.INFO,
                ChipTone.INFO,
                pulses = true,
            )
        }

        is LinkState.NeedsPairing -> {
            ChipState(
                ChipNoun.PAIR_NEEDED,
                ChipShape.TRIANGLE,
                ChipGlyph.BANG,
                ChipTone.WARNING,
                pulses = false,
            )
        }

        LinkState.AwaitingWindow,
        is LinkState.Pairing,
        is LinkState.Failed,
        -> {
            ChipState(
                ChipNoun.NO_LINK,
                ChipShape.TRIANGLE,
                ChipGlyph.BANG,
                ChipTone.ERROR,
                pulses = false,
            )
        }

        is LinkState.Linked -> {
            if (!chordSupported(link.protocolVersion)) {
                ChipState(
                    ChipNoun.OLD_FIRMWARE,
                    ChipShape.TRIANGLE,
                    ChipGlyph.BANG,
                    ChipTone.WARNING,
                    pulses = false,
                )
            } else {
                ChipState(
                    ChipNoun.LINKED,
                    ChipShape.ROUND,
                    ChipGlyph.CHECK,
                    ChipTone.SUCCESS,
                    pulses = false,
                )
            }
        }
    }

/**
 * The pairing card's chip noun. The dongle is the only bond source, so the
 * card shows exactly what the link reports; "No dongle" only covers the idle
 * link before anything was tried.
 */
fun pairingNoun(link: LinkState): ChipNoun = chipState(link).noun

/** What a tap on the dongle pill does, fixed by the link state. */
enum class PillTap { CONNECT, DISCONNECT, PAIR, NONE }

/**
 * The pill's one gesture: off and failed connect, a lit pill disconnects, an
 * unpaired dongle opens the Pair card, and a scan or running pair is left
 * alone. A long press, not a tap, opens the metrics sheet.
 */
fun pillTap(link: LinkState): PillTap =
    when (link) {
        LinkState.Idle, is LinkState.Failed -> PillTap.CONNECT

        is LinkState.Linked -> PillTap.DISCONNECT

        is LinkState.NeedsPairing -> PillTap.PAIR

        LinkState.Scanning,
        LinkState.Connecting,
        LinkState.AwaitingWindow,
        is LinkState.Pairing,
        -> PillTap.NONE
    }

/** The Listen control is the verb: it never repeats the chip's noun. */
enum class ListenVerb { LISTEN, LISTENING, STARTING, PAUSED }

/** The chip's user-facing word. */
fun chipLabel(noun: ChipNoun): Int =
    when (noun) {
        ChipNoun.LINKED -> R.string.chip_linked
        ChipNoun.SEARCHING -> R.string.chip_searching
        ChipNoun.NO_DONGLE -> R.string.chip_no_dongle
        ChipNoun.NO_LINK -> R.string.chip_no_link
        ChipNoun.PAIR_NEEDED -> R.string.chip_pair_needed
        ChipNoun.OLD_FIRMWARE -> R.string.chip_old_firmware
    }

/**
 * The Listen control's user-facing word. It is the action, not the state:
 * Listen starts, Pause releases the mic, Resume takes it back.
 */
fun listenLabel(verb: ListenVerb): Int =
    when (verb) {
        ListenVerb.LISTEN -> R.string.listen
        ListenVerb.LISTENING -> R.string.pause
        ListenVerb.STARTING -> R.string.listen_starting
        ListenVerb.PAUSED -> R.string.resume
    }

/** Maps the session phase to the Listen control's verb. */
fun listenVerb(phase: DictationBus.Phase): ListenVerb =
    when (phase) {
        DictationBus.Phase.LISTENING -> ListenVerb.LISTENING
        DictationBus.Phase.STARTING -> ListenVerb.STARTING
        DictationBus.Phase.PAUSED -> ListenVerb.PAUSED
        DictationBus.Phase.IDLE, DictationBus.Phase.ERROR -> ListenVerb.LISTEN
    }

/** Whether the mic and recognizer are live (or coming up). */
fun audioLive(phase: DictationBus.Phase): Boolean = phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING

/**
 * Whether the session line belongs on screen: a session exists on the bus and
 * has materialized. Starting the service alone is not enough — the first
 * recognized word or sent key is what turns it into a session.
 */
fun sessionLineVisible(state: DictationBus.State): Boolean = state.session != null && (state.text.isNotEmpty() || state.sends.isNotEmpty())

/**
 * Whether the session line's Close action is offered: exactly while the line
 * is. Closing needs a session to end, and the line is where its action lives.
 */
fun closeOffered(state: DictationBus.State): Boolean = sessionLineVisible(state)

/**
 * Whether Close takes the mic down first. A live mic and recognizer are
 * released and the open recording saved before the screen clears; a paused,
 * idle or failed session only clears, so Close is always safe to tap.
 */
fun closeStopsMic(state: DictationBus.State): Boolean = audioLive(state.phase)

/**
 * The state Close leaves on the bus: cold, with nothing of the session left —
 * transcript, words, sends, clock, session line and any in-flight pass or
 * error message all go. The link and a held model are not Close's to touch.
 */
fun clearedByClose(state: DictationBus.State): DictationBus.State =
    state.copy(
        phase = DictationBus.Phase.IDLE,
        text = "",
        words = emptyList(),
        sends = emptyList(),
        sessionSeconds = 0f,
        session = null,
        message = "",
        metrics = DictationBus.Metrics(),
        startingProgress = null,
        diarizing = false,
        diarizeProgress = null,
    )

/** The session dot is filled while the mic is live and hollow while paused. */
fun sessionDotFilled(phase: DictationBus.Phase): Boolean = audioLive(phase)

/** The session line's identity: the stored name, or the recording date. */
fun sessionIdentity(
    ref: SessionRef,
    locale: Locale,
    zone: ZoneId,
): String = ref.name?.takeIf { it.isNotBlank() } ?: sessionDate(ref.startedMillis, locale, zone)

/**
 * The session's age as the compact clock the Sessions rows use. It counts the
 * wall clock, not the recorded length, so it keeps advancing while the mic is
 * paused; a clock that moved backwards clamps to zero rather than reading
 * negative.
 */
fun sessionAge(
    ref: SessionRef,
    now: Long,
): String = sessionDuration((now - ref.startedMillis).coerceAtLeast(0L) / 1000f)

/**
 * Whether the Listen control paints the starting progress wash. Only the
 * startup load wears it, filled against the duration learned from prior
 * starts.
 */
fun startingProgressVisible(verb: ListenVerb): Boolean = verb == ListenVerb.STARTING

/**
 * The Starting wash's fill, `0..1`, or null when there is none to show: the
 * verb must be Starting and a fraction must be published. A null fill falls
 * back to the indeterminate sweep.
 */
fun startingFill(
    verb: ListenVerb,
    progress: Float?,
): Float? = if (startingProgressVisible(verb)) progress?.coerceIn(0f, 1f) else null

/** Listen stays disabled until the active model verifies. */
fun listenEnabled(modelReady: Boolean): Boolean = modelReady

/**
 * Unloading a warm model needs one to be held and no session using it; a
 * release racing the audio thread would free memory the recognizer still
 * reads.
 */
fun unloadEnabled(
    phase: DictationBus.Phase,
    modelHeld: Boolean,
): Boolean = modelHeld && !audioLive(phase)

/**
 * How Delete last phrase behaves. It is local-first: while listening it always
 * drops the phrase from the app, and only a live link also backspaces the
 * host; with no link the host keeps its copy. Paused or idle it does nothing,
 * because no segment is being tracked.
 */
enum class UndoMode { HOST_AND_LOCAL, LOCAL_ONLY, DISABLED }

/** The Delete rule for the current phase and link. */
fun undoMode(
    phase: DictationBus.Phase,
    linked: Boolean,
): UndoMode =
    when (phase) {
        DictationBus.Phase.LISTENING, DictationBus.Phase.STARTING -> {
            if (linked) UndoMode.HOST_AND_LOCAL else UndoMode.LOCAL_ONLY
        }

        else -> {
            UndoMode.DISABLED
        }
    }

/** Whether the Delete last phrase row is tappable. */
fun undoEnabled(
    phase: DictationBus.Phase,
    linked: Boolean,
): Boolean = undoMode(phase, linked) != UndoMode.DISABLED

/** The Delete row's label: the paused reason when it cannot act. */
fun undoLabel(phase: DictationBus.Phase): Int =
    if (phase == DictationBus.Phase.PAUSED) R.string.undo_phrase_paused else R.string.undo_phrase

/** The transcript follows the bottom while the user is within this buffer. */
const val FOLLOW_BUFFER_PX: Int = 150

/** Stick-to-bottom: the user counts as "at the bottom" within [bufferPx]. */
fun isFollowing(
    distanceToBottomPx: Int,
    bufferPx: Int = FOLLOW_BUFFER_PX,
): Boolean = distanceToBottomPx <= bufferPx

/** Words added between two transcript snapshots; corrections never go negative. */
fun addedWords(
    before: String,
    after: String,
): Int = (wordCount(after) - wordCount(before)).coerceAtLeast(0)

private fun wordCount(text: String): Int = text.split(' ', '\n', '\t').count { it.isNotBlank() }

/**
 * The transcript's follow state: whether it sticks to the bottom, how many
 * words arrived while the user was reading and the last text seen. Serializable
 * so Compose can `rememberSaveable` it across a configuration change.
 */
data class TranscriptFollow(
    val following: Boolean = true,
    val unseen: Int = 0,
    val previous: String = "",
) : java.io.Serializable

/**
 * Applies a scroll position: within [bufferPx] of the bottom the follow resumes
 * and the unseen count clears, otherwise the follow stops.
 */
fun onTranscriptScroll(
    state: TranscriptFollow,
    distanceToBottomPx: Int,
    bufferPx: Int = FOLLOW_BUFFER_PX,
): TranscriptFollow =
    if (isFollowing(distanceToBottomPx, bufferPx)) {
        state.copy(following = true, unseen = 0)
    } else {
        state.copy(following = false)
    }

/**
 * Whether the jump pill belongs on screen. It is about the position only: any
 * scroll away from the bottom shows it, whether or not words arrived, so the
 * way back to the live edge is always one tap away. The unseen count stays the
 * count of words that arrived while reading, and is not what gates visibility.
 */
fun jumpPillVisible(state: TranscriptFollow): Boolean = !state.following

/**
 * Applies a new transcript snapshot. A clear (non-empty to empty) re-follows,
 * drops the unseen count and forgets the old text, so the jump pill cannot
 * linger with a stale count after the Clear control. Otherwise it adds the
 * growth to the unseen count only while the user is reading.
 */
fun onTranscriptText(
    state: TranscriptFollow,
    text: String,
): TranscriptFollow {
    if (text.isEmpty() && state.previous.isNotEmpty()) {
        return TranscriptFollow(following = true, unseen = 0, previous = "")
    }
    return state.copy(
        previous = text,
        unseen = if (state.following) 0 else state.unseen + addedWords(state.previous, text),
    )
}

/** Android 13+ shows its own clipboard confirmation; older releases do not. */
const val COPY_SYSTEM_CONFIRMATION_API: Int = 33

/** Whether the app must show its own "copied" toast for this SDK level. */
fun copyNeedsToast(sdkInt: Int): Boolean = sdkInt < COPY_SYSTEM_CONFIRMATION_API

/** The minute stamp in a suggested save name; fixed width, so names sort chronologically. */
private val SAVE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

/**
 * The name suggested to the document picker for a saved transcript. Stamped to
 * the minute so saving twice never silently overwrites the earlier file; the
 * user can still rename it in the picker.
 */
fun transcriptFileName(
    epochMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val stamp = SAVE_STAMP.format(Instant.ofEpochMilli(epochMillis).atZone(zone))
    return "blustroke-transcript-$stamp.txt"
}

/** The name suggested for a saved diarization, stamped like the transcript's. */
fun diarizationFileName(
    epochMillis: Long,
    format: DiarizationFormat,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val stamp = SAVE_STAMP.format(Instant.ofEpochMilli(epochMillis).atZone(zone))
    return "blustroke-diarization-$stamp.${DiarizationExport.formatOf(format).extension}"
}

/** Whether any word carries a speaker or an overlap, i.e. the diarization controls have something to export. */
fun hasSpeakerLabels(words: List<RecognizedWord>): Boolean = words.any { it.speaker != null || it.overlap }

/** The keyboard glyph that prefixes every send badge. */
const val SEND_GLYPH: String = "⌨"

/** One styled run of the transcript display, in character offsets. */
sealed interface TranscriptSpan {
    val start: Int
    val end: Int
}

/** A run of recognized words; [speaker] colours it when known, [overlap] marks concurrent runs. */
data class SpeechSpan(
    override val start: Int,
    override val end: Int,
    val speaker: Int?,
    val overlap: Boolean = false,
) : TranscriptSpan

/** A sent keystroke; [outcome] tints its badge. */
data class SendSpan(
    override val start: Int,
    override val end: Int,
    val outcome: SendOutcome,
) : TranscriptSpan

/**
 * The transcript as displayed: the word-only [text] with one
 * [SEND_GLYPH]-prefixed badge spliced in for each send at its clock position.
 * [spans] are in ascending [TranscriptSpan.start] order. Copy, Save and the
 * diarization export read the bus's `text`, never this.
 */
data class TranscriptDisplay(
    val text: String,
    val spans: List<TranscriptSpan>,
)

/** The send badge's resolved colours: the fill behind it and the glyph's tint. */
data class SendBadge(
    val background: Color,
    val tint: Color,
)

/**
 * Splices [sends] into the word-only [text] at their clock positions. A send
 * goes before the first word that starts at or after it, or after the last
 * word; sends are ordered by clock, the ledger's array order breaking a tie.
 * The words keep their display characters and separators — so the result is
 * [text] itself when there are no sends — and each word keeps its speaker.
 */
fun interleaveTranscript(
    text: String,
    words: List<RecognizedWord>,
    sends: List<SendEvent>,
): TranscriptDisplay {
    val kept = words.filter { it.text.isNotEmpty() }
    val ranges = WordTimeline.wordRanges(kept, text)
    val covered = kept.take(ranges.size)
    val ordered = sends.withIndex().sortedWith(compareBy({ it.value.at }, { it.index })).map { it.value }
    val buckets = List(covered.size + 1) { mutableListOf<SendEvent>() }
    for (event in ordered) {
        buckets[covered.count { it.startSeconds < event.at }].add(event)
    }

    val builder = StringBuilder()
    val spans = mutableListOf<TranscriptSpan>()
    var lastEnd = 0
    for (position in 0..covered.size) {
        val events = buckets[position]
        val range = ranges.getOrNull(position)
        if (range != null) {
            // Keep the original text between words, so punctuation and CJK
            // spacing survive; a badge replaces that gap with its own spaces.
            if (position == 0) {
                builder.append(text, 0, range.first)
            } else if (events.isEmpty()) {
                builder.append(text, lastEnd, range.first)
            }
        }
        for (event in events) {
            if (builder.isNotEmpty() && !builder.last().isWhitespace()) {
                builder.append(' ')
            }
            val start = builder.length
            builder.append(SEND_GLYPH).append(' ').append(event.label)
            spans.add(SendSpan(start, builder.length, event.outcome))
        }
        if (range == null) {
            break
        }
        if (events.isNotEmpty() && builder.isNotEmpty() && !builder.last().isWhitespace()) {
            builder.append(' ')
        }
        val start = builder.length
        builder.append(text, range.first, range.last + 1)
        spans.add(SpeechSpan(start, builder.length, covered[position].speaker, covered[position].overlap))
        lastEnd = range.last + 1
    }
    if (covered.isNotEmpty()) {
        builder.append(text, lastEnd, text.length)
    }
    return TranscriptDisplay(builder.toString(), spans)
}

/**
 * The transcript as an [AnnotatedString]: each word whose speaker is known
 * takes that speaker's palette colour, cycling the palette from its first
 * slot, each overlap word is underlined and left uncoloured — two voices at
 * once are uncertain, never one of them — and each send badge gets its fill
 * and tint from [badge]. Unlabelled words, separators and anything else keep
 * the default colour.
 */
fun annotatedTranscript(
    display: TranscriptDisplay,
    palette: List<Color>,
    badge: (SendOutcome) -> SendBadge,
): AnnotatedString {
    val builder = AnnotatedString.Builder(display.text)
    for (span in display.spans) {
        when (span) {
            is SpeechSpan -> {
                if (span.overlap) {
                    builder.addStyle(SpanStyle(textDecoration = TextDecoration.Underline), span.start, span.end)
                    continue
                }
                val speaker = span.speaker ?: continue
                if (palette.isEmpty()) continue
                builder.addStyle(
                    SpanStyle(color = palette[(speaker - 1).mod(palette.size)]),
                    span.start,
                    span.end,
                )
            }

            is SendSpan -> {
                val colors = badge(span.outcome)
                builder.addStyle(
                    SpanStyle(background = colors.background, color = colors.tint, fontWeight = FontWeight.Bold),
                    span.start,
                    span.end,
                )
            }
        }
    }
    return builder.toAnnotatedString()
}

/** The sheet's link row: the prototype's lower-case word, not the status line. */
fun linkWord(link: LinkState): Int =
    when (link) {
        LinkState.Idle -> R.string.link_word_no_dongle

        LinkState.Scanning, LinkState.Connecting -> R.string.link_word_searching

        is LinkState.Linked -> R.string.link_word_linked

        is LinkState.NeedsPairing,
        LinkState.AwaitingWindow,
        is LinkState.Pairing,
        is LinkState.Failed,
        -> R.string.link_word_no_link
    }

/** The sheet's bond row, from the dongle's own pairing state. */
fun bondWord(link: LinkState): Int = if (link is LinkState.Linked) R.string.bond_word_bonded else R.string.bond_word_not_bonded

/**
 * What the Pairing card shows while the Pair flow runs. [windowMs] is non-null
 * only while the dongle's window is open, so the card counts down only the
 * interval the dongle actually bounds.
 */
data class PairingProgress(
    val title: Int,
    val instruction: Int,
    val windowMs: Long? = null,
)

/** The Pairing card's progress block, or null when no flow is running. */
fun pairingProgress(link: LinkState): PairingProgress? =
    when (link) {
        LinkState.AwaitingWindow -> {
            PairingProgress(R.string.pairing_progress_title, R.string.pairing_hold_sw1)
        }

        is LinkState.Pairing -> {
            PairingProgress(R.string.pairing_progress_title, R.string.pairing_confirm_phone, PAIRING_WINDOW_MS)
        }

        else -> {
            null
        }
    }

/**
 * How much of the fresh-pair window is left, or null when none is open.
 * [LinkState.Pairing.windowOpenedAt] is an `SystemClock.elapsedRealtime()`
 * mark, so `now` must be read from the same clock; the result is clamped to
 * the window, so a stale state can never count below zero.
 */
fun pairingWindowRemainingMs(
    link: LinkState,
    now: Long,
): Long? =
    (link as? LinkState.Pairing)?.let {
        (it.windowOpenedAt + PAIRING_WINDOW_MS - now).coerceIn(0L, PAIRING_WINDOW_MS)
    }

/** The sheet's firmware row, naming the fix for an old dongle. */
fun firmwareWord(link: LinkState): UiText {
    val version =
        when (link) {
            is LinkState.Linked -> link.protocolVersion
            is LinkState.NeedsPairing -> link.protocolVersion
            else -> 0
        }
    return when {
        version >= EXTENDED_MODIFIER_VERSION -> UiText(R.string.firmware_word_all, version)
        version > 0 -> UiText(R.string.firmware_word_chords, version)
        else -> UiText(R.string.firmware_word_old)
    }
}
