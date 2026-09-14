package com.blustroke.app.ui.settings

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import com.blustroke.app.R

/**
 * One selectable app interface language. [tag] is a BCP-47 tag; the empty tag
 * is the system default.
 */
enum class AppLanguage(
    val tag: String,
    val labelRes: Int,
) {
    SYSTEM("", R.string.language_system_default),
    ENGLISH("en", R.string.language_english),
    RUSSIAN("ru", R.string.language_russian),
    CHINESE("zh-CN", R.string.language_chinese),
    ;

    companion object {
        /** The choice matching [tag], falling back to [SYSTEM]. */
        fun fromTag(tag: String): AppLanguage = entries.firstOrNull { it.tag == tag } ?: SYSTEM
    }
}

/**
 * The per-app language, through the framework `LocaleManager` on Android 13+
 * and a stored tag plus an activity recreation on Android 10-12.
 *
 * The tag the selector offers for Chinese is `zh-CN` (not a bare `zh`): the
 * Simplified strings ship under `values-zh-rCN`, and Android's resource match
 * is strict about a requested region, so `zh` would not select that folder.
 */
object AppLanguageSwitcher {
    /** The currently selected tag, read from the platform on 13+. */
    fun current(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = context.getSystemService(LocaleManager::class.java)
            val tags = manager?.applicationLocales?.toLanguageTags().orEmpty()
            return AppLanguage.fromTag(tags)
        }
        return AppLanguage.fromTag(LanguagePrefs(context).load())
    }

    /** Applies [language]; recreates the activity on Android 12 and below. */
    fun set(
        context: Context,
        language: AppLanguage,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = context.getSystemService(LocaleManager::class.java) ?: return
            manager.applicationLocales =
                if (language.tag.isEmpty()) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.tag)
                }
        } else {
            LanguagePrefs(context).save(language.tag)
            (context as? Activity)?.recreate()
        }
    }
}
