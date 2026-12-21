package com.musictoday.player

import uniffi.musictoday_core.MusicToday

/**
 * [DownloadUrlProvider] nyata (perbaikan I6): memanggil
 * `api/download/v3` lewat jembatan UniFFI ([MusicToday.download]).
 *
 * Pilihan URL (lihat LEDGER.md, caveat I6): `proxyUrl` adalah jalur
 * resumable ytapi (`/api/download/stream`, mendukung Range → 206) —
 * dipakai bila ada, karena [DownloadWorker] mengandalkan resume.
 * `downloadUrl` adalah file hasil resolve server (MP3 320 kbps di
 * sampel) — fallback bila proxy tidak ada. `selectedFormat`
 * (Opus 71 kbps) hanya label pilihan hemat: respons tidak membawa URL
 * per format, jadi label itu tidak bisa dipakai untuk memilih URL.
 *
 * Format → ekstensi (perbaikan N5): sumber URL menentukan ekstensi
 * file, karena format tidak bisa ditebak dari URL-nya sendiri —
 * `proxyUrl` adalah stream Opus 71 kbps → `.opus`, `downloadUrl`
 * adalah file hasil resolve server (sampel: MP3 320 kbps) → `.mp3`.
 * Pemetaan ini bertumpu pada sampel download/v3; bila server suatu
 * hari me-resolve format lain untuk `downloadUrl`, pemetaan ini harus
 * direvisi (jangan menebak format dari URL yang tidak memberi
 * petunjuk — kasus yang tidak bisa diputuskan memakai default
 * `.opus` dari [DownloadUrlProvider.getDownloadUrlWithExtension]).
 *
 * Blocking (reqwest blocking di Rust) — dipanggil dari `doWork()` yang
 * sudah berjalan di Dispatchers.IO, jadi tidak memblokir main thread.
 */
class RustDownloadUrlProvider(
    private val core: MusicToday = MusicToday(),
) : DownloadUrlProvider {
    override fun getDownloadUrl(songId: String): String =
        getDownloadUrlWithExtension(songId).first

    override fun getDownloadUrlWithExtension(songId: String): Pair<String, String> {
        val info = core.download(songId)
        // I6-tes#3: `?:` saja hanya menangani null — `proxyUrl` kosong
        // atau hanya spasi harus ikut jatuh ke `downloadUrl`.
        val proxyUrl = info.proxyUrl?.takeIf { it.isNotBlank() }
        if (proxyUrl != null) {
            // S-05 (Fix Pass 3): pertahanan berlapis di sisi Kotlin —
            // Rust sudah menolak URL non-https di parse_download, tapi
            // batas UniFFI tidak boleh jadi celah bila validasi Rust
            // suatu hari regresi. URL http:// DITOLAK, bukan fallback
            // diam-diam ke downloadUrl: respons yang membawa cleartext
            // sudah mencurigakan sebagai satu kesatuan.
            return requireHttps(proxyUrl, songId, "proxyUrl") to "opus"
        }
        val url = info.downloadUrl
        require(url.isNotBlank()) {
            "download/v3 tidak mengembalikan URL untuk $songId"
        }
        return requireHttps(url, songId, "downloadUrl") to "mp3"
    }

    /**
     * S-05 (Fix Pass 3): hanya URL `https://` dengan host tidak kosong
     * yang boleh diteruskan ke [DownloadWorker]/ExoPlayer. Skema lain
     * (http, ftp, file, ...) atau URL tanpa host ditolak dengan
     * [IllegalArgumentException] yang menyebut songId + sumbernya.
     * Dipakai `java.net.URI` (bukan `android.net.Uri`) supaya tetap
     * bisa diuji sebagai unit test JVM murni tanpa Robolectric.
     */
    private fun requireHttps(url: String, songId: String, source: String): String {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull()
        val ok = uri != null &&
            uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank()
        require(ok) {
            "download/v3 mengembalikan URL non-https untuk $songId dari $source — ditolak (S-05)"
        }
        // BUG-SWEEP-B1 butir 1: kembalikan URL yang SUDAH di-trim — nilai
        // yang divalidasi di atas adalah versi trim; mengembalikan yang
        // mentah berarti memakai nilai yang belum tentu sama dengan yang
        // lolos validasi (mis. spasi di depan skema lolos trim tapi ikut
        // terkirim ke OkHttp).
        return url.trim()
    }
}
