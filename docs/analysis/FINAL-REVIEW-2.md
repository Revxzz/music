# Final Review 2 — Rebuild MusicToday (reviewer independen, fresh eyes)

- **Tanggal review:** 2026-12-21 WIB (dini hari; semua waktu perintah di bawah ini WIB)
- **Reviewer:** Final Reviewer independen (bukan anggota tim 25 agen, bukan koordinator, bukan agen revisi)
- **Repo/branch:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD yang direview:** `1f2c9c8` — "Fix pass: N2 UI Library — LibraryViewModel/Screen + rute library + bottom bar; tes BELUM TERVERIFIKASI (Gradle)"
- **Working tree saat review:** bersih (`git status` kosong) — semua yang direview sudah ter-commit.
- **Acuan:** `docs/PLAN.md`, `docs/API-CONTRACT.md`, `LEDGER.md`, `docs/analysis/BUG-LIST.md`, `docs/analysis/REVISION-LOG.md`, `docs/analysis/TEAM.md`, `README.md`, `docs/ARCHITECTURE.md`, `docs/RELEASE.md`, `docs/PERF-BUDGET.md`, `docs/analysis/TEST-PLAN.md`, `docs/analysis/FINAL-REVIEW.md` (review lama, HEAD `ed5bd80`), plus laporan tim 25 agen (`SECURITY-AUDIT.md`, `UX-REVIEW.md`, `A11Y-REVIEW.md`, `LYRICS-REVIEW.md`, `PLAYBACK-REVIEW.md`, `WIRING-REVIEW.md`, `TASK8-INTEGRATION.md`, `REGRESSION-REPORT.md`, `R2-VERIFICATION.md`, `BRIDGE-VERIFICATION.md`) — dibaca supaya temuan lama tidak dilaporkan ulang sebagai "baru".
- **Peran dokumen ini:** review atas HEAD TERBARU. Final review lama (agen #25, HEAD `ed5bd80`) sudah kedaluwarsa: sejak itu mendarat commit `3eb15f0` (Task 8 + M7 + revisi), `09aeb9f` (UI + 70+ tes), `d9f76b0` (dokumen tim), dan fix pass `ad22414`–`1f2c9c8` (fallback wiring, I6/N5, I2/N3, N2). Semua verdict di bawah ini dibaca ulang dari kode HEAD, bukan disalin dari laporan lama.

## Batas metode (jujur)

- **Gradle TIDAK dijalankan** (dilarang untuk agen ini) dan **`gradlew` tidak ada di repo** — jadi tidak ada satu pun klaim kompilasi/tes Kotlin yang bisa saya verifikasi independen. Semua verdict "TERTUTUP" untuk Kotlin adalah **verifikasi level kode**, bukan bukti runtime.
- **Rust SAYA jalankan ulang sendiri** (`cargo test`, offline + live) — angka di §1 adalah hasil perintah saya, bukan kutipan LEDGER.
- Hanya yang saya buktikan dari kode HEAD atau output perintah yang saya laporkan sebagai fakta. Dugaan tanpa bukti dipisah di §8 dan diberi label **DUGAAN**.

## Ringkasan eksekutif

- **Rust: kuat dan terbukti.** `cargo test` yang saya jalankan: **94 passed, 0 failed, 16 ignored** — cocok dengan klaim LEDGER. Live: **13 passed, 2 FAILED** (bukan 15/0 seperti diklaim — lihat F2).
- **Kotlin: 252 tes tertulis, 0 dieksekusi.** Bukan "130+" seperti di LEDGER — hitungan saya dari `@Test` per file adalah **252**. Tanpa `gradlew` dan tanpa approval Gradle, seluruh lapisan Kotlin (termasuk semua perbaikan fix pass) tetap klaim tertulis.
- **Wiring fallback TERBUKTI di kode:** `with_fallback()` dipanggil di `MusicToday::new()`, `fallbackActive()` diekspos UniFFI (4 kemunculan di binding), banner "Mode cadangan" ada di HomeScreen. Ini menutup 3 celah Task 8 dari `TASK8-INTEGRATION.md`.
- **Temuan baru: 2 Important + 5 Minor (§3).** Yang paling berat: **F1 — `FileCache` tidak pernah di-wire di aplikasi** (seluruh pekerjaan cache M7/eviction adalah kode mati di runtime), dan **F3 — tombol Berikutnya/Sebelumnya mati + merusak state UI** (antrean tidak pernah diisi dari UI mana pun).
- **Keputusan: BELUM SIAP lanjut ke Task 6 DAN BELUM SIAP ke Task 7.** Bukan karena bug kecil — melainkan: (1) aplikasi tidak bisa di-build/diverifikasi (Gradle terblokir, `PlayerScreen` impor paket Coil yang salah — UX-03), (2) pemutaran UI tidak lewat foreground service sama sekali (dua mesin playback, WIRING-REVIEW §4.1 masih terbuka), sehingga janji "musik jalan di background + notifikasi" tidak bisa dipenuhi di HEAD, (3) unduhan tidak bisa dimulai dari UI mana pun, (4) fallback audio gagal live (F2), (5) APK ≤5 MB tetap mustahil untuk universal build.

---

## 1. Verifikasi klaim tim — dengan bukti perintah yang saya jalankan

### 1.1 Tes Rust (dijalankan reviewer, bukan dikutip)

| Perintah | Hasil saya | Klaim LEDGER | Verdict |
|---|---|---|---|
| `cargo test --manifest-path core/Cargo.toml` | **94 passed, 0 failed, 16 ignored** (26 parsing + 12 bridge + 6 cache + 18 edge_cases + 5 local_fallback + 14 regression_r2 + 4 retry + 5 search_cache + 4 success_flag; live_api 2 ignored, live_filters 4 ignored) | 94 passed, 0 failed, 16 ignored | ✅ **COCOK PERSIS** |
| `cargo test --manifest-path core/Cargo.toml -- --ignored` | **13 passed, 2 FAILED** (bridge live 5 + live_api 2 + live_filters 4 + local_fallback 2 passed/2 failed) | "15 passed, 1 flaky" | ❌ **TIDAK COCOK** — lihat F2 |
| `cargo build` (implisit saat tes) | 0 warning di output yang saya lihat | 0 warning | ✅ |
| `./scripts/measure-apk.sh` (mode komponen) | Berjalan, exit gagal (sesuai desain: ada FAIL/SKIP) — `.so` total 9.721.384 B; arm64 5.743.688 B; setelah strip arm64 3.772.112 B | — | ✅ Skrip bekerja; angka `.so` sudah BERUBAH sejak PERF-BUDGET (lihat F6) |

### 1.2 Wiring fallback Task 8 (tugas verifikasi eksplisit)

| Klaim | Bukti di HEAD | Verdict |
|---|---|---|
| `with_fallback()` dipanggil di bridge | `core/src/bridge.rs:60`: `client: YtapiClient::new()?.with_fallback()` | ✅ **TERBUKTI** |
| `fallback_active()` diekspos via UniFFI | `core/src/bridge.rs:66-68` (`fallback_active()`), binding `musictoday_core.kt:1475,1686` (`fun fallbackActive()`), 4 kemunculan `fallbackActive` di file binding | ✅ **TERBUKTI** |
| Penanda mode cadangan ada di UI | `HomeViewModel.kt:38-39,55-58,76` (`isFallbackActive: StateFlow`, dibaca tiap load), `HomeScreen.kt:49-55,72` (banner "Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas"), `MusicRepository.kt:181` (`bridge.fallbackActive()`) | ✅ **TERBUKTI** |
| `.so` + binding sinkron dengan source | `.so` arm64-v8a 5.743.688 B + armeabi-v7a 3.977.696 B (17:03 WIB, cocok LEDGER fix pass); binding 3.356 baris (cocok LEDGER); `cargo test` hijau. Checksum UniFFI 12/12 TIDAK saya verifikasi ulang secara independen (butuh tooling bindgen; klaim BRIDGE-VERIFICATION.md + rebuild serentak fix pass saya terima sebagai bukti konstruksi, bukan bukti ukur ulang) | ⚠️ **TERBUKTI SEBAGIAN** |
| Fallback home/search/audio berfungsi live | Home + search fallback: **lolos live** (`live_fallback_home_when_ytapi_dead` ok). Audio fallback: **GAGAL live** (F2) | ⚠️ **SEBAGIAN** |

### 1.3 UI Library dan shuffle/repeat/queue (tugas verifikasi eksplisit)

| Klaim | Bukti di HEAD | Verdict |
|---|---|---|
| UI Library ada | `ui/library/LibraryViewModel.kt` + `LibraryScreen.kt` (4 seksi: favorit/riwayat/playlist/unduhan, empty state Indonesia, error + "Coba lagi"), rute `Routes.LIBRARY = "library"` di `NavGraph.kt`, entri bottom bar "Library" di `MainActivity.kt` | ✅ **TERBUKTI di kode** (belum teruji runtime — Gradle) |
| Shuffle/repeat/queue ada | `PlayerRepository.kt`: `RepeatMode { OFF, ALL, ONE }`, `setQueue(ids, startIndex)`, `setShuffleMode`, `setRepeatMode`, `next()`/`previous()` tanpa argumen + generation check; `PlayerScreen.kt`: tombol "Acak: Aktif/Mati", "Ulang: Mati/Semua/Satu"; `PlayerViewModel.kt`: `setQueue/toggleShuffle/toggleRepeatMode/next()/previous()` | ✅ **TERBUKTI di kode** — TAPI antrean tidak pernah diisi dari UI (lihat F3) |
| Jumlah tes Kotlin | Hitungan saya: **252 `@Test`** (19 file; terbesar: `PlayerRepositoryTest` 28, `ParseLrcTest` 25, `PlayerViewModelTest` 23, `LrcParserTest` 21, `EntityTest` 20). LEDGER menyebut "130+", TEST-PLAN menyebut 106 — **keduanya kedaluwarsa** | ⚠️ **Angka lama salah; 252 tertulis, 0 dieksekusi** |

---

## 2. Verifikasi penutupan bug BUG-LIST.md di HEAD

Metode: baca ulang kode HEAD untuk tiap item; "TERTUTUP" = perbaikan ada di kode dan konsisten. Tetap level kode untuk Kotlin (tidak ada tes yang pernah dieksekusi).

### Critical — 3/3 tetap tertutup

| ID | Verdict | Bukti |
|---|---|---|
| C1 — Binding UniFFI hilang | **TERTUTUP** | Binding 3.356 baris, 12 method (`new/song/audio/home/search/lyrics/download/album/artist/playlist/moods/mood` + `fallbackActive`); `.so` kedua ABI ada; `jniLibs.srcDirs("../core/jniLibs")`. |
| C2 — Ikon launcher hilang | **TERTUTUP** | `res/mipmap-*/ic_launcher*.png` ada (tidak berubah sejak review lama). |
| C3 — `audioSourceFactory` tak di-assign | **TERTUTUP** | `MusicTodayApp.kt:32` memasang factory; manifest `android:name=".MusicTodayApp"`. |

### Important

| ID | Verdict | Bukti |
|---|---|---|
| I1 — Network blocking main thread | **TERTUTUP** | `PlaybackService` pakai HandlerThread "playback-session"; `PlayerViewModel` pakai `Dispatchers.IO`. |
| I2 — Exception AudioSource tak ditangkap | **TERTUTUP** (naik dari "sebagian" di review lama) | `PlayerRepository.playbackError: StateFlow<String?>` + `reportPlaybackError`; `PlaybackService` → `RESULT_ERROR` + pause; `PlayerViewModel` mengamati `playbackError` ke state `error`. |
| I3 — Client tak ekspos detail | **TERTUTUP** | Keenam method + download ada di `api.rs` dan `bridge.rs`. |
| I4 — Tanpa timeout | **TERTUTUP** | `api.rs`: `.timeout(15s)`. |
| I5 — Tanpa retry/backoff | **TERTUTUP** (dulu TERBUKA) | `api.rs`: retry 429/5xx 3x, backoff eksponensial, cap 5 dtk, `Retry-After` dihormati; `Error::RateLimited`; `retry.rs` 4 tes hijau (saya jalankan). |
| I6 — `DownloadUrlProvider` tanpa implementasi | **TERTUTUP** (dulu SEBAGIAN) | `RustDownloadUrlProvider.kt` nyata (proxyUrl → `.opus`, downloadUrl → `.mp3`, blank → fallback); terpasang di `MusicTodayApp.kt:27`. |
| I7 — Tes Kotlin tak pernah dieksekusi | **TERBUKA** | `gradlew` tetap tidak ada; **252 tes tertulis, 0 dieksekusi**; blocker Gradle belum diputuskan. |
| I8 — `DownloadWorker` tanpa tes | **TERTUTUP di level tertulis** (dulu TERBUKA) | `DownloadWorkerTest.kt` kini 7 `@Test` (Robolectric + `TestListenableWorkerBuilder`); tetap 0 dieksekusi (I7). |
| I9 — `markDownloaded` no-op | **TERTUTUP** | `DownloadWorker.kt`: `insertIfAbsent` bila metadata dibawa; `LibraryRepository.markDownloaded` dipanggil setelah sukses. |
| I10 — `CancellationException` ditelan | **TERTUTUP** | `catch (e: CancellationException) { throw e }` sebelum catch umum. |

### Minor

| ID | Verdict | Bukti |
|---|---|---|
| M1 — `expires_in_seconds` tanpa `fetched_at` | **TERTUTUP** (dulu TERBUKA) | `SongStream.fetched_at_unix` + `remaining_secs()` + operator `<`; `RustAudioSource.kt` mengurangi elapsed. |
| M2 — Refresh kedua tak dicek | **TERTUTUP** (dulu TERBUKA) | `PlayerRepository.kt`: refresh kedua `< 60` → `IllegalStateException`; URL blank ditolak. |
| M3 — Race `playing`/`sleepTimerHandle` | **TERTUTUP** (dulu TERBUKA) | `synchronized(lock)` di semua akses; `@Volatile` diganti lock tunggal. |
| M4 — Read-modify-write tanpa `@Transaction` | **TERTUTUP di kode** (dulu TERBUKA) | `LibraryRepository.kt`: `db.withTransaction` di `addHistory/addToPlaylist/enqueue`. |
| M5 — `get_json` tak cek `success:false` | **TERTUTUP** (dulu TERBUKA) | `check_success()` di `get_json` + semua parser envelope; `success_flag.rs` 4 tes hijau (saya jalankan). |
| M6 — Default serde longgar | **TERTUTUP** (dulu SEBAGIAN) | `MusicItem.id/title`, `SongDetail.id/title`, `AudioFormat.itag/url`, `SongStream.best` wajib; `parse_audio` menolak `best.url` kosong. |
| M7 — `search()` tanpa cache | **TERTUTUP di kode** (dulu TERBUKA, kini ada ruling) | Ruling baru 22:56 WIB (search DI-CACHE, TTL 300 dtk, kunci per query+filter) + `SEARCH_TTL_SECS = 300` di `api.rs` + `search_cache.rs` 5 passed (saya jalankan). **TAPI lihat F1: cache tidak pernah di-wire di aplikasi.** |
| M8 — `FileCache` tanpa batas/eviction | **TERTUTUP di kode** (dulu TERBUKA) | `DEFAULT_MAX_BYTES` 10 MB, eviction mtime, `put() -> Result`. **TAPI lihat F1.** |
| M9 — `delete` tanpa cascade | **TERTUTUP di kode** (dulu TERBUKA) | `deletePlaylist` menghapus lagu playlist + playlist dalam satu transaksi. |
| M10 — `getPlaylists()` N+1 | **TERTUTUP di kode** (dulu TERBUKA) | 2 query total (JOIN + grouping di memori). |
| M11 — Range 200 → DB ukuran lama; `fail()` hapus file lengkap | **TERTUTUP di kode** (dulu TERBUKA) | Upsert ulang setelah reset 200; `fail()` tidak menghapus file COMPLETED terverifikasi + reset `fileSize=0`. |
| M12 — Executor sleep timer tak di-shutdown | **TERTUTUP di kode** (dulu TERBUKA) | `SleepTimerScheduler.shutdown()` + `PlayerRepository.close()`; `PlaybackService.onDestroy` memanggil `close()`. |
| M13 — Dokumen bridge hilang | **TERTUTUP** | `docs/RUST-BRIDGE-STATUS.md` + `core/BRIDGE.md` ada (angkanya basi — lihat F6). |
| M14 — Kolom `streamUrl` mati | **TERTUTUP** (dulu TERBUKA) | `grep streamUrl app/src` hanya menemukan komentar tes; kolom dihapus, DB v1→v2 + `fallbackToDestructiveMigration()`. |
| M15 — `LibraryTest` pakai `Thread.sleep(10)` | **TERTUTUP** (dulu TERBUKA) | `addHistory(song, playedAt)` eksplisit; tidak ada `Thread.sleep` di tes. |

**Rekap BUG-LIST di HEAD:** Critical 3/3 tertutup. Important: tertutup 9 (I1–I6, I8–I10), terbuka 1 (I7). Minor: tertutup 15/15 **di level kode** — dengan catatan besar F1 (M7/M8 tertutup di kode tapi mati di runtime).

### Temuan lama FINAL-REVIEW (N1–N11) — status di HEAD

| ID | Verdict | Bukti |
|---|---|---|
| N1 — Layar 5B/5C tak di-wire ke NavGraph | **TERTUTUP** | Semua rute memakai layar asli; `player/{songId}?coverUrl={coverUrl}`; `lyrics/{songId}?artist&title`; rute `library` ada. |
| N2 — Tidak ada UI Library | **TERTUTUP** | Lihat §1.3. |
| N3 — Player tanpa shuffle/repeat/queue | **TERTUTUP di kode** | Lihat §1.3 — TAPI antrean tidak pernah diisi (F3). |
| N4 — Fallback lirik teks biasa dibuang; tanpa lrclib/lyrics.ovh | **TERBUKA** | `MusicRepository.kt:179` masih `parseLrc(bridge.lyrics(...).syncedLyrics.orEmpty())` — `plainLyrics` tidak pernah dipakai. `grep lrclib\|lyrics.ovh` di `app/src/main` + `core/src` = 0. |
| N5 — Unduhan mati end-to-end + jebakan format | **SEBAGIAN** | Jebakan format tertutup (ekstensi selaras sumber URL). Yang masih terbuka: **tidak ada satu pun pemanggil `DownloadWorker.enqueue()`** di `app/src/main` — tidak ada tombol unduh di UI mana pun; fitur unduh tidak bisa dimulai pengguna. |
| N6 — APK ≤5 MB dilampaui `.so` arm64 saja; tanpa x86_64 | **TERBUKA** | Ukuran saya hari ini (`measure-apk.sh`): `.so` total 9.721.384 B; arm64 mentah 5.743.688 B (sudah > 5.242.880 B anggaran); kedua ABI setelah strip 6.181.028 B — masih GAGAL; hanya "arm64 saja + strip" yang menyisakan 1.470.768 B untuk dex (dex BELUM TERVERIFIKASI). `.so` masih `not stripped` (`.symtab` ada di kedua ABI); `core/Cargo.toml` tanpa `[profile.release]`; `isMinifyEnabled = false`; tanpa `abiFilters`/splits; tanpa `x86_64`. |
| N7 — Hilt tak dipakai, tanpa ruling | **TERBUKA** | `grep -i hilt` di `app/` = 0; factory manual tetap; LEDGER hanya mencatat "butuh ruling Malik" — ruling tidak pernah ditulis. |
| N8 — `explore()`/`charts()` tak diekspos bridge | **TERBUKA** | `grep explore\|charts core/src/bridge.rs` + `MusicRepository.kt` = 0. |
| N9 — `audio()` ganda per satu putar | **TERBUKA** | `PlayerViewModel.load()` → `repository.audio(id)` untuk metadata; `togglePlayPause()` → `player.play()` → `audioSource.getAudio()` lagi. |
| N10 — Play gagal tetap `RESULT_SUCCESS` | **TERTUTUP** | `PlaybackService.kt`: catch → `RESULT_ERROR` + `reportPlaybackError` + pause. |
| N11 — Dokumen bridge basi | **TERBUKA, MELUAS** | Lihat F6 — drift dokumen kini sistemik, bukan hanya bridge. |

---

## 3. Temuan BARU (tidak ada di BUG-LIST / REVISION-LOG / FINAL-REVIEW lama / laporan tim)

### Important

#### F1 — [Important] `FileCache` tidak pernah di-wire: seluruh pekerjaan cache (M7, M8) adalah kode mati di aplikasi
- **Lokasi:** `core/src/bridge.rs:60`, `core/src/api.rs:93` (`with_cache`)
- **Bukti:**
  - `grep -rn "with_cache" core/src app/src` hanya menemukan **definisi** `api.rs:93` — tidak satu pun pemanggil produksi. Satu-satunya pemanggil adalah tes (`core/tests/search_cache.rs:89`).
  - `MusicToday::new()` (`bridge.rs:60`) membangun `YtapiClient::new()?.with_fallback()` — `YtapiClient::new()` mengisi `cache: None` (`api.rs:89`). Tidak ada jalur dari Kotlin ke Rust untuk memberikan direktori cache: bridge tidak punya method `setCacheDir` / konstruktor ber-cache.
  - Akibat: di runtime, `get_cached_q_ttl` selalu melewati cache (`if let Some(cache)` gagal) dan **setiap** `home()`/`search()`/`explore()`/`charts()`/`album()`/`artist()`/`playlist()`/`moods()`/`mood()` memanggil jaringan. TTL 1 jam (home) dan TTL 300 detik (search, ruling M7) tidak pernah berlaku.
- **Dampak:** klaim arsitektur yang salah di tiga dokumen — `ARCHITECTURE.md` §2 ("FileCache: TTL 1 jam… Search: DI-CACHE, TTL 300 dtk"), `README.md` ("cache home/search (TTL 1 jam, search TTL 300 detik…)"), `RELEASE.md` §4 ("cache home/search (TTL 1 jam, search TTL 300 detik per query+filter…)"). Di HP kentang ini berarti: tidak ada penghematan data/baterai dari cache, tidak ada Home yang tampil saat offline sesaat, dan seluruh suite `search_cache`/`cache` menguji kode yang tidak pernah berjalan di produk. Perbaikan M7/M8 di §2 di atas harus dibaca dengan catatan ini.
- **Perbaikan:** tambah `MusicToday::new_with_cache(cache_dir)` di bridge + panggil dari `RustMusicRepository`/`MusicTodayApp` dengan `context.cacheDir`; atau, bila sengaja tanpa cache, hapus klaim cache dari ARCHITECTURE/README/RELEASE dan hapus `FileCache` dari rencana. Jangan biarkan keduanya (kode cache + klaim cache) hidup sementara wiring-nya tidak ada.

#### F2 — [Important] Fallback audio Lokal GAGAL live (konsisten, bukan flaky): `LOGIN_REQUIRED` di `/v1/player`
- **Lokasi:** `core/src/local.rs` (`audio()`, `post_www_producer`/`post_music_ios`), `core/tests/local_fallback.rs`
- **Bukti (perintah yang saya jalankan, 2 kali — hasil sama di keduanya):**
  - `cargo test -- --ignored` → `local_fallback`: **2 passed, 2 failed**.
  - `cargo test --test local_fallback -- --ignored` → `live_fallback_search_and_audio_when_ytapi_dead` FAILED dan `live_local_home_search_audio` FAILED, keduanya dengan `player: LOGIN_REQUIRED: Sign in to confirm you're not a bot` (dari `parse_player_response`, `local.rs`). Yang lolos: `live_fallback_home_when_ytapi_dead` dan `live_both_dead_returns_clear_error_not_panic` — jadi **fallback home/search bekerja live; hanya audio yang mati**.
  - `REGRESSION-REPORT.md` §4b mencatat ini sebagai "1 kegagalan live yang FLAKY" — bukti saya: gagal di 2/2 run berturut-turut dari VM ini, deterministik dari IP egress ini, bukan intermiten. (Dua percobaan player — IOS_PRODUCER di `www.youtube.com` lalu IOS di `music.youtube.com` — keduanya ditolak dengan pesan yang sama.)
- **Dampak:** Task 8 Step 5 ("matikan ytapi → aplikasi tetap bisa cari dan putar") **gagal live pada kaki "putar"** — justru kaki yang paling penting saat API mati. Pesan error-nya sendiri bagus (menyebut kedua sumber, bukan panic — `fallback_err`, `api.rs`), tapi pengguna tetap tidak bisa memutar apa pun lewat fallback. Penyebab paling mungkin adalah reputasi IP egress (datacenter/proxy) — di HP pengguna (IP residensial/seluler) bisa saja berhasil, **tapi itu belum terbukti dari mana pun**. Klaim LEDGER "live 10 passed / 15 passed" sudah tidak berlaku: hitungan live saya sekarang **13 passed, 2 failed**.
- **Perbaikan:** (1) probe ulang `/v1/player` dari IP non-datacenter (atau dari perangkat) untuk memastikan apakah ini lingkungan atau permanen; (2) bila permanen, pertimbangkan `visitorData`/`X-Goog-Visitor-Id` (didokumentasikan di `local.rs` sebagai opsional — kini mungkin wajib), konteks client lain, atau terima bahwa fallback hanya menutup home/search dan catat itu jujur di PLAN/RELEASE; (3) jangan klaim "live 15 passed" sampai run live hijau lagi.

#### F3 — [Important] Antrean tidak pernah diisi dari UI — tombol Berikutnya/Sebelumnya mati DAN merusak state UI
- **Lokasi:** `PlayerRepository.kt:273` (`setQueue`), `PlayerViewModel.kt:265` (`setQueue`), `NavGraph.kt` (`onPlaySong`), `AlbumScreen.kt`/`PlaylistScreen.kt` (tap track)
- **Bukti:**
  - `grep -rn "setQueue" app/src/main` hanya menemukan **definisi** + komentar — **tidak satu pun pemanggil** di `NavGraph`, `AlbumScreen`, `PlaylistScreen`, `HomeScreen`, `SearchScreen`, atau `MainActivity`.
  - Tap track album/playlist hanya memanggil `onPlaySong(songId)` (`NavGraph.kt`) → navigasi ke player tanpa mengisi antrean. Tap lagu di Home/Search juga tidak mengisi antrean (`routeForItem`/`navigateToItem` hanya navigasi).
  - Akibat rantai: `PlayerRepository.next()` → `computeStepLocked` mengembalikan null (queueIds kosong) → `PlayerViewModel.next()` masuk cabang `id == null` → `_uiState.update { it.copy(isPlaying = false) }` — **padahal ExoPlayer masih memutar lagu saat ini**. UI membalik tombol ke "Putar" sementara audio jalan; bila user menekan "Putar", `togglePlayPause()` memanggil `play(currentSongId)` dari awal (dan memanggil `audio()` lagi). `previous()` dengan antrean kosong: `return@launch` tanpa perubahan (tidak merusak state, tapi tetap mati).
- **Dampak:** tombol Berikutnya/Sebelumnya di layar utama player tidak berfungsi pada jalur paling umum (dan Berikutnya aktif merusak state). Klaim "N3 tertutup" di §2 hanya benar di level repository — dari sudut pengguna, fitur antrean belum ada. Ini adalah regresi perilaku dibanding temuan lama UX-09 ("tombol default no-op"): dulu tidak melakukan apa-apa; sekarang melakukan hal yang salah.
- **Perbaikan:** isi antrean saat navigasi — `AlbumScreen`/`PlaylistScreen` memanggil `player.setQueue(trackIds, index)` saat tap track; Home/Search mengisi antrean dari section/hasil saat tap lagu; dan `PlayerViewModel.next()` tidak boleh mengubah `isPlaying` bila `player.next()` mengembalikan null karena antrean kosong (bedakan "tidak ada lagu berikut" dari "antrean kosong").

### Minor

#### F4 — [Minor] Flag `fallback_active` terpecah di 4 instance `YtapiClient` — banner hanya mencerminkan satu instance
- **Lokasi:** `MusicRepository.kt:146`, `RustDownloadUrlProvider.kt:31`, `RustAudioSource.kt:44`, `MainActivity.kt:114`, `MusicTodayApp.kt:32`
- **Bukti:** `MusicToday()` dikonstruksi 4 kali di aplikasi: `RustMusicRepository` (home/search/detail/lirik), `RustDownloadUrlProvider` (download/v3), `RustAudioSource` di MainActivity (player UI), `RustAudioSource` di factory `PlaybackService` (player service). Tiap konstruksi = `YtapiClient` baru = pool reqwest sendiri + `AtomicBool fallback_active` sendiri. Banner Home hanya membaca flag instance repository (`MusicRepository.kt:181`).
- **Dampak:** fallback yang terjadi saat memutar (instance audio source) atau mengunduh (instance provider) tidak pernah memunculkan banner; sebaliknya banner tidak bisa membedakan "fallback aktif di request terakhir" dari "pernah fallback sekali". Empat connection pool juga pemborosan di HP kentang.
- **Perbaikan:** satu instance `MusicToday` bersama (mis. dibuat di `MusicTodayApp`, disuntik ke repository/audio source/provider) — atau, minimal, satu `fallback_active` bersama (flag statis/shared). Ini juga prasyarat alami penyatuan dua mesin playback (§4, WIRING-REVIEW §4.1).

#### F5 — [Minor] `fallback_active` bersifat sticky selamanya — banner tidak pernah hilang walau ytapi pulih
- **Lokasi:** `core/src/api.rs:117` (`mark_fallback` hanya `store(true)`; tidak ada `store(false)` di mana pun), `HomeViewModel.kt:33-38`, `HomeScreen.kt:52-53`
- **Bukti:** tidak ada kode yang me-reset flag ke false setelah request ytapi berhasil. Komentar kode sendiri mengakuinya ("flag fallback di Rust bersifat sticky, jadi banner tetap tampil selama proses hidup bila sekali saja jalur lokal terpakai").
- **Dampak:** user yang sekali mengalami fallback melihat banner "Mode cadangan" selama sisa proses, bahkan setelah ytapi pulih — penanda kehilangan maknanya dan bisa menyesatkan ("sebagian fitur mungkin terbatas" padahal sudah normal).
- **Perbaikan:** reset flag ke false pada tiap request ytapi yang sukses (atau ganti semantik menjadi "request terakhir lewat Lokal"), dan tampilkan banner hanya bila request terakhir yang relevan memang lewat Lokal.

#### F6 — [Minor] Drift dokumen sistemik — README, ARCHITECTURE, RELEASE, PERF-BUDGET semua basi terhadap HEAD
- **Bukti (perbandingan langsung dengan HEAD `1f2c9c8`):**
  - `README.md`: menulis "`cargo test` 52 passed" (nyata: **94**), "Task 8: kode selesai, **belum commit**" (sudah commit `3eb15f0`), "`docs/PERF-BUDGET.md` ⏳ belum ditulis" dan "`docs/RELEASE.md` ⏳ belum ditulis" (keduanya **sudah ada**), "Task 7: `docs/RELEASE.md` belum ada".
  - `docs/ARCHITECTURE.md`: binding "**3.307 baris**" (nyata: **3.356**), `.so` "arm64-v8a 5.624.840 B, armeabi-v7a 3.877.396 B" (nyata: **5.743.688 / 3.977.696 B**), "penanda UI 'mode cadangan' masih sisa" (sudah ada), "Task 8: kode selesai, **belum commit**", "Search: implementasi menyusul".
  - `docs/RELEASE.md` §2 item 1: "**52 passed**"; §4: "penanda UI 'mode cadangan' **belum ada**"; §5.2: "Commit kode Task 8 — **BELUM**"; §5.1: "Verifikasi koordinator: `cargo test` penuh 52 passed; live 10 passed".
  - `docs/PERF-BUDGET.md` §2.1/§7: `.so` 5.624.840 / 3.877.396 B (nyata sekarang 5.743.688 / 3.977.696 B; total setelah strip 6.181.028 B, bukan 6.020.452 B).
- **Dampak:** siapa pun yang membaca README/RELEASE untuk memutuskan rilis akan memutuskan dari data salah — termasuk klaim "Task 8 belum commit" dan angka tes yang kedaluwarsa. Ini perluasan dari N11 lama (dulu hanya dokumen bridge); setelah fix pass, drift menyebar ke semua dokumen status.
- **Perbaikan:** satu putaran "docs refresh" sebelum Task 6/7: perbarui angka tes (94), status Task 8 (commit), penanda UI (ada), ukuran `.so`/binding, dan jalankan ulang `measure-apk.sh` untuk PERF-BUDGET. Idealnya angka-angka ini dihasilkan dari perintah, bukan ditulis tangan.

#### F7 — [Minor] Tidak ada batas waktu total pada jalur retry — satu request lambat bisa menggantung >60 detik sebelum error
- **Lokasi:** `core/src/api.rs` (`get_json`, `backoff_wait`, `.timeout(15s)`)
- **Bukti:** timeout 15 detik berlaku **per percobaan**; `get_json` me-retry 429/5xx sampai 3x. Kasus terburuk: 4 percobaan × 15 detik + backoff (500 ms + 1 dtk + 2 dtk, cap 5 dtk) ≈ **67 detik** blokir sebelum `Err` kembali — lalu `home()`/`audio()` masih mencoba fallback Lokal (browse/search 15 detik lagi; audio 2×15 detik). Error jaringan murni gagal cepat (`send()?` langsung `Err`, tanpa retry) — jadi ini hanya menggigit server yang merespons lambat dengan 429/5xx.
- **Dampak:** pada server lambat, tap bisa diam lebih dari satu menit sebelum user mendapat error — tanpa indikator apa pun di UI (tidak ada timeout global, tidak ada pembatalan dari UI). Di HandlerThread/Dispatchers.IO jadi bukan ANR, tapi tetap waktu mati.
- **Perbaikan:** tambah deadline total per operasi (mis. 30 detik untuk `home`/`search`, 20 detik untuk `audio`) di atas retry; atau kurangi timeout per percobaan saat retry (mis. 8 detik). Catat batasnya di API-CONTRACT.

---

## 4. Yang masih terbuka dari laporan lama (bukan baru — status terverifikasi di HEAD)

| ID | Sumber | Status | Catatan singkat |
|---|---|---|---|
| I7 | BUG-LIST | **TERBUKA** | `gradlew` tidak ada; 252 tes Kotlin 0 dieksekusi; blocker Gradle belum diputuskan. |
| N4 / L1 | FINAL-REVIEW / LYRICS-REVIEW | **TERBUKA** | `plainLyrics` diabaikan (`MusicRepository.kt:179`); tanpa fallback lrclib/lyrics.ovh. |
| N5 (sisa) | FINAL-REVIEW | **TERBUKA** | Tidak ada pemanggil `DownloadWorker.enqueue()` — unduhan tidak bisa dimulai dari UI. |
| N6 | FINAL-REVIEW / PERF-BUDGET | **TERBUKA** | APK ≤5 MB mustahil universal; hanya arm64+strip (sisa dex 1,47 MB, belum terverifikasi). |
| N7 | FINAL-REVIEW | **TERBUKA** | Hilt tidak dipakai; ruling belum ditulis. |
| N8 | FINAL-REVIEW | **TERBUKA** | `explore()`/`charts()` ada di Rust, tidak diekspos bridge/UI. |
| N9 | FINAL-REVIEW | **TERBUKA** | `audio()` dipanggil 2x per satu putar (metadata + play). |
| UX-03 | UX-REVIEW | **TERBUKA — pemutus compile** | `PlayerScreen.kt:23` mengimpor `coil.compose.AsyncImage` (Coil 2) sementara dependensi hanya Coil 3 (`coil3.compose`). Semua layar lain sudah memakai `coil3.compose`. |
| UX-05 | UX-REVIEW | **TERBUKA** | `MoodsScreen.kt` (161 baris) ada tapi tidak punya rute dan tidak dirujuk dari mana pun. |
| UX-07 | UX-REVIEW | **TERBUKA** | Tap lagu hanya membuka layar Player; tidak ada autoplay — user harus menekan "Putar". (`PlayerViewModel.init` hanya `load()`.) |
| L2 | LYRICS-REVIEW | **TERBUKA** | `positionMs` selalu 0 — `LyricsScreen` tidak menerima posisi playback; `updatePosition` tidak pernah dipanggil. |
| L5 | LYRICS-REVIEW | **TERBUKA** | Tag `[offset:...]` tidak diterapkan `parseLrc` (baris ber-offset dilewati). |
| L7 | LYRICS-REVIEW | **TERBUKA** | Artist/title kosong tidak divalidasi lokal sebelum `lyrics()` (API 400). |
| S-01/S-02/S-05 | SECURITY-AUDIT | **TERBUKA** | TLS trust, kepercayaan penuh pada proxy/SnapYT, URL stream tanpa validasi skema/host + reqwest tanpa `.https_only()`. |
| S-04 | SECURITY-AUDIT | **TERBUKA** | Blok `release` di `app/build.gradle.kts` tanpa `signingConfig` → APK rilis akan ditandatangani debug keystore. |
| S-07 | SECURITY-AUDIT | **TERBUKA** | `safeId` kosong (`DownloadWorker.kt:111`) → semua ID non-alfanumerik menulis file yang sama. |
| S-08 | SECURITY-AUDIT | **TERBUKA** | Permission `WAKE_LOCK` masih di manifest, tak terpakai. |
| S-10 | SECURITY-AUDIT | **TERBUKA** | OkHttp 4.12.0 (bukan 4.12.1). |
| WIRING §4.1 | WIRING-REVIEW | **TERBUKA — kritis untuk Task 6/7** | **Dua mesin playback:** `MainActivity` membangun ExoPlayer + `PlayerRepository` sendiri (UI), `PlaybackService` membangun ExoPlayer + `PlayerRepository` sendiri (service). Pemutaran UI tidak lewat MediaSession/foreground service → **tidak ada notifikasi media, tidak ada background playback, tidak ada kontrol lock-screen**. Komentar `MainActivity.kt` sendiri mengakuinya ("dua mesin playback ini masih perlu disatukan"). Adapter `ExoPlayerPlayer` diduplikasi privat di kedua file. |
| WIRING §4.4 | WIRING-REVIEW | **TERBUKA** | Factory DownloadWorker terpasang, tapi tidak ada pemicu dari UI (sama dengan N5). |
| WIRING §4.5 | WIRING-REVIEW | **TERBUKA** | Cover player kosong untuk tap track album/playlist (hanya id yang dibawa). |
| WIRING §4.6 | WIRING-REVIEW | **TERBUKA** | Resume MiniPlayer memutar ulang dari awal; status MiniPlayer bisa basi vs PlayerViewModel. |
| LibraryTest `@RunWith` | LEDGER (sisa tim) | **TERBUKA** | `LibraryTest.kt` tanpa `@RunWith(RobolectricTestRunner::class)` (sementara `DownloadWorkerTest.kt:51` sudah memakainya). |
| UX-10–UX-18, A11Y | UX/A11Y-REVIEW | **Tidak saya verifikasi satu per satu di review ini** | Sebagian sudah ditangani fix pass (mis. tombol coba lagi di Home); sisanya (auto-scroll lirik, placeholder thumbnail, error membocorkan teks exception, kontras/TalkBack, bottom nav tanpa ikon) saya serahkan pada laporan aslinya — tidak ada yang saya tutup tanpa bukti. |

---

## 5. Penilaian kesiapan: Task 6 dan Task 7

### Task 6 (pengukuran performa) — **TIDAK**

| Item gate (PLAN Task 6) | Siap? | Alasan |
|---|---|---|
| APK debug untuk diukur | **TIDAK** | Belum ada APK yang pernah di-build; Gradle terblokir (I7); `gradlew` tidak ada. |
| Ukuran APK ≤5 MB | **TIDAK** | `.so` saja sudah 9,72 MB (dua ABI) / 5,74 MB (arm64 mentah); hanya skenario "arm64 + strip" yang menyisakan 1,47 MB untuk dex — dex belum terverifikasi; `.so` belum di-strip; R8 nonaktif; tanpa abiFilters. |
| Cold start <2 dtk | **TIDAK** | Butuh APK + emulator/perangkat; tidak ada `.so` x86_64 untuk emulator standar. |
| RAM <100 MB saat memutar | **TIDAK** | Butuh APK + perangkat (`dumpsys meminfo`); dua ExoPlayer + 4 instance reqwest client di HEAD menambah beban yang belum terukur. |
| Frame terlewat saat scroll Home | **TIDAK** | Butuh APK + perangkat. |
| `scripts/measure-apk.sh` | **YA (sebagian)** | Skrip bekerja (saya jalankan) — tapi hanya mode komponen; mode APK belum pernah jalan. |

**Syarat minimal sebelum Task 6 bisa dimulai:** approval Gradle + `gradlew` + build debug pertama yang lolos (termasuk perbaikan UX-03 agar compile); `.so` x86_64 untuk emulator; keputusan ABI (arm64-only vs split) + strip di build; penyatuan dua mesin playback (tanpa ini, "RAM saat memutar" yang diukur bukan produk yang sebenarnya).

### Task 7 (rilis) — **TIDAK**

| Item gate (PLAN Task 7 / RELEASE.md §2) | Siap? | Alasan |
|---|---|---|
| Tes Kotlin hijau | **TIDAK** | 252 tertulis, 0 dieksekusi (I7). |
| Build APK rilis | **TIDAK** | Belum pernah ada APK; `PlayerScreen` tidak akan compile (UX-03). |
| Ukuran APK ≤5 MB | **TIDAK** | Lihat Task 6 di atas. |
| Uji alur utama di HP kentang | **TIDAK** | Butuh APK + perangkat; alur "cari → putar" sendiri belum lengkap (tanpa autoplay, antrean mati, unduhan tak bisa dimulai). |
| Keystore + fingerprint | **TIDAK** | Keputusan K1–K6 belum dijawab Malik; `signingConfig` tidak ada (S-04) — rilis akan memakai debug keystore. |
| Kanal update & feedback | **TIDAK** | Belum diputuskan (RELEASE.md §3.5). |
| Release notes akurat | **TIDAK** | RELEASE.md berisi klaim basi (F6) dan akan menyesatkan pengguna. |
| Fallback teruji ujung-ke-ujung | **TIDAK** | Fallback audio gagal live (F2); penanda UI ada tapi flag-nya terpecah (F4) dan sticky (F5). |

**Keputusan gate (sesuai RELEASE.md §2): v1.0.0 TIDAK BOLEH dirilis** selama item BLOKIR di atas masih berdiri.

---

## 6. Fix pass yang HARUS selesai dulu (berurutan)

**P0 — tanpa ini tidak ada yang bisa diuji atau dirilis:**
1. Selesaikan blocker Gradle (I7): approval + `gradlew` + jalankan `:app:testDebugUnitTest` (252 tes) dan build debug; catat hasil nyata per suite.
2. Perbaiki impor Coil di `PlayerScreen.kt` (`coil.compose` → `coil3.compose`) — pemutus compile (UX-03).
3. Satukan dua mesin playback (WIRING §4.1): satu ExoPlayer + satu `PlayerRepository` yang dimiliki service; UI memakai `MediaController`/`MediaSession` — bukan ExoPlayer kedua. Tanpa ini, background playback + notifikasi tidak ada.
4. Autoplay saat tap lagu (UX-07) — atau putuskan eksplisit "tanpa autoplay" dan catat sebagai deviasi dari target "tap → suara <1 detik".
5. Isi antrean dari UI + perbaiki `next()` saat antrean kosong (F3).
6. Wire `FileCache` ke aplikasi (F1) — atau hapus klaim cache dari dokumen.
7. Putuskan nasib fallback audio live (F2): probe dari IP non-datacenter; bila tetap `LOGIN_REQUIRED`, catat jujur bahwa fallback hanya home/search.

**P1 — sebelum Task 6:**
8. Tombol unduh di UI + pemanggil `DownloadWorker.enqueue()` (N5/WIRING §4.4).
9. Fallback `plainLyrics` bila `syncedLyrics` kosong (N4/L1).
10. Rute Moods (UX-05) + `positionMs` lirik (L2).
11. Strip `.so` (`[profile.release] strip = true`) + keputusan ABI + R8 dengan aturan keep UniFFI/JNA (N6).
12. Keputusan eksplisit Hilt vs factory manual (N7) + satu instance `MusicToday` bersama (F4) + reset flag fallback saat ytapi pulih (F5).
13. `signingConfig` rilis + keputusan keystore K1–K6 (S-04, RELEASE.md §3).
14. Deadline total operasi jaringan (F7).

**P2 — boleh menyertai Task 6/7:**
15. Refresh dokumen (F6) — angka tes, status Task 8, ukuran `.so`/binding.
16. `explore()`/`charts()` di bridge atau putuskan tidak (N8); kurangi `audio()` ganda (N9); tag `[offset:]` (L5); validasi artist/title kosong (L7).
17. S-05/S-07/S-08/S-10; `@RunWith` di `LibraryTest`; cover player untuk tap track (WIRING §4.5); resume MiniPlayer (WIRING §4.6).

**Yang sudah benar dan tidak perlu diulang:** Rust core + bridge (semua endpoint, timeout, retry/backoff, `check_success`, M7 cache di kode, eviction, fallback home/search, pesan error Indonesia, 94/0 offline), C1/C2/C3, I1/I2/I3/I4/I6/I8/I9/I10, Room 7 tabel + transaksi + anti-N+1, wiring fallback (bridge + banner), NavGraph lengkap + Library UI, `collectLatest` di SearchViewModel, `RESULT_ERROR` saat play gagal, dan `.gitignore` (keystore/build/target tercakup; tidak ada secret di file terlacak).

---

## 7. Yang saya periksa dan TIDAK bermasalah (agar tidak dilaporkan ulang)

- Rust: satu-satunya `unwrap()` di `core/src/` adalah `local.rs:815` (`audio.into_iter().next().unwrap()`) — **aman karena didahului cek `audio.is_empty()`** yang mengembalikan error; tidak ada `expect()`/`panic!` lain di `core/src/`.
- `lyrics()` selalu mengirim artist+title; audio tidak pernah di-cache (by design); sanitasi key cache diuji; `parse_download` memakai `check_success`.
- `DownloadWorker`: sanitasi `safeId`, logika Range/resume 206 benar, `CancellationException` dilempar ulang, `fail()` melindungi file COMPLETED; `insertIfAbsent` sebelum `markDownloaded`.
- `Mood` mewajibkan `browseId`/`params` — aman terhadap sampel: `moods.json` (36 entri) semuanya punya keduanya.
- Manifest: `allowBackup=false`, `usesCleartextTraffic=false`, `PlaybackService` `exported=false` + `foregroundServiceType="mediaPlayback"`, `MusicTodayApp` terdaftar.
- `parseLrc` kanonis di satu tempat (lapisan data), didelegasikan dari `ui.player`.
- `HomeViewModel`: cek `success=false` sebelum tampil Empty; error + tombol "Coba lagi"; pembatalan coroutine dilempar ulang, bukan jadi Error.
- Tidak ada secret di file terlacak (grep password/api-key/keystore/private-key hanya menemukan teks kebijakan di LEDGER/RELEASE).
- `cargo test` penuh saya: 94 passed, 0 failed — tidak ada regresi Rust di HEAD.

## 8. DUGAAN (belum terbukti — perlu uji runtime, bukan fakta)

- **DUGAAN —** `LOGIN_REQUIRED` pada `/v1/player` (F2) adalah soal reputasi IP egress VM ini, bukan blokir permanen YouTube terhadap konteks iOS — perlu probe dari IP residensial/perangkat untuk memastikan.
- **DUGAAN —** Pasangan Kotlin 2.1.0 + `kotlinCompilerExtensionVersion = "1.5.15"` mungkin tidak cocok (sudah dicatat di FINAL-REVIEW lama §5) — tetap belum terbukti karena tidak ada build yang pernah jalan.
- **DUGAAN —** `DownloadWorker.enqueue` + `ExistingWorkPolicy.KEEP` mungkin mempertahankan work FAILED lama saat di-enqueue ulang (BUG-LIST) — tetap belum terbukti dari kode saja.
- **DUGAAN —** Filter search `albums`/`artists`/`playlists` mungkin ditolak API (hanya `songs`/all teruji live) — `live_filters.rs` (4 tes live) kini ada; hasilnya belum saya jalankan ulang di review ini.
- **DUGAAN —** Besaran dex akhir (penentu anggaran 5 MB pada skenario arm64+strip) — perlu build Gradle pertama; jangan klaim lolos/gagal sebelum angka dex nyata ada.
- **DUGAAN —** Kunci cache `search:<query>:<filter>` bisa bertabrakan setelah sanitasi karakter di `cache.rs` (mis. `"a-b"` vs `"a b"` → sama) — belum terbukti ada dua query berbeda yang bertabrakan di data nyata; dan karena F1, cache belum pernah berjalan di produk sama sekali.
