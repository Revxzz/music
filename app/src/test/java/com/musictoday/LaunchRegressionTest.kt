package com.musictoday

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.fetchSemanticsNodes
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.musictoday.player.PlaybackService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.musictoday_core.AudioFormat
import uniffi.musictoday_core.DownloadFormat
import uniffi.musictoday_core.DownloadInfo
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer
import uniffi.musictoday_core.SongStream

/**
 * Regression test jalur launch (G1, 2026-12-22).
 *
 * Latar: APK v4 (run #22) SUCCESS di CI, tes 0 FAILED, tapi Malik
 * lapor 20:37 WIB v4 TETAP crash saat dibuka — crash BUKAN (hanya)
 * jalur native-load. Perbaikan crash-on-launch sebelumnya (JNA 5.17.0,
 * `createSharedCore` catch Throwable + mode terdegradasi, MediaSession
 * try/catch) sudah diuji unit-nya oleh [CoreUnavailableTest] — tapi
 * TIDAK ADA tes yang pernah membuka [MainActivity] dan membuktikan
 * layar pertama tampil. Tes ini menutup celah itu: jalur launch
 * end-to-end di Robolectric, dari pembuatan Application (seperti dari
 * manifest) sampai frame pertama MainActivity.
 *
 * Yang dicakup (6 tes, 2 kelas):
 * - [LaunchSuccessTest]: `onCreate` sukses (core tersedia, ketiga
 *   konsumen memakai core bersama) + MainActivity dibuat dan layar
 *   pertama tampil (bottom nav + konten Home).
 * - [LaunchDegradedTest]: `onCreate` dengan core gagal → mode
 *   terdegradasi (BUKAN crash) + MainActivity TETAP dibuat dan layar
 *   pertama tampil (state Error + tombol "Coba lagi", tanpa banner
 *   "Mode cadangan") — inilah regresi crash-on-launch v4.
 *
 * Cara kerja — Application tes, BUKAN static init:
 * Robolectric membuat Application dari `@Config(application = ...)`
 * SEBELUM badan tes (dan sebelum `@Before`), jadi
 * [MusicTodayApp.coreFactory] tidak bisa dipasang dari badan tes untuk
 * jalur sukses/gagal. Sebagai gantinya tiap kelas memakai subclass
 * [MusicTodayApp] sendiri ([SuccessLaunchTestApp] /
 * [DegradedLaunchTestApp]) yang memasang `coreFactory` DI DALAM
 * `onCreate()`-nya sendiri, sebelum `super.onCreate()`. Subclass
 * tetap `MusicTodayApp`, jadi cast `applicationContext as
 * MusicTodayApp` di MainActivity dan `as? MusicTodayApp` di
 * [PlaybackService.getEngine] tetap jalan seperti produksi.
 *
 * Fake core ([FakeLaunchCore], pola sama seperti
 * [SharedCoreWiringTest]): `MusicToday(NoPointer)` — konstruktor ini
 * aman di JVM karena `UniffiLib.INSTANCE` bersifat `lazy` (native
 * `.so` baru dimuat saat panggilan FFI pertama) dan `CLEANER` juga
 * `lazy` (pure Java). Hanya `audio()`/`download()`/`fallbackActive()`
 * yang `open` di binding dan bisa di-override; `home()`/`search()`/
 * `explore()`/`charts()` bersifat final dan melempar
 * NullPointerException dari `pointer!!` SEBELUM panggilan native —
 * sebuah `Exception` biasa yang ditangkap [HomeViewModel][com.musictoday.ui.home.HomeViewModel]
 * lalu dipetakan ke state Error standar ("Gagal memuat Beranda...").
 * Jadi di jalur sukses pun layar Home tampil sebagai Error — itu
 * artefak fake, BUKAN bug produk: yang dibuktikan tes sukses adalah
 * Application terbentuk dengan core + Activity tampil, bukan isi data
 * Home (isi data sudah dicakup tes repository/ViewModel lain).
 *
 * TIDAK memakai `runTest`/`runVmTest`: ViewModel di sini jalan dengan
 * dispatcher nyata (`viewModelScope` + `Dispatchers.Main`/`IO` di
 * bawah Robolectric), jadi perbaikan hang runTest (cd18f73 dkk.)
 * tidak relevan dan tidak diulang. Sinkronisasi dilakukan dengan
 * [awaitNodeText]: antrean main-looper Robolectric (PAUSED) dijalankan
 * eksplisit supaya kelanjutan coroutine HomeViewModel sampai ke state
 * Error, lalu `waitForIdle()` membiarkan Compose mengendap.
 *
 * BELUM TERVERIFIKASI: Gradle tidak bisa jalan di VM ini (socket
 * Java→Java loopback rusak), jadi tes di file ini ditulis, belum
 * dieksekusi — termasuk dependensi Compose UI test yang baru
 * (`ui-test-junit4` + `ui-test-manifest`, lihat app/build.gradle.kts).
 * Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests "com.musictoday.LaunchSuccessTest" --tests "com.musictoday.LaunchDegradedTest"`
 * setelah blocker Gradle teratasi (atau di CI run berikutnya).
 * Risiko yang diketahui (lihat juga docs/ledger-wave/g1.md):
 * - [PlaybackService.getEngine] membangun ExoPlayer ASLI saat
 *   MainActivity dikomposisi — belum pernah ada tes Robolectric di
 *   repo ini yang membangun ExoPlayer/MediaSession asli.
 * - `startService(PlaybackService)` dari `LaunchedEffect` MainActivity
 *   (setelah frame pertama) ikut berjalan di tes ini; bila
 *   `MediaSession.Builder.build()` melempar `Error` di Robolectric,
 *   tes gagal — `catch (e: Exception)` di `PlaybackService.onCreate`
 *   hanya menutup `Exception`.
 */

/** Pesan state Error Home — teks tetap dari HomeViewModel. */
private const val HOME_ERROR_TEXT =
    "Gagal memuat Beranda. Periksa koneksi internet, lalu coba lagi."

/** Teks banner mode cadangan — teks tetap dari HomeScreen. */
private const val FALLBACK_BANNER_TEXT =
    "Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas"

/**
 * Fake bridge untuk jalur launch sukses (pola [SharedCoreWiringTest],
 * dipangkas ke yang dipakai launch): `audio()` + `download()` +
 * `fallbackActive()` di-override; sisanya final dan melempar NPE dari
 * `pointer!!` (lihat KDoc file). `fallbackActiveValue = true` supaya
 * banner "Mode cadangan" ikut terbukti tampil dari core bersama.
 */
private class FakeLaunchCore : MusicToday(NoPointer) {
    var fallbackActiveValue: Boolean = true

    override fun audio(id: String): SongStream =
        SongStream(
            id = id,
            title = "Lagu Tes",
            author = "Artis Tes",
            duration = "3:00",
            durationSeconds = 180uL,
            expiresInSeconds = 3600uL,
            expiresAt = null,
            best = AudioFormat(
                itag = 251u,
                mimeType = "audio/webm",
                url = "https://example.com/stream-$id",
                bitrate = 160_000uL,
                quality = "medium",
            ),
            fetchedAtUnix = (System.currentTimeMillis() / 1000L).toULong(),
        )

    override fun download(id: String): DownloadInfo =
        DownloadInfo(
            videoId = id,
            title = "Lagu Tes",
            channel = "Artis Tes",
            thumbnail = null,
            duration = "3:00",
            durationSeconds = 180uL,
            downloadUrl = "https://example.com/file-$id.mp3",
            filename = "Lagu Tes.opus",
            contentType = "audio/opus",
            sizeBytes = 1_000_000uL,
            sizeMb = 1.0,
            proxyUrl = "https://example.com/proxy-$id",
            formats = listOf(
                DownloadFormat(
                    group = "Opus",
                    label = "Opus · 71 kbps",
                    kind = "audio-only",
                    extension = "opus",
                    resolution = null,
                    bitrateKbps = 71u,
                    sizeDisplay = "≈ 1 MB",
                    recommended = true,
                ),
            ),
            selectedFormat = DownloadFormat(
                group = "Opus",
                label = "Opus · 71 kbps",
                kind = "audio-only",
                extension = "opus",
                resolution = null,
                bitrateKbps = 71u,
                sizeDisplay = "≈ 1 MB",
                recommended = true,
            ),
        )

    override fun fallbackActive(): Boolean = fallbackActiveValue
}

/**
 * Tunggu sampai node berteks [text] muncul di tree Compose (maks.
 * 10 detik), lalu kembalikan. Tiap poll menjalankan antrean
 * main-looper Robolectric (PAUSED) supaya kelanjutan coroutine
 * HomeViewModel (`viewModelScope`, `Dispatchers.Main`) benar-benar
 * jalan, lalu `waitForIdle()` membiarkan Compose mengendap. Bila
 * timeout, assertion standar di akhir yang gagal — pesannya menyebut
 * node yang tidak ditemukan, bukan timeout generik.
 */
private fun <A : ComponentActivity> awaitNodeText(
    rule: AndroidComposeTestRule<*, A>,
    text: String,
) {
    val deadline = System.currentTimeMillis() + 10_000L
    while (true) {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        if (rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()) return
        if (System.currentTimeMillis() >= deadline) break
        Thread.sleep(100)
    }
    rule.onNodeWithText(text).assertIsDisplayed()
}

/**
 * Lepas ExoPlayer mesin bersama ([PlaybackService.getEngine]) supaya
 * thread playback tidak tertinggal antar tes — `engine` tidak punya
 * seam reset, jadi dilepas eksplisit di akhir tes activity. Best
 * effort: engine yang belum dibuat / sudah dilepas bukan kegagalan tes.
 */
private fun releaseEngine() {
    try {
        val app = ApplicationProvider.getApplicationContext<Context>()
        PlaybackService.getEngine(app).exoPlayer.release()
    } catch (_: Exception) {
        // Abaikan — tidak ada engine untuk dilepas.
    }
}

/**
 * Application tes jalur sukses: pasang [MusicTodayApp.coreFactory]
 * dengan fake SEBELUM `super.onCreate()`, supaya `onCreate` memakai
 * fake dan tidak pernah menyentuh kode native (`newWithCache`).
 */
class SuccessLaunchTestApp : MusicTodayApp() {
    override fun onCreate() {
        MusicTodayApp.coreFactory = { FakeLaunchCore() }
        super.onCreate()
    }
}

/**
 * Jalur launch sukses: Application terbentuk dengan core, MainActivity
 * dibuat dan layar pertama tampil.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = SuccessLaunchTestApp::class)
class LaunchSuccessTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun tearDown() {
        MusicTodayApp.coreFactory = null
        PlaybackService.audioSourceFactory = null
    }

    @Test
    fun onCreate_sukses_coreTersedia_danKonsumenMemakaiCoreBersama() {
        val app = ApplicationProvider.getApplicationContext<MusicTodayApp>()

        // Application terbentuk lewat jalur manifest (bukan instansiasi
        // manual): core tersedia, bukan mode terdegradasi.
        assertTrue(app.isCoreAvailable)
        assertNotNull(app.sharedCore)

        // Ketiga konsumen memakai SATU core bersama (fake yang sama):
        // repository, audio source, dan download provider.
        val stream = runBlocking { app.musicRepository.audio("song-a") }
        assertEquals("Lagu Tes", stream.title)
        val info = app.audioSource.getAudio("song-b")
        assertEquals("https://example.com/stream-song-b", info.url)
        val url = app.downloadUrlProvider.getDownloadUrl("song-c")
        assertEquals("https://example.com/proxy-song-c", url)

        // Banner "Mode cadangan" mencerminkan flag core bersama.
        assertTrue(app.musicRepository.isFallbackActive())

        // Factory PlaybackService memakai audioSource bersama.
        assertSame(app.audioSource, PlaybackService.audioSourceFactory?.invoke())
        releaseEngine()
    }

    @Test
    fun mainActivity_dibuat_layarPertamaTampil() {
        // createAndroidComposeRule sudah meluncurkan MainActivity
        // sebelum badan tes. Tunggu Home keluar dari Loading: fake
        // melempar NPE di home() (final, pointer null) → HomeViewModel
        // memetakan ke state Error standar — layar pertama tetap
        // tampil, bukan crash, bukan layar kosong.
        awaitNodeText(composeRule, HOME_ERROR_TEXT)

        // Layar pertama: bottom nav selalu tampil + konten Home (Error
        // + tombol "Coba lagi") + banner mode cadangan dari core bersama.
        composeRule.onNodeWithText("Beranda").assertIsDisplayed()
        composeRule.onNodeWithText(HOME_ERROR_TEXT).assertIsDisplayed()
        composeRule.onNodeWithText("Coba lagi").assertIsDisplayed()
        composeRule.onNodeWithText(FALLBACK_BANNER_TEXT).assertIsDisplayed()

        // Service di-start setelah frame pertama (LaunchedEffect
        // MainActivity): bila PlaybackService.onCreate membunuh proses,
        // tes sudah gagal di atas. Pastikan activity tetap RESUMED
        // setelah efek itu jalan.
        composeRule.waitForIdle()
        assertEquals(Lifecycle.State.RESUMED, composeRule.activity.lifecycle.currentState)
        releaseEngine()
    }
}

/**
 * Application tes jalur terdegradasi: pasang [MusicTodayApp.coreFactory]
 * yang melempar persis seperti JNA saat `.so` gagal dimuat
 * ([UnsatisfiedLinkError] — jenis `Error` yang dulu lolos dari
 * `catch (e: Exception)` dan membunuh launch di `onCreate`).
 */
class DegradedLaunchTestApp : MusicTodayApp() {
    override fun onCreate() {
        MusicTodayApp.coreFactory = {
            throw UnsatisfiedLinkError(
                "dlopen failed: library \"libmusictoday_core.so\" not found",
            )
        }
        super.onCreate()
    }
}

/**
 * Jalur launch terdegradasi — REGRESI crash-on-launch APK v4:
 * core gagal dibuat, aplikasi TIDAK crash, MainActivity TETAP dibuat
 * dan layar pertama tampil (state Error + tombol "Coba lagi").
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = DegradedLaunchTestApp::class)
class LaunchDegradedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun tearDown() {
        MusicTodayApp.coreFactory = null
        PlaybackService.audioSourceFactory = null
    }

    @Test
    fun onCreate_coreGagal_modeTerdegradasi_bukanCrash() {
        // Application terbentuk lewat jalur manifest meski pabrik core
        // melempar Error — onCreate TIDAK melempar, aplikasi masuk mode
        // terdegradasi (beda dari CoreUnavailableTest yang memakai
        // instansiasi manual tanpa base context).
        val app = ApplicationProvider.getApplicationContext<MusicTodayApp>()

        assertFalse(app.isCoreAvailable)
        assertNull(app.sharedCore)

        // Setiap konsumen gagal graceful dengan IllegalStateException
        // (Exception biasa), bukan Error, bukan data palsu.
        val audioError = assertThrows(IllegalStateException::class.java) {
            app.audioSource.getAudio("song-a")
        }
        assertTrue(audioError.message!!.contains("Mesin musik tidak tersedia"))
        assertThrows(IllegalStateException::class.java) {
            app.downloadUrlProvider.getDownloadUrl("song-a")
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { app.musicRepository.home() }
        }

        // Mode terdegradasi BUKAN mode cadangan: tidak ada banner.
        assertFalse(app.musicRepository.isFallbackActive())
        releaseEngine()
    }

    @Test
    fun mainActivity_dibuat_dalamModeTerdegradasi_layarPertamaTampil() {
        // Core mati total, tapi MainActivity TETAP dibuat dan layar
        // pertama tampil: Home masuk state Error standar (repository
        // terdegradasi melempar IllegalStateException) — bukan crash
        // saat dibuka seperti APK v4.
        awaitNodeText(composeRule, HOME_ERROR_TEXT)

        composeRule.onNodeWithText("Beranda").assertIsDisplayed()
        composeRule.onNodeWithText(HOME_ERROR_TEXT).assertIsDisplayed()
        composeRule.onNodeWithText("Coba lagi").assertIsDisplayed()

        // Tidak ada banner "Mode cadangan" untuk core yang mati total.
        composeRule.onNodeWithText(FALLBACK_BANNER_TEXT).assertDoesNotExist()

        // Activity tetap RESUMED setelah efek startService frame pertama.
        composeRule.waitForIdle()
        assertEquals(Lifecycle.State.RESUMED, composeRule.activity.lifecycle.currentState)
        releaseEngine()
    }
}
