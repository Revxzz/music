# Review Tes Kotlin — PlayerRepositoryTest

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **File tes:** `app/src/test/java/com/musictoday/player/PlayerRepositoryTest.kt` (989 baris, ~40 `@Test`)
- **Kode produksi:** `app/src/main/java/com/musictoday/player/PlayerRepository.kt` (579 baris), dibaca bersama `AudioSource.kt` (`StreamInfo`, kontrak `AudioSource`)
- **Metode:** baca-saja, penalaran statis. **Tidak ada tes yang dieksekusi** (Gradle diblokir total — tidak dijalankan, tidak didiagnosis, sesuai tugas). Semua penilaian "lolos/gagal" di bawah ini adalah prediksi dari membaca kode, bukan hasil eksekusi.
- **Ruang lingkup:** `play`/`playWithStream`, `next`/`nextWithStream`, `peekNextId`/`peekPreviousId`, retry (#16), sleep timer, `shutdownTimers`/`close`. `onPlaybackStarted` dan `positionMs` sengaja tidak diuji di file ini — keduanya sudah diuji di `PlaybackEngineWiringTest.kt` (lihat §4).

## Ringkasan eksekutif

| Kategori | Jumlah |
|---|---|
| (a) Tes hampir pasti gagal bila dijalankan | **0** |
| (b) Meragukan (risiko gagal / perilaku produksi ambigu) | **3** |
| (c) Hanya catatan (komentar basi, fake menyimpang, celah cakupan) | **11** |

**Kesimpulan utama:** file tes ini dalam kondisi baik. Semua ~40 assertion yang saya periksa konsisten dengan kode produksi yang dibaca (HEAD `4126baf`). Tidak ada tes yang menguji API yang sudah tidak ada, tidak ada mock/fake yang perilakunya bertentangan dengan produksi pada jalur yang diuji, dan tidak ada setup yang akan gagal (tidak ada coroutine/`Dispatchers` sama sekali — repository sepenuhnya sinkron/blocking, tes JUnit4 biasa, `StateFlow` dibaca lewat `.value`). Satu-satunya tes berbasis waktu nyata (`realScheduler_...`, tes baris 818) memakai `CountDownLatch` dengan tenggat 2 detik untuk tugas 10 ms — hampir pasti lolos, tapi tetap satu-satunya titik rawan flake. Celah terbesar adalah cakupan: `repo.stop()` **tidak pernah dipanggil langsung** di file ini, dan beberapa jalur gagal/interaksi antrean tidak diuji.

---

## (a) Tes hampir pasti gagal bila dijalankan

**Tidak ada.**

Untuk tiap kelompok tes saya menelusuri assertion terhadap kode produksi dan tidak menemukan ketidakcocokan:

- `play` dasar / refresh / M2 / URL kosong (tes baris 98–216) ↔ produksi baris 261, 303–344, 323–344: ambang refresh `< 60`, refresh sekali lewat `getAudio` langsung (bukan `fetchAudio`), `require(url.isNotBlank())` → `IllegalArgumentException`. Semua cocok, termasuk `audio.calls == [song-1, song-1]` pada jalur refresh.
- Retry #16 (tes baris 219–257) ↔ produksi baris 346–360 (`fetchAudio`): hanya `IOException` yang di-retry sekali, `retryDelayMillis = 0` di tes sehingga `Thread.sleep` tidak memperlambat. `RuntimeException` tidak di-retry — cocok dengan tes baris 358 yang mengandalkan justru itu.
- I2 (tes baris 306–411) ↔ produksi baris 250–258 (`errorMessageFor`), 288–297 (`playGuarded`): pesan Indonesia, `playbackError` dihapus saat sukses, kontrak throw dipertahankan. String yang di-assert (`"tidak bisa diputar"`, `"koneksi"`, `"Coba lagi"`, `"Gagal"`) semuanya ada persis di pesan produksi.
- Antrean/shuffle/repeat (tes baris 414–569) ↔ produksi baris 405–565 (`setQueue`, `rebuildOrderLocked`, `computeStepLocked`, `step`): berhenti di ujung dengan repeat OFF (`player.stop()` + `playing = false`, 1× `stopCalls`), wrap repeat ALL, ulang repeat ONE, `previous()` di awal OFF mengulang lagu, `startIndex` dijepit `coerceIn(0, lastIndex)`. Semua cocok, termasuk `audio.calls == visited` pada tes shuffle (baris 476–495): jalur `stop=true` di `step()` kembali sebelum `play()`, jadi tidak ada `getAudio` ekstra.
- `playWithStream`/`nextWithStream` (tes baris 577–741) ↔ produksi baris 282–286, 395–409: stream segar (`expiresInSeconds >= 60`) tanpa `getAudio` — fake kosong akan melempar `NoSuchElementException` bila `getAudio` terpanggil, jadi tes ini memang gagal keras bila implementasi menyimpang; stream basi di-refresh sekali **tanpa** retry #16 (produksi baris 325 memanggil `getAudio` langsung, bukan `fetchAudio`) — cocok dengan tes baris 670 yang mengharapkan tepat 1 call saat refresh melempar `IOException`.
- `shutdownTimers`/`close` (tes baris 748–816) ↔ produksi baris 372–383: hanya membatalkan timer + `shutdown()` scheduler, tidak menyentuh player/`isPlaying`. Fake `fire()` setelah cancel adalah no-op karena handle cancel mengosongkan `action` (tes baris 78–95).
- `peekNextId`/`peekPreviousId` (tes baris 851–989) ↔ produksi baris 472–496 (`peekStep`/`computeStepLocked`): murni (tanpa `getAudio`, tanpa putar/stop, tanpa mengubah antrean), null di ujung OFF tanpa menghentikan, repeat ONE → lagu saat ini, repeat ALL → wrap, konsisten dengan `next()`/`previous()` berikutnya termasuk dalam mode shuffle.

Kompilasi: semua API yang dipakai tes ada di produksi (`play`, `playWithStream`, `next`, `nextWithStream`, `next()`, `previous()`, `peekNextId`, `peekPreviousId`, `setQueue`, `setShuffleMode`, `setRepeatMode`, `setSleepTimer`, `shutdownTimers`, `close`, `pause`, `stop`, `reportPlaybackError`, `clearPlaybackError`, `errorMessageFor`, `playbackError`, `isPlaying`, `currentSongId`, `queue`, `shuffleEnabled`, `repeatMode`). `StreamInfo(url, expiresInSeconds, itag)` cocok dengan `AudioSource.kt` baris 33. `assertThrows` tersedia (JUnit 4.13.2, `app/build.gradle.kts:100`). Semua import dipakai; `CountDownLatch`/`TimeUnit`/`kotlin.random.Random` dipakai fully-qualified.

---

## (b) Meragukan

### B1. Satu-satunya tes waktu-nyata bisa flake saat mesin sibuk — risiko rendah
- **Tes:** `realScheduler_setelahShutdown_timerBerikutnyaTetapJalan`, baris 818–833.
- **Produksi:** `RealSleepTimerScheduler.schedule`/`shutdown`, baris 50–104 (executor dibuat ulang secara malas setelah shutdown).
- **Penilaian:** logika benar — `shutdown()` lalu `schedule(10L)` harus menjalankan aksi. Tapi ini satu-satunya tes yang bergantung pada waktu nyata (`latch.await(2, SECONDS)` untuk tugas 10 ms). Di VM yang sedang sibuk (mis. Gradle berjalan paralel, atau CI lambat), pembuatan thread + penjadwalan 10 ms masih jauh di bawah tenggat 2 detik, jadi hampir pasti lolos — namun ini tetap satu-satunya titik flake di file ini. Tidak ada assertion lain yang bergantung pada waktu: semua tes timer lain memakai `FakeScheduler` + `fire()` manual.
- **Saran:** pertahankan, tapi bila suatu hari tes ini flake, naikkan tenggat atau jadikan tugasnya 1 ms — jangan ubah produksi karenanya.

### B2. `FakeScheduler.cancelled` bersifat sticky — fake menyimpang dari handle nyata
- **Tes (fake):** baris 71–95 (`FakeScheduler`). `cancelled` di-set `true` oleh handle cancel (baris 82–86) dan **tidak pernah di-reset** saat `schedule()` dipanggil lagi (baris 78–81).
- **Produksi:** `SleepTimerHandle` nyata (`RealSleepTimerScheduler`, baris 74–76) hanya membatalkan `Future`-nya sendiri; tidak ada flag global "pernah dibatalkan".
- **Penilaian:** tidak menyebabkan kegagalan pada tes yang ada sekarang, karena tidak ada tes yang menjadwalkan timer baru setelah membatalkan yang lama lalu meng-assert `cancelled == false`. Tapi fake ini menyimpang: bila tes mendatang menulis `setSleepTimer(30)` → `setSleepTimer(0)` → `setSleepTimer(15)` lalu meng-assert `!scheduler.cancelled`, tes itu akan gagal secara spurious. Ini jebakan bagi penulis tes berikutnya, bukan kegagalan hari ini.
- **Saran:** di `schedule()`, reset `cancelled = false` agar flag berarti "timer yang sedang berjalan sudah dibatalkan".

### B3. Perilaku produksi ambigu saat lagu di luar antrean diputar lalu `next()` dipanggil — tidak diuji
- **Produksi:** `playInternal`, baris 330–336 — `orderPos` hanya diperbarui `if (idx >= 0)`; bila `songId` tidak ada di `queueIds`, `orderPos` **dibiarkan menunjuk posisi lama** (stale).
- **Konsekuensi:** setelah `setQueue([a, b, c])` lalu `play("x")` (x di luar antrean), `next()` akan memutar lagu setelah posisi stale — bukan lagu pertama antrean, bukan pula null. Apakah itu disengaja (antrean "dilanjutkan" dari posisi terakhir) atau bug (posisi seharusnya di-reset ke -1 sehingga `next()` mengembalikan null)? Komentar produksi (baris 228–233) hanya membahas sinkronisasi saat lagu ada di antrean; kasus lagu di luar antrean tidak didokumentasikan.
- **Tes:** tidak ada tes untuk `play()` lagu di luar antrean diikuti `next()`/`peekNextId()`. Tes terdekat, `queue_nextDenganArgumenTetapSinkronDenganAntrean` (baris 547–556), hanya memakai id yang ada di antrean.
- **Penilaian:** meragukan karena perilaku ini tidak dispesifikasi dan tidak diuji — bila Malik menganggapnya bug, perbaikannya ada di produksi (`orderPos = -1` saat `idx < 0`), bukan di tes. Perlu keputusan, bukan sekadar tes tambahan.

---

## (c) Hanya catatan

### C1. Komentar "RED (TDD)" sudah basi — API-nya sudah ada
- **Tes:** baris 836–837: *"RED (TDD): API ini BELUM ADA di PlayerRepository saat tes ditulis — tes gagal kompilasi sampai implementasi mendarat."*
- **Produksi:** `peekNextId()` baris 472 dan `peekPreviousId()` baris 480 **sudah ada**. Komentar ini sudah tidak benar dan menyesatkan pembaca baru (kesannya tes-tes peek masih gagal kompilasi). Catatan "BELUM TERVERIFIKASI" di baris 838–840 tetap benar (Gradle belum jalan), tapi klaim RED-nya harus dihapus.
- **Saran:** hapus baris 836–837, pertahankan peringatan belum-terverifikasi.

### C2. `repo.stop()` tidak pernah dipanggil langsung — metode produksi tanpa cakupan
- **Bukti:** `grep -c "repo\.stop()"` pada file tes = **0**. `repo.pause()` hanya 1× (baris 163), `repo.close()` 1× (baris 809).
- **Produksi:** `stop()`, baris 355–363 — `player.stop()` + `playing = false` **+ membatalkan sleep timer** (`sleepTimerHandle?.cancel()`).
- **Penilaian:** `player.stop()` memang ter-cover secara tidak langsung lewat jalur `next()` (produksi baris 398–402, 514–519), tapi `repo.stop()` sebagai API publik — khususnya efek sampingnya membatalkan sleep timer — tidak pernah diuji. Tidak ada tes `stop_membatalkanSleepTimer` (pasang timer → `stop()` → `fire()` → `pauseCalls` tetap 0). Ini celah cakupan paling nyata di file ini.

### C3. `onPlaybackStarted` dan `positionMs` tidak diuji di file ini — tapi sudah diuji di file lain
- **Produksi:** callback `onPlaybackStarted` baris 197–208, dipanggil baris 340; `positionMs` baris 240–242.
- **Tes lain:** `PlaybackEngineWiringTest.kt` baris 81–151 menguji `positionMs` (meneruskan posisi, default 0 untuk fake lama) dan `onPlaybackStarted` (dipanggil saat sukses, tiap `play` termasuk `next(id)`, tidak dipanggil saat gagal). Jadi ini **bukan** celah repo — hanya catatan agar reviewer tidak menduplikasi tes di file ini. Satu sub-kasus yang tidak diuji di mana pun (berdasarkan grep): **callback yang melempar**. Produksi baris 288–297 (`playGuarded`) akan menangkap lemparan callback itu, mengisi `playbackError`, dan melempar ulang — padahal pemutaran sudah jalan (`playing = true`, baris 332). Dok produksi baris 203–207 menyatakan callback "TIDAK boleh melempar", jadi perilaku ini berada di luar kontrak — tapi tetap layak dicatat karena hasilnya kontraintuitif (error dilaporkan padahal lagu sedang diputar).

### C4. Fake `AudioSource` melempar `NoSuchElementException` bila antrean habis — mode gagal yang tidak ada di produksi
- **Tes (fake):** `FakeAudioSource`, baris 22–33 — `queue.removeFirst()` melempar `NoSuchElementException` bila `getAudio` dipanggil lebih sering dari info yang disediakan.
- **Produksi:** `RustAudioSource.getAudio` tidak pernah melempar `NoSuchElementException`; kegagalan nyata berupa `IOException`/error API.
- **Penilaian:** sebagai tripwire ini sengaja dan berguna (tes baris 577 dan 650 mengandalkannya: getAudio yang tak terduga langsung meledak). Tapi bila suatu tes kelak mengonsumsi satu `getAudio` ekstra karena perubahan produksi, kegagalannya berupa `NoSuchElementException` yang membingungkan, bukan assertion yang jelas. Catatan saja — tidak perlu diubah.

### C5. `setQueue` saat sedang memutar diam-diam mengganti `currentId` — tidak diuji
- **Produksi:** `setQueue`, baris 405–420 — `currentId` di-set ke lagu `startIndex` **tanpa memeriksa apakah lagu lain sedang diputar**; pemutaran tidak dihentikan.
- **Konsekuensi:** `play("song-1")` lalu `setQueue([x, y, z])` membuat `currentSongId == "x"` sementara yang terdengar tetap `song-1`; `next()` berikutnya mengikuti antrean baru. Sama seperti B3, ini perilaku yang tidak didokumentasikan dan tidak diuji (tidak ada tes `setQueue` saat `isPlaying == true`).

### C6. Jalur gagal `next()`/`previous()` tidak diuji
- **Produksi:** `step()`, baris 505–525 — `play(target.songId)` dipanggil di luar lock; bila `play()` melempar (mis. jaringan mati), exception merambat keluar dari `next()`/`previous()`, dan commit `orderPos`/`currentId` (baris 520–524) tidak terjadi. `currentId` sendiri sudah terlanjur di-set di `playInternal` hanya bila sukses, jadi state konsisten — tapi tidak ada tes yang membuktikan `next()` melempar dan state antrean tetap di posisi lama.

### C7. `next(songId)` / `nextWithStream` saat TIDAK memutar tidak diuji
- **Produksi:** `nextInternal`, baris 398–409 — `player.stop()` hanya bila `playing`.
- **Tes:** hanya kasus sedang-memutar (baris 169–183 dan 718–741). Tidak ada tes yang menegaskan `stopCalls == 0` bila `next("song-2")` dipanggil tanpa `play()` dulu.

### C8. `setSleepTimer` dengan menit negatif tidak diuji
- **Produksi:** baris 567–577 — `if (minutes <= 0) return` setelah membatalkan timer lama; negatif berperilaku sama dengan 0 (membatalkan).
- **Tes:** hanya 0 (baris 284–303). Satu assertion `setSleepTimer(-5)` membatalkan timer akan mengunci perilaku ini.

### C9. `setSleepTimer` setelah `shutdownTimers()` lewat jalur repository tidak diuji
- **Produksi:** `shutdownTimers()` baris 372–379 + `RealSleepTimerScheduler.schedule` baris 55–72 (executor dibuat ulang secara malas).
- **Tes:** baris 818–833 hanya menguji scheduler nyata secara langsung, bukan lewat `repo.setSleepTimer(...)` setelah `repo.shutdownTimers()`. Alur nyata (service `onDestroy` → dibuat lagi → UI pasang timer baru) belum dibuktikan ujung-ke-ujung di level repository.

### C10. Kombinasi URL kosong + basi tidak diuji
- **Produksi:** `playInternal`, baris 318–328 — bila stream pertama basi **dan** kosong, refresh terjadi dulu, lalu `require` memeriksa URL hasil refresh.
- **Tes:** URL kosong hanya diuji dengan stream segar (baris 204–216, 650–668); refresh basi hanya diuji dengan URL non-kosong (baris 113–127). Kombinasi (stream basi + URL kosong, atau refresh menghasilkan URL kosong) tidak diuji — kecil kemungkinan di produksi nyata (kontrak `AudioSource` melarang URL kosong), tapi cabangnya ada.

### C11. Setup tidak berisiko — tidak ada coroutine/`Dispatchers` yang perlu diwaspadai
- **Bukan temuan, melainkan konfirmasi:** repository sepenuhnya sinkron dan blocking (`getAudio` blocking, `Thread.sleep` untuk retry — produksi baris 353). Tes adalah JUnit4 polos tanpa `runTest`, tanpa `Dispatchers`, tanpa Turbine — `playbackError`/`shuffleEnabled`/`repeatMode` (`StateFlow`) dibaca lewat `.value` secara sinkron. Tidak ada setup yang akan gagal karena dispatcher, scope, atau Main dispatcher yang belum di-set. Satu-satunya penundaan nyata adalah `retryDelayMillis` default 500 ms, dan semua tes yang memicu retry sudah mengoper `retryDelayMillis = 0`.

---

## Daftar celah cakupan (ringkas, untuk perencanaan tes tambahan)

| # | Yang belum diuji | Produksi |
|---|---|---|
| 1 | `repo.stop()` langsung, termasuk pembatalan sleep timer | baris 355–363 |
| 2 | `play()` lagu di luar antrean lalu `next()`/`peekNextId()` | baris 330–336 |
| 3 | `setQueue` saat sedang memutar | baris 405–420 |
| 4 | `next()`/`previous()` saat `play()` di dalamnya gagal | baris 505–525 |
| 5 | `next`/`nextWithStream` saat tidak memutar (tanpa `stop`) | baris 398–409 |
| 6 | `setSleepTimer` menit negatif | baris 567–577 |
| 7 | `setSleepTimer` setelah `shutdownTimers()` via repository | baris 372–379 + 55–72 |
| 8 | URL kosong pada jalur refresh (basi + kosong) | baris 318–328 |
| 9 | `onPlaybackStarted` yang melempar (di luar kontrak, tidak diuji di mana pun) | baris 288–297, 340 |
| 10 | `pause()`/`stop()` sebelum `play()` apa pun; `setShuffleMode` ke nilai yang sama (no-op) | baris 340–353, 433–440 |

## Yang sudah bagus (patut dipertahankan)

- Peringatan "BELUM DIEKSEKUSI / BELUM TERVERIFIKASI" di baris 17–20 dan pengulangan di tiap seksi (baris 572, 744, 838) — jujur dan mencegah klaim palsu bahwa tes lolos.
- Fake tanpa framework mock; `FakeAudioSource()` kosong sebagai tripwire `NoSuchElementException` untuk membuktikan tidak ada `getAudio` kedua (tes baris 577, 650).
- Tes peek (baris 851–989) meng-assert kemurnian dari tiga sisi sekaligus: `audio.calls` kosong, `playCalls` tidak berubah, dan `next()` sesudahnya mengembalikan id yang sama — persis kontrak yang dibutuhkan `PlayerViewModel` (prefetch 1× `audio()`, dikonfirmasi pemakaian di `PlayerViewModel.kt` baris 455–477).
- Penamaan tes deskriptif dan mengelompok per fitur (I2, N3, N9, Fix Pass 3 item 4, Fix Pass 4 item 1) sehingga mudah dilacak ke dokumen perbaikan.
