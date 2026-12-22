package com.musictoday.crash

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Penangkap crash dalam aplikasi (A12, 2026-12-22).
 *
 * Latar: APK v4 (run #22, tes 0 FAILED) TETAP crash saat dibuka menurut
 * laporan Malik 20:37 WIB — crash BUKAN (hanya) jalur native-load, dan
 * logcat belum ada. Tanpa log, penyebabnya tidak bisa didiagnosis dari
 * jarak jauh. Penangkap ini menulis exception/error terakhir +
 * stack trace lengkap + info perangkat ke satu file log, lalu pengguna
 * bisa membagikannya sendiri lewat Intent share biasa.
 *
 * Batasan yang disadari (bukan janji palsu):
 * - Hanya crash level-Java/Kotlin (uncaught exception/error di thread
 *   mana pun, termasuk main thread saat [MusicTodayApp.onCreate]).
 *   SIGSEGV native (mis. dari `.so`/JNA) TIDAK bisa ditangkap dari
 *   Java dan TIDAK akan tercatat di sini — bila v4 ternyata SIGSEGV,
 *   file log akan tetap kosong dan itu sendiri adalah sinyal.
 * - TIDAK ada kirim otomatis ke server: tidak ada endpoint, tidak ada
 *   library crash-reporting, tidak ada izin jaringan tambahan. Log
 *   hanya keluar dari perangkat bila pengguna menekan "Bagikan log".
 * - TIDAK ada data pribadi: isi log hanya waktu, versi aplikasi, info
 *   perangkat ([DeviceInfo]), nama thread, dan stack trace exception.
 *   Pesan exception yang kebetulan memuat token/kunci disensor
 *   ([SENSITIVE_VALUE_REGEX]) sebelum ditulis.
 * - Satu file saja ([LOG_FILE_NAME]): crash terbaru menimpa yang lama,
 *   jadi tidak ada akumulasi file log yang menggerogoti penyimpanan.
 * - Lokasi [File] di `filesDir/crash-logs/`, BUKAN `cacheDir`: cache
 *   bisa dihapus sistem saat penyimpanan menipis — tepat sebelum
 *   pengguna sempat membagikan log. `filesDir` privat aplikasi, tidak
 *   butuh izin, bertahan sampai uninstall/hapus data.
 */
object CrashLog {

    private const val TAG = "CrashLog"

    /** Subdirektori log di [Context.getFilesDir]. */
    const val LOG_DIR_NAME = "crash-logs"

    /** Satu-satunya file log: selalu berisi crash TERAKHIR. */
    const val LOG_FILE_NAME = "last-crash.txt"

    /**
     * Pola nilai sensitif yang disensor dari laporan sebelum ditulis:
     * `token=...`, `api_key: ...`, `Authorization: Bearer ...`,
     * `password=...`, `secret=...`. Mensensor NILAINYA saja (kunci
     * dipertahankan supaya barisnya tetap bisa dibaca), di seluruh
     * teks laporan termasuk pesan exception. Nama kelas/metode tidak
     * cocok dengan pola ini (butuh `=`/`:` + nilai), jadi stack trace
     * tidak rusak oleh sensor.
     */
    private val SENSITIVE_VALUE_REGEX =
        Regex("""(?i)(token|api[_-]?key|authorization|bearer|password|secret)\s*[=:]\s*[^\s,;]+""")

    /** Info perangkat yang ditulis ke log — tanpa nomor seri/IMEI/identitas pengguna. */
    data class DeviceInfo(
        val manufacturer: String,
        val brand: String,
        val model: String,
        val device: String,
        val androidRelease: String,
        val sdkInt: Int,
    )

    /** Kumpulkan [DeviceInfo] dari [Build] (tidak butuh izin apa pun). */
    fun collectDeviceInfo(): DeviceInfo = DeviceInfo(
        manufacturer = Build.MANUFACTURER,
        brand = Build.BRAND,
        model = Build.MODEL,
        device = Build.DEVICE,
        androidRelease = Build.VERSION.RELEASE,
        sdkInt = Build.VERSION.SDK_INT,
    )

    /**
     * Versi aplikasi dari PackageManager: (versionName, versionCode).
     * Gagal dibaca (mis. di tes) → ("unknown", -1), bukan crash.
     */
    @Suppress("DEPRECATION") // getPackageInfo(String, Int) + versionCode: API lama, masih benar di minSdk 24.
    fun getAppVersion(context: Context): Pair<String, Long> {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                info.versionCode.toLong()
            }
            (info.versionName ?: "unknown") to code
        } catch (e: Exception) {
            Log.w(TAG, "Versi aplikasi tidak bisa dibaca", e)
            "unknown" to -1L
        }
    }

    /**
     * Format laporan crash — fungsi murni (bisa dites tanpa Context):
     * header (waktu, versi, perangkat, thread) + stack trace lengkap
     * [Throwable.stackTraceToString] (sudah termasuk rantai `cause`).
     * Sensor nilai sensitif diterapkan terakhir, ke seluruh teks.
     */
    fun formatCrashReport(
        timestampMillis: Long,
        versionName: String,
        versionCode: Long,
        device: DeviceInfo,
        threadName: String?,
        throwable: Throwable,
    ): String {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            .format(Date(timestampMillis))
        val report = buildString {
            appendLine("MusicToday — log crash")
            appendLine("Waktu (zona waktu perangkat): $time")
            appendLine("Versi aplikasi: $versionName ($versionCode)")
            appendLine("Pabrikan: ${device.manufacturer}")
            appendLine("Merek: ${device.brand}")
            appendLine("Model: ${device.model}")
            appendLine("Perangkat: ${device.device}")
            appendLine("Android: ${device.androidRelease} (API ${device.sdkInt})")
            if (threadName != null) appendLine("Thread: $threadName")
            appendLine("--- Stack trace ---")
            append(throwable.stackTraceToString())
        }
        return SENSITIVE_VALUE_REGEX.replace(report) { match ->
            "${match.groupValues[1]}=[REDACTED]"
        }
    }

    /** File log crash (dibuat saat [writeCrashLog] dipanggil). */
    fun getCrashLogFile(context: Context): File =
        File(File(context.filesDir, LOG_DIR_NAME), LOG_FILE_NAME)

    /**
     * Tulis laporan [throwable] ke [getCrashLogFile] (menimpa log lama).
     * Dipanggil sinkron dari thread yang crash — file kecil (satu stack
     * trace), jadi penulisan tidak menunda matinya proses secara
     * berarti. Gagal tulis → `null` + Log.e, TIDAK PERNAH melempar.
     */
    fun writeCrashLog(
        context: Context,
        throwable: Throwable,
        timestampMillis: Long = System.currentTimeMillis(),
        threadName: String? = null,
    ): File? {
        return try {
            val (versionName, versionCode) = getAppVersion(context)
            val report = formatCrashReport(
                timestampMillis = timestampMillis,
                versionName = versionName,
                versionCode = versionCode,
                device = collectDeviceInfo(),
                threadName = threadName,
                throwable = throwable,
            )
            val file = getCrashLogFile(context)
            file.parentFile?.mkdirs()
            file.writeText(report)
            file
        } catch (e: Exception) {
            Log.e(TAG, "Gagal menulis log crash", e)
            null
        }
    }

    /** True bila ada file log crash yang tidak kosong. */
    fun hasCrashLog(context: Context): Boolean {
        val file = getCrashLogFile(context)
        return try {
            file.exists() && file.length() > 0
        } catch (e: Exception) {
            false
        }
    }

    /** Isi log crash, atau `null` bila tidak ada / gagal dibaca. */
    fun readCrashLog(context: Context): String? {
        return try {
            getCrashLogFile(context).takeIf { it.exists() }?.readText()
        } catch (e: Exception) {
            Log.w(TAG, "Log crash tidak bisa dibaca", e)
            null
        }
    }

    /** Hapus file log crash. False bila tidak ada file / gagal hapus. */
    fun deleteCrashLog(context: Context): Boolean {
        return try {
            getCrashLogFile(context).delete()
        } catch (e: Exception) {
            Log.w(TAG, "Log crash tidak bisa dihapus", e)
            false
        }
    }

    /**
     * Intent share biasa (ACTION_SEND, text/plain) berisi isi log —
     * tanpa FileProvider, tanpa izin: log dikirim sebagai teks, bukan
     * file. `null` bila tidak ada log. TIDAK memulai activity apa pun.
     */
    fun createShareIntent(context: Context): Intent? {
        val content = readCrashLog(context) ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Log crash MusicToday")
            putExtra(Intent.EXTRA_TEXT, content)
        }
    }

    /**
     * Bagikan log crash lewat chooser sistem. Mengembalikan false bila
     * tidak ada log atau tidak ada aplikasi yang bisa menerima share —
     * pemanggil tidak perlu menangani exception. File log SENGAJA
     * dipertahankan setelah dibagikan: bila pengguna membatalkan
     * chooser, log tetap ada dan bisa dibagikan lagi / dihapus dari
     * Library.
     */
    fun shareCrashLog(context: Context): Boolean {
        return try {
            val intent = createShareIntent(context) ?: return false
            val chooser = Intent.createChooser(intent, "Bagikan log crash")
            if (context !is Activity) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Tidak bisa membagikan log crash", e)
            false
        }
    }

    /**
     * Pasang penangkap crash sebagai default uncaught-exception handler.
     * Idempotent: bila sudah terpasang, tidak dipasang dua kali.
     *
     * Alur saat crash: tulis log dulu (sinkron, best-effort — penulisan
     * dibungkus try/catch [Throwable] supaya penangkap sendiri tidak
     * pernah melempar), lalu teruskan ke handler sebelumnya (di Android
     * itu handler runtime yang mematikan proses + menampilkan dialog
     * sistem seperti biasa). Perilaku crash TIDAK berubah bagi pengguna
     * — aplikasi tetap mati; yang bertambah hanya file lognya.
     *
     * Dipanggil [MusicTodayApp.onCreate] PALING AWAL (sebelum
     * konstruksi core native) supaya crash saat start — persis kasus
     * v4 — ikut tercatat. PlaybackService tidak perlu dipasang
     * terpisah: ia berjalan di proses yang sama.
     */
    fun install(context: Context) {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is CrashHandler) return
        Thread.setDefaultUncaughtExceptionHandler(
            CrashHandler(context.applicationContext, current),
        )
    }

    private class CrashHandler(
        private val appContext: Context,
        private val previous: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            try {
                writeCrashLog(appContext, throwable, threadName = thread.name)
            } catch (e: Throwable) {
                Log.e(TAG, "Penangkap crash gagal menulis log", e)
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                // Bukan kondisi normal di Android (runtime selalu
                // memasang handler): matikan proses supaya aplikasi
                // tidak menggantung dalam keadaan rusak.
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }
}
