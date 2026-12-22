package com.musictoday.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes wiring B7: tombol Unduh → [DownloadWorker.enqueue] → WorkManager.
 *
 * Sebelum B7, `enqueue()` memanggil `WorkManager.getInstance()` tanpa
 * perlindungan: bila WorkManager tidak ter-init, tap Unduh melempar
 * IllegalStateException dan crash aplikasi sebelum worker berjalan.
 * Kini enqueue() mengembalikan Boolean (false bila init gagal) dan
 * PlayerScreen menampilkan pesan ramah dari nilai itu.
 *
 * Tes ini membuktikan jalur sukses terpanggil saat runtime (L4):
 * enqueue() true DAN satu pekerjaan unik `download-<songId>` tercatat
 * ENQUEUED di WorkManager. WorkManager di-init lewat TestInitHelper
 * (executor sinkron) supaya penjadwalan deterministik di tes.
 */
@RunWith(RobolectricTestRunner::class)
class DownloadEnqueueTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    @Test
    fun enqueue_menjadwalkanPekerjaanUnikDanMengembalikanTrue() {
        val ok = DownloadWorker.enqueue(context, SONG_ID, null)

        assertTrue(ok)
        val infos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(DownloadWorker.WORK_NAME_PREFIX + SONG_ID)
            .get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
        assertTrue(infos.single().tags.contains("download"))
    }

    @Test
    fun enqueue_tapGanda_tidakMenduplikatPekerjaan() {
        assertTrue(DownloadWorker.enqueue(context, SONG_ID, null))
        assertTrue(DownloadWorker.enqueue(context, SONG_ID, null))

        val infos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(DownloadWorker.WORK_NAME_PREFIX + SONG_ID)
            .get()
        assertEquals(1, infos.size)
    }

    companion object {
        const val SONG_ID = "abc123"
    }
}
