# DRAF LEDGER — Tim 50 agent rebuild MusicToday (gelombang 1–4)
<!-- DRAF oleh worker Q4 (Penulis LEDGER), tim 50 agent. DRAF SAJA — koordinator
  yang menggabungkan ke LEDGER.md. Q4 TIDAK mengedit LEDGER.md, TIDAK commit,
  TIDAK menjalankan Gradle/gradlew dalam bentuk apa pun. -->
<!-- Repo: ~/workspace/musictoday-rebuild, branch plan/rebuild-2026-12-20,
  HEAD 4126baf ("Ledger: diagnosis daemon Gradle 01:09 WIB").
  Sumber: docs/TEAM-50.md + seluruh laporan docs/analysis/ gelombang 1–4
  (file untracked di working tree saat draf ini ditulis) + diff README.md /
  docs/ARCHITECTURE.md (pekerjaan D1, belum commit). -->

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

<!-- Akhir draf Q4. Koordinator: tempel bagian-bagian di atas ke LEDGER.md
  (sesuaikan penomoran/posisi), lalu hapus file draf ini bila sudah
  tergabung. -->
