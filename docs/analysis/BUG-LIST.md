# Daftar Bug — Audit Rebuild MusicToday

- **Tanggal audit:** 2026-12-20
- **Auditor:** agen CEK BUG (read-only terhadap kode; tidak ada file kode yang diubah, tidak ada commit)
- **Repo/branch:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **Acuan:** `docs/PLAN.md`, `docs/API-CONTRACT.md`, `LEDGER.md`
- **Ringkasan:** 3 Critical, 10 Important, 15 Minor. Semua bug di bawah ini dibuktikan
  dari kode dan/atau output perintah yang dijalankan saat audit — tidak ada yang dikarang.

## Hasil tes yang dijalankan saat audit

| Perintah | Hasil |
|---|---|
| `cargo test --manifest-path core/Cargo.toml` | exit 0 — 7 parsing + 4 cache + 4 bridge (offline) lolos, 4 ignored |
| `cargo test --test live_api -- --ignored` | exit 0 — 1 passed (3,38 dtk, API asli) |
| `cargo test --test bridge -- --ignored` | exit 0 — 3 passed (1,47 dtk, API asli) |
| `cargo build` (setelah `touch core/src/lib.rs`) | 0 warning |
| Tes Kotlin (`PlayerRepositoryTest`, `LibraryTest`) | **TIDAK BISA dijalankan** — tidak ada `gradlew` di repo, `which gradle` kosong (lihat I7) |
| `nm -D core/target/aarch64-linux-android/release/libmusictoday_core.so` | `.so` ARM64 ada (dibangun 14:54:34), berisi simbol `UNIFFI_META_MUSICTODAY_CORE_*` |

---

## Critical

### C1 — Binding Kotlin UniFFI belum digenerate; `RustAudioSource` tidak akan compile

- **Lokasi:** `app/src/main/java/com/musictoday/rust/RustAudioSource.kt:5`
- **Bukti:**
  - `RustAudioSource.kt:5`: `import uniffi.musictoday_core.MusicToday`
  - Pencarian di seluruh repo (di luar `core/target/`): tidak ada file binding
    `uniffi/musictoday_core` manapun; folder `app/src/main/java/com/musictoday/rust/`
    hanya berisi `RustAudioSource.kt`. Folder `app/src/main/jniLibs/` tidak ada.
  - Catatan positif yang diverifikasi: `.so` Android (aarch64, release) **sudah ada**
    (`core/target/aarch64-linux-android/release/libmusictoday_core.so`, 5.382.168 byte,
    dibangun 14:54:34) dan `nm -D` menunjukkan simbol `UNIFFI_META_MUSICTODAY_CORE_*`
    — jadi yang hilang hanya langkah generate binding + packaging, bukan build Rust-nya.
- **Dampak:** aplikasi tidak bisa di-compile; seluruh jalur playback via Rust mati.
- **Perbaikan:** jalankan `core/bindgen` (`cargo run --manifest-path core/bindgen/Cargo.toml --
  generate --library core/target/aarch64-linux-android/release/libmusictoday_core.so
  --language kotlin --out-dir app/src/main/java/com/musictoday/rust`), lalu salin
  `.so` per ABI ke `app/src/main/jniLibs/<abi>/`, dan verifikasi dengan build Gradle.

### C2 — Ikon launcher `@mipmap/ic_launcher` tidak ada; build AAPT akan gagal

- **Lokasi:** `app/src/main/AndroidManifest.xml:13`
  (`android:icon="@mipmap/ic_launcher"`)
- **Bukti:** `find app/src/main/res -type d` hanya mengembalikan `app/src/main/res` dan
  `app/src/main/res/values` — tidak ada folder `mipmap-*` sama sekali. Resource
  lain yang dirujuk manifest ada (`@string/app_name` di `strings.xml`,
  `@style/Theme.MusicToday` di `themes.xml`).
- **Dampak:** build Android gagal di tahap resource linking.
- **Perbaikan:** tambahkan ikon launcher (mipmap-mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi)
  atau ganti `android:icon` ke drawable yang ada.

### C3 — `PlaybackService.audioSourceFactory` tidak pernah di-assign; setiap play pasti crash

- **Lokasi:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:37-43,67`
- **Bukti:**
  - `grep -rn "audioSourceFactory" app/ core/` hanya menemukan deklarasi
    (`:67`, `var audioSourceFactory: (() -> AudioSource)? = null`) dan pemakaian
    (`:37`), tanpa satu pun assignment di repo. Tidak ada kelas `Application`
    di `app/src/main/` dan manifest tidak mendeklarasikan `android:name` Application.
  - `onCreate()` membangun `AudioSource` fallback yang melempar
    `IllegalStateException("AudioSource belum disediakan — jembatan UniFFI belum terpasang")`.
- **Dampak:** `repository.play()` selalu melempar; dikombinasikan dengan I2,
  pemutaran pertama = crash aplikasi.
- **Perbaikan:** pasang wiring di `Application.onCreate()` (buat kelas Application dan
  daftarkan di manifest): `PlaybackService.audioSourceFactory = { RustAudioSource() }`.
  Jangan biarkan service berjalan dengan factory `null`.

---

## Important

### I1 — Network blocking di main thread: `play()` dari callback MediaSession memanggil reqwest blocking

- **Lokasi:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:99-105`
  (`onPlayFromMediaId` → `repository.play(mediaId)`), `core/src/api.rs` (reqwest `blocking`)
- **Bukti:** `MediaSession.Callback` berjalan di main thread; `repository.play()` memanggil
  `audioSource.getAudio()` secara sinkron, yang lewat UniFFI memanggil reqwest blocking
  (tanpa coroutine, tanpa thread latar, tanpa dispatcher di `PlayerRepository` maupun
  `RustAudioSource`). Live test menunjukkan satu panggilan API butuh ~1–4 detik.
- **Dampak:** setiap tap play membekukan UI (ANR) selama jaringan lambat.
- **Perbaikan:** jalankan `getAudio()` di `Dispatchers.IO` (atau buat `AudioSource`
  suspend) dan set media item setelah URL didapat; tampilkan state loading di UI.

### I2 — `SessionCallback` tidak menangkap exception dari `AudioSource` (kontrak: "boleh throw")

- **Lokasi:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:99-105`,
  `app/src/main/java/com/musictoday/player/AudioSource.kt` ("boleh throw exception bila API gagal")
- **Bukti:** `onPlayFromMediaId` memanggil `repository.play(mediaId)` tanpa `try/catch`
  dan tetap mengembalikan `RESULT_SUCCESS`. Bila `getAudio()` melempar (API 400/500,
  timeout, tidak ada jaringan — semua mungkin, lihat I4/I5), exception lolos dari
  callback di main thread → crash.
- **Dampak:** API gagal sekali = aplikasi crash, padahal rencana menuntut
  "error shown to user, not a crash".
- **Perbaikan:** bungkus `repository.play()` di `try/catch`; saat gagal kembalikan
  `SessionResult.RESULT_ERROR` (atau kirim error ke UI lewat state) dan jangan crash.

### I3 — `YtapiClient` tidak mengekspos album / artist / playlist / moods / mood / download

- **Lokasi:** `core/src/api.rs` (hanya `home`, `explore`, `charts`, `search`, `song`,
  `audio`, `lyrics`); `core/src/bridge.rs` (hanya `audio`, `home`, `search`)
- **Bukti:** `grep` method di `api.rs` tidak menemukan `album`, `artist`, `playlist`,
  `moods`, `mood`, atau `download`, padahal kontrak (`API-CONTRACT.md` § Endpoint)
  mendefinisikan 14 endpoint dan rencana Task 5 butuh layar detail Artist/Album/Playlist
  serta moods. Model `SongDetail` pun hanya dipakai `song()`; tidak ada model
  `AlbumDetail`/`ArtistDetail`/`PlaylistDetail`.
- **Dampak:** Task 5 terblokir untuk semua layar detail; harus menambah client dulu.
- **Perbaikan:** tambahkan method + model untuk `album`, `artist`, `playlist`,
  `moods`, `mood` (dan `download/v3` bila dipakai Task 5), lengkap dengan tes parsing
  dari sampel JSON yang sudah ada (`docs/api-samples/album.json` dll.).

### I4 — Tidak ada timeout di reqwest client; panggilan bisa hang selamanya

- **Lokasi:** `core/src/api.rs:31` — `Client::builder().user_agent(USER_AGENT).build()?`
  (tidak ada `.timeout()`, `.connect_timeout()`, atau `.read_timeout()`)
- **Bukti:** reqwest tanpa timeout berarti tanpa batas waktu. Kontrak sendiri mencatat
  "Perilaku saat API lambat/timeout: belum diukur latensinya".
- **Dampak:** dikombinasikan dengan I1, satu request macet = UI beku tanpa batas waktu.
- **Perbaikan:** set `.timeout(Duration::from_secs(15))` dan uji dengan endpoint
  yang lambat/timeout.

### I5 — Tidak ada retry/backoff untuk 429/5xx, padahal kontrak menuntutnya

- **Lokasi:** `core/src/api.rs:44-57` (`get_json` langsung `Err` saat status tidak sukses)
- **Bukti:** kontrak (`API-CONTRACT.md`, "Yang belum teruji") menyatakan
  "Task 2 harus menangani 429 dengan backoff" — tidak ada kode retry/backoff di
  `api.rs` maupun `bridge.rs`.
- **Dampak:** rate-limit sesaat = error langsung ke user, bukan pulih otomatis.
- **Perbaikan:** retry terbatas (mis. 3x, backoff eksponensial) hanya untuk 429/5xx,
  jangan retry 4xx.

### I6 — `DownloadUrlProvider` tanpa implementasi; unduhan tidak bisa jalan end-to-end

- **Lokasi:** `app/src/main/java/com/musictoday/player/DownloadWorker.kt:33`
  (interface), dan seluruh repo
- **Bukti:** `grep -rn "DownloadUrlProvider"` hanya menemukan deklarasi interface,
  pemakaian di `DownloadWorker`/`Factory`, dan komentar "wiring Task 5" — tidak ada
  satu pun implementasi yang memanggil `api/download/v3` dan memilih format
  (mis. Opus 71 kbps).
- **Dampak:** `DownloadWorker` tidak pernah bisa diinstansiasi dengan provider nyata;
  fitur unduh Task 4 mati.
- **Perbaikan:** implementasikan provider (panggil `download/v3`, pilih format
  audio-only Opus 71 kbps per kontrak § Download) dan daftarkan `Factory` lewat
  `Configuration.Provider` di Application (juga masih hilang, lihat C3).

### I7 — Tes Kotlin tidak pernah dieksekusi (tidak ada Gradle di lingkungan ini)

- **Lokasi:** `app/src/test/java/com/musictoday/player/PlayerRepositoryTest.kt`,
  `app/src/test/java/com/musictoday/data/local/LibraryTest.kt`
- **Bukti:** tidak ada `gradlew` di repo; `which gradle` kosong. Setup agent
  memasang Android SDK (`/home/hatch/android-sdk`, cmdline-tools + NDK ada) tapi
  bukan Gradle wrapper. Akibatnya kedua file tes belum pernah dijalankan di sini.
- **Dampak:** kebenaran Task 3/4 hanya klaim dari membaca kode, bukan bukti eksekusi.
- **Perbaikan:** tambahkan Gradle wrapper (`gradle wrapper --gradle-version 8.9`)
  atau pasang Gradle, lalu jalankan `./gradlew :app:testDebugUnitTest` dan catat hasilnya.

### I8 — `DownloadWorker` tanpa tes sama sekali

- **Lokasi:** `app/src/main/java/com/musictoday/player/DownloadWorker.kt` (241 baris)
- **Bukti:** `app/src/test/` hanya berisi `PlayerRepositoryTest.kt` dan
  `LibraryTest.kt`; tidak ada tes worker (resume Range, 200-vs-206, batal,
  storage penuh, progres).
- **Dampak:** file paling kompleks dan paling rawan (I/O, jaringan, status DB)
  tidak punya jaring pengaman.
- **Perbaikan:** tulis tes worker (fake `OkHttpClient` + `MockWebServer` atau
  fake `Call.Factory`, in-memory Room): resume dari file parsial, server abaikan
  Range, batal di tengah, dan gagal HTTP.

### I9 — `markDownloaded`: update `songs` no-op karena baris lagu tidak pernah dibuat

- **Lokasi:** `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt:85-100`
- **Bukti:** `markDownloaded()` memanggil `db.songDao().markDownloaded(songId, ...)`
  (UPDATE … WHERE id = :songId). `DownloadWorker` tidak pernah memasukkan lagu ke
  tabel `songs` sebelum/saat mengunduh, dan tidak ada pemanggil `markDownloaded`
  lain yang menjamin baris itu ada. Bila baris tidak ada, UPDATE mengenai 0 baris
  secara diam-diam — `isDownloaded`/`downloadedPath`/`downloadedAt` tidak pernah ter-set,
  sementara tabel `downloads` mencatat COMPLETED.
- **Dampak:** dua sumber kebenaran bertentangan; UI yang membaca `songs.isDownloaded`
  tidak akan pernah menampilkan badge "terunduh".
- **Perbaikan:** di `DownloadWorker` (atau `markDownloaded` sendiri), pastikan lagu
  tersimpan dulu (`insertIfAbsent`) sebelum update; atau hapus kolom download dari
  `SongEntity` bila `downloads` adalah satu-satunya sumber kebenaran.

### I10 — `DownloadWorker` menelan `CancellationException` (catch `Exception`)

- **Lokasi:** `app/src/main/java/com/musictoday/player/DownloadWorker.kt:142-145`
- **Bukti:**
  ```kotlin
  } catch (e: IOException) {
      fail(songId, targetFile, if (isStopped) DownloadStatus.CANCELLED else DownloadStatus.FAILED)
  } catch (e: Exception) {
      fail(songId, targetFile, if (isStopped) DownloadStatus.CANCELLED else DownloadStatus.FAILED)
  }
  ```
  `kotlinx.coroutines.CancellationException` adalah `Exception`, jadi pembatalan
  coroutine (mis. saat WorkManager menghentikan worker di tengah pemanggilan
  suspend DAO) ditangkap dan diubah menjadi FAILED, bukan propagasi cancel yang bersih.
- **Dampak:** pembatalan tercatat sebagai kegagalan; perilaku retry/penjadwalan
  WorkManager bisa salah menafsirkan status.
- **Perbaikan:** tangkap `CancellationException` secara eksplisit dan lempar ulang
  (`throw e`) sebelum `catch (e: Exception)`; jangan panggil `fail()` di jalur itu.

---

## Minor

### M1 — `expires_in_seconds` adalah snapshot relatif tanpa timestamp fetch

- **Lokasi:** `core/src/models.rs:144-146` (`is_expired_soon`), dipakai
  `app/src/main/java/com/musictoday/player/PlayerRepository.kt:60`
- **Bukti:** nilai `expiresInSeconds` dihitung API saat respons dibuat (~21540 detik
  di sampel), tapi `SongStream` tidak menyimpan kapan diambil. Bila objek disimpan
  (mis. di antrean/DB) lalu dipakai berjam-jam kemudian, `is_expired_soon()` tetap
  melaporkan "segar" dan player memutar URL yang sudah kedaluwarsa. Alur saat ini
  (ambil audio tepat sebelum play) membuat dampaknya kecil, tapi aturan refresh
  Task 3 bertumpu pada nilai ini.
- **Bukti tambahan:** inkonsistensi batas — Rust memakai `<=` (`models.rs:145`),
  Kotlin memakai `< 60` (`PlayerRepository.kt:60`); saat `expiresInSeconds == 60`
  keduanya berbeda pendapat.
- **Perbaikan:** simpan `fetched_at: Instant` saat `audio()` berhasil dan hitung
  sisa waktu sebagai `expires_in_seconds - elapsed`; samakan operator batas
  (`<` di kedua sisi).

### M2 — Refresh PlayerRepository hanya sekali; hasil refresh kedua tidak dicek

- **Lokasi:** `app/src/main/java/com/musictoday/player/PlayerRepository.kt:59-62`
  ```kotlin
  var info = audioSource.getAudio(songId)
  if (info.expiresInSeconds < 60) {
      info = audioSource.getAudio(songId)
  }
  ```
- **Bukti:** bila panggilan kedua juga mengembalikan URL hampir kedaluwarsa
  (mis. jam API bergeser), URL basi itu tetap dipakai tanpa pemeriksaan ulang.
- **Perbaikan:** periksa hasil kedua; bila masih `< 60`, jangan putar dan
  kembalikan error yang jelas.

### M3 — Race condition: `playing` / `sleepTimerHandle` tidak sinkron

- **Lokasi:** `app/src/main/java/com/musictoday/player/PlayerRepository.kt:53-56,82-88`
- **Bukti:** `playing` memang `@Volatile`, tapi `play()`/`pause()`/`next()` bukan
  fungsi sinkron — dua thread (callback MediaSession + UI) bisa interleave:
  `next()` memeriksa `playing`, lalu `pause()` dari thread lain mengubahnya.
  `sleepTimerHandle` dibaca/ditulis dari thread UI (`setSleepTimer`) dan thread
  scheduler (aksi timer) tanpa sinkronisasi; dua `setSleepTimer` bersamaan bisa
  membuat handle lama hilang sehingga timer lama tetap menyala.
- **Perbaikan:** sinkronkan akses (`@Synchronized` pada `play`/`pause`/`next`/
  `setSleepTimer`, atau kunci tunggal).

### M4 — Read-modify-write tanpa `@Transaction`: `playCount` dan posisi antrean/playlist

- **Lokasi:** `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt:34-44`
  (`addHistory`: baca `playCount` lalu upsert), `:56` (`addToPlaylist`:
  `getMaxPosition() + 1` lalu insert), `:77` (`enqueue`: sama)
- **Bukti:** dua pemanggilan bersamaan bisa membaca `maxPosition` yang sama dan
  menyisipkan dua baris dengan `position` identik; dua `addHistory` bersamaan
  bisa kehilangan satu increment `playCount`.
- **Perbaikan:** bungkus pasangan baca-tulis dalam `@Transaction` (atau
  `UPDATE ... SET playCount = playCount + 1` di DAO).

### M5 — `get_json` tidak memeriksa flag `success`; 200 + `success:false` jadi error membingungkan

- **Lokasi:** `core/src/api.rs:44-57`; `core/src/models.rs` (`parse_home`/`parse_search`
  tidak memeriksa `success`)
- **Bukti:** `get_json` hanya memeriksa status HTTP. Bila API suatu saat membalas
  HTTP 200 dengan `{"success": false, ...}`, `song()`/`audio()`/`lyrics()` akan
  menghasilkan error JSON `"invalid type: null"` (karena `v.get("song")` hilang lalu
  `from_value(Null)`), sementara `home()`/`search()` akan sukses diam-diam dengan
  sections kosong. Tes `error_response_parses_instead_of_panicking` hanya menguji
  `parse_error`, bukan jalur ini.
- **Perbaikan:** di `get_json`, bila JSON mengandung `"success": false`, kembalikan
  `Error::Api` dari envelope error itu.

### M6 — Default serde terlalu longgar: respons kosong lolos parsing

- **Lokasi:** `core/src/models.rs` — `#[serde(default)]` pada `MusicItem.id`,
  `MusicItem.title`, `AudioFormat.url`, `AudioFormat.itag`, `SongStream.best`, dll.
- **Bukti:** respons `{}` akan ter-parse menjadi `MusicItem` kosong / `AudioFormat`
  dengan `url = ""` tanpa error; player kemudian mencoba memutar URL kosong.
- **Perbaikan:** jadikan field kunci wajib (`id`, `title`, `url`, `best`) tanpa
  `default`, atau validasi pasca-parse (tolak `url` kosong).

### M7 — `search()` tidak memakai cache, padahal rencana menetapkan TTL 1 jam untuk home/search

- **Lokasi:** `core/src/api.rs:87` (`search` memakai `get_json` langsung, bukan
  `get_cached`); rencana Task 2 Step 4
- **Bukti:** hanya `home`/`explore`/`charts` yang memakai `get_cached`
  (`api.rs:59-84`); `search` selalu memanggil jaringan.
- **Dampak:** kecil dan mungkin disengaja (hasil cari sebaiknya segar) — tapi ini
  deviasi dari rencana tanpa ruling di LEDGER.
- **Perbaikan:** putuskan eksplisit (tulis ruling di LEDGER): tetap tanpa cache
  untuk search, atau cache-kan dengan TTL pendek + kunci per query.

### M8 — `FileCache` tanpa batas ukuran/eviction; `put()` menelan error tulis

- **Lokasi:** `core/src/cache.rs` (`put` memakai `let _ = fs::write(...)`)
- **Bukti:** tidak ada batas jumlah/ukuran file dan tidak ada eviction; rencana
  Review Focus menuntut "cache dibatasi". Kegagalan tulis (disk penuh) hilang
  diam-diam sehingga `get` berikutnya menganggap tidak ada cache.
- **Perbaikan:** batasi jumlah entri/ukuran total (mis. hapus entri terlama saat
  melebihi batas) dan kembalikan `Result` dari `put` atau log error-nya.

### M9 — `PlaylistDao.delete` tanpa cascade; baris `playlist_songs` jadi yatim

- **Lokasi:** `app/src/main/java/com/musictoday/data/local/MusicDao.kt:71`
  (`DELETE FROM playlists WHERE id = :playlistId`)
- **Bukti:** tidak ada `FOREIGN KEY ... ON DELETE CASCADE` di entity dan tidak ada
  penghapusan `playlist_songs` saat playlist dihapus.
- **Perbaikan:** tambahkan foreign key cascade, atau hapus `playlist_songs` untuk
  playlist itu dalam satu `@Transaction`.

### M10 — `getPlaylists()` query N+1

- **Lokasi:** `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt:62-69`
- **Bukti:** satu query `getAll()` lalu satu `getSongsForPlaylist()` per playlist.
- **Perbaikan:** satu query JOIN + grouping di DAO, atau `@Relation`.

### M11 — DownloadWorker: server abaikan Range (200) → file dihapus tapi baris DB masih menyimpan ukuran lama

- **Lokasi:** `app/src/main/java/com/musictoday/player/DownloadWorker.kt:96-99`
- **Bukti:** saat respons 200 (bukan 206) dan `downloadedSize > 0`, file dihapus dan
  `downloadedSize` lokal direset 0, tapi baris `downloads` yang di-upsert di awal
  `doWork()` masih menyimpan `downloadedSize` lama sampai `reportProgress()`
  berikutnya (tiap ~1 MB). Terkait: `fail()` (`:172`) menghapus file bahkan bila
  file itu adalah unduhan lengkap dari percobaan sebelumnya yang gagal HTTP
  saat re-download.
- **Perbaikan:** setelah reset 0, upsert ulang baris DB; pada `fail()`,
  jangan hapus file yang sudah lengkap dan terverifikasi.

### M12 — Executor sleep timer tidak pernah di-shutdown

- **Lokasi:** `app/src/main/java/com/musictoday/player/PlayerRepository.kt`
  (`RealSleepTimerScheduler`, `Executors.newSingleThreadScheduledExecutor`)
- **Bukti:** tidak ada metode `shutdown()`/penutup; thread daemon `"sleep-timer"`
  hidup selama proses.
- **Dampak:** kecil (daemon, satu thread) — tapi tidak ada jalan keluar yang bersih.
- **Perbaikan:** sediakan `close()`/`shutdown()` dan panggil dari `Application.onDestroy()`
  atau saat service dihancurkan.

### M13 — `docs/RUST-BRIDGE-STATUS.md` tidak ada padahal dirujuk komentar kode

- **Lokasi:** `app/src/main/java/com/musictoday/rust/RustAudioSource.kt:20`
  ("see `docs/RUST-BRIDGE-STATUS.md` for the ABI build commands")
- **Bukti:** `ls docs/RUST-BRIDGE-STATUS.md` → tidak ada; folder `docs/` hanya berisi
  `API-CONTRACT.md`, `PLAN.md`, `api-samples/`, `analysis/`.
- **Perbaikan:** tulis dokumen itu (perintah build `.so` per ABI + generate binding),
  atau hapus rujukan komentarnya.

### M14 — Kolom `SongEntity.streamUrl` / `streamUrlExpiry` mati (dead design)

- **Lokasi:** `app/src/main/java/com/musictoday/data/local/SongEntity.kt:40-43`
- **Bukti:** `grep -rn "streamUrl" app/src/main` hanya menemukan deklarasi dan
  komentar di entity — tidak ada pembaca/penulis di DAO, repository, maupun player.
  (Perhatian: bila nanti dipakai, `streamUrlExpiry` adalah epoch millis sementara
  `SongStream.expires_in_seconds` adalah durasi relatif — satuannya tidak cocok.)
- **Perbaikan:** hapus kolomnya, atau implementasikan pemakaiannya dengan konversi
  satuan yang benar.

### M15 — `LibraryTest` memakai `Thread.sleep(10)` untuk determinisme urutan (flaky)

- **Lokasi:** `app/src/test/java/com/musictoday/data/local/LibraryTest.kt:83,92`
- **Bukti:** urutan `getHistory()` (ORDER BY `playedAt DESC`) hanya deterministik
  bila dua `playedAt` berbeda; tes mengandalkan jeda 10 ms antar insert.
- **Perbaikan:** jangan andalkan jam sistem — pakai `playedAt` eksplisit/monotonik
  (mis. urutan insert atau timestamp yang disuntik) dalam tes.

---

## Penilaian TDD (bukti dari artefak, bukan klaim)

| Area | Temuan |
|---|---|
| Task 2 (Rust core) | Konsisten dengan TDD dari mtime: `core/tests/*.rs` 14:21, implementasi `core/src/models.rs`/`lib.rs` 14:37. Namun RED run tidak ada di git (Task 2 masuk sebagai satu commit `bdff892`), jadi "tes ditonton gagal dulu" **tidak dapat diverifikasi independen** — hanya klaim LEDGER. |
| Task 3 (Playback) | Tes dan implementasi bermtime sama (14:36) → urutan tulis **tidak dapat diverifikasi**. |
| Task 4 (Room) | Sama — semua file 14:36. |
| Jembatan UniFFI | Tes `core/tests/bridge.rs` dan `core/src/bridge.rs` sama-sama 14:36 → urutan tidak dapat diverifikasi. |
| Eksekusi tes Kotlin | **Belum pernah dieksekusi** (I7) — jadi untuk Task 3/4 tidak ada bukti "gagal dulu, lalu lolos". |
| Cakupan tes yang hilang | `PlayerRepositoryTest` tidak menguji: refresh kedua yang juga basi (M2), `getAudio()` melempar (I2), dan propagasi error ke pemanggil. Tidak ada tes untuk `RustAudioSource` (mapping `ULong→Long`, `UInt→Int`). Tidak ada tes untuk `YtapiClient::lyrics()` (hanya parsing `parse_lyrics`). `DownloadWorker` 0 tes (I8). |

## Dugaan yang belum terbukti (bukan bug — perlu uji runtime)

- **`DownloadWorker.enqueue` + `ExistingWorkPolicy.KEEP`** (`DownloadWorker.kt:234-236`):
  bila unduhan pernah FAILED lalu di-enqueue ulang dengan nama unik yang sama,
  ada kemungkinan WorkManager mempertahankan work lama dan tidak menjalankan yang
  baru. Belum terbukti dari kode saja; perlu uji runtime dengan WorkManager
  (enqueue → gagal → enqueue ulang → amati apakah jalan).
- **Perilaku 429/rate-limit API**: kontrak mencatat belum teruji; I5 hanya
  membuktikan tidak ada retry di kode, bukan perilaku server saat rate-limit.

## Yang diperiksa dan TIDAK bermasalah (agar tidak dilaporkan ulang)

- Rust: tidak ada `unwrap()`/`expect()` di `core/src/` (hanya di tes, yang wajar);
  `cargo build` 0 warning; `lyrics()` selalu mengirim artist+title (kontrak);
  audio tidak pernah di-cache (kontrak); sanitasi key cache diuji
  (`unsafe_key_characters_are_sanitized` lolos).
- Kotlin: manifest sudah benar — `PlaybackService` terdaftar dengan
  `foregroundServiceType="mediaPlayback"`, `allowBackup=false`,
  `usesCleartextTraffic=false`, permission foreground service + notifikasi ada.
- `DownloadWorker`: path traversal disaring (`safeId` hanya `[A-Za-z0-9_-]`),
  logika Range/resume benar untuk kasus 206, progres dihitung benar,
  `markDownloaded` mencatat COMPLETED + progress 100.
- `LibraryRepository`: pola insert-if-absent sebelum join sudah benar dan
  didokumentasikan; `FavoriteDao`/`HistoryDao` join sudah benar.
- `PlayerRepository`: logika refresh sekali + sleep timer + `next()` sesuai
  rencana; tes-tesnya (bila dijalankan) menutup kasus utama.
