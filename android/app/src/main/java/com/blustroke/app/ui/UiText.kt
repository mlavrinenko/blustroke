package com.blustroke.app.ui

/**
 * A user-facing string named by its `R.string` id plus any format arguments.
 *
 * The pure state models (`DictateState`, `ModelsState`, the error enums) run in
 * JVM tests with no Android `Context`, so they cannot resolve a resource
 * themselves. They return a [UiText] instead and the Compose layer resolves it
 * with `stringResource`, which keeps the words out of the code and the mapping
 * testable without Robolectric.
 */
data class UiText(
    val id: Int,
    val args: List<Any> = emptyList(),
) {
    constructor(id: Int, vararg args: Any) : this(id, args.toList())
}
