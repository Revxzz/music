# Review Playback — I1, I2, M2, M3, #15, #16

- **Tanggal:** 2026-12-20 ~23:00 WIB
- **Reviewer:** agen PLAYBACK (#4) — read-only terhadap
  `PlaybackService.kt`, `PlayerRepository.kt`, `RustAudioSource.kt`
  (file panas, sedang diubah agen revisi putaran 2; tidak ada yang diedit
  di sini).
- **Acuan:** `docs/analysis/BUG-LIST.md`, `docs/analysis/REVISION-LOG.md`
  (putaran 1 + putaran 2), kode saat ini di branch `plan/rebuild-2026-12-20`.
- **Status verifikasi keseluruhan: BELUM TERVERIFIKASI.** Semua perbaikan
  Kotlin putaran 1 dan 2 hanya tertulis, belum pernah dieksekusi — blocker
  Gradle yang sama (bug I7: approval timeout 3x, tidak ada `gradlew` yang
  bisa jalan di VM ini). Semua penilaian "tertutup" di bawah ini berarti
  **tertutup di kode yang dibaca**, bukan terbukti lolos tes. Jangan klaim
  lolos sebelum `./gradlew :app:testDebugUnitTest` berhasil dijalankan.

## Ringkasan

| Item | Status | Bukti utama |
|---|---|---|
| I1 — network blocking di main thread | **Tertutup di kode** (oleh koordinator, sebelum putaran 1) | `PlaybackService.kt:48,130-138` |
| I2 — exception AudioSource tidak ditangkap | **Tertutup sebagian** (crash tertutup; error tidak disalurkan ke UI) | `PlaybackService.kt:131-137` |
| M2 — refresh kedua tidak dicek + URL kosong | **Tertutup di kode** (putaran 1) | `PlayerRepository.kt:78-90` |
| M3 — race `playing` / `sleepTimerHandle` | **Tertutup di kode** (putaran 1) | `PlayerRepository.kt:91-93,115-154` |
| #15 — `onStop` hanya pause | **Tertutup di kode** (putaran 2) | `PlaybackService.kt:147-155`, `PlayerRepository.kt:122-130` |
| #16 — retry network di `play` | **Tertutup di kode** (putaran 2) | `PlayerRepository.kt:99-113`, `RustAudioSource.kt:47-54` |

## I1 — Network blocking di main thread: TERTUTUP di kode

- **Asal:** `BUG-LIST.md` I1 — `onPlayFromMediaId` memanggil
  `repository.play()` (reqwest blocking lewat UniFFI, ~1–4 detik) langsung
  dari `MediaSession.Callback` di main thread → ANR.
- **Perbaikan (koordinator, sebelum putaran 1; dicatat di REVISION-LOG
  sebagai "yang sudah diperbaiki koordinator"):**
  - `PlaybackService.kt:48` — `serviceScope = CoroutineScope(SupervisorJob()
    + Dispatchers.IO)`.
  - `PlaybackService.kt:130-138` — `onPlayFromMediaId` hanya melakukan
    `scope.launch { repository.play(mediaId) }` lalu langsung mengembalikan
    `RESULT_SUCCESS`; pekerjaan jaringan berjalan di `Dispatchers.IO`.
  - `PlaybackService.kt:72` — `onDestroy` memanggil `serviceScope.cancel()`,
    jadi coroutine play yang masih berjalan dibatalkan saat service mati.
- **Sisa / catatan:**
  - `onPlayFromMediaId` mengembalikan `RESULT_SUCCESS` **sebelum** play
    benar-benar berhasil (async). Controller mengira perintah sukses
    padahal pemutaran bisa gagal sedetik kemudian — ini trade-off yang
    disengaja agar main thread tidak blokir, tapi tidak ada state loading /
    error yang dikirim balik ke controller (lihat sisa I2).
  - `onPlay` (`:119-121`) memanggil `resumeCurrent()` (`exoPlayer.play()`)
    sinkron di main thread — aman, karena itu hanya resume player lokal,
    bukan panggilan jaringan.

## I2 — Exception AudioSource tidak ditangkap: TERTUTUP SEBAGIAN

- **Asal:** `BUG-LIST.md` I2 — kontrak `AudioSource` "boleh throw", tapi
  `onPlayFromMediaId` tidak `try/catch` dan tetap mengembalikan
  `RESULT_SUCCESS`; exception lolos dari callback di main thread → crash.
- **Perbaikan (koordinator, sebelum putaran 1):**
  - `PlaybackService.kt:131-137` — blok `try { repository.play(mediaId) }
    catch (e: Exception) { Log.e("PlaybackService", "play($mediaId) gagal", e);
    repository.pause() }` di dalam coroutine IO. Exception API gagal tidak
    lagi lolos ke callback → **crash tertutup**.
- **Sisa TERBUKA — error tidak disalurkan ke user/controller:**
  - Perbaikan yang diminta BUG-LIST I2 adalah "kembalikan
    `SessionResult.RESULT_ERROR` (atau kirim error ke UI lewat state)".
    Kode saat ini tidak melakukan keduanya: kegagalan hanya dicatat di
    `Log.e` (`:135`) dan player di-pause (`:136`). Karena `play` berjalan
    async, `RESULT_SUCCESS` sudah terlanjur dikembalikan (`:139`) sebelum
    kegagalan diketahui — tidak ada jalan untuk mengubahnya menjadi
    `RESULT_ERROR` setelah itu.
  - Akibat: API gagal sekali → tidak crash (bagus), tapi user tidak diberi
    tahu apa-apa; pemutaran diam-diam tidak jalan. Ini melanggar semangat
    rencana "error shown to user, not a crash" — separuh pertama terpenuhi,
    separuh kedua belum.
  - Tindak lanjut yang disarankan (bukan dikerjakan di sini): kirim error
    ke UI lewat state (mis. `PlaybackState` / error callback dari
    `PlayerRepository` ke `PlaybackService`, lalu `MediaSession` custom
    command atau `Player.Listener.onPlayerError`), atau setidaknya tampilkan
    notifikasi/toast. Perlu keputusan desain, bukan sekadar `try/catch`.

## M2 — Refresh kedua tidak dicek + URL kosong: TERTUTUP di kode

- **Asal:** `BUG-LIST.md` M2 — `play()` refresh sekali bila
  `expiresInSeconds < 60`, tapi hasil refresh kedua tidak dicek; URL basi
  tetap dimainkan.
- **Perbaikan (putaran 1, REVISION-LOG "Kotlin — M2, M3, I6, I8"):**
  - `PlayerRepository.kt:78-88` — setelah refresh kedua, bila
    `info.expiresInSeconds < 60` lagi, lempar `IllegalStateException`
    ("URL stream masih hampir kedaluwarsa setelah refresh — batal memutar
    $songId"). URL basi tidak dimainkan.
  - `PlayerRepository.kt:90` — `require(info.url.isNotBlank())` sebelum
    `setMediaUrl`, jadi URL kosong/blank ditolak sebelum menyentuh
    ExoPlayer (menutup juga separuh M6 di sisi Kotlin).
- **Tes tertulis (BELUM TERVERIFIKASI):**
  `PlayerRepositoryTest.kt:173` `play_refreshKeduaJugaBasi_melemparDanTidakMemutar`
  dan `:191` `play_urlKosong_melemparSebelumSetMediaUrl`.
- **Sisa / catatan:**
  - Refresh kedua memakai `audioSource.getAudio()` langsung (`:80`), bukan
    `fetchAudio()` — jadi tidak ikut di-retry jaringan (sengaja, per #16:
    "itu sudah percobaan kedua"). Bila refresh kedua gagal karena
    `IOException` sesaat, `play()` langsung melempar; dapat diterima,
    tapi perlu dicatat sebagai perilaku yang disengaja.
  - Ambang `< 60` kini konsisten dengan Rust (`<`, bukan `<=`) setelah
    perbaikan M1 putaran 1 — tidak ada lagi perbedaan pendapat di
    `expiresInSeconds == 60`.

## M3 — Race `playing` / `sleepTimerHandle`: TERTUTUP di kode

- **Asal:** `BUG-LIST.md` M3 — `playing` hanya `@Volatile`, `play()` /
  `pause()` / `next()` tidak sinkron; `sleepTimerHandle` dibaca/ditulis
  dari thread UI dan thread scheduler tanpa sinkronisasi.
- **Perbaikan (putaran 1):**
  - `PlayerRepository.kt:66` — satu `lock = Any()`; `@Volatile` dihapus.
  - Semua baca/tulis `playing` dan `sleepTimerHandle` di dalam
    `synchronized(lock)`: `play()` `:91-93`, `pause()` `:115-118`,
    `stop()` `:123-129`, `close()` `:133-137`, `next()` `:141-146`,
    `setSleepTimer()` `:151-161`.
  - Pemanggilan jaringan `getAudio()` sengaja **di luar** lock (`:78-88`,
    komentar `:60-62`) agar thread lain tidak terblokir selama request.
- **Tes tertulis (BELUM TERVERIFIKASI):** tidak ada tes konkurensi baru
  untuk M3 di `PlayerRepositoryTest` — penutupannya hanya dari pembacaan
  kode. Tes kontrak konkurensi baru ditulis untuk `AudioSource` sendiri
  (`AudioSourceContractTest.getAudio_duaPemanggilanBersamaan_...`, juga
  BELUM TERVERIFIKASI).
- **Sisa / catatan (observasi, bukan bug baru):**
  - Dua `play()` bersamaan masih bisa interleave di luar lock: keduanya
    fetch, lalu keduanya `setMediaUrl` + `play` berurutan di dalam lock —
    yang terakhir menang, tidak ada korupsi state, tapi tidak ada
    serialisasi "lagu mana yang akhirnya diputar". Dapat diterima untuk
    pemutar satu lagu; bila nanti ada antrean, butuh serialisasi penuh
    (mis. `Mutex` / antrean perintah).
  - `next()` (`:140-148`) memanggil `play(songId)` **di luar** lock setelah
    melepasnya — jendela kecil di mana `pause()` dari thread lain bisa
    menyela antara `stop()` dan `play()`. Sama seperti di atas: tidak ada
    korupsi, hanya urutan yang tidak dijamin.

## #15 — `onStop` hanya pause: TERTUTUP di kode

- **Asal:** REVISION-CANDIDATES #15 — `onStop` hanya memanggil `pause()`,
  sehingga perintah stop dari notifikasi/media tidak pernah benar-benar
  menghentikan playback.
- **Perbaikan (putaran 2, REVISION-LOG "Kotlin — #15"):**
  - `PlayerRepository.kt:122-130` — metode baru `stop()`: `player.stop()`
    + `playing = false` + batalkan `sleepTimerHandle`, semua di dalam
    `synchronized(lock)`.
  - `PlaybackService.kt:147-155` — `onStop` kini memanggil
    `repository.stop()` lalu `stopService()` (callback yang dipasok di
    `:63`), bukan hanya pause.
- **Tes tertulis (BELUM TERVERIFIKASI):** tidak ada tes baru khusus #15 di
  `PlayerRepositoryTest` (10 tes saat ini tidak mencakup `stop()`).
  Disarankan: tes `stop_menghentikanPlayerDanMembatalkanTimer` mengikuti
  pola `setSleepTimerNol_membatalkanTimer`.
- **Sisa:** tidak ada yang terbuka dari sisi kode; hanya verifikasi tes
  yang belum ada.

## #16 — Retry network di `PlayerRepository.play`: TERTUTUP di kode

- **Asal:** REVISION-CANDIDATES #16 — tidak ada retry untuk error jaringan
  sementara di `play` (Rust sudah me-retry 429/5xx sendiri, perbaikan I5,
  tapi putusnya koneksi lokal tetap langsung gagal).
- **Perbaikan (putaran 2, REVISION-LOG "Kotlin — #16"):**
  - `PlayerRepository.kt:99-113` — `fetchAudio()` me-retry **sekali**
    hanya untuk `IOException`, jeda `retryDelayMillis` (default 500 ms,
    0 di tes — parameter konstruktor `:69`); error API tidak di-retry;
    refresh tidak ikut di-retry.
  - `RustAudioSource.kt:47-54` — `BridgeException.Network` dipetakan ke
    `IOException("network: ...")` agar retry ini terpicu oleh error
    jaringan nyata; `Http`/`Api`/`Json`/`RateLimited` dibiarkan apa adanya.
- **Tes tertulis (BELUM TERVERIFIKASI):**
  `PlayerRepositoryTest.kt:206`
  `play_retrySekaliSaatNetworkError_laluSukses` dan `:228`
  `play_networkErrorDuaKali_melemparDanTidakMemutar` (fake
  `FlakyAudioSource`, `:33-44`).
- **Sisa / catatan:**
  - Retry memakai `Thread.sleep(retryDelayMillis)` (`:109`) di thread
    pemanggil — aman saat ini karena `PlaybackService` memanggil lewat
    `Dispatchers.IO`, tapi pemanggil langsung di main thread akan
    membeku 500 ms. Kontrak baru di `AudioSource.kt` menegaskan pemanggil
    wajib di luar main thread.
  - Tidak ada backoff (jeda tetap 500 ms, sekali saja) — sesuai desain
    "sekali", bukan kekurangan.

## Konteks terkait (di luar 6 item, dicatat agar tidak dilaporkan ulang)

- **C3 (factory tidak pernah di-assign):** tertutup oleh koordinator —
  `MusicTodayApp.kt:32` memasang
  `PlaybackService.audioSourceFactory = { RustAudioSource() }` saat
  aplikasi start; fallback yang melempar di `PlaybackService.kt:58-63`
  kini hanya pengaman.
- **M12 (executor sleep timer tanpa shutdown):** tertutup putaran 2 —
  `PlayerRepository.close()` (`PlayerRepository.kt:132-138`) +
  `SleepTimerScheduler.shutdown()` dan pemanggilan dari
  `PlaybackService.onDestroy` (`PlaybackService.kt:72-74`).
- **M1 (stempel waktu fetch):** tertutup putaran 1 di Rust +
  `RustAudioSource.kt:57-68` (sisa umur = `expiresInSeconds - elapsed`,
  clamp 0).

## Yang masih terbuka (ringkasan untuk koordinator)

1. **I2 — penyaluran error ke user (TERBUKA).** Crash tertutup, tapi
   kegagalan play hanya masuk `Log.e`; tidak ada `RESULT_ERROR` maupun
   state error ke UI. Butuh keputusan desain (state error / custom
   command) — bukan perbaikan satu baris.
2. **Verifikasi Kotlin (TERBUKA, blocker I7).** Semua penutupan di atas
   adalah pembacaan kode. Tes yang menutup M2 (2 tes), #16 (2 tes),
   dan kontrak `AudioSource` (7 tes baru) belum pernah dieksekusi.
   Tidak ada tes untuk `stop()` (#15) dan tidak ada tes konkurensi
   untuk M3 di `PlayerRepositoryTest`.
3. **Observasi non-blokir:** interleave dua `play()` bersamaan (M3) dan
   `Thread.sleep` di jalur retry (I1/#16) — perilaku yang disengaja dan
   aman dalam pemakaian saat ini, dicatat di atas agar tidak dilaporkan
   ulang sebagai bug.
