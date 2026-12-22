package com.musictoday.player

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.musictoday.data.local.DownloadStatus
import com.musictoday.data.local.MusicDatabase
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/**
 * Tes DownloadWorker (perbaikan I8 — sebelumnya 0 tes).
 *
 * Fix pass 2026-12-20 (N5): worker memakai ekstensi dari
 * [DownloadUrlProvider.getDownloadUrlWithExtension] untuk nama file
 * (`.opus` untuk stream proxy, `.mp3` untuk file resolve server) —
 * tes baru di bawah mengunci perilaku itu, termasuk resume file
 * parsial `.mp3` dan kegagalan provider sebelum upsert.
 * Tes-tes lama tetap memakai provider default (object expression yang
 * mengembalikan `FAKE_URL`) yang mengembalikan ekstensi `"opus"` lewat
 * implementasi default — sekaligus mengunci kompatibilitas mundur
 * interface. Catatan: `DownloadUrlProvider` adalah interface biasa
 * (bukan `fun interface`), jadi konversi SAM (`DownloadUrlProvider
 * { FAKE_URL }`) TIDAK kompil di sini — provider default memakai
 * `object : DownloadUrlProvider { ... }` (perbaikan A1, 2026-12-21).
 *
 * BELUM TERVERIFIKASI: tidak bisa dieksekusi di VM ini (Gradle memicu
 * approval yang timeout, lihat LEDGER.md blocker). Ditulis dengan pola
 * standar Robolectric + TestListenableWorkerBuilder + Room in-memory +
 * interceptor OkHttp sebagai server fake (tanpa MockWebServer).
 * Jalankan dengan: `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.player.DownloadWorkerTest"` setelah blocker Gradle
 * teratasi.
 *
 * Butuh dep tes baru: `androidx.work:work-testing` (ditambahkan di
 * app/build.gradle.kts bersamaan dengan file ini).
 */
@RunWith(RobolectricTestRunner::class)
class DownloadWorkerTest {

    private lateinit var context: Context
    private lateinit var db: MusicDatabase

    /** 5 byte "lagu" fake; resume memakai 2 byte pertama sebagai parsial. */
    private val fullBytes = byteArrayOf(1, 2, 3, 4, 5)
    private val partialBytes = byteArrayOf(1, 2)
    private val remainingBytes = byteArrayOf(3, 4, 5)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun targetFile(songId: String = SONG_ID, extension: String = "opus"): File =
        File(File(context.filesDir, DownloadWorker.DOWNLOADS_DIR), "$songId.$extension")

    /** Provider yang mengembalikan ekstensi eksplisit (N5) tanpa memanggil jaringan. */
    private fun providerWithExtension(extension: String): DownloadUrlProvider =
        object : DownloadUrlProvider {
            override fun getDownloadUrl(songId: String): String = FAKE_URL
            override fun getDownloadUrlWithExtension(songId: String): Pair<String, String> =
                FAKE_URL to extension
        }

    /** Client fake: interceptor menjawab tanpa jaringan nyata. */
    private fun fakeClient(answer: (chain: Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(answer).build()

    private fun response(
        chain: Interceptor.Chain,
        code: Int,
        body: ByteArray,
        contentRange: String? = null,
    ): Response {
        val builder = Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 206) "Partial Content" else "OK")
            .body(body.toResponseBody("audio/opus".toMediaType()))
        if (contentRange != null) builder.header("Content-Range", contentRange)
        return builder.build()
    }

    private fun buildWorker(
        client: OkHttpClient,
        provider: DownloadUrlProvider = object : DownloadUrlProvider {
            override fun getDownloadUrl(songId: String): String = FAKE_URL
        },
        runAttemptCount: Int = 0,
        onDownloaded: (suspend (songId: String, filePath: String) -> Unit)? = null,
    ): DownloadWorker {
        val data = Data.Builder()
            .putString(DownloadWorker.KEY_SONG_ID, SONG_ID)
            .putString(DownloadWorker.KEY_SONG_TITLE, "Lagu Tes")
            .putString(DownloadWorker.KEY_SONG_ARTIST, "Artis Tes")
            .build()
        return TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(data)
            .setRunAttemptCount(runAttemptCount)
            .setWorkerFactory(
                DownloadWorker.Factory(db, provider, client, onDownloaded)
            )
            .build()
    }

    @Test
    fun doWork_mengunduhSampaiSelesai_danMenandaiTerunduh() = runBlocking {
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals(fullBytes.toList(), targetFile().readBytes().toList())
        val row = db.downloadDao().getBySongId(SONG_ID)
        assertEquals(DownloadStatus.COMPLETED, row?.status)
        assertEquals(100, row?.progress)
        assertTrue(db.songDao().getById(SONG_ID)?.isDownloaded == true)
    }

    @Test
    fun doWork_resumeDariFileParsial() = runBlocking {
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        var seenRange: String? = null
        val client = fakeClient { chain ->
            seenRange = chain.request().header("Range")
            assertEquals("bytes=2-", seenRange)
            response(chain, 206, remainingBytes, "bytes 2-4/5")
        }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals("bytes=2-", seenRange)
        assertEquals(fullBytes.toList(), file.readBytes().toList())
        assertEquals(DownloadStatus.COMPLETED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_serverAbaikanRange_mulaiDariNol() = runBlocking {
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        // Server mengabaikan Range (200, bukan 206): worker harus menghapus
        // parsial dan mulai dari nol — file akhir = body penuh, bukan 7 byte.
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals(fullBytes.toList(), file.readBytes().toList())
    }

    @Test
    fun doWork_httpGagal_menghapusFileDanMencatatFailed() = runBlocking {
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val client = fakeClient { chain -> response(chain, 404, ByteArray(0)) }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertFalse(file.exists())
        assertEquals(DownloadStatus.FAILED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    // ---- N5: ekstensi file mengikuti format yang diunduh ----

    @Test
    fun doWork_providerMp3_menyimpanSebagaiMp3_danMencatatPathMp3() = runBlocking {
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(client, providerWithExtension("mp3")).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        // File MP3 JANGAN tersimpan berekstensi .opus — pemutar lokal
        // bisa gagal membukanya. Path .mp3 juga yang dicatat
        // markDownloaded (downloadedPath di tabel songs).
        val mp3File = targetFile(extension = "mp3")
        assertEquals(fullBytes.toList(), mp3File.readBytes().toList())
        assertFalse(targetFile(extension = "opus").exists())
        assertTrue(db.songDao().getById(SONG_ID)?.isDownloaded == true)
        assertTrue(
            db.songDao().getById(SONG_ID)?.downloadedPath?.endsWith("$SONG_ID.mp3") == true
        )
        assertEquals(DownloadStatus.COMPLETED, db.downloadDao().getBySongId(SONG_ID)?.status)
        assertEquals("mp3", db.downloadDao().getBySongId(SONG_ID)?.quality)
    }

    @Test
    fun doWork_providerMp3_resumeDariParsialMp3() = runBlocking {
        // Resume memakai file parsial DENGAN ekstensi yang sama (.mp3):
        // parsial .opus dari percobaan lama tidak boleh ditempeli byte MP3.
        val file = targetFile(extension = "mp3").apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        var seenRange: String? = null
        val client = fakeClient { chain ->
            seenRange = chain.request().header("Range")
            assertEquals("bytes=2-", seenRange)
            response(chain, 206, remainingBytes, "bytes 2-4/5")
        }
        val result = buildWorker(client, providerWithExtension("mp3")).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals("bytes=2-", seenRange)
        assertEquals(fullBytes.toList(), file.readBytes().toList())
        assertFalse(targetFile(extension = "opus").exists())
        assertEquals(DownloadStatus.COMPLETED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_providerGagal_mencatatFailedDanMembersihkanParsial() = runBlocking {
        // Provider gagal saat resolusi URL (mis. download/v3 tanpa URL)
        // — terjadi SEBELUM upsert DOWNLOADING, jadi fail() harus tetap
        // mencatat baris FAILED dan menghapus parsial lama.
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val failingProvider = object : DownloadUrlProvider {
            override fun getDownloadUrl(songId: String): String =
                throw IllegalArgumentException("download/v3 tidak mengembalikan URL untuk $songId")
        }
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(client, failingProvider).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertFalse(file.exists())
        assertEquals(DownloadStatus.FAILED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_ioException_retryDanParsialTetapAda() = runBlocking {
        // C5-2: jaringan putus di tengah unduhan (IOException dari OkHttp)
        // — worker harus Result.retry() (bukan FAILED) dan file parsial
        // dipertahankan untuk resume di percobaan berikut; baris DB tetap
        // DOWNLOADING, bukan FAILED.
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val client = OkHttpClient.Builder()
            .addInterceptor { throw IOException("jaringan putus") }
            .build()
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Retry)
        assertTrue(file.exists())
        assertEquals(partialBytes.toList(), file.readBytes().toList())
        assertEquals(DownloadStatus.DOWNLOADING, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    // ---- B7: hardening jalur error unduhan ----

    @Test
    fun doWork_http503_retryDanParsialTetapAda() = runBlocking {
        // B7: HTTP 503 (sementara) — retry TERBATAS seperti IOException,
        // parsial dipertahankan untuk resume, baris tetap DOWNLOADING.
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val client = fakeClient { chain -> response(chain, 503, ByteArray(0)) }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Retry)
        assertTrue(file.exists())
        assertEquals(partialBytes.toList(), file.readBytes().toList())
        assertEquals(DownloadStatus.DOWNLOADING, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_http503_setelahBatasRetry_mencatatFailed() = runBlocking {
        // B7: retry TIDAK tanpa henti — percobaan ke-4 (runAttemptCount 3)
        // pada 503 yang sama berakhir FAILED dan parsial dihapus.
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val client = fakeClient { chain -> response(chain, 503, ByteArray(0)) }
        val result = buildWorker(client, runAttemptCount = 3).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertFalse(file.exists())
        assertEquals(DownloadStatus.FAILED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_http429_retryBukanFailedLangsung() = runBlocking {
        // B7: 429 (rate limit) juga sementara — Retry, bukan FAILED.
        val client = fakeClient { chain -> response(chain, 429, ByteArray(0)) }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Retry)
        assertEquals(DownloadStatus.DOWNLOADING, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_storagePenuh_gagalLangsungTanpaRetry() = runBlocking {
        // B7: ENOSPC saat menulis — FAILED langsung (bukan 3x retry sia-sia),
        // parsial dihapus (membebaskan ruang), baris FAILED.
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val client = OkHttpClient.Builder()
            .addInterceptor { throw IOException("write failed: ENOSPC (No space left on device)") }
            .build()
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertFalse(file.exists())
        assertEquals(DownloadStatus.FAILED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_providerMelemparError_mencatatFailedBukanCrash() = runBlocking {
        // B7: provider melempar Error (mis. UnsatisfiedLinkError bila .so
        // gagal dimuat) — sebelumnya lolos dari catch Exception dan membunuh
        // worker tanpa status; kini FAILED + parsial dibersihkan.
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val errorProvider = object : DownloadUrlProvider {
            override fun getDownloadUrl(songId: String): String =
                throw UnsatisfiedLinkError("libmusictoday_core.so gagal dimuat")
        }
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(client, errorProvider).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertFalse(file.exists())
        assertEquals(DownloadStatus.FAILED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_pencatatanSelesaiGagal_fileLengkapTetapAda() = runBlocking {
        // B7: byte sudah lengkap tapi markDownloaded gagal (DB rusak) —
        // file lengkap TIDAK dihapus (fail() lama akan menghapusnya),
        // baris FAILED tapi filePath + ukuran dipertahankan supaya
        // percobaan berikut bisa resume dari file lengkap itu.
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(
            client,
            onDownloaded = { _, _ -> throw IllegalStateException("DB rusak") },
        ).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        val file = targetFile()
        assertTrue(file.exists())
        assertEquals(fullBytes.toList(), file.readBytes().toList())
        val row = db.downloadDao().getBySongId(SONG_ID)
        assertEquals(DownloadStatus.FAILED, row?.status)
        assertEquals(file.absolutePath, row?.filePath)
        assertEquals(fullBytes.size.toLong(), row?.fileSize)
    }

    companion object {
        const val SONG_ID = "abc123"
        const val FAKE_URL = "https://example.com/dl"
    }
}
