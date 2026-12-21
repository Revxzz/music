# TEAM-50 — Roster 50 Worker Agent Rebuild MusicToday

- **Dibentuk:** 2026-12-21 01:33 WIB, atas perintah Malik: 50 worker agent
  standby + 1 koordinator.
- **Repo:** `~/workspace/musictoday-rebuild`, cabang
  `plan/rebuild-2026-12-20`, HEAD `4126baf` (saat roster ini ditulis).
- **Koordinator:** koordinator tim (commit + `LEDGER.md` + ruling).
  Pekerja TIDAK commit, TIDAK edit `LEDGER.md`, TIDAK menjalankan Gradle
  tanpa approval Malik, TIDAK menulis secret/password/keystore/token.

## Status saat roster ditulis (2026-12-21 01:51 WIB)

- Rust core **terverifikasi**: `cargo test` **115 lolos, 0 gagal, 18 ignored**
  (HEAD `3776e45` dan sesudahnya; Fix Pass 1–4 selesai dan ter-commit).
- Kotlin: **353 `@Test`, 0 dieksekusi** — belum ada satu pun yang jalan.
- **Gradle BLOKIR TOTAL.** Diagnosis daemon 01:09 WIB gagal
  (`gradle --no-daemon --info -q help` 0 output dalam 170 dtk, exit 124);
  approval diagnosis TIMEOUT dan TIDAK boleh diulang tanpa Malik meminta.
  Gate script `scripts/run-gradle-gate.sh` sudah ada, belum dijalankan,
  menunggu approval Gradle.
- Ruling Malik **F2 (00:18 WIB)**: ytapi TETAP jalur utama; Lokal hanya
  fallback (home/search). Audio Lokal gagal live (`LOGIN_REQUIRED`) adalah
  keterbatasan yang diterima, bukan untuk diperbaiki sekarang.
- Keputusan Malik yang masih terbuka: APK ≤5 MB (arm64-only vs split),
  keystore **K1–K6**, Hilt ruling **N7**.
- Tim 25 agent sebelumnya (2026-12-20 ~23:00 WIB, `docs/TEAM.md`)
  sudah selesai 25/25; roster ini adalah tim 50 yang menggantikannya
  sebagai standby. Peran di sini memetakan ke file analisis yang sudah
  ada di `docs/analysis/` bila tersedia, atau file baru yang ditandai
  `(baru)`.

## Aturan standby (berlaku untuk semua 50 peran)

1. Standby = siap dipanggil lagi; tidak ada pekerjaan aktif sampai
   koordinator memanggil dengan paket kerja + file yang boleh disentuh.
2. Satu agen = satu paket kerja + satu area file; jangan sentuh file panas
   agen lain yang sedang jalan (Task 8, revisi putaran 2).
3. Yang tidak bisa diverifikasi ditulis **BELUM TERVERIFIKASI** — jangan
   mengarang hasil tes, build, atau benchmark.
4. Jangan instal APK, jangan upload, jangan commit secret/keystore.

---

## A — Audit statis Kotlin (8)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| A1 | Audit data/repository | `app/src/main/.../data/`, repository, Room, cache | `docs/analysis/AUDIT-KOTLIN-DATA.md` | Audit ulang diff terbaru data/repository terhadap kontrak `docs/API-CONTRACT.md`; catat ketidakcocokan tipe/nullability; perbarui temuan, jangan perbaiki kode tanpa paket perbaikan. |
| A2 | Audit player/playback | `app/src/main/.../player/`, PlaybackService, AudioSource | `docs/analysis/AUDIT-KOTLIN-PLAYER.md` | Audit ulang state machine playback, lifecycle service, dan kontrak AudioSource; verifikasi temuan lama masih berlaku setelah Fix Pass 1–4. |
| A3 | Audit DownloadWorker | WorkManager, unduhan, `RustDownloadUrlProvider` | `docs/analysis/AUDIT-KOTLIN-DOWNLOAD.md` | Audit ulang alur unduh (retry, cancel, progres, storage); cek `parse_download check_success` dan I6-tes#3 bila sudah dikerjakan. |
| A4 | Audit UI Home/Search | `ui/home/`, `ui/search/`, debounce, filter, state | `docs/analysis/AUDIT-KOTLIN-HOME-SEARCH.md` | Audit ulang state loading/empty/error Home & Search, debounce dan pembatalan pencarian mid-flight (`collectLatest`). |
| A5 | Audit UI Detail | `ui/detail/` (Artist/Album/Playlist/Moods) | `docs/analysis/AUDIT-KOTLIN-DETAIL.md` | Audit ulang 4 layar detail + ViewModel-nya; cek konsistensi argumen navigasi dan state. |
| A6 | Audit UI Player/Lyrics | `ui/player/`, MiniPlayer, lirik | `docs/analysis/AUDIT-KOTLIN-PLAYER-UI.md` | Audit ulang sinkronisasi lirik, antrean (queue), shuffle/repeat, dan MiniPlayer vs Player penuh. |
| A7 | Audit Library | `ui/library/`, `data/local/` (Entity, MusicDatabase) | `docs/analysis/AUDIT-KOTLIN-LIBRARY.md` | Audit ulang Library + Room (migrasi, query, relasi); cek konsistensi dengan `EntityTest` dan `LibraryTest`. |
| A8 | Audit Navigation/wiring | `ui/navigation/`, MainActivity, wiring aplikasi | `docs/analysis/AUDIT-KOTLIN-NAV.md` | Audit ulang NavGraph, rute, dan wiring `MusicTodayApp`/MainActivity (read-only, file panas); catat wiring yang belum terverifikasi. |

## T — Review tes Kotlin (6)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| T1 | Review PlayerRepositoryTest | `app/src/test/.../player/PlayerRepositoryTest.kt` | `docs/analysis/REVIEW-TEST-PLAYER-REPO.md` | Review ulang cakupan tes repository player vs perilaku nyata; tandai tes yang rapuh/berasumsi; setelah gate Gradle terbuka, jalankan dan laporkan hasil per tes. |
| T2 | Review LibraryTest | `app/src/test/.../data/local/LibraryTest.kt` | `docs/analysis/REVIEW-TEST-LIBRARY.md` | Review ulang tes Room/Library (in-memory vs nyata); tandai yang butuh migrasi atau data uji tambahan. |
| T3 | Review ViewModel tests | `ui/home/HomeViewModelTest.kt`, `ui/search/SearchViewModelTest.kt`, `ui/detail/*ViewModelTest.kt`, `ui/library/LibraryViewModelTest.kt`, `ui/player/*ViewModelTest.kt` | `docs/analysis/REVIEW-TEST-VIEWMODEL.md` | Review ulang semua tes ViewModel (state, coroutine, pembatalan); laporkan tes yang duplikatif atau tidak menguji state akhir. |
| T4 | Review DownloadWorkerTest | `app/src/test/.../player/DownloadWorkerTest.kt` | `docs/analysis/REVIEW-TEST-DOWNLOAD.md` | Review ulang tes worker (sukses/gagal/retry/cancel); cek kesesuaian dengan perilaku WorkManager nyata. |
| T5 | Review LRC parser tests | `data/LrcParserTest.kt`, `data/ParseLrcTest.kt`, `data/PlainLyricsFallbackTest.kt` | `docs/analysis/REVIEW-TEST-LRC.md` | Review ulang tes parser LRC kanonis + edge case (kosong, offset, multi-bahasa, tak sinkron) vs `docs/analysis/LYRICS-REVIEW.md`. |
| T6 | Review bridge/binding tests | `SharedCoreWiringTest.kt`, `PlaybackEngineWiringTest.kt`, `AudioSourceContractTest.kt`, `RustDownloadUrlProviderTest.kt`, `ui/navigation/RoutesTest.kt` | `docs/analysis/REVIEW-TEST-BRIDGE.md` | Review ulang tes wiring/bridge Kotlin↔Rust dan kontrak AudioSource; sinkronkan dengan `core/BRIDGE.md` dan `docs/analysis/BRIDGE-VERIFICATION.md`. |

## R — Rilis / Task 7 (6)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| R1 | Keystore K1–K6 | Keputusan keystore (MENUNGGU Malik) | `docs/analysis/RELEASE-KEYSTORE.md` | Siapkan matriks opsi K1–K6 (lokasi, pemilik, rotasi, recovery) TANPA membuat/menyimpan keystore atau password; begitu Malik memutuskan, tulis langkah eksekusi. |
| R2 | Checklist rilis | Task 7: daftar periksa rilis | `docs/analysis/RELEASE-CHECKLIST.md` | Perbarui checklist dari hasil tes + APK pertama; tandai item yang masih BELUM TERVERIFIKASI. |
| R3 | Kanal update/feedback | Saluran distribusi info rilis & umpan balik | `docs/analysis/RELEASE-CHANNEL.md` | Tentukan kanal update dan cara menerima feedback pengguna; jangan publikasikan apa pun sebelum R2 hijau. |
| R4 | Release notes | Catatan rilis per versi | `docs/analysis/RELEASE-NOTES-DRAFT.md` | Susun draf release notes dari `LEDGER.md` + hasil fix pass; tunggu versi final dari R2. |
| R5 | signingConfig | Konfigurasi signing Gradle (TANPA secret) | `docs/analysis/RELEASE-SIGNING.md` | Tulis konfigurasi signing yang membaca keystore dari luar repo (env/file lokal); TIDAK ada password/keystore di repo. |
| R6 | Distribusi sideload | Jalur distribusi APK sideload | `docs/analysis/RELEASE-DISTRIBUTION.md` | Siapkan rencana distribusi sideload (hosting file, checksum SHA-256, instruksi instal); eksekusi hanya setelah APK rilis ada. |

## P — Performa / Task 6 (5)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| P1 | Komponen ukuran APK | Breakdown ukuran APK (.so, dex, resource) | `docs/analysis/PERF-APK-COMPONENTS.md` | Ukur ulang komponen APK pertama dengan `scripts/measure-apk.sh`; laporkan kontributor terbesar vs anggaran `docs/PERF-BUDGET.md` (≤5 MB). |
| P2 | R8/ProGuard | Konfigurasi R8, rules, keep | `docs/analysis/PERF-R8-CONFIG.md` | Audit `app/proguard-rules.pro`; usulkan rules tambahan setelah APK pertama; verifikasi tidak ada kelas yang ter-strip. |
| P3 | Split ABI | Split APK per ABI (arm64-only vs split) | `docs/analysis/PERF-ABI-SPLIT.md` | Hitung ukuran per varian split; siapkan rekomendasi untuk keputusan Malik (APK ≤5 MB hanya mungkin arm64-only + strip, per tim 25). |
| P4 | Cold start | Waktu cold start <2 dtk | `docs/analysis/PERF-COLDSTART-PLAN.md` | Ukur cold start APK pertama (HP kentang); identifikasi inisialisasi yang bisa ditunda. |
| P5 | RAM | RAM <150 MB (target), <100 MB (anggaran ketat) | `docs/analysis/PERF-RAM-PLAN.md` | Ukur RAM saat idle, memutar, dan membuka Library; laporkan puncak vs anggaran. |

## H — Hilt N7 (3)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| H1 | Desain migrasi Hilt | Rencana migrasi DI manual → Hilt | `docs/analysis/HILT-MIGRATION-DESIGN.md` | Perbarui desain migrasi bertahap per modul; JANGAN implementasi sebelum ruling N7 dari Malik. |
| H2 | Biaya/manfaat Hilt | Analisis cost/benefit migrasi | `docs/analysis/HILT-COST-BENEFIT.md` | Perbarui hitungan biaya (ukuran APK, build time, risiko) vs manfaat; sertakan alternatif (tetap DI manual). |
| H3 | Audit DI manual | Audit dependency injection manual saat ini | `docs/analysis/HILT-MANUAL-DI-AUDIT.md` | Audit ulang wiring DI manual; catat tempat yang rapuh dan akan diuntungkan Hilt — atau buktikan DI manual cukup. |

## S — Keamanan (4)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| S1 | TLS | TLS/HTTPS, certificate pinning, truststore | `docs/analysis/SEC-TLS-FOLLOWUP.md` | Tindak lanjuti temuan TLS; verifikasi truststore `~/.gradle/cacerts-sys` tidak bocor ke repo; cek pinning bila diputuskan. |
| S2 | Proxy | Kepercayaan proxy `ytapi.apime.cyou` | `docs/analysis/SEC-PROXY-TRUST.md` | Audit ulang risiko proxy (operator tak dikenal, data yang lewat); usulkan mitigasi tanpa mengubah jalur utama ytapi. |
| S3 | Validasi URL | Validasi URL unduhan/stream sebelum fetch | `docs/analysis/SECURITY-AUDIT.md` (bagian validasi URL) | Audit semua titik URL masuk (search, download, artwork); pastikan tidak ada SSRF/redirect terbuka; laporkan ke S4 bila butuh perbaikan. |
| S4 | Dependensi/CVE | Audit dependensi Rust + Gradle terhadap CVE | `docs/analysis/SECURITY-FIXES.md` (bagian dependensi/CVE) | Jalankan `cargo audit` / pemindaian dependensi Gradle saat gate terbuka; laporkan CVE + versi perbaikan; jangan upgrade tanpa paket perbaikan. |

## U — UX / Aksesibilitas (4)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| U1 | Review UX | Alur pengguna end-to-end | `docs/analysis/UX-REVIEW.md` | Review ulang alur (cari → putar → antre → unduh → library) pada APK pertama; bandingkan dengan APK original (lihat `docs/analysis/RATING-ANALYSIS.md`). |
| U2 | Aksesibilitas | Kontras, ukuran teks, TalkBack, navigasi | `docs/analysis/A11Y-REVIEW.md` | Audit ulang a11y pada APK pertama (TalkBack, kontras, target sentuh); laporkan pelanggaran per layar. |
| U3 | Copy Bahasa Indonesia | Semua teks UI Bahasa Indonesia | `docs/analysis/UX-COPY-REVIEW.md` (baru) | Audit seluruh string UI: ejaan, konsistensi istilah (Putar/Unduh/Antrean), nada; usulkan perbaikan per layar. |
| U4 | Empty/error state | State kosong, error, loading | `docs/analysis/UX-EMPTY-ERROR.md` (baru) | Audit semua empty/error/loading state (termasuk mode cadangan fallback); pastikan tiap state punya aksi yang jelas. |

## D — Dokumen (3)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| D1 | README/ARCHITECTURE | Dokumen utama repo | `README.md`, `docs/ARCHITECTURE.md` | Perbarui README + arsitektur dari perubahan kode terbaru (Task 6/7/8, M7, fix pass); jaga agar sesuai HEAD. |
| D2 | RELEASE/PERF-BUDGET | Dokumen rilis & anggaran performa | `docs/RELEASE.md`, `docs/PERF-BUDGET.md` | Perbarui anggaran performa dari pengukuran APK pertama; perbarui dokumen rilis dari checklist R2. |
| D3 | Roster TEAM-50 | Roster tim ini (kamu) | `docs/TEAM-50.md` (file ini) | Perbarui roster bila peran/output berubah atau Malik mengubah komposisi tim; catat tanggal perubahan. |

## RUST — Rust core (4)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| RUST1 | Dependensi + MSRV | `core/Cargo.toml`, `core/Cargo.lock`, MSRV | `docs/analysis/RUST-DEPS-MSRV.md` (baru) | Audit dependensi Rust (versi, duplikasi, MSRV); laporkan yang usang/berisiko; jangan ubah `Cargo.lock` tanpa paket perbaikan. |
| RUST2 | Probe API live | Probe endpoint ytapi live | `scripts/probe_filters.py`, `core/tests/live_filters.rs` | Probe ulang filter search (albums/artists/playlists) bila belum ter-probe; laporkan hasil live per endpoint; catat flaky (`LOGIN_REQUIRED` intermiten). |
| RUST3 | Cache/fallback | Cache search (M7, TTL 300 dtk) + fallback Lokal | `docs/analysis/TASK8-INTEGRATION.md` | Verifikasi integrasi Task 8 + M7 via `cargo test`; pastikan fallback hanya home/search dan tidak menyentuh audio Lokal (ruling F2). |
| RUST4 | Error-handling | Penanganan error Rust (envelope, batas body 10 MB) | `core/tests/edge_cases.rs` | Tambah tes edge case error (body >10 MB, envelope rusak, timeout); jalankan `cargo test` dan laporkan. |

## F — Fallback / Lokal (2)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| F1 | Dokumentasi F2 | Mendokumentasikan ruling F2 | `docs/analysis/FALLBACK-F2-LIMITATIONS.md` (baru) | Tulis/rapikan dokumentasi ruling F2 (ytapi utama, Lokal fallback home/search saja, audio Lokal gagal = diterima); rujuk `LEDGER.md` baris ruling 00:18 WIB. |
| F2 | Rencana verifikasi fallback | Verifikasi mode cadangan end-to-end | `docs/analysis/FALLBACK-VERIFICATION.md` (baru) | Susun rencana verifikasi fallback (penanda UI "mode cadangan", expose `fallback_active` via bridge); verifikasi hanya bila APK bisa di-build — audio Lokal TIDAK diperbaiki. |

## Q — Integrasi / QA (5)

| # | Peran | Area | Output file | Brief standby (bila dipanggil lagi) |
|---|-------|------|-------------|--------------------------------------|
| Q1 | Final reviewer | Review independen seluruh branch | `docs/analysis/FINAL-REVIEW-2.md` | Review independen ulang seluruh branch pada HEAD terbaru (hanya kode ter-commit); laporkan temuan per area; ini review terakhir sebelum rilis. |
| Q2 | Regression tester | Baseline + regresi setelah perbaikan | `docs/analysis/REGRESSION-REPORT.md` | Ulangi baseline (`cargo test` + probe API) setelah tiap gelombang perbaikan; jalankan gate Kotlin/APK saat Gradle terbuka; laporkan regresi per item. |
| Q3 | Integrator dokumen | Konsistensi antar-dokumen | `docs/analysis/DOCS-INDEX.md` (baru) | Periksa silang semua dokumen (README, ARCHITECTURE, RELEASE, PERF-BUDGET, TEAM-50, analisis); laporkan kontradiksi dan tautan mati. |
| Q4 | Penulis LEDGER | Draf entri LEDGER untuk koordinator | `docs/analysis/LEDGER-DRAFT-TEAM50.md` (baru) | Siapkan draf entri LEDGER per gelombang kerja (fakta + hash + hasil tes); koordinator yang menggabungkan ke `LEDGER.md` — Q4 TIDAK edit LEDGER langsung. |
| Q5 | Cross-checker | Cross-check laporan antar-agen | `docs/analysis/CROSS-CHECK.md` (baru) | Bandingkan laporan agen yang tumpang tindih (mis. A2 vs T1, P1 vs P3, S3 vs S4); laporkan klaim yang bertentangan dan mana yang benar. |

---

## Urutan dispatch saat gate Gradle terbuka

Gate terbuka = Malik memberi approval Gradle dan `scripts/run-gradle-gate.sh`
bisa jalan (tes + build + ukur, log ke `docs/GRADLE-GATE-LOG.md`).
Urutan berdasarkan dependensi — jangan loncat tahap:

### Gelombang 0 — Persiapan (koordinator)
1. **Koordinator**: jalankan `scripts/run-gradle-gate.sh` sekali; catat hasil
   mentah ke `docs/GRADLE-GATE-LOG.md`. Bila gagal lagi, STOP — kembali ke
   standby, jangan retry tanpa Malik meminta.

### Gelombang 1 — Perbaikan kompilasi dulu (A1–A8)
2. **A1–A8** (paralel, per area): audit statis ulang terhadap error kompilasi
   nyata dari log gate; tiap agen menulis daftar error + perbaikan yang
   diusulkan di file analisisnya. Perbaikan kode dikerjakan agen revisi
   berikutnya, bukan auditor.
3. **Q5**: cross-check daftar error A1–A8 (hilangkan duplikat/kontradiksi).

### Gelombang 2 — Tes Kotlin (T1–T6)
4. **T1–T6** (paralel, per area tes): review tes terhadap kode yang sudah
   bisa dikompilasi; tandai tes yang perlu diperbaiki sebelum dieksekusi.
5. **Koordinator**: jalankan ulang gate script (tes Kotlin). Target: 353
   `@Test` tereksekusi, laporkan lolos/gagal per area (T1–T6).

### Gelombang 3 — APK pertama (P1–P5 + Q2)
6. **Koordinator**: build APK pertama (debug, arm64) dari gate script.
7. **P1–P5** (paralel): ukur APK pertama — komponen ukuran (P1), R8 (P2),
   split ABI (P3), cold start (P4), RAM (P5). Hasil vs `docs/PERF-BUDGET.md`.
8. **Q2**: regression report gelombang 1–3 (cargo test + probe + tes Kotlin
   + APK).

### Gelombang 4 — Kualitas & keamanan pada APK nyata (S1–S4, U1–U4, F1–F2)
9. **S1–S4** (paralel): audit keamanan pada APK + dependensi nyata
   (TLS, proxy, validasi URL, CVE).
10. **U1–U4** (paralel): review UX/a11y/copy/empty-error pada APK nyata.
11. **F1–F2**: dokumentasi + rencana verifikasi fallback; verifikasi mode
    cadangan end-to-end pada APK (tanpa memperbaiki audio Lokal — ruling F2).

### Gelombang 5 — Keputusan Malik (H1–H3, R1, P3)
12. **H1–H3**: serahkan desain migrasi + biaya/manfaat + audit DI manual
    untuk ruling **N7** (Hilt: ya/tidak).
13. **R1 + P3**: serahkan opsi keystore **K1–K6** dan opsi split ABI untuk
    keputusan Malik (APK ≤5 MB).

### Gelombang 6 — Rilis (R2–R6, D1–D2)
14. **R2–R6** (berurutan: R2 checklist → R5 signingConfig → R4 release
    notes → R3 kanal → R6 distribusi sideload).
15. **D1–D2**: perbarui README/ARCHITECTURE/RELEASE/PERF-BUDGET dari hasil
    gelombang 1–5.

### Gelombang 7 — Penutup (RUST1–RUST4, Q1, Q3–Q5, D3)
16. **RUST1–RUST4** (paralel, kapan pun setelah gelombang 1): audit
    dependensi/MSRV, probe live, cache/fallback, error-handling — tidak
    bergantung pada Gradle, boleh jalan lebih awal bila koordinator
    memanggil.
17. **Q1**: final review independen terakhir pada HEAD rilis.
18. **Q3**: indeks + konsistensi dokumen; **Q4**: draf entri LEDGER terakhir;
    **Q5**: cross-check final; **D3**: perbarui roster ini (TEAM-50) dengan
    status akhir.

> Catatan: **RUST1–RUST4 tidak terblokir Gradle** — koordinator boleh
> memanggil mereka kapan pun selama standby. Semua peran lain menunggu
> gate Gradle terbuka, kecuali pekerjaan berbasis review statis/dokumen
> yang sudah selesai di tim 25 dan hanya perlu pemutakhiran.
