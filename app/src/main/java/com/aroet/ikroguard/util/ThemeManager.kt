package com.aroet.ikroguard.util

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.aroet.ikroguard.data.repository.SettingsRepository

object ThemeManager {

    const val MODE_LIGHT = AppCompatDelegate.MODE_NIGHT_NO
    const val MODE_DARK = AppCompatDelegate.MODE_NIGHT_YES

    fun applySavedTheme(context: Context) {
        val mode = SettingsRepository(context).themeMode
        val effectiveMode = if (mode == MODE_LIGHT) MODE_LIGHT else MODE_DARK
        AppCompatDelegate.setDefaultNightMode(effectiveMode)
    }

    fun setTheme(context: Context, mode: Int) {
        val effectiveMode = if (mode == MODE_LIGHT) MODE_LIGHT else MODE_DARK
        SettingsRepository(context).themeMode = effectiveMode
        AppCompatDelegate.setDefaultNightMode(effectiveMode)
    }
}
