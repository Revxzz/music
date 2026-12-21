# MusicToday — R8/ProGuard rules (DIVALIDASI vs kode, 2026-12-21/22, worker R8)
# =====================================================================
# STATUS 2026-12-22 (worker R8, tim "optimasi gila"):
# - Keep rules di bawah ini DIVERIFIKASI terhadap kode sumber nyata
#   (bukan sekadar draf): nama package/class/interface dicocokkan dengan
#   file .kt — lihat docs/analysis/R8-VALIDATION.md untuk bukti per aturan
#   dan daftar risiko yang TIDAK bisa dibuktikan tanpa perangkat.
# - R8 DIAKTIFKAN untuk build type DEBUG (isMinifyEnabled + shrinkResources
#   di app/build.gradle.kts) supaya efeknya terukur lewat CI
#   (:app:assembleDebug). RELEASE tetap isMinifyEnabled = false sampai
#   keystore K1-K6 diputuskan Malik dan smoke test §8 lolos di perangkat.
# - PERINGATAN TETAP BERLAKU: file ini BELUM PERNAH diuji oleh build R8
#   yang sukses. Gradle rusak di VM ini, jadi validasi kompilasi R8 HANYA
#   lewat GitHub Actions (CI run pertama setelah commit ini). Keep rule
#   yang salah = runtime rusak. Risiko paling fatal: UniFFI/JNA (crash di
#   start), Room (data library rusak), dan WorkManager (unduhan hilang
#   DIAM-DIAM, termasuk setelah update / restart HP — lihat
#   docs/analysis/PERF-R8-CONFIG.md §4, R1-R10).
# - SEBELUM APK R8 (debug sekalipun) dianggap layak: baca log CI +
#   mapping.txt / usage.txt / seeds.txt / configuration.txt di
#   app/build/outputs/mapping/debug/. Audit usage.txt: TIDAK BOLEH ada
#   class com.musictoday.** atau uniffi.musictoday_core.** yang terbuang.
#   Lalu jalankan SELURUH smoke test PERF-R8-CONFIG.md §8.2 (A-F) pada
#   APK R8, termasuk uji restart HP + update dari baseline (R10).
#   Satu item kritis gagal -> R8 tidak naik rilis.
# - Simpan mapping.txt bersama APK (tanpa itu crash release/debug tidak
#   bisa di-deobfuscate). Workflow CI saat ini TIDAK meng-upload mapping —
#   koordinator perlu menambahkannya (lihat R8-VALIDATION.md §4).
# - R8 TIDAK BISA memenuhi target APK <= 5 MB sendirian: R8 hanya
#   mengecilkan dex + resource, TIDAK menyentuh .so native (komponen
#   terbesar). Target 5 MB dipenuhi lewat strip .so + split per ABI
#   (keputusan N6 Malik 2026-12-21) — lihat docs/analysis/R8-STRIP-MEASURE.md.
# - Berlaku untuk: AGP 8.7.3 / R8 full mode, compileSdk 35, minSdk 24.
#   Dipakai bersama proguard-android-optimize.txt (dirujuk di
#   app/build.gradle.kts untuk debug DAN release) + consumer rules dari
#   AAR (Room, WorkManager, Media3, OkHttp, Coil, JNA, Compose).
#   Prinsip: -keep hanya untuk yang diakses lewat JNI/refleksi/framework.
#   Jangan tambah -keep class ** { *; } global — itu membatalkan R8.
#   TIDAK ADA -dontwarn global / -ignorewarnings di file ini: error R8
#   harus terlihat dan diperbaiki, bukan disembunyikan.
# - Bila binding UniFFI di-regenerate (versi `uniffi` berubah), periksa
#   ulang §5.1: nama package, interface UniffiLib, dan daftar
#   Structure/Callback bisa berubah.
#   Bila dependensi baru ditambah (khususnya kotlinx.serialization,
#   Gson/Moshi, Hilt, Parcelize, atau worker baru), perbarui file ini
#   SEBELUM R8 diaktifkan untuk versi itu — lihat §5.10.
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
# hasil KSP bisa rusak.
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keep class kotlin.Metadata { *; }

# ---------------------------------------------------------------------
# 5.1  UniFFI / JNA — PALING KRITIS (R1-R5).
#      Binding hasil generate (3.454 baris) memuat lib "musictoday_core"
#      lewat JNA: Native.load() membuat proxy dinamis dari interface
#      UniffiLib, dan Structure/Callback diakses JNA lewat refleksi atas
#      nama field + method. Rename apa pun di sini = crash di start.
# ---------------------------------------------------------------------
# Seluruh package binding: interface UniffiLib (+ IntegrityCheckingUniffiLib
# untuk checksum FFI), Structure (RustBuffer, ForeignBytes,
# UniffiRustCallStatus, UniffiForeignFuture*), Callback
# (UniffiRustFutureContinuationCallback, UniffiForeignFutureComplete*),
# data class hasil generate, FfiConverter, BridgeException (sealed class),
# dan object MusicToday. TERVERIFIKASI di
# app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt
# (3.454 baris; `Lib` di loadIndirect hanyalah parameter generic, BUKAN
# nama interface — interface JNA-nya adalah UniffiLib, baris 803).
-keep class uniffi.musictoday_core.** { *; }
-keep interface uniffi.musictoday_core.** { *; }
# JNA sendiri: proxy Library + Structure + Callback + Native.
-keep class com.sun.jna.** { *; }
-keep interface com.sun.jna.** { *; }
# JNA membawa kode AWT desktop (com.sun.jna.Native$AWT,
# com.sun.jna.platform.win32.*) yang merujuk java.awt.* — class yang
# TIDAK ADA di Android dan tidak pernah dipanggil di sini (tidak ada
# komponen AWT di aplikasi Android). R8 abort dengan "Missing classes
# detected" bila -dontwarn ini tidak ada (run CI 50923301151,
# :app:minifyDebugWithR8, 2026-12-22). -dontwarn ini BERTARGET
# (hanya java.awt), BUKAN -dontwarn global — error R8 lain tetap
# terlihat dan harus diperbaiki.
-dontwarn java.awt.**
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
# TERVERIFIKASI: 7 entitas *Entity + 7 DAO *Dao di
# app/src/main/java/com/musictoday/data/local/ (MusicDatabase.kt:
# entities = Song, Favorite, History, Playlist, PlaylistSong, Queue,
# Download; DAO: SongDao, FavoriteDao, HistoryDao, PlaylistDao,
# PlaylistSongDao, QueueDao, DownloadDao).
-keep class com.musictoday.data.local.MusicDatabase { *; }
-keep class com.musictoday.data.local.*Entity { *; }
-keep interface com.musictoday.data.local.*Dao { *; }
# POJO hasil @Query / @Relation (PERBAIKAN 2026-12-22 — CELAH DRAF LAMA):
# Song, Playlist, Download, PlaylistWithSongs, PlaylistSongPair adalah
# data class BIASA (bukan @Entity), jadi TIDAK cocok dengan pola *Entity
# di atas. Dipakai sebagai return type @Query (MusicDao.kt:
# getAllSongsByPlaylist() -> List<PlaylistSongPair>) dan @Relation
# (PlaylistWithSongs), serta model antar-lapisan (Song.toEntity() /
# SongEntity.toSong(), SongEntity.kt). Secara teori R8 mempertahankan
# anggotanya lewat reachability dari kode _Impl yang di-keep, tapi aturan
# eksplisit ini menutup celah bila perilaku reachability berubah —
# biaya ukuran nyaris nol (5 data class kecil).
-keep class com.musictoday.data.local.Song { *; }
-keep class com.musictoday.data.local.Playlist { *; }
-keep class com.musictoday.data.local.Download { *; }
-keep class com.musictoday.data.local.PlaylistWithSongs { *; }
-keep class com.musictoday.data.local.PlaylistSongPair { *; }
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
# WorkManager: di-keep lebar (package-level) karena work yang sudah
# di-enqueue tersimpan dengan nama class di DB internal WorkManager dan
# pemulihan work memakai refleksi atas nama itu (R10). Consumer rules
# WorkManager 2.10.0 sebenarnya sudah menutup sebagian besar; aturan ini
# sabuk pengaman sampai usage.txt membuktikan apa yang boleh dipersempit
# (lihat R8-VALIDATION.md §4).
-keep class androidx.work.** { *; }
# androidx.startup: DIHAPUS 2026-12-22 — manifest me-remove
# androidx.startup.InitializationProvider (tools:node="remove",
# AndroidManifest.xml) dan tidak ada satu pun referensi kode ke
# androidx.startup (hanya komentar di MusicTodayApp.kt:114). Keep lama
# untuk androidx.startup.** adalah dead weight yang bertentangan dengan
# manifest. Bila auto-init WorkManager dihidupkan lagi suatu hari,
# kembalikan aturan ini.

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
# Sebagian besar ditutup consumer rules OkHttp 4.12.1; sisanya:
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
# Compose runtime/compiler: ditutup consumer rules Compose BOM 2024.12.01
# (bukan 2024.12.00 — versi itu 404 di Google Maven, lihat build.gradle.kts).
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
# 5.9  kotlinx.serialization — model data.
#      STATUS: saat ini TIDAK ADA dependensi kotlinx.serialization di
#      app/build.gradle.kts (diperiksa 2026-12-21; JSON di-parse di sisi
#      Rust, Kotlin hanya menerima data class bertipe lewat buffer FFI).
#      Aturan di bawah ini adalah NO-OP hari ini — ia tidak cocok dengan
#      class apa pun — dan ditulis agar bila dependensi itu ditambah,
#      model @Serializable tidak langsung pecah saat R8 aktif. Bila
#      dependensi ditambah, LENGKAPI daftar package model di sini dan
#      uji ulang §8.2 A (home/search/lirik) pada APK R8.
# ---------------------------------------------------------------------
-keepattributes *Annotation*, Signature
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class ** {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class kotlinx.serialization.json.** { *; }
# Serializer hasil generate compiler plugin (nama class berakhiran
# $$serializer) wajib dipertahankan bersama class @Serializable-nya:
-keep class **$$serializer { *; }
-keepclassmembers class ** {
    public static **$$serializer INSTANCE;
}

# ---------------------------------------------------------------------
# 5.10 Shrink resource.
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
# 5.11 Yang SENGAJA TIDAK ada di file ini (dan alasannya).
# ---------------------------------------------------------------------
# - TIDAK ADA aturan Gson / Moshi: tidak ada dependensinya; JSON di-parse
#   di Rust. Bila suatu hari dependensi itu ditambah, tambahkan -keep
#   untuk model + TypeAdapter-nya.
# - TIDAK ADA aturan Parcelize/Parcelable: tidak ada Parcelable di kode.
# - TIDAK ADA aturan Hilt/DI: tidak ada DI framework; wiring manual di
#   MusicTodayApp + PlaybackService.audioSourceFactory.
# - TIDAK ADA -dontwarn global / -ignorewarnings: error R8 harus
#   terlihat dan diperbaiki, bukan disembunyikan.
# - TIDAK ADA -keep class ** { *; }: membatalkan manfaat R8.
# - kotlinx.serialization (§5.9): aturan ada tapi no-op — dependensinya
#   belum ada; jangan hapus bagian itu saat "membersihkan", ia pengaman
#   untuk dependensi yang akan datang.
