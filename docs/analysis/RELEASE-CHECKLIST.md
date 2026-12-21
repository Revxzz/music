# Checklist Rilis v1.0.0 — MusicToday Rebuild (JUJUR)

- **Tanggal dokumen:** 2026-12-21, 01:40 WIB
- **Penulis:** Worker R2 (Rilis — checklist rilis), tim 50 agen
- **Repo/branch:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD saat dokumen ditulis:** `4126baf` ("Ledger: diagnosis daemon Gradle 01:09 WIB")
- **Sifat dokumen:** baca-saja. Tidak ada kode yang diubah, tidak ada Gradle
  yang dijalankan, tidak ada keystore/password yang ditulis.
- **Dokumen yang dibaca:** `docs/RELEASE.md`, `docs/PLAN.md` (Task 7),
  `LEDGER.md`, `docs/analysis/FINAL-REVIEW-2.md` (review HEAD `1f2c9c8`),
  `docs/analysis/BUG-LIST.md` (audit 2026-12-20), `docs/analysis/REVISION-LOG.md`
  (putaran 1–2), plus `docs/GRADLE-GATE-LOG.md`, `app/build.gradle.kts`,
  dan hitungan `@Test` langsung dari tree.

## Verdict — TIDAK SIAP RILIS

**v1.0.0 TIDAK BOLEH dirilis.** Alasan penentu (bukan opini — lihat bukti di bawah):

1. **Gradle BLOKIR TOTAL.** Gate run 2026-12-21 00:49 WIB (approval sudah
   diberikan Malik) GAGAL: `"The first result from the daemon was empty"`
   (`docs/GRADLE-GATE-LOG.md`). Diagnosis 01:09 WIB menghasilkan NOL output
   dalam 170 detik (exit 124); approval diagnosis itu TIMEOUT dan diagnosis
   **TIDAK boleh diulang tanpa Malik meminta** (`LEDGER.md`, HEAD `4126baf`).
   Akibatnya: tidak ada satu pun tes Kotlin yang pernah dieksekusi dan tidak
   ada satu pun APK yang pernah di-build.
2. **Kotlin 353 tes tertulis, 0 dieksekusi.** Seluruh lapisan Kotlin
   (UI, ViewModel, PlayerRepository, Room, DownloadWorker) hanya klaim
   tertulis — belum ada bukti runtime apa pun.
3. **Keystore belum ada dan keputusan K1–K6 belum dijawab Malik.**
   Tanpa keystore, APK rilis tidak bisa ditandatangani dengan benar
   (dan `app/build.gradle.kts` bahkan belum punya `signingConfig` — S-04).
4. **Ukuran APK ≤5 MB belum terukur dan hampir pasti gagal untuk build
   universal** (`.so` saja sudah ~9,76 MB mentah, lihat item D1).
5. **Kanal update belum diputuskan** dan **release notes masih draf**
   dengan angka performa kosong.

Yang benar-benar sudah terbukti hanyalah **Rust core**: `cargo test`
115 passed / 0 failed / 18 ignored (LEDGER.md, HEAD `3776e45`),
`cargo clippy --all-targets` 0 warning, `cargo fmt --check` bersih
(HEAD `b65f113` / `006b9a3`). Itu separuh produk — bukan alasan rilis.

> Aturan gate (diwarisi `docs/RELEASE.md` §2): v1.0.0 TIDAK BOLEH dirilis
> selama item BLOKIR masih berdiri, atau item BELUM masih berdiri tanpa
> pengecualian tercatat yang disetujui Malik.

## Arti status

| Status | Arti |
|---|---|
| **SIAP** | Terbukti dengan perintah/artefak yang dijalankan dan tercatat. |
| **BELUM** | Menunggu artefak/perangkat/keputusan yang belum ada. |
| **TERBLOKIR (Gradle)** | Tidak bisa dikerjakan sama sekali sampai blocker Gradle selesai. |
| **BUTUH KEPUTUSAN MALIK** | Tidak bisa diputuskan agen/koordinator; jawaban Malik wajib. |
| **DITERIMA (ruling)** | Keterbatasan yang sudah diputuskan Malik untuk diterima apa adanya. |

## Catatan kejujuran tentang angka di dokumen ini

- **Hitungan tes Kotlin saya: 353 `@Test` di 23 file** (grep langsung,
  2026-12-21 01:40 WIB; terbesar: `PlayerViewModelTest` 53,
  `PlayerRepositoryTest` 48, `ParseLrcTest` 25). LEDGER.md menyebut 304
  dan RELEASE.md menyebut 252 — **keduanya kedaluwarsa** karena tes baru
  terus mendarat di Fix Pass 2–4. Angka 353 adalah hitungan grep atas
  anotasi `@Test` (termasuk yang mungkin duplikat nama); angka pastinya
  hanya bisa dipastikan setelah `testDebugUnitTest` pertama jalan.
- **Ukuran `.so` di disk saat ini:** arm64-v8a **5.760.176 B**,
  armeabi-v7a **3.995.888 B** (total mentah **9.756.064 B**,
  `core/jniLibs/`, mtime 2026-12-20 17:20). Angka ini **berbeda** dari
  yang dicatat RELEASE.md / FINAL-REVIEW-2 (5.743.688 / 3.977.696 B,
  total 9.721.384 B) — drift kecil yang belum dijelaskan; ukur ulang
  dengan `scripts/measure-apk.sh` begitu Gradle jalan. Kesimpulan
  tidak berubah: `.so` mentah saja sudah ~1,86× anggaran 5 MB.
- **FINAL-REVIEW-2 mereview HEAD `1f2c9c8`.** Sejak itu mendarat Fix Pass 2
  Wave 1+2 (`08e5d59`, `90bb1a8`), Fix Pass 3 (`88b36b9`, `987a8d0`,
  `434bc5b`), dan Fix Pass 4 (`a0504bf`, `3776e45`). Status "TERTUTUP"
  untuk F1/F3/F4/F5/F7/N4/N8/N9/UX-03/UX-07 di bawah ini berasal dari
  LEDGER.md (verifikasi koordinator level kode + tes Rust), **bukan**
  dari review independen baru dan **bukan** dari eksekusi Kotlin.
- **BUG-LIST.md sendiri sudah basi** sebagai dokumen status: angka tes
  di dalamnya berasal dari audit awal 2026-12-20 (7 parsing + 4 cache +
  4 bridge). Status penutupan tiap item BUG-LIST yang dipakai di sini
  mengikuti FINAL-REVIEW-2 §2 (HEAD `1f2c9c8`) + LEDGER.md (Fix Pass 2–4).
- **Tes live Rust terakhir yang dijalankan reviewer independen:**
  13 passed / 2 FAILED (FINAL-REVIEW-2 §1.1) — kedua gagal adalah audio
  fallback Lokal (`LOGIN_REQUIRED`, F2). LEDGER mencatat F2 sebagai
  keterbatasan yang **diterima** (ruling Malik 2026-12-21 00:18 WIB,
  lihat item A3).

---

## A. Tes Rust

| # | Item | Status | Bukti |
|---|---|---|---|
| A1 | `cargo test` penuh (offline) hijau | **SIAP** | LEDGER.md (Fix Pass 4, HEAD `3776e45`): **115 passed, 0 failed, 18 ignored**. Rincian: 26 parsing + 12 bridge + 6 cache + 18 edge_cases + 5 local_fallback + 14 regression_r2 + 4 retry + 5 search_cache + 4 success_flag + 4 operation_deadline + 2 fallback_flag + 2 bridge_cache + 5 security_url_validation + 6 response_size_limit (+1 bridge). Verifikasi koordinator, bukan saya (dokumen ini baca-saja). |
| A2 | `cargo clippy` + `cargo fmt` bersih | **SIAP** | LEDGER.md (HEAD `b65f113`, `006b9a3`): `cargo clippy --all-targets` 0 warning (setelah 5 peringatan diperbaiki); `cargo fmt --check` bersih (16 file, hanya format). `cargo build` 0 warning. |
| A3 | Tes live Rust (API asli) | **SIAP SEBAGIAN — 2 gagal, DITERIMA (ruling)** | FINAL-REVIEW-2 §1.1/§3 F2: live `-- --ignored` **13 passed, 2 FAILED** — `live_fallback_search_and_audio_when_ytapi_dead` dan `live_local_home_search_audio`, keduanya `LOGIN_REQUIRED` di `/v1/player` (jalur Lokal). Fallback home/search LOLOS live. Ruling Malik 2026-12-21 00:18 WIB (LEDGER.md, "F2"): ytapi TETAP jalur utama; audio Lokal gagal live adalah **keterbatasan yang diterima, TIDAK diperbaiki sekarang**; aplikasi TIDAK boleh menjadi local-only. Konsekuensi jujur: bila ytapi mati, pengguna bisa cari/lihat home dari cadangan, tapi **tidak bisa memutar audio** sampai keputusan berubah. Ini harus tertulis di release notes (lihat G3). |
| A4 | Batas ukuran respons JSON 10 MB (sisa S-02) | **SIAP** | LEDGER.md (Fix Pass 4, `a0504bf`): `core/src/body_limit.rs`, `MAX_RESPONSE_BODY_BYTES` = 10 MiB; tes `response_size_limit.rs` 6/6 (TDD, 4 RED dulu). Sengaja TIDAK dibatasi: file unduhan/stream audio dan baca cache lokal. |
| A5 | Keamanan S-01/S-02/S-05 (sisa) | **SIAP (Rust)** | LEDGER.md (Fix Pass 3 item 5): komentar TLS jujur (webpki-roots), `.https_only` kondisional, validasi skema https di `parse_audio`/`parse_download` + `RustDownloadUrlProvider`; tes `security_url_validation` 5/5. Sisa S-07/S-08/S-10 (Kotlin/manifest) masih terbuka — lihat J4. |

**Urutan:** tidak ada pekerjaan tersisa di seksi ini sebelum rilis,
kecuali menjalankan ulang `cargo test` + live di HEAD final (item A6
di Fase 5) untuk memastikan tidak ada regresi dari commit terakhir.

---

## B. Tes Kotlin — TERBLOKIR TOTAL

| # | Item | Status | Bukti |
|---|---|---|---|
| B1 | Tes unit Kotlin dieksekusi dan hijau | **TERBLOKIR (Gradle)** | **353 `@Test` di 23 file, 0 dieksekusi** (hitungan grep saya, 2026-12-21 01:40 WIB; rincian per file di bawah). Perintah yang menunggu Gradle pulih: `scripts/run-gradle-gate.sh` langkah 1 (`:app:testDebugUnitTest`), atau manual `JAVA_HOME=~/jdk17 ~/gradle-8.9/bin/gradle --no-daemon :app:testDebugUnitTest` (LEDGER.md, Blocker). Gate run 00:49 WIB GAGAL sebelum satu tes pun jalan (`docs/GRADLE-GATE-LOG.md`: "The first result from the daemon was empty"). **JANGAN klaim satu pun tes Kotlin lolos sebelum perintah ini hijau.** |
| B2 | Tes ViewModel (Home/Search/Player/Lyrics/Detail/Library) | **TERBLOKIR (Gradle)** | Tertulis, 0 dieksekusi. Termasuk perbaikan Fix Pass 2–4 yang hanya terverifikasi level kode: antrean dari UI (F3), autoplay via `STATE_ENDED` (UX-07), `playWithStream`/`peekNextId` (N9), `positionMs` nyata (L2), seksi Explore/Charts Home (N8), `plainLyrics` (N4). |
| B3 | Tes PlayerRepository / PlaybackService / DownloadWorker | **TERBLOKIR (Gradle)** | Tertulis, 0 dieksekusi. Termasuk: satu mesin playback (WIRING §4.1, `90bb1a8`), satu instance `MusicToday` bersama (F4), `shutdownTimers()` service (Fix Pass 3 item 4), `DownloadWorkerTest` 7 tes, `RustDownloadUrlProviderTest` 16 tes. |
| B4 | Tes Room / Library | **TERBLOKIR (Gradle)** | Tertulis, 0 dieksekusi. `LibraryTest` 10, `EntityTest` 20, `LibraryViewModelTest` 7. Catatan lama LEDGER: `LibraryTest` tanpa `@RunWith(RobolectricTestRunner::class)` — belum dikonfirmasi tertutup; verifikasi saat B1 jalan (bila tes ini gagal karena itu, perbaiki dulu, lalu jalankan ulang). |

**Rincian hitungan `@Test` per file (grep, 2026-12-21 01:40 WIB):**

| File | @Test |
|---|---|
| `player/PlayerRepositoryTest.kt` | 48 |
| `player/RustDownloadUrlProviderTest.kt` | 16 |
| `player/PlaybackEngineWiringTest.kt` | 8 |
| `player/DownloadWorkerTest.kt` | 7 |
| `player/AudioSourceContractTest.kt` | 7 |
| `ui/player/PlayerViewModelTest.kt` | 53 |
| `ui/player/LyricsViewModelTest.kt` | 18 |
| `ui/player/QueueTracksTest.kt` | 6 |
| `ui/home/HomeViewModelTest.kt` | 22 |
| `ui/search/SearchViewModelTest.kt` | 14 |
| `ui/search/SearchCancelTest.kt` | 3 |
| `ui/detail/ArtistViewModelTest.kt` | 14 |
| `ui/detail/AlbumViewModelTest.kt` | 8 |
| `ui/detail/PlaylistViewModelTest.kt` | 8 |
| `ui/detail/MoodsViewModelTest.kt` | 12 |
| `ui/library/LibraryViewModelTest.kt` | 7 |
| `ui/navigation/RoutesTest.kt` | 8 |
| `data/ParseLrcTest.kt` | 25 |
| `data/LrcParserTest.kt` | 21 |
| `data/PlainLyricsFallbackTest.kt` | 15 |
| `data/local/LibraryTest.kt` | 10 |
| `data/local/EntityTest.kt` | 20 |
| `SharedCoreWiringTest.kt` | 3 |
| **Total** | **353** |

**Urutan:** B1 adalah gerbang pertama dari segalanya (Fase 1). Bila ada
tes gagal setelah Gradle pulih, perbaiki dan jalankan ulang sampai hijau —
tidak ada jalan pintas "tes ditulis = tes lolos".

---

## C. Build APK — TERBLOKIR TOTAL

| # | Item | Status | Bukti |
|---|---|---|---|
| C1 | Build APK debug pertama | **TERBLOKIR (Gradle)** | Belum ada APK yang pernah di-build di repo ini (RELEASE.md §2 item 3; LEDGER.md Task 6). `scripts/run-gradle-gate.sh` langkah 2 (`:app:assembleDebug`) belum pernah jalan. Repo **tidak punya wrapper `gradlew`** — build memakai `~/gradle-8.9/bin/gradle` langsung (LEDGER.md, Setup Android). |
| C2 | Build APK rilis (release build type) | **TERBLOKIR (Gradle)** + **BELUM** (keystore) | Butuh C1 hijau dulu, lalu keystore (seksi E) + `signingConfig` (S-04, lihat E4). PLAN.md Task 7 Step 2. |
| C3 | Kompilasi Kotlin bersih (tanpa error compile) | **BELUM — tidak bisa dibuktikan** | Pemutus compile terakhir yang diketahui (UX-03: `PlayerScreen.kt` impor `coil.compose` padahal dependensi hanya Coil 3) **diklaim diperbaiki** di Fix Pass 2 Wave 1 (`coil.compose.AsyncImage` → `coil3.compose.AsyncImage`; grep `import coil.compose` di `app/src` = 0, LEDGER.md). Tapi tanpa satu pun build yang pernah jalan, **tidak ada bukti kompilasi bersih**. FINAL-REVIEW-2 §8 juga mencatat DUGAAN yang belum terbukti: pasangan Kotlin 2.1.0 + `kotlinCompilerExtensionVersion = "1.5.15"` mungkin tidak cocok. Bukti satu-satunya adalah build pertama yang sukses. |
| C4 | `.so` + binding UniFFI sinkron dengan source Rust | **SIAP SEBAGIAN — perlu verifikasi ulang di HEAD final** | Terakhir diverifikasi koordinator di Fix Pass 2 (`.so` rebuild + binding 3.451 baris, `newWithCache` baris 1900, LEDGER.md). Sejak itu mendarat Fix Pass 3–4 — yang menurut LEDGER tidak mengubah permukaan UniFFI (body limit sengaja tidak menambah varian Error; `peekNextId` murni Kotlin). Tetap: sebelum build rilis, jalankan pemeriksaan sinkronisasi (checksum UniFFI 12/12 seperti `docs/analysis/BRIDGE-VERIFICATION.md`) dan rebuild `.so` bila ada perubahan bridge. Ukuran `.so` di disk kini sedikit berbeda dari catatan (lihat "Catatan kejujuran"). |

**Urutan:** C1 → C3 (bukti kompilasi) → C4 → C2. C2 tidak boleh
didahului sebelum B1 hijau dan E (keystore) diputuskan.

---

## D. Ukuran APK ≤5 MB — BELUM (dan berisiko gagal)

Target: **≤5 MB** (diperketat dari ≤10 MB; APK asli 4,0 MB — LEDGER.md,
Ruling rating). Anggaran: 5 MB = 5.242.880 B.

| # | Item | Status | Bukti |
|---|---|---|---|
| D1 | Ukuran APK rilis ≤5 MB (diukur, bukan ditebak) | **BELUM** | Butuh APK rilis (C2). `scripts/measure-apk.sh` sudah ditulis (Task 6) tapi **belum pernah dijalankan terhadap APK nyata** — hanya mode komponen (FINAL-REVIEW-2 §1.1). Fakta komponen yang sudah diukur: `.so` arm64 5.760.176 B + armeabi-v7a 3.995.888 B = **9.756.064 B mentah** (disk, 2026-12-21 01:40 WIB). Setelah strip, FINAL-REVIEW-2 mengukur kedua ABI 6.181.028 B (angka lama, `.so` lama) — tetap di atas anggaran sebelum dex/resource dihitung. |
| D2 | Keputusan ABI: arm64-only vs split per-ABI vs universal | **BUTUH KEPUTUSAN MALIK** | FINAL-REVIEW-2 §3 F6/N6: build universal **hampir pasti gagal** target; satu-satunya skenario yang menyisakan ruang adalah **arm64 saja + strip** (sisa ~1,47 MB untuk dex menurut hitungan lama — dex BELUM TERVERIFIKASI, FINAL-REVIEW-2 §8 DUGAAN). Opsi lain: split APK per-ABI. Tidak ada `.so` x86_64 (emulator standar tidak bisa menjalankan build ini — FINAL-REVIEW-2 §5). Keputusan ini milik Malik/koordinator (LEDGER.md: "N6 — perlu keputusan Malik"). |
| D3 | Strip `.so` (`[profile.release] strip = true`) | **BELUM** | `core/Cargo.toml` tanpa `[profile.release]`; `.so` masih `not stripped` (`.symtab` ada di kedua ABI) — FINAL-REVIEW-2 §3 N6. Perlu diterapkan + diukur ulang (bagian dari D1). |
| D4 | R8/minify + aturan keep UniFFI/JNA | **BUTUH KEPUTUSAN MALIK** | `app/build.gradle.kts:22`: `isMinifyEnabled = false`. RELEASE.md §1.3 poin 2: mengaktifkan R8 bisa mengecilkan APK menuju ≤5 MB, tapi berisiko merusak binding UniFFI/JNA bila aturan keep tidak lengkap; bila diaktifkan, wajib aturan keep untuk `uniffi.musictoday_core` dan JNA, lalu uji ulang penuh (cari → putar → lirik → favorit → unduh). Sampai diputuskan, rilis memakai `false` apa adanya. |
| D5 | Pengecualian target bila tidak muat | **BELUM (tidak ada pengecualian tercatat)** | Ruling LEDGER: "bila Rust core + Media3 tidak muat ≤5 MB, Task 6 mencatat pengecualian." Gate RELEASE.md §2: **gagal target = tidak rilis, kecuali pengecualian dicatat dan disetujui Malik.** Sampai hari ini tidak ada pengecualian seperti itu. |

**Urutan:** D2 (keputusan) → D3 → C2 (build rilis) → D1 (ukur nyata
dengan `measure-apk.sh`) → D4 bila D1 gagal → D5 bila tetap gagal.
Jangan klaim lolos/gagal sebelum angka dex nyata ada (FINAL-REVIEW-2 §8).

---

## E. Signing — BELUM (keputusan K1–K6 terbuka)

| # | Item | Status | Bukti |
|---|---|---|---|
| E1 | Keystore rilis baru dibuat (bukan kunci debug APK asli) | **BELUM — BUTUH KEPUTUSAN MALIK (K1–K6)** | Belum ada keystore di mana pun (grep `*.jks`/`*.keystore` di repo: tidak ada file; `.gitignore` sudah menutup `*.keystore`/`*.jks`). PLAN.md Task 7 Step 1; RELEASE.md §3. Keputusan terbuka K1–K6 (RELEASE.md §3.1): K1 di mana disimpan (rekomendasi: perangkat Malik + cadangan terenkripsi di vault Malik; **bukan repo/VPS/Drive bersama**); K2 siapa pegang password (rekomendasi: hanya Malik); K3 alias + masa berlaku (disarankan 25+ tahun); K4 wajib kunci baru; K5 cadangan SEBELUM rilis pertama; K6 update menimpa APK asli hampir pasti TIDAK mungkin. |
| E2 | Fingerprint SHA-256 sertifikat rilis dicatat di `docs/RELEASE.md` §3.3 | **BELUM** | RELEASE.md §3.3 masih kosong: `SHA-256: (BELUM ADA — keystore belum dibuat...)`. Fingerprint ini yang dipakai pengguna memverifikasi APK. |
| E3 | Aturan keamanan keystore dipatuhi | **SIAP (aturan) / BELUM (pelaksanaan)** | Aturan RELEASE.md §3.2 sudah tertulis dan benar: password TIDAK BOLEH masuk repo/chat/log/screenshot; file keystore TIDAK BOLEH masuk repo; signing config TIDAK ditulis di `build.gradle.kts`. Pelaksanaan: belum ada keystore untuk dilanggar — tetap patuhi saat E1 dikerjakan. |
| E4 | `signingConfig` rilis di build (tanpa password di repo) | **BELUM** | `grep signingConfig app/build.gradle.kts` = tidak ada (2026-12-21 01:40 WIB). Tanpa ini, APK rilis akan ditandatangani debug keystore (S-04, SECURITY-AUDIT via FINAL-REVIEW-2 §4). Signing dilakukan lewat properti lokal / variabel lingkungan di mesin build, di hadapan pemegang kunci (RELEASE.md §1.3 poin 3, §3.2 poin 3). |
| E5 | Verifikasi signature APK rilis (`apksigner verify` + cocokkan fingerprint §3.3) | **BELUM** | Butuh APK rilis (C2) + keystore (E1) + fingerprint tercatat (E2). |
| E6 | Perlakuan instalasi baru (bukan update menimpa APK asli) | **SIAP (keputusan) / BELUM (komunikasi)** | Keputusan sudah benar di RELEASE.md §3.4 + §3.1 K6: pengguna APK asli **harus uninstall dulu** (kunci self-signed developer asli tidak kita miliki); favorit/riwayat/unduhan lama ikut terhapus. Yang BELUM: memastikan pesan ini benar-benar tampil di release notes final (G3) dan di kanal distribusi. |

**Urutan:** E1 (keputusan K1–K6 oleh Malik) → E4 (saat build) →
C2 → E2 (catat fingerprint) → E5. **E1 adalah gate keras:** tanpa
keystore, tidak ada build rilis yang sah.

---

## F. Versioning — SIAP (nilai) / BELUM (pemeriksaan akhir)

| # | Item | Status | Bukti |
|---|---|---|---|
| F1 | `versionName`/`versionCode`/`applicationId`/`minSdk`/`targetSdk` benar | **SIAP (nilai saat ini)** | `app/build.gradle.kts:9-16` (dibaca 2026-12-21 01:40 WIB): `compileSdk = 35`, `applicationId = "com.musictoday"`, `minSdk = 24`, `targetSdk = 35`, `versionCode = 1`, `versionName = "1.0.0"`. Sesuai PLAN.md + RELEASE.md §1.1. **Tidak ada perubahan nilai untuk v1.0.0** (RELEASE.md §1.3). |
| F2 | Skema SemVer + aturan `versionCode` tidak pernah turun/dipakai ulang | **SIAP (dokumen)** | RELEASE.md §1.2 sudah menulis skema lengkap (patch/minor/major, +1 code, hotfix tetap naik PATCH +1 code, satu rilis = satu pasangan). Yang BELUM: pelaksanaan pada rilis berikutnya (di luar v1.0.0). |
| F3 | Pemeriksaan akhir `defaultConfig` + `buildTypes.release` sebelum build rilis | **BELUM** | Checklist RELEASE.md §1.3 poin 1–2 (pastikan nilai F1; putuskan R8 — lihat D4). Dilakukan koordinator saat C2, setelah revisi putaran 2 selesai (file panas — jangan disentuh agen lain). |

---

## G. Release notes — SIAP (draf) / BELUM (final)

| # | Item | Status | Bukti |
|---|---|---|---|
| G1 | Draf release notes v1.0.0 | **SIAP (draf)** | RELEASE.md §4 — draf lengkap (fitur, target performa, keterbatasan, cara pasang). |
| G2 | Angka performa nyata masuk ke release notes | **BELUM** | Tabel performa di RELEASE.md §4 masih kosong: ukuran APK, cold start, RAM, tap → suara — semua "(belum diukur)". Hanya boleh diisi dari hasil ukur nyata (D1, I1–I3). **Jangan publikasikan draf sebelum angka terisi.** |
| G3 | Keterbatasan yang diketahui ditulis jujur | **BELUM (finalisasi)** | Draf RELEASE.md §4 sudah jujur soal: tes Kotlin belum dieksekusi; filter Album/Artis/Playlist belum ter-probe live; header artis w540; tanpa pemutar file lokal/equalizer/Android Auto; instalasi baru (uninstall dulu); klien tidak resmi + proxy bisa mati. Yang **harus ditambahkan/diperbarui** sebelum final: (a) F2 — bila ytapi mati, audio fallback TIDAK bisa memutar (ruling Malik 00:18 WIB); (b) angka tes Kotlin final dari B1 (bukan "252" yang sudah basi); (c) hasil ukur D1/I1–I3; (d) kanal update + alamat lapor masalah begitu diputuskan (H1–H2). |
| G4 | Nomor versi + changelog di dalam aplikasi | **BELUM** | RATING-ANALYSIS.md §5 #10; RELEASE.md §2 item 12. Grep saya (2026-12-21 01:40 WIB): tidak ada `BuildConfig`/`versionName` yang dipakai di `app/src/main` — layar "Tentang"/changelog belum ada. Tanpa ini pengguna tidak bisa melapor bug dengan info versi. |
| G5 | Tombol "Laporkan masalah" di dalam aplikasi | **BELUM** | RATING-ANALYSIS.md §5 #10; RELEASE.md §2 item 13. Grep "Laporkan masalah/laporkan/feedback" di `app/src/main` = tidak ada. Alamat tujuan bagian dari keputusan kanal (H2). |

**Urutan:** G4 + G5 (kode, butuh Gradle untuk verifikasi) → G2 (setelah
D1/I1–I3) → G3 (finalisasi) → publikasi bersama C2.

---

## H. Kanal update — BELUM (keputusan terbuka)

| # | Item | Status | Bukti |
|---|---|---|---|
| H1 | Kanal distribusi APK + jadwal update diputuskan | **BELUM — BUTUH KEPUTUSAN MALIK** | RELEASE.md §2 item 9 + §3.5: "Belum ada keputusan." APK asli tidak punya kanal update/feedback — ini peluang pembeda (RATING-ANALYSIS.md §5 #10), tapi kanal, alamat, dan jadwal update harus diputuskan Malik sebelum rilis. Tidak ada referensi kanal apa pun di PLAN.md/RELEASE.md selain penanda "belum diputuskan". |
| H2 | Kanal feedback / lapor bug (alamat tujuan) | **BELUM — BUTUH KEPUTUSAN MALIK** | Sama seperti H1; alamat tujuan menentukan G5. Janji pemeliharaan yang dicatat RELEASE.md §5.4 (dari RATING-ANALYSIS.md §6): **perbaikan bug kritis ≤7 hari, diumumkan di changelog** — janji ini hanya bisa ditepati bila ada kanal feedback yang hidup. |
| H3 | RATING-ANALYSIS diulang tiap rilis besar | **BELUM (jadwal)** | RELEASE.md §5.4: laporan rating/kompetitor perlu diulang tiap rilis besar (kompetitor bergerak cepat — SimpMusic +1.400 stars/30 hari, Des 2026). Bukan gate v1.0.0, tapi dicatat di sini agar tidak hilang. |

**Urutan:** H1 + H2 diputuskan Malik (bisa paralel dengan Fase 1–2) →
G5 + E6 (komunikasi) → publikasi.

---

## I. Pengujian di perangkat — BELUM (semuanya)

Semua item di seksi ini butuh APK (C1/C2) + perangkat/emulator. Tidak ada
satu pun yang bisa dikerjakan hari ini.

| # | Item | Status | Bukti / syarat |
|---|---|---|---|
| I1 | Cold start <2 detik (HP RAM 2–3 GB) | **BELUM** | Target PLAN.md Task 6 + RELEASE.md §2 item 5. `scripts/measure-apk.sh` mencatat cold start sebagai SKIP di VM (butuh perangkat). Perlu juga `.so` x86_64 bila memakai emulator standar (tidak ada — FINAL-REVIEW-2 §5). |
| I2 | RAM resident <100 MB saat memutar | **BELUM** | Target diperketat dari <150 MB (LEDGER.md Ruling rating); RELEASE.md §2 item 6. Butuh `adb dumpsys meminfo` di perangkat. Catatan: dua mesin playback sudah disatukan (Fix Pass 2 Wave 2) dan satu instance `MusicToday` (F4) — tapi angka RAM nyata tetap belum terukur. |
| I3 | Uji alur utama di HP kentang: cari → putar → lirik → favorit → unduh | **BELUM** | PLAN.md Task 7 Step 2; RELEASE.md §2 item 7. Termasuk skenario RATING-ANALYSIS.md §5 #1: musik tidak mati 30 menit layar terkunci, dan tap → suara <1 detik (4G). |
| I4 | Uji skenario mati (matikan ytapi → aplikasi tetap cari; putar via cadangan) | **BELUM (ujung-ke-ujung)** | PLAN.md Task 8 Step 5. Di level Rust: home/search fallback LOLOS live, audio GAGAL live (F2, A3). Uji ujung-ke-ujung di aplikasi belum pernah dilakukan. Ekspektasi jujur setelah ruling F2: home/search jalan, audio tidak — verifikasi bahwa aplikasi menampilkan error yang jelas, bukan crash/layar kosong. |
| I5 | Navigasi 10 layar tanpa OOM (emulator RAM 2 GB) | **BELUM** | PLAN.md Task 5 Step 5. Butuh emulator RAM 2 GB + `.so` x86_64 (tidak ada) atau perangkat fisik. |
| I6 | Frame terlewat saat scroll Home | **BELUM** | PLAN.md Task 6 Step 1. Butuh APK + perangkat. |

**Urutan:** setelah C2 + D1 → I1/I2 (ukur dengan `measure-apk.sh`) →
I3 (alur utama) → I4 (skenario mati) → I5/I6 bila perangkat tersedia.

---

## J. Kualitas / fitur pra-rilis (dari FINAL-REVIEW-2 + Fix Pass 2–4)

Item-item ini bukan gate formal PLAN Task 7, tapi masing-masing bisa
membuat v1.0.0 terasa belum selesai di tangan pengguna. Status di sini
mengikuti LEDGER.md (Fix Pass 2–4) — semuanya **hanya terverifikasi
level kode + tes Rust; tes Kotlin-nya 0 dieksekusi**.

| # | Item | Status | Bukti |
|---|---|---|---|
| J1 | WIRING §4.1 — satu mesin playback (background + notifikasi media) | **SIAP (kode) / BELUM (runtime)** | Fix Pass 2 Wave 2 (`90bb1a8`): satu ExoPlayer + satu PlayerRepository milik PlaybackService; MainActivity memakai mesin yang sama + MediaController untuk MiniPlayer. Verifikasi koordinator via grep (1 `ExoPlayer.Builder`, 1 konstruksi `PlayerRepository(`). Trade-off tercatat: `onDestroy` service tidak lagi `repository.close()` (sleep-timer executor hidup selama proses); Fix Pass 3 item 4 menggantinya dengan `shutdownTimers()` yang restartable. Belum ada bukti runtime (butuh C1 + I3). |
| J2 | F1 — `FileCache` di-wire ke aplikasi (`newWithCache(cacheDir)`) | **SIAP (kode) / BELUM (runtime)** | Fix Pass 2 Wave 1 (Rust: `new_with_cache`, tes `bridge_cache.rs`) + Wave 2 (Kotlin: `MusicToday.newWithCache(cacheDir)` di `MusicTodayApp.createSharedCore()`; gagal → fallback `MusicToday()` tanpa cache + `Log.w`). Sebelumnya ini kode mati (FINAL-REVIEW-2 F1). Runtime BELUM TERVERIFIKASI — butuh build + run pertama. |
| J3 | F3 + UX-07 — antrean diisi dari UI; tap lagu langsung memutar (autoplay) | **SIAP (kode) / BELUM (runtime)** | Fix Pass 2 Wave 1 (F3: `setQueue`/`playQueue` dari tap Album/Playlist/Home/Search/Library; UX-07: tap langsung memutar) + Fix Pass 3 item 1 (tap lagu ArtistScreen mengisi antrean) + item 3 (autoplay via sinyal `STATE_ENDED`, timer durasi dihapus). Sisa tercatat: `PlayerViewModel.next()` kosong tidak lagi mengubah `isPlaying` bila audio masih jalan — verifikasi di B1. |
| J4 | N4 — `plainLyrics` tampil bila `syncedLyrics` kosong | **SIAP (kode) / BELUM (runtime)** | Fix Pass 2 Wave 1: `resolveLyrics`/`parsePlainLyrics` di MusicRepository; 15 tes `PlainLyricsFallbackTest` + 4 tes `LyricsViewModelTest` baru. Tanpa fallback lrclib/lyrics.ovh (tetap tidak ada — FINAL-REVIEW-2 N4; bukan gate v1.0.0 kecuali Malik memutuskan). L2 (`positionMs` nyata, polling 500 ms) juga diklaim selesai di Wave 2. |
| J5 | N5 — unduhan bisa dimulai dari UI | **BELUM — kemungkinan masih terbuka** | FINAL-REVIEW-2 N5: jebakan format tertutup (ekstensi selaras sumber URL, Fix Pass 1), tapi **tidak ada pemanggil `DownloadWorker.enqueue()`** di UI. Grep saya (2026-12-21 01:40 WIB) di `app/src/main`: **tetap tidak ada** pemanggil `DownloadWorker.enqueue` / `.enqueue(`. Bila benar belum ada tombol unduh, fitur unduh tidak bisa dipakai pengguna — ini harus dikonfirmasi koordinator dan, bila benar, diperbaiki sebelum rilis (bukan sekadar dicatat). |
| J6 | N8 — `explore()`/`charts()` di bridge + UI | **SIAP (kode) / BELUM (runtime)** | Fix Pass 2 Wave 1 (Rust: `explore()` + `charts()` di bridge; 2 tes offline + live ignored lolos) + Fix Pass 3 item 6 (seksi "Jelajahi" + "Tangga Lagu" di Home, best-effort paralel; 8 tes baru). |
| J7 | N9 — `audio()` 1× per putar (bukan 2×) | **SIAP (kode, sebagian) / BELUM (runtime)** | Fix Pass 3 item 2 (`playWithStream`/`nextWithStream`) + Fix Pass 4 item 1 (`peekNextId()`/`peekPreviousId()`; tes: `next()` trackMeta miss = `repository.audio()` 1× + `AudioSource.getAudio` 0×). Target 1× tercapai di semua jalur putar produksi **berdasarkan penalaran kode + tes, belum eksekusi**. Sisa jujur (LEDGER.md Fix Pass 4): 2 jalur masih bisa 2× — (a) `next(id)`/`previous(id)` berargumen bila trackMeta miss; (b) prefetch gagal lalu fallback jalur lama. |
| J8 | F5 — flag fallback reset saat ytapi pulih | **SIAP (kode) / BELUM (runtime)** | Fix Pass 2 Wave 1 (Rust): `clear_fallback()` pada tiap `get_json` sukses; tes `fallback_flag.rs` 2/2. Banner "Mode cadangan" kini semestinya hilang saat ytapi pulih. |
| J9 | F7 — deadline total retry (30 dtk home/search, 20 dtk audio) | **SIAP** | Fix Pass 2 Wave 1: `get_json_deadline()`; tes `operation_deadline.rs` 4/4; batas dicatat di API-CONTRACT.md. |
| J10 | UX-05 — rute MoodsScreen | **BELUM — perlu verifikasi** | FINAL-REVIEW-2: `MoodsScreen.kt` ada tapi tidak punya rute dan tidak dirujuk. Grep saya di `app/src/main/java/com/musictoday/ui/navigation/` (2026-12-21 01:40 WIB): tidak ada referensi MOODS/Moods. Fix Pass 3 item 6 menambah seksi Explore/Charts di Home — belum jelas apakah itu sudah menutup rute Moods. **Koordinator perlu memastikan** apakah Moods bisa dibuka pengguna; bila tidak, ini item pra-rilis (bukan gate keras, tapi fitur yang terlihat mati). |
| J11 | N7 — Hilt vs factory manual | **BUTUH KEPUTUSAN MALIK (ruling)** | FINAL-REVIEW-2 N7: `grep -i hilt` di `app/` = 0; factory manual tetap dipakai; PLAN.md mewajibkan Hilt tapi ruling tidak pernah ditulis. LEDGER.md (sisa Fix Pass 4): "N7 (Hilt) — butuh keputusan Malik". Bukan pemutus build — tapi tanpa ruling, ini penyimpangan dari PLAN yang tidak tercatat. |
| J12 | S-07/S-08/S-10 (keamanan sisa) | **BELUM** | FINAL-REVIEW-2 §4: S-07 `safeId` kosong → semua ID non-alfanumerik menulis file yang sama (`DownloadWorker.kt:111`); S-08 permission `WAKE_LOCK` tak terpakai di manifest; S-10 OkHttp 4.12.0 (bukan 4.12.1). Tidak ada yang diklaim diperbaiki di LEDGER Fix Pass 2–4 — verifikasi sebelum rilis. |
| J13 | UX-03 — impor Coil di PlayerScreen | **SIAP (kode) / BELUM (bukti kompilasi)** | Lihat C3: perbaikan 1 baris diklaim selesai di Fix Pass 2 Wave 1; bukti kompilasi hanya ada setelah C1 hijau. |

---

## Urutan pengerjaan (Fase 0–5)

**Fase 0 — Keputusan Malik (bisa jalan paralel dengan apa pun; tanpa ini
Fase 3–5 tidak bisa selesai):**

1. N6/D2: APK ≤5 MB — arm64-only vs split per-ABI vs pengecualian tercatat.
2. N7/J11: Hilt vs factory manual (ruling tertulis).
3. K1–K6/E1: keystore — lokasi, pemegang password, alias + masa berlaku,
   kunci baru, cadangan, dan pengakuan instalasi baru.
4. H1–H2: kanal update + kanal feedback (alamat lapor bug).
5. Gradle: jalan keluar dari blocker daemon (approval sudah pernah
   diberikan untuk gate run 00:49 WIB dan gagal; diagnosis lanjutan
   TIDAK boleh diulang tanpa Malik meminta — keputusan langkah
   berikutnya ada di Malik/koordinator).
6. J5: konfirmasi apakah tombol unduh benar-benar belum ada; bila ya,
   tugaskan perbaikan sebelum rilis.

**Fase 1 — Buka gerbang Gradle (gate keras, tanpa ini tidak ada Fase 2–5):**

7. Jalankan `scripts/run-gradle-gate.sh` langkah 1 (`:app:testDebugUnitTest`).
   Catat hasil per suite di `docs/GRADLE-GATE-LOG.md` (skrip sudah
   menulis log ke sana). Bila gagal lagi dengan error daemon yang sama,
   **berhenti dan laporkan ke Malik** — jangan mengulang diagnosis yang
   sudah dilarang, jangan mengarang penyebab.
8. Perbaiki tes Kotlin yang gagal (bila ada) sampai hijau; jalankan ulang.
9. Jalankan `cargo test` + live di HEAD final sebagai pembanding (A1/A3).

**Fase 2 — Build pertama + ukuran:**

10. `scripts/run-gradle-gate.sh` langkah 2 (`:app:assembleDebug`) — bukti
    kompilasi bersih (C3) termasuk UX-03.
11. Terapkan D3 (strip `.so`) + keputusan D2 (ABI) + bila perlu D4 (R8
    dengan keep UniFFI/JNA).
12. Jalankan `scripts/measure-apk.sh` terhadap APK debug — angka ukuran
    nyata pertama (D1 awal).
13. Verifikasi sinkronisasi `.so` + binding (C4).

**Fase 3 — Signing + build rilis:**

14. E1: buat keystore rilis (di perangkat Malik, mengikuti K1–K6) —
    **tanpa password/keystore masuk repo/chat/log**.
15. E4: `signingConfig` rilis via properti lokal/variabel lingkungan.
16. F3: pemeriksaan akhir `defaultConfig`/`buildTypes.release`.
17. C2: build APK rilis → E2: catat fingerprint SHA-256 di RELEASE.md
    §3.3 → E5: `apksigner verify` → D1: ukur APK rilis dengan
    `measure-apk.sh` (≤5 MB atau D5 pengecualian yang disetujui Malik).

**Fase 4 — Fitur pra-rilis + release notes:**

18. G4 (versi + changelog di aplikasi) + G5 (tombol "Laporkan masalah")
    + J5 (tombol unduh, bila dikonfirmasi hilang) + J10 (rute Moods,
    bila dikonfirmasi hilang) + J12 (S-07/S-08/S-10) — semua butuh
    Gradle untuk verifikasi (kembali ke Fase 1 bila ada perubahan kode).
19. G2/G3: finalisasi release notes dengan angka ukur nyata + daftar
    keterbatasan jujur (termasuk F2 audio fallback).

**Fase 5 — Pengujian perangkat + keputusan rilis:**

20. I1/I2: cold start + RAM di HP RAM 2–3 GB (atau emulator + `.so`
    x86_64 bila diputuskan).
21. I3: alur utama cari → putar → lirik → favorit → unduh (termasuk
    musik 30 menit layar terkunci, tap → suara <1 detik di 4G).
22. I4: skenario ytapi mati (harapan jujur: home/search jalan, audio
    tidak — aplikasi menampilkan error jelas).
23. I5/I6: navigasi 10 layar tanpa OOM + frame scroll Home.
24. **Keputusan rilis oleh Malik/koordinator** berdasarkan checklist ini:
    semua item SIAP, atau setiap item BELUM yang tersisa memiliki
    pengecualian tercatat yang disetujui Malik. Tanpa itu, v1.0.0
    **tidak rilis**.

---

## Keputusan yang butuh Malik (ringkas — untuk koordinator)

| # | Keputusan | Opsi | Dampak bila tidak diputuskan |
|---|---|---|---|
| 1 | Jalan keluar blocker Gradle | (ditentukan Malik/koordinator) | Semua tes Kotlin + semua build tetap 0; tidak ada Fase 1–5 |
| 2 | APK ≤5 MB: arm64-only vs split vs pengecualian | Lihat D2/D5 | D1 tidak bisa ditutup; rilis tertahan di gate ukuran |
| 3 | Hilt vs factory manual (N7) | Ruling tertulis | Penyimpangan PLAN tanpa ruling |
| 4 | Keystore K1–K6 | Lihat E1 | Tidak ada build rilis yang sah |
| 5 | Kanal update + feedback (H1–H2) | Kanal + alamat + jadwal | Tidak ada distribusi; tidak ada tempat lapor bug; G5 tidak bisa dikerjakan |
| 6 | R8/minify (D4) | Aktif + keep UniFFI/JNA, atau tetap `false` | Mempengaruhi peluang mencapai ≤5 MB |
| 7 | Konfirmasi J5 (tombol unduh) + J10 (rute Moods) | Perbaiki sebelum rilis, atau catat sebagai keterbatasan | Fitur yang terlihat mati di tangan pengguna |

---

## Riwayat dokumen

| Tanggal | Perubahan |
|---|---|
| 2026-12-21 01:40 WIB | Dibuat (worker R2). Basis: RELEASE.md, PLAN.md Task 7, LEDGER.md (HEAD `4126baf`), FINAL-REVIEW-2 (HEAD `1f2c9c8`), BUG-LIST.md, REVISION-LOG.md, GRADLE-GATE-LOG.md, hitungan `@Test` + grep langsung dari tree. Status keseluruhan: **TIDAK SIAP RILIS** — Gradle BLOKIR TOTAL, Kotlin 353 tes 0 dieksekusi, keystore + kanal update belum diputuskan, ukuran APK belum terukur. |
