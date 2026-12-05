package com.sshcommander.app

import android.content.res.Resources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Interface language chosen in Settings. */
enum class AppLanguage { SYSTEM, RU, EN }

/**
 * Current interface language. Texts are written in place as [tr] pairs, so the same code works
 * in activities, widgets, notifications, the tile and plain JVM tests, and switching the language
 * takes effect at once (Compose reads [isRu] as state and redraws).
 * SYSTEM: Russian when the system language is Russian, English for any other.
 */
object L {
    var isRu by mutableStateOf(Locale.getDefault().language == "ru")
        private set

    /** Locale for dates and numbers in the current language. */
    val locale: Locale get() = if (isRu) Locale("ru") else Locale.ENGLISH

    fun apply(choice: AppLanguage, systemLanguage: String = systemLanguage()) {
        isRu = when (choice) {
            AppLanguage.SYSTEM -> systemLanguage == "ru"
            AppLanguage.RU -> true
            AppLanguage.EN -> false
        }
    }

    private fun systemLanguage(): String =
        runCatching { Resources.getSystem().configuration.locales[0].language }.getOrDefault(Locale.getDefault().language)
}

/** Text in the current interface language. */
fun tr(ru: String, en: String): String = if (L.isRu) ru else en
