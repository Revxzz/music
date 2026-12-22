# Audit risiko hang runTest — worker E3, gelombang 50 agent

Tanggal: 2026-12-22. Repo: `~/workspace/musictoday-rebuild`, branch
`plan/rebuild-2026-12-20`. Cakupan: SEMUA file di `app/src/test`
(28 file `.kt`, dibaca + grep pola hang).

## Konteks hang yang diselidiki

- CI run 50938905488 macet 34+ menit di step Unit tests.
- Sinyal baru 12:37 WIB: run #15 step 6 ~8 menit, log macet di baris 101.
- Mekanisme kunci (terverifikasi dari kode + komentar
  `PlayerViewModelTest.kt:234`): timeout `runTest` (kotlinx-coroutines-test
  1.9.0, lihat `app/build.gradle.kts:179`) diukur dalam **virtual time**.
  Bila badan tes tersuspensi menunggu **thread nyata** (Room query executor,
  `Dispatchers.IO`, JNA, jaringan), virtual time membeku dan timeout itu
  **tidak pernah menyala**. `runTest` juga memanggil
  `testScheduler.advanceUntilIdleOr { false }` **tanpa timeout** setelah
  badan tes selesai — coroutine yang menjadwal-ulang dirinya sendiri di
  scheduler yang sama membuat `runTest` tidak pernah kembali.
- Jaring pengaman tingkat job juga tidak ada: step "Unit tests" di
  `.github/workflows/android.yml:42-44` tidak punya `timeout-minutes` dan
  memakai `continue-on-error: true`; `app/build.gradle.kts` tidak punya
  konfigurasi timeout tes. Satu tes macet = step macet berjam-jam.
  (Perbaikan workflow BUKAN wewenang worker ini — diteruskan ke koordinator.)

## Yang SUDAH diperbaiki komit ini

**R1 — `LibraryViewModelTest.awaitLoaded/awaitReload`: `first {}` tanpa batas
→ polling berbatas waktu nyata 30 detik.** Lihat bagian R1 di bawah.
Tidak ada assertion yang diubah atau dilemahkan: kriteria lolos sama,
hanya hang tak berbatas diubah menjadi gagal dengan pesan jelas.

## Daftar temuan terurut risiko

### R1 — TERTINGGI, DIPERBAIKI. `LibraryViewModelTest` — `first {}` menunggu Room tanpa batas
- File: `app/src/test/java/com/musictoday/ui/library/LibraryViewModelTest.kt:215-228`
  (`awaitLoaded`, `awaitReload`), 11 call site.
- Pola: `vm.uiState.first { !it.isLoading }` / `first { it.isLoading }`.
- Kenapa bisa hang: `LibraryViewModel.refresh()` (`ui/library/LibraryViewModel.kt:57-82`)
  berjalan di `scope` berdisiplin `StandardTestDispatcher`, tapi tiap
  `repository.get*()` adalah suspend DAO Room yang melompat ke **query
  executor Room (thread nyata)**. Badan tes tersuspensi di `first {}` →
  virtual time membeku → timeout `runTest` tidak menyala → bila executor
  Room macet/lambat luar biasa (atau resumption ke TestDispatcher tidak
  pernah diproses), step CI menggantung selamanya. Ini satu-satunya
  `first {}` tanpa batas di seluruh `app/src/test`.
- Perbaikan (komit ini): `awaitLoaded`/`awaitReload` diubah menjadi
  polling `vm.uiState.value` dengan **deadline waktu dinding 30 detik**
  (`Thread.sleep(50)` antar poll + `testScheduler.runCurrent()` tiap
  iterasi agar tugas scheduler tetap jalan). Bila deadline lewat, tes
  **gagal** dengan pesan yang menyebut state terakhir dan R1 — bukan
  menggantung. Alasan pola ini dipilih:
  - `withTimeout` di dalam `runTest` TIDAK bisa dipakai: ia juga memakai
    virtual time, jadi tidak menyala saat waktu virtual membeku.
  - `advanceUntilIdle()` TIDAK bisa dipakai: sudah terbukti salah di file
    ini (header file: 6 gagal di CI run 50933865595) karena ia kembali
    selagi Room masih bekerja di thread nyata.
  - JUnit `Timeout` rule / `@Test(timeout=…)` TIDAK dipakai: ia memindah
    eksekusi tes ke thread lain, dan interaksi itu dengan Robolectric
    belum terverifikasi — tidak bisa dibuktikan di VM ini (Gradle rusak)
    sementara CI run #15 sedang jalan.
  - 30 detik jauh di atas durasi sah (query Room in-memory = milidetik),
    jadi tidak menambah flake pada tes yang sehat.

### R2 — TINGGI, TERBUKA. `DownloadWorkerTest` — 8× `runBlocking` tanpa timeout apa pun
- File: `app/src/test/java/com/musictoday/player/DownloadWorkerTest.kt:130,143,163,178,194,214,237`
  (+ 1 lagi; 8 `runBlocking`).
- Pola: `runBlocking` murni — tidak ada timeout `runTest`, tidak ada
  `withTimeout`, tidak ada `@Test(timeout)`.
- Kenapa bisa hang: `doWork()` produksi (`player/DownloadWorker.kt:90`)
  memakai `withContext(Dispatchers.IO)` + OkHttp + Room in-memory +
  `TestListenableWorkerBuilder`. Bila satu dari rantai itu macet
  (mis. body respons OkHttp tak kunjung selesai, deadlock transaksi Room,
  WorkManager test builder menunggu), `runBlocking` menunggu selamanya dan
  step CI menggantung. Ini permukaan thread-nyata terluas di suite tes.
- Perbaikan yang diusulkan (belum dilakukan — butuh verifikasi CI):
  bungkus isi tiap `runBlocking` dengan `withTimeout(120_000)` — di dalam
  `runBlocking`, `withTimeout` memakai **waktu nyata**, jadi benar-benar
  menyala. Alternatif: JUnit `Timeout` rule per kelas (120 dtk), dengan
  catatan verifikasi interaksi Robolectric seperti R1.

### R3 — SEDANG, TERBUKA. `SharedCoreWiringTest` + `CoreUnavailableTest` — 7× `runBlocking` tanpa timeout
- File: `SharedCoreWiringTest.kt:186` (2 `runBlocking`),
  `CoreUnavailableTest.kt:105,108,111,136` (5 `runBlocking`).
- Pola: sama seperti R2 — `runBlocking` tanpa jaring pengaman.
- Kenapa risikonya lebih rendah dari R2: yang dipanggil adalah
  `RustMusicRepository` di atas **bridge fake** (`MusicToday(NoPointer)`,
  tanpa native, tanpa jaringan) dan implementasi `Unavailable*` yang
  langsung melempar; jalur `Dispatchers.IO`-nya
  (`data/MusicRepository.kt:219-245`) kembali seketika bila fake kembali.
  Macet hanya mungkin bila pool IO sendiri starvation/deadlock.
- Perbaikan yang diusulkan: sama seperti R2 (`withTimeout` waktu-nyata
  120 dtk di tiap `runBlocking`, atau `Timeout` rule per kelas).

### R4 — SEDANG, TERBUKA. `LibraryTest` + `EntityTest` — 43× `runTest`, suspend DAO langsung di executor Room
- File: `data/local/LibraryTest.kt` (19 `runTest`),
  `data/local/EntityTest.kt` (24 `runTest`).
- Pola: pemanggilan suspend DAO langsung di badan `runTest`
  (mis. `addFavorite_thenReadBack`).
- Kenapa bisa hang: mekanisme jam-virtual-beku yang sama seperti R1
  (satu hop: DAO → executor Room → resumption ke TestDispatcher). Bila
  executor Room macet, `runTest` tidak pernah kembali.
- Kenapa risikonya di bawah R1: satu hop saja (tanpa `first {}` di atas
  StateFlow + ViewModel), dan pola ini sudah pernah menyelesaikan
  eksekusi di CI sebelumnya (run 50933865595 sampai ke assertion,
  gagal — bukan macet). Tetap satu-satunya kelas tes Room lain yang
  tidak punya batas waktu nyata.
- Perbaikan yang diusulkan: pola yang sama seperti R1 — bila suatu hari
  ada helper tunggu di file ini, beri deadline waktu dinding; atau
  `Timeout` rule per kelas setelah verifikasi Robolectric (lihat R1).

### R5 — RENDAH, TERBUKA. `PlainLyricsFallbackTest` — wiring `runTest` + `Dispatchers.IO`
- File: `data/PlainLyricsFallbackTest.kt:232,254,274,292` (4 tes wiring
  `repo.lyrics(...)` di `runTest`).
- Pola: `RustMusicRepository.lyrics` memakai `withContext(Dispatchers.IO)`
  (panggilan bridge blocking) — badan `runTest` menunggu hop ke thread
  IO nyata; virtual time membeku selama hop itu.
- Kenapa risikonya rendah: bridge-nya fake yang kembali seketika
  (`FakeMusicToday`), tanpa native/jaringan; hop IO normalnya
  milidetik. Macet hanya bila pool IO starvation.
- Perbaikan yang diusulkan: tidak mendesak; bila pola R1 diadopsi luas,
  tes wiring ini kandidat berikutnya (atau pindah ke `runBlocking` +
  `withTimeout` waktu-nyata).

### R6 — RENDAH (sudah ada preseden yang diperbaiki). `advanceUntilIdle` ~120× di tes ViewModel
- File: `ui/home/HomeViewModelTest.kt` (~30),
  `ui/detail/MoodsViewModelTest.kt` (~22),
  `ui/detail/ArtistViewModelTest.kt` (~11),
  `ui/detail/AlbumViewModelTest.kt` (~10),
  `ui/detail/PlaylistViewModelTest.kt` (~9),
  `ui/detail/LyricsViewModelTest.kt` (0),
  `ui/search/SearchViewModelTest.kt` + `SearchCancelTest.kt`
  (pakai `advanceTimeBy`/`runCurrent`, bukan `advanceUntilIdle`).
- Kenapa aman hari ini: `advanceUntilIdle` hanya menggantung bila ada
  coroutine yang **menjadwal-ulang dirinya sendiri tanpa henti** di
  TestScheduler. Grep produksi menunjukkan satu-satunya loop
  `delay` adalah pengamat posisi `PlayerViewModel`
  (`ui/player/PlayerViewModel.kt:701`, `while (true)` + `delay(500)` —
  benar untuk produksi) dan polling `LyricsScreen.kt:77` (UI Compose,
  bukan di bawah tes). Tidak ada loop `delay`/timer/retry di
  Home/Album/Artist/Moods/Playlist/Lyrics/Search ViewModel — fake
  mereka kembali seketika, jadi `advanceUntilIdle` selesai.
- Preseden: `PlayerViewModelTest` PERNAH macet persis di sini (CI run
  50933865595, log berhenti >3 menit) dan sudah diperbaiki komit 65b5f11
  — `runVmTest` membatalkan `viewModelScope` di `finally` **di dalam**
  badan tes, sebelum cleanup `runTest` memanggil `advanceUntilIdleOr`
  tanpa timeout; `tearDown` saja tidak cukup. File itu juga sudah
  didokumentasikan dengan benar; tidak diubah komit ini.
- Risiko sisa: bila suatu hari salah satu ViewModel di atas mendapat
  timer/retry loop, SEMUA `advanceUntilIdle` di file tesnya berubah
  menjadi hang. Aturan untuk perubahan mendatang: ViewModel dengan loop
  `delay` wajib memakai pola `runVmTest` (batalkan scope di dalam badan
  tes), jangan `advanceUntilIdle` telanjang.

### R7 — AMAN. `SearchCancelTest` — `delay` NonCancellable + `collect` tak berujung
- File: `ui/search/SearchCancelTest.kt:86,88` (fake `delay(1_000)`,
  salah satunya dibungkus `withContext(NonCancellable)`),
  `:151,236` (`launch { viewModel.uiState.collect { … } }`).
- Kenapa aman: `delay` dimajukan secara deterministik oleh
  `advanceTimeBy(300/1_000)` + `runCurrent()`; `NonCancellable` tidak
  membuat hang — ia hanya menunda selesai sampai `delay` habis, dan
  `delay` virtual selalu habis. `collectJob` dibatalkan eksplisit di
  akhir tiap tes yang memakainya (`:186`, `:267`). `viewModelScope`
  VM bukan anak scope tes, jadi `runTest` tidak menunggunya.

### R8 — AMAN. `PlayerRepositoryTest` — `while (true)` + `CountDownLatch`
- File: `player/PlayerRepositoryTest.kt:485` (`while (true)`),
  `:826` (`CountDownLatch(1)`).
- Kenapa aman: loop `while (true)` murni sinkron dan berbatas
  `repo.next() ?: break` (berhenti setelah lagu terakhir, RepeatMode
  OFF). Latch memakai `await(2, SECONDS)` eksplisit. `RealSleepTimerScheduler`
  diuji setelah `shutdown()` — bila `schedule()` melempar, tes gagal,
  bukan macet.

### R9 — AMAN. `AudioSourceContractTest` — `CountDownLatch` + `Thread.sleep`
- File: `player/AudioSourceContractTest.kt:121` (`Thread.sleep(10)`),
  `:129,134` (`CountDownLatch(1)`, `startGate.await()`).
- Kenapa aman: `await()` tanpa timeout itu sendiri diimbangi
  `futures.map { it.get(5, TimeUnit.SECONDS) }` — `countDown()`
  dipanggil sebelum `get`, dan bila `submit` melempar, eksepsi
  merambat langsung tanpa menunggu. Batas 5 detik selalu berlaku.

### R10 — STRUKTURAL, TERBUKA (di luar wewenang worker). Tidak ada timeout di tingkat job/build
- Step "Unit tests" (`.github/workflows/android.yml:42-44`) tanpa
  `timeout-minutes`, `continue-on-error: true`; tidak ada
  `testOptions`/timeout di `app/build.gradle.kts`.
- Dampak: temuan R2–R5 yang mana pun, bila terpicu, menahan step
  berjam-jam (batas default job GitHub 360 menit) — konsisten dengan
  macet 34+ menit run 50938905488.
- Usulan untuk koordinator: tambah `timeout-minutes: 20` pada step
  Unit tests (dan/atau `timeout-minutes` tingkat job); itu mengubah
  hang menjadi gagal cepat + log lengkap, tanpa menyentuh satu pun
  assertion. Perubahan workflow dilarang untuk worker ini, jadi tidak
  dilakukan di sini.

## Yang diperiksa dan dinyatakan bersih

- `MusicRepository.kt:76` `while (true)` — loop parser tag LRC,
  berbatas `break` (tag tak valid / akhir baris); bukan loop tak berujung.
- `DownloadWorker.kt:224` `while (input.read(...) != -1)` — berbatas EOF.
- `LyricsScreen.kt:77` `while (true)` + `delay` — polling posisi UI
  Compose, tidak dieksekusi tes unit.
- `PlaybackEngineWiringTest`, `ResolveStreamForSessionTest`,
  `RustDownloadUrlProviderTest`, `QueueTracksTest`, `RoutesTest`,
  `ParseLrcTest`, `LrcParserTest`, `LrcHourLikeTimestampTest`,
  `RustAudioSourceTest` — murni sinkron / fake bridge
  (`MusicToday(NoPointer)`), tanpa `runTest`/`runBlocking` tanpa batas,
  tanpa latch, tanpa `delay`, tanpa jaringan.
- Tidak ada tes yang memakai jaringan nyata atau `.so` native
  (semua bridge fake; tidak ada `MusicToday.new…` di tes).
- Tidak ada `Thread.sleep` di badan `runTest` (hanya
  `AudioSourceContractTest`, thread nyata + batas 5 dtk, lihat R9).
- `HomeViewModelTest.GatedFakeMusicRepository` (`:83`) memakai
  `CompletableDeferred.await()` — aman: bila gate tak pernah dilepas,
  `advanceUntilIdle` kembali (tidak ada tugas terjadwal) dan assertion
  gagal, bukan macet.

## Yang sengaja TIDAK dilakukan (dan kenapa)

- `withTimeout` di dalam `runTest` untuk R1/R4/R5: tidak efektif —
  memakai virtual time, tidak menyala saat waktu virtual membeku.
- JUnit `Timeout` rule / `@Test(timeout=…)`: memindah eksekusi ke
  thread lain; interaksi dengan Robolectric belum terverifikasi dan
  tidak dapat dibuktikan di VM ini (Gradle rusak; CI run #15 jalan).
  Ditunda sampai ada jendela CI kosong.
- Mengubah `.github/workflows/*`: dilarang untuk worker ini.
- Melemahkan assertion / menghapus tes demi hijau: tidak dilakukan di
  mana pun; satu-satunya perubahan perilaku tes adalah R1 (hang
  tak berbatas → gagal berbatas 30 dtk dengan pesan jelas).

## Butuh CI (tidak bisa dibuktikan di VM ini)

- Kompilasi + eksekusi `LibraryViewModelTest` setelah perbaikan R1
  (Gradle rusak di VM ini; hanya CI yang bisa membuktikan).
- Verifikasi `Timeout`-rule/`withTimeout`-di-`runBlocking` untuk
  R2–R5 pada run CI berikutnya.
- Identifikasi kelas tes yang sebenarnya macet di run 50938905488 dan
  run #15 (butuh log lengkap CI — log hanya dibaca lewat Chrome Malik).
