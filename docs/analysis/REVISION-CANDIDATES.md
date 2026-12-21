# Daftar Revisi Persiapan — Agen Revisi

- **Status gate (2026-12-20):** LEDGER.md baru mencatat Task 1 & 2 complete.
  Task 3/4/5 BELUM complete → agen revisi BELUM menyentuh file kode.
  Dokumen ini hanya persiapan dari review kode yang ada (working tree,
  belum di-commit tim koordinator).
- **Baseline tes Rust (dicek 2026-12-20):** `cargo test` hijau —
  7 parsing + 4 bridge (3 live di-ignore) + 4 cache + 1 live_api di-ignore.
- **Belum ada:** `docs/analysis/BUG-LIST.md` dan `RATING-ANALYSIS.md`
  (agen bug & rating belum menyerahkan). Begitu keduanya ada, putaran revisi
  mengambil 1–3 item dari sana dulu, baru dari daftar ini.
- **Task 5 belum ada:** belum ada file `app/src/main/java/com/musictoday/ui/`
  sama sekali (MainActivity masih stub). Revisi UI hanya bisa jalan setelah
  Task 5 complete.

## Prioritas putaran (setelah gate Task 3/4/5 terbuka)

### Putaran 1 — Repo hygiene + kejelasan error Rust
1. **Tidak ada `.gitignore`.** `git status` menunjukkan `core/target/`
   (artefak build, ratusan file) sebagai untracked. Risiko: ter-commit
   tidak sengaja. Tes: `git status --short` tidak lagi menampilkan
   `core/target/`, `app/build/`, `*.so`, `.gradle/`, `local.properties`.
2. **`YtapiClient::song/audio/lyrics` memakai `unwrap_or(Value::Null)`.**
   Bila API mengembalikan `{"success": true}` tanpa key yang diharapkan,
   error-nya serde "invalid type: null" yang membingungkan — padahal
   `envelope()` di `models.rs` sudah menangani ini dengan pesan
   "missing key". Samakan: pakai `envelope()` di `api.rs`.
   Tes: `parse` respons `{"success": true}` → error menyebut key yang hilang.
3. **`AudioFormat.url` punya default `""`.** Track tanpa format valid
   lolos parsing dengan URL kosong, lalu diteruskan ke ExoPlayer.
   Buat `url` wajib (tanpa default) agar gagal parsing dengan jelas.
   Tes: `audio.json` dengan `best.url` dihapus → parse error, bukan sukses.

### Putaran 2 — Ketahanan jaringan Rust (HP kentang, sinyal jelek)
4. **Tidak ada timeout di reqwest client** (`Client::builder()` tanpa
   `.timeout(...)`). Request yang menggantung memblokir thread selamanya.
   Tambah timeout (usul: 15 detik) di `YtapiClient::with_base`.
   Tes: server lokal (TcpListener std) yang diam → error dalam ~15 detik,
   bukan menggantung.
5. **HTTP 429 tidak ditangani khusus.** Kontrak mencatat rate limit belum
   diketahui; client kini mengembalikan `Error::Http(429)` generik.
   Petakan 429 ke varian error sendiri (dengan `Retry-After` bila ada).
   Tes: server lokal mengembalikan 429 → varian error rate-limit.

### Putaran 3 — PlayerRepository: refresh & validasi
6. **Refresh URL tidak dijaga.** `play()` memanggil `getAudio` dua kali
   bila `expiresInSeconds < 60`, tapi bila respons kedua juga hampir
   kedaluwarsa, URL basi itu tetap dimainkan. Tambah guard: bila hasil
   refresh masih `< 60`, lempar error yang jelas, jangan mainkan URL basi.
   Tes: fake source mengembalikan expiring dua kali → `play` throw dan
   `player.play()` tidak pernah dipanggil.
7. **URL kosong tidak divalidasi.** `setMediaUrl("")` diteruskan ke
   ExoPlayer dan gagal secara opak. Validasi di `play()`: URL kosong/blank
   → `IllegalArgumentException` sebelum menyentuh player.
   Tes: fake source mengembalikan `url = ""` → throw sebelum `setMediaUrl`.

### Putaran 4 — LibraryRepository: transaksi & N+1
8. **`addToPlaylist` / `enqueue` tidak atomik.** Pola `getMaxPosition()+1`
   lalu insert bisa balapan: dua panggilan bersamaan menghitung posisi
   yang sama. Bungkus dalam `db.withTransaction`.
   Tes: dua `enqueue` bersamaan → posisi unik dan berurutan.
9. **`getPlaylists()` N+1 query** (satu query lagu per playlist).
   Ganti dengan satu JOIN di DAO. Tes: hitung query tidak bertambah
   dengan jumlah playlist (atau minimal: hasil sama + satu query).

### Putaran 5 — Cache, service, manifest
10. **FileCache tanpa batas ukuran.** Home/explore/charts/moods di-cache
    tanpa eviction; di HP kentang storage adalah sumber daya langka.
    Tambah batas (usul: 10 MB) + eviction file tertua (mtime).
    Tes: isi cache melebihi batas → file tertua terhapus, yang baru ada.
11. **PlaybackService melempar IllegalStateException bila
    `audioSourceFactory` belum dipasok.** Service sistem bisa start
    sebelum wiring Task 5 jalan → crash saat startup. Default-kan ke
    `RustAudioSource()` bila factory null, jangan throw.
    Tes (Robolectric): service dibuat tanpa factory → repository memakai
    sumber default, tidak crash.
12. **Permission `RECEIVE_BOOT_COMPLETED` tidak terpakai.** Tidak ada
    BootReceiver di kode. Hapus permission (ponytail: hapus yang tak
    dipakai) — kecuali Task 5/7 membutuhkannya, maka catat alasannya.

### Putaran 6+ — Bila masih ada putaran / setelah BUG-LIST & RATING masuk
13. **Bridge hanya mengekspos audio/home/search.** Task 5 butuh
    song/album/artist/playlist/lyrics via bridge. Verifikasi saat gate
    terbuka; bila belum ada, tambah method-nya (lyrics tetap wajib
    artist+title).
14. **DownloadWorker:** `fail()` tidak me-reset `fileSize` (baris menyimpan
    ukuran total lama sementara `downloadedSize=0`). Samakan keduanya.
    Verifikasi juga pembatalan tidak meninggalkan worker berjalan.
15. **PlaybackService `onStop` hanya `pause()`** — seharusnya stop.
    Samakan semantik stop (pause + stop player + lepas sesi bila perlu).
16. **Tidak ada retry sekali untuk error jaringan sementara** di
    `PlayerRepository.play` (API error vs network error tidak dibedakan).
    Tambah satu retry khusus network error dengan backoff singkat.

## Yang SUDAH bagus (tidak perlu direvisi)
- Model serde toleran (default + unknown fields diabaikan) — API berubah
  sedikit tidak langsung merusak parsing.
- `AudioSource`/`Player`/`SleepTimerScheduler` diabstraksi — Kotlin bisa
  diuji tanpa Android (tes PlayerRepository sudah memakai fake).
- DownloadWorker: resume Range 206/200, sanitasi ID untuk path, hapus file
  parsial saat gagal/batal, progres dilaporkan tiap ~1 MB.
- Room: `insertIfAbsent` menjaga cache stream/download tidak tertimpa REPLACE.
- Manifest: `allowBackup=false`, `usesCleartextTraffic=false`,
  `foregroundServiceType="mediaPlayback"`, service `exported=false`.
- Bridge: error Rust dipetakan ke `BridgeError` yang bisa dibaca Kotlin;
  audio tidak pernah di-cache.

## Catatan untuk putaran (aturan main)
- Tiap putaran: tes gagal dulu → perbaikan minimal → seluruh suite hijau
  (`cargo test` + tes Kotlin bila toolchain tersedia) → commit → catat di
  `docs/analysis/REVISION-LOG.md`.
- Jangan ubah kontrak API tanpa ruling di LEDGER.md. Jangan commit
  keystore/password/token.
