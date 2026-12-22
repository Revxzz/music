package com.musictoday.ui.settings

import android.content.Context
import android.util.Log
import coil3.SingletonImageLoader
import java.io.File

/**
 * Penghapus cache aplikasi (D3, 2026-12-22).
 *
 * Dua cache yang dihapus — dan hanya dua ini:
 * 1. Cache gambar Coil: memory cache + disk cache (`image_cache` di
 *    bawah cacheDir) lewat [SingletonImageLoader] bawaan. Tidak ada
 *    ImageLoader kustom di aplikasi ini (semua layar memakai
 *    `AsyncImage` Coil 3 bawaan), jadi singleton-lah yang dipakai.
 * 2. Cache file Rust (`MusicToday` dibuat dengan
 *    `newWithCache(cacheDir)` di MusicTodayApp): `FileCache`
 *    menulis `*.json` langsung di akar cacheDir (home/search/explore/
 *    charts/moods, TTL masing-masing). Hanya file `*.json` di akar
 *    cacheDir yang dihapus — bukan seluruh isi cacheDir.
 *
 * Yang TIDAK ikut terhapus, sengaja:
 * - Lagu yang diunduh: `filesDir/downloads/` (DownloadWorker), bukan cacheDir.
 * - Database lokal (Room: playlist, favorit, riwayat): direktori databases.
 * - File lain di cacheDir yang bukan `*.json` (mis. milik library lain).
 *
 * Kedua langkah dijalankan walau langkah lain gagal, lalu semua
 * kegagalan dilaporkan sekaligus sebagai [IllegalStateException] —
 * hapus cache yang setengah jalan tanpa kabar lebih buruk daripada
 * gagal dengan pesan yang jujur. [SettingsViewModel] menangkapnya
 * menjadi state error, bukan crash.
 */
interface CacheCleaner {
    suspend fun clearAll()
}

class RealCacheCleaner(
    private val context: Context,
    /**
     * Seam tes: penghapus cache gambar. Produksi memakai Coil bawaan
     * ([clearCoilImageCache]); tes menyuntik lambda perekam / pelempar
     * supaya perilaku [clearAll] bisa diuji tanpa ImageLoader asli.
     */
    private val clearImageCache: suspend () -> Unit = { clearCoilImageCache(context) },
) : CacheCleaner {

    override suspend fun clearAll() {
        val failures = mutableListOf<String>()
        try {
            clearImageCache()
        } catch (e: Exception) {
            failures.add("cache gambar: ${e.message ?: e.javaClass.simpleName}")
        }
        try {
            clearRustFileCache(context.cacheDir)
        } catch (e: Exception) {
            failures.add("cache data: ${e.message ?: e.javaClass.simpleName}")
        }
        if (failures.isNotEmpty()) {
            throw IllegalStateException("Gagal menghapus cache (${failures.joinToString("; ")})")
        }
    }

    companion object {
        /** Hapus memory + disk cache Coil bawaan. Disk cache `null` = belum pernah dipakai. */
        suspend fun clearCoilImageCache(context: Context) {
            val imageLoader = SingletonImageLoader.get(context)
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        }

        /**
         * Hapus entri cache file Rust: hanya `*.json` di akar [cacheDir].
         * Mengembalikan jumlah file yang berhasil dihapus (untuk log).
         * File yang gagal dihapus dihitung, bukan ditelan diam-diam.
         */
        fun clearRustFileCache(cacheDir: File): Int {
            val files = cacheDir.listFiles { file ->
                file.isFile && file.extension == "json"
            } ?: return 0
            var deleted = 0
            var failed = 0
            for (file in files) {
                if (file.delete()) deleted++ else failed++
            }
            Log.i("RealCacheCleaner", "Cache file Rust: $deleted dihapus, $failed gagal")
            if (failed > 0) {
                throw IllegalStateException("$failed file cache data gagal dihapus")
            }
            return deleted
        }
    }
}
