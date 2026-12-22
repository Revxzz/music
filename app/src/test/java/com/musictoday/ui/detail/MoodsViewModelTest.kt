package com.musictoday.ui.detail

import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.LyricsLine
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import com.musictoday.data.SectionUi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream
import uniffi.musictoday_core.Thumbnail

/**
 * Tes MoodsViewModel (Task 5B, TDD).
 * FakeMusicRepository didefinisikan di file ini saja (pribadi) — hanya
 * moods() dan mood() yang berperilaku, sisanya melempar karena ViewModel
 * ini tidak pernah memanggilnya.
 */
class MoodsViewModelTest {

    private class FakeMusicRepository(
        var moodsResult: List<MoodItem> = sampleMoods(),
        var moodsError: Throwable? = null,
        var moodSections: List<SectionUi> = sampleSections(),
        var moodError: Throwable? = null,
    ) : MusicRepository {
        val moodCalls = mutableListOf<String>()

        /** Bila di-set, moods() menahan respons sampai gate dilengkapi — untuk tes retry sekuensial. */
        var moodsGate: CompletableDeferred<List<MoodItem>>? = null

        /** Bila true, mood() menahan tiap respons di gate — untuk tes respons basi / tap cepat. */
        var useMoodGates = false
        private val moodGates = mutableListOf<CompletableDeferred<List<SectionUi>>>()

        fun releaseMoodAt(index: Int, sections: List<SectionUi>) {
            moodGates[index].complete(sections)
        }

        fun failMoodAt(index: Int, error: Throwable) {
            moodGates[index].completeExceptionally(error)
        }

        override suspend fun moods(): List<MoodItem> {
            moodsGate?.let { return it.await() }
            moodsError?.let { throw it }
            return moodsResult
        }

        override suspend fun mood(id: String): List<SectionUi> {
            moodCalls.add(id)
            if (useMoodGates) {
                val gate = CompletableDeferred<List<SectionUi>>()
                moodGates.add(gate)
                return gate.await()
            }
            moodError?.let { throw it }
            return moodSections
        }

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
        override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
    }

    companion object {
        fun sampleMoods() = listOf(
            // id mood = params dari /api/music/moods (dipakai sebagai id mood()).
            MoodItem("ggMPOg1uX1JOQWZFeDByc2Jm", "Chill", emptyList()),
            MoodItem("ggMPOg1uX3NISTh4UmtWcFgz", "Sad", emptyList()),
        )

        fun sampleSections() = listOf(
            SectionUi(
                "Playlist pilihan",
                listOf(
                    MusicItem(
                        itemType = "playlist",
                        id = "VLRDCLAK5uy_ktj7anrwXYQip8V0CU2CPSZK6c4MoSvW4",
                        title = "Dangdut Hits 2025",
                        subtitle = "Playlist • YouTube Music",
                        artists = emptyList(),
                        album = null,
                        duration = null,
                        durationSeconds = null,
                        plays = null,
                        year = null,
                        index = null,
                        thumbnails = listOf(
                            Thumbnail(url = "https://example.com/w120", width = 120u, height = 120u),
                        ),
                        url = null,
                        explicit = false,
                    ),
                ),
            ),
        )
    }

    @Test
    fun load_awal_stateLoading() = runTest {
        val vm = MoodsViewModel(
            FakeMusicRepository(),
            StandardTestDispatcher(testScheduler),
        )

        assertTrue(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.moods.isEmpty())
    }

    @Test
    fun load_sukses_mengeksposDaftarMood() = runTest {
        val vm = MoodsViewModel(
            FakeMusicRepository(),
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(false, state.isLoading)
        assertEquals(2, state.moods.size)
        assertEquals("Chill", state.moods[0].title)
        assertEquals("Sad", state.moods[1].title)
        assertNull(state.selectedMood)
        assertNull(state.error)
    }

    @Test
    fun load_gagal_mengeksposErrorBukanCrash() = runTest {
        val vm = MoodsViewModel(
            FakeMusicRepository(moodsError = RuntimeException("gagal memuat mood")),
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(false, state.isLoading)
        assertTrue(state.moods.isEmpty())
        assertTrue(state.error?.contains("gagal memuat mood") == true)
    }

    @Test
    fun selectMood_memanggilRepositoryDanMenampilkanSections() = runTest {
        val fake = FakeMusicRepository()
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Chill", state.selectedMood?.title)
        assertEquals(listOf("ggMPOg1uX1JOQWZFeDByc2Jm"), fake.moodCalls)
        assertEquals(false, state.isSectionsLoading)
        assertEquals(1, state.sections.size)
        assertEquals("Playlist pilihan", state.sections[0].title)
        assertEquals("Dangdut Hits 2025", state.sections[0].items[0].title)
        assertNull(state.error)
    }

    @Test
    fun selectMood_gagal_sectionsKosongTapiDaftarMoodTetapAda() = runTest {
        val fake = FakeMusicRepository(moodError = RuntimeException("mood tidak ditemukan"))
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.selectMood(sampleMoods()[1])
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Sad", state.selectedMood?.title)
        assertTrue(state.sections.isEmpty())
        assertEquals(2, state.moods.size)
        assertTrue(state.error?.contains("mood tidak ditemukan") == true)
    }

    @Test
    fun selectMood_kedua_menggantiSectionsDanMoodTerpilih() = runTest {
        val fake = FakeMusicRepository()
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        fake.moodSections = listOf(
            SectionUi("Lagu sedih", emptyList()),
        )
        vm.selectMood(sampleMoods()[1])
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Sad", state.selectedMood?.title)
        assertEquals(
            listOf("ggMPOg1uX1JOQWZFeDByc2Jm", "ggMPOg1uX3NISTh4UmtWcFgz"),
            fake.moodCalls,
        )
        assertEquals(1, state.sections.size)
        assertEquals("Lagu sedih", state.sections[0].title)
    }

    @Test
    fun load_daftarMoodKosong_stateKosongBukanError() = runTest {
        val vm = MoodsViewModel(
            FakeMusicRepository(moodsResult = emptyList()),
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        // Pola Home: konten kosong → layar menampilkan pesan kosong,
        // bukan error dan bukan grid kosong tanpa keterangan.
        val state = vm.uiState.value
        assertEquals(false, state.isLoading)
        assertTrue(state.moods.isEmpty())
        assertNull(state.error)
        assertNull(state.selectedMood)
    }

    @Test
    fun selectMood_paramsBukanTitle_dikirimKeRepository() = runTest {
        val fake = FakeMusicRepository()
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        // id mood = params dari /api/music/moods ("ggMPOg..."), BUKAN title ("Chill").
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()

        assertEquals(listOf("ggMPOg1uX1JOQWZFeDByc2Jm"), fake.moodCalls)
        assertTrue(fake.moodCalls.none { it == "Chill" })
    }

    @Test
    fun selectMood_duaMoodJudulSama_idBerbedaTetapTepat() = runTest {
        val moods = listOf(
            MoodItem("ggMPOg1uX1JOQWZFeDByc2Jm", "Chill", emptyList()),
            MoodItem("ggMPOg1uX9LAINMoodParams2", "Chill", emptyList()),
        )
        val fake = FakeMusicRepository(moodsResult = moods)
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        // Judul sama tidak boleh tertukar: yang dikirim harus id mood ke-2.
        vm.selectMood(moods[1])
        advanceUntilIdle()

        assertEquals(listOf("ggMPOg1uX9LAINMoodParams2"), fake.moodCalls)
        assertEquals("ggMPOg1uX9LAINMoodParams2", vm.uiState.value.selectedMood?.id)
    }

    @Test
    fun selectMood_sectionsKosong_stateKosongBukanError() = runTest {
        val fake = FakeMusicRepository(moodSections = emptyList())
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()

        // Sections kosong → layar menampilkan "Tidak ada playlist untuk mood ini.",
        // bukan error dan bukan spinner tanpa akhir.
        val state = vm.uiState.value
        assertEquals("Chill", state.selectedMood?.title)
        assertEquals(false, state.isSectionsLoading)
        assertTrue(state.sections.isEmpty())
        assertNull(state.error)
    }

    @Test
    fun retry_denganMoodTerpilih_memuatUlangSectionsJuga() = runTest {
        val fake = FakeMusicRepository()
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.sections.size)

        // Sections gagal dimuat ulang → error tampil, daftar mood tetap ada.
        fake.moodError = RuntimeException("mood tidak ditemukan")
        vm.retry()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.error?.contains("mood tidak ditemukan") == true)
        assertEquals(2, vm.uiState.value.moods.size)

        // Setelah pulih, retry mengembalikan sections mood yang terpilih.
        fake.moodError = null
        vm.retry()
        advanceUntilIdle()
        val state = vm.uiState.value
        assertNull(state.error)
        assertEquals(1, state.sections.size)
        assertEquals("Chill", state.selectedMood?.title)
        assertEquals(3, fake.moodCalls.size)
    }

    @Test
    fun retry_memuatUlangDaftarMoodSetelahGagal() = runTest {
        val fake = FakeMusicRepository(moodsError = RuntimeException("jaringan gagal"))
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.error?.contains("jaringan gagal") == true)

        fake.moodsError = null
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(2, state.moods.size)
        assertNull(state.error)
    }

    // ---- Regression wave/b8: Error native (Throwable, bukan Exception) ----

    @Test
    fun load_gagal_errorNative_menjadiStateErrorBukanCrash() = runTest {
        // Jalur nyata (RustMusicRepository → bridge UniFFI/JNI) bisa melempar
        // Error saat .so gagal dimuat; catch Exception saja akan membiarkan
        // Error itu lolos dari launch → crash aplikasi (konteks crash v4).
        val vm = MoodsViewModel(
            FakeMusicRepository(
                moodsError = UnsatisfiedLinkError("libmusictoday_core.so tidak ditemukan"),
            ),
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(false, state.isLoading)
        assertTrue(state.moods.isEmpty())
        assertTrue(state.error?.contains("libmusictoday_core.so") == true)
    }

    @Test
    fun selectMood_gagal_errorNative_menjadiStateErrorBukanCrash() = runTest {
        val fake = FakeMusicRepository(
            moodError = NoClassDefFoundError("coil3/PlatformContext"),
        )
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("Chill", state.selectedMood?.title)
        assertTrue(state.sections.isEmpty())
        assertEquals(false, state.isSectionsLoading)
        assertEquals(2, state.moods.size)
        assertTrue(state.error?.contains("PlatformContext") == true)
    }

    @Test
    fun load_gagal_errorInit_menjadiStateErrorBukanCrash() = runTest {
        val vm = MoodsViewModel(
            FakeMusicRepository(
                moodsError = ExceptionInInitializerError("gagal init native"),
            ),
            StandardTestDispatcher(testScheduler),
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(false, state.isLoading)
        assertTrue(state.error?.contains("gagal init native") == true)
    }

    // ---- Regression wave/b8: retry sekuensial ----

    @Test
    fun retry_sekuensial_sectionsTidakDimulaiSebelumDaftarSelesai() = runTest {
        val fake = FakeMusicRepository()
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        assertEquals(1, fake.moodCalls.size)

        // Tahan load daftar: retry tidak boleh memanggil mood() sebelum
        // moods() selesai — dulu keduanya jalan bersamaan dan error salah
        // satu bisa ditimpa oleh yang lain.
        fake.moodsGate = CompletableDeferred()
        vm.retry()
        runCurrent()
        assertEquals(1, fake.moodCalls.size)

        fake.moodsGate!!.complete(sampleMoods())
        advanceUntilIdle()
        assertEquals(2, fake.moodCalls.size)
        assertEquals("Chill", vm.uiState.value.selectedMood?.title)
        assertEquals(1, vm.uiState.value.sections.size)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun retry_daftarGagal_sectionsTidakDimuatUlang_errorDaftarTetap() = runTest {
        val fake = FakeMusicRepository()
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.sections.size)

        fake.moodsError = RuntimeException("jaringan gagal")
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, fake.moodCalls.size)
        assertTrue(state.error?.contains("jaringan gagal") == true)
        assertEquals(2, state.moods.size)
        assertEquals(1, state.sections.size)
    }

    @Test
    fun retry_moodTerpilihHilangDariDaftar_pilihanDibersihkanDenganError() = runTest {
        val fake = FakeMusicRepository()
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()
        vm.selectMood(sampleMoods()[0])
        advanceUntilIdle()
        assertEquals("Chill", vm.uiState.value.selectedMood?.title)

        // Daftar baru tidak lagi berisi mood yang terpilih.
        fake.moodsResult = listOf(sampleMoods()[1])
        vm.retry()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, state.moods.size)
        assertEquals("Sad", state.moods[0].title)
        assertNull(state.selectedMood)
        assertTrue(state.sections.isEmpty())
        assertTrue(state.error?.contains("Chill") == true)
        assertTrue(state.error?.contains("tidak tersedia") == true)
        // mood yang hilang tidak boleh dimuat ulang sections-nya.
        assertEquals(1, fake.moodCalls.size)
    }

    // ---- Regression wave/b8: respons basi (tap mood cepat) dibuang ----

    @Test
    fun selectMood_tapCepat_responsLamaDibuangTidakMenimpaMoodBaru() = runTest {
        val fake = FakeMusicRepository().apply { useMoodGates = true }
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.selectMood(sampleMoods()[0]) // Chill — ditahan di gate 0
        runCurrent()
        vm.selectMood(sampleMoods()[1]) // Sad — ditahan di gate 1
        runCurrent()
        assertEquals(
            listOf("ggMPOg1uX1JOQWZFeDByc2Jm", "ggMPOg1uX3NISTh4UmtWcFgz"),
            fake.moodCalls,
        )

        // Respons Sad tiba dulu.
        fake.releaseMoodAt(1, listOf(SectionUi("Lagu sedih", emptyList())))
        advanceUntilIdle()
        assertEquals("Sad", vm.uiState.value.selectedMood?.title)
        assertEquals("Lagu sedih", vm.uiState.value.sections[0].title)

        // Respons Chill yang tertinggal tiba belakangan: harus dibuang,
        // sections Sad dan mood terpilih tidak boleh tertukar.
        fake.releaseMoodAt(0, sampleSections())
        advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals("Sad", state.selectedMood?.title)
        assertEquals(1, state.sections.size)
        assertEquals("Lagu sedih", state.sections[0].title)
        assertNull(state.error)
    }

    @Test
    fun selectMood_tapCepat_errorLamaDibuangTidakMenimpaMoodBaru() = runTest {
        val fake = FakeMusicRepository().apply { useMoodGates = true }
        val vm = MoodsViewModel(fake, StandardTestDispatcher(testScheduler))
        advanceUntilIdle()

        vm.selectMood(sampleMoods()[0]) // Chill — ditahan di gate 0
        runCurrent()
        vm.selectMood(sampleMoods()[1]) // Sad — ditahan di gate 1
        runCurrent()

        fake.releaseMoodAt(1, sampleSections())
        advanceUntilIdle()
        assertNull(vm.uiState.value.error)
        assertEquals(1, vm.uiState.value.sections.size)

        // Error Chill yang tertinggal tiba belakangan: harus dibuang,
        // bukan menimpa sections Sad yang sudah tampil.
        fake.failMoodAt(0, RuntimeException("mood tidak ditemukan"))
        advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals("Sad", state.selectedMood?.title)
        assertEquals(1, state.sections.size)
        assertEquals(false, state.isSectionsLoading)
        assertNull(state.error)
    }
}
