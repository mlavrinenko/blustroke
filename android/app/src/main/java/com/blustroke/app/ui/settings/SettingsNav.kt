package com.blustroke.app.ui.settings

import androidx.compose.runtime.saveable.Saver

/**
 * One row on the Settings list. [title] heads the row and the screen it opens;
 * [summary] says what lives there, so the list stays scannable as sections are
 * added. Declaration order is the order on screen.
 */
enum class SettingsSection(
    val title: String,
    val summary: String,
) {
    PROFILES("Profiles", "One per machine: languages, layout and model"),
    KEYBOARD_LAYOUTS("Keyboard layouts", "Define your own layouts from a drawn keyboard"),
    PAIRING("Pairing", "Connect, reconnect or forget the dongle"),
    APPEARANCE("Appearance", "Theme, light/dark and the custom colours"),
    KEYS("Keys", "The keys the keybar and the commands can press"),
    COMMANDS("Commands", "Trigger phrases that press keys for you"),
    LOGS("Logs", "Link, service, download and command events"),
    DEBUG("Debug", "Measurement tools; not needed for normal use"),
    ABOUT("About", "Version, engine and the active model"),
}

/**
 * The Settings destination: [section] is the one open screen, or null for the
 * section list. Small and pure, so the back behaviour is JVM-testable and the
 * open section survives process death through [SettingsNavSaver].
 */
data class SettingsNav(
    val section: SettingsSection? = null,
) {
    val onList: Boolean get() = section == null

    /** Opens [next] over the list; a section never stacks on a section. */
    fun open(next: SettingsSection): SettingsNav = copy(section = next)

    /** Returns to the list. */
    fun back(): SettingsNav = SettingsNav()
}

/** Persists the open section by name across process death. */
val SettingsNavSaver: Saver<SettingsNav, String> =
    Saver(
        save = { it.section?.name ?: "" },
        restore = { name ->
            SettingsNav(name.takeIf(String::isNotEmpty)?.let(SettingsSection::valueOf))
        },
    )
