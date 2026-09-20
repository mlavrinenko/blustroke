package com.blustroke.app.ui.settings

import androidx.compose.runtime.saveable.Saver
import com.blustroke.app.R

/**
 * One row on the Settings list. [titleRes] heads the row and the screen it
 * opens; [summaryRes] says what lives there, so the list stays scannable as
 * sections are added. Declaration order is the order on screen.
 */
enum class SettingsSection(
    val titleRes: Int,
    val summaryRes: Int,
) {
    DEVICES(R.string.settings_devices_title, R.string.settings_devices_summary),
    KEYBOARD_LAYOUTS(R.string.settings_keyboard_layouts_title, R.string.settings_keyboard_layouts_summary),
    PAIRING(R.string.settings_pairing_title, R.string.settings_pairing_summary),
    APPEARANCE(R.string.settings_appearance_title, R.string.settings_appearance_summary),
    LANGUAGE(R.string.settings_language_title, R.string.settings_language_summary),
    DECODING(R.string.settings_decoding_title, R.string.settings_decoding_summary),
    DIARIZATION(R.string.settings_diarization_title, R.string.settings_diarization_summary),
    SESSIONS(R.string.settings_sessions_title, R.string.settings_sessions_summary),
    HOTWORDS(R.string.settings_hotwords_title, R.string.settings_hotwords_summary),
    KEYS(R.string.settings_keys_title, R.string.settings_keys_summary),
    COMMANDS(R.string.settings_commands_title, R.string.settings_commands_summary),
    LOGS(R.string.settings_logs_title, R.string.settings_logs_summary),
    DEBUG(R.string.settings_debug_title, R.string.settings_debug_summary),
    ABOUT(R.string.settings_about_title, R.string.settings_about_summary),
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
