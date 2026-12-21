# =====================================================================
# MusicToday — R8/ProGuard rules (DRAF, 2026-12-21, worker R8 pass optimasi)
# =====================================================================
# PERINGATAN — BACA SEBELUM MENGAKTIFKAN:
# 1. File ini adalah DRAF yang BELUM PERNAH DIUJI. Gradle rusak di VM ini
#    (socket Java->Java loopback rusak; daemon tidak bisa dipakai), jadi
#    TIDAK ADA SATU PUN build release dengan R8 yang pernah dijalankan
#    di repo ini. Aturan di bawah ini BELUM PERNAH divalidasi oleh log CI.
# 2. Keep rule yang salah = runtime rusak. Risiko paling fatal di proyek
#    ini: UniFFI/JNA (crash di start), Room (data library rusak), dan
#    WorkManager (unduhan hilang DIAM-DIAM, termasuk setelah update /
#    restart HP — lihat docs/analysis/PERF-R8-CONFIG.md §4, R1-R10).
# 3. JANGAN aktifkan R8 hanya dengan mengganti file ini. Aktivasi adalah
#    keputusan build/QA dan wajib mengikuti urutan:
#      a. Gradle pulih -> build release PERTAMA TANPA R8 (baseline),
#         ukur dex + jalankan smoke test docs/analysis/PERF-R8-CONFIG.md §8.
#      b. Branch terpisah: isMinifyEnabled = true + isShrinkResources = true
#         di app/build.gradle.kts (blok release), file ini sudah dirujuk
#         di sana (proguard-android-optimize.txt + proguard-rules.pro).
#      c. Build release R8 -> baca log CI + mapping.txt / usage.txt /
#         seeds.txt / configuration.txt di app/build/outputs/mapping/release/.
#         Audit usage.txt: TIDAK BOLEH ada class com.musictoday.** atau
#         uniffi.musictoday_core.** yang terbuang.
#      d. Jalankan SELURUH smoke test §8.2 (A-F) pada APK R8, termasuk uji
#         restart HP + update dari baseline (R10). Satu item kritis gagal
#         -> R8 tidak naik rilis.
#      e. Simpan mapping.txt bersama APK (tanpa itu crash release tidak
#         bisa di-deobfuscate).
# 4. Rekomendasi P2 (PERF-R8-CONFIG.md §7): R8 DITUNDA untuk v1.0.0,
#    diaktifkan di rilis berikutnya setelah baseline terukur. Jangan
#    aktifkan untuk v1.0.0 tanpa keputusan eksplisit koordinator/Malik.
# 5. R8 TIDAK BISA memenuhi target APK <= 5 MB sendirian: R8 hanya
#    mengecilkan dex + resource, TIDAK menyentuh .so native (komponen
#    terbesar). Target 5 MB dipenuhi lewat strip .so + split per ABI
#    (keputusan N6 Malik 2026-12-21) — lihat docs/analysis/R8-STRIP-MEASURE.md.
# 6. Berlaku untuk: AGP 8.7.3 / R8 full mode, compileSdk 35, minSdk 24.
#    Dipakai bersama proguard-android-optimize.txt (sudah dirujuk di
#    app/build.gradle.kts) + consumer rules dari AAR (Room, WorkManager,
#    Media3, OkHttp, Coil, JNA, Compose).
#    Prinsip: -keep hanya untuk yang diakses lewat JNI/refleksi/framework.
#    Jangan tambah -keep class ** { *; } global — itu membatalkan R8.
#    TIDAK ADA -dontwarn global / -ignorewarnings di file ini: error R8
#    harus terlihat dan diperbaiki, bukan disembunyikan.
# 7. Bila binding UniFFI di-regenerate (versi `uniffi` berubah), periksa
#    ulang §5.1: nama package, interface UniffiLib, dan daftar
#    Structure/Callback bisa berubah.
#    Bila dependensi baru ditambah (khususnya kotlinx.serialization,
#    Gson/Moshi, Hilt, Parcelize, atau worker baru), perbarui file ini
#    SEBELUM R8 diaktifkan untuk versi itu — lihat §5.10.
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
