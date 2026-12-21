# Desain Migrasi ke Hilt (N7) — MusicToday Rebuild

- **Status:** DESAIN SAJA — bukan keputusan, bukan implementasi. Ruling N7 (pakai Hilt sesuai PLAN vs. tetap DI manual) **belum ada dari Malik**; dokumen ini hanya menjawab "seandainya Hilt dipakai, seperti apa bentuknya", agar ruling bisa diambil dengan informasi lengkap.
- **Repo / HEAD:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`.
- **Tanggal:** 2026-12-21.
- **Penulis:** worker H1 (tim 50 agent rebuild MusicToday).
- **Sumber yang dibaca (baca-saja, tidak ada kode diubah):** `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `app/src/main/AndroidManifest.xml`, `MusicTodayApp.kt`, `MainActivity.kt`, `ui/navigation/NavGraph.kt`, `player/PlaybackService.kt`, `player/PlayerRepository.kt`, `player/AudioSource.kt`, `player/RustDownloadUrlProvider.kt`, `player/DownloadWorker.kt`, `data/MusicRepository.kt`, `data/local/MusicDatabase.kt`, `data/local/LibraryRepository.kt`, `rust/RustAudioSource.kt`, semua `*ViewModel.kt` (Home, Search, Library, Player, Lyrics, Album, Artist, Playlist, Moods), `docs/PLAN.md`, `docs/analysis/FINAL-REVIEW.md` (N7), `docs/analysis/FINAL-REVIEW-2.md`, `LEDGER.md`.
- **Batasan yang dipatuhi:** Gradle TIDAK dijalankan dalam bentuk apa pun (blokir total); tidak ada diagnosis Gradle; tidak ada file lain yang ditulis/diubah; tidak ada commit; tidak ada secret/keystore.

---

## 1. Ringkasan eksekutif

| Pertanyaan | Jawaban singkat |
|---|---|
| Apakah Hilt wajib menurut PLAN? | Ya. `docs/PLAN.md` Tech Stack: "Kotlin 2.x + Jetpack Compose + Media3 + Room + Hilt (UI & playback)". README juga menyebut Hilt. |
| Apakah Hilt dipakai hari ini? | Tidak sama sekali. `grep -i hilt` di `app/` = 0; tidak ada dependensi Hilt di `app/build.gradle.kts`; tidak ada anotasi Hilt di satu pun file Kotlin. |
| Apa yang dipakai hari ini? | DI manual yang sudah rapi dan sengaja dibangun: `MusicTodayApp` sebagai service locator (Fix Pass 2: satu instance `MusicToday` bersama, F1/F4), `PlaybackService.getEngine` sebagai singleton mesin playback (WIRING §4.1), 3 factory ViewModel manual + 5 `viewModelFactory { initializer { … } }` inline di `NavGraph`, `MusicDatabase.getInstance` (singleton Room), `DownloadWorker.Factory` manual. |
| Apakah migrasi Hilt itu trivial? | **Tidak.** Ada 3 titik sulit: (a) ViewModel dengan argumen runtime (id lagu, antrean, `playbackEnded`) butuh `@AssistedInject`; (b) mesin playback process-scoped milik `PlaybackService.getEngine` (static, double-checked locking) harus dipindah ke graph Hilt tanpa memecah invarian "satu ExoPlayer + satu PlayerRepository"; (c) `DownloadWorker` + WorkManager butuh `hilt-work` dan pelepasan `Configuration.Provider` manual. |
| Apakah migrasi ini direkomendasikan di sini? | **Dokumen ini tidak memutuskan.** Lihat §9: ada argumen kuat di kedua sisi. Yang paling penting untuk ruling Malik: DI manual saat ini **bukan** spaghetti — ia sudah memenuhi sebagian besar manfaat Hilt (satu instance bersama, seam tes), sehingga nilai tambah Hilt di sini terutama konsistensi dengan PLAN, penghapusan boilerplate factory, dan `hiltViewModel()` — bukan perbaikan arsitektur yang mendesak. |
| Bisakah desain ini diverifikasi sekarang? | **Tidak.** Gradle diblokir total, jadi tidak ada kompilasi, tidak ada tes (353 `@Test`, 0 dieksekusi), tidak ada pengukuran APK. Semua perkiraan dampak di §8 bersifat kualitatif dan harus diukur ulang setelah gate Gradle terbuka — dengan `./gradlew :app:testDebugUnitTest` dan `scripts/measure-apk.sh`. |

---

## 2. Peta wiring DI manual saat ini (fakta, HEAD 4126baf)

### 2.1. Graf dependensi aktual

```
Application.onCreate (MusicTodayApp)
 └─ sharedCore: MusicToday                    ← MusicToday.newWithCache(cacheDir), fallback MusicToday()
    ├─ musicRepository: MusicRepository      ← RustMusicRepository(sharedCore)
    ├─ audioSource: AudioSource              ← RustAudioSource(sharedCore)
    └─ downloadUrlProvider: DownloadUrlProvider ← RustDownloadUrlProvider(sharedCore)
 └─ PlaybackService.audioSourceFactory = { audioSource }   (static var, seam C3)

MainActivity.onCreate
 ├─ app.musicRepository                      (cast applicationContext as MusicTodayApp)
 ├─ PlaybackService.getEngine(context).repository   ← mesin tunggal (lihat 2.3)
 └─ MediaController → PlaybackService (MediaSession)

NavGraph (menerima repository, playerRepository, nowPlaying, playbackEnded dari MainActivity)
 ├─ HomeViewModel(repository)                via viewModelFactory { initializer }
 ├─ SearchViewModel(repository)              via viewModelFactory { initializer }
 ├─ LibraryViewModel(LibraryRepository(MusicDatabase.getInstance(context)))
 │                                           via LibraryViewModelFactory (manual)
 ├─ ArtistViewModel(repository, id)          via viewModelFactory { initializer }
 ├─ AlbumViewModel(repository, id)           via viewModelFactory { initializer }
 ├─ PlaylistViewModel(repository, id)        via viewModelFactory { initializer }
 ├─ PlayerViewModel(songId, repository, playerRepository, coverUrl, autoplay,
 │                   initialQueue, initialQueueIndex, playbackEnded)
 │                                           via PlayerViewModelFactory (manual)
 └─ LyricsViewModel(songId, artist, title, repository)
                                             via LyricsViewModelFactory (manual)

MusicDatabase.getInstance(context)           ← Room singleton, double-checked locking,
                                                fallbackToDestructiveMigration(), v2
 └─ LibraryRepository(db)                    ← dipakai LibraryViewModel + DownloadWorker

PlaybackService (MediaSessionService)
 └─ getEngine(context)                       ← static, @Volatile + synchronized
    ├─ audioSource = audioSourceFactory?.invoke() ?: app?.audioSource ?: RustAudioSource()
    ├─ ExoPlayer.Builder(appContext).build()
    └─ PlayerRepository(audioSource, ExoPlayerPlayer(player),
                        onPlaybackStarted = { startService(PlaybackService) })
       → PlaybackEngine(exoPlayer, repository)   (process-scoped, TIDAK dilepas di onDestroy)

WorkManager
 └─ MusicTodayApp : Configuration.Provider
    └─ DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)
       └─ DownloadWorker(db, urlProvider, httpClient = DEFAULT_CLIENT)
```

### 2.2. Inventaris lengkap titik injeksi manual

| # | Lokasi | Pola manual | Dependensi yang disuntik |
|---|---|---|---|
| 1 | `MusicTodayApp.kt` — `onCreate()` | Service locator di `Application`; 4× `lateinit var` (`sharedCore`, `musicRepository`, `audioSource`, `downloadUrlProvider`) | `MusicToday` (via `newWithCache(cacheDir)`, fallback `MusicToday()`), `RustMusicRepository`, `RustAudioSource`, `RustDownloadUrlProvider` |
| 2 | `MusicTodayApp.kt` — `companion object` | Seam tes: `var coreFactory: ((Context) -> MusicToday)?` (statis, mutable, direset tes) | Fake `MusicToday(NoPointer)` di `SharedCoreWiringTest` |
| 3 | `MusicTodayApp.kt` — `workManagerConfiguration` | `Configuration.Provider` manual | `DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)` |
| 4 | `PlaybackService.kt` — `companion object` | Static mutable `var audioSourceFactory: (() -> AudioSource)?`; static `@Volatile var engine: PlaybackEngine?` + `synchronized` | `AudioSource`, `ExoPlayer`, `PlayerRepository`, callback `onPlaybackStarted` (startService) |
| 5 | `PlaybackService.kt` — `getEngine(context)` | Singleton manual (double-checked locking); fallback berantai `audioSourceFactory ?: app?.audioSource ?: RustAudioSource()` | `MusicTodayApp.audioSource` (cast `applicationContext as? MusicTodayApp`) |
| 6 | `MainActivity.kt` — `onCreate` | Ambil dari `applicationContext as MusicTodayApp` + `PlaybackService.getEngine(context)` di dalam `remember {}` | `musicRepository`, `playerRepository` (dari engine), `MediaController`/`SessionToken` |
| 7 | `NavGraph.kt` | 5× `viewModelFactory { initializer { … } }` inline (Home, Search, Artist, Album, Playlist) | `MusicRepository` (+ id rute) |
| 8 | `NavGraph.kt` — rute Library | `remember(context) { LibraryRepository(MusicDatabase.getInstance(context)) }` | `MusicDatabase` |
| 9 | `PlayerViewModel.kt:750` | `PlayerViewModelFactory : ViewModelProvider.Factory` (manual, 8 parameter) | songId, repository, player, coverUrl, autoplay, initialQueue, initialQueueIndex, playbackEnded |
| 10 | `LyricsViewModel.kt:190` | `LyricsViewModelFactory` (manual, 4 parameter) | songId, artist, title, repository |
| 11 | `LibraryViewModel.kt:130` | `LibraryViewModelFactory` (manual, 1 parameter) | `LibraryRepository` |
| 12 | `MusicDatabase.kt:43` | `getInstance(context)` — singleton Room manual | `Context.applicationContext` |
| 13 | `DownloadWorker.kt:295` | `DownloadWorker.Factory : WorkerFactory` (manual, 3 parameter) | `MusicDatabase`, `DownloadUrlProvider`, `OkHttpClient` (default `DEFAULT_CLIENT`) |
| 14 | `RustMusicRepository.kt` (`data/MusicRepository.kt`) | Konstruktor default `bridge: MusicToday = MusicToday()` — **jebakan**: default ini membuat instance `MusicToday` baru bila dipanggil tanpa argumen | `MusicToday` |
| 15 | `RustAudioSource.kt:75`, `RustDownloadUrlProvider.kt:30` | Konstruktor default `core: MusicToday = MusicToday()` — jebakan yang sama | `MusicToday` |
| 16 | `LyricsScreen.kt:69` | `PlaybackService.getEngine(context).repository.positionMs` langsung dari Composable | Mesin playback (posisi lirik) |

Catatan penting dari audit kode:

- **Konstruktor ViewModel sudah "Hilt-friendly" dalam satu hal:** semuanya menerima dependensi lewat konstruktor (tidak ada yang memanggil `MusicTodayApp` atau singleton global dari dalam ViewModel). Yang belum Hilt-friendly adalah argumen runtime (id, antrean, flow) — lihat §5.2.
- **Tiga konstruktor punya default `MusicToday()` baru** (butir 14–15). Ini adalah pelanggaran invarian F1/F4 yang laten: siapa pun yang menulis `RustMusicRepository()` / `RustAudioSource()` / `RustDownloadUrlProvider()` tanpa argumen diam-diam membuat pool reqwest + flag fallback sendiri. Migrasi Hilt adalah kesempatan memperbaiki ini — hapus nilai default, jadikan `MusicToday` parameter wajib yang hanya disediakan modul (§4.1). Ini berlaku **apapun** keputusan N7, dan bisa dilakukan sebagai perbaikan independen tanpa Hilt.
- **Tes sangat bergantung pada seam manual** (butir 2, 4): `SharedCoreWiringTest` memasang `MusicTodayApp.coreFactory` + `PlaybackService.audioSourceFactory`, memakai `@Config(application = Application::class)` supaya `MusicTodayApp.onCreate` (kode native) tidak jalan sebelum tes. `DownloadWorkerTest` memakai `DownloadWorker.Factory` langsung. Lihat §7 untuk dampaknya.

### 2.3. Invarian yang TIDAK BOLEH dipecah migrasi (apa pun keputusannya)

1. **F1/F4 — satu instance `MusicToday` bersama.** `musicRepository`, `audioSource`, `downloadUrlProvider` harus memakai instance yang sama (dibangun sekali via `newWithCache(cacheDir)`, fallback `MusicToday()` + `Log.w` bila cache gagal). Bila Hilt membuat dua instance, banner "Mode cadangan" kembali berbohong (bug yang diperbaiki Fix Pass 2).
2. **WIRING §4.1 — satu mesin playback.** Satu `ExoPlayer` + satu `PlayerRepository` per proses, dimiliki `PlaybackService`, dipakai UI lewat `getEngine`. `onDestroy` service TIDAK melepas mesin. Dua mesin = status putar divergen + perebutan audio focus.
3. **`onPlaybackStarted` → `startService`.** Callback ini memastikan foreground service hidup saat playback dimulai dari UI setelah service di-stop. Provider Hilt untuk `PlayerRepository` harus tetap memasang callback ini (butuh `Context` aplikasi).
4. **Room destruktif v2.** `fallbackToDestructiveMigration()`, nama DB `music_today_database`, `exportSchema = false`. Tidak ada DB produksi yang perlu diselamatkan (belum ada rilis) — jangan tambahkan migrasi Room.
5. **WorkManager tetap bisa membuat `DownloadWorker`.** Worker butuh `MusicDatabase` + `DownloadUrlProvider`; tanpa factory terdaftar, unduhan gagal total.
6. **Jangan crash saat start bila cache gagal.** `newWithCache` gagal → jalan tanpa cache, bukan crash.

---

## 3. Dependensi saat ini (apa yang belum ada)

### 3.1. `app/build.gradle.kts` — ringkas

- Plugin: `com.android.application`, `org.jetbrains.kotlin.android`, `com.google.devtools.ksp` (sudah ada — dipakai Room; KSP adalah prasyarat Hilt, jadi tidak ada plugin baru yang perlu ditambah selain Hilt itu sendiri).
- Kotlin 2.1.0, AGP 8.7.3, KSP 2.1.0-1.0.29 (dari root `build.gradle.kts`), Java 17, `compileSdk/targetSdk 35`, `minSdk 24`, Compose BOM 2024.12.00, `kotlinCompilerExtensionVersion 1.5.15`.
- Dependensi runtime: coroutines 1.9.0, Compose + navigation-compose 2.8.4 + lifecycle-viewmodel-compose 2.8.7, coil-compose 3.0.4, Media3 1.5.0 (exoplayer/session/common), Room 2.6.1 (runtime/ktx + `ksp room-compiler`), WorkManager 2.10.0, OkHttp 4.12.0, JNA 5.16.0.
- Tes: JUnit 4.13.2, androidx-test core 1.6.1, Robolectric 4.13, coroutines-test, room-testing, work-testing 2.10.0.
- **Tidak ada:** Hilt, Dagger, atau DI framework apa pun. Tidak ada `androidx.hilt`, tidak ada `hilt-navigation-compose`, tidak ada `hilt-work`.

### 3.2. Yang harus ditambah bila Hilt dipakai (versi harus dipadankan saat implementasi — TIDAK terverifikasi karena Gradle diblokir)

> Peringatan: angka versi di bawah adalah **usulan awal berdasarkan kompatibilitas yang diketahui dengan Kotlin 2.1.0 / KSP 2.1.0-1.0.29 / AGP 8.7.3**, bukan hasil verifikasi build. Pelaksana migrasi WAJIB mengunci versi dari dokumentasi Hilt resmi pada saat eksekusi dan mencatatnya; bila versi bentrok (mis. Hilt menuntut Kotlin lebih baru), itu temuan yang harus dilaporkan, bukan diakali diam-diam.

| Artefak | Usulan awal | Kegunaan |
|---|---|---|
| `com.google.dagger:hilt-android:2.52` (atau seri 2.5x terbaru yang mendukung Kotlin 2.1) | `implementation` | Runtime Hilt |
| `com.google.dagger:hilt-android-compiler:2.52` | `ksp` | Annotation processor (KSP sudah dipakai Room — satu jalur yang sama) |
| `androidx.hilt:hilt-navigation-compose:1.2.0` | `implementation` | `hiltViewModel()` di NavGraph |
| `androidx.hilt:hilt-work:1.2.0` | `implementation` | `HiltWorkerFactory` + `@HiltWorker` untuk `DownloadWorker` |
| `com.google.dagger:hilt-android-testing:2.52` | `testImplementation` | `HiltAndroidTest` / `HiltTestApplication` (hanya bila tes Robolectric dimigrasi — lihat §7) |
| Plugin `com.google.dagger.hilt.android` (versi sama) | root `build.gradle.kts` + `app/build.gradle.kts` | Gradle plugin Hilt |

Tidak ada dependensi runtime baru selain di atas. Tidak ada layanan berbayar; Hilt/Dagger adalah open-source (Apache 2.0) — konsisten dengan batasan biaya Rp0.

---

## 4. Modul Hilt yang dibutuhkan

Semua modul di `SingletonComponent` (application-scoped), kecuali disebutkan lain. Paket yang diusulkan: `com.musictoday.di` (baru, satu paket agar graph mudah diaudit).

### 4.1. `CoreModule` — instance `MusicToday` bersama (F1/F4) + binding repository

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object CoreModule {

    /**
     * SATU instance MusicToday bersama (F1/F4). Logika persis
     * MusicTodayApp.createSharedCore() hari ini: newWithCache(cacheDir),
     * gagal -> MusicToday() tanpa cache + Log.w, bukan crash.
     * @Singleton menjamin semua konsumen mendapat instance yang sama.
     */
    @Provides
    @Singleton
    fun provideSharedCore(@ApplicationContext context: Context): MusicToday {
        return try {
            MusicToday.newWithCache(context.cacheDir.absolutePath)
        } catch (e: Exception) {
            Log.w("CoreModule", "newWithCache gagal — jalan tanpa cache", e)
            MusicToday()
        }
    }

    /** MusicRepository nyata di atas core bersama. */
    @Provides
    @Singleton
    fun provideMusicRepository(core: MusicToday): MusicRepository =
        RustMusicRepository(core)

    /** AudioSource nyata di atas core bersama. */
    @Provides
    @Singleton
    fun provideAudioSource(core: MusicToday): AudioSource =
        RustAudioSource(core)

    /** Provider unduhan nyata di atas core bersama. */
    @Provides
    @Singleton
    fun provideDownloadUrlProvider(core: MusicToday): DownloadUrlProvider =
        RustDownloadUrlProvider(core)
}
```

Alternatif yang dipertimbangkan dan **ditolak**: `@Binds` untuk ketiga binding di atas. `@Binds` butuh konstruktor `@Inject` pada implementasi; `RustMusicRepository`/`RustAudioSource`/`RustDownloadUrlProvider` saat ini punya konstruktor default `MusicToday()` (jebakan §2.2 butir 14–15). `@Provides` eksplisit lebih aman di sini karena (a) memaksa penghapusan nilai default konstruktor, (b) satu tempat yang terlihat tempat instance bersama dipakai, (c) tidak mengubah semantik bila nanti ada implementasi kedua (mis. fake lokal Task 8 — ganti satu `@Provides`, bukan dua kelas).

**Keputusan desain yang harus dicatat di modul ini:** `provideSharedCore` memakai `context.cacheDir` — sama persis dengan `MusicTodayApp.createSharedCore()` hari ini (`cacheDir` milik Application). Jangan memakai `filesDir` atau direktori lain; TTL cache Rust (home 1 jam, search 300 detik, ruling M7) bergantung pada direktori ini.

### 4.2. `DatabaseModule` — Room + `LibraryRepository`

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideMusicDatabase(@ApplicationContext context: Context): MusicDatabase =
        Room.databaseBuilder(context, MusicDatabase::class.java, MusicDatabase.DATABASE_NAME)
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    @Singleton
    fun provideLibraryRepository(db: MusicDatabase): LibraryRepository =
        LibraryRepository(db)
}
```

Konsekuensi: `MusicDatabase.getInstance()` (companion, double-checked locking) menjadi **mati** — hapus companion itu di Langkah 3 (§6), setelah semua pemanggil pindah ke injeksi. Selama masa transisi (Langkah 1–2), companion tetap ada tetapi tidak boleh dipakai kode baru; bila keduanya hidup bersamaan akan ada **dua instance Room** (satu dari `getInstance`, satu dari Hilt) — dua koneksi ke file DB yang sama. Itu aman secara fungsional untuk Room (satu file, WAL), tapi memboroskan memori dan mengaburkan invarian "satu DB". Karena itu Langkah 2 harus memindahkan **semua** pemanggil `getInstance` sekaligus (hanya ada 2: `NavGraph` rute Library dan `MusicTodayApp.workManagerConfiguration`).

### 4.3. `PlaybackModule` — mesin playback tunggal (WIRING §4.1)

Ini modul paling sensitif. Satu `PlaybackEngine` (ExoPlayer + PlayerRepository) per proses:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object PlaybackModule {

    @Provides
    @Singleton
    fun provideExoPlayer(@ApplicationContext context: Context): ExoPlayer =
        ExoPlayer.Builder(context).build()

    /**
     * PlayerRepository tunggal. onPlaybackStarted = callback yang
     * memastikan foreground service berjalan (invarian §2.3 butir 3).
     * Callback memanggil startService(PlaybackService) secara defensif
     * (try/catch, batas background Android 12+) — logika dipindah utuh
     * dari PlaybackService.getEngine().
     */
    @Provides
    @Singleton
    fun providePlayerRepository(
        audioSource: AudioSource,
        exoPlayer: ExoPlayer,
        @ApplicationContext context: Context,
    ): PlayerRepository = PlayerRepository(
        audioSource = audioSource,
        player = ExoPlayerPlayer(exoPlayer),   // adapter dipindah dari PlaybackService
        onPlaybackStarted = { /* startService defensif, seperti hari ini */ },
    )

    @Provides
    @Singleton
    fun providePlaybackEngine(
        exoPlayer: ExoPlayer,
        repository: PlayerRepository,
    ): PlaybackService.PlaybackEngine = PlaybackService.PlaybackEngine(exoPlayer, repository)
}
```

**Tiga keputusan yang harus dibuat eksplisit di sini (bukan diam-diam):**

1. **Adapter `ExoPlayerPlayer` pindah keluar dari `PlaybackService`.** Hari ini ia `private class` di dalam `PlaybackService`. Agar `@Provides` bisa memakainya, ia harus jadi kelas top-level/internal (mis. `player/ExoPlayerPlayer.kt`) atau provider `Player` ditulis di dalam modul. Disarankan top-level `internal class ExoPlayerPlayer` — satu-satunya adapter, seperti komentar kode hari ini.
2. **`PlaybackEngine` tetap kelas di `PlaybackService` atau pindah?** Disarankan: pindah ke file sendiri (`player/PlaybackEngine.kt`, `data class`/`class` biasa) supaya modul tidak bergantung pada `PlaybackService` sebagai wadah tipe. `PlaybackService.getEngine()` lalu menjadi delegasi tipis ke graph Hilt (Langkah 3) atau dihapus.
3. **Siapa yang me-`release()` ExoPlayer?** Hari ini: tidak ada yang melepas (sengaja, process-scoped). Hilt `@Singleton` juga tidak me-`release` otomatis — perilaku sama. Jangan tambahkan `@OnLifecycleEvent`/release di modul; pelepasan mesin tetap "tidak pernah" sampai ada keputusan lifecycle eksplisit. Catat ini di KDoc modul.

### 4.4. `WorkerModule` — WorkManager + Hilt (ganti `Configuration.Provider` manual)

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object WorkerModule {

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    // ^ Nilai sama dengan DownloadWorker.DEFAULT_CLIENT hari ini.
}
```

Dan `DownloadWorker` berubah menjadi:

```kotlin
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val db: MusicDatabase,
    private val urlProvider: DownloadUrlProvider,
    private val httpClient: OkHttpClient,
) : CoroutineWorker(appContext, params) { … }
```

Konsekuensi struktural (penting, sering terlewat):

- `MusicTodayApp` **tidak boleh lagi** `implements Configuration.Provider` — bila aplikasi memakai Hilt WorkManager, `HiltWorkerFactory` yang menyediakan `Configuration` lewat `Configuration.Provider` bawaan Hilt (`HiltWorkerFactory` di-inject ke Application). Mempertahankan `workManagerConfiguration` manual bersamaan = dua factory berebut → WorkManager memakai yang pertama diinisialisasi, worker Hilt tidak pernah dibuat. Jadi Langkah 2 harus menghapus `Configuration.Provider` dari `MusicTodayApp` **dalam commit yang sama** dengan pengenalan `@HiltWorker`.
- `DownloadWorker.Factory` manual dan `DEFAULT_CLIENT` (companion `by lazy`) dihapus di Langkah 3; `OkHttpClient` disediakan `WorkerModule` (di atas).
- `AndroidManifest.xml` tidak perlu diubah untuk Worker (tidak ada deklarasi worker di manifest); yang berubah hanya Application (lihat §5.1).

### 4.5. Yang TIDAK butuh modul

| Dependensi | Alasan tidak butuh modul |
|---|---|
| `HomeViewModel`, `SearchViewModel`, `AlbumViewModel`, `ArtistViewModel`, `PlaylistViewModel`, `MoodsViewModel`, `LibraryViewModel`, `LyricsViewModel` (bagian repository-nya) | Konstruktor `@Inject` + `@HiltViewModel` cukup; `MusicRepository`/`LibraryRepository` sudah disediakan modul §4.1/§4.2 |
| `PlayerViewModel` (bagian repository-nya) | Sama, kecuali argumen runtime → `@AssistedInject` (§5.2) |
| `MusicDatabase` DAO (`songDao()` dsb.) | Diakses lewat `MusicDatabase` yang di-inject; tidak ada yang meng-inject DAO langsung hari ini |
| `RealSleepTimerScheduler`, `Random`, `retryDelayMillis` | Default konstruktor `PlayerRepository` sudah benar; tidak perlu binding. Bila nanti perlu diganti di tes, baru dibuatkan `@Qualifier` — jangan over-engineering sekarang |
| `NowPlayingState`, `PendingQueueState`, `MutableSharedFlow playbackEnded` | State UI lokal `MainActivity`/`NavGraph` (remember), bukan dependensi application-scoped — tetap dibuat manual di Composable, bukan di graph Hilt |
| `MediaController` / `SessionToken` | Dibuat di `MainActivity` dari `ComponentName(PlaybackService)` — lifecycle Activity, bukan singleton |

---

## 5. Kelas mana yang berubah (daftar file + perubahan per file)

### 5.1. Entry point Android (3 file)

| File | Perubahan |
|---|---|
| `app/src/main/java/com/musictoday/MusicTodayApp.kt` | `@HiltAndroidApp` di kelas. **Hapus seluruh isi `onCreate` wiring manual**: `sharedCore`, `musicRepository`, `audioSource`, `downloadUrlProvider` (`lateinit var` → hapus), `createSharedCore()` (pindah ke `CoreModule`), `PlaybackService.audioSourceFactory = …` (hapus), `coreFactory` companion (hapus — seam tes diganti `HiltTestApplication`/test module, §7). **Hapus** `Configuration.Provider` + `workManagerConfiguration` (diganti `HiltWorkerFactory`). Sisa kelas: deklarasi kosong `@HiltAndroidApp class MusicTodayApp : Application()`. |
| `app/src/main/java/com/musictoday/MainActivity.kt` | `@AndroidEntryPoint`. Hapus `context.applicationContext as MusicTodayApp` + `app.musicRepository`; ganti dengan `val viewModel: MainViewModel`? — **tidak**: MainActivity tidak butuh ViewModel sendiri. Yang berubah: `repository` dan `playerRepository` diambil dari Hilt — pola yang benar adalah **jangan ambil repository di Activity sama sekali**; `NavGraph` memakai `hiltViewModel()` per rute, dan `playerRepository` untuk MiniPlayer diambil dari `PlaybackEngine` yang di-inject ke Activity (`@Inject lateinit var playbackEngine: PlaybackEngine`) atau dari `PlayerViewModel` yang sudah ada. `PlaybackService.getEngine(context)` di `remember {}` dihapus. `startService(Intent(this, PlaybackService::class.java))` **tetap** (started service untuk background playback — bukan urusan DI). `NowPlayingState`, `MediaController`, `playbackEnded` tetap manual. |
| `app/src/main/java/com/musictoday/player/PlaybackService.kt` | `@AndroidEntryPoint`. `companion object` dirombak: `audioSourceFactory` dihapus; `engine` (`@Volatile`) + `getEngine()` dihapus di Langkah 3 (selama Langkah 1–2 tetap ada sebagai delegasi, §6). `repository` + `exoPlayer` di-`@Inject` dari graph (`PlaybackEngine` atau langsung `PlayerRepository` + `ExoPlayer`). `ExoPlayerPlayer` (private class) pindah ke file sendiri. `SessionCallback` tidak berubah. `onDestroy` tidak berubah (mesin tetap tidak dilepas). |
| `app/src/main/AndroidManifest.xml` | **Tidak ada perubahan yang dibutuhkan Hilt** (Hilt memakai bytecode transform, bukan deklarasi manifest). `android:name=".MusicTodayApp"` tetap. Satu-satunya yang perlu dicek: tidak ada `tools:replace` / provider WorkManager manual yang bentrok — hari ini tidak ada. |

### 5.2. ViewModel — 10 file, dua kelompok

**Kelompok A — tanpa argumen runtime: `@HiltViewModel` + `@Inject` biasa (7 file).**

| File | Konstruktor hari ini | Perubahan |
|---|---|---|
| `ui/home/HomeViewModel.kt` | `(repository: MusicRepository)` | `@HiltViewModel class HomeViewModel @Inject constructor(private val repository: MusicRepository)` |
| `ui/search/SearchViewModel.kt` | `(repository, debounceMillis = 300)` | `@Inject constructor(repository, debounceMillis = 300)` — default tetap; Hilt memakai default bila tidak ada binding `Long` (tidak ada binding `Long` di graph — sengaja, supaya tidak ambigu) |
| `ui/detail/ArtistViewModel.kt` | `(repository, artistId, dispatcher = IO)` | Lihat Kelompok B (punya `artistId` runtime) |
| `ui/detail/AlbumViewModel.kt` | `(repository, albumId, dispatcher = IO)` | Lihat Kelompok B |
| `ui/detail/PlaylistViewModel.kt` | `(repository, playlistId, dispatcher = IO)` | Lihat Kelompok B |
| `ui/detail/MoodsViewModel.kt` | `(repository, dispatcher = IO)` | `@HiltViewModel` + `@Inject` biasa |
| `ui/library/LibraryViewModel.kt` | `(repository: LibraryRepository, dispatcher = IO)` | `@HiltViewModel` + `@Inject` biasa; **hapus** `LibraryViewModelFactory` (§5.3) |

**Kelompok B — dengan argumen runtime: `@AssistedInject` + assisted factory (4 file + Player).** Ini titik tersulit; tanpa ini Hilt tidak bisa membuat ViewModel-nya.

| File | Argumen runtime | Desain assisted |
|---|---|---|
| `ui/player/PlayerViewModel.kt` | `songId`, `coverUrl?`, `autoplay`, `initialQueue`, `initialQueueIndex`, `playbackEnded: Flow<String>?` | `@HiltViewModel class PlayerViewModel @AssistedInject constructor(@Assisted songId: String, repository: MusicRepository, player: PlayerRepository, @Assisted coverUrl: String?, @Assisted autoplay: Boolean, @Assisted initialQueue: List<QueueTrack>, @Assisted initialQueueIndex: Int, @Assisted playbackEnded: Flow<String>?)` + `@AssistedFactory interface PlayerViewModelFactory { fun create(…6 argumen assisted…): PlayerViewModel }`. **Perhatian:** `playbackEnded` adalah `Flow` dari `MainActivity` (remember) — assisted argumen yang membawa lifecycle Activity ke ViewModel; alternatif yang lebih bersih: ganti `playbackEnded` dengan `SavedStateHandle` + event, atau pindahkan sinyal STATE_ENDED ke `PlayerRepository` (sudah punya `currentSongId`). Keputusan ini harus dibuat saat implementasi; jangan biarkan `@Assisted Flow` lolos tanpa catatan. |
| `ui/player/LyricsViewModel.kt` | `songId`, `artist`, `title` | `@AssistedInject` + assisted factory (3 argumen). Alternatif yang **lebih idiomatik Hilt**: `SavedStateHandle` — `songId/artist/title` sudah ada sebagai argumen navigasi (`Routes.LYRICS`), jadi ViewModel bisa membaca `savedStateHandle["songId"]` tanpa assisted factory sama sekali. Disarankan SavedStateHandle untuk Lyrics + detail VMs (lihat bawah). |
| `ui/detail/AlbumViewModel.kt` | `albumId` | `SavedStateHandle["id"]` (argumen rute `Routes.ALBUM = "album/{id}"`) — tanpa assisted factory. |
| `ui/detail/ArtistViewModel.kt` | `artistId` | `SavedStateHandle["id"]` (rute `artist/{id}`). |
| `ui/detail/PlaylistViewModel.kt` | `playlistId` | `SavedStateHandle["id"]` (rute `playlist/{id}`). |

**Rekomendasi desain (agar ruling punya satu opsi yang jelas):** pakai `SavedStateHandle` untuk semua ViewModel yang argumen runtime-nya **sudah** merupakan argumen navigasi (Album, Artist, Playlist, Lyrics, dan `songId`/`coverUrl` Player). Hanya `PlayerViewModel` yang butuh `@AssistedInject` — karena `initialQueue`, `initialQueueIndex`, `autoplay`, dan `playbackEnded` **bukan** argumen navigasi (antrean dititipkan lewat `PendingQueueState` di `NavGraph`, bukan lewat rute). Bila `PendingQueueState` juga dihapus (antrean lewat `SavedStateHandle` tidak muat `List<QueueTrack>` yang besar — jangan serialisasi antrean ke SavedState), maka assisted factory Player adalah satu-satunya assisted factory yang tersisa. Itu hasil akhir yang paling sedikit boilerplate.

**Catatan `dispatcher: CoroutineDispatcher = Dispatchers.IO`:** semua ViewModel detail/Library/Lyrics punya parameter dispatcher dengan default. Hilt akan memakai default (tidak ada binding `CoroutineDispatcher` di graph) — perilaku sama seperti hari ini, dan tes tetap bisa menyuntik `TestDispatcher` lewat konstruktor langsung. Jangan buat `@Qualifier @IoDispatcher` kecuali ada kebutuhan nyata; menambahkannya sekarang = boilerplate tanpa manfaat.

### 5.3. Factory manual — nasib masing-masing

| Factory hari ini | Nasib setelah migrasi |
|---|---|
| `PlayerViewModelFactory` (`PlayerViewModel.kt:750`) | **Diganti** `@AssistedFactory` dengan nama yang sama (bila memakai assisted) — NavGraph memanggil `factory.create(…)` lewat `hiltViewModel()` + assisted; atau **dihapus** bila Player pindah ke SavedStateHandle + antrean dipindah ke repository. Jangan hapus sebelum NavGraph rute PLAYER pindah. |
| `LyricsViewModelFactory` (`LyricsViewModel.kt:190`) | **Dihapus** (SavedStateHandle, tanpa factory). |
| `LibraryViewModelFactory` (`LibraryViewModel.kt:130`) | **Dihapus** (`hiltViewModel()` biasa). |
| 5× `viewModelFactory { initializer { … } }` inline di `NavGraph.kt` (Home, Search, Artist, Album, Playlist) | **Dihapus semua** — tiap `composable` memakai `hiltViewModel()` (dengan `hiltViewModel()` + assisted factory hanya untuk Player). |
| `DownloadWorker.Factory` (`DownloadWorker.kt:295`) | **Dihapus** — diganti `@HiltWorker` + `HiltWorkerFactory` (§4.4). |
| `MusicDatabase.getInstance()` (`MusicDatabase.kt:43`) | **Dihapus** — diganti `@Provides @Singleton` di `DatabaseModule` (§4.2). |
| `PlaybackService.getEngine()` + `audioSourceFactory` | **Dihapus di Langkah 3** — diganti injeksi `PlaybackEngine`/`PlayerRepository` (§6). Selama Langkah 1–2, `getEngine()` tetap ada sebagai delegasi ke graph Hilt supaya `MainActivity`/`LyricsScreen`/tes lama tidak pecah di tengah jalan. |
| `MusicTodayApp.coreFactory` (seam tes) | **Dihapus** — diganti test module Hilt (`@TestInstallIn` / `HiltTestApplication`) — lihat §7. |

### 5.4. Repository / data / player (5 file)

| File | Perubahan |
|---|---|
| `data/MusicRepository.kt` — `RustMusicRepository` | Hapus nilai default `bridge: MusicToday = MusicToday()` → `bridge: MusicToday` wajib. Tambah `@Inject` pada konstruktor **atau** biarkan `@Provides` di `CoreModule` yang membuat (pilih satu, jangan dua — disarankan `@Provides`, §4.1). Interface `MusicRepository` tidak berubah (default method `explore`/`charts`/`isFallbackActive` tetap). |
| `rust/RustAudioSource.kt` | Sama: hapus default `core: MusicToday = MusicToday()` → wajib. |
| `player/RustDownloadUrlProvider.kt` | Sama: hapus default → wajib. |
| `player/PlayerRepository.kt` | Tambah `@Inject` pada konstruktor **atau** `@Provides` di `PlaybackModule` (pilih satu — disarankan `@Provides`, karena `onPlaybackStarted` butuh `Context` dan adapter `Player`). Konstruktor tidak berubah (parameter default `sleepTimerScheduler`, `retryDelayMillis`, `shuffleRandom`, `onPlaybackStarted` tetap). Interface `Player`/`SleepTimerScheduler` tidak berubah. |
| `data/local/LibraryRepository.kt` | Tambah `@Inject constructor(private val db: MusicDatabase)` — kelas kecil, `@Inject` langsung paling bersih (tanpa `@Provides`). |
| `data/local/MusicDatabase.kt` | Hapus `companion object` (`DATABASE_NAME` tetap sebagai konstanta; `INSTANCE` + `getInstance()` dihapus di Langkah 3). Anotasi `@Database` tidak berubah. |
| `player/DownloadWorker.kt` | `@HiltWorker` + `@AssistedInject` (§4.4); hapus `Factory` + `DEFAULT_CLIENT` (companion `createRequest`/`enqueue` **tetap** — itu API pemanggil, bukan DI). |
| `player/AudioSource.kt` | Tidak berubah (interface + `StreamInfo`). |
| `ui/player/LyricsScreen.kt` | Hapus `PlaybackService.getEngine(context).repository.positionMs` (baris 69) — ganti dengan posisi dari `PlayerViewModel`/`LyricsViewModel` yang di-inject, atau dari `PlaybackEngine` yang di-inject ke Composable lewat parameter. Ini sekaligus menutup catatan WIRING-REVIEW ("positionMs = 0") bila posisi diteruskan ke `LyricsViewModel.updatePosition`. |

### 5.5. File baru

| File baru | Isi |
|---|---|
| `app/src/main/java/com/musictoday/di/CoreModule.kt` | §4.1 |
| `app/src/main/java/com/musictoday/di/DatabaseModule.kt` | §4.2 |
| `app/src/main/java/com/musictoday/di/PlaybackModule.kt` | §4.3 |
| `app/src/main/java/com/musictoday/di/WorkerModule.kt` | §4.4 (hanya `OkHttpClient`; boleh digabung ke `CoreModule` bila tim memilih modul lebih sedikit — pisah lebih mudah diaudit) |
| `app/src/main/java/com/musictoday/player/ExoPlayerPlayer.kt` | Adapter yang dipindah dari `PlaybackService` (bila dipilih opsi top-level, §4.3) |
| `app/src/main/java/com/musictoday/player/PlaybackEngine.kt` | (Opsional) `PlaybackEngine` pindah dari inner class `PlaybackService` |
| `app/src/test/java/com/musictoday/di/TestCoreModule.kt` (atau setara) | Test module Hilt pengganti `coreFactory` — lihat §7 |

### 5.6. File yang TIDAK berubah

`MainActivity` (selain §5.1), `NavGraph` (selain pemakaian `hiltViewModel`), semua `*Screen.kt` (kecuali `LyricsScreen` baris 69), semua file `core/` (Rust/UniFFI), `app/proguard-rules.pro` (Hilt tidak butuh aturan ProGuard tambahan — dan `isMinifyEnabled = false` hari ini), `gradle.properties`, `settings.gradle.kts` (kecuali tidak ada), `scripts/measure-apk.sh`.

---

## 6. Urutan migrasi bertahap yang aman

Prinsip: **satu langkah = satu graph yang berubah, aplikasi tetap jalan, tes lama tetap kompilasi.** Jangan hapus factory manual sebelum pemakai terakhirnya pindah. Setiap langkah diakhiri dengan `./gradlew :app:testDebugUnitTest` + `./gradlew :app:assembleDebug` (setelah gate Gradle terbuka) — langkah yang tidak bisa diverifikasi build-nya tidak boleh digabung dengan langkah berikutnya.

### Langkah 0 — Persiapan (tanpa Hilt, tanpa risiko)

1. Hapus nilai default `MusicToday()` di `RustMusicRepository`, `RustAudioSource`, `RustDownloadUrlProvider` (ganti parameter wajib; perbaiki semua pemanggil — pemanggil hari ini selalu mengoper `sharedCore`, kecuali fallback `RustAudioSource()` di `PlaybackService.getEngine` baris ~147 yang harus diganti `app?.audioSource ?: error(…)` sementara). Ini menutup jebakan F1/F4 laten dan merupakan prasyarat bersih untuk modul §4.1.
2. Kunci versi Hilt dari dokumentasi resmi; tulis versinya di `app/build.gradle.kts` + commit terpisah.
3. Catat baseline: ukuran APK debug/release (`scripts/measure-apk.sh`) + waktu build `./gradlew :app:assembleDebug` sebelum perubahan (untuk §8).

**Aplikasi jalan:** ya, tidak ada perubahan perilaku.

### Langkah 1 — Hilt masuk, DI manual tetap jalan (coexistence)

1. Tambah plugin + dependensi Hilt (§3.2). `@HiltAndroidApp` di `MusicTodayApp` — **tetapi** biarkan seluruh wiring manual di `onCreate` tetap ada. Hilt dan manual hidup berdampingan: graph Hilt ada, tapi belum ada yang memakainya.
2. Tambah `CoreModule` + `DatabaseModule` (§4.1–4.2) — modul menyediakan binding, belum dipakai siapa pun.
3. Verifikasi: build + tes lolos; tidak ada perubahan perilaku (modul yang tidak dipakai tidak memengaruhi runtime).

**Aplikasi jalan:** ya. **Risiko:** rendah — hanya penambahan kode mati (modul) + anotasi Application.

### Langkah 2 — Pindahkan konsumen, satu per satu (factory manual tetap sebagai shim)

Urutan di dalam langkah ini penting (dari yang paling tidak berisiko ke yang paling berisiko):

1. **Room dulu:** `NavGraph` rute Library + `MusicTodayApp.workManagerConfiguration` memakai `MusicDatabase` dari Hilt (inject ke `MusicTodayApp` via `@Inject lateinit var db`, teruskan ke `DownloadWorker.Factory` yang masih manual). `MusicDatabase.getInstance()` tetap ada tapi tidak dipakai.
2. **ViewModel tanpa argumen runtime:** Home, Search, Moods, Library → `@HiltViewModel` + `hiltViewModel()` di `NavGraph`; hapus 2 `viewModelFactory` inline + `LibraryViewModelFactory`.
3. **ViewModel detail + Lyrics:** Album, Artist, Playlist, Lyrics → `SavedStateHandle`; hapus `LyricsViewModelFactory` + 3 `viewModelFactory` inline.
4. **WorkManager:** `DownloadWorker` → `@HiltWorker`; hapus `Configuration.Provider` dari `MusicTodayApp` + hapus `DownloadWorker.Factory` + `DEFAULT_CLIENT` (ganti `WorkerModule`). **Ini sub-langkah paling berisiko** — lakukan terpisah dari 1–3, satu commit sendiri, dan uji unduhan manual (WorkManager yang salah konfigurasi gagal diam-diam: worker tidak pernah dibuat).
5. **PlayerViewModel:** `@AssistedInject` + assisted factory; rute PLAYER di `NavGraph` memakai `hiltViewModel()` dengan assisted `create(...)`. `PendingQueueState` tetap (antrean masih dititipkan dari `NavGraph`).
6. **Playback (terakhir di langkah ini):** `PlaybackService` → `@AndroidEntryPoint`, inject `PlaybackEngine`; `MainActivity` inject `PlaybackEngine`; `LyricsScreen` inject posisi dari ViewModel. **`getEngine()` tetap ada** sebagai delegasi ke graph Hilt (`EntryPoints.get(applicationContext, …)`) supaya `PlaybackEngineWiringTest`/`SharedCoreWiringTest` dan pemanggil lain tidak pecah — delegasi dihapus di Langkah 3.

**Aplikasi jalan:** ya di tiap sub-langkah. **Risiko:** sedang — titik 4 (WorkManager) dan 6 (playback) masing-masing satu commit sendiri.

### Langkah 3 — Bersihkan sisa manual (hanya setelah Langkah 2 hijau)

1. Hapus dari `MusicTodayApp`: `lateinit var` ×4, `createSharedCore()`, `coreFactory`, `PlaybackService.audioSourceFactory = …` (kelas tinggal `@HiltAndroidApp class MusicTodayApp : Application()`).
2. Hapus `PlaybackService.getEngine()` + `audioSourceFactory` + `@Volatile engine`; hapus `PlayerViewModelFactory` manual (bila diganti assisted factory, namanya dipakai ulang oleh `@AssistedFactory` — pastikan tidak ada dua kelas bernama sama).
3. Hapus `MusicDatabase` companion (`INSTANCE`/`getInstance()`).
4. Hapus `ExoPlayerPlayer` dari dalam `PlaybackService` (sudah pindah ke file sendiri di Langkah 2).
5. Perbarui tes yang memakai seam manual (§7): `SharedCoreWiringTest` (coreFactory/audioSourceFactory), `DownloadWorkerTest` (Factory manual), `PlaybackEngineWiringTest` (getEngine).
6. Verifikasi akhir: `./gradlew :app:testDebugUnitTest` (353 tes, target 0 gagal — jumlah tes akan berubah karena tes wiring ditulis ulang, catat jumlah barunya), `./gradlew :app:assembleRelease`, `scripts/measure-apk.sh`, uji manual: start app → home → search → putar lagu → background/lock-screen → unduh → lirik → library.

**Aplikasi jalan:** ya. **Risiko:** rendah bila Langkah 2 benar-benar hijau; langkah ini hanya penghapusan kode mati.

### Yang TIDAK dilakukan dalam migrasi ini

- Tidak mengubah logika bisnis apa pun (repository, PlayerRepository, parser lirik, antrean F3, autoplay STATE_ENDED).
- Tidak mengubah `PendingQueueState` (tetap manual) — kecuali diputuskan bersamaan dengan assisted factory Player (§5.2).
- Tidak menambah `@Qualifier` dispatcher, tidak mengubah struktur paket UI, tidak menyentuh Rust core.

---

## 7. Apa yang terjadi pada factory manual + tes yang ada

### 7.1. Factory manual

Ringkasan ada di §5.3. Prinsipnya: **factory manual yang digantikan Hilt dihapus; yang tidak digantikan (assisted factory Player) ditulis ulang sebagai `@AssistedFactory` dengan nama yang sama bila memungkinkan**, supaya diff NavGraph minimal. Selama Langkah 1–2 factory manual tetap ada sebagai shim — jangan hapus lebih awal.

### 7.2. Tes — 353 `@Test`, 0 dieksekusi (status saat desain ditulis)

Mayoritas tes **tidak terpengaruh** oleh Hilt, karena mereka membangun objek langsung lewat konstruktor:

- `PlayerRepositoryTest`, `PlaybackEngineWiringTest` (sebagian), semua `*ViewModelTest` (Home/Search/Library/Player/Lyrics/Album/Artist/Moods/Playlist), `LrcParserTest`, `EntityTest`, `LibraryTest`, `AudioSourceContractTest`, `RustDownloadUrlProviderTest`, `QueueTracksTest`, `SearchCancelTest`, `RoutesTest` — membangun ViewModel/repository langsung (`PlayerViewModel(…)`, `PlayerRepository(…)`, fake `MusicRepository`). Konstruktor `@Inject`/`@AssistedInject` **tetap bisa dipanggil langsung** dari tes (anotasi tidak mengubah konstruktor), jadi tes-tes ini kompilasi tanpa perubahan — selama parameter konstruktor tidak berubah nama/tipe. Pengecualian: bila `dispatcher` diubah menjadi `@Qualifier` (tidak disarankan, §5.2), tes yang menyuntik `TestDispatcher` harus diperbarui.
- **Tiga file tes PASTI berubah:**
  1. `SharedCoreWiringTest.kt` — memakai `MusicTodayApp.coreFactory` + `PlaybackService.audioSourceFactory` + `@Config(application = Application::class)` + `Robolectric.buildApplication(MusicTodayApp::class)`. Setelah Langkah 3, seam ini tidak ada. Pengganti: **Hilt test** — `@HiltAndroidTest` + `HiltTestApplication` + test module (`@TestInstallIn` mengganti `CoreModule.provideSharedCore` dengan fake `MusicToday(NoPointer)`), atau **tes graph Hilt** yang memverifikasi `MusicRepository`/`AudioSource`/`DownloadUrlProvider` menerima instance `MusicToday` yang sama (`assertSame`). Tes ini harus ditulis ulang, bukan dihapus — invarian F1/F4 yang ia jaga adalah yang paling berharga di repo ini.
  2. `DownloadWorkerTest.kt` — memakai `DownloadWorker.Factory(db, provider, client)` langsung. Setelah `@HiltWorker`, worker dibuat `HiltWorkerFactory` / `TestListenableWorkerBuilder` dengan factory Hilt; `Factory` manual tidak ada lagi. Perbarui ke `TestListenableWorkerBuilder<DownloadWorker>(…).setWorkerFactory(…)` dari graph tes.
  3. `PlaybackEngineWiringTest.kt` — memakai `PlaybackService.getEngine` (KDoc) + membangun `PlayerRepository` langsung. Bagian yang membangun langsung tidak berubah; bagian yang memakai `getEngine` harus diganti injeksi `PlaybackEngine` dari graph (atau `@HiltAndroidTest` dengan service).
- **Tes Robolectric + Hilt:** Robolectric 4.13 + Hilt bisa jalan bersama (`HiltTestApplication` sebagai `@Config(application = …)`), tetapi kombinasi ini **belum pernah dicoba di repo ini** dan tidak bisa dicoba sekarang (Gradle diblokir). Risiko nyata: `HiltTestApplication` + `MusicToday(NoPointer)` fake + native `.so` yang tidak ada di JVM — persis masalah yang dihindari `SharedCoreWiringTest` hari ini dengan `@Config(application = Application::class)`. Bila Hilt test ternyata tidak bisa jalan di Robolectric tanpa `.so`, fallback yang sah: **jangan Hilt-test Application-nya** — uji modul `@Provides` sebagai fungsi Kotlin biasa (panggil `CoreModule.provideSharedCore(fakeContext)` dan `assertSame` hasilnya) + pertahankan satu tes Robolectric non-Hilt untuk `DownloadWorker`/`PlaybackService`. Keputusan ini milik pelaksana Langkah 3, dan harus dicatat.
- **Jumlah tes akan berubah.** Tes wiring (SharedCore, DownloadWorker, PlaybackEngine) ditulis ulang; kemungkinan ada penambahan tes graph Hilt (+2–5 tes) dan tidak ada pengurangan tes perilaku. Target: 353 → ≥353, 0 gagal, setelah gate Gradle terbuka.

### 7.3. Yang harus dicatat di LEDGER saat implementasi

- Versi Hilt yang dipakai (dan alasan bila bukan 2.52).
- Keputusan `SavedStateHandle` vs `@AssistedInject` per ViewModel (rekomendasi §5.2).
- Keputusan nasib `playbackEnded: Flow` di `PlayerViewModel` (assisted vs pindah ke repository).
- Hasil `testDebugUnitTest` + `measure-apk.sh` sebelum/sesudah (untuk §8).

---

## 8. Perkiraan dampak ukuran APK dan waktu build

> Semua angka di bawah **kualitatif dan belum terukur** — Gradle diblokir, jadi tidak ada baseline APK/build yang bisa diambil saat desain ditulis. Target APK ≤5 MB (PLAN; APK asli 4,0 MB) dan batasan Rp0 tetap berlaku. Pelaksana WAJIB mengukur ulang dengan `scripts/measure-apk.sh` + `assembleDebug`/`assembleRelease` sebelum/sesudah, dan memperbarui bagian ini dengan angka nyata.

### 8.1. Ukuran APK

| Komponen | Arah | Alasan |
|---|---|---|
| Runtime Hilt + Dagger (`hilt-android`, `hilt-navigation-compose`, `hilt-work`) | **Naik, kecil** | Kode library tambahan (annotation + runtime + generated code). Orde besaran yang umum untuk Hilt di aplikasi kecil: **ratusan KB** (bukan MB) pada APK release — mayoritas dari Dagger runtime + `hilt-navigation-compose`/`hilt-work`. |
| Generated code Dagger (component + factory per binding) | **Naik, kecil** | Puluhan binding → puluhan kelas generated; tiap kelas kecil. Tidak ada aset native baru (`.so` Rust tidak berubah). |
| Kode yang dihapus (factory manual, `getInstance`, `getEngine`, `Configuration.Provider`) | **Turun, sangat kecil** | Beberapa KB sumber → ratusan byte–beberapa KB dex. Tidak sebanding dengan runtime Hilt. |
| **Netto (perkiraan)** | **Naik ~200–500 KB pada APK release** (estimasi kasar, harus diukur) | Hampir pasti tidak mengancam target ≤5 MB bila APK saat ini masih di kisaran 4 MB — tetapi **tidak ada baseline APK saat ini yang terukur** (belum ada `assembleRelease` yang terverifikasi), jadi pernyataan ini bersyarat: ukur dulu, baru simpulkan. |
| R8/minify | Tidak berubah | `isMinifyEnabled = false` hari ini; Hilt tidak memaksa minify. Bila suatu hari minify diaktifkan, Hilt justru diuntungkan (dead-code elimination pada generated code) — bukan bagian dari migrasi ini. |

**Risiko ukuran yang nyata:** bukan Hilt-nya, melainkan **duplikasi**: bila Langkah 3 tidak dilakukan (factory manual + graph Hilt hidup bersamaan selamanya), APK membawa dua sistem DI. Itu sebab Langkah 3 adalah bagian dari migrasi, bukan opsional.

### 8.2. Waktu build

| Fase | Arah | Alasan |
|---|---|---|
| Clean build | **Naik, sedang** | KSP menjalankan `hilt-android-compiler` di atas `room-compiler` yang sudah ada: satu annotation processor tambahan pada graph kecil (belasan binding). Orde: **+5–20 detik** pada clean build (estimasi kasar; mesin build tidak diketahui). |
| Incremental build (ubah 1 file UI) | **Naik, kecil** | Hilt memakai incremental KSP; perubahan pada satu ViewModel umumnya hanya me-regenerate factory-nya. Perubahan pada **modul** (`CoreModule`, `PlaybackModule`) memicu regenerate component → build lebih lama pada perubahan itu saja. |
| `ksp` yang sudah ada | Menguntungkan | KSP sudah dipakai Room, jadi tidak ada penambahan plugin/daemon baru — Hilt hanya menambah satu processor ke jalur yang sama. |
| Cache build (Gradle remote/cache lokal) | Netral | Generated code Hilt cacheable seperti generated code Room. |
| **Risiko build yang nyata** | **Bukan kecepatan, melainkan kerapuhan** | Hilt gagal build dengan pesan error Dagger yang panjang dan tidak ramah bila graph salah (binding ganda, missing binding, `@Assisted` tidak cocok). Di repo yang build-nya **sudah diblokir total oleh gate Gradle**, menambah satu annotation processor sebelum gate terbuka = menambah satu sumber kegagalan yang tidak bisa didiagnosis sekarang. Ini argumen jadwal (bukan argumen teknis): migrasi sebaiknya **dieksekusi setelah gate Gradle terbuka dan satu build hijau tercatat**, bukan sebelumnya. |

### 8.3. Dampak runtime (bukan ukuran/build, tapi relevan untuk ruling)

- **Cold start:** Hilt membangun graph di `Application.onCreate` (generated `Dagger…Component` + `MemberInjector`). Pada graph sekecil ini (belasan binding, semua `@Singleton` lazy kecuali yang di-inject ke Application/Activity) dampaknya **di bawah ambang ukur** (<50 ms, estimasi) — jauh di bawah target cold start <2 detik. Satu-satunya yang eager adalah `MusicToday.newWithCache` (sudah eager hari ini di `onCreate`).
- **Memori resident:** satu instance per binding `@Singleton` — sama persis dengan DI manual hari ini. Tidak ada penambahan retained object yang berarti.
- **Tidak ada dampak pada playback/audio:** ExoPlayer, PlayerRepository, dan threading tidak berubah.

---

## 9. Rekomendasi untuk ruling Malik (bukan keputusan)

Dokumen ini tidak memutuskan — tetapi ruling akan lebih mudah bila dua opsi ini dibandingkan apa adanya:

**Opsi A — Migrasi ke Hilt (sesuai PLAN).**
Keuntungan: konsistensi dengan PLAN (N7 tertutup secara substantif, bukan hanya ruling pengecualian); hapus ~150 baris boilerplate factory/singleton manual; `hiltViewModel()` standar; WorkManager dan Service memakai pola Android yang kanonik; onboarding kontributor baru lebih mudah (pola yang dikenal). Biaya: +200–500 KB APK (estimasi), +5–20 detik clean build (estimasi), 3 titik sulit (§5.2, §4.3, §4.4), 3 file tes ditulis ulang, dan eksekusi **harus menunggu gate Gradle terbuka**.

**Opsi B — Tetap DI manual + ruling pengecualian tertulis di LEDGER.**
Keuntungan: nol risiko migrasi, nol penambahan APK/build, DI manual saat ini sudah benar (satu instance bersama, satu mesin playback, seam tes) — bukan kode yang rusak. Biaya: penyimpangan permanen dari PLAN yang harus dicatat sebagai ruling (bukan dibiarkan menggantung seperti N7 hari ini); boilerplate factory tetap; pola non-standar untuk kontributor baru.

**Catatan jujur dari worker H1:** bila yang dinilai hanya kode hari ini, DI manual **tidak** berada dalam kondisi yang membenarkan migrasi darurat — ia rapi, terdokumentasi (F1/F4/WIRING §4.1), dan dites. Alasan terkuat migrasi adalah **kepatuhan pada PLAN dan penghapusan boilerplate**, bukan perbaikan bug. Sebaliknya, alasan terkuat menunda bukan "Hilt buruk", melainkan **jadwal**: gate Gradle masih diblokir total, dan migrasi yang tidak bisa di-build/diuji adalah migrasi yang tidak boleh dimulai. Rekomendasi prosedural (bukan substansial): **tunda eksekusi sampai satu build Gradle hijau tercatat; ruling substansial (A vs B) bisa diambil kapan pun, tetapi eksekusi hanya setelah gate terbuka.**

---

## 10. Daftar periksa eksekusi (untuk pelaksana, setelah ruling + gate Gradle terbuka)

- [ ] Baseline: `measure-apk.sh` + waktu `assembleDebug` + `testDebugUnitTest` tercatat.
- [ ] Versi Hilt dikunci dari dokumentasi resmi; ditulis di `app/build.gradle.kts`.
- [ ] Langkah 0 → build + tes hijau.
- [ ] Langkah 1 → build + tes hijau; tidak ada perubahan perilaku.
- [ ] Langkah 2 (per sub-langkah) → build + tes hijau tiap commit; unduhan diuji manual setelah sub-langkah WorkManager; playback diuji manual setelah sub-langkah playback.
- [ ] Langkah 3 → build + tes hijau; `grep -i hilt` di `app/` > 0 dan `grep -rn "ViewModelFactory\|getInstance\|getEngine\|coreFactory\|audioSourceFactory" app/src/main` = 0 (kecuali KDoc historis yang sengaja dipertahankan).
- [ ] Pengukuran akhir: APK + waktu build sebelum/sesudah di §8 diperbarui dengan angka nyata; LEDGER diperbarui (N7 tertutup atau ruling pengecualian).
- [ ] Uji manual akhir: start → home → search → putar → background/lock-screen → jeda/lanjut → unduh → lirik → library → sleep timer → autoplay lagu berikut.

---

## 11. Batasan dan hal yang belum diverifikasi

1. **Tidak ada satu pun klaim di dokumen ini yang diverifikasi dengan build/tes** — Gradle diblokir total (lihat `docs/GRADLE-GATE-LOG.md`); 353 `@Test` belum pernah dieksekusi; tidak ada baseline APK. Semua versi Hilt, perkiraan ukuran (+200–500 KB), dan perkiraan build (+5–20 detik) adalah estimasi yang harus diukur ulang.
2. **Tidak ada keputusan N7 di dokumen ini.** Ruling tetap milik Malik.
3. **Tidak ada kode yang diubah.** Dokumen ini baca-saja; satu-satunya file yang ditulis adalah dokumen ini sendiri.
4. **Kompatibilitas Hilt × Kotlin 2.1.0 × KSP 2.1.0-1.0.29 × AGP 8.7.3 × Robolectric 4.13 belum diverifikasi.** Bila saat eksekusi ternyata ada konflik versi, itu temuan yang harus dilaporkan ke koordinator, bukan diakali dengan menaikkan Kotlin/AGP diam-diam (kenaikan toolchain mengubah baseline seluruh tim).
5. **Hilt + `MediaSessionService` + `WorkManager` + Robolectric adalah kombinasi yang masing-masing punya jebakan** (§4.3–4.4, §7.2). Desain di atas menandai jebakan itu; pelaksana harus mengujinya satu per satu, bukan berasumsi.
