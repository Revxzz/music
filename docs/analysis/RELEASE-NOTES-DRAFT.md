# Draf Release Notes — MusicToday Rebuild v1.0.0

> **Status dokumen:** DRAF — **BELUM SIAP PUBLIKASI.**
> Ditulis 2026-12-21 01:40 WIB, HEAD `4126baf`, branch `plan/rebuild-2026-12-20`.
> Penulis: worker R4 (Rilis — draft release notes v1.0.0).
>
> **Aturan dokumen ini:** hanya klaim yang bisa dibuktikan dari kode dan
> catatan verifikasi yang masuk ke bagian "Yang ada di v1.0.0". Semua angka
> yang belum terukur ditandai
> **[BELUM TERVERIFIKASI — isi setelah gate Gradle]** dan TIDAK BOLEH
> diisi dengan perkiraan. Jangan publikasikan draf ini sebelum gate di
> §5 selesai.
>
> **Sumber kebenaran:** `LEDGER.md` (status + bukti tes), `docs/PLAN.md`
> (rencana 8 Task), `docs/RELEASE.md` (draf rilis agen #22 + checklist
> gate), `README.md`. Bila ada angka yang berbeda antar dokumen, draf ini
> memakai angka terbaru yang terverifikasi (lihat "Koreksi atas dokumen
> lama" di §6). Angka Rust `115 passed / 0 failed / 18 ignored` dan
> Kotlin `353 @Test di 23 file, 0 dieksekusi` dihitung/dikutip dari
> `LEDGER.md` dan diverifikasi ulang terhadap HEAD `4126baf`
> (`grep -r "@Test" app/src/test/` = 353 baris di 23 file;
> `versionName = "1.0.0"`, `versionCode = 1` di `app/build.gradle.kts`).

---

# BAGIAN A — Catatan rilis yang akan dipublikasikan

*(Salin bagian ini apa adanya saat rilis tiba, setelah semua
`[BELUM TERVERIFIKASI]` terisi dengan angka hasil ukur nyata.)*

---

## MusicToday Rebuild v1.0.0

**Versi:** 1.0.0 (versionCode 1) · **Android:** minSdk 24, targetSdk 35 ·
**Bahasa UI:** Indonesia · **Biaya:** Rp0 — tanpa iklan, tanpa login/akun,
tanpa tracking, tanpa layanan berbayar.

Rebuild ringan dari MusicToday untuk HP RAM 2–3 GB. Inti aplikasi
ditulis ulang di Rust (API client, parsing, cache, antrean) dengan UI
Kotlin + Jetpack Compose yang tipis dan pemutar Media3/ExoPlayer.
Sumber musik utama: API `simple-ytapi` (`https://ytapi.apime.cyou`).

### Yang ada di v1.0.0

**Pencarian & penemuan**

- Cari lagu, artis, album, dan playlist, dengan hasil teratas (topResult)
  dan filter Semua / Lagu / Album / Artis / Playlist.
- Beranda: mixes, pilihan harian, moods, seksi "Jelajahi" (explore) dan
  "Tangga Lagu" (charts).
- Halaman detail artis, album, dan playlist.
- Pencarian di-cache 5 menit per query+filter; beranda di-cache 1 jam —
  navigasi bolak-balik tidak selalu memanggil jaringan.

**Pemutar**

- Media3/ExoPlayer: putar, jeda, lanjut, sebelumnya/berikutnya.
- Shuffle (acak), repeat (Mati / Semua / Satu), antrean lagu.
- Sleep timer.
- Pemutaran latar (background) dengan notifikasi media; lagu tetap jalan
  saat layar terkunci.
- Autoplay: lagu berikut diputar otomatis saat lagu selesai.
- URL audio di-refresh otomatis sebelum kedaluwarsa (kedaluwarsa ~6 jam,
  refresh bila sisa < 60 detik) — tidak memutar URL basi.
- Lirik sinkron (LRC) saat tersedia; bila hanya lirik biasa yang ada,
  lirik biasa ditampilkan tanpa highlight; bila tidak ada lirik,
  tampil "lirik tidak tersedia" — pemutar tetap jalan.

**Library & unduhan offline**

- Library lokal (Room, 7 tabel): favorit, riwayat, playlist buatan,
  antrean, dan unduhan.
- Unduhan offline via `api/download/v3` dengan resume (Range request);
  unduhan yang dibatalkan dibersihkan, status kembali "belum diunduh".
- Kualitas hemat **Opus 71 kbps sebagai default** (~2,65 MB per lagu
  5 menit); MP3 320 kbps sebagai opsi lewat URL hasil resolve server.

**Mode cadangan (bila API utama mati)**

- Bila `ytapi.apime.cyou` gagal (network / 5xx / Cloudflare 403
  berulang), aplikasi otomatis mencoba jalur Innertube langsung
  (Lokal) untuk home dan pencarian, dan menampilkan banner
  **"Mode cadangan — memakai jalur lokal, sebagian fitur mungkin
  terbatas"** di Beranda.
- Bila kedua jalur gagal, aplikasi menampilkan pesan error yang jelas —
  bukan crash dan bukan layar kosong.

**Privasi & biaya**

- Tanpa iklan, tanpa login/akun, tanpa tracking, tanpa Firebase,
  tanpa Ads SDK. Tidak ada data yang dikirim ke pihak ketiga selain
  request musik ke `ytapi.apime.cyou` (dan, saat mode cadangan aktif,
  ke Innertube/YouTube).

### Hasil ukur performa

| Metrik | Target | Hasil ukur v1.0.0 |
|---|---|---|
| Ukuran APK rilis | ≤ 5 MB | **[BELUM TERVERIFIKASI — isi setelah gate Gradle]** (APK belum pernah di-build) |
| Cold start (HP RAM 2–3 GB) | < 2 detik | **[BELUM TERVERIFIKASI — isi setelah gate Gradle]** (butuh APK + perangkat/emulator) |
| RAM resident saat memutar | < 100 MB | **[BELUM TERVERIFIKASI — isi setelah gate Gradle]** (butuh APK + perangkat) |
| Tap lagu → suara keluar (4G) | < 1 detik | **[BELUM TERVERIFIKASI — isi setelah gate Gradle]** (butuh APK + perangkat) |

### Keterbatasan yang diketahui — baca sebelum memasang

1. **Ukuran APK belum terbukti memenuhi target ≤ 5 MB.** Library
   native Rust saja sudah 9.721.384 B mentah (arm64-v8a 5.743.688 B +
   armeabi-v7a 3.977.696 B; 6.181.028 B setelah strip, diukur
   2026-12-21). APK universal kemungkinan besar melebihi 5 MB.
   Keputusan yang masih terbuka: APK per-ABI (split), aktifkan
   R8/minify, atau catat pengecualian yang disetujui Malik.
   Jangan berasumsi v1.0.0 lebih kecil dari APK asli (4,0 MB)
   sebelum ada APK rilis yang diukur.
2. **Audio dari jalur cadangan Lokal tidak bisa diputar.**
   Saat API utama mati, home dan pencarian masih bisa lewat jalur
   Lokal, tetapi audio dari jalur Lokal gagal live
   (`LOGIN_REQUIRED` di `/v1/player` YouTube). Ini keterbatasan yang
   diterima (keputusan Malik, 2026-12-21 00:18 WIB) dan tidak
   diperbaiki di v1.0.0. Artinya: bila API utama mati, Anda bisa
   mencari dan menjelajah, tetapi tidak bisa memutar lagu sampai
   API utama kembali.
3. **Filter pencarian Album / Artis / Playlist belum teruji live.**
   Hanya filter Lagu dan Semua yang terverifikasi terhadap API nyata;
   filter lainnya mengandalkan kontrak API dan bisa berperilaku
   berbeda dari harapan.
4. **Header artis memakai gambar w540** (ukuran terkecil yang tersedia
   di data artis) — bisa terlihat kurang tajam di layar besar.
5. **Baris unduhan di Library hanya menampilkan ID lagu**, bukan
   judul/artis (model unduhan tidak menyimpan judul/artis).
6. **Pencarian yang sedang berjalan tidak dibatalkan** bila Anda
   mengetik query baru — hasil pencarian lama masih bisa muncul
   setelahnya.
7. **Tidak ada pemutaran file lokal** (bukan fitur APK asli).
   Tidak ada equalizer, crossfade, Android Auto, podcast, atau
   login/rekomendasi personal.
8. **Pemasangan pertama = instalasi baru.** Pengguna APK asli harus
   **uninstall dulu** sebelum memasang rebuild v1.0.0, karena APK
   asli ditandatangani dengan kunci self-signed developer lain yang
   tidak kami miliki. Favorit, riwayat, dan unduhan lama ikut terhapus
   saat uninstall. Mulai v1.0.0, semua update berikutnya memakai
   keystore baru yang sama — jadi update v1.0.1 dst. bisa menimpa.
9. **Ini klien YouTube Music tidak resmi.** API proxy milik developer
   (`ytapi.apime.cyou`) bisa berubah atau mati tanpa pemberitahuan.
   Mode cadangan mengurangi risiko itu, tetapi tidak menghilangkannya
   (lihat butir 2: audio cadangan tidak jalan).
10. **Tidak ada nomor versi + changelog di dalam aplikasi, dan belum
    ada tombol "Laporkan masalah".** Bila melapor bug, sertakan
    nomor versi `1.0.0` / code `1` dan model HP Anda secara manual.

### Yang TIDAK dijanjikan v1.0.0

- APK ≤ 5 MB, cold start < 2 detik, atau RAM < 100 MB — ketiganya
  target yang **belum terukur**, bukan hasil yang sudah dicapai.
- Pemutaran saat API utama mati (lihat keterbatasan butir 2).
- Update menimpa instalasi APK asli (lihat keterbatasan butir 8).
- Kanal update otomatis di dalam aplikasi — belum ada; update
  didapat dari kanal distribusi yang diumumkan saat rilis.
- Kualitas audio di atas Opus ~152 kbps (stream) / Opus 71 kbps
  (unduhan default) — itulah yang disediakan API.
- Lirik sinkron untuk semua lagu — hanya bila sumber lirik
  menyediakannya.

### Cara memasang

1. **[BELUM TERVERIFIKASI — isi setelah gate Gradle]** Unduh APK rilis
   dari kanal distribusi (kanal belum diputuskan — lihat §5).
2. Izinkan "instal dari sumber tidak dikenal", lalu pasang.
3. Periksa fingerprint SHA-256 APK cocok dengan yang diumumkan saat
   rilis sebelum memasang:
   `SHA-256: [BELUM TERVERIFIKASI — isi setelah keystore dibuat]`
4. Bila Anda pengguna APK asli: uninstall APK lama dulu (data lokal
   lama ikut terhapus — lihat keterbatasan butir 8).

### Laporkan masalah

**[BELUM TERVERIFIKASI — isi setelah gate Gradle]** Kanal pelaporan
belum diputuskan. Sertakan saat melapor: nomor versi `1.0.0` / code `1`,
model HP, versi Android, dan langkah yang memicu masalah.

---

# BAGIAN B — Catatan untuk tim rilis (TIDAK dipublikasikan)

## 1. Status verifikasi saat draf ini ditulis (HEAD `4126baf`)

| Area | Status | Bukti |
|---|---|---|
| Tes Rust (non-live) | ✅ HIJAU | `cargo test` **115 passed, 0 failed, 18 ignored** (terakhir terverifikasi 2026-12-21 ~00:42 WIB, Fix Pass 4; `cargo clippy --all-targets` 0 warning; `cargo fmt --check` bersih; `cargo build` 0 warning). Commit setelahnya hanya docs + skrip gate + fmt — tidak mengubah kode Rust. |
| Tes Rust live (`-- --ignored`) | ⚠️ 13 passed, 2 failed | Kedua gagal di **audio fallback Lokal** (`live_local_home_search_audio`, `live_fallback_search_and_audio_when_ytapi_dead`; `LOGIN_REQUIRED` di `/v1/player`). Home/search fallback live LOLOS. Keterbatasan diterima (ruling F2, Malik 2026-12-21 00:18 WIB). |
| Tes Kotlin | ⛔ BLOKIR — 0 dieksekusi | **353 `@Test` di 23 file** (dihitung ulang dari HEAD `4126baf`), 0 dieksekusi. Gradle blokir total: approval gate 00:49 WIB gagal ("The first result from the daemon was empty"); diagnosis 01:09 WIB menghasilkan 0 output, exit 124, approval diagnosis timeout — **diagnosis TIDAK boleh diulang tanpa Malik meminta**. Jangan klaim satu pun tes Kotlin lolos. |
| Build APK (debug/rilis) | ⛔ BLOKIR — belum pernah ada | Blocker Gradle yang sama. `scripts/run-gradle-gate.sh` sudah disiapkan (tes Kotlin + build APK debug + ukur APK, log ke `docs/GRADLE-GATE-LOG.md`) — **TIDAK dijalankan**, menunggu approval Gradle. |
| Ukuran APK / cold start / RAM | ⛔ BELUM TERUKUR | Butuh APK + perangkat/emulator RAM 2–3 GB. `scripts/measure-apk.sh` mencatat cold start & RAM sebagai SKIP di VM. |
| Keystore rilis + fingerprint | ⛔ BELUM ADA | Keputusan K1–K6 (`docs/RELEASE.md` §3) menunggu Malik. Keystore baru wajib di luar repo; password TIDAK BOLEH masuk repo/chat/log. |
| Kanal update & pelaporan | ⛔ BELUM DIPUTUSKAN | Menunggu Malik (`docs/RELEASE.md` §2 item 9, §3.5). |
| Nomor versi + changelog di aplikasi | ⛔ BELUM DIKERJAKAN | RATING-ANALYSIS.md §5 #10. |
| Tombol "Laporkan masalah" | ⛔ BELUM DIKERJAKAN | RATING-ANALYSIS.md §5 #10. |

**Keputusan gate (dari `docs/RELEASE.md` §2):** v1.0.0 TIDAK BOLEH
dirilis selama tes Kotlin atau build APK masih BLOKIR, atau ukuran /
cold start / RAM masih BELUM tanpa pengecualian tercatat yang disetujui
Malik. Tes Rust hijau saja tidak cukup.

## 2. Fitur yang benar-benar ada di kode (bukan yang direncanakan)

Daftar ini disusun dari `LEDGER.md` + `docs/PLAN.md` + `README.md`,
dan hanya memuat yang sudah ter-commit di HEAD `4126baf`. Semua item
Kotlin berstatus "kode selesai, tes belum dieksekusi" (Gradle blokir).

- **Task 1 — Kontrak API:** 15/15 endpoint ter-probe, 20 sampel JSON
  valid (`docs/API-CONTRACT.md`, `docs/api-samples/`). Tanpa API key.
  User-Agent browser wajib (Cloudflare menolak `Python-urllib/*`
  dengan 403 error 1010). `lyrics()` wajib `artist` DAN `title`.
  Audio terbaik itag 251 Opus ~152 kbps, expiry ~6 jam.
  Download `download/v3` engine SnapYT, 27 format.
- **Task 2 — Rust core:** client ytapi + model + cache (home TTL 1 jam;
  search TTL 300 detik per query+filter, ruling M7 2026-12-20 22:56 WIB);
  `FileCache` sudah di-wire dari aplikasi (`MusicToday::new_with_cache`,
  F1 tertutup penuh Fix Pass 2 Wave 2). Batas respons JSON 10 MB
  (`body_limit.rs`, Fix Pass 4). Deadline retry total 30 detik
  (home/search) / 20 detik (audio). Validasi skema https di
  `parse_audio`/`parse_download` + `RustDownloadUrlProvider`
  (S-01/S-02/S-05, Fix Pass 3).
- **Task 3 — Playback:** Media3 `PlaybackService` + `PlayerRepository`
  (refresh URL bila expiry < 60 detik, sleep timer, `next()` stop dulu);
  satu mesin playback tunggal (`PlaybackService.getEngine`, Fix Pass 2
  Wave 2 — `ExoPlayer.Builder` tinggal 1, konstruksi
  `PlayerRepository(` tinggal 1); `playbackError: StateFlow<String?>`
  berbahasa Indonesia; `PlaybackService` di HandlerThread
  "playback-session" (tanpa ANR); antrean in-memory + shuffle/repeat
  (`RepeatMode OFF/ALL/ONE`); `playWithStream`/`nextWithStream` +
  `peekNextId()`/`peekPreviousId()` sehingga jalur putar produksi
  memanggil `audio()` 1× (dua jalur masih bisa 2×: `next(id)`/
  `previous(id)` berargumen bila trackMeta miss, dan fallback saat
  prefetch gagal — Fix Pass 4). Autoplay via sinyal `playbackEnded`
  (STATE_ENDED) + pengamat posisi sebagai fallback (Fix Pass 3 —
  timer durasi sudah dihapus). `RustAudioSource` via UniFFI.
- **Task 4 — Library lokal:** Room 7 tabel (`songs`, `downloads`,
  `favorites`, `history`, `playlists`, `playlist_songs`, `queue`) +
  `LibraryRepository` + `DownloadWorker` (OkHttp + Range resume);
  `RustDownloadUrlProvider` (proxyUrl blank → fallback downloadUrl;
  ekstensi file mengikuti sumber URL: proxy → `.opus`,
  download → `.mp3`).
- **Task 5 — UI Compose:** Home, Search (debounce 300 ms, filter
  Semua/Lagu/Album/Artis/Playlist), Artist/Album/Playlist/Moods,
  Player, Lyrics (parser LRC kanonis + `plainLyrics` fallback),
  Library (4 seksi + empty state Indonesia), MiniPlayer, NavGraph
  tanpa placeholder, bottom bar Beranda/Cari/Library. Tap lagu di
  Home/Search/Library/Album/Playlist/Artist mengisi antrean.
  `Player.positionMs` nyata dari ExoPlayer (L2). Penanda "mode
  cadangan" di `HomeScreen` (banner + `HomeViewModel.isFallbackActive`,
  commit `47499a3`).
- **Bridge UniFFI:** `.so` arm64-v8a 5.743.688 B + armeabi-v7a
  3.977.696 B (di-rebuild terakhir Fix Pass 2 Wave 1); binding Kotlin
  3.451 baris (setelah `newWithCache`, Fix Pass 2 Wave 1); `.so` +
  binding sinkron dengan `bridge.rs`. Satu instance `MusicToday`
  bersama untuk seluruh aplikasi (F4/F5, Fix Pass 2 Wave 2); flag
  fallback di-reset tiap request ytapi sukses (`clear_fallback()`).
- **Task 8 — Mode cadangan Lokal:** `LocalClient` Innertube
  (`/youtubei/v1/browse|search` + `/v1/player`, konteks WEB_REMIX/iOS);
  `with_fallback()` untuk home/search/audio; error menyebut kedua
  sumber bila keduanya gagal. Live: home/search LOLOS, audio GAGAL
  (F2 — lihat §1).
- **Task 6 — Anggaran performa:** hanya `scripts/measure-apk.sh`
  (prep). Belum pernah dijalankan terhadap APK nyata. Ukuran `.so`
  sudah diukur (lihat keterbatasan butir 1 di Bagian A).
- **Task 7 — Rilis:** `docs/RELEASE.md` (draf, agen #22) + draf ini.
  Keystore, kanal update, dan changelog aplikasi belum ada.

## 3. Yang TIDAK ada di v1.0.0 (jangan sampai tertulis seolah ada)

- APK (debug maupun rilis) — belum pernah di-build.
- Tes Kotlin yang lolos — 353 tes ditulis, 0 dieksekusi.
- Angka ukuran APK / cold start / RAM — belum terukur.
- Keystore rilis, fingerprint SHA-256, signing config.
- Kanal update, tombol "Laporkan masalah", nomor versi + changelog
  di dalam aplikasi.
- Hilt — PLAN mewajibkan, tetapi tidak dipakai (N7, butuh ruling Malik).
- Pemutaran file lokal, equalizer, crossfade, Android Auto, podcast.
- Audio dari jalur cadangan Lokal (gagal live, F2).
- Filter search Album/Artis/Playlist yang teruji live.
- Keputusan N6 (APK ≤ 5 MB: arm64-only vs split vs pengecualian).

## 4. Checklist pengisian draf setelah gate Gradle

*(Kerjakan berurutan; tiap baris diisi dengan angka hasil ukur nyata,
bukan perkiraan.)*

- [ ] Gate Gradle lolos: `scripts/run-gradle-gate.sh` selesai; log di
      `docs/GRADLE-GATE-LOG.md`. Catat jumlah tes Kotlin lolos/gagal
      (dari 353) di sini dan di `LEDGER.md`.
- [ ] APK debug ter-build; `scripts/measure-apk.sh` dijalankan;
      ukuran APK debug tercatat.
- [ ] APK rilis ter-build dengan keystore baru (K1–K6 diputuskan
      Malik); `apksigner verify` lolos; ukuran APK rilis tercatat;
      keputusan N6 (split/R8/pengecualian) tercatat bila target
      ≤ 5 MB tidak tercapai.
- [ ] Cold start & RAM diukur di perangkat/emulator RAM 2–3 GB
      (`adb dumpsys meminfo`); tap → suara diukur di 4G.
- [ ] Uji alur utama di HP kentang: cari → putar → lirik → favorit →
      unduh; musik tidak mati 30 menit layar terkunci.
- [ ] Fingerprint SHA-256 sertifikat rilis dicatat di `docs/RELEASE.md`
      §3.3 dan di Bagian A draf ini.
- [ ] Kanal distribusi + kanal pelaporan diputuskan; tautan diisi di
      Bagian A ("Cara memasang" dan "Laporkan masalah").
- [ ] Angka-angka di atas dipindahkan ke tabel "Hasil ukur performa"
      Bagian A; semua penanda `[BELUM TERVERIFIKASI]` dihapus
      hanya bila datanya sudah ada.
- [ ] Draf ini + `docs/RELEASE.md` §4 diselaraskan kembali, lalu
      draf dinyatakan FINAL oleh koordinator/Malik.

## 5. Keputusan yang masih menunggu Malik (penghalang rilis)

| # | Keputusan | Dampak bila belum diputuskan |
|---|---|---|
| Gradle | Approval Gradle (tes Kotlin + build APK) | Semua gate Kotlin/APK tertahan; draf ini tidak bisa difinalkan. |
| N6 | APK ≤ 5 MB: arm64-only vs split per ABI vs R8/minify vs pengecualian | Target ukuran hampir pasti gagal untuk APK universal (`.so` saja ~9,7 MB mentah). |
| N7 | Hilt: dipakai atau ruling pengecualian | PLAN mewajibkan Hilt; kode saat ini memakai factory manual. |
| K1–K6 | Keystore: lokasi, pemegang password, alias, kunci baru, cadangan, update menimpa | Tanpa keystore, tidak ada APK rilis bertanda tangan; tanpa cadangan, update masa depan berisiko hilang. |
| Kanal | Kanal distribusi + kanal pelaporan + jadwal update | Tanpa ini, Bagian A "Cara memasang" dan "Laporkan masalah" tidak bisa diisi. |
| F2 | (Sudah diputuskan 2026-12-21 00:18 WIB) ytapi tetap jalur utama; audio Lokal gagal = keterbatasan diterima, tidak diperbaiki | — |

## 6. Koreksi atas dokumen lama (agar draf ini tidak mengulang angka basi)

- `README.md` (status ~00:30 WIB, HEAD `1f2c9c8`) masih menulis
  "`cargo test` 94 passed" dan "252 `@Test` Kotlin" — keduanya sudah
  kedaluwarsa. Angka terbaru yang terverifikasi: **Rust 115/0/18**
  (Fix Pass 4, 2026-12-21 ~00:42 WIB) dan **Kotlin 353 `@Test` di
  23 file, 0 dieksekusi** (dihitung ulang HEAD `4126baf`).
  `README.md` juga masih menulis "FileCache belum di-wire dari bridge
  (`with_cache` tidak dipanggil)" — sudah tidak benar sejak Fix Pass 2
  Wave 2 (`newWithCache` dipakai di `MusicTodayApp.createSharedCore()`).
- `docs/RELEASE.md` §4 butir 2 masih menulis caveat FINAL-REVIEW-2 F4
  ("flag fallback terpecah di 4 instance `YtapiClient`") — sudah tidak
  benar sejak Fix Pass 2 Wave 2 (satu instance bersama + reset flag
  tiap sukses). Draf ini memakai keadaan terbaru.
- `docs/RELEASE.md` §2 item 1 masih menulis angka Rust 94/0/16 —
  sudah digantikan 115/0/18 (lihat §1 di atas).

## Riwayat draf

| Tanggal | Perubahan |
|---|---|
| 2026-12-21 01:40 WIB | Dibuat (worker R4, HEAD `4126baf`). Draf jujur v1.0.0: fitur dari kode, keterbatasan, yang tidak dijanjikan, dan penanda `[BELUM TERVERIFIKASI]` untuk semua data yang menunggu gate Gradle. |
