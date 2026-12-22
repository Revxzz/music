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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/**
 * Tes hardening DownloadWorker (wave G6) — file BARU, tidak mengubah
 * DownloadWorkerTest.
 *
 * Menutup kasus yang belum tercakup:
 * - unduh gagal + retry: IOException pada percobaan TERAKHIR
 *   (runAttemptCount = 3) harus FAILED + parsial dihapus (bukan retry
 *   selamanya); retry di percobaan awal sudah tercakup tes lama.
 * - file unduhan hilang: baris COMPLETED tapi file dihapus dari disk —
 *   unduhan berikutnya harus mengunduh ulang sampai selesai; sebaliknya
 *   percobaan unduh ulang yang gagal karena PROVIDER melindungi file
 *   lengkap (guard M11 / B-3) — tapi yang gagal HTTP ternyata TIDAK
 *   (baris sudah jadi DOWNLOADING sebelum HTTP dipanggil), lihat tes
 *   doWork_unduhUlang_httpGagal_fileLengkapIkutDihapusDanFailed.
 * - resume 206 dengan Content-Range start tak cocok (bukan 0) harus
 *   gagal, bukan menempel byte korup; 206 tanpa Content-Range tetap
 *   lanjut memakai Content-Length.
 * - doWork tanpa songId gagal langsung.
 *
 * Worker TIDAK memakai harness runVmTest (bukan ViewModel — tidak ada
 * viewModelScope / pengamat while(true)); pola runBlocking +
 * TestListenableWorkerBuilder sama seperti DownloadWorkerTest.
 */
@RunWith(RobolectricTestRunner::class)
class DownloadWorkerHardeningTest {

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

    private fun providerWithExtension(extension: String): DownloadUrlProvider =
        object : DownloadUrlProvider {
            override fun getDownloadUrl(songId: String): String = FAKE_URL
            override fun getDownloadUrlWithExtension(songId: String): Pair<String, String> =
                FAKE_URL to extension
        }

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
        data: Data = Data.Builder()
            .putString(DownloadWorker.KEY_SONG_ID, SONG_ID)
            .putString(DownloadWorker.KEY_SONG_TITLE, "Lagu Tes")
            .putString(DownloadWorker.KEY_SONG_ARTIST, "Artis Tes")
            .build(),
    ): DownloadWorker {
        return TestListenableWorkerBuilder<DownloadWorker>(context)
            .setInputData(data)
            .setRunAttemptCount(runAttemptCount)
            .setWorkerFactory(
                DownloadWorker.Factory(db, provider, client)
            )
            .build()
    }

    /** Unduh sampai selesai sekali (prasyarat tes unduh-ulang / file hilang). */
    private suspend fun downloadSampaiSelesai(provider: DownloadUrlProvider? = null) {
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val worker = if (provider != null) buildWorker(client, provider) else buildWorker(client)
        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Success)
    }

    // ---- Unduh gagal + retry: batas percobaan ----

    @Test
    fun doWork_ioException_padaPercobaanTerakhir_gagalDanParsialDihapus() = runBlocking {
        // C5-2: IOException di-retry hanya bila runAttemptCount < 3.
        // Pada percobaan ke-4 (runAttemptCount = 3) jaringan putus harus
        // FAILED terminal dan parsial dihapus — bukan retry selamanya.
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val client = OkHttpClient.Builder()
            .addInterceptor { throw IOException("jaringan putus") }
            .build()
        val result = buildWorker(client, runAttemptCount = 3).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertFalse(file.exists())
        assertEquals(DownloadStatus.FAILED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    // ---- File unduhan hilang ----

    @Test
    fun doWork_fileLengkapHilang_diunduhUlangSampaiSelesai() = runBlocking {
        downloadSampaiSelesai()
        assertEquals(fullBytes.toList(), targetFile().readBytes().toList())
        assertEquals(DownloadStatus.COMPLETED, db.downloadDao().getBySongId(SONG_ID)?.status)

        // File lengkap dihapus dari disk di luar aplikasi (mis. user
        // bersih-bersih / file manager) sementara baris DB masih COMPLETED.
        assertTrue(targetFile().delete())
        assertFalse(targetFile().exists())

        // Unduhan berikutnya harus mengunduh ulang dari nol sampai selesai.
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals(fullBytes.toList(), targetFile().readBytes().toList())
        val row = db.downloadDao().getBySongId(SONG_ID)
        assertEquals(DownloadStatus.COMPLETED, row?.status)
        assertEquals(100, row?.progress)
        assertEquals(5L, row?.fileSize)
        assertTrue(db.songDao().getById(SONG_ID)?.isDownloaded == true)
    }

    @Test
    fun doWork_unduhUlang_httpGagal_fileLengkapIkutDihapusDanFailed() = runBlocking {
        downloadSampaiSelesai()

        // PERILAKU SEBENARNYA (bukan yang diklaim komentar M11 di fail()):
        // percobaan unduh ulang gagal HTTP (404) MENGHAPUS file lengkap
        // dan menandai FAILED. Penyebab: doWork() meng-upsert baris jadi
        // DOWNLOADING SEBELUM memanggil HTTP, jadi saat fail() berjalan
        // status baris sudah bukan COMPLETED dan guard "file lengkap
        // tidak dihapus" tidak berlaku — guard itu hanya melindungi
        // kegagalan provider (yang terjadi sebelum upsert, lihat tes
        // providerGagal di bawah). Tes ini mengunci perilaku sebenarnya;
        // bila H4 memutuskan guard M11 harus berlaku juga untuk HTTP,
        // produksi yang harus diperbaiki, bukan tes ini.
        val client = fakeClient { chain -> response(chain, 404, ByteArray(0)) }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertFalse(targetFile().exists())
        val row = db.downloadDao().getBySongId(SONG_ID)
        assertEquals(DownloadStatus.FAILED, row?.status)
        assertEquals(0L, row?.fileSize)
        assertEquals(0L, row?.downloadedSize)
    }

    @Test
    fun doWork_providerGagal_fileMp3LengkapTetapAda() = runBlocking {
        downloadSampaiSelesai(providerWithExtension("mp3"))
        val mp3File = targetFile(extension = "mp3")
        assertEquals(fullBytes.toList(), mp3File.readBytes().toList())

        // Provider gagal saat resolusi URL — fail() dipanggil dengan
        // tebakan ".opus", sementara file lengkapnya ".mp3" (guard B-3:
        // file lengkap dikenali lewat filePath di baris DB, bukan tebakan).
        val failingProvider = object : DownloadUrlProvider {
            override fun getDownloadUrl(songId: String): String =
                throw IllegalArgumentException("download/v3 tidak mengembalikan URL")
        }
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(client, failingProvider).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertTrue(mp3File.exists())
        assertEquals(fullBytes.toList(), mp3File.readBytes().toList())
        assertFalse(targetFile(extension = "opus").exists())
        assertEquals(DownloadStatus.COMPLETED, db.downloadDao().getBySongId(SONG_ID)?.status)
        assertEquals("mp3", db.downloadDao().getBySongId(SONG_ID)?.quality)
    }

    // ---- Resume 206: validasi Content-Range ----

    @Test
    fun doWork_resume206_startTidakCocok_gagalBukanKorup() = runBlocking {
        // Parsial 2 byte, server menjawab 206 dari byte 3 (bukan 2 dan
        // bukan 0): menempel byte itu akan merusak file — worker harus
        // gagal, bukan korup.
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val client = fakeClient { chain ->
            response(chain, 206, remainingBytes, "bytes 3-4/5")
        }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertFalse(file.exists())
        assertEquals(DownloadStatus.FAILED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    @Test
    fun doWork_resume206_tanpaContentRange_lanjutDenganContentLength() = runBlocking {
        // 206 tanpa header Content-Range (hilang/rusak): tidak bisa
        // divalidasi, perilaku lama — lanjut resume memakai
        // Content-Length sebagai total (2 + 3 = 5).
        val file = targetFile().apply {
            parentFile?.mkdirs()
            writeBytes(partialBytes)
        }
        val client = fakeClient { chain -> response(chain, 206, remainingBytes) }
        val result = buildWorker(client).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals(fullBytes.toList(), file.readBytes().toList())
        assertEquals(DownloadStatus.COMPLETED, db.downloadDao().getBySongId(SONG_ID)?.status)
    }

    // ---- Input tidak valid ----

    @Test
    fun doWork_tanpaSongId_gagalLangsung() = runBlocking {
        val client = fakeClient { chain -> response(chain, 200, fullBytes) }
        val result = buildWorker(client, data = Data.EMPTY).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        assertNull(db.downloadDao().getBySongId(SONG_ID))
    }

    companion object {
        const val SONG_ID = "abc123"
        const val FAKE_URL = "https://example.com/dl"
    }
}
