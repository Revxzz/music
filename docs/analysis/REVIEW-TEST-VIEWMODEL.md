# Review Tes Kotlin — ViewModel (T3)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal review:** 2026-12-21 01:40 WIB
- **Ruang lingkup:** 9 file tes ViewModel + `SearchCancelTest.kt` (ikut menguji `SearchViewModel`), beserta 9 ViewModel produksi yang diujinya dan dependensi langsungnya (`MusicRepository`, `PlayerRepository`, `LibraryRepository`, DAO Room, parser LRC, binding UniFFI).
- **Metode:** baca-saja, penalaran terhadap kode produksi. **Tidak ada satu pun tes yang dieksekusi** — Gradle diblokir total dan tidak dijalankan, tidak didiagnosis, tidak dimintakan approval. Semua vonis "gagal" di bawah adalah prediksi dari penalaran, bukan hasil eksekusi.
- **Jumlah tes dalam lingkup:** 159 `@Test` (Home 22, Search 14, SearchCancel 3, Artist 14, Album 8, Playlist 8, Moods 12, Library 7, Lyrics 18, Player 53). Total repo 353 `@Test`.

## Ringkasan eksekutif

| File tes | @Test | Vonis |
|---|---|---|
| `HomeViewModelTest` | 22 | Bersih (tidak ada temuan a/b yang kuat); 1 catatan |
| `SearchViewModelTest` + `SearchCancelTest` | 17 | Bersih; 1 celah produksi yang tidak diuji (c) |
| `ArtistViewModelTest` | 14 | Bersih |
| `AlbumViewModelTest` | 8 | Bersih |
| `PlaylistViewModelTest` | 8 | Bersih |
| `MoodsViewModelTest` | 12 | Bersih |
| `LibraryViewModelTest` | 7 | **(a) Semua 7 tes gagal di `setUp`** — tidak ada runner Robolectric; **(a)** 1 assertion urutan favorit salah |
| `LyricsViewModelTest` | 18 | Bersih; 1 kerapuhan setup dispatcher (b) |
| `PlayerViewModelTest` | 53 | **(a) File tidak bisa dikompilasi** — `songStream()` kekurangan argumen wajib; **(a)** 2 tes dengan premis kedaluwarsa sejak Fix Pass 3 |

**Total temuan (a) hampir pasti gagal: 5** (1 file gagal kompilasi = 53 tes, 2 tes Player, 1 kelas Library = 7 tes, 1 assertion Library). **Temuan (b) meragukan: 6. Catatan (c): 9.**

Klasifikasi: **(a)** hampir pasti gagal bila dijalankan · **(b)** meragukan (bergantung pada detail eksekusi/dispatcher yang tidak bisa dipastikan tanpa menjalankan) · **(c)** hanya catatan / celah cakupan.

---

## (a) Hampir pasti gagal bila dijalankan

### A1 — `PlayerViewModelTest` tidak bisa dikompilasi: `songStream()` kekurangan argumen wajib `fetchedAtUnix`

- **Tes:** `app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:150-165`
  ```kotlin
  private fun songStream(id: String, title: String, author: String) = SongStream(
      id = id, title = title, author = author,
      duration = "5:13", durationSeconds = 313u,
      expiresInSeconds = 21540u, expiresAt = null,
      best = AudioFormat(itag = 251u, mimeType = "audio/webm; codecs=\"opus\"",
          url = "https://example.com/stream-$id", bitrate = 152514u, quality = "tiny"),
  )
  ```
  Hanya 8 argumen; `fetchedAtUnix` tidak diisi.
- **Produksi:** `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2839-2861` — `data class SongStream` punya 9 parameter dan **tidak ada satu pun nilai default**, termasuk `var fetchedAtUnix: kotlin.ULong` (baris 2857). Konstruktor tanpa `fetchedAtUnix` adalah error kompilasi (`No value passed for parameter 'fetchedAtUnix'`).
- **Pembanding yang benar:** `app/src/test/java/com/musictoday/SharedCoreWiringTest.kt:74-90` membangun `SongStream` yang sama **dengan** `fetchedAtUnix = (System.currentTimeMillis() / 1000L).toULong()`.
- **Dampak:** seluruh file gagal kompilasi → **53 `@Test` tidak bisa jalan sama sekali**, termasuk semua tes Fix Pass 2/3/4 (F3, UX-07, N9, posisi fallback, `peekNextId`) yang justru paling penting. Ini satu-satunya file tes ViewModel yang memanggil konstruktor `SongStream` langsung; file lain tidak terkena.
- **Perbaikan:** tambah `fetchedAtUnix = 0uL` (sesuai KDoc produksi: 0 = dianggap baru saja di-fetch, `RustAudioSource.kt:27-32`) ke `songStream()` tes baris 150-165.

### A2 — `nextGagalMenampilkanErrorDanIsPlayingJadiFalseBukanCrash`: premis "antrean `FakeAudioSource` habis" sudah salah sejak Fix Pass 3

- **Tes:** `PlayerViewModelTest.kt:467-496`. Komentar tes: *"Hanya satu StreamInfo: play awal habis, next() kehabisan antrean → throw."* Fake: `FakeAudioSource(streamInfo("song-1"))` (satu elemen).
- **Yang terjadi menurut kode produksi:**
  1. Init `PlayerViewModel` → `load("song-1")` (`PlayerViewModel.kt:292-340`) memanggil `repository.audio("song-1")` dan menyimpan hasilnya ke `prefetchedStream` (`PlayerViewModel.kt:317-319`).
  2. `togglePlayPause()` → `playNow()` (`PlayerViewModel.kt:359-373`): `prefetchedStream.takeIf { prefetchedStreamId == currentSongId }` tidak null → memakai `player.playWithStream(...)` (`PlayerViewModel.kt:363-367`). `PlayerRepository.playInternal` (`PlayerRepository.kt:297-302`) memakai stream prefetched apa adanya — **`AudioSource.getAudio()` TIDAK dipanggil** bila `expiresInSeconds >= 60` (di sini 21540).
  3. Jadi saat `vm.next("song-2")` berjalan, antrean `FakeAudioSource` **masih berisi 1 elemen**. `player.next("song-2")` → `play("song-2")` → `fetchAudio` → `getAudio` mengembalikan `streamInfo("song-1")` dengan sukses (salah URL, tapi tidak melempar). Lalu `load("song-2")` berhasil via `FakeMusicRepository` (map berisi `"song-2"`).
  4. Hasil akhir nyata: `error == null`, `isPlaying == true`, `title == "Lagu Dua"`.
- **Assertion yang gagal:** tes baris 490-495 mengharapkan `error != null`, `isPlaying == false`, `title == "Lagu Satu"` — ketiganya salah.
- **Perbaikan:** buat `getAudio` melempar untuk `"song-2"` secara eksplisit (mis. fake `AudioSource` yang throw `IOException`/`IllegalArgumentException` untuk id tertentu), atau kosongkan `FakeAudioSource` sepenuhnya dan andalkan `playWithStream` yang sudah menghabiskan prefetched stream. Jangan mengandalkan "habisnya" antrean order-based.

### A3 — `playQueueMengisiAntreanDanLangsungMemutar`: `audioSource.calls` diharapkan `["song-1"]`, nyatanya kosong

- **Tes:** `PlayerViewModelTest.kt:752-772`, baris 771: `assertEquals(listOf("song-1"), audioSource.calls)`.
- **Yang terjadi menurut kode produksi:**
  1. Init VM (tanpa autoplay) → `load("song-1")` memanggil `repository.audio("song-1")` dan menyimpan `prefetchedStream`/`prefetchedStreamId = "song-1"` (`PlayerViewModel.kt:317-319`). Karena `autoplayAfterLoad = false`, `playNow()` tidak dipanggil → prefetched stream **belum terpakai**.
  2. `playQueue(threeSongTracks())` → `load("song-1", autoplayAfterLoad = true)`. Di `load()` (`PlayerViewModel.kt:294-299`) prefetched stream hanya dibersihkan bila `prefetchedStreamId != id`; di sini sama-sama `"song-1"` → **tidak dibersihkan**.
  3. `playNow()` (`PlayerViewModel.kt:363-367`) memakai prefetched stream lewat `playWithStream` → `getAudio` **tidak dipanggil** → `audioSource.calls` kosong.
- **Assertion yang gagal:** hanya baris 771 (`audioSource.calls`); assertion lain di tes ini benar (`repo.audioCalls` kosong, `playCalls == 1`, `title == "Lagu Satu"`, `duration == "0:02"`).
- **Perbaikan:** ubah ekspektasi menjadi `assertTrue(audioSource.calls.isEmpty())` (konsisten dengan kontrak N9: 1x `audio()` total, 0x `getAudio`), atau ubah skenario agar prefetched stream sudah terpakai sebelum `playQueue` (mis. `togglePlayPause()` dulu).

### A4 — `LibraryViewModelTest`: tidak ada runner Robolectric → semua 7 tes gagal di `setUp()`

- **Tes:** `app/src/test/java/com/musictoday/ui/library/LibraryViewModelTest.kt:33` (`class LibraryViewModelTest`, tanpa anotasi `@RunWith`), `setUp()` baris 55-63 memanggil `ApplicationProvider.getApplicationContext<Context>()` (impor baris 5).
- **Fakta pendukung:** tidak ada `testOptions` / runner default di `app/build.gradle.kts` (dicek, tidak ada blok `testOptions`); Robolectric hanya tersedia sebagai `testImplementation("org.robolectric:robolectric:4.13")` (baris 102) — Robolectric **tidak aktif otomatis**, harus lewat `@RunWith(RobolectricTestRunner::class)`. Tanpa runner itu, `ApplicationProvider.getApplicationContext()` di unit test JVM biasa melempar `IllegalStateException` (tidak ada instrumentation / aplikasi Robolectric).
- **Pembanding dalam repo:** `app/src/test/java/com/musictoday/data/local/EntityTest.kt:38` dan `app/src/test/java/com/musictoday/player/DownloadWorkerTest.kt:42` memakai `@RunWith(RobolectricTestRunner::class)` untuk pola yang sama (Room in-memory + `ApplicationProvider`). `LibraryViewModelTest` adalah satu-satunya file tes ViewModel yang memakai `ApplicationProvider` tanpa runner.
- **Dampak:** ketujuh `@Test` (baris 66-177, termasuk `init_gagalMemuat_errorBukanCrash` yang justru memakai `ApplicationProvider` kedua di baris 163) gagal sebelum ViewModel dibuat.
- **Catatan:** `LibraryTest.kt` (Task 4, di luar lingkup T3) punya cacat identik — bukan bukti tes ini lolos, melainkan pola yang sama perlu diperbaiki di sana juga.
- **Perbaikan:** tambah `@RunWith(RobolectricTestRunner::class)` (dan `@Config(application = Application::class)` mengikuti `SharedCoreWiringTest.kt:14-15`) pada kelas tes.

### A5 — `removeFavorite_menghapusDariState`: urutan favorit yang diassert bertentangan dengan DAO

- **Tes:** `LibraryViewModelTest.kt:130-143`, baris 136: `assertEquals(listOf(songA, songB), vm.uiState.value.favorites)` setelah `addFavorite(songA)` lalu `addFavorite(songB)`.
- **Produksi:** `app/src/main/java/com/musictoday/data/local/MusicDao.kt:39-43` — `getFavoriteSongs()` memakai `ORDER BY f.addedAt DESC`; `FavoriteEntity.addedAt` default `System.currentTimeMillis()` (`FavoriteEntity.kt:13`). Urutan yang benar adalah **`[songB, songA]`** (yang terakhir ditambah di depan), bukan `[songA, songB]`.
- **Nuansa:** bila kedua `addFavorite` jatuh dalam milidetik yang sama, `addedAt` seri dan urutan SQLite untuk kunci seri tidak dijamin — jadi assertion ini gagal deterministik bila timestamp berbeda, dan flaky bila seri. Bagaimanapun bentuknya, assertion ini salah terhadap kontrak DAO.
- **Perbaikan:** ubah ekspektasi menjadi `listOf(songB, songA)`, atau bandingkan sebagai set bila urutan memang tidak dikontrak. (Assertion `playlists[0].songs == listOf(songA, songB)` di tes `init_memuatSemuaBagian` baris 105-106 **benar**, karena playlist memakai `ORDER BY ps.position ASC` — `MusicDao.kt:84-86`.)

---

## (b) Meragukan (bergantung pada detail eksekusi; tidak bisa dipastikan tanpa menjalankan)

### B1 — Tes `endedFlow*` di Player: assertion langsung setelah `emit()` tanpa `advanceUntilIdle`/`runCurrent`

- **Tes:** `PlayerViewModelTest.kt:830-994`, mis. `endedFlowGandaHanyaMajuSatuLagu` (baris 867-885), `endedFlowMajuKeLaguBerikutnyaDalamAntrean` (baris ~830), `endedFlowBasiSetelahGantiLaguManualDiabaikan` (baris ~930), `endedFlowDenganRepeatOneMemutarUlangLaguYangSama` (baris ~960).
- **Alasan meragukan:** `ended` adalah `MutableSharedFlow(extraBufferCapacity = 1)` (baris ~828). Setelah `emit("song-1")`, tes langsung mengassert `title`/`playCalls` tanpa memajukan scheduler. Rantai yang harus selesai dulu: kolektor `playbackEnded` di `viewModelScope` (`PlayerViewModel.kt:257-263`) → `onSongFinished` → `advance()` (`PlayerViewModel.kt:493-540`, coroutine baru di `viewModelScope`) → `prefetchStream` (suspend) → `player.nextWithStream` → `load()` (coroutine baru lagi). Semua itu hanya selesai sinkron **bila** `UnconfinedTestDispatcher` (dibuat tanpa `testScheduler` runTest, lihat B4) mengeksekusi setiap `launch`/`withContext` secara eager di thread pemanggil. Bila ada satu titik yang menunda (mis. buffer flow penuh pada emit kedua di `endedFlowGanda`), assertion `playCalls == 2` bisa membaca keadaan tengah jalan. Guard `endedHandledFor` + cek `currentSongId` (`PlayerViewModel.kt:621-631`) memang membuat hasil akhir benar *bila* rantai selesai — yang diragukan adalah *kapan* selesainya, bukan logikanya.
- **Perbaikan:** tambah `advanceUntilIdle()` (pada scheduler dispatcher yang dipakai VM) atau `runCurrent()` setelah tiap `emit()` sebelum mengassert.

### B2 — `playbackErrorDariLuarJalurVm_tampilDiUiState`: assertion langsung setelah `reportPlaybackError`

- **Tes:** `PlayerViewModelTest.kt:611-630`, baris 626-630 mengassert `state.error` segera setelah `playerRepo.reportPlaybackError(...)`.
- **Alasan meragukan:** error sampai ke `uiState` lewat kolektor `player.playbackError` di `viewModelScope` (`PlayerViewModel.kt:243-247`). `StateFlow` memang mengirim ke kolektor, tapi kolektor berjalan di `UnconfinedTestDispatcher` (B4) — assertion benar hanya bila resumption kolektor terjadi sinkron di thread pemanggil. Secara penalaran dengan `UnconfinedTestDispatcher` ini sangat mungkin benar, tapi tidak ada `runCurrent()`/`advanceUntilIdle()` yang menjaminnya.
- **Perbaikan:** sisipkan `runCurrent()` setelah `reportPlaybackError()`.

### B3 — Tes pengamat posisi: dua scheduler yang berbeda + `runCurrent()` yang tidak berpengaruh

- **Tes:** `PlayerViewModelTest.kt:995-1080` (`posisiMencapaiDurasiMemajukanLaguBerikutnya`, `posisiDiamSaatBufferingTidakMemajukanLagu`, `pengamatPosisiMatiBilaFlowEndedDipasok`).
- **Alasan meragukan:** VM dibuat lewat `newViewModelWithDispatcher` yang membuat `UnconfinedTestDispatcher()` **dengan scheduler sendiri** (baris ~225-245), sementara `runTest` punya `testScheduler` terpisah. Tes memajukan waktu dengan `dispatcher.scheduler.advanceTimeBy(...)` — itu scheduler yang benar untuk `delay(500)` di `startPositionWatch` (`PlayerViewModel.kt:648-665`), jadi penalaran says lolos. Tapi pemanggilan `dispatcher.scheduler.runCurrent()` setelahnya dan tidak adanya `advanceUntilIdle()` pada scheduler runTest membuat tes ini rapuh: bila implementasi berubah memakai scheduler runTest (mis. `StandardTestDispatcher(testScheduler)` seperti file detail), `advanceTimeBy` pada dispatcher yang salah tidak akan memajukan apa pun. Bukan bug hari ini, tapi jebakan pemeliharaan.
- **Perbaikan:** jadikan `newViewModelWithDispatcher` memakai `UnconfinedTestDispatcher(testScheduler)` dari `runTest` agar satu scheduler saja yang mengendalikan semua (pola yang dipakai `HomeViewModelTest`/`SearchViewModelTest`).

### B4 — `LyricsViewModelTest.newViewModel` dan `PlayerViewModelTest.newViewModel`: dispatcher tidak terikat `testScheduler` runTest

- **Tes:** `LyricsViewModelTest.kt:100-113` dan `PlayerViewModelTest.kt:210-248` — keduanya membuat `UnconfinedTestDispatcher()` tanpa argumen, lalu `Dispatchers.setMain(dispatcher)`.
- **Alasan meragukan:** `UnconfinedTestDispatcher()` tanpa argumen membuat `TestCoroutineScheduler` sendiri, terpisah dari `runTest`. Semua assertion "langsung setelah konstruksi" (mis. `LyricsViewModelTest.kt:219` `assertFalse(state.isLoading)`, `PlayerViewModelTest.kt:250-260`) hanya benar karena dispatcher Unconfined mengeksekusi coroutine secara eager. Bila fake repository suatu hari benar-benar men-suspend (mis. `delay`/`gate`), coroutine VM lepas dari kendali `runTest` (tidak bisa dimajukan dengan `advanceTimeBy` runTest; `advanceUntilIdle` runTest tidak memengaruhinya) dan tes bisa menggantung atau membaca state basi. Pola yang benar sudah ada di repo: `HomeViewModelTest.kt:153` memakai `UnconfinedTestDispatcher(testScheduler)`.
- **Perbaikan:** teruskan `testScheduler` ke konstruktor dispatcher di kedua helper tersebut.

### B5 — `CancellationException tidak diubah menjadi Error` (Home): penalaran benar, tapi interaksi anak `async` belum teruji

- **Tes:** `HomeViewModelTest.kt:283-295`. Fake melempar `CancellationException` dari `home()`.
- **Produksi:** `HomeViewModel.kt:74-79` (`homeDeferred.await()` melempar ulang) → `catch (e: CancellationException) { throw e }` (baris 103-105) → coroutine dibatalkan, state tetap `Loading`. `viewModelScope` memakai `SupervisorJob`, jadi `CancellationException` tidak berubah jadi crash. Penalaran ini konsisten — yang meragukan: `exploreDeferred`/`chartsDeferred` (`HomeViewModel.kt:75-76`) adalah anak `async` dari coroutine yang sama; saat induk dibatalkan mereka ikut dibatalkan, dan `loadExtraSections` (`HomeViewModel.kt:121-135`) melempar ulang `CancellationException` dari anaknya. Tidak ada jalur yang mengubah state menjadi `Error`, tapi urutan pembatalan tiga `async` paralel + `advanceUntilIdle()` belum pernah dieksekusi.
- **Status:** kemungkinan besar lolos; tetap ditandai (b) karena belum ada bukti eksekusi.

### B6 — `SearchCancelTest`: ketepatan batas debounce 300 ms

- **Tes:** `SearchCancelTest.kt:175-267`. Skenario memakai `advanceTimeBy(300)` tepat setelah `onQueryChange` untuk memicu debounce, dan `advanceTimeBy(1_000)` tepat sepanjang `delay` fake.
- **Alasan meragukan:** logika `collectLatest` + guard `ensureActive()` di produksi (`SearchViewModel.kt:78-80, 104-118`) sudah benar dan skenario waktunya konsisten di atas kertas (A mulai t=300, B mulai t=600, A non-cancellable selesai t=1300 dan dibuang, B selesai t=1600). Yang meragukan hanya ketepatan batas virtual-time (debounce memancarkan tepat di t=300) dan perilaku `MutableStateFlow`/`combine` saat dua perubahan datang dalam satu langkah waktu virtual — keduanya hal yang hanya bisa dipastikan dengan eksekusi.
- **Status:** kemungkinan besar lolos; ditandai (b) karena presisi waktunya ketat.

---

## (c) Catatan dan celah cakupan

### C1 — `FakeAudioSource` di Player berbasis urutan, bukan id — menutupi bug URL

- **Tes:** `PlayerViewModelTest.kt:91-99` — `getAudio(id)` mengembalikan `queue.removeFirst()` tanpa memeriksa `id`. Akibatnya di `nextMemanggilPlayerNextDanMemuatLaguBerikutnya` (baris 284-303) dan `previousMemanggilPlayerNextDanMemuatLaguSebelumnya` (baris ~430), lagu `"song-2"`/`"song-0"` diputar dengan URL `stream-song-1` — dan tes tetap lolos karena URL tidak diassert. Fake ini juga sumber premis salah A2.
- **Perbaikan:** pakai `MapAudioSource` (baris 185-196, sudah id-based) di semua tes, atau buat `FakeAudioSource` memvalidasi `id`.

### C2 — `SearchViewModel` mengabaikan `response.success` (inkonsisten dengan Home) dan tidak ada tes yang menutupinya

- **Produksi:** `SearchViewModel.kt:104-118` — `search()` hanya memeriksa `topResult == null && results.isEmpty()`; field `success` dari `SearchResponse` tidak pernah dibaca. Bandingkan `HomeViewModel.kt:88-96` yang mengubah `success=false` menjadi `Error`. Akibatnya respons API `success=false` dengan `results` kosong menjadi `Empty` (bukan `Error`, tanpa tombol coba lagi), dan `success=false` dengan `results` terisi menjadi `Success`.
- **Tes:** tidak satu pun dari 17 tes Search menguji `success=false` (semua fake mengembalikan `success = true`). Ini celah produksi + celah tes; perlu keputusan produk apakah Search harus mengikuti pola Home (direkomendasikan, demi konsistensi dengan `docs/API-CONTRACT.md §2`).

### C3 — Celah cakupan penting per ViewModel

- **Home:** tidak ada tes untuk `CancellationException` dari `explore()`/`charts()` (produksi `HomeViewModel.kt:121-135` melempar ulang → seluruh load batal, state tetap `Loading`); tidak ada tes flag `isFallbackActive` saat `home()` melempar `CancellationException` (produksi `HomeViewModel.kt:107-108` tetap membacanya di `catch`).
- **Search:** tidak ada tes `retry()` saat query kosong (produksi `SearchViewModel.kt:98-99` return diam-diam); tidak ada tes query ber-spasi di depan/belakang (produksi `SearchViewModel.kt:90` melakukan `trim()` — query yang dikirim ke repository tidak pernah diverifikasi ter-trim); tidak ada tes `CancellationException` saat pencarian berjalan (state harus tetap `Loading`, bukan `Error`).
- **Artist / Album / Playlist / Moods:** tidak ada tes `CancellationException`; tidak ada tes `onCleared()` membatalkan scope (produksi `ArtistViewModel.kt:84-87`, `AlbumViewModel.kt:66-69`, `PlaylistViewModel.kt:66-69`, `MoodsViewModel.kt:99-102`); `load()` yang publik (bukan hanya `retry()`) tidak pernah dipanggil langsung di tes.
- **Moods:** tidak ada tes balapan `selectMood` disusul `retry()`/`loadMoods()` (dua `launch` terpisah di `MoodsViewModel.kt:88-94` — `selectMood` mengosongkan `sections` sementara `loadMoods` mengosongkan `error`; urutan akhirnya bergantung pada urutan eksekusi dispatcher).
- **Library:** tidak ada tes jalur gagal `removeFavorite`/`deletePlaylist` (produksi `LibraryViewModel.kt:79-96, 103-120` mengisi `error` dan **tidak** memanggil `refresh()` — perilaku ini tidak teruji); tidak ada tes `refresh()` gagal setelah init berhasil (error tampil tapi data lama dipertahankan — `LibraryViewModel.kt:62-74`); tidak ada tes urutan `history`/`downloads` (`ORDER BY ... DESC`).
- **Lyrics:** tidak ada tes `updatePosition` sebelum `load()` selesai (balapan: `updatePosition` menulis `lastPositionMs` dan `activeIndex` di state kosong, lalu `load()` menghitung ulang dari `lastPositionMs` — `LyricsViewModel.kt:144-161`); tidak ada tes factory (`LyricsViewModelFactory` baris 183-200, termasuk `IllegalArgumentException` untuk kelas tak dikenal).
- **Player:** tidak ada tes factory (`PlayerViewModelFactory`, `PlayerViewModel.kt:744-777`); tidak ada tes `setQueue`/`playQueue`/`initialQueueIndex` di luar batas (produksi memakai `coerceIn` — `PlayerViewModel.kt:237, 629, 653`); tidak ada tes urutan `next()` saat shuffle aktif (tidak bisa deterministik: `PlayerRepository` memakai `Random.Default` dan tes tidak menyuntik `shuffleRandom` — konstruktor `PlayerRepository` baris 157-176 menyediakan parameter itu, tapi tidak ada tes yang memakainya); tidak ada tes jalur residual 2x `audio()` pada `next(id)`/`previous(id)` berargumen saat `trackMeta` miss (masih didokumentasikan di KDoc `PlayerViewModel.kt:131-135`); tidak ada tes refresh stream saat `expiresInSeconds < 60` (`PlayerRepository.kt:302-309`); tidak ada tes pengamat posisi saat durasi tidak diketahui (produksi `PlayerViewModel.kt:648-652` tidak memulai pengamat — tidak teruji).

### C4 — Yang sudah diverifikasi benar (tidak ada temuan)

- **Parser LRC:** semua ekspektasi tes `LyricsViewModelTest.kt:133-190` cocok dengan parser kanonis `app/src/main/java/com/musictoday/data/MusicRepository.kt:69-97` — multi-tag, fraksi 1/2/3 digit (`[00:02.5]` → 2500, `[01:05.123]` → 65123), `[99:99]` dilewati (`sec >= 60`), tag metadata `[ti:]/[ar:]` dilewati, baris tanpa teks dilewati, hasil terurut. `activeLineIndex` dan guard `isSyncedLyrics` juga konsisten dengan produksi (`LyricsViewModel.kt:88-104, 163-180`).
- **Detail ViewModels:** `ArtistViewModelTest` (termasuk `artistSongQueue` — filter album/playlist/artis via `isSongItem`, `PlayerViewModel.kt:66-68`), `AlbumViewModelTest`, `PlaylistViewModelTest`, `MoodsViewModelTest` konsisten dengan produksi: filter section kosong → `Empty`, `retry()` dari `Error`/`Empty`, pesan error membawa detail exception. Fake di keempat file mengimplementasikan interface secara langsung (9 method abstrak) dan kompilasinya sah karena `explore()`/`charts()`/`isFallbackActive()` punya implementasi default (`MusicRepository.kt:153-154, 171`).
- **Home/Search:** pola `Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))` + `advanceUntilIdle`/`advanceTimeBy` sudah benar; `GatedFakeMusicRepository` (`HomeViewModelTest.kt:68-86`) dan `GatedFakeSearchRepository` (`SearchViewModelTest.kt:108-121`) sah — `explore()`/`charts()` pada fake Home jatuh ke default interface (`success=false` → grup kosong), bukan throw.
- **N9 / Fix Pass 4:** tes `nextTanpaArgumenDenganTrackMetaMiss_hanyaSatuPanggilanAudio` (baris ~1130), `previousTanpaArgumenDenganTrackMetaMiss_hanyaSatuPanggilanAudio`, `nextTanpaArgumenDenganTrackMetaAda_tetapSatuPanggilanAudio`, `onSongFinishedDenganTrackMetaMiss_hanyaSatuPanggilanAudio`, dan `nextTanpaArgumenPrefetchGagal_jatuhKeJalurLamaDanLaguTetapJalan` (termasuk ekspektasi 2x `audio()` pada jalur fallback) semuanya konsisten dengan `advance()`/`prefetchStream()` produksi (`PlayerViewModel.kt:447-540`).
- **Sleep timer:** `setSleepTimer(15)` → `15 * 60_000L` ms, `fire()` → `pause()` lalu callback VM, `setSleepTimer(0)`/`(-5)` → batal tanpa jadwal — konsisten dengan `PlayerRepository.setSleepTimer` (`PlayerRepository.kt:567-580`) dan `PlayerViewModel.setSleepTimer` (`PlayerViewModel.kt:734-741`).

### C5 — Catatan proses

- Semua file tes secara eksplisit menyatakan "BELUM DIEKSEKUSI / BELUM TERVERIFIKASI" — klaim itu akurat dan harus dipertahankan sampai Gradle bisa jalan. Tidak ada tes yang boleh diklaim lolos berdasarkan review ini.
- `SearchCancelTest.kt` (3 tes) bukan salah satu dari 8 file yang disebut di tugas, tapi ikut direview karena menguji `SearchViewModel` — hasilnya bersih (lihat B6).
- Tidak ada file yang menguji kode yang sudah tidak ada/diubah, kecuali A2/A3 yang premisnya kedaluwarsa sejak Fix Pass 3 (`playWithStream` + `prefetchedStream`).

---

## Daftar perbaikan prioritas

1. **P0 — Perbaiki kompilasi `PlayerViewModelTest`:** tambah `fetchedAtUnix = 0uL` di `songStream()` (baris 150-165). Tanpa ini 53 tes tidak bisa jalan.
2. **P0 — Tambah `@RunWith(RobolectricTestRunner::class)` di `LibraryViewModelTest`** (baris 33). Tanpa ini 7 tes gagal di `setUp`.
3. **P0 — Perbaiki assertion urutan favorit** (`LibraryViewModelTest.kt:136`) menjadi `[songB, songA]`.
4. **P1 — Tulis ulang `nextGagal...`** (`PlayerViewModelTest.kt:467-496`) dengan fake `AudioSource` yang melempar untuk `"song-2"`.
5. **P1 — Perbaiki ekspektasi `audioSource.calls`** di `playQueueMengisiAntreanDanLangsungMemutar` (`PlayerViewModelTest.kt:771`) menjadi kosong.
6. **P1 — Ikat dispatcher ke `testScheduler`** di helper `newViewModel` Lyrics (`LyricsViewModelTest.kt:100-113`) dan Player (`PlayerViewModelTest.kt:210-248`); tambah `runCurrent()`/`advanceUntilIdle()` setelah `emit()` dan `reportPlaybackError()` (B1, B2).
7. **P2 — Putuskan dan uji `success=false` di Search** (C2); tambah tes celah C3 sesuai prioritas (factory, `retry()` query kosong, jalur gagal Library, shuffle dengan `Random` ter-seed).
8. **P2 — Ganti `FakeAudioSource` order-based dengan `MapAudioSource`** di semua tes Player (C1).
