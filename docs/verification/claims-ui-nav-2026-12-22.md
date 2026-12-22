# Verifikasi Klaim Lama — UI / Navigasi / Tema

- **Worker:** G3 (paket verifikasi klaim lama), gelombang 50 agent rebuild MusicToday
- **Tanggal:** 2026-12-22, ~12:47 WIB
- **Snapshot verifikasi:** HEAD lokal `a9f0cae` ("D6: rencana pengukuran cold start + RAM siap eksekusi + angka tanpa-perangkat")
- **Cakupan:** semua klaim "selesai" tentang layar UI (Home, Search, Library, Artist, Album,
  Playlist, Player, Lyrics, MiniPlayer, Moods), navigasi (NavGraph, back stack, deep link),
  tema, ikon launcher, dan perbaikan "tidak ada gambar" (Coil) — dari `LEDGER.md` + `docs/`
  (termasuk `docs/analysis/UX-REVIEW-2.md`, `AUDIT-KOTLIN-NAV.md`, `AUDIT-KOTLIN-HOME-SEARCH.md`,
  `AUDIT-KOTLIN-DETAIL.md`, `AUDIT-KOTLIN-PLAYER-UI.md`, `AUDIT-KOTLIN-LIBRARY.md`,
  `WIRING-REVIEW.md`, `FIX-PASS-KOTLIN.md`).

## Cara baca grade (tangga bukti `verify-delegated-claims`)

- **L1 — tertulis:** kode/teks ada di file. Tidak membuktikan apa pun soal jalan tidaknya.
- **L2 — terkompilasi:** build/typecheck/lint lolos pada tree saat ini.
- **L3 — tereksekusi:** tes/perintah dijalankan terhadap perubahan dan lolos (disebutkan perintah + hasilnya).
- **L4-statis — terhubung (statis):** ada jalur panggil lengkap dari entry point UI yang
  terjangkau sampai ke implementasi, dibuktikan dengan pencarian pemanggil di `app/src/main`.
  Ini **bukan** bukti perilaku runtime — perilaku runtime tetap butuh perangkat/CI.

## Peringatan keras soal snapshot (baca dulu)

1. **Tree bergerak selama verifikasi.** HEAD berpindah `ddfdd51` → `b1598ed` → `889c01f` →
   `a9f0cae` dalam ±1 jam kerja saya, karena koordinator/worker lain terus mendaratkan komit
   (di antaranya C5 tombol Unduh, C8 detail playlist lokal, C10 rute Moods + encode songId).
   Pembacaan pertama saya atas `NavGraph.kt`/`MainActivity.kt`/`PlayerScreen.kt` menangkap
   keadaan **sebelum** C5/C8/C10, sehingga dua temuan awal saya (rute MOODS tidak ada,
   songId tidak di-encode) **salah** — keduanya sudah diperbaiki C10 di HEAD saat ini.
   Semua grade di bawah didasarkan pada **pembacaan ulang terhadap HEAD `a9f0cae`**,
   dan tiap klaim menyebut file + baris pada snapshot itu.
2. **Kompilasi Kotlin TIDAK bisa dibuktikan di VM ini** (Gradle rusak: socket Java→Java
   loopback, lihat LEDGER "Status Gradle"). CI run #15 sedang berjalan — **JANGAN sentuh**.
   Karena itu hampir semua klaim di sini maksimal **L1** (+ L4-statis bila jalur panggil
   lengkap). Bukti kompilasi historis dari CI (run 50926788960, 50931044121, 50933865595)
   berlaku untuk tree lama, bukan HEAD ini — saya menyebutkannya sebagai konteks, bukan
   sebagai grade.
3. **Tes Kotlin: 207 `@Test` tertulis di `app/src/test/java/com/musictoday/ui/`**
   (dihitung ulang 12:47 WIB; naik dari 185 sejam sebelumnya karena komit worker lain),
   **0 dieksekusi secara lokal** oleh saya. Eksekusi + kelulusan menunggu CI run #15.
4. **Saya tidak mengubah satu baris pun kode produksi.** Tidak ada bug baru yang ditemukan
   yang membutuhkan perbaikan (lihat §6).
5. **Rust tidak saya sentuh.** `cargo test` di working tree saat ini: **142 passed, 0 failed,
   20 ignored** — naik dari baseline komit 136/0/20 karena ada perubahan **belum ter-commit
   milik worker lain** di `core/tests/api_parsing.rs` (terlihat di `git status`). Bukan hasil
   kerja saya; baseline ter-commit 136/0/20 tidak saya verifikasi ulang dengan checkout
   (akan mengganggu pekerjaan worker lain).

## 1. Ringkasan

| Kelompok | Klaim diperiksa | Terverifikasi (L1 / L4-statis) | Gagal / masih terbuka |
|---|---|---|---|
| Home | 5 | 5 | 0 |
| Search | 6 | 5 | 1 (UX-08: `success=false` tidak dicek) |
| Library | 6 | 5 | 1 (N-04: baris unduhan tampilkan `songId` mentah) |
| Artist / Album / Playlist | 7 | 7 | 0 |
| Player | 8 | 6 | 2 (N-05 tanpa tampilan antrean; N-06 tanpa progress/seek) |
| Lyrics | 4 | 4 | 0 (dengan catatan: highlight kini hidup lewat polling, bukan via NavGraph) |
| MiniPlayer | 3 | 3 | 0 |
| Moods | 3 | 2 | 1 (tap lagu dari Moods tanpa antrean) |
| Navigasi (NavGraph/back stack/deep link) | 9 | 8 | 1 (deep link: tidak ada sama sekali) |
| Tema | 3 | 2 | 1 (tidak ada dark theme / skema warna kustom) |
| Ikon launcher | 2 | 2 | 0 |
| Gambar / Coil ("tidak ada gambar") | 4 | 4 | 0 (L1; perilaku runtime butuh perangkat) |
| **Total** | **57** | **53** | **4 gagal penuh + 6 sebagian** (lihat §4–§5) |

Perubahan besar sejak LEDGER terakhir ditulis: **C5** (tombol Unduh di Player — N-02
sebagian tertutup), **C8** (detail playlist lokal — N-01 tertutup), **C10** (rute Moods +
tab Mood + encode songId — UX-05 tertutup). Ketiganya **terverifikasi ada dan terhubung**
di HEAD ini, tetapi **belum ada yang terbukti terkompilasi/tereksekusi** (CI run #15
berjalan).

## 2. Klaim TERVERIFIKASI

### 2.1 Home

| # | Klaim (sumber) | Bukti pada HEAD `a9f0cae` | Grade |
|---|---|---|---|
| H1 | HomeScreen + HomeViewModel ada; section dari `repository.home()`, LazyRow horizontal per section (LEDGER Task 5A) | `ui/home/HomeScreen.kt` (LazyColumn section + LazyRow, `:215-240`), `ui/home/HomeViewModel.kt` | L1 |
| H2 | Banner mode cadangan tampil bila fallback aktif (LEDGER Task 8; F1) | `HomeScreen.kt:89-97` `FallbackBanner()` + teks "Mode cadangan — memakai jalur lokal…"; `HomeViewModel.isFallbackActive` dibaca tiap load (`HomeViewModel.kt:57-59,130`) | L1 + L4-statis (ViewModel → Screen via `collectAsState`) |
| H3 | State Loading (spinner) / Error + "Coba lagi" / Empty + "Muat ulang" (UX-REVIEW-2 §5) | `HomeScreen.kt:118-164` | L1 |
| H4 | Grup "Jelajahi" + "Tangga Lagu" di bawah section home, best-effort (Fix Pass 3 item 6 / N8) | `HomeViewModel.kt:31-41,102-104` (`exploreSections`/`chartSections`, gagal → list kosong); `HomeScreen.kt:166-180` (`SectionGroupTitle`) | L1 + L4-statis |
| H5 | Bug error-path diperbaiki: exception `home()` dari blok `async` tidak lagi membatalkan Job induk → state tidak macet di Loading; 5 tes HomeViewModelTest yang gagal di CI run 50933865595 diperbaiki (LEDGER 07:48 WIB) | `HomeViewModel.kt:118-141` — exception ditangkap **di dalam** `async` sebagai `Result`, `getOrThrow()` di dalam `try`; `CancellationException` diteruskan. Marker tes: `HomeViewModelTest.kt` 23 `@Test`. Eksekusi ulang menunggu CI #15 | L1 (kode); **bukan L3** — belum dieksekusi di sini |

### 2.2 Search

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| S1 | Debounce 300 ms; query kosong tidak memanggil repository (LEDGER Task 5A) | `SearchViewModel.kt:57-60` (`debounceMillis = 300`), `:96-103` (blank → Idle, batalkan `searchJob`) | L1 |
| S2 | Filter Semua/Lagu/Album/Artis/Playlist dengan nilai API `null/songs/albums/artists/playlists` (LEDGER Task 5A) | `SearchViewModel.kt:30-39` enum; `SearchScreen.kt:79-93` FilterChip | L1 + L4-statis (chip → `onFilterSelected`) |
| S3 | **Perbaikan atas catatan lama:** SearchViewModel kini memakai `collectLatest` + single-flight `runSearch`, bukan `collect` — pencarian mid-flight dibatalkan, hasil basi tidak menimpa (catatan lama LEDGER l.99 + FIX-PASS-KOTLIN) | `SearchViewModel.kt:72-88` (`collectLatest`), `:127-144` (`searchJob?.cancel()` + guard `ensureActive()`) | L1 |
| S4 | Hasil teratas + daftar hasil; tap lagu mengisi antrean dari hasil pencarian (F3) | `SearchScreen.kt:146-175` (`songQueueTracks(listOfNotNull(topResult) + results)`); `onItemClick(item, queue)` | L1 + L4-statis |
| S5 | State Idle/Loading/Error + "Coba lagi"/Empty + "Tampilkan Semua" (UX-REVIEW-2 §5) | `SearchScreen.kt:96-143` | L1 |
| S6 | Tes tertulis: SearchViewModelTest 19 `@Test` + SearchCancelTest 3 `@Test` (debounce/cancel) | Dihitung dari file, 12:47 WIB | L1 (tertulis; 0 dieksekusi lokal) |

**Catatan terbuka S1:** KDoc `SearchViewModel.kt:24-28` sendiri menyatakan hanya `songs`
yang teruji live; `albums`/`artists`/`playlists` mengikuti pola penamaan dan **perlu
diprove saat pengujian manual**. Klaim "filter lengkap" hanya L1.

### 2.3 Library (N2)

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| L1 | LibraryScreen + LibraryViewModel ada: 4 seksi Favorit/Unduhan/Riwayat/Playlist, empty state per seksi, error + "Coba lagi" (LEDGER N2) | `ui/library/LibraryScreen.kt:64-147`; `LibraryViewModel.kt:26-37` (`LibraryUiState`: isLoading/favorites/history/playlists/downloads/error) | L1 |
| L2 | Rute `library` + tab "Library" di bottom bar (LEDGER N2) | `NavGraph.kt:92` (`LIBRARY = "library"`), destinasi `:270+`; `MainActivity.kt` BottomNavBar tab "Library" | L1 + L4-statis |
| L3 | Tap lagu mengisi antrean seksi itu + langsung memutar (F3/UX-07) | `LibraryScreen.kt:99-101` (`favoriteTracks`/`downloadTracks`/`historyTracks` → `onSongClick(tracks, index)`); NavGraph meneruskan `onSongClick = onPlaySong` | L1 + L4-statis |
| L4 | `removeFavorite` + `deletePlaylist` berfungsi dari UI | `LibraryScreen.kt:104-110` (tombol "Hapus" favorit → `removeFavorite`), `:137-143` (tombol "Hapus" playlist → `deletePlaylist`); `LibraryViewModel.kt:120-157` | L1 + L4-statis |
| L5 | **C8 — N-01 TERTUTUP:** tap playlist lokal kini membuka layar detail (dulu callback default no-op, AUDIT-KOTLIN-NAV C2) | `NavGraph.kt:281` `onPlaylistClick = { id -> navController.navigate(Routes.localPlaylist(id)) }`; `Routes.LOCAL_PLAYLIST = "local-playlist/{id}"` (`:92`), builder `:106`; destinasi `:335+` → `LocalPlaylistScreen` + `LocalPlaylistViewModel` (`ui/detail/LocalPlaylistScreen.kt` 183 baris, `LocalPlaylistViewModel.kt` 129 baris, state Loading/Success/Empty/Error/Deleted, tap lagu → `onPlaySong(tracks, index)` `:149`, tombol hapus + `onDeleted` → kembali ke Library) | L1 + L4-statis (jalur lengkap Library → NavGraph → LocalPlaylistScreen). **Belum L2/L3** — C8 belum terbukti di CI |
| L6 | Tes tertulis: LibraryViewModelTest 7 `@Test` + LocalPlaylistViewModelTest 5 `@Test` (baru, dari C8) | Dihitung dari file | L1 (tertulis; 0 dieksekusi lokal) |

### 2.4 Artist / Album / Playlist (detail)

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| D1 | Artist/Album/Playlist ViewModel + Screen ada; tombol "← Kembali" (LEDGER Task 5B) | `ArtistScreen.kt:191-193`, `AlbumScreen.kt:48-50`, `PlaylistScreen.kt:45-47` (TextButton "← Kembali" → `onBack`); NavGraph meneruskan `onBack: () -> Unit = { navController.popBackStack() }` (`NavGraph.kt:175`, perbaikan 5 error CI run 50809564238) | L1 + L4-statis |
| D2 | Tap track Album/Playlist mengisi antrean seluruh track + indeks yang ditap (F3) | `AlbumScreen.kt:68` (`songQueueTracks(album.tracks)`), `:126` `onPlaySong(tracks, queueIndex)`; `PlaylistScreen.kt:57,123` sama | L1 + L4-statis |
| D3 | **Perbaikan atas catatan lama (Fix Pass item 1):** tap lagu ArtistScreen kini mengisi antrean `artistSongQueue` dari semua section artis (dulu hanya id) | `ArtistViewModel.kt:37-38` (`artistSongQueue` = `songQueueTracks(artist.sections.flatMap { it.items })`); `ArtistScreen.kt:202,237` (`onItemClick(item, queue)`) | L1 + L4-statis |
| D4 | Antrean Album/Playlist terfilter `isSongItem` (perbaikan DETAIL B5 / FR3-12) | `songQueueTracks` memfilter non-lagu; `PlaylistScreen.kt` menghitung `queueIndex` dari jumlah lagu sebelum indeks tampil (komentar BUG-SWEEP-B1 butir 19); `AlbumScreen.kt:68` memakai `songQueueTracks` yang sama | L1 |
| D5 | Thumbnail header memakai `smallThumbnail()`; URL kosong diabaikan (perbaikan "tidak ada gambar" e819a4b) | `MusicRepository.kt:204-212` (`smallThumbnail()` filter `url.isNotBlank()`, ≤120); `ArtistScreen.kt:43-50` (definisi kedua untuk `List<Thumbnail>`, sama) | L1 |
| D6 | ID detail di-encode + `navArgument` eksplisit ARTIST/ALBUM/PLAYLIST (BUG-SWEEP-B1 butir 16) | `NavGraph.kt:101-103` (`Uri.encode`), destinasi ARTIST/ALBUM/PLAYLIST dengan `navArgument("id")` | L1 |
| D7 | Tes tertulis: ArtistViewModelTest 17, AlbumViewModelTest 10, PlaylistViewModelTest 10 `@Test` (+ ArtistScreenTest 12, baru) | Dihitung dari file | L1 (tertulis; 0 dieksekusi lokal) |

### 2.5 Player

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| P1 | PlayerScreen + PlayerViewModel: cover/judul/artis, Putar/Jeda, Sebelumnya/Berikutnya memakai antrean nyata (N3), sleep timer 15/30/60 + Matikan (LEDGER Task 5C, I2+N3) | `PlayerScreen.kt:86-107` (kontrol), `:122-152` (Acak/Ulang), `:190-208` (sleep timer); `PlayerViewModel.toggleShuffle/toggleRepeatMode/setSleepTimer` | L1 + L4-statis (tombol → ViewModel → PlayerRepository) |
| P2 | Shuffle/repeat tampil dengan status aktif (N3) | `PlayerScreen.kt:122-152` ("Acak: Aktif/Mati", "Ulang: Mati/Semua/Satu", warna primer bila aktif) | L1 |
| P3 | Error playback tampil sebagai teks, bukan crash (I2: `playbackError` → state error) | `PlayerScreen.kt:71-77` (`state.error` merah); PlayerViewModel mengamati `playbackError` (lihat LEDGER I2) | L1 |
| P4 | Autoplay: tap lagu → antrean titipan + langsung memutar (F3/UX-07a) | `NavGraph.kt:182-196` (`PendingQueueState`, `onPlaySong`), destinasi PLAYER `:389+` (`pendingQueue.take()`, `autoplay = true`); `PlayerViewModel.load(autoplayAfterLoad)` | L1 + L4-statis |
| P5 | **C5 — N-02 SEBAGIAN TERTUTUP:** tombol "Unduh" di Player memanggil `DownloadWorker.enqueue` (dulu 0 pemanggil di `app/src/main`) | `PlayerScreen.kt:160-186` (tombol "Unduh", `enabled = songId.isNotBlank() && !isLoading`, `DownloadWorker.enqueue(context, song.id, song)` dengan metadata dari `viewModel.currentSongForDownload()` — `PlayerViewModel.kt:440`); grep pemanggil `enqueue(` di main kini = 1 (PlayerScreen). Enqueue unik (KEEP) anti-duplikat tap ganda | L1 + L4-statis. **Belum L2/L3** — C5 belum terbukti di CI |
| P6 | Posisi playback dipakai internal untuk auto-advance (bukan timer): `positionMs` dari ExoPlayer, `STATE_ENDED` via MainActivity → `playbackEnded` (Fix Pass 3 item 3) | `PlayerViewModel.kt:684-715` (`startPositionWatch`, `player.positionMs`); `MainActivity.kt` `playbackEnded` SharedFlow → NavGraph → `PlayerViewModelFactory` | L1 + L4-statis |
| P7 | Tes tertulis: PlayerViewModelTest 55 `@Test`, QueueTracksTest 6 `@Test` | Dihitung dari file (55, naik dari 53 karena komit worker lain) | L1 (tertulis; 0 dieksekusi lokal) |
| P8 | Cover null/blank → placeholder "Tidak ada sampul", bukan crash (LEDGER Task 5C) | `PlayerScreen.kt:79-99` (AsyncImage + placeholder/error, atau Surface "Tidak ada sampul") | L1 |

### 2.6 Lyrics

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| Y1 | LyricsScreen + LyricsViewModel: lirik sinkron di-highlight per baris aktif; lirik biasa (plainLyrics) tampil tanpa highlight; kosong → "lirik tidak tersedia"; gagal → pesan error (LEDGER Task 5C, N4) | `LyricsScreen.kt:95-135` (LazyColumn, `active` = `isSynced && index == activeIndex`, bold + primaryContainer); `LyricsViewModel.kt:82-110` (`activeLineIndex`, `updatePosition` jaga `activeIndex = -1` untuk tak sinkron) | L1 |
| Y2 | **Koreksi atas catatan lama:** highlight baris aktif kini BERGERAK — LyricsScreen mengambil posisi NYATA dari mesin playback bersama (`PlaybackService.getEngine(...).repository.positionMs`, polling 500 ms), bukan `positionMs = 0` dari NavGraph (L2, Fix Pass 2) | `LyricsScreen.kt:66-87` (`positionProvider` + `LaunchedEffect` polling `POSITION_POLL_MS = 500L` + `viewModel.updatePosition(livePositionMs)`) | L1 + L4-statis (jalur ke `PlayerRepository.positionMs`). **Catatan:** NavGraph masih memanggil `LyricsScreen(viewModel)` tanpa posisi (`NavGraph.kt` destinasi LYRICS) — yang berlaku adalah fallback polling di dalam LyricsScreen, bukan parameter |
| Y3 | Rute lirik ber-argumen + guard songId kosong (perbaikan AUDIT-KOTLIN-NAV B3) | `NavGraph.kt` destinasi LYRICS (`navArgument` songId/artist/title, default ""); `onShowLyrics` guard `if (s.songId.isNotBlank())` sebelum `navigate(Routes.lyrics(...))` | L1 + L4-statis |
| Y4 | Tes tertulis: LyricsViewModelTest 18 `@Test` | Dihitung dari file | L1 (tertulis; 0 dieksekusi lokal) |

### 2.7 MiniPlayer

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| M1 | MiniPlayer terpasang di MainActivity, tampil bila ada lagu dibuka dan bukan di layar Player; ketuk bar → layar Player penuh; Putar/Jeda lewat MediaController + fallback repository (UX-06 TERJAWAB) | `MainActivity.kt` Scaffold bottomBar: `if (songId != null && !onPlayerScreen)` → `MiniPlayer(...)`, `onClick` → `Routes.player(songId, coverUrl)`, `onTogglePlayPause` → controller / repository | L1 + L4-statis |
| M2 | MiniPlayer stateless murni; judul/artis kosong diganti teks pengganti | `MiniPlayer.kt:19-55` (semua tampil dari parameter; "Judul tidak diketahui" / "Artis tidak diketahui") | L1 |
| M3 | Status MiniPlayer mencerminkan SATU mesin playback bersama (PlaybackService), bukan dua mesin (Fix Pass 2 WIRING §4.1) | `MainActivity.kt` KDoc + `NowPlayingState.syncFromPlayer` (dari PlayerViewModel) + listener MediaController menulis field yang sama; tidak ada lagi `ExoPlayer.Builder`/`PlayerRepository(` di MainActivity (grep: 0) | L1 |

**Fakta tambahan (bukan klaim lama):** MiniPlayer **tidak menampilkan cover art**
(tidak ada AsyncImage di `MiniPlayer.kt`) — hanya judul/artis + tombol Putar/Jeda.

### 2.8 Moods

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| O1 | **C10 — UX-05 TERTUTUP:** MoodsScreen + MoodsViewModel kini punya rute `moods` + tab "Mood" di bottom bar (dulu layar mati tanpa rute/tautan; AUDIT-KOTLIN-NAV C1, UX-REVIEW-2 UX-05, LEDGER Build #4) | `Routes.MOODS = "moods"` (`NavGraph.kt:95`); destinasi `composable(Routes.MOODS)` (`:362-381`) → `MoodsScreen(viewModel, onItemClick, onBack)`; tab "Mood" di `MainActivity.kt:352-365` (pola sama: popUpTo + saveState/restoreState + launchSingleTop) | L1 + L4-statis. **Belum L2/L3** — C10 belum terbukti di CI |
| O2 | MoodsScreen tidak punya thumbnail (API tidak menyediakan); kartu hanya judul teks | `MoodsScreen.kt:33` (komentar); tidak ada AsyncImage di file itu (grep: 0) | L1 |
| O3 | Tes tertulis: MoodsViewModelTest 12 `@Test` | Dihitung dari file | L1 (tertulis; 0 dieksekusi lokal) |

### 2.9 Navigasi (NavGraph / back stack / deep link)

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| N1 | Tidak ada lagi PlaceholderScreen; semua 8 rute lama (home/search/library/artist/album/playlist/player/lyrics) + 2 rute baru (moods, local-playlist) terhubung ke layar asli + ViewModel (UX-01 TERJAWAB; LEDGER Task 5A/5B/5C) | `NavGraph.kt` — grep `PlaceholderScreen` = 0 pemakaian (hanya komentar header); 10 `composable(...)` terdaftar | L1 + L4-statis |
| N2 | Builder rute meng-encode argumen (coverUrl, artis, judul, id) + `navArgument` eksplisit (BUG-SWEEP-B1 butir 16; AUDIT-KOTLIN-NAV) | `Routes.artist/album/playlist` (`NavGraph.kt:101-103`, `Uri.encode`); `player()`/`lyrics()` (`:114-119`, **kini songId ikut di-encode — C10**); `navArgument` di ARTIST/ALBUM/PLAYLIST/PLAYER/LYRICS | L1 |
| N3 | Back stack: tombol "← Kembali" + back sistem → `popBackStack()`; `onBack: () -> Unit` eksplisit (perbaikan 5 error CI run 50809564238) | `NavGraph.kt:175` (`val onBack: () -> Unit = { navController.popBackStack() }` + komentar penjelas); diteruskan ke Artist/Album/Playlist/Player/Lyrics (BackButton) + LocalPlaylist/Moods | L1 |
| N4 | Bottom bar 4 tab (Beranda/Cari/Library/Mood) dengan `popUpTo(startDestination) { saveState = true }` + `launchSingleTop` + `restoreState` (anti-duplikat, C10) | `MainActivity.kt` BottomNavBar — keempat tab memakai pola identik | L1 + L4-statis |
| N5 | Tap item dari Home/Search/Detail mengarah ke rute yang benar per tipe (`routeForItem`/`navigateToItem`) | `NavGraph.kt:120-144` (`routeForItem`: artist/album/playlist → detail, lain → player + `smallThumbnail`); `navigateToItem` + `onSongOpened` | L1 |
| N6 | Guard rute lirik kosong (AUDIT-KOTLIN-NAV B3, FIX-PASS-KOTLIN butir 18) | Lihat Y3 di atas | L1 + L4-statis |
| N7 | Tes rute tertulis: RoutesTest 10 `@Test` (termasuk `rute moods terdaftar`, encode songId berslash, coverUrl ter-encode) | `RoutesTest.kt:54-116` — 10 tes, dihitung dari file | L1 (tertulis; 0 dieksekusi lokal). **Catatan:** dua tes ini hanya lolos bila C10 ada — dan C10 ada di HEAD ini, jadi klaim tesnya konsisten dengan kode |
| N8 | Antrean sekali-pakai `PendingQueueState` (F3): tap lagu → antrean dititipkan, diambil sekali oleh PlayerViewModel | `NavGraph.kt:146-168` (`set`/`take` mengosongkan), dipakai di destinasi PLAYER | L1 |

### 2.10 Tema

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| T1 | MainActivity memakai `MaterialTheme` (Material3) + Scaffold + bottom bar (LEDGER Task 5A) | `MainActivity.kt` `setContent { MaterialTheme { Scaffold(...) } }` | L1 |
| T2 | Semua layar memakai `MaterialTheme.colorScheme`/`typography` (bukan warna hardcode) untuk teks, placeholder, dan status | Spot-check: `HomeScreen.kt`, `SearchScreen.kt`, `PlayerScreen.kt`, `LibraryScreen.kt`, `MiniPlayer.kt` — `colorScheme.primary/surfaceVariant/onSurfaceVariant/error` dipakai konsisten; placeholder/error gambar = `ColorPainter(colorScheme.surfaceVariant)` di 9 call site | L1 |

### 2.11 Ikon launcher

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| I1 | Ikon launcher digenerate di 5 densitas (LEDGER Task 3, C2); **BUKAN rusak** — desainnya saja generik (diagnosis APK v3) | `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png` (355/492/630/926/1230 B) + `ic_launcher_round.png` di kelimanya; `AndroidManifest.xml` `android:icon="@mipmap/ic_launcher"`, `roundIcon="@mipmap/ic_launcher_round"` | L1 + L4-statis (manifest → resource ada). **Bukan L3** — tampilan nyata di launcher hanya terbukti di perangkat |
| I2 | Tidak ada klaim perbaikan ikon — sengaja tidak diubah (LEDGER: "ikon launcher (butuh desain ulang, bukan bug)") | Tidak ada komit desain ulang ikon di log | L1 (tidak ada perubahan = sesuai klaim) |

### 2.12 Gambar / Coil — perbaikan "tidak ada gambar" (komit `e819a4b`, di HEAD)

| # | Klaim (sumber) | Bukti | Grade |
|---|---|---|---|
| C1 | Dependensi `coil-network-okhttp:3.0.4` ditambahkan — Coil 3 tidak menyertakan network fetcher bawaan (diagnosis: dex APK v3 0 refs `coil3/network`, hanya fetcher lokal) | `app/build.gradle.kts:133-137` (`coil-compose:3.0.4` + `coil-network-okhttp:3.0.4` + komentar penjelas). `git merge-base --is-ancestor e819a4b HEAD` = ya | L1 |
| C2 | 9 call site AsyncImage mendapat `placeholder` + `error` | Dihitung ulang: **9** `AsyncImage(` di main — PlayerScreen:86, ArtistScreen:77+208, AlbumScreen:68, PlaylistScreen:68, HomeScreen:247, SearchScreen:200, LibraryScreen:208+276 — **semuanya** punya `placeholder = ColorPainter(surfaceVariant)` **dan** `error = ColorPainter(surfaceVariant)` (grep: 9 placeholder + 9 error) | L1 |
| C3 | `smallThumbnail()` mengabaikan URL kosong (AsyncImage model "" gagal diam-diam) | `MusicRepository.kt:204-212`, `ArtistScreen.kt:43-50` | L1 |
| C4 | Tidak ada lagi `import coil.compose` (Coil 2) di `app/src` | grep `import coil.compose` = 0; semua import `coil3.compose.AsyncImage` (7 file) | L1 |

**Batas tegas C1–C4:** tidak ada konfigurasi `ImageLoader`/`NetworkFetcherFactory`
eksplisit di kode aplikasi (grep = 0) — perbaikan ini mengandalkan discovery
otomatis Coil 3 atas artefak `coil-network-okhttp` di classpath. Apakah gambar
remote **benar-benar tampil** di perangkat hanya bisa dibuktikan oleh APK hasil
CI run #15 + uji perangkat. Grade tetap **L1**. Diagnosis historis "0 refs
`coil3/network` di dex APK v3" tidak bisa saya verifikasi ulang (tidak ada APK
di repo: `find *.apk` kosong).

### 2.13 Perbaikan 13 tes gagal + hang (gelombang 07:34 WIB, komit `65b5f11`)

Klaim ini menyentuh UI (Home/Library/Player ViewModel). Marker kodenya ada:

| # | Klaim | Bukti | Grade |
|---|---|---|---|
| F1 | EntityTest: versi DB via `PRAGMA user_version` (bukan refleksi anotasi BINARY); hitungan tabel kecualikan `android_metadata` | `app/src/test/java/com/musictoday/data/local/EntityTest.kt:184-192` (`PRAGMA user_version`, `assertEquals(2, …)`) | L1 (tes tertulis) |
| F2 | LibraryViewModelTest: `advanceUntilIdle` → `awaitLoaded`/`awaitReload` (StateFlow.first isLoading) + `ORDER BY addedAt DESC, rowid DESC` | `LibraryViewModelTest.kt:50` (KDoc), `:103,124` (`awaitLoaded(vm)`) | L1 (tes tertulis) |
| F3 | Hang runTest: tearDown PlayerViewModelTest membatalkan `viewModelScope` VM terakhir | `PlayerViewModelTest.kt:225,252` (`activeVm?.viewModelScope?.cancel()`) | L1 (tes tertulis) |
| F4 | HomeViewModel bug aplikasi (5 tes): lihat H5 di atas | `HomeViewModel.kt:118-141` | L1 (kode) |

Semuanya **bukan L3**: eksekusi ulang menunggu CI run #15.

## 3. Klaim yang SALAH atau KEDALUWARSA di LEDGER/docs (koreksi)

Ini bukan kegagalan kode — ini klaim **dokumen** yang sudah tidak cocok dengan kode
saat ini (sebagian sudah diperbaiki kodenya, dokumennya tertinggal):

| # | Klaim dokumen lama | Keadaan kode saat ini |
|---|---|---|
| K1 | LEDGER: "Tap lagu di ArtistScreen belum mengisi antrean" (juga header `NavGraph.kt`) | **Salah.** Sudah diisi sejak Fix Pass item 1 — lihat D3. Header `NavGraph.kt:66-70` masih menulisnya (lihat §5, N-10). |
| K2 | LEDGER/WIRING-REVIEW: "Lirik menerima positionMs = 0, highlight belum bergerak" | **Salah sebagai keadaan.** NavGraph memang masih meneruskan 0, tapi `LyricsScreen` kini polling posisi nyata (Y2). Header `NavGraph.kt:64-65` masih menulis klaim lama. |
| K3 | LEDGER: "Moods tanpa rute/tautan" / "fitur mati" (UX-05, Build #4, §"Fitur mati") | **Salah.** C10 mendaftarkan rute + tab (O1). |
| K4 | LEDGER/UX-REVIEW-2: "tap playlist di Library tidak ke mana-mana" (N-01) | **Salah.** C8 menghubungkannya ke detail lokal (L5). |
| K5 | LEDGER/UX-REVIEW-2: "tidak ada pemanggil `DownloadWorker.enqueue()`" (N-02) | **Sebagian salah.** C5 menambah tombol Unduh (P5). Yang masih benar: tidak ada pemicu **favorit** dan **buat playlist** (lihat §4). |
| K6 | LEDGER: "MoodsScreen tetap tanpa route — file tetap dikompilasi meski belum dipakai" (Build #4) | **Salah.** Ada rute + tab (O1). |
| K7 | UX-REVIEW-2 §5: Home "thumbnail tanpa placeholder (UX-13)" | **Salah.** Placeholder ada di semua 9 call site (C2). |
| K8 | LEDGER Task 5A: "detail/player masih PlaceholderScreen" | **Salah sejak lama.** Tidak ada PlaceholderScreen (N1). |

## 4. Klaim GAGAL / masih terbuka (bukan "selesai")

| # | Temuan | Bukti | Tingkat |
|---|---|---|---|
| G1 | **N-02 (sebagian, Critical): tidak ada satu pun UI yang bisa menambah favorit atau membuat playlist.** `addFavorite` hanya definisi di `LibraryRepository.kt:24` — grep pemanggil di `app/src/main` (di luar file itu) = **0**. `createPlaylist`/`addToPlaylist` juga 0 pemanggil UI. Library hanya bisa *menghapus* favorit/playlist, tidak menambah/membuat. | grep `addFavorite` / `createPlaylist` di `app/src/main/java` | Terbukti tidak ada (L1 negatif) |
| G2 | **N-05 (Important): Player tidak menampilkan antrean sama sekali.** `PlayerScreen.kt` tidak punya tampilan daftar antrean; `PlayerUiState` (`PlayerViewModel.kt:30-43`) tidak membawa field antrean/posisi. Antrean ada di lapisan bawah (`PlayerViewModel.next()/previous()`, `playQueue`) tapi buta di UI. | `PlayerScreen.kt` (baca penuh); `PlayerUiState` tanpa field queue/position | Terbukti tidak ada (L1 negatif) |
| G3 | **N-06 (Important): Player tanpa progress/seek bar, tanpa waktu berjalan/sisa.** Tidak ada `Slider`/progress di `PlayerScreen.kt`; `PlayerUiState` tidak membawa `positionMs`/`durationMs` (hanya `duration: String?` sekali tampil). `positionMs` hanya dipakai internal (`PlayerViewModel.kt:684-715`, position watch untuk auto-advance). | `PlayerScreen.kt` (baca penuh); grep `Slider|seekTo` di `ui/player/` = 0 | Terbukti tidak ada (L1 negatif) |
| G4 | **Deep link: tidak ada sama sekali.** Tidak ada `navDeepLink` di `NavGraph.kt` (grep = 0) dan tidak ada intent-filter `VIEW` di `AndroidManifest.xml` (hanya MAIN/LAUNCHER). Tidak ada klaim "selesai" soal deep link yang bisa diverifikasi — ini celah yang belum pernah diklaim selesai. | grep `deepLink|DeepLink` di main = 0; `AndroidManifest.xml` | Terbukti tidak ada (L1 negatif) |
| G5 | **UX-08 (Important): Search tidak mengecek `response.success`.** `SearchViewModel.search()` langsung memakai `topResult`/`results` tanpa cek `success=false` — API error bisa tampil sebagai Empty "Tidak ada hasil". Berbeda dengan `HomeViewModel.kt` yang mengecek. | `SearchViewModel.kt` — grep `success` di file itu = 0 | Terbukti tidak ada (L1 negatif) |
| G6 | **N-04 (Important): baris unduhan menampilkan ID lagu mentah sebagai "judul".** `LibraryScreen.kt:276-283` (`LibraryDownloadRow` menampilkan `download.songId` sebagai teks utama; komentar file sendiri mengakuinya). Model `Download` tidak menyimpan judul/artis. | `LibraryScreen.kt:254-263` (KDoc) + `:276` | Terbukti masih berlaku |
| G7 | **Tema: tidak ada dark theme / skema warna kustom.** `MainActivity` memakai `MaterialTheme { }` default (skema terang bawaan); `res/values/themes.xml:3` parent `android:Theme.Material.Light.NoActionBar`; tidak ada `values-night/`, tidak ada `darkColorScheme`/`lightColorScheme`/`isSystemInDarkTheme` di mana pun (AUDIT-KOTLIN-NAV C9 masih berlaku). Tidak ada klaim "tema gelap selesai" — ini celah, bukan klaim gagal. | `themes.xml`; grep `darkColorScheme|isSystemInDarkTheme|values-night` = 0 | Terbukti tidak ada (L1 negatif) |

## 5. Sebagian terjawab / catatan kecil (masih terbuka)

| # | Temuan | Bukti |
|---|---|---|
| P-A | **N-10: komentar header `NavGraph.kt` kedaluwarsa.** Dua bullet "masih terbuka" sudah tidak benar (K1, K2 di §3) — C10 menambah paragraf baru di bawahnya tanpa menghapus bullet lama. Komentar menyesatkan reviewer berikutnya. Perbaikan: hapus/ perbarui 2 bullet itu (edit komentar saja, tanpa ubah perilaku). | `NavGraph.kt:60-88` |
| P-B | **Moods: tap lagu tanpa antrean.** `MoodsScreen.onItemClick` hanya `(MusicItem) -> Unit` (tanpa daftar antrean) sehingga NavGraph memakai `navigateToItem` — lagu diputar via autoplay songId saja, antrean kosong: tombol Berikutnya/Sebelumnya tidak punya daftar dari Moods. Komentar NavGraph mengakuinya (`:372-378`). Berbeda dengan Home/Search/Album/Playlist/Library yang mengisi antrean. | `NavGraph.kt:362-381`; `MoodsScreen.kt` |
| P-C | **N-07 (Minor): tombol "Lirik" selalu tampil**, juga untuk lagu yang liriknya tidak ada. `PlayerScreen.kt` menampilkan tombol Lirik tanpa syarat. | `PlayerScreen.kt:169-171` |
| P-D | **UX-14: Player loading hanya teks "Memuat…" tanpa spinner; error teks saja tanpa tombol retry.** | `PlayerScreen.kt:60-77` |
| P-E | **UX-15: Search tanpa imeAction/clear/riwayat.** `OutlinedTextField` tanpa `keyboardOptions`/`trailingIcon`. | `SearchScreen.kt:64-73` (grep `imeAction|trailingIcon` = 0) |
| P-F | **U3: pesan error membocorkan `e.message` mentah** di Library (`LibraryViewModel.kt`: "Gagal memuat library: ${e.message}", "Gagal menghapus favorit: …", "Gagal menghapus playlist: …") dan Moods (`MoodsViewModel.kt:85-101`). | grep `e.message` di `ui/library/` + `ui/detail/MoodsViewModel.kt` |
| P-G | **N-09 (Minor): antrean Search bisa berisi lagu yang sama dua kali** bila API menduplikasi `topResult` di `results` (`SearchScreen.kt:148` `listOfNotNull(topResult) + results` tanpa dedupe). Apakah API benar menduplikasi belum dibuktikan — pertahanan satu baris tetap disarankan. | `SearchScreen.kt:148` |
| P-H | **N-08 (Minor): fallback MiniPlayer saat MediaController belum terhubung memutar ulang dari awal** (`MainActivity.kt` — `playerRepository.play(songId)`). Perilaku lama, masih ada. | `MainActivity.kt` (jalur fallback MiniPlayer) |
| P-I | **DETAIL B3: `MoodsViewModel.retry()` berpacu** — `loadMoods()` lalu `selectMood(selected)` masing-masing `scope.launch` tanpa menunggu (`MoodsViewModel.kt:95-101`). | `MoodsViewModel.kt:95-101` |
| P-J | **DETAIL C1: dua definisi `smallThumbnail()`** — `MusicItem.smallThumbnail()` (`MusicRepository.kt:204`) dan `List<Thumbnail>.smallThumbnail()` (`ArtistScreen.kt:43`), logika duplikat. Fungsional sama; utang kerapian. | grep `fun .*smallThumbnail` |
| P-K | **UX-09 sisa: `onShowLyrics` masih punya default `{}`** di signature `PlayerScreen` — pemanggil lain yang lupa memasoknya tetap diam saat runtime. NavGraph memasoknya; tidak ada pemanggil lain saat ini. | `PlayerScreen.kt:41` |
| P-L | **DETAIL B6 (sebagian): antrean sekali-pakai hilang bila player dibuka via MiniPlayer/back-stack.** `PendingQueueState.take()` mengosongkan setelah satu ambil; MiniPlayer bernavigasi tanpa menyentuh `pendingQueue`. | `NavGraph.kt:146-168`; `MainActivity.kt` MiniPlayer `onClick` |
| P-M | **Judul "Library" + tab "Library" masih bahasa Inggris** (U3: status serapan "Library" belum diputuskan). | `LibraryScreen.kt:67`; `MainActivity.kt` BottomNavBar |

## 6. Bug nyata yang ditemukan — tidak ada yang perlu diperbaiki oleh saya

Selama verifikasi saya sempat mengira dua bug ada (`Routes.MOODS` tidak ada →
`RoutesTest.rute moods terdaftar` gagal kompilasi; `Routes.player()` tidak meng-encode
songId → tes `rute player meng-encode songId yang mengandung slash` gagal). Keduanya
**bukan bug**: pembacaan awal saya menangkap tree sebelum komit C10 (`1c82355`) mendarat;
pada HEAD `a9f0cae` keduanya sudah benar (`NavGraph.kt:95,114-119`). Karena itu saya
**tidak mengubah kode produksi** dan **tidak membuat komit perbaikan** — sesuai mandat
("JANGAN ubah kode produksi kecuali menemukan bug nyata").

Satu-satunya perbaikan yang layak dilakukan adalah **P-A** (perbarui 2 bullet komentar
kedaluwarsa di header `NavGraph.kt`) — itu edit komentar, bukan perilaku; saya
**tidak** melakukannya sendiri karena mandat saya hanya verifikasi + file laporan
(mengubah file produksi bersamaan dengan 50 agent lain berisiko konflik); diserahkan
ke koordinator/worker perbaikan.

## 7. Yang masih butuh CI / perangkat

1. **CI run #15 (berjalan):** satu-satunya pembuktian kompilasi Kotlin + eksekusi 207 tes UI
   pada HEAD ini — termasuk C5 (tombol Unduh), C8 (LocalPlaylist), C10 (MOODS + encode),
   dan perbaikan 13 tes (F1–F4). Bila run #15 hijau, klaim L1 di §2 naik ke L2/L3.
2. **APK dari CI run #15 + perangkat:** (a) gambar remote benar tampil (C1–C4 — fetcher
   Coil benar terpakai, bukan sekadar dependensi ada); (b) tidak crash saat buka
   (JNA 5.17.0@aar — `app/build.gradle.kts:173` — + mode terdegradasi `createSharedCore()`
   catch `Throwable` di `MusicTodayApp.kt:131-141,175-186`); (c) ikon launcher tampil;
   (d) Moods bisa dibuka dari tab Mood; (e) tap playlist Library → detail lokal;
   (f) tombol Unduh memicu WorkManager; (g) tema terang tampil benar (dark mode tidak
   didukung — lihat G7).
3. **Pengujian manual (belum pernah):** filter Search albums/artists/playlists (S1);
   apakah API menduplikasi `topResult` (P-G); perilaku N-08/P-L di perangkat.

## 8. Metode

- Membaca penuh (bukan grep saja): `NavGraph.kt`, `MainActivity.kt`, `HomeScreen.kt`,
  `HomeViewModel.kt`, `SearchScreen.kt`, `SearchViewModel.kt`, `LibraryScreen.kt`,
  `LibraryViewModel.kt`, `PlayerScreen.kt`, `LyricsScreen.kt`, `MiniPlayer.kt`,
  `ArtistScreen.kt` (bagian kunci), `AlbumScreen.kt`/`PlaylistScreen.kt` (bagian kunci),
  `MoodsScreen.kt` (bagian kunci), `LocalPlaylistScreen.kt`/`LocalPlaylistViewModel.kt`
  (bagian kunci), `AndroidManifest.xml`, `themes.xml`, `app/build.gradle.kts` (bagian Coil/JNA).
- Pencarian pemanggil (`rg`) untuk: `DownloadWorker.enqueue`, `addFavorite`,
  `createPlaylist`, `MoodsScreen`/`MoodsViewModel`, `Routes.MOODS`, `deepLink`,
  `ImageLoader`, `AsyncImage`, `placeholder`/`error`, `success` di SearchViewModel,
  `imeAction`, `Slider`/`seekTo`, `darkColorScheme`.
- Hitung `@Test` per file tes UI (207 total) dan `@Test` per file Rust via `cargo test`
  (142/0/20 di working tree — lihat peringatan di atas).
- `git log`/`git merge-base` untuk memastikan komit `e819a4b`/`d55c116`/`1c82355`/`91eabb0`
  ada di HEAD; `git status` untuk memisahkan perubahan saya dari perubahan worker lain.
- **Tidak** menjalankan Gradle (rusak di VM ini; CI run #15 sedang jalan dan dilarang disentuh).
- **Tidak** membuka browser / membaca log CI (di luar mandat worker ini).
