package com.blustroke.app.ui

/** A user-facing string named by its `R.string` id plus any format arguments. */
data class UiText(
    val id: Int,
    val args: List<Any> = emptyList(),
) {
    constructor(id: Int, vararg args: Any) : this(id, args.toList())
}
