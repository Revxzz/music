# Rilis — MusicToday Rebuild

- **Tanggal dokumen:** 20 Desember 2026
- **Pemilik:** Release Engineer (agen #22, Task 7)
- **Status dokumen:** DRAF RILIS — **BELUM SIAP RILIS**. Dua gate masih BLOKIR (Gradle).
- **Aturan tim yang berlaku untuk dokumen ini:** tidak ada keystore dibuat di sini,
  tidak ada password ditulis di file mana pun, tidak ada commit oleh agen ini,
  dan tidak ada edit terhadap `app/build.gradle.kts` (file panas, sedang diubah
  agen revisi putaran 2). Perubahan versi di bawah ini ditulis sebagai instruksi
  untuk koordinator, bukan edit.

---

## 1. Versioning

### 1.1 Versi saat ini (dibaca dari `app/build.gradle.kts`, 2026-12-20)

| Field | Nilai |
|---|---|
| `applicationId` | `com.musictoday` |
| `versionName` | `1.0.0` |
| `versionCode` | `1` |
| `minSdk` | `24` |
| `targetSdk` | `35` |
| `compileSdk` | `35` |
| `namespace` | `com.musictoday` |

Catatan: `versionName` `1.0.0` / `versionCode` 1 sama dengan APK asli
(MusicToday v1.0.0, sideload, sertifikat self-signed). `applicationId`
`com.musictoday` sama dengan APK asli — **ini sengaja**, agar APK rebuild
bisa dipasang menimpa instalasi APK asli (lihat keputusan terbuka §3.3:
keputusan ini baru sah bila keystore rilis sama dengan keystore yang dipakai
untuk menandatangani APK pengganti; APK asli memakai kunci self-signed
developer lain, jadi update menimpa instalasi asli hampir pasti TIDAK
mungkin tanpa uninstall dulu — lihat §3.4).

### 1.2 Skema yang diusulkan

**SemVer 3 komponen untuk `versionName`, integer menaik untuk `versionCode`.**

| Jenis perubahan | `versionName` | `versionCode` | Contoh |
|---|---|---|---|
| Rilis pertama (v1.0.0) | `1.0.0` | `1` | Rilis ini |
| Perbaikan bug / perbaikan kecil (patch) | naik PATCH | +1 | `1.0.1` / code `2` |
| Fitur baru yang kompatibel (minor) | naik MINOR, PATCH → 0 | +1 | `1.1.0` / code `3` |
| Perubahan besar / breaking (major) | naik MAJOR, MINOR & PATCH → 0 | +1 | `2.0.0` / code `4` |

Aturan keras:

1. **`versionCode` TIDAK PERNAH turun dan TIDAK PERNAH dipakai ulang.**
   Android menolak update bila `versionCode` APK baru ≤ yang terpasang.
   Setiap APK yang dibagikan ke pengguna — termasuk APK uji internal yang
   disebar ke tester — mendapat `versionCode` baru.
2. **`versionName` hanya label yang dibaca manusia** (ditampilkan di dalam
   aplikasi, lihat RATING-ANALYSIS.md prioritas #10: nomor versi + changelog
   di dalam aplikasi). Yang menentukan update adalah `versionCode`.
3. **Satu rilis = satu pasangan (versionName, versionCode).** Jangan pernah
   membangun dua APK berbeda dengan `versionCode` yang sama.
4. **Rilis darurat (hotfix)** tetap naik PATCH +1 code — tidak ada jalur
   pintas "build ulang code yang sama".
5. Setiap kenaikan versi dicatat di **changelog di dalam aplikasi** dan di
   §4 dokumen ini (release notes), dengan tanggal dan ringkasan perubahan.

### 1.3 Yang harus diubah di `app/build.gradle.kts` (INSTRUKSI, bukan edit)

> ⚠️ Dokumen ini TIDAK mengubah file tersebut. Koordinator / agen revisi
> yang memegang file panas yang menjalankannya, setelah revisi putaran 2
> selesai.

Untuk rilis v1.0.0 ini, **tidak ada perubahan nilai** — `versionName`
sudah `1.0.0` dan `versionCode` sudah `1`. Yang wajib diperiksa sebelum
build rilis (koordinator, checklist):

1. Di blok `defaultConfig` pastikan:
   - `versionCode = 1`
   - `versionName = "1.0.0"`
   - `applicationId = "com.musictoday"` (jangan diubah — lihat §1.1)
   - `minSdk = 24`, `targetSdk = 35` (sesuai PLAN.md)
2. Di blok `buildTypes.release`:
   - `isMinifyEnabled = false` saat ini. **Keputusan terbuka untuk
     koordinator/Malik:** mengaktifkan R8/minify bisa mengecilkan APK
     menuju target ≤5 MB (lihat §2, item ukuran APK), tetapi berisiko
     merusak binding UniFFI/JNA bila aturan keep tidak lengkap. Bila
     diaktifkan, wajib ada aturan keep untuk `uniffi.musictoday_core`
     dan JNA, lalu APK diuji ulang penuh (cari → putar → lirik → favorit
     → unduh). Sampai keputusan itu diambil, rilis v1.0.0 memakai
     `isMinifyEnabled = false` apa adanya.
3. **Signing config rilis TIDAK ditulis di `build.gradle.kts`** dan TIDAK
   di-commit. Konfigurasi signing dilakukan saat build lewat properti
   lokal / variabel lingkungan di mesin build (lihat §3), bukan lewat
   file yang masuk repo.
4. Untuk rilis berikutnya (v1.0.1 dst.), ubah HANYA dua baris ini di
   `defaultConfig`, mengikuti skema §1.2:
   ```kotlin
   versionCode = 2        // +1 dari rilis sebelumnya, tidak pernah turun
   versionName = "1.0.1"  // naik PATCH untuk perbaikan bug
   ```
   Lalu catat pasangan baru di §1.1 dokumen ini dan di changelog aplikasi.

---

## 2. Checklist rilis v1.0.0

Status: **SIAP** = terbukti dengan perintah/artefak; **BLOKIR** = tidak bisa
dijalankan karena blocker Gradle (approval user belum dijawab, timeout 3x);
**BELUM** = menunggu artefak/perangkat yang belum ada.

| # | Item | Status | Bukti / catatan |
|---|---|---|---|
| 1 | Tes Rust hijau | **SIAP (non-live); live 2 gagal — lihat catatan** | `cargo test` penuh: **115 passed, 0 failed, 18 ignored** (api_parsing 26, bridge 14 + 6 ignored, bridge_cache 2 + 1 ignored, cache 6, edge_cases 18, fallback_flag 2, local_fallback 5 + 4 ignored, operation_deadline 4, regression_r2 14, response_size_limit 6, retry 4, search_cache 5 + 1 ignored, security_url_validation 5, success_flag 4; live_api/live_filters 0 + 2/4 ignored — live only). Diukur ulang 2026-12-21 ~01:55 WIB, HEAD `4126baf`. Live `-- --ignored` terakhir diukur di HEAD `1f2c9c8`: **13 passed, 2 failed** — kedua gagal di audio fallback Lokal (`live_local_home_search_audio`, `live_fallback_search_and_audio_when_ytapi_dead`; `LOGIN_REQUIRED` di `/v1/player`, lihat `docs/analysis/FINAL-REVIEW-2.md` F2); home/search fallback live LOLOS. **Live BELUM diukur ulang di HEAD ini** — angka live di atas adalah pengukuran terakhir di `1f2c9c8`, bukan di `4126baf`. |
| 2 | Tes Kotlin (unit) | **BLOKIR** | 353 `@Test` di 23 file ditulis, 0 dieksekusi: PlayerRepositoryTest 48 (Task 3), LibraryTest 10 (Task 4), 156 tes ViewModel (Player 53, Home 22, Lyrics 18, Artist 14, Search 14, Moods 12, Album 8, Playlist 8, Library 7), ParseLrcTest 25, LrcParserTest 21, EntityTest 20, dst. Dihitung ulang 2026-12-21 ~01:55 WIB, HEAD `4126baf`. Perintah yang menunggu approval: `cd ~/workspace/musictoday-rebuild && JAVA_HOME=~/jdk17 ~/gradle-8.9/bin/gradle --no-daemon :app:testDebugUnitTest` (dengan GRADLE_OPTS proxy + truststore). Gradle memicu approval yang timeout 3x; daemon tidak bisa connect. **JANGAN klaim tes lolos sebelum approval diberikan dan perintah dijalankan ulang.** |
| 3 | Build APK (debug maupun rilis) | **BLOKIR** | Belum ada APK yang pernah di-build di repo ini — blocker Gradle yang sama seperti item 2. `scripts/measure-apk.sh` sudah ditulis (Task 6) tapi belum pernah dijalankan terhadap APK nyata. |
| 4 | Ukuran APK ≤5 MB | **BELUM** | Butuh APK rilis (item 3). Target diperketat dari ≤10 MB menjadi ≤5 MB (RATING-ANALYSIS.md §5 #3; APK asli 4,0 MB). Risiko nyata: `.so` Rust saat ini arm64-v8a 5.760.176 B + armeabi-v7a 3.995.888 B — total .so saja 9.756.064 B mentah (6.203.308 B setelah strip; diukur ulang 2026-12-21 ~01:55 WIB, HEAD `4126baf`, `docs/PERF-BUDGET.md` §2.1). Kemungkinan besar APK universal melebihi 5 MB; opsi yang harus diputuskan koordinator/Malik bila terbukti: (a) APK per-ABI (split), (b) aktifkan R8/minify (lihat §1.3 poin 2), (c) catat pengecualian di Task 6 sesuai ruling LEDGER ("bila Rust core + Media3 tidak muat ≤5 MB, Task 6 mencatat pengecualian"). **Gate rilis: gagal target = tidak rilis, kecuali pengecualian dicatat dan disetujui Malik.** |
| 5 | Cold start <2 detik (HP RAM 2–3 GB) | **BELUM** | Butuh APK + perangkat/emulator RAM 2–3 GB. `scripts/measure-apk.sh` mencatat cold start & RAM sebagai SKIP di VM ini (tidak bisa diukur tanpa perangkat). |
| 6 | RAM resident <100 MB saat memutar | **BELUM** | Sama seperti item 5 — butuh APK + perangkat (`adb dumpsys meminfo`). Target diperketat dari <150 MB (RATING-ANALYSIS.md §5 #3). |
| 7 | Uji alur utama di HP kentang (cari → putar → lirik → favorit → unduh) | **BELUM** | Butuh APK rilis bertanda tangan + perangkat. Termasuk skenario RATING-ANALYSIS.md §5 #1: musik tidak mati 30 menit layar terkunci, dan tap → suara <1 detik (4G). |
| 8 | Release notes v1.0.0 | **SIAP (draf)** | Draf di §4 dokumen ini. Finalisasi setelah item 2–7 selesai (angka pengukuran nyata masuk ke catatan rilis; draf saat ini jujur menyatakan yang belum terukur). |
| 9 | Kanal update | **BELUM** | Belum ada keputusan (lihat §3.5). APK asli tidak punya kanal update/feedback — ini peluang pembeda (RATING-ANALYSIS.md §5 #10), tapi kanal, alamat, dan jadwal update harus diputuskan Malik sebelum rilis. |
| 10 | Keystore rilis + fingerprint SHA-256 | **BELUM** | Belum ada keystore. Keputusan terbuka di §3 — **wajib diputuskan Malik sebelum build rilis**. |
| 11 | Verifikasi signature APK rilis | **BELUM** | Butuh APK rilis + keystore (item 10). Perintah: `apksigner verify` + cek fingerprint cocok dengan §3. |
| 12 | Nomor versi + changelog di dalam aplikasi | **BELUM** | RATING-ANALYSIS.md §5 #10. Belum dikerjakan (bagian dari revisi UI / Task 5 lanjutan). Tanpa ini pengguna tidak bisa melapor bug dengan info versi. |
| 13 | Tombol "Laporkan masalah" di dalam aplikasi | **BELUM** | RATING-ANALYSIS.md §5 #10. Belum dikerjakan; alamat tujuan bagian dari keputusan kanal (§3.5). |

**Keputusan gate:** v1.0.0 TIDAK BOLEH dirilis selama item 2 atau 3 masih
BLOKIR, atau item 4–7 masih BELUM tanpa pengecualian tercatat yang disetujui
Malik. Tes Rust hijau (item 1) saja tidak cukup — itu hanya separuh produk.

---

## 3. Keystore — keputusan yang DIBUTUHKAN Malik

> ⚠️ **Tidak ada keystore dibuat oleh dokumen ini dan tidak ada keystore
> dibuat oleh agen ini.** Bagian ini adalah daftar keputusan terbuka.
> Keystore rilis yang hilang = semua pengguna harus uninstall + instal
> ulang di update berikutnya. Keystore yang bocor = orang lain bisa
> menandatangani APK palsu atas nama aplikasi ini. Keduanya tidak bisa
> diperbaiki sesudahnya.

### 3.1 Keputusan terbuka (menunggu jawaban Malik)

| # | Keputusan | Pilihan | Rekomendasi |
|---|---|---|---|
| K1 | **Di mana keystore disimpan?** | (a) Di laptop/PC Malik sendiri, di luar repo dan di luar VPS; (b) di penyimpanan terenkripsi milik Malik (mis. password manager / vault); (c) di mesin build khusus | **(a) + (b):** file keystore di perangkat Malik, salinan cadangan terenkripsi di vault milik Malik. **Bukan di repo, bukan di VPS, bukan di Google Drive bersama.** |
| K2 | **Siapa memegang password keystore?** | (a) Hanya Malik; (b) Malik + satu orang kepercayaan; (c) disimpan di password manager | **(a):** hanya Malik. Release engineer / koordinator TIDAK PERLU tahu password — build rilis dilakukan di hadapan Malik atau dengan password dimasukkan Malik sendiri saat build. |
| K3 | **Siapa memegang alias & masa berlaku kunci?** | Alias key + validity (disarankan 25+ tahun, standar Android) dicatat bersama keystore | Dicatat Malik bersama file keystore, di tempat yang sama amannya dengan password. |
| K4 | **Apakah keystore baru atau kunci lama?** | WAJIB kunci baru (PLAN.md Task 7 Step 1: "bukan kunci debug APK asli") | Kunci baru. Kunci debug APK asli tidak kita miliki dan tidak boleh dipakai. |
| K5 | **Bagaimana cadangan (backup) keystore?** | Salinan di media kedua milik Malik (mis. USB / vault kedua) | Wajib ada SEBELUM rilis pertama. Tanpa cadangan, kehilangan perangkat = kehilangan kemampuan update selamanya. |
| K6 | **Apakah update menimpa APK asli mungkin?** | Hampir pasti TIDAK (lihat §3.4) | Rilis v1.0.0 diperlakukan sebagai **instalasi baru** (pengguna APK asli harus uninstall dulu). Jangan janjikan update menimpa. |

### 3.2 Aturan yang TIDAK bisa dinegosiasikan

1. **Password keystore TIDAK BOLEH masuk repo, chat, log, screenshot,
   atau file manapun di workspace ini.** Bila password pernah tertulis di
   salah satu tempat itu, password dianggap bocor dan keystore harus
   diganti sebelum rilis.
2. **File keystore (`.jks` / `.keystore`) TIDAK BOLEH masuk repo** —
   tidak di-commit, tidak di-upload ke mana pun, tidak dilampirkan di
   chat. Periksa `.gitignore` sebelum commit apa pun yang menyentuh
   direktori build.
3. **Signing config TIDAK ditulis di `build.gradle.kts`** (lihat §1.3
   poin 3). Password hanya lewat properti lokal / variabel lingkungan
   saat build, di mesin yang dipegang pemegang kunci.
4. **Fingerprint SHA-256 sertifikat rilis dicatat di dokumen ini
   (di bawah) SETELAH keystore dibuat** — fingerprint itu yang dipakai
   pengguna/koordinator memverifikasi APK (`apksigner verify`). Sampai
   keystore ada, bagian ini kosong dan build rilis tidak bisa dimulai.

### 3.3 Fingerprint sertifikat rilis

```
SHA-256: (BELUM ADA — keystore belum dibuat, menunggu keputusan K1–K5)
SHA-1:   (BELUM ADA)
Alias:   (BELUM ADA)
Masa berlaku: (BELUM ADA)
```

### 3.4 Catatan tentang update menimpa APK asli

`applicationId` rebuild (`com.musictoday`) sama dengan APK asli, tetapi
itu saja TIDAK cukup untuk update menimpa: Android mensyaratkan APK baru
ditandatangani **dengan kunci yang sama** dengan APK terpasang. APK asli
v1.0.0 memakai sertifikat self-signed milik developer aslinya, yang
tidak kita miliki. Maka:

- Pengguna yang sudah memasang APK asli **harus uninstall dulu** sebelum
  memasang rebuild v1.0.0 (data lokal — favorit, riwayat, unduhan —
  ikut terhapus saat uninstall; ini harus ditulis jujur di release notes,
  lihat §4).
- Sejak v1.0.0 rebuild dirilis dengan keystore baru, SEMUA update
  berikutnya (v1.0.1 dst.) HARUS memakai keystore yang sama — inilah
  alasan K1–K5 tidak bisa ditunda.

---

## 4. Release notes draf — v1.0.0

> Draf. Angka performa di bawah ini masih KOSONG karena belum terukur
> (item 4–7 di §2). Jangan publikasikan draf ini sebelum angka nyata
> terisi dan item BLOKIR selesai.

### MusicToday Rebuild v1.0.0 — catatan rilis (draf)

**Yang baru / yang dibawa dari APK asli:**

- Cari lagu, artis, album, dan playlist, dengan hasil teratas (topResult)
  dan filter Semua / Lagu / Album / Artis / Playlist.
- Beranda: mixes, pilihan harian, moods (Chill / Commute / Energize),
  charts, dan explore.
- Halaman artis, album, dan playlist lengkap.
- Pemutar Media3: shuffle, repeat, antrean, sleep timer, dan pemutaran
  latar (background) dengan notifikasi media.
- Lirik sinkron (LRC) saat tersedia; bila tidak ada, tampil "lirik tidak
  tersedia" — pemutar tetap jalan.
- Library lokal (Room, 7 tabel): favorit, riwayat, playlist buatan,
  antrean, dan unduhan offline.
- Unduhan offline via `api/download/v3` dengan resume (Range request);
  kualitas hemat **Opus 71 kbps sebagai default** (~2,65 MB per lagu
  5 menit), MP3 320 kbps sebagai opsi.
- Tanpa iklan, tanpa login/akun, tanpa tracking — sama seperti APK asli.
- **Baru di rebuild:** inti Rust (API client, model, cache) — parsing dan
  cache lebih cepat dan hemat RAM; cache home/search (TTL 1 jam, search
  TTL 300 detik per query+filter sesuai ruling M7 terbaru); refresh URL
  audio otomatis sebelum kedaluwarsa (expiry ~6 jam, refresh bila <60 detik).
- **Baru di rebuild:** mode cadangan Lokal (Task 8) — bila API utama
  `ytapi.apime.cyou` mati, aplikasi otomatis mencoba jalur Innertube
  langsung (home / search / audio) dan menampilkan penanda "mode cadangan"
  bila fallback aktif. Bila kedua jalur gagal, aplikasi menampilkan error
  yang jelas, bukan crash atau layar kosong.

**Target performa (akan diisi angka hasil ukur sebelum rilis):**

| Metrik | Target | Hasil ukur v1.0.0 |
|---|---|---|
| Ukuran APK | ≤5 MB | (belum diukur — APK belum di-build) |
| Cold start (HP RAM 2–3 GB) | <2 detik | (belum diukur — butuh perangkat) |
| RAM saat memutar | <100 MB | (belum diukur — butuh perangkat) |
| Tap → suara keluar (4G) | <1 detik | (belum diukur) |

**Keterbatasan yang diketahui (jujur — dibaca sebelum memasang):**

1. **Tes Kotlin belum pernah dieksekusi.** 353 tes unit ditulis
   (PlayerRepositoryTest 48, LibraryTest 10, 156 tes ViewModel, dst.)
   tetapi Gradle di lingkungan build memicu approval yang timeout 3x,
   sehingga belum ada satu pun yang berjalan. Kode Kotlin sudah direview
   dan kode Rust-nya hijau (115 tes lolos; 2 tes live audio fallback gagal
   — lihat §2 item 1), tetapi **kualitas lapisan Kotlin belum terbukti
   oleh tes otomatis**.
2. **Penanda UI "mode cadangan" SUDAH ADA** (sejak commit `47499a3`):
   banner "Mode cadangan — memakai jalur lokal, sebagian fitur mungkin
   terbatas" di `HomeScreen` saat fallback aktif (`fallbackActive()` via
   UniFFI → `HomeViewModel.isFallbackActive`). Caveat: FINAL-REVIEW-2 F4
   — flag fallback terpecah di 4 instance `YtapiClient`, banner hanya
   mencerminkan satu instance.
3. **Pencarian filter Album/Artis/Playlist belum ter-probe live.**
   Hanya filter Lagu dan Semua yang terverifikasi terhadap sampel API
   nyata; sisanya mengandalkan kontrak API.
4. **Header artis memakai gambar w540** (ukuran terkecil yang tersedia di
   data artis) — bisa terlihat kurang tajam di layar besar.
5. **Pemutaran file lokal belum ada** (bukan fitur APK asli; kompetitor
   seperti RiMusic/InnerTune punya). Tidak ada equalizer, crossfade,
   Android Auto, podcast, atau login/rekomendasi personal.
6. **Pemasangan pertama = instalasi baru.** Pengguna APK asli harus
   uninstall dulu (lihat §3.4); favorit, riwayat, dan unduhan lama ikut
   terhapus.
7. **Ini klien YouTube Music tidak resmi.** API proxy milik developer
   bisa berubah atau mati tanpa pemberitahuan; mode cadangan Lokal
   mengurangi risiko itu tetapi tidak menghilangkannya.

**Cara memasang:** unduh APK rilis dari kanal update (lihat §3.5 — kanal
belum diputuskan), izinkan "instal dari sumber tidak dikenal", pasang.
Periksa fingerprint SHA-256 APK cocok dengan §3.3 sebelum memasang.

**Laporkan masalah:** (kanal belum diputuskan — lihat §3.5; sertakan nomor
versi `1.0.0` / code `1` dan model HP saat melapor).

---

## 5. Rencana fallback bila API berubah

Sumber: Task 8 (PLAN.md) + LEDGER.md (Task 8 selesai, ter-commit `3eb15f0`)
+ RATING-ANALYSIS.md §5 #5 ("jalur cadangan saat proxy mati").

### 5.1 Yang sudah ada (Task 8, teruji di Rust)

- `core/src/local.rs`: `LocalClient` Innertube langsung (konteks WEB_REMIX /
  iOS, endpoint `/youtubei/v1/browse|search` + `/v1/player`), mengikuti pola
  `LocalScraper` hasil decode APK asli.
- `YtapiClient::with_fallback()` / `with_local_client()` /
  `fallback_active()` di `core/src/api.rs`: bila request ytapi gagal
  dengan error yang layak difallback (network / 5xx / Cloudflare 403
  berulang), otomatis coba jalur Lokal untuk **home, search, dan audio**
  (bukan seluruh API — album/artist/playlist/moods/download tetap lewat
  ytapi).
- Bila kedua jalur gagal, error menyebut kedua sumber — aplikasi
  menampilkan pesan jelas, bukan crash.
- Tes: `core/tests/local_fallback.rs` + fixture respons Innertube asli
  (`innertube-{browse,search,player}.json`, direkam 2026-12-20).
  Verifikasi ulang 2026-12-21 ~01:55 WIB (HEAD `4126baf`): `cargo test` penuh
  115 passed / 0 failed / 18 ignored; live 13 passed / 2 failed —
  home/search dari Lokal saat ytapi mati LOLOS live; audio dari Lokal
  GAGAL live (`LOGIN_REQUIRED` di `/v1/player`, FINAL-REVIEW-2 F2) —
  angka live terakhir diukur di HEAD `1f2c9c8`, belum diukur ulang di HEAD ini.

### 5.2 Sisa pekerjaan fallback (belum selesai)

1. **Expose `fallback_active` ke UI** — SELESAI (commit `47499a3`):
   `fallbackActive()` diekspos via UniFFI + banner "mode cadangan" di
   `HomeScreen`. Tes Kotlin-nya (`HomeViewModelTest`, 22 `@Test`) ditulis,
   0 dieksekusi — terblokir Gradle.
2. **Commit kode Task 8** — SELESAI: ter-commit `3eb15f0` (koordinator).
3. **Uji manual skenario mati** — matikan ytapi (base URL palsu) →
   aplikasi tetap bisa cari dan putar (Task 8 Step 5). Teruji di level
   Rust untuk home/search (live lolos); audio gagal live (F2); belum
   teruji ujung-ke-ujung di aplikasi.

### 5.3 Bila API berubah (playbook)

| Skenario | Respons |
|---|---|
| ytapi mati sementara (5xx / timeout / Cloudflare 403) | Fallback Lokal aktif otomatis untuk home/search/audio; pengguna melihat penanda "mode cadangan"; fitur lain (album/artist/playlist/lirik/unduhan) menampilkan pesan "coba lagi nanti", bukan crash. |
| ytapi mengubah bentuk respons (field hilang/berubah) | Tes parsing Rust (`core/tests/api_parsing.rs`) akan gagal lebih dulu di CI/lokal — perbaiki model di `core/src/models.rs` + tambah sampel JSON baru di `docs/api-samples/`, lalu rilis patch (naik PATCH +1 code, §1.2). |
| ytapi mati permanen / domain berpindah | Rilis darurat: jadikan jalur Lokal sebagai sumber utama sementara (perubahan `base URL` + prioritas sumber di `core/src/api.rs`), atau ganti base URL bila developer memberi domain baru. Jangan hardcode URL sumber musik lain sebagai pengganti tanpa keputusan Malik. |
| Innertube (jalur Lokal) juga berubah/diblokir | Kedua jalur mati → aplikasi menampilkan pesan jelas + panduan ("periksa koneksi / coba lagi nanti"). Tidak ada jalur ketiga yang direncanakan; keputusan lanjut (mis. sumber baru) ada di tangan Malik. |
| Stream URL kedaluwarsa lebih cepat | `PlayerRepository` sudah refresh bila expiry <60 detik (Task 3); bila pola expiry berubah, sesuaikan ambang refresh + tambah tes. |

### 5.4 Prinsip yang tidak berubah

- **Satu sumber utama:** `https://ytapi.apime.cyou`. Jangan hardcode URL
  lain sebagai sumber musik utama (PLAN.md Global Constraints).
- **Pengguna selalu diberi tahu:** mode cadangan ditandai di UI; error
  ditampilkan jelas; tidak ada layar kosong dan tidak ada crash diam-diam.
- **Perbaikan bug kritis ≤7 hari, diumumkan di changelog**
  (RATING-ANALYSIS.md §6) — ini janji pemeliharaan yang membedakan
  rebuild dari APK asli dan dari proyek mati seperti ViMusic.
- **Laporan ini (RATING-ANALYSIS.md) perlu diulang tiap rilis besar**
  karena kompetitor bergerak cepat (SimpMusic +1.400 stars/30 hari,
  Des 2026).

---

## Riwayat dokumen

| Tanggal | Perubahan |
|---|---|
| 2026-12-20 | Dibuat (agen #22, Task 7). Status: draf rilis — 2 item BLOKIR (tes Kotlin, build APK), 6 item BELUM (ukuran, cold start, RAM, uji HP, kanal update, keystore). |
| 2026-12-21 | Refresh angka (Fix Pass 2 / F6, HEAD `1f2c9c8`): `cargo test` 94 passed / 0 failed / 16 ignored, live 13 passed / 2 failed (audio fallback, F2); `.so` arm64 5.743.688 B / armv7 3.977.696 B; Task 8 ter-commit `3eb15f0`; penanda UI "mode cadangan" SUDAH ADA; 252 `@Test` Kotlin ditulis, 0 dieksekusi. Item 1 diubah jadi "SIAP (non-live); live 2 gagal". |
| 2026-12-21 ~01:55 WIB | Sinkronisasi D2 ke HEAD `4126baf`: `cargo test` 115 passed / 0 failed / 18 ignored (dijalankan ulang, per-suite terverifikasi); live 13 passed / 2 failed MASIH angka terakhir dari HEAD `1f2c9c8`, belum diukur ulang di HEAD ini; `.so` arm64 5.760.176 B / armv7 3.995.888 B (total mentah 9.756.064 B, strip 6.203.308 B); 353 `@Test` Kotlin di 23 file, 0 dieksekusi (PlayerRepositoryTest 48, ViewModel 156, HomeViewModelTest 22). K1–K6, N6, N7 masih terbuka (LEDGER); tidak ada keystore di repo; `isMinifyEnabled = false`, tanpa `[profile.release]` — semua masih sesuai klaim lama. |
