# Indeks Dokumen Analisis — MusicToday Rebuild

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal indeks:** 2026-12-21 ~02:00 WIB (disusun Worker Q3, Integrator Dokumen)
- **Isi:** 60 dokumen — 56 file di `docs/analysis/` + 4 file di `docs/analysis/fixes/`
- **Aturan baca:** semua dokumen di sini adalah **baca-saja / analisis statis**; klaim Kotlin **belum terverifikasi runtime** karena Gradle BLOKIR TOTAL (353 `@Test`, 0 dieksekusi), sedangkan klaim Rust terverifikasi (`cargo test` 115 lolos, 0 gagal, 18 ignored pada HEAD ini).
- **Legenda:** ⭐ = rujukan utama area itu · 🕰️ = kedaluwarsa/basi (lihat §11) · 📝 = draf/rencana/proposal, bukan hasil ukur.

---

## 1. Audit Kotlin (statis, gelombang 1–5)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `AUDIT-KOTLIN-PLAYER.md` | Audit Statis Kotlin — Player / Playback (Worker A2) | 2026-12-21 01:35–02:00 WIB | ⭐ Vonis: lapisan player **TIDAK siap kompilasi** — `PlaybackService.kt` mengandung 6 error kompilasi pasti di `SessionCallback`/`MediaSession` yang memblokir kompilasi seluruh modul `app`. |
| `AUDIT-KOTLIN-NAV.md` | Audit Kotlin — Navigation & Wiring (Worker A8) | 2026-12-21 WIB | Vonis: navigasi & wiring **BELUM SIAP kompilasi** — 1 error pasti (A1, extension function fully-qualified di `PlayerViewModel.kt:68`) + 3 kemungkinan error + 11 catatan. |
| `AUDIT-KOTLIN-DATA.md` | Audit Statis Kotlin — Lapisan Data / Repository (Worker A1) | 2026-12-21 01:35 WIB | Lapisan data/repository **siap kompilasi secara statis**: 0 error pasti, 2 kemungkinan error, 10 catatan. |
| `AUDIT-KOTLIN-HOME-SEARCH.md` | Audit Statis Kotlin — UI Home/Search | 2026-12-21 WIB | Keempat file target **siap kompilasi** secara statis, tetapi **Moods tidak terjangkau dari mana pun** (tanpa rute, tanpa entri bottom-nav, tanpa tautan dari Home). |
| `AUDIT-KOTLIN-DOWNLOAD.md` | Audit Statis Kotlin — Jalur Download (DownloadWorker) | 2026-12-21 WIB | Jalur download **siap kompilasi secara statis** (0 error pasti) tetapi **belum siap jalan end-to-end**: ada risiko crash startup WorkManager (B-1) dan tidak ada pemanggil `enqueue()` dari UI mana pun. |
| `AUDIT-KOTLIN-DETAIL.md` | Audit Statis Kotlin — UI Detail (Worker A5) | 2026-12-21 01:35 WIB | Temuan utama: `MoodsScreen`/`MoodsViewModel` tidak punya rute dan tidak dipanggil dari mana pun, plus race di `retry()`, antrean sekali-pakai `PendingQueueState.take()`, dan error yang hilang. |
| `AUDIT-KOTLIN-PLAYER-UI.md` | Audit Statis Kotlin — UI Player / Lyrics (Worker A6) | 2026-12-21 WIB | Tidak ditemukan error kompilasi yang dapat dibuktikan secara statis (satu-satunya kandidat adalah B1 di `PlayerViewModel.kt:68`), semua callback tombol terisi dan wiring `STATE_ENDED` tersambung sampai `MainActivity`/`NavGraph`. |
| `AUDIT-KOTLIN-LIBRARY.md` | Audit Kotlin — Lapisan Library (Worker A7) | 2026-12-21 WIB | Lapisan Library **0 error kompilasi pasti (nihil)** menurut pembacaan statis main + tes terkait. |

**Rujukan utama area ini:** `AUDIT-KOTLIN-PLAYER.md` (satu-satunya vonis blokir kompilasi) + `AUDIT-KOTLIN-NAV.md` (error A1 yang sama dari sisi navigasi).

## 2. Review Tes Kotlin (T3–T6, prediksi statis — 0 dieksekusi)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `REVIEW-TEST-VIEWMODEL.md` | Review Tes Kotlin — ViewModel (T3) | 2026-12-21 01:40 WIB | ⭐ Memprediksi sejumlah tes ViewModel **hampir pasti gagal bila dijalankan** (mis. `PlayerViewModel` init memanggil `repository.audio("song-1")`), semuanya dari penalaran — bukan hasil eksekusi. |
| `REVIEW-TEST-BRIDGE.md` | Review Tes Kotlin — Bridge / Binding (T6) | 2026-12-21 WIB | Menemukan **2 temuan (a) bersifat compile error** berdampak besar pada tes bridge/binding UniFFI, sehingga prediksi lolos/gagal di bawahnya bukan hasil eksekusi. |
| `REVIEW-TEST-DOWNLOAD.md` | Review Tes — DownloadWorkerTest & RustDownloadUrlProviderTest (T4) | 2026-12-21 WIB | Review tes download **tanpa satu pun tes yang diklaim lolos** — semua verdict adalah penalaran + spot-check kompilasi, bukan eksekusi suite. |
| `REVIEW-TEST-LIBRARY.md` | Review Tes Kotlin — LibraryTest (+ EntityTest) | 2026-12-21 WIB | Temuan utama (A1): `LibraryTest` **tidak punya `@RunWith(RobolectricTestRunner::class)`**, sehingga hampir pasti gagal bila dijalankan. |
| `REVIEW-TEST-LRC.md` | Review Tes Kotlin — Parser LRC (ParseLrcTest & LrcParserTest) | 2026-12-21 WIB | Review tes parser LRC terhadap implementasi acuan (fraksi dipotong, bukan dibulatkan), seluruh penilaian dari membaca kode karena 0 tes dieksekusi. |
| `REVIEW-TEST-PLAYER-REPO.md` | Review Tes Kotlin — PlayerRepositoryTest | 2026-12-21 WIB | File tes ini **dalam kondisi baik**: ~40 assertion konsisten dengan kode produksi, satu-satunya titik rawan flake adalah tes berbasis waktu nyata (baris 818) dan `repo.stop()` tidak pernah dipanggil langsung. |

**Rujukan utama area ini:** `REVIEW-TEST-VIEWMODEL.md` (cakupan terluas, T3) + `REVIEW-TEST-BRIDGE.md` (compile error blokir).

## 3. Rilis (checklist, signing, keystore, distribusi, kanal)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `RELEASE-CHECKLIST.md` | Checklist Rilis v1.0.0 — MusicToday Rebuild (JUJUR) | 2026-12-21 01:40 WIB | ⭐ Verdict: **TIDAK SIAP RILIS** — Gradle blokir total, diagnosis 01:09 WIB nol output, belum ada APK. |
| `RELEASE-SIGNING.md` | Signing Config Rilis — Draf | 2026-12-21 WIB | 📝 Draf config signing (bukan perubahan build file): bila hari ini seseorang menjalankan build rilis, hasilnya belum memenuhi syarat rilis. |
| `RELEASE-KEYSTORE.md` | Analisis Keputusan Keystore K1–K6 — Rilis v1.0.0 | 2026-12-21 WIB | 📝 Bahan keputusan untuk Malik (bukan keputusan): tidak satu pun keputusan K1–K6 diputuskan di sini, tiap bagian ditutup rekomendasi yang menunggu jawaban Malik. |
| `RELEASE-DISTRIBUTION.md` | Rencana Distribusi Sideload — MusicToday Rebuild | 2026-12-21 WIB | 📝 Rencana distribusi sideload yang **BELUM BISA DIEKSEKUSI** karena belum ada APK bertanda tangan yang pernah dibuat; semua angka dibaca dari repo HEAD `4126baf`. |
| `RELEASE-CHANNEL.md` | Kanal Update & Umpan Balik — Desain Rilis (Sideload, Bukan Play Store) | 2026-12-21 WIB | 📝 Desain saja (belum diimplementasikan): perbandingan opsi kanal distribusi/update Rp0 untuk sideload, bukan Play Store. |
| `RELEASE-NOTES-DRAFT.md` | Draf Release Notes — MusicToday Rebuild v1.0.0 | 2026-12-21 01:40 WIB | 📝 Draf release notes yang **BELUM SIAP PUBLIKASI**, penuh penanda `[BELUM TERVERIFIKASI]` yang menunggu angka hasil ukur nyata. |

**Rujukan utama area ini:** `RELEASE-CHECKLIST.md` (verdict TIDAK SIAP RILIS) + `RELEASE-KEYSTORE.md` (keputusan K1–K6 menunggu Malik).

## 4. Performa (APK ≤5 MB, cold start, RAM, R8, ABI)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `PERF-APK-COMPONENTS.md` | Analisis Komponen Ukuran APK — MusicToday Rebuild (P1 Performa) | 2026-12-21 ~01:50 WIB | ⭐ Verdict P1: target APK ≤5 MB **hampir pasti GAGAL bahkan pada skenario terbaik** (arm64 saja + strip + R8). |
| `PERF-ABI-SPLIT.md` | Analisis Split ABI vs arm64-only — MusicToday Rebuild | 2026-12-21 01:47 WIB | ⭐ Universal build **GAGAL secara matematis** (`.so` gabungan setelah strip 6.203.308 B sudah lewat anggaran sebelum dex); arm64-only satu-satunya opsi satu-APK, hanya bila dex+lainnya ≤1.460.248 B; split per ABI mempertahankan jangkauan penuh. |
| `PERF-COLDSTART-PLAN.md` | Rencana Pengukuran Cold Start — MusicToday Rebuild | 2026-12-21 WIB | 📝 Rencana pengukuran cold start saja — **BELUM ADA ANGKA**, tidak ada APK untuk diukur. |
| `PERF-RAM-PLAN.md` | Rencana Pengukuran RAM — MusicToday Rebuild (Worker P5) | 2026-12-21 01:47 WIB | 📝 Rencana, bukan hasil ukur: **belum ada satu pun angka RAM yang terukur**, semua perkiraan besaran adalah HIPOTESIS dari pembacaan kode. |
| `PERF-R8-CONFIG.md` | PERF — Draf Konfigurasi R8/ProGuard (R8) | 2026-12-21 WIB | 📝 Draf aturan R8/ProGuard baca-saja terhadap kode (tidak ada file build diubah), disusun dari binding UniFFI hasil generate — belum terverifikasi build pertama. |

**Rujukan utama area ini:** `PERF-APK-COMPONENTS.md` + `PERF-ABI-SPLIT.md` (keduanya sepakat: anggaran 5 MB nyaris mustahil; keputusan split vs arm64-only menunggu Malik).

## 5. Hilt (ruling N7 — belum diputuskan Malik)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `HILT-COST-BENEFIT.md` | Analisis Biaya/Manfaat Hilt (N7) — MusicToday Rebuild | 2026-12-21 01:47 WIB | ⭐ Rekomendasi: **Opsi 3 — tunda keputusan migrasi sampai setelah v1.0.0** (setelah build Gradle pertama lolos hijau + APK pertama terukur), sementara jalankan Opsi 2 (rapikan DI manual); manfaat Hilt kecil karena 6 dari 9 ViewModel butuh argumen runtime. |
| `HILT-MANUAL-DI-AUDIT.md` | Audit DI Manual — Hilt N7 (Worker H3) | 2026-12-21 WIB | DI manual saat ini **strukturnya sudah benar dan cukup untuk v1.0.0 — dengan syarat**, tetapi ada 2 risiko laten kelas startup/correctness (D1: parameter default `MusicToday()` bisa menghidupkan duplikasi core; D2: `workManagerConfiguration` membaca `lateinit` tanpa menonaktifkan initializer default). |
| `HILT-MIGRATION-DESIGN.md` | Desain Migrasi ke Hilt (N7) — MusicToday Rebuild | 2026-12-21 WIB | 📝 DESAIN SAJA, bukan keputusan/implementasi: menjawab "seandainya Hilt dipakai, seperti apa bentuknya" agar ruling N7 bisa diambil dengan informasi lengkap (versi di dalamnya usulan awal, wajib dikunci dari dokumentasi resmi saat eksekusi). |

**Rujukan utama area ini:** `HILT-COST-BENEFIT.md` (rekomendasi tunda) — ruling N7 tetap wewenang Malik.

## 6. Keamanan (S-01/S-02/S-05, dependensi, proxy, TLS, URL)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `SECURITY-AUDIT.md` | Audit Keamanan — Rebuild MusicToday | 2026-12-20 WIB | 🕰️ Audit keamanan awal: **0 Critical, 5 Important, 7 Minor** — tidak ditemukan secret/token/password/keystore, temuan terbesar adalah model kepercayaan TLS dan ketergantungan penuh pada proxy pihak ketiga. |
| `SECURITY-FIXES.md` | Perbaikan Keamanan — Fix Pass 3 (S-01 / S-02 / S-05) | 2026-12-21 WIB | ⭐ S-01/S-02/S-05 **DIPERBAIKI sebagian, didokumentasikan** — catatan perbaikan fix pass 3 beserta sisa yang belum diperbaiki. |
| `SEC-PROXY-TRUST.md` | Kepercayaan pada Proxy ytapi — Analisis S-02 (Worker S2) | 2026-12-21 WIB | ⭐ Tidak ada kredensial apa pun yang dikirim ke proxy (grep bersih), dan jalur Rust kini punya pertahanan berlapis yang nyata (validasi `https`, body limit 10 MB, timeout, retry terbatas) — terbukti dari kode dan tes Rust hijau (115 lolos). |
| `SEC-TLS-FOLLOWUP.md` | Tindak Lanjut S-01 — Verifikasi Perbaikan Model Kepercayaan TLS | 2026-12-21 WIB | Verifikasi butir per butir perbaikan S-01, termasuk validasi `https` URL hasil server yang **sudah diperbaiki** di `core/src/models.rs` dan `RustDownloadUrlProvider.kt`. |
| `SEC-URL-VALIDATION.md` | Validasi URL (S-05) — Audit Jalur URL Stream & Unduhan | 2026-12-21 WIB | Menemukan celah: jalur fallback lokal `LocalClient::audio()` mengembalikan stream **tanpa validasi URL di antara percobaan** — satu respons `player` ber-URL `http://` langsung menjadi `SongStream` yang dipakai. |
| `SEC-DEPENDENCY-AUDIT.md` | Audit Dependensi — Keamanan (S4) | 2026-12-21 WIB | ⭐ Rust core **BAIK** (0 CVE aktif pada versi ter-resolve), tetapi library Android **KEDALUWARSA SIGNIFIKAN** — temuan tertinggi: OkHttp 4.12.0 melewatkan pemblokiran 8 intermediate eMudhra yang dikompromikan (perbaiki P1: naik ke 4.12.1). |
| `RUST-DEPS-MSRV.md` | Audit Dependensi Rust + MSRV — musictoday-core | 2026-12-21 WIB | 5 crate langsung terkunci, 0 advisory (OSV), MSRV efektif Rust 1.86 vs toolchain 1.100.1 (cocok); tetapi **tidak ada `[profile.release]`** sehingga `.so` tidak di-strip, dan uniffi 0.29.5 + reqwest 0.12.28 tertinggal dan butuh migrasi. |

**Rujukan utama area ini:** `SEC-PROXY-TRUST.md` (kepercayaan proxy, sudah diperbaiki) + `SEC-DEPENDENCY-AUDIT.md` (prioritas P1–P5) + `SEC-URL-VALIDATION.md` (celah fallback lokal yang masih terbuka).

## 7. UX & Aksesibilitas (aliran, copy, state, a11y)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `UX-REVIEW-2.md` | UX Review 2 — MusicToday Rebuild (review ulang pada HEAD 4126baf) | 2026-12-21 01:51 WIB | ⭐ Alur inti **cari → putar → lirik → antrean** kini tersambung di kode, tetapi alur **favorit → unduh → library masih putus** di sisi masukan (tidak ada tombol yang bisa menambah favorit, memulai unduhan, atau membuat playlist) dan Player masih buta posisi/antrean. |
| `UX-REVIEW.md` | UX Review — MusicToday Rebuild | 2026-12-20 WIB | 🕰️ Review UX pertama: layar-layarnya sebagian besar menangani state dengan baik, tetapi **alur utama tidak bisa diselesaikan** (tap hasil berakhir di placeholder, Player/Lirik/Detail/Mood tidak dipasang di navigasi, tanpa UI favorit/unduhan/library). |
| `UX-STATES-REVIEW.md` | UX States Review — Empty State & Error State per Layar | 2026-12-21 WIB | Kondisi umum: **bagus di layar daftar, memburuk di layar pemutaran** — Home/Search paling lengkap, Player/Lyrics celah terburuk (tanpa tombol coba lagi), dan offline tidak ditangani di layar mana pun. |
| `UX-COPY-REVIEW.md` | Review Copy Bahasa Indonesia — MusicToday Rebuild | 2026-12-21 01:51 WIB | Copy Indonesia sudah baik dan konsisten ("Putar"/"Jeda", "Unduh", "Coba lagi", pola error generik) berdasarkan inventaris lengkap ±70 string di 12 file UI + 5 ViewModel + `PlayerRepository`. |
| `A11Y-REVIEW-2.md` | A11Y Review 2 — MusicToday Rebuild | 2026-12-21 WIB | ⭐ **21 temuan terbuka — 3 Critical, 11 Important**, 7 Minor (menindaklanjuti 15 temuan review pertama + 6 temuan baru A11Y-16–A11Y-21) pada HEAD `4126baf`. |
| `A11Y-REVIEW.md` | A11Y Review — MusicToday Rebuild | 2026-12-20 WIB | 🕰️ Review aksesibilitas pertama: **15 temuan — 3 Critical, 7 Important, 5 Minor** (kontras/teks, TalkBack, dan temuan arsitektural). |

**Rujukan utama area ini:** `UX-REVIEW-2.md` (status alur terbaru) + `A11Y-REVIEW-2.md` (21 temuan terbuka).

## 8. Rust (tes, regresi, bridge, M7)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `TEST-PLAN.md` | Rencana Tes — Rebuild MusicToday | 2026-12-20 WIB | 🕰️ Rencana tes + matriks cakupan dengan baseline saat dokumen ditulis (Rust offline 52 lolos, live 10 lolos) — **angka baseline sudah basi** (kini 115 lolos), matriksnya masih berguna. |
| `REGRESSION-REPORT.md` | Regression Report — MusicToday Rebuild (Rust core) | 2026-12-20 WIB | 🕰️ Suite **membaik secara keseluruhan** (default 69 lolos/2 gagal → 93 lolos/0 gagal; live 1 regresi flaky karena bot-check YouTube `LOGIN_REQUIRED`, bukan perubahan kode) — angka sudah basi dibanding 115 lolos saat ini. |
| `BRIDGE-VERIFICATION.md` | Verifikasi sinkronisasi jembatan UniFFI — 2026-12-20 ~23:05 WIB | 2026-12-20 ~23:05 WIB | 🕰️ Interface binding ↔ Rust tersinkron, tetapi **`.so` di `core/jniLibs/` stale** (dibangun 22:47 WIB, sebelum perubahan `api.rs`/`lib.rs`/`local.rs` 22:53–22:57 WIB) — perlu verifikasi ulang apakah `.so` sudah direbuild sejak itu. |
| `M7-PROPOSAL.md` | Proposal implementasi M7 — search() di-cache, TTL 300 detik, kunci per query+filter | 2026-12-20 WIB | 📝 Proposal M7 (ruling LEDGER baru 22:56 WIB, menggantikan ruling lama): cache `search()` TTL 300 detik per query+filter, tes RED sudah ditulis (`core/tests/search_cache.rs`) dan GAGAL seperti yang diharapkan. |
| `R2-VERIFICATION.md` | Verifikasi Putaran Revisi 2 — R2-Verification | 2026-12-20 ~23:00–23:10 WIB | 🕰️ Verifikasi R2: M5/M6 **SUDAH DIPERBAIKI (terverifikasi eksekusi)**, M4 kode ada tetapi **BELUM TERVERIFIKASI** (Kotlin, review kode saja) — predates fix pass 1–4. |

**Rujukan utama area ini:** `REGRESSION-REPORT.md` (tren suite) — dengan catatan angkanya basi; angka Rust terkini ada di LEDGER/`cargo test` (115/0/18).

## 9. Fallback / Task 8 (mode cadangan lokal)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `TASK8-INTEGRATION.md` | Task 8 — Integrasi Mode Cadangan Lokal (Laporan Fallback Coordinator) | 2026-12-20 ~23:05 WIB | ⭐ Kode Task 8 **SELESAI, tes inti HIJAU**, tetapi **integrasi BELUM ADA** — tiga celah integrasi semuanya belum dikerjakan saat laporan ditulis (sebagian kemudian ditutup menurut FINAL-REVIEW-2, lihat catatan di bawah). |

**Catatan:** FINAL-REVIEW-2 (2026-12-21) menyatakan wiring fallback **TERBUKTI di kode** (`with_fallback()` di `MusicToday::new()`, banner "Mode cadangan" di HomeScreen) — menutup 3 celah Task 8 — tetapi fallback audio **gagal live** (F2, `LOGIN_REQUIRED`), dan ruling Malik 2026-12-21 00:18 WIB: ytapi TETAP jalur utama, lokal hanya fallback (home/search).

## 10. Final Review, Bug, Revisi, Wiring, Playback, Lirik, Rating

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `FINAL-REVIEW-2.md` | Final Review 2 — Rebuild MusicToday (reviewer independen, fresh eyes) | 2026-12-21 WIB (dini hari) | ⭐ **Rujukan utama keseluruhan proyek saat ini**: Rust kuat (94 lolos offline yang dijalankan ulang sendiri; live 13 lolos/2 GAGAL, bukan 15/0 seperti diklaim), Kotlin 252 tes tertulis 0 dieksekusi, temuan baru terberat F1 (`FileCache` tidak pernah di-wire) dan F3 (tombol Berikutnya/Sebelumnya mati), keputusan **BELUM SIAP lanjut ke Task 6 DAN Task 7**. |
| `FINAL-REVIEW.md` | Final Review — Rebuild MusicToday (agen #25, reviewer independen) | 2026-12-20 WIB (malam) | 🕰️ Final review pertama (HEAD `ed5bd80`): bug lama 3 Critical → 0 terbuka, tetapi 2 Critical + 5 Important + 4 Minor baru (layar Task 5B/5C tidak di-wire, tidak ada UI Library), keputusan BELUM SIAP lanjut ke Task 6/7 — **digantikan oleh FINAL-REVIEW-2**. |
| `BUG-LIST.md` | Daftar Bug — Audit Rebuild MusicToday | 2026-12-20 WIB | Daftar bug audit awal: **3 Critical, 10 Important, 15 Minor**, semuanya dibuktikan dari kode — status per item sudah diperbarui oleh FINAL-REVIEW / FINAL-REVIEW-2, jadi baca dokumen ini sebagai registri, bukan status terkini. |
| `REVISION-LOG.md` | Log Revisi — Rebuild MusicToday | 2026-12-20 WIB | Log putaran revisi R1 (I5 retry/backoff 429/5xx, Rust, TERVERIFIKASI) dan R2 (M1 stempel waktu fetch + operator batas, Rust, TERVERIFIKASI) — semua perubahan Kotlin di putaran ini belum terverifikasi eksekusi. |
| `REVISION-CANDIDATES.md` | Daftar Revisi Persiapan — Agen Revisi | 2026-12-20 WIB | 🕰️ Daftar kandidat revisi persiapan dengan prioritas putaran setelah gate Task 3/4/5 terbuka — status gate-nya basi (LEDGER saat itu baru mencatat Task 1 & 2 complete). |
| `WIRING-REVIEW.md` | Wiring Review — MusicTodayApp & sisa wiring (agen #9) | 2026-12-20 WIB | 🕰️ Review wiring read-only: C3 (tertutup di kode) dan WorkManager Configuration (tertutup di kode), tetapi sebagian kesimpulan predates fix pass — cek FINAL-REVIEW-2 untuk status wiring terkini. |
| `PLAYBACK-REVIEW.md` | Review Playback — I1, I2, M2, M3, #15, #16 | 2026-12-20 ~23:00 WIB | 🕰️ Review playback: I1 (network blocking di main thread) **TERTUTUP di kode** tetapi belum terverifikasi eksekusi (`./gradlew :app:testDebugUnitTest` belum pernah berhasil dijalankan). |
| `LYRICS-REVIEW.md` | Review Lirik End-to-End — LRC, ViewModel, Screen | 2026-12-20 ~23:05 WIB | 🕰️ Review lirik: temuan tertinggi L1 — `plainLyrics` **diabaikan** (High), keseluruhan status **BELUM TERVERIFIKASI**. |
| `RATING-ANALYSIS.md` | Analisis Rating & Kompetitor — MusicToday Rebuild | 2026-12-20 WIB | **Tidak ada rating/ulasan pengguna yang terverifikasi untuk APK MusicToday** (situs `musictoday.eu.cc` tidak punya kolom rating); semua hasil "MusicToday review/rating" yang beredar adalah perusahaan lain bernama sama (toko merchandise AS) dan dilarang dipakai sebagai bukti. |

**Rujukan utama area ini:** `FINAL-REVIEW-2.md` (status proyek terkini, menggantikan FINAL-REVIEW.md).

## 11. Subdirektori `fixes/` (proposal perbaikan — belum diterapkan)

| File | Judul | Tanggal | Isi terpenting (satu kalimat) |
|---|---|---|---|
| `fixes/bridge-empty-url.md` | Temuan jembatan: `AudioFormat.url` kosong lolos parse (bug M6 setengah jalan) | 2026-12-20 ~23:05 WIB | Temuan Rust Bridge Engineer (agen #3): URL kosong lolos parse — bug M6 baru setengah jalan diperbaiki. |
| `fixes/room-foreign-keys-indices.md` | Proposal Room — Foreign Key + Cascade + Index (M9 lanjutan) | 2026-12-20 WIB | 📝 PROPOSAL — belum diterapkan: foreign key + cascade + index Room, ditahan karena menyentuh skema/migrasi. |
| `fixes/ui-home-search-searchviewmodel-success-flag.md` | Proposal: SearchViewModel abaikan flag `success=false` dari API | 2026-12-20 WIB | 📝 PROPOSAL — BELUM DITERAPKAN, BELUM TERVERIFIKASI (Gradle): SearchViewModel harus mengabaikan flag `success=false` dari API. |
| `fixes/ui-player-wiring.md` | Proposal wiring Player/Lyrics/MiniPlayer — agen #8 (UI Player/Lyrics) | 2026-12-20 WIB | 📝 PROPOSAL, bukan implementasi: wiring Player/Lyrics/MiniPlayer (termasuk posisi playback; `PlaybackService` juga belum ada saat itu). |

**Rujukan utama area ini:** keempatnya proposal; tidak ada yang menjadi rujukan status — status terkini ada di FINAL-REVIEW-2.

---

## 12. Dokumen kedaluwarsa / basi (ringkasan)

| Dokumen | Alasan basi | Pengganti / yang masih berlaku |
|---|---|---|
| `FINAL-REVIEW.md` | Ditulis pada HEAD `ed5bd80`; sejak itu mendarat Task 8 + M7 + revisi + fix pass `ad22414`–`1f2c9c8` | `FINAL-REVIEW-2.md` |
| `UX-REVIEW.md` | Alur yang dinilai sudah berubah (Library kini ada, alur cari→putar tersambung) | `UX-REVIEW-2.md` |
| `A11Y-REVIEW.md` | 15 temuan awal sudah ditindaklanjuti/dinilai ulang | `A11Y-REVIEW-2.md` (21 temuan terbuka) |
| `TEST-PLAN.md` (§0 baseline) | Angka baseline (52 lolos offline) sudah basi vs 115 lolos kini | Matriks cakupan masih berguna; angka terkini di LEDGER |
| `REGRESSION-REPORT.md` | Angka (69→93 lolos) sudah basi vs 115 lolos kini | Trennya masih informatif; angka terkini di LEDGER |
| `BRIDGE-VERIFICATION.md` | Temuan `.so` stale dari 23:05 WIB 2026-12-20; `.so` mungkin sudah direbuild sejak itu | Perlu verifikasi ulang `.so` vs sumber Rust |
| `REVISION-CANDIDATES.md` | Status gate basi (Task 1 & 2 complete saja) | LEDGER.md untuk status gate terkini |
| `PLAYBACK-REVIEW.md`, `LYRICS-REVIEW.md`, `WIRING-REVIEW.md`, `R2-VERIFICATION.md` | Ditulis ~23:00–23:10 WIB 2026-12-20, predates fix pass 1–4 | `FINAL-REVIEW-2.md` untuk status terkini |
| `SECURITY-AUDIT.md` | Audit awal 2026-12-20; sebagian temuan sudah diperbaiki di fix pass 3 | `SECURITY-FIXES.md` + `SEC-PROXY-TRUST.md` + `SEC-TLS-FOLLOWUP.md` |
| `TASK8-INTEGRATION.md` | Tiga celah integrasi yang dicatat "belum dikerjakan" sebagian sudah ditutup | `FINAL-REVIEW-2.md` (§ wiring fallback) — kecuali F2 (fallback audio gagal live) |

Dokumen lain (gelombang 2026-12-21, HEAD `4126baf`) masih berlaku pada HEAD ini.

## 13. Rujukan utama per area (cepat)

| Area | Rujukan utama |
|---|---|
| Status proyek keseluruhan | `FINAL-REVIEW-2.md` |
| Audit Kotlin | `AUDIT-KOTLIN-PLAYER.md` + `AUDIT-KOTLIN-NAV.md` |
| Tes Kotlin | `REVIEW-TEST-VIEWMODEL.md` + `REVIEW-TEST-BRIDGE.md` |
| Rilis | `RELEASE-CHECKLIST.md` + `RELEASE-KEYSTORE.md` |
| Performa | `PERF-APK-COMPONENTS.md` + `PERF-ABI-SPLIT.md` |
| Hilt (N7) | `HILT-COST-BENEFIT.md` (ruling menunggu Malik) |
| Keamanan | `SEC-PROXY-TRUST.md` + `SEC-DEPENDENCY-AUDIT.md` + `SEC-URL-VALIDATION.md` |
| UX / A11y | `UX-REVIEW-2.md` + `A11Y-REVIEW-2.md` |
| Rust | `REGRESSION-REPORT.md` (tren; angka basi) + LEDGER.md |
| Fallback / Task 8 | `TASK8-INTEGRATION.md` + `FINAL-REVIEW-2.md` |
| Keputusan menunggu Malik | Ruling N7 (Hilt), K1–K6 (keystore), APK ≤5 MB (arm64-only vs split) — ketiganya tercatat di dokumen rujukan masing-masing |

## 14. Catatan penyusun

- Indeks ini disusun **baca-saja**: tidak ada kode yang diubah, tidak ada Gradle/gradlew yang dijalankan, tidak ada secret/password/keystore yang ditulis.
- Setiap baris di atas diringkas dari judul + tanggal + ringkasan/verdict di dalam dokumen itu sendiri; bila satu kalimat di indeks ini bertentangan dengan isi dokumen, **isi dokumen yang menang**.
- Jumlah dokumen dihitung dari `ls docs/analysis/*.md` (56) + `ls docs/analysis/fixes/*.md` (4) pada HEAD `4126baf`, 2026-12-21 ~02:00 WIB.
