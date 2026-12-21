# Fix Pass Kotlin — Ringkasan Final (Koordinator)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD akhir fix pass:** `e572954` (draf W7 ditulis pada `0191b88`; koordinator
  memfinalisasi setelah verifikasi akhir — lihat §5). Audit acuan ditulis pada
  `4126baf`; selisih HEAD diperiksa.
- **Tanggal finalisasi:** 2026-12-21 ~03:45 WIB
- **Metode:** baca file yang dirujuk + `grep` bukti; `cargo test` dijalankan
  koordinator (Rust tidak disentuh — **121 passed, 0 failed, 18 ignored**).
  **Gradle TIDAK dijalankan** (rusak di VM ini). **Tidak ada klaim kompilasi
  lolos** — semua vonis "DIPERBAIKI" di bawah berarti "perbaikan tertulis
  sudah ada di HEAD", bukan "terbukti kompilasi hijau". Verifikasi akhir
  tetap butuh `./gradlew :app:testDebugUnitTest` + `:app:assembleDebug`
  (GitHub Actions / mesin lain).

## Ringkasan vonis

| Vonis | Jumlah |
|---|---|
| DIPERBAIKI (semua sudah di HEAD `e572954`; koordinator memverifikasi ulang — §1) | **22 temuan** (§1) |
| BUTUH-LOG-CI (tidak bisa diputus tanpa kompiler/eksekusi) | **8 butir** (§2) |
| SISA (runtime / fitur / keputusan produk — bukan bagian pass kompilasi ini) | **33 butir** (§3) |
| BUKAN-BUG (dengan bukti; mayoritas berupa catatan/celah cakupan) | **2 butir (b) + ±120 catatan (c) yang dikelompokkan** (§4) |
| ERROR-NYATA baru (luput dari semua audit, ditemukan sweep ini) | **0** |

---

## 1. Error kompilasi yang diketahui — DIPERBAIKI

Status per butir: **semua sudah di HEAD `e572954`** (koordinator
memverifikasi ulang tiap butir dengan baca file + grep setelah semua
worker selesai). Tidak ada lagi error kompilasi yang diketahui di
working tree.

| # | Temuan | Bukti perbaikan | Status |
|---|---|---|---|
| 1 | PlaybackService A1 — `onPlay` meng-override sesuatu yang tidak ada (`AUDIT-KOTLIN-PLAYER.md` A1, `PlaybackService.kt:220-224`) | Commit `e572954`: `SessionCallback` ditulis ulang total — `onPlay` hilang; resume tanpa mediaId diteruskan sesi langsung ke player (perilaku Media3 standar). Koordinator baca ulang file + grep: 0 kemunculan sebagai simbol kode | DIPERBAIKI (sudah di HEAD) |
| 2 | PlaybackService A2 — `onPlayFromMediaId` tidak ada di `MediaSession.Callback` (`:225-247`) | Commit `e572954`: diganti `onAddMediaItems` (`PlaybackService.kt:258`, `ListenableFuture<List<MediaItem>>`, resolve di executor single-thread `"playback-resolve"` via seam baru `PlayerRepository.resolveStreamForSession` (`PlayerRepository.kt:320`)); jalur error I2 dipertahankan (log + `playbackError` + pause + `future.setException`) | DIPERBAIKI (sudah di HEAD) |
| 3 | PlaybackService A3 — `onPause` (`:250-253`) | Commit `e572954`: diganti `SessionPlayer.pause()` (`:324`, `ForwardingPlayer`) → `repository.pause()` + `super.pause()` | DIPERBAIKI (sudah di HEAD) |
| 4 | PlaybackService A4 — `onStop` (`:255-263`) | Commit `e572954`: diganti `SessionPlayer.stop()` → `repository.stop()` (batalkan sleep timer, #15) + `stopSelf()` + `super.stop()` | DIPERBAIKI (sudah di HEAD) |
| 5 | PlaybackService A5 — `setCallback` 2 argumen, overload tidak ada (`:80-82`) | Commit `e572954`: kini `.setCallback(SessionCallback(repository, executor))` satu argumen (`:97`); `HandlerThread("playback-session")` + `callbackThread` dihapus, diganti `resolveExecutor` | DIPERBAIKI (sudah di HEAD) |
| 6 | PlaybackService A6 — `SessionResult.RESULT_ERROR` tidak ada (`:246`) | Commit `e572954`: hilang sebagai kode; kegagalan kini `future.setException(e)` (`:284`). Sisa penyebutan hanya di KDoc/komentar yang menjelaskan API lama (`:233,279`) | DIPERBAIKI (sudah di HEAD) |
| 7 | Build config B1 — Compose Compiler 1.5.15 vs Kotlin 2.1.0, plugin Compose tidak diterapkan (`AUDIT-KOTLIN-NAV.md` B1, `AUDIT-KOTLIN-LIBRARY.md` B1, `FINAL-REVIEW-3.md` FR3-05) | Commit `21eb5be`: plugin `org.jetbrains.kotlin.plugin.compose` 2.1.0 diterapkan di `build.gradle.kts` + `app/build.gradle.kts`; blok `composeOptions { kotlinCompilerExtensionVersion = "1.5.15" }` dihapus | DIPERBAIKI (sudah di HEAD) |
| 8 | Build config B2 — `androidx.core:core-ktx` dipakai tapi tidak dideklarasi (`AUDIT-KOTLIN-NAV.md` B2, FR3-06; `MainActivity.kt:28,172`) | Commit `21eb5be`: `implementation("androidx.core:core-ktx:1.13.1")` ditambah di `app/build.gradle.kts` | DIPERBAIKI (sudah di HEAD) |
| 9 | Extension fully-qualified tanpa receiver — `com.musictoday.data.smallThumbnail()` (`AUDIT-KOTLIN-NAV.md` A1, `AUDIT-KOTLIN-PLAYER.md` B1, `AUDIT-KOTLIN-PLAYER-UI.md` B1; `PlayerViewModel.kt:68`) | Commit `21eb5be`: `import com.musictoday.data.smallThumbnail` (`PlayerViewModel.kt:7`) + `coverUrl = smallThumbnail()?.url` (`:69`). Grep-sweep §6 butir 3: **0 sisa** pemanggilan fully-qualified | DIPERBAIKI (sudah di HEAD) |
| 10 | `SongStream` tanpa `fetchedAtUnix` + literal `UInt` untuk field `ULong(?)` (`REVIEW-TEST-BRIDGE.md` A1, `REVIEW-TEST-VIEWMODEL.md` A1; `PlayerViewModelTest.kt:150-165`) | Commit `f0780b3`: `fetchedAtUnix = 0uL` (`:165` — terverifikasi ada), `313u`→`313uL`, `21540u`→`21540uL`, `152514u`→`152514uL` | DIPERBAIKI (sudah di HEAD) |
| 11 | Literal `UInt` untuk `MusicItem.durationSeconds: ULong?` di 4 file tes (`REVIEW-TEST-BRIDGE.md` A2) | Commit `f0780b3`: `ArtistViewModelTest.kt:71` `313uL`, `AlbumViewModelTest.kt:70` `313uL`, `PlaylistViewModelTest.kt:70` `280uL`, `QueueTracksTest.kt:26,75` `180uL`/`313uL`. Grep-sweep §6 butir 6: **0 sisa** literal `313u`/`280u`/`180u` tanpa `L` | DIPERBAIKI (sudah di HEAD) |
| 12 | SAM pada interface biasa — `DownloadUrlProvider { FAKE_URL }` (`REVIEW-TEST-DOWNLOAD.md` A1; `DownloadWorkerTest.kt:108`) | Commit `1b99101`: diubah ke `object : DownloadUrlProvider { override fun getDownloadUrl(...) = FAKE_URL }` (`:112-114`); komentar KDoc `DownloadWorker.kt:49-50` diperbaiki (klaim SAM salah dicabut) | DIPERBAIKI (sudah di HEAD) |
| 13 | `LibraryTest` tanpa runner Robolectric — 10 tes gagal di `setUp` (`REVIEW-TEST-LIBRARY.md` A1; `LibraryTest.kt:18,40-46`) | Commit `fcad1fe`: `@RunWith(RobolectricTestRunner::class)` + import ditambahkan | DIPERBAIKI (sudah di HEAD) |
| 14 | `LibraryViewModelTest` tanpa runner Robolectric — 7 tes gagal di `setUp` (`REVIEW-TEST-VIEWMODEL.md` A4; `LibraryViewModelTest.kt:33,55-63`) | Commit `fcad1fe`: `@RunWith(RobolectricTestRunner::class)` + import ditambahkan | DIPERBAIKI (sudah di HEAD) |
| 15 | Assertion urutan favorit salah (`REVIEW-TEST-VIEWMODEL.md` A5; `LibraryViewModelTest.kt:136`) | Commit `fcad1fe`: diubah ke `assertEquals(listOf(songB, songA), ...)` + komentar `ORDER BY addedAt DESC` | DIPERBAIKI (sudah di HEAD) |
| 16 | `PlayerViewModelTest` A2 — premis "antrean `FakeAudioSource` habis" kedaluwarsa sejak Fix Pass 3 (`REVIEW-TEST-VIEWMODEL.md` A2) | Commit `0191b88`: tes ditulis ulang dengan `FailingAudioSource` baru (getAudio melempar `IOException` hanya untuk `"song-2"`, `retryDelayMillis = 0`); komentar premis lama diperbarui | DIPERBAIKI (sudah di HEAD) |
| 17 | `PlayerViewModelTest` A3 — `audioSource.calls` diharapkan `["song-1"]`, nyatanya kosong (`REVIEW-TEST-VIEWMODEL.md` A3) | Commit `0191b88`: ekspektasi diubah ke `assertTrue(audioSource.calls.isEmpty())` (`:808`) | DIPERBAIKI (sudah di HEAD) |
| 18 | Rute lirik bisa dibangun dengan `songId` kosong → crash runtime (`AUDIT-KOTLIN-NAV.md` B3; `NavGraph.kt:326-329`) | Commit `fcad1fe` (W6): guard `if (s.songId.isNotBlank())` sebelum `navigate(Routes.lyrics(…))` | DIPERBAIKI (sudah di HEAD) |
| 19 | Risiko fatal startup: `workManagerConfiguration` membaca `lateinit var` sebelum `onCreate()` (`AUDIT-KOTLIN-DOWNLOAD.md` B-1; `FINAL-REVIEW-3.md` FR3-04) | Commit `23a424b`: auto-init WorkManager dimatikan di manifest (`tools:node="remove"` pada `androidx.startup.InitializationProvider`) + KDoc pengaman di `MusicTodayApp.kt:98-104`. Catatan: ini perbaikan atas temuan runtime, bukan error kompilasi — tetap dicatat di §1 karena sudah dikerjakan | DIPERBAIKI (sudah di HEAD) |
| 20 | `PlayerViewModelTest` B1/B2/B4 — assertion langsung setelah `emit()`/`reportPlaybackError` tanpa `runCurrent`; dispatcher tidak terikat `testScheduler` (`REVIEW-TEST-VIEWMODEL.md` B1/B2/B4) | Commit `0191b88`: `runCurrent()` disisipkan setelah tiap `emit()` dan `reportPlaybackError()`; helper `newViewModel*` jadi extension `TestScope` dengan `UnconfinedTestDispatcher(testScheduler)` (pola `HomeViewModelTest`) | DIPERBAIKI (sudah di HEAD) |

Catatan §1:

- Butir 7–20 sudah diperbaiki **di HEAD sebelum laporan ini selesai**
  (commit `21eb5be`, `1b99101`, `fcad1fe`, `f0780b3`, `23a424b`, `0191b88`,
  2026-12-20 20:35–20:39 WIB) — audit acuan ditulis pada HEAD `4126baf`,
  sebelum keenam commit itu. Worker build-config / literal-UInt / SAM /
  runner-Library / PlayerViewModelTest pada pass ini tidak perlu mengubah
  apa pun lagi untuk butir tersebut; cukup verifikasi akhir via CI.
- **Butir 1–6 (PlaybackService A1–A6) kini DIPERBAIKI di HEAD `e572954`**
  (commit "Tulis ulang PlaybackService ke pola Media3 (FR3-01)", 2026-12-20
  20:40 WIB). Koordinator memverifikasi sendiri: membaca ulang
  `PlaybackService.kt` penuh + diff `PlayerRepository.kt` (seam baru
  `resolveStreamForSession` + ekstraksi `resolveStream` dari `playInternal`;
  urutan operasi `playInternal` identik — fetch/validasi lalu blok
  `synchronized { setMediaUrl; play }`), dan grep-sweep §6 butir 1–2 kini
  bersih kecuali penyebutan di KDoc/komentar. Yang masih harus dibuktikan
  CI: override `onAddMediaItems` cocok dengan Media3 1.5.0, Guava
  `ListenableFuture`/`SettableFuture` tersedia transitif dari
  `media3-session`, `ForwardingPlayer` + `MediaItem.buildUpon().setUri(String)`
  + `localConfiguration.uri` di 1.5.0, dan `PlaybackEngineWiringTest` +
  `PlayerRepositoryTest` (48 tes) setelah refactor `playInternal`.
  Keterbatasan yang diketahui (dicatat di KDoc, bukan bug baru): tanpa
  `Player.Listener` (FR3-07), bila sesi akhirnya tidak memutar item yang
  sudah di-resolve, `repository.playing` bisa tertinggal `true`; resume
  dari notifikasi tetap tidak menyentuh `repository.playing` (divergensi C1
  yang sudah ada sebelumnya). Komentar usang `AudioSource.kt:67` (menyebut
  HandlerThread "playback-session") ikut diperbaiki koordinator di commit
  finalisasi ringkasan ini.
- `EntityTest.kt` header (klaim "mengikuti pola LibraryTest",
  `REVIEW-TEST-LIBRARY.md` A2) ikut diperbaiki di commit `fcad1fe` (komentar
  diubah menjadi "memakai pola Room in-memory + Robolectric + `runTest`").

---

## 2. BUTUH-LOG-CI — tidak bisa diputus tanpa kompiler/eksekusi

| # | Temuan | Bukti verifikasi | Alasan butuh CI |
|---|---|---|---|
| 1 | `AUDIT-KOTLIN-DATA.md` B1 — validasi Room KSP atas `PlaylistSongPair`/JOIN (`MusicDao.kt:102-114`, `getAllSongsByPlaylist` → `@Embedded SongEntity`) | Query terbaca cocok statis: `SELECT ps.playlistId AS playlistId, s.* … ORDER BY ps.playlistId, ps.position ASC`; `playlistId` bukan kolom `songs` (tanpa tabrakan nama); dipakai `LibraryRepository.kt:88-89`. Tidak ada bukti ketidakcocokan — tetapi aturan KSP (kolom hilang/ambiguitas) hanya diputuskan saat kompilasi | BUTUH-LOG-CI: `./gradlew :app:assembleDebug` (KSP Room) |
| 2 | `AUDIT-KOTLIN-DATA.md` B2 — tipe unsigned UniFFI (`UInt?`/`ULong?`) di pemetaan (`MusicRepository.kt:238,241,261,264` `year?.toInt()`, `trackCount?.toInt()`; `:185-186` `smallThumbnail()`) | Tipe binding cocok (`year: UInt?`, `trackCount: UInt?`, `Thumbnail.width: UInt?`); `UInt?.toInt()` API standar; tidak ada konversi `ULong`→`Long` di lapisan data | BUTUH-LOG-CI: kompilator (konflik overload `toInt()` hanya bisa dipastikan kotlinc) — risiko sangat rendah |
| 3 | `AUDIT-KOTLIN-LIBRARY.md` B2 — sama dengan butir 1 (`PlaylistSongPair` + `@Embedded`) | Sama dengan butir 1; tambahan: `SELECT EXISTS(…) → Boolean` (`MusicDao.kt:36-37`) dan `COALESCE(MAX(…), -1) → Int` (`:81-82,121-122`) juga standar namun baru terverifikasi saat KSP berjalan | BUTUH-LOG-CI: KSP Room |
| 4 | `REVIEW-TEST-DOWNLOAD.md` B1 — Robolectric 4.13 vs `targetSdk`/`compileSdk` 35; pin `@Config` | Terverifikasi: `app/build.gradle.kts` `compileSdk = 35`, `targetSdk = 35`, `robolectric:4.13`. Grep `@Config` di `app/src/test/`: **hanya** `SharedCoreWiringTest.kt:63` `@Config(application = Application::class)` — **tidak ada** `@Config(sdk = …)` di file tes mana pun. Robolectric 4.13 mendukung s.d. API 34 (README tag 4.13); dukungan 35 baru di 4.14 | BUTUH-LOG-CI: saat Gradle pertama jalan, catat SDK yang dipakai Robolectric di log; bila menolak 35 → pin `@Config(sdk = [34])` atau naik ke 4.14+ |
| 5 | `REVIEW-TEST-LIBRARY.md` B3 — `semuaTujuhTabel_adaDiSkema` bisa gagal karena tabel `android_metadata` (`EntityTest.kt:411-432`) | Terverifikasi: assertion `assertEquals(7, count)` dengan filter hanya `sqlite_%`/`room_%`; komentar `:414-415` hanya memperhitungkan `room_master_table` + `sqlite_sequence`, tidak menyebut `android_metadata` | BUTUH-LOG-CI: hanya eksekusi Robolectric yang membuktikan apakah `android_metadata` dibuat (hitungan jadi 8) atau tidak |
| 6 | `REVIEW-TEST-LIBRARY.md` B4 — Robolectric 4.13 vs SDK 35 (sama keluarga dengan butir 4, untuk `EntityTest`/`LibraryTest`) | Sama seperti butir 4 | BUTUH-LOG-CI: eksekusi tes ber-Robolectric pertama |
| 7 | `REVIEW-TEST-LIBRARY.md` B5 — urutan playlist di `getPlaylists()` tidak deterministik bila `createdAt` seri | Terverifikasi: `MusicDao.kt:66` `ORDER BY createdAt DESC`; `createdAt` default `System.currentTimeMillis()` (`PlaylistEntity.kt:34`) — dua playlist yang dibuat dalam milidetik yang sama seri dan urutannya tidak dijamin SQLite | BUTUH-LOG-CI: hanya eksekusi yang menunjukkan apakah seri `createdAt` benar terjadi di tes |
| 8 | Peringatan determinisme (temuan W6 saat verifikasi) — urutan favorit `[songB, songA]` di `LibraryViewModelTest.kt:135` bisa flaky | `FavoriteEntity.addedAt` default `System.currentTimeMillis()` (`FavoriteEntity.kt:13`); tidak ada parameter `addedAt` eksplisit di `addFavorite()`, tidak seperti `addHistory()` (M15). Dua `addFavorite` berurutan bisa mendarat di milidetik yang sama (apalagi di bawah jam Robolectric yang terkontrol) sehingga `ORDER BY addedAt DESC` seri dan urutan tidak terdefinisi | BUTUH-LOG-CI: bila tes `removeFavorite_menghapusDariState` gagal/flaky, perbaikan yang tepat adalah memberi `addFavorite` parameter `addedAt` eksplisit seperti pola `addHistory` — perubahan produksi, di luar pass ini |

---

## 3. SISA — runtime / fitur / keputusan produk (bukan bagian pass kompilasi ini)

Jangan diperbaiki dalam pass ini. Dicatat di sini supaya tidak terlewat dan
tidak diperbaiki asal-asalan.

### 3a. Review tes — perilaku/keputusan produk

| # | Temuan | Bukti/baris |
|---|---|---|
| 1 | `REVIEW-TEST-DOWNLOAD.md` B2 — `requireHttps` memvalidasi URL yang di-trim tapi mengembalikan URL mentah | Terverifikasi: `RustDownloadUrlProvider.kt:66` `java.net.URI(url.trim())`, `:73` `return url` (tanpa trim). **JANGAN diperbaiki di pass ini** — keputusan perilaku (trim saat return vs tolak). Tidak ada tes URL ber-padding spasi |
| 2 | `REVIEW-TEST-DOWNLOAD.md` B3 — jalur gagal-provider meng-hardcode `.opus` di `fail()` | Terverifikasi: `DownloadWorker.kt:127` `fail(songId, File(downloadsDir, "$safeId.opus"), …)`; guard M11 di `fail()` (`:258-261`) mengevaluasi file `.opus` yang ditebak, bukan file sebenarnya. Skenario COMPLETED `.mp3` → provider gagal → baris tertimpa FAILED sementara file bagus tetap ada. Perlu keputusan produk + tes dulu |
| 3 | `REVIEW-TEST-LRC.md` B1 — klaim "format jam tidak dipahami" terlalu luas: `[01:02:03]` ter-parse sebagai `mm:ss:ff` | Terverifikasi: regex `MusicRepository.kt:70` `\[(\d+):(\d+)(?:[.:](\d+))?\]` menerima `:` sebagai pemisah fraksi → `[01:02:03]` = 62_030 ms; hanya 4 komponen `[01:00:00.00]` yang dilewati. Keputusan produk: kunci perilaku saat ini dengan tes, atau ubah regex |
| 4 | `REVIEW-TEST-LRC.md` B2 — angka raksasa melempar `NumberFormatException` | Terverifikasi: `MusicRepository.kt:80` `seconds.toInt()` dieksekusi **sebelum** cek `sec >= 60` (`:81`); `minutes.toLong()` `:88` juga bisa melempar. Satu baris rusak menggagalkan seluruh lirik (fallback plain tidak tercapai). Keputusan produk: baris dilewati vs throw |
| 5 | `REVIEW-TEST-PLAYER-REPO.md` B1 — satu-satunya tes waktu-nyata bisa flake saat mesin sibuk | Terverifikasi: `PlayerRepositoryTest.kt:818-833` `latch.await(2, SECONDS)` untuk tugas 10 ms. Risiko rendah; bukan kegagalan |
| 6 | `REVIEW-TEST-PLAYER-REPO.md` B2 — `FakeScheduler.cancelled` bersifat sticky | Terverifikasi: `PlayerRepositoryTest.kt:71-95` — `cancelled` di-set `true` oleh handle cancel (`:82-86`) dan tidak pernah di-reset saat `schedule()` lagi (`:78-81`). Jebakan bagi penulis tes berikutnya |
| 7 | `REVIEW-TEST-PLAYER-REPO.md` B3 — perilaku produksi ambigu saat lagu di luar antrean diputar lalu `next()` | Terverifikasi: `PlayerRepository.kt:330-336` (`playInternal`) — `orderPos` hanya diperbarui `if (idx >= 0)`; bila `songId` tidak ada di antrean, `orderPos` dibiarkan stale. Perlu keputusan produk (`orderPos = -1` vs dipertahankan), bukan sekadar tes |
| 8 | `REVIEW-TEST-VIEWMODEL.md` B5 — `CancellationException` Home: interaksi anak `async` belum teruji | Terverifikasi ada tesnya: `HomeViewModelTest.kt:263` `` `CancellationException tidak diubah menjadi Error` ``. Penalaran benar (`HomeViewModel.kt:74-79,103-105,121-135`); urutan pembatalan tiga `async` paralel hanya bisa dibuktikan eksekusi |
| 9 | `REVIEW-TEST-VIEWMODEL.md` B6 — `SearchCancelTest`: ketepatan batas debounce 300 ms | Terverifikasi: `SearchCancelTest.kt:154,160,195,204,238,242` `advanceTimeBy(300)` dan `:165,212,246` `advanceTimeBy(1_000)` — skenario konsisten di atas kertas; presisi virtual-time hanya bisa dibuktikan eksekusi |
| 10 | `REVIEW-TEST-BRIDGE.md` B1 — fake `MusicToday(NoPointer)`: method tak ter-override akan NPE | Terverifikasi mekanismenya: `musictoday_core.kt:1574-1578` konstruktor `NoPointer` mengisi `pointer = null`; `:1648-1650` `uniffiClonePointer()` memakai `pointer!!`. Fake `SharedCoreWiringTest` hanya meng-override `audio` (`:72`), `download` (`:93`), `fallbackActive` (`:133`); `RustDownloadUrlProviderTest` hanya `download()`; `PlainLyricsFallbackTest` hanya `lyrics()`. Saat ini tidak ada jalur tes yang memanggil method tak ter-override → bukan kegagalan saat ini |
| 11 | `REVIEW-TEST-BRIDGE.md` B2 — `SharedCoreWiringTest` TIDAK membuktikan `newWithCache` dipakai produksi | Terverifikasi: header tes `:33-40` mengakui sendiri pembuktian "tidak langsung"; `MusicTodayApp.kt:83-96` memanggil `newWithCache` + fallback. Celah cakupan, bukan kegagalan |
| 12 | `REVIEW-TEST-BRIDGE.md` B3 — assertion urutan panggilan rapuh terhadap prefetch masa depan | Terverifikasi: `SharedCoreWiringTest.kt:176` `assertEquals(listOf("song-a", "song-b"), fake.audioCalls)` (dan `:199` untuk `"song-d"`). Benar hari ini; pecah bila `onCreate` kelak prefetch `audio()` |
| 13 | `REVIEW-TEST-BRIDGE.md` B4 — dua assertion bergantung pada konstanta tes, bukan perilaku produksi | Terverifikasi: `RustDownloadUrlProviderTest.kt:206-214` (`assertFalse(url.contains("opus"))`) mengunci isi `PROXY_URL`, bukan kontrak provider |
| 14 | `REVIEW-TEST-BRIDGE.md` B5 — `AudioSourceContractTest` menguji fake, bukan `RustAudioSource` | Terverifikasi: grep `RustAudioSource|toStreamInfo` di `app/src/test/` = **0 hasil** di luar komentar (`SharedCoreWiringTest.kt:193`, `AudioSource.kt:84`). Klaim thread-safety hanya terbukti untuk lambda fake |

### 3b. Audit Kotlin — runtime/fitur/keputusan produk

| # | Temuan | Bukti/baris |
|---|---|---|
| 15 | `AUDIT-KOTLIN-DETAIL.md` B1 — Moods tidak terjangkau sama sekali (fitur mati) | Terverifikasi: grep `Moods` di `NavGraph.kt` + `MainActivity.kt` = 0; grep `MoodsScreen\|MoodsViewModel` di `app/src/main/java/` di luar `ui/detail/Moods*.kt` = 0; `Routes` (`NavGraph.kt:83-99`) tanpa `MOODS` |
| 16 | `AUDIT-KOTLIN-DETAIL.md` B2 — ID detail tidak di-encode; destinasi detail tanpa `navArgument` | Terverifikasi: `NavGraph.kt:87-89` `artist/album/playlist(id) = "…/$id"` mentah (bandingkan `player()` `:91-93` dan `lyrics()` `:95-97` yang meng-encode); `navArgument` hanya ada untuk PLAYER (`:285-292`) dan LYRICS (`:341-343`), bukan ARTIST/ALBUM/PLAYLIST (`:243,256,269`) |
| 17 | `AUDIT-KOTLIN-DETAIL.md` B3 — `MoodsViewModel.retry()` berpacu antara dua coroutine | Terverifikasi: `MoodsViewModel.kt:95-101` — `loadMoods()` lalu `selectMood(selected)` masing-masing `scope.launch` tanpa menunggu |
| 18 | `AUDIT-KOTLIN-DETAIL.md` B4 — error `loadMoods()` hilang bila daftar sudah terisi & belum ada mood terpilih | Terverifikasi: `MoodsScreen.kt:44-53` — error hanya tampil bila `moods.isEmpty()`; bila tidak, jatuh ke `MoodsContent` yang hanya menampilkan error di dalam blok `selectedMood` |
| 19 | `AUDIT-KOTLIN-DETAIL.md` B5 — antrean Album/Playlist tanpa filter `isSongItem` | Terverifikasi: `AlbumScreen.kt:53` dan `PlaylistScreen.kt:53` `album/playlist.tracks.map { it.toQueueTrack() }` tanpa filter (bandingkan `artistSongQueue` via `songQueueTracks`) |
| 20 | `AUDIT-KOTLIN-DETAIL.md` B6 — antrean sekali-pakai hilang saat player dibuka via MiniPlayer/back-stack | Terverifikasi: `PendingQueueState.take()` (`NavGraph.kt:143-149`) mengosongkan antrean setelah satu ambil; `MainActivity.kt:224-228` MiniPlayer bernavigasi tanpa menyentuh `pendingQueue` |
| 21 | `AUDIT-KOTLIN-DOWNLOAD.md` B-2 — pembatalan coroutine sejati tidak mencatat CANCELLED dan tidak menghapus parsial | Terverifikasi: `DownloadWorker.kt:217-220` `catch (e: CancellationException) { throw e }` tanpa `fail()`; baris DB macet DOWNLOADING, parsial tetap di disk |
| 22 | `AUDIT-KOTLIN-DOWNLOAD.md` B-3 — `fail()` jalur provider-gagal hanya menghapus parsial `.opus` | Sama dengan butir 2 di §3a (`DownloadWorker.kt:127`); parsial `.mp3` yatim selamanya |
| 23 | `AUDIT-KOTLIN-DOWNLOAD.md` B-4 — resume 206 tidak memvalidasi `Content-Range`; `contentLength() == -1` merusak `totalSize` | Terverifikasi: `DownloadWorker.kt:165-169` `totalSize = downloadedSize + body.contentLength()` tanpa baca header `Content-Range`; `-1` → progres melompat ke 100% |
| 24 | `AUDIT-KOTLIN-DOWNLOAD.md` B-5 — `fail()` selalu `Result.failure()`, bahkan untuk CANCELLED | Terverifikasi: `DownloadWorker.kt:289` `return Result.failure()` tanpa membedakan `status`; DB berkata CANCELLED sementara WorkManager mencatat FAILED |
| 25 | `AUDIT-KOTLIN-NAV.md` C1 — Moods yatim (sama dengan butir 15) | Sama dengan butir 15 (duplikasi antar-audit, bukan temuan baru) |
| 26 | `AUDIT-KOTLIN-NAV.md` C2 — tap playlist di Library tidak ke mana-mana (callback default no-op) | Terverifikasi: `LibraryScreen.kt:63` `onPlaylistClick = {}` dan `:127` pemakaian; `NavGraph.kt:238-241` tidak meneruskan `onPlaylistClick` |
| 27 | `FINAL-REVIEW-3.md` FR3-07 — tidak ada `Player.Listener` di ExoPlayer; error pemutaran tidak pernah diamati | Terverifikasi: grep `addListener|Player.Listener` di `app/src/main/java/com/musictoday/player/` = 0 hasil (hanya `MediaController` di MainActivity). Perbaikan: pasang listener (`onPlayerError` → `playbackError`, `onIsPlayingChanged` → sinkronkan `playing`) + jadikan sumber sinyal STATE_ENDED |
| 28 | `FINAL-REVIEW-3.md` FR3-10 — `PlaybackService.setSleepTimer` mati + `PlayerRepository.close()` mati + ExoPlayer tidak pernah di-release | Terverifikasi: `PlaybackService.kt:125` `setSleepTimer` ada tapi tidak ada pemanggil di `app/src/main/` (grep hanya menemukan definisi); `PlayerRepository.close()` tidak dipanggil siapa pun; `exoPlayer.release()` hanya muncul di komentar (`PlaybackService.kt:40,115`), bukan panggilan. `mediaSession?.release()` (`:117`) ada — itu bukan release ExoPlayer |
| 33 | Keterbatasan rewrite PlaybackService (FR3-01, dicatat W1 + koordinator) — `repository.playing` bisa tertinggal `true` bila sesi tidak memutar item yang sudah di-resolve; resume dari notifikasi tidak menyentuh `repository.playing` (divergensi C1 lama) | Terverifikasi di KDoc `PlayerRepository.resolveStreamForSession` (`PlayerRepository.kt:320-335`) dan `PlaybackService.kt` — tanpa `Player.Listener` (FR3-07, di luar pass ini) ini sinkronisasi terbaik yang ada. Bukan regresi: divergensi C1 sudah ada sebelum rewrite | SISA — butuh Player.Listener (FR3-07) untuk sinkronisasi penuh |
| 29 | `FINAL-REVIEW-3.md` FR3-11 — jalur unduhan B-2–B-5 | Sama dengan butir 21–24 (ringkasan FR3 atas audit download) |
| 30 | `FINAL-REVIEW-3.md` FR3-12 — antrean album/playlist tak terfilter + antrean sekali-pakai hilang | Sama dengan butir 19–20 (ringkasan FR3 atas DETAIL B5/B6) |
| 31 | `FINAL-REVIEW-3.md` FR3-13 — URL stream jalur fallback Lokal tidak divalidasi `https` (turunan S-05) | `PlayerRepository.kt:314-316` hanya `require(url.isNotBlank())`; `local.rs` `parse_player_response` tanpa `require_https_url`. Perbaikan di Rust (`core/`) — di luar kewenangan pass Kotlin ini |
| 32 | `FINAL-REVIEW-3.md` FR3-14 — S-01: perilaku TLS di perangkat nyata tidak berubah — hanya dokumentasinya yang jujur | Trust anchor webpki-roots 1.0.12 beku; tanpa pinning; tanpa `rustls-platform-verifier`; uji TLS di HP nyata belum pernah. Butuh keputusan Malik + uji HP nyata sebelum rilis |

Catatan §3: FR3-04 (B-1 download) dan FR3-05/FR3-06 sudah DIPERBAIKI
(§1 butir 7–8, 19). FR3-08/FR3-09 (dokumen working-tree belum commit) dan
FR3-15/FR3-16 berada di luar cakupan tugas ini dan tidak dimasukkan ke tabel.
NAV B3 (guard rute lirik) sudah DIPERBAIKI (§1 butir 18).

---

## 4. BUKAN-BUG — dengan bukti (catatan & celah cakupan)

### 4a. Butir (b) individual yang terbukti bukan kegagalan

| # | Temuan | Bukti |
|---|---|---|
| 1 | `REVIEW-TEST-LIBRARY.md` B1 — `addHistoryTwice_sameSongOnceWithPlayCount` tidak meng-assert `playCount` | Terverifikasi: `LibraryTest.kt:89-95` hanya meng-assert `getHistory()`; `Song` (`SongEntity.kt:12-19`) tidak punya field `playCount`, jadi increment M4 (`LibraryRepository.kt:44-47`) tidak mungkin diobservasi lewat repository — tes **lolos** tapi tidak mengunci klaim M4. Celah cakupan, bukan kegagalan |
| 2 | `REVIEW-TEST-LIBRARY.md` B2 — `markDownloaded_thenGetDownloads`: separuh fungsi tidak pernah teruji karena lagu tidak dimasukkan ke `songs` | Terverifikasi: `LibraryTest.kt:153-163` tidak memasukkan lagu dulu; `markDownloaded` (`LibraryRepository.kt:116-132`) tidak `insertIfAbsent`, sehingga `UPDATE songs …` (`MusicDao.kt:22-27`) mengenai 0 baris diam-diam. Assertion yang ada (`status == COMPLETED`, `progress == 100`) konsisten dan lolos — tes membuktikan nol hal tentang tabel `songs`. Celah cakupan + prasyarat implisit produksi yang tidak terdokumentasi, bukan kegagalan tes |

### 4b. Catatan (c) — dikelompokkan (bukan error kompilasi; tidak ada yang diperbaiki)

Semua butir (c) di bawah ini sudah dibaca dan dinyatakan **bukan error
kompilasi** oleh audit/review asalnya; sweep ini tidak menemukan bukti yang
membantah vonis itu. Dicantumkan ringkas agar tidak ada yang dikira terlewat.

| Sumber | Isi (ringkas) | Jumlah |
|---|---|---|
| `AUDIT-KOTLIN-DATA.md` C1–C10 | `smallThumbnail()` fallback thumbnail besar; `parseLrc` tag-tak-valid jadi teks literal; menit tidak dibatasi 59; komentar usang `fallbackActive()`; `Song.toEntity()` membuang field; `addFavorite` tidak transaksional; dua ekstensi `smallThumbnail`; `BridgeException` tidak ditangkap di repository; tanpa cache sisi Kotlin; `DownloadStatus` String mentah | 10 |
| `AUDIT-KOTLIN-LIBRARY.md` C1–C12 | Migrasi destruktif v1→v2; 3 tempat tidak atomik; tanpa FK/indeks; wiring playlist lokal mati; `markDownloaded` tanpa `insertIfAbsent`; dead code DAO; `CoroutineScope` sendiri di ViewModel; posisi tidak dinormalisasi; `updatedAt` tak pernah diperbarui; baris unduhan tampil `songId` mentah; `exportSchema = false`; dua `toQueueTrack` | 12 |
| `AUDIT-KOTLIN-DETAIL.md` C1–C10 | Dua `smallThumbnail()`; `repository.song()` tidak ada; `CoroutineScope` sendiri; komentar usang NavGraph; tautan KDoc tak ter-resolve; duplikasi `MusicItemRow`; matriks state kosong/error; `CancellationException` diteruskan benar | 10 |
| `AUDIT-KOTLIN-DOWNLOAD.md` C1–C10 | Tidak ada pemanggil `enqueue()`; file unduhan tidak pernah diputar lokal; `markDownloaded` tidak transaksional; `requireHttps` tak di-trim (lihat §3a butir 1); label `quality` = ekstensi; dokumen lama berkutip baris usang; kerapuhan tes terhadap regenerasi UniFFI; `ExistingWorkPolicy.KEEP` benar; pembatalan tidak menginterupsi `execute()`; resume percaya parsial | 10 |
| `AUDIT-KOTLIN-NAV.md` C3–C11 | Dua `smallThumbnail()` (duplikasi); komentar NavGraph usang; dep tak terpakai (`ui-tooling-preview`, `room-testing`); ID rute tak di-encode; MiniPlayer menumpuk destinasi; `downloadUrlProvider` lateinit tanpa `private set` (seam tes); tema platform; repo tanpa Gradle wrapper; tanpa placeholder/TODO | 9 |
| `AUDIT-KOTLIN-HOME-SEARCH.md` C1–C5 | Moods tak terjangkau (lihat §3b butir 15); `collectAsState()` vs `collectAsStateWithLifecycle()`; `SearchViewModel.retry()` melewati guard `collectLatest`; banner fallback dibaca ulang tiap `load()`; `MusicItemCard`/`MusicItemRow` publik padahal lokal. Audit ini: **0 (a), 0 (b)** | 5 |
| `AUDIT-KOTLIN-PLAYER.md` C1–C14 | Dua jalur kontrol divergen; tanpa `Player.Listener` (§3b butir 29); autoplay STATE_ENDED bergantung Activity hidup; ExoPlayer tak pernah di-release (§3b butir 30); pemanggilan ExoPlayer sambil memegang lock; dua definisi "habis" sleep timer; komentar usang `previous(id)`; residu 2× `audio()`; `getEngine` mengunci audio source; `getAudioValidated` tak dipakai; `LyricsScreen` memanggil `getEngine` dari Composable; `onPlaybackStarted` tak menyala untuk resume dari notifikasi; `setMediaUrl` + `prepare()` tiap lagu; wiring `MusicTodayApp`/manifest OK | 14 |
| `AUDIT-KOTLIN-PLAYER-UI.md` C1–C14 | Callback default `{}` di `PlayerScreen`/`MiniPlayer` (terisi di produksi); parameter `positionMs` `LyricsScreen` tak dipakai produksi; `previous()` via `player.next(peeked)` disengaja; highlight lirik benar; observasi `playbackError` tersambung; wiring STATE_ENDED tersambung; semua tombol terisi; sleep timer tersambung; `positionMs` dipakai benar di 2 tempat; inferensi `positionProvider` berat tapi sah; `catch (Exception)` tak menangkap `Error`; polling lirik tanpa try/catch; tanpa seek bar/progres | 14 |
| `REVIEW-TEST-DOWNLOAD.md` C1–C9 | Assertion di dalam lambda interceptor (redundan); fake `message("OK")` untuk 404; `Content-Range` tak divalidasi; inkonsistensi spasi antar tes; tes sukses tak mengunci kolom DB lain; tanpa tes propagasi error core; varian URL S-05 belum diuji; jalur produksi tanpa tes (M11 tanpa satu pun tes — prioritas tertinggi); parsial lintas-ekstensi yatim | 9 |
| `REVIEW-TEST-LRC.md` C1–C8 | KDoc `LyricsViewModel.kt:48` usang; klaim tumpang tindih header `LrcParserTest` salah; sitasi baris salah (`:39-67` → `:69-97`); duplikasi antar file tes (konsisten, bukan bertentangan); celah cakupan 12 butir; kekuatan tes yang sudah bagus | 8 |
| `REVIEW-TEST-PLAYER-REPO.md` C1–C11 | Komentar "RED (TDD)" basi; `repo.stop()` tak pernah dipanggil langsung; `onPlaybackStarted`/`positionMs` diuji di file lain; fake `AudioSource` melempar `NoSuchElementException`; `setQueue` saat memutar; jalur gagal `next()`/`previous()`; `next` saat tidak memutar; `setSleepTimer` negatif; `setSleepTimer` setelah `shutdownTimers()`; kombinasi URL kosong + basi; setup tanpa coroutine (konfirmasi aman) | 11 |
| `REVIEW-TEST-VIEWMODEL.md` C1–C5 | `FakeAudioSource` order-based menutupi bug URL; `SearchViewModel` mengabaikan `response.success`; celah cakupan per ViewModel; yang sudah diverifikasi benar; catatan proses ("BELUM DIEKSEKUSI") | 5 |
| `REVIEW-TEST-BRIDGE.md` C1–C8 | 0 tes langsung `RustAudioSource`/`toStreamInfo` (celah terbesar); `RustMusicRepository` hanya `audio`/`lyrics`/`isFallbackActive` teruji; 0 tes varian `BridgeException`; `PlaybackEngineWiringTest` konsisten; tes real-`.so` mustahil di JVM (penghindaran via `NoPointer` benar); sinkronisasi `.so`/binding/`bridge.rs` (16 method, 18 record cocok); risiko struktural fake UniFFI; yang diverifikasi benar | 8 |
| `REVIEW-TEST-LIBRARY.md` C1–C14 | Urutan favorit tak diuji dua lagu; parameter `limit` `getHistory()`; tambah-ulang lagu sama; `deletePlaylist` tak meng-assert lagu tetap ada; hapus id tak ada; `getDownloads()` kosong/urutan; kontrak `insertIfAbsent`; atomisitas M4 tak bisa diuji sekuensial; klaim `addedAt` tanpa assert; mapping `DownloadEntity` 7/12 field; nama kolom `artist`/`album` tak diuji skema; tes pinning M9 + versi skema akan gagal bila FK diterapkan (by design); tanpa tes indeks; kualitas penulisan tes yang sudah benar | 14 |

---

## 5. Selisih HEAD audit (4126baf) → HEAD verifikasi (0191b88)

Audit/review acuan ditulis pada HEAD `4126baf`. Antara `4126baf` dan
`0191b88`, enam commit sudah memperbaiki sebagian temuan **sebelum dan
selama** fix pass ini — ditemukan saat verifikasi, bukan oleh worker W7:

- `21eb5be` — "Perbaiki build config Compose + core-ktx + smallThumbnail
  PlayerViewModel" (2026-12-20 20:35 WIB): menutup NAV A1/B1/B2, LIBRARY B1,
  PLAYER B1, PLAYER-UI B1, FR3-05, FR3-06.
- `1b99101` — "Perbaiki error kompilasi SAM di DownloadWorkerTest (A1)":
  menutup REVIEW-TEST-DOWNLOAD A1.
- `fcad1fe` — "Perbaiki runner tes Library + guard rute lirik (W6)":
  menutup REVIEW-TEST-LIBRARY A1/A2, REVIEW-TEST-VIEWMODEL A4/A5, NAV B3.
- `f0780b3` — "Perbaiki literal UInt ke ULong di tes (durationSeconds,
  expiresInSeconds, bitrate) + fetchedAtUnix di PlayerViewModelTest":
  menutup BRIDGE A1/A2 dan VIEWMODEL A1.
- `23a424b` — "Matikan auto-init WorkManager agar tidak crash saat startup
  (FR3-04)": menutup DOWNLOAD B-1 / FR3-04.
- `0191b88` — "Perbaiki PlayerViewModelTest: A2/A3, runCurrent setelah
  emit/error, dispatcher terikat testScheduler": menutup VIEWMODEL A2/A3
  dan B1/B2/B4.
- `e572954` — "Tulis ulang PlaybackService ke pola Media3 (FR3-01)"
  (2026-12-20 20:40 WIB): menutup PLAYER A1–A6 / FR3-01 — `SessionCallback`
  ditulis ulang (`onAddMediaItems` + `ForwardingPlayer`), seam baru
  `PlayerRepository.resolveStreamForSession`, HandlerThread dihapus.
  Koordinator memverifikasi diff-nya sendiri (§1 butir 1–6).
- Finalisasi koordinator (commit menyusul di atas `e572954`): perbaikan
  komentar usang `AudioSource.kt:67` (HandlerThread "playback-session") +
  pembaruan dokumen ini (vonis A1–A6, §2 butir 8, §3b butir 33).

Nomor baris yang dikutip audit acuan sebagian bergeser (mis. `DownloadWorker.kt`
`fail()` kini di `:127`/`:258-289`, `PlayerViewModelTest.kt` `fetchedAtUnix`
di `:165`, assertion A3 kini di `:808`); semua nomor baris di laporan ini
diukur ulang pada HEAD `0191b88` + working tree saat verifikasi.

---

## 6. Grep-sweep sisa (yang mungkin terlewat worker lain)

Dijalankan ulang koordinator 2026-12-21 ~03:45 WIB pada HEAD `e572954`.
Hasil: **bersih** — tidak ada lagi error kompilasi yang diketahui di
mana pun (semua pola di bawah 0 hasil kode; yang tersisa hanya penyebutan
di KDoc/komentar).

| # | Pola sweep | Hasil |
|---|---|---|
| 1 | `RESULT_ERROR` (tanpa `_UNKNOWN`) | **Bersih** — 0 hasil kode; sisa hanya KDoc/komentar `PlaybackService.kt:233,279` yang menjelaskan API lama |
| 2 | `setCallback(` 2-argumen | **Bersih** — satu-satunya pemanggilan adalah `.setCallback(SessionCallback(repository, executor))` (`PlaybackService.kt:97`); sisa penyebutan hanya komentar `:66,94,233` |
| 3 | Pemanggilan extension fully-qualified (`com.musictoday.data.smallThumbnail()`) | **Bersih** — 0 hasil di `app/src/main/` maupun `app/src/test/` (sudah diperbaiki commit `21eb5be`) |
| 4 | Konstruksi `SongStream(` tanpa `fetchedAtUnix` | **Bersih** — satu-satunya konstruksi `SongStream(` di tes: `PlayerViewModelTest.kt:150-165` (ada `fetchedAtUnix = 0uL` di `:165`) dan `SharedCoreWiringTest.kt:74-89` (ada `fetchedAtUnix` di `:87-89`, via `toULong()`). Perhatian: grep `-A12` sempat memotong sebelum baris `fetchedAtUnix` — diverifikasi ulang dengan grep langsung |
| 5 | Pemakaian SAM `DownloadUrlProvider {` | **Bersih** — 0 pemakaian kode; yang tersisa hanya `object : DownloadUrlProvider { … }` (`DownloadWorkerTest.kt:84,112,245`), definisi interface (`DownloadWorker.kt:36`), implementasi class (`RustDownloadUrlProvider.kt:32`), dan komentar yang sudah diperbaiki (`DownloadWorker.kt:49-50`, `DownloadWorkerTest.kt:42`) |
| 6 | Literal `313u` / `280u` / `180u` (tanpa `L`) | **Bersih** — 0 hasil; semua sudah `uL` (`ArtistViewModelTest.kt:71`, `AlbumViewModelTest.kt:70`, `PlaylistViewModelTest.kt:70`, `QueueTracksTest.kt:26,75`, `PlayerViewModelTest.kt:155`, `RustDownloadUrlProviderTest.kt:94`, `SharedCoreWiringTest.kt:79,101`) |
| 7 | Class tes memakai `ApplicationProvider` tanpa `@RunWith` | **Bersih** — 4 file memakai `ApplicationProvider` (`LibraryTest.kt`, `EntityTest.kt`, `DownloadWorkerTest.kt`, `LibraryViewModelTest.kt`) dan keempatnya kini punya `@RunWith(RobolectricTestRunner::class)` (dua di antaranya diperbaiki di working tree pass ini) |

**Tidak ditemukan ERROR-NYATA baru.** Tidak ada file kode/tes yang diubah
oleh worker ini; tidak ada satu pun temuan yang luput dari semua audit yang
memenuhi syarat "perbaiki titik itu saja" dalam tugas.

---

## 7. Yang masih harus dibuktikan (di luar VM ini)

1. **Verifikasi akhir Gradle/CI** untuk semua butir §1 — khususnya
   PlaybackService A1–A6 (sudah diperbaiki di `e572954`, belum terbukti
   kompilasi hijau) dan butir §2 (8 butir, termasuk KSP Room dan SDK
   Robolectric saat `targetSdk = 35`).
2. **Log CI untuk §2** (8 butir): KSP Room atas `PlaylistSongPair`,
   kompilasi `UInt?`/`ULong?`, SDK Robolectric yang dipakai, dan
   determinisme urutan favorit (§2 butir 8).
3. **Keputusan produk §3** (33 butir) — terutama FR3-07 (Player.Listener),
   FR3-10 (ExoPlayer tak pernah di-release), dan B2/B3 unduhan (perilaku
   `requireHttps` + hardcode `.opus`).
