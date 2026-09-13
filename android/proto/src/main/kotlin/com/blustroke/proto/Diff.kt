package com.blustroke.proto

/**
 * Lays out the correction from [old] to [new] in typing order.
 *
 * The phone sends the whole transcript every time, so the dongle works out the
 * smallest correction: keep the longest common prefix, backspace the rest, then
 * type the new tail. [emit] receives each stroke once, in the order it must be
 * pressed.
 *
 * @throws UnknownChar when a character after the common prefix has no stroke on
 * [layout]; [emit] has not been called in that case, because the whole tail is
 * validated before the first stroke.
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
