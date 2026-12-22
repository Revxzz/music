package com.musictoday.player

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tes regresi C1-B4 ([RealSleepTimerScheduler]): `schedule()` dulu
 * memanggil `executor.schedule()` DI LUAR lock — `shutdown()` dari
 * thread lain bisa mematikan executor di antara pengambilan referensi
 * dan pemanggilan schedule() → `RejectedExecutionException`.
 *
 * BELUM DIEKSEKUSI di VM ini: Gradle tidak bisa jalan di VM ini
 * (socket Java→Java di loopback rusak — temuan 2026-12-21). Satu-satunya
 * pembuktian adalah CI GitHub Actions.
 */
class RealSleepTimerSchedulerRaceTest {

    @Test
    fun scheduleSetelahShutdown_membuatUlangExecutorDanBerjalan() {
        val scheduler = RealSleepTimerScheduler()
        scheduler.schedule(60_000L) {}
        scheduler.shutdown()

        // Executor dibuat ulang secara malas — timer tetap jalan.
        val latch = CountDownLatch(1)
        scheduler.schedule(10L) { latch.countDown() }
        assertTrue("timer sesudah shutdown tidak jalan", latch.await(5, TimeUnit.SECONDS))
        scheduler.shutdown()
    }

    @Test
    fun scheduleDanShutdownBersamaan_tidakMelemparRejectedExecution() {
        // Penjaga regresi balapan: tanpa perbaikan, schedule() yang
        // mengambil referensi executor tepat sebelum shutdown() dari
        // thread lain mematikannya akan melempar RejectedExecutionException
        // secara intermiten. Dengan perbaikan (schedule di dalam lock),
        // balapan ini tertutup secara deterministik — tes harus selalu lolos.
        val scheduler = RealSleepTimerScheduler()
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val threads = (1..4).map {
            Thread {
                repeat(100) {
                    try {
                        scheduler.schedule(60_000L) {}
                        scheduler.shutdown()
                    } catch (e: Throwable) {
                        errors.add(e)
                    }
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join(30_000) }
        assertTrue("schedule/shutdown bersamaan melempar: $errors", errors.isEmpty())
        scheduler.shutdown()
    }
}
