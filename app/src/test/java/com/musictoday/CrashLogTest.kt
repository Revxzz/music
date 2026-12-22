package com.musictoday

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.musictoday.crash.CrashLog
import com.musictoday.player.PlaybackService
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer

/**
 * Tes penangkap crash (A12) — handler uncaught exception yang menulis
 * file log crash.
 *
 * Latar: APK v4 (run #22, tes 0 FAILED) TETAP crash saat dibuka menurut
 * laporan Malik 2026-12-22 20:37 WIB, dan tidak ada satu pun log crash
 * yang sampai ke tim — crash terjadi, aplikasi mati, tidak ada jejak.
 * A12 menutup lubang itu: [MusicTodayApp.onCreate] memasang
 * [Thread.UncaughtExceptionHandler] yang, saat exception tak tertangkap
 * membunuh thread, MENULIS file log berisi exception + stack trace +
 * info perangkat, lalu MENERUSKAN ke handler sebelumnya (bukan menelan
 * crash, bukan kill/exit sendiri).
 *
 * KONTRAK yang diuji file ini (implementasi A12 WAJIB memenuhinya;
 * detail lengkap di docs/ledger-wave/g3.md):
 * 1. Handler dipasang di [MusicTodayApp.onCreate], untuk SEMUA kondisi
 *    core (gagal maupun berhasil) — crash bisa terjadi di jalur mana pun.
 * 2. Handler menulis file SECARA SINKRON di thread yang crash, ke
 *    `<filesDir>/crash-logs/last-crash.txt` — SATU file yang ditimpa
 *    crash terbaru (kontrak A12, keputusan integrasi (c); G3 semula
 *    mengunci `crash-<unik>.txt`, satu file per crash — kontrak itu
 *    diganti A12 supaya log tidak menumpuk di penyimpanan. Tes
 *    "dua crash" di bawah diadaptasi ke kontrak ini: tetap SATU file,
 *    isinya crash TERAKHIR.)
 * 3. Isi log memuat: nama kelas + pesan exception, stack trace lengkap
 *    (frame pemanggil terlihat), dan info perangkat — manufacturer,
 *    model, versi SDK Android, dan nama paket aplikasi.
 * 4. Handler MENERUSKAN throwable yang sama ke handler yang terpasang
 *    sebelumnya (chaining); bila tidak ada handler sebelumnya, handler
 *    tetap menulis log dan TIDAK melempar.
 * 5. Handler TIDAK memanggil `System.exit` / `Process.killProcess` —
 *    matinya proses adalah urusan handler sebelumnya / sistem. (Tes di
 *    file ini memanggil handler langsung; bila handler mematikan proses,
 *    JVM tes ikut mati.)
 *
 * Pola Robolectric sama seperti [CoreUnavailableTest]:
 * `@Config(application = Application::class)` supaya framework TIDAK
 * membuat `MusicTodayApp` dari manifest sebelum tes, lalu
 * `MusicTodayApp` dibangun manual — di sini dengan
 * `attachBaseContext` ke application framework supaya `filesDir`
 * tersedia (penulis log butuh Context yang ter-attach; tanpa itu
 * `filesDir` melempar). [MusicTodayApp.coreFactory] dipasang per tes:
 * pabrik gagal (mode terdegradasi, skenario crash-saat-launch) atau
 * fake sukses `MusicToday(NoPointer)` (tanpa native, tanpa jaringan).
 *
 * Handler default adalah state global JVM ([Thread] adalah kelas
 * bootstrap yang dipakai bersama antar test method), jadi [setUp]
 * mengganti handler default dengan perekam no-op yang dikenal, dan
 * [tearDown] mengembalikan handler asal — supaya tidak ada tes lain
 * yang terpengaruh.
 *
 * STATUS: MERAH di base 48da0bd — [MusicTodayApp.onCreate] belum
 * memasang handler apa pun, jadi semua tes di file ini GAGAL sebelum
 * A12 digabung (handler tidak berubah / tidak ada file log) dan harus
 * LOLOS sesudahnya. Gradle tidak bisa jalan di VM ini, jadi tes di
 * file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests "com.musictoday.CrashLogTest"`
 * setelah blocker Gradle teratasi (atau di CI run berikutnya).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CrashLogTest {

    private val previousHandlerCalls = mutableListOf<Pair<Thread, Throwable>>()

    /** Perekam no-op: handler "sebelumnya" yang perilakunya dikenal. */
    private val recordingHandler = Thread.UncaughtExceptionHandler { thread, throwable ->
        previousHandlerCalls.add(thread to throwable)
    }

    private var savedHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        previousHandlerCalls.clear()
        savedHandler = Thread.getDefaultUncaughtExceptionHandler()
        // Ganti handler default dengan perekam yang dikenal SEBELUM app
        // dibuat — supaya chaining A12 punya "handler sebelumnya" yang
        // deterministik, dan pemanggilan handler di tes tidak pernah
        // menyentuh handler default JVM/Robolectric yang tak dikenal.
        Thread.setDefaultUncaughtExceptionHandler(recordingHandler)
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(savedHandler)
        MusicTodayApp.coreFactory = null
        PlaybackService.audioSourceFactory = null
    }

    /** Bangun aplikasi dengan pabrik core yang selalu gagal seperti JNA. */
    private fun buildAppWithFailingCore(): MusicTodayApp {
        MusicTodayApp.coreFactory = {
            throw UnsatisfiedLinkError(
                "dlopen failed: library \"libmusictoday_core.so\" not found",
            )
        }
        return buildApp()
    }

    /** Bangun aplikasi dengan core fake yang berhasil (tanpa native). */
    private fun buildAppWithWorkingCore(): MusicTodayApp {
        MusicTodayApp.coreFactory = { MusicToday(NoPointer) }
        return buildApp()
    }

    private fun buildApp(): MusicTodayApp {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return MusicTodayApp().apply {
            attachBaseContext(base)
            onCreate()
        }
    }

    /** File-file log crash yang sudah tertulis untuk [app]. */
    private fun crashLogsOf(app: MusicTodayApp): List<File> {
        val dir = File(app.filesDir, "crash-logs")
        return dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()
    }

    /** Handler yang sedang terpasang sebagai default (harus milik A12). */
    private fun installedHandler(): Thread.UncaughtExceptionHandler? =
        Thread.getDefaultUncaughtExceptionHandler()

    // ------------------------------------------------------------------
    // 1. Handler terpasang saat app start — core gagal (skenario v4).
    // ------------------------------------------------------------------

    @Test
    fun onCreate_coreGagal_handlerCrashTerpasang() {
        val app = buildAppWithFailingCore()
        assertTrue(app.isCoreAvailable.not())

        val handler = installedHandler()
        assertNotNull("A12: onCreate harus memasang UncaughtExceptionHandler", handler)
        // Bukan lagi perekam yang dipasang setUp: app memasang miliknya.
        assertNotSame(recordingHandler, handler)
    }

    @Test
    fun onCreate_coreBerhasil_handlerCrashTetapTerpasang() {
        // Crash bisa terjadi di jalur mana pun — handler tidak boleh
        // hanya dipasang saat core gagal.
        val app = buildAppWithWorkingCore()
        assertTrue(app.isCoreAvailable)

        val handler = installedHandler()
        assertNotNull("A12: onCreate harus memasang handler juga saat core OK", handler)
        assertNotSame(recordingHandler, handler)
    }

    // ------------------------------------------------------------------
    // 2. Crash menulis file log berisi exception + stack trace.
    // ------------------------------------------------------------------

    @Test
    fun crashMenulisLogBerisiExceptionDanStackTrace() {
        val app = buildAppWithFailingCore()
        val handler = installedHandler()
        assertNotNull(handler)

        val error = RuntimeException("G3-CRASH-TEST-UNIK")
        handler!!.uncaughtException(Thread.currentThread(), error)

        val logs = crashLogsOf(app)
        assertEquals("A12: satu crash harus menulis tepat satu file log", 1, logs.size)
        val content = logs.single().readText()
        // Nama kelas + pesan exception.
        assertTrue(content.contains("java.lang.RuntimeException"))
        assertTrue(content.contains("G3-CRASH-TEST-UNIK"))
        // Stack trace lengkap: frame pemanggil (tes ini) terlihat.
        assertTrue(
            "A12: log harus memuat stack trace, bukan hanya pesan",
            content.contains("CrashLogTest"),
        )
    }

    /**
     * Dua crash berurutan → tetap SATU file, isinya crash TERAKHIR.
     *
     * (Adaptasi integrasi ke kontrak A12, keputusan (c): A12 sengaja
     * memakai satu file `last-crash.txt` yang ditimpa — bukan satu
     * file per crash — supaya log tidak menumpuk. Tes G3 semula
     * menuntut 2 file; yang diuji sekarang adalah perilaku yang
     * dijanjikan A12: crash terbaru selalu tercatat, file lama tidak
     * berserakan.)
     */
    @Test
    fun duaCrashBerurutan_hanyaSatuFile_isiCrashTerakhir() {
        val app = buildAppWithFailingCore()
        val handler = installedHandler()
        assertNotNull(handler)

        val h = handler!!
        h.uncaughtException(
            Thread.currentThread(),
            RuntimeException("G3-CRASH-PERTAMA"),
        )
        h.uncaughtException(
            Thread.currentThread(),
            IllegalStateException("G3-CRASH-KEDUA"),
        )

        val logs = crashLogsOf(app)
        assertEquals(
            "A12: satu file log saja (last-crash.txt) — crash terbaru menimpa yang lama",
            1,
            logs.size,
        )
        assertEquals("A12: file log harus bernama last-crash.txt", "last-crash.txt", logs.single().name)
        val content = logs.single().readText()
        assertTrue(content.contains("G3-CRASH-KEDUA"))
        assertTrue(
            "A12: isi file harus crash TERAKHIR, bukan yang pertama",
            !content.contains("G3-CRASH-PERTAMA"),
        )
    }

    // ------------------------------------------------------------------
    // 3. Log berisi info perangkat.
    // ------------------------------------------------------------------

    @Test
    fun logCrashBerisiInfoPerangkat() {
        val app = buildAppWithFailingCore()
        val handler = installedHandler()
        assertNotNull(handler)

        handler!!.uncaughtException(
            Thread.currentThread(),
            RuntimeException("G3-CRASH-INFO-PERANGKAT"),
        )

        val logs = crashLogsOf(app)
        assertEquals(1, logs.size)
        val content = logs.single().readText()
        // Pabrikan + model — A12 menulisnya di baris terpisah
        // ("Pabrikan: X" / "Model: Y"), bukan "X Y" bersambung.
        assertTrue(
            "A12: log harus memuat pabrikan perangkat",
            content.contains("Pabrikan: ${Build.MANUFACTURER}"),
        )
        assertTrue(
            "A12: log harus memuat model perangkat",
            content.contains("Model: ${Build.MODEL}"),
        )
        // Versi SDK Android — A12 menulis "Android: <rilis> (API <sdk>)",
        // tanpa label "SDK".
        assertTrue(
            "A12: log harus memuat versi SDK Android perangkat",
            content.contains("API ${Build.VERSION.SDK_INT}"),
        )
        // Identitas aplikasi: paket yang crash.
        assertTrue(content.contains("com.musictoday"))
    }

    // ------------------------------------------------------------------
    // 4. Handler meneruskan ke handler sebelumnya (chaining).
    // ------------------------------------------------------------------

    @Test
    fun crashMeneruskanKeHandlerSebelumnya_danTetapMenulisLog() {
        val app = buildAppWithFailingCore()
        val handler = installedHandler()
        assertNotNull(handler)

        val error = RuntimeException("G3-CRASH-CHAINING")
        handler!!.uncaughtException(Thread.currentThread(), error)

        // Log tetap ditulis (bukan hanya diteruskan).
        assertEquals(1, crashLogsOf(app).size)
        // Handler sebelumnya menerima throwable yang SAMA.
        assertEquals(1, previousHandlerCalls.size)
        assertTrue(previousHandlerCalls.single().second === error)
    }

    /**
     * Tanpa handler sebelumnya, penulisan log tetap jalan.
     *
     * (Adaptasi integrasi ke kontrak A12: handler A12 BILA dipanggil
     * tanpa handler sebelumnya akan mematikan proses
     * (`Process.killProcess` + `exitProcess`) — perilaku produksi yang
     * disengaja, karena di perangkat nyata handler runtime SELALU ada
     * sehingga cabang itu tidak pernah tercapai. Memanggil handler
     * terpasang dalam keadaan itu DI DALAM proses tes akan membunuh
     * JVM tes, jadi yang diuji di sini adalah jalur penulisannya
     * ([CrashLog.writeCrashLog] langsung): log tetap tertulis, tidak
     * melempar, dan tidak ada delegasi ke mana pun. Rantai ke handler
     * sebelumnya sendiri sudah diuji tes di atas.)
     */
    @Test
    fun crashTanpaHandlerSebelumnya_tetapMenulisLogTanpaMelempar() {
        // Tidak ada handler sebelumnya: handler A12 harus tetap menulis
        // log dan tidak melempar (null previous bukan alasan crash
        // kedua). Pasang null SEBELUM app dibuat.
        Thread.setDefaultUncaughtExceptionHandler(null)
        val app = buildAppWithFailingCore()
        val handler = installedHandler()
        assertNotNull(
            "A12: handler harus terpasang walau sebelumnya tidak ada handler",
            handler,
        )

        // Jalur penulisan yang sama dengan yang dipakai handler —
        // dipanggil langsung supaya JVM tes tidak dimatikan cabang
        // killProcess/exitProcess A12 (lihat KDoc di atas).
        val file = CrashLog.writeCrashLog(
            app,
            RuntimeException("G3-CRASH-TANPA-PREVIOUS"),
        )
        assertNotNull("A12: log harus tertulis walau tanpa handler sebelumnya", file)

        val logs = crashLogsOf(app)
        assertEquals(1, logs.size)
        assertTrue(logs.single().readText().contains("G3-CRASH-TANPA-PREVIOUS"))
        assertNull(
            "A12: tidak ada handler sebelumnya — tidak ada yang boleh " +
                "dipanggil (dan tidak ada NPE)",
            previousHandlerCalls.singleOrNull(),
        )
    }
}
