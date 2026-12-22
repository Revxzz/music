package com.musictoday

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.work.Configuration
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
class MusicTodayApp : Application(), Configuration.Provider {

    /**
     * SATU instance MusicToday bersama (F1/F4): dibuat sekali di
     * [onCreate] dengan `newWithCache(cacheDir)`. Semua konsumen
     * (repository, audio source, download provider) memakai ini.
     *
     * Nullable sejak perbaikan crash-on-launch APK v3 (2026-12-22):
     * konstruksi core bisa gagal total di perangkat (mis.
     * [UnsatisfiedLinkError]/[ExceptionInInitializerError]/
     * [NoClassDefFoundError] saat JNA memuat `.so` — semuanya
     * `java.lang.Error`, jadi lolos dari `catch (e: Exception)` lama
     * dan membunuh launch di [onCreate]). Bila core gagal dibuat,
     * [sharedCore] tetap `null` dan [isCoreAvailable] `false`; aplikasi
     * TIDAK crash — [musicRepository]/[audioSource]/
     * [downloadUrlProvider] diisi implementasi terdegradasi yang gagal
     * secara graceful (lihat [UnavailableMusicRepository] dkk.), dan
     * semua ViewModel/Worker yang memakai mereka sudah menangkap
     * `Exception` lalu menampilkan state Error + tombol coba lagi.
     * Jalur normal (core berhasil) tidak berubah sedikit pun.
     */
    var sharedCore: MusicToday? = null
        private set

    /**
     * True bila core native berhasil dibuat di [onCreate]. False =
     * mode terdegradasi: UI tetap tampil, semua pemanggilan data/audio/
     * unduhan gagal dengan pesan yang terlihat pengguna, bukan crash.
     */
    var isCoreAvailable: Boolean = false
        private set

    /** Repository data di atas [sharedCore] — dipakai MainActivity/NavGraph. */
    lateinit var musicRepository: MusicRepository
        private set

    /** AudioSource pemutar di atas [sharedCore] — dipakai mesin playback tunggal. */
    lateinit var audioSource: AudioSource
        private set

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
     * - Getter membangunnya dari [sharedCore] yang SUDAH final di
     *   [onCreate] (atau varian terdegradasi bila core gagal) — tidak
     *   ada jalur baca sebelum `onCreate` selesai, karena
     *   `workManagerConfiguration` hanya dipanggil WorkManager setelah
     *   `onCreate` (auto-init dimatikan di manifest).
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
     * Bangun [downloadUrlProvider] dari [sharedCore] yang sudah dibuat
     * di [onCreate] (atau varian terdegradasi bila core gagal).
     * Dipanggil sekali, saat [downloadUrlProvider] pertama dibaca.
     */
    private fun buildDownloadUrlProvider(): DownloadUrlProvider {
        val core = sharedCore
        return if (core != null) RustDownloadUrlProvider(core) else UnavailableDownloadUrlProvider
    }

    override fun onCreate() {
        super.onCreate()
        // Cold start (COLDSTART-RAM.md §2.1): `createSharedCore()` adalah
        // satu-satunya pekerjaan berat di sini dan ia BLOCKING di main
        // thread — JNA memuat `.so` (double-load `loadIndirect`) +
        // `YtapiClient::new()` + `FileCache::new()`. Ia sengaja TETAP
        // sinkron: `musicRepository`/`audioSource` dibaca sinkron oleh
        // MainActivity/NavGraph di komposisi pertama, dan `lateinit` yang
        // belum terisi akan crash bila core diisi dari thread latar
        // (plus `PlaybackService.getEngine` punya fallback yang akan
        // membuat instance MusicToday KEDUA bila `audioSource` belum
        // siap — melanggar invarian satu-core F1/F4). Memindahkan init
        // core ke background butuh kontrak "core belum siap" di
        // NavGraph/ViewModel — di luar cakupan worker ini; lihat
        // COLDSTART-RAM.md §3 (kerja blocking tersisa).
        // Perbaikan crash-on-launch APK v3 (2026-12-22): konstruksi core
        // bisa melempar java.lang.Error (UnsatisfiedLinkError /
        // ExceptionInInitializerError / NoClassDefFoundError dari pemuatan
        // JNA/.so) yang lolos dari catch (e: Exception) lama dan membunuh
        // launch di main thread. Tangkap Throwable di sini — dan di dalam
        // createSharedCore() untuk tiap percobaan — supaya kegagalan total
        // core berakhir di mode terdegradasi, bukan crash. SIGSEGV native
        // (penyebab paling mungkin v3: JNA 5.16.0 di Android 15 16 KB,
        // issue #1647) TIDAK bisa ditangkap dari Java — itulah yang
        // diperbaiki bump JNA 5.17.0 di build.gradle.kts; penangkap ini
        // menutup semua kegagalan level-Java yang tersisa.
        // CancellationException tidak relevan di sini (bukan coroutine).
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
        sharedCore = core
        isCoreAvailable = core != null
        if (core != null) {
            musicRepository = RustMusicRepository(core)
            audioSource = RustAudioSource(core)
            // D2 lazy-init (2026-12-22): downloadUrlProvider TIDAK
            // dibangun di sini — lihat getter-nya: ia baru dibangun
            // saat pertama dibaca (oleh workManagerConfiguration, dari
            // DownloadWorker.enqueue). musicRepository/audioSource
            // TETAP eager: keduanya dibaca sinkron MainActivity di
            // komposisi pertama, jadi menundanya hanya memindahkan
            // blokir yang sama + berisiko lateinit crash / instance
            // MusicToday kedua dari fallback getEngine (F1/F4).
        } else {
            // Mode terdegradasi: kedua konsumen tetap terisi (lateinit
            // terpenuhi) dengan implementasi yang melempar
            // IllegalStateException — sebuah Exception biasa, jadi semua
            // pemanggil yang sudah ada (Home/Search/Detail/Player/
            // Lyrics/Library ViewModel, PlaybackService.SessionCallback,
            // DownloadWorker.doWork) menangkapnya dan menampilkan state
            // Error / Result.failure, bukan crash. Tidak ada stub yang
            // mengembalikan data palsu: layar menampilkan error yang
            // jujur + tombol coba lagi. downloadUrlProvider terdegradasi
            // ([UnavailableDownloadUrlProvider]) dibangun malas oleh
            // getter-nya dari sharedCore == null.
            musicRepository = UnavailableMusicRepository
            audioSource = UnavailableAudioSource
        }
        PlaybackService.audioSourceFactory = { audioSource }
    }

    /**
     * F1: bangun instance bersama dengan cache file di [cacheDir].
     * Gagal → fallback `MusicToday()` tanpa cache (Log.w), bukan crash.
     *
     * Perbaikan crash-on-launch APK v3 (2026-12-22): kembalikan
     * `MusicToday?` — bila `MusicToday()` pun gagal (mis. JNA gagal
     * memuat `.so`: UnsatisfiedLinkError dkk. adalah Error, bukan
     * Exception), kembalikan `null` supaya [onCreate] masuk mode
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
     * [sharedCore] yang sudah final di [onCreate]). Aman karena
     * auto-init WorkManager dimatikan di manifest
     * (androidx.startup.InitializationProvider di-remove): WorkManager
     * baru diinisialisasi saat getInstance() pertama dipanggil, setelah
     * onCreate(). Jangan aktifkan lagi auto-init tanpa mengubah getter ini.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(
                DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)
            )
            .build()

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
 * pengguna lewat pesan error ViewModel.
 */
private const val CORE_UNAVAILABLE_MESSAGE =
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
