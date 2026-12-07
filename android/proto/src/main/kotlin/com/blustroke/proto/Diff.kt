package com.blustroke.proto

/**
 * Lays out the correction from [old] to [new] in typing order.
 */
fun plan(
    old: String,
    new: String,
    layout: Layout,
    emit: (Stroke) -> Unit,
) {
    val oldPoints = old.codePoints().toArray()
    val newPoints = new.codePoints().toArray()

    var common = 0
    while (common < oldPoints.size && common < newPoints.size && oldPoints[common] == newPoints[common]) {
        common++
    }

    // Validate the tail before emitting: a key press cannot be taken back, so a
    // failure must land before the first stroke.
    for (index in common until newPoints.size) {
        layout.strokesFor(newPoints[index])
    }

    for (index in common until oldPoints.size) {
        emit(Stroke.backspace())
    }
    for (index in common until newPoints.size) {
        for (stroke in layout.strokesFor(newPoints[index])) {
            emit(stroke)
        }
    }
}

data class SwitchChord(
    val mods: Mods,
    val scancode: Int,
) {
    /** True for a modifier-only hotkey such as Alt+Shift, which has no key. */
    val isModifierOnly: Boolean get() = scancode == 0
}

/** The outcome of [planRuns]: the text actually typeable, and where it left off. */
data class RunPlan(
    /** [new] without the characters no layout could type. */
    val typed: String,
    /** The index of the layout the host is left in. */
    val endIndex: Int,
)

fun planRuns(
    old: String,
    new: String,
    layouts: List<Layout>,
    currentIndex: Int,
    chord: SwitchChord?,
    onUnknown: (Int) -> Unit = {},
    emit: (Stroke) -> Unit,
): RunPlan {
    require(layouts.isNotEmpty()) { "at least one layout is required" }
    var active = currentIndex.coerceIn(0, layouts.lastIndex)
    // Without a chord the host cannot leave the active layout, so only that
    // layout's characters are reachable; with one, every listed layout is.
    val reachable = if (chord == null) listOf(layouts[active]) else layouts
    val typed = filterTypeable(new, reachable, onUnknown)
    val oldPoints = old.codePoints().toArray()
    val newPoints = typed.codePoints().toArray()

    var common = 0
    while (common < oldPoints.size && common < newPoints.size && oldPoints[common] == newPoints[common]) {
        common++
    }
    for (index in common until oldPoints.size) {
        emit(Stroke.backspace())
    }

    var index = common
    while (index < newPoints.size) {
        val point = newPoints[index]
        if (layouts[active].canType(point)) {
            for (stroke in layouts[active].strokesFor(point)) {
                emit(stroke)
            }
            index++
            continue
        }
        val target = layouts.indexOfFirst { it.canType(point) }
        val hotkey = chord
        if (target < 0 || (target != active && hotkey == null)) {
            onUnknown(point)
            index++
            continue
        }
        if (target != active && hotkey != null) {
            // The host only cycles forward, so the fewest presses is the
            // forward distance along the ring.
            repeat((target - active + layouts.size) % layouts.size) {
                emit(Stroke.SwitchLayout(hotkey.scancode, hotkey.mods))
            }
        }
        active = target
        for (stroke in layouts[active].strokesFor(point)) {
            emit(stroke)
        }
        index++
    }
    return RunPlan(typed, active)
}

/** The code points of [text] some layout can type, in order. */
private fun filterTypeable(
    text: String,
    layouts: List<Layout>,
    onUnknown: (Int) -> Unit,
): String {
    val typed = StringBuilder(text.length)
    text.codePoints().forEach { point ->
        if (layouts.any { it.canType(point) }) typed.appendCodePoint(point) else onUnknown(point)
    }
    return typed.toString()
}

/** Whether this layout can type [point]; [strokesFor] throws when it cannot. */
private fun Layout.canType(point: Int): Boolean =
    try {
        strokesFor(point)
        true
    } catch (_: UnknownChar) {
        false
    }
