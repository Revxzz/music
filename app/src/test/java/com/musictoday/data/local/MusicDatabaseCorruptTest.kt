package com.musictoday.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.musictoday.ui.library.LibraryUiState
import com.musictoday.ui.library.LibraryViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Batas waktu dinding untuk menunggu Room (pola LibraryViewModelTest). */
private const val AWAIT_TIMEOUT_MS = 30_000L

/** Jeda antar poll saat menunggu Room (waktu dinding). */
private const val AWAIT_POLL_MS = 50L

/**
 * Regression test A4 (2026-12-22): file DB korup / hilang tidak boleh
 * crash aplikasi — [MusicDatabase.getInstance] harus memulihkan diri
 * (rebuild dari nol bila terbukti korup) dan rantai
 * getInstance → LibraryRepository → LibraryViewModel tetap jalan dengan
 * state yang ramah.
 *
 * Catatan: singleton MusicDatabase hidup per-proses (per-JVM tes), jadi
 * tiap tes meresetnya di [tearDown] lewat reflection ([resetSingleton])
 * supaya file DB bisa dihapus/ditulis ulang antar tes.
 */
@RunWith(RobolectricTestRunner::class)
class MusicDatabaseCorruptTest {

    private lateinit var context: Context

    private val songA = Song(
        id = "AAA111",
        title = "Lagu A",
        artistName = "Artis A",
        albumName = "Album A",
        durationSeconds = 180,
        thumbnailUrl = "https://example.com/a.jpg",
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        resetSingleton()
        context.deleteDatabase(MusicDatabase.DATABASE_NAME)
    }

    @Test
    fun dbKorup_getInstance_rebuildDariNolDanBisaDipakai() = runTest {
        tulisFileDbSampah()

        val db = MusicDatabase.getInstance(context)
        val repository = LibraryRepository(db)

        // DB hasil rebuild: kosong, tidak melempar, bisa tulis-baca.
        assertTrue(repository.getFavorites().isEmpty())
        repository.addFavorite(songA)
        assertEquals(listOf(songA), repository.getFavorites())
        // File hasil rebuild adalah SQLite valid, bukan sampah tadi.
        val header = context.getDatabasePath(MusicDatabase.DATABASE_NAME)
            .readBytes().take(16).toByteArray().decodeToString()
        assertEquals("SQLite format 3\u0000", header)
    }

    @Test
    fun dbHilang_getInstance_buatBaruDanBisaDipakai() = runTest {
        context.deleteDatabase(MusicDatabase.DATABASE_NAME)

        val repository = LibraryRepository(MusicDatabase.getInstance(context))

        assertTrue(repository.getFavorites().isEmpty())
        repository.addFavorite(songA)
        assertEquals(listOf(songA), repository.getFavorites())
    }

    @Test
    fun dbSehat_restartProses_dataTidakHilang() = runTest {
        val repository1 = LibraryRepository(MusicDatabase.getInstance(context))
        repository1.addFavorite(songA)

        // Simulasi restart proses: singleton di-reset, file tetap ada.
        resetSingleton()

        val repository2 = LibraryRepository(MusicDatabase.getInstance(context))
        // Verify-open TIDAK boleh menghapus DB sehat (tidak ada rebuild liar).
        assertEquals(listOf(songA), repository2.getFavorites())
    }

    @Test
    fun dbKorup_libraryViewModel_tetapJalanTanpaError() = runTest {
        tulisFileDbSampah()
        val repository = LibraryRepository(MusicDatabase.getInstance(context))

        val vm = LibraryViewModel(repository, StandardTestDispatcher(testScheduler))
        val state = awaitLoaded(vm)

        // Aplikasi tetap jalan: layar Library tampil kosong, bukan crash,
        // bukan state Error.
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertTrue(state.favorites.isEmpty())
    }

    /** Tulis sampah (bukan SQLite) ke path file DB sebelum dibuka. */
    private fun tulisFileDbSampah() {
        val dbFile = context.getDatabasePath(MusicDatabase.DATABASE_NAME)
        dbFile.parentFile?.mkdirs()
        dbFile.writeBytes(ByteArray(512) { (it % 251).toByte() })
    }

    /**
     * Reset singleton MusicDatabase (simulasi restart proses) + tutup
     * instance lama supaya file tidak terkunci. Reflection karena INSTANCE
     * private — hanya untuk tes.
     */
    private fun resetSingleton() {
        val field = MusicDatabase.Companion::class.java.getDeclaredField("INSTANCE")
        field.isAccessible = true
        (field.get(MusicDatabase.Companion) as? MusicDatabase)?.let { db ->
            runCatching { db.close() }
        }
        field.set(MusicDatabase.Companion, null)
    }

    /**
     * Tunggu muatan awal ViewModel selesai (isLoading=false) — pola
     * polling waktu dinding LibraryViewModelTest: jangan pakai
     * advanceUntilIdle() (Room bekerja di thread executor nyata yang
     * tidak terlihat TestScheduler).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun TestScope.awaitLoaded(vm: LibraryViewModel): LibraryUiState {
        val deadlineMs = System.currentTimeMillis() + AWAIT_TIMEOUT_MS
        while (true) {
            val state = vm.uiState.value
            if (!state.isLoading) return state
            testScheduler.runCurrent()
            val afterRun = vm.uiState.value
            if (!afterRun.isLoading) return afterRun
            if (System.currentTimeMillis() >= deadlineMs) {
                fail(
                    "LibraryViewModel tidak selesai loading dalam " +
                        "${AWAIT_TIMEOUT_MS}ms (state terakhir: $afterRun)",
                )
            }
            Thread.sleep(AWAIT_POLL_MS)
        }
    }
}
