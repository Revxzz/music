package com.musictoday

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.musictoday.crash.CrashLog
import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.LyricsLine
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import com.musictoday.data.RustMusicRepository
import com.musictoday.data.SectionUi
import com.musictoday.data.local.MusicDatabase
import com.musictoday.player.AudioSource
import com.musictoday.player.DownloadUrlProvider
import com.musictoday.player.DownloadWorker
import com.musictoday.player.PlaybackService
import com.musictoday.player.RustDownloadUrlProvider
import com.musictoday.player.StreamInfo
import com.musictoday.rust.RustAudioSource
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream

/**
 * Application MusicToday (perbaikan C3/I6 dari audit bug 2026-12-20).
 *
 * Fix Pass 2 (F1 + F4/F5): SATU instance [MusicToday] bersama untuk
 * seluruh aplikasi — [sharedCore]. Sebelumnya `MusicToday()` dikonstruksi
 * 4 kali (RustMusicRepository, RustDownloadUrlProvider, RustAudioSource di
 * MainActivity, RustAudioSource di factory PlaybackService): tiap instance
 * = pool reqwest sendiri + flag `fallback_active` sendiri, sehingga
 * banner "Mode cadangan" hanya mencerminkan instance repository dan
 * fallback saat memutar/mengunduh tidak pernah memunculkan banner.
 * Sekarang semua konsumen disuntik instance yang sama:
 * [musicRepository], [audioSource], [downloadUrlProvider].
 *
 * F1: instance bersama dibangun dengan
 * `MusicToday.newWithCache(cacheDir)` (bukan `MusicToday()` biasa),
 * sehingga home/search memakai FileCache Rust (TTL home 1 jam, search
 * 300 detik per ruling M7) — bukan memanggil jaringan di tiap request.
 * Bila `newWithCache` gagal (mis. direktori cache tidak bisa dipakai),
 * aplikasi tetap jalan dengan `MusicToday()` tanpa cache + Log.w — jangan
 * crash saat start hanya karena cache.
 *
 * - Memasang [PlaybackService.audioSourceFactory] ke [audioSource] yang
 *   sama (bukan instance [RustAudioSource] baru) saat aplikasi start,
 *   jadi service tidak pernah berjalan dengan factory `null` (C3) dan
 *   mesin playback tunggal memakai core bersama.
 * - Menyediakan WorkManager [Configuration] dengan [DownloadWorker.Factory]
 *   agar [DownloadWorker] (butuh MusicDatabase + DownloadUrlProvider)
 *   bisa dibuat WorkManager. Provider unduhan nyata adalah
 *   [RustDownloadUrlProvider] (perbaikan I6, putaran revisi 1): memanggil
 *   `api/download/v3` lewat jembatan UniFFI, memakai `proxyUrl` yang
 *   bisa di-resume.
 */
class MusicTodayApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    /**
     * SAFE MODE (A11, 2026-12-22): core + konsumennya TIDAK LAGI
     * dibangun di [onCreate] — semuanya dibangun MALAS saat pertama
     * dipakai ([consumers]), dan [buildCore] membangun (ulang)nya dari
     * langkah CORE MainActivity di thread latar. Alasan: membangun core
     * (JNA memuat `.so` + `YtapiClient::new()` + `FileCache::new()`)
     * adalah pekerjaan berat yang dulu BLOCKING di main thread sebelum
     * frame pertama; sekarang frame pertama (shell + "Memuat…") bisa
     * tergambar dulu, baru langkah CORE berjalan di Dispatchers.Default.
     *
     * Semua properti di bawah ini adalah getter ke [consumers] yang
     * sama — jadi siapa pun yang membacanya (MainActivity, NavGraph,
     * `PlaybackService.getEngine`, `workManagerConfiguration`) memakai
     * SATU instance core yang sama seperti sebelumnya (invarian F1/F4
     * tidak berubah), hanya waktunya yang bergeser dari `onCreate` ke
     * pemakaian pertama. Bila core gagal dibuat, konsumen diisi
     * implementasi terdegradasi yang gagal secara graceful (lihat
     * [UnavailableMusicRepository] dkk.) — sama seperti sebelumnya.
     * Getter-getter ini thread-safe (`synchronized` di [consumers]);
     * pemanggilan pertama dari thread mana pun hanya membangun satu
     * instance.
     */
    val sharedCore: MusicToday?
        get() = consumers().core

    /**
     * True bila core native berhasil dibuat. False = mode terdegradasi:
     * UI tetap tampil, semua pemanggilan data/audio/unduhan gagal
     * dengan pesan yang terlihat pengguna, bukan crash.
     */
    val isCoreAvailable: Boolean
        get() = sharedCore != null

    /** Repository data di atas [sharedCore] — dipakai MainActivity/NavGraph. */
    val musicRepository: MusicRepository
        get() = consumers().repository

    /** AudioSource pemutar di atas [sharedCore] — dipakai mesin playback tunggal. */
    val audioSource: AudioSource
        get() = consumers().audioSource

    /**
     * SATU instance [MusicToday] bersama (F1/F4) + konsumennya, dibangun
     * malas sekali lalu di-cache. Dipakai semua getter di atas.
     */
    private data class CoreConsumers(
        val core: MusicToday?,
        val repository: MusicRepository,
        val audioSource: AudioSource,
    )

    private val coreLock = Any()
    private var consumersState: CoreConsumers? = null

    private fun consumers(): CoreConsumers = synchronized(coreLock) {
        consumersState ?: buildConsumers().also { consumersState = it }
    }

    private fun buildConsumers(): CoreConsumers {
        val core: MusicToday? = try {
            coreFactory?.invoke(this) ?: createSharedCore()
        } catch (e: Throwable) {
            Log.e(
                "MusicTodayApp",
                "Core MusicToday gagal dibuat — jalan mode terdegradasi (tanpa musik)",
                e,
            )
            null
        }
        // E4: stempel tepat setelah core selesai dibangun — selisih
        // dengan app_onCreate_start ≈ waktu createSharedCore().
        // (Diterapkan di buildConsumers, bukan onCreate: di arsitektur
        // A11 core dibangun malas, bukan di onCreate.)
        ColdStartTrace.mark("core_built ok=${core != null}")
        if (core == null) {
            return CoreConsumers(null, UnavailableMusicRepository, UnavailableAudioSource)
        }
        // A1 (maksud diterapkan ulang di atas A11): tiap langkah wiring
        // dibungkus try/catch Throwable sendiri. Konstruktor
        // RustMusicRepository/RustAudioSource hari ini trivial (hanya
        // simpan field), tapi evaluasi class-init rantai bisa melempar
        // NoClassDefFoundError/VerifyError yang membunuh launch. Hanya
        // konsumen yang gagal yang terdegradasi; jalur sukses tidak
        // berubah sedikit pun.
        val repository = try {
            RustMusicRepository(core)
        } catch (e: Throwable) {
            Log.e(
                "MusicTodayApp",
                "RustMusicRepository gagal dibuat — pakai repository terdegradasi",
                e,
            )
            UnavailableMusicRepository
        }
        val audioSource = try {
            RustAudioSource(core)
        } catch (e: Throwable) {
            Log.e(
                "MusicTodayApp",
                "RustAudioSource gagal dibuat — pakai audio source terdegradasi",
                e,
            )
            UnavailableAudioSource
        }
        return CoreConsumers(core, repository, audioSource)
    }

    /**
     * SAFE MODE (A11): bangun (ulang) core + konsumennya, dipakai
     * langkah CORE di MainActivity dan tombol "Coba Lagi"-nya.
     * Mengembalikan true bila core tersedia sesudahnya.
     *
     * - Bila core sudah tersedia: no-op, kembalikan true — retry tidak
     *   bisa merusak core yang sudah jalan.
     * - Bila core gagal sebelumnya: cache kegagalan dibuang dan core
     *   dicoba dibangun lagi (mis. gagal karena direktori cache sempat
     *   tidak bisa dipakai). Gagal muat `.so` (JNA) kemungkinan besar
     *   gagal lagi — retry tetap disediakan karena tidak ada salahnya
     *   mencoba, dan pengguna melihat hasil jujur, bukan layar mati.
     * - D2 lazy-init [downloadUrlProvider] tidak berubah: ia tetap
     *   dibangun malas dari [sharedCore] saat pertama dibaca.
     */
    fun buildCore(): Boolean = synchronized(coreLock) {
        if (consumersState?.core != null) return true
        consumersState = null
        return consumers().core != null
    }

    /**
     * Provider unduhan nyata (I6) di atas [sharedCore]; bisa diganti di tes.
     *
     * D2 lazy-init (2026-12-22): TIDAK dibangun di [onCreate] — dibangun
     * malas saat pertama dibaca ([buildDownloadUrlProvider]). Satu-satunya
     * pembaca adalah [workManagerConfiguration], yang baru dievaluasi
     * saat WorkManager pertama diinisialisasi (dari
     * `DownloadWorker.enqueue`, jauh setelah start — pengguna menekan
     * unduh). Jadi provider ini tidak pernah berada di jalur kritis
     * cold start, dan penundaan tidak mengubah perilaku apa pun:
     * sebelum perubahan ini pun ia tidak pernah dipakai sebelum
     * WorkManager init.
     *
     * Kenapa aman bila dipakai "sebelum init":
     * - Getter membangunnya dari [sharedCore] yang dibangun malas
     *   saat pertama dipakai ([consumers]) — atau varian terdegradasi
     *   bila core gagal. Tidak ada jalur baca sebelum `onCreate`
     *   selesai, karena `workManagerConfiguration` hanya dipanggil
     *   WorkManager setelah `onCreate` (auto-init dimatikan di
     *   manifest).
     * - Bila core gagal (mode terdegradasi), getter membangun
     *   [UnavailableDownloadUrlProvider] — sama seperti sebelumnya,
     *   `getDownloadUrl` melempar `IllegalStateException` yang
     *   ditangkap `DownloadWorker.doWork` → `Result.failure()`.
     * - Konstruktor `RustDownloadUrlProvider` sendiri trivial (hanya
     *   menyimpan referensi core) — keuntungan waktu yang dipindah
     *   dari `onCreate` praktis nol; nilai perubahan ini struktural:
     *   `onCreate` kini hanya berisi yang dibutuhkan frame pertama /
     *   pemutaran pertama, dan tidak ada lagi objek jalur-unduhan yang
     *   dibangun di setiap cold start.
     * - Setter dipertahankan (seam tes): tes boleh mengganti provider
     *   seperti sebelumnya; setter/getter disinkronkan supaya
     *   pembacaan pertama dari thread mana pun hanya membangun satu
     *   instance.
     */
    var downloadUrlProvider: DownloadUrlProvider
        get() = synchronized(this) {
            downloadUrlProviderBacking ?: buildDownloadUrlProvider().also {
                downloadUrlProviderBacking = it
            }
        }
        set(value) {
            synchronized(this) { downloadUrlProviderBacking = value }
        }

    private var downloadUrlProviderBacking: DownloadUrlProvider? = null

    /**
     * Bangun [downloadUrlProvider] dari [sharedCore] — getter itu
     * membangun core secara malas bila belum dibangun (lihat
     * [consumers]). Dipanggil sekali, saat [downloadUrlProvider]
     * pertama dibaca.
     */
    private fun buildDownloadUrlProvider(): DownloadUrlProvider {
        // E2 (maksud diterapkan ulang di atas A11): pembangunan provider
        // bisa melempar Error (class-load) — tangkap Throwable dan pakai
        // varian terdegradasi; hasil build di-cache oleh getter.
        return try {
            val core = sharedCore
            if (core != null) RustDownloadUrlProvider(core) else UnavailableDownloadUrlProvider
        } catch (e: Throwable) {
            Log.e(
                "MusicTodayApp",
                "RustDownloadUrlProvider gagal dibuat — pakai provider terdegradasi",
                e,
            )
            UnavailableDownloadUrlProvider
        }
    }

    override fun onCreate() {
        super.onCreate()
        // A12 (2026-12-22): pasang penangkap crash PALING AWAL, sebelum
        // konstruksi core native — supaya crash saat start ikut tercatat
        // ke filesDir/crash-logs/last-crash.txt. Handler hanya MENULIS
        // log lalu meneruskan ke handler runtime, jadi perilaku crash
        // tidak berubah (proses tetap mati seperti biasa).
        CrashLog.install(this)

        // SAFE MODE (A11, 2026-12-22): onCreate TIDAK LAGI membangun
        // core. `createSharedCore()` adalah satu-satunya pekerjaan berat
        // di sini dan ia BLOCKING di main thread — JNA memuat `.so`
        // (double-load `loadIndirect`) + `YtapiClient::new()` +
        // `FileCache::new()` — dan dulu ia menahan frame pertama.
        // Core sekarang dibangun malas ([consumers]/[buildCore]):
        // langkah CORE MainActivity memanggil [buildCore] di
        // Dispatchers.Default SETELAH frame pertama tergambar, dan
        // pembaca lain (MainActivity/NavGraph, `PlaybackService
        // .getEngine`, `workManagerConfiguration`) memicu pembangunan
        // yang sama saat pertama memakai — semuanya memakai SATU
        // instance yang sama (invarian F1/F4). Alasan lama yang menahan
        // core tetap sinkron di onCreate — `lateinit` yang belum terisi
        // akan crash bila dibaca — sudah tidak berlaku: properti
        // konsumen kini getter malas, bukan `lateinit`, jadi pembacaan
        // sebelum core siap justru MEMBANGUN core, bukan crash.
        // Perbaikan crash-on-launch APK v3 tetap berlaku, pindah ke
        // [buildConsumers]: konstruksi core bisa melempar
        // java.lang.Error (UnsatisfiedLinkError /
        // ExceptionInInitializerError / NoClassDefFoundError dari
        // pemuatan JNA/.so) — ditangkap sebagai Throwable di sana dan
        // berakhir di mode terdegradasi, bukan crash. SIGSEGV native
        // TIDAK bisa ditangkap dari Java — itu yang diperbaiki bump
        // JNA 5.17.0 di build.gradle.kts. CancellationException tidak
        // relevan di sini (bukan coroutine).
        // Satu-satunya yang dilakukan onCreate: memasang factory
        // (lambda malas — badannya baru jalan saat service memakai
        // audio source, jauh setelah start).
        // A1 (maksud diterapkan ulang di atas A11): pemasangan factory
        // bukan fatal bila gagal — getEngine() memakai app.audioSource
        // bila factory null — jadi log saja dan lanjut; jangan bunuh
        // launch.
        try {
            PlaybackService.audioSourceFactory = { audioSource }
        } catch (e: Throwable) {
            Log.e(
                "MusicTodayApp",
                "PlaybackService.audioSourceFactory gagal dipasang — factory tetap null",
                e,
            )
        }
        // E4: stempel akhir onCreate — selisih dengan
        // app_onCreate_start ≈ total waktu Application.onCreate.
        ColdStartTrace.mark("app_onCreate_end")
    }

    /**
     * F1: bangun instance bersama dengan cache file di [cacheDir].
     * Gagal → fallback `MusicToday()` tanpa cache (Log.w), bukan crash.
     *
     * Perbaikan crash-on-launch APK v3 (2026-12-22): kembalikan
     * `MusicToday?` — bila `MusicToday()` pun gagal (mis. JNA gagal
     * memuat `.so`: UnsatisfiedLinkError dkk. adalah Error, bukan
     * Exception), kembalikan `null` supaya [buildConsumers] masuk mode
     * terdegradasi; JANGAN biarkan Error lolos dan membunuh launch.
     * Fallback kini berada DI DALAM try-nya sendiri: dulu ia berada di
     * luar try sehingga mengulang kegagalan yang sama tanpa perlindungan.
     */
    private fun createSharedCore(): MusicToday? {
        return try {
            MusicToday.newWithCache(cacheDir.absolutePath)
        } catch (e: Throwable) {
            Log.w(
                "MusicTodayApp",
                "newWithCache(${cacheDir.absolutePath}) gagal — coba tanpa cache",
                e,
            )
            try {
                MusicToday()
            } catch (e2: Throwable) {
                Log.e(
                    "MusicTodayApp",
                    "MusicToday() tanpa cache juga gagal — mode terdegradasi",
                    e2,
                )
                null
            }
        }
    }

    /**
     * FR3-04: getter ini membaca [downloadUrlProvider] — sejak D2
     * lazy-init (2026-12-22) provider itu dibangun malas saat pertama
     * dibaca, jadi pembacaan di sini JUGA membangunnya (dari
     * [sharedCore] yang dibangun malas saat pertama dipakai — lihat
     * [consumers]). Aman karena auto-init WorkManager dimatikan di
     * manifest (androidx.startup.InitializationProvider di-remove):
     * WorkManager baru diinisialisasi saat getInstance() pertama
     * dipanggil, setelah onCreate(). Jangan aktifkan lagi auto-init
     * tanpa mengubah getter ini.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(
                DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)
            )
            .build()

    /**
     * A9 (Coil di jalur launch, 2026-12-22): ImageLoader eksplisit.
     *
     * Latar: semua gambar (cover Home/Search/detail/player) dimuat Coil 3
     * lewat singleton default, yang menemukan network fetcher OkHttp
     * LEWAT ServiceLoader (`META-INF/services/coil3.util
     * .FetcherServiceLoaderTarget` → `OkHttpNetworkFetcherServiceLoaderTarget`).
     * Jalur itu rapuh di bawah R8: bila file services / class target
     * terbuang suatu hari, gambar remote mati DIAM-DIAM (error painter)
     * tanpa crash dan tanpa log — persis gejala "tidak ada gambar" APK v3.
     * Di APK v4 jalur ServiceLoader TERVERIFIKASI utuh (file services ada
     * dan isinya menunjuk target OkHttp, class-nya ada di classes.dex),
     * tapi ketergantungan pada discovery runtime tetap ada.
     *
     * Perbaikan: daftarkan [OkHttpNetworkFetcherFactory] secara eksplisit
     * di sini — factory yang SAMA PERSIS dengan yang dikembalikan
     * ServiceLoader (fungsi top-level yang sama), jadi perilaku normal
     * tidak berubah sedikit pun; yang berubah hanya: bila ServiceLoader
     * gagal suatu hari, fetcher tetap ada. RealImageLoader menggabungkan
     * komponen eksplisit + ServiceLoader (keduanya tetap aktif), jadi
     * tidak ada komponen lain yang hilang.
     *
     * TIDAK PERNAH throw: `SingletonImageLoader.get()` memanggil factory
     * ini saat komposisi AsyncImage pertama (main thread) dan TIDAK
     * menangkap exception — throw di sini = crash saat launch. Karena itu
     * seluruh pembangunan dibungkus `catch (Throwable)` (termasuk Error
     * seperti NoClassDefFoundError bila R8 membuang factory) dan jatuh ke
     * loader default Coil — perilaku hari ini bila factory eksplisit
     * tidak ada. Gambar boleh gagal; launch tidak boleh.
     */
    override fun newImageLoader(context: Context): ImageLoader {
        return try {
            ImageLoader.Builder(context)
                .components { add(OkHttpNetworkFetcherFactory()) }
                .build()
        } catch (e: Throwable) {
            Log.w(
                "MusicTodayApp",
                "ImageLoader eksplisit gagal — pakai loader default Coil",
                e,
            )
            ImageLoader.Builder(context).build()
        }
    }

    companion object {
        /**
         * Seam tes (F4): pabrik instance [MusicToday] bersama. Produksi
         * memakai [MusicToday.newWithCache] (lihat [createSharedCore]);
         * tes memasang pabrik yang mengembalikan fake (konstruktor
         * `MusicToday(NoPointer)`) agar tidak menyentuh kode native.
         * Null = jalur produksi. Direset tes setelah dipakai supaya
         * tidak bocor ke tes lain.
         */
        var coreFactory: ((Context) -> MusicToday)? = null
    }
}

/**
 * Pesan kegagalan bersama untuk mode terdegradasi (core native gagal
 * dibuat saat start). Bahasa Indonesia, karena ini bisa sampai ke
 * pengguna lewat pesan error ViewModel. `internal` (bukan `private`)
 * sejak SAFE MODE (A11): langkah CORE MainActivity melempar pesan yang
 * sama supaya layar error-nya konsisten dengan pesan ViewModel.
 */
internal const val CORE_UNAVAILABLE_MESSAGE =
    "Mesin musik tidak tersedia di perangkat ini. Coba tutup lalu buka lagi aplikasi."

/**
 * Implementasi [MusicRepository] untuk mode terdegradasi (perbaikan
 * crash-on-launch APK v3, 2026-12-22): dipakai bila instance
 * [MusicToday] bersama gagal dibuat di [MusicTodayApp.onCreate].
 *
 * Desain — melempar, bukan mengembalikan data palsu:
 * - Setiap method melempar [IllegalStateException] (sebuah `Exception`
 *   biasa, BUKAN Error). Semua pemanggil yang sudah ada menangkap
 *   `Exception` dan menampilkan state Error + tombol coba lagi:
 *   Home/Search/Album/Artist/Playlist/Moods/Library/Lyrics ViewModel
 *   (`catch (e: Exception)`), dan `home()` yang melempar ditangani
 *   HomeViewModel lewat jalur `Result.failure` di blok `async`-nya.
 * - `home()`/`explore()`/`charts()` sengaja TIDAK mengembalikan
 *   `HomeResponse(success = false)`: melempar memberi pesan yang sama
 *   jelasnya di semua layar, dan jalur lempar-HomeViewModel sudah
 *   diuji oleh tes error-path yang ada.
 * - `isFallbackActive()` memakai default interface (`false`): tidak
 *   ada banner "Mode cadangan" — mode ini bukan fallback lokal,
 *   melainkan core yang mati total.
 * - Objek tunggal (`object`): stateless, thread-safe, tanpa `.so`.
 */
internal object UnavailableMusicRepository : MusicRepository {
    override suspend fun home(): HomeResponse =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun explore(): HomeResponse =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun charts(): HomeResponse =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun search(query: String, filter: String?): SearchResponse =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun audio(id: String): SongStream =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun album(id: String): AlbumDetail =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun artist(id: String): ArtistDetail =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun playlist(id: String): PlaylistDetail =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun moods(): List<MoodItem> =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun mood(id: String): List<SectionUi> =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
    override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
}

/**
 * Implementasi [AudioSource] untuk mode terdegradasi (perbaikan
 * crash-on-launch APK v3): melempar [IllegalStateException] — sesuai
 * kontrak [AudioSource] ("boleh dan harus throw saat API gagal") dan
 * ditangkap pemanggil (PlayerRepository / SessionCallback
 * PlaybackService → `playbackError` yang tampil ke pengguna;
 * PlayerViewModel → state Error). Tidak pernah
 * mengembalikan URL kosong/palsu.
 */
internal object UnavailableAudioSource : AudioSource {
    override fun getAudio(id: String): StreamInfo =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
}

/**
 * Implementasi [DownloadUrlProvider] untuk mode terdegradasi (perbaikan
 * crash-on-launch APK v3): melempar [IllegalStateException], ditangkap
 * [DownloadWorker.doWork] (`catch (e: Exception)`) → `Result.failure()`,
 * bukan crash worker. `getDownloadUrlWithExtension` memakai default
 * interface (mendelegasikan ke [getDownloadUrl]), jadi ikut melempar.
 */
internal object UnavailableDownloadUrlProvider : DownloadUrlProvider {
    override fun getDownloadUrl(songId: String): String =
        throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)
}
