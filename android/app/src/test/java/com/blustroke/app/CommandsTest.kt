package com.blustroke.app

import com.blustroke.app.ui.keys.KeyRegistry
import com.blustroke.proto.ENTER
import com.blustroke.proto.Frame
import com.blustroke.proto.Mods
import com.blustroke.proto.TAB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the command normalizer, the suffix matcher, the global wrapper words,
 * the fire-once latch, the step plan and the store codec, all without Android.
 */
class CommandsTest {
    private val registry = KeyRegistry()
    private val ctrlEnter = CommandStep("enter", Mods.CTRL.bits, 100L)
    private val sendNow = Command("command-1", "do send now", listOf(ctrlEnter, ctrlEnter))

    /** A store over [commands], optionally with the global wrapper words set. */
    private fun store(
        vararg commands: Command,
        preWord: String = "",
        postWord: String = "",
    ) = CommandStore(commands.toList(), preWord, postWord)

    @Test
    fun `words are lowercased and drop punctuation but keep apostrophes`() {
        assertEquals(listOf("do", "send", "now"), commandWords("Do, send... now!"))
        assertEquals(listOf("don't", "stop"), commandWords("DON'T stop"))
        assertEquals(listOf("2", "words"), commandWords(" 2 words "))
        assertEquals(emptyList<String>(), commandWords("...!?"))
    }

    @Test
    fun `a trigger matches only as a trailing whole-word suffix`() {
        assertNotNull(matchCommand(store(sendNow), "do send now"))
        assertNotNull(matchCommand(store(sendNow), "please do send now"))
        assertNull(matchCommand(store(sendNow), "do send now please"))
        assertNull(matchCommand(store(sendNow), "pseudosend now"))
        assertNull(matchCommand(store(sendNow), "do send"))
    }

    @Test
    fun `matching is case and punctuation insensitive`() {
        for (text in listOf("DO SEND NOW", "Do send now.", "please, DO send... NOW!", "do-send-now")) {
            val match = matchCommand(store(sendNow), text)
            assertNotNull(text, match)
            assertEquals("command-1", match!!.command.id)
        }
    }

    @Test
    fun `the snapshot keeps the words before the trigger`() {
        assertEquals("please", matchCommand(store(sendNow), "please do send now.")!!.snapshot)
        assertEquals("", matchCommand(store(sendNow), "do send now")!!.snapshot)
        assertEquals("Please,", matchCommand(store(sendNow), "Please, do send now")!!.snapshot)
    }

    @Test
    fun `the longer trigger wins when both match the same suffix`() {
        val short = Command("command-2", "send now", listOf(CommandStep("enter")))
        val commands = store(short, sendNow)
        assertEquals("command-1", matchCommand(commands, "please do send now")!!.command.id)
        assertEquals("command-2", matchCommand(commands, "please send now")!!.command.id)
    }

    @Test
    fun `a disabled command does not match`() {
        val off = sendNow.copy(enabled = false)
        assertNull(matchCommand(store(off), "do send now"))
        assertNotNull(matchCommand(store(off.copy(enabled = true)), "do send now"))
    }

    @Test
    fun `an occurrence fires once and the removed words do not re-fire`() {
        val commands = store(sendNow)
        var state = CommandState()
        val first = state.tick(commands, "please do send now")
        assertEquals("please", first.segment)
        assertEquals("command-1", first.match!!.command.id)
        state = first.state

        // The recognizer repeats the same segment a moment later.
        val revision = state.tick(commands, "please do send now")
        assertEquals("please", revision.segment)
        assertNull(revision.match)
        state = revision.state

        // The corrected words arrive, then the recognizer revises the trigger
        // back in: still one occurrence, still no second fire.
        val corrected = state.tick(commands, "please")
        assertNull(corrected.match)
        state = corrected.state
        val restored = state.tick(commands, "please do send now")
        assertEquals("please", restored.segment)
        assertNull(restored.match)
    }

    @Test
    fun `a fresh segment re-arms the same command`() {
        val commands = store(sendNow)
        val first = CommandState().tick(commands, "do send now")
        assertNotNull(first.match)
        val next = first.state.tick(commands, "do send now")
        assertNull(next.match)
        val rearmed = CommandState().tick(commands, "hello do send now")
        assertNotNull(rearmed.match)
    }

    @Test
    fun `words after the trigger join the corrected snapshot`() {
        val commands = store(sendNow)
        val fired = CommandState().tick(commands, "please do send now")
        val grown = fired.state.tick(commands, "please do send now and more")
        assertEquals("please and more", grown.segment)
        assertNull(grown.match)
        val still = grown.state.tick(commands, "please do send now and more still")
        assertEquals("please and more still", still.segment)
        assertNull(still.match)
    }

    @Test
    fun `appending does not fire until a new trigger completes`() {
        val commands = store(sendNow)
        val fired = CommandState().tick(commands, "do send now")
        assertNull(fired.state.tick(commands, "do send now and").match)
        assertNull(fired.state.tick(commands, "do send now and more").match)
        assertNull(fired.state.tick(commands, "do send now and more do").match)
        val completed = fired.state.tick(commands, "do send now and more do send now")
        assertEquals(" and more", completed.segment)
        assertEquals("command-1", completed.match!!.command.id)
    }

    @Test
    fun `the same trigger twice in one segment fires twice`() {
        val commands = store(sendNow)
        val first = CommandState().tick(commands, "do send now")
        val second = first.state.tick(commands, "do send now and do send now")
        assertEquals(" and", second.segment)
        assertEquals("command-1", second.match!!.command.id)
    }

    @Test
    fun `two different triggers in one segment both fire`() {
        val other = Command("command-2", "send it", listOf(CommandStep("tab")))
        val commands = store(sendNow, other)
        val first = CommandState().tick(commands, "please do send now")
        assertEquals("command-1", first.match!!.command.id)
        val second = first.state.tick(commands, "please do send now and send it")
        assertEquals("please and", second.segment)
        assertEquals("command-2", second.match!!.command.id)
    }

    @Test
    fun `a rewritten revision of the fired words does not re-fire`() {
        val commands = store(sendNow)
        val fired = CommandState().tick(commands, "please do send now")
        for (text in listOf("Please do send now", "please go do send now", "please do send now.")) {
            val tick = fired.state.tick(commands, text)
            assertNull(text, tick.match)
        }
    }

    @Test
    fun `returning to an already-fired segment does not fire again`() {
        val commands = store(sendNow)
        var state = CommandState().tick(commands, "do send now").state
        val second = state.tick(commands, "do send now and do send now")
        assertNotNull(second.match)
        state = second.state

        // The recognizer collapses back to the first segment and then returns
        // to the second: a re-add of the same words, never a third fire.
        val collapsed = state.tick(commands, "do send now")
        assertNull(collapsed.match)
        val returned = collapsed.state.tick(commands, "do send now and do send now")
        assertNull(returned.match)
    }

    @Test
    fun `no trigger leaves the segment untouched`() {
        val tick = CommandState().tick(store(sendNow), "just some words")
        assertEquals("just some words", tick.segment)
        assertNull(tick.match)
        assertNull(tick.state.anchorRaw)
    }

    @Test
    fun `a global wrapper makes the whole phrase the trigger`() {
        val wrapped = store(sendNow, preWord = "bro", postWord = "please")
        val match = matchCommand(wrapped, "bro do send now please")
        assertNotNull(match)
        assertEquals("command-1", match!!.command.id)
        assertEquals(listOf("bro", "do", "send", "now", "please"), match.words)
        assertEquals("", match.snapshot)
        assertNull(matchCommand(wrapped, "do send now please"))
        assertNull(matchCommand(wrapped, "bro do send now"))
        assertNull(matchCommand(wrapped, "do send now"))
    }

    @Test
    fun `the snapshot keeps the words before the whole wrapped phrase`() {
        val wrapped = store(sendNow, preWord = "bro", postWord = "please")
        assertEquals("hey", matchCommand(wrapped, "hey bro do send now please")!!.snapshot)
    }

    @Test
    fun `tick removes the whole wrapped phrase once`() {
        val wrapped = store(sendNow, preWord = "bro", postWord = "please")
        val first = CommandState().tick(wrapped, "hey bro do send now please")
        assertEquals("hey", first.segment)
        assertNotNull(first.match)
        val revision = first.state.tick(wrapped, "hey bro do send now please")
        assertEquals("hey", revision.segment)
        assertNull(revision.match)
    }

    @Test
    fun `a command opts out of one wrapper word independently`() {
        val noPre = sendNow.copy(usePreWord = false)
        val noPost = sendNow.copy(usePostWord = false)
        val both = store(preWord = "bro", postWord = "please")

        // Opting out of the pre-word leaves it typed, like any surrounding word.
        val withoutPre = both.copy(commands = listOf(noPre))
        assertEquals("", matchCommand(withoutPre, "do send now please")!!.snapshot)
        assertEquals("bro", matchCommand(withoutPre, "bro do send now please")!!.snapshot)
        assertNull(matchCommand(withoutPre, "do send now"))

        // Opting out of the post-word drops the trailing requirement.
        val withoutPost = both.copy(commands = listOf(noPost))
        assertEquals("", matchCommand(withoutPost, "bro do send now")!!.snapshot)
        assertNull(matchCommand(withoutPost, "bro do send now please"))
        assertNull(matchCommand(withoutPost, "do send now"))
    }

    @Test
    fun `an empty global word leaves that side off for every command`() {
        val onlyPost = store(sendNow, postWord = "please")
        assertEquals(listOf("do", "send", "now", "please"), matchCommand(onlyPost, "do send now please")!!.words)
        assertNull(matchCommand(onlyPost, "do send now"))
    }

    @Test
    fun `the longer effective phrase wins a wrapped match`() {
        val short = Command("command-2", "send now", listOf(CommandStep("enter")))
        val wrapped = store(short, sendNow, preWord = "bro")
        assertEquals("command-1", matchCommand(wrapped, "bro do send now")!!.command.id)
        assertEquals("command-2", matchCommand(wrapped, "bro send now")!!.command.id)
    }

    @Test
    fun `a duplicate trigger is refused whatever the opt-outs`() {
        val existing = CommandStore().add(registry, "do send now", listOf(ctrlEnter), usePreWord = false)
        assertEquals(
            CommandError.DUPLICATE_TRIGGER,
            existing.validate(registry, "do send now", listOf(ctrlEnter)),
        )
    }

    @Test
    fun `a wrapper word is off when empty and invalid when wordless or controlled`() {
        assertTrue(validCommandWord(""))
        assertTrue(validCommandWord("  "))
        assertTrue(validCommandWord("bro"))
        assertTrue(validCommandWord("  Bro, "))
        assertFalse(validCommandWord("..."))
        assertFalse(validCommandWord("do\tsend"))
    }

    @Test
    fun `replace tail swaps the corrected words inside the display`() {
        assertEquals(
            "Hello please",
            replaceTail("Hello please do send now", " please do send now", " please"),
        )
        assertEquals("same", replaceTail("same", "same", "same"))
        assertEquals("display", replaceTail("display", "missing", "x"))
    }

    @Test
    fun `plan steps resolve registry keys and carry their own modifiers`() {
        val command =
            Command(
                "command-1",
                "go",
                listOf(CommandStep("enter", Mods.CTRL.bits, 50L), CommandStep("enter")),
            )
        val steps = planSteps(command, registry)
        assertEquals(2, steps.size)
        assertEquals("Enter", steps[0].label)
        assertEquals(ENTER, steps[0].scancode)
        assertEquals(Mods.CTRL.bits, steps[0].mods.bits)
        assertEquals(50L, steps[0].pauseMs)
        assertEquals(Mods.NONE.bits, steps[1].mods.bits)
    }

    @Test
    fun `a custom registry key plans with its usage`() {
        val custom = KeyRegistry().add("Ctrl+F5", 0x3e, Mods.CTRL.bits)
        val steps = planSteps(Command("command-1", "go", listOf(CommandStep("custom-1"))), custom)
        assertEquals(0x3e, steps.single().scancode)
        assertEquals(Mods.NONE.bits, steps.single().mods.bits)
    }

    @Test
    fun `plan steps skip a key the registry no longer has`() {
        val command =
            Command(
                "command-1",
                "go",
                listOf(CommandStep("gone"), CommandStep("enter")),
            )
        val steps = planSteps(command, registry)
        assertEquals(listOf("Enter"), steps.map { it.label })
    }

    @Test
    fun `play steps sends one chord per step in order and stops when inactive`() {
        val sent = mutableListOf<Frame>()
        val session = LinkSession({ sent.add(it) }, { true })
        session.start()
        val steps =
            listOf(
                PlannedStep("Enter", Mods.CTRL, ENTER, 0),
                PlannedStep("Tab", Mods.NONE, TAB, 0),
            )
        var active = true
        assertEquals(2, playSteps(session, steps, active = { active }))
        assertEquals(
            listOf(Frame.Reset, Frame.Key(Mods.CTRL, ENTER), Frame.Key(Mods.NONE, TAB)),
            sent,
        )
        sent.clear()
        active = false
        assertEquals(0, playSteps(session, steps, active = { active }))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `a failing step is reported and the next one still plays`() {
        val sent = mutableListOf<Frame>()
        val failures = mutableListOf<String>()
        val session =
            LinkSession(
                { frame ->
                    if (frame == Frame.Key(Mods.NONE, ENTER)) error("down")
                    sent.add(frame)
                },
                { true },
            )
        session.start()
        val steps =
            listOf(
                PlannedStep("Enter", Mods.NONE, ENTER, 0),
                PlannedStep("Tab", Mods.NONE, TAB, 0),
            )
        assertEquals(1, playSteps(session, steps, onError = { message, _ -> failures.add(message) }))
        assertEquals(listOf(Frame.Reset, Frame.Key(Mods.NONE, TAB)), sent)
        assertEquals(1, failures.size)
    }

    @Test
    fun `a command with no link records a not-sent outcome`() {
        assertEquals(SendOutcome.NO_LINK, commandOutcome(reached = false, sent = 0))
        assertEquals(SendOutcome.SENT, commandOutcome(reached = true, sent = 1))
        assertEquals(SendOutcome.FAILED, commandOutcome(reached = true, sent = 0))
    }

    @Test
    fun `validate refuses an empty or damaged trigger`() {
        assertEquals(
            CommandError.EMPTY_TRIGGER,
            CommandStore().validate(registry, "...", emptyList()),
        )
        assertEquals(
            CommandError.TRIGGER_CONTROL,
            CommandStore().validate(registry, "do\tsend", emptyList()),
        )
    }

    @Test
    fun `validate refuses a duplicate normalized trigger`() {
        val store = CommandStore().add(registry, "do send now", listOf(ctrlEnter))
        assertEquals(
            CommandError.DUPLICATE_TRIGGER,
            store.validate(registry, "Do, send... now!", listOf(ctrlEnter)),
        )
        assertNull(store.validate(registry, "send now", listOf(ctrlEnter)))
        assertNull(
            store.validate(registry, "do send now", listOf(ctrlEnter), exceptId = "command-1"),
        )
    }

    @Test
    fun `validate refuses unknown keys, bad modifiers and out-of-range pauses`() {
        assertEquals(
            CommandError.UNKNOWN_KEY,
            CommandStore().validate(registry, "go", listOf(CommandStep("nope"))),
        )
        assertEquals(
            CommandError.BAD_MODIFIERS,
            CommandStore().validate(registry, "go", listOf(CommandStep("enter", 0x08))),
        )
        assertEquals(
            CommandError.PAUSE_OUT_OF_RANGE,
            CommandStore().validate(
                registry,
                "go",
                listOf(CommandStep("enter", 0, MAX_COMMAND_PAUSE_MS + 1)),
            ),
        )
    }

    @Test
    fun `add trims the trigger and numbers the ids`() {
        val store =
            CommandStore()
                .add(registry, "  do send now  ", listOf(ctrlEnter))
                .add(registry, "go", emptyList())
        assertEquals(listOf("command-1", "command-2"), store.commands.map { it.id })
        assertEquals("do send now", store.commands.first().trigger)
        assertTrue(store.commands.first().enabled)
    }

    @Test
    fun `update keeps the id and the enabled flag, set enabled flips it`() {
        val store = CommandStore().add(registry, "go", listOf(ctrlEnter)).setEnabled("command-1", false)
        val edited = store.update(registry, "command-1", "there", listOf(CommandStep("tab")))
        assertEquals("command-1", edited.commands.single().id)
        assertEquals("there", edited.commands.single().trigger)
        assertFalse(edited.commands.single().enabled)
        assertTrue(
            edited
                .setEnabled("command-1", true)
                .commands
                .single()
                .enabled,
        )
        assertTrue(edited.remove("command-1").commands.isEmpty())
    }

    @Test
    fun `update rewrites the wrapper opt-outs`() {
        val store = CommandStore().add(registry, "go", listOf(ctrlEnter))
        val edited = store.update(registry, "command-1", "go", listOf(ctrlEnter), usePreWord = false)
        assertFalse(edited.commands.single().usePreWord)
        assertTrue(edited.commands.single().usePostWord)
    }

    @Test
    fun `the codec round trips commands with their steps`() {
        val store =
            CommandStore()
                .add(registry, "do send now", listOf(ctrlEnter, ctrlEnter))
                .add(registry, "go", listOf(CommandStep("tab", 0, 0)))
                .setEnabled("command-2", false)
        assertEquals(store, decodeCommands(encodeCommands(store)))
    }

    @Test
    fun `the codec round trips wrapper words and opt-outs`() {
        val store =
            CommandStore()
                .add(registry, "do send now", listOf(ctrlEnter), usePreWord = false)
                .add(registry, "go", listOf(CommandStep("tab")), usePostWord = false)
                .setPreWord("  bro ")
                .setPostWord("please")
        val decoded = decodeCommands(encodeCommands(store))
        assertEquals(store, decoded)
        assertFalse(decoded.commands[0].usePreWord)
        assertTrue(decoded.commands[0].usePostWord)
        assertFalse(decoded.commands[1].usePostWord)
        assertEquals("bro", decoded.preWord)
        assertEquals("please", decoded.postWord)
    }

    @Test
    fun `an empty or absent store decodes to no commands`() {
        assertEquals(CommandStore(), decodeCommands(null))
        assertEquals(CommandStore(), decodeCommands(""))
        assertEquals(CommandStore(), decodeCommands(encodeCommands(CommandStore())))
    }

    @Test
    fun `a legacy command record loads with both wrapper words on`() {
        val step = "enter\u001c1\u001c64"
        val store = decodeCommands("command-1\u001fdo send now\u001f1\u001f" + step)
        assertEquals(1, store.commands.size)
        assertTrue(store.commands.single().usePreWord)
        assertTrue(store.commands.single().usePostWord)
        assertEquals("", store.preWord)
        assertEquals("", store.postWord)
    }

    @Test
    fun `a damaged words header leaves that side off`() {
        val store = decodeCommands("words\u001f\u0007x\u001fplease")
        assertEquals("", store.preWord)
        assertEquals("please", store.postWord)
    }

    @Test
    fun `decode drops damaged, duplicate and invalid records`() {
        val step = "enter\u001c1\u001c64"
        val stored =
            listOf(
                "command-1\u001fdo send now\u001f1\u001f" + step,
                "command-1\u001fagain\u001f1\u001f" + step,
                "command-2\u001fno steps\u001f1\u001fx",
                "\u001fno id\u001f1\u001f" + step,
                "command-3\u001f \u001f1\u001f" + step,
                "command-4\u001fdo..send..now\u001f1\u001f" + step,
                "command-5\u001fdamaged step\u001f1\u001fenter\u001czz\u001c0",
                "command-6\u001fnegative pause\u001f1\u001fenter\u001c0\u001c-5",
                "command-7\u001fgood\u001f0\u001fenter\u001c0\u001c100",
            ).joinToString("\u001e")
        val store = decodeCommands(stored)
        assertEquals(listOf("command-1", "command-7"), store.commands.map { it.id })
        assertEquals(
            1,
            store.commands
                .first()
                .steps.size,
        )
        assertFalse(store.commands.last().enabled)
    }

    @Test
    fun `every refusal names a message resource`() {
        val ids = CommandError.entries.map { it.descriptionRes }
        assertTrue("$ids", ids.none { it == 0 })
        assertEquals(ids.size, ids.distinct().size)
    }
}
