package com.musictoday

import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * Stempel waktu cold start (E4, 2026-12-22) — SATU-SATUNYA instrumen
 * pengukuran di kode produksi, tanpa library baru.
 *
 * Latar: dokumen ukur D6 (`docs/STARTUP-MEASURE-PLAN-2026-12-22.md`
 * §3.4) menemukan stempel `Log.d("ColdStart", …)` yang diklaim
 * `docs/analysis/COLDSTART-RAM.md` §8.2.2 TIDAK ADA di kode — batch
 * ukur terpaksa mengandalkan Perfetto atau stempel sementara di branch
 * ukur. Objek ini menutup celah itu secara permanen: enam baris log
 * per proses, di titik-titik yang sudah ada, sehingga TTFD bisa
 * dibaca dari logcat saja (lihat
 * `docs/COLDSTART-RAM-MEASURE-2026-12-22.md` §2).
 *
 * Titik yang distempel (pemanggil, bukan objek ini, yang menentukan
 * maknanya):
 * - `app_onCreate_start` / `core_built` / `app_onCreate_end` —
 *   `MusicTodayApp.onCreate`: `core_built − app_onCreate_start` ≈
 *   waktu `createSharedCore()` (JNA load `.so` + reqwest + FileCache),
 *   satu-satunya pekerjaan berat di `onCreate`.
 * - `activity_onCreate_start` / `first_frame` — `MainActivity`:
 *   `first_frame` dicatat di `LaunchedEffect` yang sama dengan
 *   `startService` setelah frame pertama, jadi
 *   `first_frame − activity_onCreate_start` mencakup `getEngine()`
 *   (ExoPlayer build) di komposisi pertama.
 * - `fully_drawn` — `HomeScreen`, tepat setelah `reportFullyDrawn()`:
 *   `fully_drawn − app_onCreate_start` ≈ TTFD dari sisi aplikasi
 *   (bandingkan dengan `Fully drawn ... in ...ms` sistem).
 *
 * Jam: `SystemClock.elapsedRealtime()` (monotonik, benar untuk durasi)
 * dan jangkar `Process.getStartElapsedRealtime()` (API 24, sama dengan
 * `minSdk` 24) supaya tiap stempel juga membawa
 * `sinceProcessStart` — TTFD dari proses dibuat, tanpa `am start -W`.
 *
 * Bukan perubahan perilaku: hanya `Log.d`, 6 baris per cold start,
 * tanpa alokasi di luar string log, tanpa I/O, tanpa pengaruh pada
 * urutan init. Seluruh badan `mark()` dibungkus try/catch — bila jam
 * atau log tidak tersedia (mis. lingkungan tes tanpa bayangan Android),
 * stempel diam-diam tidak dicatat; pengukuran tidak boleh memecahkan
 * aplikasi. Di bawah Robolectric, `Log.d` dan `SystemClock` dibayangi
 * framework, jadi tes `MusicTodayApp` yang ada tetap jalan.
 */
object ColdStartTrace {
    private const val TAG = "ColdStart"

    /** `elapsedRealtime` saat proses dibuat; 0 bila tidak bisa dibaca. */
    private val processStartMs: Long = try {
        Process.getStartElapsedRealtime()
    } catch (e: Throwable) {
        // Sengaja tanpa Log di sini: bila jam/log tidak tersedia,
        // memanggil Log pun bisa gagal dan merusak inisialisasi kelas.
        0L
    }

    /**
     * Catat satu stempel: `mark=<nama> t=<elapsedRealtime>ms
     * sinceProcessStart=<ms sejak proses dibuat>ms`.
     * `sinceProcessStart=-1` berarti jangkar proses tidak terbaca —
     * pakai selisih antar-stempel saja.
     */
    fun mark(name: String) {
        try {
            val now = SystemClock.elapsedRealtime()
            val sinceStart = if (processStartMs > 0) now - processStartMs else -1L
            Log.d(TAG, "mark=$name t=${now}ms sinceProcessStart=${sinceStart}ms")
        } catch (e: Throwable) {
            // Pengukuran tidak boleh memecahkan aplikasi: diam saja.
            // (e sengaja tidak dipakai — tidak ada yang bergantung pada
            // stempel ini saat runtime.)
        }
    }
}
