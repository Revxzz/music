package com.musictoday

import android.graphics.drawable.Drawable
import android.util.Log

/**
 * Penjaga splash berbasis tema (H2, 2026-12-22).
 *
 * Splash F3 adalah tema (`Theme.MusicToday.Splash`): sistem menggambar
 * `splash_background` sebagai starting window SEBELUM kode aplikasi
 * berjalan — tahap itu tidak bisa diselamatkan dari kode aplikasi bila
 * drawable-nya rusak (sistem sendiri yang menggambar; kegagalan di sana
 * berarti tidak ada starting window, bukan crash aplikasi). Yang BISA
 * dijaga dari sini: jalur activity. [MainActivity.onCreate] memverifikasi
 * drawable splash bisa dimuat SEBELUM `setTheme` + `super.onCreate`, dan
 * bila gagal, launch tetap lanjut dengan tema biasa + peringatan di logcat,
 * bukan crash. Verifikasi ini satu kali per launch, tanpa delay buatan.
 */
object SplashTheme {
    private const val TAG = "SplashTheme"

    /**
     * True bila [loadSplash] berhasil memuat drawable (non-null); false
     * bila throw atau null. Tidak pernah throw — pemakaian di jalur launch
     * tidak boleh menjadi penyebab crash baru.
     *
     * [loadSplash] diinjeksikan supaya logika keputusan bisa diuji tanpa
     * Resources Android; [MainActivity] mengisinya dengan
     * `ResourcesCompat.getDrawable(resources, R.drawable.splash_background, theme)`.
     */
    fun splashUsable(loadSplash: () -> Drawable?): Boolean =
        try {
            loadSplash() != null
        } catch (e: Exception) {
            Log.w(TAG, "Drawable splash gagal dimuat — fallback ke tema biasa: ${e.message}")
            false
        }
}
