package com.musictoday

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.Configuration
import com.musictoday.data.MusicRepository
import com.musictoday.data.RustMusicRepository
import com.musictoday.data.local.MusicDatabase
import com.musictoday.player.AudioSource
import com.musictoday.player.DownloadUrlProvider
import com.musictoday.player.DownloadWorker
import com.musictoday.player.PlaybackService
import com.musictoday.player.RustDownloadUrlProvider
import com.musictoday.rust.RustAudioSource
import uniffi.musictoday_core.MusicToday

/**
 * Application MusicToday (perbaikan C3/I6 dari audit bug 2026-12-20).
 *
 * Fix Pass 2 (F1 + F4/F5): SATU instance [MusicToday] bersama untuk
 * seluruh aplikasi — [sharedCore]. Sebelumnya `MusicToday()` dikonstruksi
 * 4 kali (RustMusicRepository, RustDownloadUrlProvider, RustAudioSource di
 * MainActivity, RustAudioSource di factory PlaybackService): tiap instance
 * = pool reqwest sendiri + flag `fallback_active` sendiri, sehingga
 * banner "Mode cadangan" hanya mencerminkan instance repository dan
 * fallback saat memutar/mengunduh tidak pernah memunculkan banner.
 * Sekarang semua konsumen disuntik instance yang sama:
 * [musicRepository], [audioSource], [downloadUrlProvider].
 *
 * F1: instance bersama dibangun dengan
 * `MusicToday.newWithCache(cacheDir)` (bukan `MusicToday()` biasa),
 * sehingga home/search memakai FileCache Rust (TTL home 1 jam, search
 * 300 detik per ruling M7) — bukan memanggil jaringan di tiap request.
 * Bila `newWithCache` gagal (mis. direktori cache tidak bisa dipakai),
 * aplikasi tetap jalan dengan `MusicToday()` tanpa cache + Log.w — jangan
 * crash saat start hanya karena cache.
 *
 * - Memasang [PlaybackService.audioSourceFactory] ke [audioSource] yang
 *   sama (bukan instance [RustAudioSource] baru) saat aplikasi start,
 *   jadi service tidak pernah berjalan dengan factory `null` (C3) dan
 *   mesin playback tunggal memakai core bersama.
 * - Menyediakan WorkManager [Configuration] dengan [DownloadWorker.Factory]
 *   agar [DownloadWorker] (butuh MusicDatabase + DownloadUrlProvider)
 *   bisa dibuat WorkManager. Provider unduhan nyata adalah
 *   [RustDownloadUrlProvider] (perbaikan I6, putaran revisi 1): memanggil
 *   `api/download/v3` lewat jembatan UniFFI, memakai `proxyUrl` yang
 *   bisa di-resume.
 */
class MusicTodayApp : Application(), Configuration.Provider {

    /**
     * SATU instance MusicToday bersama (F1/F4): dibuat sekali di
     * [onCreate] dengan `newWithCache(cacheDir)`. Semua konsumen
     * (repository, audio source, download provider) memakai ini.
     * `lateinit`: Application.onCreate selalu jalan sebelum komponen lain.
     */
    lateinit var sharedCore: MusicToday
        private set

    /** Repository data di atas [sharedCore] — dipakai MainActivity/NavGraph. */
    lateinit var musicRepository: MusicRepository
        private set

    /** AudioSource pemutar di atas [sharedCore] — dipakai mesin playback tunggal. */
    lateinit var audioSource: AudioSource
        private set

    /** Provider unduhan nyata (I6) di atas [sharedCore]; bisa diganti di tes. */
    lateinit var downloadUrlProvider: DownloadUrlProvider

    override fun onCreate() {
        super.onCreate()
        // Cold start (COLDSTART-RAM.md §2.1): `createSharedCore()` adalah
        // satu-satunya pekerjaan berat di sini dan ia BLOCKING di main
        // thread — JNA memuat `.so` (double-load `loadIndirect`) +
        // `YtapiClient::new()` + `FileCache::new()`. Ia sengaja TETAP
        // sinkron: `musicRepository`/`audioSource` dibaca sinkron oleh
        // MainActivity/NavGraph di komposisi pertama, dan `lateinit` yang
        // belum terisi akan crash bila core diisi dari thread latar
        // (plus `PlaybackService.getEngine` punya fallback yang akan
        // membuat instance MusicToday KEDUA bila `audioSource` belum
        // siap — melanggar invarian satu-core F1/F4). Memindahkan init
        // core ke background butuh kontrak "core belum siap" di
        // NavGraph/ViewModel — di luar cakupan worker ini; lihat
        // COLDSTART-RAM.md §3 (kerja blocking tersisa).
        // Cold start GILA (COLDSTART-RAM.md §8, butir 1): stempel waktu
        // `createSharedCore()` — JNA memuat `.so` + `YtapiClient::new()`
        // + `FileCache::new()` di main thread (lihat komentar di atas).
        // Ini Log.d SEMENTARA untuk batch ukur (§5.4): bila angkanya
        // < 100 ms di HP 2 GB, async-init core TIDAK dikerjakan
        // (kompleksitas tidak sebanding). Hapus sebelum rilis.
        val coreInitStartMs = SystemClock.elapsedRealtime()
        sharedCore = coreFactory?.invoke(this) ?: createSharedCore()
        Log.d(
            "ColdStart",
            "createSharedCore: ${SystemClock.elapsedRealtime() - coreInitStartMs} ms",
        )
        musicRepository = RustMusicRepository(sharedCore)
        audioSource = RustAudioSource(sharedCore)
        downloadUrlProvider = RustDownloadUrlProvider(sharedCore)
        PlaybackService.audioSourceFactory = { audioSource }
    }

    /**
     * F1: bangun instance bersama dengan cache file di [cacheDir].
     * Gagal → fallback `MusicToday()` tanpa cache (Log.w), bukan crash.
     */
    private fun createSharedCore(): MusicToday {
        return try {
            MusicToday.newWithCache(cacheDir.absolutePath)
        } catch (e: Exception) {
            Log.w(
                "MusicTodayApp",
                "newWithCache(${cacheDir.absolutePath}) gagal — jalan tanpa cache",
                e,
            )
            MusicToday()
        }
    }

    /**
     * FR3-04: getter ini membaca [downloadUrlProvider] yang baru diisi di
     * [onCreate]. Aman karena auto-init WorkManager dimatikan di manifest
     * (androidx.startup.InitializationProvider di-remove): WorkManager baru
     * diinisialisasi saat getInstance() pertama dipanggil, setelah onCreate().
     * Jangan aktifkan lagi auto-init tanpa mengubah getter ini.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(
                DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)
            )
            .build()

    companion object {
        /**
         * Seam tes (F4): pabrik instance [MusicToday] bersama. Produksi
         * memakai [MusicToday.newWithCache] (lihat [createSharedCore]);
         * tes memasang pabrik yang mengembalikan fake (konstruktor
         * `MusicToday(NoPointer)`) agar tidak menyentuh kode native.
         * Null = jalur produksi. Direset tes setelah dipakai supaya
         * tidak bocor ke tes lain.
         */
        var coreFactory: ((Context) -> MusicToday)? = null
    }
}
