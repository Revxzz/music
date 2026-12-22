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
# - AUDIT B11 2026-12-22 (gelombang 50 agent, paket ukuran APK):
#   (a) §5.9 DIKOREKSI — blanket keep kotlinx.serialization.** BUKAN
#   no-op: menahan 257 class mati di APK v3 R8; sudah DIHAPUS (bukti di
#   §5.9 + docs/analysis/R8-AUDIT-B11.md). (b) §5.6 DITAMBAH keep
#   eksplisit ServiceLoader fetcher Coil-OkHttp (sabuk pengaman bila
#   coil3.** dipersempit). (c) DIHAPUS: duplikat keep MusicTodayApp
#   (§5.8) dan keep **.R$* (§5.10). (d) TIDAK DIUBAH tanpa bukti
#   usage.txt: keep lebar Media3 (5 package), WorkManager, OkHttp/Okio,
#   JNA, coroutines — semuanya kandidat penyempitan, tapi penyempitan
#   buta = risiko runtime; lihat R8-AUDIT-B11.md §3. Usulan worker
#   B1-B10 TIDAK ditemukan sebagai file di repo (mereka melapor ke
#   koordinator) — tidak ada usulan eksternal yang diterapkan di sini.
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
# AUDIT A5 2026-12-22 (dex APK v4, run #22 — BUKAN tebakan):
# tipe anotasi Room (@Database/@Entity/@Dao/@Query/dll.) TIDAK ADA di dex
# meski §5.0 memuat -keepattributes *Annotation* (sensus anotasi 8.571
# class: MusicDatabase hanya @MemberClasses+@Metadata). Dinilai AMAN dan
# TIDAK butuh rule baru: (1) tidak ada kode di dex yang bisa membacanya
# (tipenya absen dari type_ids; string "androidx.room.Database" bentuk
# Class.forName juga absen dari string table); (2) runtime Room 2.6.1
# memakai _Impl hasil KSP (SQL + nama tabel ter-bake), bukan anotasi;
# (3) satu-satunya Class.forName di sumber aplikasi adalah
# java.lang.ref.Cleaner di binding UniFFI, terjaga try/catch. Jangan
# tambah -keep untuk tipe anotasi Room tanpa bukti ada pembaca reflektif.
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
# C3 (trim ukuran Media3 audio-only, 2026-12-22): TIGA blanket keep
# Media3 DIHAPUS di sini — `-keep class androidx.media3.exoplayer.**`,
# `datasource.**`, dan `extractor.**` menahan SEMUA class paket itu di
# dex (terbukti: APK v4 = 3.276 class Media3, termasuk video renderer,
# extractor TS/AVI/WAV/FLV, AdsMediaSource, DownloadManager, dan
# CacheDataSource yang tidak pernah dipakai aplikasi — bukti di
# docs/ledger-wave/c3.md §2). Selama blanket keep itu ada, R8 TIDAK
# BISA membuang satu pun class itu walau factory sudah dipersempit
# (PlaybackService.getEngine: AudioOnlyRenderersFactory +
# ProgressiveMediaSource.Factory + ExtractorsFactory Mp3/Ogg/Mkv/Mp4),
# jadi trim T1+T2+T3 B2 bernilai NOL tanpa perubahan ini. Ini koreksi
# atas klaim B2 §6 ("tidak ada perubahan proguard-rules.pro yang
# dibutuhkan") — klaim itu salah bila blanket keep masih ada.
# Yang dipertahankan:
# - `session.**` + `common.**` di bawah: MediaSession/binder + legacy
#   compat (MediaSessionCompat dipakai kontrol sistem/Android Auto) —
#   sebagian besar reachable dari kode aplikasi; blanket di sini menahan
#   yang di-load framework lewat binder/refleksi.
# - `MediaSession.Callback` + `PlaybackService` di atas (tidak berubah).
# - Consumer rules bawaan AAR Media3 tetap berlaku untuk kebutuhan
#   refleksi internal library (mis. Class.forName extension renderer
#   yang tidak ada di classpath — ditangani gracefully oleh library).
# BUKTI YANG MASIH DIBUTUHKAN: APK hasil CI diukur ulang (dex v4 vs
# pasca-C3): MediaCodecVideoRenderer, TsExtractor, AdsMediaSource,
# DownloadManager, CacheDataSource harus ABSEN; Mp3/Ogg/Matroska/Mp4
# Extractor + Id3Decoder harus PRESENT — lalu smoke test perangkat
# (Opus webm itag 251 + MP3 320 + m4a lokal + notifikasi media).
-keep class androidx.media3.common.** { *; }
-keep class androidx.media3.session.** { *; }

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
# Network fetcher OkHttp (coil-network-okhttp 3.0.4, ditambah commit e819a4b
# untuk memperbaiki "tidak ada gambar" APK v3): ditemukan Coil LEWAT
# ServiceLoader, BUKAN lewat referensi kode — file
# META-INF/services/coil3.util.FetcherServiceLoaderTarget menunjuk ke
# coil3.network.okhttp.internal.OkHttpNetworkFetcherServiceLoaderTarget,
# yang memanggil fungsi top-level OkHttpNetworkFetcherFactory() (fasad JVM
# coil3.network.okhttp.OkHttpNetworkFetcher, @file:JvmName — BUKAN
# OkHttpNetworkFetcherKt). Terverifikasi dari sources jar Maven Central
# 3.0.4 (commonMain/coil3/network/okhttp/).
# Aturan coil3.** di atas SUDAH menahan kedua class ini, jadi dua aturan
# eksplisit ini adalah sabuk pengaman + dokumentasi: bila keep lebar
# coil3.** dipersempit suatu hari (415 class / 112 KB kode pre-R8),
# DUA aturan ini yang WAJIB dipertahankan — tanpanya cover art remote
# mati DIAM-DIAM di APK R8 (pola yang sama pernah menimpa coil-video:
# R8 membuang class yang hanya disebut dari resource + file services-nya).
# Catatan: R8 melewati rewrite ServiceLoader bila tipe service di-keep
# (ServiceLoaderRewriter.java: "service is kept"), jadi discovery tetap
# lewat runtime + file META-INF/services — file itu harus selamat sampai
# APK; audit usage.txt + dex APK R8 berikutnya WAJIB memastikan
# OkHttpNetworkFetcherServiceLoaderTarget masih ada.
-keep class coil3.network.okhttp.internal.OkHttpNetworkFetcherServiceLoaderTarget { *; }
-keep class coil3.network.okhttp.OkHttpNetworkFetcher { *; }
# coil3.PlatformContext — -dontwarn BERTARGET (bukan global).
# BUKTI: run CI #21 (50992447901, :app:minifyDebugWithR8, 2026-12-22)
# gagal dengan SATU-SATUNYA missing class:
# "R8: Missing class coil3.PlatformContext (referenced from:
#  coil3.network.ConnectivityChecker
#  coil3.network.okhttp.OkHttpNetworkFetcher$OkHttpNetworkFetcherFactory$9
#  .invoke(coil3.PlatformContext) and 1 other context)"
# (raw log baris 548; 4 sebutan di log, semuanya class yang sama —
# klaim "duplicate class coil 3.3.0" / "missing coil3 classes" jamak
# dari laporan browser lama adalah PALSU, abaikan).
# Penyebab: di Coil 3, PlatformContext adalah TYPEALIAS untuk
# android.content.Context (bukan class nyata) — classes.jar
# coil-core-android-3.0.4.aar hanya memuat
# coil3/PlatformContextKt.class, TIDAK ADA coil3/PlatformContext.class.
# Referensinya di bytecode network-fetcher (coil-network-okhttp 3.0.4)
# adalah phantom yang ditandai R8. Runtime AMAN: typealias = Context
# yang sudah ada di Android, tidak ada class yang hilang di runtime.
# Preseden pola yang sama: -dontwarn java.awt.** di §5.1 (run
# 50923301151). -dontwarn ini hanya untuk satu class ini — error R8
# lain tetap terlihat dan harus diperbaiki.
-dontwarn coil3.PlatformContext
# AUDIT A5 2026-12-22 (dex APK v4, run #22 — BUKTI, bukan tebakan):
# (a) VERIFIKASI ServiceLoader LENGKAP: file
# META-INF/services/coil3.util.FetcherServiceLoaderTarget ada di APK dan
# menunjuk ke OkHttpNetworkFetcherServiceLoaderTarget, class-nya ada di
# dex dengan factory()/priority()/type() utuh; fasad OkHttpNetworkFetcher
# (seluruh overload factory) + ConnectivityChecker (ONLINE/isOnline)
# juga ada. Pertanyaan §5.6 lama ("audit dex APK R8 berikutnya WAJIB
# memastikan target masih ada") TERJAWAB untuk v4: masih ada.
# (b) PHANTOM BERTAHAN: referensi coil3.PlatformContext TIDAK hilang dari
# dex — -dontwarn hanya membungkam error build. Pindai seluruh proto_ids:
# tepat 2 method merujuknya, keduanya di jalur muat gambar saja
# (ConnectivityCheckerKt::ConnectivityChecker dan
# OkHttpNetworkFetcherFactory$9::invoke). Bukan penyebab crash launch
# (laporan Malik 20:37 WIB); dampak runtime-nya (gambar remote tampil
# atau gagal lagi seperti v3) BELUM TERBUKTI — butuh uji di perangkat.
# Tidak ada -keep yang bisa memperbaiki phantom typealias; jangan tambah
# aturan untuknya tanpa bukti.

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
# penegas agar tidak ada yang menghapusnya saat "membersihkan" file ini.
# MusicTodayApp TIDAK ditulis dua kali: keep-nya sudah ada di §5.3
# (konteks WorkManager); duplikat di sini dihapus audit B11 2026-12-22.
-keep class com.musictoday.MainActivity { *; }

# ---------------------------------------------------------------------
# 5.9  kotlinx.serialization — model data.
#      STATUS (DIKOREKSI audit B11, 2026-12-22 — klaim lama di bawah ini
#      SALAH dan sudah diperbaiki): aturan blanket
#      `-keep class kotlinx.serialization.** { *; }` BUKAN no-op.
#      BUKTI: APK v3 (build R8) masih memuat 257 deskriptor tipe
#      kotlinx/serialization/* yang berbeda (135 di internal/, 38 di
#      descriptors/, 18 di modules/, 14 di encoding/; 0 $$serializer,
#      0 class json/) — praktis sama dengan 255 class pre-R8 yang diukur
#      DEX-AUDIT-GILA.md §3 (~56 KB kode). Satu-satunya penahan adalah
#      aturan blanket ini:
#      - aplikasi memakai 0 @Serializable dan 0 rute bertipe (grep:
#        0 `composable<...>`, semua argumen NavType.StringType);
#      - navigation-compose 2.8.4 classes.jar: 0 referensi ke
#        kotlinx/serialization; navigation-runtime: 1 class
#        (NavController, hanya di overload typed navigate<T>() yang
#        tidak pernah dipanggil); navigation-common: 21 class, semuanya
#        mesin rute bertipe (androidx.navigation.serialization.*) atau
#        method typed-route (toRoute<T>, composable<T>) yang tidak
#        terjangkau dari rute string;
#      - consumer rules navigation-common TIDAK menahan serialization
#        (hanya NavArgs + Navigator); consumer rules
#        kotlinx-serialization-core sendiri semuanya kondisional
#        `-if @Serializable class **` — inert bila 0 @Serializable.
#      Jadi: HAPUS blanket keep di bawah (satu-satunya perubahan ukuran
#      yang terbukti dari audit ini — R8 kini boleh membuang 257 class
#      mati itu). Aturan TARGETED yang tersisa adalah no-op sejati hari
#      ini dan perlindungan nyata bila model @Serializable / rute
#      bertipe ditambah nanti — JANGAN hapus saat "membersihkan".
#      Bila rute bertipe ditambah suatu hari, uji ulang §8.2 A
#      (home/search/lirik) pada APK R8; aturan targeted di sini + consumer
#      rules library sudah menutupnya, blanket keep TIDAK perlu kembali.
# ---------------------------------------------------------------------
# -keep class kotlinx.serialization.** { *; } — DIHAPUS B11 2026-12-22
#   (alasan di atas). Jangan kembalikan tanpa bukti kebutuhan.
# -keepclassmembers class kotlinx.serialization.json.** { *; } — DIHAPUS
#   B11: vacuous, 0 class kotlinx/serialization/json/ di dex (aplikasi
#   tidak depend ke serialization-json).
# -keepattributes *Annotation*, Signature — DIHAPUS di sini (duplikat:
#   sudah ada di §5.0).
-keepclassmembers class ** {
    @kotlinx.serialization.Serializable <fields>;
}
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
# suatu hari dirujuk lewat string.
# -keep class **.R$* { *; } — DIHAPUS audit B11 2026-12-22: R8
#   mempertahankan class R lewat reachability dari kode (komentar lama
#   di atas mengakuinya sendiri: "R8 mempertahankannya otomatis").
#   Aturan ini menahan SEMUA class R SEMUA library, termasuk R$styleable
#   tak terjangkau (DEX-AUDIT: 169 class, ~70 KB stored di classes2.dex
#   pre-R8, hampir tanpa kode). Tanpa aturan ini R8 boleh membuang yang
#   tak terjangkau; yang terjangkau tetap dipertahankan. Aman karena
#   aplikasi tidak memakai getIdentifier() / nama resource string.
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
# - kotlinx.serialization (§5.9): DIKOREKSI audit B11 2026-12-22 — blanket
#   keep-nya BUKAN no-op (menahan 257 class mati di APK v3) dan sudah
#   DIHAPUS; yang tersisa hanya aturan targeted (@Serializable /
#   $$serializer), no-op sejati hari ini dan pengaman bila model
#   @Serializable ditambah nanti. Jangan kembalikan blanket keep.
