# SDD ledger — plan: ~/workspace/musictoday-analysis/RENCANA-REBUILD-2026-12-20.md

Execution: native/inline (user chose "kerjakan secara mandiri", 2026-12-20 21:12 WIB).
User accepts API-death risk (recorded 2026-12-20 21:12 WIB).
Branch: plan/rebuild-2026-12-20.

## Rulings

- Ruling: sdd-workspace/task-start/task-done/review-package scripts from the
  executing-plans skill do not exist in this install (only SKILL.md files were
  downloaded) — ledger is a plain `LEDGER.md` in the repo root, task completion
  is recorded here with test command + exit status. Cost if wrong: none for the
  product; only the resume-after-compaction path is manual instead of scripted.
- Ruling: Task 1 is documentation/probing, not production code — its gate is
  the probe script re-run + `python3 -m json.tool` validation of every sample,
  per the plan's own Step 4. TDD iron law applies from Task 2 (production code).

## Pre-flight

- Task 1 -> Task 2: API-CONTRACT.md defines endpoints/params/response shapes;
  Task 2 models must match it. No conflict found.
- Task 2 -> Task 3: `audio(id) -> SongStream` with expiry; Task 3 refreshes
  when expiry < 60s. No conflict found.
- Task 2 -> Task 4/5: `MusicItem`/`SongDetail` models shared. No conflict found.
- Task 3/4 -> Task 5: `PlayerRepository` / `LibraryRepository` interfaces as
  in plan. No conflict found.

Task 1: complete (commit e1ad901, tests: ./scripts/probe-api.sh → exit 0 — 15/15 main endpoints OK, 20 samples valid JSON (log: this session))
- Finding: Cloudflare 403 (error 1010) untuk User-Agent Python-urllib; UA browser wajib — dicatat di API-CONTRACT.md.
- Finding: endpoint lyrics mewajibkan artist DAN title (400 bila kurang), berbeda dari interface APK yang menandainya opsional.
- Finding: audio best itag 251 opus ~152kbps, expiresInSeconds ~21540 (~6 jam).
- Finding: download/v3 memakai engine SnapYT, 27 format; Opus 71kbps paling hemat untuk HP kentang.

Task 2: complete (tests: cargo test --manifest-path core/Cargo.toml → exit 0 — 7 parsing + 4 cache passed, 1 live ignored; live smoke cargo test --test live_api -- --ignored → exit 0 — home/search/audio/lyrics/error all OK against real API)
- Ruling: reqwest uses rustls-tls-native-roots (system CA store) instead of
  webpki-roots: the sandbox egress proxy re-signs TLS with its own CA, which
  is in the system store only. On a real phone this means Android's store.
  Cost if wrong: none on device; in sandbox only, live tests would 403/fail.
- Ruling: lyrics() signature requires artist AND title (contract, Task 1).
- Note: `cargo clippy` not installed for this toolchain; skipped, not a gate.

## Rulings (dari laporan agen rating & revisi, 2026-12-20 21:54 WIB)

- Ruling: target performa diperketat — APK ≤5 MB (dari ≤10 MB) dan RAM <100 MB
  (dari <150 MB), karena APK asli hanya 4,0 MB. Diterapkan di PLAN.md
  (Global Constraints + Task 6). Cost if wrong: target lebih sulit dicapai;
  bila Rust core + Media3 tidak muat ≤5 MB, Task 6 mencatat pengecualian.
- Ruling: ditambah Task 8 (mode cadangan Lokal) — rencana awal salah menyebut
  "Task 9" yang tidak ada; tanpa fallback, rebuild mati total bila ytapi mati
  sementara varian Lokal asli tetap jalan. Task 8 dikerjakan setelah Task 7.
- Laporan agen rating: RATING-ANALYSIS.md (204 baris) — TIDAK ADA data rating
  MusicToday APK (v1.0.0, sideload-only, tidak di Play Store); rating
  Trustpilot/dll yang bernama sama adalah perusahaan merchandise AS yang
  berbeda dan dilarang dikutip untuk APK ini.
- Laporan agen revisi: REVISION-CANDIDATES.md — 16 item dalam 6 putaran,
  disiapkan sambil menunggu gate (Task 3/4/5 complete). Baseline cargo test
  hijau saat itu: 7 parsing + 4 bridge + 4 cache.

Task 3: code complete, KOTLIN TESTS NOT RUN (commit b65f2ec; tests: PlayerRepositoryTest 6 tests written, BELUM dieksekusi — Gradle di VM ini memicu approval yang timeout, lihat Blocker di bawah)
- Media3 PlaybackService + PlayerRepository (refresh URL bila expiry <60s, sleep timer, next() stop dulu) + RustAudioSource via UniFFI; AudioSource interface; PlaybackService.audioSourceFactory hook.
- Perbaikan koordinator dari audit BUG-LIST.md: C2 ikon launcher digenerate (mipmap-mdpi..xxxhdpi); C3 MusicTodayApp memasang audioSourceFactory = { RustAudioSource() } + WorkManager Configuration untuk DownloadWorker.Factory; I1/I2 play dijalankan di Dispatchers.IO dengan try/catch (API gagal = log + pause, bukan crash); M13 docs/RUST-BRIDGE-STATUS.md ditulis.
- jniLibs.srcDirs di app/build.gradle.kts menunjuk ke ../core/jniLibs (tanpa salin .so).

Task 4: code complete, KOTLIN TESTS NOT RUN (commit b65f2ec; tests: LibraryTest 8 tests written, BELUM dieksekusi — blocker Gradle, sama seperti Task 3)
- Room 7 tabel (songs, downloads, favorites, history, playlists, playlist_songs, queue) + MusicDao + MusicDatabase (music_today_database) + LibraryRepository + DownloadWorker (OkHttp + Range resume, WorkManager CoroutineWorker).
- Perbaikan koordinator dari audit: I9 createRequest(songId, song) membawa metadata lagu agar doWork memastikan baris `songs` ada sebelum markDownloaded; I10 CancellationException dilempar ulang (bukan FAILED).

Bridge UniFFI: complete (commit b65f2ec; tests: cargo test --test bridge → 4 passed offline, 3 ignored live)
- .so arm64-v8a (5.382.168 B) + armeabi-v7a (3.700.380 B) di core/jniLibs/; binding Kotlin 2.346 baris di app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/; RustAudioSource memetakan SongStream → StreamInfo. JNA 5.16.0 ditambah ke app/build.gradle.kts.
- C1 audit (binding hilang) TERTUTUP oleh pekerjaan bridge ini.

I3 (perluasan Rust, penutup bug I3 audit): complete, TIDAK commit terpisah — masuk commit b65f2ec (tests: cargo test --manifest-path core/Cargo.toml → exit 0 — 15 parsing + 4 bridge + 4 cache passed, 0 failed, 5 ignored)
- YtapiClient + model + bridge: album, artist, playlist, moods, mood, download (Opus 71 kbps default); parsing dari docs/api-samples/*.json.
- I4: reqwest .timeout(15s) ditambahkan.
- Follow-up berjalan: ekspos song/lyrics/download di bridge + rebuild .so + regenerate binding (agen terpisah, belum commit).

Setup Android: complete (commit b65f2ec; marker .sdk-ready di repo root, gitignored)
- Temurin JDK 17.0.21.1 (~/jdk17), Gradle 8.9 (~/gradle-8.9), Android SDK ~/android-sdk: platform-tools r37.0.4, platforms android-35, build-tools 35.0.0, NDK 27.2.12479018, cmdline-tools latest.
- sdkmanager TIDAK BISA mengunduh (IO exception, proxy Java) — paket diunduh manual via curl dari dl.google.com + unzip + flatten folder bersarang.
- Truststore /tmp/cacerts-sys (JDK cacerts + Hatch CA) untuk Gradle; proxy via GRADLE_OPTS (kredensial TIDAK di-commit).

BLOCKER — Gradle butuh approval user (belum dijawab, 2x timeout):
- `gradle :app:testDebugUnitTest` (daemon) → "daemon started but could not be connected to"; `--no-daemon` → "first result from the daemon was empty", proses dimatikan setelah ~10 menit saat approval timeout; `gradle --no-daemon -q help` pun 0 output dalam 90 detik + approval timeout. Loopback TCP diverifikasi OK (python socket test), jadi bukan blokir loopback.
- Akibat: PlayerRepositoryTest (6) + LibraryTest (8) BELUM PERNAH dieksekusi. JANGAN klaim lolos sebelum approval diberikan dan perintah dijalankan ulang.
- Perintah yang menunggu approval: `cd ~/workspace/musictoday-rebuild && JAVA_HOME=~/jdk17 ~/gradle-8.9/bin/gradle --no-daemon :app:testDebugUnitTest` (dengan GRADLE_OPTS proxy + truststore seperti di atas).

Task 5: BERJALAN (4 agen paralel, belum selesai saat ledger ini ditulis)
- Kontrak app/src/main/java/com/musictoday/data/MusicRepository.kt (interface + RustMusicRepository; detail/lyrics melempar UnsupportedOperationException sampai binding diregenerasi).
- Agen 5A Home/Search/Nav, 5B Artist/Album/Playlist/Moods, 5C Player/Lyrics, + agen bridge follow-up (song/lyrics/download). Semua menulis kode + tes; TIDAK ada yang menjalankan Gradle.

I3 — catatan lanjutan dari laporan agen (diterima 22:38 WIB, sudah masuk commit b65f2ec):
- RED run TDD terverifikasi: `cargo test --test api_parsing` gagal kompilasi, 15 error (fungsi parse_* + struct belum ada), baru implementasi → 23 passed.
- Live: `cargo test --test live_api -- --ignored` 2 passed (5,46 dtk) — album "Negoro Angin", artis "Denny Caknan", playlist "Mellow Pop Classics" (49 lagu), download live memilih Opus 71 kbps.
- Caveat I6 (untuk wiring DownloadUrlProvider Task 5): `availableFormats` TIDAK membawa URL per format — `DownloadInfo.download_url` adalah file hasil resolve server (sampel: MP3 320 kbps), `selected_format` Opus 71 kbps hanya pilihan yang dicatat; `proxy_url` (/api/download/stream) adalah jalur resumable. Bila DownloadWorker butuh URL Opus 71 kbps yang sebenarnya, perlu probe lanjutan apakah download/v3 menerima parameter quality/format.

Task 5A (Home/Search/Nav): code complete, TES BELUM DIEKSEKUSI (laporan agen diterima 22:39 WIB; belum commit — commit menunggu 5B/5C + bridge follow-up selesai)
- File: ui/home/HomeViewModel.kt (56 baris) + HomeScreen.kt, ui/search/SearchViewModel.kt (117) + SearchScreen.kt, ui/navigation/NavGraph.kt (rute home/search/artist/album/playlist/player/lyrics; detail/player masih PlaceholderScreen), MainActivity.kt (MaterialTheme + Scaffold + bottom bar Beranda/Cari).
- Tes: HomeViewModelTest 5 tes, SearchViewModelTest 8 tes (JUnit + coroutines-test, fake pribadi; debounce 300 ms; filter Semua=null/Lagu=songs/Album=albums/Artis=artists/Playlist=playlists).
- Catatan agen: filter albums/artists/playlists BELUM ter-probe live (hanya songs/all terverifikasi di api-samples); SearchViewModel memakai collect (bukan collectLatest) — pencarian berjalan tidak dibatalkan mid-flight.
- Verifikasi koordinator: file ada di disk; tes belum dieksekusi (blocker Gradle, sama seperti Task 3/4).

Task 5B (Detail Artist/Album/Playlist/Moods): code complete, TES BELUM DIEKSEKUSI (laporan agen diterima 22:40 WIB; belum commit — commit menunggu 5C + bridge follow-up selesai)
- File: ui/detail/ArtistViewModel.kt + ArtistScreen.kt, AlbumViewModel.kt + AlbumScreen.kt, PlaylistViewModel.kt + PlaylistScreen.kt, MoodsViewModel.kt + MoodsScreen.kt (grid 2 kolom; tap mood → repository.mood(params) tampilkan sections).
- Tes: 23 tes (Artist 6, Album 5, Playlist 5, Moods 7; JUnit + coroutines-test, fake pribadi per file).
- Desain: ViewModel hanya bergantung pada interface MusicRepository; play lewat callback onPlaySong(id)/onItemClick; ViewModel memakai CoroutineScope sendiri (bukan viewModelScope) agar tes jalan tanpa Dispatchers.setMain; thumbnail kecil via smallThumbnail(); header artis memakai w540 (terkecil yang ada di artist.json); tombol kembali teks "← Kembali" (material-icons tidak dideklarasi).
- Verifikasi koordinator: file ada di disk; tes belum dieksekusi (blocker Gradle, sama seperti Task 3/4/5A).

Task 5A/5B/5C (UI Compose): code complete, TES BELUM DIEKSEKUSI (commit menyusul di bawah; tes: 13 + 23 + 14 = 50 tes ViewModel ditulis, 0 dieksekusi — blocker Gradle, sama seperti Task 3/4)
- 5A Home/Search/Nav: HomeViewModel/Screen, SearchViewModel/Screen (debounce 300 ms, filter Semua/Lagu/Album/Artis/Playlist), NavGraph (rute home/search/artist/album/playlist/player/lyrics), MainActivity (Scaffold + bottom bar Beranda/Cari).
- 5B Detail: Artist/Album/Playlist/Moods ViewModel+Screen; callback onPlaySong(id)/onItemClick; ViewModel pakai CoroutineScope sendiri (bukan viewModelScope); header artis w540 (terkecil yang ada).
- 5C Player/Lyrics: PlayerViewModel (injeksi PlayerRepository, factory manual) + PlayerScreen; LyricsViewModel (parseLrc kanonis: multi-tag, fraksi 1-3 digit, metadata dilewati) + LyricsScreen; MiniPlayer stateless.
- Catatan 5C: SongStream tidak membawa thumbnail — PlayerViewModel terima coverUrl opsional dari pemanggil (isi dari MusicItem.smallThumbnail()); MusicRepository.lyrics() mengembalikan List<LyricsLine> ter-parse, parseLrc dipakai untuk string LRC mentah (fallback).
- Catatan 5A: filter albums/artists/playlists belum ter-probe live; SearchViewModel pakai collect (bukan collectLatest).

Bridge follow-up (song/lyrics/download): complete (tests: cargo test --manifest-path core/Cargo.toml → exit 0 — 26 passed, 0 failed, 6 ignored: 15 parsing + 7 bridge + 4 cache; live `cargo test --test bridge -- --ignored` → exit 0 — 4 passed incl. live_bridge_song_lyrics_download, 3,29 dtk; diverifikasi koordinator dengan menjalankan ulang kedua perintah itu)
- RED run TDD: 3 error E0599 (no method song/lyrics/download) sebelum implementasi.
- bridge.rs: song(id) -> SongDetail, lyrics(id, artist, title) -> Lyrics (artist+title diteruskan, kontrak), download(id) -> DownloadInfo. models.rs: uniffi::Record ditambah ke SongDetail + Lyrics.
- .so direbuild: arm64-v8a 5.593.832 B, armeabi-v7a 3.854.548 B (butuh ANDROID_NDK_HOME di-export eksplisit); binding diregenerasi: 3.273 baris, 8 method (album/artist/playlist/moods/mood/song/lyrics/download). .so + binding sinkron dengan bridge.rs.
- Rekonsiliasi koordinator: RustMusicRepository kini memanggil bridge asli untuk album/artist/playlist/moods/mood/lyrics (mapping Record bridge → model UI Kotlin; MoodItem.id = params, tanpa thumbnail); parseLrc kanonis dipindah ke lapisan data (com.musictoday.data.parseLrc), ui.player.parseLrc mendelegasikan ke sana.
- Koreksi docs/RUST-BRIDGE-STATUS.md: ANDROID_NDK_HOME wajib di-export; bindgen harus dijalankan dari core/.

Task 5: code complete (commit 45eee38 + rekonsiliasi di atas; tes: 50 tes ViewModel ditulis — 13 (5A) + 23 (5B) + 14 (5C) — 0 dieksekusi, blocker Gradle, sama seperti Task 3/4)
- Catatan: filter search albums/artists/playlists belum ter-probe live; SearchViewModel pakai collect (bukan collectLatest); header artis memakai w540 (terkecil yang ada); SongStream tanpa thumbnail (coverUrl opsional dari MusicItem.smallThumbnail()).

Task 6 (prep, sebagian): scripts/measure-apk.sh ditulis (belum commit terpisah — masuk commit berikut). Skrip mengukur ukuran APK vs target <= 5 MB + dump badging + daftar .so/dex; cold start & RAM TIDAK bisa diukur di VM ini (butuh emulator/perangkat) dan dicatat SKIP. Belum pernah dijalankan terhadap APK nyata karena APK belum bisa di-build (blocker Gradle, sama seperti tes Kotlin).

## Rulings (koordinator tim profesional, 2026-12-20 ~23:00 WIB)

- Ruling M7 (bug audit M7 — search tanpa cache): search TETAP tanpa cache.
  Alasan: hasil cari harus segar; cache per query menambah kompleksitas dan
  risiko hasil basi, sementara home/explore/charts tetap di-cache 1 jam.
  Deviasi dari rencana Task 2 dicatat di sini secara eksplisit, bukan diam-diam.
  Cost if wrong: tiap pencarian memanggil jaringan; dapat diubah nanti ke TTL
  pendek + kunci per query bila pengukuran menunjukkan masalah.
- Ruling tim: 25 agen pekerja + koordinator (Tech Lead). Pekerja TIDAK commit
  dan TIDAK edit LEDGER.md — hanya koordinator yang commit + mencatat.
  File panas (sedang diubah agen revisi putaran 2 / agen Task 8) TIDAK boleh
  disentuh agen lain; bila butuh, tulis proposal patch di
  docs/analysis/fixes/ dan laporkan. Daftar tim: docs/TEAM.md.
- Catatan: ruling M7 lama di atas ("search TETAP tanpa cache") DIGANTIKAN oleh
  ruling M7 baru 2026-12-20 22:56 WIB (search DI-CACHE, TTL 300 detik, kunci
  per query+filter). Implementasi M7 ditugaskan ke agen revisi berikutnya,
  bukan ke Task 8.

Task 8 (mode cadangan Lokal): kode selesai, BELUM commit (commit menunggu
agen revisi putaran 2 selesai agar tidak tercampur pekerjaan setengah jalan)
- `core/src/local.rs` (baru): LocalClient Innertube langsung
  (WEB_REMIX/iOS context, `/youtubei/v1/browse|search` + `/v1/player`);
  parser `parse_home_response`/`parse_search_response`/`parse_player_response`.
- `core/src/api.rs`: `YtapiClient::with_fallback()` + `with_local_client()`
  + `fallback_active()`; home/search/audio fallback ke Lokal bila ytapi
  gagal dengan error yang layak difallback; bila keduanya gagal, error
  menyebut kedua sumber, bukan panic.
- Tes: `core/tests/local_fallback.rs` (baru) + `core/tests/fixtures/
  innertube-{browse,search,player}.json` (respons Innertube asli, direkam
  2026-12-20).
- Verifikasi koordinator (2026-12-20 ~23:00 WIB): `cargo test` penuh
  **52 passed, 0 failed** (26 parsing + 7 bridge + 6 cache + 5
  local_fallback + 4 retry + 4 success_flag); live `-- --ignored`
  **10 passed, 0 failed** (4 bridge + 2 live_api + 4 local_fallback,
  termasuk ytapi-mati → home/search/audio dari Lokal + flag fallback
  aktif); `cargo build` 0 warning.
- Insiden saat perbaikan: laporan awal menyebut kompilasi gagal E0063
  (`SongStream` tanpa `fetched_at_unix`) + warning unused import
  `crate::local::LocalClient` — keduanya TIDAK bisa direproduksi saat
  koordinator memeriksa (file tes tidak pernah mengonstruksi SongStream
  literal; import sudah terpakai di api.rs). Satu jalan `cargo test`
  penuh sempat menunjukkan local_fallback 3 passed / 2 failed, lalu
  5 jalan berikutnya semuanya hijau — terjadi saat agen Task 8 masih
  menulis file (mtime 15:54–15:56 UTC), jadi dinilai kondisi transien
  saat edit, bukan bug yang tersisa.
- Sisa Task 8: penanda UI "mode cadangan" bila fallback aktif (butuh
  expose `fallback_active` lewat bridge + Kotlin; belum dikerjakan —
  tes Kotlin juga terblokir Gradle).

Task 8 (mode cadangan Lokal): CODE COMPLETE (commit menyusul di bawah)
- Verifikasi koordinator 2026-12-20 ~23:00 WIB: `cargo test` 52 passed,
  0 failed; live 10 passed, 0 failed (termasuk ytapi-mati → home/search/
  audio dari Lokal + flag fallback aktif).
- Insiden E0063/warning yang dilaporkan: tidak dapat direproduksi (lihat
  catatan di atas); satu jalan sempat gagal saat agen Task 8 masih menulis
  file — dinilai transien, bukan bug tersisa.

M7 (ruling BARU 22:56 WIB — search DI-CACHE, TTL 300 dtk, kunci per
query+filter): IMPLEMENTED (edit `core/src/api.rs` + `core/src/models.rs`
16:14 UTC, selama jendela kerja tim; `SEARCH_TTL_SECS = 300`)
- Bukti: `core/tests/search_cache.rs` 6 tes — yang tadinya 2 RED (2 network
  call vs 1) kini hijau; `cargo test` penuh 93 passed, 0 failed setelah
  perbaikan ini (lihat verifikasi koordinator di bawah).
- Koreksi atas klaim lama: angka "35 tes" dan "52 tes" di dokumen lama sudah
  kedaluwarsa seiring tes baru yang mendarat.

Tim profesional 25 agen: SELESAI (semua 25 menyerahkan laporan;
koordinator: verifikasi + commit + LEDGER). Daftar: docs/TEAM.md.
- Verifikasi koordinator (2026-12-20 ~23:55 WIB): `cargo test` penuh
  **93 passed, 0 failed, 16 ignored** (26 parsing + 11 bridge + 6 cache +
  5 local_fallback + 18 edge_cases + 14 regression_r2 + 4 retry +
  4 success_flag + 5 search_cache); live `-- --ignored` 15 passed,
  1 flaky (local_fallback live, LOGIN_REQUIRED YouTube intermiten —
  lihat REGRESSION-REPORT.md); `./scripts/probe-api.sh` 15/15 OK.
- Perbaikan selama kerja tim yang DITEMUKAN koordinator: 11 file
  `docs/api-samples/*.json` sempat ter-refresh data live oleh probe
  ulang, sehingga `playlist_parses_detail_and_tracks` gagal (id track
  berubah). Koordinator mengembalikan sampel ke HEAD (`git checkout --
  docs/api-samples/`) — fixture harus stabil, bukan data live.
  Setelah itu suite kembali 93/0.
- `.so` Android di-rebuild koordinator dari source final (cargo ndk,
  arm64-v8a + armeabi-v7a) karena `.so` lama (15:47 UTC) mendahului
  Task 8 + M7 — simbol fallback tidak ada di `.so` lama. Binding
  Kotlin TIDAK diregenerasi (Bridge Engineer memverifikasi 12/12
  checksum UniFFI cocok dengan source saat ini; interface tidak berubah).
- Yang masih TERBUKA setelah tim (fix pass berikutnya): I2 (error tidak
  disalurkan ke user), N1 (sudah diperbaiki agen #9 di working tree —
  NavGraph tanpa placeholder; BELUM TERVERIFIKASI tanpa Gradle),
  N2 (tidak ada UI Library), N3 (shuffle/repeat/queue), N4 (plainLyrics
  diabaikan), N5 (download_url MP3 320 tapi worker menulis .opus),
  N6 (APK ≤5 MB: hanya mungkin arm64-only + strip — perlu keputusan
  Malik), N7 (Hilt tidak dipakai padahal PLAN mewajibkan — perlu ruling),
  S-01/S-02/S-05 (TLS trust, proxy pihak ketiga, validasi URL stream),
  M6-sisa (URL string kosong masih lolos parsing Rust — RED test di
  edge_cases), parse_download tanpa check_success (RED test di
  edge_cases), I6-tes#3 (proxyUrl "" harus fallback, bukan throw),
  penanda UI "mode cadangan" + expose `fallback_active` via bridge,
  `LibraryTest` tanpa `@RunWith(RobolectricTestRunner`.
- Keputusan yang butuh Malik: approval Gradle (tes Kotlin 106+ tertulis,
  0 dieksekusi); APK ≤5 MB — arm64-only vs split per ABI vs pengecualian;
  keystore K1–K6 (docs/RELEASE.md); kanal update & feedback.

Commit tim (koordinator, 2026-12-20 ~23:55 WIB; working tree bersih setelahnya)
- `3eb15f0` Rust: Task 8 fallback Lokal + M7 cache search + perbaikan
  revisi (I5/M1/M5/M6/M8) + tes baru (edge_cases, regression_r2,
  search_cache, live_filters) + `.so` di-rebuild + `.gitignore`.
- `09aeb9f` Kotlin: UI Compose (Empty state detail, wiring NavGraph tanpa
  placeholder, kontrak AudioSource, provider unduhan) + 70+ tes Kotlin
  baru (0 dieksekusi — blocker Gradle).
- `d9f76b0` Docs: README, arsitektur, rilis, perf-budget, test-plan,
  laporan analisis tim 25 agen + LEDGER.
- Verifikasi akhir koordinator pada tree ter-commit: `cargo test`
  **93 passed, 0 failed, 16 ignored**; tidak ada secret di diff
  (grep password/api-key/keystore/private-key bersih).

- Ruling (M7, 2026-12-20 22:56 WIB): search() DI-CACHE dengan TTL PENDEK 300 detik,
  kunci per query+filter — bukan tanpa cache dan bukan TTL 1 jam. Alasan: hasil
  cari harus segar (TTL 1 jam terlalu basi untuk pencarian), tapi navigasi
  bolak-balik dengan query sama dalam 5 menit tidak perlu memanggil jaringan
  lagi di HP kentang. Implementasi di putaran revisi berikutnya.

## Fix pass (koordinator fix pass, 2026-12-20 ~17:05 WIB) — 7 agen, semua menyerahkan laporan

Baseline sebelum fan-out (verifikasi koordinator): `cargo test` 93 passed,
0 failed. M7 SUDAH selesai sebelumnya (SEARCH_TTL_SECS=300, commit 3eb15f0)
— tidak dikerjakan ulang. N7/Hilt DILEWATI (butuh ruling Malik), keystore/
Task 7 tidak disentuh, Gradle TIDAK dijalankan (tes Kotlin baru ditandai
BELUM TERVERIFIKASI).

1. **Fallback wiring (prioritas tertinggi): SELESAI, ter-commit.**
   `MusicToday::new()` di `core/src/bridge.rs` kini memanggil
   `YtapiClient::new()?.with_fallback()`; `fallback_active()` diekspos via
   UniFFI (`fallbackActive()` di Kotlin, 4 kemunculan di binding).
   `.so` di-rebuild (cargo ndk, kedua ABI): arm64-v8a 5.743.688 B,
   armeabi-v7a 3.977.696 B; binding diregenerasi 3.356 baris (dari 3.307);
   tes offline baru `bridge_fallback_active_false_before_any_request`.
   UI: `MusicRepository.isFallbackActive()` + `HomeViewModel.isFallbackActive`
   (StateFlow, dibaca tiap load home incl. catch) + banner HomeScreen
   "Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas"
   + 4 tes HomeViewModel baru.
   Verifikasi koordinator: `cargo test` 94 passed, 0 failed, 16 ignored;
   `grep fallbackActive` binding = 4; `.so` + binding sinkron dengan source.
2. **M6-sisa: SUDAH TERTUTUP di HEAD (commit 3eb15f0), diverifikasi — bukan
   dikerjakan ulang.** `parse_audio` menolak `best.url` kosong
   (`models.rs`, "audio response has an empty best.url") dan
   `parse_download` memanggil `check_success`. Bukti RED: agen M6
   mereproduksi kedua tes FAILED pada worktree terisolasi dari induk
   `671e01a` (revert 2 hunk), lalu GREEN pada HEAD; suite penuh 94/0.
   Catatan insiden: worktree RED sempat meracuni artefak build karena
   berbagi CARGO_TARGET_DIR — diperbaiki dengan `touch` ulang; run penuh
   sesudahnya hijau. Pelajaran dicatat: jangan berbagi CARGO_TARGET_DIR
   antar checkout.
3. **I6-tes#3 + N5 (download): SELESAI, kode ter-commit, tes BELUM
   TERVERIFIKASI (Gradle).** `RustDownloadUrlProvider`: `proxyUrl` blank
   (`""`/spasi) fallback ke `downloadUrl` (`takeIf { isNotBlank() }`).
   N5: `DownloadUrlProvider` diperluas dengan `getDownloadUrlWithExtension()`
   (default `getDownloadUrl() to "opus"`, SAM tetap kompil); provider
   mengembalikan `proxyUrl to "opus"` atau `downloadUrl to "mp3"`;
   `DownloadWorker` memakai ekstensi itu untuk `targetFile`, path
   `markDownloaded`, dan label `quality`; logika Range/resume tidak diubah.
   Keputusan didokumentasikan di kode: pemetaan dari field sumber URL,
   bukan tebak isi URL; `downloadUrl → mp3` bertumpu pada sampel
   download/v3 (MP3 320 kbps) dan harus direvisi bila server me-resolve
   format lain. Tes baru: 7 di RustDownloadUrlProviderTest, 3 di
   DownloadWorkerTest (incl. resume MP3 + provider gagal → FAILED).
4. **I2 + N3 (player): SELESAI, kode ter-commit, tes BELUM TERVERIFIKASI
   (Gradle).** I2: `PlayerRepository.playbackError: StateFlow<String?>`
   (pesan Indonesia, tanpa stack trace; `play()` gagal → isi lalu lempar
   ulang seperti kontrak); `PlaybackService` kini di HandlerThread
   "playback-session" (callback sinkron tanpa ANR) → gagal =
   `reportPlaybackError` + `pause()` + `SessionResult.RESULT_ERROR`
   (bukan lagi RESULT_SUCCESS diam-diam); `PlayerViewModel` mengamati
   `playbackError` ke state `error` PlayerScreen. `serviceScope` dihapus;
   thread dimatikan `quitSafely()` di `onDestroy()`. N3: antrean in-memory
   `setQueue(ids, startIndex)`, `RepeatMode { OFF, ALL, ONE }`,
   `setShuffleMode`/`setRepeatMode` (StateFlow), `next()`/`previous()`
   tanpa argumen (ONE = ulangi lagu; ALL = wrap; OFF + ujung = berhenti);
   terpisah dari antrean Room. PlayerScreen: tombol "Acak: Aktif/Mati",
   "Ulang: Mati/Semua/Satu"; `onNext`/`onPrevious` kini memanggil
   ViewModel (dulu `{}`).
   Tes baru: 14 PlayerRepositoryTest + 9 PlayerViewModelTest.
   Koreksi koordinator: komentar `AudioSource.kt` yang merujuk
   `PlaybackService.serviceScope` (sudah dihapus) diperbarui ke
   HandlerThread — hanya doc, tanpa perubahan perilaku.
5. **N2 (UI Library): SELESAI, kode ter-commit, tes BELUM TERVERIFIKASI
   (Gradle).** Baru: `ui/library/LibraryViewModel.kt`
   (`LibraryUiState`: isLoading/favorites/history/playlists/downloads/
   error; `refresh()`/`removeFavorite`/`deletePlaylist`; CoroutineScope
   sendiri + `LibraryViewModelFactory`) + 7 tes Room in-memory;
   `ui/library/LibraryScreen.kt` (LazyColumn 4 seksi, empty state
   Indonesia, error + "Coba lagi"); rute `Routes.LIBRARY = "library"` di
   NavGraph (tap lagu → player dengan id) + entri bottom bar "Library"
   di MainActivity. Kontrak `LibraryUiState` diverifikasi cocok antara
   kedua agen (tidak ada definisi ulang). Catatan: baris unduhan
   menampilkan songId (model `Download` tidak menyimpan judul/artis).

Verifikasi akhir koordinator pada tree ter-commit (2026-12-20 ~17:05 WIB):
`cargo test` **94 passed, 0 failed, 16 ignored** (26 parsing + 12 bridge
+ 6 cache + 18 edge_cases + 5 local_fallback + 14 regression_r2 + 4 retry
+ 5 search_cache + 4 success_flag); tidak ada secret di diff (grep
password/api-key/keystore/private-key bersih); tidak ada referensi tersisa
ke `serviceScope` kecuali komentar yang sudah diperbarui.

Sisa terbuka setelah fix pass (untuk parent/Malik): tes Kotlin 130+
tertulis, 0 dieksekusi (blocker Gradle — approval belum diputuskan);
N4 (plainLyrics/lrclib fallback); N6 (APK ≤5 MB — perlu keputusan Malik);
N7 (Hilt — perlu ruling); S-01/S-02/S-05 (keamanan); N8 (explore/charts
tidak diekspos bridge); N9 (audio() ganda); M9/M10/M11/M12/M14/M15
(minor — sebagian sudah diperbaiki revisi putaran 2, sisa di
REVISION-LOG.md); Task 6 pengukuran + Task 7 rilis (butuh APK → Gradle).

- Ruling (F2 / jalur utama, 2026-12-21 00:18 WIB — keputusan Malik): ytapi TETAP
  jalur utama aplikasi. Jalur Lokal HANYA cadangan (home/search); audio Lokal
  yang gagal live (LOGIN_REQUIRED) dicatat sebagai keterbatasan yang diterima
  dan TIDAK diperbaiki sekarang. Aplikasi TIDAK boleh menjadi local-only.
  Cost if wrong: bila ytapi mati, audio tidak bisa diputar dari cadangan
  sampai keputusan berubah; home/search tetap bisa fallback.

## Fix Pass 2 — Wave 1 (koordinator fix pass 2, 2026-12-21 ~00:26 WIB)

Basis: FINAL-REVIEW-2.md (HEAD 1f2c9c8). 5 pekerja paralel, semua selesai,
terverifikasi koordinator, ter-commit di bawah (kecuali file agen playback
Wave 2 yang masih jalan — MainActivity, MusicTodayApp, PlaybackService,
PlayerRepository, MusicRepository, PlayerScreen, LyricsScreen — TIDAK ikut
commit ini).

1. **UX-03 (pemutus compile Coil): SELESAI, kode ter-commit, kompilasi
   BELUM TERVERIFIKASI (Gradle).** `PlayerScreen.kt:23`:
   `coil.compose.AsyncImage` → `coil3.compose.AsyncImage` (1 baris).
   Verifikasi koordinator: grep `import coil.compose` di app/src = 0.
2. **F1 (wire FileCache, bagian Rust): SELESAI, TERVERIFIKASI.**
   `MusicToday::new_with_cache(cache_dir)` di bridge.rs (UniFFI);
   `.so` rebuild kedua ABI + binding diregenerasi (3.451 baris,
   `newWithCache` baris 1900). Tes baru `bridge_cache.rs`: request ke-2
   home dilayani cache (hitungan request server tetap 1) + live ignored
   lolos. Bagian Kotlin (cacheDir dari aplikasi) dikerjakan agen playback
   Wave 2 — belum selesai saat commit ini.
3. **F7 (deadline total retry): SELESAI, TERVERIFIKASI.** Deadline 30 dtk
   (home/search) / 20 dtk (audio) di `get_json_deadline()`; tes baru
   `operation_deadline.rs` 4/4 (server 429 terus → error deadline ~2,5
   dtk, bukan ~67 dtk). Batas dicatat di API-CONTRACT.md.
4. **F5 (reset flag fallback, bagian Rust): SELESAI, TERVERIFIKASI.**
   `clear_fallback()` pada tiap get_json sukses; tes baru
   `fallback_flag.rs` 2/2 (flag false→true→false).
5. **N8 (explore/charts via bridge): SELESAI, TERVERIFIKASI.** `explore()`
   + `charts()` di bridge.rs; 2 tes offline + live ignored lolos.
6. **F3 (antrean dari UI): SELESAI, kode ter-commit, tes BELUM
   TERVERIFIKASI (Gradle).** `setQueue`/`playQueue` dipanggil dari tap
   track Album/Playlist, lagu Home/Search/Library (NavGraph
   PendingQueueState); `PlayerViewModel.next()` kosong tidak lagi
   mengubah isPlaying bila audio masih jalan. Tes baru 16 ViewModel + 6
   QueueTracksTest. Sisa: tap lagu ArtistScreen belum mengisi antrean
   (file di luar cakupan pekerja).
7. **UX-07 (autoplay): SELESAI, kode ter-commit, tes BELUM TERVERIFIKASI
   (Gradle).** Tap lagu langsung memutar; lagu berikut otomatis via
   timer durasi `onSongFinished()` (PlayerRepository tidak mengekspos
   callback selesai — timer didokumentasikan di KDoc; bisa meleset bila
   buffering). Guard: tidak memutar ulang lagu yang sedang berjalan.
8. **N9 (audio() ganda): SELESAI SEBAGIAN, kode ter-commit, tes BELUM
   TERVERIFIKASI (Gradle).** `load()` memakai cache metadata trackMeta
   bila metadata sudah diketahui dari daftar; residu: buka player tanpa
   metadata daftar masih 2 panggilan (butuh API "putar dengan stream
   yang sudah diambil" di PlayerRepository — di luar cakupan).
9. **N4 (plainLyrics): SELESAI, kode ter-commit, tes BELUM TERVERIFIKASI
   (Gradle).** `resolveLyrics`/`parsePlainLyrics` di MusicRepository;
   lirik biasa tampil tanpa highlight bila synced kosong; 15 tes
   PlainLyricsFallbackTest + 4 tes LyricsViewModelTest baru.
10. **F6 (drift dokumen): SELESAI, ter-commit.** README/ARCHITECTURE/
    RELEASE/PERF-BUDGET diselaraskan dengan HEAD 1f2c9c8 dari hasil ukur
    (cargo test 94, Task 8 commit 3eb15f0, .so 5.743.688/3.977.696 B,
    binding 3.356 baris, 252 tes Kotlin).

Verifikasi akhir koordinator pada tree yang di-commit ini: `cargo test`
**104 passed, 0 failed, 18 ignored** (94 baseline + 10 tes baru:
operation_deadline 4, fallback_flag 2, bridge_cache 2, bridge +2, +2
ignored live baru); `cargo build` 0 warning. Tes Kotlin kini **301
@Test di 22 file, 0 dieksekusi** (blocker Gradle — approval belum
diputuskan). Tidak ada secret di commit ini.

Masih berjalan saat commit ini: agen playback Wave 2 (WIRING §4.1 satukan
dua mesin playback, F4/F5 satu instance MusicToday, F1 wiring cacheDir,
L2 positionMs) — aktif, laporannya menyusul.

## Fix Pass 2 — Wave 2 (koordinator fix pass 2, 2026-12-21 ~00:28 WIB)

Satu pekerja (playback), selesai, terverifikasi koordinator, ter-commit di
bawah. Dengan commit ini UX-03 dan inti N4 (yang tertahan di Wave 1 karena
file dipegang agen ini) ikut mendarat.

1. **WIRING §4.1 (satukan dua mesin playback): SELESAI, kode ter-commit,
   tes BELUM TERVERIFIKASI (Gradle).** Satu ExoPlayer + satu
   PlayerRepository dimiliki PlaybackService (`getEngine(context)`,
   singleton process-scoped); MainActivity memakai mesin yang sama +
   MediaController untuk MiniPlayer; `startService` di onCreate supaya
   playback lanjut saat activity dihancurkan. Verifikasi koordinator
   (grep di app/src/main, di luar binding): `ExoPlayer.Builder` tinggal
   1 (PlaybackService.kt:140), konstruksi `PlayerRepository(` tinggal 1
   (PlaybackService.kt:141), `ExoPlayerPlayer` tinggal 1 kelas + 1
   pemakaian (PlaybackService.kt). PlayerViewModel tidak diubah, API
   publiknya utuh. Trade-off dicatat agen: `onDestroy` service tidak
   lagi memanggil `repository.close()` (sleep-timer executor hidup
   selama proses) — bila `close()` dikehendaki, scheduler harus bisa
   dibuat ulang setelah shutdown.
2. **F4/F5 (satu instance MusicToday): SELESAI, kode ter-commit, tes
   BELUM TERVERIFIKASI (Gradle).** MusicTodayApp membangun satu
   `sharedCore` dan menyuntikkannya ke repository/audioSource/provider;
   `audioSourceFactory` mengembalikan instance bersama. Banner "Mode
   cadangan" membaca flag instance bersama. Bagian Rust F5 (reset flag
   saat ytapi sukses) sudah di Wave 1.
3. **F1 bagian Kotlin (wire cacheDir): SELESAI, kode ter-commit,
   runtime BELUM TERVERIFIKASI (butuh build + run pertama).**
   `MusicToday.newWithCache(cacheDir)` dipakai di
   `MusicTodayApp.createSharedCore()`; gagal → fallback `MusicToday()`
   tanpa cache + Log.w. Dengan ini cache home/search aktif di aplikasi
   (sebelumnya kode mati — F1 tertutup penuh).
4. **L2 (positionMs nyata): SELESAI, kode ter-commit, tes BELUM
   TERVERIFIKASI (Gradle).** `Player.positionMs()` (default 0) →
   `PlayerRepository.positionMs` → `ExoPlayer.currentPosition`;
   LyricsScreen mempolling tiap 500 ms dari mesin bersama. N4
   dipertahankan (lirik biasa tanpa highlight). PlayerScreen.kt tidak
   diubah (NavGraph tidak meneruskan posisi ke LyricsScreen).

Tes baru: PlaybackEngineWiringTest 8 tes + SharedCoreWiringTest 3 tes
(semua BELUM TERVERIFIKASI — Gradle). Observasi agen di luar tugas:
bila Robolectric membuat MusicTodayApp dari manifest otomatis, tes
Robolectric yang ada kemungkinan crash pada load native — belum pernah
dieksekusi untuk membuktikan; tes baru menghindarinya via
`@Config(application = Application::class)`.

Verifikasi akhir koordinator pada tree yang di-commit ini: `cargo test`
**104 passed, 0 failed, 18 ignored** (tetap hijau); `cargo build` 0
warning. Tes Kotlin kini **304 @Test di 23 file, 0 dieksekusi**
(blocker Gradle — approval belum diputuskan). Tidak ada secret di
commit ini.

Sisa terbuka setelah Fix Pass 2 (untuk parent/Malik): F2 (audio Lokal
gagal live — ruling Malik 00:18 WIB: keterbatasan yang diterima, TIDAK
diperbaiki); tes Kotlin 304 tertulis, 0 dieksekusi (blocker Gradle);
Task 6 pengukuran + Task 7 rilis (butuh APK → Gradle); N6 (APK ≤5 MB),
N7 (Hilt) — butuh keputusan Malik; tap lagu ArtistScreen belum mengisi
antrean; residu N9 (2× audio() tanpa metadata daftar); autoplay masih
timer durasi (bukan callback selesai ExoPlayer).

## Fix Pass 3 (koordinator, 2026-12-20 ~17:35 WIB)

- Item 1 (sisa F3): tap lagu di ArtistScreen kini mengisi antrean
  (`artistSongQueue` dari semua section artis); NavGraph rute ARTIST
  diperbaiki koordinator ke `onSongFromList` (tanda tangan berubah).
  4 tes baru di ArtistViewModelTest — BELUM TERVERIFIKASI (Gradle).
- Item 2 (N9): `PlayerRepository.playWithStream`/`nextWithStream` baru —
  metadata dipasok sekali, `audio()` tidak lagi 2x. Wiring koordinator:
  `PlayerViewModel.load()` menyimpan stream (`prefetchedStream`) dan
  `playNow()` memakai `playWithStream`. 7 tes baru — BELUM TERVERIFIKASI.
  Sisa: jalur `advance()`/`next()` tanpa argumen masih 2x bila trackMeta
  miss (id berikut baru diketahui dari repository; perlu `peekNextId`
  bila mau ditutup).
- Item 3 (autoplay): timer durasi dihapus; sinyal utama `playbackEnded`
  (STATE_ENDED dari MediaController MainActivity, di-wiring koordinator
  lewat NavGraph) + fallback pengamat posisi (diam saat buffering).
  11 tes baru — BELUM TERVERIFIKASI.
- Item 4 (service close): `onDestroy` kini `repository.shutdownTimers()`
  (bukan `close()` + `release()`); scheduler restartable agar sleep timer
  tetap jalan setelah service dibuat ulang. 4 tes baru — BELUM TERVERIFIKASI.
- Item 5 (S-01/S-02/S-05): komentar TLS jujur (webpki-roots, bukan
  "Android's store"); `.https_only` kondisional pada skema base (tanpa
  syarat memecahkan harness tes HTTP loopback — produksi https tetap
  terlindungi); validasi skema https di `parse_audio`/`parse_download`
  dan `RustDownloadUrlProvider`. Tes: `cargo test` 109 passed, 0 failed,
  18 ignored (baru: `security_url_validation` 5/5). Batas ukuran respons
  JSON tidak diterapkan (reqwest tanpa API batas body) — sisa.
  Hasil di docs/analysis/SECURITY-FIXES.md.
- Item 6 (N8): seksi "Jelajahi" + "Tangga Lagu" di Home (best-effort,
  paralel). 8 tes baru — BELUM TERVERIFIKASI.
- TIDAK dikerjakan (sesuai instruksi): F2 audio Lokal (ruling Malik:
  ytapi jalur utama), N6/N7/keystore/Task 7 (butuh keputusan Malik).

## Fix Pass 4 (koordinator, 2026-12-21 ~00:42 WIB) — gelombang kecil, terakhir sebelum gate Gradle

3 pekerja paralel, semua selesai, terverifikasi koordinator, ter-commit
`a0504bf`. Tidak ada yang menyentuh F2 audio Lokal (ruling Malik: ytapi
jalur utama), N6/N7/keystore/Task 7, atau Gradle.

1. **Residu N9 — `peekNextId()`: SELESAI, kode + tes, BELUM TERVERIFIKASI
   (Gradle).** `PlayerRepository.peekNextId()` + `peekPreviousId()` (murni,
   memakai `computeStepLocked` yang sama dengan `next()`/`previous()`,
   tanpa memutar/tanpa `getAudio`/tanpa mengubah antrean; null di antrean
   kosong dan ujung antrean repeat OFF). `PlayerViewModel.prefetchStream(id)`
   + `advance()`/`previous()` tanpa argumen kini: peek → prefetch →
   `nextWithStream(id, stream)` → `load(id)` (kena cache, 0× audio);
   prefetch gagal → fallback jalur lama supaya lagu tetap jalan.
   Tes baru: 9 di PlayerRepositoryTest + 5 di PlayerViewModelTest
   (termasuk `next()` trackMeta miss = `repository.audio()` 1× +
   `AudioSource.getAudio` 0×). Koreksi tes lama yang kedaluwarsa:
   `tanpaMetadataLoadTetapMemakaiAudioUntukJudul` mengassert 2× audio()
   (sudah salah sejak `playWithStream` Fix Pass 3) → diperbaiki ke 1×.
   Target 1× `audio()` tercapai di semua jalur putar produksi (berdasarkan
   penalaran kode + tes, belum eksekusi). Jujur — 2 jalur masih bisa 2×:
   (a) `next(id)`/`previous(id)` berargumen bila trackMeta miss (di luar
   cakupan, sengaja tidak diubah); (b) prefetch gagal lalu fallback jalur
   lama (jalur kegagalan, lagu tetap jalan).
2. **Batas ukuran respons JSON (sisa S-02): SELESAI, TERVERIFIKASI.**
   Baru `core/src/body_limit.rs`: `MAX_RESPONSE_BODY_BYTES` = 10 MiB,
   `read_body_limited()` membaca via `impl Read` chunk 8 KiB dengan
   hitungan byte sendiri, berhenti + error segera begitu > batas
   (Content-Length diabaikan sepenuhnya); error `Error::Api` menyebut
   batas ("respons server melebihi batas 10 MB ..."), sengaja bukan
   varian Error baru (tidak fallback-eligible; permukaan UniFFI tidak
   berubah — binding/`.so` tidak perlu diregenerasi). Dipakai di
   `get_json_deadline()` (semua GET ytapi) dan `post()` (semua POST
   Innertube). Tes baru `core/tests/response_size_limit.rs` 6/6 (TDD:
   4 tes penolakan RED dulu): body 10 MB+1 byte ditolak, chunked tanpa
   Content-Length ditolak, tanpa Content-Length ditolak, tepat di bawah
   batas lolos, tepat di batas lolos, POST Lokal raksasa ditolak.
   Sengaja TIDAK dibatasi: file unduhan/stream audio (bukan JSON, tidak
   dibaca ke memori Rust) dan baca cache lokal (dari disk sendiri).
   Tidak ada perubahan dependensi.
3. **Sapu bersih Rust: SELESAI, tidak ada yang perlu diubah.**
   `cargo clippy` TIDAK TERSEDIA untuk toolchain ini
   (`cargo-clippy is not installed`, stable 1.100.1) — tidak diinstal,
   tidak ada hasil clippy yang dikarang. `cargo build` 0 warning
   (dipaksa recompile penuh via touch). `cargo test` 109 passed, 0 failed,
   18 ignored — identik baseline Fix Pass 3. Grep `unwrap()` di
   `core/src/`: hanya 1 kemunculan (`local.rs`, dulu baris 815/826, kini
   830 setelah edit item 2) — aman, didahului cek `audio.is_empty()`;
   tidak ada `expect(`/`unreachable!(`. Tidak ada file diubah oleh item
   ini; working tree bersih setelahnya.

Verifikasi akhir koordinator pada tree ter-commit (2026-12-21 ~00:42 WIB):
`cargo test` **115 passed, 0 failed, 18 ignored** (109 baseline + 6 tes
baru response_size_limit); `cargo build` 0 warning; clippy tidak tersedia
(lihat butir 3); tidak ada secret di diff (grep
password/api-key/keystore/private-key bersih — hanya komentar "no API key").

Sisa terbuka setelah Fix Pass 4 (untuk parent/Malik): tes Kotlin 300+
tertulis, 0 dieksekusi (blocker Gradle — approval belum diputuskan);
Task 6 pengukuran + Task 7 rilis (butuh APK → Gradle); N6 (APK ≤5 MB),
N7 (Hilt), keystore K1–K6 — butuh keputusan Malik; F2 audio Lokal gagal
live (ruling Malik: keterbatasan yang diterima, TIDAK diperbaiki);
clippy belum bisa dijalankan (perlu `rustup component add clippy` bila
diinginkan); 2 jalur N9 yang masih bisa 2× audio() (lihat butir 1 —
jalur berargumen + fallback saat prefetch gagal).

- Clippy (2026-12-21 00:44 WIB): `rustup component add clippy` (0.1.100) +
  5 peringatan diperbaiki — needless_lifetimes (`runs`), too_many_arguments
  (`post` 8 argumen -> `ClientProfile`), type_complexity x2 (`SubtitleInfo`
  struct, `EnvelopeParser` alias), cloned_ref_to_slice_refs (tes). Verifikasi:
  `cargo clippy --all-targets` 0 warning, `cargo test` tetap 115/0/18.

- Fmt (2026-12-21 00:46 WIB): `rustup component add rustfmt` + `cargo fmt`
  (16 file, hanya format). Verifikasi: `cargo fmt --check` bersih,
  `cargo test` tetap 115/0/18, `cargo clippy --all-targets` 0 warning.

- Gate script (2026-12-21 00:47 WIB): `scripts/run-gradle-gate.sh` — tes
  Kotlin + build APK debug + ukur APK, berurutan dengan log ke
  docs/GRADLE-GATE-LOG.md. Dipakai HANYA setelah Malik menyetujui Gradle.
  Catatan: repo TIDAK punya wrapper gradlew; skrip memakai
  ~/gradle-8.9/bin/gradle langsung. Skrip ini TIDAK dijalankan (menunggu
  approval); hanya disiapkan.

- Diagnosis daemon Gradle (2026-12-21 01:09 WIB): gate run 00:49 WIB gagal —
  "The first result from the daemon was empty" (approval SUDAH diberikan
  user). Registry daemon dibersihkan (`rm -rf ~/.gradle/daemon`), lalu
  `gradle --no-daemon --info -q help` (timeout 170 dtk) menghasilkan
  NOL output (log 0 byte) dan mati exit 124; TIDAK ada daemon baru yang
  terbentuk, tidak ada proses gradle tersisa. Approval untuk diagnosis ini
  TIMED OUT (tidak dijawab user) — diagnosis TIDAK boleh diulang tanpa
  Malik meminta. Loopback TCP Java terverifikasi OK (tes socket Java
  00:52 WIB). Penyebab pasti belum ketemu; kemungkinan: klien Gradle
  menggantung sebelum mencetak apa pun, atau proses tertahan approval.
## Tim 50 agent: DIBENTUK (2026-12-21 01:33 WIB, perintah Malik)

- 50 worker agent standby + 1 koordinator, menggantikan tim 25 agent
  (2026-12-20 ~23:00 WIB, selesai 25/25, docs/TEAM.md). Roster:
  docs/TEAM-50.md (belum commit saat draf ini ditulis).
- Aturan tim: pekerja TIDAK commit, TIDAK edit LEDGER.md, TIDAK menjalankan
  Gradle tanpa approval Malik, TIDAK menulis secret/password/keystore/token.
- Baseline saat pembentukan (diukur ulang D1, 2026-12-21 ~01:51 WIB,
  HEAD 4126baf): `cargo test` **115 passed, 0 failed, 18 ignored**
  (per suite: api_parsing 26, bridge 14 + 6 ignored, bridge_cache 2 + 1
  ignored, cache 6, edge_cases 18, fallback_flag 2, local_fallback 5 + 4
  ignored, operation_deadline 4, regression_r2 14, response_size_limit 6,
  retry 4, search_cache 5 + 1 ignored, security_url_validation 5,
  success_flag 4; live_api/live_filters 0 + 2/4 ignored — live only).
  Clippy 0 warning, `cargo fmt --check` bersih.
- Kotlin: **353 `@Test` di 23 file, 0 dieksekusi** (dihitung ulang D1
  ~01:51 WIB; naik dari 304 @Test / 23 file di Fix Pass 2 — selisihnya
  49 tes baru dari Fix Pass 3–4 yang belum pernah tercatat di LEDGER
  sebagai angka total; rincian per file di README.md yang diperbarui D1:
  PlayerRepositoryTest 48, PlayerViewModelTest 53, 156 tes ViewModel +
  SearchCancelTest 3, LibraryTest 10, EntityTest 20, ParseLrcTest 25,
  LrcParserTest 21, 176 tes lainnya).

## Gelombang 1 — Audit statis Kotlin (A1–A8): SELESAI, laporan saja, 0 kode diubah

Semua audit baca-saja; TIDAK ADA yang menjalankan Gradle. Klasifikasi:
(a) pasti error kompilasi · (b) kemungkinan error · (c) hanya catatan.
Tidak satu pun audit bisa membuktikan kompilasi lolos — hanya "tidak
ditemukan bukti statis adanya error".

| Agen | Area | (a) | (b) | (c) | Laporan |
|---|---|---|---|---|---|
| A1 | Data/repository | 0 | 2 | 10 | AUDIT-KOTLIN-DATA.md |
| A2 | Player/playback | **6** | 1 | 14 | AUDIT-KOTLIN-PLAYER.md |
| A3 | DownloadWorker | 0 | 5 | 10 | AUDIT-KOTLIN-DOWNLOAD.md |
| A4 | UI Home/Search | 0 | 0 | 5 | AUDIT-KOTLIN-HOME-SEARCH.md |
| A5 | UI Detail | 0 | 6 | 10 | AUDIT-KOTLIN-DETAIL.md |
| A6 | UI Player/Lyrics | 0 | 1 | 14 | AUDIT-KOTLIN-PLAYER-UI.md |
| A7 | Library | 0 | 2 | 12 | AUDIT-KOTLIN-LIBRARY.md |
| A8 | Navigation/wiring | **1** | 3 | 11 | AUDIT-KOTLIN-NAV.md |

- **Temuan terpenting — 6 error kompilasi pasti di `PlaybackService.kt`
  (A2, A1–A6):** seluruh `SessionCallback` meniru API yang tidak ada di
  Media3 — `onPlay`/`onPause`/`onStop`/`onPlayFromMediaId` bukan anggota
  `androidx.media3.session.MediaSession.Callback`, `setCallback(callback,
  Handler)` tidak ada di `MediaSession.Builder`, `SessionResult` dipakai
  dari paket yang salah. Satu error saja menggagalkan kompilasi seluruh
  modul `app` (main + test). Perbaikan bukan tambal sulam: callback harus
  ditulis ulang mengikuti pola Media3 (`onAddMediaItems`/`onSetMediaItems`,
  `onPlayerCommandRequest`, atau `ForwardingPlayer`).
- **1 error klaim pasti di `PlayerViewModel.kt:68` (A8, A1):** pemanggilan
  extension function dengan nama fully-qualified tanpa receiver eksplisit.
  CATATAN SELISIH: A2 dan A6 menilai temuan yang sama sebagai (b) kandidat
  saja — butuh verifikasi kompiler, bukan vonis pasti. Tidak ada laporan
  cross-check Q5 yang menyelesaikan selisih ini (lihat "Laporan yang
  tidak ada" di bawah).
- **(b) terberat lainnya:** B1 A7/A8 — versi Compose Compiler vs Kotlin
  2.1.0 berisiko memblokir kompilasi SEMUA file Compose (hanya bisa
  diputuskan oleh build); B2 A7 — `PlaylistSongPair` + `@Embedded` hanya
  bisa diputuskan KSP Room; B1 A3 — 1 risiko fatal saat startup aplikasi;
  B1 A5 — Moods tidak terjangkau sama sekali (fitur mati: tanpa rute,
  tanpa tautan dari mana pun); A4 — `SearchViewModel` memakai `collect`
  (bukan `collectLatest`), pencarian berjalan tidak dibatalkan mid-flight.
- **Fakta produk yang dikonfirmasi ulang A3 + A6 + U1:** tidak ada
  pemanggil `DownloadWorker.enqueue()` di kode main — unduhan tidak bisa
  dimulai dari UI mana pun; file unduhan tidak pernah dipakai pemutar lokal.

## Gelombang 2 — Review tes Kotlin (T1–T6): SELESAI, prediksi statis, 0 tes dieksekusi

Semua review baca-saja; TIDAK ADA tes yang dieksekusi (Gradle blokir).
Semua vonis "gagal" adalah prediksi penalaran, bukan hasil eksekusi.

| Agen | Lingkup | (a) hampir pasti gagal | (b) | (c) | Laporan |
|---|---|---|---|---|---|
| T1 | PlayerRepositoryTest (~40 tes) | 0 | 3 | 11 | REVIEW-TEST-PLAYER-REPO.md |
| T2 | LibraryTest (10) + EntityTest (21) | 2 | 5 | 14 | REVIEW-TEST-LIBRARY.md |
| T3 | Tes ViewModel (159 tes) | 5 | 6 | 9 | REVIEW-TEST-VIEWMODEL.md |
| T4 | DownloadWorkerTest (7) + RustDownloadUrlProviderTest (16) | 1 | 3 | 9 | REVIEW-TEST-DOWNLOAD.md |
| T5 | ParseLrcTest (25) + LrcParserTest (21) | 0 | 2 | 8 | REVIEW-TEST-LRC.md |
| T6 | Bridge/binding (138 tes) | 2 | — | — | REVIEW-TEST-BRIDGE.md |

- **Error kompilasi BARU di kode tes (belum ada di LEDGER sebelumnya):**
  - T3/T6 A1 — `PlayerViewModelTest` tidak bisa dikompilasi: helper
    `songStream()` kekurangan argumen wajib `fetchedAtUnix`
    (PlayerViewModelTest.kt:150-165) → **53 tes** mati.
  - T6 A2 — literal `UInt` untuk field `ULong?` (`MusicItem.durationSeconds`)
    di 4 file (Artist/Album/PlaylistViewModelTest + 1 file keempat) →
    **36 tes** mati.
  - T4 A1 — `DownloadWorkerTest.kt:108`: konversi SAM
    `DownloadUrlProvider { FAKE_URL }` pada interface Kotlin biasa (bukan
    `fun interface`) → error `interface DownloadUrlProvider does not have
    constructors`; dibuktikan T4 dengan reproduksi kotlinc 1.9.23 →
    **seluruh 7 tes file itu** mati (termasuk 3 tes N5 yang tidak memakai
    provider default). Kode main TIDAK terkena (tidak ada pemakaian pola itu
    di main).
  - Total T6: **89 dari 138 tes** dalam lingkupnya diprediksi tidak bisa
    dikompilasi sama sekali.
- **Tes yang hampir pasti gagal di setUp (bukan kompilasi):**
  - T2 A1 + T3 — `LibraryTest` (10 tes) dan `LibraryViewModelTest` (7 tes)
    memakai `ApplicationProvider`/Room in-memory tanpa
    `@RunWith(RobolectricTestRunner::class)` → gagal di `@Before` sebelum
    satu assertion pun. Pola benar sudah ada di file tetangga
    (`EntityTest.kt:38`, `DownloadWorkerTest.kt:51`, `RoutesTest.kt:28`).
  - T3 — 1 assertion urutan favorit di LibraryViewModelTest salah; 2 tes
    Player dengan premis kedaluwarsa sejak Fix Pass 3.
- **Yang bersih:** T1 (0 gagal prediksi; satu-satunya titik rawan flake:
  tes `realScheduler` dengan `CountDownLatch` 2 detik untuk tugas 10 ms);
  T5 (46 assertion LRC tertelusur benar; parser mengunci perilaku aneh
  yang disengaja — offset diabaikan, tag tak valid jadi teks literal).
- **Celah cakupan T6:** tidak ada satu pun tes langsung untuk
  `RustAudioSource` / `toStreamInfo()` — pemetaan bridge → `StreamInfo`
  (koreksi umur M1, `BridgeException.Network` → `IOException`) sepenuhnya
  tanpa pengunci tes.

## Gelombang 3 — APK pertama (P1–P5 + Q2): SELESAI SEBAGIAN — tanpa APK, tanpa angka ukur

Gradle blokir total → TIDAK ADA APK di repo (`find *.apk` kosong). P1
menganalisis komponen yang terukur di disk; P2 draf konfigurasi; P4/P5
rencana pengukuran saja. Q2 TIDAK menyerahkan regression report baru
(lihat "Laporan yang tidak ada").

- **P1 (PERF-APK-COMPONENTS.md) — target APK ≤5 MB TIDAK mungkin dengan
  konfigurasi saat ini:** `.so` Rust dua ABI mentah saja 9.756.064 B
  (9,30 MiB) = 1,86× anggaran (5.242.880 B). Setelah strip + arm64 saja +
  JNA, sisa anggaran untuk dex+res+manifest+overhead hanya 1.302.560 B
  (1,24 MiB) — dex yang dibutuhkan, diestimasi dari bytecode dependensi
  yang terukur, hampir pasti jauh di atas itu.
- **P3 (PERF-ABI-SPLIT.md) — angka strip (llvm-strip NDK):** `.so`
  arm64-v8a 5.760.176 → **3.782.632 B** (3,61 MiB); armeabi-v7a 3.995.888
  → 2.420.676 B (2,31 MiB); universal setelah strip **6.203.308 B
  (5,92 MiB)** — sudah lewat anggaran sebelum dex. Keputusan N6 tetap
  milik Malik (arm64-only vs split vs pengecualian); distribusi sideload
  berarti pengguna memilih APK sendiri (risiko salah unduh, update lintas
  ABI gagal).
- **P2 (PERF-R8-CONFIG.md):** R8 TIDAK aktif sama sekali hari ini
  (`isMinifyEnabled = false`, `app/proguard-rules.pro` hanya 1 baris
  komentar placeholder). Draf rules lengkap siap tempel — tetapi JANGAN
  aktifkan untuk v1.0.0 (belum bisa diuji sama sekali; build APK pertama
  pun belum terverifikasi).
- **P4 (PERF-COLDSTART-PLAN.md) / P5 (PERF-RAM-PLAN.md): BELUM ADA ANGKA.**
  Cold start <2 dtk dan RAM <100 MB belum terukur (butuh APK +
  emulator/perangkat). Hipotesis P5 (bukan ukur): total saat memutar
  ~50–70 MB PSS; risiko spike transien parsing JSON Rust 10 MB
  (~20–40 MB, 2–3 salinan di memori); tidak ada tuning memori eksplisit
  di mana pun (Coil default, ExoPlayer tanpa `LoadControl` kustom, Room
  tanpa batas page-cache).

## Gelombang 4 — Kualitas & keamanan pada APK nyata (S1–S4, U1–U4, F1–F2)

Karena TIDAK ADA APK nyata (Gradle blokir), S1–S4 dan U1–U4 bekerja
sebagai audit statis/dokumen atas kode + dependensi. F1 dan F2 TIDAK
menyerahkan laporan (lihat "Laporan yang tidak ada").

- **S1 (SEC-TLS-FOLLOWUP.md) — S-01 MASIH TERBUKA PENUH:** perbaikan Fix
  Pass 3 hanya dokumentasi; perilaku TLS di perangkat nyata TIDAK BERUBAH:
  trust anchor Rust tetap bundle webpki-roots beku saat compile
  (webpki-roots 1.0.12), Android system store tetap tidak dipakai,
  Network Security Config tetap di-bypass jalur Rust, pinning tetap tidak
  ada. Penutup butuh keputusan Malik + pekerjaan lanjutan (pinning atau
  `rustls-platform-verifier`) + uji di HP nyata.
- **S2 (SEC-PROXY-TRUST.md) — S-02 tetap Important:** aplikasi bergantung
  penuh pada satu proxy pihak ketiga `https://ytapi.apime.cyou` (operator
  tidak dikenal, tanpa kontrak/audit logging, tanpa OpenAPI resmi).
  Tidak ada kredensial yang dikirim ke proxy (tanpa API key/auth — grep
  bersih). Pertahanan berlapis sudah ada (validasi https URL hasil server,
  `.https_only`, batas body 10 MB, `check_success`, timeout 15 dtk +
  deadline 30/20 dtk, retry terbatas — terbukti dari kode + tes Rust
  hijau). Yang tetap terbuka: operator jahat/terkompromi tetap bisa
  melihat perilaku mendengarkan, menyajikan metadata/lirik/URL arbitrer,
  mengarahkan unduhan — tanpa pinning, allowlist host, verifikasi
  integritas konten, atau deteksi perubahan perilaku. Risiko sudah
  diterima Malik sebagai keputusan sadar (ruling F2).
- **S3 (SEC-URL-VALIDATION.md) — S-05 SEBAGIAN:** Fix Pass 3 menutup
  jalur primer ytapi + unduhan, tetapi TIDAK menutup jalur fallback Lokal
  (Innertube): `parse_player_response` (`core/src/local.rs:831-936`)
  tidak memanggil `require_https_url`; last-mile sebelum ExoPlayer
  (`PlayerRepository.playInternal`, `AudioSource.getAudioValidated`)
  hanya cek `isNotBlank()`; redirect https→http setelah validasi tidak
  dicakup; thumbnail (Coil) belum divalidasi (risiko rendah).
- **S4 (SEC-DEPENDENCY-AUDIT.md):** Rust BAIK — lockfile berisi versi yang
  memperbaiki semua advisory RustSec besar 2025–2026; tidak ada CVE aktif
  pada versi ter-resolve; UniFFI 0.29.5 tertinggal 4 minor (terbaru
  0.33.0, risiko kompatibilitas). Android KEDALUWARSA SIGNIFIKAN: Media3
  1.5.0 (terbaru 1.11.1), Room 2.6.1 (terbaru 2.8.5 / 3.0.3), OkHttp
  4.12.0 (terbaru 4.12.1), Kotlin 2.1.0 (terbaru 2.5.0), AGP 8.7.3,
  Compose BOM 2024.12.00 (terbaru 2026.12.00), Coil 3.0.4 (terbaru
  3.7.0), JNA 5.16.0 (terbaru 5.18.1). Temuan keamanan tertinggi:
  **OkHttp 4.12.0 melewatkan pemblokiran 8 intermediate eMudhra yang
  dikompromikan** (ditambahkan di 4.12.1, Okt 2026) — relevan langsung
  karena jalur download memakai OkHttp ke host ytapi. Prioritas: P1
  OkHttp → 4.12.1; P2 JNA → ≥5.17.0 (dukungan 16 KB page size); P3–P5
  naik bertahap + uji. Temuan proses: **tidak ada Gradle wrapper di repo**
  (`gradlew` + `gradle/wrapper/gradle-wrapper.properties` tidak ada),
  tidak ada dependency locking, tidak ada version catalog.
- **U1 (UX-REVIEW-2.md) — review ulang 20 temuan lama + 10 baru
  (N-01 s.d. N-10, 1 Critical + 4 Important + 5 Minor):** 6 lama
  TERJAWAB penuh (UX-01, UX-02, UX-03, UX-06 + 2 dugaan lama), 5 SEBAGIAN,
  11 MASIH BERLAKU. 3 terpenting: **N-02 [Critical]** — tidak ada pemicu
  favorit/unduhan di UI mana pun (`DownloadWorker.enqueue()` tanpa
  pemanggil); **N-05/N-06 [Important]** — Player tanpa tampilan antrean
  dan tanpa progress/seek (padahal antrean + posisi sudah ada di lapisan
  bawah); **UX-05 [Critical, lama]** — `MoodsScreen` masih tidak bisa
  dicapai pengguna.
- **U2 (A11Y-REVIEW-2.md) — 21 temuan terbuka (3 Critical, 11 Important,
  7 Minor):** dari 15 temuan lama: **0 terjawab penuh**, 4 terjawab
  sebagian, sisanya masih berlaku + temuan baru. **0 tes aksesibilitas**
  dari 353 `@Test`; tanpa `androidTest`.
- **U3 (UX-COPY-REVIEW.md, baru):** copy sebagian besar sudah Bahasa
  Indonesia dan konsisten pada istilah inti ("Putar"/"Jeda", "Unduhan",
  "Coba lagi", "← Kembali" di 5 tempat). 3 masalah terbesar: (1) baris
  unduhan menampilkan ID lagu mentah (`songId`, mis. kode video YouTube)
  sebagai "judul"; (2) pesan error membocorkan `e.message` mentah di 8
  tempat (Album/Artis/Playlist/Moods/Library); (3) sisa bahasa Inggris
  "Library" (judul + tab + 2 pesan error) dan "Mood & Genre"/"Playlist"
  yang belum diputuskan statusnya sebagai serapan.
- **U4 (UX-STATES-REVIEW.md):** audit empty/error/loading state per layar
  (Home, Search, Detail, Moods, Library, Player, Lyrics, MiniPlayer) —
  baca-saja, statis. File yang dijanjikan roster (`UX-EMPTY-ERROR.md`)
  tidak ada; laporan ini yang diserahkan sebagai gantinya.

## Pekerjaan paralel (di luar gelombang 1–4, dalam tim 50)

- **R1–R6 (Rilis / Task 7) — draf, bukan keputusan:**
  - R1 (RELEASE-KEYSTORE.md): matriks opsi **K1–K6** sebagai BAHAN
    KEPUTUSAN untuk Malik — tidak satu pun diputuskan di sini. Celah:
    pola `key.properties` (password teks polos) belum ada di `.gitignore`;
    pola aman sementara: `local.properties` (sudah di-ignore) atau env.
    Tidak ada keystore/password dibuat atau disimpan.
  - R2 (RELEASE-CHECKLIST.md): 13 item checklist — **2 item BLOKIR
    Gradle, 9 BELUM** (status per item di dokumen; selama item BLOKIR
    masih berdiri, rilis tidak siap).
  - R3 (RELEASE-CHANNEL.md): desain kanal update/feedback saja, belum
    diimplementasikan. (Catatan: dokumen ini masih menulis "304+ @Test"
    — angka lama, yang benar 353.)
  - R4 (RELEASE-NOTES-DRAFT.md): draf release notes — BELUM SIAP
    PUBLIKASI; sudah mencatat live 13/5 + ruling F2.
  - R5 (RELEASE-SIGNING.md): draf signingConfig yang membaca keystore
    dari luar repo (env/file lokal); TANPA secret di repo.
  - R6 (RELEASE-DISTRIBUTION.md): rencana distribusi sideload — BELUM
    BISA DIEKSEKUSI (belum ada APK); rekomendasi utama **GitHub Releases**
    (Rp0, APK + checksum SHA-256 + release notes).
- **H1–H3 (Hilt, N7) — ruling tetap butuh Malik:**
  - H1 (HILT-MIGRATION-DESIGN.md): desain migrasi bertahap per modul —
    DESAIN SAJA, bukan implementasi; DI manual saat ini bukan spaghetti
    dan sudah memenuhi sebagian besar manfaat Hilt.
  - H2 (HILT-COST-BENEFIT.md): rekomendasi **Opsi 3 — tunda keputusan
    migrasi sampai setelah v1.0.0** (tepatnya setelah build Gradle pertama
    hijau); migrasi penuh sekarang TIDAK direkomendasikan; risiko
    terbesar: 353 tes belum pernah lolos 1 kali pun = tidak ada baseline
    hijau untuk membedakan regresi migrasi vs bug lama.
  - H3 (HILT-MANUAL-DI-AUDIT.md): rekomendasi **Hilt TIDAK diperlukan
    untuk v1.0.0** — perbaiki D1–D4 (masing-masing 1–5 baris, tanpa Hilt),
    verifikasi D2 pada APK pertama, tinjau ulang pasca-v1.0.0 bila
    ViewModel > 15 / ada Worker ke-2/ke-3 / butuh scope. Temuan: 3
    konstruktor punya default `MusicToday()` baru (pelanggaran laten
    invarian F1/F4 — pool reqwest + flag fallback sendiri); cabang D1
    `RustAudioSource()` tanpa argumen bisa menghidupkan lagi bug F4
    (laten, bukan aktif di jalur normal).
- **RUST1 (RUST-DEPS-MSRV.md):** 5 crate langsung, semua terkunci di
  `Cargo.lock`; kedaluwarsa signifikan 2: `uniffi` 0.29.5 (terbaru 0.33.0)
  dan `reqwest` 0.12.28 (lini baru 0.13.x) — keduanya menuntut migrasi,
  bukan patch; sisanya sudah versi terbaru stabil. MSRV efektif lockfile
  **Rust 1.86** (dinyatakan `idna_adapter` 1.2.2); toolchain yang dipakai
  1.100.1 — cocok, margin ~14 rilis minor.
- **RUST2/RUST3/RUST4:** tidak ada file laporan/dokumen baru yang
  diserahkan dalam gelombang 1–4 (tidak ada perubahan pada
  `scripts/probe_filters.py`, `core/tests/live_filters.rs`,
  `docs/analysis/TASK8-INTEGRATION.md`, atau `core/tests/edge_cases.rs`
  di working tree).
- **D1 (README.md + docs/ARCHITECTURE.md, belum commit):** dokumen utama
  diperbarui ke HEAD 4126baf — angka tes Rust 115/0/18, 353 `@Test`,
  `.so` 9.756.064 B mentah / 6.203.308 B setelah strip, binding 3.451
  baris, dan **pengukuran ulang live (lihat bawah)**. Catatan D1:
  `docs/PERF-BUDGET.md` masih memakai angka `.so` lama; sinkronisasinya
  di luar cakupan D1.
- **D2 (docs/RELEASE.md + docs/PERF-BUDGET.md, belum commit):** angka
  tes/`.so` diperbarui ke HEAD 4126baf di RELEASE.md (modifikasi di
  working tree).
- **D3 (docs/TEAM-50.md, belum commit):** roster tim 50 ini sendiri.

## Temuan live BARU — 3 gagal audio ytapi (diukur ulang D1, 2026-12-21 ~01:58 WIB)

- `cargo test --manifest-path core/Cargo.toml -- --ignored` pada HEAD
  4126baf: **13 passed, 5 failed** (dulu 13 passed, 2 failed pada HEAD
  1f2c9c8). Per suite live: bridge 4 passed/2 failed, bridge_cache 1,
  live_api 1/1, live_filters 4, local_fallback 2/2, search_cache 1.
- **3 gagal BARU (audio ytapi, bukan fallback Lokal):**
  `live_bridge_audio_returns_fresh_stream`,
  `live_bridge_audio_carries_fetch_time`,
  `live_home_search_audio_lyrics` — ketiganya
  `Json("invalid type: null, expected u32")`: audio ytapi mengembalikan
  `null` di field u32. Kemungkinan bentuk respons live
  `/api/music/audio` berubah; BUKAN kegagalan offline (`cargo test`
  non-live tetap 115/0/18). Belum diputuskan apakah perlu perbaikan
  parsing Rust (toleransi null) atau probe lanjutan — butuh keputusan
  koordinator/Malik; JANGAN diam-diam mengulang sampai hijau.
- **2 gagal LAMA (F2, sudah diketahui):**
  `live_local_home_search_audio` dan
  `live_fallback_search_and_audio_when_ytapi_dead` — audio fallback Lokal
  `LOGIN_REQUIRED` di `/v1/player`. Home/search fallback live LOLOS.
  Ruling Malik 2026-12-21 00:18 WIB tetap berlaku: ytapi jalur utama,
  audio Lokal gagal live adalah keterbatasan yang diterima, TIDAK
  diperbaiki sekarang.

## Status Gradle — BLOKIR TOTAL (tidak berubah selama tim 50)

- Gate run 2026-12-21 00:49 WIB (approval SUDAH diberikan Malik) gagal:
  "The first result from the daemon was empty" (log:
  docs/GRADLE-GATE-LOG.md, belum commit). Diagnosis daemon 2026-12-21
  01:09 WIB: registry daemon dibersihkan, `gradle --no-daemon --info -q
  help` 0 output dalam 170 dtk (exit 124), tidak ada daemon terbentuk.
  Approval diagnosis TIMEOUT (tidak dijawab) — **diagnosis TIDAK boleh
  diulang tanpa Malik meminta**. Loopback TCP Java terverifikasi OK.
- Akibat: 353 `@Test` Kotlin 0 dieksekusi; APK belum pernah di-build;
  ukuran APK, cold start, RAM belum terukur; `scripts/run-gradle-gate.sh`
  (commit 497519e) sudah disiapkan, belum pernah jalan sukses — dipakai
  HANYA setelah Malik menyetujui Gradle.
- Tim 50 TIDAK menjalankan Gradle/gradlew dalam bentuk apa pun selama
  gelombang 1–4 (sesuai perintah); T4 sempat memakai kotlinc 1.9.23 dari
  distribusi Gradle lokal untuk spot-check pola SAM — itu BUKAN eksekusi
  Gradle dan bukan build proyek.

## Sisa blokir / butuh keputusan Malik (setelah tim 50 gelombang 1–4)

- **Gradle:** gate + diagnosis gagal (lihat atas); tanpa ini tidak ada tes
  Kotlin, tidak ada APK, tidak ada Task 6/7.
- **APK ≤5 MB (N6):** P1 membuktikan TIDAK mungkin dengan konfigurasi
  saat ini (`.so` dua ABI mentah 1,86× anggaran; arm64-only + strip pun
  hampir pasti tidak cukup untuk dex+res). Butuh keputusan Malik:
  arm64-only vs split per ABI vs pengecualian anggaran.
- **Keystore K1–K6:** bahan keputusan R1 sudah ada; tidak satu pun
  diputuskan. Tanpa ini Task 7 tidak bisa jalan.
- **Hilt N7:** H2/H3 merekomendasikan tunda/tolak untuk v1.0.0; H1
  menyediakan desain bila ruling "ya". Ruling tetap wewenang Malik.
- **3 gagal live audio ytapi baru** (`invalid type: null, expected u32`):
  kemungkinan bentuk respons `/api/music/audio` berubah; butuh
  penyelidikan/probe + keputusan apakah parsing Rust dibuat toleran
  terhadap null.
- **Error kompilasi Kotlin:** 7 klaim pasti dari audit statis (6 di
  `PlaybackService.kt` + 1 di `PlayerViewModel.kt:68`, yang terakhir
  masih diselisihkan A8 vs A2/A6) + 3 di kode tes (53 + 36 + 7 tes).
  Perbaikan kode adalah tugas agen revisi berikutnya, bukan auditor —
  belum ada yang diperbaiki dalam gelombang 1–4.
- **Task 6 pengukuran + Task 7 rilis:** butuh APK → butuh Gradle.
- **F2 audio Lokal gagal live:** keterbatasan yang diterima (ruling
  Malik 00:18 WIB), TIDAK diperbaiki.
- **S-01 (TLS), S-02 (proxy), S-05 (jalur Lokal):** masih terbuka
  (lihat Gelombang 4); OkHttp 4.12.0 → 4.12.1 adalah perbaikan keamanan
  sekali ganti angka (prioritas P1 S4).
- **Fitur mati yang dikonfirmasi ulang:** Moods tanpa rute/tautan;
  favorit/unduhan tanpa pemicu UI; playlist Library tidak bisa dibuka
  (N-01); baris unduhan menampilkan `songId` mentah sebagai judul.

## Laporan yang TIDAK ada (peran tim 50 tanpa laporan baru di gelombang 1–4)

- Q1 (final review independen): `docs/analysis/FINAL-REVIEW-2.md` masih
  versi tim 25 — tidak ada review ulang pada HEAD 4126baf.
- Q2 (regression tester): tidak ada regression report baru gelombang 1–3
  (file lama masih mencatat live 15/0 + 1 flaky — kedaluwarsa vs live
  13/5 terbaru D1).
- Q3 (integrator dokumen): `docs/analysis/DOCS-INDEX.md` tidak ada.
- Q5 (cross-checker): `docs/analysis/CROSS-CHECK.md` tidak ada — selisih
  A8 vs A2/A6 soal `PlayerViewModel.kt:68` belum diselesaikan.
- F1 (dokumentasi ruling F2): `docs/analysis/F2-RULING.md` tidak ada.
- F2 (rencana verifikasi fallback): `docs/analysis/FALLBACK-VERIFICATION.md`
  tidak ada.
- U4: file yang dijanjikan roster (`UX-EMPTY-ERROR.md`) tidak ada;
  yang diserahkan adalah `UX-STATES-REVIEW.md`.
- RUST2/RUST3/RUST4: tidak ada file baru (lihat atas).
- Semua laporan gelombang 1–4 di atas berstatus **untracked di working
  tree** saat draf ini ditulis (belum commit); begitu pula
  `docs/TEAM-50.md`, `docs/GRADLE-GATE-LOG.md`, dan modifikasi
  `README.md` / `docs/ARCHITECTURE.md` / `docs/PERF-BUDGET.md` /
  `docs/RELEASE.md` / `scripts/run-gradle-gate.sh`.


## Gelombang 5 — Rust, fallback, integrasi/QA (koordinator, 2026-12-21 ~02:05 WIB)

- **RUST2 (RUST-API-REPROBE.md) — TERKONFIRMASI independen:** `/api/music/audio`
  kini mengembalikan `itag: null` (juga `codecs`, `averageBitrate`,
  `quality`, `audioSampleRate`, `audioChannels` null) — backend audio
  berpindah dari Innertube ke SnapYT: format tunggal MP3 320 kbps
  (~12,5 MB/lagu, dulu Opus 251 ~152 kbps), `expiresInSeconds` 21540 →
  3600 (~1 jam). `parse_audio` gagal serde pada setiap `audio()` meski
  HTTP 200 + `success: true`. 12 dari 14 endpoint lain tidak berubah.
  Perlu agen perbaikan Rust (parsing toleran null / penyesuaian model) —
  belum diputuskan.
- **RUST3 (RUST-CACHE-FALLBACK-REVIEW.md):** TTL/eviksi/fallback
  terverifikasi benar; celah C1 (403/5xx ber-body JSON tidak memicu
  fallback), C2 (tabrakan kunci cache), C3 (cache rusak = gagal keras).
- **RUST4 (RUST-ERROR-HANDLING.md):** 0 panic dari input normal, 1
  `unwrap()` aman; celah C-2 (pesan BridgeError jadi `"v1=404"` di UI).
- **F1 (FALLBACK-F2-LIMITATIONS.md) / F2 (FALLBACK-VERIFY-PLAN.md):**
  audio Lokal gagal live intermiten (kadang lolos, kadang LOGIN_REQUIRED);
  home/search fallback andal; banner hanya di Home.
- **Q1 (FINAL-REVIEW-3.md):** Task 6 BELUM SIAP, Task 7 BELUM SIAP,
  v1.0.0 TIDAK BOLEH dirilis. 16 temuan baru FR3-01–FR3-16; 113 dari 353
  tes (±32%) diprediksi tidak bisa dikompilasi/gagal di setUp.
- **Q3 (DOCS-INDEX.md):** indeks 60 dokumen analisis.
- **Q5 (CROSSCHECK-REPORT.md):** 9 dari 10 klaim kunci TERKONFIRMASI;
  2 kesalahan faktual tim ditemukan (klaim SAM di AUDIT-KOTLIN-DOWNLOAD
  salah; klaim kompatibilitas Compose/Kotlin di AUDIT-KOTLIN-HOME-SEARCH
  salah).
- **Q2 (regression tester): MASIH BERJALAN saat entri ini ditulis** —
  REGRESSION-REPORT-2.md belum ada; angka cargo test akhir + live
  menyusul di commit berikut.
- Koreksi atas draf Q4: laporan Q1/Q3/Q5/F1/F2/RUST2/RUST3/RUST4 SUDAH
  ada (gelombang 5); yang masih kurang hanya Q2.

- Q2 selesai (2026-12-21 ~02:08 WIB, REGRESSION-REPORT-2.md): `cargo test`
  115/0/18 (identik dengan baseline, diverifikasi ulang koordinator
  sendiri: 115 passed, 0 failed, 18 ignored; clippy 0 warning; fmt
  bersih). Live `-- --ignored`: **14 passed / 4 failed** — 3 gagal audio
  ytapi (`invalid type: null, expected u32`, perubahan kontrak server
  terkonfirmasi RUST2/Q2) + 1 gagal `live_local_home_search_audio`
  (LOGIN_REQUIRED, F2). Catatan: D1 mengukur live 13/5 di HEAD yang sama
  — selisih 1 adalah flakiness tes live fallback Lokal (intermiten),
  bukan perubahan kode. Semua 50/50 worker tim 50 SELESAI.

- Perbaikan KRITIS audio ytapi (2026-12-21 ~02:10 WIB, agen RUST-AUDIO):
  endpoint /api/music/audio BERUBAH di server (SnapYT): best.itag null
  (dulu 251 Opus), best = MP3 320 kbps ~12,5 MB/lagu, expiresInSeconds
  3600 (dulu 21540), formats hilang (diganti audio[1]), key baru
  serverAbrStreamingUrl (null). Diverifikasi live 2 lagu. download/v3
  TIDAK berubah (27 format identik, Opus 71 kbps tetap ada).
  Perbaikan (TDD, tes gagal dulu baru implementasi):
  AudioFormat.itag -> Option<u32>; M6 dipertahankan (best.url kosong
  tetap error); threshold refresh 60 dtk terverifikasi masih benar
  dengan expiry 1 jam. Fixture baru core/tests/fixtures/audio-snapyt.json;
  sampel lama audio.json TIDAK diubah. Record UniFFI berubah (itag:
  UInt?) -> .so di-rebuild (arm64 5.759.288 B, armv7 3.981.108 B) +
  binding diregenerasi; Kotlin RustAudioSource memetakan null -> 0.
  Verifikasi: cargo test 121 passed, 0 failed, 18 ignored (+6 tes baru
  audio_snapyt); clippy --all-targets 0 warning; fmt bersih. Live
  -- --ignored: ytapi 13 passed (bridge 6/6, live_api 2/2, filters 4/4,
  cache 1/1); 2 gagal HANYA di audio fallback Lokal (LOGIN_REQUIRED —
  keterbatasan F2 yang diterima, bukan regresi). Sisa: stream kini MP3
  320 kbps (boros kuota vs Opus dulu) dan URL hidup 1 jam — perilaku
  server, bukan pilihan client; serverAbrStreamingUrl belum dipakai.

- Diagnosis daemon Gradle tahap 2 (2026-12-21 03:12 WIB): gate run 03:11
  gagal lagi ("first result empty") meski approval cepat. Temuan dari
  `gradle --no-daemon --debug help`: daemon BENAR-BENAR JALAN (pid 1983,
  port 33763, log di /root/.gradle/daemon/8.9/daemon-1983.out.log — BUKAN
  ~/.gradle, karena Java user.home root adalah /root). Klien TCP connect
  ke 127.0.0.1:33763 BERHASIL, dispatch Build, lalu EOFException setelah
  7 dtk; daemon tidak pernah mencatat koneksi/request apa pun dan mati
  sendiri setelah klien menghapusnya dari registry. Loopback antar-proses
  terverifikasi OK (python: data utuh; Java 2-JVM sedang diuji). Tidak ada
  OOM / error di log daemon. Penyebab pasti belum ketemu — bukan approval,
  bukan loopback putus, bukan daemon gagal start.

- Diagnosis daemon Gradle tahap 3 — PENYEBAB KETEMU (2026-12-21 03:15 WIB):
  tes minimal dua JVM Java (server di 127.0.0.1:45992, klien terpisah)
  GAGAL dengan bersih: klien connect() sukses lalu read() =
  SocketException: Connection reset; server tidak pernah accept.
  Tes yang sama dengan Python (dua proses) LULUS — data utuh.
  Re-run bersih (3 dtk, tanpa jeda approval) mereproduksi hasil yang sama.
  Kesimpulan: socket Java -> Java di loopback RUSAK di VM Muse ini,
  sementara Python -> Python normal. Inilah yang membunuh Gradle: daemon
  jalan sehat tapi pesan Build dari klien tidak pernah sampai (EOF 7 dtk).
  Gradle TIDAK BISA diatasi dengan setting di VM ini — IPC daemon-nya
  selalu lewat socket Java. Jalan keluar: build APK di VPS Boxd (Ubuntu
  normal, loopback Java pasti jalan) atau di PC Windows Malik. Butuh token
  SSH Boxd lagi untuk menyiapkan build di VPS (JDK 17 + Gradle 8.9 +
  Android SDK 35 + NDK + repo).

## GitHub upload (2026-12-21 17:43 WIB)
- Repo: Revxzz/music (publik, dibuat Malik 16:59 WIB). Seluruh 250 file naik:
  236 file teks via konektor Muse (8 commit, batch R1–R5 + diagnosa),
  14 file (.github/workflows/android.yml + 13 biner: 2 .so, gradle-wrapper.jar,
  10 ikon launcher) via upload web di browser Malik.
- Temuan: aplikasi GitHub Muse TIDAK BOLEH menulis file workflow
  (.github/workflows/*) — push besar selalu 403 di create tree; push kecil
  tanpa workflow lolos. File workflow + biner harus lewat web.
- Branch plan/rebuild-2026-12-20 dibuat dari main (commit d4882f5) karena
  workflow hanya trigger di branch itu; commit pemicu ini yang menjalankan
  build APK pertama di Actions.

## Build pertama gagal — compose-bom 2024.12.00 tidak ada (2026-12-21 19:23 WIB)
- Run 50783673996 (commit f5f6eac) gagal di :app:checkDebugAarMetadata:
  `Could not find androidx.compose:compose-bom:2024.12.00` (404 di Google
  Maven + Maven Central) — versi itu memang tidak pernah dirilis; rilis
  Desember 2024 adalah 2024.12.01 (POM 200, material3 1.3.1 = sama seperti
  APK asli). Bukan error kompilasi Kotlin.
- Perbaikan: app/build.gradle.kts compose-bom 2024.12.00 -> 2024.12.01.
  Versi dependensi lain dicek sekilas dan terlihat wajar (media3 1.5.0,
  room 2.6.1, navigation 2.8.4, coil3 3.0.4, okhttp 4.12.1, jna 5.16.0);
  build berikutnya yang membuktikan.

## Build #4 gagal — kurung kurawal ekstra di MoodsScreen.kt (2026-12-21 19:45 WIB)
- Run 50800327859 (commit 72ed41a) gagal di :app:kspDebugKotlin, SATU error
  kompilasi: MoodsScreen.kt:137:1 "Expecting a top level declaration".
  Penelusuran kurung: 29 buka vs 30 tutup — satu `}` ekstra di baris 137,
  setelah penutup MoodsContent. Dihapus; sekarang 29/29, depth akhir 0.
  (Blok error/sections memang berada di dalam `selectedMood?.let` — dibiarkan
  apa adanya, bukan bagian dari perbaikan ini.)
- MoodsScreen tetap tanpa route (temuan lama UX-05) — file tetap dikompilasi
  meski belum dipakai; bukan penyebab gagal.

## Build #5 gagal — NavGraph.kt: onBack () -> Boolean vs () -> Unit (2026-12-21 20:57 WIB)
- Run 50809564238 (commit 4573be0) gagal di :app:compileDebugKotlin, 5 error
  yang sama: "Argument type mismatch: actual type is
  'kotlin.Function0<kotlin.Boolean>', but 'kotlin.Function0<kotlin.Unit>'
  was expected" di NavGraph.kt:262, 278, 294, 336, 371.
  Akar: `val onBack = { navController.popBackStack() }` terinferensi
  () -> Boolean; nilai fungsi yang sudah disimpan TIDAK bisa dikonversi
  Kotlin ke () -> Unit (konversi Unit hanya berlaku untuk lambda literal
  dan referensi fungsi di posisi itu). Semua 5 pemakaian (Artist/Album/
  PlaylistScreen onBack + 2x BackButton) meneruskan val yang sama.
- Perbaikan: `val onBack: () -> Unit = { navController.popBackStack() }`
  (NavGraph.kt:175) + komentar penjelas. Tidak ada pola serupa lain di
  app/src/main/java (satu-satunya pemakaian popBackStack).
- Koreksi atas catatan sebelumnya: kompilasi Kotlin BELUM terbukti oleh CI —
  run #4 gagal di kspDebugKotlin, run #5 lolos ksp tapi gagal di
  compileDebugKotlin. Langkah "Unit tests" memakai continue-on-error,
  jadi suksesnya langkah itu TIDAK membuktikan tes lolos.

## APK PERTAMA JADI + diverifikasi dari Drive (2026-12-22 05:59 WIB)
- Run #6 (50819900172) sukses 21:18 WIB. Artifact diunduh Malik dari GitHub
  ke PC-nya, lalu di-upload ke Google Drive; Muse mengunduhnya dari Drive
  (drive.usercontent.google.com, lewati virus-scan warning) dan memverifikasi:
  SHA-256 b80847e0506c64ec7f5253cb29e073af6a918bc2840ae4871d49311abf2045a0
  COCOK dengan artifact GitHub; zip utuh (testzip OK); 2 APK valid
  (AndroidManifest.xml + META-INF ada, .so sesuai ABI).
- Ukuran (Task 6, pengukuran nyata): app-arm64-v8a-debug.apk 20.567.273 B
  (~19,6 MiB), app-armeabi-v7a-debug.apk 18.789.097 B (~17,9 MiB).
  Keduanya ~4x target ≤5 MB — target GAGAL pada build debug ini.
  Penyebab terbesar (isi APK, tak terkompresi): dex ~33,9 MB total
  (classes.dex 16,9 MB + classes10.dex 10,7 MB + classes11.dex 5,0 MB,
  11 file dex — debug tanpa R8/minify), .so Rust 5,76 MB (arm64, belum
  strip) / 3,98 MB (armv7), JNA ~2,3 MB (semua platform ikut terbungkus).
  Tuas pengecilan: R8/minify (terbesar), strip .so (sudah dikonfig, butuh
  rebuild .so), JNA (buang platform tak terpakai). applicationId
  com.musictoday, versionCode 1, versionName 1.0.0, minSdk 24.
- APK dikirim ke Malik sebagai lampiran chat 2026-12-22 05:59 WIB.
  Unit test Kotlin tetap belum terverifikasi (continue-on-error).

## Optimasi gila — gelombang datar 8 worker (2026-12-22 06:01-06:25 WIB)
Perintah Malik 06:00 WIB ("ok lakukan optimasi gila"). Koordinator + 8 worker
satu gelombang datar, semua selesai, tidak ada yang macet. Commit lokal
(e96cdd5 -> 9ffacd0, tree bersih):
- b437608 UKUR-BUILD baseline; d9cbe49 JNA trim; c986730 cold start;
  62d578a R8 debug; cbb74ad rebuild .so strip; 564e368 audit dex;
  9ffacd0 UKUR-BUILD keadaan akhir. (Entri ledger ini commit penutup.)
- Atribusi campur (tidak ada yang hilang): blok debug R8 di build.gradle.kts
  ikut tersapu ke commit d9cbe49 (shared tree; edit R8 belum ter-commit saat
  worker JNA git add). Isi akhir benar dan lengkap.

### Ukuran (semua angka diukur, kecuali yang ditandai MENUNGGU CI)
- Baseline APK run #6: arm64 20.567.273 B (19,61 MiB), armv7 18.789.097 B
  (17,92 MiB). Breakdown compressed: dex 13.255.134 B (identik kedua ABI;
  uncompressed 33.867.300 B, 11 dex), .so Rust STORED 5.769.384 B (arm64) /
  3.988.360 B (armv7), JNA 714.468 B, resources.arsc 606.780 B.
  versionCode P3 §5.2 LULUS (keduanya versionCode 1, versionName 1.0.0,
  dikonfirmasi ganda: output-metadata.json + aapt2 dump badging).
- .so strip DIUKUR: arm64 5.759.288 -> 3.780.896 B (-34,4%), armv7
  3.981.108 -> 2.413.320 B (-39,4%); total hemat 3.546.180 B. .so lama
  SUDAH STALE (19 Des 19:12; api.rs/local.rs lebih baru). Binding UniFFI
  TIDAK diregenerasi — tetap sinkron 16/16 checksum. .so baru HANYA di
  commit lokal cbb74ad — BELUM di GitHub (biner, menunggu upload browser).
- JNA trim (ESTIMASI dari byte dibuang, bukan build nyata): hemat ~714.468 B
  (~0,7 MB) per APK — arm64 ~19.852.805 B, armv7 ~18.074.629 B. 7 file
  (AIX/Darwin/Win32) dibuang via packaging.resources.excludes.
- R8 MENUNGGU CI: minify+shrinkResources aktif untuk DEBUG (release tetap
  false, tanpa keystore); keep rules divalidasi + 5 perbaikan (P1: keep 5
  POJO Room yang lolos pola *Entity draf lama). Efek ukuran belum terukur.
- Proyeksi MODEL (strip .so + JNA penuh, R8 belum dihitung): arm64
  17.874.413 B (17,05 MiB), armv7 16.506.841 B (15,74 MiB).
- VERDICT JUJUR: target ≤5 MB TIDAK tercapai oleh R8 + strip + JNA + split
  ABI, bahkan bila semuanya sempurna. Setelah strip+JNA, sisa anggaran dex
  (compressed) hanya ~625 KB — dex harus menyusut ~95,3%. Dex compressed
  saja sudah 2,53x target. Jalan keluar (audit dependensi besar-besaran /
  revisi target / arsitektur ulang) perlu keputusan Malik — di luar mandat.
- Dex audit: Compose 43,4% byte kode; Media3 14,2%; Guava transitif 6,4%
  (2.134 kelas); kode aplikasi hanya 2,9%; DEBUG_INFO 3.399.561 B
  (debug-only). NOL dependensi aman baru yang bisa dihapus (semua 21
  dependensi langsung terkonfirmasi dipakai). Koreksi model anggaran:
  dex di-deflate (rasio 39,1%), .so STORED; anggaran dex stored yang benar
  ~1,6 MB (bukan ~3,3 MB) — estimasi R8 P1 (2,2 MB) pun tidak muat.

### CI — push sukses, build GAGAL (penyebab belum diketahui)
- Push 1 batch (9 file teks) ke branch plan/rebuild-2026-12-20: commit
  GitHub b08aabbae77110b5eb6d56dbaff24764511abbe7 (disetujui Malik, tanpa
  retry). Sync record 12 entri.
- Run baru 50923301151 (https://github.com/Revxzz/music/actions/runs/50923301151)
  selesai 23:19:33Z, conclusion FAILURE di "Build debug APK (split per
  ABI)" (~2m48s, gagal cepat). Penyebab pasti TIDAK diketahui — log harus
  dibaca lewat browser Malik. Kemungkinan terkait R8, tapi HARUS dikonfirmasi
  dari log, jangan berspekulasi. Tidak ada artifact (total_count 0) — tidak
  ada angka ukuran APK baru. Unit tests "success" tapi continue-on-error =
  bukan bukti tes lolos.
- TERTINGGAL setelah push: 564e368 (DEX-AUDIT-GILA.md, teks), 9ffacd0
  (SIZE-BEFORE-AFTER.md update, teks), cbb74ad (2 .so strip, BINER —
  menunggu upload browser Malik). CI run 50923301151 masih memakai .so
  lama (fakta, bukan klaim penyebab gagal).

### Temuan penting lain
- JNA: jar 5.16.0 TIDAK mengandung dispatch lib android-* sama sekali dan
  APK tidak punya lib/<abi>/libjnidispatch.so. Bila Native.load JNA butuh
  libjnidispatch.so, panggilan pertama ke Rust core via UniFFI berpotensi
  UnsatisfiedLinkError. Kondisi PRA-EKSISTING (trim tidak memperbaiki /
  memperburuk). Opsi: paketkan libjnidispatch.so Android ke jniLibs, pakai
  AAR JNA, atau migrasi binding ke JNI. Perlu keputusan.
- R8: workflow CI TIDAK meng-upload mapping.txt — perlu ditambahkan, kalau
  tidak crash APK R8 tidak bisa di-deobfuscate. Risiko baru: step "Unit
  tests" bisa gagal karena test debug berjalan di atas class hasil R8.
  Smoke test perangkat (PERF-R8-CONFIG.md §8.2 A-F) belum satu pun
  dijalankan; uji D termasuk restart HP + update dari baseline (R10).
- Cold start: DIKERJAKAN reportFullyDrawn() saat Home tampil + stempel
  Log.d("ColdStart") sementara (core/engine, ditandai hapus sebelum rilis).
  DITUNDA: newWithCache async-init (risiko instance kedua, langgar F1/F4),
  getEngine lazy (dipakai MainActivity di 3 tempat), TTFD request paling
  lambat (perubahan perilaku UI), installSplashScreen (butuh dependensi
  baru), Coil cap/LoadControl (tuning tanpa angka). Semua angka cold
  start/RAM BELUM TERUKUR (tidak ada perangkat).
- Regresi HIJAU: cargo test 136/0/20, clippy 0 warning, fmt bersih, build
  0 warning — baseline (e96cdd5) dan final (9ffacd0) identik. Tidak ada
  kode Rust yang berubah (git diff core/src|tests|Cargo.* kosong).

## Perbaiki kompilasi unit test Kotlin — gelombang 5 worker (2026-12-22 06:38-06:44 WIB)
- Mandat Malik 06:30 "lakukan semaksimal mungkin" + 06:38 "usahakan normal
  nanti pas dijalankan gaada bug": tes tidak cukup hanya kompilasi, harus
  benar-benar LULUS di CI; risiko runtime diselidiki.
- Worker 1 (coroutines-test): penyebab = import extension function hilang
  (setMain/resetMain/runCurrent adalah extension top-level di
  kotlinx.coroutines.test 1.9.0, bukan member). 4 commit (9790031, e4b1ae8,
  14ba8df, 208da88): tepat 7 baris import, 0 perubahan logika. Diverifikasi
  koordinator dari sources 1.9.0 (TestDispatchers.kt:19,33; TestScope.kt:
  95,104,117 — nomor baris cocok).
- Worker 2 (Robolectric): `Robolectric.buildApplication` tidak ada di 4.13
  (0 kemunculan di Robolectric.java sources 4.13; buildActivity/buildService
  masih ada). Commit 1a2c2ac, 1 file: `MusicTodayApp().apply { onCreate() }`
  setelah coreFactory fake dipasang; @Config(application = Application::class)
  dipertahankan. Diagnostik `MatchGroup?` adalah artefak error-recovery
  compiler, bukan tipe nyata.
- Worker 3 (sapu 20 file tes): tidak ada error kompilasi lain. 2 perbaikan:
  f578208 EntityTest (4 asersi bandingkan Song vs List<SongEntity> dari DAO —
  kompil jalan, runtime selalu gagal; tambah `.map { it.toSong() }`);
  c38ec4b FIX-PROD parseLrc di MusicRepository.kt (fraksi 20 digit lolos
  jadi 1999 ms karena take(3) dulu; kini toLongOrNull() dulu baru take(3);
  kontrak LrcHourLikeTimestampTest.angkaRaksasa_*).
- Worker 4 (regresi/review): cargo test 136/0/20, clippy 0, fmt bersih
  (dijalankan sendiri 2x; koordinator verifikasi ulang: 136/0/20, clippy 0,
  fmt bersih). TEMUAN KRITIS: 3 file tes meng-override method FINAL
  `MusicToday` (binding generate: `open class` tapi 0 `open fun`) —
  SharedCoreWiringTest:80,101,141 (audio/download/fallbackActive),
  PlainLyricsFallbackTest:197 (lyrics), RustDownloadUrlProviderTest:51
  (download). Tanpa seam `open`/restrukturisasi, kompilasi CI tetap gagal.
- Worker 5 (risiko JNA): RISIKO NYATA terbukti — jar JNA 5.16.0: 28 lib
  desktop, 0 entri android-* (SHA-1 cocok Maven Central); binding hanya
  memuat lewat Native.load (musictoday_core.kt:384), 0 System.loadLibrary
  lain; Native.<clinit> memicu loadNativeDispatchLibrary → di Android cari
  android-<arch> → UnsatisfiedLinkError di panggilan Rust pertama.
  Perbaikan commit c2f8663: JNA jar → `5.16.0@aar` (AAR resmi SHA-1 cocok,
  berisi jni/arm64-v8a + armeabi-v7a/libjnidispatch.so 168.328/126.496 B;
  classes.jar AAR 0 resource native). Dampak +~168/+~126 KB per APK.
  Binding tidak disentuh, tidak ada file biner baru. (Catatan: perubahan
  build.gradle.kts ini adalah mandat terpisah dari koordinator atas
  instruksi tambahan Malik, BUKAN pelanggaran aturan FIX-PROD gelombang
  4 worker — worker 4 keliru menandainya karena tidak tahu worker 5 ada.)
- TINDAK LANJUT: worker 6 dikirim 06:45 WIB untuk blokade final-override
  (opsi A: fake implementasikan MusicTodayInterface bila production
  mengizinkan; opsi B: tambah `open` hanya pada 4 method itu di binding
  generate sebagai FIX-PROD + peringatan regenerate). Belum selesai saat
  entri ini ditulis.
- Status: 9 commit lokal sejak 1031a05 (HEAD c38ec4b), tree bersih, BELUM
  di-push — menunggu worker 6, baru main agent push + baca log CI.
  Yang masih butuh CI: kompilasi :app:compileDebugUnitTestKotlin, eksekusi
  + kelulusan semua tes, build sukses dengan @aar, APK berisi
  lib/<abi>/libjnidispatch.so. Yang butuh perangkat: panggilan Rust pertama
  tanpa UnsatisfiedLinkError; semua angka cold start/RAM.

## Worker 6 — blokade final-override diperbaiki (2026-12-22 06:45-06:47 WIB)
- Opsi B dipilih (terbukti production butuh class konkret `MusicToday`:
  RustMusicRepository.kt:207, RustAudioSource.kt:83,
  RustDownloadUrlProvider.kt:31, MusicTodayApp.kt:59,110 — opsi A butuh
  refactor produksi, bukan minimal).
- Commit e9d3184 FIX-PROD: `open` ditambah HANYA pada 4 method di binding
  generate (audio:1701, download:1735, fallbackActive:1769, lyrics:1802)
  + komentar MANUAL PATCH + PERINGATAN regenerate di atas `open class
  MusicToday`. 10 method lain tetap final. Logika binding tidak diubah.
  Diff binding: 14 insertions, 4 deletions — diverifikasi koordinator.
- Commit 8bcd9d9: docstring 3 file tes diperbaiki (klaim "tanpa final"
  yang salah diganti klaim benar). Sweep akhir: hanya 3 subclass
  MusicToday(NoPointer), 5 situs override, semua kini meng-override method
  open; tidak ada klaim "tanpa final" tersisa.
- Status akhir gelombang: 11 commit lokal sejak 1031a05 (HEAD 8bcd9d9 +
  ledger 4b990ed → HEAD akhir setelah entri ini), tree bersih, BELUM
  di-push. Yang masih butuh CI: :app:compileDebugUnitTestKotlin hijau
  (khususnya 3 file fake tanpa error final-override), testDebugUnitTest
  hijau, build sukses dengan @aar, APK berisi lib/<abi>/libjnidispatch.so.

## Build R8 BERHASIL + tes diperbaiki (2026-12-22 ~06:47 WIB)
- CI run 50926788960 (commit 9f6ca40, fix R8 -dontwarn java.awt.**) SUCCESS
  semua langkah hijau. Artifact "musictoday-debug-apks" 16.831.391 B
  (~16,1 MB), turun dari 32.388.169 B (~30,9 MB) = -48%.
  SHA-256 03755be7820f7b08044bd4fb3f92e16ccd6ae5c749adb47786951b0ce27e280d,
  kedaluwarsa 2027-03-21. Ukuran per APK BELUM diukur (butuh unduh artifact
  lewat browser Malik + Drive seperti sebelumnya).
- Gelombang perbaiki tes selesai 06:47 WIB (koordinator + 6 worker, lokal
  1031a05 -> c953562, 12 commit, tree bersih; diverifikasi Muse: cargo test
  136/0/20, clippy 0, fmt bersih; diff binding hanya 4x `open` + komentar;
  parseLrc perbaiki overflow fraksi; JNA jar -> 5.16.0@aar agar
  libjnidispatch.so Android ikut terpaket; import coroutines-test 7 baris;
  EntityTest 4 asersi dipetakan ke Song; Robolectric.buildApplication
  diganti instansiasi langsung + onCreate()).
  Push ke GitHub sukses (commit 7739b27); CI run 50931044121 BERJALAN —
  run ini yang membuktikan kompilasi tes + tes lulus + build R8 + AAR.
- Mandat Malik 06:38 WIB: "usahakan normal nanti pas dijalankan gaada bug"
  — target tes bukan cuma kompilasi tapi benar-benar lulus di CI.

## APK R8 diverifikasi dari file Malik (2026-12-22 07:05 WIB)
- File musictoday-debug-apks__4__0_fekp.zip (16.831.391 B) = artifact run
  50926788960 (commit 9f6ca40): SHA-256 03755be7... COCOK, zip utuh.
- Ukuran per APK (Task 6, R8): arm64-v8a 10.905.018 B (~10,4 MiB, -47,0%
  dari 20.567.273 B), armeabi-v7a 9.537.446 B (~9,1 MiB, -49,2% dari
  18.789.097 B). Masih ~2x target ≤5 MB (arm64 2,08x, armv7 1,82x).
  Dex 11 -> 2 file (stored 33,9 MB -> 15,25 MB, compressed 13,26 MB ->
  6,56 MB); .so strip terkonfirmasi di dalam APK; arsc 606.780 -> 335.396 B.
- PERINGATAN: kedua APK ini TIDAK mengandung libjnidispatch.so (build ini
  sebelum fix AAR JNA di commit 7739b27) — risiko crash UnsatisfiedLinkError
  di panggilan pertama ke Rust core. Malik ditanya: kirim APK ini sekarang
  atau tunggu build run 50931044121 (sudah berisi AAR).

## APK perbaikan diverifikasi dari file Malik (2026-12-22 07:10 WIB)
- File musictoday-debug-apks__5__1_wpf1.zip (16.920.293 B) = artifact run
  50931044121 (commit 7739b27): SHA-256 a1e3ab0c... COCOK, zip utuh.
- Ukuran per APK: arm64-v8a 11.085.727 B (~10,6 MiB), armeabi-v7a
  9.669.005 B (~9,2 MiB). Masih ~2x target ≤5 MB (arm64 2,11x, armv7 1,84x).
- libjnidispatch.so TERKONFIRMASI ADA di kedua APK: arm64 168.328 B,
  armv7 126.496 B — fix JNA AAR terbukti masuk; risiko crash
  UnsatisfiedLinkError di panggilan pertama ke Rust core tertutup.
  .so strip terkonfirmasi (3.780.896 / 2.413.320 B); dex 2 file.
- APK dikirim ke Malik sebagai lampiran chat. Bukti tes unit benar-benar
  lolos masih dibaca browser Malik dari log langkah Unit tests (status
  "success" tidak cukup karena continue-on-error).

## Perbaiki kompilasi PlayerViewModelTest (7 error terakhir, 2026-12-22 07:16 WIB)
- Log CI run 50931044121 dibaca browser Malik: :app:compileDebugUnitTestKotlin
  GAGAL, 0 tes dieksekusi — status "success" menipu karena continue-on-error.
  Tersisa 7 error di 1 file PlayerViewModelTest.kt; 4 file lain sudah beres.
- Akar masalah (diverifikasi terhadap sources jar coroutines-test 1.9.0):
  UnconfinedTestDispatcher BUKAN kelas melainkan fungsi factory top-level
  yang mengembalikan TestDispatcher (impl privat); pemakaian sebagai tipe di
  return type baris 238 gagal resolve, dan 6 error dispatcher.scheduler
  adalah kaskade dari tipe error itu. TestDispatcher.scheduler adalah API
  resmi (abstract val), jadi pemakaian .scheduler tidak diubah.
- Perbaikan (commit lokal 04b4392, 1 file, +2/-1): return type
  Pair<PlayerViewModel, UnconfinedTestDispatcher> -> Pair<PlayerViewModel,
  TestDispatcher> + import TestDispatcher. Rust tidak tersentuh (cargo test
  136/0/20 diverifikasi ulang oleh Muse). Pembuktian kompilasi Kotlin hanya
  bisa lewat CI setelah push.

## Perbaiki 13 tes gagal + hang runTest (gelombang 07:34 WIB, commit 65b5f11)
- Log live run 50933865595 (dibaca browser Malik 07:34 WIB): kompilasi tes
  BERHASIL pertama kalinya; tes jalan, minimal 13 GAGAL (EntityTest 2,
  HomeViewModelTest 5, LibraryViewModelTest 6); langkah tes tampak macet
  setelah baris log 134 (>3 menit tak maju).
- Klasifikasi (disiapkan koordinator + 4 worker, diverifikasi Muse dari
  diff + cargo test 136/0/20; tidak ada assertion yang dihapus/dilemahkan):
  * EntityTest 2x TES SALAH: versi DB via refleksi anotasi @Database
    (retensi BINARY -> selalu null) diganti PRAGMA user_version (tetap
    menuntut 2); hitungan tabel mengecualikan android_metadata (tetap 7).
  * HomeViewModelTest 5x BUG APLIKASI (satu akar): exception home() dari
    blok async membatalkan Job induk -> state macet di Loading, bukan
    Error. Perbaikan: exception ditangkap di dalam async, dibawa sebagai
    Result, getOrThrow() di dalam try; CancellationException asli tetap
    diteruskan. Tes tidak diubah.
  * LibraryViewModelTest 6x HARNESS SALAH: DAO Room berjalan di thread
    nyata tak terlihat TestScheduler, advanceUntilIdle kembali terlalu
    dini. Diganti awaitLoaded/awaitReload (StateFlow.first isLoading).
    + MusicDao: ORDER BY addedAt DESC, rowid DESC (tie-break milidetik).
  * Hang: tearDown PlayerViewModelTest kini membatalkan viewModelScope VM
    terakhir — watcher posisi while(true)+delay(500) membuat runTest tak
    pernah idle. Loop produksi tidak diubah.
- Pembuktian akhir lewat CI setelah push (commit 65b5f11).

## Crash saat buka + tidak ada gambar (APK v3, laporan Malik 08:03-08:11 WIB; diagnosis + perbaikan 08:23 WIB, commit d55c116 + e819a4b)
- Laporan Malik: APK arm64 v3 crash LANGSUNG tanpa layar apa pun; "apk blm
  ada gambar juga"; perintah: fix semua sampai siap pakai.
- Diagnosis (koordinator + 7 worker, diverifikasi Muse):
  * Crash paling mungkin: JNA 5.16.0 SIGSEGV di JNI_OnLoad pada Android 15
    page size 16 KB (upstream issue #1647, diperbaiki di JNA 5.17.0;
    gejala persis: loadLibrary tampak ok lalu Fatal signal 11 di
    libjnidispatch.so). Semua cek statis lolos (.so valid, align 16 KB,
    tanpa TEXTREL, checksum binding vs .so 17/17) — bug runtime yang tak
    terlihat dari ELF. BELUM TERBUKTI: HP Malik harus Android 15 + 16 KB
    page (butuh model HP / versi Android / logcat untuk memastikan).
  * Cacat struktural TERBUKTI dari kode: createSharedCore() hanya catch
    (e: Exception); UnsatisfiedLinkError dkk. adalah Error yang lolos dan
    membunuh launch; fallback MusicToday() berada DI LUAR try.
  * Gambar TERBUKTI dari dex (diverifikasi ulang Muse: 0 refs coil3/network,
    hanya fetcher lokal): Coil 3 TIDAK menyertakan network fetcher;
    proyek hanya depend coil-compose:3.0.4 — semua cover art remote gagal
    diam-diam di 9 call site tanpa placeholder/error. Ikon launcher BUKAN
    rusak (ic_launcher.png ada di 5 densitas; desainnya saja generik).
- Perbaikan d55c116 (3 file): JNA 5.16.0@aar -> 5.17.0@aar (HTTP 200 Maven
  Central, diverifikasi Muse); createSharedCore() kembalikan MusicToday?
  dengan catch (Throwable) per percobaan, fallback di dalam try sendiri;
  onCreate() bungkus akuisisi core dalam try/catch Throwable; sharedCore
  nullable + isCoreAvailable; mode terdegradasi dengan
  UnavailableMusicRepository/AudioSource/DownloadUrlProvider (melempar
  IllegalStateException berbahasa Indonesia; semua pemanggil sudah
  menangkap Exception); MediaSession.Builder.build() dibungkus try/catch.
  Diverifikasi Muse: diff dibaca penuh; interface lengkap (9 method
  abstrak MusicRepository + default ter-cover; AudioSource/DownloadUrl-
  Provider lengkap); sharedCore hanya dibaca SharedCoreWiringTest.
- Perbaikan e819a4b (9 file): tambah coil-network-okhttp:3.0.4 (HTTP 200
  Maven Central); 9 call site AsyncImage dapat placeholder + error
  ColorPainter(surfaceVariant); smallThumbnail() abaikan URL kosong.
  Diverifikasi Muse: diff dibaca penuh.
- Yang TIDAK diubah: ExoPlayer.Builder.build() di getEngine (membuatnya
  nullable merembet ke NavGraph + semua ViewModel; tidak bisa dibuktikan
  aman); ikon launcher (butuh desain ulang, bukan bug).
- Kompilasi Kotlin HANYA bisa dibuktikan CI (Gradle tidak jalan di VM
  ini); cargo test 136/0/20 (koordinator; Rust tidak tersentuh kedua
  commit ini). Tidak ada tes yang dilemahkan.
- Pembuktian akhir: push kedua commit ini, pantau CI run berikutnya
  (APK baru berisi JNA 5.17.0 + fetcher Coil + perbaikan 13 tes).

## 2026-12-22 — Build ceb2e1a2 gagal 2x: plugin KSP tidak ter-resolve (Central 429)
- CI run 50949295999 (commit ceb2e1a2) GAGAL dua kali dengan pola identik
  (attempt #1 08:56–08:58 WIB, attempt #2 10:21–10:23 WIB; masing-masing
  ~75 detik–1,5 menit): step 7 "Build debug APK" gagal ~13–14 detik;
  step 1–5 success; step 6 "Unit tests" tercatat success tapi memakai
  continue-on-error dan total run terlalu singkat — tes tidak sempat jalan.
- Error (dibaca dari log via Chrome Malik, attempt #1 10:18–10:20 WIB dan
  attempt #2 10:39–10:42 WIB): `Plugin [id: 'com.google.devtools.ksp',
  version: '2.1.0-1.0.29', apply: false] was not found` di
  build.gradle.kts baris 2; tidak ada task Gradle yang jalan; log TIDAK
  memuat penyebab transport (0 "Caused by", 0 "429"/timeout/TLS — Gradle
  tidak mencatat fetch repositori pada verbosity default).
- BUKAN salah kode: build.gradle.kts + settings.gradle.kts IDENTIK antara
  503bac9c (tes jalan) dan ceb2e1a2; artefak KSP 2.1.0-1.0.29 ADA —
  marker POM + symbol-processing-gradle-plugin (POM + JAR) HTTP 200 di
  Maven Central dan Gradle Plugin Portal (diverifikasi Muse 10:20 WIB).
- Dugaan terkuat: Maven Central membatasi (HTTP 429) runner GitHub Actions
  — pola ini dilaporkan proyek lain pada Des 2026 (Gradle gagal resolve
  plugin dari runner pool karena Central 429). Status resmi Plugin Portal:
  Operational, tanpa outage.
- Perbaikan (commit 03f544d, settings.gradle.kts saja): pluginManagement
  mengutamakan gradlePluginPortal() (semua plugin ada di sana), lalu
  google(), lalu mirror resmi Google untuk Maven Central
  (maven-central.storage-download.googleapis.com/maven2), lalu
  mavenCentral(); dependencyResolutionManagement memakai urutan yang sama
  (google, mirror, Central). Mirror diverifikasi berisi artefak KSP
  (marker + JAR, HTTP 200). Bila build tetap gagal dengan error yang sama,
  penyebabnya bukan Central — langkah berikut: log --info atau cache
  dependensi (gradle/actions/setup-gradle).

## 2026-12-22 — Gelombang 50 agent: hang terpecahkan + sapu bug + audit ukuran
- Koordinator c52ce57b + 50 worker, satu gelombang datar, selesai 13:01 WIB:
  52/52 tuntas, 49 komit lokal di atas eb97e89, HEAD ea81abb (belum di-push).
  Cargo test 142/0/20 (diverifikasi Muse sendiri; dulu 136/0/20),
  clippy 0, fmt bersih (1 diff api_parsing.rs diperbaiki sebelum push).
  Kotlin @Test 453 di 32 file (dihitung koordinator). Kompilasi Kotlin
  HANYA bisa dibuktikan CI.
- AKAR HANG TERBUKTI (E1/E2/E5/E6, 4 verifikasi independen): watcher posisi
  PlayerViewModel (while(true)+delay(500)) menjerat cleanup runTest 1.9.0
  (advanceUntilIdleOr tanpa batas di finally, di luar timeout 60 dtk);
  patch tearDown 65b5f11 tidak pernah jalan karena runTest tidak kembali.
  Perbaikan utama cd18f73 (A4): runVmTest membatalkan viewModelScope DI
  DALAM badan tes (55/55 + 6/6 tes). Pendukung: f031329 (E3, deadline
  dinding 30 dtk untuk awaitLoaded/awaitReload), 897ec6e (A1, tes gagal
  pakai stub FailingLibraryRepository — premis closed-DB SALAH, terbukti
  dari sumber AOSP: close() lalu getWritableDatabase() membuka ulang DB
  kosong), ea81abb (E6, LocalPlaylistViewModelTest: dispatcher diikat ke
  testScheduler + tunggu berdeadline; 5 kegagalan + stall ~5 mnt di run
  berikutnya bila tidak diperbaiki). Run berikutnya WAJIB memuat keempat
  komit ini; bila tetap macet di titik yang sama, butuh thread dump jstack
  + artefak TEST-*.xml (perubahan workflow).
- Tes gagal init_gagalMemuat_errorBukanCrash: BUG TES, bukan bug aplikasi
  (lihat atas); kedua assert dipertahankan, LibraryRepository +
  getFavorites() dijadikan open semata untuk testability.
- Bug runtime HIGH yang diperbaiki (paket C): tap lagu lain tidak ganti
  lagu (C1, setQueue menimpa currentSongId sebelum cek); tombol Unduh +
  retry terbatas (C5); tap playlist lokal mati (C8); MoodsScreen mati
  (C10); 2 bug racun cache (C11, Rust: entri rusak/salah-bentuk jadi miss,
  bukan gagal keras — fallback ytapi→Lokal terverifikasi HIDUP L4);
  audio focus + metadata notifikasi (C12). Lihat laporan koordinator
  untuk daftar lengkap 49 komit.
- Ukuran APK (paket B): dex terkompresi 6.562.603 B (1,25x target — angka
  lama 13.255.134 B adalah pra-R8). Target ≤5 MB: GAGAL, terverifikasi —
  trim aman yang teridentifikasi hanya ratusan KB (B11: hapus keep
  serialization, −257 class, keep ServiceLoader Coil). Keputusan target
  masih menunggu Malik.
- BLOKIR RILIS — .so STALE: Rust berubah (C9 konstanta, C11 cache, A7
  parsing) tapi .so di repo masih build lama; perbaikan Rust TIDAK akan
  sampai ke APK tanpa rebuild + upload via browser Malik. NDK ada di
  /home/hatch/android-sdk/ndk/27.2.12479018 — rebuild dengan cargo-ndk
  lalu upload via browser, baru push berikutnya memuatnya.
- Koreksi: prediksi B6 (coil-network-okhttp gagal resolusi) kemungkinan
  salah — run #15 mengeksekusi tes; klaim B7 "R8 tidak aktif" salah
  (shrinking aktif); klaim "hang sudah diperbaiki 65b5f11" dibantah.
- Masih butuh CI: kompilasi Kotlin + 453 tes; perbaikan KSP belum teruji
  (run #15 dibatalkan sebelum step 7). Masih butuh perangkat: smoke test,
  cold start + RAM. Workflow (timeout 20 mnt, upload mapping/usage/XML,
  hapus continue-on-error) masih menunggu perubahan via browser Malik.

## 2026-12-22 — Run #16 GAGAL: 1 error kompilasi PlaybackService.kt:461 (KSP SUDAH LOLOS)
- Run #16 (50988019805, head d4bb9265, 13:14 WIB, gagal 1m43s): BUKAN error
  KSP — plugin KSP teresolusi (:app:kspDebugKotlin UP-TO-DATE). Perbaikan
  KSP (Plugin Portal + mirror Google) TERBUKTI bekerja. Gagal di
  :app:compileDebugKotlin, SATU-SATUNYA error:
  `PlaybackService.kt:461:9 'availableCommands' overrides nothing`.
  Step 6 (tes) gagal di compile yang sama — 0 tes tereksekusi.
- Penyebab: C12 (889c01f) memakai `override val availableCommands` di
  `SessionPlayer : ForwardingPlayer`. `ForwardingPlayer` media3-common
  1.5.0 mendeklarasikan `getAvailableCommands()` sebagai METODE Java
  (terverifikasi dari sources jar Google Maven) — bentuk `val` ditolak
  kompiler Kotlin. Perbaikan: `override fun getAvailableCommands()`
  (signature Java persis); `addIf` + `buildUpon()` terverifikasi ada di
  1.5.0. Pemanggil Kotlin tetap bisa memakai properti `availableCommands`.
  Kompilasi Kotlin HANYA bisa dibuktikan CI.
- Upload .so via browser Malik: arm64 SELESAI (commit dc49490, 13:23 WIB);
  armv7 + 2 PNG masih antre saat laporan ini ditulis. Run #16 tidak
  memuat .so baru (dc49490 datang sesudah d4bb9265).

## 2026-12-22 — Run #21 GAGAL di R8: missing class coil3.PlatformContext (perbaikan -dontwarn tertarget)
- Run #21 (50992447901, head 7f55294, 13:43 WIB): kompilasi + KSP lolos,
  453 tes jalan penuh tanpa hang (5 gagal PlayerViewModelTest), lalu
  :app:minifyDebugWithR8 GAGAL dengan SATU-SATUNYA missing class:
  `coil3.PlatformContext` (raw log baris 548; 4 sebutan, semua class
  yang sama). Klaim "duplicate class coil 3.3.0" / "missing coil3
  classes" jamak dari laporan browser lama PALSU — abaikan.
- Penyebab: PlatformContext adalah typealias untuk android.content.Context
  di Coil 3 — classes.jar coil-core-android-3.0.4.aar hanya memuat
  coil3/PlatformContextKt.class, TIDAK ADA coil3/PlatformContext.class.
  Referensi dari bytecode OkHttpNetworkFetcher adalah phantom R8; runtime
  aman (typealias = Context). Perbaikan: `-dontwarn coil3.PlatformContext`
  BERTARGET di app/proguard-rules.pro §5.6 (pola sama seperti
  -dontwarn java.awt.** §5.1, run 50923301151). TIDAK ada -dontwarn
  global / -ignorewarnings. R8 hanya bisa dibuktikan CI (run berikutnya).

## 2026-12-22 — Run #21: 4 tes PlayerViewModelTest diperbaiki (Worker 2) — SEMUA BUG TES, bukan bug aplikasi
- Run #21 (50992447901, head 7f55294): 5 tes gagal, semua AssertionError di
  PlayerViewModelTest.kt:248 (baris definisi runVmTest — BUKAN lokasi assert
  sebenarnya). Raw log tidak memuat pesan assert / XML laporan, jadi lokasi
  assert dipastikan dari penelusuran kode (badan tes + PlayerViewModel +
  PlayerRepository), bukan dari nomor baris log. Tes ke-5
  (memuatGagalMenampilkanPesanErrorIndonesiaBukanCrash) BUKAN bagian ini.
- (1) nextTanpaArgumenDiUjungAntreanBenarBenarMenghentikanPlayback — BUG TES:
  mengassert stopCalls == 1, padahal next() pertama SUDAH stop sekali
  (nextWithStream → nextInternal menghentikan lagu yang sedang jalan sebelum
  memutar lagu berikut — perilaku yang didokumentasikan di KDoc
  PlayerViewModel.next(id)), lalu next() kedua di ujung antrean stop sekali
  lagi (PlayerRepository.step, stop=true). Total benar = 2. Bukti silang:
  tes saudara nextTanpaArgumenDiUjungAntreanRepeatOffMenghentikanPlayback
  (alur sama, tanpa assert stopCalls) LOLOS di run #21 — jadi advance +
  isPlaying=false di ujung antrean sudah benar; satu-satunya assert yang
  bisa gagal di sini adalah stopCalls. Perbaikan: assertEquals(2, ...) +
  komentar pembenaran; TIDAK ada assert dihapus/dilonggarkan.
- (2–4) next/previous/onSongFinished …DenganTrackMetaMiss_hanyaSatuPanggilanAudio
  — BUG TES (ketiganya, pola sama): tes memegang `val repo = threeSongRepo()`
  lalu membuat VM lewat `newQueueViewModel(playerRepo)`, padahal helper itu
  membuat threeSongRepo() SENDIRI (baris ~625–628) dan membuang repo yang
  dipegang tes. Akibatnya `repo.audioCalls` yang diassert selalu [] — VM
  tidak pernah memakai instansi repo itu — jadi assert
  `assertEquals(listOf("song-2"), repo.audioCalls)` pasti gagal, sementara
  assert judul/isPlaying/audioSource.calls (yang memakai objek bersama)
  lolos. Bukti silang: tes saudara nextTanpaArgumenDenganTrackMetaAda_
  tetapSatuPanggilanAudio (memakai newViewModel(repo, playerRepo)) LOLOS.
  Perbaikan: ketiga tes memakai `newViewModel(repo, playerRepo)` supaya VM
  memakai repo yang dipegang tes; helper newQueueViewModel tidak diubah
  (pemakai lain tidak memegang repo). Setelah perbaikan, jejak tiap tes
  lengkap: next kedua di (2) mem-prefetch song-3 → audioCalls
  [song-2, song-3]; (3) dan (4) tetap [song-2].
- TIDAK ada perubahan kode produksi: advance()/previous()/onSongFinished()
  + peek/prefetch/nextWithStream + sinkronisasi orderPos di
  PlayerRepository.playInternal sudah benar (posisi antrean maju lewat
  playInternal, bukan hanya lewat step()).
- BELUM TERBUKTI lolos: Gradle tidak bisa jalan di VM ini (blocker socket
  Java→Java, temuan 2026-12-21) — pembuktian hanya CI run berikutnya.

## 2026-12-22 — Run #21: 1 dari 5 tes gagal diperbaiki (Worker 3) — kolektor I2 menimpa error muat lagu
- Tes: `memuatGagalMenampilkanPesanErrorIndonesiaBukanCrash`
  (PlayerViewModelTest.kt:356). Run #21: AssertionError di frame runVmTest
  (:248) — pesan assert TIDAK ada di raw log, jadi penyebab dipastikan
  dari penelusuran kode, bukan dari pesan XML (XML laporan tes tidak ada
  di repo). Klasifikasi: BUG APLIKASI, bukan tes yang salah — tes
  meng-assert perilaku yang memang dimaksud ("Muat info lagu; gagal →
  pesan error, bukan crash") dan TIDAK diubah sama sekali.
- Akar masalah (deterministik di bawah UnconfinedTestDispatcher):
  `PlayerViewModel.init` memanggil `load()` dulu — `repository.audio(id)`
  melempar `RuntimeException("API mati")`, catch menyetel
  `error = "Gagal memuat lagu. Periksa koneksi lalu coba lagi."` — lalu
  kolektor I2 yang diluncurkan sesudahnya langsung menerima emisi awal
  `playbackError` (= `null`, nilai awal StateFlow) dan tanpa syarat
  menyalinnya ke `uiState.error`, MENGHAPUS error muat lagu yang baru
  diset. Tes membaca state → `assertNotNull(state.error)` gagal.
  Di produksi dengan dispatcher nyata urutannya kebetulan aman (load
  selesai setelah emisi awal), tapi cacatnya laten: emisi null apa pun
  dari playbackError (mis. play sukses di background setelah load gagal)
  bisa menghapus error muat lagu yang sedang tampil.
- Perbaikan (produksi, PlayerViewModel.kt init, ~baris 267-297): kolektor
  I2 HANYA memiliki error playback — ia mengingat `lastPlaybackError`
  terakhir yang diterapkannya; emisi null hanya menghapus `uiState.error`
  bila error yang tampil memang error playback itu, bila tidak dibiarkan
  (error muat lagu selamat). Emisi non-null tetap menampilkan error
  playback seperti dulu (tes I2 734/756 tidak berubah perilakunya).
  KDoc I2 diperbarui dengan aturan kepemilikan ini.
- Harness runVmTest BUKAN penyebab: `finally` membatalkan viewModelScope
  SETELAH `body()` selesai (setelah semua assert) — sebelum cleanup
  `advanceUntilIdleOr` runTest, bukan sebelum badan tes; bila harness
  yang salah, gejalanya CancellationException/hang, bukan AssertionError.
  Bukti: run #21 jalan penuh 2m35s tanpa hang (perbaikan cd18f73
  terbukti), 448 tes lain dengan harness yang sama lolos, ke-5 gagal
  semuanya AssertionError di assert — bukan di cleanup.
- TIDAK disentuh: 4 tes lain (next/previous/onSongFinished TrackMetaMiss
  + next di ujung antrean) — tugas worker lain; file tes tidak diubah;
  tidak ada assert yang dihapus/dilonggarkan.
- BELUM TERBUKTI: kompilasi + lolos tes HANYA bisa dibuktikan CI
  (Gradle tidak bisa jalan di VM ini; tidak ada kotlinc lokal). Perlu
  run CI berikutnya.

## Gelombang rombak total 2026-12-22

- Latar (fakta dari handoff koordinator, BELUM ada di LEDGER base 48da0bd —
  bagian ini ditulis worker H4, 2026-12-22 ~21:10 WIB):
  * Run #22 (50996028467, commit 76d46257 = base 48da0bd di sini) SUCCESS;
    tes Kotlin 0 FAILED (terverifikasi dari raw job log, 420 baris);
    artefak musictoday-debug-apks 16.986.189 B, sha256 ab84059a… (cocok).
  * APK v4 dikirim ke Malik 20:20 WIB (arm64 ~10,6 MB, armv7 ~9,3 MB;
    libjnidispatch.so ada di keduanya; libmusictoday_core.so cocok
    dengan .so hasil rebuild).
  * Malik lapor 20:37 WIB: v4 TETAP crash saat dibuka. Artinya crash
    BUKAN (hanya) jalur native-load — perbaikan JNA 5.17.0 + catch
    Throwable + degraded mode sudah ada di v4 dan crash tetap terjadi.
  * Yang MASIH BELUM ADA: logcat, model HP, versi Android, dan ukuran
    page size perangkat Malik (sudah diminta 20:37 WIB, belum diterima).
    Tanpa itu, akar crash v4 BELUM TERBUKTI — semua diagnosis di bawah
    ini adalah hipotesis yang harus dibuktikan di CI/perangkat.
- Tujuan gelombang: rombak total jalur startup + crash-safety agar APK
  bisa dibuka di perangkat Malik; bukan sekadar satu perbaikan lagi di
  jalur yang sudah diperbaiki. Hasil tiap worker dibuktikan lewat CI
  (kompilasi Kotlin + tes) dan/atau perangkat; klaim tanpa bukti tidak
  dicatat sebagai selesai.
- Pembagian 50 worker, kelompok A–H (satu gelombang datar):
  * Rincian tugas per worker TIDAK ada di base ini dan TIDAK dikarang
    di sini — koordinator yang menetapkan dan melengkapi statusnya.
  * Yang diketahui H4 dari worktree yang sudah ada: kelompok H mencakup
    worker h2, h3, h4, h5 (branch wave/h2, wave/h3, wave/h4, wave/h5).
    Tugas masing-masing worker H2/H3/H5 di luar kewenangan H4; status
    mereka TIDAK dicatat di sini.
  * H4 (bagian ini + docs/ROMBAK-TOTAL-2026-12-22.md): dokumentasi
    gelombang — selesai di worktree wave/h4 (commit menyusul di bawah).
- Status per kelompok: BELUM DIKETAHUI H4 — koordinator melengkapi
  setelah tiap worker lapor (commit hash + level bukti L1–L4).
  Jangan membaca bagian ini sebagai "semua kelompok selesai".
- Yang sudah diperbaiki SEBELUM gelombang ini (jangan diulang tanpa
  alasan baru; detail di bagian "Crash saat buka + tidak ada gambar
  (APK v3)" di atas): JNA 5.17.0@aar; createSharedCore catch Throwable
  + degraded mode (sharedCore nullable, UnavailableMusicRepository /
  AudioSource / DownloadUrlProvider); MediaSession.Builder try/catch;
  coil-network-okhttp:3.0.4 + placeholder di 9 call site;
  R8 -dontwarn java.awt.** + coil3.PlatformContext; 5 tes
  PlayerViewModelTest run #21; hang runTest (cd18f73 / f031329 /
  897ec6e / ea81abb).
- Aturan gelombang (dari instruksi koordinator): worktree sendiri per
  worker, commit lokal, JANGAN push; JANGAN sentuh .github/workflows/*;
  JANGAN commit .so; JANGAN ubah base URL https://yt.apime.cyou;
  JANGAN lemahkan tes; diff kecil, jangan reformat baris tak terkait.
- Bukti yang masih dibutuhkan gelombang ini: (1) CI hijau untuk tiap
  commit yang menyentuh Kotlin (Gradle rusak di VM — kompilasi Kotlin
  hanya terbukti lewat CI); (2) APK hasil CI dibuka di perangkat Malik
  tanpa crash + logcat bila masih crash; (3) cargo test tetap
  142/0/20 bila ada worker menyentuh Rust.

### Integrasi gelombang (2026-12-22, cabang `wave/integrasi-rombak-total`)

- Metode: cherry-pick urutan A → B → C → D → E → F → G → H dari base
  48da0bd, tiap konflik diselesaikan manual dengan membaca kedua sisi.
  50 commit cherry-pick + 3 commit perbaikan integrator + 1 commit
  H5. Commit LOKAL saja; tidak ada push dari integrator.
- HEAD integrasi: `fdbaad2` (H5). Total diff vs base: 172 file,
  +21.465/−544 (termasuk 62 file tes; 753 anotasi `@Test` di tree,
  base 453 → gelombang +300 — klaim worker 468/475 SALAH, lihat h5.md).
- Keputusan arsitektur (alasan lengkap di tiap fragment
  `docs/ledger-wave/*.md` + commit integrasi):
  * (a) Init core: **A11** (lazy-getter + buildCore()) menang atas E1
    (CoreHolder Deferred). Alasan: tes kontrak G3 ditulis untuk teks/
    perilaku A11; A11 langsung menarget crash-on-launch (isolasi per
    langkah + retry terlihat); maksud E1 (init core di luar onCreate)
    tetap terpenuhi — langkah CORE jalan di LaunchedEffect pada
    Dispatchers.Default. **E1 DIBUANG seluruhnya** (produksi +
    AsyncCoreInitTest); adaptasi SharedCoreWiringTest/CoreUnavailableTest
    E1 tidak diambil. Maksud A1 (guard per langkah), E2 (guard provider),
    A9 (ImageLoader Factory), E4 (stempel) diterapkan ulang di atas A11.
  * (b) Guard getEngine: A3 + bagian unik A7 (hapus fallback
    `RustAudioSource()` tanpa argumen). Duplikasi A7-1 tidak diambil.
  * (c) Crash log: **A12 menang** (`last-crash.txt`, satu file menimpa).
    Tes G3 yang mengunci `crash-<unik>.txt` diadaptasi ke kontrak A12
    (dua crash → satu file, isi crash terakhir) — bukan dihapus.
  * (d) Kunci cache mood: **satu skema — length-prefix F2**
    (`mood:{len}:{params}:{browse_id}`), sudah mencakup browse_id/M7.
    `mood_cache.rs` digabung: 3 tes F2 + 2 tes F3 (tes F3 menguji
    PERILAKU dari isi respons, bukan format kunci — berlaku di atas
    skema F2; server pembeda-isi F3 ditransplantasi sebagai
    `start_content_server`).
  * (e) Tema: **palet teal H3 + logika ThemeMode D6**, satu file
    `ui/theme/Theme.kt`; **satu layar Settings** (cache D3 + tema D6).
    `SettingsViewModel` digabung: konstruktor utama
    (cacheCleaner, appInfo, themePreferences?) + konstruktor ringkas
    `SettingsViewModel(prefs)` untuk tes D6; fallback tema lokal bila
    themePreferences null (tes D3 tetap kompilasi tanpa konteks Android).
  * (f) HomeViewModel: perubahan A2 + B1 identik — diambil B1 sebagai
    tes saja (produksi sudah masuk via A2).
  * (g) Urutan gabung file multi-worker diikuti sesuai rencana;
    `binding.kt` hasil regen F3 dipertahankan identik (termasuk patch
    manual `open` + `clearFallback`); `proguard-rules.pro` = komentar
    audit A5 + aturan C3; `build.gradle.kts` = C1 + C4 + G1 + G3
    (dep ui-test dideduplikasi).
  * (h) Tes kontrak G3/G2: G3 diadaptasi ke teks nyata A11/A12 (judul
    `MusicToday belum bisa memuat musik`, badan `Mesin musik tidak bisa
    dimuat …`, tombol `Coba Lagi`, file `last-crash.txt`); G2 V4
    terpenuhi premisnya (fallback in-memory A4 di `buildVerified`).
    **G2 V3 sempat MERAH saat digabung** — A3 hanya menjaga
    `buildExoPlayer`, `audioSourceFactory?.invoke()` tidak dijaga —
    diperbaiki integrator dengan guard Throwable yang sama di `getEngine`
    (commit `0f3348b`); tes V3 menjadi regression test-nya. Tes G3
    `crashTanpaHandlerSebelumnya…` juga diadaptasi: handler A12 tanpa
    handler sebelumnya mematikan proses (killProcess + exitProcess,
    perilaku produksi yang disengaja) sehingga tidak bisa dipanggil
    dalam proses tes — yang diuji jalur penulisannya langsung.
  * (i) H5 (verifikasi klaim, `docs/ledger-wave/h5.md`): B5/B6 "L4" →
    L1; total tes 468/475 → 753; klaim D4 soal `withFrameNanos` salah
    (E3 benar — 2 frame); `docs/STARTUP-MEASURE-PLAN-2026-12-22.md:280`
    dikoreksi ke deskripsi E3 saat konsolidasi ini.
- Perbaikan integrator lain (bukan dari worker):
  * Rust gabung F2/F3/F5: kurung tutup `fn path()` hilang di `cache.rs`
    (safe_key sempat tersarang di dalam path()); duplikat `fn tmpdir`
    di `fallback_flag.rs`; komentar `//!` di tengah file `mood_cache.rs`
    (ilegal); tes F5 membaca `home.json` padahal skema F2
    `home-<hash>.json` (diadaptasi: cari `home-*.json`, tegaskan tepat
    satu). Semua di commit `3168d7c`.
  * MainActivity: objek `NoOpPlayer` mati milik A2 dihapus (A11 memakai
    `UnavailablePlayer`); `as? MusicTodayApp` + `app?.audioSource ?:
    UnavailableAudioSource` A2 dipertahankan.
- Verifikasi integrator (2026-12-22):
  * Rust: `cargo test` **165 lolos / 0 gagal / 20 ignored** (25 binary;
    baseline 142 + 23 tes baru F1–F5 — F1 +3, F2 +7, F3 +5, F4 +5,
    F5 +3; satu kegagalan awal `second_core` adalah interaksi F2×F5
    di atas, bukan cacat F5); `cargo fmt --check` bersih;
    `cargo clippy --all-targets` 0 warning. (Catatan: satu run awal
    menghitung 150 karena cargo berhenti di binary yang gagal — angka
    165 dari run lengkap yang diulang dua kali.)
  * Kotlin: **BELUM TERBUKTI apa pun** — kompilasi + 753 @Test hanya
    bisa dibuktikan CI (Gradle rusak di VM). Jangan klaim lolos sebelum
    run CI hijau + raw log dibaca.
  * A6 rustflags 16 KB (`-Wl,-z,max-page-size=16384`, kedua target)
    ada di `.cargo/config.toml` hasil integrasi — `.so` baru tetap
    harus di-rebuild (cargo-ndk) + di-upload via browser Malik.
- Masih butuh (di luar integrator): push cabang integrasi (parent,
  via connector — file PNG H1/H2 + workflow TIDAK bisa lewat
  push-files, pakai browser Malik); rebuild `.so` (Rust F1–F5 + flag
  A6) + upload; run CI + baca raw log (total tes + BUILD SUCCESSFUL
  + 0 error annotation); verifikasi isi APK (SHA, ukuran per ABI,
  libjnidispatch.so, .so baru, coil-network); kirim APK ke Malik +
  smoke test perangkat; logcat/model HP bila masih crash.
