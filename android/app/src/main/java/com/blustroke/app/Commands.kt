package com.blustroke.app

import com.blustroke.app.ui.keys.CHORD_MODIFIER_MASK
import com.blustroke.app.ui.keys.KeyRegistry
import com.blustroke.proto.Mods

// User-configured text commands: a trigger phrase plus the registry chords to
// play once the trigger trails the recognized text.
const val MAX_COMMAND_PAUSE_MS: Long = 10_000L

data class CommandStep(
    val keyId: String,
    val modifiers: Int = 0,
    val pauseMs: Long = 0,
)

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

fun validCommandWord(value: String): Boolean =
    value.trim().isEmpty() || (!value.any { it.isISOControl() } && commandWords(value).isNotEmpty())

data class CommandMatch(
    val command: Command,
    val words: List<String>,
    val snapshot: String,
)

fun effectiveCommandWords(
    store: CommandStore,
    command: Command,
): List<String> {
    val pre = if (command.usePreWord) commandWords(store.preWord) else emptyList()
    val post = if (command.usePostWord) commandWords(store.postWord) else emptyList()
    return pre + commandWords(command.trigger) + post
}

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

fun commandOutcome(
    reached: Boolean,
    sent: Int,
): SendOutcome =
    when {
        !reached -> SendOutcome.NO_LINK
        sent > 0 -> SendOutcome.SENT
        else -> SendOutcome.FAILED
    }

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

data class CommandStore(
    val commands: List<Command> = emptyList(),
    val preWord: String = "",
    val postWord: String = "",
) {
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
