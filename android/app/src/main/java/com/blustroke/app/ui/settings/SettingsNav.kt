package com.blustroke.app.ui.settings

import androidx.compose.runtime.saveable.Saver
import com.blustroke.app.BuildConfig
import com.blustroke.app.R

/**
 * One row on the Settings list.
 */
enum class SettingsSection(
    val titleRes: Int,
    val summaryRes: Int,
    val group: SettingsGroup,
) {
    DEVICES(R.string.settings_devices_title, R.string.settings_devices_summary, SettingsGroup.SETUP),
    KEYBOARD_LAYOUTS(
        R.string.settings_keyboard_layouts_title,
        R.string.settings_keyboard_layouts_summary,
        SettingsGroup.SETUP,
    ),
    PAIRING(R.string.settings_pairing_title, R.string.settings_pairing_summary, SettingsGroup.SETUP),
    DECODING(R.string.settings_decoding_title, R.string.settings_decoding_summary, SettingsGroup.DICTATION),
    HOTWORDS(R.string.settings_hotwords_title, R.string.settings_hotwords_summary, SettingsGroup.DICTATION),
    COMMANDS(R.string.settings_commands_title, R.string.settings_commands_summary, SettingsGroup.DICTATION),
    KEYS(R.string.settings_keys_title, R.string.settings_keys_summary, SettingsGroup.DICTATION),
    APPEARANCE(R.string.settings_appearance_title, R.string.settings_appearance_summary, SettingsGroup.APP),
    LANGUAGE(R.string.settings_language_title, R.string.settings_language_summary, SettingsGroup.APP),
    SESSIONS(R.string.settings_sessions_title, R.string.settings_sessions_summary, SettingsGroup.APP),
    DIARIZATION(R.string.settings_diarization_title, R.string.settings_diarization_summary, SettingsGroup.APP),
    LOGS(R.string.settings_logs_title, R.string.settings_logs_summary, SettingsGroup.SUPPORT),
    DEBUG(R.string.settings_debug_title, R.string.settings_debug_summary, SettingsGroup.SUPPORT),
    ABOUT(R.string.settings_about_title, R.string.settings_about_summary, SettingsGroup.SUPPORT),
}

/** The four groups the section list is read in: what it talks to, how it hears, how it looks, what to send. */
enum class SettingsGroup(
    val titleRes: Int,
) {
    SETUP(R.string.settings_group_setup),
    DICTATION(R.string.settings_group_dictation),
    APP(R.string.settings_group_app),
    SUPPORT(R.string.settings_group_support),
    ;

    fun sections(debug: Boolean = BuildConfig.DEBUG): List<SettingsSection> =
        SettingsSection.entries.filter { it.group == this && (debug || it != SettingsSection.DEBUG) }
}

/** A null section shows the list. */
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
