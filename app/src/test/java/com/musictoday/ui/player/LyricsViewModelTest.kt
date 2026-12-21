package com.musictoday.ui.player

import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.LyricsLine
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import com.musictoday.data.SectionUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream

/**
 * Tes unit LyricsViewModel + parser LRC (Task 5C).
 *
 * Ditulis dulu sebelum ViewModel ada (TDD) — tes ini FAIL secara logika
 * sampai LyricsViewModel diimplementasi. Fake didefinisikan di file ini
 * saja, tidak ada file fake bersama.
 *
 * BELUM DIEKSEKUSI: Gradle di VM ini butuh approval user yang belum ada,
 * jadi `./gradlew test` belum bisa dijalankan. Tes ditulis, belum terbukti
 * lolos.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LyricsViewModelTest {

    /** Fake MusicRepository: lyrics() dari daftar tetap, atau throw. */
    private class FakeMusicRepository(
        private val lyricsResult: List<LyricsLine> = emptyList(),
        /** Var (bukan val) agar tes bisa mensimulasikan gagal lalu pulih. */
        var lyricsError: Throwable? = null,
    ) : MusicRepository {
        val lyricsCalls = mutableListOf<Triple<String, String, String>>()

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun audio(id: String): SongStream =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun album(id: String): AlbumDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun artist(id: String): ArtistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun playlist(id: String): PlaylistDetail =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun moods(): List<MoodItem> =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun mood(id: String): List<SectionUi> =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> {
            lyricsCalls.add(Triple(id, artist, title))
            lyricsError?.let { throw it }
            return lyricsResult
        }
    }

    /** Contoh LRC nyata dari docs/api-samples/lyrics.json ("Negoro Angin"). */
    private val sampleLrc = """
        [00:17.81] Tak tempuh sewelas sewu kilometer
        [00:24.07] Nyusul awakmu
        [00:27.30] Sing nate janji mulih ning aku
        [00:33.20] Sak wise rampungke urusanmu
    """.trimIndent()

    private val sampleLines = listOf(
        LyricsLine(17_810, "Tak tempuh sewelas sewu kilometer"),
        LyricsLine(24_070, "Nyusul awakmu"),
        LyricsLine(27_300, "Sing nate janji mulih ning aku"),
        LyricsLine(33_200, "Sak wise rampungke urusanmu"),
    )

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Buat ViewModel dengan Main + IO test dispatcher agar coroutine jalan sinkron. */
    private fun newViewModel(repo: FakeMusicRepository): LyricsViewModel {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        return LyricsViewModel(
            songId = "BLQPNaBklGA",
            artist = "Denny Caknan",
            title = "Negoro Angin",
            repository = repo,
            dispatcher = dispatcher,
        )
    }

    @Test
    fun parseLrcMenguraiWaktuDanTeksDenganBenar() {
        val lines = parseLrc(sampleLrc)

        assertEquals(sampleLines, lines)
    }

    @Test
    fun parseLrcMengabaikanTagMetadataDanBarisRusak() {
        val raw = """
            [ti:Negoro Angin]
            [ar:Denny Caknan]
            [00:10.00] Baris bagus
            baris tanpa tag waktu
            [99:99] bukan format valid
            [00:20.50] Baris kedua
        """.trimIndent()

        val lines = parseLrc(raw)

        assertEquals(
            listOf(
                LyricsLine(10_000, "Baris bagus"),
                LyricsLine(20_500, "Baris kedua"),
            ),
            lines,
        )
    }

    @Test
    fun parseLrcMenanganiDetikTanpaFraksiMilidetikTigaDigitDanMultiTag() {
        val raw = """
            [01:00] Satu menit tepat
            [01:05.123] Milidetik tiga digit
            [00:02.5] Setengah detik satu digit
            [02:00.00][02:05.00] Dua tag satu baris
        """.trimIndent()

        val lines = parseLrc(raw)

        assertEquals(
            listOf(
                LyricsLine(2_500, "Setengah detik satu digit"),
                LyricsLine(60_000, "Satu menit tepat"),
                LyricsLine(65_123, "Milidetik tiga digit"),
                LyricsLine(120_000, "Dua tag satu baris"),
                LyricsLine(125_000, "Dua tag satu baris"),
            ),
            lines,
        )
    }

    @Test
    fun barisAktifBenarSesuaiPosisiPlayback() {
        assertEquals(-1, activeLineIndex(sampleLines, 0))
        assertEquals(-1, activeLineIndex(sampleLines, 17_809))
        assertEquals(0, activeLineIndex(sampleLines, 17_810))
        assertEquals(0, activeLineIndex(sampleLines, 20_000))
        assertEquals(1, activeLineIndex(sampleLines, 24_070))
        assertEquals(2, activeLineIndex(sampleLines, 30_000))
        assertEquals(3, activeLineIndex(sampleLines, 33_200))
        assertEquals(3, activeLineIndex(sampleLines, 999_999))
        assertEquals(-1, activeLineIndex(emptyList(), 50_000))
    }

    @Test
    fun memuatLirikMenampilkanBarisDanMemanggilRepositoryDenganIdArtisJudul() = runTest {
        val repo = FakeMusicRepository(lyricsResult = sampleLines)

        val vm = newViewModel(repo)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(sampleLines, state.lines)
        assertTrue(state.hasLyrics)
        assertNull(state.error)
        assertEquals(
            listOf(Triple("BLQPNaBklGA", "Denny Caknan", "Negoro Angin")),
            repo.lyricsCalls,
        )
    }

    @Test
    fun updatePositionMengubahBarisAktif() = runTest {
        val repo = FakeMusicRepository(lyricsResult = sampleLines)
        val vm = newViewModel(repo)

        assertEquals(-1, vm.uiState.value.activeIndex)

        vm.updatePosition(18_000)
        assertEquals(0, vm.uiState.value.activeIndex)

        vm.updatePosition(25_000)
        assertEquals(1, vm.uiState.value.activeIndex)

        vm.updatePosition(5_000)
        assertEquals(-1, vm.uiState.value.activeIndex)
    }

    @Test
    fun lirikKosongMenampilkanPesanTersediaBukanError() = runTest {
        val repo = FakeMusicRepository(lyricsResult = emptyList())

        val vm = newViewModel(repo)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.lines.isEmpty())
        assertFalse(state.hasLyrics)
        assertNull(state.error)
    }

    @Test
    fun memuatLirikGagalMenampilkanErrorBukanCrash() = runTest {
        val repo = FakeMusicRepository(lyricsError = RuntimeException("API mati"))

        val vm = newViewModel(repo)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.lines.isEmpty())
        assertFalse(state.hasLyrics)
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
    }

    // ---- Tambahan agen #8 (UI Player/Lyrics): sinkronisasi & ketahanan ----

    @Test
    fun updatePositionDenganLirikKosongTidakCrashDanTetapMinusSatu() = runTest {
        val repo = FakeMusicRepository(lyricsResult = emptyList())
        val vm = newViewModel(repo)

        vm.updatePosition(50_000)
        vm.updatePosition(0)

        assertEquals(-1, vm.uiState.value.activeIndex)
        assertFalse(vm.uiState.value.hasLyrics)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun memuatUlangMempertahankanBarisAktifSesuaiPosisiTerakhir() = runTest {
        val repo = FakeMusicRepository(lyricsResult = sampleLines)
        val vm = newViewModel(repo)

        vm.updatePosition(25_000)
        assertEquals(1, vm.uiState.value.activeIndex)

        vm.load()

        // Posisi terakhir 25 detik → baris 1 tetap aktif, bukan reset ke -1.
        assertEquals(1, vm.uiState.value.activeIndex)
        assertEquals(sampleLines, vm.uiState.value.lines)
    }

    @Test
    fun lirikGagalLaluBerhasilSaatDimuatUlang() = runTest {
        val repo = FakeMusicRepository(
            lyricsResult = sampleLines,
            lyricsError = RuntimeException("API mati"),
        )
        val vm = newViewModel(repo)
        assertNotNull(vm.uiState.value.error)

        repo.lyricsError = null
        vm.load()

        val state = vm.uiState.value
        assertNull(state.error)
        assertEquals(sampleLines, state.lines)
        assertTrue(state.hasLyrics)
    }

    @Test
    fun lirikTidakTerurutDiurutkanViewModel() = runTest {
        val repo = FakeMusicRepository(lyricsResult = sampleLines.reversed())
        val vm = newViewModel(repo)

        assertEquals(sampleLines, vm.uiState.value.lines)
        vm.updatePosition(25_000)
        assertEquals(1, vm.uiState.value.activeIndex)
    }

    @Test
    fun updatePositionNegatifTetapMinusSatu() = runTest {
        val repo = FakeMusicRepository(lyricsResult = sampleLines)
        val vm = newViewModel(repo)

        vm.updatePosition(-1_000)

        assertEquals(-1, vm.uiState.value.activeIndex)
    }

    @Test
    fun parseLrcStringKosongDanBarisTanpaTeksMengembalikanListKosong() {
        assertEquals(emptyList<LyricsLine>(), parseLrc(""))
        assertEquals(emptyList<LyricsLine>(), parseLrc("   \n  "))
        assertEquals(emptyList<LyricsLine>(), parseLrc("[00:10.00]   "))
    }

    // ---- N4: lirik biasa (fallback plainLyrics) — tampil tanpa highlight ----

    /** Baris fallback plainLyrics: semua timeMs = 0 (lihat parsePlainLyrics). */
    private val plainLines = listOf(
        LyricsLine(0, "Tak tempuh sewelas sewu kilometer"),
        LyricsLine(0, "Nyusul awakmu"),
        LyricsLine(0, "Sing nate janji mulih ning aku"),
    )

    @Test
    fun lirikBiasa_tampilTanpaHighlightWalauPosisiBerjalan() = runTest {
        val repo = FakeMusicRepository(lyricsResult = plainLines)
        val vm = newViewModel(repo)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(plainLines, state.lines)
        assertTrue(state.hasLyrics)
        assertFalse(state.isSynced)
        assertNull(state.error)
        // Tanpa guard ini, activeLineIndex akan menunjuk baris TERAKHIR
        // (semua timeMs = 0 <= posisi 0) — justru baris yang salah.
        assertEquals(-1, state.activeIndex)

        vm.updatePosition(60_000)
        assertEquals(-1, vm.uiState.value.activeIndex)
        assertFalse(vm.uiState.value.isSynced)

        vm.updatePosition(0)
        assertEquals(-1, vm.uiState.value.activeIndex)
    }

    @Test
    fun lirikBiasa_tetapTanpaHighlightSaatDimuatUlang() = runTest {
        val repo = FakeMusicRepository(lyricsResult = plainLines)
        val vm = newViewModel(repo)

        vm.updatePosition(120_000)
        assertEquals(-1, vm.uiState.value.activeIndex)

        vm.load()

        assertEquals(plainLines, vm.uiState.value.lines)
        assertFalse(vm.uiState.value.isSynced)
        assertEquals(-1, vm.uiState.value.activeIndex)
    }

    @Test
    fun isSyncedLyrics_membedakanSinkronDanBiasa() {
        assertTrue(isSyncedLyrics(sampleLines))
        assertFalse(isSyncedLyrics(plainLines))
        assertFalse(isSyncedLyrics(emptyList()))
        // Satu baris sinkron setelah detik ke-0 sudah cukup.
        assertTrue(isSyncedLyrics(listOf(LyricsLine(0, "intro"), LyricsLine(5_000, "satu"))))
        // Pengecualian yang diterima (lihat KDoc isSyncedLyrics): file
        // sinkron yang hanya berisi satu baris [00:00.00] terklasifikasi
        // tidak sinkron — kerugiannya hanya highlight yang hilang.
        assertFalse(isSyncedLyrics(listOf(LyricsLine(0, "intro"))))
    }

    @Test
    fun lirikSinkron_tetapDiHighlightSetelahPerbaikanN4() = runTest {
        // Regresi: guard isSynced tidak boleh mematikan highlight untuk
        // lirik sinkron biasa.
        val repo = FakeMusicRepository(lyricsResult = sampleLines)
        val vm = newViewModel(repo)

        assertTrue(vm.uiState.value.isSynced)
        vm.updatePosition(25_000)
        assertEquals(1, vm.uiState.value.activeIndex)
    }
}
