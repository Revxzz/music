package com.musictoday

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.musictoday.player.PlaybackService
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer

/**
 * Tes SAFE MODE (A11) — layar error ramah saat launch gagal + tombol
 * retry + tombol bagikan log (A12).
 *
 * Latar: APK v4 TETAP crash saat dibuka (laporan Malik 2026-12-22
 * 20:37 WIB). Mode terdegradasi SUDAH ada di [MusicTodayApp]
 * (core gagal → `isCoreAvailable` false, konsumen `Unavailable*`
 * melempar `IllegalStateException` — lihat [CoreUnavailableTest]),
 * TAPI tidak ada layar yang menjelaskannya di level launch: pengguna
 * hanya melihat layar Home yang error per-bagian, tanpa satu layar
 * "aplikasi gagal start, ini yang terjadi, ini yang bisa dilakukan".
 * A11 menambahkan layar itu: bila `isCoreAvailable` false saat
 * [MainActivity] dibuat, activity menampilkan layar error Safe Mode
 * (bukan NavGraph), dengan tombol "Coba Lagi" yang MENGULANG
 * pembuatan core — bukan sekadar `recreate()`, karena
 * `Application.onCreate` tidak jalan ulang saat activity di-recreate.
 *
 * KONTRAK yang diuji file ini (implementasi A11/A12 WAJIB memenuhinya;
 * detail lengkap di docs/ledger-wave/g3.md).
 *
 * (Adaptasi integrasi, keputusan (c)/(h): G3 semula mengunci judul
 * Mode Aman, pesan Mesin musik tidak tersedia …, dan tombol Coba lagi
 * — TIDAK SATU PUN teks itu ada di implementasi A11. Layar error A11
 * yang sebenarnya ([SafeModeErrorScreen]): judul MusicToday belum bisa
 * memuat musik, badan Mesin musik tidak bisa dimuat di perangkat ini. …,
 * tombol Coba Lagi. Tes di bawah diadaptasi ke teks nyata itu; yang
 * diuji tetap sama — layar error ramah saat launch gagal + retry
 * mengulang pembuatan core + log crash bisa dibagikan.)
 * A11-1. Launch gagal (`isCoreAvailable` false) → layar error tampil:
 *    judul "MusicToday belum bisa memuat musik", pesan ramah "Mesin
 *    musik tidak bisa dimuat di perangkat ini. …", tombol "Coba Lagi".
 *    NavGraph TIDAK tampil (tidak ada tab "Beranda"), dan TIDAK ADA
 *    teks teknis (nama exception / stack trace) di layar.
 * A11-2. Gate Mode Aman terjadi SEBELUM `PlaybackService.getEngine`
 *    dipanggil — launch yang gagal tidak boleh menyentuh ExoPlayer.
 * A11-3. Tombol "Coba Lagi" MENGULANG pembuatan core (memanggil
 *    pabrik core lagi). Bila percobaan ulang berhasil → aplikasi
 *    keluar dari Mode Aman (`isCoreAvailable` true, layar normal
 *    tampil). Bila tetap gagal → tetap di Mode Aman.
 * A12-1. Bila file log crash ada di `<filesDir>/crash-logs/` (file
 *    `last-crash.txt` A12), dialog "Aplikasi sebelumnya crash" tampil
 *    dengan tombol "Bagikan log".
 * A12-2. Tap "Bagikan log" memulai intent `ACTION_SEND` type
 *    `text/plain` dengan `EXTRA_TEXT` berisi isi file log (boleh
 *    dibungkus `Intent.createChooser` — tes membuka bungkusnya).
 *
 * Harness: tidak ada tes Activity/Compose di repo ini sebelumnya.
 * Dipakai `createEmptyComposeRule` (bukan `createAndroidComposeRule`)
 * + `ActivityScenario.launch` manual, supaya persiapan tiap tes
 * (menulis file log, membalik saklar pabrik core) bisa dilakukan di
 * badan tes SEBELUM activity di-launch — rule yang auto-launch tidak
 * memberi celah itu. Dependensi `ui-test-junit4` (test) +
 * `ui-test-manifest` (debug) ditambahkan di app/build.gradle.kts
 * untuk ini (hanya cakupan tes, tanpa efek ke APK).
 *
 * Urutan pembuatan Application vs pabrik core: Robolectric membuat
 * `MusicTodayApp` dari manifest sebelum badan tes jalan, jadi pabrik
 * core dipasang di `init` companion object (jalan saat kelas tes
 * dimuat — sebelum application dibuat) dan direset tiap [tearDown]
 * untuk method berikutnya; [cleanup] men-null-kan pabrik setelah
 * seluruh kelas selesai supaya tidak bocor ke kelas tes lain.
 * Saklar `failCore` + penghitung `factoryCalls` adalah state statis
 * yang dibaca pabrik: `true` = core gagal seperti JNA
 * (`UnsatisfiedLinkError`), `false` = core fake berhasil
 * (`MusicToday(NoPointer)`, tanpa native).
 *
 * STATUS: MERAH di base 48da0bd — belum ada layar Mode Aman, jadi
 * semua tes di kelas [SafeModeTest] GAGAL sebelum A11/A12 digabung
 * dan harus LOLOS sesudahnya (dengan adaptasi teks di atas — judul /
 * pesan / tombol mengikuti implementasi A11 yang sebenarnya, bukan
 * teks yang dibayangkan G3). Pengecualian: [SafeModeNormalLaunchTest]
 * adalah penjaga regresi yang HIJAU di base (launch berhasil memang
 * sudah tidak menampilkan layar error). Gradle tidak bisa jalan di VM
 * ini, jadi tes di file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests "com.musictoday.SafeModeTest" --tests "com.musictoday.SafeModeNormalLaunchTest"`
 * setelah blocker Gradle teratasi (atau di CI run berikutnya).
 *
 * RISIKO HARNESS (baca sebelum menyalahkan implementasi — lihat
 * fragment g3.md §5): jalur normal (keluar dari Mode Aman) memanggil
 * `PlaybackService.getEngine` → ExoPlayer nyata + `MediaSession` +
 * `startService(PlaybackService)` di bawah Robolectric. Bila itu
 * terbukti tidak bisa jalan di Robolectric, asersi UI "Beranda tampil"
 * di `retrySaatCoreSudahBisa_keluarDariModeAman` dan di
 * [SafeModeNormalLaunchTest] harus diganti asersi state aplikasi
 * (`isCoreAvailable` + `factoryCalls`) — JANGAN hapus tesnya.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = MusicTodayApp::class)
class SafeModeTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    companion object {
        /** true = pabrik core melempar seperti JNA gagal memuat .so. */
        private val failCore = AtomicBoolean(true)

        /** Berapa kali pabrik core dipanggil (1 = saat Application dibuat). */
        private val factoryCalls = AtomicInteger(0)

        init {
            MusicTodayApp.coreFactory = {
                factoryCalls.incrementAndGet()
                if (failCore.get()) {
                    throw UnsatisfiedLinkError(
                        "dlopen failed: library \"libmusictoday_core.so\" not found",
                    )
                } else {
                    MusicToday(NoPointer)
                }
            }
        }

        @AfterClass
        @JvmStatic
        fun cleanup() {
            MusicTodayApp.coreFactory = null
            PlaybackService.audioSourceFactory = null
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        scenario = null
        // Reset untuk method berikutnya (application method berikut
        // dibuat SETELAH tearDown ini, jadi saklar ini yang dibaca).
        failCore.set(true)
        factoryCalls.set(0)
        PlaybackService.audioSourceFactory = null
    }

    private fun app(): MusicTodayApp =
        ApplicationProvider.getApplicationContext()

    /** Launch MainActivity; kembalikan scenario (disimpan untuk close). */
    private fun launch(): ActivityScenario<MainActivity> {
        val launched = ActivityScenario.launch(MainActivity::class.java)
        scenario = launched
        composeRule.waitForIdle()
        return launched
    }

    /** Tulis satu file log crash palsu (seolah A12 sudah menulisnya).
     * Nama file HARUS `last-crash.txt` — [CrashLog.hasCrashLog] hanya
     * memeriksa file itu (adaptasi integrasi ke kontrak A12). */
    private fun writeFakeCrashLog(content: String) {
        val dir = File(app().filesDir, "crash-logs")
        dir.mkdirs()
        File(dir, "last-crash.txt").writeText(content)
    }

    /** Tunggu kondisi state sampai terpenuhi (polling di thread tes). */
    private fun tungguSampai(timeoutMs: Long = 5000, kondisi: () -> Boolean) {
        val batas = System.currentTimeMillis() + timeoutMs
        while (!kondisi()) {
            check(System.currentTimeMillis() < batas) {
                "Kondisi tidak terpenuhi dalam ${timeoutMs}ms"
            }
            Thread.sleep(50)
        }
    }

    @Test
    fun launchGagal_menampilkanModeAmanBukanBeranda() {
        launch()

        // Layar ramah: judul + pesan yang sama dengan pesan mode
        // terdegradasi + tombol retry — bukan layar kosong / crash.
        composeRule.onNodeWithText("MusicToday belum bisa memuat musik").assertIsDisplayed()
        // Badan layar error A11 (pesan CORE_UNAVAILABLE_MESSAGE sendiri
        // disembunyikan sebagai detail duplikat bila sama — lihat
        // SafeModeErrorScreen — jadi yang terlihat adalah kalimat ini).
        composeRule.onNodeWithText("Mesin musik tidak bisa dimuat", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("Coba Lagi").assertIsDisplayed()
        // NavGraph TIDAK tampil: tidak ada tab Beranda.
        composeRule.onNodeWithText("Beranda").assertDoesNotExist()
        // Tidak ada teks teknis di layar ramah: pengguna tidak boleh
        // melihat nama exception / jejak native.
        composeRule.onNodeWithText("UnsatisfiedLinkError", substring = true)
            .assertDoesNotExist()
        composeRule.onNodeWithText("dlopen", substring = true).assertDoesNotExist()
    }

    @Test
    fun retrySaatCoreTetapGagal_tetapModeAmanDanMencobaLagi() {
        launch()
        // Langkah CORE berjalan asinkron (Dispatchers.Default) — tunggu
        // panggilan pabrik pertama seperti halnya retry di bawah.
        tungguSampai { factoryCalls.get() == 1 }
        assertEquals(
            "Application dibuat sekali → pabrik core dipanggil sekali",
            1,
            factoryCalls.get(),
        )
        composeRule.onNodeWithText("MusicToday belum bisa memuat musik").assertIsDisplayed()

        composeRule.onNodeWithText("Coba Lagi").performClick()

        // Retry BENAR-BENAR mengulang pembuatan core (bukan recreate
        // kosong — itu tidak akan memanggil pabrik lagi). Polling, bukan
        // waitForIdle: implementasi boleh re-init di coroutine.
        tungguSampai { factoryCalls.get() == 2 }
        assertEquals(
            "A11: retry harus memanggil pabrik core sekali lagi",
            2,
            factoryCalls.get(),
        )
        composeRule.waitForIdle()
        // Core tetap gagal → tetap di Mode Aman, aplikasi tetap jalan.
        composeRule.onNodeWithText("MusicToday belum bisa memuat musik").assertIsDisplayed()
        composeRule.onNodeWithText("Beranda").assertDoesNotExist()
    }

    @Test
    fun retrySaatCoreSudahBisa_keluarDariModeAman() {
        launch()
        composeRule.onNodeWithText("MusicToday belum bisa memuat musik").assertIsDisplayed()
        assertTrue(app().isCoreAvailable.not())

        // Core "diperbaiki" sebelum retry ditekan (simulasi: kondisi
        // yang membuat JNA gagal sudah tidak ada saat pengguna retry).
        failCore.set(false)
        composeRule.onNodeWithText("Coba Lagi").performClick()

        // Asersi STATE dulu (tidak butuh komposisi normal): retry
        // mengulang pembuatan core dan aplikasi keluar dari degradasi.
        // Polling, bukan waitForIdle: implementasi boleh re-init di
        // coroutine, dan waitForIdle butuh komposisi normal selesai.
        tungguSampai { factoryCalls.get() == 2 }
        assertEquals(2, factoryCalls.get())
        tungguSampai { app().isCoreAvailable }
        assertTrue(
            "A11: retry yang berhasil harus membuat isCoreAvailable true",
            app().isCoreAvailable,
        )
        // Baru asersi UI (butuh komposisi normal — lihat RISIKO HARNESS
        // di KDoc kelas bila ini yang gagal).
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MusicToday belum bisa memuat musik").assertDoesNotExist()
        composeRule.onNodeWithText("Beranda").assertIsDisplayed()
    }

    @Test
    fun crashLogAda_tombolBagikanLogMuncul() {
        writeFakeCrashLog(
            "G3-LOG-BAGIKAN-UNIK\njava.lang.RuntimeException: crash tes\n" +
                "    at com.musictoday.CrashLogTest.fake()",
        )
        launch()

        composeRule.onNodeWithText("MusicToday belum bisa memuat musik").assertIsDisplayed()
        composeRule.onNodeWithText("Bagikan log").assertIsDisplayed()
    }

    @Test
    fun bagikanLog_mengirimIntentActionSendBerisiLog() {
        writeFakeCrashLog(
            "G3-LOG-BAGIKAN-UNIK\njava.lang.RuntimeException: crash tes\n" +
                "    at com.musictoday.CrashLogTest.fake()",
        )
        launch()
        composeRule.onNodeWithText("Bagikan log").performClick()
        composeRule.waitForIdle()

        var sent: Intent? = null
        scenario!!.onActivity { activity ->
            sent = shadowOf(activity).nextStartedActivity
        }
        assertTrue("A12: tap Bagikan log harus memulai intent", sent != null)
        // Buka bungkus chooser bila implementasi memakai createChooser.
        var share = sent!!
        if (share.action == Intent.ACTION_CHOOSER) {
            share = share.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        }
        assertEquals(Intent.ACTION_SEND, share.action)
        assertEquals("text/plain", share.type)
        val text = share.getStringExtra(Intent.EXTRA_TEXT)
        assertTrue(
            "A12: EXTRA_TEXT harus berisi isi file log crash",
            text != null && text.contains("G3-LOG-BAGIKAN-UNIK"),
        )
    }
}

/**
 * Penjaga regresi A11 (kelas terpisah karena pabrik core statisnya
 * berbeda: launch BERHASIL — core fake langsung sukses).
 *
 * HIJAU di base 48da0bd (launch berhasil memang sudah menampilkan
 * layar normal tanpa Mode Aman) — tes ini harus TETAP hijau sesudah
 * A11: penambahan gate Mode Aman tidak boleh merusak launch normal.
 * Asersi "Beranda tampil" memakai jalur komposisi normal (ExoPlayer +
 * MediaSession di bawah Robolectric) — lihat RISIKO HARNESS di KDoc
 * [SafeModeTest]; bila jalur itu terbukti tidak bisa jalan di
 * Robolectric, ganti asersi itu dengan `isCoreAvailable` true, jangan
 * hapus tesnya.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = MusicTodayApp::class)
class SafeModeNormalLaunchTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    companion object {
        init {
            MusicTodayApp.coreFactory = { MusicToday(NoPointer) }
        }

        @AfterClass
        @JvmStatic
        fun cleanup() {
            MusicTodayApp.coreFactory = null
            PlaybackService.audioSourceFactory = null
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        scenario = null
        PlaybackService.audioSourceFactory = null
    }

    @Test
    fun launchBerhasil_tidakMenampilkanModeAman() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("MusicToday belum bisa memuat musik").assertDoesNotExist()
        composeRule.onNodeWithText("Beranda").assertIsDisplayed()
    }
}
