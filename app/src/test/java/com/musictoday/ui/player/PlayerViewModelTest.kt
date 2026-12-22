package com.musictoday.ui.player

import androidx.lifecycle.viewModelScope
import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.LyricsLine
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import com.musictoday.data.SectionUi
import com.musictoday.player.AudioSource
import com.musictoday.player.Player
import com.musictoday.player.PlayerRepository
import com.musictoday.player.SleepTimerHandle
import com.musictoday.player.SleepTimerScheduler
import com.musictoday.player.StreamInfo
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.AudioFormat
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream

/**
 * Tes unit PlayerViewModel (Task 5C).
 *
 * Ditulis dulu sebelum ViewModel ada (TDD) — tes ini FAIL secara logika
 * sampai PlayerViewModel diimplementasi. Fake didefinisikan di file ini
 * saja, tidak ada file fake bersama.
 *
 * BELUM DIEKSEKUSI di VM ini: Gradle tidak bisa jalan di VM ini
 * (socket Java→Java di loopback rusak; daemon Gradle sehat tapi pesan
 * Build tak pernah sampai — temuan 2026-12-21). Satu-satunya pembuktian
 * adalah CI GitHub Actions; semua tes di file ini belum terbukti lolos
 * sampai CI hijau. Berlaku juga untuk tes I2 + N3 di bawah
 * (antrean/shuffle/repeat dan jalur error bersama).
 *
 * Semua tes memakai [runVmTest], bukan [runTest] langsung — lihat KDoc-nya.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {

    // VM terakhir yang dibuat factory. Scope-nya DIBATALKAN di dalam
    // badan tes (lihat [runVmTest]) — bukan hanya di tearDown: pengamat
    // posisi PlayerViewModel (while(true) + delay(500) di viewModelScope,
    // benar untuk produksi) menjadwalkan delay baru tanpa henti di
    // TestScheduler yang sama, dan runTest 1.9.0 memanggil
    // testScheduler.advanceUntilIdleOr { false } SETELAH badan tes
    // selesai — jadi selama watcher hidup, runTest tidak pernah kembali
    // dan tearDown tidak pernah jalan. Patch 65b5f11 yang hanya
    // membatalkan di tearDown TIDAK menyembuhkan hang ini (CI run
    // 50933865595: log berhenti setelah LibraryViewModelTest tanpa baris
    // baru >3 menit); pembatalan harus terjadi sebelum badan tes selesai.
    // Tiap tes di file ini hanya membuat SATU VM, jadi satu slot cukup.
    private var activeVm: PlayerViewModel? = null

    /** Fake MusicRepository: audio() dari map id -> SongStream, atau throw. */
    private class FakeMusicRepository(
        private val audioById: Map<String, SongStream> = emptyMap(),
        private val audioError: Throwable? = null,
    ) : MusicRepository {
        val audioCalls = mutableListOf<String>()

        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun audio(id: String): SongStream {
            audioCalls.add(id)
            audioError?.let { throw it }
            return audioById[id] ?: throw IllegalArgumentException("lagu tidak dikenal: $id")
        }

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

        override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
            throw UnsupportedOperationException("tidak dipakai tes ini")
    }

    private class FakeAudioSource(vararg infos: StreamInfo) : AudioSource {
        private val queue = ArrayDeque(infos.toList())
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return queue.removeFirst()
        }
    }

    /** Fake AudioSource yang melempar untuk id tertentu (simulasi getAudio gagal). */
    private class FailingAudioSource(
        private val streamById: Map<String, StreamInfo> = emptyMap(),
        private val errorById: Map<String, Throwable> = emptyMap(),
    ) : AudioSource {
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            errorById[id]?.let { throw it }
            return streamById[id] ?: throw IllegalArgumentException("lagu tidak dikenal: $id")
        }
    }

    private class FakePlayer : Player {
        val urls = mutableListOf<String>()
        var playCalls = 0
        var pauseCalls = 0
        var stopCalls = 0
        /** Posisi playback (ms) yang dilaporkan — atur untuk simulasi lagu selesai (Fix Pass 3). */
        var positionMsValue: Long = 0L
        /** D4: durasi yang dilaporkan player (0 = tidak diketahui). */
        var durationMsValue: Long = 0L
        /** D4: posisi yang diminta seekTo, sesuai urutan panggilan. */
        val seekCalls = mutableListOf<Long>()
        /** Bila diisi, play() melempar ini (simulasi PlayerRepository.play() gagal). */
        var throwOnPlay: Throwable? = null
        /** B3: bila diisi, pause()/stop() melempar ini. */
        var throwOnPause: Throwable? = null
        var throwOnStop: Throwable? = null
        /** D4: bila diisi, seekTo() melempar ini (simulasi seek gagal). */
        var throwOnSeek: Throwable? = null

        override fun setMediaUrl(url: String) {
            urls.add(url)
        }

        override fun play() {
            throwOnPlay?.let { throw it }
            playCalls++
        }

        override fun pause() {
            throwOnPause?.let { throw it }
            pauseCalls++
        }

        override fun stop() {
            throwOnStop?.let { throw it }
            stopCalls++
        }

        /** Fix Pass 3: posisi ExoPlayer yang dicuplik pengamat fallback. */
        override fun positionMs(): Long = positionMsValue

        /** D4: durasi ExoPlayer untuk progress bar. */
        override fun durationMs(): Long = durationMsValue

        /** D4: seek — dicatat dan diterapkan ke posisi, seperti ExoPlayer. */
        override fun seekTo(positionMs: Long) {
            throwOnSeek?.let { throw it }
            seekCalls.add(positionMs)
            positionMsValue = positionMs
        }
    }

    private class FakeScheduler : SleepTimerScheduler {
        var scheduledDelayMillis: Long? = null
        var cancelled = false
        private var action: (() -> Unit)? = null

        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle {
            scheduledDelayMillis = delayMillis
            this.action = action
            return SleepTimerHandle {
                cancelled = true
                this.action = null
            }
        }

        /** Majukan waktu: jalankan aksi timer seolah-olah sudah habis. */
        fun fire() {
            action?.invoke()
        }
    }

    /** B3: scheduler yang selalu menolak penjadwalan (simulasi executor mati). */
    private class ThrowingScheduler : SleepTimerScheduler {
        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle =
            throw RuntimeException("scheduler mati")
    }

    private fun songStream(id: String, title: String, author: String, streamUrl: String? = null) = SongStream(
        id = id,
        title = title,
        author = author,
        duration = "5:13",
        durationSeconds = 313uL,
        expiresInSeconds = 21540uL,
        expiresAt = null,
        best = AudioFormat(
            itag = 251u,
            mimeType = "audio/webm; codecs=\"opus\"",
            url = streamUrl ?: "https://example.com/stream-$id",
            bitrate = 152514uL,
            quality = "tiny",
        ),
        fetchedAtUnix = 0uL,
    )

    /** Fake yang mengembalikan StreamInfo berdasarkan id (untuk tes antrean). */
    private class MapAudioSource : AudioSource {
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return StreamInfo(
                url = "https://example.com/stream-$id",
                expiresInSeconds = 3600,
                itag = 251,
            )
        }
    }

    private fun streamInfo(id: String) =
        StreamInfo(url = "https://example.com/stream-$id", expiresInSeconds = 3600, itag = 251)

    @After
    fun tearDown() {
        activeVm?.viewModelScope?.cancel()
        activeVm = null
        Dispatchers.resetMain()
    }

    /**
     * Pengganti [runTest] untuk semua tes di file ini.
     *
     * Setelah badan tes selesai, runTest 1.9.0 menjalankan
     * `testScheduler.advanceUntilIdleOr { false }` (TestBuilders.kt) —
     * tanpa timeout — sebelum @After/tearDown sempat jalan. Pengamat
     * posisi PlayerViewModel (while(true) + delay(500), benar untuk
     * produksi, loop TIDAK diubah) menjadwalkan delay baru tanpa henti
     * di scheduler yang sama selama auto-advance aktif (autoplay /
     * playQueue tanpa playbackEnded), jadi scheduler tak pernah idle
     * dan runTest menggantung selamanya — persis gejala CI run
     * 50933865595. `finally` di sini membatalkan viewModelScope VM
     * SEBELUM badan tes selesai (setelah semua assert), sehingga
     * delay watcher tercabut dari scheduler dan cleanup runTest bisa
     * kembali. Pembatalan juga jalan bila badan tes gagal (assert
     * melempar) — error asli tetap diteruskan, tidak ditelan.
     * tearDown tetap membatalkan sebagai jaring pengaman.
     */
    private fun runVmTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            activeVm?.viewModelScope?.cancel()
            activeVm = null
        }
    }

    /** Buat ViewModel dengan Main + IO test dispatcher agar coroutine jalan sinkron. */
    private fun TestScope.newViewModel(
        repo: FakeMusicRepository,
        playerRepo: PlayerRepository,
        songId: String = "song-1",
        coverUrl: String? = null,
        autoplay: Boolean = false,
        initialQueue: List<QueueTrack> = emptyList(),
        initialQueueIndex: Int = 0,
        playbackEnded: Flow<String>? = null,
    ): PlayerViewModel =
        newViewModelWithDispatcher(
            repo, playerRepo, songId, coverUrl, autoplay, initialQueue, initialQueueIndex,
            playbackEnded,
        ).first

    /**
     * Seperti [newViewModel], tapi mengembalikan dispatcher-nya juga (untuk memajukan timer virtual).
     * Dispatcher terikat ke testScheduler runTest (pola HomeViewModelTest) supaya satu scheduler
     * mengendalikan semua coroutine VM — advanceTimeBy/runCurrent/advanceUntilIdle runTest berlaku
     * juga untuk VM, bukan hanya untuk tes.
     */
    private fun TestScope.newViewModelWithDispatcher(
        repo: FakeMusicRepository,
        playerRepo: PlayerRepository,
        songId: String = "song-1",
        coverUrl: String? = null,
        autoplay: Boolean = false,
        initialQueue: List<QueueTrack> = emptyList(),
        initialQueueIndex: Int = 0,
        playbackEnded: Flow<String>? = null,
    ): Pair<PlayerViewModel, TestDispatcher> {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val vm = PlayerViewModel(
            songId = songId,
            repository = repo,
            player = playerRepo,
            coverUrl = coverUrl,
            dispatcher = dispatcher,
            autoplay = autoplay,
            initialQueue = initialQueue,
            initialQueueIndex = initialQueueIndex,
            playbackEnded = playbackEnded,
        )
        activeVm = vm
        return vm to dispatcher
    }

    @Test
    fun memuatMenampilkanJudulArtisDanDurasiDariAudio() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), FakeScheduler())

        val vm = newViewModel(repo, playerRepo)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals("Negoro Angin", state.title)
        assertEquals("Denny Caknan", state.artist)
        assertEquals("5:13", state.duration)
        assertNull(state.error)
        assertEquals(listOf("song-1"), repo.audioCalls)
    }

    @Test
    fun currentSongForDownload_mengembalikanMetadataLaguSaatIni() = runVmTest {
        // C5-1: tombol "Unduh" memakai ini untuk DownloadWorker.enqueue —
        // metadata harus lengkap (judul/artis/durasi/cover) supaya worker
        // bisa memastikan baris `songs` ada sebelum markDownloaded (I9).
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), FakeScheduler())
        val vm = newViewModel(repo, playerRepo, coverUrl = "https://example.com/cover.jpg")

        val song = vm.currentSongForDownload()

        assertNotNull(song)
        assertEquals("song-1", song?.id)
        assertEquals("Negoro Angin", song?.title)
        assertEquals("Denny Caknan", song?.artistName)
        assertEquals(313, song?.durationSeconds)
        assertEquals("https://example.com/cover.jpg", song?.thumbnailUrl)
    }

    @Test
    fun currentSongForDownload_nullBilaBelumAdaLagu() = runVmTest {
        // C5-1: songId kosong → null (tombol Unduh juga dinonaktifkan).
        val repo = FakeMusicRepository(audioError = RuntimeException("API mati"))
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), FakeScheduler())
        val vm = newViewModel(repo, playerRepo, songId = "")

        assertNull(vm.currentSongForDownload())
    }

    @Test
    fun memuatGagalMenampilkanPesanErrorIndonesiaBukanCrash() = runVmTest {
        val repo = FakeMusicRepository(audioError = RuntimeException("API mati"))
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), FakeScheduler())

        val vm = newViewModel(repo, playerRepo)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertEquals("", state.title)
    }

    // ---- B6: jalur tap lagu dari layar detail (L4 wiring) ----
    // NavGraph destinasi player membangun PlayerViewModel dengan
    // autoplay = true + initialQueue dari daftar yang ditap
    // (pendingQueue.take()). Tes di bawah memakai konstruksi yang sama
    // persis, lalu membuktikan: (1) pengambilan audio benar-benar
    // terjadi saat runtime (calls tercatat di fake), (2) kegagalannya
    // sampai ke state Error — bukan crash, bukan layar loading abadi.
    // Metadata lagu datang dari antrean (N9), jadi load() tidak
    // memanggil audio() untuk metadata; kegagalan muncul di play().

    @Test
    fun tapDariDetail_audioGagal_errorBukanCrash() = runVmTest {
        val repo = threeSongRepo()
        val player = FakePlayer()
        val audioSource = FailingAudioSource(
            streamById = mapOf("song-1" to streamInfo("song-1")),
            errorById = mapOf("song-1" to IOException("jaringan mati")),
        )
        val playerRepo = PlayerRepository(
            audioSource,
            player,
            FakeScheduler(),
            retryDelayMillis = 0, // fetchAudio retry IOException tanpa sleep
        )

        val vm = newViewModel(
            repo,
            playerRepo,
            autoplay = true,
            initialQueue = threeSongTracks(),
        )
        runCurrent()

        // Metadata dari antrean: audio() metadata tidak dipanggil...
        assertTrue(repo.audioCalls.isEmpty())
        // ...tapi pengambilan audio untuk diputar benar-benar dicoba
        // (IOException di-retry sekali oleh fetchAudio).
        assertEquals(listOf("song-1", "song-1"), audioSource.calls)
        assertEquals(0, player.playCalls)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isPlaying)
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        // Metadata antrean tetap tampil meski audio gagal.
        assertEquals("Lagu Satu", state.title)
    }

    @Test
    fun tapDariDetail_audioLinkageError_errorBukanCrash() = runVmTest {
        // B6: kegagalan jembatan native dari AudioSource.getAudio adalah
        // Error, bukan Exception — playGuarded (Exception saja) tidak
        // menangkapnya; tanpa catch LinkageError di playNowAsync,
        // tap lagu dari detail crash. Tes ini gagal sebelum perbaikan B6.
        val repo = threeSongRepo()
        val player = FakePlayer()
        val audioSource = FailingAudioSource(
            errorById = mapOf(
                "song-1" to UnsatisfiedLinkError("dlopen failed: libmusictoday_core.so"),
            ),
        )
        val playerRepo = PlayerRepository(
            audioSource,
            player,
            FakeScheduler(),
            retryDelayMillis = 0,
        )

        val vm = newViewModel(
            repo,
            playerRepo,
            autoplay = true,
            initialQueue = threeSongTracks(),
        )
        runCurrent()

        assertTrue(repo.audioCalls.isEmpty())
        // LinkageError tidak di-retry fetchAudio (hanya IOException).
        assertEquals(listOf("song-1"), audioSource.calls)
        assertEquals(0, player.playCalls)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isPlaying)
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertEquals("Lagu Satu", state.title)
    }

    @Test
    fun tapDariDetail_tanpaAntrean_audioLinkageError_errorBukanCrash() = runVmTest {
        // B6: tanpa antrean awal, load() memanggil repository.audio(id)
        // untuk metadata — LinkageError dari bridge harus jadi Error,
        // bukan crash. Tes ini gagal sebelum catch LinkageError di load().
        val repo = FakeMusicRepository(
            audioError = UnsatisfiedLinkError("dlopen failed: libmusictoday_core.so"),
        )
        val playerRepo = PlayerRepository(
            FakeAudioSource(streamInfo("song-1")),
            FakePlayer(),
            FakeScheduler(),
        )

        val vm = newViewModel(repo, playerRepo, autoplay = true)
        runCurrent()

        assertEquals(listOf("song-1"), repo.audioCalls)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.isPlaying)
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
    }

    @Test
    fun togglePlayPauseMemanggilPlayerPlayLaluPause() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val player = FakePlayer()
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()
        assertEquals(1, player.playCalls)
        assertEquals(listOf("https://example.com/stream-song-1"), player.urls)
        assertTrue(vm.uiState.value.isPlaying)

        vm.togglePlayPause()
        assertEquals(1, player.pauseCalls)
        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test
    fun nextMemanggilPlayerNextDanMemuatLaguBerikutnya() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf(
                "song-1" to songStream("song-1", "Lagu Satu", "Artis A"),
                "song-2" to songStream("song-2", "Lagu Dua", "Artis B"),
            ),
        )
        val player = FakePlayer()
        // MapAudioSource, bukan FakeAudioSource antrean: getAudio("song-2")
        // harus mengembalikan stream song-2 — antrean FakeAudioSource
        // mengembalikan stream pertama apa pun id-nya, jadi next() akan
        // memutar URL lagu yang salah (laten: URL tidak di-assert di sini).
        val playerRepo = PlayerRepository(
            MapAudioSource(),
            player,
            FakeScheduler(),
        )
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()
        vm.next("song-2")

        assertEquals(1, player.stopCalls)
        assertEquals(2, player.playCalls)
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertEquals("Artis B", vm.uiState.value.artist)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun sleepTimerMemanggilRepositoryDenganDelayYangBenar() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val scheduler = FakeScheduler()
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), scheduler)
        val vm = newViewModel(repo, playerRepo)

        vm.setSleepTimer(15)

        assertEquals(15 * 60_000L, scheduler.scheduledDelayMillis)
        assertEquals(15, vm.uiState.value.sleepTimerMinutes)
    }

    @Test
    fun sleepTimerHabisMenjedaPlaybackDanSleepTimerNolMembatalkan() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val player = FakePlayer()
        val scheduler = FakeScheduler()
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), player, scheduler)
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)

        vm.setSleepTimer(30)
        scheduler.fire()
        assertEquals(1, player.pauseCalls)
        assertFalse(vm.uiState.value.isPlaying)
        assertNull(vm.uiState.value.sleepTimerMinutes)

        vm.setSleepTimer(0)
        assertTrue(scheduler.cancelled)
        assertNull(vm.uiState.value.sleepTimerMinutes)
    }

    // ---- Tambahan agen #8 (UI Player/Lyrics): cover, judul/artis, previous ----

    @Test
    fun coverUrlNullTidakMembuatLayarCrashDanJudulTetapTampil() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), FakeScheduler())

        val vm = newViewModel(repo, playerRepo, coverUrl = null)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.coverUrl)
        assertEquals("Negoro Angin", state.title)
        assertEquals("Denny Caknan", state.artist)
        assertNull(state.error)
    }

    @Test
    fun coverUrlKosongDinormalisasiJadiNull() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), FakeScheduler())

        val vm = newViewModel(repo, playerRepo, coverUrl = "   ")

        assertNull(vm.uiState.value.coverUrl)
        assertEquals("Negoro Angin", vm.uiState.value.title)
    }

    @Test
    fun coverUrlTerisiDipertahankan() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), FakeScheduler())

        val vm = newViewModel(repo, playerRepo, coverUrl = "https://example.com/cover-w120.jpg")

        assertEquals("https://example.com/cover-w120.jpg", vm.uiState.value.coverUrl)
    }

    @Test
    fun judulDanArtisKosongDariApiDigantiTeksPengganti() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "", "  ")),
        )
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), FakeScheduler())

        val vm = newViewModel(repo, playerRepo)

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals("Judul tidak diketahui", state.title)
        assertEquals("Artis tidak diketahui", state.artist)
        assertNull(state.error)
    }

    @Test
    fun previousMemanggilPlayerNextDanMemuatLaguSebelumnya() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf(
                "song-1" to songStream("song-1", "Lagu Satu", "Artis A"),
                "song-0" to songStream("song-0", "Lagu Nol", "Artis Z"),
            ),
        )
        val player = FakePlayer()
        // MapAudioSource, bukan FakeAudioSource antrean — lihat komentar
        // yang sama di nextMemanggilPlayerNextDanMemuatLaguBerikutnya.
        val playerRepo = PlayerRepository(
            MapAudioSource(),
            player,
            FakeScheduler(),
        )
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()
        vm.previous("song-0")

        assertEquals(1, player.stopCalls)
        assertEquals(2, player.playCalls)
        assertEquals("Lagu Nol", vm.uiState.value.title)
        assertEquals("Artis Z", vm.uiState.value.artist)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun togglePlayPauseGagalMenampilkanErrorBukanCrash() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val player = FakePlayer().apply { throwOnPlay = RuntimeException("URL kedaluwarsa") }
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()

        val state = vm.uiState.value
        assertFalse(state.isPlaying)
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
    }

    @Test
    fun sleepTimerNegatifMembatalkanTanpaMenjadwalkan() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val scheduler = FakeScheduler()
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), FakePlayer(), scheduler)
        val vm = newViewModel(repo, playerRepo)

        vm.setSleepTimer(-5)

        assertNull(scheduler.scheduledDelayMillis)
        assertNull(vm.uiState.value.sleepTimerMinutes)
    }

    @Test
    fun nextGagalMenampilkanErrorDanIsPlayingJadiFalseBukanCrash() = runVmTest {
        val repo = FakeMusicRepository(
            audioById = mapOf(
                "song-1" to songStream("song-1", "Lagu Satu", "Artis A"),
                "song-2" to songStream("song-2", "Lagu Dua", "Artis B"),
            ),
        )
        val player = FakePlayer()
        // Premis lama ("antrean FakeAudioSource habis") kedaluwarsa sejak
        // Fix Pass 3: play awal memakai prefetched stream lewat
        // playWithStream, jadi getAudio TIDAK dipanggil dan antrean tidak
        // habis. Kegagalan next() disimulasikan eksplisit: getAudio
        // melempar IOException hanya untuk "song-2".
        val playerRepo = PlayerRepository(
            FailingAudioSource(
                streamById = mapOf("song-1" to streamInfo("song-1")),
                errorById = mapOf("song-2" to IOException("jaringan mati")),
            ),
            player,
            FakeScheduler(),
            retryDelayMillis = 0, // fetchAudio retry IOException tanpa sleep
        )
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        vm.next("song-2")

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertFalse(state.isPlaying)
        assertEquals("Lagu Satu", state.title)
    }

    // ---- I2 + N3 (fix pass): antrean/shuffle/repeat + jalur error bersama ----
    // BELUM TERVERIFIKASI: Gradle tidak bisa dijalankan di VM ini (blocker
    // approval, Malik belum memutuskan).

    private fun threeSongRepo(): FakeMusicRepository = FakeMusicRepository(
        audioById = mapOf(
            "song-1" to songStream("song-1", "Lagu Satu", "Artis A"),
            "song-2" to songStream("song-2", "Lagu Dua", "Artis B"),
            "song-3" to songStream("song-3", "Lagu Tiga", "Artis C"),
        ),
    )

    private fun TestScope.newQueueViewModel(
        playerRepo: PlayerRepository,
        songId: String = "song-1",
    ): PlayerViewModel = newViewModel(threeSongRepo(), playerRepo, songId = songId)

    @Test
    fun setQueueMemuatLaguAwalAntrean() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newQueueViewModel(playerRepo)

        vm.setQueue(listOf("song-2", "song-3"), startIndex = 1)

        val state = vm.uiState.value
        assertEquals("Lagu Tiga", state.title)
        assertEquals("Artis C", state.artist)
        assertEquals("song-3", state.songId)
        assertNull(state.error)
    }

    @Test
    fun nextTanpaArgumenMajuDalamAntreanDanMemuatInfoLagu() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newQueueViewModel(playerRepo)

        vm.setQueue(listOf("song-1", "song-2", "song-3"))
        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)

        vm.next()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertEquals("Artis B", vm.uiState.value.artist)
        assertTrue(vm.uiState.value.isPlaying)

        vm.next()
        assertEquals("Lagu Tiga", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun nextTanpaArgumenDiUjungAntreanRepeatOffMenghentikanPlayback() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newQueueViewModel(playerRepo)

        vm.setQueue(listOf("song-1", "song-2"))
        vm.togglePlayPause()
        vm.next()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)

        vm.next()
        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test
    fun previousTanpaArgumenMundurDalamAntrean() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newQueueViewModel(playerRepo)

        vm.setQueue(listOf("song-1", "song-2", "song-3"), startIndex = 2)
        vm.togglePlayPause()
        assertEquals("Lagu Tiga", vm.uiState.value.title)

        vm.previous()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun toggleShuffleMengubahStateUi() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newQueueViewModel(playerRepo)

        assertFalse(vm.uiState.value.isShuffleEnabled)
        vm.toggleShuffle()
        assertTrue(vm.uiState.value.isShuffleEnabled)
        vm.toggleShuffle()
        assertFalse(vm.uiState.value.isShuffleEnabled)
    }

    @Test
    fun toggleRepeatModeBersiklusOffAllOneOff() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newQueueViewModel(playerRepo)

        assertEquals(com.musictoday.player.RepeatMode.OFF, vm.uiState.value.repeatMode)
        vm.toggleRepeatMode()
        assertEquals(com.musictoday.player.RepeatMode.ALL, vm.uiState.value.repeatMode)
        vm.toggleRepeatMode()
        assertEquals(com.musictoday.player.RepeatMode.ONE, vm.uiState.value.repeatMode)
        vm.toggleRepeatMode()
        assertEquals(com.musictoday.player.RepeatMode.OFF, vm.uiState.value.repeatMode)
    }

    @Test
    fun nextTanpaArgumenDenganRepeatAllKembaliKeAwal() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newQueueViewModel(playerRepo)

        vm.setQueue(listOf("song-1", "song-2"))
        vm.toggleRepeatMode() // OFF -> ALL
        vm.togglePlayPause()
        vm.next()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        vm.next()
        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun playbackErrorDariLuarJalurVm_tampilDiUiState() = runVmTest {
        // I2: kegagalan yang terjadi DI LUAR togglePlayPause ViewModel
        // (mis. PlaybackService di background) tetap sampai ke user lewat
        // playbackError yang diamati ViewModel.
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(repo, playerRepo)
        assertNull(vm.uiState.value.error)

        // Simulasi kegagalan jalur background: repository gagal memutar
        // dan mengisi playbackError — ViewModel tidak memanggil play().
        playerRepo.reportPlaybackError("Gagal memutar lagu. Coba lagi.")
        runCurrent()

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
    }

    @Test
    fun togglePlayPauseGagal_menampilkanPesanDariJalurErrorRepository() = runVmTest {
        // I2: pesan error yang tampil berasal dari repository (Indonesia,
        // tanpa stack trace), bukan pesan generik ViewModel semata.
        val repo = FakeMusicRepository(
            audioById = mapOf("song-1" to songStream("song-1", "Negoro Angin", "Denny Caknan")),
        )
        val player = FakePlayer().apply { throwOnPlay = RuntimeException("URL kedaluwarsa") }
        val playerRepo = PlayerRepository(FakeAudioSource(streamInfo("song-1")), player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()

        val state = vm.uiState.value
        assertFalse(state.isPlaying)
        assertNotNull(state.error)
        assertFalse(state.error!!.contains("RuntimeException"))
        assertFalse(state.error!!.contains("at com.musictoday"))
    }

    // ---- Fix Pass 2 (F3 / UX-07 / N9) ----
    // BELUM TERVERIFIKASI: Gradle tidak bisa dijalankan di VM ini (blocker
    // approval, Malik belum memutuskan). Tes ditulis, belum terbukti lolos.

    private fun twoSongTracks() = listOf(
        QueueTrack("song-1", "Lagu Satu", "Artis A", durationSeconds = 2),
        QueueTrack("song-2", "Lagu Dua", "Artis B", durationSeconds = 2),
    )

    private fun threeSongTracks() = listOf(
        QueueTrack("song-1", "Lagu Satu", "Artis A", durationSeconds = 2),
        QueueTrack("song-2", "Lagu Dua", "Artis B", durationSeconds = 2),
        QueueTrack("song-3", "Lagu Tiga", "Artis C", durationSeconds = 2),
    )

    // ---- F3: next()/previous() dengan antrean kosong ----

    @Test
    fun nextTanpaArgumenDenganAntreanKosongTidakMengubahIsPlaying() = runVmTest {
        // F3 (regresi FINAL-REVIEW-2): dulu next() di antrean kosong
        // membalik isPlaying jadi false padahal audio masih jalan.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)

        vm.next()

        val state = vm.uiState.value
        assertTrue(state.isPlaying)
        assertEquals("Lagu Satu", state.title)
        assertNull(state.error)
        assertEquals(0, player.stopCalls) // repository tidak menghentikan audio
    }

    @Test
    fun previousTanpaArgumenDenganAntreanKosongTidakMengubahState() = runVmTest {
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.togglePlayPause()
        vm.previous()

        val state = vm.uiState.value
        assertTrue(state.isPlaying)
        assertEquals("Lagu Satu", state.title)
        assertEquals(0, player.stopCalls)
    }

    @Test
    fun nextTanpaArgumenDiUjungAntreanBenarBenarMenghentikanPlayback() = runVmTest {
        // Pembeda F3: null karena UJUNG antrean (bukan antrean kosong) —
        // repository sudah stop, jadi isPlaying false DAN stop dipanggil.
        // Total stopCalls 2, bukan 1: next() pertama sudah stop sekali
        // (nextWithStream/nextInternal menghentikan lagu yang sedang
        // jalan sebelum memutar lagu berikut — perilaku yang
        // didokumentasikan di PlayerViewModel.next(id)), lalu next()
        // kedua di ujung antrean stop sekali lagi. Hitungan lama (1)
        // melupakan stop pertama itu.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.setQueue(listOf("song-1", "song-2"))
        vm.togglePlayPause()
        vm.next()
        assertEquals("Lagu Dua", vm.uiState.value.title)

        vm.next()

        assertFalse(vm.uiState.value.isPlaying)
        assertEquals(2, player.stopCalls)
    }

    // ---- UX-07: autoplay saat tap + lagu berikutnya otomatis ----

    @Test
    fun autoplayMemutarOtomatisSetelahLoadTanpaMenekanPutar() = runVmTest {
        val player = FakePlayer()
        val audioSource = MapAudioSource()
        val playerRepo = PlayerRepository(audioSource, player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, autoplay = true)

        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(1, player.playCalls)
        assertEquals("Lagu Satu", vm.uiState.value.title)
    }

    @Test
    fun autoplayTidakMemutarUlangLaguYangSedangBerjalan() = runVmTest {
        // Dibuka dari MiniPlayer saat lagu jalan: jangan putar ulang dari awal.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        playerRepo.play("song-1")
        assertEquals(1, player.playCalls)

        val vm = newViewModel(threeSongRepo(), playerRepo, autoplay = true)

        assertEquals(1, player.playCalls) // tidak ada pemutaran ulang
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals("Lagu Satu", vm.uiState.value.title)
    }

    @Test
    fun playQueueMengisiAntreanDanLangsungMemutar() = runVmTest {
        val repo = threeSongRepo()
        val player = FakePlayer()
        val audioSource = MapAudioSource()
        val playerRepo = PlayerRepository(audioSource, player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)
        // Init VM sudah memanggil audio() sekali untuk metadata (tanpa
        // antrean awal); bersihkan supaya yang diukur hanya playQueue.
        repo.audioCalls.clear()

        vm.playQueue(threeSongTracks())

        assertEquals(listOf("song-1", "song-2", "song-3"), playerRepo.queue)
        assertEquals(1, player.playCalls)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertEquals("0:02", vm.uiState.value.duration)
        // N9: metadata dari antrean → audio() metadata tidak dipanggil.
        assertTrue(repo.audioCalls.isEmpty())
        // Prefetched stream dari load("song-1") dipakai playNow lewat
        // playWithStream — AudioSource.getAudio tidak dipanggil sama sekali.
        assertTrue(audioSource.calls.isEmpty())
    }

    @Test
    fun playQueueDenganStartIndexMemutarLaguYangDitap() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks(), startIndex = 2)

        assertEquals("Lagu Tiga", vm.uiState.value.title)
        assertEquals("song-3", vm.uiState.value.songId)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(listOf("song-1", "song-2", "song-3"), playerRepo.queue)
    }

    @Test
    fun playQueueKosongTidakMelakukanApaApa() = runVmTest {
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(emptyList())

        assertEquals(0, player.playCalls)
        assertFalse(vm.uiState.value.isPlaying)
        assertTrue(playerRepo.queue.isEmpty())
    }

    @Test
    fun onSongFinishedMajuKeLaguBerikutnyaDalamAntrean() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        vm.onSongFinished()

        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        vm.onSongFinished()
        assertEquals("Lagu Tiga", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun onSongFinishedDiLaguTerakhirMenghentikanPlayback() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(twoSongTracks(), startIndex = 1)
        assertEquals("Lagu Dua", vm.uiState.value.title)
        vm.onSongFinished()

        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test
    fun onSongFinishedSaatDijedaTidakMaju() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        vm.togglePlayPause() // jeda
        assertFalse(vm.uiState.value.isPlaying)
        vm.onSongFinished()

        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertFalse(vm.uiState.value.isPlaying)
    }

    // ---- Fix Pass 3 item 3: timer durasi -> sinyal selesai ExoPlayer ----
    // BELUM TERVERIFIKASI: Gradle tidak bisa dijalankan di VM ini (blocker
    // approval, Malik belum memutuskan). Tes ditulis, belum terbukti lolos.
    // Timer durasi lama (`delay(durasi)`) DIHAPUS — tes timer lamanya ikut
    // dihapus dan diganti tes di bawah: sinyal STATE_ENDED (Flow id lagu,
    // lihat `playbackEnded`) + pengamat posisi fallback (`positionMs`).

    /**
     * Flow STATE_ENDED palsu: emit id lagu yang "selesai" dari ExoPlayer.
     * Setelah emit, tes memanggil runCurrent() supaya rantai kolektor
     * playbackEnded → onSongFinished → advance() → load() selesai sebelum
     * assert (B1) — jangan mengandalkan eksekusi eager dispatcher saja.
     */
    private fun endedFlow() = MutableSharedFlow<String>(extraBufferCapacity = 1)

    @Test
    fun endedFlowMajuKeLaguBerikutnyaDalamAntrean() = runVmTest {
        val ended = endedFlow()
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, playbackEnded = ended)

        vm.playQueue(threeSongTracks())
        assertEquals("Lagu Satu", vm.uiState.value.title)

        ended.emit("song-1")
        runCurrent()

        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun endedFlowGandaHanyaMajuSatuLagu() = runVmTest {
        // (b) STATE_ENDED terkirim dua kali — baik berurutan cepat maupun
        // sesudah advance selesai (event basi) — hanya maju SATU lagu.
        val ended = endedFlow()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, playbackEnded = ended)

        vm.playQueue(threeSongTracks())
        assertEquals(1, player.playCalls)

        ended.emit("song-1")
        ended.emit("song-1")
        runCurrent()

        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(2, player.playCalls) // awal + SATU advance
    }

    @Test
    fun endedFlowDiLaguTerakhirMenghentikanPlayback() = runVmTest {
        val ended = endedFlow()
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, playbackEnded = ended)

        vm.playQueue(twoSongTracks(), startIndex = 1)
        assertEquals("Lagu Dua", vm.uiState.value.title)
        ended.emit("song-2")
        runCurrent()

        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test
    fun endedFlowSaatDijedaTidakMaju() = runVmTest {
        val ended = endedFlow()
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, playbackEnded = ended)

        vm.playQueue(threeSongTracks())
        vm.togglePlayPause() // jeda
        assertFalse(vm.uiState.value.isPlaying)
        ended.emit("song-1")
        runCurrent()

        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertFalse(vm.uiState.value.isPlaying)
    }

    @Test
    fun endedFlowTidakAktifTanpaAutoplay() = runVmTest {
        // Kontrak lama dipertahankan: sesi tanpa autoplay/playQueue tidak
        // auto-advance — sinyal ended diabaikan.
        val ended = endedFlow()
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, playbackEnded = ended)

        vm.togglePlayPause() // putar manual, tanpa autoplay
        assertTrue(vm.uiState.value.isPlaying)
        ended.emit("song-1")
        runCurrent()

        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun endedFlowBasiSetelahGantiLaguManualDiabaikan() = runVmTest {
        // Event untuk lagu lama yang datang SESUDAH user pindah manual
        // tidak boleh memajukan lagu yang baru.
        val ended = endedFlow()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, playbackEnded = ended)

        vm.playQueue(threeSongTracks())
        vm.next() // manual ke Lagu Dua
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertEquals(2, player.playCalls)

        ended.emit("song-1") // basi: lagu Satu sudah ditinggalkan
        runCurrent()

        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertEquals(2, player.playCalls)

        ended.emit("song-2") // yang benar: maju ke Lagu Tiga
        runCurrent()
        assertEquals("Lagu Tiga", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun endedFlowDenganRepeatOneMemutarUlangLaguYangSama() = runVmTest {
        val ended = endedFlow()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, playbackEnded = ended)

        vm.playQueue(threeSongTracks())
        vm.toggleRepeatMode() // OFF -> ALL
        vm.toggleRepeatMode() // ALL -> ONE
        assertEquals(com.musictoday.player.RepeatMode.ONE, vm.uiState.value.repeatMode)

        ended.emit("song-1")
        runCurrent()
        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)

        // Selesai lagi setelah diputar ulang: tetap lagu yang sama
        // (penanda sekali-tangani direset tiap load).
        ended.emit("song-1")
        runCurrent()
        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(3, player.playCalls) // awal + 2 putar ulang
    }

    @Test
    fun endedFlowDenganRepeatAllKembaliKeAwalAntrean() = runVmTest {
        val ended = endedFlow()
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo, playbackEnded = ended)

        vm.playQueue(twoSongTracks(), startIndex = 1)
        vm.toggleRepeatMode() // OFF -> ALL
        assertEquals("Lagu Dua", vm.uiState.value.title)

        ended.emit("song-2")
        runCurrent()

        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun posisiMencapaiDurasiMemajukanLaguBerikutnya() = runVmTest {
        // Pengamat posisi fallback (tanpa Flow STATE_ENDED): posisi nyata
        // ExoPlayer mencapai durasi lagu (2 detik) -> maju otomatis.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val (vm, dispatcher) = newViewModelWithDispatcher(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        assertEquals("Lagu Satu", vm.uiState.value.title)

        player.positionMsValue = 2_000 // lagu Satu habis diputar
        dispatcher.scheduler.advanceTimeBy(500)
        dispatcher.scheduler.runCurrent()

        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun posisiDiamSaatBufferingTidakMemajukanLagu() = runVmTest {
        // Inti perbaikan timer lama: waktu dinding lewat durasi lagu
        // (10 detik > 2 detik) TAPI posisi ExoPlayer diam (buffering) ->
        // lagu TIDAK maju. Timer lama akan memajukan di sini.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val (vm, dispatcher) = newViewModelWithDispatcher(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        assertEquals("Lagu Satu", vm.uiState.value.title)

        player.positionMsValue = 0 // audio tertahan, posisi tidak jalan
        dispatcher.scheduler.advanceTimeBy(10_000)
        dispatcher.scheduler.runCurrent()

        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun pengamatPosisiMatiBilaFlowEndedDipasok() = runVmTest {
        // Bila sinyal listener dipasok, pengamat posisi TIDAK jalan:
        // posisi di ujung durasi saja tidak memajukan — hanya emit Flow.
        val ended = endedFlow()
        val player = FakePlayer().apply { positionMsValue = 2_000 }
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val (vm, dispatcher) = newViewModelWithDispatcher(
            threeSongRepo(), playerRepo, playbackEnded = ended,
        )

        vm.playQueue(threeSongTracks())
        dispatcher.scheduler.advanceTimeBy(5_000)
        dispatcher.scheduler.runCurrent()

        assertEquals("Lagu Satu", vm.uiState.value.title)

        ended.emit("song-1")
        runCurrent()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
    }

    // ---- D4: progress bar + seek + antrean ----
    // BELUM TERVERIFIKASI: Gradle tidak bisa dijalankan di VM ini (blocker
    // approval, Malik belum memutuskan). Tes ditulis, belum terbukti lolos.

    @Test
    fun progressBar_mengikutiPosisiExoPlayer() = runVmTest {
        // Pengamat posisi menulis positionMs/durationMs ke state tiap
        // 500 ms — progress bar layar membaca state ini.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val (vm, dispatcher) = newViewModelWithDispatcher(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        assertEquals(0L, vm.uiState.value.positionMs)
        assertEquals(2_000L, vm.uiState.value.durationMs) // metadata lagu Satu (2 dtk)

        player.positionMsValue = 1_500
        dispatcher.scheduler.advanceTimeBy(500)
        dispatcher.scheduler.runCurrent()

        assertEquals(1_500L, vm.uiState.value.positionMs)
        assertEquals(2_000L, vm.uiState.value.durationMs)
        assertEquals("Lagu Satu", vm.uiState.value.title) // belum habis: tidak maju
    }

    @Test
    fun progressBar_tetapBerjalanBilaFlowEndedDipasok() = runVmTest {
        // Jalur produksi (MainActivity me-wiring STATE_ENDED): pengamat
        // tetap memutakhirkan progress, tapi TIDAK memajukan lagu —
        // hanya emit Flow yang memajukan (D4 tidak boleh merusak ini).
        val ended = endedFlow()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val (vm, dispatcher) = newViewModelWithDispatcher(
            threeSongRepo(), playerRepo, playbackEnded = ended,
        )

        vm.playQueue(threeSongTracks())
        player.positionMsValue = 1_000
        dispatcher.scheduler.advanceTimeBy(500)
        dispatcher.scheduler.runCurrent()

        assertEquals(1_000L, vm.uiState.value.positionMs)
        assertEquals("Lagu Satu", vm.uiState.value.title)
    }

    @Test
    fun progressBar_memakaiDurasiPlayerBilaDiketahui() = runVmTest {
        // Durasi ExoPlayer mengalahkan metadata bila keduanya ada.
        val player = FakePlayer().apply { durationMsValue = 313_000L }
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val (vm, dispatcher) = newViewModelWithDispatcher(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        dispatcher.scheduler.advanceTimeBy(500)
        dispatcher.scheduler.runCurrent()

        assertEquals(313_000L, vm.uiState.value.durationMs)
    }

    @Test
    fun seek_melompatKePosisiDanMemanggilPlayerSeekTo() = runVmTest {
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        vm.seekTo(1_000)

        assertEquals(listOf(1_000L), player.seekCalls)
        assertEquals(1_000L, vm.uiState.value.positionMs)
        assertTrue(vm.uiState.value.isPlaying) // seek tidak mengubah status putar
    }

    @Test
    fun seek_dijepitKeDurasiLagu() = runVmTest {
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        vm.seekTo(99_000)

        assertEquals(listOf(2_000L), player.seekCalls)
        assertEquals(2_000L, vm.uiState.value.positionMs)
    }

    @Test
    fun seekPreview_mengubahPosisiTampilanTanpaMemanggilPlayer() = runVmTest {
        // Geser slider: state ikut jari, ExoPlayer baru disentuh saat
        // jari dilepas (seekTo) — satu panggilan seek, bukan tiap tick.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        vm.seekPreview(800)
        vm.seekPreview(1_200)

        assertEquals(1_200L, vm.uiState.value.positionMs)
        assertTrue(player.seekCalls.isEmpty())

        vm.seekTo(1_200)

        assertEquals(listOf(1_200L), player.seekCalls)
    }

    @Test
    fun seekGagal_menampilkanPesanErrorBukanCrash() = runVmTest {
        val player = FakePlayer().apply {
            throwOnSeek = IllegalStateException("seek gagal")
        }
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        vm.seekTo(1_000)

        assertNotNull(vm.uiState.value.error)
        assertTrue(vm.uiState.value.isPlaying) // lagu tetap jalan
    }

    @Test
    fun antrean_ditampilkanDalamUrutanPutarDenganLaguSaatIni() = runVmTest {
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())

        val state = vm.uiState.value
        assertEquals(listOf("song-1", "song-2", "song-3"), state.queue.map { it.id })
        assertEquals(0, state.queueCurrentIndex)
        assertEquals("Lagu Satu", state.queue[0].title)
        assertEquals("Lagu Tiga", state.queue[2].title)
    }

    @Test
    fun tapAntrean_pindahKeLaguYangDitap() = runVmTest {
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        vm.playQueueTrack("song-3")

        assertEquals("song-3", vm.uiState.value.songId)
        assertEquals("Lagu Tiga", vm.uiState.value.title)
        assertEquals(2, vm.uiState.value.queueCurrentIndex)
        assertTrue(vm.uiState.value.isPlaying)
    }

    @Test
    fun tapAntrean_laguSaatIniTidakMemutarUlang() = runVmTest {
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        val callsBefore = player.playCalls
        vm.playQueueTrack("song-1")

        assertEquals(callsBefore, player.playCalls)
        assertEquals("Lagu Satu", vm.uiState.value.title)
    }

    @Test
    fun tapAntrean_idDiLuarAntreanDiabaikan() = runVmTest {
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.playQueue(threeSongTracks())
        vm.playQueueTrack("song-tidak-ada")

        assertEquals("Lagu Satu", vm.uiState.value.title)
        assertEquals("song-1", vm.uiState.value.songId)
    }

    // ---- N9: satu pemutaran = satu audio() ----

    @Test
    fun konstruktorDenganAntreanAwalTidakMemanggilAudioUntukMetadata() = runVmTest {
        // Jalur NavGraph: factory menerima antrean + autoplay.
        val repo = threeSongRepo()
        val player = FakePlayer()
        val audioSource = MapAudioSource()
        val playerRepo = PlayerRepository(audioSource, player, FakeScheduler())
        val vm = newViewModel(
            repo,
            playerRepo,
            autoplay = true,
            initialQueue = threeSongTracks(),
            initialQueueIndex = 1,
        )

        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertEquals("song-2", vm.uiState.value.songId)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(listOf("song-1", "song-2", "song-3"), playerRepo.queue)
        assertTrue(repo.audioCalls.isEmpty())
        assertEquals(listOf("song-2"), audioSource.calls)
    }

    @Test
    fun loadUlangLaguYangSamaMemakaiCacheMetadataBukanAudioLagi() = runVmTest {
        val repo = threeSongRepo()
        val playerRepo = PlayerRepository(MapAudioSource(), FakePlayer(), FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        assertEquals(listOf("song-1"), repo.audioCalls)
        vm.load("song-1")

        assertEquals(listOf("song-1"), repo.audioCalls)
        assertEquals("Lagu Satu", vm.uiState.value.title)
    }

    @Test
    fun tanpaMetadataLoadTetapMemakaiAudioUntukJudul() = runVmTest {
        // N9 (Fix Pass 3 item 2, diperbarui Fix Pass 4 item 1): buka
        // player langsung tanpa metadata daftar — load() memanggil
        // audio() SATU kali untuk judul/artis, dan stream hasil panggilan
        // itu dipakai playNow lewat playWithStream — jadi total 1x
        // audio(), bukan 2x. audioSource.getAudio TIDAK dipanggil lagi.
        // (Versi lama tes ini mengassert 2x — kedaluwarsa sejak
        // playWithStream mendarat di Fix Pass 3 dan belum pernah
        // dieksekusi karena blocker Gradle.)
        val repo = threeSongRepo()
        val audioSource = MapAudioSource()
        val playerRepo = PlayerRepository(audioSource, FakePlayer(), FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        assertEquals(listOf("song-1"), repo.audioCalls)
        vm.togglePlayPause()

        assertEquals(listOf("song-1"), repo.audioCalls)
        assertTrue(audioSource.calls.isEmpty())
        assertTrue(vm.uiState.value.isPlaying)
    }

    // ---- Fix Pass 4 item 1 (residu N9): advance/next tanpa argumen 1x audio() ----
    //
    // RED (TDD): PlayerViewModel belum memakai peekNextId() saat tes
    // ditulis — advance() memutar dulu (1x audio lewat AudioSource),
    // lalu load() memanggil repository.audio() lagi untuk metadata bila
    // trackMeta miss (2x total). Tes di bawah gagal sampai advance()
    // memakai peek + prefetch + nextWithStream.
    // BELUM TERVERIFIKASI — sama seperti tes lain di file ini: Gradle
    // belum bisa dijalankan di VM ini.

    @Test
    fun nextTanpaArgumenDenganTrackMetaMiss_hanyaSatuPanggilanAudio() = runVmTest {
        // Residu N9: antrean diisi lewat setQueue(ids) TANPA metadata
        // daftar (trackMeta kosong) — tiap lagu berikut sebelumnya
        // memanggil audio() 2x (play + load). Dengan peekNextId +
        // prefetch, advance() harus total 1x audio() per lagu berikut:
        // repository.audio() sekali (prefetch metadata+stream),
        // AudioSource.getAudio 0x (nextWithStream memakai stream itu).
        val repo = threeSongRepo()
        val audioSource = MapAudioSource()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(audioSource, player, FakeScheduler())
        // newViewModel(repo, ...) — BUKAN newQueueViewModel: helper itu
        // membuat threeSongRepo() sendiri, sehingga repo.audioCalls yang
        // diassert di bawah tidak pernah terisi (instansi repo yang
        // dipakai VM berbeda dari yang dipegang tes).
        val vm = newViewModel(repo, playerRepo)

        vm.setQueue(listOf("song-1", "song-2", "song-3"))
        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        // Bersihkan hitungan: yang diukur hanya advance() berikutnya.
        repo.audioCalls.clear()
        audioSource.calls.clear()

        vm.next()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(listOf("song-2"), repo.audioCalls)
        assertTrue(audioSource.calls.isEmpty())

        vm.next()
        assertEquals("Lagu Tiga", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(listOf("song-2", "song-3"), repo.audioCalls)
        assertTrue(audioSource.calls.isEmpty())
    }

    @Test
    fun previousTanpaArgumenDenganTrackMetaMiss_hanyaSatuPanggilanAudio() = runVmTest {
        // Jalur mundur punya residu yang sama: previous() memutar dulu
        // lalu load() memanggil audio() lagi bila metadata miss.
        val repo = threeSongRepo()
        val audioSource = MapAudioSource()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(audioSource, player, FakeScheduler())
        // newViewModel(repo, ...) — BUKAN newQueueViewModel: helper itu
        // membuat threeSongRepo() sendiri, sehingga repo.audioCalls yang
        // diassert di bawah tidak pernah terisi (instansi repo yang
        // dipakai VM berbeda dari yang dipegang tes).
        val vm = newViewModel(repo, playerRepo)

        vm.setQueue(listOf("song-1", "song-2", "song-3"), startIndex = 2)
        vm.togglePlayPause()
        assertEquals("Lagu Tiga", vm.uiState.value.title)
        repo.audioCalls.clear()
        audioSource.calls.clear()

        vm.previous()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(listOf("song-2"), repo.audioCalls)
        assertTrue(audioSource.calls.isEmpty())
    }

    @Test
    fun nextTanpaArgumenDenganTrackMetaAda_tetapSatuPanggilanAudio() = runVmTest {
        // Metadata sudah diketahui (playQueue dari daftar): tidak ada
        // prefetch repository.audio(); satu-satunya audio() adalah
        // getAudio di dalam player.next(id) — total tetap 1x.
        val repo = threeSongRepo()
        val audioSource = MapAudioSource()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(audioSource, player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        vm.playQueue(threeSongTracks())
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals("Lagu Satu", vm.uiState.value.title)
        repo.audioCalls.clear()
        audioSource.calls.clear()

        vm.next()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        assertTrue(repo.audioCalls.isEmpty())
        assertEquals(listOf("song-2"), audioSource.calls)
    }

    @Test
    fun onSongFinishedDenganTrackMetaMiss_hanyaSatuPanggilanAudio() = runVmTest {
        // Auto-advance (lagu selesai) memakai advance() yang sama —
        // residu 2x juga harus hilang di jalur ini.
        val repo = threeSongRepo()
        val audioSource = MapAudioSource()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(audioSource, player, FakeScheduler())
        // newViewModel(repo, ...) — BUKAN newQueueViewModel: helper itu
        // membuat threeSongRepo() sendiri, sehingga repo.audioCalls yang
        // diassert di bawah tidak pernah terisi (instansi repo yang
        // dipakai VM berbeda dari yang dipegang tes).
        val vm = newViewModel(repo, playerRepo)

        vm.setQueue(listOf("song-1", "song-2", "song-3"))
        vm.togglePlayPause()
        repo.audioCalls.clear()
        audioSource.calls.clear()

        vm.onSongFinished()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(listOf("song-2"), repo.audioCalls)
        assertTrue(audioSource.calls.isEmpty())
    }

    @Test
    fun nextTanpaArgumenPrefetchGagal_jatuhKeJalurLamaDanLaguTetapJalan() = runVmTest {
        // Prefetch gagal (repository.audio lagu berikut melempar):
        // advance() jatuh kembali ke jalur lama — player.next() memutar
        // lewat AudioSource (1x getAudio), load() gagal memuat metadata
        // dan menampilkan error, tapi lagu tetap jalan (isPlaying true),
        // seperti perilaku sebelum Fix Pass 4.
        val repo = FakeMusicRepository(
            audioById = mapOf(
                "song-1" to songStream("song-1", "Lagu Satu", "Artis A"),
            ),
        )
        val audioSource = MapAudioSource()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(audioSource, player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        vm.setQueue(listOf("song-1", "song-2"))
        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        repo.audioCalls.clear()
        audioSource.calls.clear()

        vm.next()

        assertTrue(vm.uiState.value.isPlaying)
        assertNotNull(vm.uiState.value.error)
        assertEquals(listOf("song-2"), audioSource.calls)
        // Prefetch (gagal) + load (gagal) = 2x repository.audio — jalur
        // fallback lama; yang dijamin di sini hanya lagu tetap jalan.
        assertEquals(listOf("song-2", "song-2"), repo.audioCalls)
    }

    // ---- B3: hardening modul PLAYER — tiap kegagalan engine → Error, bukan crash ----
    // L4: tiap tes memicu kegagalan lewat fake lalu membuktikan state
    // error Indonesia tampil di uiState (jalur yang benar-benar dipakai
    // runtime), tanpa mengubah perilaku sukses (tes lama di atas tetap
    // berlaku apa adanya).

    @Test
    fun nextBerargumenStopGagalMenampilkanErrorDanIsPlayingJadiFalse() = runVmTest {
        // next(id) menghentikan lagu lama dulu: bila stop() engine
        // melempar, lagu berikut tidak diputar, error Indonesia tampil,
        // isPlaying false (audio sudah coba dihentikan).
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        player.throwOnStop = RuntimeException("engine mati")

        vm.next("song-2")

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertFalse(state.isPlaying)
        assertEquals("Lagu Satu", state.title) // judul lama dipertahankan
        assertEquals(1, player.playCalls) // lagu berikut tidak jadi diputar
    }

    @Test
    fun previousBerargumenStopGagalMenampilkanErrorDanIsPlayingJadiFalse() = runVmTest {
        // previous(id) memakai jalur next(id) yang sama (nextInternal) —
        // kegagalan stop harus berujung error yang sama, bukan crash.
        val repo = FakeMusicRepository(
            audioById = mapOf(
                "song-1" to songStream("song-1", "Lagu Satu", "Artis A"),
                "song-0" to songStream("song-0", "Lagu Nol", "Artis Z"),
            ),
        )
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        player.throwOnStop = RuntimeException("engine mati")

        vm.previous("song-0")

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertFalse(state.isPlaying)
        assertEquals("Lagu Satu", state.title)
    }

    @Test
    fun nextTanpaArgumenDiUjungAntreanStopGagalMenampilkanError() = runVmTest {
        // Ujung antrean repeat OFF: repository menghentikan playback
        // lewat step() — bila stop() itu melempar, advance() harus
        // menampilkan error, bukan membiarkan lemparan lolos ke UI.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.setQueue(listOf("song-1", "song-2"))
        vm.togglePlayPause()
        vm.next()
        assertEquals("Lagu Dua", vm.uiState.value.title)
        assertTrue(vm.uiState.value.isPlaying)
        player.throwOnStop = RuntimeException("engine mati")

        vm.next() // ujung antrean: stop gagal

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("Gagal", ignoreCase = true))
        assertFalse(state.isPlaying)
        assertEquals("Lagu Dua", state.title)
    }

    @Test
    fun nextTanpaArgumenStreamUrlKosongMenampilkanErrorBukanCrash() = runVmTest {
        // Track meta hilang + stream hasil prefetch ber-URL kosong:
        // metadata lagu berikut ADA (judul/artis tampil dari prefetch),
        // tapi URL stream kosong ditolak repository sebelum menyentuh
        // player — advance() harus menampilkan error, bukan crash dan
        // bukan memutar URL kosong ke ExoPlayer.
        val repo = FakeMusicRepository(
            audioById = mapOf(
                "song-1" to songStream("song-1", "Lagu Satu", "Artis A"),
                "song-2" to songStream("song-2", "Lagu Dua", "Artis B", streamUrl = ""),
            ),
        )
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(repo, playerRepo)

        vm.setQueue(listOf("song-1", "song-2"))
        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)

        vm.next()

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("diputar", ignoreCase = true))
        assertFalse(state.isPlaying)
        assertTrue(player.urls.none { it.isBlank() }) // URL kosong tak pernah ke player
    }

    @Test
    fun togglePlayPausePauseGagalMenampilkanErrorDanIsPlayingTetapTrue() = runVmTest {
        // Pause gagal: audio kemungkinan masih jalan, jadi isPlaying
        // harus TETAP true (bukan berbohong jadi false) + error jeda
        // Indonesia tampil — pesan berasal dari jalur error repository.
        val player = FakePlayer()
        val playerRepo = PlayerRepository(MapAudioSource(), player, FakeScheduler())
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.isPlaying)
        player.throwOnPause = RuntimeException("engine mati")

        vm.togglePlayPause()

        val state = vm.uiState.value
        assertTrue(state.isPlaying)
        assertNotNull(state.error)
        assertEquals("Gagal menjeda lagu. Coba lagi.", state.error)
    }

    @Test
    fun setSleepTimerGagalMenampilkanErrorDanPenandaTidakBerubah() = runVmTest {
        // Scheduler menolak penjadwalan: sebelum B3 lemparan ini lolos
        // ke pemanggil UI (crash) padahal timer belum terpasang — kini
        // error tampil dan penanda menit tetap null (tidak berbohong
        // timer terpasang).
        val playerRepo = PlayerRepository(
            MapAudioSource(), FakePlayer(), ThrowingScheduler(),
        )
        val vm = newViewModel(threeSongRepo(), playerRepo)

        vm.setSleepTimer(15)

        val state = vm.uiState.value
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("sleep timer", ignoreCase = true))
        assertNull(state.sleepTimerMinutes)
    }
}
