package com.blustroke.app.ui.dictate

import com.blustroke.app.DictationBus
import com.blustroke.app.EXTENDED_MODIFIER_VERSION
import com.blustroke.app.LinkState
import com.blustroke.app.chordSupported

// The pure Dictate-screen state model: link/model health to the chip's noun,
// session phase to the Listen verb, the follow-bottom decision and the copy
// confirmation rule. No Compose and no Android types, so the JVM tests pin the
// precedence the screen renders without Robolectric.

/** The chip is a link/health noun only, never the action verb. */
enum class ChipNoun { LINKED, SEARCHING, NO_DONGLE, NO_LINK, OLD_FIRMWARE, NO_MODEL }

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
 * Maps the link and model readiness to the prototype's chip precedence: no
 * dongle, searching, a failed link, old firmware, a missing model, then linked.
 * Only the two healthy nouns pulse, and only while audio is live.
 */
fun chipState(
    link: LinkState,
    modelReady: Boolean,
): ChipState =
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

        is LinkState.Pairing, is LinkState.Failed -> {
            ChipState(
                ChipNoun.NO_LINK,
                ChipShape.TRIANGLE,
                ChipGlyph.BANG,
                ChipTone.ERROR,
                pulses = false,
            )
        }

        is LinkState.Linked -> {
            when {
                !chordSupported(link.protocolVersion) -> {
                    ChipState(
                        ChipNoun.OLD_FIRMWARE,
                        ChipShape.TRIANGLE,
                        ChipGlyph.BANG,
                        ChipTone.WARNING,
                        pulses = false,
                    )
                }

                !modelReady -> {
                    ChipState(
                        ChipNoun.NO_MODEL,
                        ChipShape.TRIANGLE,
                        ChipGlyph.BANG,
                        ChipTone.WARNING,
                        pulses = false,
                    )
                }

                else -> {
                    ChipState(
                        ChipNoun.LINKED,
                        ChipShape.ROUND,
                        ChipGlyph.CHECK,
                        ChipTone.SUCCESS,
                        pulses = true,
                    )
                }
            }
        }
    }

/** The Listen control is the verb: it never repeats the chip's noun. */
enum class ListenVerb { LISTEN, LISTENING, STARTING, PAUSED }

/** The chip's user-facing word. */
fun chipLabel(noun: ChipNoun): String =
    when (noun) {
        ChipNoun.LINKED -> "Linked"
        ChipNoun.SEARCHING -> "Searching"
        ChipNoun.NO_DONGLE -> "No dongle"
        ChipNoun.NO_LINK -> "No link"
        ChipNoun.OLD_FIRMWARE -> "Old firmware"
        ChipNoun.NO_MODEL -> "No model"
    }

/** The Listen control's user-facing word. */
fun listenLabel(verb: ListenVerb): String =
    when (verb) {
        ListenVerb.LISTEN -> "Listen"
        ListenVerb.LISTENING -> "Listening"
        ListenVerb.STARTING -> "Starting"
        ListenVerb.PAUSED -> "Paused"
    }

/** Maps the session phase to the Listen verb; [ListenVerb.PAUSED] is reserved. */
fun listenVerb(phase: DictationBus.Phase): ListenVerb =
    when (phase) {
        DictationBus.Phase.LISTENING -> ListenVerb.LISTENING
        DictationBus.Phase.STARTING -> ListenVerb.STARTING
        DictationBus.Phase.IDLE, DictationBus.Phase.ERROR -> ListenVerb.LISTEN
    }

/** Whether the mic and recognizer are live (or coming up). */
fun audioLive(phase: DictationBus.Phase): Boolean = phase == DictationBus.Phase.LISTENING || phase == DictationBus.Phase.STARTING

/** Listen stays disabled until the active model verifies. */
fun listenEnabled(modelReady: Boolean): Boolean = modelReady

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

/** The sheet's link row: the prototype's lower-case word, not the status line. */
fun linkWord(link: LinkState): String =
    when (link) {
        LinkState.Idle -> "no dongle"
        LinkState.Scanning, LinkState.Connecting -> "searching"
        is LinkState.Linked -> "linked"
        is LinkState.Pairing, is LinkState.Failed -> "no link"
    }

/** The sheet's bond row. */
fun bondWord(link: LinkState): String = if (link is LinkState.Linked && link.bonded) "bonded" else "not bonded"

/** The sheet's firmware row, naming the fix for an old dongle. */
fun firmwareWord(link: LinkState): String {
    val version = (link as? LinkState.Linked)?.protocolVersion ?: 0
    return when {
        version >= EXTENDED_MODIFIER_VERSION -> "v$version (every modifier)"
        version > 0 -> "v$version (chords supported)"
        else -> "v0 (old — download image)"
    }
}
