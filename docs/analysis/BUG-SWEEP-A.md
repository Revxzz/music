# Bug Sweep A — PlaybackService (rewrite Media3, fix pass Kotlin)

- **Worker:** sapu bug A (PlaybackService), satu gelombang datar (8 worker)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD saat audit:** `0d622ae` (rewrite di `e572954`)
- **Tanggal:** 2026-12-21 ~10:15 WIB
- **Cakupan:** `PlaybackService.kt` (seluruh file), `PlayerRepository.kt`
  (`resolveStreamForSession` + sinkronisasi `playing`), `FIX-PASS-KOTLIN.md`
  §3 butir 33, `PLAYBACK-REVIEW.md`, `FINAL-REVIEW-3.md` FR3-07 + FR3-10.
- **Metode:** baca kode + lacak jalur eksekusi antar-thread (main /
  `playback-resolve` / sleep-timer); cek pemakai `repository.isPlaying` di
  `PlayerViewModel` (`playNowAsync`, `:384`) dan `MainActivity`
  (MediaController `onIsPlayingChanged`, `:144`); verifikasi pola
  `ForwardingPlayer` (`play()`/`setPlayWhenReady()` bisa di-override,
  keduanya delegasi langsung ke player mentah) lewat referensi Media3.
- **Gradle TIDAK dijalankan** (rusak di VM ini). **Tidak ada klaim kompilasi
  hijau** — ground truth adalah log CI. Perbaikan di bawah adalah perubahan
  kecil yang hanya memakai API yang sudah dipakai file yang sama
  (`ForwardingPlayer`, `synchronized(lock)`, `currentSongId`, `isPlaying`).

## Ringkasan vonis

| Vonis | Jumlah |
|---|---|
| Bug nyata ditemukan | **7** (B1–B7) |
| Diperbaiki di pass ini | **2** (B1, B2) |
| Dicatat saja — butuh Player.Listener / keputusan / log CI | **5** (B3–B7) |
| Diperiksa, diputuskan BUKAN bug | 6 (lihat §3) |

---

## 1. Bug nyata

### B1 — Resolve yang gagal ikut mematikan lagu lain yang sedang diputar — DIPERBAIKI

- **Lokasi lama:** `PlaybackService.kt:282` (`repository.pause()` tanpa syarat
  di `catch` `SessionCallback.onAddMediaItems`).
- **Jalur eksekusi konkret:**
  1. Lagu B diputar dari UI — `PlayerRepository.play("B")` → ExoPlayer
     jalan, `playing = true`, `currentId = "B"`.
  2. Android Auto / kontrol lain meminta lagu A → `onAddMediaItems`
     → resolve A di executor `playback-resolve` → `getAudio("A")` gagal
     (jaringan putus / URL basi).
  3. `catch` memanggil `repository.pause()` tanpa syarat → ExoPlayer
     di-pause → **B berhenti**, padahal B tidak ada hubungannya dengan A.
     User mendengar musik berhenti + melihat error tentang A.
- **Perbaikan (commit pass ini):** `PlaybackService.kt:295-297` — pause
  hanya bila lagu yang gagal itu lagu yang sedang berjalan
  (`repository.currentSongId == failingId`). Bila lagu lain sedang berjalan,
  error tetap dilaporkan lewat `playbackError` + `future.setException(e)`,
  tapi lagu itu tidak disentuh. Bila tidak ada yang berjalan, `pause()`
  lama pun no-op, jadi tidak ada jalur yang kehilangan efeknya. Kasus yang
  dipertahankan sama seperti dulu: tap ulang lagu yang sedang berjalan lalu
  resolve-nya gagal → lagu itu tetap di-pause (perilaku error lama).
- **Bukti perbaikan diuji:** belum — butuh log CI / tes perangkat
  (skenario: B jalan dari UI, resolve A gagal, B tetap jalan).

### B2 — Resume dari notifikasi tidak menyentuh `repository.playing` — DIPERBAIKI

- **Lokasi lama:** `PlaybackService.kt` `SessionPlayer` hanya meng-override
  `pause()`/`stop()`; `play()`/`setPlayWhenReady()` tidak ada. Ini
  keterbatasan (b) dari FIX-PASS-KOTLIN §3 butir 33 — terbukti bug nyata
  dengan jalur eksekusi konkret (bukan sekadar divergensi flag):
- **Jalur eksekusi konkret:**
  1. Lagu jalan, user pause dari notifikasi → `SessionPlayer.pause()` →
     `repository.pause()` → `playing = false` (benar).
  2. User resume dari notifikasi / media key → sesi memanggil
     `SessionPlayer.play()` langsung (pola Media3: perintah tanpa mediaId
     tidak lewat `onAddMediaItems`) → ExoPlayer jalan, tapi
     `repository.playing` **tetap `false`**.
  3. User membuka PlayerScreen → `PlayerViewModel.playNowAsync()`
     (`PlayerViewModel.kt:384`) mengecek
     `player.isPlaying && player.currentSongId == currentSongId` →
     `false` → mengira belum ada yang memutar → memanggil `playNow()` →
     **lagu diputar ulang dari awal** padahal sedang jalan.
- **Perbaikan (commit pass ini):**
  - `PlayerRepository.kt:353-358` — metode baru `markPlayingFromSession()`:
    `synchronized(lock) { playing = true }` + `onPlaybackStarted`
    (di luar lock, pola sama seperti `playInternal` /
    `resolveStreamForSession`). Idempotent; TIDAK menyentuh player (sesi
    yang menggerakkannya) dan tidak mengubah `currentId` (lagu tidak
    berganti saat resume).
  - `PlaybackService.kt:350-354` — `SessionPlayer.play()` memanggil
    `markPlayingFromSession()` lalu `super.play()`.
  - `PlaybackService.kt:364-376` — `SessionPlayer.setPlayWhenReady()`
    juga disinkronkan: `true` → `markPlayingFromSession()`,
    `false` → `repository.pause()`. MediaController bisa memulai/menjeda
    lewat `setPlayWhenReady` langsung, bukan `play()`/`pause()` — pola
    ini dikonfirmasi referensi Media3 (sesi → `play()`; controller →
    `setPlayWhenReady(true)`).
  - Tidak ada rekursi baru: repository menggerakkan ExoPlayer mentah lewat
    `ExoPlayerPlayer` (`:213-225`), bukan lewat `SessionPlayer`; `super`
    mendelegasikan langsung ke ExoPlayer mentah.
- **Asumsi yang dicatat di KDoc:** sesi hanya memanggil
  `setPlayWhenReady` untuk perintah play/pause asli, bukan saat sekadar
  memasang antrean. Bila log perangkat menunjukkan jeda spontan saat
  antrean dipasang, cabut cabang `false`-nya saja (cabang `true` wajib
  dipertahankan).
- **Bukti perbaikan diuji:** belum — butuh log CI + tes perangkat
  (skenario: pause lalu resume dari notifikasi, buka PlayerScreen, lagu
  tidak restart).

---

## 2. Bug nyata — dicatat saja (butuh Player.Listener / keputusan / log CI)

### B3 — Pause saat resolve berjalan: sesi tetap memainkan lagu yang sudah di-resolve

- **Lokasi:** `PlaybackService.kt` `SessionCallback.onAddMediaItems`
  + `SessionPlayer` (tidak ada mekanisme pembatalan).
- **Jalur eksekusi konkret:**
  1. User tap lagu A (controller minta play-by-mediaId) → `onAddMediaItems`
     mengembalikan future, resolve jalan di `playback-resolve` (~1–4 dtk).
  2. Selama resolve, user tap pause → `SessionPlayer.pause()` →
     `repository.pause()` → `playing = false`, ExoPlayer pause.
  3. Resolve selesai → `future.set(resolved)` → sesi memasang item ke
     player dan — karena permintaan awal adalah play — memanggil
     `player.play()` tanpa mengecek pause yang terjadi di antaranya.
  4. **Audio A mulai jalan padahal user baru saja menekan pause.**
- **Kenapa tidak diperbaiki di sini:** perbaikan yang benar butuh
  menahan/menelan satu pemanggilan `play()` sesi berikutnya (flag sekali
  pakai bersama antara `SessionCallback` dan `SessionPlayer`), tapi
  `onAddMediaItems` tidak menerima flag "play vs sekadar tambah antrean":
  bila batch-nya ternyata hanya tambah-antrean (tanpa play), flag itu
  tertinggal dan menelan resume asli user berikutnya — menukar satu bug
  dengan bug lain. Alternatifnya (gagalkan future) memberi error palsu ke
  controller. Keduanya butuh verifikasi perilaku sesi di perangkat + satu
  keputusan desain, bukan perbaikan kecil.
- **Mitigasi yang SUDAH didapat dari B2:** `SessionPlayer.play()` kini
  memanggil `markPlayingFromSession()`, jadi setelah B3 terjadi, flag
  `playing` menjadi `true` dan konsisten dengan kenyataan (audio jalan).
  Sebelum B2, B3 meninggalkan DUA kesalahan sekaligus: audio jalan +
  flag `false`. Sekarang tinggal satu: audio jalan padahal user menekan
  pause (user bisa pause lagi — menjengkelkan, tapi bisa pulih).
- **Yang dibutuhkan:** log/tes perangkat yang memastikan sesi memang
  memanggil `play()` setelah future selesai meski sudah di-pause, lalu
  keputusan: flag penahan sekali-pakai vs terima perilaku Media3 standar.

### B4 — Sleep timer habis saat resolve berjalan: lagu baru tetap mulai

- **Lokasi:** `PlayerRepository.setSleepTimer` + `PlaybackService.kt`
  `SessionCallback` (akar sama dengan B3).
- **Jalur eksekusi konkret:** user pasang sleep timer 1 menit, lalu di
  detik ke-59 tap lagu baru → timer habis saat resolve berjalan →
  `pause()` + `stopSelf()` → resolve selesai → sesi memainkan lagu baru.
  Timer sudah berbunyi (pause sempat terjadi) tapi lagu baru tetap jalan.
- **Kenapa tidak diperbaiki:** akar penyebab sama dengan B3 (tidak ada
  pembatalan resolve / penahan play sesi). Ikut tertutup bila B3
  diputuskan; tidak ada perbaikan lokal yang aman dan terpisah.

### B5 — `playing` tertinggal `true` bila sesi tidak memutar item ter-resolve — KETERBATASAN DIKETAHUI, tetap ada

- **Lokasi:** `PlayerRepository.kt:320-336` (`resolveStreamForSession`
  menandai `playing = true` sebelum sesi benar-benar memutar), KDoc
  `:298-318` sudah mencatatnya (FIX-PASS-KOTLIN §3 butir 33a).
- **Jalur eksekusi konkret:** controller hanya menambah antrean tanpa
  play → `onAddMediaItems` → resolve sukses → `playing = true`,
  `currentId = lagu` → sesi memasang item tapi tidak memutar → flag
  tertinggal `true` sampai pause/play berikutnya. Dampak: `next()`
  mengira sedang memutar (me-`stop()` dulu — tidak berbahaya, hanya
  sia-sia) dan UI yang membaca `repository.isPlaying` menampilkan
  "memutar" padahal diam.
- **Kenapa tidak diperbaiki:** satu-satunya sumber kebenaran adalah state
  ExoPlayer sendiri — butuh `Player.Listener.onIsPlayingChanged`
  (FR3-07). B2 menutup sisi sebaliknya (resume tanpa resolve), tapi sisi
  ini tidak bisa ditutup dari callback resolve.

### B6 — FR3-07: tidak ada `Player.Listener` — error pemutaran tidak pernah diamati

- **Lokasi:** tidak ada `addListener`/`Player.Listener` di `player/`
  (hanya `MediaController` di `MainActivity.kt:144`).
- **Dampak konkret:** `onPlayerError` (URL tak bisa dibuka, format tak
  didukung, jaringan putus saat streaming) tidak masuk `playbackError`,
  tidak tampil ke user, tidak menghentikan `playing`; STATE_ENDED tidak
  disinkronkan ke repository (auto-advance hanya jalan lewat listener
  `MediaController` di Activity — mati saat Activity tidak hidup).
- **Kenapa tidak diperbaiki:** perubahan besar (listener di ExoPlayer
  process-scoped + sinkronisasi `playing`/`playbackError` + sinyal
  STATE_ENDED), di luar kewenangan sapu bug kecil ini. Butuh keputusan +
  log CI.

### B7 — FR3-10: ExoPlayer tidak pernah di-release; `setSleepTimer` service mati

- **Lokasi:** `PlaybackService.kt` `setSleepTimer` (tidak ada pemanggil di
  `app/src/main/`), `PlayerRepository.close()` (tidak dipanggil siapa
  pun), tidak ada `exoPlayer.release()` di mana pun (hanya di komentar).
- **Kenapa tidak diperbaiki:** mesin playback sengaja process-scoped
  (Fix Pass 3 item 4: `onDestroy` hanya melepas MediaSession + executor,
  bukan mesin) — "tidak pernah di-release" adalah konsekuensi desain itu,
  bukan kelalaian satu baris. Perlu keputusan pemilik `release()` (service
  `onDestroy` vs process-scoped by design) + penyambungan/penghapusan
  `setSleepTimer`, bukan perbaikan bug.

---

## 3. Diperiksa, diputuskan BUKAN bug

| # | Yang diperiksa | Hasil |
|---|---|---|
| 1 | Future resolve tidak pernah selesai (leak) saat `onDestroy` memanggil `resolveExecutor.shutdownNow()` | Bukan bug. `onDestroy` melepas MediaSession dulu, baru mematikan executor; sesi yang sudah dilepas tidak akan memakai future itu lagi. `SettableFuture` yang tidak pernah di-set hanya menunggu GC; tidak ada thread yang bocor (executor dimatikan). `onAddMediaItems` juga tidak bisa terpanggil setelah `onDestroy` (callback sesi + `onDestroy` sama-sama di main thread, dan sesi sudah dilepas). |
| 2 | `resolveExecutor.execute` melempar `RejectedExecutionException` | Tidak terjadi di jalur nyata (alasan sama dengan butir 1: executor hanya dimatikan di `onDestroy` setelah sesi dilepas). |
| 3 | `onDestroy` membatalkan sleep timer lewat `shutdownTimers()` padahal playback process-scoped | Bukan bug praktis. Jalur `onDestroy` yang nyata: tombol Stop (playback sudah di-stop juga) atau sistem mematikan service (proses ikut mati). Timer yang dibatalkan tidak meninggalkan musik jalan selamanya di jalur mana pun. |
| 4 | Dua `play()` bersamaan / jendela stop-lalu-play di `nextInternal` | Sudah dicatat PLAYBACK-REVIEW (M3): interleave di luar lock, yang terakhir menang, tidak ada korupsi state. Bukan regresi rewrite; di luar cakupan. |
| 5 | `repository.pause()` dipanggil dari thread resolve / sleep-timer (bukan main thread) | Pola yang sudah ada sejak lama (PLAYBACK-REVIEW I2: `pause()` dari coroutine IO; sleep timer dari thread-nya sendiri). ExoPlayer mentolerirnya dalam praktik di codebase ini; tidak ada jalur gagal konkret yang bisa ditunjukkan secara statis. Dicatat sebagai observasi, bukan bug. |
| 6 | `getEngine` double-checked locking + `audioSourceFactory` `var` biasa | Benar (volatile + synchronized). Factory ditulis Application saat start, sebelum dipakai; tidak ada jalur gagal konkret. |

## 4. Observasi kecil (bukan bug, tidak diperbaiki)

- **Error usang tidak dibersihkan saat resume:** `markPlayingFromSession()`
  tidak menghapus `_playbackError`. Resume yang sukses berarti pemutaran
  jalan, jadi error lama (bila ada) bisa tertinggal tampil. Sengaja tidak
  diubah di pass ini (perubahan perilaku di luar bug yang ditulis); bila
  diputuskan, satu baris `_playbackError.value = null` di
  `markPlayingFromSession()` — sama seperti `playGuarded` saat `play()`
  sukses — adalah perbaikannya.
- **Multi-item `onAddMediaItems` yang gagal di tengah:** item sebelum yang
  gagal sudah me-resolve (masing-masing menandai `playing = true` /
  `currentId`), lalu penjaga B1 membandingkan `currentSongId` dengan id
  yang gagal — bila berbeda, pause dilewati dan flag bisa tertinggal
  `true`. Itu keterbatasan B5 yang sama, bukan regresi B1.

## 5. Yang hanya bisa dibuktikan log CI / perangkat

1. **B1:** skenario B jalan dari UI + resolve A gagal → B tetap jalan;
   plus kompilasi `SessionPlayer`/`SessionCallback` setelah edit.
2. **B2:** pause lalu resume dari notifikasi → `repository.isPlaying`
   `true`; buka PlayerScreen → lagu tidak restart dari awal. Serta
   override `play()`/`setPlayWhenReady()` cocok dengan Media3 1.5.0.
3. **B3/B4:** verifikasi dispatch sesi di perangkat (apakah sesi memang
   memanggil `play()` setelah future selesai meski sudah di-pause) —
   penentu desain perbaikan B3.
4. **Asumsi B2 cabang `false`:** tidak ada jeda spontan saat controller
   sekadar memasang antrean (bila ada, cabut cabang `false` saja).
5. **B5–B7:** butuh `Player.Listener` (FR3-07) + keputusan `release()`
   (FR3-10) — bukan log CI semata, melainkan keputusan desain.
