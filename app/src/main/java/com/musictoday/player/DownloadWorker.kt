package com.musictoday.player

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.musictoday.data.local.DownloadEntity
import com.musictoday.data.local.DownloadStatus
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
import com.musictoday.data.local.Song
import com.musictoday.data.local.SongEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Menyediakan URL unduhan untuk satu lagu. Implementasi HTTP-nya (memanggil
 * `api/download/v3`, memilih format Opus 71 kbps) diserahkan ke wiring
 * Task 5; worker ini hanya memakai interface ini.
 */
interface DownloadUrlProvider {
    fun getDownloadUrl(songId: String): String

    /**
     * N5: URL unduhan + ekstensi file (tanpa titik, mis. `"opus"` /
     * `"mp3"`) — ekstensi harus cocok dengan format yang benar-benar
     * diunduh, karena [DownloadWorker] memakainya untuk nama file dan
     * pemutar lokal menolak file MP3 berekstensi `.opus` (dan sebaliknya).
     *
     * Implementasi default mengembalikan URL dari [getDownloadUrl]
     * dengan ekstensi `"opus"` (perilaku lama), supaya implementasi yang
     * sudah ada — fake tes, wiring lain — tidak rusak. Interface ini
     * tetap punya satu method abstrak, TETAPI karena ini interface biasa
     * (bukan `fun interface`), konversi SAM (`DownloadUrlProvider { url }`)
     * TIDAK kompil — pemakaian harus `object : DownloadUrlProvider { ... }`
     * (atau jadikan interface ini `fun interface` bila SAM diinginkan).
     * Implementasi yang tahu format sebenarnya ([RustDownloadUrlProvider])
     * meng-override method ini. Bila format tidak bisa diputuskan dari sumber URL,
     * default `.opus` yang dipakai — jangan menebak format dari URL
     * yang tidak memberi petunjuk.
     */
    fun getDownloadUrlWithExtension(songId: String): Pair<String, String> =
        getDownloadUrl(songId) to "opus"
}

/**
 * WorkManager [CoroutineWorker] untuk mengunduh satu lagu.
 *
 * - URL diambil dari [DownloadUrlProvider] (wiring Task 5).
 * - Unduhan memakai OkHttp + header `Range` sehingga bisa di-resume dari
 *   file parsial yang sudah ada (endpoint `api/download/stream` mendukung
 *   Range → 206, lihat API-CONTRACT.md § Download).
 * - File disimpan di `filesDir/downloads/<songId>.<ext>` — ekstensi
 *   diambil dari [DownloadUrlProvider.getDownloadUrlWithExtension]
 *   (perbaikan N5): `.opus` bila URL-nya stream proxy Opus 71 kbps,
 *   `.mp3` bila URL-nya file hasil resolve server. Ekstensi ikut
 *   menentukan file parsial yang di-resume, jadi unduhan MP3 tidak
 *   pernah menempel ke parsial Opus (atau sebaliknya).
 * - Sukses → [LibraryRepository.markDownloaded]; gagal / dibatalkan →
 *   file parsial dihapus dan status dicatat FAILED / CANCELLED.
 *
 * Worker ini butuh dependensi ([MusicDatabase], [DownloadUrlProvider]) yang
 * tidak bisa dibuat WorkManager default, jadi daftarkan [Factory] lewat
 * `Configuration.Provider` di Application (wiring Task 5).
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters,
    private val db: MusicDatabase,
    private val urlProvider: DownloadUrlProvider,
    private val httpClient: OkHttpClient = DEFAULT_CLIENT,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val songId = inputData.getString(KEY_SONG_ID)
            ?: return@withContext Result.failure()

        // Perbaikan I9: pastikan baris `songs` ada SEBELUM `markDownloaded`
        // (UPDATE … WHERE id = :songId) dipanggil di akhir — tanpa baris itu
        // update mengenai 0 baris dan badge "terunduh" tidak pernah muncul.
        // Metadata dibawa dari pemanggil lewat createRequest(songId, song).
        val songTitle = inputData.getString(KEY_SONG_TITLE)
        if (songTitle != null) {
            db.songDao().insertIfAbsent(
                SongEntity(
                    id = songId,
                    title = songTitle,
                    artistName = inputData.getString(KEY_SONG_ARTIST).orEmpty(),
                    albumName = inputData.getString(KEY_SONG_ALBUM).orEmpty(),
                    durationSeconds = inputData.getInt(KEY_SONG_DURATION, 0),
                    thumbnailUrl = inputData.getString(KEY_SONG_THUMBNAIL),
                )
            )
        }

        val downloadsDir = File(applicationContext.filesDir, DOWNLOADS_DIR).apply { mkdirs() }
        // ID YouTube hanya berisi [A-Za-z0-9_-]; saring sisanya demi keamanan path.
        val safeId = songId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }

        // N5: resolusi URL + ekstensi dilakukan SEBELUM targetFile dihitung
        // dan SEBELUM upsert — targetFile dipakai untuk mengecek file
        // parsial (resume) dan path-nya dicatat markDownloaded, jadi
        // ekstensinya harus sudah diketahui di titik ini. Kegagalan
        // provider (mis. download/v3 tanpa URL) ditangani fail() seperti
        // dulu: file parsial lama (.opus, ekstensi lama) dibersihkan dan
        // status FAILED dicatat — lihat fail(): baris dibuat bila belum ada.
        val (url, extension) = try {
            urlProvider.getDownloadUrlWithExtension(songId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext fail(songId, File(downloadsDir, "$safeId.opus"), DownloadStatus.FAILED)
        }
        val targetFile = File(downloadsDir, "$safeId.$extension")

        val startedAt = System.currentTimeMillis()
        val existing = db.downloadDao().getBySongId(songId)
        var downloadedSize = if (targetFile.exists()) targetFile.length() else 0L
        db.downloadDao().upsert(
            (existing ?: DownloadEntity(songId = songId, startedAt = startedAt)).copy(
                status = DownloadStatus.DOWNLOADING,
                downloadedSize = downloadedSize,
                progress = 0,
                // N5: label kualitas mengikuti format sebenarnya, bukan
                // lagi hardcode "opus" — file .mp3 berlabel "opus" sama
                // menyesatkannya dengan ekstensi yang salah.
                quality = extension,
            ),
        )

        try {
            val requestBuilder = Request.Builder().url(url)
            if (downloadedSize > 0) {
                requestBuilder.header("Range", "bytes=$downloadedSize-")
            }
            val response = httpClient.newCall(requestBuilder.build()).execute()
            try {
                if (!response.isSuccessful) {
                    return@withContext fail(songId, targetFile, DownloadStatus.FAILED)
                }
                val body = response.body
                    ?: return@withContext fail(songId, targetFile, DownloadStatus.FAILED)
                // Server mengabaikan Range (200, bukan 206): mulai dari nol.
                var rangeIgnored = false
                if (response.code == 200 && downloadedSize > 0) {
                    targetFile.delete()
                    downloadedSize = 0L
                    rangeIgnored = true
                }
                // FR3-11 B-4: validasi Content-Range pada resume 206 dan
                // normalisasi total tak diketahui (-1) jadi 0 (progres 0,
                // bukan lompat ke 100% di tengah jalan).
                var totalSize: Long
                if (response.code == 206) {
                    // "bytes <start>-<end>/<total>"; header hilang/rusak =
                    // tidak bisa divalidasi (perilaku lama), bukan gagal.
                    val contentRange = response.header("Content-Range")
                    val rangeTotal = contentRange
                        ?.substringAfter('/', "")?.toLongOrNull()
                    val rangeStart = contentRange
                        ?.substringAfter("bytes ", "")
                        ?.substringBefore('-')
                        ?.trim()?.toLongOrNull()
                    if (rangeStart != null && rangeStart != downloadedSize) {
                        if (rangeStart == 0L) {
                            // Server mengabaikan Range tapi menjawab 206
                            // dari awal: mulai segar, jangan append.
                            targetFile.delete()
                            downloadedSize = 0L
                            rangeIgnored = true
                        } else {
                            // Start tak cocok dan bukan 0: append akan
                            // merusak file — gagalkan daripada korup.
                            return@withContext fail(
                                songId,
                                targetFile,
                                DownloadStatus.FAILED,
                            )
                        }
                    }
                    totalSize = rangeTotal
                        ?: body.contentLength().takeIf { it >= 0 }
                            ?.let { downloadedSize + it }
                        ?: 0L
                } else {
                    totalSize = body.contentLength().takeIf { it >= 0 } ?: 0L
                }
                if (rangeIgnored) {
                    // M11: baris DB yang di-upsert di awal doWork() masih
                    // menyimpan downloadedSize/fileSize lama — upsert ulang
                    // segera setelah reset, jangan tunggu reportProgress
                    // berikutnya (tiap ~1 MB; file kecil tidak pernah sampai).
                    val row = db.downloadDao().getBySongId(songId)
                    if (row != null) {
                        db.downloadDao().upsert(
                            row.copy(downloadedSize = 0L, fileSize = totalSize, progress = 0),
                        )
                    }
                }

                val out = FileOutputStream(targetFile, downloadedSize > 0).buffered()
                try {
                    val input = body.byteStream().buffered()
                    try {
                        val buffer = ByteArray(8192)
                        var read: Int
                        var lastReportedBytes = downloadedSize
                        while (input.read(buffer).also { read = it } != -1) {
                            if (isStopped) {
                                return@withContext fail(
                                    songId,
                                    targetFile,
                                    DownloadStatus.CANCELLED,
                                )
                            }
                            out.write(buffer, 0, read)
                            downloadedSize += read
                            if (downloadedSize - lastReportedBytes >= PROGRESS_REPORT_BYTES) {
                                lastReportedBytes = downloadedSize
                                reportProgress(songId, downloadedSize, totalSize)
                            }
                        }
                    } finally {
                        input.close()
                    }
                    out.flush()
                } finally {
                    out.close()
                }
            } finally {
                response.close()
            }

            // Selesai: catat unduhan + tandai lagu sudah terunduh.
            LibraryRepository(db).markDownloaded(songId, targetFile.absolutePath)
            Result.success()
        } catch (e: CancellationException) {
            // FR3-11 B-2: sebelum lempar ulang, catat CANCELLED + hapus
            // parsial di konteks NonCancellable — tanpa ini baris DB macet
            // DOWNLOADING selamanya dan parsial tetap di disk. fail() di
            // sini hanya untuk efek samping DB/file; Result-nya dibuang
            // karena WorkManager mencatat pembatalan dari exception-nya.
            withContext(NonCancellable) {
                fail(songId, targetFile, DownloadStatus.CANCELLED)
            }
            // Perbaikan I10: jangan telan pembatalan coroutine — lempar ulang
            // agar WorkManager mencatat CANCELLED, bukan FAILED.
            throw e
        } catch (e: IOException) {
            // C5-2: jaringan putus di tengah unduhan (IOException dari
            // OkHttp) sebelumnya langsung fail() → FAILED terminal DAN
            // parsial dihapus — gangguan sesaat memaksa unduh ulang dari
            // nol. Sekarang: coba lagi TERBATAS (runAttemptCount < 3,
            // backoff eksponensial di createRequest) TANPA menghapus
            // parsial dan TANPA menandai FAILED — percobaan berikut
            // me-resolve URL baru (URL lama bisa kedaluwarsa) dan
            // me-resume dari parsial lewat header Range. Baris DB tetap
            // DOWNLOADING selama retry. Setelah batas habis, FAILED
            // seperti dulu. Pembatalan (isStopped) tetap CANCELLED.
            if (isStopped) {
                fail(songId, targetFile, DownloadStatus.CANCELLED)
            } else if (runAttemptCount < MAX_NETWORK_RETRIES) {
                Result.retry()
            } else {
                fail(songId, targetFile, DownloadStatus.FAILED)
            }
        } catch (e: Exception) {
            fail(songId, targetFile, if (isStopped) DownloadStatus.CANCELLED else DownloadStatus.FAILED)
        }
    }

    /** Perbarui progres di tabel `downloads` (dipanggil berkala saat mengunduh). */
    private suspend fun reportProgress(songId: String, downloadedSize: Long, totalSize: Long) {
        val existing = db.downloadDao().getBySongId(songId) ?: return
        val progress = if (totalSize > 0) {
            ((downloadedSize * 100) / totalSize).toInt().coerceIn(0, 100)
        } else {
            0
        }
        db.downloadDao().upsert(
            existing.copy(
                downloadedSize = downloadedSize,
                fileSize = totalSize,
                progress = progress,
                status = DownloadStatus.DOWNLOADING,
            ),
        )
    }

    /**
     * Gagal / dibatalkan: hapus file parsial (sesuai rencana — status kembali
     * ke "belum diunduh") dan catat statusnya di tabel `downloads`.
     *
     * M11: (1) `fileSize` ikut di-reset ke 0 bila file dihapus — baris DB
     * tidak boleh menyimpan ukuran total lama sementara `downloadedSize=0`.
     * (2) Unduhan yang SUDAH lengkap dan terverifikasi TIDAK dihapus:
     * percobaan re-download yang gagal HTTP tidak boleh menghancurkan file
     * bagus dari percobaan sebelumnya — baris COMPLETED dibiarkan utuh.
     */
    private suspend fun fail(songId: String, targetFile: File, status: String): Result {
        val existing = db.downloadDao().getBySongId(songId)
        // FR3-11 B-3: file lengkap yang dilindungi adalah file yang
        // dicatat baris DB (filePath), BUKAN tebakan targetFile pemanggil
        // — jalur gagal-provider memanggil fail() dengan tebakan ".opus",
        // sementara file lengkapnya bisa ".mp3": guard lama menimpa baris
        // COMPLETED jadi FAILED padahal file bagus tetap ada.
        val completeFile = existing?.filePath?.let { File(it) }
            ?.takeIf { it.exists() }
            ?: targetFile
        val complete = existing?.status == DownloadStatus.COMPLETED &&
            existing.fileSize > 0L &&
            completeFile.exists() &&
            completeFile.length() == existing.fileSize
        if (!complete) {
            runCatching { targetFile.delete() }
            // Parsial yatim ekstensi lain (mis. .mp3 saat tebakan .opus):
            // hapus semua "$safeId.*" di direktori yang sama. Guard
            // safeId kosong (S-07): tanpa guard, prefix "." akan
            // mencocokkan semua file bertitik.
            val stem = targetFile.name.substringBefore('.')
            if (stem.isNotBlank()) {
                targetFile.parentFile?.listFiles { f ->
                    f.isFile && f.name.startsWith("$stem.") && f != targetFile
                }?.forEach { runCatching { it.delete() } }
            }
        } else if (targetFile != completeFile) {
            // Lengkap via filePath, tapi targetFile menunjuk file lain
            // (tebakan ekstensi salah): itu parsial basi, bukan file bagus.
            runCatching { targetFile.delete() }
        }
        if (existing != null && !complete) {
            db.downloadDao().upsert(
                existing.copy(
                    filePath = null,
                    fileSize = 0L,
                    downloadedSize = 0L,
                    progress = 0,
                    status = status,
                ),
            )
        } else if (existing == null) {
            // N5: kegagalan terjadi sebelum baris DOWNLOADING di-upsert —
            // provider gagal saat resolusi URL (doWork memanggil provider
            // sebelum upsert agar ekstensi diketahui dulu). Tanpa cabang
            // ini kegagalan itu hilang tanpa jejak di tabel `downloads`,
            // padahal dulu (provider dipanggil sesudah upsert) barisnya
            // selalu tercatat FAILED. Unduhan yang sudah COMPLETED tidak
            // pernah sampai ke sini (cabang `complete` di atas).
            db.downloadDao().upsert(
                DownloadEntity(songId = songId, status = status),
            )
        }
        // BUG-SWEEP-B1 butir 24 (AUDIT-KOTLIN-DOWNLOAD B-5): fail() selalu
        // Result.failure() bahkan untuk CANCELLED — DB berkata CANCELLED
        // sementara WorkManager mencatat FAILED. Untuk pembatalan, lempar
        // CancellationException supaya CoroutineWorker mencatat CANCELLED
        // (DB sudah dicatat CANCELLED di atas). Aman terhadap perbaikan
        // FR3-11 B-2: catch CancellationException di doWork() memanggil
        // fail(CANCELLED) lalu melempar ulang — bila fail() melempar
        // duluan, hasilnya sama (pembatalan tetap sampai ke WorkManager).
        if (status == DownloadStatus.CANCELLED) {
            throw CancellationException("Unduhan $songId dibatalkan")
        }
        return Result.failure()
    }

    /**
     * Factory untuk injeksi [MusicDatabase] + [DownloadUrlProvider] (wiring Task 5).
     * `httpClient` bisa di-injeksi (default [DEFAULT_CLIENT]) agar tes bisa
     * memakai client fake tanpa jaringan (perbaikan I8, putaran revisi 1).
     */
    class Factory(
        private val db: MusicDatabase,
        private val urlProvider: DownloadUrlProvider,
        private val httpClient: OkHttpClient = DEFAULT_CLIENT,
    ) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker? {
            return if (workerClassName == DownloadWorker::class.java.name) {
                DownloadWorker(appContext, workerParameters, db, urlProvider, httpClient)
            } else {
                null
            }
        }
    }

    companion object {
        const val KEY_SONG_ID = "songId"
        const val KEY_SONG_TITLE = "songTitle"
        const val KEY_SONG_ARTIST = "songArtist"
        const val KEY_SONG_ALBUM = "songAlbum"
        const val KEY_SONG_DURATION = "songDurationSeconds"
        const val KEY_SONG_THUMBNAIL = "songThumbnailUrl"
        const val DOWNLOADS_DIR = "downloads"
        const val WORK_NAME_PREFIX = "download-"

        /** Laporkan progres ke DB tiap ~1 MB agar tidak membanjiri Room. */
        private const val PROGRESS_REPORT_BYTES = 1_048_576L

        /**
         * C5-2: jumlah retry maksimum untuk IOException di tengah unduhan
         * (runAttemptCount mulai 0 → 3x retry, 4x percobaan total).
         * Hanya IOException yang di-retry; HTTP gagal / provider gagal
         * tetap FAILED langsung.
         */
        private const val MAX_NETWORK_RETRIES = 3

        private val DEFAULT_CLIENT: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
        }

        /**
         * Metadata lagu ikut dibawa agar [doWork] bisa memastikan baris
         * `songs` ada sebelum `markDownloaded` (perbaikan I9). Bila `song`
         * null, worker tetap jalan tapi badge "terunduh" hanya muncul bila
         * baris lagu sudah ada dari pemutaran sebelumnya.
         */
        fun createRequest(songId: String, song: Song? = null): OneTimeWorkRequest {
            val dataBuilder = Data.Builder().putString(KEY_SONG_ID, songId)
            if (song != null) {
                dataBuilder.putString(KEY_SONG_TITLE, song.title)
                dataBuilder.putString(KEY_SONG_ARTIST, song.artistName)
                dataBuilder.putString(KEY_SONG_ALBUM, song.albumName)
                dataBuilder.putInt(KEY_SONG_DURATION, song.durationSeconds)
                song.thumbnailUrl?.let { dataBuilder.putString(KEY_SONG_THUMBNAIL, it) }
            }
            return OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(dataBuilder.build())
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresStorageNotLow(true)
                        .build(),
                )
                // C5-2: backoff eksponensial untuk Result.retry() saat
                // jaringan putus (10 dtk → 20 → 40); default WorkManager
                // juga 10 dtk eksponensial, ditulis eksplisit supaya
                // perilaku retry tidak bergantung pada default implisit.
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .addTag("download")
                .build()
        }

        /** Antrekan unduhan satu lagu; bila sudah antre/berjalan, jangan duplikat. */
        fun enqueue(context: Context, songId: String, song: Song? = null) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME_PREFIX + songId,
                ExistingWorkPolicy.KEEP,
                createRequest(songId, song),
            )
        }
    }
}
