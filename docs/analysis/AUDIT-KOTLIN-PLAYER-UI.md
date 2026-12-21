# Audit Statis Kotlin — UI Player / Lyrics (Worker A6)

- **Repo:** `~/workspace/musictoday-rebuild`
- **Branch:** `plan/rebuild-2026-12-20`
- **HEAD:** `4126baf`
- **Tanggal audit:** 2026-12-21 WIB
- **Ruang lingkup:** `app/src/main/java/com/musictoday/ui/player/` — `PlayerViewModel.kt` (777 baris), `PlayerScreen.kt` (185 baris), `LyricsViewModel.kt` (203 baris), `LyricsScreen.kt` (137 baris), `MiniPlayer.kt` (67 baris); plus pemakaian silang di `PlayerRepository.kt`, `MusicRepository.kt`, `PlaybackService.kt`, `NavGraph.kt`, `MainActivity.kt`, dan `app/build.gradle.kts`.
- **Metode:** baca-saja (read-only). TIDAK menjalankan Gradle/gradlew dalam bentuk apa pun, TIDAK mengubah kode, TIDAK commit. Setiap temuan dibuktikan dengan `grep` + nama file + nomor baris. **Tidak ada tes Kotlin yang diklaim lolos** — audit ini statis dan tidak menggantikan kompilasi.
- **Catatan repo:** `git status` menunjukkan perubahan yang sudah ada sebelum audit dan TIDAK disentuh: `M scripts/run-gradle-gate.sh`, `?? docs/GRADLE-GATE-LOG.md`.

## Ringkasan eksekutif

| Kategori | Jumlah |
|---|---|
| (a) Pasti error kompilasi | **0** |
| (b) Kemungkinan error kompilasi | **1** |
| (c) Hanya catatan (bukan error) | **14** |

**Kesimpulan:** tidak ditemukan satu pun error kompilasi yang dapat dibuktikan dari pembacaan statis. Satu-satunya kandidat error adalah pemanggilan extension function dengan nama fully-qualified tanpa receiver eksplisit di `PlayerViewModel.kt:68` (temuan B1) — bentuk ini tidak dipakai di tempat lain mana pun di repo, dan tidak ada compiler Kotlin di VM ini untuk memastikannya (Gradle diblokir). Semua import, simbol, nama, dan tipe antar file yang diperiksa **cocok**. Semua callback tombol terisi (tidak ada `{}` kosong di jalur produksi). Observasi `playbackError` dan wiring `STATE_ENDED` terverifikasi tersambung sampai `MainActivity`/`NavGraph`.

**Satu-satunya hal yang wajib diverifikasi sebelum klaim "siap kompilasi": B1.** Perbaikannya satu baris (lihat §B1).

---

## (a) Pasti error kompilasi — TIDAK ADA

Tidak ditemukan: import hilang/salah, simbol yang dirujuk tapi tidak ada, ketidakcocokan nama/tipe antar file, maupun pemakaian API Compose yang salah. Bukti kecocokan (semua diverifikasi dengan grep):

- **coil3 vs coil:** `PlayerScreen.kt:23` memakai `import coil3.compose.AsyncImage`; dependensi yang dideklarasikan adalah `io.coil-kt.coil3:coil-compose:3.0.4` (`app/build.gradle.kts:78`). Tidak ada import `coil.*` (coil 2) di lima file audit. `AsyncImage(model = state.coverUrl, ...)` (`PlayerScreen.kt:85-89`) menerima `String?` — sah untuk parameter `model: Any?` milik coil3.
- **`collectAsStateWithLifecycle`:** diimpor dari `androidx.lifecycle.compose` di `PlayerScreen.kt:22` dan `LyricsScreen.kt:24`; dependensi `androidx.lifecycle:lifecycle-runtime-compose:2.8.7` ada (`app/build.gradle.kts:77`). Dipakai pada `StateFlow` (`PlayerScreen.kt:49`, `LyricsScreen.kt:62`) — sah.
- **Tidak ada import yang tidak terpakai** di kelima file: setiap baris `import` (daftar lengkap diperiksa baris-per-baris) dipakai di badan file masing-masing.
- **Semua API `PlayerRepository` yang dipakai ada dan tipenya cocok** (`PlayerRepository.kt`): `playbackError: StateFlow<String?>` (:186), `shuffleEnabled: StateFlow<Boolean>` (:190), `repeatMode: StateFlow<RepeatMode>` (:194), `isPlaying: Boolean` (:212), `positionMs: Long` — properti, bukan fungsi — (:220-222), `currentSongId: String?` (:224), `play(songId: String)` (:261), `playWithStream(songId, StreamInfo)` (:282), `next(songId: String)` (:385), `nextWithStream(songId, StreamInfo)` (:395), `next(): String?` (:458), `peekNextId(): String?` (:472), `peekPreviousId(): String?` (:480), `previous(): String?` (:498), `setQueue(ids, startIndex)` (:417), `setShuffleMode(Boolean)` (:438), `setRepeatMode(RepeatMode)` (:447), `setSleepTimer(minutes: Int, onElapsed: () -> Unit = {})` (:567). Pemakaian di `PlayerViewModel.kt` cocok dengan semua tanda tangan ini, termasuk `player.next()` tanpa argumen yang mengembalikan `String?` (`PlayerViewModel.kt:525`) dan trailing lambda pada `setSleepTimer` (`PlayerViewModel.kt:741-744`).
- **`RepeatMode` exhaustive:** enum hanya berisi `OFF, ALL, ONE` (`PlayerRepository.kt:92-98`). `when` di `PlayerViewModel.kt:728-738` (`toggleRepeatMode`) dan di `PlayerScreen.kt:143-150` (label "Ulang: …") mencakup ketiganya — tidak butuh `else`.
- **`MusicRepository.audio/lyrics`:** `suspend fun audio(id: String): SongStream` dan `suspend fun lyrics(id, artist, title): List<LyricsLine>` (`MusicRepository.kt:157,163`). Pemakaian: `repository.audio(id)` (`PlayerViewModel.kt:312,495`), `repository.lyrics(songId, artist, title)` (`LyricsViewModel.kt:140-142`) — cocok.
- **Field `SongStream` (UniFFI, `musictoday_core.kt:2839-2861`):** `title: String`, `author: String`, `duration: String?`, `durationSeconds: ULong?`. Pemakaian `stream.title.ifBlank {...}`, `stream.author`, `stream.duration` → `PlayerUiState.duration: String?`, dan `stream.durationSeconds?.toLong()` (`PlayerViewModel.kt:330-341`) semuanya cocok tipe.
- **Field `MusicItem` (UniFFI, `musictoday_core.kt:2521-2540`):** `id/title: String`, `itemType: String`, `artists: List<ArtistRef>`, `durationSeconds: ULong?`, `thumbnails: List<Thumbnail>`. `ArtistRef.name: String` (`musictoday_core.kt:2122-2125`), `Thumbnail.url: String`, `Thumbnail.width: UInt?` (`musictoday_core.kt:2908-2912`). Maka `artists.joinToString(", ") { it.name }`, `durationSeconds?.toLong()` (`PlayerViewModel.kt:65-66`), dan badan `smallThumbnail()` (`MusicRepository.kt:178-182`, memakai `it.width?.toInt()`) semuanya cocok tipe.
- **`toStreamInfo`:** `fun SongStream.toStreamInfo(): StreamInfo` (`RustAudioSource.kt:23`); `StreamInfo(url, expiresInSeconds, itag)` (`AudioSource.kt:24`). Pemakaian `stream.toStreamInfo()` (`PlayerViewModel.kt:319,499`) cocok.
- **`parseLrc` / `LyricsLine`:** `fun parseLrc(raw: String): List<LyricsLine>` di lapisan data (`MusicRepository.kt:69`); wrapper UI `fun parseLrc(raw: String)` mendelegasikan ke sana (`LyricsViewModel.kt:64`). `data class LyricsLine(val timeMs: Long, val text: String)` (`MusicRepository.kt:31`). Tes `LyricsViewModelTest.kt:114-175,308-311,362-371` mengimpor simbol-simbol ini dari paket `ui.player` — simbolnya ada.
- **`PlaybackService.getEngine`:** fungsi companion object (`PlaybackService.kt:115` `companion object`, `:136` `fun getEngine(context: Context): PlaybackEngine`), `PlaybackEngine` membawa `val repository: PlayerRepository` (`PlaybackService.kt:182-189`). Pemakaian `PlaybackService.getEngine(context).repository.positionMs` (`LyricsScreen.kt:69`) cocok. `positionMs` di repository adalah properti `Long` yang membaca `player.positionMs()` dari interface `Player` (`PlayerRepository.kt:220-222`, `PlaybackService.kt:228`) — pemakaian sebagai properti di `PlayerViewModel.kt:704` dan `LyricsScreen.kt:69` benar; tidak ada yang keliru memanggilnya sebagai fungsi di UI.
- **Factory & NavGraph:** `PlayerViewModelFactory(songId, repository, player, coverUrl, autoplay, initialQueue, initialQueueIndex, playbackEnded)` (`PlayerViewModel.kt:752-776`) dipanggil dari `NavGraph.kt:299-311` dengan argumen posisi yang cocok (`repository: MusicRepository`, `playerRepository: PlayerRepository`, `playbackEnded: Flow<String>?` — parameter `MusicTodayNavGraph` di `NavGraph.kt:157-166`). `LyricsViewModelFactory(songId, artist, title, repository)` (`LyricsViewModel.kt:180-202`) dipanggil dengan named arg di `NavGraph.kt:343-349`. `PlayerScreen(viewModel = ...)` (`NavGraph.kt:322`) dan `LyricsScreen(viewModel = viewModel)` (`NavGraph.kt:353`) cocok dengan parameter composable.
- **MiniPlayer:** `MainActivity.kt:189-229` memasok semua parameter wajib (`title`, `artist`, `isPlaying`, `onTogglePlayPause`) plus `onClick` (navigasi ke `Routes.player(...)`, `:224-228`).

---

## (b) Kemungkinan error kompilasi

### B1 — SATU-SATUNYA KANDIDAT ERROR: pemanggilan extension fully-qualified tanpa receiver eksplisit

- **Lokasi:** `app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt:68`
  ```kotlin
  fun MusicItem.toQueueTrack(): QueueTrack = QueueTrack(
      id = id,
      title = title,
      artist = artists.joinToString(", ") { it.name },
      durationSeconds = durationSeconds?.toLong(),
      coverUrl = com.musictoday.data.smallThumbnail()?.url,   // ← baris 68
  )
  ```
- **Yang dirujuk:** `fun MusicItem.smallThumbnail(): Thumbnail?` — extension function di `app/src/main/java/com/musictoday/data/MusicRepository.kt:178-182`.
- **Masalah:** ini adalah **satu-satunya** pemanggilan extension dengan nama fully-qualified tanpa receiver eksplisit di seluruh `app/src/main`. Semua 7 situs lain memakai receiver eksplisit/implisit biasa, mis. `item.smallThumbnail()?.url` (`NavGraph.kt:104,172`, `HomeScreen.kt:214`, `SearchScreen.kt:200`, `ArtistScreen.kt:71`) dan `album.thumbnails.smallThumbnail()` (`AlbumScreen.kt:62`, `PlaylistScreen.kt:62`, `ArtistScreen.kt:200`). Di dalam `toQueueTrack()` receiver implisit `this: MusicItem` memang ada di scope, sehingga pemanggilan ini *mungkin* sah — tetapi bentuk `paket.fungsiExtension()` tanpa receiver adalah bentuk yang tidak lazim dan rawan ditolak compiler ("no receiver" / unresolved reference). **Tidak dapat dipastikan tanpa kompilasi**; tidak ada `kotlinc` di VM ini dan Gradle diblokir total sesuai tugas.
- **Dampak bila benar error:** error kompilasi di main source; tes `QueueTracksTest.kt:85-91` (`toQueueTrackMemakaiThumbnailKecilSebagaiCover`, memakai `Thumbnail(..., width = 480U/60U/120U)`) juga gagal kompilasi karena memanggil `toQueueTrack()`.
- **Perbaikan yang disarankan (satu baris, tanpa mengubah perilaku):**
  ```kotlin
  coverUrl = smallThumbnail()?.url,
  ```
  dengan tambahan import `import com.musictoday.data.smallThumbnail` di `PlayerViewModel.kt` (atau `this.smallThumbnail()?.url`). Bentuk ini identik dengan yang dipakai semua situs lain.
- **Status:** BELUM TERVERIFIKASI — wajib dikompilasi (atau diperbaiki dulu lalu dikompilasi) sebelum ada klaim "Kotlin siap kompilasi".

---

## (c) Hanya catatan (bukan error kompilasi)

### C1 — Callback default `{}` di `PlayerScreen` — tidak kosong di produksi
- `PlayerScreen.kt:46`: `onShowLyrics: () -> Unit = {}`. Default ini no-op, tetapi satu-satunya pemanggil produksi menimpanya: `NavGraph.kt:327-331` (`onShowLyrics = { navController.navigate(Routes.lyrics(...)) }`). Tombol "Lirik" (`PlayerScreen.kt:155`, `Button(onClick = onShowLyrics)`) berfungsi di produksi. Catatan: bila ada pemanggil baru yang lupa memasok `onShowLyrics`, tombol akan diam tanpa error — pertimbangkan menghapus default agar wajib diisi.

### C2 — Callback default `{}` di `MiniPlayer` — tidak kosong di produksi
- `MiniPlayer.kt:35`: `onClick: () -> Unit = {}`, dipakai di `MiniPlayer.kt:42` (`.clickable(onClick = onClick)`). `MainActivity.kt:224-228` memasok `onClick` (navigasi ke Player). Sama seperti C1: aman saat ini, rapuh bila ada pemanggil baru.

### C3 — `positionMs` parameter `LyricsScreen` tidak dipakai produksi
- `LyricsScreen.kt:58`: `positionMs: Long = 0L`. `NavGraph.kt:353` memanggil `LyricsScreen(viewModel = viewModel)` tanpa posisi; sumber posisi nyata adalah polling L2 (`LyricsScreen.kt:66-82`, `POSITION_POLL_MS = 500L`, `:29`). Parameter ini hanya fallback preview/tes. Efek samping kecil: `livePositionMs` diinisialisasi dari parameter (`:74`) dan `LaunchedEffect(livePositionMs)` (`:83-85`) memanggil `viewModel.updatePosition(0)` sekali saat komposisi awal — tidak berbahaya karena `updatePosition(0)` untuk lirik sinkron menghasilkan baris yang benar pada posisi 0, dan untuk lirik biasa dijaga tetap `-1` (`LyricsViewModel.kt:153-165`).

### C4 — `previous()` tanpa argumen memakai `player.next(peeked)` — disengaja, bukan salah ketik
- `PlayerViewModel.kt:604` (dan `:520` di jalur `advance`) memanggil `player.nextWithStream`/`player.next` untuk id lagu *sebelumnya*. Ini sesuai KDoc (`PlayerViewModel.kt:579-586`) dan fakta bahwa `PlayerRepository` memang tidak punya `previous(id)` — pergantian lagu selalu lewat `next(id)` (`PlayerRepository.kt:385-397`). Bukan error; jangan "diperbaiki" menjadi `player.previous(peeked)` karena metode itu tidak ada.

### C5 — Highlight lirik: logika benar, dengan dua lapis pertahanan
- `LyricsViewModel.updatePosition` (`LyricsViewModel.kt:150-168`) hanya menghitung `activeLineIndex` bila `isSyncedLyrics(lines)` benar, dan `LyricsScreen.kt:111` mengulang guard yang sama (`val active = state.isSynced && index == state.activeIndex`). Lirik biasa (`timeMs = 0` semua baris, `parsePlainLyrics` di `MusicRepository.kt:44-50`) tidak pernah ter-highlight. `activeLineIndex` (`LyricsViewModel.kt:93-99`) mengembalikan baris terakhir dengan `timeMs <= positionMs`, `-1` bila belum ada — cocok dengan definisi. `isSyncedLyrics` (`:88-89`, `any { it.timeMs > 0L }`) punya pengecualian yang didokumentasikan: LRC yang hanya berisi satu baris `[00:00.00]` terklasifikasi tidak sinkron — kosmetik saja.

### C6 — Observasi `playbackError` terverifikasi tersambung
- `PlayerViewModel.kt:252-256` mengumpulkan `player.playbackError` (StateFlow, `PlayerRepository.kt:186`) ke `uiState.error`; `play()` yang sukses menghapus error lewat `playGuarded` (`PlayerRepository.kt:287-295`). Semua jalur `catch` di ViewModel (`PlayerViewModel.kt:394,420,443,542,569,621`) memakai `player.playbackError.value ?: "<pesan fallback>"` — konsisten. Jalur background (PlaybackService) mengalir lewat flow yang sama. Tidak ada error yang "hilang" secara statis.

### C7 — Wiring `STATE_ENDED` (autoplay) terverifikasi tersambung ujung-ke-ujung
- `MainActivity.kt:123-153`: `MutableSharedFlow<String>` + `Player.Listener.onPlaybackStateChanged` yang `tryEmit(currentSongId)` saat `Player.STATE_ENDED`; diteruskan sebagai `playbackEnded` ke `MusicTodayNavGraph` (`MainActivity.kt:242` → `NavGraph.kt:163` → `NavGraph.kt:307`) → `PlayerViewModel(playbackEnded = ...)` → dikumpulkan di `init` (`PlayerViewModel.kt:267-274`) → `onSongFinished(endedSongId)` (`:673-679`) dengan guard anti-ganda (`endedHandledFor`, `:674-677`). Fallback pengamat posisi (`startPositionWatch`, `:690-715`, cuplik tiap `POSITION_SAMPLE_INTERVAL_MS = 500L`, `:719`) hanya jalan bila `playbackEnded == null` dan `autoAdvanceEnabled`. Durasi pengamat diambil dari `trackMeta[currentSongId]?.durationSeconds` — terisi baik dari antrean cache maupun dari `audio()` (`:322-329`), sehingga tidak ada jalur yang pengamatnya membaca durasi kosong padahal metadata ada.

### C8 — Tombol Acak / Ulang / Next / Previous semuanya terisi dan tersambung
- `PlayerScreen.kt:129` Acak → `viewModel.toggleShuffle()` (`PlayerViewModel.kt:723-725` → `player.setShuffleMode(!player.shuffleEnabled.value)`); `:139` Ulang → `toggleRepeatMode()` (`:728-738`, siklus OFF→ALL→ONE→OFF, dicerminkan dari `player.repeatMode` via kolektor di `:262-266`); `:44-45` Sebelumnya/Berikutnya → default `viewModel.previous()` / `viewModel.next()` tanpa argumen (`PlayerViewModel.kt:469,587`, jalur antrean repository + prefetch, `:503,590`); Putar/Jeda → `togglePlayPause()` (`:405-429`). Tidak ada `onClick = {}` kosong di `PlayerScreen`.

### C9 — Sleep timer tersambung
- `PlayerScreen.kt:164-181` (15/30/60 mnt + "Matikan" = 0) → `viewModel.setSleepTimer(minutes)` (`PlayerViewModel.kt:741-745`) → `player.setSleepTimer(minutes) { ... }` (`PlayerRepository.kt:567-577`, `minutes <= 0` membatalkan). Label aktif `state.sleepTimerMinutes` dicerminkan di UI (`PlayerScreen.kt:182-184`).

### C10 — `positionMs` dipakai di dua tempat, keduanya benar
- `PlayerViewModel.kt:704`: `if (player.positionMs >= durationMs)` — properti `Long`, perbandingan `Long >= Long` sah. `durationMs` dari `trackMeta[...]...times(1000)` — `Long?.times(1000)` dengan literal `Int` yang diadaptasi ke `Long` sah.
- `LyricsScreen.kt:69`: lambda `{ PlaybackService.getEngine(context).repository.positionMs }` bertipe `() -> Long`, dipolling tiap 500 ms (`:76-82`). Bukan pemanggilan fungsi `positionMs()` — benar, karena di `PlayerRepository` itu properti (lihat §(a)).

### C11 — Inferensi tipe `positionProvider` di `LyricsScreen` — berat tapi sah
- `LyricsScreen.kt:66-72`: `val positionProvider = remember(context) { try { { ... } } catch (e: Exception) { null } }`. Nilai try adalah lambda literal (diinferensikan `() -> Long`) atau `null`, sehingga `positionProvider: (() -> Long)?`. Ini bentuk inferensi yang paling berat di lima file, tetapi mengikuti aturan Kotlin dan pemakaiannya (`:77-80`, `provider()` setelah null-check) konsisten. Saran opsional: beri anotasi eksplisit `val positionProvider: (() -> Long)? = remember(context) { ... }` agar kegagalan inferensi (bila ada) terbaca jelas di pesan compiler.

### C12 — `catch (e: Exception)` di `LyricsScreen` tidak menangkap `Error`
- `LyricsScreen.kt:68-72`: `try { PlaybackService.getEngine(context) } catch (e: Exception) { null }`. Bila `getEngine` melempar `Error` (mis. kegagalan native/ExoPlayer di runtime), komposisi crash. Ini masalah ketahanan runtime, bukan kompilasi. Di luar lingkup audit kompilasi; dicatat karena berada tepat di jalur fallback posisi lirik.

### C13 — Polling lirik tidak menangani pelepasan ExoPlayer
- `LyricsScreen.kt:76-82`: loop `while (true)` memanggil `provider()` tiap 500 ms tanpa try/catch per iterasi. Bila `ExoPlayer` dilepas saat layar masih tampil, `currentPosition` dapat melempar di dalam `LaunchedEffect` (crash komposisi). Sama seperti C12: runtime, bukan kompilasi. Perilaku saat ini: layar diasumsikan hanya tampil selama mesin hidup.

### C14 — Tidak ada seek bar / tampilan progres
- `positionMs` tidak pernah ditampilkan sebagai progres lagu di `PlayerScreen` (hanya dipakai untuk highlight lirik dan deteksi selesai). Ini kekurangan fungsional, bukan error kompilasi. Dicatat karena tugas audit menyebut "pemakaian positionMs" — pemakaiannya ada dan benar, hanya belum divisualisasikan.

---

## Daftar periksa verifikasi (jejak grep)

| Yang diperiksa | Bukti |
|---|---|
| Import coil3 vs coil | `PlayerScreen.kt:23`, `app/build.gradle.kts:78` |
| `collectAsStateWithLifecycle` + dependensi | `PlayerScreen.kt:22`, `LyricsScreen.kt:24`, `app/build.gradle.kts:77` |
| `smallThumbnail()` (B1) | `PlayerViewModel.kt:68` vs definisi `MusicRepository.kt:178`; situs lain `NavGraph.kt:104,172`, `HomeScreen.kt:214`, `SearchScreen.kt:200` |
| `positionMs` | `PlayerRepository.kt:220`, `PlayerViewModel.kt:704`, `LyricsScreen.kt:69` |
| `playbackError` | `PlayerRepository.kt:186`, `PlayerViewModel.kt:252-256,394,420,443` |
| Acak/Ulang/Next/Previous | `PlayerScreen.kt:44-45,129,139`, `PlayerViewModel.kt:469,587,723,728` |
| Highlight lirik | `LyricsViewModel.kt:88-99,150-168`, `LyricsScreen.kt:111` |
| `STATE_ENDED` wiring | `MainActivity.kt:123-153,242`, `NavGraph.kt:163,307`, `PlayerViewModel.kt:267-274,673` |
| `MiniPlayer` + `onClick` | `MiniPlayer.kt:35,42`, `MainActivity.kt:189-229` |
| `RepeatMode` exhaustive | `PlayerRepository.kt:92-98`, `PlayerViewModel.kt:728-738`, `PlayerScreen.kt:143-150` |
| Factory ↔ NavGraph | `PlayerViewModel.kt:752-776` ↔ `NavGraph.kt:299-311`; `LyricsViewModel.kt:180-202` ↔ `NavGraph.kt:343-349` |
| Tidak ada TODO/FIXME/`{}` kosong di jalur produksi | grep `TODO\|FIXME` di `ui/player/*.kt`: kosong; `{}` hanya default parameter C1/C2 |

## Yang TIDAK dilakukan / batasan audit

- Gradle/gradlew tidak dijalankan dalam bentuk apa pun (sesuai tugas); **tidak ada kompilasi yang terjadi**, sehingga klasifikasi (a) "0 pasti error" berarti "0 yang dapat dibuktikan dari pembacaan statis", bukan "terbukti kompilasi lolos".
- `kotlinc` tidak tersedia di VM ini, sehingga B1 tidak dapat diputuskan di sini.
- Tidak ada file yang diubah; tidak ada commit. Satu-satunya file yang ditulis adalah laporan ini.
- `~/workspace/ai-animation-factory` tidak disentuh. Tidak ada secret/password/keystore yang ditulis atau dibaca.
