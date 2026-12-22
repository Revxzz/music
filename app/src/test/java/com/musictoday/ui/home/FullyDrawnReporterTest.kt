package com.musictoday.ui.home

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.resume

/**
 * Tes unit FullyDrawnReporter (E3, 2026-12-22).
 *
 * Membuktikan urutan pemanggilan `reportFullyDrawn` benar TANPA Compose /
 * perangkat: penunggu frame palsu ([GatedFrameClock]) hanya maju bila tes
 * melepas satu frame secara eksplisit, jadi tiap assertion di bawah
 * mengikat laporan ke jumlah frame yang sudah lewat.
 *
 * Aman dari hang runTest (lihat docs/TEST-HANG-RISK-E3-2026-12-22.md):
 * tidak ada thread nyata, `delay`, jaringan, atau `advanceUntilIdle` —
 * semua suspensi digerakkan manual oleh tes lewat continuation, dan tiap
 * job yang diluncurkan di-`join`/dibatalkan eksplisit sebelum tes selesai.
 * Tes ini dieksekusi di CI GitHub Actions (Gradle rusak di VM Muse).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FullyDrawnReporterTest {

    /** Penunggu frame palsu: tiap panggilan menahan sampai tes melepasnya. */
    private class GatedFrameClock {
        private val menunggu = mutableListOf<CancellableContinuation<Unit>>()
        var panggilan = 0
            private set

        suspend fun awaitNextFrame() {
            panggilan++
            suspendCancellableCoroutine<Unit> { cont -> menunggu += cont }
        }

        /** Lepas SATU frame yang sedang ditahan (yang masih aktif). */
        fun lepasSatuFrame() {
            val idx = menunggu.indexOfFirst { it.isActive }
            check(idx >= 0) { "tidak ada frame yang sedang ditunggu" }
            menunggu.removeAt(idx).resume(Unit)
        }

        fun frameTertahan() = menunggu.count { it.isActive }
    }

    private class Harness(
        val jam: GatedFrameClock = GatedFrameClock(),
        var lemparSaatLapor: Boolean = false,
    ) {
        var laporan = 0
        var errorLapor: Exception? = null
        val reporter = FullyDrawnReporter(
            awaitNextFrame = jam::awaitNextFrame,
            report = {
                if (lemparSaatLapor) throw IllegalStateException("report gagal")
                laporan++
            },
            onReportError = { errorLapor = it },
        )
    }

    /**
     * Inti E3: SATU frame belum cukup — laporan baru keluar setelah frame
     * KEDUA dilepas (frame N menggambar konten, frame N+1 memastikan draw
     * frame N selesai). Inilah yang dibuktikan salah dari D4.
     */
    @Test
    fun melaporHanyaSetelahDuaFrame() = runTest {
        val h = Harness()
        var hasil: Boolean? = null
        val job = backgroundScope.launch { hasil = h.reporter.reportIfReady(true) }
        runCurrent()
        assertEquals("menunggu frame pertama", 1, h.jam.panggilan)
        assertEquals("belum ada laporan sebelum frame", 0, h.laporan)

        h.jam.lepasSatuFrame() // frame N: konten digambar
        runCurrent()
        assertEquals("menunggu frame kedua", 2, h.jam.panggilan)
        assertEquals("D4 salah di sini: satu frame belum boleh melapor", 0, h.laporan)

        h.jam.lepasSatuFrame() // frame N+1: draw frame N selesai
        runCurrent()
        assertEquals(1, h.laporan)
        assertTrue(hasil == true)
        job.join()
    }

    /** Error tidak melapor, tidak menunggu frame, dan tidak menghabiskan jatah. */
    @Test
    fun errorTidakMelaporDanTidakMenghabiskanJatah() = runTest {
        val h = Harness()
        assertFalse(h.reporter.reportIfReady(false))
        assertEquals(0, h.laporan)
        assertEquals("jalur error tidak boleh menunggu frame", 0, h.jam.panggilan)

        // Sukses sesudah error tetap bisa melapor sekali.
        var hasil: Boolean? = null
        val job = backgroundScope.launch { hasil = h.reporter.reportIfReady(true) }
        runCurrent()
        h.jam.lepasSatuFrame()
        runCurrent()
        assertEquals(0, h.laporan)
        h.jam.lepasSatuFrame()
        runCurrent()
        assertEquals(1, h.laporan)
        assertTrue(hasil == true)
        job.join()
    }

    /** Panggilan kedua langsung false tanpa menunggu frame dan tanpa laporan ke-2. */
    @Test
    fun hanyaMelaporSekali() = runTest {
        val h = Harness()
        var hasil: Boolean? = null
        val job = backgroundScope.launch { hasil = h.reporter.reportIfReady(true) }
        runCurrent()
        h.jam.lepasSatuFrame()
        runCurrent()
        h.jam.lepasSatuFrame()
        runCurrent()
        assertTrue(hasil == true)
        assertEquals(1, h.laporan)
        job.join()

        assertFalse(h.reporter.reportIfReady(true))
        assertEquals("tidak ada laporan kedua", 1, h.laporan)
        assertEquals("panggilan kedua tidak menunggu frame", 2, h.jam.panggilan)
    }

    /**
     * Regresi D4: flag dulu disetel SEBELUM menunggu frame, jadi bila efek
     * dibatalkan saat menunggu, sinyal hilang selamanya. Di sini pembatalan
     * tidak menghabiskan jatah — percobaan berikutnya tetap melapor.
     */
    @Test
    fun dibatalkanSaatMenungguFrame_tidakMenghabiskanJatah() = runTest {
        val h = Harness()
        val job = backgroundScope.launch { h.reporter.reportIfReady(true) }
        runCurrent()
        assertEquals(1, h.jam.frameTertahan())
        job.cancel()
        job.join()
        assertEquals("batal sebelum lapor", 0, h.laporan)

        var hasil: Boolean? = null
        val job2 = backgroundScope.launch { hasil = h.reporter.reportIfReady(true) }
        runCurrent()
        assertEquals(1, h.jam.frameTertahan())
        h.jam.lepasSatuFrame()
        runCurrent()
        assertEquals(0, h.laporan)
        h.jam.lepasSatuFrame()
        runCurrent()
        assertEquals(1, h.laporan)
        assertTrue(hasil == true)
        job2.join()
    }

    /** `report` yang melempar tidak menghabiskan jatah dan dilaporkan ke callback. */
    @Test
    fun reportGagal_tidakMenghabiskanJatah() = runTest {
        val h = Harness(lemparSaatLapor = true)
        var hasil: Boolean? = null
        val job = backgroundScope.launch { hasil = h.reporter.reportIfReady(true) }
        runCurrent()
        h.jam.lepasSatuFrame()
        runCurrent()
        h.jam.lepasSatuFrame()
        runCurrent()
        assertFalse(hasil == true)
        assertEquals(0, h.laporan)
        assertTrue(h.errorLapor is IllegalStateException)
        job.join()

        h.lemparSaatLapor = false
        val job2 = backgroundScope.launch { hasil = h.reporter.reportIfReady(true) }
        runCurrent()
        h.jam.lepasSatuFrame()
        runCurrent()
        h.jam.lepasSatuFrame()
        runCurrent()
        assertTrue(hasil == true)
        assertEquals(1, h.laporan)
        job2.join()
    }
}
