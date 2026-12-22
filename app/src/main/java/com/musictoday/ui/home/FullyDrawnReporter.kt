package com.musictoday.ui.home

import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CancellationException

/**
 * Penjaga sinyal `Activity.reportFullyDrawn()` untuk TTFD cold start (E3, 2026-12-22).
 *
 * Dipakai [HomeScreen]: sekali saja per proses, saat Home pertama kali menampilkan
 * konten yang berhasil dimuat (Success / Empty), dan hanya SETELAH frame pertama
 * yang berisi konten itu benar-benar selesai digambar.
 *
 * Kenapa D4 (satu `withFrameNanos`) salah tempat: `withFrameNanos` kembali di
 * AWAL frame berikutnya — fase animasi Choreographer, SEBELUM frame itu
 * di-measure/layout/draw. Jadi satu tunggu berarti sinyal mendahului gambar
 * sampai satu frame (klaim di komentar D4 — "frame sudah diproduksi" — keliru).
 * Dua tunggu memperbaikinya: tunggu pertama kembali di awal frame N (frame yang
 * menggambar konten baru), tunggu kedua kembali di awal frame N+1, yaitu setelah
 * draw frame N selesai. Baru di titik itu `reportFullyDrawn()` dipanggil.
 *
 * Jaminan lain yang ditegakkan di sini (bukan di Composable, supaya bisa dites
 * unit murni tanpa Compose):
 * - Sekali saja: [reportIfReady] mengembalikan false pada panggilan berikutnya
 *   tanpa menunggu frame lagi.
 * - Bukan di jalur error: pemanggil hanya boleh memanggil dengan
 *   `isContentReady = true` untuk Success / Empty. Error TIDAK boleh melapor —
 *   layar error bukan konten yang berhasil tampil; melapor di sana akan
 *   mencatat "Fully drawn" untuk muat yang gagal dan menyembunyikan TTFD
 *   yang sebenarnya hilang dari batch ukur.
 * - Batal / gagal tidak menghabiskan jatah: bila coroutine dibatalkan saat
 *   menunggu frame (D4 menandai `reported = true` SEBELUM menunggu, jadi
 *   pembatalan menghilangkan sinyal selamanya), atau bila [report] sendiri
 *   melempar, flag tetap false sehingga percobaan berikutnya (mis. state
 *   berubah lalu LaunchedEffect jalan lagi) masih bisa melapor.
 *   `CancellationException` dari penunggu frame diteruskan apa adanya.
 *
 * @param awaitNextFrame menunggu satu frame berikutnya; default
 *   `withFrameNanos {}` (jam frame Compose — hanya boleh dipakai dari
 *   coroutine yang punya MonotonicFrameClock, mis. LaunchedEffect).
 * @param report memanggil `Activity.reportFullyDrawn()`; di tes diganti
 *   penghitung.
 * @param onReportError dipanggil bila [report] melempar (default diam —
 *   sinyal ukur tidak boleh merusak layar; sengaja BUKAN `android.util.Log`
 *   supaya kelas ini tetap bisa dites unit JVM murni).
 */
class FullyDrawnReporter(
    private val awaitNextFrame: suspend () -> Unit = { withFrameNanos { } },
    private val report: () -> Unit,
    private val onReportError: (Exception) -> Unit = {},
) {
    private var reported = false

    /**
     * Laporkan fully-drawn bila [isContentReady] dan belum pernah melapor.
     *
     * @return true bila [report] dipanggil; false bila sudah pernah melapor,
     *   konten belum siap, atau [report] melempar.
     */
    suspend fun reportIfReady(isContentReady: Boolean): Boolean {
        if (reported || !isContentReady) return false
        // Frame N menggambar konten baru; frame N+1 memastikan draw frame N
        // sudah selesai. Pembatalan di sini melempar sebelum flag disentuh.
        awaitNextFrame()
        awaitNextFrame()
        if (reported) return false
        reported = true
        try {
            report()
        } catch (e: CancellationException) {
            reported = false
            throw e
        } catch (e: Exception) {
            reported = false
            onReportError(e)
            return false
        }
        return true
    }
}
