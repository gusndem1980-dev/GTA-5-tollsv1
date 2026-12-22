package com.gusndem.gta5tools

import android.content.Context

/**
 * Shared local preferences across MainActivity, EditorActivity, and RadioActivity.
 * Defaults to Indonesian language (isEnglish = false) and dark console theme (darkTheme = true).
 */
object AppPrefs {
    private const val PREFS_NAME = "gta5tools_global_prefs"
    private const val KEY_DARK_THEME = "dark_theme"
    private const val KEY_IS_ENGLISH = "is_english"

    fun isDarkTheme(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DARK_THEME, true)

    fun setDarkTheme(context: Context, dark: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_THEME, dark)
            .apply()
    }

    fun isEnglish(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_IS_ENGLISH, false)

    fun setEnglish(context: Context, english: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_IS_ENGLISH, english)
            .apply()
    }
}
