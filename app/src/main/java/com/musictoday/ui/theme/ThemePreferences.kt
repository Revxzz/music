package com.musictoday.ui.theme

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Preferensi tema (D6) di atas SharedPreferences — tanpa dependensi baru
 * (DataStore menambah library + ukuran APK; SharedPreferences sudah ada
 * di framework dan cukup untuk satu pilihan enum).
 *
 * [themeMode] diisi SEKALI dari preferensi saat objek dibuat, jadi
 * MainActivity membaca pilihan tersimpan SEBELUM frame pertama — tidak
 * ada kilatan tema terang saat restart dalam mode gelap. [setThemeMode]
 * menulis preferensi (apply, asinkron ke disk tapi langsung terlihat di
 * memori) lalu memperbarui flow, sehingga UI bereaksi seketika dan
 * pilihan bertahan setelah restart.
 */
class ThemePreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(readThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun readThemeMode(): ThemeMode = parseThemeMode(prefs.getString(KEY_THEME_MODE, null))

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    companion object {
        const val PREFS_NAME = "musictoday_settings"
        const val KEY_THEME_MODE = "theme_mode"
    }
}
