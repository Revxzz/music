# Akar Hang runTest — Analisis 2026-12-22

- Tanggal: 2026-12-22, ~12:45 WIB
- Penulis: worker E1 (gelombang 50 agent, paket akar hang runTest)
- Status: **AKAR TERIDENTIFIKASI DENGAN BUKTI.** Bukan hipotesis baru:
  sumber hang yang sama menjelaskan kedua kejadian (run 50938905488
  DAN sinyal run #15), karena perbaikan yang benar belum masuk ke
  head yang dijalankan CI run #15.
- CI run #15 sedang jalan saat dokumen ini ditulis — jangan sentuh CI.

## 0. Ringkasan eksekutif

| Pertanyaan | Jawaban |
|---|---|
| Tes mana yang menggantung? | Tes pertama di `PlayerViewModelTest` yang menyalakan pengamat posisi (`while(true) + delay(500)`). Metode persisnya tidak bisa ditentukan dari statik — urutan metode JUnit4 adalah hash order, bukan urutan sumber (lihat §4). |
| Kenapa TestScheduler tak pernah idle? | Pengamat posisi berjalan di `viewModelScope` yang Main-nya adalah `UnconfinedTestDispatcher(testScheduler)` — setiap `delay(500)` selesai, loop menjadwalkan `delay(500)` berikutnya di scheduler yang sama, tanpa henti. Scheduler tidak pernah kosong. |
| Kenapa timeout 60 detik `runTest` tidak menyelamatkan? | Timeout hanya mengikat badan tes (`withTimeout`); fase bersih-bersih sesudah badan tes — `testScheduler.advanceUntilIdleOr { false }` — berjalan di blok `finally` DI LUAR timeout, tanpa batas. Pembatalan pun tidak menjangkau pengamat karena ia hidup di `viewModelScope`, bukan anak `TestScope`. |
| Kenapa hang BERULANG di run #15? | Perbaikan yang benar (komit lokal `cd18f73`, batalkan `viewModelScope` DI DALAM badan tes) **tidak ada** di head run #15 (`7e06948`, = lokal `eb97e89`). Yang ada di head itu hanya perbaikan `65b5f11` (batalkan di `@After` tearDown) — dan tearDown tidak pernah jalan karena `runTest` tidak pernah kembali. |
| Perilaku produksi diubah? | Tidak. `while(true) + delay(500)` di `PlayerViewModel` benar untuk produksi dan TIDAK diubah. Perbaikan hanya di harness tes. |

## 1. Mekanisme hang — bukti dari sumber library

Sumber: `kotlinx-coroutines-test`, `TestBuilders.kt`
(`TestScope.runTest`, dibaca dari tag 1.10.2 — mekanismenya identik
dengan 1.9.0 yang dipakai proyek; `DEFAULT_TIMEOUT` 60 detik sama di
keduanya). Struktur yang relevan, disederhanakan:

```kotlin
try {
    withTimeout(timeout) {          // 60 detik default — HANYA badan tes
        scope.join()
        workRunner.cancelAndJoin()
    }
} catch (_: TimeoutCancellationException) {
    scope.join()
    workRunner.cancelAndJoin()
} finally {
    backgroundScope.cancel()
    testScheduler.advanceUntilIdleOr { false }  // TANPA timeout, TANPA batas
    ...
}
```

Tiga konsekuensi yang masing-masing terverifikasi dari sumber di atas:

1. **`advanceUntilIdleOr { false }` di `finally` tidak berbatas.**
   Ia maju sampai scheduler idle. Bila ada satu coroutine yang
   menjadwalkan ulang tugasnya tanpa henti, panggilan ini tidak pernah
   kembali — `runTest` tidak pernah kembali, JUnit tidak pernah
   melaporkan tes itu, Gradle tidak mencetak satu baris pun. Inilah
   gejala yang teramati: log berhenti total selama 34+ menit
   (run 50938905488) dan ~8 menit (run #15, baris 101).
2. **Timeout 60 detik tidak mencakup fase bersih-bersih.**
   Dokumentasi resmi hanya menjanjikan timeout untuk badan tes
   ("There's a built-in timeout of 60 seconds for the test body…
   On timeout, the test body is cancelled so that the test
   finishes"). Komentar sumber di atas menegaskan pembatalan tidak
   bisa menghentikan kode yang tidak merespons pembatalan:
   "If the code inside the test body does not respond to
   cancellation, the timeout will not be able to make the test
   execution stop. In that case, the test will hang despite the
   attempt to terminate it."
3. **Pembatalan timeout tidak menjangkau pengamat posisi.**
   Timeout membatalkan `scope` (`TestScope`); pengamat posisi hidup
   di `viewModelScope` — scope lain, yang kebetulan memakai dispatcher
   yang sama (Main = test dispatcher). `scope.join()` dan
   `backgroundScope.cancel()` tidak menyentuhnya. Satu-satunya yang
   bisa menghentikannya adalah pembatalan `viewModelScope` itu
   sendiri — yang di `65b5f11` ditaruh di `@After`, yaitu kode yang
   baru jalan SETELAH `runTest` kembali. Lingkaran mustahil:
   `runTest` menunggu scheduler idle, scheduler menunggu pengamat
   mati, pengamat menunggu tearDown, tearDown menunggu `runTest`.

Catatan tambahan dari KDoc yang sama: "Otherwise, the test will hang
until all the coroutines launched inside testBody complete. This may
be an issue when there are some coroutines that are not supposed to
complete, like infinite loops that perform some background work and
are supposed to outlive the test." — persis pola pengamat posisi.

## 2. Bukti dari kode proyek — pengamat posisi

`app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt:701-710`:

```kotlin
positionWatchJob = viewModelScope.launch {
    while (true) {
        delay(POSITION_SAMPLE_INTERVAL_MS)   // 500 ms
        if (currentSongId != watchingId) return@launch
        if (!_uiState.value.isPlaying) return@launch
        if (player.positionMs >= durationMs) {
            onSongFinished(watchingId)
            return@launch
        }
    }
}
```

- `viewModelScope` memakai `Dispatchers.Main.immediate`. Di tes,
  `PlayerViewModelTest.newViewModelWithDispatcher` memasang
  `Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))`
  — jadi `delay(500)` dijadwalkan di `TestCoroutineScheduler` yang
  sama dengan yang `runTest` coba kosongkan di §1.
- Loop hanya keluar bila lagu diganti, dijeda, atau posisi mencapai
  durasi. Selama lagu "diputar" (fake player: `isPlaying == true`,
  `positionMs` diam di 0, durasi diketahui > 0 — kondisi normal di
  hampir semua tes yang menekan play), loop menjadwalkan delay baru
  tanpa henti. Scheduler tidak pernah idle.
- Pemicu `startPositionWatch()` (`PlayerViewModel.kt:342, 373, 387`):
  `load()` selesai saat `isPlaying`, `playNow()` (toggle play,
  autoplay setelah load, playQueue), `playNowAsync()`. Syarat
  tambahan: `playbackEnded == null` (baris 718), `autoAdvanceEnabled`
  (awal = `autoplay`, baris 233; jadi `true` di `playQueue`, baris
  674), dan durasi lagu diketahui > 0. Praktisnya: sebagian besar
  dari 55 tes di `PlayerViewModelTest` yang memutar lagu menyalakan
  pengamat — termasuk tes toggle play/pause, next/previous,
  autoplay, playQueue, dan tes posisi itu sendiri.
- Kolektor `init` (`PlayerViewModel.kt:254-280`: `playbackError`,
  `shuffleEnabled`, `repeatMode`, `playbackEnded`) TIDAK berbahaya:
  mereka `collect` StateFlow yang diam bila tidak ada emisi — tidak
  ada tugas terjadwal di scheduler saat idle, jadi
  `advanceUntilIdleOr` bisa kembali melewati mereka.

## 3. Bukti dari git — perbaikan yang benar belum ada di run #15

Fakta yang diverifikasi langsung di repo lokal
(`git merge-base --is-ancestor`, `git show <rev>:<file>`):

| Komit | Isi | Ada di head run #15? |
|---|---|---|
| `65b5f11` (gelombang 07:34 WIB) | Perbaiki 13 tes + hang: tearDown `PlayerViewModelTest` membatalkan `viewModelScope` | **Ya** — `git merge-base --is-ancestor 65b5f11 eb97e89` lolos |
| `cd18f73` (2026-12-22 12:42 WIB) | Perbaiki hang runTest: batalkan `viewModelScope` DI DALAM badan tes via `runVmTest` (finally sebelum badan tes selesai) | **Tidak** — `git merge-base --is-ancestor cd18f73 eb97e89` gagal |
| `eb97e89` (= GitHub `7e06948`, head run #15, push 12:29 WIB) | Perbaikan KSP (settings + LEDGER saja) | — |

Verifikasi isi file di `eb97e89`: `PlayerViewModelTest.kt` di revisi
itu hanya punya `activeVm` + cancel di `tearDown` (baris ~214),
tanpa `runVmTest`. Di HEAD lokal saat ini, ke-55 `@Test` di file itu
semuanya memakai `runVmTest` (55 = 55, diverifikasi hitung) dan
tidak ada file tes lain yang mengonstruksi `PlayerViewModel`
(`grep PlayerViewModel( app/src/test` — hanya file itu sendiri).

Artinya: **run #15 menjalankan kode yang masih mengandung hang
yang sama dengan run 50938905488.** Sinyal "log macet di baris 101"
bukan sumber hang kedua — melainkan sumber yang sama, belum
diperbaiki di head itu. Kronologi menjelaskan semuanya:
`7e06948` di-push 12:29 WIB, `cd18f73` baru dikomit 12:42 WIB.

## 4. Pemetaan urutan eksekusi — ke mana log berhenti

Gradle menjalankan kelas tes berurutan (satu fork, tanpa
`maxParallelForks`), dalam urutan alfabetis nama kelas
(`docs/TEST-TRIAGE-2026-12-22.md` §2, 27 file, 402 `@Test`):

| # | Kelas | Catatan untuk pemetaan |
|---|---|---|
| 1–21 | `CoreUnavailableTest` … `LibraryViewModelTest` | Selesai di kedua run. Run 50938905488: 13 gagal terlihat (EntityTest 2, HomeViewModelTest 5, LibraryViewModelTest 6). Run #15: 1 gagal terlihat (`LibraryViewModelTest.init_gagalMemuat_errorBukanCrash`, triase §3.1) — karena 12 dari 13 sudah diperbaiki, log run #15 lebih pendek (baris 101 vs 134). |
| 22 | `RoutesTest` (8 tes) | Murni, cepat — tidak ada coroutine. |
| 23 | `LyricsViewModelTest` (18 tes) | Aman: `LyricsViewModel` hanya satu `load()` di `init`, tanpa loop/delay (§5). |
| **24** | **`PlayerViewModelTest` (55 tes)** | **Titik macet.** Kelas pertama setelah #21 yang bisa menjerat scheduler (lihat §2). |
| 25–27 | `QueueTracksTest`, `SearchCancelTest`, `SearchViewModelTest` | Tidak pernah tercapai bila #24 macet. |

Kedua run berhenti tepat setelah kelas #21 selesai dilaporkan —
konsisten dengan macet di awal kelas #24. Selisih nomor baris
(134 vs 101) dijelaskan oleh jumlah jejak kegagalan yang dicetak
sebelum macet (13 vs 1), bukan oleh titik macet yang berbeda.

**Metode persis di #24 tidak bisa ditentukan dari statik.**
JUnit4 memakai `MethodSorters.DEFAULT`: urutan metode di dalam
kelas bersifat deterministik tapi berbasis hash nama metode, bukan
urutan sumber. Yang bisa dikatakan: metode pertama yang macet adalah
metode pertama dalam urutan hash itu yang menyalakan pengamat posisi
dan membiarkannya hidup sampai badan tes selesai — kandidatnya
semua tes yang memutar lagu (toggle play/pause, next/previous,
autoplay, playQueue, tes posisi; lihat §2). Nama metode yang macet
hanya bisa dibaca dari laporan XML tes (`TEST-*.xml`, yang saat ini
TIDAK diunggah workflow — lihat §7) atau dari thread dump saat
macet.

## 5. Hipotesis lain — diperiksa dan disingkirkan

Setiap kandidat di bawah diperiksa terhadap kode; yang berbatas
waktu tidak bisa menjelaskan macet 8–34 menit tanpa satu baris log
baru.

| Kandidat | Putusan | Alasan |
|---|---|---|
| Pengamat posisi `PlayerViewModel` (§2) | **AKAR — TERBUKTI** | Satu-satunya loop tak berujung yang menjadwalkan ulang tugas di `TestCoroutineScheduler`. |
| DAO Room di thread nyata di dalam `runTest` (hipotesis triase §3.3 / E4) | **Ditolak — arahnya terbalik** | Coroutine di thread nyata TIDAK menjadwalkan tugas di test scheduler; `advanceUntilIdle` justru kembali TERLALU DINI (itulah penyebab flake `LibraryViewModelTest` yang diperbaiki 65b5f11 dengan `awaitLoaded`). Thread nyata tidak bisa membuat scheduler tak pernah idle. |
| `PlayerRepositoryTest:826` — `CountDownLatch` + `RealSleepTimerScheduler` | **Ditolak** | `latch.await(2, SECONDS)` berbatas 2 detik; `futures.get(5, SECONDS)` berbatas 5 detik. Paling buruk 1 tes gagal setelah 2–5 detik, bukan macet 8 menit. |
| `AudioSourceContractTest:121,129` — `Thread.sleep(10)` + `CountDownLatch` | **Ditolak** | `Thread.sleep(10)` = 10 ms; `it.get(5, TimeUnit.SECONDS)` berbatas 5 detik. Risiko flake, bukan hang. |
| `SearchViewModel` — debounce + `collectLatest` di `viewModelScope` | **Ditolak** | Koleksi tak berujung tapi TANPA tugas terjadwal saat diam: `debounce(300)` hanya menjadwalkan delay bila ada emisi baru; antar-emisi scheduler idle dan `advanceUntilIdleOr` kembali. |
| `LyricsViewModel` / `HomeViewModel` / `LibraryViewModel` | **Ditolak** | `LyricsViewModel`: satu `load()` di `init`, tanpa loop. `HomeViewModel`: satu `loadJob` sekali jalan. `LibraryViewModel`: koleksi Room Flow — emisi hanya saat data berubah (thread nyata), antar-emisi scheduler idle. |
| `DownloadWorkerTest` — 7 tes `runBlocking` | **Ditolak** | OkHttp memakai interceptor fake (tanpa jaringan nyata); `TestListenableWorkerBuilder` sinkron; `tearDown` menutup Room DB. |
| `SharedCoreWiringTest` / `CoreUnavailableTest` — `runBlocking` | **Ditolak** | Keduanya memakai `coreFactory` fake (`MusicToday(NoPointer)` / pabrik yang melempar); tidak ada pemanggilan native, tidak ada jaringan. |
| Thread non-daemon menahan JVM keluar (macet di AKHIR suite) | **Ditolak** | `RealSleepTimerScheduler` memakai thread daemon (`PlayerRepository.kt:69-74`); executor `PlaybackService` juga daemon (`PlaybackService.kt:91-93`). Tidak ada executor non-daemon yang dibuat tes. |
| `LyricsScreen.kt:77` — `while(true) + delay` di Composable | **Ditolak** | Hanya di UI Compose; tidak ada tes unit yang menjalankan Composable itu. |

Koreksi terhadap dokumen sebelumnya: `docs/TEST-TRIAGE-2026-12-22.md`
§3.3 menulis "hang diperbaiki 65b5f11 (tearDown batalkan
viewModelScope)" dan, bila hang berulang, "ada sumber kedua yang
belum ditemukan". Kedua bagian itu keliru: (a) `65b5f11` tidak bisa
menyembuhkan hang ini karena tearDown jalan setelah `runTest`
kembali (§1 butir 3); (b) tidak perlu sumber kedua — sumber yang
sama masih ada di head run #15 (§3). Dokumen E4
(`docs/CI-HANG-MITIGATION-2026-12-22.md`) mengulang klaim (a) dan
hipotesis DAO Room yang ditolak di tabel atas; mitigasi yang
diusulkannya (timeout workflow, upload XML, watchdog jstack) tetap
berharga sebagai jaring pengaman, tapi bukan perbaikan akar.

## 6. Perbaikan — sudah ada, tidak diduplikasi

Komit lokal `cd18f73` (A4, 2026-12-22 12:42 WIB) sudah
mengimplementasikan perbaikan yang benar dan lengkap untuk file
yang terdampak:

- `runVmTest`: pembungkus `runTest` yang membatalkan
  `activeVm.viewModelScope` di `finally` DI DALAM badan tes —
  setelah semua assert, sebelum `runTest` masuk fase
  `advanceUntilIdleOr`. Pembatalan juga jalan bila badan tes gagal
  (assert melempar); error asli tetap diteruskan.
- Ke-55 tes di `PlayerViewModelTest` memakai `runVmTest`; tidak
  ada `advanceUntilIdle()` di dalam badan tes mana pun di file itu
  (hanya `runCurrent()` / `advanceTimeBy()` yang berbatas), jadi
  tidak ada jalur kedua menuju scheduler tak-pernah-idle di file
  itu.
- Tidak ada perubahan perilaku produksi; loop pengamat posisi
  tidak disentuh.

Karena perbaikan sudah ada sebagai `cd18f73`, worker E1 **tidak**
membuat komit perbaikan duplikat. Yang tersisa adalah mendorong
komit itu ke GitHub (wewenang koordinator/Malik — worker dilarang
push) dan membuktikannya lewat CI run baru.

## 7. Yang masih butuh CI / log lengkap

1. **Konfirmasi hang run #15** menurut aturan macet >30 menit
   (sinyal 12:37 WIB masih di bawah ambang saat dokumen ini
   ditulis). Bila run #15 akhirnya selesai sendiri, kesimpulannya
   berubah: macet 8 menit itu mungkin antrean runner / unduhan
   dependensi, bukan hang — tapi mekanisme §1–§2 tetap berlaku
   untuk run 50938905488 dan tetap harus diperbaiki sebelum run
   berikutnya.
2. **Log lengkap run #15 + run 50938905488** (semua baris): untuk
   memastikan tidak ada kegagalan lain selain yang tercatat di
   triase §3.1 dan bahwa titik macet memang setelah kelas #21.
3. **Laporan XML tes (`app/build/test-results/TEST-*.xml`)**:
   TIDAK diunggah workflow saat ini — tanpa ini, nama metode yang
   macet dan pesan `AssertionError` persis tidak bisa dipastikan.
   Usulan upload artifact ada di dokumen E4 (M2); perubahan
   workflow wewenang koordinator/Malik.
4. **Pembuktian perbaikan**: setelah `cd18f73` di-push, CI run
   baru harus melewati `PlayerViewModelTest` (kelas #24) tanpa
   macet dan mencapai kelas #25–27. Bila run baru MASIH macet di
   titik yang sama, hipotesis ini gugur dan bukti berikutnya yang
   dibutuhkan adalah thread dump (`jstack`) saat macet — usulan
   watchdog E4 (M4).
5. **Kompilasi Kotlin hanya bisa dibuktikan CI** (Gradle rusak di
   VM ini). Dokumen ini tidak mengubah satu baris kode pun, jadi
   tidak ada risiko kompilasi dari komit ini sendiri; `cd18f73`
   sendiri juga menunggu pembuktian CI yang sama.

## 8. Rujukan

- `kotlinx-coroutines-test` 1.10.2, `TestBuilders.kt`
  (`TestScope.runTest`): blok `finally` dengan
  `testScheduler.advanceUntilIdleOr { false }` di luar
  `withTimeout(timeout)`; `DEFAULT_TIMEOUT` 60 detik; KDoc
  "Timing out" dan "Uncompleted coroutines".
  https://raw.githubusercontent.com/Kotlin/kotlinx.coroutines/1.10.2/kotlinx-coroutines-test/common/src/TestBuilders.kt
- `kotlinx.coroutines` docs, `runTest`: "There's a built-in
  timeout of 60 seconds for the test body… On timeout, the test
  body is cancelled so that the test finishes."
  https://kotlin.github.io/kotlinx.coroutines/kotlinx-coroutines-test/kotlinx.coroutines.test/run-test.html
- `app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt:701-710`
  (pengamat posisi), `:342,373,387` (pemicu), `:233,674`
  (`autoAdvanceEnabled`).
- `app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt`
  (versi `eb97e89`: hanya tearDown; versi HEAD lokal: `runVmTest`,
  55/55 tes).
- `docs/TEST-TRIAGE-2026-12-22.md` §2–§3 (pemetaan kelas, 1 gagal
  run #15, sinyal hang baris 101 vs 134).
- `docs/CI-HANG-MITIGATION-2026-12-22.md` (E4 — mitigasi, bukan
  akar; koreksi terhadap klaimnya ada di §5).
- LEDGER.md: "Perbaiki 13 tes gagal + hang runTest (gelombang
  07:34 WIB, commit 65b5f11)" dan "Perbaiki kompilasi
  PlayerViewModelTest (… commit 04b4392)".
