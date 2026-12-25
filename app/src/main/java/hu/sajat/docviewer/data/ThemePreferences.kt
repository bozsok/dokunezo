package hu.sajat.docviewer.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/**
 * Alkalmazásszintű világos/sötét téma kezelő.
 * Alapértelmezett mód: VILÁGOS (a rendszer beállításától függetlenül).
 */
object ThemePreferences {

    private const val PREFS_NAME = "docviewer_theme_prefs"
    private const val KEY_DARK_MODE = "dark_mode_enabled"

    @JvmStatic
    fun isDarkMode(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DARK_MODE, false)
    }

    @JvmStatic
    fun applySavedTheme(context: Context) {
        val dark = isDarkMode(context)
        AppCompatDelegate.setDefaultNightMode(
            if (dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )
    }

    @JvmStatic
    fun toggleTheme(context: Context): Boolean {
        val nextDark = !isDarkMode(context)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_MODE, nextDark)
            .apply()
        AppCompatDelegate.setDefaultNightMode(
            if (nextDark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )
        return nextDark
    }
}
