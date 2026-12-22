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
    /**
     * B7: seam tes untuk pencatatan selesai ([LibraryRepository.markDownloaded]).
     * Null = jalur produksi. Tes memasang lambda yang melempar untuk membuktikan
     * kegagalan pencatatan tidak menghapus file lengkap dan tidak crash.
     */
    private val onDownloaded: (suspend (songId: String, filePath: String) -> Unit)? = null,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val songId = inputData.getString(KEY_SONG_ID)
            ?: return@withContext Result.failure()
        // B7: songId kosong tidak punya file/DB yang bermakna — gagalkan
        // langsung tanpa menulis baris ber-PK kosong.
        if (songId.isBlank()) return@withContext Result.failure()
        // ID YouTube hanya berisi [A-Za-z0-9_-]; saring sisanya demi keamanan path.
        // Dihitung di awal (B7) supaya jalur gagal sebelum provider pun bisa
        // membersihkan parsial lewat fail().
        val safeId = songId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        if (safeId.isBlank()) return@withContext Result.failure()

        val downloadsDir = File(applicationContext.filesDir, DOWNLOADS_DIR).apply { mkdirs() }
        // Perbaikan I9: pastikan baris `songs` ada SEBELUM `markDownloaded`
        // (UPDATE … WHERE id = :songId) dipanggil di akhir — tanpa baris itu
        // update mengenai 0 baris dan badge "terunduh" tidak pernah muncul.
        // Metadata dibawa dari pemanggil lewat createRequest(songId, song).
        // B7: insert metadata lagu TIDAK boleh crash worker bila DB
        // bermasalah (mis. disk penuh) — kegagalan di sini berakhir di
        // baris FAILED seperti jalur gagal lainnya, bukan exception
        // yang lolos dari doWork() tanpa jejak di tabel `downloads`.
        val songTitle = inputData.getString(KEY_SONG_TITLE)
        if (songTitle != null) {
            try {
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                return@withContext fail(
                    songId, File(downloadsDir, "$safeId.opus"), DownloadStatus.FAILED
                )
            }
        }

        // N5: resolusi URL + ekstensi dilakukan SEBELUM targetFile dihitung
        // dan SEBELUM upsert — targetFile dipakai untuk mengecek file
        // parsial (resume) dan path-nya dicatat markDownloaded, jadi
        // ekstensinya harus sudah diketahui di titik ini. Kegagalan
        // provider (mis. download/v3 tanpa URL) ditangani fail() seperti
        // dulu: file parsial lama (.opus, ekstensi lama) dibersihkan dan
        // status FAILED dicatat — lihat fail(): baris dibuat bila belum ada.
        // B7: provider bisa melempar Error juga (mis. UnsatisfiedLinkError
        // bila .so native gagal dimuat — Error, bukan Exception). Tangkap
        // Throwable supaya kegagalan itu berakhir di baris FAILED, bukan
        // crash worker. CancellationException tetap dilempar ulang.
        val (url, extension) = try {
            urlProvider.getDownloadUrlWithExtension(songId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return@withContext fail(songId, File(downloadsDir, "$safeId.opus"), DownloadStatus.FAILED)
        }
        val targetFile = File(downloadsDir, "$safeId.$extension")

        val startedAt = System.currentTimeMillis()
        val existing = try {
            db.downloadDao().getBySongId(songId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return@withContext fail(songId, targetFile, DownloadStatus.FAILED)
        }
        var downloadedSize = if (targetFile.exists()) targetFile.length() else 0L
        // B7: upsert awal juga dilindungi seperti insertIfAbsent di atas —
        // DB yang gagal di titik ini sebelumnya melempar keluar doWork()
        // tanpa status apa pun (baris macet / tidak ada).
        try {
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return@withContext fail(songId, targetFile, DownloadStatus.FAILED)
        }

        try {
            val requestBuilder = Request.Builder().url(url)
            if (downloadedSize > 0) {
                requestBuilder.header("Range", "bytes=$downloadedSize-")
            }
            val response = httpClient.newCall(requestBuilder.build()).execute()
            try {
                if (!response.isSuccessful) {
                    // B7: HTTP 429/5xx itu sementara (rate limit / server
                    // error) — retry TERBATAS seperti IOException jaringan
                    // (runAttemptCount < 3, backoff eksponensial di
                    // createRequest), parsial dipertahankan, baris tetap
                    // DOWNLOADING. 4xx lain (mis. 404) tetap FAILED
                    // langsung: mengulanginya tidak akan mengubah hasil.
                    if (isTransientHttp(response.code) &&
                        runAttemptCount < MAX_NETWORK_RETRIES
                    ) {
                        return@withContext Result.retry()
                    }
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
                                // B7: progres hanya kosmetik — kegagalan DB
                                // saat melaporkannya tidak boleh menggagalkan
                                // (dan menghapus parsial) unduhan yang sehat.
                                runCatching {
                                    reportProgress(songId, downloadedSize, totalSize)
                                }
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

            // B7: pencatatan selesai juga bisa gagal (DB bermasalah) —
            // file-nya SUDAH lengkap, jadi jangan hapus via fail().
            // Catat FAILED sambil mempertahankan file + path-nya: percobaan
            // berikut me-resume dari file lengkap itu dan mencoba mencatat
            // lagi. Tanpa ini, exception lolos dari doWork() tanpa status
            // (baris macet DOWNLOADING) padahal file sudah utuh di disk.
            try {
                onDownloaded?.invoke(songId, targetFile.absolutePath)
                    ?: LibraryRepository(db).markDownloaded(songId, targetFile.absolutePath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                runCatching {
                    val row = db.downloadDao().getBySongId(songId)
                    val size = targetFile.length()
                    db.downloadDao().upsert(
                        (row ?: DownloadEntity(songId = songId, startedAt = startedAt)).copy(
                            filePath = targetFile.absolutePath,
                            fileSize = size,
                            downloadedSize = size,
                            progress = 100,
                            status = DownloadStatus.FAILED,
                        ),
                    )
                }
                return@withContext Result.failure()
            }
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
            // B7: storage penuh (ENOSPC) BUKAN gangguan jaringan — retry
            // tidak akan membebaskan ruang, jadi FAILED langsung (parsial
            // dihapus fail(), membebaskan ruang; pengguna bisa coba lagi
            // setelah mengosongkan storage). Tanpa ini, unduhan yang
            // kehabisan disk di-retry 3x sia-sia sambil tetap DOWNLOADING.
            if (isStopped) {
                fail(songId, targetFile, DownloadStatus.CANCELLED)
            } else if (isStorageFull(e)) {
                fail(songId, targetFile, DownloadStatus.FAILED)
            } else if (runAttemptCount < MAX_NETWORK_RETRIES) {
                Result.retry()
            } else {
                fail(songId, targetFile, DownloadStatus.FAILED)
            }
        } catch (e: Throwable) {
            // B7: Error (mis. UnsatisfiedLinkError dari JNI di tengah
            // unduhan) sebelumnya lolos dari catch Exception dan membunuh
            // worker tanpa status — kini berakhir di FAILED seperti
            // kegagalan lain. CancellationException sudah ditangkap di
            // atas, jadi tidak tertelan di sini.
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
        // B7: baca/tulis DB di sini dilindungi runCatching — fail() adalah
        // jalur terakhir semua kegagalan; bila DB-nya sendiri yang rusak,
        // fail() tidak boleh melempar keluar doWork() (tanpa status) dan
        // tetap mengembalikan Result.failure().
        val existing = runCatching { db.downloadDao().getBySongId(songId) }.getOrNull()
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
            runCatching {
                db.downloadDao().upsert(
                    existing.copy(
                        filePath = null,
                        fileSize = 0L,
                        downloadedSize = 0L,
                        progress = 0,
                        status = status,
                    ),
                )
            }
        } else if (existing == null) {
            // N5: kegagalan terjadi sebelum baris DOWNLOADING di-upsert —
            // provider gagal saat resolusi URL (doWork memanggil provider
            // sebelum upsert agar ekstensi diketahui dulu). Tanpa cabang
            // ini kegagalan itu hilang tanpa jejak di tabel `downloads`,
            // padahal dulu (provider dipanggil sesudah upsert) barisnya
            // selalu tercatat FAILED. Unduhan yang sudah COMPLETED tidak
            // pernah sampai ke sini (cabang `complete` di atas).
            runCatching {
                db.downloadDao().upsert(
                    DownloadEntity(songId = songId, status = status),
                )
            }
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
     * B7: HTTP sementara — rate limit / galat server; layak retry terbatas.
     * 4xx lain (mis. 404) permanen untuk URL itu dan langsung FAILED.
     */
    private fun isTransientHttp(code: Int): Boolean = code == 429 || code in 500..599

    /**
     * B7: storage penuh — IOException dari OkHttp/FileOutputStream yang
     * rantai cause-nya menyebut ENOSPC / "No space left on device".
     * Bukan gangguan jaringan: retry tidak membebaskan ruang.
     */
    private fun isStorageFull(e: Throwable): Boolean {
        var current: Throwable? = e
        while (current != null) {
            val message = current.message.orEmpty()
            if ("ENOSPC" in message || "No space left on device" in message) return true
            current = current.cause
        }
        return false
    }

    /**
     * Factory untuk injeksi [MusicDatabase] + [DownloadUrlProvider] (wiring Task 5).
     * `httpClient` bisa di-injeksi (default [DEFAULT_CLIENT]) agar tes bisa
     * memakai client fake tanpa jaringan (perbaikan I8, putaran revisi 1).
     * `onDownloaded` seam tes B7 (lihat konstruktor worker).
     */
    class Factory(
        private val db: MusicDatabase,
        private val urlProvider: DownloadUrlProvider,
        private val httpClient: OkHttpClient = DEFAULT_CLIENT,
        private val onDownloaded: (suspend (songId: String, filePath: String) -> Unit)? = null,
    ) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker? {
            return if (workerClassName == DownloadWorker::class.java.name) {
                DownloadWorker(appContext, workerParameters, db, urlProvider, httpClient, onDownloaded)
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

        /**
         * Antrekan unduhan satu lagu; bila sudah antre/berjalan, jangan duplikat.
         *
         * B7: mengembalikan false (bukan crash) bila WorkManager tidak bisa
         * dipakai — mis. `WorkManager.getInstance` melempar
         * IllegalStateException karena aplikasi bukan Configuration.Provider
         * (init rusak). Pemanggil (PlayerScreen) menampilkan pesan ramah
         * dari nilai ini; tanpa ini, tap Unduh bisa crash aplikasi sebelum
         * worker sempat berjalan.
         */
        fun enqueue(context: Context, songId: String, song: Song? = null): Boolean {
            return try {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    WORK_NAME_PREFIX + songId,
                    ExistingWorkPolicy.KEEP,
                    createRequest(songId, song),
                )
                true
            } catch (e: Exception) {
                false
            }
        }
    }
}
