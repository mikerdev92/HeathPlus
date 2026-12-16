package com.healthplus.app.domain

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate

/**
 * Light / Dark / System. Saved on the phone; applied through AppCompat's night mode, which recreates open
 * activities so pages are rebuilt with the matching colours. "System" follows the phone's dark theme (Android 10+;
 * older phones have none, so it is light there).
 */
enum class AppTheme(val nightMode: Int) {
    SYSTEM(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM),
    LIGHT(AppCompatDelegate.MODE_NIGHT_NO),
    DARK(AppCompatDelegate.MODE_NIGHT_YES);

    companion object {
        private const val PREFS = "app_theme"
        private const val KEY = "theme"

        fun current(context: Context): AppTheme =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
                ?.let { name -> values().firstOrNull { it.name == name } } ?: SYSTEM

        /** Called once at app start. */
        fun init(context: Context) {
            AppCompatDelegate.setDefaultNightMode(current(context).nightMode)
        }

        fun apply(context: Context, theme: AppTheme) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.name).apply()
            AppCompatDelegate.setDefaultNightMode(theme.nightMode)
        }

        /** Whether [context]'s configuration (after AppCompat's night mode) is dark. */
        fun isDark(context: Context): Boolean =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
