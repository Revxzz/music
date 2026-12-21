# Final Review 3 — Rebuild MusicToday (reviewer terakhir tim 50 agent)

- **Tanggal review:** 2026-12-21 WIB (dini hari)
- **Reviewer:** Final reviewer (worker Q1, tim 50 agent) — baca-saja, tidak mengubah kode, tidak commit
- **Repo/branch:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD yang direview:** `4126baf` — "Ledger: diagnosis daemon Gradle 01:09 WIB (0 output, exit 124, approval timeout)"
- **Working tree saat review:** TIDAK bersih — 5 file termodifikasi belum commit (`README.md`, `docs/ARCHITECTURE.md`, `docs/PERF-BUDGET.md`, `docs/RELEASE.md`, `scripts/run-gradle-gate.sh`) + 40+ file tak terlacak (semua laporan gelombang 1–4 di `docs/analysis/`, `docs/GRADLE-GATE-LOG.md`, `docs/TEAM-50.md`). Semua verdict di bawah ini mengacu pada **HEAD ter-commit `4126baf`**, kecuali bila dinyatakan eksplisit "working tree".
- **Acuan yang dibaca SEMUA:** seluruh isi `docs/analysis/` gelombang 1–4 (audit Kotlin A1–A8, review tes T3–T6, Hilt ×3, performa ×5, keamanan ×4, UX ×4, A11Y-2, rilis ×6, `DOCS-INDEX.md`, `FALLBACK-F2-LIMITATIONS.md`, `fixes/` ×4), `docs/analysis/FINAL-REVIEW.md` (HEAD `ed5bd80`), `docs/analysis/FINAL-REVIEW-2.md` (HEAD `1f2c9c8`), `LEDGER.md` (595 baris), `docs/GRADLE-GATE-LOG.md`, `docs/PLAN.md`/`docs/API-CONTRACT.md` secukupnya. Total ±57 dokumen.
- **Verifikasi independen saya:** `grep` + baca kode HEAD untuk setiap klaim yang saya nyatakan "terverifikasi" di §3 (baris file dicantumkan). Saya **tidak** menjalankan Gradle/`gradlew` dalam bentuk apa pun (dilarang), tidak meminta approval, tidak mendiagnosis Gradle, tidak menyentuh `~/workspace/ai-animation-factory`, tidak menulis secret/keystore.

## Batas metode (jujur)

- **Gradle BLOKIR TOTAL.** Gate run 2026-12-21 00:49 WIB gagal ("The first result from the daemon was empty", `docs/GRADLE-GATE-LOG.md`); diagnosis 01:09 WIB 0 output, exit 124; approval diagnosis TIMEOUT dan diagnosis **tidak boleh diulang tanpa Malik meminta**. Akibatnya: **353 `@Test` Kotlin tertulis, 0 dieksekusi; 0 APK pernah di-build.**
- **Rust TIDAK saya jalankan ulang.** Berbeda dengan Final Review 2 (yang menjalankan `cargo test` sendiri), di VM subagent ini **`cargo` tidak tersedia** (`cargo: command not found`). Angka Rust 115 passed / 0 failed / 18 ignored di laporan ini adalah **kutipan LEDGER + laporan tim**, bukan hasil perintah saya. Saya tidak bisa mengonfirmasi atau membantahnya dari VM ini.
- **Semua verdict Kotlin adalah level kode/statis**, kecuali prediksi kegagalan tes yang didukung reproduksi kotlinc oleh reviewer terkait (dicatat di tempatnya). Tidak ada satu pun klaim "lolos" tanpa bukti eksekusi di laporan ini.
- **Live API tidak saya probe.** Klaim live di §1.1/§2 (FR3-08) berasal dari dokumen working-tree yang belum commit dan saling bertentangan — saya laporkan sebagai inkonsistensi, bukan fakta.

## Ringkasan eksekutif

- **Rust: kuat menurut catatan, tapi tidak terverifikasi ulang oleh saya.** LEDGER mencatat `cargo test` 115 passed / 0 failed / 18 ignored, clippy 0 warning, fmt bersih (HEAD `b65f113`/`006b9a3`). Fix Pass 3–4 menutup N9 (peekNextId), S-02 (batas body JSON 10 MB), dan sebagian S-01/S-05. Live terakhir yang tercatat di dokumen ter-commit: **13 passed, 2 failed** (audio fallback Lokal, F2 — sudah diruling Malik sebagai keterbatasan yang diterima).
- **Kotlin: lebih buruk dari yang dilaporkan Final Review 2.** Bukan hanya "0 dieksekusi" — audit gelombang baru membuktikan **7 error kompilasi pasti di `main`** (6 di `PlaybackService.kt` + 1 di `PlayerViewModel.kt:68`) yang, bila benar, menggagalkan kompilasi **seluruh modul `app`**, plus **kemungkinan besar error build** dari Compose Compiler 1.5.15 vs Kotlin 2.1.0 tanpa plugin Compose. Di sisi tes, **113 dari 353 `@Test` (±32%) diprediksi tidak bisa dikompilasi atau gagal di `setUp`** (lihat FR3-03) — termasuk seluruh 53 tes `PlayerViewModelTest` yang justru mengunci perbaikan Fix Pass 2–4.
- **Perbaikan besar Fix Pass 2–3 TERVERIFIKASI di kode HEAD oleh saya:** F1 (cache di-wire via `newWithCache` + `sharedCore`), F4 (satu instance `MusicToday`), F5 (flag fallback di-reset), F7 (deadline operasi 30/20 dtk), N4 (`plainLyrics`), N8 (Explore/Charts), N9 (1× `audio()` di semua jalur putar utama), UX-03 (Coil 3), UX-07 (autoplay), WIRING §4.1 (satu mesin playback), F3 (antrean diisi + `next()` tidak lagi merusak state). Ini kemajuan nyata sejak FR2 — tetapi semuanya tetap **klaim tertulis** sampai Gradle jalan.
- **Temuan baru: 16 (FR3-01 s.d. FR3-16, §2).** Yang paling berat: FR3-01/FR3-02 (7 error kompilasi `main`), FR3-03 (113 tes diprediksi gagal), FR3-04 (risiko crash startup WorkManager), FR3-05 (Compose Compiler), FR3-08 (live memburuk 13/5 + dua dokumen working-tree saling bertentangan).
- **Keputusan: Task 6 BELUM SIAP. Task 7 BELUM SIAP.** Alasan di §4. v1.0.0 **TIDAK BOLEH dirilis**.

---

## 1. Ringkasan temuan terpenting per area (dengan bukti)

### 1.1 Rust core — kuat menurut catatan, tidak terverifikasi ulang oleh saya

| Klaim | Sumber | Status di review ini |
|---|---|---|
| `cargo test` 115 passed, 0 failed, 18 ignored | LEDGER (Fix Pass 4, HEAD `a0504bf` + fmt/clippy `006b9a3`/`b65f113`) | ⚠️ **Dikutip, tidak dijalankan ulang** — `cargo` tidak ada di VM ini. Suite baru sejak FR2: `response_size_limit` 6/6, `security_url_validation` 5/5, `operation_deadline` 4, `fallback_flag` 2, `bridge_cache` 2. |
| Clippy 0 warning, fmt bersih | LEDGER 00:44–00:46 WIB | ⚠️ Dikutip (clippy sempat tidak tersedia, lalu diinstal + 5 peringatan diperbaiki). |
| Live `-- --ignored` 13 passed, 2 failed | FR2 (HEAD `1f2c9c8`); LEDGER | ⚠️ Pengukuran terakhir di dokumen ter-commit. **Diragukan di HEAD ini** — lihat FR3-08. |
| Batas body JSON 10 MB (S-02) | Fix Pass 4 item 2; SEC-TLS-FOLLOWUP F-02 | ✅ **Tertutup** (menurut laporan): `core/src/body_limit.rs`, dipakai di semua GET ytapi + POST Innertube; tes 6/6. Sengaja tidak membatasi file unduhan/stream. |
| N9 residu — `peekNextId()` | Fix Pass 4 item 1; LEDGER | ✅ **Tertutup di kode** (menurut laporan): `peekNextId()`/`peekPreviousId()` murni; `advance()`/`previous()` kini peek → prefetch → `nextWithStream` (0× `audio()` bila metadata ada). Sisa 2 jalur masih bisa 2×: `next(id)`/`previous(id)` berargumen bila `trackMeta` miss, dan fallback saat prefetch gagal. |
| F2 audio Lokal `LOGIN_REQUIRED` | REGRESSION-REPORT §4b; FALLBACK-F2-LIMITATIONS.md; LEDGER ruling 00:18 WIB | **Keterbatasan yang diterima (ruling Malik): ytapi tetap jalur utama; Lokal hanya cadangan home/search; audio Lokal TIDAK diperbaiki.** Pola gagal intermiten (kadang lolos, kadang gagal — bot-check YouTube), bukan permanen. |
| `parse_audio` URL kosong | `fixes/bridge-empty-url.md` | ❓ **Tidak jelas statusnya di HEAD ini** — proposal 2026-12-20 mencatat string kosong masih lolos parse (tes `parse_audio_empty_best_url_is_an_error` gagal saat itu). Tidak ada laporan gelombang baru yang mengonfirmasi penutupannya. Perlu cek ulang saat gate terbuka. |

### 1.2 Kotlin — kompilasi: 7 error pasti + 2 kemungkinan besar error build

| Temuan | Sumber | Bukti |
|---|---|---|
| **6 error kompilasi pasti di `PlaybackService.kt`** — `onPlay`, `onPlayFromMediaId`, `onPause`, `onStop` meng-override metode yang tidak ada di `androidx.media3.session.MediaSession.Callback`; `MediaSession.Builder.setCallback(callback, Handler)` 2-argumen tidak ada; `SessionResult.RESULT_ERROR` tidak ada | AUDIT-KOTLIN-PLAYER A1–A6 | ✅ **Terverifikasi oleh saya di HEAD:** `PlaybackService.kt:220,225,250,255` (override), `:80` (`setCallback`), `:246` (`RESULT_ERROR`). Seluruh desain `SessionCallback` meniru API lama (`MediaSessionCompat.Callback`), bukan Media3 1.5.0 — perbaikan = tulis ulang callback mengikuti pola Media3 (`onAddMediaItems`/`onSetMediaItems`/`ForwardingPlayer`), bukan tambal sulam. Satu error saja menggagalkan kompilasi seluruh modul `app`. |
| **1 error kompilasi pasti di `PlayerViewModel.kt:68`** — extension `smallThumbnail()` dipanggil fully-qualified tanpa receiver | AUDIT-KOTLIN-NAV A1; AUDIT-KOTLIN-PLAYER B1 | ✅ **Terverifikasi oleh saya:** `coverUrl = com.musictoday.data.smallThumbnail()?.url` di dalam `fun MusicItem.toQueueTrack()`; file tidak meng-import `smallThumbnail`. Perbaikan 1 baris + 1 import. |
| **Compose Compiler 1.5.15 vs Kotlin 2.1.0 + plugin Compose tidak diterapkan** | AUDIT-KOTLIN-NAV B1; AUDIT-KOTLIN-LIBRARY B1 | ✅ **Terverifikasi oleh saya:** `build.gradle.kts:4` Kotlin 2.1.0; `app/build.gradle.kts:51` `kotlinCompilerExtensionVersion = "1.5.15"`; tidak ada `org.jetbrains.kotlin.plugin.compose` di plugin. Tabel kompatibilitas resmi: 1.5.15 ↔ Kotlin 1.9.25; sejak Kotlin 2.0 compiler adalah plugin yang diversikan sama dengan Kotlin. Kemungkinan besar error build; hanya Gradle yang bisa memastikan. |
| `androidx.core:core-ktx` dipakai tapi tidak dideklarasi | AUDIT-KOTLIN-NAV B2 | ✅ **Terverifikasi sebagian oleh saya:** `MainActivity.kt:28` meng-import `androidx.core.content.ContextCompat`; `app/build.gradle.kts` tidak mendeklarasi `core-ktx` (grep saya tidak menemukan). Bisa tertutup oleh dependensi transitif — hanya build yang memastikan. |
| Lapisan lain siap kompilasi secara statis | AUDIT-KOTLIN-DATA (0 pasti), -HOME-SEARCH (0), -DOWNLOAD (0 pasti), -DETAIL (0 pasti), -LIBRARY (0 pasti), -PLAYER-UI (0 pasti) | Semua audit sepakat: tidak ada import hilang/simbol tak ada/ketidakcocokan tipe di luar 7 error di atas. Validasi KSP Room atas `PlaylistSongPair` + JOIN (DATA B1, LIBRARY B2) hanya bisa diputuskan kompiler. |

**Koreksi atas FR2:** FR2 tidak memeriksa `PlaybackService.kt` sedalam ini dan tidak mencatat satu pun dari 7 error di atas. Vonis "Kotlin: 252 tes tertulis, 0 dieksekusi" kini harus dibaca: **bukan hanya belum dieksekusi — modul `app` diprediksi tidak bisa dikompilasi sama sekali** sampai FR3-01/FR3-02/FR3-05 diperbaiki.

### 1.3 Tes Kotlin — 353 tertulis, 0 dieksekusi, ±113 diprediksi gagal sebelum jalan

| Temuan | Sumber | Bukti |
|---|---|---|
| `PlayerViewModelTest.songStream()` kehilangan `fetchedAtUnix` + 3 literal `UInt` untuk field `ULong?` → seluruh file (53 tes) gagal kompilasi | REVIEW-TEST-BRIDGE A1; REVIEW-TEST-VIEWMODEL A1 | ✅ **Terverifikasi oleh saya:** `PlayerViewModelTest.kt:150-165` — 8 argumen, tanpa `fetchedAtUnix`; `313u`, `21540u`, `152514u`. Pembanding benar: `SharedCoreWiringTest.kt:85-89` memakai `uL` + `fetchedAtUnix`. File ini mengunci semua perbaikan Fix Pass 2/3/4 (F3, UX-07, N9, posisi fallback, `peekNextId`) — jadi perbaikan terpenting justru tanpa pengunci tes yang bisa jalan. |
| Literal `UInt` untuk `MusicItem.durationSeconds: ULong?` di 4 file → 36 tes gagal kompilasi | REVIEW-TEST-BRIDGE A2 | ✅ **Terverifikasi oleh saya:** `ArtistViewModelTest.kt:71`, `AlbumViewModelTest.kt:70`, `PlaylistViewModelTest.kt:70`, `QueueTracksTest.kt:26,75` — semua `313u`/`280u`/`180u`. |
| `DownloadWorkerTest` SAM pada interface Kotlin biasa → seluruh file (7 tes) gagal kompilasi | REVIEW-TEST-DOWNLOAD A1 | Direproduksi reviewer dengan kotlinc 1.9.23 (error `interface DownloadUrlProvider does not have constructors`); ✅ **terverifikasi oleh saya** bahwa `DownloadWorker.kt:36` adalah `interface` biasa (bukan `fun interface`) dan `DownloadWorkerTest.kt:108` memakai `DownloadUrlProvider { FAKE_URL }`. Komentar produksi `DownloadWorker.kt:47-50` yang mengklaim SAM "tetap kompil" ikut **salah**. |
| `LibraryTest` tanpa `@RunWith(RobolectricTestRunner)` → 10 tes gagal di `setUp` | REVIEW-TEST-LIBRARY A1 | ✅ **Terverifikasi oleh saya:** `app/src/test/java/com/musictoday/data/local/LibraryTest.kt` (kelas baris 18) tanpa `@RunWith`; pembanding `EntityTest.kt:38` memakainya. |
| `LibraryViewModelTest` tanpa runner → 7 tes gagal di `setUp` + 1 assertion urutan favorit salah (`[songA, songB]` vs DAO `ORDER BY addedAt DESC` → `[songB, songA]`) | REVIEW-TEST-VIEWMODEL A4, A5 | A4/A5 konsisten dengan pola A1 Library. |
| 2 tes `PlayerViewModelTest` berpremis kedaluwarsa sejak Fix Pass 3 (A2: antrean fake "habis" sudah salah karena `playWithStream`; A3: `audioSource.calls` diharapkan `["song-1"]`, nyatanya kosong karena prefetched stream) | REVIEW-TEST-VIEWMODEL A2, A3 | Penalaran terhadap `PlayerViewModel.kt:292-340,363-367` + `PlayerRepository.kt:297-302`. |
| **Tidak ada tes langsung untuk `RustAudioSource`/`toStreamInfo()`** — pemetaan bridge → `StreamInfo` (koreksi umur M1, pemetaan error) tanpa pengunci | REVIEW-TEST-BRIDGE C1; TEST-PLAN P0-1 | Celah terbesar menurut T6 + QA LEAD. |
| `PlaybackService`: 0 tes | TEST-PLAN P0-2 | Jalur crash I2/C3 tidak terbukti; catatan: TEST-PLAN P0-2 merujuk `onPlayFromMediaId` yang menurut AUDIT-KOTLIN-PLAYER justru tidak ada di Media3 — rencana tes ini harus ditulis ulang bersama perbaikan FR3-01. |
| `PlayerRepositoryTest`: (a) tidak ada — bersih | REVIEW-TEST-PLAYER-REPO | Satu-satunya file tes yang diprediksi bersih total (48 tes, termasuk `peekNextId`, `playWithStream`, shutdown timer). Kontras ini penting: lapisan repository teruji paling kuat; yang rusak adalah ViewModel/bridge/download/library test. |
| LRC: (a) tidak ada; 2 meragukan (B1 klaim format jam terlalu luas; B2 angka raksasa → `NumberFormatException` tak diuji) | REVIEW-TEST-LRC | 46 tes diverifikasi satu per satu terhadap `MusicRepository.kt:69-97`. |
| Robolectric 4.13 vs `targetSdk`/`compileSdk` 35 | REVIEW-TEST-DOWNLOAD B1; REVIEW-TEST-LIBRARY B4 | Robolectric 4.13 hanya mendukung s.d. SDK 34 — SDK fallback belum pasti; hanya eksekusi yang memastikan. |

**Hitungan saya (agregat, tanpa tumpang tindih):** 89 (lingkup bridge: 53 PlayerViewModel + 36 detail/queue) + 7 (DownloadWorker) + 10 (LibraryTest) + 7 (LibraryViewModelTest) = **113 dari 353 `@Test` (±32%) diprediksi tidak bisa dikompilasi atau gagal di `setUp`**. Sisanya (±240) belum tentu lolos — hanya belum ditemukan alasan pasti gagalnya secara statis. Hitungan `@Test` saya: **353 di 23 file** (cocok dengan LEDGER/HILT).

### 1.4 Playback — satu mesin (kemajuan besar), tapi error player buta + autoplay rapuh

- **Satu mesin playback TERVERIFIKASI (koreksi atas FR2).** ✅ Grep saya: hanya satu `ExoPlayer.Builder` di `app/src/main` (`PlaybackService.kt:148`) + satu konstruksi `PlayerRepository` (`:149`); `MainActivity.kt:86-93` (komentar) + `:120` (`PlaybackService.getEngine(context).repository`) mengonfirmasi penghapusan mesin kedua di Fix Pass 2 Wave 2. Klaim FR2 "dua mesin playback" (WIRING-REVIEW §4.1) **sudah kedaluwarsa**.
- **Autoplay TERVERIFIKASI di kode.** ✅ `NavGraph.kt:304` (`autoplay = true`), `:296-310` (antrean titipan); `PlayerViewModel.kt:118-119,180` (param `autoplay`, `autoAdvanceEnabled`). UX-07 tertutup di kode.
- **Antrean diisi dari UI TERVERIFIKASI di kode.** ✅ `NavGraph.kt:179` (`onPlaySong: (List<QueueTrack>, Int) -> Unit`), `:196-197`, `:240,265,278`; `PlayerViewModel.kt:243` (`setQueue(initialQueue...)`), `:633,650`. F3 FR2 sebagian besar tertutup (lihat §3).
- **Tidak ada `Player.Listener` di ExoPlayer mana pun** (AUDIT-KOTLIN-PLAYER C2): `onPlayerError` (URL tak bisa dibuka, format tak didukung, jaringan putus saat streaming) tidak pernah diamati — tidak masuk `playbackError`, tidak tampil ke user. Jalur I2 hanya menutup gagal `getAudio()` (sebelum audio sampai ke player), bukan gagal pemutaran itu sendiri.
- **Autoplay STATE_ENDED bergantung penuh pada Activity hidup + controller terhubung** (C3): bila Activity dihancurkan (background murni) atau controller gagal terhubung, tidak ada sinyal ENDED dan antrean tidak maju. Fallback pengamat posisi diam bila durasi `null` (`PlayerViewModel.kt:698`) dan `onSongFinished` menolak bila `isPlaying` false (`:674`).
- **ExoPlayer tidak pernah di-release; `close()` dan `PlaybackService.setSleepTimer` mati** (C4): tidak ada `exoPlayer.release()` di `app/src/main`; `PlayerRepository.close()` tidak dipanggil siapa pun; timer habis dari UI hanya `pause()`, service/notifikasi tetap ada.
- **Dua jalur kontrol ke mesin yang sama bisa membuat state `playing` divergen** (C1): MediaController vs repository langsung; `onPlaybackStarted` tidak menyala untuk resume dari notifikasi (C12).

### 1.5 Data / Room / Library — statis bersih, wiring fitur mati

- Audit DATA + LIBRARY: 0 error kompilasi pasti; 12 pemanggilan bridge cocok binding; Room 7 tabel + migrasi v1→v2 + transaksi + anti-N+1 **tertutup di kode** (M4/M9/M10/M14/M15 — verifikasi FR2 masih berlaku, tidak ada laporan baru yang membatalkannya).
- **Tetapi:** tidak ada migrasi nyata (`fallbackToDestructiveMigration`, LIBRARY C1); tanpa foreign key/indeks di semua kolom referensi (C3, proposal `fixes/room-foreign-keys-indices.md` belum diterapkan); transaksi tidak atomik di 3 tempat tersisa (C2); `addFavorite` tidak transaksional (DATA C6); `markDownloaded` tidak memastikan baris `songs` ada (LIBRARY C5).
- **Wiring playlist lokal mati** (LIBRARY C4; UX-REVIEW-2 N-01): tap playlist di Library = no-op (`LibraryScreen.kt:63` `onPlaylistClick = {}`, NavGraph tidak memasok handler); tidak ada UI buat playlist; tidak ada rute detail playlist lokal.
- **Dua `smallThumbnail()` berbeda** (DATA C7, DETAIL C2, NAV C3) — legal tapi rapuh; salah satunya kini menjadi error kompilasi FR3-02.

### 1.6 Download — mesin benar, tidak bisa dimulai, risiko crash startup

- Mesin: Range/resume 206, `CancellationException` dilempar ulang (I10), `fail()` melindungi file COMPLETED — benar menurut AUDIT-KOTLIN-DOWNLOAD lampiran + FR2 §7.
- **Tidak ada satu pun pemanggil `DownloadWorker.enqueue()` di `app/src/main`** — ✅ terverifikasi ulang oleh saya (grep 0 hasil). N5 FR2 masih terbuka penuh; UX-REVIEW-2 N-02 menaikkan ini ke **Critical** (bersama tidak adanya tombol favorit + buat playlist).
- **B-1 — risiko crash startup (AUDIT-KOTLIN-DOWNLOAD):** `workManagerConfiguration` (`MusicTodayApp.kt:98-104`) membaca `lateinit var downloadUrlProvider` (diisi di `onCreate` `:77`), sementara WorkManager 2.10.0 auto-init lewat `androidx.startup.InitializationProvider` **sebelum** `Application.onCreate()`; manifest tidak menonaktifkan auto-init. Bila rantai ini benar → `UninitializedPropertyAccessException` sebelum satu layar tampil. Klasifikasi (b): belum bisa dibuktikan statis — **verifikasi pertama saat gate terbuka adalah meluncurkan aplikasi dan melihat logcat**.
- B-2..B-5 (DOWNLOAD): pembatalan coroutine sejati tidak mencatat CANCELLED + tidak menghapus parsial (baris `downloads` macet DOWNLOADING selamanya); `fail()` jalur provider-gagal hanya menghapus parsial `.opus`, parsial `.mp3` yatim; resume 206 tidak memvalidasi `Content-Range`; `contentLength() == -1` merusak `totalSize` (progres bisa melompat ke 100% di tengah jalan); `fail()` selalu `Result.failure()` bahkan untuk CANCELLED (DB bilang CANCELLED, WorkManager bilang FAILED).
- C-2: `downloadedPath`/`isDownloaded` tidak pernah dibaca pemutar lokal — **file unduhan tidak pernah diputar**.

### 1.7 UI / UX / lirik / states — fitur inti jalan di kode, permukaan fitur bolong

- **Yang tertutup sejak FR2 (terverifikasi oleh saya):** N4 `plainLyrics` (`MusicRepository.kt:53-60` `resolveLyrics` + `:218-222`); N8 Explore/Charts (`HomeViewModel.kt:69-76,93-94`, grup "Jelajahi"/"Tangga Lagu"); UX-02 (rute player/lirik ber-argumen + encode); UX-06 MiniPlayer terpasang (`MainActivity.kt:188-232`).
- **N-02 [Critical, UX-REVIEW-2]:** tidak ada satu pun UI yang bisa menambah favorit, memulai unduhan, atau membuat playlist. `LibraryViewModel` hanya punya `removeFavorite`/`deletePlaylist`; `LibraryRepository.addFavorite`/`createPlaylist` ada tapi tak dipanggil UI.
- **N-05 [Important]:** Player tidak menampilkan antrean sama sekali (`PlayerUiState` tidak mengekspos daftar/indeks antrean) — tombol Berikutnya/Sebelumnya bekerja buta.
- **N-06 [Important] + A11Y-20:** Player tanpa progress/seek bar, tanpa waktu berjalan/sisa. Posisi nyata sudah ada di bawah (`PlayerRepository.positionMs`, dipakai `LyricsScreen` polling 500 ms) tapi tidak diekspos ke `PlayerUiState`.
- **N-01/N-03/N-04:** playlist Library tak bisa dibuka; unduhan gagal tak bisa resume/retry dari UI (tanpa progress bar); baris unduhan menampilkan ID mentah (`MPREb_…`) — juga COPY-01 (Critical) + A11Y-17.
- **G1/G2/G3 [UX-STATES-REVIEW, terburuk]:** Player error tanpa tombol coba lagi + metadata tak pernah dimuat ulang (satu gagal `audio()` → judul kosong permanen sampai keluar-masuk); Lyrics error tanpa retry (satu-satunya retry adalah keluar-masuk layar); Library: error aksi apa pun menelan keempat seksi (error hapus → seluruh layar jadi layar error).
- **G5/G7:** 8 pesan error membocorkan `e.message` mentah (`"v1=404"`) ke pengguna di 5 layar (juga COPY-02 Critical); tidak ada deteksi konektivitas — semua error berbunyi "periksa koneksi internet" (429/500/`success=false` ikut disamaratakan); banner fallback hanya di Home, 8 dari 9 layar tak bertanda saat hasil dari jalur lokal.
- **Lirik (LYRICS-REVIEW, status campuran):** L1/N4 tertutup (plainLyrics); L2 diklaim tertutup Fix Pass 2 (positionMs) — **tidak saya verifikasi independen** (AUDIT-KOTLIN-PLAYER-UI C3 vs C10 tampak bertentangan soal pemakaian `positionMs` di produksi); L3 (tanpa auto-scroll), L5 (`[offset:]` tak diterapkan), L7 (artist/title kosong tak divalidasi) masih terbuka; L6 (lirik tak di-cache, tanpa fallback lrclib/lyrics.ovh) masih terbuka.
- **Moods tetap tidak terjangkau** (semua audit sepakat): `MoodsScreen` 161 baris tanpa rute, tanpa entri bottom-nav, tanpa tautan dari Home — ✅ terverifikasi oleh saya (grep `Moods` di `NavGraph.kt`/`MainActivity.kt` = 0). Termasuk grup "Jelajahi" di Home yang tidak menaut ke mana pun.
- **Search masih mengabaikan `response.success`** — ✅ terverifikasi oleh saya (grep `success` di `SearchViewModel.kt` = 0 hasil; Home memeriksa di `HomeViewModel.kt:85`). Proposal `fixes/ui-home-search-searchviewmodel-success-flag.md` + REVIEW-TEST-VIEWMODEL C2 + UX-STATES G9 sepakat. Saat ini ditutup lapisan Rust (`check_success`) — laten, bukan aktif.
- **Copy (UX-COPY-REVIEW):** COPY-03 "Library" masih Inggris di 4 tempat (saran: "Koleksi"); COPY-07 "Ulang: Satu" ambigu; COPY-11 "Coba lagi" vs "Muat ulang" tidak konsisten; COPY-05 "lirik tidak tersedia" huruf kecil tanpa titik.

### 1.8 Aksesibilitas — nol API a11y, permukaan memburuk karena layar baru

- A11Y-REVIEW (lama): tidak ada satu pun warna/tipe kustom; nol API aksesibilitas di seluruh kode UI; sebagian besar layar tidak terjangkau.
- A11Y-REVIEW-2: dari A11Y-01–15, sebagian besar **masih berlaku** (A11Y-02, -04, -06, -07, -08, -09, -10, -11, -13, -14, -15); hanya sebagian terjawab (A11Y-01 sisa MoodsScreen; A11Y-03 sisa sleep timer/bottom nav/kartu mood; A11Y-05 sisa spinner telanjang + nol liveRegion; A11Y-12 highlight bergerak, umumkan + auto-scroll belum).
- **Baru A11Y-16–21:** tombol "Hapus" ganda berlabel identik + aksi destruktif tanpa konfirmasi (Library); baris unduhan membacakan songId mentah + progres hanya teks persen tanpa semantics; clickable bersarang baris playlist + tombol Hapus; banner mode cadangan tidak diumumkan ke TalkBack (tanpa `liveRegion`); Player tanpa posisi/seek untuk TalkBack; MoodsScreen tetap tidak terjangkau.
- Penilaian saya: a11y adalah utang terbesar kedua setelah kompilasi — karena **nol** `contentDescription`/`semantics`/`liveRegion` di seluruh UI, dan setiap layar baru (Library) mengulang pola yang sama.

### 1.9 Keamanan — perbaikan nyata di jalur ytapi, risiko inti tetap terbuka

| Item | Status |
|---|---|
| S-01 TLS | **Risiko sesungguhnya masih terbuka penuh** (SEC-TLS-FOLLOWUP): yang diperbaiki Fix Pass 3 hanya dokumentasi (komentar `Cargo.toml` jujur: webpki-roots, bukan "Android's store"). Trust anchor tetap Mozilla webpki-roots 1.0.12 beku di lockfile; Android system store tetap tidak dipakai; Network Security Config tetap di-bypass jalur Rust; pinning tetap tidak ada; `rustls-platform-verifier` belum (butuh ruling Malik); uji TLS di HP nyata belum pernah; jadwal pembaruan webpki-roots tidak ada; tidak ada file NSC. |
| S-02 proxy trust | **Sebagian tertutup:** batas body 10 MB (Fix Pass 4); `.https_only` kondisional; validasi https URL server. **Tetap terbuka:** kepercayaan penuh pada operator proxy tak dikenal (`ytapi.apime.cyou` + SnapYT); perubahan perilaku API tanpa pemberitahuan adalah skenario paling mungkin (SEC-PROXY-TRUST §3.6) — relevan dengan FR3-08. |
| S-05 URL validation | **Sebagian tertutup** (jalur ytapi: `require_https_url` di `parse_audio`/`parse_download`, `.https_only`, `requireHttps` Kotlin). **Celah baru F-01:** URL stream audio jalur fallback Lokal TIDAK divalidasi `https` sama sekali (`local.rs` `parse_player_response`; `PlayerRepository.kt:314-316` hanya `require(url.isNotBlank())`). Mitigasi sebagian yang belum teruji: ExoPlayer + `usesCleartextTraffic=false` seharusnya memblokir `http://` di API 28+. |
| S-03 impersonasi Innertube (UA iOS palsu) | Terbuka (tidak ada laporan gelombang baru yang menutupnya; risiko legal/ketergantungan dicatat SECURITY-AUDIT). |
| S-04 signing | **Terbuka** — ✅ terverifikasi oleh saya: tidak ada `signingConfig` di `app/build.gradle.kts`; APK rilis akan ditandatangani debug keystore. Draf lengkap ada di RELEASE-SIGNING.md. |
| S-06 tabrakan kunci cache (`"a/b"` vs `"a_b"`) | Terbuka (SECURITY-AUDIT); catatan FR2 soal tabrakan `"a-b"` vs `"a b"` tetap dugaan. |
| S-07 `safeId` kosong → semua ID non-alfanumerik menulis file yang sama | Terbuka. |
| S-08 `WAKE_LOCK` mati di manifest | Terbuka. |
| S-09 DB/cache/unduhan tidak terenkripsi at rest | Terbuka (dicatat, bukan P0). |
| S-10 OkHttp 4.12.0 (bukan 4.12.1) | Terbuka (SEC-DEPENDENCY-AUDIT: P1). Media3 1.5.0 kedaluwarsa signifikan tanpa CVE; Room 2.6.1 maintenance-only; JNA 5.16.0 P2; uniffi 0.29.5 → 0.33.0 tertinggal (update berisiko, tunda pasca-rilis); reqwest 0.12.28 → 0.13.x lini baru (tunda). |
| S-11 MediaSession tanpa allowlist controller; S-12 tanpa dependency locking | Terbuka. |

### 1.10 Performa / APK — target ≤5 MB hampir pasti gagal bahkan di skenario terbaik

- **Angka terukur (PERF-APK-COMPONENTS, diukur ulang 01:47–01:55 WIB):** `.so` Rust mentah arm64 5.760.176 B / strip 3.782.632 B; armv7 3.995.888 B / strip 2.420.676 B; total mentah 9.756.064 B. **JNA membawa `.so` sendiri** (`libjnidispatch.so` +168.328 B arm64 / +126.496 B armv7) — belum dihitung PERF-BUDGET lama.
- **Skenario terbaik (arm64 saja + strip, termasuk JNA): sisa hanya 1.302.560 B (1,24 MiB)** untuk dex+res+manifest+overhead. Estimasi dex dari bytecode dependensi yang **terukur**: ±2,2–5,7 MB dengan R8, **belum termasuk Compose/Coil/kode app** (artefak Compose/Coil tidak terukur dari sandbox). **Verdict P1: hampir pasti GAGAL bahkan dengan syarat kumulatif.** Satu-satunya yang bisa membalikkan verdict adalah angka dex nyata dari APK pertama.
- **Rekomendasi P3 (PERF-ABI-SPLIT §8): split per ABI** (bukan arm64-only — pengguna arm64 tidak menghemat apa pun dari membuang varian armv7; yang dibayar hanya kompleksitas distribusi 2 file + panduan pilih ABI). Prasyarat kumulatif: strip `.so` jadi bagian build (`[profile.release] strip = true` — saat ini **tidak ada `[profile.release]` sama sekali**, `opt-level` default 3, `strip` default `"none"`, `lto` false; RUST-DEPS-MSRV §7), R8 + `proguard-rules.pro` (draf lengkap di PERF-R8-CONFIG.md, belum diterapkan; `isMinifyEnabled = false` saat ini — ✅ terverifikasi oleh saya), lalu ukur APK pertama sebelum memutuskan N6.
- **Cold start <2 dtk — belum terukur, ada 3 risiko di kode (PERF-COLDSTART-PLAN §5):** (1) `MusicTodayApp.onCreate` membangun semuanya sinkron di main thread (client reqwest + `FileCache` + JNA load `.so` dua kali `loadIndirect`); (2) `MainActivity.onCreate` memanggil `startService(PlaybackService)` **sebelum** `setContent` — pengguna yang hanya membuka Beranda membayar seluruh mesin playback sebelum frame pertama; (3) tidak ada splash screen (jendela kosong putih selama start). Rencana ukur lengkap tersedia (cold start + RAM plan dengan skenario S0–S8, metrik PSS TOTAL, `dumpsys meminfo`).
- **RAM <100 MB — belum terukur** (butuh APK + perangkat; skenario gate S2 memutar musik). Beban yang belum terukur: dua jalur kontrol playback, 4 instance `MusicToday` lama sudah disatukan jadi 1 (F4 tertutup), ExoPlayer + MediaSession + HandlerThread di jalur start.
- **Tidak ada `.so` x86_64** (✅ terverifikasi oleh saya: hanya `arm64-v8a` + `armeabi-v7a`) — emulator standar x86_64 tidak bisa menjalankan build ini; pengukuran Task 6 butuh perangkat fisik ARM atau build x86_64.

### 1.11 Hilt / DI — analisis lengkap, rekomendasi: tunda migrasi, rapikan manual

- **Fakta (HILT-COST-BENEFIT, HILT-MANUAL-DI-AUDIT, HILT-MIGRATION-DESIGN):** PLAN mewajibkan Hilt ("Kotlin 2.x + Jetpack Compose + Media3 + Room + **Hilt (UI & playback)**"), tapi `grep -i hilt` di `app/` = 0 kode; DI manual tersebar di 5 lokasi wiring; 9 ViewModel (6 menerima argumen runtime navigasi → butuh `@AssistedInject` bila migrasi); 153 konstruksi ViewModel langsung di 353 tes.
- **Rekomendasi tim Hilt (bukan keputusan): Opsi 3 — tunda migrasi sampai setelah v1.0.0** (tepatnya setelah build Gradle pertama lolos hijau + APK pertama terukur) **+ Opsi 2 — rapikan DI manual sekarang** (dokumen composition root, samakan gaya factory, jangan tambah singleton manual). Alasan: manfaat kecil (factory assisted tetap ada), migrasi kini tidak dapat diverifikasi (0 tes hijau sebagai baseline), anggaran APK tidak memberi ruang untuk dex Hilt yang belum terukur. Desain migrasi lengkap tersedia (modul Core/Database/Playback/Worker, urutan bertahap aman, dampak APK/build) untuk saat ruling diputuskan.
- **N7 tetap butuh ruling Malik.** Satu baris LEDGER ("DI manual dipertahankan sampai v1.0.0; ditinjau ulang setelah build pertama hijau + APK terukur") menutup lubang proses dengan biaya nol — belum ditulis.

### 1.12 Rilis — tidak siap di semua sumbu

- **Verdict RELEASE-CHECKLIST: TIDAK SIAP RILIS** (v1.0.0 tidak boleh dirilis): Gradle blokir total; 353 tes 0 dieksekusi; keystore belum ada + K1–K6 belum dijawab Malik (analisis lengkap di RELEASE-KEYSTORE.md: rekomendasi kunci baru, hanya Malik memegang password, cadangan wajib sebelum rilis pertama, update tidak bisa menimpa APK asli); APK ≤5 MB hampir pasti gagal universal; kanal update + feedback belum diputuskan (desain lengkap di RELEASE-CHANNEL.md: sideload, `version.json` statis, Rp0; distribusi + verifikasi SHA-256 + rollback di RELEASE-DISTRIBUTION.md); release notes masih draf (RELEASE-NOTES-DRAFT.md, dengan Bagian B yang jujur soal status verifikasi).
- **Signing:** draf `signingConfigs` + `buildTypes` lengkap tersedia (RELEASE-SIGNING.md) — kredensial lewat variabel lingkungan saat build atau `~/.gradle/gradle.properties`, tidak pernah di repo; `.gitignore` sudah melindungi file sensitif (satu celah kecil dicatat RELEASE-KEYSTORE §0.2).
- **Versioning:** siap nilainya (1.0.0), belum pemeriksaan akhir. Kanal update/feedback: desain selesai, keputusan belum.

---

## 2. Temuan BARU (tidak ada di FINAL-REVIEW maupun FINAL-REVIEW-2)

ID memakai prefix **FR3-**. Provenance dicantumkan: sebagian berasal dari laporan gelombang 1–4 tim 50 agent (yang belum pernah masuk final review), sebagian dari verifikasi saya sendiri di HEAD. "Baru" di sini berarti **baru relatif terhadap kedua final review sebelumnya** — bukan klaim bahwa tidak ada worker yang pernah melihatnya.

### Critical

#### FR3-01 — [Critical] 6 error kompilasi pasti di `PlaybackService.kt` — modul `app` diprediksi tidak bisa dikompilasi sama sekali
- **Sumber:** AUDIT-KOTLIN-PLAYER A1–A6 (worker A2); **terverifikasi oleh saya** di HEAD (`PlaybackService.kt:80,220,225,250,255`, `:246`).
- **Isi:** `onPlay`/`onPlayFromMediaId`/`onPause`/`onStop` meng-override metode yang tidak ada di `androidx.media3.session.MediaSession.Callback`; `setCallback(callback, Handler)` 2-argumen tidak ada; `SessionResult.RESULT_ERROR` tidak ada (konstanta yang benar bernama lain). Seluruh `SessionCallback` meniru API lama, bukan Media3 1.5.0.
- **Dampak:** satu error saja menggagalkan kompilasi seluruh modul `app` (main + test). Ini pemutus yang lebih fundamental daripada Gradle: bahkan setelah gate Gradle terbuka, build pertama **diprediksi gagal** sampai callback ini ditulis ulang mengikuti pola Media3.
- **Perbaikan:** tulis ulang `SessionCallback` (hapus `onPlay*`/`onPause`/`onStop`; perintah play/pause/stop dari controller diteruskan langsung ke `Player`; intersepsi lewat `onAddMediaItems`/`onSetMediaItems`/`onPlayerCommandRequest`/`ForwardingPlayer`); perbaiki `setCallback` 1-argumen; ganti `RESULT_ERROR` dengan konstanta Media3 yang benar. Lihat AUDIT-KOTLIN-PLAYER §5.

#### FR3-02 — [Critical] `PlayerViewModel.kt:68` — extension dipanggil fully-qualified tanpa receiver (error kompilasi `main`)
- **Sumber:** AUDIT-KOTLIN-NAV A1; AUDIT-KOTLIN-PLAYER B1; **terverifikasi oleh saya** (`PlayerViewModel.kt:63-70`, import `:6` tidak memuat `smallThumbnail`).
- **Isi:** `coverUrl = com.musictoday.data.smallThumbnail()?.url` di dalam `fun MusicItem.toQueueTrack()` — extension function wajib dipanggil dengan short name setelah di-import; sintaks ini menghasilkan `Unresolved reference`.
- **Dampak:** blokir kompilasi `:app` (source set `main`) + semua tes yang menyentuh `toQueueTrack()`/`songQueueTracks()` (mis. `QueueTracksTest.kt`).
- **Perbaikan:** tambah `import com.musictoday.data.smallThumbnail`, ubah baris 68 menjadi `coverUrl = smallThumbnail()?.url`. Satu baris + satu import.

#### FR3-03 — [Critical] 113 dari 353 tes (±32%) diprediksi tidak bisa dikompilasi atau gagal di `setUp`
- **Sumber:** agregat REVIEW-TEST-BRIDGE A1+A2 (89 tes), REVIEW-TEST-DOWNLOAD A1 (7), REVIEW-TEST-LIBRARY A1 (10), REVIEW-TEST-VIEWMODEL A4 (7); **spot-check A1/A2/DOWNLOAD-A1/LIBRARY-A1 terverifikasi oleh saya** (lihat §1.3).
- **Rincian:** `PlayerViewModelTest` 53 (kehilangan `fetchedAtUnix` + literal `UInt`), 4 file detail/queue 36 (literal `UInt` untuk `ULong?`), `DownloadWorkerTest` 7 (SAM pada interface biasa), `LibraryTest` 10 (tanpa runner Robolectric), `LibraryViewModelTest` 7 (tanpa runner). Ditambah 2 tes `PlayerViewModelTest` berpremis kedaluwarsa (VIEWMODEL A2/A3) + 1 assertion urutan favorit salah (A5) — ketiganya berada di dalam file yang sudah dihitung, bukan tambahan.
- **Dampak:** file `PlayerViewModelTest` — satu-satunya pengunci perbaikan Fix Pass 2/3/4 yang paling penting — tidak bisa jalan sama sekali. Angka "353 tes" sebagai ukuran kesiapan menyesatkan: yang bisa jalan (bila kompilasi `main` diperbaiki) baru ±240, dan itu pun belum terbukti lolos.
- **Perbaikan:** perbaiki 5 titik (tambah `fetchedAtUnix = 0uL` + sufiks `uL`; `313u`→`313uL` di 4 file; object expression ganti SAM di `DownloadWorkerTest:108` **atau** jadikan `DownloadUrlProvider` `fun interface`; tambah `@RunWith(RobolectricTestRunner::class)` di `LibraryTest` + `LibraryViewModelTest`). Semuanya perbaikan tes, tanpa ubah perilaku produksi — kecuali pilihan `fun interface` (keputusan API, lihat REVIEW-TEST-DOWNLOAD A1).

#### FR3-04 — [Important] Risiko crash startup: `workManagerConfiguration` membaca `lateinit var` sebelum `onCreate()`
- **Sumber:** AUDIT-KOTLIN-DOWNLOAD B-1; **rantai bukti terverifikasi oleh saya** (`MusicTodayApp.kt:70,77,98-104`; manifest tanpa penonaktifan auto-init — sesuai laporan).
- **Isi:** getter `workManagerConfiguration` membaca `downloadUrlProvider` (baru diisi di `onCreate`), sementara WorkManager 2.10.0 auto-init lewat `androidx.startup.InitializationProvider` sebelum `Application.onCreate()`. Bila benar → `UninitializedPropertyAccessException` sebelum satu layar tampil.
- **Dampak:** ini satu-satunya temuan yang bisa membuat aplikasi **tidak pernah tampil** — lebih fatal daripada error kompilasi karena baru ketahuan saat peluncuran pertama. WIRING-REVIEW §2 yang menyatakan wiring ini "TERTUTUP" tidak membahas urutan init ini (dan mengutip nomor baris lama).
- **Perbaikan:** nonaktifkan auto-init WorkManager di manifest (`tools:node="remove"` pada `WorkManagerInitializer`) ATAU buat provider tidak bergantung pada `onCreate()` (mis. `by lazy`). **Verifikasi pertama saat gate terbuka: luncurkan aplikasi debug dan lihat logcat.**

#### FR3-05 — [Important] Compose Compiler 1.5.15 vs Kotlin 2.1.0, plugin Compose tidak diterapkan — kemungkinan besar error build
- **Sumber:** AUDIT-KOTLIN-NAV B1; AUDIT-KOTLIN-LIBRARY B1; **terverifikasi oleh saya** (`build.gradle.kts:4`, `app/build.gradle.kts:47,51`).
- **Isi:** `kotlinCompilerExtensionVersion = "1.5.15"` (pasangan Kotlin 1.9.25) dipakai bersama Kotlin 2.1.0 tanpa `org.jetbrains.kotlin.plugin.compose`. Sejak Kotlin 2.0, compiler adalah plugin yang diversikan sama dengan Kotlin.
- **Dampak:** kemungkinan besar error build (`This version of Compose Compiler requires Kotlin version X.Y.Z` atau `the Compose Compiler Gradle plugin is required`) — yang akan menggagalkan build **semua** file Compose termasuk yang sudah benar. FR2 hanya mencatat ini sebagai dugaan; dua audit gelombang baru sepakat ini kemungkinan besar error.
- **Perbaikan:** terapkan `id("org.jetbrains.kotlin.plugin.compose")` versi 2.1.0, hapus blok `composeOptions { kotlinCompilerExtensionVersion = "1.5.15" }`.

#### FR3-06 — [Important] `androidx.core:core-ktx` dipakai tapi tidak dideklarasi
- **Sumber:** AUDIT-KOTLIN-NAV B2; **terverifikasi sebagian oleh saya** (`MainActivity.kt:28` import `androidx.core.content.ContextCompat`; tidak ada `core-ktx` di `app/build.gradle.kts`).
- **Dampak:** bisa tertutup dependensi transitif (hanya build yang memastikan), tapi ini hutang deklarasi yang sama kelasnya dengan FR3-05 — build pertama bisa gagal di sini setelah FR3-01/FR3-02 diperbaiki.
- **Perbaikan:** deklarasikan `androidx.core:core-ktx` eksplisit (versi sejajar dengan dependensi lain) atau hapus pemakaian bila ternyata tidak dibutuhkan.

#### FR3-07 — [Important] Tidak ada `Player.Listener` di ExoPlayer — error pemutaran tidak pernah diamati
- **Sumber:** AUDIT-KOTLIN-PLAYER C2; **konsisten dengan grep saya** (tidak ada `addListener`/`Player.Listener` di `player/`/`rust/` — hanya di `MediaController` MainActivity).
- **Isi:** `onPlayerError` (URL tak bisa dibuka, format tak didukung, jaringan putus saat streaming) tidak masuk `playbackError`, tidak tampil ke user, tidak menghentikan `playing`. I2 hanya menutup gagal `getAudio()`, bukan gagal pemutaran itu sendiri.
- **Dampak:** lagu bisa diam/macet tanpa pesan apa pun — dari sisi pengguna ini terasa seperti aplikasi hang. Lubang ini tidak tertutup oleh satu pun perbaikan Fix Pass 2–4.
- **Perbaikan:** pasang `Player.Listener` pada ExoPlayer (`onPlayerError` → `playbackError`, `onIsPlayingChanged` → sinkronkan `repository.playing`) dan jadikan itu sumber sinyal STATE_ENDED untuk autoplay, supaya auto-advance jalan saat background (menutup juga C3).

#### FR3-08 — [Important] Live memburuk di working tree (13 passed, 5 failed) — dan dua dokumen working-tree saling bertentangan
- **Sumber:** verifikasi saya sendiri atas `git diff` (working tree, **belum commit**).
- **Isi:** `README.md` (belum commit) mengklaim live `-- --ignored` **13 passed, 5 failed** diukur ulang 2026-12-21 ~01:58 WIB di HEAD ini — **3 gagal baru di audio ytapi** (`invalid type: null, expected u32`), di luar 2 gagal lama audio fallback F2. Sementara `docs/RELEASE.md` (belum commit, diedit agen yang sama/sederajat) menulis: "**Live BELUM diukur ulang di HEAD ini** — angka live di atas adalah pengukuran terakhir di `1f2c9c8`".
- **Dampak:** (a) bila klaim README benar, **jalur utama ytapi sendiri kini gagal live** pada audio — bukan lagi hanya fallback — dengan error parse (`invalid type: null, expected u32`, kemungkinan field `u32` yang tiba-tiba `null` dari proxy: perubahan perilaku API tanpa pemberitahuan, persis skenario SEC-PROXY-TRUST §3.6 yang disebut "paling mungkin"); (b) bila klaim RELEASE benar, angka 13/5 tidak punya dasar ukur yang bisa dilacak; (c) LEDGER tidak mencatat satu pun dari keduanya — tidak ada jejak pengukuran live di HEAD `4126baf` dalam dokumen ter-commit.
- **Perbaikan:** jalankan ulang `cargo test -- --ignored` di HEAD ini (oleh pihak yang punya cargo — bukan saya, cargo tidak ada di VM ini), catat hasil per tes di LEDGER, dan selaraskan README vs RELEASE vs LEDGER dalam satu commit. **Jangan jadikan 13/5 sebagai fakta sampai ada log perintahnya.**

#### FR3-09 — [Important] Refresh dokumen F6 hanya ada sebagai perubahan working-tree yang belum commit
- **Sumber:** verifikasi saya sendiri (`git status --short`, `git diff --stat`).
- **Isi:** `README.md`, `docs/ARCHITECTURE.md`, `docs/PERF-BUDGET.md`, `docs/RELEASE.md`, `scripts/run-gradle-gate.sh` termodifikasi belum commit; 40+ file tak terlacak (semua laporan gelombang 1–4, `docs/GRADLE-GATE-LOG.md`, `docs/TEAM-50.md`, `DOCS-INDEX.md`, `FALLBACK-F2-LIMITATIONS.md`). Di HEAD ter-commit `4126baf`, F6 FR2 **masih berlaku penuh** (angka tes 94, status Task 8 "belum commit", ukuran `.so` lama).
- **Dampak:** siapa pun yang meng-clone/checkout HEAD ini melihat dokumen basi + tidak melihat satu pun laporan tim 50 agent. Pekerjaan review gelombang 1–4 secara teknis belum masuk repo.
- **Perbaikan:** commit perubahan docs + laporan (satu commit "docs" yang jelas, tanpa kode) sebelum gate Gradle — atau, bila sengaja ditahan, catat di LEDGER bahwa laporan gelombang 1–4 belum ter-commit.

#### FR3-10 — [Important] `PlaybackService.setSleepTimer` mati + `PlayerRepository.close()` mati + ExoPlayer tidak pernah di-release
- **Sumber:** AUDIT-KOTLIN-PLAYER C4; **konsisten dengan klaim grep laporan** (tidak ada `exoPlayer.release()` di `app/src/main`; `close()` tidak dipanggil siapa pun).
- **Isi:** komentar `PlaybackService.kt:110` ("Sleep timer dari UI: matikan playback lalu lepas service") tidak pernah terwujud — dari UI, timer habis hanya `pause()`, service/notifikasi tetap ada. `close()` menjadi API mati; tidak ada titik keluar yang bersih untuk mesin playback.
- **Dampak:** perilaku sleep timer tidak sesuai dokumentasi; tidak ada jalan keluar bersih saat aplikasi benar-benar selesai. Bukan pemutus kompilasi — tapi inkonsistensi kontrak yang akan membingungkan QA saat menguji timer.
- **Perbaikan:** sambungkan `PlaybackService.setSleepTimer` ke jalur UI, atau hapus API mati + perbarui komentar; putuskan pemilik `release()` (service `onDestroy` vs process-scoped by design) dan catat keputusannya.

### Minor

#### FR3-11 — [Minor] Jalur unduhan: pembatalan, parsial yatim, dan `Content-Range` tak divalidasi (B-2–B-5)
- **Sumber:** AUDIT-KOTLIN-DOWNLOAD B-2–B-5.
- **Isi:** (B-2) pembatalan coroutine sejati tidak mencatat CANCELLED dan tidak menghapus parsial → baris DB macet DOWNLOADING selamanya; (B-3) `fail()` jalur provider-gagal hanya menghapus parsial `.opus`, parsial `.mp3` yatim selamanya; (B-4) resume 206 tidak memvalidasi `Content-Range`, `contentLength() == -1` membuat progres melompat ke 100% di tengah jalan; (B-5) `fail()` selalu `Result.failure()` bahkan untuk CANCELLED (DB vs WorkManager tidak konsisten). Tambahan B-2: `fail()` memanggil DAO suspend dari konteks yang sudah dibatalkan — butuh `NonCancellable` bila penulisan status akhir ingin dijamin.
- **Perbaikan:** urutkan setelah N5 (tombol unduh) — percuma mengeraskan jalur yang belum bisa dimulai; kecuali B-2 (status macet menyesatkan UI Library yang sudah tampil).

#### FR3-12 — [Minor] Antrean album/playlist tidak memfilter item non-lagu; antrean sekali-pakai hilang saat dibuka dari MiniPlayer/back-stack
- **Sumber:** AUDIT-KOTLIN-DETAIL B5, B6.
- **Isi:** (B5) `AlbumScreen.kt:53`/`PlaylistScreen.kt:53` memetakan `tracks` ke antrean tanpa `filter(::isSongItem)` (berbeda dengan Artist/Home/Search yang memakai `songQueueTracks`); item non-lagu (mis. video) akan dicoba diputar → error player. (B6) `PendingQueueState.take()` mengosongkan antrean setelah satu kali ambil; ketuk MiniPlayer (`MainActivity.kt:228`) dan pemulihan back-stack bernavigasi tanpa menyentuh `pendingQueue` → tombol Berikutnya/Sebelumnya mati sampai pengguna memutar lagu dari sebuah daftar.
- **Perbaikan:** seragamkan ke `songQueueTracks(...)`; simpan antrean terakhir di `PlayerRepository` (bukan hanya titipan sekali-pakai) atau isi ulang dari `trackMeta`/riwayat saat player dibuka tanpa `initialQueue`.

#### FR3-13 — [Minor] URL stream jalur fallback Lokal tidak divalidasi `https` (turunan S-05)
- **Sumber:** SEC-TLS-FOLLOWUP F-01; SEC-URL-VALIDATION §5.
- **Isi:** `local.rs` `parse_player_response` mengambil URL dari `streamingData.formats/adaptiveFormats[].url` tanpa `require_https_url`; `PlayerRepository.kt:314-316` hanya `require(url.isNotBlank())`. URL `http://` dari respons Innertube sampai ke ExoPlayer tanpa penolakan di lapisan mana pun. Severity Minor–Important (pertahanan berlapis): respons Innertube yang sah selalu `https://*.googlevideo.com`; mitigasi sebagian yang belum teruji adalah ExoPlayer + `usesCleartextTraffic=false`.
- **Perbaikan:** terapkan `require_https_url` di `parse_player_response` (R-05); tambah tes redirect https→http runtime (R-06).

#### FR3-14 — [Minor] S-01: perilaku TLS di perangkat nyata tidak berubah sama sekali — hanya dokumentasinya yang jujur
- **Sumber:** SEC-TLS-FOLLOWUP §0–§1 (bukan temuan baru secara harfiah — S-01 sudah ada — tapi **penilaian baru**: Fix Pass 3 tidak mengubah perilaku).
- **Isi:** trust anchor tetap webpki-roots 1.0.12 beku; Android system store tidak dipakai; NSC di-bypass jalur Rust; pinning tidak ada; `rustls-platform-verifier` belum; uji TLS di HP nyata belum pernah; jadwal pembaruan webpki-roots tidak ada. Tiga fakta tetap berlaku di HP: root yang dicabut Android tetap dipercaya aplikasi; CA pengguna/proxy korporat tidak dipercaya jalur Rust (perilaku perangkat ≠ sandbox); tanpa pinning, pemegang CA sistem mana pun bisa MITM jalur ke proxy pihak ketiga.
- **Perbaikan:** butuh keputusan Malik (pinning SPKI untuk `ytapi.apime.cyou` R-02, atau `rustls-platform-verifier` R-03) + uji TLS di HP nyata sebelum rilis pertama (R-01, wajib) + jadwal pembaruan webpki-roots (R-04, murah).

#### FR3-15 — [Minor] Profil release Rust tidak ada; `.so` gemuk karena simbol dipertahankan
- **Sumber:** RUST-DEPS-MSRV §7–§8; **terverifikasi oleh saya** (grep `profile|strip|opt-level|lto` di `core/Cargo.toml` = 0 hasil).
- **Isi:** tidak ada `[profile.release]`; `strip` default `"none"` (penyebab utama `.so` gemuk); `lto` false; `codegen-units` 16; MSRV tidak dipin di repo; HTTP/2 tidak aktif. Rekomendasi aman: `[profile.release] strip = true` (hemat ±34–39% `.so`), tahap 2 `lto = "fat"` + `codegen-units = 1` (ukur dulu); `panic = "abort"` jangan tanpa kajian JNI.
- **Perbaikan:** satu baris konfigurasi + verifikasi `measure-apk.sh` — termasuk P0 ukuran APK, bukan P2.

#### FR3-16 — [Minor] Cold start membayar seluruh mesin playback sebelum frame pertama; tanpa splash screen
- **Sumber:** PERF-COLDSTART-PLAN §5.
- **Isi:** `MusicTodayApp.onCreate` sinkron di main thread (reqwest pool + `FileCache` + JNA load `.so` dua kali); `MainActivity.onCreate` memanggil `startService(PlaybackService)` sebelum `setContent` (ExoPlayer + MediaSession + HandlerThread dibangun sebelum frame pertama); tema tanpa `windowSplashScreenBackground`/`installSplashScreen` → TTID terlihat sebagai jendela kosong putih. Rencana ukur lengkap tersedia (definisi TTID/TTFD, 3 lapis metode, skenario A/B).
- **Perbaikan:** tunda pembangunan mesin playback sampai pemutaran pertama diminta (P0-1 rencana), tambah SplashScreen API (P0-3) — keduanya setelah APK pertama ada untuk mengukur dampaknya.

---

## 3. Verifikasi status temuan FINAL-REVIEW-2 di HEAD `4126baf` (oleh saya)

Metode: baca ulang kode HEAD + grep untuk tiap item. "TERTUTUP" = perbaikan ada di kode dan konsisten. Tetap level kode untuk Kotlin.

### FR2 F1–F7

| ID | Verdict | Bukti saya |
|---|---|---|
| F1 — `FileCache` tidak di-wire | ✅ **TERTUTUP** (koreksi atas FR2) | `core/src/bridge.rs:72` `new_with_cache`; `MusicTodayApp.kt:54-58,83-96` (`sharedCore` via `newWithCache(cacheDir)`, fallback `MusicToday()` tanpa cache + `Log.w` bila gagal); konsumen disuntik `sharedCore` (`:75-77`). Catatan: konstruktor default `MusicToday()` masih ada sebagai nilai default parameter (`MusicRepository.kt:189`, `RustDownloadUrlProvider.kt:31`, `RustAudioSource.kt:76`) — jalur produksi memakai `sharedCore`, bukan default itu. REVIEW-TEST-BRIDGE B2 benar bahwa `SharedCoreWiringTest` tidak membuktikan pemakaian produksi — buktinya adalah kode `MusicTodayApp`, bukan tes itu. |
| F2 — fallback audio Lokal gagal live | **TERBUKA, diruling** | Ruling Malik 00:18 WIB (LEDGER): ytapi jalur utama; Lokal hanya cadangan home/search; audio Lokal gagal = keterbatasan yang diterima, TIDAK diperbaiki. REGRESSION-REPORT §4b: gagal intermiten (bot-check), bukan permanen. Status baru: FR3-08 (kemungkinan gagal ytapi juga — belum terverifikasi). |
| F3 — antrean tidak pernah diisi; `next()` merusak state | ✅ **TERTUTUP di kode** (koreksi atas FR2) | Antrean diisi: `NavGraph.kt:179,196-197,240,265,278` + `PlayerViewModel.kt:243,633,650`. Perusak state diperbaiki: `PlayerViewModel.kt:529-534` — bila `player.next()` null, `isPlaying=false` hanya bila `autoAdvance || !player.isPlaying` (manual `next()` saat lagu jalan tidak lagi membalik tombol). Sisa: FR3-12 (antrean sekali-pakai hilang dari MiniPlayer/back-stack; antrean album/playlist tak terfilter) + N-05 (antrean tak ditampilkan). |
| F4 — flag `fallback_active` terpecah 4 instance | ✅ **TERTUTUP** | Satu `sharedCore` di `MusicTodayApp` (lihat F1). |
| F5 — flag sticky selamanya | ✅ **TERTUTUP di kode** | `core/src/api.rs:160-164` `clear_fallback()` (reset ke false tiap request ytapi sukses) + komentar F5. |
| F6 — drift dokumen sistemik | ⚠️ **SEBAGIAN, belum commit** | Refresh sudah ditulis di working tree (angka 115/353, ukuran `.so` baru — lihat `git diff`), tapi **belum commit** (FR3-09). Di HEAD ter-commit, F6 masih berlaku penuh. |
| F7 — tanpa batas waktu total retry | ✅ **TERTUTUP di kode** | `core/src/api.rs:38-61` — deadline operasi 30 dtk umum / 20 dtk audio, bisa di-override tes. |

### FR2 N1–N11

| ID | Verdict | Bukti |
|---|---|---|
| N1 — layar 5B/5C tak di-wire | **TERTUTUP** (tetap) | Semua rute memakai layar asli (UX-REVIEW-2 §3). |
| N2 — tanpa UI Library | **TERTUTUP** (tetap) | Library UI + rute + bottom bar ada (FR2 §1.3). |
| N3 — player tanpa shuffle/repeat/queue | **TERTUTUP di kode** (tetap, kini + antrean terisi) | Lihat §1.4; sisa N-05 (antrean tak ditampilkan). |
| N4 — `plainLyrics` dibuang | ✅ **TERTUTUP** | `MusicRepository.kt:53-60` `resolveLyrics` + `:218-222`; `LyricsViewModel` menampilkan lirik biasa tanpa highlight (UX-REVIEW-2 §3). Sisa: tanpa fallback lrclib/lyrics.ovh (L6). |
| N5 — unduhan mati end-to-end | **TERBUKA** (tetap) | ✅ Grep saya: 0 pemanggil `DownloadWorker.enqueue()` di `app/src/main`. Jebakan format tertutup; pemicu UI tetap tidak ada. Kini Critical (N-02). |
| N6 — APK ≤5 MB | **TERBUKA, memburuk** | Verdict P1 kini "hampir pasti GAGAL bahkan skenario terbaik" (PERF-APK-COMPONENTS). Hanya angka dex nyata yang bisa membalikkan. |
| N7 — Hilt tanpa ruling | **TERBUKA** | Analisis + desain migrasi lengkap tersedia; rekomendasi tunda (Opsi 3); ruling Malik tetap belum ditulis. |
| N8 — `explore()`/`charts()` tak diekspos | ✅ **TERTUTUP** | `HomeViewModel.kt:69-76,93-94` (best-effort, paralel). |
| N9 — `audio()` ganda | ✅ **TERTUTUP di jalur utama** | `playWithStream`/`peekNextId` (Fix Pass 3–4); sisa 2 jalur (berargumen saat `trackMeta` miss; fallback saat prefetch gagal). |
| N10 — play gagal tetap `RESULT_SUCCESS` | **TERTUTUP di kode** (tetap, tapi rapuh) | `PlaybackService` catch → `RESULT_ERROR` — tetapi FR3-01 menunjukkan `RESULT_ERROR` sendiri tidak ada di Media3 1.5.0, jadi penutupan ini ikut dipertanyakan sampai callback ditulis ulang. |
| N11 — dokumen bridge basi | **TERBUKA, meluas → F6** | Lihat F6/FR3-09. |

### FR2 temuan terbuka lain — status di HEAD

| ID | Status |
|---|---|
| I7 — tes Kotlin 0 dieksekusi | **TERBUKA** (353 tertulis, 0 dieksekusi; Gradle blokir total). |
| UX-03 — impor Coil salah | ✅ **TERTUTUP** (`PlayerScreen.kt:23` kini `coil3.compose.AsyncImage` — terverifikasi oleh saya). |
| UX-05 — MoodsScreen tanpa rute | **TERBUKA** (grep saya: 0 rujukan di NavGraph/MainActivity). |
| UX-07 — tanpa autoplay | ✅ **TERTUTUP di kode** (`autoplay = true`, `NavGraph.kt:304`). |
| L2 — `positionMs` selalu 0 | **Diklaim tertutup Fix Pass 2, tidak saya verifikasi independen** (AUDIT-KOTLIN-PLAYER-UI C3 vs C10 tampak bertentangan). |
| L5 `[offset:]`, L7 validasi kosong | **TERBUKA**. |
| S-01/S-02/S-05 | **SEBAGIAN** (lihat §1.9; F-01/FR3-13/FR3-14 tetap terbuka). |
| S-04 signing, S-07 `safeId`, S-08 `WAKE_LOCK`, S-10 OkHttp | **TERBUKA**. |
| WIRING §4.1 dua mesin playback | ✅ **TERTUTUP** (satu mesin — koreksi atas FR2, lihat §1.4). |
| WIRING §4.4 unduhan tanpa pemicu | **TERBUKA** (= N5). |
| WIRING §4.5 cover kosong | ✅ **TERTUTUP** (rute player membawa `coverUrl`; UX-02 terjawab). |
| WIRING §4.6 resume MiniPlayer | **TERBUKA** (N-08: fallback MiniPlayer memutar ulang dari awal). |
| `LibraryTest` tanpa `@RunWith` | **TERBUKA** (terverifikasi oleh saya; kini bagian FR3-03). |

### BUG-LIST (C1–C3, I1–I10, M1–M15) — ringkas

Critical 3/3 tertutup (tetap). Important: tertutup 9 (I1–I6, I8–I10 — **semuanya level kode**), terbuka 1 (I7). Minor 15/15 tertutup di kode menurut FR2 — **dengan koreksi**: M7/M8 kini benar-benar tertutup (F1 tertutup, bukan lagi kode mati); M5/M6 tertutup di Rust (terverifikasi eksekusi oleh R2-VERIFICATION untuk M5/M6); `fixes/bridge-empty-url.md` menimbulkan keraguan atas M6 setengah jalan (URL kosong) — perlu cek ulang. Tidak ada laporan gelombang baru yang membatalkan penutupan M1–M15 lainnya.

---

## 4. Penilaian kesiapan: Task 6 dan Task 7

### Task 6 (pengukuran performa) — **BELUM SIAP**

| Item gate (PLAN Task 6) | Siap? | Alasan |
|---|---|---|
| APK debug untuk diukur | **TIDAK** | Belum ada APK yang pernah di-build; Gradle blokir (I7); `gradlew` tidak ada; modul `app` diprediksi gagal kompilasi (FR3-01/FR3-02/FR3-05). |
| Ukuran APK ≤5 MB | **TIDAK** | `.so` saja 9,76 MB mentah (dua ABI); skenario terbaik menyisakan 1,24 MiB untuk dex; estimasi dex 2,2–5,7 MB — hampir pasti gagal. Keputusan N6 belum ada. |
| Cold start <2 dtk | **TIDAK** | Butuh APK + perangkat/emulator; tidak ada `.so` x86_64 untuk emulator standar; rencana ukur lengkap tersedia tapi belum pernah jalan. |
| RAM <100 MB saat memutar | **TIDAK** | Butuh APK + perangkat (`dumpsys meminfo`); rencana skenario S0–S8 tersedia. |
| Frame terlewat saat scroll Home | **TIDAK** | Butuh APK + perangkat. |
| `scripts/measure-apk.sh` | **YA (sebagian)** | Mode komponen bekerja (angka `.so` di §1.10 diukur lewat sini); mode APK belum pernah jalan. R8 draft + ABI-split analysis tersedia sebagai persiapan. |

**Syarat minimal sebelum Task 6 bisa dimulai:** (1) Gradle lolos + `gradlew` + build debug pertama yang lolos — termasuk perbaikan FR3-01/FR3-02/FR3-05 dan verifikasi FR3-04 (aplikasi hidup sampai `MainActivity`); (2) `.so` x86_64 untuk emulator **atau** perangkat fisik ARM; (3) keputusan ABI (split vs arm64-only) + `[profile.release] strip = true` + R8; (4) jawaban FR3-08 (apakah audio ytapi gagal live di HEAD ini).

### Task 7 (rilis) — **BELUM SIAP**

| Item gate (PLAN Task 7 / RELEASE.md §2) | Siap? | Alasan |
|---|---|---|
| Tes Kotlin hijau | **TIDAK** | 353 tertulis, 0 dieksekusi; 113 diprediksi gagal (FR3-03); modul `app` diprediksi tidak kompilasi. |
| Build APK rilis | **TIDAK** | Belum pernah ada APK; FR3-01/FR3-02/FR3-05 memblokir kompilasi. |
| Ukuran APK ≤5 MB | **TIDAK** | Lihat Task 6; hampir pasti gagal bahkan skenario terbaik. |
| Uji alur utama di HP kentang | **TIDAK** | Butuh APK + perangkat; alur "cari → putar" kini lengkap di kode (autoplay + antrean), tapi favorit/unduh/playlist tidak bisa dimulai dari UI (N-02 Critical). |
| Keystore + fingerprint | **TIDAK** | K1–K6 belum dijawab Malik; `signingConfig` tidak ada (S-04). |
| Kanal update & feedback | **TIDAK** | Desain lengkap tersedia; keputusan belum. |
| Release notes akurat | **TIDAK** | Draf tersedia; angka performa kosong; dokumen status masih basi di HEAD ter-commit (FR3-09). |
| Fallback teruji ujung-ke-ujung | **TIDAK** | Audio fallback gagal live (F2, diruling); FR3-08 meragukan audio ytapi juga; penanda UI ada (banner Home) tapi hanya di 1 dari 9 layar. |

**Keputusan gate (sesuai RELEASE.md §2): v1.0.0 TIDAK BOLEH dirilis** selama item BLOKIR di atas masih berdiri.

---

## 5. Daftar perbaikan P0/P1/P2 (terurut, untuk dikerjakan begitu gate Gradle terbuka)

**P0 — tanpa ini tidak ada yang bisa di-build, diuji, atau dirilis:**
1. **Perbaiki 7 error kompilasi `main`** (FR3-01 tulis ulang `SessionCallback` Media3; FR3-02 satu baris `smallThumbnail`; FR3-05 plugin Compose 2.1.0 + hapus `kotlinCompilerExtensionVersion`; FR3-06 deklarasi `core-ktx`). Urutan: FR3-02 dulu (1 baris), lalu FR3-01 (desain ulang), lalu FR3-05/FR3-06. Bukti selesai: `./gradlew :app:assembleDebug` lolos.
2. **Selesaikan blocker Gradle** (I7): approval + `gradlew` (atau `~/gradle-8.9/bin/gradle` via `scripts/run-gradle-gate.sh` yang sudah disiapkan) + jalankan `:app:testDebugUnitTest`; catat hasil nyata per suite di `docs/GRADLE-GATE-LOG.md`.
3. **Verifikasi FR3-04 di peluncuran pertama:** luncurkan debug, lihat logcat — bila crash `UninitializedPropertyAccessException`, nonaktifkan auto-init WorkManager atau ubah provider ke `by lazy`. Jangan lanjut ke pengukuran sebelum aplikasi hidup.
4. **Perbaiki 113 tes yang diprediksi gagal** (FR3-03): 5 titik perbaikan tes (tanpa ubah perilaku produksi, kecuali keputusan `fun interface`). Bukti selesai: suite tes yang tadinya diprediksi gagal kini hijau.
5. **Jawab FR3-08:** jalankan ulang `cargo test -- --ignored` di HEAD ini, catat per tes di LEDGER, selaraskan README/RELEASE/LEDGER. Bila audio ytapi benar gagal live (`invalid type: null, expected u32`), itu insiden API — selidiki respons proxy sebelum lanjut.
6. **Commit pekerjaan yang sudah selesai** (FR3-09): docs refresh + semua laporan gelombang 1–4 + `GRADLE-GATE-LOG.md` + `TEAM-50.md` — satu commit docs yang jelas.

**P1 — sebelum Task 6 (pengukuran bermakna):**
7. **Tombol favorit + unduh + buat playlist di UI** (N-02 Critical): `PlayerScreen` + baris lagu + `LibraryScreen`; sambungkan `LibraryRepository.addFavorite` / `DownloadWorker.enqueue` / `createPlaylist`. Tanpa ini Task 6/7 mengukur produk yang fiturnya tidak bisa dimulai.
8. **Tutup celah keamanan sebelum rilis:** F-01/FR3-13 (validasi https jalur Lokal); S-04 `signingConfig` + keputusan keystore K1–K6 (Malik); S-07 `safeId`; S-10 OkHttp 4.12.1. Keputusan Malik untuk pinning/`rustls-platform-verifier` (FR3-14) + uji TLS di HP nyata.
9. **Strip `.so` + keputusan ABI + R8** (FR3-15, N6): `[profile.release] strip = true`; split per ABI (rekomendasi PERF-ABI-SPLIT §8) atau arm64-only (keputusan Malik); aktifkan R8 dengan `proguard-rules.pro` draf (PERF-R8-CONFIG.md) + uji regresi runtime. `.so` x86_64 untuk emulator atau perangkat ARM untuk Task 6.
10. **Satu instance + keputusan Hilt sementara** (N7): tulis ruling satu baris di LEDGER (Opsi 3 tunda + Opsi 2 rapikan); dokumen composition root; jangan tambah singleton manual baru.
11. **Player: pasang `Player.Listener`** (FR3-07) + jadikan sumber sinyal STATE_ENDED agar auto-advance jalan di background; sinkronkan `repository.playing` dari `onIsPlayingChanged`.
12. **Perbaiki B-2–B-5 unduhan** (FR3-11) setelah tombol unduh ada; **tutup Moods** (beri rute + tautan, atau hapus layar mati) dan **tampilkan antrean + progress/seek di Player** (N-05/N-06) — ketiganya memengaruhi apa yang diukur Task 6 (alur utama).
13. **Perbaiki `SearchViewModel` cek `success`** (G9) + satu tes; samakan pesan error ke Bahasa Indonesia generik di semua layar (G5/COPY-02); tombol "Coba lagi" di Player/Lyrics (G1/G2); error aksi Library inline bukan layar penuh (G3).

**P2 — boleh menyertai Task 6/7:**
14. `explore()`/`charts()` sudah tertutup; sisa: kurangi `audio()` ganda di 2 jalur residu N9; tag `[offset:]` (L5); validasi artist/title kosong (L7); dedupe antrean Search (N-09); filter antrean album/playlist (FR3-12 B5); simpan antrean terakhir di repository (FR3-12 B6).
15. S-06/S-08/S-09/S-11/S-12; `@RunWith` sudah di P0; cover player (tertutup); resume MiniPlayer (N-08); tombol "Lirik" hanya bila lirik tersedia (N-07).
16. A11y: `contentDescription`/`semantics`/`liveRegion` bertahap — mulai dari A11Y-16 (label Hapus + konfirmasi), A11Y-19 (umumkan banner fallback), A11Y-17/A11Y-18 (baris unduhan/playlist); kontras + target sentuh mengikuti.
17. Copy: "Library" → "Koleksi" (keputusan istilah, COPY-03); samakan "Coba lagi"/"Muat ulang"; perbaiki "Ulang: Satu", elipsis placeholder, pemisah ribuan pelanggan.
18. Rust: pin MSRV; pertimbangkan `lto = "fat"` + `codegen-units = 1` (ukur dulu); jadwal pembaruan webpki-roots; cek ulang `fixes/bridge-empty-url.md` (URL kosong M6).
19. Tes yang belum ada: `RustAudioSource`/`toStreamInfo()` langsung (TEST-PLAN P0-1); `PlaybackService` (P0-2, tulis ulang rencananya bersama FR3-01); tes `BridgeException` varian langsung (REVIEW-TEST-BRIDGE C3).

**Yang sudah benar dan tidak perlu diulang:** Rust core + bridge (endpoint, timeout 15 dtk, retry/backoff, `check_success`, cache + eviction di kode, fallback home/search, pesan error Indonesia, 115/0/18 menurut LEDGER), C1/C2/C3, I1–I6/I8–I10 (level kode), Room 7 tabel + transaksi + anti-N+1, wiring fallback (bridge + banner) + F1/F4/F5/F7, NavGraph lengkap + Library UI + autoplay + antrean terisi, `collectLatest` di SearchViewModel, `RESULT_ERROR` saat play gagal (dengan catatan FR3-01), `.gitignore` (keystore/build/target tercakup; tidak ada secret di file terlacak), `PlayerRepositoryTest` (satu-satunya file tes yang diprediksi bersih — jangan dirusak saat memperbaiki tes lain).

---

## 6. Apa yang masih belum terverifikasi

1. **Seluruh lapisan Kotlin runtime.** 353 tes, 0 dieksekusi. Tidak ada bukti kompilasi, tidak ada bukti satu tes lolos, tidak ada APK. Semua verdict Kotlin di laporan ini adalah level kode/statis — termasuk semua penutupan Fix Pass 2–4.
2. **Kompilasi `main` itu sendiri.** 7 error pasti + 2 kemungkinan besar error build (FR3-01/02/05/06) baru bisa dipastikan lewat Gradle. Prediksi "gagal kompilasi" adalah penalaran statis + (untuk SAM) reproduksi kotlinc 1.9.23 oleh reviewer — bukan eksekusi `./gradlew` di repo ini.
3. **Rust di HEAD ini (oleh saya).** Angka 115/0/18 dikutip dari LEDGER; `cargo` tidak tersedia di VM subagent ini, jadi saya tidak menjalankan ulang. Termasuk klaim clippy 0 warning dan fmt bersih.
4. **Live API di HEAD ini.** Terakhir ter-commit: 13 passed, 2 failed (HEAD `1f2c9c8`). Klaim working-tree 13/5 (FR3-08) belum terverifikasi dan bertentangan antar-dokumen. Filter search `albums`/`artists`/`playlists` (hanya `songs`/all teruji live), `LOGIN_REQUIRED` dari IP residensial vs datacenter, dan apakah proxy mengubah format respons (`invalid type: null, expected u32`) — semuanya belum terbukti.
5. **Ukuran dex, ukuran APK final, cold start, RAM, frame terlewat.** Semuanya butuh APK pertama + perangkat/emulator. Estimasi dex (±2,2–5,7 MB) adalah perkiraan dari bytecode terukur, belum termasuk Compose/Coil/kode app.
6. **Perilaku di perangkat nyata.** TLS (FR3-14), `usesCleartextTraffic` sebagai mitigasi F-01, WorkManager auto-init (FR3-04), notifikasi media + background playback 30 menit layar terkunci, tap → suara <1 detik di 4G, unduhan resume di jaringan nyata — belum satu pun diuji di HP.
7. **L2 (positionMs lirik).** Diklaim tertutup Fix Pass 2; dua laporan (AUDIT-KOTLIN-PLAYER-UI C3 vs C10) tampak bertentangan; tidak saya verifikasi independen.
8. **Keputusan Malik yang masih terbuka (penghalang rilis):** N6 (APK ≤5 MB — split vs arm64-only vs pengecualian LEDGER), N7 (Hilt — ruling satu baris), keystore K1–K6, kanal update + feedback, pinning TLS vs `rustls-platform-verifier`, nasib MoodsScreen (rute atau hapus), istilah "Library" vs "Koleksi".
9. **Dokumen yang belum commit.** Seluruh laporan gelombang 1–4 + refresh F6 + `GRADLE-GATE-LOG.md` belum ter-commit (FR3-09) — jejak audit tim 50 agent saat ini hanya ada di working tree.
10. **Validasi KSP Room** atas `PlaylistSongPair` + JOIN (DATA B1, LIBRARY B2) dan perilaku `ExistingWorkPolicy.KEEP` atas work FAILED lama saat di-enqueue ulang — hanya kompiler/eksekusi yang bisa memastikan.

## 7. Yang saya periksa dan TIDAK bermasalah (agar tidak dilaporkan ulang)

- `MusicTodayApp`: `sharedCore` sekali, `musicRepository`/`audioSource`/`downloadUrlProvider` disuntik dari `sharedCore`; `PlaybackService.audioSourceFactory` dipasang di `onCreate`; manifest `allowBackup=false`, `usesCleartextTraffic=false`, `PlaybackService` `exported=false` + `foregroundServiceType="mediaPlayback"`, `MusicTodayApp` terdaftar.
- Rust (menurut laporan tim + FR2, tidak saya jalankan ulang): satu-satunya `unwrap()` di `core/src/` adalah `local.rs` (didahului cek `audio.is_empty()`); tidak ada `expect()`/`panic!` lain; `lyrics()` selalu mengirim artist+title; audio tidak pernah di-cache (by design); sanitasi key cache diuji; `parse_download` memakai `check_success`.
- `DownloadWorker`: sanitasi `safeId`, logika Range/resume 206 benar, `CancellationException` dilempar ulang, `fail()` melindungi file COMPLETED; `insertIfAbsent` sebelum `markDownloaded`.
- `HomeViewModel`: cek `success=false` sebelum tampil Empty; error + tombol "Coba lagi"; pembatalan coroutine dilempar ulang, bukan jadi Error. `SearchViewModel`: debounce + pembatalan pencarian basi benar (yang salah hanya cek `success` yang hilang).
- Tidak ada secret di file terlacak (grep password/api-key/keystore/private-key hanya menemukan teks kebijakan di LEDGER/RELEASE).
- `PlayerRepositoryTest` (48 tes): diprediksi bersih total oleh REVIEW-TEST-PLAYER-REPO — termasuk `peekNextId`, `playWithStream`, refresh M2, retry #16, shutdown timer.
- LRC: 46 tes diverifikasi satu per satu terhadap implementasi — tidak ada yang hampir pasti gagal.
- `Mood` mewajibkan `browseId`/`params` — aman terhadap sampel `moods.json` (36 entri, semuanya punya keduanya).

## 8. DUGAAN (belum terbukti — perlu uji runtime, bukan fakta)

- **DUGAAN —** `LOGIN_REQUIRED` pada `/v1/player` (F2) adalah soal reputasi IP egress, bukan blokir permanen YouTube terhadap konteks iOS — perlu probe dari IP residensial/perangkat.
- **DUGAAN —** 3 gagal baru audio ytapi (`invalid type: null, expected u32`, FR3-08) adalah perubahan format respons proxy tanpa pemberitahuan — perlu log respons mentah saat probe ulang.
- **DUGAAN —** FR3-04 benar-benar crash di startup (bukan hanya risiko): urutan `androidx.startup` vs `Application.onCreate()` hanya bisa dibuktikan lewat peluncuran debug + logcat.
- **DUGAAN —** FR3-05 benar-benar error build (bukan hanya kemungkinan besar): perilaku AGP 8.7.3 atas blok `composeOptions` legacy hanya bisa dipastikan lewat Gradle.
- **DUGAAN —** `DownloadWorker.enqueue` + `ExistingWorkPolicy.KEEP` mempertahankan work FAILED lama saat di-enqueue ulang — tetap belum terbukti dari kode saja.
- **DUGAAN —** Filter search `albums`/`artists`/`playlists` mungkin ditolak API (hanya `songs`/all teruji live) — `live_filters.rs` (4 tes live) ada; hasilnya di HEAD ini belum ada.
- **DUGAAN —** Besaran dex akhir (penentu anggaran 5 MB pada skenario arm64+strip) — perlu build Gradle pertama; jangan klaim lolos/gagal sebelum angka dex nyata ada.
- **DUGAAN —** Kunci cache `search:<query>:<filter>` bisa bertabrakan setelah sanitasi karakter di `cache.rs` (mis. `"a-b"` vs `"a b"` → sama) — belum terbukti ada dua query berbeda yang bertabrakan di data nyata.
- **DUGAAN —** Antrean Search benar-benar menduplikasi `topResult` di `results` (N-09) — yang terbukti dari kode hanyalah tidak adanya dedupe; perlu uji live.
- **DUGAAN —** Mitigasi F-01 via ExoPlayer + `usesCleartextTraffic=false` benar-benar memblokir fetch `http://` di perangkat — perilaku platform yang diasumsikan, belum pernah diuji.

---

## Lampiran — jejak verifikasi saya (HEAD `4126baf`)

Perintah yang saya jalankan sendiri (baca-saja; tanpa Gradle, tanpa ubah kode):

| Perintah / grep | Hasil | Dipakai di |
|---|---|---|
| `git log --oneline -8`, `git status --short`, `git diff --stat` | HEAD `4126baf`; 5 file termodifikasi belum commit; 40+ file tak terlacak | FR3-09, header |
| `grep -n "override fun onPlay\|onPause\|onStop\|onPlayFromMediaId\|setCallback\|RESULT_ERROR" PlaybackService.kt` | `:80,220,225,250,255,246` — semua ada | FR3-01 |
| `grep -rn "ExoPlayer.Builder\|PlayerRepository(" app/src/main` | 1 builder (`PlaybackService.kt:148`), 1 konstruksi repository (`:149`) | §1.4 (satu mesin) |
| `grep -rn "setQueue" app/src/main` | Pemanggil produksi: `PlayerViewModel.kt:243,633,650`; `NavGraph.kt:179,196-197` | F3 tertutup |
| `grep -rn "DownloadWorker.enqueue\|\.enqueue(" app/src/main` | 0 hasil | N5 terbuka |
| `grep -rn "newWithCache\|with_cache" app/src/main core/src` | `bridge.rs:72`, `MusicTodayApp.kt:87` (+ fallback `:94`) | F1 tertutup |
| `grep -rn "coil" app/src/main --include=*.kt` | Semua `coil3.compose.AsyncImage` | UX-03 tertutup |
| `grep -rho "@Test" app/src/test \| wc -l`; `grep -rln "@Test" \| wc -l` | **353** di **23 file** | §1.3 |
| `sed -n '150,166p' PlayerViewModelTest.kt` | Tanpa `fetchedAtUnix`; `313u`/`21540u`/`152514u` | FR3-03 |
| `grep -rn "durationSeconds = [0-9]*u[^L]" app/src/test` | 5 lokasi di 4 file + PlayerViewModelTest | FR3-03 |
| `grep -n "success" SearchViewModel.kt` | 0 hasil (vs `HomeViewModel.kt:85` ada) | §1.7 |
| `grep -n "profile\|strip\|opt-level\|lto" core/Cargo.toml` | 0 hasil | FR3-15 |
| `grep -n "isMinifyEnabled\|abiFilters\|splits" app/build.gradle.kts` | Hanya `isMinifyEnabled = false` | §1.10 |
| `grep -n "signingConfig" app/build.gradle.kts` | Tidak ada | S-04 |
| `grep -rn "Moods" NavGraph.kt MainActivity.kt` | 0 hasil | Moods terbuka |
| `ls core/jniLibs/*/` | Hanya `arm64-v8a` + `armeabi-v7a` (tanpa x86_64) | §1.10 |
| `sed -n '140,175p' core/src/api.rs` | `clear_fallback()` ada (`:162`) | F5 tertutup |
| `sed -n '469,556p' PlayerViewModel.kt` | Guard `if (autoAdvance \|\| !player.isPlaying)` di `:530` | F3 tertutup |
| `git diff README.md / docs/RELEASE.md` | Klaim live 13/5 vs "belum diukur ulang" — bertentangan | FR3-08 |
| `cargo test` | **Tidak dapat dijalankan — `cargo: command not found` di VM ini** | Batas metode |

**File yang diubah:** hanya file laporan ini (`docs/analysis/FINAL-REVIEW-3.md`). Tidak ada kode diubah, tidak ada commit, tidak ada secret ditulis.
