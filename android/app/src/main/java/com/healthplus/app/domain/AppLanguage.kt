package com.healthplus.app.domain

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/** Languages the app ships. [tag] is what the backend translation-service and auth-service accept. */
enum class AppLanguage(val tag: String) {
    ENGLISH("en"),
    CHINESE("zh-CN");

    companion object {
        fun current(): AppLanguage {
            val locales = AppCompatDelegate.getApplicationLocales()
            val lang = if (locales.isEmpty) java.util.Locale.getDefault().language else locales[0]?.language
            return if (lang == "zh") CHINESE else ENGLISH
        }

        /** Switches the UI language at runtime; persisted by AppCompat on every API level. */
        fun apply(language: AppLanguage) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
        }
    }
}
