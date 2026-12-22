package com.musictoday.launch

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tes mesin SAFE MODE launch (A11, 2026-12-22) — murni JVM, tanpa
 * Robolectric/Compose: [SafeLaunch] tidak memakai Android sama sekali.
 *
 * Yang dibuktikan di sini adalah kontrak yang diterjemahkan MainActivity
 * menjadi UI: langkah gagal → status Failed (layar/kartu error +
 * "Coba Lagi"), langkah lain tetap jalan, retry mengulang langkah itu
 * saja sampai Ready. UI Compose-nya sendiri (teks + tombol) TIDAK
 * diuji di sini — tidak ada infra Compose UI test di repo ini
 * (tidak ada `ui-test-junit4` / `createComposeRule`); yang diuji
 * adalah state yang menggerakkan UI itu.
 */
class SafeLaunchTest {

    private fun launchWith(
        core: suspend () -> Unit = {},
        database: suspend () -> Unit = {},
        player: suspend () -> Unit = {},
    ) = SafeLaunch(
        mapOf(
            LaunchStep.CORE to core,
            LaunchStep.DATABASE to database,
            LaunchStep.PLAYER to player,
        ),
    )

    @Test
    fun awal_semuaLangkahPending() {
        val launch = launchWith()
        val snapshot = launch.state.value
        assertEquals(LaunchStepStatus.Pending, snapshot.status(LaunchStep.CORE))
        assertEquals(LaunchStepStatus.Pending, snapshot.status(LaunchStep.DATABASE))
        assertEquals(LaunchStepStatus.Pending, snapshot.status(LaunchStep.PLAYER))
        assertFalse(snapshot.hasFailures)
        assertFalse(snapshot.allReady)
        assertFalse(snapshot.isSettled)
    }

    @Test
    fun semuaLangkahSukses_semuaReady() = runBlocking {
        val launch = launchWith()
        launch.runAll()
        val snapshot = launch.state.value
        assertTrue(snapshot.allReady)
        assertFalse(snapshot.hasFailures)
        assertTrue(snapshot.isSettled)
        assertTrue(snapshot.failedSteps.isEmpty())
    }

    @Test
    fun satuLangkahGagal_langkahLainTetapJalan() = runBlocking {
        val calls = mutableListOf<LaunchStep>()
        val launch = launchWith(
            core = { throw IllegalStateException("dlopen failed") },
            database = { calls.add(LaunchStep.DATABASE) },
            player = { calls.add(LaunchStep.PLAYER) },
        )
        // runAll TIDAK boleh melempar walau satu langkah gagal.
        launch.runAll()
        val snapshot = launch.state.value
        // Langkah gagal tercatat sebagai Failed dengan pesannya.
        val coreStatus = snapshot.status(LaunchStep.CORE)
        assertTrue(coreStatus is LaunchStepStatus.Failed)
        assertEquals("dlopen failed", (coreStatus as LaunchStepStatus.Failed).message)
        assertEquals(listOf(LaunchStep.CORE), snapshot.failedSteps)
        assertTrue(snapshot.hasFailures)
        assertFalse(snapshot.allReady)
        // Langkah lain TETAP dijalankan sampai Ready — satu kegagalan
        // tidak membunuh launch.
        assertEquals(LaunchStepStatus.Ready, snapshot.status(LaunchStep.DATABASE))
        assertEquals(LaunchStepStatus.Ready, snapshot.status(LaunchStep.PLAYER))
        assertEquals(listOf(LaunchStep.DATABASE, LaunchStep.PLAYER), calls)
        assertTrue(snapshot.isSettled)
    }

    @Test
    fun langkahGagalError_ikutDitangkap_bukanDilempar() = runBlocking {
        // Jenis kegagalan yang dulu membunuh launch v3: java.lang.Error
        // dari pemuatan native — bukan Exception, jadi lolos dari
        // catch (e: Exception) lama.
        val launch = launchWith(
            core = { throw UnsatisfiedLinkError("dlopen failed: library not found") },
            player = { throw NoClassDefFoundError("com/foo/Bar") },
        )
        launch.runAll()
        val snapshot = launch.state.value
        assertTrue(snapshot.status(LaunchStep.CORE) is LaunchStepStatus.Failed)
        assertTrue(snapshot.status(LaunchStep.PLAYER) is LaunchStepStatus.Failed)
        assertEquals(LaunchStepStatus.Ready, snapshot.status(LaunchStep.DATABASE))
        assertEquals(
            listOf(LaunchStep.CORE, LaunchStep.PLAYER),
            snapshot.failedSteps,
        )
    }

    @Test
    fun retrySetelahGagal_berhasil_statusJadiReady() = runBlocking {
        var attempts = 0
        val launch = launchWith(
            core = {
                attempts++
                if (attempts == 1) throw IllegalStateException("cache belum siap")
            },
        )
        launch.runAll()
        assertTrue(launch.state.value.hasFailures)
        assertEquals(1, attempts)
        // Tombol "Coba Lagi": ulang langkah itu saja.
        launch.retry(LaunchStep.CORE)
        assertEquals(2, attempts)
        val snapshot = launch.state.value
        assertEquals(LaunchStepStatus.Ready, snapshot.status(LaunchStep.CORE))
        assertFalse(snapshot.hasFailures)
        assertTrue(snapshot.allReady)
    }

    @Test
    fun retryHanyaMengulangLangkahItu() = runBlocking {
        val calls = mutableListOf<LaunchStep>()
        var coreAttempts = 0
        val launch = launchWith(
            core = {
                coreAttempts++
                if (coreAttempts == 1) throw IllegalStateException("gagal sekali")
            },
            database = { calls.add(LaunchStep.DATABASE) },
            player = { calls.add(LaunchStep.PLAYER) },
        )
        launch.runAll()
        assertEquals(listOf(LaunchStep.DATABASE, LaunchStep.PLAYER), calls)
        launch.retry(LaunchStep.CORE)
        // Retry TIDAK menjalankan ulang langkah yang sudah Ready.
        assertEquals(listOf(LaunchStep.DATABASE, LaunchStep.PLAYER), calls)
        assertEquals(2, coreAttempts)
    }

    @Test
    fun retryAllFailed_hanyaYangGagalDiulang() = runBlocking {
        val calls = mutableListOf<LaunchStep>()
        var coreAttempts = 0
        var playerAttempts = 0
        val launch = launchWith(
            core = {
                coreAttempts++
                if (coreAttempts == 1) throw IllegalStateException("core gagal")
            },
            database = { calls.add(LaunchStep.DATABASE) },
            player = {
                playerAttempts++
                if (playerAttempts == 1) throw IllegalStateException("player gagal")
            },
        )
        launch.runAll()
        assertEquals(
            listOf(LaunchStep.CORE, LaunchStep.PLAYER),
            launch.state.value.failedSteps,
        )
        launch.retryAllFailed()
        assertTrue(launch.state.value.allReady)
        assertEquals(2, coreAttempts)
        assertEquals(2, playerAttempts)
        // Langkah sukses tidak diulang.
        assertEquals(listOf(LaunchStep.DATABASE), calls)
    }

    @Test
    fun cancellationTidakDitelan_statusKembaliPending() {
        val launch = launchWith(
            core = { throw CancellationException("dibatalkan") },
        )
        assertThrows(CancellationException::class.java) {
            runBlocking { launch.runStep(LaunchStep.CORE) }
        }
        // Pembatalan bukan kegagalan langkah: status kembali Pending
        // supaya retry berikutnya bisa menjalankannya lagi.
        assertEquals(LaunchStepStatus.Pending, launch.state.value.status(LaunchStep.CORE))
        assertFalse(launch.state.value.hasFailures)
    }

    @Test
    fun pesanErrorKosong_jatuhKeNamaKelas() = runBlocking {
        val launch = launchWith(
            core = { throw IllegalStateException() },
        )
        launch.runAll()
        val status = launch.state.value.status(LaunchStep.CORE)
        assertTrue(status is LaunchStepStatus.Failed)
        assertEquals(
            "IllegalStateException",
            (status as LaunchStepStatus.Failed).message,
        )
    }
}
