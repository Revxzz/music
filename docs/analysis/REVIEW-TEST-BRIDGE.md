# Review Tes Kotlin — Bridge / Binding (T6)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal review:** 2026-12-21 (WIB)
- **Ruang lingkup:** tes yang menyentuh bridge/binding UniFFI — `RustAudioSource` (+ `SongStream.toStreamInfo()`),
  `PlaybackEngineWiringTest`, tes yang memakai binding hasil generate (`uniffi.musictoday_core`),
  fake `MusicToday(NoPointer)`, beserta kode produksi `core/src/bridge.rs`,
  `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt` (binding generate),
  `app/src/main/java/com/musictoday/rust/RustAudioSource.kt`,
  `app/src/main/java/com/musictoday/data/MusicRepository.kt` (`RustMusicRepository`),
  `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt`,
  `app/src/main/java/com/musictoday/MusicTodayApp.kt`.
- **Metode:** baca-saja, penalaran statis. **Tidak ada tes yang dieksekusi** (Gradle diblokir total;
  tidak dijalankan, tidak didiagnosis, tidak dimintakan approval). Semua putusan "gagal"
  di bawah ini adalah prediksi dari pembacaan kode, bukan hasil eksekusi.
- **File tes dalam lingkup (jumlah `@Test`):**

  | File | @Test | Sentuhan bridge |
  |---|---|---|
  | `app/src/test/java/com/musictoday/player/PlaybackEngineWiringTest.kt` | 8 | Tidak langsung (FakeAudioSource); wiring `PlayerRepository` |
  | `app/src/test/java/com/musictoday/player/AudioSourceContractTest.kt` | 7 | Tidak langsung (FakeAudioSource); kontrak `AudioSource` |
  | `app/src/test/java/com/musictoday/player/RustDownloadUrlProviderTest.kt` | 16 | Fake `MusicToday(NoPointer)`, record `DownloadInfo`/`DownloadFormat` |
  | `app/src/test/java/com/musictoday/SharedCoreWiringTest.kt` | 3 | Fake `MusicToday(NoPointer)`, record `SongStream`/`DownloadInfo` |
  | `app/src/test/java/com/musictoday/data/PlainLyricsFallbackTest.kt` | 15 | Fake `MusicToday(NoPointer)`, record `Lyrics` |
  | `app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt` | 53 | Konstruksi record `SongStream`/`AudioFormat` + `toStreamInfo()` via produksi |
  | `app/src/test/java/com/musictoday/ui/detail/ArtistViewModelTest.kt` | 14 | Konstruksi record `MusicItem` |
  | `app/src/test/java/com/musictoday/ui/detail/AlbumViewModelTest.kt` | 8 | Konstruksi record `MusicItem` |
  | `app/src/test/java/com/musictoday/ui/detail/PlaylistViewModelTest.kt` | 8 | Konstruksi record `MusicItem` |
  | `app/src/test/java/com/musictoday/ui/player/QueueTracksTest.kt` | 6 | Konstruksi record `MusicItem` |
  | **Total** | **138** | |

- **Klasifikasi:** (a) hampir pasti gagal bila dijalankan · (b) meragukan · (c) hanya catatan.
- **Ringkasan eksekutif:** 2 temuan (a) bersifat **compile error** dan berdampak besar —
  **A1** membuat seluruh `PlayerViewModelTest` (53 tes) tidak bisa dikompilasi, **A2** membuat
  4 file lain (36 tes) tidak bisa dikompilasi. Total **89 dari 138 tes** dalam lingkup
  diprediksi tidak bisa dikompilasi sama sekali. Selain itu **tidak ada satu pun tes langsung
  untuk `RustAudioSource` / `toStreamInfo()`** — pemetaan bridge → `StreamInfo` (termasuk
  koreksi umur M1 dan pemetaan error `BridgeException.Network` → `IOException`) sepenuhnya
  tanpa pengunci tes.

---

## (a) Hampir pasti gagal bila dijalankan

### A1 — `PlayerViewModelTest.songStream()` kehilangan field wajib + 3 literal bertipe salah → seluruh file gagal kompilasi

- **Tes:** `app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:150-165`

  ```kotlin
  private fun songStream(id: String, title: String, author: String) = SongStream(
      id = id,
      title = title,
      author = author,
      duration = "5:13",
      durationSeconds = 313u,        // :155
      expiresInSeconds = 21540u,     // :156
      expiresAt = null,
      best = AudioFormat(
          itag = 251u,
          mimeType = "audio/webm; codecs=\"opus\"",
          url = "https://example.com/stream-$id",
          bitrate = 152514u,         // :162
          quality = "tiny",
      ),
  )
  ```

- **Binding (produksi):** `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2839-2857`
  (`data class SongStream`, 9 field, **tanpa nilai default** pada satu pun field):
  `id: String`, `title: String`, `author: String`, `duration: String?`,
  `durationSeconds: ULong?`, `expiresInSeconds: ULong`, `expiresAt: String?`,
  `best: AudioFormat`, `fetchedAtUnix: ULong`.
  Record `AudioFormat` (`musictoday_core.kt:2154-2164`): `itag: UInt`, `mimeType: String`,
  `url: String`, `bitrate: ULong?`, `quality: String?`.
  Model Rust asal: `core/src/models.rs:133-153` (`fetched_at_unix: u64`, `#[serde(default)]`
  di sisi Rust — tapi default serde **tidak** terbawa ke konstruktor data class Kotlin hasil generate).
- **Kesalahan:**
  1. `fetchedAtUnix` **tidak diisi** — konstruktor data class tanpa default → error kompilasi
     (`No value passed for parameter 'fetchedAtUnix'`). Satu-satunya konstruksi `SongStream`
     yang benar dalam tes ada di `SharedCoreWiringTest.kt:89` yang mengisi
     `fetchedAtUnix = (System.currentTimeMillis() / 1000L).toULong()`.
  2. `durationSeconds = 313u` — literal `313u` bertipe `UInt`, field-nya `ULong?` → type mismatch.
  3. `expiresInSeconds = 21540u` — literal `UInt`, field-nya `ULong` → type mismatch.
  4. `bitrate = 152514u` — literal `UInt`, field-nya `ULong?` → type mismatch.
     (Kotlin tidak mengonversi implisit `UInt` → `ULong`; sufiks yang benar adalah `uL`.)
- **Bukti internal:** file tes lain memakai sufiks yang benar untuk field yang sama —
  `SharedCoreWiringTest.kt:85-89` (`durationSeconds = 180uL`, `expiresInSeconds = 3600uL`,
  `bitrate = 160_000uL`, `fetchedAtUnix = ...toULong()`),
  `RustDownloadUrlProviderTest.kt:105-113` (`durationSeconds = 313uL`),
  `PlainLyricsFallbackTest.kt:211` (`duration = 312uL`).
- **Dampak:** helper ini dipakai di **17 tempat** dalam file yang sama
  (`PlayerViewModelTest.kt:235, 267, 287-288, 312, 327, 353, 370, 383, 395, 412-413, 437, 454,
  470-471, 496-498, 616, 636, 1238`), sehingga **seluruh 53 `@Test` di file ini gagal kompilasi** —
  bukan hanya tes yang memakai `songStream`, karena kompilasi Kotlin per file gagal total.
  Efek samping: `PlayerViewModel.load()` produksi (`PlayerViewModel.kt:319`,
  `prefetchedStream = stream.toStreamInfo()`) dan `prefetchStream()` (`:494`) ikut tidak teruji.
- **Perbaikan:** tambah `fetchedAtUnix = 0uL` (diperlakukan sebagai "baru saja di-fetch",
  konsisten dengan `RustAudioSource.kt:24-30` dan `core/src/models.rs:159-165`) dan ganti
  `313u` → `313uL`, `21540u` → `21540uL`, `152514u` → `152514uL`.

### A2 — Literal `UInt` untuk field `ULong?` di konstruksi `MusicItem` → 4 file gagal kompilasi

- **Binding (produksi):** `musictoday_core.kt:2521-2540` (`data class MusicItem`):
  `durationSeconds: kotlin.ULong?` (baris 2533). Model Rust asal `core/src/models.rs:38-61`
  (`duration_seconds: Option<u64>`). Field tetangga yang benar bertipe `UInt?`:
  `year` (:2535), `index` (:2536) — jadi `year = 2026u` / `index = 0u` di tes sudah benar,
  hanya `durationSeconds` yang salah.
- **Lokasi:**
  | File tes | Baris | Kode |
  |---|---|---|
  | `app/src/test/java/com/musictoday/ui/detail/ArtistViewModelTest.kt` | 71 | `durationSeconds = 313u` (helper `songItem`, dipakai semua tes file ini) |
  | `app/src/test/java/com/musictoday/ui/detail/AlbumViewModelTest.kt` | 70 | `durationSeconds = 313u` (helper `trackItem`) |
  | `app/src/test/java/com/musictoday/ui/detail/PlaylistViewModelTest.kt` | 70 | `durationSeconds = 280u` (helper `trackItem`) |
  | `app/src/test/java/com/musictoday/ui/player/QueueTracksTest.kt` | 26, 75 | `durationSeconds: ULong? = 180u` (nilai default parameter helper `item()`) dan `durationSeconds = 313u` |
- **Dampak:** 14 + 8 + 8 + 6 = **36 `@Test` di 4 file gagal kompilasi**. Bersama A1,
  **89 dari 138 tes** dalam lingkup ini diprediksi tidak bisa dikompilasi.
- **Perbaikan:** `313u` → `313uL`, `280u` → `280uL`, `180u` → `180uL`.
- **Yang sudah benar (bukan temuan):** `SearchViewModelTest.kt:56` dan `SearchCancelTest.kt:93`
  (`page = 1u`) — field `SearchResponse.page` adalah `UInt?` (`musictoday_core.kt:2700`).
  `Thumbnail(width = 60u, height = 60u)` juga benar (`UInt?`, `musictoday_core.kt:2900-an`).
  `MoodsViewModelTest` memakai `durationSeconds = null` — benar.

---

## (b) Meragukan

### B1 — Fake `MusicToday(NoPointer)`: method bridge yang tidak di-override akan NPE, bukan error yang jelas

- **Tes:** `SharedCoreWiringTest.kt:48-53, 64-66, 131` (`FakeMusicToday : MusicToday(NoPointer)`,
  hanya meng-override `audio()`, `download()`, `fallbackActive()`),
  `RustDownloadUrlProviderTest.kt:48-54` (hanya `download()`),
  `PlainLyricsFallbackTest.kt:194-200` (hanya `lyrics()`).
- **Binding (produksi):** `musictoday_core.kt:1574-1578` — konstruktor `NoPointer` mengisi
  `pointer = null`; `musictoday_core.kt:1658-1663` (`uniffiClonePointer()`) memakai
  `pointer!!`; setiap method bridge yang tidak di-override memanggil `callWithPointer`
  → `uniffiClonePointer()` → **`NullPointerException`**.
- **Penilaian:** saat ini tidak ada jalur tes yang memanggil method tak ter-override pada fake
  (repository hanya memanggil `audio()` di `SharedCoreWiringTest`, hanya `download()` di
  `RustDownloadUrlProviderTest`, hanya `lyrics()` di `PlainLyricsFallbackTest`), jadi bukan
  kegagalan saat ini. Tapi fake ini adalah jebakan: bila nanti ada tes yang memanggil
  `app.musicRepository.home()` / `.search()` / `.album()` dst. lewat fake yang sama,
  hasilnya NPE yang menyesatkan, bukan `UnsupportedOperationException`.
  Perilaku ini **menyimpang dari ekspektasi fake** yang normal.
- **Saran:** dokumentasikan batas ini di header tiap fake (satu baris: "method selain yang
  di-override akan NPE karena pointer null"), atau buat fake dasar yang meng-override semua
  14 method dengan `throw UnsupportedOperationException(...)`.

### B2 — `SharedCoreWiringTest` TIDAK membuktikan `newWithCache` dipakai di produksi (klaim F1 tidak teruji)

- **Tes:** `SharedCoreWiringTest.kt:33-40` (komentar header mengakui sendiri: pembuktian
  "tidak langsung" — terbentuknya aplikasi dengan `coreFactory` fake hanya membuktikan seam
  injeksi dipakai; pemanggilan `newWithCache` "diverifikasi lewat pembacaan kode + grep").
- **Produksi:** `MusicTodayApp.kt:83-96` (`createSharedCore()` memanggil
  `MusicToday.newWithCache(cacheDir.absolutePath)` dengan fallback `MusicToday()` +
  `Log.w` bila gagal).
- **Penilaian:** bila `createSharedCore()` suatu hari regresi (mis. kembali ke `MusicToday()`
  biasa, atau `coreFactory` tidak lagi dipakai), **tidak ada satu pun tes yang gagal** —
  ketiga tes di file ini tetap hijau karena semuanya memakai fake. Ini celah cakupan,
  bukan kegagalan tes. Jalur `newWithCache` gagal → fallback juga tidak teruji (tidak bisa
  diuji di JVM tanpa `.so` x86_64; lihat C5).

### B3 — `SharedCoreWiringTest.satuInstanceDipakai...`: assertion urutan panggilan rapuh terhadap prefetch masa depan

- **Tes:** `SharedCoreWiringTest.kt:152-172`, khususnya baris 170-171:
  `assertEquals(listOf("song-a", "song-b"), fake.audioCalls)`.
- **Produksi:** `MusicTodayApp.kt:74-78` (`onCreate` hanya membangun 3 konsumen, tanpa prefetch).
- **Penilaian:** benar hari ini, tetapi assertion atas **daftar lengkap** panggilan akan pecah
  bila `onCreate`/repository kelak menambahkan prefetch `audio()` saat start
  (mis. pemutaran terakhir). Assertion yang lebih tahan adalah `assertTrue(fake.audioCalls.containsAll(...))`
  atau memeriksa `audioCalls` setelah tiap langkah, bukan hanya di akhir.
  Bukan kegagalan saat ini — dicatat sebagai (b) karena kerapuhannya menyentuh inti klaim
  "satu instance" (F4).

### B4 — `RustDownloadUrlProviderTest`: dua assertion bergantung pada konstanta tes, bukan perilaku produksi

- **Tes:** `RustDownloadUrlProviderTest.kt:206-214`
  (`selectedFormatOpus71_hanyaLabel_urlBukanKlaimOpus` — `assertFalse(url.contains("opus"))`,
  `assertFalse(url.contains("71"))`) dan `:296-301`
  (`getDownloadUrl_mendelegasikanKeGetDownloadUrlWithExtension` — `fake.calls == [SONG_ID, SONG_ID]`).
- **Produksi:** `RustDownloadUrlProvider.kt:30-33` — `getDownloadUrl` memang `.first` dari
  `getDownloadUrlWithExtension`, jadi hitungan 2 panggilan benar; `PROXY_URL` memang tidak
  mengandung "opus"/"71".
- **Penilaian:** keduanya benar terhadap produksi saat ini, tetapi assertion `contains("opus")`
  mengunci isi konstanta `PROXY_URL` (`:324-327`), bukan kontrak provider. Bila URL proxy
  berubah (mis. path mengandung `opus`), tes gagal padahal perilaku produksi tetap benar.
  Rendah risikonya; dicatat sebagai (b) ringan.

### B5 — `AudioSourceContractTest`: yang diuji adalah fake, bukan `RustAudioSource`

- **Tes:** `AudioSourceContractTest.kt:31-155` — seluruh 7 tes memakai `FakeAudioSource`
  (lambda), tidak pernah menyentuh `RustAudioSource` / UniFFI.
- **Produksi:** `RustAudioSource.kt:72-90` — stateless (hanya memegang referensi `MusicToday`;
  `callWithPointer` di binding memakai counter atomik + `@Synchronized` pada `close()`),
  jadi klaim thread-safety di tes `:132-155` (`getAudio_duaPemanggilanBersamaan_tidakMerusakState`)
  **masuk akal untuk implementasi nyata**, tetapi tidak dibuktikan oleh tes ini —
  tes hanya membuktikan lambda fake aman-thread.
- **Penilaian:** tes-tes ini valid sebagai tes kontrak interface, tetapi **tidak boleh dibaca
  sebagai bukti `RustAudioSource` aman-thread / memenuhi kontrak**. Lihat celah C1.

---

## (c) Hanya catatan — temuan yang diverifikasi BENAR / celah cakupan

### C1 — [CELAH TERBESAR] Tidak ada satu pun tes langsung untuk `RustAudioSource` / `toStreamInfo()`

- **Bukti ketiadaan:** `grep -rn "RustAudioSource\|toStreamInfo" app/src/test` — **0 hasil**
  (hanya disebut di komentar `SharedCoreWiringTest.kt:193` dan `AudioSource.kt:84`).
  `RustAudioSource.kt` (90 baris) hanya teruji **tidak langsung** lewat
  `SharedCoreWiringTest.satuInstanceDipakai...` (`:152-172`), dan di sana fake mengembalikan
  `fetchedAtUnix = now` sehingga koreksi M1 ≈ 0 detik — jalur koreksinya tidak pernah dieksekusi.
- **Yang tidak teruji (produksi `RustAudioSource.kt`):**
  1. **Koreksi umur M1** (`:20-44`): `fetchedAtUnix` basi (mis. 3600 dtk lalu) → `expiresInSeconds`
     berkurang; `fetchedAtUnix = 0` → dianggap baru (nilai penuh); hasil di-clamp ke 0
     (tidak negatif). Perilaku ini **duplikat logika Rust** `SongStream::remaining_secs()`
     (`core/src/models.rs:159-165`) — divergensi keduanya tidak akan ketahuan.
     Perilaku produksi Rust yang dirujuk: `api.rs:403-418` mengisi `fetched_at_unix = now_unix_secs()`
     setelah `parse_audio` sukses (jalur fallback Lokal juga mengembalikan stream yang sama).
  2. **Pemetaan error** (`:77-86`): hanya `BridgeException.Network` → `IOException`
     (agar `PlayerRepository.fetchAudio` me-retry sekali, `PlayerRepository.kt:332-346`);
     `Http`/`Api`/`Json`/`RateLimited` dibiarkan lewat (tidak di-retry — sesuai komentar
     `PlayerRepository.kt:333-334`). Tidak ada tes yang membangun `BridgeException.Network("...")`
     dan memeriksa `IOException` keluar, maupun yang memeriksa `BridgeException.Http(429u)`
     **bukan** `IOException`.
  3. **Pemetaan field:** `url = best.url`, `itag = best.itag.toInt()` — tidak ada tes yang
     memeriksa `itag` hasil pemetaan (tes `SharedCoreWiringTest` hanya memeriksa `info.url`).
  4. **Kontrak "tidak pernah URL kosong":** `RustAudioSource` mengandalkan Rust (M6) menolak
     format tanpa URL; tidak ada tes yang memeriksa perilaku bila fake mengembalikan
     `best.url = ""` (diteruskan apa adanya ke `StreamInfo`, lalu ditolak `PlayerRepository.play`
     / `getAudioValidated` — jalur pertahanan kedua ini juga tidak teruji untuk implementasi nyata).
- **Saran tes (tanpa `.so`, memakai pola `MusicToday(NoPointer)` yang sudah ada):**
  fake `MusicToday` yang meng-override `audio()` untuk mengembalikan `SongStream` dengan
  `fetchedAtUnix` basi / 0 / masa depan, dan yang melempar tiap varian `BridgeException`
  (konstruktor varian bersifat publik: `BridgeException.Network(v1: String)`,
  `Http(v1: UShort)`, `RateLimited(v1: ULong?)` — `musictoday_core.kt:2950-2994`).
  Perhatikan jebakan B1: fake hanya boleh memanggil method yang di-override.

### C2 — [CELAH] `RustMusicRepository`: hanya `audio()` dan `lyrics()` yang teruji lewat fake bridge

- **Teruji:** `audio()` (`SharedCoreWiringTest.kt:155-157`), `lyrics()` + `resolveLyrics`
  (`PlainLyricsFallbackTest.kt:216-295`), `isFallbackActive()` (`SharedCoreWiringTest.kt:176-183`).
- **Tidak teruji:** delegasi `home()` / `search()` / `song()` / `album()` / `artist()` /
  `playlist()` / `moods()` / `mood()` / `explore()` / `charts()` di
  `MusicRepository.kt:213-248` — tidak ada tes yang menegaskan method bridge yang benar
  dipanggil dengan argumen yang benar (mis. `search(query, filter)` meneruskan `filter` apa adanya;
  `mood(id, null)` memakai `browseId` default Rust; `lyrics(id, artist, title)` urutan argumennya
  benar — urutan ini penting karena API mengembalikan 400 bila `artist`/`title` kosong,
  `bridge.rs:131-135`). Pemetaan `toUi()` (`MusicRepository.kt:250-280`, mis. `year?.toInt()`,
  `trackCount ?: tracks.size`) juga tidak teruji lewat fake bridge.
- **Bukan temuan kegagalan:** tidak ada assertion yang salah di sini — yang ada adalah ketiadaan tes.

### C3 — [CELAH] Tidak ada tes yang memakai varian `BridgeException` secara langsung

- `grep -rn "BridgeException" app/src/test` — hanya 1 komentar
  (`AudioSourceContractTest.kt:56`, "Error API ... dipetakan Rust ke BridgeException")
  yang memakai `IllegalStateException("API 500")` sebagai pengganti, **bukan** `BridgeException.Api`.
  Akibatnya tidak ada tes yang mengunci: (i) `RateLimited(ULong?)` membawa `retryAfterSecs`
  (`bridge.rs:28-30`, binding `musictoday_core.kt:2987-2994`); (ii) `PlayerRepository`
  tidak me-retry `BridgeException` non-`IOException` (hanya `IOException` yang ditangkap
  di `PlayerRepository.kt:341`).

### C4 — `PlaybackEngineWiringTest`: semua assertion konsisten dengan produksi (tidak ada temuan)

- Diverifikasi terhadap `PlayerRepository.kt:157-176` (konstruktor: `audioSource, player,
  sleepTimerScheduler, retryDelayMillis = 500, shuffleRandom, onPlaybackStarted = null` —
  pemakaian posisi + named arg di tes `:94-95, 124-129, 151-156, 172-179, 196-202` cocok),
  `:220-221` (`positionMs` meneruskan `player.positionMs()`),
  `PlayerRepository.kt:14-25` (`Player.positionMs()` punya default `0L` — `LegacyFakePlayer`
  di tes `:71-79` yang sengaja tidak meng-override **benar-benar kompilasi** dan mengembalikan 0),
  `:296-330` (`playInternal`: `require(url.isNotBlank())` → `IllegalArgumentException`
  sebelum `onPlaybackStarted`; callback dipanggil hanya di jalur sukses, setelah `playing = true`),
  `:336-346` (`fetchAudio` retry sekali khusus `IOException` — tes `:151-168` memakai
  `retryDelayMillis = 0` dan `IOException`, jadi retry kedua juga gagal → `startedCalls == 0` benar),
  `:391-397` (`next(id)` → `play()` → callback ikut jalan, tes `:133-148` benar).
- Catatan kecil: tes `:172-179` (`onPlaybackStarted_tidakDipanggil_saatUrlBlankDitolak`)
  memakai `StreamInfo(url = "   ")` — jalur yang **tidak bisa terjadi** lewat `RustAudioSource`
  nyata (Rust M6 menolak format tanpa URL); tes ini menguji `PlayerRepository`, bukan bridge.
  Bukan kesalahan — hanya batas generalisasi.

### C5 — [CATATAN] Tes real-`.so` memang tidak mungkin di JVM unit test — dan semua tes sudah benar menghindarinya

- `.so` yang ada hanya ABI Android: `core/jniLibs/arm64-v8a/` dan `armeabi-v7a/`
  (tidak ada `x86_64`). Unit test berjalan di JVM host x86_64, jadi konstruktor nyata
  `MusicToday()` / `MusicToday.newWithCache(...)` akan gagal `UnsatisfiedLinkError`.
  Semua tes dalam lingkup memakai `MusicToday(NoPointer)` atau fake `AudioSource` —
  **pilihan ini benar**. Satu-satunya pengecualian adalah tidak adanya tes sama sekali untuk
  `createSharedCore()` (lihat B2) — yang memang tidak bisa diuji unit tanpa `.so` x86_64
  atau seam tambahan.

### C6 — Sinkronisasi `.so` / binding / `bridge.rs` (pemeriksaan statis)

- **Hitungan method — COCOK:**
  - `core/src/bridge.rs`: 2 konstruktor (`new` :57-62, `new_with_cache` :73-79) + 14 method
    (`fallback_active` :87, `song` :92, `audio` :97, `home` :102, `search` :107-113,
    `lyrics` :117, `download` :122, `album` :127, `artist` :132, `playlist` :137,
    `moods` :142, `explore` :147, `charts` :152, `mood` :157-163) = **16 entri**.
  - Binding `musictoday_core.kt`: **16** fungsi `uniffi_musictoday_core_checksum_*`
    (:764-795) + 16 simbol `fn_constructor`/`fn_method` (:849-879). `newWithCache` adalah
    fungsi companion (`:1900`), bukan method instance — konsisten dengan `#[uniffi::constructor]`.
  - `.so` arm64 (`core/jniLibs/arm64-v8a/libmusictoday_core.so`): `nm -D` menemukan
    **16** simbol `checksum_*` + 14 simbol `fn_method_musictoday_*` (+ 2 `fn_constructor_*`).
    `.so` armeabi-v7a: **16** simbol `checksum_*`. Keduanya sama.
  - `git log` `.so`: terakhir diubah di commit `08e5d59` (2026-12-20 17:26) — **commit yang sama**
    yang menambahkan `new_with_cache`/`explore`/`charts` ke `bridge.rs` dan meregenerasi binding.
    Commit `006b9a3` (2026-12-21 00:47) sesudahnya hanya `cargo fmt` pada `bridge.rs`
    (whitespace) — tidak mengubah signature, jadi tidak perlu rebuild `.so`/binding.
    Working tree bersih untuk ketiga file ini pada HEAD `4126baf`.
- **Hitungan record — COCOK:** `core/src/models.rs` mendefinisikan 19 struct, 18 di antaranya
  `#[derive(uniffi::Record)]` yang diekspos (`Thumbnail`, `ArtistRef`, `AlbumRef`, `MusicItem`,
  `Section`, `HomeResponse`, `SearchResponse`, `SongDetail`, `AudioFormat`, `SongStream`,
  `Lyrics`, `AlbumDetail`, `ArtistDetail`, `PlaylistDetail`, `Mood`, `MoodsResponse`,
  `DownloadFormat`, `DownloadInfo`); yang ke-19 (`ApiError`, `models.rs:353`) adalah tipe
  error internal Rust, bukan record bridge. Binding memuat **18 `data class`** — cocok.
  Field-per-field yang dipakai tes sudah dicocokkan: `SongStream` (9 field), `AudioFormat`
  (5), `DownloadInfo` (14), `DownloadFormat` (8), `Lyrics` (7), `MusicItem` (14),
  `HomeResponse` (2), `SearchResponse` (7) — semuanya cocok kecuali temuan A1/A2
  (yang soal literal, bukan soal nama/field yang hilang).
- **Batasan pemeriksaan statis (jujur):** **nilai** checksum UniFFI tidak bisa diverifikasi
  tanpa mengeksekusi `.so` (butuh perangkat/emulator ARM; nilai checksum hanya bisa dibaca
  dengan memanggil fungsi checksum di `.so`). Yang terverifikasi di sini hanyalah
  **nama + jumlah** simbol. Bila `.so` pernah stale terhadap `bridge.rs` di level isi
  (bukan signature), checksum tidak akan menangkapnya — lihat juga
  `docs/analysis/BRIDGE-VERIFICATION.md:44-64` yang mendokumentasikan batas yang sama.
  Selain itu `api.rs`/`local.rs`/`cache.rs` bukan bagian interface FFI — perubahan perilaku
  di sana (mis. TTL cache, fallback) tidak tercermin di checksum apa pun.

### C7 — Risiko struktural fake `MusicToday(NoPointer)` (bukan kegagalan saat ini)

- Fake di ketiga file bergantung pada 3 sifat codegen UniFFI 0.29 yang **tidak dijamin API publik**:
  (i) `MusicToday` adalah `open class` (`musictoday_core.kt:1560`); (ii) method-methodnya
  `override fun` tanpa `final` — member `override` di Kotlin terbuka untuk di-override ulang
  secara default, jadi subclassing saat ini kompilasi; (iii) konstruktor test-only
  `MusicToday(NoPointer)` (`:1574-1578`, komentar "Only used for tests").
  Bila regenerasi UniFFI suatu hari mengubah salah satunya, ketiga fake
  (`SharedCoreWiringTest.kt:48`, `RustDownloadUrlProviderTest.kt:48`,
  `PlainLyricsFallbackTest.kt:194`) pecah bersamaan. Header `RustDownloadUrlProviderTest.kt:29-37`
  sudah mencatat risiko ini dengan benar. Mitigasi jangka panjang (di luar tugas review ini):
  buat `MusicToday` dibungkus interface Kotlin sendiri, bukan subclassing kelas generate.

### C8 — Yang diverifikasi BENAR dan tidak perlu diubah

- `RustDownloadUrlProviderTest` (16 tes): seluruh konstruksi `DownloadInfo`/`DownloadFormat`
  cocok dengan binding (field, nullability, sufiks `u`/`uL` — `durationSeconds = 313uL`,
  `sizeBytes = 12520000uL`, `bitrateKbps = 71u`, `sizeMb = 11.94` untuk `Double?`).
  Logika fallback `proxyUrl` kosong/blank → `downloadUrl` (`RustDownloadUrlProvider.kt:38-44`)
  dan penolakan non-https (`:57-73`, pesan menyebut songId + `download/v3`) konsisten
  dengan assertion tes (`:143-166, 243-280`). Satu-satunya catatan adalah B4.
- `PlainLyricsFallbackTest` (15 tes): konstruksi `Lyrics` cocok dengan binding
  (`title/artist/album?/duration ULong?/plainLyrics/syncedLyrics?/source?`,
  `musictoday_core.kt:2384-2392`); pemakaian `runTest` + `RustMusicRepository` dengan
  `Dispatchers.IO` benar; urutan argumen `lyrics(id, artist, title)` di fake (`:197`)
  cocok dengan `bridge.rs:117` dan `MusicRepository.kt:233-238`.
- `SharedCoreWiringTest` (3 tes): konstruksi `SongStream`/`AudioFormat`/`DownloadInfo`/
  `DownloadFormat` lengkap dan bertipe benar (termasuk `fetchedAtUnix`); alur
  `coreFactory` → `onCreate` → `sharedCore`/`musicRepository`/`audioSource`/
  `downloadUrlProvider` (`MusicTodayApp.kt:73-78`) dan `PlaybackService.audioSourceFactory`
  (`:78`, `PlaybackService.kt:117, 136-145`) konsisten dengan assertion `assertSame`.
  `downloadUrlProvider.getDownloadUrl("song-c")` → proxy `https://example.com/proxy-song-c`
  lolos `requireHttps` (skema https + host tidak kosong) — benar.
- `AudioSourceContractTest` (7 tes): konsisten dengan kontrak `AudioSource.kt:84-115`
  (`getAudioValidated`: URL blank → `IllegalArgumentException`, `expiresInSeconds < 0` →
  `IllegalStateException`, error `getAudio` diteruskan apa adanya). Batasnya hanya B5/C1.
- `MusicTodayApp.coreFactory` direset di `tearDown` (`SharedCoreWiringTest.kt:133-136`)
  beserta `PlaybackService.audioSourceFactory` — tidak bocor ke tes lain.

---

## Daftar temuan (ringkas)

| # | Klasifikasi | File tes | Baris | Inti |
|---|---|---|---|---|
| A1 | (a) | `ui/player/PlayerViewModelTest.kt` | 150-165 | `SongStream` tanpa `fetchedAtUnix` + literal `313u`/`21540u`/`152514u` salah tipe → 53 tes gagal kompilasi |
| A2 | (a) | `ui/detail/ArtistViewModelTest.kt` | 71 | `MusicItem.durationSeconds = 313u` (butuh `uL`) → 14 tes gagal kompilasi |
| A2 | (a) | `ui/detail/AlbumViewModelTest.kt` | 70 | `durationSeconds = 313u` → 8 tes gagal kompilasi |
| A2 | (a) | `ui/detail/PlaylistViewModelTest.kt` | 70 | `durationSeconds = 280u` → 8 tes gagal kompilasi |
| A2 | (a) | `ui/player/QueueTracksTest.kt` | 26, 75 | `durationSeconds: ULong? = 180u` + `313u` → 6 tes gagal kompilasi |
| B1 | (b) | `SharedCoreWiringTest.kt`, `RustDownloadUrlProviderTest.kt`, `PlainLyricsFallbackTest.kt` | 48, 48, 194 | Method bridge tak ter-override pada fake `NoPointer` → NPE (bukan error jelas) |
| B2 | (b) | `SharedCoreWiringTest.kt` | 33-40 | `newWithCache` produksi tidak teruji (diakui di header) |
| B3 | (b) | `SharedCoreWiringTest.kt` | 170-171 | Assertion daftar panggilan lengkap rapuh terhadap prefetch |
| B4 | (b) | `RustDownloadUrlProviderTest.kt` | 206-214, 296-301 | Assertion mengunci isi konstanta URL, bukan kontrak |
| B5 | (b) | `AudioSourceContractTest.kt` | 132-155 | Tes thread-safety menguji fake, bukan `RustAudioSource` |
| C1 | (c) | — (ketiadaan) | — | 0 tes langsung `RustAudioSource`/`toStreamInfo` (M1, pemetaan error, itag) |
| C2 | (c) | — (ketiadaan) | — | `RustMusicRepository`: hanya `audio`/`lyrics`/`isFallbackActive` teruji |
| C3 | (c) | — (ketiadaan) | — | 0 tes memakai varian `BridgeException` langsung |
| C4 | (c) | `PlaybackEngineWiringTest.kt` | — | Diverifikasi konsisten; tanpa temuan |
| C5 | (c) | — | — | Tes real-`.so` memang mustahil di JVM (hanya ABI ARM); penghindaran via `NoPointer` sudah benar |
| C6 | (c) | `.so`/binding/`bridge.rs` | — | Jumlah method (16) + record (18) cocok; nilai checksum tak bisa diverifikasi statis |
| C7 | (c) | ketiga fake `MusicToday` | — | Bergantung pada sifat codegen UniFFI 0.29 (open class, `NoPointer`) |
| C8 | (c) | `RustDownloadUrlProviderTest`, `PlainLyricsFallbackTest`, `SharedCoreWiringTest`, `AudioSourceContractTest` | — | Diverifikasi benar field-per-field; tidak perlu diubah |

## Yang TIDAK dilakukan (sesuai tugas)

- Tidak menjalankan Gradle/gradlew dalam bentuk apa pun; tidak mendiagnosis Gradle; tidak meminta approval.
- Tidak mengubah kode apa pun (baca-saja). Tidak menyentuh `~/workspace/ai-animation-factory`.
- Tidak menulis secret/password/keystore. Tidak commit. Hanya satu file yang ditulis:
  `docs/analysis/REVIEW-TEST-BRIDGE.md` (file ini).
- Semua putusan "gagal" di atas adalah prediksi statis dan **wajib dikonfirmasi** dengan
  `./gradlew :app:testDebugUnitTest` setelah blocker Gradle teratasi — khususnya A1/A2
  yang berbentuk compile error (kotlinc akan memastikannya dalam hitungan detik).
