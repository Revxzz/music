# PERF — Draf Konfigurasi R8/ProGuard (R8)

- **Worker:** P2 (Performa — draft konfigurasi R8/ProGuard)
- **Tanggal:** 2026-12-21
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Status dokumen:** DRAF — baca-saja terhadap kode. **Tidak ada file build yang diubah.**
  `app/build.gradle.kts` dan `app/proguard-rules.pro` hanya dibaca, tidak disentuh.
  Gradle TIDAK dijalankan dalam pekerjaan ini (blokir total, sesuai instruksi).
  Seluruh konfigurasi di bawah ini adalah teks draf di dalam laporan ini; penerapannya
  menunggu Gradle pulih dan persetujuan koordinator.

---

## 1. Ringkasan eksekutif

1. **Kondisi saat ini:** build `release` memakai `isMinifyEnabled = false`
   (`app/build.gradle.kts`), dan `app/proguard-rules.pro` hanya berisi satu baris
   komentar placeholder. R8 hari ini **tidak aktif sama sekali**.
2. **Draf di bawah (§5) lengkap dan siap tempel** ke `app/proguard-rules.pro` begitu
   diputuskan mengaktifkan R8 — tetapi **jangan aktifkan untuk v1.0.0** (lihat §7).
   Alasan utama: Gradle masih blokir total, jadi draf ini **belum bisa diuji sama
   sekali**; build APK pertama pun belum terverifikasi. Mengaktifkan R8 di atas
   baseline yang belum pernah ter-build berarti menumpuk dua risiko yang belum
   terukur sekaligus.
3. **Temuan terpenting — R8 saja TIDAK bisa mencapai target APK ≤ 5 MB.**
   Library native Rust (`core/jniLibs`) berukuran **9,4 MB total**:
   `arm64-v8a/libmusictoday_core.so` 5,76 MB + `armeabi-v7a/libmusictoday_core.so`
   4,00 MB. Satu ABI saja (arm64) sudah melebihi 5 MB sebelum dex, resource, dan
   library lain dihitung. R8 hanya mengecilkan dex + resource Kotlin/Java — ia
   **tidak menyentuh `.so`**. Target ≤ 5 MB hanya mungkin lewat **ABI split /
   arm64-only** (keputusan produk, lihat §6.3), bukan lewat R8. R8 tetap berguna
   untuk mengecilkan dex (Compose + Media3 + Room + OkHttp + JNA), tapi jangan
   jadikan R8 sebagai rencana pemenuhan target 5 MB.
4. **Kabar baik:** permukaan refleksi proyek ini kecil. Tidak ada
   `kotlinx.serialization`, Gson, Moshi, Parcelize, atau Hilt di dependensi
   (`app/build.gradle.kts` sudah diperiksa baris per baris). JSON di-parse di
   sisi Rust; Kotlin hanya menerima data class bertipe lewat buffer FFI.
   Risiko R8 terkonsentrasi di **tiga titik**: UniFFI/JNA, Room (KSP), dan
   WorkManager (custom `WorkerFactory` + `Configuration.Provider`).
5. **Sebagian besar aturan library sudah dibawa oleh AAR masing-masing**
   (Room, WorkManager, Media3, OkHttp, Coil, JNA menyertakan consumer ProGuard
   rules). Draf §5 adalah **suplemen spesifik-aplikasi**, bukan duplikasi
   aturan library. Setelah build pertama berhasil, verifikasi dengan
   `-printconfiguration` + `usage.txt` / `mapping.txt` sebelum menambah aturan
   dari internet secara membabi-buta.

---

## 2. Yang diperiksa (bukti, bukan asumsi)

| Area | File / bukti | Temuan |
|---|---|---|
| Build | `app/build.gradle.kts`, root `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties` | AGP **8.7.3**, Kotlin **2.1.0**, KSP `2.1.0-1.0.29`, `compileSdk 35`, `minSdk 24`, `targetSdk 35`, `versionCode 1`, `versionName 1.0.0`. `release { isMinifyEnabled = false; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }`. `shrinkResources` **tidak diset** (default `false`). `jniLibs.srcDirs("../core/jniLibs")`. `android.nonTransitiveRClass=true`. |
| ProGuard saat ini | `app/proguard-rules.pro` | 1 baris komentar: `# ProGuard rules (release memakai minifyEnabled=false; file ini placeholder)`. Kosong secara efektif. |
| UniFFI / JNI | `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt` (3.451 baris, hasil generate — jangan edit) | `package uniffi.musictoday_core`. `internal interface UniffiLib : Library` + `internal interface IntegrityCheckingUniffiLib : Library` (checksum + `ffi_musictoday_core_uniffi_contract_version`), dimuat lewat `Native.load<Lib>(findLibraryName(...), Lib::class.java)` (`loadIndirect`, baris ~384). `RustBuffer : Structure` (`@Structure.FieldOrder("capacity","len","data")`, `@JvmField`), `UniffiRustCallStatus`, `UniffiForeignFuture*` (`Structure`), puluhan `interface … : com.sun.jna.Callback` (`UniffiRustFutureContinuationCallback`, `UniffiForeignFutureCompleteU8/I8/U16/…`). 18 `data class` + `sealed class BridgeException` (varian `Http`/`Api`/`Json`/…) + ~40 `object FfiConverterType*`. `Class.forName("java.lang.ref.Cleaner")` (baris ~1178, `UniffiCleaner`). `open class MusicToday : Disposable, AutoCloseable, MusicTodayInterface` (baris ~1560). Nama library native: `"musictoday_core"`. |
| Rust → Kotlin | `app/src/main/java/com/musictoday/rust/RustAudioSource.kt`, `app/src/main/java/com/musictoday/data/MusicRepository.kt` | Tidak ada `System.loadLibrary` di kode aplikasi — library dimuat binding UniFFI sendiri. Tidak ada deserialisasi JSON di Kotlin. |
| Room | `app/src/main/java/com/musictoday/data/local/` | `@Database` `MusicDatabase` v2, `exportSchema = false`, `fallbackToDestructiveMigration()`, 7 entitas: `SongEntity` (`songs`), `FavoriteEntity`, `HistoryEntity`, `PlaylistEntity`, `PlaylistSongEntity` (composite PK), `QueueEntity`, `DownloadEntity` (`downloads`, status berupa `String` via `object DownloadStatus` — **bukan enum**, jadi tidak ada risiko rename enum di kolom status). 7 DAO: `SongDao`, `FavoriteDao`, `HistoryDao`, `PlaylistDao`, `PlaylistSongDao`, `QueueDao`, `DownloadDao` — semua `interface` + `suspend fun` + `@Query` string SQL literal. KSP `room-compiler 2.6.1`. |
| WorkManager | `app/src/main/java/com/musictoday/player/DownloadWorker.kt`, `app/src/main/java/com/musictoday/MusicTodayApp.kt` | `DownloadWorker : CoroutineWorker` dengan konstruktor **non-default** `(Context, WorkerParameters, MusicDatabase, DownloadUrlProvider, OkHttpClient = DEFAULT_CLIENT)` — **tidak bisa dibuat WorkManager default**. Dibuat lewat `class Factory : WorkerFactory()` (`createWorker` membandingkan `workerClassName == DownloadWorker::class.java.name`), didaftarkan di `MusicTodayApp : Application(), Configuration.Provider` lewat `workManagerConfiguration` → `.setWorkerFactory(DownloadWorker.Factory(...))`. `OneTimeWorkRequestBuilder<DownloadWorker>()`, `enqueueUniqueWork("download-<songId>", KEEP)`, `Constraints` (network CONNECTED, storage not low), tag `"download"`. **Manifest tidak mendeklarasikan `WorkManagerInitializer` / `InitializationProvider` secara manual** — mengandalkan default dari library + `Configuration.Provider` di Application. |
| Media3 | `app/src/main/java/com/musictoday/player/PlaybackService.kt`, `PlayerRepository.kt`, `MainActivity.kt` | `PlaybackService : MediaSessionService()` (terdaftar di `AndroidManifest.xml`, `foregroundServiceType="mediaPlayback"`), `MediaSession.Builder(this, player)`, `MediaSession.Callback` kustom (baris ~219), `ExoPlayer.Builder(appContext).build()`, `MediaController` di `MainActivity`. Tidak ada `DataSource.Factory` / `CacheDataSource` / `RenderersFactory` kustom — memakai default ExoPlayer. Tidak ada `MediaSessionService` kedua. |
| HTTP | `DownloadWorker.kt` (~baris 326) | `OkHttpClient 4.12.0` (`DEFAULT_CLIENT`, `connectTimeout 30 dtk`, `readTimeout 60 dtk`, header `Range` untuk resume). Tidak ada interceptor logging / `HttpLoggingInterceptor`. |
| Gambar | `PlayerScreen`, `HomeScreen`, `SearchScreen`, `LibraryScreen`, `AlbumScreen`, `ArtistScreen`, `PlaylistScreen` | Coil 3 (`io.coil-kt.coil3:coil-compose:3.0.4`), `AsyncImage` saja. Tidak ada `ImageLoader` kustom, tidak ada decoder / fetcher kustom. |
| UI / Navigasi | `app/src/main/java/com/musictoday/ui/navigation/NavGraph.kt`, ViewModel-ViewModel | Compose + Navigation Compose; semua argumen rute bertipe `NavType.StringType` (`id`, `songId`, `coverUrl`, `artist`, `title`) — **tidak ada argumen Parcelable / custom NavType**. ViewModel memakai `ViewModelProvider.Factory` manual (`create(modelClass: Class<T>)` + `modelClass.isAssignableFrom(...)`) di `PlayerViewModel`, `LyricsViewModel`, `LibraryViewModel`. Tidak ada `rememberSaveable` + `Saver` kustom, tidak ada `@Keep` di kode aplikasi. |
| Serialisasi | grep seluruh `app/src/main` | **Nol** kemunculan `kotlinx.serialization`, `@Serializable`, `Gson`, `Moshi`, `ObjectMapper`, `@Parcelize`, `Parcelable`. Satu-satunya `Class.forName` ada di binding UniFFI (`java.lang.ref.Cleaner`, class JDK — aman). |
| Resource | `app/src/main/res/` | Hanya `values/themes.xml`, `values/strings.xml` (`app_name` saja), dan ikon launcher `mipmap-*` (mdpi–xxxhdpi, round + square). Tidak ada `res/raw`, `res/xml`, `res/font`, drawable kustom, atau `keep.xml`. Resource nyaris tidak ada yang bisa di-shrink — hemat dari `shrinkResources` akan kecil. |
| Native | `core/jniLibs/` | `arm64-v8a/libmusictoday_core.so` 5.760.176 byte; `armeabi-v7a/libmusictoday_core.so` 3.995.888 byte; total 9,4 MB. |

**Total kode Kotlin diperiksa:** 63 file (40 `main` + 23 `test`), 18.202 baris.
Tidak ada file di luar `app/` yang relevan dengan R8 kecuali `.so` di atas
(kode Rust tidak disentuh R8 — R8 hanya memproses bytecode JVM + resource).

---

## 3. Cara kerja R8 di proyek ini (latar yang memengaruhi draf)

- AGP 8.7.3 memakai **R8 sebagai shrinker default** (bukan ProGuard klasik).
  Sejak AGP 8.0, R8 berjalan dalam **full mode** secara default: ia lebih agresif
  (mis. mengasumsikan tidak ada refleksi tak terlihat) sehingga `-keep` yang
  tidak lengkap lebih mudah pecah dibanding era ProGuard. Draf §5 ditulis
  dengan asumsi full mode ini.
- `proguard-android-optimize.txt` sudah dirujuk di `build.gradle.kts` — artinya
  begitu `isMinifyEnabled = true`, **optimisasi bytecode aktif** (inlining,
  penghapusan kode mati, dll.), bukan hanya shrinking. Jangan ganti ke
  `proguard-android.txt` (tanpa optimisasi) tanpa alasan; optimisasi justru
  membantu target ukuran.
- R8 membaca aturan dari tiga sumber: (a) file default di atas, (b)
  `app/proguard-rules.pro`, (c) **consumer rules di dalam setiap AAR**
  (Room, WorkManager, Media3, OkHttp, Coil, JNA, Compose, Navigation).
  Aturan (c) menutup sebagian besar kebutuhan library — draf §5 hanya
  menambahkan yang spesifik-aplikasi dan yang tidak dijamin oleh (c).
- Yang R8 **bisa** kecilkan: dex (kode Kotlin/Java + library), resource
  (`shrinkResources=true` — hanya bila `minifyEnabled=true`).
  Yang R8 **tidak bisa** kecilkan: `.so` native, aset `assets/`, dan
  resource yang dirujuk lewat nama string / refleksi.
- `mapping.txt` yang dihasilkan tiap build release adalah artefak wajib
  simpan: tanpa itu, stack trace crash release tidak bisa di-deobfuscate.
  (Bukan secret — tapi jangan dipublikasikan; simpan bersama APK release.)

---

## 4. Risiko per area — apa yang pecah bila aturannya kurang

| # | Area | Bila aturan kurang | Gejala | Kapan ketahuan | Tingkat |
|---|---|---|---|---|---|
| R1 | **UniFFI / JNA — interface `UniffiLib`** | R8 me-rename / menghapus method `ffi_musictoday_core_*` di interface `Library`, atau menghapus interface-nya karena hanya dipakai lewat `Native.load` (proxy dinamis JNA) | `UnsatisfiedLinkError` / `NoSuchMethodError` saat `UniffiLib.INSTANCE` pertama diakses → **aplikasi crash di start** (MusicTodayApp membuat `sharedCore`) | Segera saat launch release | **Kritis — fatal di start** |
| R2 | **UniFFI — `Structure` (`RustBuffer`, `UniffiRustCallStatus`, `UniffiForeignFuture*`)** | Field `@JvmField` di-rename / dihapus, atau `@Structure.FieldOrder` tidak lagi cocok dengan layout field | Data FFI corrupt: nilai kapasitas/panjang/pointer salah → crash native, hasil API ngawur, atau `IllegalArgumentException` dari JNA | Saat panggilan Rust pertama (home/search) | **Kritis** |
| R3 | **UniFFI — `Callback` JNA** | Implementasi callback dihapus / method `callback(...)` di-rename | `UnsatisfiedLinkError` / callback tidak pernah terpanggil → panggilan async UniFFI menggantung / crash | Saat panggilan Rust pertama | **Kritis** |
| R4 | **UniFFI — data class + `FfiConverterType*` + `BridgeException`** | Konstruktor / field data class di-rename atau dihapus; `FfiConverter` dihapus sebagai "tak terpakai" | Deserialisasi buffer Rust gagal (`IndexOutOfBounds`, field null/tukar) → home/search/lirik/playlist rusak total | Saat panggilan Rust pertama | **Kritis** |
| R5 | **UniFFI — checksum kontrak** | `IntegrityCheckingUniffiLib` di-strip | `uniffiCheckApiChecksums` gagal / `UniffiContractVersionException` → crash di start | Segera saat launch release | **Kritis** |
| R6 | **Room — entitas + DAO** | Field entitas di-rename (Room memakai nama field/konstruktor untuk memetakan kolom), atau implementasi DAO hasil KSP (`MusicDatabase_Impl`, `*_Impl`) dihapus/di-rename | `IllegalStateException` / `Room cannot find...` / query mengembalikan kolom salah → library/favorit/riwayat/unduhan rusak; bisa juga **DB lama tidak terbaca** | Saat pertama membuka Library / memutar lagu | **Kritis** |
| R7 | **Room — `@Database` + `RoomDatabase`** | Class `MusicDatabase` / method `songDao()` dkk. di-strip | `Room.databaseBuilder(...).build()` gagal → crash saat `MusicDatabase.getInstance()` pertama | Saat start / pemutaran pertama | **Kritis** |
| R8 | **WorkManager — `DownloadWorker` + `Factory`** | Konstruktor `DownloadWorker(Context, WorkerParameters, …)` atau `Factory.createWorker` dihapus/di-rename; atau `DownloadWorker` dihapus karena "tidak pernah di-`new` langsung" (dibuat lewat `OneTimeWorkRequestBuilder<DownloadWorker>()` + refleksi WorkManager) | Unduhan gagal dijadwalkan / `IllegalStateException: Could not instantiate worker` saat worker dieksekusi — termasuk **setelah restart HP** (WorkManager memulihkan work dari DB internal lewat nama class) | Saat unduh pertama; bisa juga berhari-hari kemudian (work tertunda) | **Kritis — gagal diam-diam** |
| R9 | **WorkManager — `Configuration.Provider`** | `MusicTodayApp.workManagerConfiguration` / `DownloadWorker.Factory` di-strip | WorkManager jatuh ke `Configuration` default → `Factory` kustom tidak dipakai → `DownloadWorker` tidak bisa dibuat (butuh DB + provider) → semua unduhan gagal | Saat unduh pertama | **Kritis** |
| R10 | **WorkManager — nama class di DB internal** | Nama class `DownloadWorker` di-obfuscate (rename) setelah ada work yang sudah di-enqueue di versi sebelumnya | Work yang tertunda dari versi lama tidak bisa di-restore (nama class tidak ditemukan) → unduhan antrean hilang | Setelah update dari v1.0.0 ke versi R8 | **Tinggi** — alasan tambahan menunda R8 ke rilis berikutnya (lihat §7) |
| R11 | **Media3 — `PlaybackService` / `MediaSession`** | Service / `MediaSession.Callback` di-strip atau method callback di-rename (callback dipanggil framework lewat refleksi/binder) | Notifikasi media hilang, kontrol dari notification / headset / Android Auto mati, atau service crash saat `onGetSession` | Saat memutar lagu + menarik notification shade | **Tinggi** |
| R12 | **Media3 — ExoPlayer default** | Class `DefaultRenderersFactory` / `DefaultExtractorsFactory` / `DefaultLoadControl` dihapus sebagai tak terpakai langsung | `ExoPlayer.Builder(...).build()` gagal / format Opus/MP3 tidak dikenali → lagu tidak berbunyi | Saat memutar lagu pertama | **Tinggi** (sebagian ditutup consumer rules Media3; tetap verifikasi lewat smoke test) |
| R13 | **OkHttp** | `okhttp3.internal.*` / `publicsuffix` / `okio` di-strip | Request unduhan gagal / TLS gagal / crash di `OkHttpClient.Builder().build()` | Saat unduh pertama | **Sedang** (consumer rules OkHttp/Okio menutup sebagian besar) |
| R14 | **Coil 3** | Decoder/fetcher bawaan dihapus | `AsyncImage` tidak menampilkan cover (kosong) tanpa crash — gagal diam-diam | Saat membuka Home/Search | **Sedang** |
| R15 | **Compose / Navigation** | Jarang bermasalah: `NavType.StringType` tidak memakai refleksi; argumen hanya string. Risiko utama hanya bila ada `rememberSaveable` + class kustom (tidak ada di proyek ini) | — | — | **Rendah** |
| R16 | **Kotlin coroutines / `suspend` DAO** | State machine `suspend fun` di-rename secara tidak konsisten | `ClassCastException` / `IllegalStateException` di `Continuation` | Saat query Room / doWork pertama | **Rendah** (R8 menangani `suspend` dengan benar bila `-keepattributes` lengkap; aturan §5.8 menutupnya) |
| R17 | **Shrink resource** | Resource yang dirujuk lewat string / `getIdentifier` terhapus | Ikon / string hilang → `Resources$NotFoundException` | Saat layar terkait dibuka | **Rendah** — resource proyek nyaris hanya `app_name` + tema + ikon launcher (semua dirujuk statis dari manifest/kode), tapi tetap jalankan smoke test semua layar |
| R18 | **Optimisasi (`proguard-android-optimize.txt`)** | Inlining agresif + penghapusan `Log` / penghapusan null-check | Perilaku berubah halus (mis. `MusicToday()` tanpa cache yang tadinya fallback) — sulit dilacak tanpa `mapping.txt` | Acak | **Sedang** — mitigasi: simpan `mapping.txt`, uji skenario fallback (cache gagal → `Log.w`, tetap jalan) |

Catatan penting soal R6/R8: sebagian besar aturan Room dan WorkManager **sudah
dibawa AAR-nya** (consumer rules). Risiko di tabel adalah risiko **bila aturan
itu tidak ada / tidak cukup** — draf §5 menambahkan `-keep` eksplisit di sisi
aplikasi sebagai sabuk pengaman, karena kegagalan di area ini bersifat fatal
dan gagal-diam-diam (R8, R10, R14), bukan sekadar crash yang mudah ketahuan.

---

## 5. DRAF `proguard-rules.pro` (lengkap — tempel apa adanya saat diputuskan)

> Instruksi penempelan (nanti, bukan sekarang): ganti isi `app/proguard-rules.pro`
> dengan blok di bawah, lalu ubah `app/build.gradle.kts` — `isMinifyEnabled = true`
> dan tambahkan `isShrinkResources = true` di blok `release`. **Jangan lakukan
> keduanya sebelum Gradle pulih dan rencana pengujian §8 dijalankan.**
> Blok ini TIDAK mengandung `-dontwarn` global dan TIDAK mengandung aturan
> yang menyembunyikan error (`-ignorewarnings` dilarang).

```proguard
# =====================================================================
# MusicToday — R8/ProGuard rules (DRAF, P2, 2026-12-21)
# Berlaku untuk: AGP 8.7.3 / R8 full mode, compileSdk 35, minSdk 24.
# Dipakai bersama proguard-android-optimize.txt (sudah dirujuk di
# app/build.gradle.kts) + consumer rules dari AAR (Room, WorkManager,
# Media3, OkHttp, Coil, JNA, Compose).
# Prinsip: -keep hanya untuk yang diakses lewat JNI/refleksi/framework.
# Jangan tambah -keep class ** { *; } global — itu membatalkan R8.
# =====================================================================

# ---------------------------------------------------------------------
# 5.0  Atribut yang wajib dipertahankan R8 untuk seluruh proyek.
#      Tanpa ini, anotasi (@Entity/@Dao/@Query/dll.), nama parameter
#      (dipakai Room/KSP), dan info baris untuk stack trace hilang.
# ---------------------------------------------------------------------
-keepattributes *Annotation*, Signature, Exceptions, InnerClasses,
    EnclosingMethod, SourceFile, LineNumberTable
# Nama parameter konstruktor dipakai Room untuk memetakan kolom -> field.
-keepattributes MethodParameters
# Kotlin: metadata + suspend. Tanpa ini, DAO suspend dan data class
# hasil KSP bisa rusak (lihat R16).
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keep class kotlin.Metadata { *; }

# ---------------------------------------------------------------------
# 5.1  UniFFI / JNA — PALING KRITIS (R1-R5).
#      Binding hasil generate (3.451 baris) memuat lib "musictoday_core"
#      lewat JNA: Native.load() membuat proxy dinamis dari interface
#      UniffiLib, dan Structure/Callback diakses JNA lewat refleksi atas
#      nama field + method. Rename apa pun di sini = crash di start.
# ---------------------------------------------------------------------
# Seluruh package binding: interface Lib, Structure, Callback,
# data class, FfiConverter, BridgeException, MusicToday.
-keep class uniffi.musictoday_core.** { *; }
-keep interface uniffi.musictoday_core.** { *; }
# JNA sendiri: proxy Library + Structure + Callback + Native.
-keep class com.sun.jna.** { *; }
-keep interface com.sun.jna.** { *; }
# Struktur JNA wajib mempertahankan field + konstruktor + ByValue/ByReference.
-keep class * extends com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Callback { *; }
# Jangan obfuscate nama method FFI: JNA mencocokkan nama method Java
# dengan simbol extern-C di libmusictoday_core.so.
-keepclassmembers class * implements com.sun.jna.Library {
    <methods>;
}
# Class.forName("java.lang.ref.Cleaner") di UniffiCleaner — class JDK,
# tidak perlu -keep, dicatat di sini supaya tidak ada yang menambah
# aturan sia-sia untuknya.
# .so TIDAK disentuh R8: pastikan jniLibs tetap ikut APK (sudah diatur
# lewat jniLibs.srcDirs di build.gradle.kts). Jangan tambah aturan
# packaging di sini.

# ---------------------------------------------------------------------
# 5.2  Room (R6-R7). Sebagian sudah ditutup consumer rules room-runtime
#      2.6.1; aturan ini sabuk pengaman sisi aplikasi.
# ---------------------------------------------------------------------
# Database + semua entitas + semua DAO: pertahankan nama class, field,
# konstruktor, dan method — Room/KSP memetakannya ke skema SQLite.
-keep class com.musictoday.data.local.MusicDatabase { *; }
-keep class com.musictoday.data.local.*Entity { *; }
-keep interface com.musictoday.data.local.*Dao { *; }
# Implementasi hasil generate KSP (MusicDatabase_Impl, SongDao_Impl, ...):
# dibuat dan diakses Room lewat refleksi; jangan di-strip/di-rename.
-keep class com.musictoday.data.local.**_Impl { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
# @Query memakai string SQL literal — tidak ada risiko rename di sana,
# tapi nama kolom berasal dari nama field entitas: sudah ditutup oleh
# -keep *Entity di atas. Jangan tambah -keep untuk kolom secara terpisah.

# ---------------------------------------------------------------------
# 5.3  WorkManager (R8-R10). PALING BERISIKO GAGAL DIAM-DIAM.
#      DownloadWorker dibuat WorkManager lewat nama class (refleksi) dan
#      lewat Factory kustom; work yang sudah di-enqueue tersimpan dengan
#      nama class di DB internal WorkManager.
# ---------------------------------------------------------------------
# Worker + Factory + Application Provider: nama class TIDAK BOLEH berubah
# (obfuscation rename = work antrean lama tidak bisa di-restore, R10).
-keep class com.musictoday.player.DownloadWorker { *; }
-keep class com.musictoday.player.DownloadWorker$Factory { *; }
-keep class com.musictoday.MusicTodayApp { *; }
# WorkManager memanggil konstruktor (Context, WorkerParameters) lewat
# refleksi; konstruktor DownloadWorker yang sebenarnya punya parameter
# tambahan (db, urlProvider, httpClient) dan hanya dipanggil Factory —
# keduanya harus dipertahankan.
-keepclassmembers class com.musictoday.player.DownloadWorker {
    <init>(...);
    <methods>;
}
# Semua Worker dan WorkerFactory di proyek (antisipasi worker baru):
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class * extends androidx.work.WorkerFactory { *; }
# Configuration.Provider di Application (tempat Factory didaftarkan).
-keep class * implements androidx.work.Configuration$Provider { *; }
# WorkManager + androidx.startup (initializer default WorkManager):
-keep class androidx.work.** { *; }
-keep class androidx.startup.** { *; }

# ---------------------------------------------------------------------
# 5.4  Media3 / ExoPlayer (R11-R12).
# ---------------------------------------------------------------------
# Service + MediaSession + Callback: dipanggil framework (binder) dan
# wajib ditemukan lewat manifest; nama class tidak boleh berubah.
-keep class com.musictoday.player.PlaybackService { *; }
-keep class com.musictoday.player.PlaybackService$* { *; }
# MediaSession.Callback kustom (onPlay/onPause/onStop/...) dipanggil
# framework lewat interface — pertahankan implementasinya.
-keep class * implements androidx.media3.session.MediaSession$Callback { *; }
# ExoPlayer default factories (dipakai Builder secara internal):
-keep class androidx.media3.exoplayer.** { *; }
-keep class androidx.media3.common.** { *; }
-keep class androidx.media3.session.** { *; }
-keep class androidx.media3.datasource.** { *; }
-keep class androidx.media3.extractor.** { *; }
# NOTE: blok Media3 di atas sengaja lebar (package-level) karena
# ExoPlayer memakai ServiceLoader/refleksi internal untuk renderers dan
# extractors. Bila APK masih di atas target setelah split ABI, persempit
# blok ini berdasarkan usage.txt — jangan persempit sebelum ada bukti.

# ---------------------------------------------------------------------
# 5.5  OkHttp / Okio (R13) — unduhan DownloadWorker.
# ---------------------------------------------------------------------
# Sebagian besar ditutup consumer rules OkHttp 4.12.0; sisanya:
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-dontwarn okhttp3.internal.**
-dontwarn okio.**

# ---------------------------------------------------------------------
# 5.6  Coil 3 (R14) — cover art lewat AsyncImage.
# ---------------------------------------------------------------------
-keep class coil3.** { *; }
# Decoder/fetcher bawaan Coil di-load lewat ServiceLoader:
-keep class * implements coil3.decode.Decoder { *; }
-keep class * implements coil3.fetch.Fetcher { *; }

# ---------------------------------------------------------------------
# 5.7  Compose / Navigation / ViewModel (R15).
#      Risiko rendah: argumen nav hanya String; tidak ada Parcelable.
# ---------------------------------------------------------------------
# Factory ViewModel manual (isAssignableFrom + create(modelClass)):
-keep class com.musictoday.ui.**.*ViewModel { *; }
-keep class com.musictoday.ui.**.*ViewModel$* { *; }
# Navigation Compose: rute + argumen StringType tidak butuh -keep khusus.
# Compose runtime/compiler: ditutup consumer rules Compose BOM 2024.12.00.
# Jangan tambah -keep untuk @Composable — tidak diperlukan.

# ---------------------------------------------------------------------
# 5.8  Kotlin / coroutines (R16) + umum.
# ---------------------------------------------------------------------
-keep class kotlin.coroutines.** { *; }
-keep class kotlinx.coroutines.** { *; }
# Enum: nama konstanta dipakai bila enum pernah diserialisasi ke string.
# Proyek ini TIDAK menyimpan enum ke DB (DownloadStatus adalah object
# String) dan TIDAK mengirim enum lewat Intent/Bundle — tapi pertahankan
# pola ini untuk enum yang akan datang (RepeatMode, SearchFilter):
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
# Class yang dirujuk dari AndroidManifest (Application, Activity, Service)
# sudah otomatis di-keep oleh R8 lewat manifest — aturan ini hanya
# penegas agar tidak ada yang menghapusnya saat "membersihkan" file ini:
-keep class com.musictoday.MainActivity { *; }
-keep class com.musictoday.MusicTodayApp { *; }

# ---------------------------------------------------------------------
# 5.9  Shrink resource.
#      Diaktifkan lewat isShrinkResources = true di build.gradle.kts
#      (BUKAN lewat file ini). Aturan di sini hanya pengecualian.
# ---------------------------------------------------------------------
# Ikon launcher + tema dirujuk dari manifest — R8 mempertahankannya
# otomatis, tapi kunci eksplisit supaya tidak ada yang terhapus bila
# suatu hari dirujuk lewat string:
-keep class **.R$* { *; }
# Bila nanti ada resource yang di-load lewat getIdentifier() / nama
# string, daftarkan di res/raw/keep.xml — JANGAN tambah -keepresource
# di sini tanpa bukti kebutuhan (file res/ proyek ini nyaris kosong:
# hanya app_name + tema + mipmap launcher).

# ---------------------------------------------------------------------
# 5.10 Yang SENGAJA TIDAK ada di file ini (dan alasannya).
# ---------------------------------------------------------------------
# - TIDAK ADA aturan kotlinx.serialization / Gson / Moshi: tidak ada
#   dependensinya; JSON di-parse di Rust. Bila suatu hari dependensi
#   itu ditambah, tambahkan -keep untuk @Serializable class + serializer.
# - TIDAK ADA aturan Parcelize/Parcelable: tidak ada Parcelable di kode.
# - TIDAK ADA aturan Hilt/DI: tidak ada DI framework; wiring manual di
#   MusicTodayApp + PlaybackService.audioSourceFactory.
# - TIDAK ADA -dontwarn global / -ignorewarnings: error R8 harus
#   terlihat dan diperbaiki, bukan disembunyikan.
# - TIDAK ADA -keep class ** { *; }: membatalkan manfaat R8.
```

**Perubahan `app/build.gradle.kts` yang menyertai draf ini (nanti, bukan sekarang):**

```kotlin
buildTypes {
    release {
        isMinifyEnabled = true          // was: false
        isShrinkResources = true        // baru; hanya berpengaruh bila minifyEnabled=true
        proguardFiles(
            getDefaultProguardFile("proguard-android-optimize.txt"),
            "proguard-rules.pro"
        )
    }
}
```

**Yang tidak berubah:** `debug` tetap tanpa minify (supaya stack trace tes
tetap terbaca); tidak ada perubahan dependensi; tidak ada perubahan manifest.

---

## 6. Estimasi dampak ukuran — jujur tentang batas R8

> Angka-angka di bawah ini adalah **perkiraan kualitatif, bukan hasil ukur**.
> Tidak ada APK yang pernah di-build di repo ini (Gradle blokir), jadi tidak
> ada baseline ukuran dex/resource yang bisa dikutip. Jangan jadikan angka
> di sini sebagai janji. Pengukuran pertama yang sah adalah APK Analyzer
> setelah build release pertama berhasil (§8.1).

| Komponen | Efek R8 | Keterangan |
|---|---|---|
| Dex Kotlin/Java aplikasi | Mengecil (sedang) | 40 file `main`, ~18 rb baris; Compose + Navigation + ViewModel ikut ter-shrink |
| Dex library (Media3, Room, OkHttp, JNA, Coil, Compose runtime) | Mengecil (paling besar) | Library besar; sebagian class tidak terpakai akan terbuang. JNA cukup besar dan banyak dipakai binding — hemat di sini terbatas karena `-keep com.sun.jna.**` |
| Resource (`shrinkResources`) | **Kecil sekali** | `res/` hanya berisi `app_name`, tema, dan ikon launcher — nyaris tidak ada resource tak terpakai |
| `.so` native Rust | **Nol** | R8 tidak menyentuh native. Ini komponen terbesar APK |
| **Total APK** | **Mengecil, tapi TIDAK bisa ≤ 5 MB sendirian** | Lihat §6.3 |

### 6.1 Perkiraan kasar (untuk perencanaan, bukan target)

- Dex + resource sebelum R8 pada proyek seukuran ini (Compose + Media3 +
  Room + OkHttp + JNA + Coil) umumnya 8–15 MB dalam APK universal; R8
  biasanya memangkas 30–50% dari dex. Sekali lagi: **ini analogi, bukan
  pengukuran proyek ini**.
- Setelah R8, yang tersisa dan mendominasi APK adalah `.so` Rust.

### 6.2 `mapping.txt` / artefak build yang wajib disimpan per rilis

- `app/build/outputs/mapping/release/mapping.txt` — simpan bersama APK
  (untuk deobfuscation crash). Tanpa ini, crash release tidak bisa dibaca.
- `app/build/outputs/mapping/release/usage.txt` — class yang dibuang R8
  (untuk audit: pastikan tidak ada class proyek yang terbuang diam-diam).
- `app/build/outputs/mapping/release/seeds.txt` — class yang di-keep.
- `app/build/outputs/mapping/release/configuration.txt` — konfigurasi
  efektif (aturan default + AAR + file ini) — untuk debugging aturan.

### 6.3 Temuan ukuran yang menentukan: ABI split, bukan R8

- `libmusictoday_core.so`: arm64-v8a **5,76 MB**, armeabi-v7a **4,00 MB**,
  total **9,4 MB** di `core/jniLibs/`.
- APK universal (kedua ABI) membawa 9,4 MB `.so` saja — sudah **di atas
  target 5 MB sebelum dex/resource dihitung**. APK arm64-only membawa
  5,76 MB `.so` — **juga masih di atas 5 MB** sebelum komponen lain.
- Kesimpulan:
  1. **Target APK ≤ 5 MB tidak tercapai dengan R8 saja**, dalam konfigurasi
     apa pun. Bahkan arm64-only + R8 penuh kemungkinan masih > 5 MB
     (5,76 MB `.so` + dex ter-shrink + resource + manifest).
  2. Untuk memenuhi ≤ 5 MB perlu **salah satu**: (a) mengecilkan `.so` Rust
     (strip simbol, `opt-level`/`lto`/`codegen-units`, hapus komponen tak
     terpakai — ranah Rust core, di luar tugas ini), atau (b) merevisi
     target (mis. ≤ 5 MB **per ABI tanpa `.so`**, atau target baru yang
     realistis, mis. ≤ 10 MB arm64-only), atau (c) distribusi per-ABI
     (App Bundle / split APK) sehingga angka "5 MB" diukur per APK ABI.
  3. **Keputusan ini milik Malik/koordinator, bukan P2.** Draf ini mencatat
     fakta ukurannya; jangan aktifkan R8 dengan dalih "demi 5 MB" karena
     itu tidak akan tercapai lewat R8.
  4. Urutan pengecilan yang benar menurut risiko: **(1) ABI split / App
     Bundle dulu** (mekanis, risiko rendah, efek besar), **(2) strip `.so`
     Rust** (efek besar, perlu verifikasi Rust), **(3) R8 terakhir**
     (efek sedang, risiko tertinggi). Jangan dibalik.

---

## 7. Rekomendasi bertahap — keputusan P2

### Rekomendasi: R8 DITUNDA untuk v1.0.0; diaktifkan di rilis berikutnya setelah baseline terukur

| Tahap | Kapan | Aksi | Kriteria lolos |
|---|---|---|---|
| **Tahap 0 — Baseline (v1.0.0)** | Sekarang, begitu Gradle pulih | Rilis v1.0.0 dengan `isMinifyEnabled = false` (konfigurasi saat ini, **tanpa perubahan**). Build APK release pertama, ukur dengan APK Analyzer, catat ukuran per komponen (dex / res / `.so` per ABI). Jalankan smoke test §8 pada APK **tanpa R8** ini | APK ter-build; semua skenario §8 lolos pada build tanpa R8; ukuran baseline tercatat |
| **Tahap 1 — R8 di branch terpisah** | Setelah Tahap 0 lolos | Buat branch `perf/r8`, tempel draf §5 + ubah `build.gradle.kts` (§5, bawah). Build release. Bandingkan ukuran vs baseline. Jalankan **seluruh** rencana pengujian §8 pada APK R8 | Build sukses tanpa `-dontwarn` tambahan; tidak ada class proyek di `usage.txt` yang seharusnya hidup; ukuran mengecil terukur |
| **Tahap 2 — Uji soak** | Setelah Tahap 1 lolos | Pakai APK R8 sebagai daily driver minimal 2–3 hari (atau uji internal): unduhan dijadwalkan, matikan HP, nyalakan lagi, pastikan work lama tetap jalan (R10); putar lagu, background, notification | Tidak ada crash / unduhan hilang / cover hilang / sesi putus |
| **Tahap 3 — Rilis** | Setelah Tahap 2 lolos | Gabungkan ke branch utama untuk **v1.0.1 atau v1.1** (bukan v1.0.0). Simpan `mapping.txt` + `usage.txt` + `seeds.txt` + `configuration.txt` bersama APK | Semua §8 lolos pada APK final; `mapping.txt` tersimpan |

### Alasan menunda (ringkas)

1. **Tidak bisa diverifikasi sekarang.** Gradle blokir total; draf ini belum
   pernah dikompilasi R8. Mengaktifkan R8 untuk v1.0.0 berarti merilis
   konfigurasi yang belum pernah diuji satu kali pun.
2. **Baseline belum ada.** Build APK pertama pun belum terverifikasi. Bila
   v1.0.0 langsung memakai R8 dan ada crash, tidak bisa dibedakan apakah
   penyebabnya R8 atau bug aplikasi — waktu debugging berlipat.
3. **Risiko gagal-diam-diam.** Kegagalan R8 terburuk di proyek ini bukan crash
   di start (mudah ketahuan), melainkan unduhan yang hilang setelah update
   (R10), cover yang tidak muncul (R14), atau sesi yang putus — semua baru
   ketahuan pemakai, bukan tes.
4. **Manfaat R8 untuk v1.0.0 kecil.** Resource nyaris tidak ada yang bisa
   di-shrink (§2); manfaat utama hanya dex — sementara `.so` (komponen
   terbesar) tidak tersentuh R8 sama sekali.
5. **Pengecualian — kapan menunda dibatalkan:** bila APK baseline ternyata
   sangat besar (mis. > 20 MB) **dan** Malik memutuskan ukuran adalah
   blocker rilis v1.0.0, maka jalankan Tahap 1–2 dipercepat **sebelum**
   v1.0.0, dengan syarat seluruh §8 lolos dan ada waktu soak. Keputusan
   itu harus eksplisit dari Malik/koordinator, bukan default.

### Yang TIDAK direkomendasikan

- Mengaktifkan `isMinifyEnabled = true` **tanpa** `shrinkResources` — setengah
  jalan, manfaat kecil, risiko sama.
- Mengaktifkan R8 **dan** ABI split **dan** strip `.so` sekaligus dalam satu
  rilis — bila rusak, tidak ketahuan penyebabnya. Satu perubahan besar per
  rilis, sesuai urutan §6.3.
- Menambah `-dontwarn` / `-ignorewarnings` untuk "membuat build hijau" —
  itu menyembunyikan error yang akan muncul sebagai crash di pemakai.
- Mengaktifkan R8 pada `debug` — memperlambat iterasi dan mengaburkan
  stack trace tes (353 `@Test` Kotlin, 0 dieksekusi — tes harus jalan
  dulu tanpa R8).

---

## 8. Rencana pengujian pasca-penerapan R8

Pengujian dilakukan **pada APK release yang di-build dengan R8** (bukan
debug), di HP fisik/VM, dan **dibandingkan dengan APK baseline tanpa R8**
(Tahap 0). Setiap item: lolos / gagal + bukti (logcat / tangkapan layar /
ukuran). Satu saja item kritis gagal → R8 tidak naik ke rilis.

### 8.1 Verifikasi build & ukuran (sebelum instal)

- [ ] `./gradlew assembleRelease` sukses tanpa warning R8 baru
      (tanpa `-dontwarn` tambahan).
- [ ] `mapping.txt`, `usage.txt`, `seeds.txt`, `configuration.txt` ada di
      `app/build/outputs/mapping/release/`.
- [ ] Audit `usage.txt`: tidak ada class `com.musictoday.**` /
      `uniffi.musictoday_core.**` yang terbuang.
- [ ] Audit `seeds.txt`: `DownloadWorker`, `DownloadWorker$Factory`,
      `MusicTodayApp`, `MusicDatabase`, semua `*Entity`, semua `*Dao`,
      `PlaybackService`, `UniffiLib`, `IntegrityCheckingUniffiLib`,
      `RustBuffer`, semua `FfiConverterType*` tercatat sebagai kept.
- [ ] APK Analyzer: catat ukuran total + per komponen (dex, res, `.so`
      per ABI, `resources.arsc`). Bandingkan dengan baseline Tahap 0;
      catat selisihnya (angka, bukan "lebih kecil").
- [ ] Verifikasi `.so` tetap ada untuk ABI yang ditargetkan
      (`lib/arm64-v8a/libmusictoday_core.so` ada; tidak corrupt).
- [ ] Deobfuscation check: ambil satu stack trace release (sengaja dari
      build uji bila perlu), pastikan `mapping.txt` bisa memetakan nama
      kembali ke nama asli.

### 8.2 Smoke test fungsional — urutan sesuai risiko (§4)

Jalankan berurutan; berhenti di kegagalan pertama untuk diagnosis.

**A. Start & Rust core (R1–R5) — kritis**
- [ ] Aplikasi launch tanpa crash (cold start).
- [ ] Home tampil (panggilan `home()` Rust berhasil — data tampil, bukan
      layar kosong).
- [ ] Search berhasil (panggilan `search()` + `charts()`/`explore()`).
- [ ] Buka detail artis, album, playlist, mood (panggilan `artist()` /
      `album()` / `playlist()` / `moods()` / `mood()`).
- [ ] Lirik tampil (panggilan `lyrics()`).
- [ ] Matikan internet → banner/keadaan fallback muncul sebagaimana
      mestinya (bukan crash); nyalakan lagi → pulih.
- [ ] Skenario fallback cache: bila `newWithCache` gagal, aplikasi tetap
      jalan dengan `MusicToday()` tanpa cache + `Log.w` (R18).

**B. Playback & Media3 (R11–R12) — kritis**
- [ ] Putar lagu: suara keluar, durasi/progress berjalan, format Opus
      (stream) dan MP3 (file hasil resolve) sama-sama bisa diputar.
- [ ] Pause / resume / next / previous / shuffle / repeat dari UI.
- [ ] Notification media muncul; kontrol play/pause/next dari notification
      berfungsi; kontrol dari headset/Bluetooth berfungsi bila tersedia.
- [ ] Background: keluar aplikasi (Home), lagu tetap jalan; kembali,
      MiniPlayer sinkron dengan yang sedang diputar.
- [ ] Matikan layar / biarkan 5 menit: tidak putus (foreground service hidup).
- [ ] Proses dimatikan sistem (swipe dari recent) lalu dibuka lagi:
      state player pulih sebagaimana mestinya.

**C. Room / Library (R6–R7) — kritis**
- [ ] Tambah favorit → tutup aplikasi → buka lagi → favorit masih ada.
- [ ] Riwayat putar tercatat dan tampil berurutan.
- [ ] Buat playlist, tambah lagu, buka lagi — isi benar.
- [ ] Antrean (queue) tersimpan dan tampil.
- [ ] **Upgrade DB:** instal APK R8 di atas APK baseline (data lama ada)
      → aplikasi tidak crash; data library lama tetap terbaca
      (`fallbackToDestructiveMigration`, v2 — perilaku destruktif harus
      sama seperti baseline, bukan crash baru).

**D. Download & WorkManager (R8–R10) — kritis, termasuk uji tunda**
- [ ] Unduh satu lagu sampai selesai → badge "terunduh" muncul; file ada
      di `filesDir/downloads/<id>.<ext>` dengan ekstensi benar (`.opus`
      vs `.mp3`, N5); putar dari file lokal berhasil (offline).
- [ ] Unduh beberapa lagu berurutan; tidak ada duplikat
      (`enqueueUniqueWork` KEEP).
- [ ] Batalkan / gagalkan unduhan (matikan internet di tengah jalan) →
      file parsial dibersihkan, status FAILED tercatat, tidak ada file
      setengah yang dianggap selesai.
- [ ] **Restart HP** dengan unduhan yang masih antre/berjalan → setelah
      boot, work dipulihkan WorkManager dan unduhan lanjut/selesai
      (ini menguji R10: nama class tidak berubah).
- [ ] **Update dari baseline:** enqueue unduhan di APK baseline, lalu
      update ke APK R8 **tanpa menghapus data** → work antrean lama tetap
      dieksekusi (bukan hilang diam-diam).

**E. Gambar & UI (R14, R17)**
- [ ] Semua layar menampilkan cover (Home, Search, Library, Album,
      Artist, Playlist, Player) — tidak ada kotak kosong.
- [ ] Semua rute navigasi bisa dibuka (Home → Search → Library → Artist
      → Album → Playlist → Player → Lyrics) tanpa `Resources$NotFoundException`.
- [ ] Rotasi layar di tiap layar utama: tidak crash, state tidak hilang
      secara aneh.

**F. Soak (Tahap 2)**
- [ ] Pakai APK R8 2–3 hari sebagai pemutar utama: putar, unduh, favorit,
      playlist — catat crash / anomali apa pun (logcat bila ada).

### 8.3 Kriteria naik rilis (semua harus terpenuhi)

1. §8.1 semua tercentang; tidak ada class proyek di `usage.txt`.
2. §8.2 A–E semua lolos pada APK R8 **dan** hasilnya sama dengan baseline.
3. §8.2 D (restart + update) lolos — ini satu-satunya pengujian yang
   menangkap R10.
4. Ukuran mengecil terukur vs baseline (angka tercatat, bukan perkiraan).
5. `mapping.txt` + artefak §6.2 tersimpan bersama APK final.
6. Bila satu item gagal: diagnosis dulu apakah penyebabnya aturan R8
   (tambah `-keep` spesifik, ulangi §8) atau bug aplikasi (perbaiki di
   branch aplikasi, bukan dengan melonggarkan aturan R8 secara global).

---

## 9. Batasan & hal yang belum terverifikasi

- **Draf ini belum pernah diuji.** Gradle blokir total saat penulisan;
  tidak ada `assembleRelease`, tidak ada APK, tidak ada `mapping.txt` /
  `usage.txt` untuk memvalidasi aturan. Semua klaim "ditutup consumer
  rules" adalah berdasarkan dokumentasi umum library (Room 2.6.1,
  WorkManager 2.10.0, Media3 1.5.0, OkHttp 4.12.0, Coil 3.0.4, JNA 5.16.0),
  bukan hasil baca `configuration.txt` proyek ini.
- **Ukuran (§6) adalah perkiraan kualitatif.** Satu-satunya angka ukur
  adalah ukuran `.so` (5,76 MB + 4,00 MB) dan hitungan file/baris kode.
- **Blok Media3 §5.4 sengaja lebar** (package-level `-keep`). Ini keputusan
  sadar demi keamanan rilis pertama R8; penyempitan menunggu `usage.txt`.
- **Tidak ada pengujian performa di sini** (cold start, RAM, baterai) —
  itu ranah worker performa lain; R8 umumnya memperbaiki cold start
  sedikit (dex lebih kecil), tapi tidak diukur di sini.
- **Bila binding UniFFI di-regenerate** (versi `uniffi` berubah), periksa
  ulang §5.1: nama package, nama interface `UniffiLib`, dan daftar
  `Structure`/`Callback` bisa berubah. Aturan `-keep
  uniffi.musictoday_core.**` menutup sebagian besar perubahan itu, tapi
  verifikasi §8.2 A tetap wajib diulang.
- **Bila dependensi baru ditambah** (khususnya `kotlinx.serialization`,
  Gson/Moshi, Hilt, Parcelize, atau worker baru), draf §5 harus
  diperbarui **sebelum** R8 diaktifkan untuk versi itu — lihat §5.10.

---

## 10. File yang disentuh & yang tidak

- **Ditulis (satu-satunya):** `docs/analysis/PERF-R8-CONFIG.md` (file ini).
- **Dibaca, tidak diubah:** `app/build.gradle.kts`, `app/proguard-rules.pro`,
  root `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`,
  `AndroidManifest.xml`, seluruh `app/src/main/**/*.kt` yang relevan,
  `core/jniLibs/` (hanya `ls`/`du`).
- **Tidak dijalankan:** Gradle/gradlew dalam bentuk apa pun; tidak ada
  build, tidak ada commit, tidak ada secret/password/keystore yang ditulis.
- **Tidak disentuh:** `~/workspace/ai-animation-factory` (sesuai instruksi).

---

## 11. Ringkasan untuk koordinator

- Draf R8/ProGuard lengkap ada di §5 — siap tempel, tapi **jangan
  diterapkan untuk v1.0.0**; jalankan Tahap 0 → 1 → 2 → 3 (§7).
- Tiga titik kritis yang dilindungi draf: **UniFFI/JNA** (crash di start),
  **Room** (data library rusak), **WorkManager** (unduhan hilang
  diam-diam, termasuk setelah update/restart).
- **R8 tidak bisa memenuhi target APK ≤ 5 MB**: `.so` Rust saja 9,4 MB
  (arm64 5,76 MB + armeabi 4,00 MB). Target 5 MB butuh keputusan terpisah
  soal ABI split / strip `.so` / revisi target — bukan lewat R8.
- Blocker verifikasi: Gradle masih blokir; draf ini belum bisa diuji
  sampai build release pertama berhasil.
