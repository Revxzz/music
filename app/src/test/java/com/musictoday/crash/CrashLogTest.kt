package com.musictoday.crash

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes penangkap crash dalam aplikasi [CrashLog] (A12, 2026-12-22).
 *
 * Latar: APK v4 crash saat dibuka tanpa logcat, jadi penyebabnya tidak
 * bisa didiagnosis. [CrashLog] harus membuktikan: exception terakhir +
 * stack trace lengkap + info perangkat tertulis ke SATU file log, nilai
 * sensitif (token) disensor, handler meneruskan ke handler sebelumnya
 * (perilaku crash tidak berubah), dan log bisa dibagikan lewat Intent
 * share biasa — semuanya tanpa perangkat dan tanpa library baru.
 *
 * BELUM TERVERIFIKASI: Gradle tidak bisa jalan di VM ini, jadi tes di
 * file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.crash.CrashLogTest"` setelah blocker Gradle teratasi
 * (atau di CI run berikutnya).
 */
@RunWith(RobolectricTestRunner::class)
class CrashLogTest {

    private lateinit var context: Context

    /** Handler default JVM sebelum tes — dipulihkan di [tearDown]
     *  supaya pemasangan handler oleh tes ini tidak bocor ke tes lain. */
    private var savedDefaultHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        savedDefaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        CrashLog.deleteCrashLog(context)
    }

    @After
    fun tearDown() {
        CrashLog.deleteCrashLog(context)
        Thread.setDefaultUncaughtExceptionHandler(savedDefaultHandler)
    }

    @Test
    fun writeCrashLog_menulisFile_denganStackTraceLengkapDanInfoPerangkat() {
        val cause = IllegalStateException("penyebab dalam")
        val error = RuntimeException("boom saat start", cause)

        val file = CrashLog.writeCrashLog(
            context,
            error,
            timestampMillis = 1_766_420_000_000L,
            threadName = "main",
        )

        assertNotNull(file)
        assertTrue(CrashLog.hasCrashLog(context))
        val content = CrashLog.readCrashLog(context)
        assertNotNull(content)
        // Exception + pesan + rantai cause (stackTraceToString).
        assertTrue(content!!.contains("java.lang.RuntimeException: boom saat start"))
        assertTrue(content.contains("IllegalStateException: penyebab dalam"))
        assertTrue(content.contains("Caused by:"))
        // Frame stack trace ikut tertulis (bukan hanya pesan).
        assertTrue(content.contains("CrashLogTest"))
        // Header: waktu, versi aplikasi, info perangkat, thread.
        assertTrue(content.contains("Versi aplikasi:"))
        assertTrue(content.contains("Model:"))
        assertTrue(content.contains("Android:"))
        assertTrue(content.contains("Thread: main"))
    }

    @Test
    fun writeCrashLog_menimpaLogLama_hanyaSatuFileYangTersimpan() {
        CrashLog.writeCrashLog(context, RuntimeException("crash pertama"))
        val second = CrashLog.writeCrashLog(context, RuntimeException("crash kedua"))

        assertNotNull(second)
        // Tetap satu file, berisi crash TERAKHIR saja.
        val dir = second!!.parentFile!!
        assertEquals(1, dir.listFiles()?.size)
        val content = CrashLog.readCrashLog(context)!!
        assertTrue(content.contains("crash kedua"))
        assertFalse(content.contains("crash pertama"))
    }

    @Test
    fun writeCrashLog_menyensorTokenDanKunciDiPesanException() {
        val error = RuntimeException(
            "gagal auth: token=abc123rahasia dan " +
                "Authorization: Bearer xyz987 serta api_key=key-555",
        )

        CrashLog.writeCrashLog(context, error)

        val content = CrashLog.readCrashLog(context)!!
        assertFalse(content.contains("abc123rahasia"))
        assertFalse(content.contains("xyz987"))
        assertFalse(content.contains("key-555"))
        assertTrue(content.contains("[REDACTED]"))
        // Pesan lain tetap terbaca — sensor hanya menutup nilainya.
        assertTrue(content.contains("gagal auth"))
    }

    @Test
    fun hasCrashLog_falseBilaBelumAda_danDeleteMenghapusFile() {
        assertFalse(CrashLog.hasCrashLog(context))
        assertNull(CrashLog.readCrashLog(context))
        assertNull(CrashLog.createShareIntent(context))

        CrashLog.writeCrashLog(context, RuntimeException("x"))
        assertTrue(CrashLog.hasCrashLog(context))

        assertTrue(CrashLog.deleteCrashLog(context))
        assertFalse(CrashLog.hasCrashLog(context))
        assertNull(CrashLog.readCrashLog(context))
    }

    @Test
    fun install_memasangHandler_menulisLogLaluMendelegasikanKeHandlerSebelumnya() {
        // Handler sebelumnya yang merekam pemanggilan — instalasi
        // CrashLog harus menangkapnya sebagai `previous` dan
        // meneruskan exception ke sana (perilaku crash tidak berubah).
        var delegated: Throwable? = null
        val previous = Thread.UncaughtExceptionHandler { _, throwable ->
            delegated = throwable
        }
        Thread.setDefaultUncaughtExceptionHandler(previous)
        CrashLog.install(context)

        val error = RuntimeException("crash di main thread")
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), error)

        // Log tertulis (sinkron, sebelum delegasi).
        assertTrue(CrashLog.hasCrashLog(context))
        assertTrue(CrashLog.readCrashLog(context)!!.contains("crash di main thread"))
        // Handler sebelumnya tetap dipanggil dengan throwable yang sama.
        assertEquals(error, delegated)
    }

    @Test
    fun install_idempotent_tidakMemasangDuaKali() {
        CrashLog.install(context)
        val first = Thread.getDefaultUncaughtExceptionHandler()
        CrashLog.install(context)

        assertEquals(first, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test
    fun createShareIntent_mengandungIsiLogSebagaiTeks() {
        CrashLog.writeCrashLog(context, RuntimeException("untuk dibagikan"))

        val intent = CrashLog.createShareIntent(context)

        assertNotNull(intent)
        assertEquals(Intent.ACTION_SEND, intent!!.action)
        assertEquals("text/plain", intent.type)
        assertEquals("Log crash MusicToday", intent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertTrue(
            intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("untuk dibagikan"),
        )
    }

    @Test
    fun formatCrashReport_murni_tanpaContext() {
        val report = CrashLog.formatCrashReport(
            timestampMillis = 1_766_420_000_000L,
            versionName = "1.0.0",
            versionCode = 1,
            device = CrashLog.DeviceInfo(
                manufacturer = "Google",
                brand = "google",
                model = "Pixel 9",
                device = "tokay",
                androidRelease = "15",
                sdkInt = 35,
            ),
            threadName = "main",
            throwable = RuntimeException("murni"),
        )

        assertTrue(report.contains("Versi aplikasi: 1.0.0 (1)"))
        assertTrue(report.contains("Model: Pixel 9"))
        assertTrue(report.contains("Android: 15 (API 35)"))
        assertTrue(report.contains("java.lang.RuntimeException: murni"))
    }
}
