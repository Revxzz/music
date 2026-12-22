# Triase Tes Kotlin — MusicToday Rebuild (A8, gelombang 50 agent)

Tanggal: 2026-12-22 12:40 WIB. Penulis: worker A8 (paket perbaiki tes).
HEAD lokal saat tugas dimulai: `eb97e89` (GitHub `7e06948`).
**Peringatan baseline bergerak:** hitungan di bawah adalah snapshot.
Saat tugas dimulai ada 368 `@Test` / 25 file; saat dokumen ini ditulis
(12:40 WIB, gelombang masih jalan) sudah 402 `@Test` / 27 file karena
worker lain menambah/mengubah tes bersamaan. Angka per file di tabel
adalah snapshot 12:40 WIB — hitung ulang (`grep -r '@Test'`) sebelum
memakai tabel untuk memetakan log CI yang lebih baru.

## 1. Verifikasi klaim "353 + 15 tes"

- Hitungan D1 (tim 50, HEAD `906c1f9`, ~01:51 WIB 2026-12-21):
  tepat **353 `@Test` / 23 file** — diverifikasi ulang A8 via
  `git grep -c '@Test' 906c1f9` (total 353, 23 file). Klaim D1 BENAR.
- Saat tugas A8 dimulai (HEAD `eb97e89`): **368 `@Test` / 25 file**.
  Delta +15 = persis 2 file baru, tanpa perubahan jumlah di file lama:
  `LrcHourLikeTimestampTest` (5) + `ResolveStreamForSessionTest` (10).
- Saat dokumen ditulis: **402 `@Test` / 27 file** (lihat §2).
  Delta +34 sejak tugas dimulai: file baru `CoreUnavailableTest` (3)
  + `rust/RustAudioSourceTest` (10), `EntityTest` 20→31 (+11),
  `LibraryTest` 10→18 (+8), `HomeViewModelTest` 22→23 (+1),
  `LrcHourLikeTimestampTest` 5→6 (+1, perbaikan A8 §4).

## 2. Tabel master (snapshot 2026-12-22 12:40 WIB)

Pemilik paket mengikuti pembagian audit Gelombang 1 (LEDGER.md):
A1 Data/repository · A2 Player/playback · A3 DownloadWorker ·
A4 UI Home/Search · A5 UI Detail · A6 UI Player/Lyrics ·
A7 Library · A8 Navigation/wiring (penulis dokumen ini).

| # | File tes | Tes | Modul yang diuji | Status yang diketahui | Pemilik |
|---|---|---|---|---|---|
| 1 | `CoreUnavailableTest.kt` | 3 | Mode terdegradasi core tak tersedia | BARU (gelombang ini, worker lain) | A8? tentatif |
| 2 | `SharedCoreWiringTest.kt` | 3 | `MusicTodayApp` shared core (F1/F4/F5) | Belum pernah dieksekusi; statis bersih | A8 |
| 3 | `data/LrcHourLikeTimestampTest.kt` | 6 | `parseLrc` (jam-semu, overflow) | 1 tes baru A8 §4; belum dieksekusi | A1 (audit A8) |
| 4 | `data/LrcParserTest.kt` | 21 | `parseLrc` edge case | T5: bersih (46 asersi LRC tertelusur benar); audit A8 §4: konsisten dgn implementasi | A1 |
| 5 | `data/ParseLrcTest.kt` | 25 | `parseLrc` dasar | T5: bersih; audit A8: konsisten | A1 |
| 6 | `data/PlainLyricsFallbackTest.kt` | 15 | `parsePlainLyrics` / `resolveLyrics` / `RustMusicRepository.lyrics` | Belum dieksekusi; audit A8: konsisten (cek §4) | A1 |
| 7 | `data/local/EntityTest.kt` | 31 | Room entities/DAO (`MusicDatabase`) | 2 GAGAL di run 50933865595 → diperbaiki 65b5f11; **sedang diubah worker lain (+11 tes)** — status pasca-ubah belum diketahui | A7 |
| 8 | `data/local/LibraryTest.kt` | 18 | `LibraryRepository` + Room in-memory | T2: `@RunWith` hilang (prediksi) → sudah ada sekarang; **sedang diubah worker lain (+8 tes)** | A7 |
| 9 | `player/AudioSourceContractTest.kt` | 7 | Kontrak `AudioSource` | Risiko flake: `Thread.sleep(10)` + `CountDownLatch` (baris 121, 129) | A2 |
| 10 | `player/DownloadWorkerTest.kt` | 7 | `DownloadWorker` | T4 A1 (SAM) SUDAH diperbaiki (`object : DownloadUrlProvider`, baris 84/112/245); memakai `runBlocking` (7 tes) | A3 |
| 11 | `player/PlaybackEngineWiringTest.kt` | 8 | Wiring playback engine / `Player` | Statis bersih (audit A8) | A8/A2 |
| 12 | `player/PlayerRepositoryTest.kt` | 48 | `PlayerRepository` | T1: 0 gagal prediksi; satu titik rawan flake: tes `realScheduler` + `CountDownLatch` 2 dtk (baris 826) | A2 |
| 13 | `player/ResolveStreamForSessionTest.kt` | 10 | Resolve stream per sesi | BARU sejak tim 50; belum ada riwayat | A2 |
| 14 | `player/RustDownloadUrlProviderTest.kt` | 16 | `RustDownloadUrlProvider` | T4: bersih kecuali SAM tetangga; belum dieksekusi | A3 |
| 15 | `rust/RustAudioSourceTest.kt` | 10 | `RustAudioSource` / `toStreamInfo()` | BARU (gelombang ini, worker lain); MENUTUP celah T6 (tidak ada tes langsung `RustAudioSource` sebelumnya) | A2? tentatif |
| 16 | `ui/detail/AlbumViewModelTest.kt` | 8 | `AlbumViewModel` | T6 A2 (literal `UInt` → `ULong?`) SUDAH diperbaiki: tidak ada lagi `durationSeconds = <n>u` tanpa `L` | A5 |
| 17 | `ui/detail/ArtistViewModelTest.kt` | 14 | `ArtistViewModel` | Sama seperti #16 | A5 |
| 18 | `ui/detail/MoodsViewModelTest.kt` | 12 | `MoodsViewModel` | Sama seperti #16 | A5 |
| 19 | `ui/detail/PlaylistViewModelTest.kt` | 8 | `PlaylistViewModel` | Sama seperti #16 | A5 |
| 20 | `ui/home/HomeViewModelTest.kt` | 23 | `HomeViewModel` | 5 GAGAL di run 50933865595 (bug aplikasi) → diperbaiki 65b5f11 (Result + getOrThrow); +1 tes oleh worker lain | A4 |
| 21 | `ui/library/LibraryViewModelTest.kt` | 7 | `LibraryViewModel` | 6 GAGAL di run 50933865595 → diperbaiki 65b5f11; **1 GAGAL BARU di run #15, lihat §3**; sedang diubah worker lain | A7 |
| 22 | `ui/navigation/RoutesTest.kt` | 8 | `Routes` / `routeForItem` | Statis bersih; `@RunWith(RobolectricTestRunner)` ada; `Uri.encode` | A8 |
| 23 | `ui/player/LyricsViewModelTest.kt` | 18 | `LyricsViewModel` | Belum ada riwayat gagal | A6 |
| 24 | `ui/player/PlayerViewModelTest.kt` | 53 | `PlayerViewModel` | Kompilasi diperbaiki 04b4392 (`TestDispatcher` bukan `UnconfinedTestDispatcher` sebagai tipe); hang diperbaiki 65b5f11 (tearDown batalkan viewModelScope); `songStream()` sudah bawa `fetchedAtUnix` (baris 193) | A6 |
| 25 | `ui/player/QueueTracksTest.kt` | 6 | `isSongItem` / `toQueueTrack` / `songQueueTracks` | Statis bersih; helper ada di `PlayerViewModel.kt:60-77`; `durationSeconds` sudah `ULong?` (`313uL`) | A6 (audit A8) |
| 26 | `ui/search/SearchCancelTest.kt` | 3 | Pembatalan pencarian `SearchViewModel` | Statis bersih; `collectLatest` + guard `ensureActive()` diuji di 3 skenario | A4 (audit A8) |
| 27 | `ui/search/SearchViewModelTest.kt` | 14 | `SearchViewModel` | Belum ada riwayat gagal | A4 |

Total snapshot: **402 `@Test` / 27 file**. 6 file memakai Robolectric
(`LibraryTest`, `EntityTest`, `DownloadWorkerTest`, `RoutesTest`,
`LibraryViewModelTest`, `SharedCoreWiringTest`); 13 file memakai
`runTest`. Tidak ada lagi file `ApplicationProvider` tanpa `@RunWith`
(0 hasil — masalah T2/T3 sudah tertutup).

## 3. Update log live CI run #15 (dibaca 12:37 WIB via Chrome Malik)

### 3.1 Satu-satunya kegagalan sejauh ini: 1 tes

- **Tes:** `LibraryViewModelTest > init_gagalMemuat_errorBukanCrash`
  — `AssertionError :172`. Pencarian `FAILED` di log = 1 hasil;
  tidak ada tes gagal lain sejauh log terbaca.
- **Catatan penomoran:** baris 172 adalah baris deklarasi `fun`
  tes itu; asersi yang gagal hampir pasti baris 187
  (`assertTrue(state.error?.startsWith("Gagal memuat library:") == true)`),
  karena baris 186 (`assertFalse(state.isLoading)`) sudah dijamin lolos
  oleh `awaitLoaded(vm)` (menunggu `first { !it.isLoading }`).
  Detail asersi persis TIDAK ada di log console — hanya ada di laporan
  XML yang TIDAK diunggah workflow. Jangan klaim baris/pesan pasti
  sebelum XML tersedia.
- **Status pemetaan:** file #21 di tabel di atas → **pemilik A7**.

### 3.2 Diagnosis A8 (hipotesis terkuat, belum terbukti tanpa XML)

Premis tes (komentar baris 173-174): "DB terpisah yang ditutup sebelum
ViewModel dibuat: semua query repository melempar." Premis ini hampir
pasti SALAH untuk Room 2.6.1 + in-memory DB:

1. `Room.inMemoryDatabaseBuilder(...).build()` lalu `close()` — bila DB
   belum pernah dibuka, `close()` adalah no-op (`isOpen()` false);
   bila sudah dibuka, `close()` menutup koneksi SQLite.
2. Query berikutnya memanggil `SupportSQLiteOpenHelper.getWritableDatabase()`,
   yang setelah `close()` MEMBUKA ULANG koneksi. Untuk DB in-memory
   (nama file null) itu berarti DB KOSONG YANG BARU — Room menjalankan
   `onCreate` lagi (tabel dibuat ulang) — query berhasil dan mengembalikan
   list kosong, TANPA exception.
3. Akibatnya `LibraryViewModel.refresh()` sukses dengan data kosong,
   `state.error == null`, dan asersi baris 187 gagal. Ini konsisten
   dengan `AssertionError` (bukan hang, bukan crash).
4. `LibraryViewModel` sendiri TIDAK salah: `catch (e: Exception)` di
   `refresh()` (`LibraryViewModel.kt:78`) selalu memberi prefix
   `"Gagal memuat library: "` bila ada exception yang tertangkap —
   jadi `error` null hanya mungkin bila TIDAK ADA exception sama sekali.

**Perbaikan yang disarankan untuk A7 (jangan melemahkan asersi):**
ganti mekanisme "DB ditutup" dengan sumber gagal yang deterministik,
mis. `openHelperFactory` kustom pada `Room.inMemoryDatabaseBuilder`
yang `getWritableDatabase()`-nya selalu melempar, ATAU fake
`MusicDatabase` yang DAO-nya melempar. Intent tes (error diekspos,
bukan crash) dipertahankan; hanya pemicu gagalnya yang diganti.
A8 TIDAK mengubah file ini — pemiliknya A7 dan file sedang diubah
worker lain saat dokumen ditulis.

### 3.3 Sinyal hang berulang (BELUM terkonfirmasi)

- Step 6 "Unit tests" run #15 sudah **~8 menit** dan log TIDAK maju
  melewati **baris 101** selama beberapa menit — pola SAMA dengan hang
  run 50938905488 (macet 34+ menit setelah baris log 134).
- **Belum bisa dipastikan hang:** aturan macet >30 menit tetap berlaku.
  Catat sebagai **sinyal hang berulang**, bukan vonis hang.
- Bila melewati 30 menit tanpa kemajuan: perlakukan sebagai hang kedua
  dengan pola yang sama (kemungkinan besar satu `runTest` yang tidak
  pernah idle — kandidat yang sudah diketahui: watcher posisi
  `while(true)+delay(500)` di `PlayerViewModel`, yang tearDown-nya
  sudah diperbaiki 65b5f11; bila hang berulang, ada sumber kedua yang
  belum ditemukan — mis. `realScheduler` + `CountDownLatch` di
  `PlayerRepositoryTest:826` atau `Thread.sleep` di
  `AudioSourceContractTest:121`).

### 3.4 Yang masih butuh log CI

- Log lengkap run #15 (semua baris + hasil akhir step 6): untuk
  memastikan apakah hanya 1 kegagalan itu dan apakah hang terkonfirmasi.
- Laporan XML tes (`TEST-*.xml`): TIDAK diunggah workflow — tanpa ini,
  pesan `AssertionError` persis (baris asersi, nilai `error` aktual)
  tidak bisa dipastikan. Rekomendasi: workflow mengunggah
  `app/build/test-results/` sebagai artifact (perubahan workflow =
  wewenang koordinator/Malik, BUKAN worker gelombang ini).
- Bukti lolos untuk 13 tes yang diperbaiki 65b5f11 (EntityTest 2,
  HomeViewModelTest 5, LibraryViewModelTest 6): sejauh ini TIDAK ADA
  di antara mereka yang muncul sebagai FAILED di run #15 — sinyal
  positif awal, belum bukti (run belum selesai).

## 4. Audit statis A8 + perbaikan yang dilakukan

### 4.1 File yang diaudit A8 (di luar pemilik lain)

`LrcParserTest`, `ParseLrcTest`, `LrcHourLikeTimestampTest`,
`PlainLyricsFallbackTest`, `QueueTracksTest`, `SearchCancelTest`,
`RoutesTest`, `SharedCoreWiringTest`, `PlaybackEngineWiringTest`.
Semua ekspektasi LRC diverifikasi ulang terhadap implementasi
`parseLrc` (`MusicRepository.kt:69-117`); semua helper yang diuji
(`isSongItem`, `toQueueTrack`, `songQueueTracks`, `Routes`,
`routeForItem`) diverifikasi ADA di kode main dengan signature yang
cocok. Tidak ada pelemahan asersi di mana pun.

### 4.2 Temuan: overflow `Long` di `parseLrc` (bug produksi laten)

- `min * 60_000` meluap untuk menit 15 digit yang MUAT di `Long`:
  `[999999999999999:00]` menghasilkan `timeMs` NEGATIF, bukan baris
  dilewati. Guard `toLongOrNull()` yang ada hanya menangkap menit
  ≥20 digit. Dihitung eksak: batas aman
  `(Long.MAX_VALUE - 59_999) / 60_000 = 153722867280911`.
- **Perbaikan (komit ini, 2 baris + komentar):**
  `if (min > (Long.MAX_VALUE - 59_999L) / 60_000L) break` di
  `MusicRepository.kt` — tag yang meluap diperlakukan seperti tag tak
  valid lainnya (konsisten dengan perbaikan BUG-SWEEP-B1 untuk
  `NumberFormatException`). Perilaku produksi yang berubah: hanya
  input malformed yang sebelumnya menghasilkan timestamp negatif yang
  salah; tidak ada perilaku valid yang berubah.
- **Tes pengunci (komit ini, +1 tes):**
  `menitSangatBesarYangMeluapLong_barisDilewati` di
  `LrcHourLikeTimestampTest` — `[999999999999999:00]` dan
  `[153722867280912:59.999]` dilewati; batas eksak
  `[153722867280911:59.999]` diterima dengan
  `timeMs = Long.MAX_VALUE - 55_808` (dihitung, bukan ditebak).
- **Belum terbukti lolos:** kompilasi Kotlin + eksekusi tes HANYA bisa
  dibuktikan CI (Gradle rusak di VM ini — socket Java→Java loopback
  mati). A8 menyatakan itu jujur; jangan klaim hijau sebelum CI.

### 4.3 Temuan lain (dicatat, bukan diperbaiki A8)

- `PlayerRepositoryTest:826` — `CountDownLatch` 2 dtk untuk tugas
  10 ms (risiko flake, sudah dicatat T1). Pemilik A2.
- `AudioSourceContractTest:121,129` — `Thread.sleep(10)` +
  `CountDownLatch` (risiko flake). Pemilik A2.
- `DownloadWorkerTest` — 7 tes memakai `runBlocking` (bukan
  `runTest`); bukan bug, tapi konsisten dengan pola lama. Pemilik A3.
- Celah T6 SUDAH ditutup worker lain: `rust/RustAudioSourceTest`
  (10 tes) kini mengunci `RustAudioSource` / `toStreamInfo()`.

## 5. Cara memakai tabel ini saat log lengkap datang

1. Untuk tiap `FAILED` di log: cari nama file di tabel §2 → kolom
   pemilik langsung menunjuk paket perbaikannya (A1–A7).
2. `AssertionError` tanpa pesan → cek kolom "Status yang diketahui":
   bila tes itu pernah gagal dengan sebab yang sama (mis. EntityTest,
   HomeViewModelTest, LibraryViewModelTest di run 50933865595),
   bandingkan dulu dengan perbaikan 65b5f11 sebelum mendiagnosis ulang.
3. Bila log macet >30 menit di satu baris: lihat §3.3 — kandidat hang
   (watcher `PlayerViewModel`, `CountDownLatch` `PlayerRepositoryTest`,
   `Thread.sleep` `AudioSourceContractTest`).
4. Bila muncul file tes yang tidak ada di tabel (gelombang masih
   menambah file): tambahkan baris baru dengan hitungan `grep -c '@Test'`
   dan pemilik sesuai modulnya; jangan ubah baris lama tanpa mencatat
   alasannya.

## 6. Yang masih terbuka

- [ ] Log lengkap + hasil akhir run #15 (koordinator).
- [ ] Konfirmasi hang run #15 (aturan >30 menit) atau bukti selesai normal.
- [ ] Laporan XML tes — tidak diunggah workflow; butuh perubahan
      workflow (koordinator/Malik) agar diagnosis kegagalan berikutnya
      tidak menebak baris asersi.
- [ ] Perbaikan `init_gagalMemuat_errorBukanCrash` — pemilik A7 (§3.2).
- [ ] Pembuktian CI untuk perbaikan overflow `parseLrc` + 1 tes baru (§4.2).
- [ ] Hitungan tabel akan usang selama gelombang jalan — hitung ulang
      saat gelombang selesai dan bekukan angka final di LEDGER.md.
