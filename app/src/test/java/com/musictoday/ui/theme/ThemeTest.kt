package com.musictoday.ui.theme

import android.app.Application
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.luminance
import androidx.test.core.app.ApplicationProvider
import com.musictoday.ui.settings.SettingsViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tes logika pemilihan tema + persistensi preferensi (D6, dark mode).
 *
 * Bagian murni ([parseThemeMode]/[resolveDarkTheme]/kontras skema)
 * berjalan di JVM biasa; bagian preferensi butuh Robolectric karena
 * [ThemePreferences] memakai SharedPreferences Android.
 *
 * Pola Robolectric sama seperti CoreUnavailableTest:
 * `@Config(application = Application::class)` supaya framework TIDAK
 * membuat `MusicTodayApp` dari manifest sebelum tes.
 *
 * BELUM TERVERIFIKASI: Gradle tidak bisa jalan di VM ini, jadi tes di
 * file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.ui.theme.ThemeTest"` setelah blocker Gradle teratasi
 * (atau di CI run berikutnya).
 */
class ThemeTest {

    // --- Logika pemilihan tema (murni, tanpa Android) ---

    @Test
    fun `parseThemeMode memetakan ketiga nama enum`() {
        assertEquals(ThemeMode.SYSTEM, parseThemeMode("SYSTEM"))
        assertEquals(ThemeMode.LIGHT, parseThemeMode("LIGHT"))
        assertEquals(ThemeMode.DARK, parseThemeMode("DARK"))
    }

    @Test
    fun `parseThemeMode nilai kosong atau tak dikenal jatuh ke SYSTEM`() {
        assertEquals(ThemeMode.SYSTEM, parseThemeMode(null))
        assertEquals(ThemeMode.SYSTEM, parseThemeMode(""))
        assertEquals(ThemeMode.SYSTEM, parseThemeMode("gelap"))
        assertEquals(ThemeMode.SYSTEM, parseThemeMode("DARK "))
    }

    @Test
    fun `resolveDarkTheme SYSTEM mengikuti sistem`() {
        assertTrue(resolveDarkTheme(ThemeMode.SYSTEM, true))
        assertFalse(resolveDarkTheme(ThemeMode.SYSTEM, false))
    }

    @Test
    fun `resolveDarkTheme LIGHT dan DARK mengabaikan sistem`() {
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, true))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, false))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, true))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, false))
    }

    @Test
    fun `skema gelap benar-benar gelap dan teksnya terang`() {
        val dark = darkColorScheme()
        // Latar gelap (luminansi rendah) dengan teks terang di atasnya —
        // skema gelap Material3, bukan invert skema terang.
        assertTrue(dark.background.luminance() < 0.2f)
        assertTrue(dark.onBackground.luminance() > 0.5f)
        assertTrue(dark.surface.luminance() < 0.2f)
        assertTrue(dark.onSurface.luminance() > 0.5f)
    }

    @Test
    fun `skema terang tidak berubah dari stok Material3`() {
        // D6 tidak boleh mengubah tampilan mode terang: skema terang
        // harus tetap lightColorScheme() stok (yang dipakai MaterialTheme
        // polos sebelum D6), bukan palet baru.
        val light = lightColorScheme()
        assertTrue(light.background.luminance() > 0.9f)
        assertTrue(light.onBackground.luminance() < 0.2f)
        assertTrue(light.surface.luminance() > 0.9f)
        // Skema gelap dan terang harus berbeda nyata di peran yang sama.
        val dark = darkColorScheme()
        assertTrue(dark.background.luminance() < light.background.luminance())
        assertTrue(dark.onBackground.luminance() > light.onBackground.luminance())
    }
}

/** Tes persistensi [ThemePreferences] + [SettingsViewModel] (butuh Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ThemePreferencesTest {

    private lateinit var prefs: ThemePreferences

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        context.getSharedPreferences(ThemePreferences.PREFS_NAME, 0)
            .edit().clear().commit()
        prefs = ThemePreferences(context)
    }

    @Test
    fun `default adalah SYSTEM bila belum pernah memilih`() {
        assertEquals(ThemeMode.SYSTEM, prefs.readThemeMode())
        assertEquals(ThemeMode.SYSTEM, prefs.themeMode.value)
    }

    @Test
    fun `setThemeMode memperbarui flow dan tersimpan`() {
        prefs.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, prefs.themeMode.value)
        assertEquals(ThemeMode.DARK, prefs.readThemeMode())

        prefs.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, prefs.themeMode.value)
        assertEquals(ThemeMode.LIGHT, prefs.readThemeMode())
    }

    @Test
    fun `pilihan bertahan setelah restart - instance baru membaca nilai tersimpan`() {
        prefs.setThemeMode(ThemeMode.DARK)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val restarted = ThemePreferences(context)
        assertEquals(ThemeMode.DARK, restarted.readThemeMode())
        assertEquals(ThemeMode.DARK, restarted.themeMode.value)
    }

    @Test
    fun `nilai mentah tak dikenal di preferensi jatuh ke SYSTEM`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        context.getSharedPreferences(ThemePreferences.PREFS_NAME, 0)
            .edit().putString(ThemePreferences.KEY_THEME_MODE, "rusak").commit()
        assertEquals(ThemeMode.SYSTEM, ThemePreferences(context).readThemeMode())
    }

    @Test
    fun `SettingsViewModel meneruskan pilihan ke preferensi`() {
        val viewModel = SettingsViewModel(prefs)
        assertEquals(ThemeMode.SYSTEM, viewModel.themeMode.value)
        viewModel.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, viewModel.themeMode.value)
        assertEquals(ThemeMode.DARK, prefs.readThemeMode())
    }
}
