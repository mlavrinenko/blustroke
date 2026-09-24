package com.blustroke.app

import com.blustroke.app.ui.keys.CHORD_MODIFIER_MASK
import com.blustroke.app.ui.keys.KeyRegistry
import com.blustroke.proto.Mods

// User-configured text commands: a trigger phrase plus the registry chords to
// play once the trigger trails the recognized text.
//
// Matching runs over the trailing words every time the text changes, case- and
// punctuation-insensitively and whole words, and fires at once; when two
// enabled triggers match the same suffix the longer one wins. The trigger is
// not intercepted: the plan's snapshot has it removed so the dongle's own diff
// backspaces it before the steps run. Everything here is pure — no Compose, no
// Android, no I/O — so `:app`'s JVM tests pin every rule without a device.
//
// A step is only a keyId reference plus the modifier bits to hold: the key
// registry stays the one source of usage IDs, so a deleted entry is skipped at
// plan time rather than becoming a stale scancode of its own.

/** Longest pause the editor stores after a step, in milliseconds. */
const val MAX_COMMAND_PAUSE_MS: Long = 10_000L

/**
 * One step: a key registry entry by id, the left-hand modifier bits to hold
 * while it presses (an override of the entry's own), and an optional pause
 * after the press.
 */
data class CommandStep(
    val keyId: String,
    val modifiers: Int = 0,
    val pauseMs: Long = 0,
)

/**
 * One user command: a trigger phrase and the ordered steps it plays.
 *
 * [usePreWord] and [usePostWord] opt the command in or out of the store's
 * global wrapper words. Both default on, and an unset global word stays inert
 * whatever the flag says.
 */
data class Command(
    val id: String,
    val trigger: String,
    val steps: List<CommandStep> = emptyList(),
    val enabled: Boolean = true,
    val usePreWord: Boolean = true,
    val usePostWord: Boolean = true,
)

/** Why a command edit was refused. */
enum class CommandError {
    /** The trigger holds no word characters. */
    EMPTY_TRIGGER,

    /** The trigger carries a control character, which the store cannot encode. */
    TRIGGER_CONTROL,

    /** Another command already uses the same normalized words. */
    DUPLICATE_TRIGGER,

    /** A step names a registry id that does not exist. */
    UNKNOWN_KEY,

    /** A step's modifier bits are not a left-hand combination. */
    BAD_MODIFIERS,

    /** A step's pause is outside `0..MAX_COMMAND_PAUSE_MS`. */
    PAUSE_OUT_OF_RANGE,

    /** The global pre-word is set but is not a usable word. */
    BAD_PRE_WORD,

    /** The global post-word is set but is not a usable word. */
    BAD_POST_WORD,
}

/** The plain-language refusal the Settings editor shows. */
val CommandError.descriptionRes: Int
    get() =
        when (this) {
            CommandError.EMPTY_TRIGGER -> R.string.command_error_empty
            CommandError.TRIGGER_CONTROL -> R.string.command_error_control
            CommandError.DUPLICATE_TRIGGER -> R.string.command_error_duplicate
            CommandError.UNKNOWN_KEY -> R.string.command_error_unknown_key
            CommandError.BAD_MODIFIERS -> R.string.command_error_bad_modifiers
            CommandError.PAUSE_OUT_OF_RANGE -> R.string.command_error_pause
            CommandError.BAD_PRE_WORD -> R.string.command_error_bad_pre_word
            CommandError.BAD_POST_WORD -> R.string.command_error_bad_post_word
        }

/** Lowercased word tokens: letters, digits and inner apostrophes. */
private val WORD = Regex("[\\p{L}\\p{N}']+")

/** Normalizes [text] to its lowercased word tokens, punctuation dropped. */
fun commandWords(text: String): List<String> = WORD.findAll(text).map { it.value.lowercase() }.toList()

/**
 * Whether [value] may be a global pre- or post-word. Its trimmed empty form is
 * off and always allowed; otherwise it needs at least one word character and
 * no control characters. The codec and the Settings editor share it.
 */
fun validCommandWord(value: String): Boolean =
    value.trim().isEmpty() || (!value.any { it.isISOControl() } && commandWords(value).isNotEmpty())

/**
 * One trailing-suffix match: the command, the effective phrase words that
 * matched — the trigger wrapped by whichever global words apply — and the
 * corrected text with the whole phrase removed.
 */
data class CommandMatch(
    val command: Command,
    val words: List<String>,
    val snapshot: String,
)

/**
 * The effective trailing word phrase for [command] under [store]: the trigger
 * wrapped by the global words the command uses and the store actually sets. An
 * empty global word or an opt-out contributes nothing.
 */
fun effectiveCommandWords(
    store: CommandStore,
    command: Command,
): List<String> {
    val pre = if (command.usePreWord) commandWords(store.preWord) else emptyList()
    val post = if (command.usePostWord) commandWords(store.postWord) else emptyList()
    return pre + commandWords(command.trigger) + post
}

/**
 * The best enabled command whose effective words are the trailing words of
 * [text], or null. The longer effective phrase wins a tie: `do send now` beats
 * `send now` on the same suffix, with no delay and no waiting.
 */
fun matchCommand(
    store: CommandStore,
    text: String,
): CommandMatch? {
    val found = WORD.findAll(text).toList()
    if (found.isEmpty()) return null
    val words = found.map { it.value.lowercase() }
    var best: Command? = null
    var bestWords: List<String> = emptyList()
    for (command in store.commands) {
        if (!command.enabled) continue
        val phrase = effectiveCommandWords(store, command)
        if (phrase.isEmpty() || phrase.size > words.size) continue
        if (words.subList(words.size - phrase.size, words.size) != phrase) continue
        if (phrase.size > bestWords.size) {
            best = command
            bestWords = phrase
        }
    }
    val command = best ?: return null
    val start = found[found.size - bestWords.size].range.first
    return CommandMatch(command, bestWords, text.take(start).trimEnd())
}

/**
 * Replaces the tail [raw] of [display] with [corrected], so the screen shows
 * the same corrected words the wire carries. Falls back to [display] when the
 * suffix does not line up, which can only mean the two came from different
 * recognizer steps.
 */
fun replaceTail(
    display: String,
    raw: String,
    corrected: String,
): String =
    if (raw.isEmpty() || raw == corrected || !display.endsWith(raw)) {
        display
    } else {
        display.dropLast(raw.length) + corrected
    }

/**
 * The occurrence anchor for one recognizer segment: the raw text at the moment
 * of firing, the corrected text it became, and the trigger's words.
 *
 * A partial that still extends the anchor is new text: its appended tail joins
 * the corrected snapshot instead of retyping the removed trigger, and if that
 * tail itself completes the trigger again, that is a genuinely new occurrence
 * and fires. A partial that rewrites the anchored part is a revision: a
 * trailing match there is the same occurrence re-appearing and is stripped
 * without firing. A fresh instance at an endpoint or Clear ends the segment.
 */
data class CommandState(
    val anchorRaw: String? = null,
    val anchorVisible: String = "",
    val anchorWords: List<String> = emptyList(),
)

/** The outcome of one recognition step: the corrected segment, anchor and match. */
data class CommandTick(
    val segment: String,
    val state: CommandState,
    val match: CommandMatch?,
)

/**
 * Applies [commands] to one recognized [segment]. On a match the returned
 * segment has the trigger removed and [CommandTick.match] names the command to
 * play. A trailing trigger in a segment that rewrites the anchored text is a
 * revision of the already-fired occurrence: it is removed but never fires
 * again, so a removed trigger cannot re-arm from the same words.
 */
fun CommandState.tick(
    store: CommandStore,
    segment: String,
): CommandTick {
    val visible = remap(segment)
    val match = matchCommand(store, visible) ?: return CommandTick(visible, this, null)
    val revision = anchorRaw != null && match.words == anchorWords && !segment.startsWith(anchorRaw)
    if (revision) {
        return CommandTick(match.snapshot, this, null)
    }
    return CommandTick(
        match.snapshot,
        CommandState(
            anchorRaw = segment,
            anchorVisible = match.snapshot,
            anchorWords = match.words,
        ),
        match,
    )
}

/**
 * The visible form of [segment] under the anchor. A segment that still extends
 * the fired one keeps the correction and appends only its new tail, so a later
 * complete trigger in that tail is a new occurrence; a segment the recognizer
 * diverged from is passed through as-is, and the trailing match strips it
 * below.
 */
private fun CommandState.remap(segment: String): String =
    when {
        anchorRaw == null -> segment
        segment.startsWith(anchorRaw) -> anchorVisible + segment.removePrefix(anchorRaw)
        else -> segment
    }

/** One step resolved against the registry, ready to send as a `0x05` chord. */
data class PlannedStep(
    val label: String,
    val mods: Mods,
    val scancode: Int,
    val pauseMs: Long,
)

/**
 * Resolves a command's steps against [registry]. A step whose key was deleted
 * is skipped rather than sent with a remembered scancode; the registry remains
 * the only source of usage IDs.
 */
fun planSteps(
    command: Command,
    registry: KeyRegistry,
): List<PlannedStep> =
    command.steps.mapNotNull { step ->
        val key = registry.entries.firstOrNull { it.id == step.keyId } ?: return@mapNotNull null
        PlannedStep(
            label = key.label,
            mods = Mods.fromBits(step.modifiers),
            scancode = key.usageId,
            pauseMs = step.pauseMs.coerceIn(0L, MAX_COMMAND_PAUSE_MS),
        )
    }

/**
 * The outcome a command's play records. A command with no live session never
 * reached the dongle, so its trigger is [SendOutcome.NO_LINK]; with a session,
 * one accepted chord is [SendOutcome.SENT] and none is [SendOutcome.FAILED].
 * Pure, so the JVM tests pin the selection without the service.
 */
fun commandOutcome(
    reached: Boolean,
    sent: Int,
): SendOutcome =
    when {
        !reached -> SendOutcome.NO_LINK
        sent > 0 -> SendOutcome.SENT
        else -> SendOutcome.FAILED
    }

/**
 * Plays [steps] through [session] in order — one atomic `0x05` chord each, its
 * pause after it — until the plan ends or [active] turns false, so a dictation
 * stop abandons the rest. The chord frame never touches the dongle's typing
 * shadow, so this types no text; a failing step is reported through [onError]
 * and the next one is still attempted, matching the spoken path. Returns the
 * number of chords the session accepted.
 */
fun playSteps(
    session: LinkSession,
    steps: List<PlannedStep>,
    onError: (String, Throwable) -> Unit = { _, _ -> },
    active: () -> Boolean = { true },
): Int {
    var sent = 0
    for (step in steps) {
        if (!active()) break
        val accepted =
            runCatching { session.sendChord(step.mods, step.scancode) }
                .onFailure { onError("step ${step.label} failed", it) }
                .getOrDefault(false)
        if (accepted) sent++
        if (step.pauseMs > 0) Thread.sleep(step.pauseMs)
    }
    return sent
}

/**
 * The command list with its edit rules, mirroring [KeyRegistry]'s shape, plus
 * the two global wrapper words. Both default empty, so every command matches
 * its bare trigger until the user sets one.
 */
data class CommandStore(
    val commands: List<Command> = emptyList(),
    val preWord: String = "",
    val postWord: String = "",
) {
    /**
     * Validates a candidate command against [registry], ignoring the command
     * named by [exceptId] when editing. The opt-out flags are the update's
     * business, not the candidate's; two commands stay mutually exclusive on
     * their triggers alone. Returns null when the command may be saved.
     */
    fun validate(
        registry: KeyRegistry,
        trigger: String,
        steps: List<CommandStep>,
        exceptId: String? = null,
    ): CommandError? {
        val words = commandWords(trigger)
        if (words.isEmpty()) return CommandError.EMPTY_TRIGGER
        if (trigger.any { it.isISOControl() }) return CommandError.TRIGGER_CONTROL
        val duplicate = commands.any { it.id != exceptId && commandWords(it.trigger) == words }
        if (duplicate) return CommandError.DUPLICATE_TRIGGER
        for (step in steps) {
            if (step.modifiers and CHORD_MODIFIER_MASK.inv() != 0) return CommandError.BAD_MODIFIERS
            if (step.pauseMs !in 0..MAX_COMMAND_PAUSE_MS) return CommandError.PAUSE_OUT_OF_RANGE
            if (registry.entries.none { it.id == step.keyId }) return CommandError.UNKNOWN_KEY
        }
        return null
    }

    /** Appends a validated command under a fresh `command-N` id. */
    fun add(
        registry: KeyRegistry,
        trigger: String,
        steps: List<CommandStep>,
        usePreWord: Boolean = true,
        usePostWord: Boolean = true,
    ): CommandStore {
        require(validate(registry, trigger, steps) == null) {
            "invalid command"
        }
        val command =
            Command(
                id = nextId(),
                trigger = trigger.trim(),
                steps = steps,
                usePreWord = usePreWord,
                usePostWord = usePostWord,
            )
        return copy(commands = commands + command)
    }

    /** Rewrites a validated command, keeping its id and enabled flag. */
    fun update(
        registry: KeyRegistry,
        id: String,
        trigger: String,
        steps: List<CommandStep>,
        usePreWord: Boolean = true,
        usePostWord: Boolean = true,
    ): CommandStore {
        require(validate(registry, trigger, steps, exceptId = id) == null) {
            "invalid command"
        }
        return copy(
            commands =
                commands.map {
                    if (it.id == id) {
                        it.copy(
                            trigger = trigger.trim(),
                            steps = steps,
                            usePreWord = usePreWord,
                            usePostWord = usePostWord,
                        )
                    } else {
                        it
                    }
                },
        )
    }

    /** Sets the trimmed global pre-word; empty turns the side off. */
    fun setPreWord(value: String): CommandStore = copy(preWord = value.trim())

    /** Sets the trimmed global post-word; empty turns the side off. */
    fun setPostWord(value: String): CommandStore = copy(postWord = value.trim())

    /** Removes one command. */
    fun remove(id: String): CommandStore = copy(commands = commands.filterNot { it.id == id })

    /** Flips one command's enable flag; the trigger and steps are untouched. */
    fun setEnabled(
        id: String,
        enabled: Boolean,
    ): CommandStore =
        copy(
            commands = commands.map { if (it.id == id) it.copy(enabled = enabled) else it },
        )

    /** The next free command id, so an edit never renames the command. */
    private fun nextId(): String {
        val taken = commands.map { it.id }.toSet()
        var n = 1
        while ("command-$n" in taken) n++
        return "command-$n"
    }
}

private const val RECORD_SEPARATOR = '\u001e'
private const val FIELD_SEPARATOR = '\u001f'
private const val STEP_SEPARATOR = '\u001d'
private const val STEP_FIELD_SEPARATOR = '\u001c'
private const val WORDS_MARKER = "words"

/**
 * Encodes the store: a leading `words` record carrying the two global words,
 * then one command per record as
 * `id, trigger, enabled, usePre, usePost, steps`. The fields after `enabled`
 * are the newer ones, so a record written before the global words existed
 * still decodes.
 */
fun encodeCommands(store: CommandStore): String {
    val header =
        listOf(WORDS_MARKER, store.preWord, store.postWord)
            .joinToString(FIELD_SEPARATOR.toString())
    val commands =
        store.commands.map { command ->
            val steps =
                command.steps.joinToString(STEP_SEPARATOR.toString()) { step ->
                    listOf(step.keyId, step.modifiers.toString(16), step.pauseMs.toString())
                        .joinToString(STEP_FIELD_SEPARATOR.toString())
                }
            listOf(
                command.id,
                command.trigger,
                if (command.enabled) "1" else "0",
                if (command.usePreWord) "1" else "0",
                if (command.usePostWord) "1" else "0",
                steps,
            ).joinToString(FIELD_SEPARATOR.toString())
        }
    return (listOf(header) + commands).joinToString(RECORD_SEPARATOR.toString())
}

/**
 * Decodes stored commands, dropping every malformed record and every
 * structurally invalid command or step, so a damaged store falls back to what
 * it can trust instead of crashing. A command record with the older four
 * fields loads with both wrapper words required; a damaged `words` record
 * leaves that side off. Key ids are not checked against the registry here — a
 * deleted entry is skipped at plan time — and a trigger that duplicates an
 * earlier one is dropped, matching the editor's refusal.
 */
fun decodeCommands(stored: String?): CommandStore {
    if (stored.isNullOrEmpty()) return CommandStore()
    var store = CommandStore()
    for (record in stored.split(RECORD_SEPARATOR)) {
        if (record.isEmpty()) continue
        val fields = record.split(FIELD_SEPARATOR)
        if (fields.size == 3 && fields[0] == WORDS_MARKER) {
            store = store.copy(preWord = storedWord(fields[1]), postWord = storedWord(fields[2]))
            continue
        }
        val id = fields.getOrNull(0)
        val trigger = fields.getOrNull(1)
        if (id == null || trigger == null) continue
        val enabled = fields[2] == "1"
        val (usePreWord, usePostWord, stepsField) =
            when (fields.size) {
                6 -> Triple(fields[3] == "1", fields[4] == "1", fields[5])
                4 -> Triple(true, true, fields[3])
                else -> continue
            }
        val words = commandWords(trigger)
        if (id.isEmpty() || store.commands.any { it.id == id }) continue
        if (words.isEmpty() || trigger.any { it.isISOControl() }) continue
        if (store.commands.any { commandWords(it.trigger) == words }) continue
        val stepRecords = stepsField.split(STEP_SEPARATOR).filter { it.isNotEmpty() }
        // A malformed step drops the whole record: half a command could press
        // the wrong keys, while disappearing is safe and visible in the editor.
        if (stepRecords.any { parseStep(it) == null }) continue
        val steps = stepRecords.mapNotNull { parseStep(it) }
        store =
            store.copy(
                commands = store.commands + Command(id, trigger, steps, enabled, usePreWord, usePostWord),
            )
    }
    return store
}

/** One stored global word: trimmed, or off when malformed. */
private fun storedWord(raw: String): String {
    val trimmed = raw.trim()
    return if (validCommandWord(trimmed)) trimmed else ""
}

/** One step record, or null when any field is malformed. */
private fun parseStep(raw: String): CommandStep? {
    if (raw.isEmpty()) return null
    val fields = raw.split(STEP_FIELD_SEPARATOR)
    if (fields.size != 3) return null
    val keyId = fields[0]
    if (keyId.isEmpty()) return null
    val modifiers = fields[1].toIntOrNull(16) ?: return null
    // A modifier byte is 8 bits; anything wider is a malformed record.
    if (modifiers and Mods.ALL.inv() != 0) return null
    val pauseMs = fields[2].toLongOrNull() ?: return null
    if (pauseMs !in 0..MAX_COMMAND_PAUSE_MS) return null
    return CommandStep(keyId, modifiers, pauseMs)
}
