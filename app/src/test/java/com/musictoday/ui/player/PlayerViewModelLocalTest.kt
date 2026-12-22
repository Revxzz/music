package com.musictoday.ui.player

import androidx.lifecycle.viewModelScope
import com.musictoday.data.AlbumDetail
import com.musictoday.data.ArtistDetail
import com.musictoday.data.LyricsLine
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import com.musictoday.data.SectionUi
import com.musictoday.data.local.Download
import com.musictoday.data.local.DownloadStatus
import com.musictoday.player.AudioSource
import com.musictoday.player.LocalAudioSource
import com.musictoday.player.Player
import com.musictoday.player.PlayerRepository
import com.musictoday.player.SleepTimerHandle
import com.musictoday.player.SleepTimerScheduler
import com.musictoday.player.StreamInfo
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream

/**
 * Tes unit jalur offline [PlayerViewModel] (D2, 2026-12-22): `audio()`
 * gagal (offline) tapi file unduhan ada → lagu tetap diputar dari file
 * lokal tanpa error; file hilang → pesan "unduh ulang", bukan crash.
 *
 * Fake minimal disalin polanya dari PlayerViewModelTest.
 * BELUM DIEKSEKUSI di VM ini: Gradle tidak bisa jalan di VM ini
 * (socket Java→Java di loopback rusak — temuan 2026-12-21). Satu-satunya
 * pembuktian adalah CI GitHub Actions; semua tes di file ini belum
 * terbukti lolos sampai CI hijau.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelLocalTest {

    private var activeVm: PlayerViewModel? = null

    /** MusicRepository yang selalu gagal di audio() (simulasi offline). */
    private class OfflineMusicRepository : MusicRepository {
        override suspend fun home(): HomeResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun search(query: String, filter: String?): SearchResponse =
            throw UnsupportedOperationException("tidak dipakai tes ini")

        override suspend fun audio(id: String): SongStream =
            throw IOException("jaringan putus")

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

    private class FakeAudioSource : AudioSource {
        val calls = mutableListOf<String>()
        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            throw IOException("streaming tidak boleh dipanggil untuk lagu lokal")
        }
    }

    private class FakePlayer : Player {
        val urls = mutableListOf<String>()
        var playCalls = 0

        override fun setMediaUrl(url: String) {
            urls.add(url)
        }

        override fun play() {
            playCalls++
        }

        override fun pause() {}
        override fun stop() {}
    }

    private class FakeScheduler : SleepTimerScheduler {
        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle =
            SleepTimerHandle {}
    }

    private fun download(songId: String, filePath: String?) = Download(
        songId = songId,
        filePath = filePath,
        fileSize = 1234L,
        downloadedSize = 1234L,
        status = DownloadStatus.COMPLETED,
        progress = 100,
        startedAt = 0L,
        completedAt = 0L,
        quality = "opus",
        lyricsPlain = null,
        lyricsSynced = null,
        thumbnailUrl = null,
    )

    private fun tempAudioFile(): File =
        File.createTempFile("lagu-lokal-", ".opus").apply {
            deleteOnExit()
            writeBytes(byteArrayOf(1, 2, 3))
        }

    private fun TestScope.newVm(
        downloads: Map<String, Download>,
        songId: String = "song-1",
    ): Pair<PlayerViewModel, FakePlayer> {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val streaming = FakeAudioSource()
        val player = FakePlayer()
        val playerRepo = PlayerRepository(
            audioSource = streaming,
            player = player,
            sleepTimerScheduler = FakeScheduler(),
            retryDelayMillis = 0,
            localAudioSource = LocalAudioSource { downloads[it] },
        )
        val vm = PlayerViewModel(
            songId = songId,
            repository = OfflineMusicRepository(),
            player = playerRepo,
            dispatcher = dispatcher,
            autoplay = true,
        )
        activeVm = vm
        return vm to player
    }

    private fun runVmTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            activeVm?.viewModelScope?.cancel()
            activeVm = null
        }
    }

    @After
    fun tearDown() {
        activeVm?.viewModelScope?.cancel()
        activeVm = null
        Dispatchers.resetMain()
    }

    @Test
    fun load_offlineTapiFileLokalAda_tetapMemutarTanpaError() = runVmTest {
        val file = tempAudioFile()
        val (vm, player) = newVm(mapOf("song-1" to download("song-1", file.absolutePath)))
        runCurrent()

        val state = vm.uiState.value
        assertNull(state.error)
        assertTrue(state.isPlaying)
        assertEquals(1, player.urls.size)
        assertTrue(player.urls.single().startsWith("file:"))
        assertTrue(player.urls.single().contains(file.name))
    }

    @Test
    fun load_offlineDanFileHilang_pesanUnduhUlangBukanCrash() = runVmTest {
        val (vm, player) = newVm(
            mapOf("song-1" to download("song-1", "/tmp/tidak-ada-lagu-d2.opus")),
        )
        runCurrent()

        val state = vm.uiState.value
        assertEquals(
            "File lagu tidak ditemukan di perangkat. Unduh ulang lagu ini.",
            state.error,
        )
        assertEquals(0, player.playCalls)
        assertTrue(player.urls.isEmpty())
    }
}
