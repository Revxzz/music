# WIRING REVIEW — MusicTodayApp & sisa wiring (agen #9)

Tanggal: 2026-12-20. Review READ-ONLY terhadap
`app/src/main/java/com/musictoday/MusicTodayApp.kt` (file tidak diedit;
sedang diubah agen revisi putaran 2). Bukti berupa nomor baris dari file
yang dibaca saat review; tidak ada build Gradle yang dijalankan (blocker
approval), jadi semua kesimpulan adalah hasil pembacaan kode, bukan
eksekusi.

## 1. C3 — TERTUTUP (di kode)

BUG-LIST.md:55 (C3): `PlaybackService.audioSourceFactory` tidak pernah
di-assign; setiap play pasti crash. Bukti asal: tidak ada kelas
`Application` dan manifest tidak mendeklarasikan `android:name`.

Perbaikan saat ini:

| Klaim C3 | Bukti |
|---|---|
| Kelas Application ada | `MusicTodayApp.kt:25` — `class MusicTodayApp : Application(), Configuration.Provider` |
| Didaftarkan di manifest | `AndroidManifest.xml:13` — `android:name=".MusicTodayApp"` |
| Factory terpasang | `MusicTodayApp.kt:32` — `PlaybackService.audioSourceFactory = { RustAudioSource() }` di `onCreate()` (baris 30–33) |
| Factory dipakai service | `PlaybackService.kt:54` — `val audioSource = audioSourceFactory?.invoke() ?: AudioSource { throw IllegalStateException("AudioSource belum disediakan — jembatan UniFFI belum terpasang") }` |
| Deklarasi factory | `PlaybackService.kt:89` — `var audioSourceFactory: (() -> AudioSource)? = null` |

Satu-satunya assignment `audioSourceFactory =` di `app/src/main/java`
adalah `MusicTodayApp.kt:32` (grep). `Application.onCreate()` selalu
berjalan sebelum `Service.onCreate()`, jadi service tidak lagi berjalan
dengan factory `null` lewat jalur normal.

Catatan kecil (bukan blocker): factory adalah `public var` di companion
object (`PlaybackService.kt:89`) — siapa pun bisa menimpanya setelah
start. Bila ingin dikunci, jadikan `internal` + setter sekali-pasang;
di luar file agen ini.

## 2. WorkManager Configuration — TERTUTUP (di kode)

| Klaim | Bukti |
|---|---|
| Application adalah `Configuration.Provider` | `MusicTodayApp.kt:25,35` — `override val workManagerConfiguration: Configuration` |
| Factory DownloadWorker dipasang | `MusicTodayApp.kt:38` — `DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)` |
| Factory menerima dependensi yang dibutuhkan | `DownloadWorker.kt:244-248` — `class Factory(private val db: MusicDatabase, private val urlProvider: DownloadUrlProvider, ...)`; `createWorker` baris 249–255 membangun `DownloadWorker(appContext, workerParameters, db, urlProvider, httpClient)` |
| `MusicDatabase.getInstance` ada | `MusicDatabase.kt:43` — `fun getInstance(context: Context): MusicDatabase` |

## 3. DownloadUrlProvider — TER-WIRING

| Klaim | Bukti |
|---|---|
| Provider nyata dipakai | `MusicTodayApp.kt:28` — `var downloadUrlProvider: DownloadUrlProvider = RustDownloadUrlProvider()` |
| Provider memanggil `download/v3` | `RustDownloadUrlProvider.kt:20-27` — `class RustDownloadUrlProvider(private val core: MusicToday = MusicToday())`, `override fun getDownloadUrl(songId: String)`, baris 25: `val url = info.proxyUrl ?: info.downloadUrl` |
| Worker memakai provider | `DownloadWorker.kt:104` — `val url = urlProvider.getDownloadUrl(songId)` di `doWork()` |
| `var` = seam tes | `MusicTodayApp.kt:28` sengaja `var` ("bisa diganti di tes", komentar baris 27) |

Caveat dari komentar `RustDownloadUrlProvider.kt:9-17`: `proxyUrl`
(resumable, dipakai bila ada) vs `downloadUrl` (fallback); label
`selectedFormat` Opus 71 kbps tidak memilih URL karena respons tidak
membawa URL per format. Itu batasan kontrak API, bukan wiring.

## 4. Sisa wiring yang MASIH HILANG

### 4.1 Dua mesin playback — GAP UTAMA (baru, dari wiring agen #9)

UI dan service masing-masing membangun `PlayerRepository` + ExoPlayer
sendiri:

- UI: `MainActivity.kt:112-114` — `ExoPlayer.Builder(context).build()`,
  `PlayerRepository(RustAudioSource(), ExoPlayerPlayer(exoPlayer))`;
  dipakai semua `PlayerViewModel` lewat `NavGraph.kt`.
- Service: `PlaybackService.kt:52-60` — `ExoPlayer.Builder(this).build()`,
  `repository = PlayerRepository(audioSource, ExoPlayerPlayer(player))`.

Akibat: kontrol notifikasi / `MediaSession.Callback.onPlayFromMediaId`
(`PlaybackService.kt:123`) menggerakkan player service, sedangkan
tombol Putar/Jeda di `PlayerScreen`/`MiniPlayer` menggerakkan player
activity. Status putar/jeda kedua mesin bisa divergen; audio focus
diperebutkan dua ExoPlayer. Adapter `ExoPlayerPlayer` pun terduplikasi
(`PlaybackService.kt:93` privat, `MainActivity.kt` privat).

Perbaikan yang benar: SATU pemilik playback — pindahkan
`PlayerRepository` (+ ExoPlayer) ke `MusicTodayApp` sebagai holder
bersama, atau gerakkan UI lewat `MediaController` ke service. Keduanya
menyentuh `MusicTodayApp.kt` (file panas) / `PlaybackService.kt`, di
luar file agen #9 — perlu agen revisi / keputusan koordinator.

### 4.2 Tombol "Berikutnya" player belum terhubung

`PlayerScreen` punya tombol "Berikutnya" (`PlayerScreen.kt`, `onNext`
default no-op) dan `PlayerViewModel.next(nextSongId)` ada, tapi NavGraph
tidak memasok `onNext` karena tidak ada sumber "lagu berikutnya".
Antrean putar SUDAH ada di Room — `LibraryRepository.kt:99-113`
(`getQueue()`, `enqueue(song)`, `clearQueue()`; `QueueEntity`,
`QueueDao` di `MusicDao.kt:117-128`) — tapi tidak ada kode yang membaca
antrean itu untuk `onNext`. Perlu: agen playback memutuskan aturan
"berikutnya" (antrean Room vs urutan album/playlist) lalu wiring
`onNext` di NavGraph.

### 4.3 Highlight lirik tidak bergerak (positionMs selalu 0)

`LyricsScreen(viewModel, positionMs: Long = 0L)`; NavGraph memanggilnya
tanpa `positionMs`. Tidak ada sumber posisi: `PlayerUiState` tidak punya
field posisi dan `PlayerRepository` tidak mengekspos posisi/`StateFlow`
(grep `positionMs|position` di kedua file: kosong). Perlu: polling
`exoPlayer.currentPosition` (atau callback) lalu teruskan ke
`LyricsViewModel.updatePosition()`.

### 4.4 Unduhan: Factory terpasang, tapi tidak ada pemicu dari UI

`DownloadWorker.createRequest` / `enqueue(context, songId, song)`
ada (`DownloadWorker.kt:288-310`), dan Factory-nya terpasang (bagian 2),
tapi grep seluruh `app/src/main/java` tidak menemukan pemanggil
`DownloadWorker.enqueue` / `createRequest` di luar file itu sendiri —
tidak ada tombol unduh di UI yang memicunya. Perlu agen UI: tombol
unduh → `DownloadWorker.enqueue(...)`.

### 4.5 Cover player kosong untuk tap track album/playlist

`PlayerViewModel` menerima `coverUrl` dari pemanggil (kontrak: cover
bukan dari `SongStream`). NavGraph mengisinya hanya bila navigasi
berasal dari `MusicItem` ber-thumbnail (`NavGraph.kt`, `routeForItem` →
`item.smallThumbnail()?.url`). Tap track di `AlbumScreen` /
`PlaylistScreen` hanya membawa id lagu (`onPlaySong: (String) -> Unit`),
jadi cover tampil placeholder "Tidak ada sampul". Perlu: ubah
`onPlaySong` membawa `MusicItem`/cover, atau muat cover dari
`repository.album/playlist` di NavGraph.

### 4.6 Resume memutar ulang dari awal; status MiniPlayer bisa basi

`PlayerRepository` hanya punya `play(songId)` / `pause()` / `stop()`
— tidak ada `resume()`. Baik tombol Putar `PlayerScreen`
(`PlayerViewModel.togglePlayPause`) maupun MiniPlayer memanggil
`play(songId)` lagi setelah jeda → lagu mulai dari awal. Selain itu
`NowPlayingState` (`MainActivity.kt:55`) hanya dicerminkan dari
`PlayerViewModel` selama layar player tampil; jeda lewat MiniPlayer
saat layar player tidak tampil tidak tercermin di ViewModel, dan
sebaliknya (didokumentasikan di komentar kedua file). Keduanya sembuh
bila 4.1 dikerjakan (satu pemilik status playback).

## 5. Yang dikerjakan agen #9 (konteks review ini)

- `NavGraph.kt`: rute `player/{songId}?coverUrl={coverUrl}` dan
  `lyrics/{songId}?artist={artist}&title={title}` terhubung ke
  `PlayerScreen` / `LyricsScreen` asli; artist/album/playlist ke
  `ArtistScreen` / `AlbumScreen` / `PlaylistScreen` asli dengan id
  diteruskan ke ViewModel; `PlaceholderScreen` dihapus; tombol
  "← Kembali" di semua layar detail + player + lirik.
- `MainActivity.kt`: satu `PlayerRepository` (lihat 4.1), `Scaffold` +
  bottom bar Beranda/Cari, `MiniPlayer` di atas bottom bar saat lagu
  dibuka (kecuali di layar player penuh).
- Tes: `app/src/test/java/com/musictoday/ui/navigation/RoutesTest.kt`
  (TDD, 8 tes route builder + encoding).

## 6. BELUM TERVERIFIKASI (tanpa build Gradle)

- Kompilasi `NavGraph.kt` / `MainActivity.kt` / `RoutesTest.kt`:
  tidak ada `kotlinc`/`gradle` di VM ini; `./gradlew test` belum bisa
  dijalankan (blocker approval, sama seperti Task 3/4/5).
- Tes di atas (8 tes) ditulis dulu (merah: `Routes.player`,
  `Routes.lyrics`, `routeForItem` belum ada saat tes ditulis), belum
  dieksekusi — status hijau BELUM terbukti.
- Alur nyata (tap lagu → player → lirik → kembali; MiniPlayer
  muncul/hilang) belum diuji di perangkat/emulator.
- Perilaku runtime C3 (aplikasi start → service play tanpa crash)
  masih klaim dari pembacaan kode, bukan eksekusi.
