# Audit DI Manual — Hilt N7 (Worker H3)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal audit:** 2026-12-21 (WIB)
- **Ruang lingkup:** seluruh dependency injection manual di `app/src/main/java` (bukan generated binding UniFFI di `rust/uniffi/`).
- **Metode:** baca-saja, statis. Seluruh file Kotlin main + tes wiring yang relevan dibaca; `grep` atas konstruktor, factory, dan pemakaian singleton. **Tidak ada kode diubah, tidak ada Gradle/gradlew dijalankan** (Gradle diblokir total), jadi tidak ada temuan yang terverifikasi lewat kompilasi/eksekusi tes — semua penilaian di bawah adalah hasil pembacaan kode.
- **Status tes terkait:** 353 `@Test` di `app/src/test` (dihitung `grep -rho "@Test"`, 2026-12-21), **0 dieksekusi**. Tes wiring yang paling relevan — `SharedCoreWiringTest.kt`, `PlaybackEngineWiringTest.kt`, `DownloadWorkerTest.kt` — menyatakan sendiri di header-nya "BELUM TERVERIFIKASI". Artinya klaim "satu instance bersama" di bawah ini adalah klaim yang didukung pembacaan kode + tes tertulis, bukan bukti runtime.

## 1. Ringkasan eksekutif

DI manual saat ini **strukturnya sudah benar dan cukup untuk v1.0.0 — dengan syarat** (lihat §8). Ini bukan DI yang berantakan: ada satu root komposisi yang jelas (`MusicTodayApp.onCreate`), satu instance Rust core bersama, satu mesin playback, dan satu database Room. Perbaikan besar Fix Pass 2 (F1/F4, satu `sharedCore`) benar-benar sudah diterapkan di jalur produksi, dan duplikasi `MusicToday()` yang dulu ada 4 tempat sudah tidak terjadi lagi di jalur normal.

Namun ada **2 risiko laten kelas startup/correctness** dan sejumlah kebocoran kecil yang semuanya masih bisa diperbaiki tanpa Hilt:

| # | Temuan | Tingkat | Bukti |
|---|--------|---------|-------|
| D1 | `MusicToday()` masih punya 3 parameter default yang diam-diam membuat core baru — duplikasi core bisa hidup lagi lewat satu jalur fallback | **Tinggi (laten)** | `MusicRepository.kt:189`, `RustAudioSource.kt:76`, `RustDownloadUrlProvider.kt:31`; pemicu di `PlaybackService.kt:147` |
| D2 | `workManagerConfiguration` membaca `lateinit downloadUrlProvider`, sementara manifest tidak menonaktifkan `WorkManagerInitializer` default (androidx.startup) — risiko `UninitializedPropertyAccessException` saat start aplikasi | **Tinggi (laten, belum terverifikasi runtime)** | `MusicTodayApp.kt:98-103`, `AndroidManifest.xml` (tidak ada `tools:node="remove"`) |
| D3 | `downloadUrlProvider` satu-satunya `lateinit` tanpa `private set` — bisa ditimpa dari mana saja | Sedang | `MusicTodayApp.kt:70` vs `:58`, `:62`, `:66` |
| D4 | Dua seam global mutable (`coreFactory`, `audioSourceFactory`) — bisa bocor antar tes / antar proses | Sedang | `MusicTodayApp.kt:114`, `PlaybackService.kt:117` |
| D5 | `PlaybackService.getEngine` bergantung diam-diam pada cast `applicationContext as? MusicTodayApp` + factory statis — service locator tersembunyi | Sedang | `PlaybackService.kt:136-147` |
| D6 | `LyricsScreen` memanggil `getEngine` langsung dari Composable (service locator di UI) | Sedang | `LyricsScreen.kt:69-76` |
| D7 | `DownloadWorker.enqueue()` tidak pernah dipanggil dari UI mana pun — fitur unduh punya worker + factory tapi tidak punya pemicu | Sedang (wiring, bukan DI murni) | `grep` pemanggil `enqueue` di main: hanya `DownloadWorker.kt:362` (dirinya sendiri) |
| D8 | `MoodsViewModel` + `MoodsScreen` yatim: tidak ada rute NavGraph, tidak ada factory | Rendah (dead code) | `NavGraph.kt` (tidak ada rute moods); `MoodsScreen.kt` hanya dirujuk dirinya sendiri |
| D9 | `LibraryRepository` dibuat baru di 2 tempat (bukan shared instance) + `LibraryRepository(db)` baru per `doWork()` | Rendah | `NavGraph.kt:233`, `DownloadWorker.kt:215` |
| D10 | Inkonsistensi factory ViewModel: 3 factory eksplisit vs 5 inline; 3 factory membuang parameter `dispatcher` | Rendah | §6.3 |
| D11 | `HomeViewModel`/`SearchViewModel` memakai `viewModelScope` (dispatcher tidak bisa di-inject), sementara 5 ViewModel lain memakai scope sendiri + dispatcher injectable | Rendah | §6.4 |

**Tidak ditemukan:** siklus konstruksi (graf di §3 adalah DAG), duplikasi `ExoPlayer`/`PlayerRepository` di jalur produksi, atau duplikasi `MusicDatabase` (singleton Room benar). Tidak ada dependensi Hilt/Dagger/Koin di `app/build.gradle.kts` — tidak ada DI framework sama sekali, jadi tidak ada konflik migrasi parsial.

**Keputusan yang direkomendasikan untuk N7:** **Hilt TIDAK diperlukan untuk v1.0.0.** Perbaiki D1–D4 (semuanya 1–5 baris, tanpa Hilt), verifikasi D2 pada APK pertama, lalu rilis. Hilt baru layak dipertimbangkan pasca-v1.0.0 bila jumlah ViewModel/Worker bertambah jauh — alasannya di §9.

---

## 2. Graf dependensi (jalur produksi)

```
Application
  MusicTodayApp.onCreate() ──────────────────────────────┐
    │ MusicTodayApp.kt:74-78                             │
    ├─ sharedCore: MusicToday ── newWithCache(cacheDir)  │  MusicTodayApp.kt:87
    │   (fallback: MusicToday() bila newWithCache gagal, :94)
    ├─ musicRepository = RustMusicRepository(sharedCore)  │  MusicRepository.kt:189
    ├─ audioSource     = RustAudioSource(sharedCore)      │  RustAudioSource.kt:76
    ├─ downloadUrlProvider = RustDownloadUrlProvider(sharedCore)
    │                                                    │  RustDownloadUrlProvider.kt:31
    └─ PlaybackService.audioSourceFactory = { audioSource }  PlaybackService.kt:117
    │
    └─ workManagerConfiguration (getter, :98-103)
         └─ DownloadWorker.Factory(db, downloadUrlProvider)
              ├─ MusicDatabase.getInstance(this) ── singleton Room, MusicDatabase.kt:43-56
              └─ downloadUrlProvider (shared)

MainActivity.onCreate() ── startService(PlaybackService) ── MainActivity.kt:112
  ├─ app.musicRepository ────────────────► NavGraph (repository: MusicRepository)
  │    ├─ Home/Search/Artist/Album/Playlist/Lyrics ViewModel (ctor injection, §6.3)
  │    └─ PlayerViewModel (via PlayerViewModelFactory, PlayerViewModel.kt:750)
  └─ PlaybackService.getEngine(ctx).repository ── MainActivity.kt:119-121
       └─ PlaybackEngine (singleton proses, PlaybackService.kt:126-175)
            ├─ ExoPlayer.Builder(appContext).build()      │  PlaybackService.kt:148
            ├─ ExoPlayerPlayer (adapter privat, satu-satunya) │  PlaybackService.kt:190-216
            ├─ PlayerRepository(audioSource, player, onPlaybackStarted)
            │    ├─ audioSource: factory ?: app.audioSource ?: RustAudioSource()  ← D1/D5
            │    ├─ RealSleepTimerScheduler() (default param, PlayerRepository.kt:157-166)
            │    └─ onPlaybackStarted ──► startService(PlaybackService) (callback, bukan ctor)
            └─ dipakai juga oleh:
                 ├─ PlaybackService.onCreate() (MediaSession) ── PlaybackService.kt:74-76
                 └─ LyricsScreen (positionMs polling) ── LyricsScreen.kt:69  ← D6

NavGraph (Library) ── LibraryRepository(MusicDatabase.getInstance(ctx)) ── NavGraph.kt:233  ← D9
  └─ LibraryViewModelFactory(repo) ── LibraryViewModel.kt:130

DownloadWorker.doWork() ── db + urlProvider (dari Factory) + OkHttp DEFAULT_CLIENT (lazy)
  └─ LibraryRepository(db).markDownloaded(...) ── DownloadWorker.kt:215  ← D9
  └─ dipicu oleh: DownloadWorker.enqueue() ── DownloadWorker.kt:361-366
       └─ pemanggil di main: TIDAK ADA  ← D7
```

**Sifat graf:** DAG murni pada konstruksi. Satu-satunya panah "kembali" adalah callback `onPlaybackStarted` (`PlaybackService.kt:149-171` → `startService`), yang dipanggil setelah konstruksi selesai, jadi bukan siklus konstruksi. Tidak ada konstruktor yang memanggil balik pembuatnya.

---

## 3. Inventaris simpul — siapa membuat siapa

### 3.1 Root komposisi: `MusicTodayApp`

| Properti | Dibuat di | Bukti | Status |
|---|---|---|---|
| `sharedCore: MusicToday` | `onCreate`, `newWithCache(cacheDir)` | `MusicTodayApp.kt:58`, `:74`, `:87` | ✅ Singleton benar |
| `musicRepository: MusicRepository` | `RustMusicRepository(sharedCore)` | `MusicTodayApp.kt:62`, `:75` | ✅ |
| `audioSource: AudioSource` | `RustAudioSource(sharedCore)` | `MusicTodayApp.kt:66`, `:76` | ✅ |
| `downloadUrlProvider: DownloadUrlProvider` | `RustDownloadUrlProvider(sharedCore)` | `MusicTodayApp.kt:70`, `:77` | ⚠️ D3 (tanpa `private set`) |
| `PlaybackService.audioSourceFactory` | `{ audioSource }` | `MusicTodayApp.kt:78` | ⚠️ D4 (seam global) |
| `DownloadWorker.Factory` | getter `workManagerConfiguration` | `MusicTodayApp.kt:98-103` | ⚠️ D2 (timing) + dibuat baru tiap akses getter |

Urutan `onCreate` (`:74-78`) benar: core dulu, baru ketiga konsumen. Fallback `newWithCache` → `MusicToday()` tanpa cache (`:85-96`) adalah satu-satunya `MusicToday()` yang sah di jalur produksi — dan itu pun tetap satu instance, bukan duplikat. Komentar KDoc di `:20-48` akurat terhadap kode (sudah dicek baris per baris, bukan sekadar klaim).

`coreFactory` (`:114`, `var` di `companion object`) adalah seam tes yang sah: produksi `null`, tes memasang fake `MusicToday(NoPointer)`. Polanya dipakai benar di `SharedCoreWiringTest.kt:141-153` (pasang di `setUp`, reset `null` di `tearDown`). Kelemahannya di D4.

### 3.2 Mesin playback: `PlaybackService.getEngine`

`PlaybackService.kt:126-175` — `@Volatile private var engine` (`:127-128`) + double-checked locking (`:137-139`) = singleton proses yang thread-safe. Satu `ExoPlayer` (`:148`), satu `PlayerRepository` (`:149-171`), satu adapter `ExoPlayerPlayer` (`:190-216`, satu-satunya adapter di aplikasi — duplikat di `MainActivity` sudah dihapus sesuai KDoc `:23-27`, terkonfirmasi: tidak ada `ExoPlayerPlayer` lain di main).

Rantai resolusi `AudioSource` (`:145-147`):

```kotlin
audioSourceFactory?.invoke() ?: app?.audioSource ?: RustAudioSource()
```

Prioritasnya benar (factory tes → app bersama → fallback), **tetapi cabang ketiga adalah D1**: `RustAudioSource()` tanpa argumen memakai parameter default `MusicToday()` (`RustAudioSource.kt:76`) — instance core kedua dengan pool reqwest + flag `fallback_active` sendiri. Cabang ini tercapai bila (a) `audioSourceFactory` null (mis. `getEngine` dipanggil sebelum `Application.onCreate` — persis skenario D2), atau (b) cast `appContext as? MusicTodayApp` gagal (proses tes / `Application` lain, mis. Robolectric `@Config(application = Application::class)` di `SharedCoreWiringTest.kt:56`). Begitu mesin dibuat dengan core kedua, `engine` terkunci selamanya untuk proses itu (tidak ada `resetEngine` / setter) — banner fallback dan cache bisa divergen tanpa ada yang menyadarinya. Ini **laten, bukan aktif** di jalur normal (App selalu memasang factory di `onCreate` sebelum service dipakai), tapi satu-satunya jalur yang bisa menghidupkan lagi bug F4 yang sudah diperbaiki.

Catatan terkait: `onDestroy` (`:95-113`) sengaja **tidak** melepas `ExoPlayer`/repository (process-scoped, hanya `shutdownTimers()` + `MediaSession` dilepas). Itu keputusan desain yang didokumentasikan dengan benar; konsekuensinya `ExoPlayer` tidak pernah di-`release()` selama proses hidup — dapat diterima untuk aplikasi musik v1.0.0, tapi harus dicatat sebagai utang lifecycle, bukan bug DI.

### 3.3 Database: `MusicDatabase.getInstance`

`MusicDatabase.kt:37-56` — singleton Room yang **benar**: `@Volatile INSTANCE` + `synchronized`, memakai `context.applicationContext` (tidak membocorkan Activity context), `fallbackToDestructiveMigration()` (sah pra-rilis, v2, didokumentasikan di `:21-24`). Semua pemanggil (`MusicTodayApp.kt:101`, `NavGraph.kt:233`) mendapat instance yang sama. ✅ Tidak ada duplikasi DB.

### 3.4 Repository data

| Kelas | Konstruktor | Bukti | Status |
|---|---|---|---|
| `RustMusicRepository` | `bridge: MusicToday = MusicToday()` | `MusicRepository.kt:189` | ⚠️ D1 (default berbahaya) |
| `LibraryRepository` | `db: MusicDatabase` (wajib, tanpa default) | `LibraryRepository.kt:16` | ✅ desain ctor benar |
| `PlayerRepository` | `audioSource, player, sleepTimerScheduler=…, retryDelayMillis=500, shuffleRandom=Random.Default, onPlaybackStarted=null` | `PlayerRepository.kt:157-166` | ✅ seam tes lengkap |

`PlayerRepository` adalah contoh DI manual terbaik di repo: semua dependensi lewat konstruktor, semua yang sulit dites (scheduler, delay retry, RNG) punya default yang bisa di-override tes — dan tesnya memang memanfaatkan itu (`PlaybackEngineWiringTest.kt` memakai `FakeAudioSource`, `FakePlayer`, `FakeScheduler`). Satu celah kecil: `getEngine` tidak meneruskan `sleepTimerScheduler`/`retryDelayMillis`/`shuffleRandom` — produksi selalu memakai default. Itu bukan bug (default memang untuk produksi), tapi berarti seam itu hanya bisa dipakai tes unit langsung, bukan dari wiring produksi.

`RustMusicRepository`/`RustAudioSource`/`RustDownloadUrlProvider` ketiganya memakai pola `= MusicToday()` sebagai default. Pola ini **berguna untuk tes unit langsung** (konstruktor tetap bisa dipanggil tanpa argumen) tapi **berbahaya sebagai default produksi**: siapa pun yang lupa meneruskan `sharedCore` diam-diam mendapat core kedua. Di jalur produksi saat ini ketiganya selalu dipanggil dengan `sharedCore` eksplisit (`MusicTodayApp.kt:75-77`), jadi tidak ada duplikasi aktif — tapi perlindungan terhadap regresi hanya berupa komentar KDoc, bukan compiler.

### 3.5 WorkManager: `DownloadWorker` + `Factory`

`DownloadWorker.kt:79-89` — konstruktor menerima `db`, `urlProvider`, `httpClient = DEFAULT_CLIENT`. `DEFAULT_CLIENT` adalah `by lazy` di companion (`:333-338`): satu `OkHttpClient` bersama, benar. `Factory` (`:295-311`) meneruskan ketiganya dan mengembalikan `null` untuk worker lain — benar dan minimal.

Dua masalah:

- **D2 — timing inisialisasi (Tinggi, laten).** `MusicTodayApp` mengimplementasikan `Configuration.Provider` (`MusicTodayApp.kt:50`) dan getter `workManagerConfiguration` (`:98-103`) membaca `downloadUrlProvider` — sebuah `lateinit var` yang baru diisi di `onCreate` (`:77`). Manifest (`AndroidManifest.xml`) **tidak** menonaktifkan initializer default WorkManager (`androidx.work.WorkManagerInitializer` via androidx.startup) — tidak ada entri `tools:node="remove"`, dan tidak ada dependensi `androidx.startup` eksplisit yang dikelola di `app/build.gradle.kts` (WorkManager 2.10.0 membawanya transitif). Bila WorkManager diinisialisasi lewat jalur App Startup (ContentProvider, berjalan **sebelum** `Application.onCreate`), getter dipanggil saat `downloadUrlProvider` belum diinisialisasi → `UninitializedPropertyAccessException` di startup. **Status: risiko laten, BELUM terverifikasi** — tidak bisa dibuktikan tanpa menjalankan APK (Gradle diblokir). Bisa juga tidak pernah terpicu bila WorkManager pertama kali dipakai setelah `onCreate` (mis. hanya saat `enqueue` dipanggil — dan `enqueue` saat ini tidak pernah dipanggil, D7). Wajib diuji pada APK pertama sebelum v1.0.0 dinyatakan lolos; perbaikannya 5 baris (lihat §10, P0).
- **D7 — worker tanpa pemicu.** `DownloadWorker.enqueue()` (`:361-366`, `enqueueUniqueWork` + `ExistingWorkPolicy.KEEP`, benar) **tidak punya satu pun pemanggil di `app/src/main`** (grep seluruh main: hanya definisinya sendiri). Tidak ada tombol unduh di `PlayerScreen`/`LibraryScreen` yang memanggilnya; `LibraryScreen` hanya *menampilkan* unduhan (`LibraryScreen.kt:83-108`). Jadi factory + worker + provider sudah di-wire dengan benar, tapi fitur unduhnya belum bisa dipicu pengguna. Ini di luar DI murni, tapi relevan untuk N7: Hilt tidak akan memperbaiki wiring yang tidak ada pemicunya.

Satu duplikasi kecil: `doWork()` membuat `LibraryRepository(db)` baru tiap eksekusi (`DownloadWorker.kt:215`) — `LibraryRepository` stateless (hanya memegang `db`), jadi ini murah dan bukan bug; tetap dicatat di D9 sebagai inkonsistensi (tidak ada `LibraryRepository` bersama).

### 3.6 `MainActivity` — komposisi UI

`MainActivity.kt:104-121`: `startService(PlaybackService)` (`:112`), lalu di dalam `setContent` mengambil `app.musicRepository` (`:116`, hard cast `as MusicTodayApp`) dan `PlaybackService.getEngine(context).repository` di dalam `remember` (`:119-121`). Ini sudah benar sebagai komposisi manual: Activity tidak lagi membangun `ExoPlayer`/`PlayerRepository`/`RustAudioSource` sendiri (KDoc `:84-100` akurat — grep mengonfirmasi tidak ada konstruktor itu di file ini).

Dua catatan:

- Hard cast `context.applicationContext as MusicTodayApp` (`:116`) akan melempar `ClassCastException` bila `Application` diganti (mis. tes instrumentasi) — sementara `PlaybackService.getEngine` memakai `as?` yang aman (`PlaybackService.kt:143`). Inkonsisten; pakai `as?` + pesan error eksplisit, atau ambil dari `MusicTodayApp` yang sudah pasti (lihat §10).
- `remember { PlaybackService.getEngine(context) }` — `getEngine` punya efek samping (membuat mesin + `startService` lewat callback) yang dipicu dari komposisi. Dapat diterima di sini karena `remember` + singleton, tapi ini service locator, bukan injeksi: `MainActivity` tidak menerima `PlayerRepository` dari luar.

---

## 4. Singleton: mana yang benar, mana yang bocor

| Singleton | Mekanisme | Verdict |
|---|---|---|
| `MusicToday` bersama (`sharedCore`) | Satu konstruksi di `Application.onCreate` | ✅ **Benar** di jalur normal; ⚠️ rapuh (D1 — 3 default `MusicToday()` + fallback `getEngine:147` bisa membuat core ke-2) |
| `MusicDatabase` | `@Volatile` + `synchronized`, `applicationContext` | ✅ **Benar** |
| `PlaybackEngine` (ExoPlayer + PlayerRepository) | `@Volatile` + double-checked locking di `getEngine` | ✅ **Benar**; tanpa jalur release (by design) dan tanpa jalur reset (tes tidak bisa mengganti mesin — `PlaybackEngineWiringTest` menguji `PlayerRepository` langsung, bukan `getEngine`) |
| `OkHttpClient` unduhan (`DEFAULT_CLIENT`) | `by lazy` di companion | ✅ **Benar** |
| `MusicRepository` / `AudioSource` / `DownloadUrlProvider` | Properti `lateinit` di Application, dibuat sekali | ✅ **Benar** sebagai instance; ⚠️ `downloadUrlProvider` tanpa `private set` (D3) |
| `LibraryRepository` | — (tidak ada singleton) | ⚠️ Dibuat baru di `NavGraph.kt:233` (per destinasi Library, `remember(context)`) dan `DownloadWorker.kt:215` (per `doWork`). Stateless jadi tidak berbahaya, tapi tidak ada satu sumber. |
| `DownloadWorker.Factory` | Dibuat baru tiap akses getter `workManagerConfiguration` | ⚠️ Murah (hanya memegang 2 referensi) tapi tidak perlu dibuat ulang; simpan sebagai `val` lazy di Application. |

**Tidak ada duplikasi aktif** yang ditemukan di jalur produksi: grep `MusicToday()` di `app/src/main` hanya menemukan 4 lokasi — 3 parameter default (tidak dieksekusi di produksi) + 1 fallback `createSharedCore` (`MusicTodayApp.kt:94`, tetap satu instance). Duplikasi 4 instance dari sebelum Fix Pass 2 sudah tidak ada.

---

## 5. Dependensi yang dibuat berulang tanpa perlu

| Lokasi | Yang dibuat berulang | Biaya | Verdict |
|---|---|---|---|
| `NavGraph.kt:232-234` | `LibraryRepository(MusicDatabase.getInstance(context))` di `remember(context)` tiap kali destinasi Library dibuat | Murah (stateless) | Rendah — pindahkan ke `MusicTodayApp` sebagai `libraryRepository` bersama |
| `DownloadWorker.kt:215` | `LibraryRepository(db)` tiap `doWork()` | Murah | Rendah — jadikan field konstruktor/`val` di worker atau terima dari Factory |
| `MusicTodayApp.kt:99-103` | `DownloadWorker.Factory(...)` tiap akses getter | Murah | Rendah — simpan sekali |
| `PlayerViewModelFactory` / `LibraryViewModelFactory` / `LyricsViewModelFactory` | Objek factory baru tiap komposisi destinasi | Murah (factory stateless) | Rendah — inkonsisten dengan 5 inline `viewModelFactory` di NavGraph, tapi bukan bug |
| `PlaybackService.getEngine` | — | — | ✅ Tidak ada pembuatan berulang: `engine?.let { return it }` di `:137` |

Tidak ada pembuatan berulang yang berdampak performa/benar-benar boros. Semuanya kelas "rapikan bila sempat", bukan "harus diperbaiki sebelum v1".

---

## 6. ViewModel: factory, konstruktor, dan testabilitas

### 6.1 Peta factory (8 destinasi di `NavGraph.kt`)

| Destinasi | ViewModel | Factory | Konstruktor |
|---|---|---|---|
| Home (`:209-212`) | `HomeViewModel` | inline `viewModelFactory { initializer { HomeViewModel(repository) } }` | `HomeViewModel(repository)` — `HomeViewModel.kt:42` |
| Search (`:220-223`) | `SearchViewModel` | inline | `SearchViewModel(repository)` — `SearchViewModel.kt:58-61` (`debounceMillis = 300` default, tidak diteruskan NavGraph) |
| Library (`:233-238`) | `LibraryViewModel` | `LibraryViewModelFactory(libraryRepository)` | `LibraryViewModel(repository, dispatcher = IO)` — `LibraryViewModel.kt:42-45` |
| Artist (`:245-248`) | `ArtistViewModel` | inline | `ArtistViewModel(repository, id, dispatcher = IO)` — `ArtistViewModel.kt:45-49` |
| Album (`:258-261`) | `AlbumViewModel` | inline | `AlbumViewModel(repository, id, dispatcher = IO)` — `AlbumViewModel.kt:32-36` |
| Playlist (`:271-274`) | `PlaylistViewModel` | inline | `PlaylistViewModel(repository, id, dispatcher = IO)` — `PlaylistViewModel.kt:32-36` |
| Player (`:298-309`) | `PlayerViewModel` | `PlayerViewModelFactory(songId, repository, playerRepository, coverUrl, autoplay, initialQueue, initialQueueIndex, playbackEnded)` | `PlayerViewModel.kt:173-192` (9 param, `dispatcher = IO` default) |
| Lyrics (`:342-346`) | `LyricsViewModel` | `LyricsViewModelFactory(songId, artist, title, repository)` | `LyricsViewModel.kt:113-119` (`dispatcher = IO` default) |

Semua ViewModel menerima `MusicRepository` (interface) lewat konstruktor — **bukan** `MusicToday` langsung dan bukan singleton global. ✅ Ini pola yang benar: ViewModel bisa dites dengan fake repository (dan tesnya memang begitu, mis. `HomeViewModelTest`, `SearchViewModelTest`).

### 6.2 Dua inkonsistensi kecil (D10)

1. **Dua gaya factory.** Player/Library/Lyrics memakai kelas `Factory` eksplisit (`PlayerViewModel.kt:750`, `LibraryViewModel.kt:130`, `LyricsViewModel.kt:190`); Home/Search/Artist/Album/Playlist memakai inline `viewModelFactory { initializer { … } }` di NavGraph. Keduanya sah; campurannya hanya soal konsistensi. Untuk v1, biarkan — menyeragamkan berarti menyentuh 5 destinasi tanpa manfaat runtime.
2. **Factory membuang `dispatcher`.** `PlayerViewModel` punya param `dispatcher` (`PlayerViewModel.kt:177`), tapi `PlayerViewModelFactory.create` (`:764-774`) tidak meneruskannya (selalu default `Dispatchers.IO`). Sama di `LibraryViewModelFactory` (`LibraryViewModel.kt:136`, membuang `dispatcher` dari `LibraryViewModel.kt:44`) dan `LyricsViewModelFactory` (`LyricsViewModel.kt:199`). Dampak: dispatcher tidak bisa di-inject lewat factory produksi — tapi tes mengonstruksi ViewModel langsung, jadi dampaknya nol hari ini. Perbaikan 1 baris per factory bila mau (§10, P2).

### 6.3 Testabilitas per ViewModel (D11)

| ViewModel | Dispatcher injectable? | Verdict |
|---|---|---|
| `ArtistViewModel`, `AlbumViewModel`, `PlaylistViewModel`, `MoodsViewModel`, `LibraryViewModel` | Ya — scope sendiri `CoroutineScope(SupervisorJob() + dispatcher)` | ✅ Bisa dites dengan `TestDispatcher` tanpa `Dispatchers.setMain` |
| `LyricsViewModel` | Ya (param `dispatcher`), tapi `load()` memakai `viewModelScope` + `withContext(dispatcher)` | ✅ Sebagian — `viewModelScope` butuh Main dispatcher di tes |
| `PlayerViewModel` | Ya (param `dispatcher`) | ✅ |
| `HomeViewModel`, `SearchViewModel` | **Tidak** — memakai `viewModelScope` langsung (`HomeViewModel.kt:66`, `SearchViewModel.kt:76,105`) | ⚠️ Tes butuh `Dispatchers.setMain` / Main dispatcher; tidak konsisten dengan 5 ViewModel lain |

Ini bukan blocker v1 (tes-tes itu ditulis dengan asumsi itu), tapi pola "scope sendiri + dispatcher injectable" yang dipakai 5 ViewModel lain adalah pola yang lebih baik dan seharusnya jadi standar bila ada ViewModel baru.

### 6.4 Dependensi tersembunyi & sulit dites

| Lokasi | Dependensi tersembunyi | Dampak |
|---|---|---|
| `PlaybackService.kt:143-147` | Cast `applicationContext as? MusicTodayApp` + `audioSourceFactory` statis + fallback `RustAudioSource()` | `getEngine` tidak bisa dites tanpa Application nyata / Robolectric; perilakunya berubah tergantung siapa memanggil duluan (factory terpasang atau belum) |
| `LyricsScreen.kt:69-76` | `PlaybackService.getEngine(context)` di dalam `remember` Composable + `try/catch` yang menelan kegagalan jadi `null` | UI bergantung pada singleton proses; posisi lirik diam-diam 0 bila mesin gagal dibuat; tidak bisa di-inject fake position provider dari luar |
| `MainActivity.kt:116` | Hard cast `as MusicTodayApp` | Rapuh terhadap pergantian Application (tes instrumentasi) |
| `MusicTodayApp.kt:114` + `PlaybackService.kt:117` | `coreFactory` / `audioSourceFactory` mutable statis | Bisa bocor antar tes bila `tearDown` lupa reset (tes yang ada sudah reset — `SharedCoreWiringTest.kt:150-153` — tapi tidak ada penegakan) |
| `NavGraph.kt:233` | `MusicDatabase.getInstance(context)` di dalam Composable | Panggilan Room dari UI layer; benar secara fungsi (singleton + applicationContext) tapi menempatkan konstruksi DB di lapisan navigasi, bukan di root komposisi |

**Tidak ada siklus tersembunyi.** Yang ada adalah *service locator* (mengambil dari singleton/statis, bukan menerima lewat konstruktor) di 3 tempat di atas — pola yang Hilt akan hilangkan, tapi untuk v1 masih bisa diterima selama didokumentasikan (sudah, di KDoc masing-masing file).

---

## 7. Siklus & ketergantungan tersembunyi — hasil pemeriksaan

- **Siklus konstruksi: TIDAK ADA.** Graf §2 adalah DAG. Satu-satunya panah balik (`onPlaybackStarted` → `startService(PlaybackService)`) adalah callback pasca-konstruksi.
- **Ketergantungan tersembunyi (service locator): 3 tempat** — `PlaybackService.getEngine` (D5), `LyricsScreen` (D6), `NavGraph` Library DB (di atas). Semuanya sudah didokumentasikan di KDoc masing-masing file; tidak ada yang *tidak* terdokumentasi.
- **Kebergantungan pada kelas konkret:** `getEngine` bergantung pada `MusicTodayApp` konkret (bukan interface `Application`); `MainActivity` juga. Bila `Application` diganti, dua tempat ini pecah — D5 mencakup keduanya.
- **Kebergantungan pada urutan start:** `audioSourceFactory` harus dipasang sebelum `getEngine` pertama kali dipanggil. Saat ini dijamin oleh `Application.onCreate` (`MusicTodayApp.kt:78`) yang berjalan sebelum Activity/Service. Jaminan ini rapuh terhadap D2 (WorkManager bisa memicu kode sebelum `onCreate` selesai).

---

## 8. Penilaian: apakah DI manual cukup untuk v1.0.0?

**Ya — dengan 5 syarat.** Tanpa syarat ini, jawabannya "belum".

| # | Syarat | Alasan |
|---|---|---|
| S1 | Perbaiki D1: hapus/awasi default `MusicToday()` (P0, §10) | Satu-satunya jalur regresi ke bug F4 (duplikasi core → banner fallback + cache divergen). Murah, tanpa Hilt. |
| S2 | Perbaiki + verifikasi D2 pada APK pertama (P0) | Satu-satunya risiko crash saat startup. Tidak bisa diverifikasi statis; wajib ada di checklist smoke test APK pertama (buka aplikasi dingin, pastikan tidak crash sebelum `onCreate`). |
| S3 | Perbaiki D3 + D4 (P1, 3 baris) | Mencegah penimpaan `downloadUrlProvider` dan kebocoran seam tes. |
| S4 | Jangan tambah ViewModel/Worker/Repository baru tanpa mengikuti pola yang sudah benar (ctor injection interface + dispatcher injectable + factory eksplisit) | Mencegah DI manual memburuk seiring tim 50 agent menambah kode. |
| S5 | Eksekusi `SharedCoreWiringTest` + `PlaybackEngineWiringTest` + `DownloadWorkerTest` begitu Gradle bisa jalan (gate yang sudah ada) | Semua klaim singleton di laporan ini bertumpu pada pembacaan kode + tes yang belum dieksekusi. Tanpa eksekusi, S1–S4 pun belum terbukti. |

Bila kelima syarat dipenuhi, DI manual v1.0.0 dinilai **cukup benar**: grafnya kecil (1 Application + 1 engine + 1 DB + 8 ViewModel + 1 Worker), root komposisi tunggal, tidak ada framework yang menambah risiko build — dan Gradle saat ini sedang diblokir, sehingga menambah Hilt/KSP justru menambah permukaan kegagalan build pada saat yang paling tidak tepat.

Yang **tidak** cukup untuk v1.0.0 dan bukan urusan DI: D7 (unduhan tanpa pemicu) dan D8 (Moods yatim) — keduanya keputusan produk/wiring, bukan alasan mengadopsi Hilt.

---

## 9. Apakah Hilt dibutuhkan? (masukan untuk keputusan N7)

| Pertanyaan | Jawaban |
|---|---|
| Apakah Hilt memperbaiki D1? | Tidak langsung — Hilt juga butuh `@Provides` yang benar; default `MusicToday()` yang berbahaya tetap bisa ditulis di module Hilt. Yang memperbaiki D1 adalah menghapus default, bukan framework. |
| Apakah Hilt memperbaiki D2? | Tidak — WorkManager + `Configuration.Provider` + initializer default adalah masalah manifest/timing, bukan masalah siapa membuat objek. |
| Apakah Hilt memperbaiki D5/D6 (service locator)? | Ya, sebagian — `@HiltViewModel` + `@AndroidEntryPoint` menghilangkan `getEngine` dari Composable dan cast Application. Tapi biayanya: KSP + plugin Hilt + `@HiltAndroidApp` + migrasi 8 ViewModel + 1 Worker (`@HiltWorker`) — semua sambil Gradle diblokir. |
| Apakah Hilt memperbaiki testabilitas? | Sedikit — ViewModel sudah menerima interface lewat konstruktor; yang kurang (dispatcher di 2 ViewModel, D10/D11) diperbaiki 1 baris tanpa Hilt. |
| Risiko mengadopsi Hilt sekarang? | Tinggi: menambah plugin KSP + annotation processing ke build yang Gradle-nya sedang tidak bisa jalan; menambah ~8 anotasi per file; tim 50 agent harus serentak mengikuti aturan Hilt. Manfaatnya baru terasa bila jumlah dependensi bertambah jauh pasca-v1. |

**Rekomendasi: TOLAK Hilt untuk v1.0.0, TERIMA DI manual + perbaikan §10. Tinjau ulang pasca-v1.0.0** bila (a) ViewModel > 15, (b) ada Worker ke-2/ke-3 dengan dependensi berbeda, atau (c) ada kebutuhan scope (`@ActivityScoped`, `@ServiceScoped`) yang manual DI mulai sulit kelola.

---

## 10. Perbaikan kecil TANPA Hilt (diurutkan prioritas)

Semua di bawah ini adalah usulan — **tidak diterapkan dalam audit ini** (tugas baca-saja). Estimasi: P0 ≈ 15 menit, P1 ≈ 10 menit, P2 ≈ 20 menit.

### P0 — sebelum APK pertama / sebelum v1.0.0

**P0-1 — Tutup jalur duplikasi core (D1).** Hapus nilai default `MusicToday()` dari ketiga konstruktor, atau tandai `@Deprecated` + wajibkan argumen:

```kotlin
// MusicRepository.kt:189, RustAudioSource.kt:76, RustDownloadUrlProvider.kt:31
// dari:  class RustMusicRepository(private val bridge: MusicToday = MusicToday())
// menjadi: class RustMusicRepository(private val bridge: MusicToday)
```

Dampak: semua pemanggil tes langsung harus meneruskan fake secara eksplisit (tes-tes itu sudah punya fake — `SharedCoreWiringTest.FakeMusicToday`). Dan hapus fallback `?: RustAudioSource()` di `PlaybackService.kt:147` — ganti dengan `?: error("…")` yang eksplisit, atau `?: app?.audioSource ?: throw IllegalStateException("PlaybackService.getEngine dipanggil sebelum MusicTodayApp.onCreate")`. Lebih baik gagal keras + pesan jelas daripada diam-diam memakai core kedua.

**P0-2 — Amankan WorkManager dari inisialisasi dini (D2).** Tambahkan di `AndroidManifest.xml` dalam `<application>` (butuh `xmlns:tools`):

```xml
<provider
    android:name="androidx.startup.InitializationProvider"
    android:authorities="${applicationId}.androidx-startup"
    android:exported="false"
    tools:node="merge">
    <meta-data
        android:name="androidx.work.WorkManagerInitializer"
        android:value="androidx.startup"
        tools:node="remove" />
</provider>
```

Lalu tambahkan ke smoke test APK pertama: cold start aplikasi + `WorkManager.getInstance()` pertama kali, pastikan tidak ada `UninitializedPropertyAccessException`. Alternatif yang lebih defensif (bila P0-2 ragu): ubah getter `workManagerConfiguration` (`MusicTodayApp.kt:98-103`) agar tidak membaca `lateinit` sebelum siap — mis. simpan `downloadUrlProvider` sebagai `val` lazy yang dibangun dari `sharedCore` (yang juga lazy), bukan `lateinit`.

### P1 — sebelum v1.0.0

**P1-1 — Kunci `downloadUrlProvider` (D3).** `MusicTodayApp.kt:70`: tambahkan `private set` seperti ketiga properti lain (`:58`, `:62`, `:66`).

**P1-2 — Kurangi risiko bocor seam global (D4).** Minimal: dokumentasikan di KDoc `coreFactory` (`MusicTodayApp.kt:105-114`) dan `audioSourceFactory` (`PlaybackService.kt:117`) bahwa keduanya **hanya untuk tes** dan harus di-reset di `tearDown` (tes yang ada sudah melakukannya). Lebih baik: jadikan `audioSourceFactory` `internal` + `@VisibleForTesting` bila memungkinkan, supaya kode produksi lain tidak bisa memasangnya diam-diam.

**P1-3 — Simpan `LibraryRepository` + `Factory` sekali (D9).** Tambahkan di `MusicTodayApp`:

```kotlin
lateinit var libraryRepository: LibraryRepository
    private set
// di onCreate: libraryRepository = LibraryRepository(MusicDatabase.getInstance(this))
```

lalu `NavGraph` memakai `app.libraryRepository` (bukan membangun di `:233`), dan `DownloadWorker` menerima `LibraryRepository` dari `Factory` (bukan `LibraryRepository(db)` di `:215`). Juga simpan `DownloadWorker.Factory` sebagai `val` di Application, bukan dibuat di getter (`MusicTodayApp.kt:99-103`).

### P2 — boleh pasca-v1.0.0

**P2-1 — Teruskan `dispatcher` di ketiga factory (D10):** `PlayerViewModelFactory` (`PlayerViewModel.kt:750`), `LibraryViewModelFactory` (`LibraryViewModel.kt:130`), `LyricsViewModelFactory` (`LyricsViewModel.kt:190`) — tambah param `dispatcher` dan teruskan ke konstruktor ViewModel.

**P2-2 — Seragamkan dispatcher (D11):** `HomeViewModel` (`HomeViewModel.kt:42`) dan `SearchViewModel` (`SearchViewModel.kt:58`) diberi param `dispatcher` + scope sendiri seperti 5 ViewModel detail — atau, minimal, tetapkan satu pola baku di `docs/` untuk ViewModel baru.

**P2-3 — Hilangkan service locator dari UI (D5/D6):** teruskan `positionMs` dari `PlayerViewModel` (yang sudah memegang `PlayerRepository`) ke `LyricsScreen` sebagai parameter, ganti pemanggilan `PlaybackService.getEngine` di `LyricsScreen.kt:69`; dan ganti hard cast `as MusicTodayApp` di `MainActivity.kt:116` dengan `as?` + error eksplisit.

**P2-4 — Putuskan nasib D7 + D8 (produk, bukan DI):** sambungkan tombol unduh ke `DownloadWorker.enqueue()` (atau hapus worker bila unduhan dicoret dari v1.0.0), dan sambungkan `MoodsScreen`/`MoodsViewModel` ke NavGraph (atau hapus keduanya bila moods dicoret dari v1.0.0). Keduanya dead wiring yang membingungkan audit berikutnya.

---

## 11. Lampiran — file yang diaudit

**Main (semua file DI-relevan):**

- `app/src/main/java/com/musictoday/MusicTodayApp.kt` — root komposisi
- `app/src/main/java/com/musictoday/MainActivity.kt` — komposisi UI
- `app/src/main/java/com/musictoday/player/PlaybackService.kt` — mesin playback + `getEngine`
- `app/src/main/java/com/musictoday/player/PlayerRepository.kt` — ctor injection teladan
- `app/src/main/java/com/musictoday/player/DownloadWorker.kt` — worker + factory + `enqueue`
- `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt` — provider unduhan
- `app/src/main/java/com/musictoday/rust/RustAudioSource.kt` — audio source
- `app/src/main/java/com/musictoday/data/MusicRepository.kt` — `RustMusicRepository`
- `app/src/main/java/com/musictoday/data/local/MusicDatabase.kt` — singleton Room
- `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt` — repo lokal
- `app/src/main/java/com/musictoday/ui/navigation/NavGraph.kt` — 8 factory ViewModel
- `app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt`, `LyricsViewModel.kt`, `LyricsScreen.kt`, `LibraryViewModel.kt`, `HomeViewModel.kt`, `SearchViewModel.kt`, `detail/*.kt` — konstruktor ViewModel
- `app/src/main/AndroidManifest.xml`, `app/build.gradle.kts` — tidak ada Hilt/Dagger/Koin; WorkManager 2.10.0; tidak ada penonaktifan `WorkManagerInitializer`

**Tes (dibaca, belum dieksekusi):** `SharedCoreWiringTest.kt`, `player/PlaybackEngineWiringTest.kt`, `player/DownloadWorkerTest.kt`, `player/PlayerRepositoryTest.kt`, `ui/*/ *ViewModelTest.kt`.

**Tidak diaudit:** generated binding `rust/uniffi/musictoday_core/musictoday_core.kt` (bukan DI manual), Rust core (`cargo test` 115/0/18 sudah terverifikasi tim lain), `core/` JNI.

---

*— Worker H3 (Hilt N7), 2026-12-21. Laporan baca-saja; tidak ada kode diubah, tidak ada commit.*
