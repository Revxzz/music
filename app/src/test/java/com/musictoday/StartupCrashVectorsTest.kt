package com.musictoday

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.musictoday.data.MusicRepository
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
import com.musictoday.data.local.Song
import com.musictoday.player.AudioSource
import com.musictoday.player.DownloadUrlProvider
import com.musictoday.player.PlaybackService
import com.musictoday.ui.home.HomeUiState
import com.musictoday.ui.home.HomeViewModel
import com.musictoday.ui.library.LibraryViewModel
import com.musictoday.ui.library.LibraryViewModelFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import uniffi.musictoday_core.AlbumRef
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer
import uniffi.musictoday_core.Section
import uniffi.musictoday_core.Thumbnail
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * Tes G2 — satu tes untuk TIAP vektor crash grup A (gelombang rombak
 * total 2026-12-22, APK v4 run #22 SUCCESS tapi tetap crash saat dibuka
 * menurut laporan Malik 20:37 WIB; logcat belum ada).
 *
 * Vektor yang ditutup di sini (satu tes atau lebih per vektor):
 * - V1 onCreate gagal (Application.onCreate).
 * - V2 MainActivity / komposisi pertama gagal.
 * - V3 ExoPlayer build gagal (PlaybackService.getEngine).
 * - V4 Room gagal buka (MusicDatabase.getInstance).
 * - V5 R8 strip (kelas yang di-load lewat refleksi / ServiceLoader).
 * - V6 .so gagal dimuat (UnsatisfiedLinkError).
 * - V7 <clinit> gagal (ExceptionInInitializerError).
 * - V8 resource hilang (shrinkResources / resource tidak ada).
 * - V9 gambar gagal — BUKAN di file ini, lihat [ImageLoadFailureTest].
 * - V10 deadlock dispatcher.
 *
 * CARA BACA STATUS DI SETIAP TES — tiga label, ditulis di KDoc tes:
 * - [LOLOS-DI-BASE]: perilaku guarded SUDAH ada di base 48da0bd; tes ini
 *   kunci regresi (harus tetap hijau sesudah A digabung).
 * - [GAGAL-PRA-A]: tes menegaskan perilaku yang DIHARAPKAN (guarded /
 *   terdegradasi) yang BELUM ADA di base — tes ini MERAH sebelum
 *   perbaikan A digabung dan HIJAU sesudahnya. Bila merah di CI pra-A,
 *   itu BUKTI vektornya, bukan kegagalan tes.
 * - [STATUS-PRA-A-TIDAK-PASTI]: hasil pra-A bergantung pada perilaku
 *   ExoPlayer/MediaSession di Robolectric (belum pernah dieksekusi di
 *   mana pun); tes menegaskan perilaku yang diharapkan apa pun hasilnya.
 *
 * KEJUJURAN BUKTI: Gradle rusak di VM ini, jadi TIDAK ADA satu pun tes
 * di file ini yang sudah dieksekusi — kompilasi + eksekusi hanya
 * terbukti lewat CI (`./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.StartupCrashVectorsTest"`). Jangan klaim tes lolos
 * sebelum CI mengatakannya.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StartupCrashVectorsTest {

    @After
    fun tearDown() {
        MusicTodayApp.coreFactory = null
        PlaybackService.audioSourceFactory = null
        resetDatabaseInstanceQuietly()
    }

    // ------------------------------------------------------------------
    // V1 — onCreate gagal. V7 — <clinit> gagal (satu seam yang sama:
    // MusicTodayApp.coreFactory melempar; bedanya jenis Throwable).
    // ------------------------------------------------------------------

    /** Bangun aplikasi dengan pabrik core yang selalu gagal seperti
     *  yang dilempar [error]. Pola sama seperti CoreUnavailableTest. */
    private fun buildAppWithFailingFactory(error: Throwable): MusicTodayApp {
        MusicTodayApp.coreFactory = { throw error }
        return MusicTodayApp().apply { onCreate() }
    }

    /**
     * V1 [LOLOS-DI-BASE]: onCreate tidak boleh melempar walau konstruksi
     * core gagal total — aplikasi terbentuk dalam mode terdegradasi.
     * Jenis error di sini adalah ExceptionInInitializerError, yaitu
     * bentuk <clinit> yang gagal (mis. `com.sun.jna.Native` static init
     * melempar saat JNA dimuat) — sekaligus mengunci V7 di level onCreate.
     */
    @Test
    fun onCreate_clinitGagal_exceptionInInitializerError_tidakCrash() {
        val app = buildAppWithFailingFactory(
            ExceptionInInitializerError(
                RuntimeException("com.sun.jna.Native: static init gagal"),
            ),
        )

        assertFalse(app.isCoreAvailable)
        assertNull(app.sharedCore)
    }

    /**
     * V7 [LOLOS-DI-BASE]: sesudah <clinit> gagal, setiap konsumen core
     * melempar IllegalStateException (Exception biasa, pesan ramah
     * pengguna) — bukan Error, bukan crash, bukan data palsu.
     * <clinit> ASLI sebuah class (bukan lewat coreFactory) tidak bisa
     * dipicu dari unit test tanpa menyentuh kode produksi; proksi lewat
     * coreFactory ini adalah yang terdekat — kegagalan <clinit> JNA
     * yang sebenarnya hanya terbukti di perangkat (lihat ledger g2).
     */
    @Test
    fun clinitGagal_konsumenTerdegradasi_melemparIllegalStateExceptionBukanError() {
        val app = buildAppWithFailingFactory(
            ExceptionInInitializerError(
                IllegalStateException("static init gagal"),
            ),
        )

        assertFalse(app.isCoreAvailable)
        val audioError = assertThrows(IllegalStateException::class.java) {
            app.audioSource.getAudio("song-a")
        }
        assertTrue(audioError.message!!.contains("Mesin musik tidak tersedia"))
        assertThrows(IllegalStateException::class.java) {
            runBlocking { app.musicRepository.home() }
        }
    }

    /**
     * V6 [LOLOS-DI-BASE]: .so JNA dispatch hilang
     * (`libjnidispatch.so` tidak ada di APK — varian .so gagal yang
     * BERBEDA dari `libmusictoday_core.so` yang sudah ditutup
     * CoreUnavailableTest) → mode terdegradasi, bukan crash.
     */
    @Test
    fun so_jnaDispatchHilang_unsatisfiedLinkError_modeTerdegradasi() {
        val app = buildAppWithFailingFactory(
            UnsatisfiedLinkError(
                "dlopen failed: library \"libjnidispatch.so\" not found",
            ),
        )

        assertFalse(app.isCoreAvailable)
        assertNull(app.sharedCore)
        assertThrows(IllegalStateException::class.java) {
            app.downloadUrlProvider.getDownloadUrl("song-a")
        }
    }

    // ------------------------------------------------------------------
    // V2 — MainActivity / komposisi pertama gagal.
    // ------------------------------------------------------------------

    /**
     * V2 [STATUS-PRA-A-TIDAK-PASTI]: MainActivity harus tampil walau
     * core terdegradasi (mode tanpa musik). Komposisi pertama memanggil
     * `PlaybackService.getEngine(context)` di dalam `remember`, jadi
     * tes ini sekaligus menguji ExoPlayer.Builder + MediaSession di
     * bawah Robolectric — perilaku keduanya di Robolectric BELUM PERNAH
     * dibuktikan di mana pun. Bila tes ini merah di CI pra-A, merahnya
     * membuktikan vektor V2 (komposisi pertama crash) dan perbaikan A
     * harus menjaga jalur itu; bila hijau, ia kunci regresi.
     *
     * Mekanisme injeksi: Robolectric membuat Application dari
     * `@Config` SEBELUM body tes jalan, jadi `coreFactory` yang
     * dipasang di body TIDAK sempat dipakai. Karena itu dipakai
     * [FailingCoreTestApp] (di bawah): onCreate-nya memasang pabrik
     * gagal SEBELUM `super.onCreate()` membaca seam itu.
     */
    @Test
    @Config(application = FailingCoreTestApp::class)
    fun mainActivity_coreTerdegradasi_tampilTanpaCrash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val activity = controller.get()

        assertFalse(activity.isFinishing)
        assertFalse(activity.isDestroyed)
    }

    /**
     * V2 [STATUS-PRA-A-TIDAK-PASTI]: pasangan tes di atas dengan core
     * tersedia (fake tanpa native, pola SharedCoreWiringTest) — jalur
     * normal MainActivity di bawah Robolectric. Bila merah pra-A,
     * penyebabnya ada di ExoPlayer.Builder / MediaSession di
     * Robolectric, bukan di core — bedakan dari tes terdegradasi di
     * atas saat membaca hasil CI. Injeksi lewat [FakeCoreTestApp]
     * (alasan yang sama seperti tes di atas).
     */
    @Test
    @Config(application = FakeCoreTestApp::class)
    fun mainActivity_coreTersedia_tampilTanpaCrash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val activity = controller.get()

        assertFalse(activity.isFinishing)
        assertFalse(activity.isDestroyed)
    }

    // ------------------------------------------------------------------
    // V3 — ExoPlayer build gagal (PlaybackService.getEngine).
    // ------------------------------------------------------------------

    /** AudioSource fake yang tidak pernah dipanggil saat engine
     *  dibangun — hanya supaya getEngine tidak jatuh ke
     *  `RustAudioSource()` (kode native) di Robolectric. */
    private object NeverCalledAudioSource : AudioSource {
        override fun getAudio(id: String) =
            throw UnsupportedOperationException("tidak dipakai tes ini")
    }

    /**
     * V3 [GAGAL-PRA-A]: bila factory audio source melempar saat
     * getEngine membangun mesin, lemparan itu TIDAK BOLEH lolos ke
     * pemanggil (komposisi pertama MainActivity) — getEngine harus
     * mengembalikan engine terdegradasi (atau setidaknya tidak
     * melempar). Di base, `audioSourceFactory?.invoke()` dipanggil
     * tanpa try/catch di dalam getEngine, jadi tes ini MERAH pra-A.
     *
     * Caveat cache (jujur): `engine` adalah static sekali-bangun;
     * bila tes lain di proses yang sama SUDAH berhasil membangun
     * engine, factory tidak pernah dipanggil dan tes ini vakum — maka
     * dipakai [Assume]: tes DILEWATI (bukan lolos palsu) bila factory
     * tidak sempat dipanggil.
     */
    @Test
    fun getEngine_factoryAudioSourceMelempar_tidakMelemparKePemanggil() {
        var factoryDipanggil = false
        PlaybackService.audioSourceFactory = {
            factoryDipanggil = true
            throw RuntimeException("audio source gagal dibuat")
        }
        val engine = try {
            PlaybackService.getEngine(ApplicationProvider.getApplicationContext())
        } catch (e: Exception) {
            null
        }

        Assume.assumeTrue(
            "engine sudah ter-cache dari tes lain; factory tidak sempat dipanggil",
            factoryDipanggil,
        )
        assertNotNull(
            "getEngine harus mengembalikan engine (terdegradasi), bukan melempar",
            engine,
        )
    }

    /**
     * V3 [STATUS-PRA-A-TIDAK-PASTI]: getEngine dua kali mengembalikan
     * SATU engine yang sama (invarian satu-mesin WIRING §4.1).
     * Hijau bila ExoPlayer.Builder lolos di Robolectric, atau bila A
     * sudah menjaga build-nya; merah pra-A berarti Builder melempar di
     * Robolectric — itu juga bukti vektor V3, bukan kegagalan tes.
     */
    @Test
    fun getEngine_panggilanBerulang_mengembalikanEngineYangSama() {
        PlaybackService.audioSourceFactory = { NeverCalledAudioSource }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = PlaybackService.getEngine(context)
        val second = PlaybackService.getEngine(context)

        assertSame(first, second)
    }

    // ------------------------------------------------------------------
    // V4 — Room gagal buka (MusicDatabase.getInstance).
    // ------------------------------------------------------------------

    /** Kembalikan static INSTANCE Room ke null (refleksi, hanya tes)
     *  supaya getInstance() benar-benar membangun ulang DB. Instance
     *  lama ditutup dulu bila ada. */
    private fun resetDatabaseInstanceQuietly() {
        try {
            val companion = MusicDatabase.Companion::class.java
            val field = companion.getDeclaredField("INSTANCE").apply {
                isAccessible = true
            }
            (field.get(MusicDatabase.Companion) as? MusicDatabase)?.let { db ->
                try {
                    db.close()
                } catch (_: Exception) {
                    // DB sudah rusak/tertutup — abaikan saat bersih-bersih.
                }
            }
            field.set(MusicDatabase.Companion, null)
        } catch (_: Exception) {
            // Bila refleksi gagal (mis. nama field berubah), tes yang
            // memakai reset akan gagal dengan pesannya sendiri — jangan
            // sembunyikan di tearDown.
        }
    }

    /**
     * Context yang getDatabasePath-nya menunjuk ke sebuah DIREKTORI,
     * bukan file — simulasi DB yang tidak bisa dibuka (file korup /
     * storage rusak / permission). getApplicationContext() diarahkan
     * ke wrapper sendiri karena MusicDatabase.getInstance() memakai
     * `context.applicationContext` untuk membangun Room.
     */
    private class PoisonedDbContext(
        base: Context,
        dbFile: File,
    ) : ContextWrapper(base) {
        private val poisonedPath: File = dbFile
        override fun getApplicationContext(): Context = this
        override fun getDatabasePath(name: String): File = poisonedPath
    }

    /**
     * V4 [GAGAL-PRA-A]: Room gagal buka TIDAK BOLEH melempar ke
     * pemanggil saat start — getInstance harus mengembalikan DB yang
     * bisa dipakai (mis. fallback in-memory) supaya aplikasi tetap
     * jalan terdegradasi. Di base, getInstance tidak punya fallback:
     * `openHelper.writableDatabase` melempar
     * SQLiteCantOpenDatabaseException, jadi tes ini MERAH pra-A.
     *
     * ASUMSI YANG DINYATAKAN: perbaikan A menaruh fallback DI
     * getInstance. Bila A memilih menjaga di call-site saja
     * (workManagerConfiguration / pembangun ViewModel), tes ini harus
     * diubah mengikuti keputusan A — lihat ledger g2.
     */
    @Test
    fun room_gagalBuka_getInstanceTidakMelempar() {
        resetDatabaseInstanceQuietly()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val poisonedFile = File(context.cacheDir, "poisoned-db-test/music_today_database")
            .also { it.mkdirs() }
        val poisoned = PoisonedDbContext(context, poisonedFile)

        val db = MusicDatabase.getInstance(poisoned)
        // build() saja belum tentu membuka file — paksa buka di sini.
        val sqlite = db.openHelper.writableDatabase

        assertTrue(sqlite.isOpen)
    }

    /**
     * V4 [LOLOS-DI-BASE]: kegagalan di bawah Room (DB korup, diwakili
     * stub LibraryRepository yang melempar persis saat membaca)
     * berakhir sebagai state Error LibraryViewModel — bukan crash,
     * bukan macet di Loading. Hanya getFavorites yang open untuk
     * di-override; refresh() memanggilnya pertama, jadi satu
     * override cukup untuk memicu jalur error.
     */
    @Test
    fun libraryViewModel_roomGagal_stateErrorBukanCrash() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = object : LibraryRepository(db) {
                override suspend fun getFavorites(): List<Song> =
                    throw RuntimeException("database disk image is malformed")
            }
            val vm = LibraryViewModel(repo, StandardTestDispatcher(testScheduler))
            advanceUntilIdle()

            val state = vm.uiState.value
            assertFalse(state.isLoading)
            assertNotNull(state.error)
            assertTrue(state.error!!.contains("Gagal memuat library"))
        } finally {
            db.close()
        }
    }

    // ------------------------------------------------------------------
    // V5 — R8 strip (kelas yang di-load lewat refleksi / ServiceLoader).
    // ------------------------------------------------------------------

    /**
     * V5 [LOLOS-DI-BASE]: kelas-kelas yang WAJIB selamat dari R8
     * (dipakai framework lewat refleksi / JNI / manifest) harus ada.
     * Daftar ini cerminan aturan proguard-rules.pro §5.1–§5.6.
     *
     * BATAS JUJUR: unit test berjalan di atas class hasil kompilasi,
     * BUKAN dex hasil R8 — tes ini TIDAK membuktikan R8. Bukti R8
     * hanya dari audit mapping.txt / usage.txt + smoke test APK R8
     * (lihat proguard-rules.pro §4). Nilai tes ini: kunci agar
     * rename/hapus class ketahuan di CI, dan daftar periksa untuk
     * audit usage.txt.
     */
    @Test
    fun r8_kelasKritisAda_refleksi() {
        val harusAda = listOf(
            "com.musictoday.player.DownloadWorker",
            "com.musictoday.MusicTodayApp",
            "com.musictoday.MainActivity",
            "com.musictoday.player.PlaybackService",
            "com.musictoday.data.local.MusicDatabase",
            "com.musictoday.data.local.MusicDatabase_Impl",
            "uniffi.musictoday_core.MusicToday",
            "com.sun.jna.Native",
            "coil3.network.okhttp.internal.OkHttpNetworkFetcherServiceLoaderTarget",
            "coil3.network.okhttp.OkHttpNetworkFetcher",
        )
        for (nama in harusAda) {
            assertNotNull("class kritis hilang (R8 / rename?): $nama", Class.forName(nama))
        }
    }

    /**
     * V5 [LOLOS-DI-BASE]: file registrasi ServiceLoader untuk fetcher
     * jaringan Coil harus ikut ter-packing — tanpanya cover art remote
     * mati DIAM-DIAM di APK R8 (pola yang sama pernah menimpa
     * coil-video). Batas yang sama seperti tes di atas: ini membuktikan
     * classpath tes, bukan dex R8; audit dex APK R8 tetap wajib.
     */
    @Test
    fun r8_serviceLoader_coilNetworkFetcher_terdaftar() {
        val resource = javaClass.classLoader?.getResource(
            "META-INF/services/coil3.util.FetcherServiceLoaderTarget",
        )
        assertNotNull(
            "file META-INF/services coil3 fetcher tidak ada di classpath tes",
            resource,
        )
        val content = resource!!.readText()
        assertTrue(
            "registrasi ServiceLoader tidak menunjuk OkHttp fetcher: $content",
            content.contains("OkHttpNetworkFetcherServiceLoaderTarget"),
        )
        Class.forName(
            "coil3.network.okhttp.internal.OkHttpNetworkFetcherServiceLoaderTarget",
        )
    }

    /**
     * V5 [LOLOS-DI-BASE]: factory ViewModel manual (pola
     * isAssignableFrom + create) masih bisa membuat LibraryViewModel
     * — menutup keep ViewModel proguard-rules.pro §5.7 di level unit.
     */
    @Test
    fun r8_viewModelFactory_library_createMasihBisa() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val vm = LibraryViewModelFactory(LibraryRepository(db))
                .create(LibraryViewModel::class.java)
            assertNotNull(vm)
        } finally {
            db.close()
        }
    }

    // ------------------------------------------------------------------
    // V8 — resource hilang (shrinkResources / resource tidak ada).
    // ------------------------------------------------------------------

    /**
     * V8 [LOLOS-DI-BASE]: resource yang dirujuk manifest / MainActivity
     * (nama aplikasi, dua tema, ikon launcher, warna splash) harus
     * ada — kunci terhadap shrinkResources yang membuang resource
     * yang hanya dirujuk lewat manifest/tema. Simulasi "resource
     * benar-benar hilang di runtime" tidak dimungkinkan di unit test
     * (tidak ada resource yang bisa dicopot di Robolectric); bukti
     * penuh adalah APK R8 + smoke test (lihat ledger g2).
     */
    @Test
    fun resource_appName_tema_launcher_splash_ada() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkg = context.packageName
        val res = context.resources

        assertEquals("Music Today", res.getString(R.string.app_name))
        assertTrue(res.getIdentifier("app_name", "string", pkg) != 0)
        assertTrue(res.getIdentifier("Theme.MusicToday", "style", pkg) != 0)
        assertTrue(res.getIdentifier("Theme.MusicToday.Splash", "style", pkg) != 0)
        assertTrue(res.getIdentifier("ic_launcher", "mipmap", pkg) != 0)
        assertTrue(res.getIdentifier("splash_background", "color", pkg) != 0)
    }

    // ------------------------------------------------------------------
    // V10 — deadlock dispatcher.
    // ------------------------------------------------------------------

    /**
     * V10 [LOLOS-DI-BASE]: lazy-init downloadUrlProvider (getter
     * synchronized, dibangun sekali) aman dari contention — 8 thread
     * bersamaan mendapat SATU instance yang sama dan semuanya selesai
     * (tidak ada deadlock di synchronized + build). Core di sini fake
     * tanpa native (pola SharedCoreWiringTest).
     */
    @Test
    fun downloadUrlProvider_dipanggilParalel_satuInstanceTanpaDeadlock() {
        MusicTodayApp.coreFactory = { object : MusicToday(NoPointer) {} }
        val app = MusicTodayApp().apply { onCreate() }

        val start = CountDownLatch(1)
        val results = Collections.synchronizedList(mutableListOf<DownloadUrlProvider>())
        val threads = (1..8).map {
            thread {
                start.await()
                results.add(app.downloadUrlProvider)
            }
        }
        start.countDown()
        threads.forEach { it.join(10_000) }

        assertTrue(threads.none { it.isAlive })
        assertEquals(8, results.size)
        assertTrue(results.all { it === results[0] })
    }

    /** Fake repository yang menahan home() sampai gate dilepas. */
    private class GatedFakeMusicRepository(
        private val response: HomeResponse,
    ) : MusicRepository by NoopRepository {
        private val gates = mutableListOf<CompletableDeferred<HomeResponse>>()

        override suspend fun home(): HomeResponse {
            val gate = CompletableDeferred<HomeResponse>()
            gates += gate
            return gate.await()
        }

        fun releaseFirst() {
            gates.firstOrNull()?.complete(response)
        }

        fun releaseSecond() {
            gates.getOrNull(1)?.complete(response)
        }
    }

    /** Repository yang home()-nya tidak pernah kembali. */
    private class HangingFakeMusicRepository : MusicRepository by NoopRepository {
        override suspend fun home(): HomeResponse =
            CompletableDeferred<HomeResponse>().await()
    }

    /** Implementasi kosong untuk method MusicRepository di luar home(). */
    private object NoopRepository : MusicRepository {
        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun search(
            query: String,
            filter: String?,
        ): uniffi.musictoday_core.SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun audio(id: String): uniffi.musictoday_core.SongStream =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun album(id: String): com.musictoday.data.AlbumDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun artist(id: String): com.musictoday.data.ArtistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun playlist(id: String): com.musictoday.data.PlaylistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun moods(): List<com.musictoday.data.MoodItem> =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun mood(id: String): List<com.musictoday.data.SectionUi> =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun lyrics(
            id: String,
            artist: String,
            title: String,
        ): List<com.musictoday.data.LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override fun isFallbackActive(): Boolean = false
    }

    private fun sampleHome() = HomeResponse(
        success = true,
        sections = listOf(
            Section(
                "Song mixes",
                "",
                listOf(
                    MusicItem(
                        itemType = "song",
                        id = "id1",
                        title = "Lagu 1",
                        subtitle = "Artis Tes",
                        artists = listOf(ArtistRef("Artis Tes", "UCxxx")),
                        album = AlbumRef("Album Tes", "MPREbxxx"),
                        duration = null,
                        durationSeconds = null,
                        plays = null,
                        year = null,
                        index = null,
                        thumbnails = listOf(
                            Thumbnail("https://example.com/thumb-w60", 60u, 60u),
                        ),
                        url = "https://music.youtube.com/watch?v=id1",
                        explicit = false,
                    ),
                ),
            ),
        ),
    )

    /**
     * V10 [LOLOS-DI-BASE]: load Home yang menggantung (jaringan tidak
     * pernah menjawab) bisa dibatalkan lewat retry — load kedua
     * selesai jadi Success, dan jawaban basi load pertama yang datang
     * belakangan TIDAK menimpa state. Ini mengunci tidak adanya
     * deadlock antar dua load yang tumpang tindih (load lama dibatalkan
     * kooperatif di await, bukan menunggu load baru).
     */
    @Test
    fun homeViewModel_repoMenggantung_retryMenyelesaikanLoad() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val repo = GatedFakeMusicRepository(sampleHome())
            val vm = HomeViewModel(repo)

            assertEquals(HomeUiState.Loading, vm.uiState.value)

            vm.retry()
            repo.releaseSecond()
            advanceUntilIdle()

            val state = vm.uiState.value
            assertTrue(state is HomeUiState.Success)
            assertEquals(
                "Song mixes",
                (state as HomeUiState.Success).sections[0].title,
            )

            repo.releaseFirst()
            advanceUntilIdle()
            assertEquals(state, vm.uiState.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    /**
     * V10 [LOLOS-DI-BASE]: konstruksi HomeViewModel tidak memblokir
     * thread pemanggil walau repository menggantung — load berjalan
     * async di viewModelScope, state awal tetap Loading tanpa perlu
     * advance waktu. (Bila load memakai runBlocking / withContext
     * Main yang menunggu, konstruktor ini akan menggantung dan tes
     * ini tidak selesai.)
     */
    @Test
    fun homeViewModel_konstruksiTidakMemblokir_repoMenggantung() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val vm = HomeViewModel(HangingFakeMusicRepository())
            assertEquals(HomeUiState.Loading, vm.uiState.value)
        } finally {
            Dispatchers.resetMain()
        }
    }
}

/**
 * Application khusus tes V2 (hanya dipakai Robolectric
 * `@Config(application = ...)`).
 *
 * Robolectric membuat Application SEBELUM body tes jalan, jadi seam
 * [MusicTodayApp.coreFactory] tidak bisa dipasang dari body tes —
 * subclass ini memasangnya di onCreate-nya sendiri, SEBELUM
 * `super.onCreate()` membaca seam itu. Keduanya public + konstruktor
 * no-arg supaya Robolectric bisa menginstansiasinya lewat refleksi.
 */

/** V2 terdegradasi: core selalu gagal seperti .so tidak ditemukan. */
class FailingCoreTestApp : MusicTodayApp() {
    override fun onCreate() {
        MusicTodayApp.coreFactory = {
            throw UnsatisfiedLinkError(
                "dlopen failed: library \"libmusictoday_core.so\" not found",
            )
        }
        super.onCreate()
    }
}

/** V2 normal: core fake tanpa native (pola SharedCoreWiringTest). */
class FakeCoreTestApp : MusicTodayApp() {
    override fun onCreate() {
        MusicTodayApp.coreFactory = { object : MusicToday(NoPointer) {} }
        super.onCreate()
    }
}
