package com.musictoday.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Tes unit PlayerRepository (Task 3).
 * Memakai fake AudioSource / Player / SleepTimerScheduler — tanpa mock
 * framework dan tanpa waktu nyata (timer dimajukan manual lewat fake).
 *
 * BELUM DIEKSEKUSI / BELUM TERVERIFIKASI: Gradle di VM ini butuh approval
 * user yang belum ada (blocker approval, Malik belum memutuskan), jadi
 * `./gradlew test` belum bisa dijalankan. Tes di file ini ditulis, belum
 * terbukti lolos. Berlaku juga untuk tes I2 + N3 di bawah.
 */
class PlayerRepositoryTest {

    private class FakeAudioSource(vararg infos: StreamInfo) : AudioSource {
        private val queue = ArrayDeque(infos.toList())
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return queue.removeFirst()
        }
    }

    /** Fake yang bisa melempar (untuk #16): tiap elemen antrean adalah
     *  StreamInfo (sukses) atau Throwable (gagal). */
    private class FlakyAudioSource(private val actions: ArrayDeque<Any>) : AudioSource {
        val calls = mutableListOf<String>()

        override fun getAudio(id: String): StreamInfo {
            calls.add(id)
            return when (val next = actions.removeFirst()) {
                is StreamInfo -> next
                is Throwable -> throw next
                else -> throw IllegalStateException("aksi fake tidak dikenal: $next")
            }
        }
    }

    private class FakePlayer : Player {
        val urls = mutableListOf<String>()
        var playCalls = 0
        var pauseCalls = 0
        var stopCalls = 0
        /** B3: bila diisi, pause()/stop()/positionMs() melempar ini. */
        var throwOnPause: Throwable? = null
        var throwOnStop: Throwable? = null
        var throwOnPositionMs: Throwable? = null
        var positionMsValue: Long = 0L
        /** D4: durasi yang dilaporkan (0 = tidak diketahui). */
        var durationMsValue: Long = 0L
        /** D4: posisi yang diminta seekTo, sesuai urutan panggilan. */
        val seekCalls = mutableListOf<Long>()

        override fun setMediaUrl(url: String) {
            urls.add(url)
        }

        override fun play() {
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

        override fun positionMs(): Long {
            throwOnPositionMs?.let { throw it }
            return positionMsValue
        }

        override fun durationMs(): Long = durationMsValue

        override fun seekTo(positionMs: Long) {
            seekCalls.add(positionMs)
        }
        }
    }

    private class FakeScheduler : SleepTimerScheduler {
        var scheduledDelayMillis: Long? = null
        var cancelled = false
        var shutdownCalls = 0
        private var action: (() -> Unit)? = null

        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle {
            scheduledDelayMillis = delayMillis
            this.action = action
            return SleepTimerHandle {
                cancelled = true
                this.action = null
            }
        }

        override fun shutdown() {
            shutdownCalls++
        }

        /** Majukan waktu: jalankan aksi timer seolah-olah sudah habis. */
        fun fire() {
            action?.invoke()
        }
    }

    @Test
    fun play_memanggilAudioLaluPlayerMenerimaUrlHasil() {
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())

        repo.play("song-1")

        assertEquals(listOf("song-1"), audio.calls)
        assertEquals(listOf("https://example.com/stream1"), player.urls)
        assertEquals(1, player.playCalls)
    }

    @Test
    fun play_refreshBilaUrlHampirKedaluwarsa() {
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/basi", expiresInSeconds = 5, itag = 251),
            StreamInfo(url = "https://example.com/segar", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())

        repo.play("song-1")

        // audio() HARUS dipanggil kedua kalinya (refresh) dan URL kedua yang dipakai.
        assertEquals(listOf("song-1", "song-1"), audio.calls)
        assertEquals(listOf("https://example.com/segar"), player.urls)
        assertEquals(1, player.playCalls)
    }

    @Test
    fun sleepTimer_mematikanPlaybackSaatHabis() {
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val scheduler = FakeScheduler()
        val repo = PlayerRepository(audio, player, scheduler)
        var elapsed = false

        repo.play("song-1")
        repo.setSleepTimer(30) { elapsed = true }

        assertEquals(30L * 60_000L, scheduler.scheduledDelayMillis)
        assertEquals(0, player.pauseCalls)

        scheduler.fire()

        assertEquals(1, player.pauseCalls)
        assertTrue(elapsed)
    }

    @Test
    fun pause_memanggilPlayerPause() {
        val player = FakePlayer()
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            player,
            FakeScheduler()
        )

        repo.play("song-1")
        repo.pause()

        assertEquals(1, player.pauseCalls)
    }

    @Test
    fun next_stopDuluBilaSedangMemutar() {
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/satu", expiresInSeconds = 3600, itag = 251),
            StreamInfo(url = "https://example.com/dua", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())

        repo.play("song-1")
        repo.next("song-2")

        assertEquals(1, player.stopCalls)
        assertEquals(listOf("https://example.com/satu", "https://example.com/dua"), player.urls)
        assertEquals(2, player.playCalls)
    }

    @Test
    fun play_refreshKeduaJugaBasi_melemparDanTidakMemutar() {
        // M2: bila refresh kedua juga hampir kedaluwarsa, play() harus
        // melempar — URL basi tidak boleh sampai ke player.
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/basi1", expiresInSeconds = 5, itag = 251),
            StreamInfo(url = "https://example.com/basi2", expiresInSeconds = 30, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())

        assertThrows(IllegalStateException::class.java) { repo.play("song-1") }

        assertEquals(listOf("song-1", "song-1"), audio.calls)
        assertTrue(player.urls.isEmpty())
        assertEquals(0, player.playCalls)
    }

    @Test
    fun play_urlKosong_melemparSebelumSetMediaUrl() {
        // URL kosong/blank ditolak sebelum menyentuh player.
        val audio = FakeAudioSource(
            StreamInfo(url = "", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())

        assertThrows(IllegalArgumentException::class.java) { repo.play("song-1") }

        assertTrue(player.urls.isEmpty())
        assertEquals(0, player.playCalls)
    }

    @Test
    fun play_retrySekaliSaatNetworkError_laluSukses() {
        // #16: error jaringan sementara (IOException) di-retry sekali,
        // lalu play jalan normal.
        val audio = FlakyAudioSource(
            ArrayDeque(
                listOf(
                    IOException("jaringan putus"),
                    StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251),
                )
            )
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler(), retryDelayMillis = 0)

        repo.play("song-1")

        assertEquals(listOf("song-1", "song-1"), audio.calls)
        assertEquals(listOf("https://example.com/stream1"), player.urls)
        assertEquals(1, player.playCalls)
    }

    @Test
    fun play_networkErrorDuaKali_melemparDanTidakMemutar() {
        // #16: retry hanya sekali — bila percobaan kedua juga gagal,
        // error diteruskan dan player tidak disentuh.
        val audio = FlakyAudioSource(
            ArrayDeque(listOf(IOException("putus"), IOException("masih putus")))
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler(), retryDelayMillis = 0)

        assertThrows(IOException::class.java) { repo.play("song-1") }

        assertEquals(listOf("song-1", "song-1"), audio.calls)
        assertTrue(player.urls.isEmpty())
        assertEquals(0, player.playCalls)
    }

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

    private fun repoWithQueue(vararg ids: String, shuffleSeed: Long? = null): Triple<PlayerRepository, MapAudioSource, FakePlayer> {
        val audio = MapAudioSource()
        val player = FakePlayer()
        val repo = if (shuffleSeed != null) {
            PlayerRepository(audio, player, FakeScheduler(), shuffleRandom = kotlin.random.Random(shuffleSeed))
        } else {
            PlayerRepository(audio, player, FakeScheduler())
        }
        repo.setQueue(ids.toList())
        return Triple(repo, audio, player)
    }

    @Test
    fun setSleepTimerNol_membatalkanTimer() {
        val player = FakePlayer()
        val scheduler = FakeScheduler()
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            player,
            scheduler
        )

        repo.setSleepTimer(30)
        repo.setSleepTimer(0)
        scheduler.fire()

        assertTrue(scheduler.cancelled)
        assertEquals(0, player.pauseCalls)
    }

    // ---- I2: jalur error bersama ----

    @Test
    fun play_gagalJaringan_mengisiPlaybackErrorDanTetapMelempar() {
        // I2: error dari AudioSource harus sampai ke user lewat playbackError,
        // bukan hilang diam-diam — dan kontrak throw tetap dipertahankan.
        val audio = FlakyAudioSource(
            ArrayDeque(listOf(IOException("putus"), IOException("masih putus")))
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler(), retryDelayMillis = 0)

        assertThrows(IOException::class.java) { repo.play("song-1") }

        assertEquals(
            "Gagal memutar lagu. Periksa koneksi internet lalu coba lagi.",
            repo.playbackError.value,
        )
        assertTrue(player.urls.isEmpty())
        assertEquals(0, player.playCalls)
    }

    @Test
    fun play_urlBasiSetelahRefresh_mengisiPlaybackError() {
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/basi1", expiresInSeconds = 5, itag = 251),
            StreamInfo(url = "https://example.com/basi2", expiresInSeconds = 30, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())

        assertThrows(IllegalStateException::class.java) { repo.play("song-1") }

        val error = repo.playbackError.value
        assertNotNull(error)
        assertTrue(error!!.contains("tidak bisa diputar", ignoreCase = true))
        assertFalse(error.contains("IllegalStateException"))
        assertFalse(error.contains("at com.musictoday"))
    }

    @Test
    fun play_urlKosong_mengisiPlaybackError() {
        val audio = FakeAudioSource(
            StreamInfo(url = "", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())

        assertThrows(IllegalArgumentException::class.java) { repo.play("song-1") }

        assertNotNull(repo.playbackError.value)
        assertTrue(repo.playbackError.value!!.contains("tidak bisa diputar", ignoreCase = true))
    }

    @Test
    fun play_suksesMenghapusPlaybackErrorSebelumnya() {
        // Gagal dulu (error terisi), lalu sukses → error terhapus.
        val audio = FlakyAudioSource(
            ArrayDeque(
                listOf(
                    RuntimeException("API mati"),
                    StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251),
                )
            )
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler(), retryDelayMillis = 0)

        assertThrows(RuntimeException::class.java) { repo.play("song-1") }
        assertNotNull(repo.playbackError.value)

        repo.play("song-1")
        assertNull(repo.playbackError.value)
        assertEquals(1, player.playCalls)
    }

    @Test
    fun playbackError_awalnyaNullDanBisaDihapusManual() {
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            FakePlayer(),
            FakeScheduler(),
        )

        assertNull(repo.playbackError.value)
        repo.reportPlaybackError("Gagal memutar lagu. Coba lagi.")
        assertEquals("Gagal memutar lagu. Coba lagi.", repo.playbackError.value)
        repo.clearPlaybackError()
        assertNull(repo.playbackError.value)
    }

    @Test
    fun errorMessageFor_memetakanJenisErrorKePesanIndonesia() {
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            FakePlayer(),
            FakeScheduler(),
        )

        assertTrue(repo.errorMessageFor(IOException("x")).contains("koneksi", ignoreCase = true))
        assertTrue(repo.errorMessageFor(IllegalStateException("x")).contains("Coba lagi"))
        assertTrue(repo.errorMessageFor(RuntimeException("x")).contains("Gagal"))
    }

    // ---- N3: antrean / shuffle / repeat ----

    @Test
    fun queue_nextMajuDalamAntreanLaluBerhentiDiUjung() {
        val (repo, audio, player) = repoWithQueue("song-1", "song-2", "song-3")

        repo.play("song-1")
        assertEquals("song-2", repo.next())
        assertEquals("song-3", repo.next())
        // OFF + ujung antrean = berhenti (bukan diam di lagu terakhir).
        assertNull(repo.next())
        assertFalse(repo.isPlaying)
        assertEquals(1, player.stopCalls)
        assertEquals(
            listOf("song-1", "song-2", "song-3"),
            audio.calls,
        )
    }

    @Test
    fun queue_repeatAllKembaliKeAwalAntrean() {
        val (repo, _, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setRepeatMode(RepeatMode.ALL)

        repo.play("song-1")
        assertEquals("song-2", repo.next())
        assertEquals("song-3", repo.next())
        assertEquals("song-1", repo.next())
        assertTrue(repo.isPlaying)
    }

    @Test
    fun queue_repeatOneMengulangiLaguYangSama() {
        val (repo, _, player) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setRepeatMode(RepeatMode.ONE)

        repo.play("song-1")
        assertEquals("song-1", repo.next())
        assertEquals("song-1", repo.next())
        assertEquals(3, player.playCalls)
        assertEquals("song-1", repo.currentSongId)
    }

    @Test
    fun queue_previousMundurDanWrapRepeatAll() {
        val (repo, _, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setRepeatMode(RepeatMode.ALL)
        repo.setQueue(listOf("song-1", "song-2", "song-3"), startIndex = 2)

        repo.play("song-3")
        assertEquals("song-2", repo.previous())
        assertEquals("song-1", repo.previous())
        assertEquals("song-3", repo.previous())
    }

    @Test
    fun queue_previousDiAwalRepeatOffMengulangiLaguSaatIni() {
        val (repo, _, player) = repoWithQueue("song-1", "song-2", "song-3")

        repo.play("song-1")
        assertEquals("song-1", repo.previous())
        assertEquals(2, player.playCalls)
    }

    @Test
    fun queue_shuffleMengunjungiSemuaLaguSekaliTanpaUlang() {
        // Seed tetap → urutan deterministik di tes, tapi isinya acak.
        val (repo, audio, _) = repoWithQueue("song-1", "song-2", "song-3", "song-4", shuffleSeed = 0L)
        repo.setShuffleMode(true)

        val first = repo.currentSongId
        assertNotNull(first)
        repo.play(first!!)
        val visited = mutableListOf(first)
        while (true) {
            val id = repo.next() ?: break
            visited.add(id)
        }

        assertEquals(4, visited.size)
        assertEquals(setOf("song-1", "song-2", "song-3", "song-4"), visited.toSet())
        assertEquals(visited, audio.calls)
        assertFalse(repo.isPlaying) // berhenti setelah lagu terakhir (OFF)
    }

    @Test
    fun queue_setShuffleMempertahankanLaguSaatIni() {
        val (repo, _, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setQueue(listOf("song-1", "song-2", "song-3"), startIndex = 1)
        repo.play("song-2")

        repo.setShuffleMode(true)
        assertEquals("song-2", repo.currentSongId)
        assertTrue(repo.shuffleEnabled.value)

        repo.setShuffleMode(false)
        assertEquals("song-2", repo.currentSongId)
        assertFalse(repo.shuffleEnabled.value)
    }

    @Test
    fun queue_kosong_nextDanPreviousMengembalikanNull() {
        val repo = PlayerRepository(
            MapAudioSource(),
            FakePlayer(),
            FakeScheduler(),
        )

        assertNull(repo.next())
        assertNull(repo.previous())
        assertNull(repo.currentSongId)
    }

    @Test
    fun queue_setQueueKosongMengosongkanAntrean() {
        val (repo, _, _) = repoWithQueue("song-1", "song-2")
        repo.play("song-1")

        repo.setQueue(emptyList())

        assertNull(repo.next())
        assertNull(repo.currentSongId)
        assertTrue(repo.queue.isEmpty())
    }

    @Test
    fun queue_startIndexDiLuarBatasDijepit() {
        val (repo, _, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setQueue(listOf("song-1", "song-2", "song-3"), startIndex = 99)
        assertEquals("song-3", repo.currentSongId)

        repo.setQueue(listOf("song-1", "song-2", "song-3"), startIndex = -5)
        assertEquals("song-1", repo.currentSongId)
    }

    @Test
    fun queue_nextDenganArgumenTetapSinkronDenganAntrean() {
        // next(id) lama: bila id ada di antrean, posisi antrean mengikutinya.
        val (repo, _, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.play("song-1")
        repo.next("song-3")

        assertEquals("song-3", repo.currentSongId)
        assertNull(repo.next()) // ujung antrean, OFF → berhenti
    }

    @Test
    fun queue_stateAwalShuffleMatiRepeatOff() {
        val repo = PlayerRepository(
            MapAudioSource(),
            FakePlayer(),
            FakeScheduler(),
        )

        assertFalse(repo.shuffleEnabled.value)
        assertEquals(RepeatMode.OFF, repo.repeatMode.value)
        assertNull(repo.playbackError.value)
    }

    // ---- N9 (Fix Pass 3): putar dengan stream yang sudah diambil ----
    //
    // BELUM TERVERIFIKASI — sama seperti tes lain di file ini: Gradle
    // belum bisa dijalankan di VM ini, jadi tes-tes di bawah ini ditulis
    // tapi belum terbukti lolos.

    @Test
    fun playWithStream_streamSegar_tidakMemanggilAudio() {
        // Residu N9: pemanggil (PlayerViewModel.load) sudah memanggil
        // audio() untuk metadata; playWithStream harus memakai stream
        // itu tanpa getAudio kedua. Fake tanpa info: getAudio apa pun
        // akan melempar NoSuchElementException — jadi tes ini gagal
        // keras bila implementasi masih memanggil audio().
        val audio = FakeAudioSource()
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())
        val stream = StreamInfo(
            url = "https://example.com/stream-sudah-diambil",
            expiresInSeconds = 3600,
            itag = 251,
        )

        repo.playWithStream("song-1", stream)

        assertTrue(audio.calls.isEmpty())
        assertEquals(listOf("https://example.com/stream-sudah-diambil"), player.urls)
        assertEquals(1, player.playCalls)
        assertTrue(repo.isPlaying)
        assertEquals("song-1", repo.currentSongId)
        assertNull(repo.playbackError.value)
    }

    @Test
    fun playWithStream_streamHampirKedaluwarsa_refreshSekali() {
        // Stream yang dipasok hampir basi → refresh sekali (1 getAudio),
        // sama seperti jalur play() biasa.
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/segar", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())
        val basi = StreamInfo(
            url = "https://example.com/basi",
            expiresInSeconds = 5,
            itag = 251,
        )

        repo.playWithStream("song-1", basi)

        assertEquals(listOf("song-1"), audio.calls)
        assertEquals(listOf("https://example.com/segar"), player.urls)
        assertEquals(1, player.playCalls)
    }

    @Test
    fun playWithStream_refreshJugaBasi_melemparDanTidakMemutar() {
        // M2 berlaku juga untuk stream yang dipasok: refresh yang juga
        // basi → batal, jangan putar URL basi.
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/basi2", expiresInSeconds = 30, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())
        val basi = StreamInfo(
            url = "https://example.com/basi1",
            expiresInSeconds = 5,
            itag = 251,
        )

        assertThrows(IllegalStateException::class.java) {
            repo.playWithStream("song-1", basi)
        }

        assertEquals(listOf("song-1"), audio.calls)
        assertTrue(player.urls.isEmpty())
        assertEquals(0, player.playCalls)
        assertNotNull(repo.playbackError.value)
    }

    @Test
    fun playWithStream_urlKosong_melemparSebelumSetMediaUrlDanTanpaAudio() {
        // URL kosong dari stream yang dipasok ditolak — dan tidak ada
        // getAudio (tidak ada gunanya me-refresh URL yang pemanggil
        // pasok kosong; pemanggil yang salah memasok).
        val audio = FakeAudioSource()
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())
        val kosong = StreamInfo(url = "", expiresInSeconds = 3600, itag = 251)

        assertThrows(IllegalArgumentException::class.java) {
            repo.playWithStream("song-1", kosong)
        }

        assertTrue(audio.calls.isEmpty())
        assertTrue(player.urls.isEmpty())
        assertEquals(0, player.playCalls)
        assertNotNull(repo.playbackError.value)
    }

    @Test
    fun playWithStream_gagalRefresh_mengisiPlaybackErrorDanTetapMelempar() {
        // Refresh (stream dipasok basi) tidak di-retry #16: ini sudah
        // percobaan kedua — IOException diteruskan apa adanya, 1 call.
        val audio = FlakyAudioSource(
            ArrayDeque(listOf(IOException("putus")))
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler(), retryDelayMillis = 0)
        val basi = StreamInfo(
            url = "https://example.com/basi",
            expiresInSeconds = 5,
            itag = 251,
        )

        assertThrows(IOException::class.java) {
            repo.playWithStream("song-1", basi)
        }

        assertEquals(listOf("song-1"), audio.calls)
        assertTrue(player.urls.isEmpty())
        assertEquals(
            "Gagal memutar lagu. Periksa koneksi internet lalu coba lagi.",
            repo.playbackError.value,
        )
    }

    @Test
    fun playWithStream_suksesMenghapusPlaybackErrorSebelumnya() {
        // Kontrak I2 berlaku juga untuk API baru: play sukses (dengan
        // stream yang dipasok) menghapus error dari play gagal sebelumnya.
        val audio = FlakyAudioSource(
            ArrayDeque(listOf(RuntimeException("API mati")))
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler(), retryDelayMillis = 0)

        assertThrows(RuntimeException::class.java) { repo.play("song-1") }
        assertNotNull(repo.playbackError.value)

        repo.playWithStream(
            "song-1",
            StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251),
        )
        assertNull(repo.playbackError.value)
        assertEquals(1, player.playCalls)
    }

    @Test
    fun nextWithStream_stopDuluDanPakaiStreamYangDipasok() {
        // Pasangan next() untuk stream yang dipasok: stop dulu bila
        // sedang memutar, lalu putar URL yang dipasok tanpa getAudio.
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/satu", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(audio, player, FakeScheduler())

        repo.play("song-1")
        repo.nextWithStream(
            "song-2",
            StreamInfo(url = "https://example.com/dua-dipasok", expiresInSeconds = 3600, itag = 251),
        )

        assertEquals(1, player.stopCalls)
        assertEquals(listOf("song-1"), audio.calls) // tanpa getAudio kedua
        assertEquals(
            listOf("https://example.com/satu", "https://example.com/dua-dipasok"),
            player.urls,
        )
        assertEquals(2, player.playCalls)
        assertEquals("song-2", repo.currentSongId)
    }

    // ---- Fix Pass 3 item 4: shutdownTimers() ----
    // BELUM DIEKSEKUSI / BELUM TERVERIFIKASI: sama seperti tes lain di
    // file ini — Gradle belum bisa dijalankan di VM ini.

    @Test
    fun shutdownTimers_mematikanSchedulerDanMembatalkanTimerTanpaMenyentuhPlayer() {
        // Item 4: onDestroy service harus mematikan executor sleep
        // timer — tapi TIDAK boleh menghentikan pemutaran: mesin
        // process-scoped dan dipakai bersama UI.
        val player = FakePlayer()
        val scheduler = FakeScheduler()
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            player,
            scheduler
        )

        repo.play("song-1")
        repo.setSleepTimer(30)
        repo.shutdownTimers()

        assertEquals(1, scheduler.shutdownCalls)
        assertTrue(scheduler.cancelled)
        // Timer yang dibatalkan tidak lagi menjeda playback.
        scheduler.fire()
        assertEquals(0, player.pauseCalls)
        // Pemutaran jalan terus: tidak ada stop/pause dari shutdown.
        assertTrue(repo.isPlaying)
        assertEquals(0, player.stopCalls)
        assertEquals(1, player.playCalls)
    }

    @Test
    fun shutdownTimers_tanpaTimerBerjalan_tetapMematikanScheduler() {
        val scheduler = FakeScheduler()
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            FakePlayer(),
            scheduler
        )

        repo.shutdownTimers()

        assertEquals(1, scheduler.shutdownCalls)
    }

    @Test
    fun close_tetapMematikanScheduler_sepertiSebelumnya() {
        // close() (M12) mendelegasikan ke shutdownTimers(): perilaku
        // lama dipertahankan — hanya executor timer yang dimatikan,
        // pemutaran tidak disentuh.
        val player = FakePlayer()
        val scheduler = FakeScheduler()
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            player,
            scheduler
        )

        repo.play("song-1")
        repo.close()

        assertEquals(1, scheduler.shutdownCalls)
        assertTrue(repo.isPlaying)
        assertEquals(0, player.stopCalls)
        assertEquals(0, player.pauseCalls)
    }

    @Test
    fun realScheduler_setelahShutdown_timerBerikutnyaTetapJalan() {
        // Scheduler nyata harus bisa dipakai lagi setelah shutdown:
        // service dihancurkan (onDestroy) lalu dibuat lagi di atas mesin
        // yang sama, dan UI memasang sleep timer baru — schedule()
        // tidak boleh melempar RejectedExecutionException.
        val scheduler = RealSleepTimerScheduler()
        scheduler.shutdown()

        val latch = java.util.concurrent.CountDownLatch(1)
        val handle = scheduler.schedule(10L) { latch.countDown() }

        assertTrue(latch.await(2, java.util.concurrent.TimeUnit.SECONDS))
        handle.cancel()
        scheduler.shutdown()
    }

    // ---- Fix Pass 4 item 1 (residu N9): peekNextId / peekPreviousId ----
    //
    // RED (TDD): API ini BELUM ADA di PlayerRepository saat tes ditulis —
    // tes gagal kompilasi sampai implementasi mendarat.
    // BELUM TERVERIFIKASI — sama seperti tes lain di file ini: Gradle
    // belum bisa dijalankan di VM ini, jadi tes-tes di bawah ini ditulis
    // tapi belum terbukti lolos.
    //
    // Latar: jalur advance()/next() tanpa argumen memutar dulu lewat
    // play() (1x audio()), lalu PlayerViewModel.load(id) memanggil
    // audio() lagi untuk metadata bila trackMeta miss — total 2x per
    // lagu. peekNextId() memberi tahu id berikut SEBELUM memutar, supaya
    // ViewModel bisa prefetch (metadata + stream) dulu lalu memakai
    // nextWithStream — total 1x audio(). Peek harus murni: tanpa
    // memutar, tanpa stop, tanpa getAudio, tanpa mengubah antrean.

    @Test
    fun peekNextId_mengembalikanLaguBerikutTanpaMemutarDanTanpaAudio() {
        val (repo, audio, player) = repoWithQueue("song-1", "song-2", "song-3")

        repo.play("song-1")
        audio.calls.clear()
        val playCallsBefore = player.playCalls

        assertEquals("song-2", repo.peekNextId())

        // Murni: tidak ada audio(), tidak ada pemutaran baru, state utuh.
        assertTrue(audio.calls.isEmpty())
        assertEquals(playCallsBefore, player.playCalls)
        assertEquals("song-1", repo.currentSongId)
        assertTrue(repo.isPlaying)
        // Peek kedua sama — dan next() sesudahnya memutar lagu yang di-peek.
        assertEquals("song-2", repo.peekNextId())
        assertEquals("song-2", repo.next())
    }

    @Test
    fun peekNextId_diUjungAntreanRepeatOff_nullDanTidakMenghentikan() {
        val (repo, audio, player) = repoWithQueue("song-1", "song-2", "song-3")

        repo.play("song-3")
        audio.calls.clear()

        assertNull(repo.peekNextId())

        // Peek di ujung TIDAK menghentikan (berhenti adalah tugas next()).
        assertTrue(audio.calls.isEmpty())
        assertTrue(repo.isPlaying)
        assertEquals(0, player.stopCalls)
        assertNull(repo.next()) // next() yang menghentikan
        assertFalse(repo.isPlaying)
    }

    @Test
    fun peekNextId_repeatAllKembaliKeAwalAntrean() {
        val (repo, audio, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setRepeatMode(RepeatMode.ALL)

        repo.play("song-3")
        audio.calls.clear()

        assertEquals("song-1", repo.peekNextId())
        assertTrue(audio.calls.isEmpty())
        assertEquals("song-1", repo.next())
    }

    @Test
    fun peekNextId_repeatOneMengembalikanLaguSaatIni() {
        val (repo, audio, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setRepeatMode(RepeatMode.ONE)

        repo.play("song-2")
        audio.calls.clear()

        assertEquals("song-2", repo.peekNextId())
        assertTrue(audio.calls.isEmpty())
        assertEquals("song-2", repo.next())
    }

    @Test
    fun peekNextId_antreanKosong_null() {
        val repo = PlayerRepository(
            MapAudioSource(),
            FakePlayer(),
            FakeScheduler(),
        )

        assertNull(repo.peekNextId())
        assertNull(repo.peekPreviousId())
    }

    @Test
    fun peekNextId_tanpaPlay_setelahSetQueue() {
        // Peek berguna sebelum lagu pertama diputar: posisi awal sudah
        // diketahui dari setQueue(startIndex).
        val (repo, audio, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setQueue(listOf("song-1", "song-2", "song-3"), startIndex = 1)

        assertEquals("song-3", repo.peekNextId())
        assertEquals("song-1", repo.peekPreviousId())
        assertTrue(audio.calls.isEmpty())
    }

    @Test
    fun peekNextId_shuffle_konsistenDenganNextBerikutnya() {
        // Shuffle: id berikut hanya diketahui repository — persis residu
        // N9. Peek harus mengembalikan lagu yang sama dengan next()
        // sesudahnya, tanpa mengacak ulang urutan.
        val (repo, audio, _) = repoWithQueue("song-1", "song-2", "song-3", "song-4", shuffleSeed = 0L)
        repo.setShuffleMode(true)

        val first = repo.currentSongId
        assertNotNull(first)
        repo.play(first!!)
        audio.calls.clear()

        val peeked = repo.peekNextId()
        assertNotNull(peeked)
        assertTrue(peeked!! in listOf("song-1", "song-2", "song-3", "song-4"))
        assertTrue(peeked != first)
        assertTrue(audio.calls.isEmpty())
        assertEquals(peeked, repo.next())
        assertTrue(audio.calls == listOf(peeked))
    }

    @Test
    fun peekPreviousId_mundurDanWrapRepeatAll() {
        val (repo, audio, _) = repoWithQueue("song-1", "song-2", "song-3")
        repo.setRepeatMode(RepeatMode.ALL)
        repo.setQueue(listOf("song-1", "song-2", "song-3"), startIndex = 2)

        repo.play("song-3")
        audio.calls.clear()

        assertEquals("song-2", repo.peekPreviousId())
        assertEquals("song-2", repo.previous())
        assertEquals("song-1", repo.peekPreviousId())
        assertEquals("song-1", repo.previous())
        assertEquals("song-3", repo.peekPreviousId()) // wrap ke akhir
        assertTrue(audio.calls == listOf("song-2", "song-1"))
    }

    @Test
    fun peekPreviousId_diAwalRepeatOff_mengembalikanLaguSaatIni() {
        // previous() di awal antrean (OFF) memutar ulang lagu saat ini —
        // peek harus mengembalikan id yang sama, bukan null.
        val (repo, audio, _) = repoWithQueue("song-1", "song-2", "song-3")

        repo.play("song-1")
        audio.calls.clear()

        assertEquals("song-1", repo.peekPreviousId())
        assertTrue(audio.calls.isEmpty())
        assertEquals("song-1", repo.previous())
    }

    // ---- B3: hardening pemutar — tiap kegagalan engine dicatat, bukan hilang ----
    // L4: tiap tes memicu kegagalan lewat fake Player/AudioSource lalu
    // membuktikan error Indonesia tercatat di playbackError (jalur yang
    // diamati ViewModel) dan kontrak throw dipertahankan bila ada.

    @Test
    fun onPlaybackStartedMelempar_playTetapSuksesDanTanpaError() {
        // Regresi B3: callback pemilik mesin yang melempar sempat
        // mengubah play yang SUKSES jadi error + lemparan (playGuarded
        // menangkap lemparan callback). Sekarang play sukses, error null.
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
        )
        val player = FakePlayer()
        val repo = PlayerRepository(
            audio, player, FakeScheduler(),
            onPlaybackStarted = { throw RuntimeException("startService ditolak") },
        )

        repo.play("song-1")

        assertEquals(1, player.playCalls)
        assertTrue(repo.isPlaying)
        assertNull(repo.playbackError.value)
    }

    @Test
    fun onPlaybackStartedMelempar_markPlayingFromSessionTidakMelempar() {
        // Jalur resume notifikasi (SessionPlayer.play) memakai callback
        // yang sama — lemparannya tidak boleh membunuh resume.
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            FakePlayer(),
            FakeScheduler(),
            onPlaybackStarted = { throw RuntimeException("startService ditolak") },
        )

        repo.markPlayingFromSession()

        assertTrue(repo.isPlaying)
        assertNull(repo.playbackError.value)
    }

    @Test
    fun positionMsMengembalikanNolBilaPlayerMelempar() {
        // Posisi dibaca loop polling tanpa try/catch (LyricsScreen +
        // pengamat posisi ViewModel): lemparan ExoPlayer di sini = crash
        // coroutine polling. Didegradasi ke 0 (= posisi tak diketahui).
        val player = FakePlayer().apply {
            positionMsValue = 12_000
            throwOnPositionMs = RuntimeException("ExoPlayer belum siap")
        }
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            player,
            FakeScheduler(),
        )

        assertEquals(0L, repo.positionMs)
        player.throwOnPositionMs = null
        assertEquals(12_000L, repo.positionMs)
    }

    @Test
    fun pauseGagal_merekamErrorIndonesiaDanTetapMelempar() {
        val player = FakePlayer()
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            player,
            FakeScheduler(),
        )
        repo.play("song-1")
        assertTrue(repo.isPlaying)
        player.throwOnPause = RuntimeException("player mati")

        assertThrows(RuntimeException::class.java) { repo.pause() }

        assertEquals("Gagal menjeda lagu. Coba lagi.", repo.playbackError.value)
        // Audio kemungkinan masih jalan — playing TIDAK boleh berbohong jadi false.
        assertTrue(repo.isPlaying)
        assertEquals(0, player.pauseCalls)
    }

    @Test
    fun stopGagal_merekamErrorIndonesiaDanTetapMelempar() {
        val player = FakePlayer()
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            player,
            FakeScheduler(),
        )
        repo.play("song-1")
        player.throwOnStop = RuntimeException("player mati")

        assertThrows(RuntimeException::class.java) { repo.stop() }

        assertEquals("Gagal menghentikan lagu. Coba lagi.", repo.playbackError.value)
        assertTrue(repo.isPlaying)
    }

    @Test
    fun nextStopGagal_merekamErrorDiPlaybackErrorLaluMelempar() {
        // next(id) menghentikan lagu lama dulu (nextInternal): kegagalan
        // stop itu sempat lolos mentah tanpa mengisi playbackError.
        val player = FakePlayer()
        val audio = FakeAudioSource(
            StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251),
            StreamInfo(url = "https://example.com/stream2", expiresInSeconds = 3600, itag = 251),
        )
        val repo = PlayerRepository(audio, player, FakeScheduler())
        repo.play("song-1")
        assertTrue(repo.isPlaying)
        player.throwOnStop = RuntimeException("player mati")

        assertThrows(RuntimeException::class.java) { repo.next("song-2") }

        assertNotNull(repo.playbackError.value)
        assertTrue(repo.playbackError.value!!.contains("Gagal", ignoreCase = true))
        assertEquals(1, player.playCalls) // lagu berikut TIDAK jadi diputar
    }

    @Test
    fun sleepTimerHabisSaatPauseGagal_tetapMemanggilOnElapsed() {
        // Aksi timer: pause() gagal tidak boleh membunuh onElapsed —
        // UI harus tetap menghapus penanda timer, dan error tampil
        // lewat playbackError yang sudah diisi pause().
        val player = FakePlayer().apply { throwOnPause = RuntimeException("player mati") }
        val scheduler = FakeScheduler()
        val repo = PlayerRepository(
            FakeAudioSource(
                StreamInfo(url = "https://example.com/stream1", expiresInSeconds = 3600, itag = 251)
            ),
            player,
            scheduler,
        )
        repo.play("song-1")
        var elapsed = false
        repo.setSleepTimer(30) { elapsed = true }

        scheduler.fire() // tidak boleh melempar

        assertTrue(elapsed)
        assertEquals("Gagal menjeda lagu. Coba lagi.", repo.playbackError.value)

    // ---- D4: seek + durasi + antrean urutan putar ----
    // BELUM TERVERIFIKASI: Gradle tidak bisa dijalankan di VM ini.

    @Test
    fun seekTo_meneruskanPosisiKePlayer() {
        val player = FakePlayer()
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())

        repo.seekTo(30_000)

        assertEquals(listOf(30_000L), player.seekCalls)
    }

    @Test
    fun seekTo_dijepitKeDurasiDanNol() {
        val player = FakePlayer().apply { durationMsValue = 120_000L }
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())

        repo.seekTo(999_000)
        repo.seekTo(-5_000)

        assertEquals(listOf(120_000L, 0L), player.seekCalls)
    }

    @Test
    fun seekTo_tanpaDurasiHanyaMenjagaBatasBawahNol() {
        val player = FakePlayer() // durationMsValue 0 = durasi tidak diketahui
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())

        repo.seekTo(-5_000)
        repo.seekTo(45_000)

        assertEquals(listOf(0L, 45_000L), player.seekCalls)
    }

    @Test
    fun durationMs_meneruskanDurasiPlayer() {
        val player = FakePlayer().apply { durationMsValue = 180_000L }
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())

        assertEquals(180_000L, repo.durationMs)
    }

    @Test
    fun queueInPlayOrder_tanpaShuffleSamaDenganQueue() {
        val (repo, _, _) = repoWithQueue("song-1", "song-2", "song-3")

        assertEquals(listOf("song-1", "song-2", "song-3"), repo.queueInPlayOrder)
    }

    @Test
    fun queueInPlayOrder_shuffleMenaruhLaguSaatIniDiDepan() {
        val (repo, _, _) = repoWithQueue("song-1", "song-2", "song-3", shuffleSeed = 0)
        repo.setShuffleMode(true)

        val order = repo.queueInPlayOrder

        assertEquals("song-1", order.first())
        assertEquals(setOf("song-1", "song-2", "song-3"), order.toSet())
    }
}
