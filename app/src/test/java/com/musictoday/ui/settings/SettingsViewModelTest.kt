package com.musictoday.ui.settings

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tes SettingsViewModel (D3, TDD — mengikuti pola MoodsViewModelTest).
 * FakeCacheCleaner didefinisikan di file ini saja (pribadi).
 */
class SettingsViewModelTest {

    private class FakeCacheCleaner(
        var error: Throwable? = null,
    ) : CacheCleaner {
        var clearCalls = 0

        override suspend fun clearAll() {
            clearCalls++
            error?.let { throw it }
        }
    }

    private val appInfo = AppInfo(appName = "Music Today", versionName = "1.0.0", versionCode = 1)

    private fun TestScope.viewModel(fake: FakeCacheCleaner) =
        SettingsViewModel(fake, appInfo, StandardTestDispatcher(testScheduler))

    @Test
    fun state_awal_menampilkanInfoAplikasi() = runTest {
        val vm = viewModel(FakeCacheCleaner())

        val state = vm.uiState.value
        assertEquals("Music Today", state.appInfo.appName)
        assertEquals("1.0.0", state.appInfo.versionName)
        assertEquals(1L, state.appInfo.versionCode)
        assertFalse(state.showClearConfirm)
        assertFalse(state.isClearing)
        assertFalse(state.cacheCleared)
        assertNull(state.error)
    }

    @Test
    fun requestClearCache_menampilkanDialogTanpaMenghapus() = runTest {
        val fake = FakeCacheCleaner()
        val vm = viewModel(fake)

        vm.requestClearCache()

        assertTrue(vm.uiState.value.showClearConfirm)
        assertEquals(0, fake.clearCalls)
    }

    @Test
    fun cancelClearCache_menutupDialogTanpaMenghapus() = runTest {
        val fake = FakeCacheCleaner()
        val vm = viewModel(fake)
        vm.requestClearCache()

        vm.cancelClearCache()

        assertFalse(vm.uiState.value.showClearConfirm)
        assertEquals(0, fake.clearCalls)
    }

    @Test
    fun confirmClearCache_menghapusCacheDanMenandaiSukses() = runTest {
        val fake = FakeCacheCleaner()
        val vm = viewModel(fake)
        vm.requestClearCache()

        vm.confirmClearCache()
        advanceUntilIdle()

        assertEquals(1, fake.clearCalls)
        val state = vm.uiState.value
        assertFalse(state.showClearConfirm)
        assertFalse(state.isClearing)
        assertTrue(state.cacheCleared)
        assertNull(state.error)
    }

    @Test
    fun confirmClearCache_tanpaDialog_tetapMenghapus() = runTest {
        // Guard regresi: confirm tidak bergantung pada dialog yang sedang
        // tampil — pemanggil yang sudah yakin boleh langsung konfirmasi.
        val fake = FakeCacheCleaner()
        val vm = viewModel(fake)

        vm.confirmClearCache()
        advanceUntilIdle()

        assertEquals(1, fake.clearCalls)
        assertTrue(vm.uiState.value.cacheCleared)
    }

    @Test
    fun confirmClearCache_gagal_menampilkanErrorBukanCrash() = runTest {
        val fake = FakeCacheCleaner(error = RuntimeException("disk penuh"))
        val vm = viewModel(fake)
        vm.requestClearCache()

        vm.confirmClearCache()
        advanceUntilIdle()

        assertEquals(1, fake.clearCalls)
        val state = vm.uiState.value
        assertFalse(state.isClearing)
        assertFalse(state.cacheCleared)
        assertTrue(state.error?.contains("disk penuh") == true)
    }

    @Test
    fun dismissMessage_menutupPesanSuksesDanError() = runTest {
        val fake = FakeCacheCleaner()
        val vm = viewModel(fake)
        vm.confirmClearCache()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.cacheCleared)

        vm.dismissMessage()

        val state = vm.uiState.value
        assertFalse(state.cacheCleared)
        assertNull(state.error)

        fake.error = RuntimeException("gagal")
        vm.confirmClearCache()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.error?.contains("gagal") == true)

        vm.dismissMessage()

        assertNull(vm.uiState.value.error)
    }

    @Test
    fun confirmClearCache_duaKaliCepat_hanyaSatuKaliHapus() = runTest {
        val fake = FakeCacheCleaner()
        val vm = viewModel(fake)

        // Panggilan kedua terjadi saat isClearing masih true (belum ada
        // advanceUntilIdle) — guard di confirmClearCache menolaknya.
        vm.confirmClearCache()
        vm.confirmClearCache()
        advanceUntilIdle()

        assertEquals(1, fake.clearCalls)
        assertTrue(vm.uiState.value.cacheCleared)
    }
}
