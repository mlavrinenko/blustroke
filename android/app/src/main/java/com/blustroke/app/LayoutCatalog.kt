package com.blustroke.app

import com.blustroke.proto.Layout
import com.blustroke.proto.Russian
import com.blustroke.proto.UsEnglish

/**
 * A host keyboard layout the dongle can type through, by stable id.
 *
 * Layouts are data, not a Kotlin `when`: the app ships the generic ones it can
 * verify, and a profile names one by id. An id this build no longer knows
 * resolves to the default, so a store from another build still yields a layout
 * instead of crashing dictation.
 */
data class LayoutChoice(
    val id: String,
    val name: String,
    val layout: Layout,
)

/** The built-in layouts, and the id a profile uses until it names another. */
object LayoutCatalog {
    const val DEFAULT_ID: String = "us"

    val builtIn: List<LayoutChoice> =
        listOf(
            LayoutChoice("us", "English (US)", UsEnglish),
            LayoutChoice("ru", "Russian (ЙЦУКЕН)", Russian),
        )

    /** The choice named by [id], or the default when it is unknown or null. */
    fun resolve(id: String?): LayoutChoice = builtIn.firstOrNull { it.id == id } ?: builtIn.first { it.id == DEFAULT_ID }

    /** The display name for [id], for lists that are not pickers. */
    fun name(id: String?): String = resolve(id).name
}
