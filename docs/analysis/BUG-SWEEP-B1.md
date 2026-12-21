# Sapu Bug B1 — Sisa 33 Butir §3 FIX-PASS-KOTLIN (butir 1–32)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **Acuan:** `docs/analysis/FIX-PASS-KOTLIN.md` §3 (butir 1–32 milik B1;
  butir 33 milik worker PlaybackService — tidak dikerjakan di sini)
- **Tanggal:** 2026-12-21
- **Metode:** baca file sumber yang dirujuk tiap butir + grep bukti.
  **Gradle TIDAK dijalankan** (rusak di VM ini). Tidak ada klaim kompilasi
  hijau — ground truth adalah log CI. Perbaikan di bawah berarti
  "perbaikan tertulis sudah ada di working tree", bukan "terbukti kompil".

## Ringkasan vonis

| Vonis | Jumlah |
|---|---|
| (a) DIPERBAIKI | **9** (5 oleh B1, 4 oleh worker FR3-11 bersamaan — lihat catatan tumpang-tindih) |
| (b) KEPUTUSAN PRODUK / butuh jawaban Malik / milik worker lain / di luar kewenangan | **11** |
| (c) BUKAN-BUG | **10** |
| Duplikat (vonis mengikuti butir primernya) | **2** (butir 29, 30) |
| **Total** | **32** |

### Catatan tumpang-tindih (penting untuk koordinator)

Gelombang datar ini tumpang-tindih dengan worker lain di file yang sama
**sebelum B1 selesai**: worker FR3-11 sudah memperbaiki butir 2, 21, 22, 23
di `DownloadWorker.kt` (belum commit saat B1 menulis laporan ini — masih
di working tree, bersama perubahan B1), dan worker FR3-12 sudah mengubah
`AlbumScreen.kt` / `PlaylistScreen.kt` ke `songQueueTracks` (butir 19,
tanpa pemetaan ulang indeks — B1 melengkapinya, lihat butir 19).
B1 TIDAK menimpa perubahan mereka: edit B1 yang gagal karena wilayahnya
sudah berubah dibaca ulang dan digabungkan (butir 24 menempel pada
perbaikan B-2 mereka; butir 19 menempel pada filter B5 mereka).
Koordinator harap memeriksa `git log`/`git diff` per commit — commit B1
hanya berisi hunk B1 (lihat § "Commit").

Perubahan lain di working tree saat laporan ini ditulis (BUKAN milik B1,
jangan dikaitkan dengan sapu ini): `docs/GRADLE-GATE-LOG.md`,
`core/src/local.rs`, `core/tests/audio_snapyt_client.rs`,
`core/tests/domain_switch_loopback.rs`, `core/tests/fallback_domain.rs`.

## Tabel vonis per butir

| # | Vonis | Bukti (file:baris, diukur ulang di working tree) | Tindakan |
|---|---|---|---|
| 1 | (a) DIPERBAIKI | `player/RustDownloadUrlProvider.kt:66` validasi `URI(url.trim())`, `:73` dulu `return url` mentah — nilai yang divalidasi ≠ nilai yang dipakai | `return url.trim()` (commit B1-1) |
| 2 | (a) DIPERBAIKI — oleh worker FR3-11 | `player/DownloadWorker.kt:128` jalur gagal-provider memanggil `fail(..., File(downloadsDir, "$safeId.opus"), ...)`; guard M11 di `fail()` dulu hanya mengecek file tebakan itu. Perbaikan di working tree (belum commit): `fail()` kini memakai `filePath` tercatat di DB (`completeFile`) untuk cek lengkap + menghapus parsial `$safeId.*` lain | B1 tidak mengubah lagi; vonis dicatat di sini supaya tidak dobel |
| 3 | (b) KEPUTUSAN PRODUK | `data/MusicRepository.kt:70` regex `\[(\d+):(\d+)(?:[.:](\d+))?\]` menerima `:` sebagai pemisah fraksi → `[01:02:03]` = 62_030 ms. Tiga tafsir mungkin (mm:ss:ff seperti sekarang, hh:mm:ss = 3_723_000 ms, atau tag tak valid → baris dilewati) — ketiganya mengubah perilaku lirik yang tampil. Butuh jawaban Malik + tes pengunci (file tes milik worker tes). **Perkembangan saat laporan ditulis:** worker tes sudah menulis `app/src/test/java/com/musictoday/data/LrcHourLikeTimestampTest.kt` (belum commit) yang MENGUNCI perilaku saat ini (`[01:02:03]` → 62_030 ms) — yakni opsi "kunci perilaku dengan tes" dari dokumen acuan. B1 tidak mengubah vonis ini menjadi (a): keputusan mengunci (bukan mengubah) sudah diambil worker tes; Malik masih bisa membatalkannya | Tidak diubah (produksi); penguncian oleh worker tes |
| 4 | (a) DIPERBAIKI | `data/MusicRepository.kt:80-93` (sebelum perbaikan): `seconds.toInt()`, `minutes.toLong()`, `fraction.toInt()` tanpa guard — satu baris berangka raksasa melempar `NumberFormatException` keluar `parseLrc`, `resolveLyrics` tanpa try/catch → seluruh lirik gagal, fallback plain tak tercapai | `toIntOrNull()`/`toLongOrNull()` + `?: break` — tag meluap diperlakukan seperti tag tak valid lain (seperti `sec >= 60`): baris dilewati, lirik lain tetap jalan (commit B1-1) |
| 5 | (c) BUKAN-BUG (produksi) | `PlayerRepositoryTest.kt:818-833` (hanya file tes): `latch.await(2, SECONDS)` untuk tugas 10 ms — margin 200×; risiko flake hanya bila mesin CI sangat sibuk. Bukan bug produksi; tidak ada yang bisa diperbaiki di `app/src/main/` | Tidak diubah; bila flake di CI, naikkan timeout di tes (worker tes) |
| 6 | (c) BUKAN-BUG (produksi) | `PlayerRepositoryTest.kt:71-95` (hanya file tes): `FakeScheduler.cancelled` di-set `true` oleh handle cancel (`:82-86`) dan tidak di-reset saat `schedule()` lagi (`:78-81`) — jebakan bagi penulis tes berikutnya, bukan kegagalan saat ini | Tidak diubah (file tes milik worker tes); dicatat sebagai jebakan |
| 7 | (b) KEPUTUSAN PRODUK + file di luar kewenangan B1 | `player/PlayerRepository.kt:387` `playInternal`, `:397` `if (idx >= 0) orderPos = ...` — lagu di luar antrean membiarkan `orderPos` stale; `next()` lalu melompat dari posisi lama. Perlu keputusan produk (`orderPos = -1` vs dipertahankan) DAN file ini milik worker PlaybackService | Tidak diubah |
| 8 | (c) BUKAN-BUG — butuh bukti eksekusi | `ui/home/HomeViewModel.kt:74-79,103-105,121-135`: `CancellationException` dilempar ulang di `load()` maupun `loadExtraSections`; tesnya ada (`HomeViewModelTest.kt:263`). Penalaran benar di atas kertas; urutan pembatalan tiga `async` paralel hanya bisa dibuktikan eksekusi | Tidak diubah; butuh log CI |
| 9 | (c) BUKAN-BUG — butuh bukti eksekusi | `SearchCancelTest.kt:154,160,195,204,238,242` `advanceTimeBy(300)` + `:165,212,246` `advanceTimeBy(1_000)` di `runTest` (virtual time — deterministik di JVM); skenario konsisten di atas kertas | Tidak diubah; butuh log CI |
| 10 | (c) BUKAN-BUG | `SharedCoreWiringTest.kt:67-72,93,133` fake `MusicToday(NoPointer)` hanya meng-override `audio`/`download`/`fallbackActive`; `musictoday_core.kt:1648-1650` `uniffiClonePointer()` memakai `pointer!!` — method tak ter-override akan NPE. Tapi: tidak ada jalur tes yang memanggil method tak ter-override → bukan kegagalan saat ini | Tidak diubah |
| 11 | (c) BUKAN-BUG (celah cakupan) | `SharedCoreWiringTest.kt:33-40` header tes mengakui sendiri pembuktian "tidak langsung"; `MusicTodayApp.kt:100` memanggil `newWithCache` + fallback. Tes tidak membuktikan wiring produksi — celah cakupan, bukan kegagalan | Tidak diubah |
| 12 | (c) BUKAN-BUG | `SharedCoreWiringTest.kt:176,199` `assertEquals(listOf("song-a", "song-b"), fake.audioCalls)` — benar hari ini; rapuh bila `onCreate` kelak prefetch `audio()`. Kerapuhan tes masa depan, bukan bug kini | Tidak diubah |
| 13 | (c) BUKAN-BUG | `RustDownloadUrlProviderTest.kt:206-214` `assertFalse(url.contains("opus"))` mengunci isi `PROXY_URL` (konstanta tes), bukan kontrak provider | Tidak diubah |
| 14 | (c) BUKAN-BUG (celah cakupan) | grep `RustAudioSource\|toStreamInfo` di `app/src/test/` = 0 hasil di luar komentar (`SharedCoreWiringTest.kt:193`, `AudioSource.kt:84`). `AudioSourceContractTest` menguji fake, bukan `RustAudioSource` — klaim thread-safety hanya terbukti untuk fake | Tidak diubah |
| 15 | (b) KEPUTUSAN PRODUK | grep `Moods\|MoodsScreen\|MoodsViewModel` di `NavGraph.kt` + `MainActivity.kt` = 0; `Routes` (`NavGraph.kt:83-99`) tanpa `MOODS`. Layar + ViewModel + repository sudah lengkap tapi tidak terjangkau — fitur mati. Menghubungkannya ke nav (tambah rute + BottomNav) adalah keputusan rilis, bukan perbaikan bug: belum diputuskan Malik apakah Moods dikirim di v1.0.0 | Tidak diubah |
| 16 | (a) DIPERBAIKI | `ui/navigation/NavGraph.kt:87-89` `artist/album/playlist(id)` mentah (bandingkan `player()`/`lyrics()` yang meng-encode); `navArgument` hanya untuk PLAYER/LYRICS. Id YouTube biasa (`UC…`, `PL…`, `MPRE…`) tidak mengandung karakter rute, jadi encode adalah no-op untuk rute yang sudah ada — dan tes `RoutesTest.kt:56-58` (`"artist/UC123"` dst.) tetap lolos | `Uri.encode(id)` di ketiga helper + `navArgument("id")` eksplisit untuk ARTIST/ALBUM/PLAYLIST (commit B1-2) |
| 17 | (b) KEPUTUSAN PRODUK (ikut butir 15) | `ui/detail/MoodsViewModel.kt:95-101` `retry()` memanggil `loadMoods()` lalu `selectMood(selected)` — masing-masing `scope.launch` tanpa menunggu, jadi `selectMood` bisa jalan sebelum daftar mood selesai dimuat. Balapan nyata, TAPI di fitur mati (butir 15): memperbaikinya sebelum Moods diputuskan dikirim adalah kerja sia-sia; bila Moods dikirim, perbaikannya adalah `retry()` menunggu `loadMoods()` (jadikan `loadMoods()` suspend / `join()`) | Tidak diubah |
| 18 | (b) KEPUTUSAN PRODUK (ikut butir 15) | `ui/detail/MoodsScreen.kt:44-53`: error hanya tampil bila `moods.isEmpty()`; bila daftar sudah terisi & belum ada mood terpilih, error jatuh ke `MoodsContent` yang hanya menampilkannya di dalam blok `selectedMood` — error `loadMoods()` hilang dari layar. Sama seperti butir 17: layar mati, perbaikan ikut keputusan Moods | Tidak diubah |
| 19 | (a) DIPERBAIKI (dilengkapi B1 di atas filter worker FR3-12) | `ui/detail/AlbumScreen.kt:53` dan `PlaylistScreen.kt:53`: worker FR3-12 sudah mengganti `tracks.map { it.toQueueTrack() }` → `songQueueTracks(...)` (filter `isSongItem`), TAPI `onClick` masih memakai indeks tampil (`onPlaySong(tracks, index)`) — bila ada item non-lagu, indeks antrean ≠ indeks tampil dan tap memutar lagu yang salah. B1 melengkapi: posisi antrean dihitung dari `tracks.take(index).count(::isSongItem)` (benar juga bila id lagu duplikat — bukan `indexOfFirst`); baris non-lagu tidak memutar apa-apa | Pemetaan ulang indeks di kedua layar (commit B1-3). Catatan: filter sendiri tidak mengubah data API nyata — `isSongItem` meloloskan `"video"` juga (`PlayerViewModel.kt:60-62`), jadi ini pengerasan konsistensi + penutup celah indeks, bukan perbaikan atas kegagalan yang teramati |
| 20 | (c) BUKAN-BUG — klaim audit terbantah | `ui/navigation/NavGraph.kt:143-149` `PendingQueueState.take()` memang mengosongkan setelah satu ambil, TAPI `PlayerViewModel.kt:242-244` hanya memanggil `player.setQueue(...)` bila `initialQueue.isNotEmpty()`. Buka ulang player via MiniPlayer (`MainActivity.kt:267` → `Routes.player(songId, ...)`) → `take()` kosong → `setQueue` TIDAK dipanggil → antrean repository tetap utuh, `next()`/`previous()` tetap jalan. Antrean tidak hilang | Tidak diubah. Catatan tambahan (bukan vonis butir ini, perlu verifikasi runtime): buka ulang player memanggil `load(..., autoplayAfterLoad = true)` (`PlayerViewModel.kt:249`) sehingga lagu saat ini kemungkinan diputar ulang dari awal — itu perilaku autoplay, bukan kehilangan antrean; jangan diubah tanpa keputusan produk |
| 21 | (a) DIPERBAIKI — oleh worker FR3-11 | `player/DownloadWorker.kt:217-220` (sebelumnya): `catch (CancellationException) { throw e }` tanpa `fail()` — baris DB macet DOWNLOADING, parsial tetap di disk. Perbaikan di working tree (belum commit): cleanup di `withContext(NonCancellable) { fail(songId, targetFile, CANCELLED) }` sebelum `throw e` | B1 tidak mengubah lagi |
| 22 | (a) DIPERBAIKI — oleh worker FR3-11 | Sama dengan butir 2 (`DownloadWorker.kt:128`): parsial `.mp3` yatim karena `fail()` hanya menghapus tebakan `.opus`. Perbaikan di working tree (belum commit): `fail()` menghapus semua `$safeId.*` di direktori yang sama (dengan guard `stem.isNotBlank()`) | B1 tidak mengubah lagi |
| 23 | (a) DIPERBAIKI — oleh worker FR3-11 | `player/DownloadWorker.kt:165-169` (sebelumnya): `totalSize = downloadedSize + body.contentLength()` tanpa baca `Content-Range`; `-1` → progres melompat ke 100%. Perbaikan di working tree (belum commit): parse `Content-Range` (`bytes <start>-<end>/<total>`), validasi `rangeStart == downloadedSize` (start 0 → mulai segar; start lain tak cocok → FAILED daripada korup), total tak diketahui → `0L` (progres 0, bukan 100% palsu) | B1 tidak mengubah lagi. Catatan: B1 sempat menyiapkan perbaikan sejalan (total `-1L`) sebelum menemukan perbaikan ini sudah ada — tidak ditimpa |
| 24 | (a) DIPERBAIKI (oleh B1, menempel pada perbaikan B-2 FR3-11) | `player/DownloadWorker.kt` `fail()` dulu selalu `return Result.failure()` bahkan untuk `CANCELLED` — DB berkata CANCELLED, WorkManager mencatat FAILED. Perbaikan B-2 FR3-11 saja tidak menutup ini: jalur `isStopped` di loop (`:226`) dan `IOException`/`Exception` dengan `isStopped` (`:266,268`) memanggil `fail(CANCELLED)` dan mengembalikan Result-nya | `fail()` kini melempar `CancellationException` bila `status == CANCELLED` (setelah upsert DB) — CoroutineWorker mencatat CANCELLED. Ditelaah terhadap perbaikan B-2: bila `fail()` melempar di dalam `withContext(NonCancellable)` di catch mereka, hasilnya sama (pembatalan tetap sampai ke WorkManager); tidak ada loop (commit B1-4) |
| 25 | (b) KEPUTUSAN PRODUK | Duplikat butir 15 (`AUDIT-KOTLIN-NAV.md` C1 = `AUDIT-KOTLIN-DETAIL.md` B1) | Mengikuti butir 15 |
| 26 | (b) KEPUTUSAN PRODUK | `ui/library/LibraryScreen.kt:63` `onPlaylistClick = {}` dan `:127` pemakaian; `NavGraph.kt` tidak meneruskan `onPlaylistClick` sama sekali (grep = 0). Tap playlist lokal memang tidak ke mana-mana — TAPI tidak bisa sekadar di-wire ke `Routes.playlist(id)`: playlist Library adalah playlist lokal Room (id `Long`), sedangkan rute PLAYLIST adalah detail playlist remote (`PlaylistViewModel` memanggil `repository.playlist(id)` ke API). Layar detail playlist lokal belum ada; membuatnya adalah fitur baru, bukan perbaikan satu baris | Tidak diubah |
| 27 | (b) MILIK WORKER PLAYBACKSERVICE | grep `addListener\|Player.Listener` di `app/src/main/java/com/musictoday/player/` = 0 (hanya `MediaController` di `MainActivity.kt:179`). Perbaikan (pasang listener: `onPlayerError` → `playbackError`, `onIsPlayingChanged` → sinkronkan `playing`, jadikan sumber sinyal STATE_ENDED) hidup di `PlaybackService.kt` / `PlayerRepository.kt` — keduanya di luar kewenangan B1 | Tidak diubah |
| 28 | (b) MILIK WORKER PLAYBACKSERVICE | `player/PlaybackService.kt:125` `setSleepTimer` tanpa pemanggil di `app/src/main/` (pemanggil sleep timer yang ada memakai `PlayerViewModel.setSleepTimer` → repository, `PlayerViewModel.kt:742`); `PlayerRepository.close()` (`:431`, hanya `shutdownTimers()`) tidak dipanggil siapa pun; `exoPlayer.release()` hanya di komentar (`PlaybackService.kt:40,115`), `mediaSession?.release()` (`:117`) ada — itu bukan release ExoPlayer. Semua perbaikan hidup di file yang dilarang untuk B1 | Tidak diubah |
| 29 | (a) DIPERBAIKI | Duplikat butir 21–24 (`FINAL-REVIEW-3.md` FR3-11 = ringkasan B-2–B-5) | Mengikuti butir 21–24 |
| 30 | — | Duplikat butir 19–20 (`FINAL-REVIEW-3.md` FR3-12 = ringkasan DETAIL B5/B6) | 19 diperbaiki, 20 bukan-bug (lihat baris masing-masing) |
| 31 | (b) DI LUAR KEWENANGAN B1 (Rust) | `player/PlayerRepository.kt:359` jalur fallback Lokal hanya `require(info.url.isNotBlank())`; `core/src/local.rs:831` `parse_player_response` tanpa `require_https_url` (padahal `core/src/models.rs:423` sudah punya `require_https_url`, dipakai `models.rs:508,597,599` untuk jalur ytapi). Perbaikan di `core/` — milik worker API/keamanan | Tidak diubah |
| 32 | (b) KEPUTUSAN MALIK + UJI HP NYATA | Trust anchor webpki-roots 1.0.12 beku; tanpa pinning; tanpa `rustls-platform-verifier`; uji TLS di HP nyata belum pernah. Bukan sesuatu yang bisa diputus/diperbaiki dari VM ini — butuh keputusan Malik (pinning? ganti verifier?) + uji perangkat nyata sebelum rilis | Tidak diubah |
| 33 | — | BUKAN milik B1 (worker PlaybackService) — tidak dikerjakan, tidak dinilai di sini | — |

## Commit

| Commit | Isi |
|---|---|
| `15c1e74` | B1-1: `parseLrc` tahan angka raksasa (butir 4) + `requireHttps` kembalikan URL ter-trim (butir 1) |
| `efd1b7a` | B1-2: encode id rute detail + `navArgument` ARTIST/ALBUM/PLAYLIST (butir 16) |
| `c0edc83` | B1-3 + FR3-12: pemetaan ulang indeks antrean Album/Playlist di atas filter `songQueueTracks` (butir 19/30) — filter oleh FR3-12, remap indeks oleh B1 |
| `6ad5e5c` | B1-4 + FR3-11: `fail()` lempar `CancellationException` untuk CANCELLED (butir 24) di atas perbaikan B-2/B-3/B-4 FR3-11 (butir 2, 21–23, 29) |
| `865004a` | Laporan ini (`BUG-SWEEP-B1.md`) |

## Yang masih butuh log CI

- Semua perbaikan (a) di atas: belum terbukti kompilasi hijau
  (`./gradlew :app:testDebugUnitTest` + `:app:assembleDebug` di GitHub
  Actions / mesin lain). Khususnya butir 4 (`?: break` di dalam ekspresi
  `when` dan argumen `times.add(...)`), butir 16 (round-trip
  `Uri.encode` → `navArgument` untuk id detail), butir 19
  (`count(::isSongItem)` + `take(index)`), dan butir 24 (interaksi
  `fail()` yang melempar dengan catch B-2 FR3-11).
- Butir 5, 8, 9: hanya eksekusi yang membuktikan tidak flake / urutan
  pembatalan benar.
- Tes pengunci perilaku baru (butir 1, 4, 16, 19, 24) belum ada — file tes
  milik worker tes; disarankan: LRC angka raksasa → baris dilewati +
  fallback plain tercapai; `requireHttps` URL ber-padding spasi →
  kembalian ter-trim; `Routes.artist("a/b")` ter-encode; tap track
  non-lagu di Album/Playlist tidak memutar lagu yang salah;
  `DownloadWorker` batal → WorkManager CANCELLED (bukan FAILED).

## Yang masih butuh jawaban Malik

- Butir 3: tafsir `[01:02:03]` — pertahankan 62_030 ms, jadikan hh:mm:ss,
  atau tolak tagnya?
- Butir 15/17/18/25: Moods dikirim di v1.0.0 (hubungkan ke nav) atau
  dicabut/ditunda?
- Butir 26: layar detail playlist lokal dibangun, atau tap playlist tetap
  no-op untuk sekarang?
- Butir 7: `orderPos` untuk lagu di luar antrean — set `-1` atau
  dipertahankan? (Juga butuh worker PlaybackService.)
- Butir 32: kebijakan TLS sebelum rilis (pinning / verifier / uji HP).
- Butir 27/28: dikerjakan worker PlaybackService (FR3-07, FR3-10) —
  B1 hanya mencatat.
- Butir 31: validasi `https` jalur fallback Lokal di Rust — worker
  API/keamanan.
