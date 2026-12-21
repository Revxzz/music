# Audit Statis Kotlin — Player / Playback (Worker A2)

- **Repo:** `~/workspace/musictoday-rebuild`
- **Branch:** `plan/rebuild-2026-12-20`
- **HEAD:** `4126baf` ("Ledger: diagnosis daemon Gradle 01:09 WIB")
- **Tanggal audit:** 2026-12-21 (01:35–02:00 WIB)
- **Auditor:** worker A2 (tim 50 agent rebuild MusicToday)
- **Ruang lingkup:** lapisan player/playback saja — `PlaybackService`, `PlayerRepository`,
  `RustAudioSource`, `AudioSource`, wiring ExoPlayer/Media3, sleep timer,
  queue/shuffle/repeat, STATE_ENDED autoplay, `peekNextId`/`prefetch`;
  plus file yang bersentuhan langsung: `PlayerViewModel`, `MainActivity`
  (listener STATE_ENDED + MiniPlayer), `MusicTodayApp` (wiring engine),
  `LyricsScreen` (posisi playback), `RustDownloadUrlProvider` +
  `DownloadUrlProvider` (jalur unduhan, singkat), `NavGraph` (hanya
  penerusan `playbackEnded` ke `PlayerViewModelFactory`).
- **Metode:** baca-saja, tanpa mengubah kode. Semua file utama dibaca penuh
  (`PlaybackService.kt` 265 baris, `PlayerRepository.kt` 579 baris,
  `AudioSource.kt` 99 baris, `RustAudioSource.kt` 90 baris,
  `PlayerViewModel.kt` 777 baris, `MainActivity.kt`, `MusicTodayApp.kt`,
  `LyricsScreen.kt`, `RustDownloadUrlProvider.kt`); setiap rujukan simbol
  dicek silang dengan `grep` ke file definisinya (binding UniFFI
  `musictoday_core.kt`, `MusicRepository.kt`, `DownloadWorker.kt`, tes).
  API Media3 diverifikasi terhadap referensi resmi Android Developers
  (`MediaSession.Callback`, `MediaSession.Builder`, `SessionResult`,
  diakses 2026-12-21) dan panduan migrasi Media3.
- **Yang TIDAK dilakukan (sesuai tugas):** Gradle/`gradlew` TIDAK dijalankan
  dalam bentuk apa pun, tidak diminta approval-nya, tidak didiagnosis.
  Tidak ada tes Kotlin yang dieksekusi. **Tidak ada klaim tes Kotlin lolos.**

## Ringkasan eksekutif

**Vonis: lapisan player/playback TIDAK siap kompilasi.**

Satu file — `app/src/main/java/com/musictoday/player/PlaybackService.kt` —
mengandung **6 (enam) error kompilasi yang pasti (kategori a)**, semuanya
terkonsentrasi di `SessionCallback` dan pembangunan `MediaSession`.
Karena satu error kompilasi saja sudah menggagalkan kompilasi seluruh modul
`app`, keenam temuan ini memblokir kompilasi **semua** kode Kotlin
(main + test), bukan hanya playback.

Di luar file itu, lapisan player/playback **bersih pada pemeriksaan statis**:
`PlayerRepository`, `AudioSource`, `RustAudioSource`, `PlayerViewModel`,
`RustDownloadUrlProvider`, dan wiring `MainActivity`/`MusicTodayApp`/
`NavGraph`/`LyricsScreen` tidak menunjukkan import hilang, simbol tak
terdefinisi, atau ketidakcocokan nama/tipe (lihat §4, tabel "diperiksa dan OK").
Satu-satunya kandidat lain adalah satu pemanggilan extension function
berbentuk tak idiomatis di `PlayerViewModel.kt:68` (kategori b — butuh
verifikasi kompiler, bukan vonis pasti).

Temuan terberat bukan sekadar 6 baris yang salah ketik: **seluruh desain
`SessionCallback` meniru API yang tidak ada di Media3**. Metode
`onPlay`/`onPause`/`onStop`/`onPlayFromMediaId` dan pemanggilan
`setCallback(callback, Handler)` berasal dari API lama
(`android.media.session.MediaSession.Callback` /
`MediaSessionCompat.Callback`), bukan dari
`androidx.media3.session.MediaSession.Callback` yang di-import file ini.
Di Media3, perintah play/pause/stop dari notifikasi/controller diteruskan
**langsung ke `Player`** (ExoPlayer), dan satu-satunya titik intersepsi
adalah `onAddMediaItems`/`onSetMediaItems` (mengembalikan
`ListenableFuture`), `onPlayerCommandRequest`, atau `ForwardingPlayer`.
Artinya perbaikan di sini bukan tambal sulam — callback ini harus
ditulis ulang mengikuti pola Media3 (lihat §5).

**Hitungan temuan**

| Kategori | Jumlah | Keterangan |
|---|---|---|
| (a) Pasti error kompilasi | 6 | Semua di `PlaybackService.kt` (A1–A6) |
| (b) Kemungkinan error | 1 | `PlayerViewModel.kt:68` (B1) |
| (c) Hanya catatan | 14 | Bukan error kompilasi; sebagian berdampak runtime (C1–C14) |

**Dua engine playback?** Tidak ada. `grep` membuktikan hanya ada **satu**
`ExoPlayer.Builder` di seluruh `app/src/main`
(`PlaybackService.kt:148`) dan satu konstruksi `PlayerRepository`
(`PlaybackService.kt:149`); `MainActivity` memakai `getEngine`
(`MainActivity.kt:120`); satu-satunya adapter `Player`→ExoPlayer adalah
`ExoPlayerPlayer` (`PlaybackService.kt:193-211`). Namun ada **dua jalur
kontrol** menuju mesin yang sama (MediaController vs repository langsung)
yang bisa membuat state `playing` divergen — lihat C1.

---

## (a) Pasti error kompilasi

Semua temuan (a) ada di `app/src/main/java/com/musictoday/player/PlaybackService.kt`.
Acuan: referensi API `androidx.media3.session.MediaSession.Callback`
(media3 `1.5.0`, sesuai `app/build.gradle.kts:98-100` yang mem-pin
`media3 = "1.5.0"`) — daftar metodenya adalah: `onAddMediaItems`,
`onConnect`, `onConnectAsync`, `onCustomCommand`, `onDisconnected`,
`onMediaButtonEvent`, `onPlaybackResumption`, `onPlayerCommandRequest`,
`onPlayerInteractionFinished`, `onPostConnect`, `onSetMediaItems`,
`onSetRating`. **Tidak ada** `onPlay`, `onPause`, `onStop`, atau
`onPlayFromMediaId` di interface itu, di versi 1.5.0 maupun di referensi
terbaru. Panduan migrasi Media3 menegaskan hal yang sama: perintah
`playFrom*` dari API lama dilayani lewat `onAddMediaItems`, bukan lewat
callback `onPlayFromMediaId`.

### A1 — `onPlay` meng-override sesuatu yang tidak ada

- **File:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:220-224`
- **Bukti (grep):**

  ```
  app/src/main/java/com/musictoday/player/PlaybackService.kt:220:        override fun onPlay(session: MediaSession, controller: MediaSession.ControllerInfo): Int {
  app/src/main/java/com/musictoday/player/PlaybackService.kt:222:            return SessionResult.RESULT_SUCCESS
  ```

- **Kode:**

  ```kotlin
  override fun onPlay(session: MediaSession, controller: MediaSession.ControllerInfo): Int {
      resumeCurrent()
      return SessionResult.RESULT_SUCCESS
  }
  ```

- **Alasan pasti error:** `androidx.media3.session.MediaSession.Callback`
  tidak mendeklarasikan `onPlay`. Kotlin menolak `override` terhadap
  metode yang tidak ada di supertype (`"onPlay overrides nothing"`).
  Metode `onPlay()` tanpa argumen dan bertipe `Unit` hanya ada di API lama
  (`android.media.session.MediaSession.Callback`,
  `MediaSessionCompat.Callback`) — bukan yang di-import file ini
  (`PlaybackService.kt:9`, `import androidx.media3.session.MediaSession`).

### A2 — `onPlayFromMediaId` meng-override sesuatu yang tidak ada

- **File:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:225-247`
- **Bukti (grep):**

  ```
  app/src/main/java/com/musictoday/player/PlaybackService.kt:225:        override fun onPlayFromMediaId(
  app/src/main/java/com/musictoday/player/PlaybackService.kt:241:                SessionResult.RESULT_SUCCESS
  app/src/main/java/com/musictoday/player/PlaybackService.kt:246:                SessionResult.RESULT_ERROR
  ```

- **Kode (ringkas):**

  ```kotlin
  override fun onPlayFromMediaId(
      session: MediaSession,
      controller: MediaSession.ControllerInfo,
      mediaId: String,
      extras: Bundle
  ): Int {
      return try {
          repository.play(mediaId)
          SessionResult.RESULT_SUCCESS
      } catch (e: Exception) {
          Log.e("PlaybackService", "play($mediaId) gagal", e)
          repository.reportPlaybackError(repository.errorMessageFor(e))
          repository.pause()
          SessionResult.RESULT_ERROR
      }
  }
  ```

- **Alasan pasti error:** sama seperti A1 — `onPlayFromMediaId` tidak ada
  di `androidx.media3.session.MediaSession.Callback`. Ini sekaligus
  **inti desain yang runtuh**: seluruh jalur "notifikasi → ambil URL stream
  lewat `repository.play(mediaId)`" digantungkan pada metode ini, termasuk
  komentar I1/I2 tentang HandlerThread anti-ANR (`PlaybackService.kt:52-67`)
  dan penanganan error I2 (`:238-246`). Di Media3, `playFromMediaId` dari
  controller lama diterjemahkan sesi menjadi `onAddMediaItems` (dan
  `onSetMediaItems`), yang mengembalikan `ListenableFuture` — di situlah
  pengambilan URL harus dilakukan, bukan di callback sinkron ini.
- **Catatan:** baris `:246` juga mengandung A6 (lihat bawah) — satu baris,
  dua error independen.

### A3 — `onPause` meng-override sesuatu yang tidak ada

- **File:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:250-253`
- **Bukti (grep):**

  ```
  app/src/main/java/com/musictoday/player/PlaybackService.kt:250:        override fun onPause(session: MediaSession, controller: MediaSession.ControllerInfo): Int {
  app/src/main/java/com/musictoday/player/PlaybackService.kt:252:            return SessionResult.RESULT_SUCCESS
  ```

- **Alasan pasti error:** `onPause` tidak ada di
  `androidx.media3.session.MediaSession.Callback` (alasan yang sama dengan
  A1; `onPause()` hanya ada di API lama).

### A4 — `onStop` meng-override sesuatu yang tidak ada

- **File:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:255-263`
- **Bukti (grep):**

  ```
  app/src/main/java/com/musictoday/player/PlaybackService.kt:255:        override fun onStop(session: MediaSession, controller: MediaSession.ControllerInfo): Int {
  app/src/main/java/com/musictoday/player/PlaybackService.kt:262:            return SessionResult.RESULT_SUCCESS
  ```

- **Alasan pasti error:** `onStop` tidak ada di
  `androidx.media3.session.MediaSession.Callback` (alasan yang sama dengan
  A1; `onStop()` hanya ada di API lama).
- **Dampak desain (bila callback ini dihapus begitu saja agar kompilasi
  lolos):** perintah Stop dari notifikasi akan diteruskan MediaSession
  langsung ke `ExoPlayer.stop()` tanpa melewati `repository.stop()`
  (`PlayerRepository.kt:353-361`) — `playing` milik repository tetap
  `true` dan sleep timer tidak dibatalkan. Perbaikan #15 (stop berarti
  STOP) ikut hilang bersama callback ini. Lihat juga C1.

### A5 — `MediaSession.Builder.setCallback` dipanggil dengan 2 argumen; overload itu tidak ada

- **File:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:80-93`
- **Bukti (grep + baca):**

  ```
  app/src/main/java/com/musictoday/player/PlaybackService.kt:80:            .setCallback(
  app/src/main/java/com/musictoday/player/PlaybackService.kt:81:                SessionCallback(repository, { player.play() }, { stopSelf() }),
  app/src/main/java/com/musictoday/player/PlaybackService.kt:82:                Handler(thread.looper),
  ```

- **Kode:**

  ```kotlin
  mediaSession = MediaSession.Builder(this, player)
      .setCallback(
          SessionCallback(repository, { player.play() }, { stopSelf() }),
          Handler(thread.looper),
      )
      .build()
  ```

- **Alasan pasti error:** `MediaSession.Builder` (media3) hanya punya
  `setCallback(MediaSession.Callback)` — **satu argumen**. Tidak ada
  overload `(Callback, Handler)` di referensi `MediaSession.Builder`
  (versi terbaru maupun cermin 1.5.0-alpha01). Bentuk dua argumen itu
  milik API lama (`MediaSession.setCallback(callback, handler)` pada
  platform/`MediaSessionCompat`).
- **Dampak desain (lebih besar dari satu baris):** seluruh alasan
  keberadaan `HandlerThread("playback-session")`
  (`PlaybackService.kt:70-78`) adalah "callback harus jalan di thread
  latar supaya `play()` sinkron tidak ANR". Di Media3, metode callback
  **dijadwalkan di application thread milik player** (dokumentasi
  `MediaSession`: *"Callback methods will be called on the application
  thread associated with the application looper of the underlying Player"* —
  untuk ExoPlayer yang dibuat di main thread, itu main thread), dan
  Builder tidak menyediakan cara mengganti thread itu. Jadi setelah A5
  diperbaiki dengan menghapus argumen `Handler`, premis anti-ANR I1
  tetap runtuh: intersepsi yang benar harus **asinkron**
  (`ListenableFuture` dari `onAddMediaItems`/`onSetMediaItems`, atau
  `onPlayerCommandRequest` + pemutaran di thread IO), bukan `play()`
  sinkron di callback. `HandlerThread` dan `callbackThread`
  (`PlaybackService.kt:75-78, 109-110`) menjadi kode mati.

### A6 — `SessionResult.RESULT_ERROR` tidak ada; konstanta yang benar bernama lain

- **File:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:246`
  (di dalam `onPlayFromMediaId`, lihat A2)
- **Bukti (grep):**

  ```
  app/src/main/java/com/musictoday/player/PlaybackService.kt:246:                SessionResult.RESULT_ERROR
  ```

- **Alasan pasti error:** `androidx.media3.session.SessionResult` tidak
  mendefinisikan konstanta `RESULT_ERROR`. Daftar konstantanya (referensi
  resmi): `RESULT_SUCCESS = 0`, `RESULT_INFO_SKIPPED = 1`,
  `RESULT_ERROR_UNKNOWN = -1`, `RESULT_ERROR_BAD_VALUE = -3`,
  `RESULT_ERROR_INVALID_STATE = -2`, `RESULT_ERROR_IO = -5`,
  `RESULT_ERROR_NOT_SUPPORTED = -6`,
  `RESULT_ERROR_PERMISSION_DENIED = -4`, plus varian
  `RESULT_ERROR_SESSION_*`. Yang dipakai di tempat lain file ini —
  `SessionResult.RESULT_SUCCESS` (`:222, :241, :252, :262`) — **ada**
  (`= 0`), jadi import-nya (`PlaybackService.kt:11`) benar; hanya
  `RESULT_ERROR` yang salah nama. Pengganti yang dimaksud hampir pasti
  `SessionResult.RESULT_ERROR_UNKNOWN`.
- **Catatan:** karena A2 sudah membuat seluruh fungsi ini gagal kompilasi,
  A6 hanya terlihat setelah A2 diperbaiki — tapi ia error independen,
  bukan bayangan A2.

### Konsekuensi gabungan (a)

1. Modul `app` **tidak dapat dikompilasi sama sekali** (main + test) selama
   `PlaybackService.kt` seperti ini — 6 error di 1 file memblokir semua
   verifikasi kompiler atas 304+ tes Kotlin dan seluruh lapisan lain.
   Klaim "siap kompilasi" untuk lapisan player **tidak dapat diberikan**.
2. Jalur kontrol notifikasi/lock-screen/Auto (tombol Play/Pause/Stop dan
   play-by-mediaId) **tidak punya implementasi yang bisa jalan** dalam
   bentuk sekarang; perbaikan memerlukan penulisan ulang `SessionCallback`
   ke pola Media3 (lihat §5), bukan sekadar ganti nama metode.
3. Dokumen-dokumen lama yang menyatakan jalur ini "TERTUTUP di kode"
   (mis. `docs/analysis/FINAL-REVIEW.md:153-154` untuk I1/I2,
   `docs/analysis/PLAYBACK-REVIEW.md:37-55` untuk `onPlay`/
   `onPlayFromMediaId`, `docs/analysis/R2-VERIFICATION.md:211` untuk
   `onStop`) mendeskripsikan perilaku kode yang **tidak pernah bisa
   dikompilasi** — status "tertutup" itu tidak berdasar. (Ini temuan
   tentang dokumen, bukan tentang kode; dicatat agar koordinator tidak
   mengandalkan status lama tersebut.)

---

## (b) Kemungkinan error

### B1 — Pemanggilan extension function dengan nama berkualifikasi penuh tanpa receiver eksplisit

- **File:** `app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt:68`
- **Bukti (grep):**

  ```
  app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt:68:    coverUrl = com.musictoday.data.smallThumbnail()?.url,
  ```

- **Konteks:** baris ini ada di dalam
  `fun MusicItem.toQueueTrack(): QueueTrack` (`PlayerViewModel.kt:64-70`),
  yang receiver implisitnya adalah `MusicItem`. Fungsi yang dipanggil
  adalah extension `fun MusicItem.smallThumbnail(): Thumbnail?`
  (`app/src/main/java/com/musictoday/data/MusicRepository.kt:178`).
  Semua pemakaian lain di repo memakai bentuk normal dengan import +
  receiver eksplisit, mis. `NavGraph.kt:30` (`import
  com.musictoday.data.smallThumbnail`) + `NavGraph.kt:104,172`
  (`item.smallThumbnail()?.url`), `HomeScreen.kt:214`,
  `SearchScreen.kt:200`. Hanya `PlayerViewModel.kt:68` yang memakai
  bentuk berkualifikasi penuh tanpa receiver.
- **Status:** **belum dapat diputus tanpa kompiler.** Bentuk
  `paket.extension()` dengan receiver implisit dari scope sekitar
  kemungkinan besar diterima Kotlin (receiver diambil dari `this`
  implisit), tetapi bentuk ini tidak idiomatis, tidak dipakai di tempat
  lain, dan tidak bisa saya buktikan tanpa `kotlinc`/Gradle — yang
  dilarang dalam tugas ini. Bila ternyata ditolak kompiler, pesannya
  adalah tidak ada nilai untuk parameter receiver.
- **Perbaikan aman (satu baris, tanpa mengubah perilaku):**
  `coverUrl = smallThumbnail()?.url` dengan
  `import com.musictoday.data.smallThumbnail` di kepala file, atau
  `this.smallThumbnail()?.url`.
- **Bukti pendukung bahwa isinya benar:** `MusicItem` punya
  `thumbnails` (`musictoday_core.kt:2536`), `smallThumbnail()` ada dan
  mengembalikan `Thumbnail?` dengan `.url: String`
  (`musictoday_core.kt:2907-2910` untuk `Thumbnail.url`); jadi
  **bila** pemanggilannya diterima kompiler, tipenya cocok
  (`coverUrl: String?` di `QueueTrack`, `PlayerViewModel.kt:41-46`).

Tidak ada temuan (b) lain. Secara khusus, hal-hal berikut sempat dicurigai
tetapi **terbukti cocok** setelah dicek silang (detail di §4):
`SessionResult.RESULT_SUCCESS` (ada, §A6), `MediaSession.Builder(context,
player)` + `.build()` (ada), `MediaSessionService.onGetSession`
(tanda tangan cocok), `PlaybackEngine` berkonstruktor `internal` yang
dikembalikan `getEngine` (sah — pemakaian `.repository`/`.exoPlayer`
dari modul yang sama), dan pemanggilan `PlayerRepository(...)` dengan
argumen bernama di `PlaybackService.kt:149-171` (cocok dengan parameter
konstruktor `PlayerRepository.kt:157-176`).

---

## (c) Hanya catatan (bukan error kompilasi)

### C1 — Satu mesin, tetapi dua jalur kontrol yang bisa membuat state divergen

- **Bukti mesin tunggal (grep):**

  ```
  app/src/main/java/com/musictoday/player/PlaybackService.kt:148:                val player = ExoPlayer.Builder(appContext).build()
  app/src/main/java/com/musictoday/player/PlaybackService.kt:149:                val repository = PlayerRepository(
  app/src/main/java/com/musictoday/MainActivity.kt:120:                    PlaybackService.getEngine(context).repository
  ```

  Tidak ada `ExoPlayer.Builder`, `PlayerRepository(...)`, atau
  `MediaPlayer` lain di `app/src/main`. Klaim "SATU mesin playback"
  di KDoc `PlaybackService.kt:117-135` benar pada tataran konstruksi.
- **Tetapi:** `ExoPlayer` yang sama digerakkan lewat dua jalur yang tidak
  saling tahu — (i) `MediaController`/`MediaSession` (MiniPlayer
  `MainActivity.kt:196-201`: `controller.play()`/`controller.pause()`,
  dan notifikasi) yang memanggil metode `Player` langsung, dan
  (ii) `PlayerRepository` yang menyimpan `playing: Boolean` sendiri
  (`PlayerRepository.kt:176, 318-320`). Tidak ada `Player.Listener`
  yang menyinkronkan keduanya (lihat C2). Contoh konkret divergensi:
  `SessionCallback.onPlay` yang direncanakan (`PlaybackService.kt:220-224`)
  memanggil `player.play()` **tanpa** menyetel `repository.playing =
  true`; sebaliknya perintah Stop/Pause dari notifikasi (setelah A1–A4
  diperbaiki dengan benar) harus diteruskan ke `repository.stop()`/
  `repository.pause()` atau state `isPlaying` di UI akan basi. Ini
  masalah runtime/desain, bukan kompilasi.

### C2 — Tidak ada `Player.Listener` pada ExoPlayer di mana pun: error player tidak pernah diamati

- **Bukti (grep):** `addListener` / `Player.Listener` menghasilkan **nol**
  hasil di `app/src/main/java/com/musictoday/player/` dan
  `app/src/main/java/com/musictoday/rust/`; satu-satunya
  `Player.Listener` di aplikasi ada pada `MediaController` di
  `MainActivity.kt:141-156` (`onIsPlayingChanged`,
  `onPlaybackStateChanged`), bukan pada ExoPlayer.
- **Dampak:** `Player.Listener.onPlayerError` (mis. URL tidak bisa
  dibuka, format tidak didukung, jaringan putus saat streaming) tidak
  pernah ditangani — tidak masuk `PlayerRepository.playbackError`
  (`PlayerRepository.kt:203-204`), tidak tampil ke user, tidak menghentikan
  `playing`. Jalur error bersama I2
  (`PlayerRepository.kt:286-295`, `playGuarded`) hanya menutup kegagalan
  `AudioSource.getAudio()` (sebelum audio sampai ke player), bukan
  kegagalan **pemutaran itu sendiri**. `ExoPlayerPlayer`
  (`PlaybackService.kt:193-211`) juga tidak memasang error listener.
  Catatan, bukan error kompilasi — tetapi lubang penanganan error yang
  diminta tugas untuk diperiksa.

### C3 — Autoplay STATE_ENDED sepenuhnya bergantung pada Activity yang hidup + controller yang terhubung

- **Bukti rantai (grep):** `MainActivity.kt:148-155` (listener
  `onPlaybackStateChanged` → `playbackState == Player.STATE_ENDED` →
  `playbackEnded.tryEmit(...)`) → `NavGraph.kt:162, 299-307`
  (meneruskan `playbackEnded` ke `PlayerViewModelFactory`) →
  `PlayerViewModel.kt:269-278` (koleksi flow, hanya bila
  `autoAdvanceEnabled`). Rantai ini sendiri konsisten tipenya
  (`Flow<String>?`, `MutableSharedFlow<String>(extraBufferCapacity = 1)`
  di `MainActivity.kt:130`).
- **Kelemahan:** bila Activity dihancurkan (pemutaran background murni)
  atau `MediaController` belum/gagal terhubung
  (`MainActivity.kt:178-196`, kegagalan hanya di-`Log.w`), tidak ada
  sinyal ENDED sama sekali dan antrean tidak maju. Fallback pengamat
  posisi (`PlayerViewModel.kt:692-711`) hanya jalan bila
  `autoAdvanceEnabled` **dan** durasi lagu diketahui
  (`trackMeta[currentSongId]?.durationSeconds`); durasi `null` —
  mis. dari antrean `QueueTrack` tanpa `durationSeconds` —
  membuat fallback diam (`:698` langsung `return`). Tambahan:
  `onSongFinished` menolak bila `_uiState.value.isPlaying` false
  (`PlayerViewModel.kt:674`), jadi event ENDED yang tiba saat state UI
  belum sinkron (lihat C1) diabaikan.

### C4 — ExoPlayer tidak pernah di-release; `close()` dan `PlaybackService.setSleepTimer` tidak pernah dipanggil siapa pun

- **Bukti (grep):** tidak ada `exoPlayer.release()` di `app/src/main`
  (hanya `mediaSession?.release()` di `PlaybackService.kt:103`);
  `PlayerRepository.close()` (`PlayerRepository.kt:381-383`) tidak
  dipanggil dari file mana pun; `PlaybackService.setSleepTimer`
  (`PlaybackService.kt:111-113`) tidak dipanggil dari file mana pun —
  jalur UI memakai `PlayerViewModel.setSleepTimer`
  (`PlayerViewModel.kt:741-747`) → `PlayerRepository.setSleepTimer`
  (`PlayerRepository.kt:567-577`).
- **Dampak:** pelepasan ExoPlayer yang tidak pernah terjadi adalah
  "by design" menurut KDoc process-scoped (`PlaybackService.kt:91-110`),
  tetapi berarti tidak ada titik keluar yang bersih untuk mesin
  (mis. saat aplikasi benar-benar selesai); `close()` menjadi API mati.
  `PlaybackService.setSleepTimer` yang mati membuat komentar
  "Sleep timer dari UI: matikan playback lalu lepas service"
  (`PlaybackService.kt:110`) tidak pernah terwujud — dari UI, timer
  habis hanya `pause()` + membersihkan penanda
  (`PlayerViewModel.kt:742-744`), service/notifikasi tetap ada. Bukan
  error kompilasi.

### C5 — Pemanggilan ExoPlayer dilakukan sambil memegang `lock` repository

- **Bukti (grep):** `PlayerRepository.kt:315-318` — `player.setMediaUrl`
  + `player.play()` berada di dalam `synchronized(lock)` di
  `playInternal`; `PlayerRepository.kt:511` — `player.stop()` di dalam
  `synchronized(lock)` di `step()` saat ujung antrean (repeat OFF);
  `PlayerRepository.kt:402` — `player.stop()` di dalam lock di
  `nextInternal`. `ExoPlayerPlayer.setMediaUrl`
  (`PlaybackService.kt:196-199`) memanggil `exoPlayer.prepare()`,
  yang dapat memicu callback player secara sinkron/asinkron.
- **Dampak:** potensi deadlock/penahanan lock bila callback player
  (yang belum ada hari ini, lihat C2) suatu hari memanggil kembali
  repository; dan `prepare()` yang berat tertahan di lock yang juga
  melindungi `isPlaying`/antrean. KDoc `PlayerRepository.kt:136-146`
  menyatakan `getAudio` sengaja di luar lock, tetapi `setMediaUrl`/
  `play`/`stop` tidak. Catatan desain; perilaku sekarang (tanpa
  listener player) aman secara praktis.

### C6 — Sleep timer: perilaku benar di jalur UI, tetapi ada dua definisi "habis"

- **Bukti:** `PlayerRepository.setSleepTimer`
  (`PlayerRepository.kt:567-577`): `minutes <= 0` membatalkan;
  saat habis → `pause()` + `onElapsed()`. `PlayerViewModel.setSleepTimer`
  (`PlayerViewModel.kt:741-747`) memasang `onElapsed` yang menyetel
  `isPlaying = false, sleepTimerMinutes = null`; tombol 15/30/60 +
  "Matikan" ada di `PlayerScreen.kt:160-175`.
  `RealSleepTimerScheduler` (`PlayerRepository.kt:41-100`) membuat ulang
  executor secara malas setelah `shutdown()` — konsisten dengan klaim
  Fix Pass 3 item 4; `shutdownTimers()` (`:372-380`) idempotent dan
  tidak menyentuh player/antrean.
- **Catatan:** `PlaybackService.setSleepTimer` (`PlaybackService.kt:111-113`)
  menambahkan `stopSelf()` pada `onElapsed`, tetapi karena tidak
  pernah dipanggil (C4), perilaku itu tidak ada di jalur nyata.

### C7 — Komentar usang: `previous(id)` masih mengklaim repository tidak punya `previous()`

- **Bukti:** KDoc `PlayerViewModel.kt:576-581` — *"`PlayerRepository`
  tidak punya `previous()` khusus — pergantian lagu selalu lewat
  `next(id)`"* — padahal `PlayerRepository.previous()` tanpa argumen
  **ada** (`PlayerRepository.kt:498`) dan `previous()` tanpa argumen di
  ViewModel sudah memakainya (`PlayerViewModel.kt:586-625`).
  `previous(id)` berargumen tetap merutekan lewat `player.next(id)`
  (`PlayerViewModel.kt:590-606`) — benar secara perilaku (stop lalu
  play), tetapi KDoc menyesatkan dan berisiko memicu "perbaikan" yang
  salah. Hanya komentar.

### C8 — Peek/prefetch: logika konsisten, residu 2× `audio()` yang terdokumentasi masih ada

- **Bukti:** `peekNextId()`/`peekPreviousId()`
  (`PlayerRepository.kt:472-490`) murni — hanya membaca state di
  dalam `synchronized(lock)`, tanpa `getAudio`, tanpa mengubah antrean;
  hasil `null` di ujung antrean (repeat OFF) konsisten dengan `next()`
  yang berhenti (`computeStepLocked`, `PlayerRepository.kt:529-547`).
  `PlayerViewModel.advance()` (`PlayerViewModel.kt:497-547`) dan
  `previous()` (`:586-625`) memakai pola
  peek → `prefetchStream` (`:485-495`) → `nextWithStream`
  (`PlayerRepository.kt:395-397`), dengan fallback ke jalur lama bila
  prefetch gagal. `playWithStream` (`:282-284`) + `nextWithStream`
  memakai stream yang dipasok bila segar, refresh sekali bila
  `expiresInSeconds < 60` (`playInternal`, `:297-313`).
- **Residu (sesuai KDoc `PlayerViewModel.kt:120-130` sendiri):**
  `next(id)`/`previous(id)` berargumen bila `trackMeta` miss masih
  memanggil `audio()` 2×, dan jalur fallback prefetch-gagal juga 2×.
  Bukan error — dicatat karena tugas meminta `peekNextId`/prefetch
  diperiksa, dan verifikasi ini yang bisa saya berikan secara statis.

### C9 — `getEngine` mengunci audio source dari pemanggil pertama, selamanya

- **Bukti:** `PlaybackService.kt:126-175` — `@Volatile private var
  engine` + double-checked locking; `audioSource` dipilih sekali:
  `audioSourceFactory?.invoke() ?: app?.audioSource ?:
  RustAudioSource()` (`:145-147`), lalu `engine` tidak pernah
  diganti. `MusicTodayApp.onCreate` memasang factory ke instance
  bersama (`MusicTodayApp.kt:78`), sehingga jalur produksi benar.
- **Catatan:** bila ada pemanggil lebih awal yang **bukan**
  `MusicTodayApp` — mis. `LyricsScreen` memanggil `getEngine(context)`
  di `remember` (`LyricsScreen.kt:69-75`) saat preview/tes Compose, atau
  tes yang memakai context lain — mesin dibangun di atas
  `RustAudioSource()` baru (= `MusicToday()` baru, pool reqwest +
  flag fallback sendiri) dan **dipakai selamanya** oleh semua pemanggil
  berikutnya, meruntuhkan invarian "satu instance MusicToday bersama"
  (F1/F4, `MusicTodayApp.kt:11-40`). Tidak ada pemanggil seperti itu
  di jalur produksi hari ini (semua lewat Activity/Service setelah
  `Application.onCreate`), tetapi tidak ada penjaga terhadap urutan
  pemanggilan ini.

### C10 — Jalur error `getAudio`: pemetaan exception benar; satu API validasi tidak dipakai

- **Bukti:** `RustAudioSource.getAudio`
  (`RustAudioSource.kt:79-89`) hanya memetakan
  `BridgeException.Network` (dengan `v1: String`,
  `musictoday_core.kt:2976-2981`) menjadi `IOException` — persis yang
  di-retry sekali oleh `PlayerRepository.fetchAudio`
  (`PlayerRepository.kt:338-348`, hanya `IOException`); varian
  `Http`/`Api`/`Json`/`RateLimited` dibiarkan lewat (bukan sementara,
  tidak di-retry) — sesuai KDoc. `errorMessageFor`
  (`PlayerRepository.kt:235-243`) memetakan `IOException` /
  `IllegalStateException` / `IllegalArgumentException` ke pesan
  Indonesia; `playGuarded` (`:287-295`) mengisi `playbackError` lalu
  melempar ulang — kontrak throw dipertahankan.
- **Catatan:** `AudioSource.getAudioValidated`
  (`AudioSource.kt:81-97`) — guard URL kosong + `expiresInSeconds`
  negatif — **tidak dipakai oleh siapa pun**; `PlayerRepository`
  memvalidasi inline (`require(info.url.isNotBlank())`,
  `PlayerRepository.kt:314`). API mati, bukan error. (Validasi
  `expiresInSeconds >= 0` dari `getAudioValidated` juga tidak terjadi
  di jalur `play()` — tetapi `toStreamInfo` sudah men-clamp ke 0,
  `RustAudioSource.kt:33-40`, jadi tidak ada celah praktis.)

### C11 — `LyricsScreen` memanggil `getEngine` dari Composable

- **Bukti:** `LyricsScreen.kt:66-77` — `remember(context) { try {
  { PlaybackService.getEngine(context).repository.positionMs } }
  catch (e: Exception) { null } }`, lalu polling tiap 500 ms
  (`:78-85`) ke `LyricsViewModel.updatePosition`
  (`LyricsViewModel.kt:172-177`).
- **Catatan:** pemanggilan `getEngine` di dalam `remember` adalah efek
  samping konstruksi mesin dari UI (lihat C9); `try/catch`-nya hanya
  melindungi konstruksi, bukan pemanggilan `positionMs` per polling —
  bila `positionMs` melempar di tengah polling, `LaunchedEffect`
  gagal diam-diam dan highlight lirik berhenti. `positionMs` sendiri
  (`PlayerRepository.kt:215-217` → `ExoPlayer.currentPosition`) aman
  dipanggil dari thread mana pun. Bukan error kompilasi.

### C12 — `onPlaybackStarted` tidak menyala untuk resume dari notifikasi

- **Bukti:** callback dipanggil hanya di akhir `playInternal` yang
  sukses (`PlayerRepository.kt:325-330`); jalur resume notifikasi yang
  direncanakan (`PlaybackService.kt:220-224`, `resumeCurrent()` →
  `player.play()` langsung) melewati repository — callback tidak
  menyala, sehingga `startService` penjamin foreground
  (`PlaybackService.kt:153-171`) tidak berjalan untuk resume itu.
  Setelah A1–A4 diperbaiki ke pola Media3, resume harus melewati
  repository (atau callback harus dipanggil dari jalur resume) agar
  invarian "pemutaran jalan ⇒ foreground service jalan" tetap benar.

### C13 — `ExoPlayerPlayer.setMediaUrl` mengganti item lalu `prepare()` setiap lagu; tidak ada `playWhenReady` eksplisit

- **Bukti:** `PlaybackService.kt:196-199` — `setMediaItem` +
  `prepare()`; `play()` (`:202-204`) memanggil `exoPlayer.play()`
  (= `playWhenReady = true`). Karena hanya satu media item yang
  dipegang (`PlayerViewModel.kt:146-151` menjelaskan antrean hidup di
  repository, bukan di ExoPlayer), `onMediaItemTransition` memang
  tidak relevan — KDoc itu benar. Perilaku ini sah di Media3; dicatat
  hanya karena `prepare()` per lagu + tidak adanya `setPlaybackSpeed`/
  seek di abstraksi `Player` (`PlayerRepository.kt:14-27`) berarti
  tidak ada jalan pintas untuk fitur seek/kecepatan dari UI tanpa
  mengubah interface.

### C14 — `MusicTodayApp` / manifest: wiring pendukung terverifikasi

- **Bukti:** `MusicTodayApp.kt:66-79` — `sharedCore` dibangun lewat
  `MusicToday.newWithCache(cacheDir)` (ada di binding,
  `musictoday_core.kt:1900`) dengan fallback `MusicToday()` +
  `Log.w`; `musicRepository`/`audioSource`/`downloadUrlProvider`
  semua di atas `sharedCore` yang sama; `audioSourceFactory`
  dipasang ke `audioSource` yang sama. Manifest
  (`app/src/main/AndroidManifest.xml`) mendeklarasikan
  `.player.PlaybackService` dengan
  `android:foregroundServiceType="mediaPlayback"` + permission
  `FOREGROUND_SERVICE_MEDIA_PLAYBACK` — sesuai tuntutan KDoc
  `PlaybackService.kt:48-50`. `RustDownloadUrlProvider`
  (`RustDownloadUrlProvider.kt:36-58`) memakai `core.download(songId)`
  → `DownloadInfo.proxyUrl: String?` / `downloadUrl: String`
  (`musictoday_core.kt:2272-2286`); override
  `getDownloadUrlWithExtension` cocok dengan interface default
  (`DownloadWorker.kt:36-57`). Semua cocok; tidak ada temuan.

---

## 4. Yang diperiksa dan dinyatakan OK (dengan bukti grep)

| Pemeriksaan | Bukti |
|---|---|
| Import di semua file player | `PlaybackService.kt:3-11`, `PlayerRepository.kt:3-11`, `RustAudioSource.kt:3-8`, `PlayerViewModel.kt:3-23`, `RustDownloadUrlProvider.kt:3` — semua import merujuk simbol yang ada; tidak ada import yang hilang |
| `StreamInfo` | `AudioSource.kt:25` — `data class StreamInfo(url: String, expiresInSeconds: Long, itag: Int)`; dipakai `PlayerRepository.kt:282,395`, `PlayerViewModel.kt:9,367` — tipe cocok |
| `SongStream` → `StreamInfo` | `RustAudioSource.kt:23-42` — `best.url: String`, `best.itag: UInt → toInt()`, `expiresInSeconds: ULong → toLong()`, `fetchedAtUnix: ULong → toLong()`; semua field ada di `musictoday_core.kt:2839-2861` (`AudioFormat` di `:2154-2163`) |
| `MusicToday.audio/download/newWithCache` | `musictoday_core.kt:1489` (`audio`), `:1691` (impl), `:1900` (`newWithCache`), `download` ada di interface (`:1511` dst) |
| `BridgeException.Network.v1` | `musictoday_core.kt:2950, 2976-2981` — `class Network(val v1: String)`; `RustAudioSource.kt:85-87` memakai `e.v1` dengan benar |
| `PlayerRepository` ctor vs pemakaian | Definisi `PlayerRepository.kt:157-176`; `PlaybackService.kt:149-171` memakai argumen bernama (`audioSource`, `player`, `onPlaybackStarted`) + default untuk sisanya; tes memakai posisi yang cocok (`PlaybackEngineWiringTest.kt:118`) |
| `Player` interface + default `positionMs()` | `PlayerRepository.kt:14-27`; `ExoPlayerPlayer` meng-override kelimanya (`PlaybackService.kt:193-211`); fake di tes mengandalkan default (`PlaybackEngineWiringTest.kt:60-70`) — sah |
| Queue/shuffle/repeat API | `setQueue`, `setShuffleMode`, `setRepeatMode`, `next()`, `previous()`, `peekNextId`, `peekPreviousId`, `next(songId)`, `nextWithStream`, `playWithStream` semua didefinisikan (`PlayerRepository.kt:385-498, 567`) dan dipakai dengan tanda tangan yang cocok dari `PlayerViewModel.kt:503,520,590,604,741` |
| Sleep timer | `PlayerRepository.kt:567-577`, `RealSleepTimerScheduler` (`:41-100`), `PlayerViewModel.kt:741-747`, `PlayerScreen.kt:160-175` — tanda tangan dan alur cocok |
| `PlayerViewModelFactory` vs `NavGraph` | Definisi `PlayerViewModel.kt:751-776` (urutan: songId, repository, player, coverUrl, autoplay, initialQueue, initialQueueIndex, playbackEnded); pemakaian `NavGraph.kt:299-307` dalam urutan yang sama |
| STATE_ENDED | `Player.STATE_ENDED` + `Player.Listener.onPlaybackStateChanged` di `MainActivity.kt:141-156` — metode dan konstanta ada di `androidx.media3.common.Player`; `MediaController.Builder(...).buildAsync()` + `releaseFuture` cocok |
| `MediaItem.fromUri`, `ExoPlayer.Builder`, `currentPosition` | `PlaybackService.kt:148, 197-199, 210` — semua API ada di media3-exoplayer 1.5.0 |
| `onGetSession` | `PlaybackService.kt:96-97` — tanda tangan `onGetSession(controllerInfo): MediaSession?` cocok dengan `MediaSessionService` |
| `MusicItem` fields untuk antrean | `musictoday_core.kt:2521-2536` (`id`, `title`, `artists: List<ArtistRef>`, `durationSeconds: ULong?`, `itemType`); `ArtistRef.name` di `:2122-2125`; dipakai `PlayerViewModel.kt:64-70` — cocok |
| `SongStream` fields untuk metadata | `musictoday_core.kt:2839-2861` (`title`, `author`, `duration: String?`, `durationSeconds: ULong?`); dipakai `PlayerViewModel.kt:317-330` — cocok |
| Tes player (statis saja) | 163 `@Test` di `app/src/test/.../player/` + `ui/player/`; spot-check: `PlayerRepositoryTest` memakai `FakePlayer`/`FakeAudioSource`/`RealSleepTimerScheduler`/`repo.close()` (`:795-823`) yang semuanya ada; `PlaybackEngineWiringTest` memakai `onPlaybackStarted` bernama (`:118`) yang cocok. **Tetap: 0 dieksekusi, tidak ada klaim lolos.** |

---

## 5. Arah perbaikan yang disarankan (bukan implementasi — untuk koordinator)

1. **Tulis ulang `SessionCallback` ke pola Media3** (`PlaybackService.kt:210-264`).
   Hapus `onPlay`/`onPause`/`onStop`/`onPlayFromMediaId`. Intersepsi
   pemutaran-by-id dilakukan di `onAddMediaItems`/`onSetMediaItems`
   (mengembalikan `ListenableFuture<List<MediaItem>>` — di sini
   `repository.play(id)` yang blocking dapat dijalankan di executor IO
   dan future diselesaikan setelahnya) atau lewat `ForwardingPlayer`
   yang meng-override `play()`/`pause()`/`stop()`. Perintah Stop harus
   tetap sampai ke `repository.stop()` (perbaikan #15) dan membatalkan
   sleep timer.
2. **Hapus argumen `Handler` dari `setCallback`** (`PlaybackService.kt:80-82`)
   dan hapus `HandlerThread("playback-session")` + `callbackThread`
   (`:70-78, 109-110`) — di Media3 tidak ada cara memasang handler
   callback; pekerjaan blocking harus dipindah ke `ListenableFuture`/
   executor, bukan ke thread callback.
3. **Ganti `SessionResult.RESULT_ERROR` → `SessionResult.RESULT_ERROR_UNKNOWN`**
   (`PlaybackService.kt:246`) — dan bila callback baru mengembalikan
   `ListenableFuture<SessionResult>`, bungkus dengan
   `Futures.immediateFuture(SessionResult(...))` (butuh dependensi
   Guava `ListenableFuture` — periksa apakah sudah transitif dari
   media3-session; jangan tambah dependensi tanpa cek).
4. **Pasang `Player.Listener` pada ExoPlayer** (C2) untuk
   `onPlayerError` → `playbackError`, dan jadikan itu — bukan hanya
   `MediaController` di Activity — sumber sinyal STATE_ENDED untuk
   autoplay, supaya auto-advance jalan saat background (C3).
   Sinkronkan `repository.playing` dari listener (`onIsPlayingChanged`)
   untuk menutup divergensi C1/C12.
5. **Perbaiki B1** (`PlayerViewModel.kt:68`) ke bentuk import +
   receiver eksplisit.
6. **Setelah perbaikan:** jalankan `./gradlew :app:testDebugUnitTest`
   (menunggu gate Gradle) — kompilasi adalah bukti pertama; 304+ tes
   tetap harus dieksekusi sebelum ada klaim apa pun tentang kelolosan.
   Verifikasi khusus: `PlaybackEngineWiringTest`,
   `PlayerRepositoryTest`, `PlayerViewModelTest`, `QueueTracksTest`.

## 6. Batasan audit ini

- **Statis saja.** Tanpa kompiler, tidak mungkin membuktikan ketiadaan
  error di luar yang ditemukan — terutama B1 dan kemungkinan perbedaan
  kecil antara media3 1.5.0 yang di-pin dan referensi API terbaru yang
  saya pakai sebagai acuan (untuk `Builder.setCallback` saya
  memverifikasi tambahan lewat cermin 1.5.0-alpha01; untuk
  `MediaSession.Callback` saya bersandar pada fakta bahwa Media3 sejak
  1.0 tidak pernah memiliki `onPlay*` di callback ini + panduan
  migrasi resmi).
- **Tidak menyentuh** `~/workspace/ai-animation-factory`, tidak menulis
  secret/keystore, tidak mengubah satu pun file kode — hanya file
  laporan ini yang ditulis.
- File yang **tidak** diaudit mendalam (di luar ruang lingkup tugas):
  isi penuh `DownloadWorker.kt` (hanya interface + import + pemakaian
  `getDownloadUrlWithExtension` yang dicek), `LyricsViewModel.kt`
  (hanya `updatePosition`/`activeLineIndex`), dan seluruh tes di luar
  spot-check §4.
