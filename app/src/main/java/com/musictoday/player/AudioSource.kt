package com.musictoday.player

/**
 * Info stream audio dari `YtapiClient::audio(id)` (Task 2, via jembatan UniFFI).
 * `url` adalah `track.best.url`; `expiresInSeconds` ~1 jam sejak
 * 2026-12-21 (dulu ~6 jam; lihat docs/API-CONTRACT.md § Audio). URL tidak pernah di-cache.
 *
 * Invarian (dijamin oleh setiap [AudioSource] yang benar; ditegakkan juga
 * oleh [AudioSource.getAudioValidated]):
 * - `url` tidak pernah kosong/blank — URL kosong tidak boleh sampai ke player
 *   (ExoPlayer gagal opak; lihat bug M6 dan perbaikan M2 di
 *   `PlayerRepository.play`, yang menolak URL kosong sebelum `setMediaUrl`).
 * - `expiresInSeconds` adalah **sisa umur** URL dalam detik, bukan snapshot
 *   mentah (implementasi Rust menguranginya dengan waktu sejak fetch, bug M1);
 *   nilainya tidak pernah negatif (di-clamp ke 0).
 * - `itag` adalah itag format audio yang dipilih (`track.best.itag`).
 *   Sejak 2026-12-21 ytapi (SnapYT) mengembalikan `itag: null` —
 *   nilainya 0 bila server tidak melaporkan itag; 0 hanya penanda
 *   "tidak ada itag", bukan itag YouTube yang valid.
 * - `title` / `artist` adalah metadata lagu dari `SongStream` (C12,
 *   2026-12-22): dipakai [PlayerRepository] untuk mengisi
 *   `MediaMetadata` di MediaItem, supaya notifikasi media / lock screen
 *   / Android Auto menampilkan judul + artis saat lagu berganti.
 *   Keduanya boleh kosong (`""`) bila sumber tidak melaporkannya —
 *   pemutar tetap jalan, hanya metadata yang tidak ditampilkan.
 *   Default `""` supaya konstruksi lama (`StreamInfo(url, expires, itag)`)
 *   tetap kompilasi.
 *
 * Catatan: guard validasi TIDAK diletakkan di konstruktor data class ini
 * dengan sengaja — tes `PlayerRepositoryTest.play_urlKosong_...` membangun
 * `StreamInfo(url = "")` untuk membuktikan `PlayerRepository` yang menolaknya.
 * Validasi dilakukan di [AudioSource.getAudioValidated] dan di pemakai
 * (`PlayerRepository.play`), bukan di konstruktor.
 */
data class StreamInfo(
    val url: String,
    val expiresInSeconds: Long,
    val itag: Int,
    val title: String = "",
    val artist: String = "",
)

/**
 * Sumber URL stream audio. Blocking; boleh throw exception bila API gagal
 * (repository tidak menelan error — pemanggil menampilkan pesan error,
 * bukan crash atau layar kosong).
 *
 * # Kontrak yang dijanjikan setiap implementasi
 *
 * 1. **Boleh (dan harus) throw saat API gagal.** Kegagalan jaringan, HTTP
 *    4xx/5xx, rate-limit, atau respons tak terduga dilempar sebagai exception
 *    — tidak pernah disembunyikan menjadi `StreamInfo` kosong, `null`, atau
 *    URL palsu. Pemanggil (`PlayerRepository`, `PlaybackService`) yang
 *    memutuskan: tampilkan error ke user, retry sekali untuk `IOException`
 *    (perbaikan #16), atau batalkan pemutaran. Kontrak ini yang membuat
 *    bug I2 bisa diperbaiki: `PlaybackService` menangkap exception dari
 *    `play()` alih-alih crash.
 * 2. **Tidak pernah mengembalikan URL kosong/blank.** Bila API tidak
 *    memberikan URL yang valid, lempar — jangan kembalikan `StreamInfo`
 *    dengan `url = ""`. Lapisan Rust sudah menolak format tanpa URL
 *    (perbaikan M5/M6), dan pemakai memverifikasi ulang lewat
 *    [getAudioValidated] / `require` di `PlayerRepository.play`.
 * 3. **Tidak pernah mengembalikan URL kedaluwarsa yang diketahui basi
 *    tanpa memberi tahu.** `expiresInSeconds` adalah sisa umur sebenarnya
 *    (lihat [StreamInfo]); pemakai me-refresh bila `< 60` detik.
 * 4. **Tidak men-cache URL.** URL stream kedaluwarsa ~6 jam
 *    (API-CONTRACT § Audio); setiap `getAudio(id)` harus mengambil yang
 *    segar dari API, bukan dari cache lokal.
 * 5. **Thread-safety.** Implementasi harus aman dipanggil dari beberapa
 *    thread secara bersamaan (callback MediaSession dan thread UI bisa
 *    memanggil `play()` bersamaan; `PlayerRepository` sengaja memanggil
 *    `getAudio()` di luar lock-nya agar thread lain tidak terblokir selama
 *    request jaringan). Implementasi harus stateless, atau melindungi
 *    state internalnya sendiri (mis. `synchronized` / atomik) — pemanggil
 *    tidak akan mengunci untukmu. Dua pemanggilan bersamaan harus
 *    masing-masing mengembalikan hasil yang benar, tanpa merusak state
 *    satu sama lain (diuji di `AudioSourceContractTest`).
 * 6. **Blocking — panggil di luar main thread.** Implementasi melakukan
 *    I/O jaringan sinkron (reqwest blocking lewat UniFFI, ~1–4 detik per
 *    panggilan). Pemanggil wajib menjalankannya di `Dispatchers.IO`
 *    (atau executor resolve di `PlaybackService`, FR3-01); jangan pernah
 *    memanggil `getAudio()` langsung dari main thread.
 * 7. **Argumen.** `id` adalah ID lagu (songId / mediaId), tidak pernah
 *    kosong — pemanggil bertanggung jawab atas itu; implementasi boleh
 *    melempar `IllegalArgumentException` bila `id` blank.
 */
interface AudioSource {
    fun getAudio(id: String): StreamInfo

    /**
     * Guard validasi di level interface (aditif — signature [getAudio]
     * tidak berubah, pemakai lama tidak rusak).
     *
     * Memanggil [getAudio] lalu menegakkan invarian [StreamInfo]:
     * - `url` wajib tidak kosong/blank, kalau tidak lempar
     *   `IllegalArgumentException` — URL kosong ditolak di sini, sebelum
     *   sampai ke player.
     * - `expiresInSeconds` wajib `>= 0`, kalau tidak lempar
     *   `IllegalStateException` (sisa umur negatif berarti implementasi
     *   salah menghitung; `RustAudioSource` sudah men-clamp ke 0).
     *
     * Exception dari [getAudio] sendiri (API gagal) diteruskan apa adanya.
     * Pemakai baru sebaiknya memanggil metode ini; `PlayerRepository`
     * saat ini memvalidasi secara inline (perbaikan M2) dan tetap benar
     * tanpa metode ini.
     */
    fun getAudioValidated(id: String): StreamInfo {
        val info = getAudio(id)
        require(info.url.isNotBlank()) { "URL stream kosong untuk $id" }
        check(info.expiresInSeconds >= 0) {
            "expiresInSeconds negatif (${info.expiresInSeconds}) untuk $id"
        }
        return info
    }
}
