package com.musictoday

import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes penjaga splash (H2, 2026-12-22).
 *
 * [SplashTheme.splashUsable] adalah keputusan murni "drawable bisa
 * dimuat atau tidak" — tiga tes pertama menguji keputusan itu tanpa
 * Resources Android (loader diinjeksikan sebagai lambda). Tes keempat
 * menguji wiring nyata: layer-list `splash_background` + logo
 * `logo_musictoday.png` harus ter-resolve dan ter-inflate; bila
 * referensi di themes.xml / splash_background.xml putus, tes ini gagal.
 *
 * Yang TIDAK diuji di sini (butuh perangkat/CI): tampilan splash saat
 * cold start dan perilaku starting window sistem.
 */
@RunWith(RobolectricTestRunner::class)
class SplashThemeTest {

    @Test
    fun `drawable berhasil dimuat berarti splash bisa dipakai`() {
        assertTrue(SplashTheme.splashUsable { ColorDrawable(Color.RED) })
    }

    @Test
    fun `drawable null berarti splash tidak bisa dipakai`() {
        assertFalse(SplashTheme.splashUsable { null })
    }

    @Test
    fun `load throw berarti splash tidak bisa dipakai bukan crash`() {
        assertFalse(
            SplashTheme.splashUsable {
                throw Resources.NotFoundException("splash_background hilang")
            },
        )
    }

    @Test
    fun `drawable splash asli berhasil dimuat dari resource`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(
            SplashTheme.splashUsable {
                ResourcesCompat.getDrawable(
                    context.resources,
                    R.drawable.splash_background,
                    context.theme,
                )
            },
        )
    }
}
