package com.musictoday.player

import com.musictoday.rust.toStreamInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.AudioFormat
import uniffi.musictoday_core.SongStream

/**
 * Tes audit C12 (2026-12-22, gelombang 50 agent): MediaSession /
 * notifikasi / audio-focus — bagian yang bisa diuji di JVM murni.
 *
 * - Metadata lagu (judul/artis dari `SongStream`) harus sampai ke
 *   `Player.setMediaUrl(url, metadata)` saat `play()` / `playWithStream()`,
 *   dan tersimpan di `PlayerRepository.currentTrackMeta` untuk jalur
 *   MediaSession (`resolveStreamForSession`).
 * - `StreamInfo.title`/`artist` harus dipetakan dari `SongStream`
 *   (`toStreamInfo`).
 * - Overload default `Player.setMediaUrl(url, metadata)` harus
 *   mendelegasikan ke `setMediaUrl(url)` satu argumen — fake Player
 *   lama di tes lain (yang hanya meng-override satu argumen) tidak
 *   boleh rusak.
 *
 * YANG TIDAK DIUJI DI SINI (butuh perangkat/CI, lihat laporan C12):
 * audio focus nyata (request focus, ducking, pause saat telepon),
 * `setHandleAudioBecomingNoisy`, tombol next/prev notifikasi,
 * `Player.Listener` sinkronisasi `playWhenReady` di `getEngine`,
 * dan `MediaSession.Builder` — semuanya hidup di `PlaybackService`
 * (butuh ExoPlayer + Android). Gradle dilarang di VM ini, jadi tes
 * di file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.player.PlaybackServiceAuditC12Test"`.
 */
class PlaybackServiceAuditC12Test {

    private class FakeAudioSource(
        private val info: StreamInfo = StreamInfo(
            url = "https://example.com/stream",
            expiresInSeconds = 3600,
            itag = 251,
            title = "Negoro Angin",
            artist = "Denny Caknan",
        ),
    ) : AudioSource {
        override fun getAudio(id: String): StreamInfo = info
    }

    /** Fake Player yang merekam pemanggilan 2-arg (dengan metadata). */
    private class RecordingPlayer : Player {
        val urls = mutableListOf<String>()
        val metas = mutableListOf<TrackMeta?>()
        var playCalls = 0

        override fun setMediaUrl(url: String) {
            urls.add(url)
            metas.add(null)
        }

        override fun setMediaUrl(url: String, metadata: TrackMeta?) {
            urls.add(url)
            metas.add(metadata)
        }

        override fun play() {
            playCalls++
        }

        override fun pause() {}

        override fun stop() {}
    }

    /** Fake Player lama: hanya 1-arg (mewakili fake di tes lain). */
    private class LegacyPlayer : Player {
        val urls = mutableListOf<String>()

        override fun setMediaUrl(url: String) {
            urls.add(url)
        }

        override fun play() {}

        override fun pause() {}

        override fun stop() {}
    }

    private class FakeScheduler : SleepTimerScheduler {
        override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle =
            SleepTimerHandle {}
    }

    private fun repoWith(
        info: StreamInfo = StreamInfo(
            url = "https://example.com/stream",
            expiresInSeconds = 3600,
            itag = 251,
            title = "Negoro Angin",
            artist = "Denny Caknan",
        ),
        player: Player = RecordingPlayer(),
    ): Pair<PlayerRepository, Player> {
        val repo = PlayerRepository(FakeAudioSource(info), player, FakeScheduler())
        return repo to player
    }

    // ---- play() meneruskan metadata ke player ----

    @Test
    fun play_meneruskanMetadataJudulArtisKePlayer() {
        val (repo, player) = repoWith()
        val recording = player as RecordingPlayer

        repo.play("song-1")

        assertEquals(1, recording.urls.size)
        val meta = recording.metas.single()
        assertEquals("song-1", meta?.id)
        assertEquals("Negoro Angin", meta?.title)
        assertEquals("Denny Caknan", meta?.artist)
        assertEquals(1, recording.playCalls)
    }

    @Test
    fun playWithStream_meneruskanMetadataDariStreamYangDipasok() {
        val player = RecordingPlayer()
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())
        val prefetched = StreamInfo(
            url = "https://example.com/prefetch",
            expiresInSeconds = 3600,
            itag = 251,
            title = "Judul Prefetch",
            artist = "Artis Prefetch",
        )

        repo.playWithStream("song-9", prefetched)

        assertEquals(listOf("https://example.com/prefetch"), player.urls)
        assertEquals("Judul Prefetch", player.metas.single()?.title)
        assertEquals("Artis Prefetch", player.metas.single()?.artist)
        assertEquals("song-9", player.metas.single()?.id)
    }

    @Test
    fun play_tanpaMetadataDiStream_tetapMemutar_denganMetaKosong() {
        // StreamInfo lama tanpa judul/artis (default "") — pemutaran
        // tidak boleh gagal; metadata kosong saja yang diteruskan.
        val (repo, player) = repoWith(
            info = StreamInfo(
                url = "https://example.com/stream",
                expiresInSeconds = 3600,
                itag = 251,
            ),
        )
        val recording = player as RecordingPlayer

        repo.play("song-1")

        assertEquals(1, recording.playCalls)
        assertEquals("", recording.metas.single()?.title)
        assertEquals("", recording.metas.single()?.artist)
        assertEquals("song-1", recording.metas.single()?.id)
    }

    // ---- resolveStreamForSession menyimpan metadata ----

    @Test
    fun resolveStreamForSession_menyimpanCurrentTrackMeta() {
        val (repo, _) = repoWith()

        assertNull(repo.currentTrackMeta)
        repo.resolveStreamForSession("song-1")

        val meta = repo.currentTrackMeta
        assertEquals("song-1", meta?.id)
        assertEquals("Negoro Angin", meta?.title)
        assertEquals("Denny Caknan", meta?.artist)
    }

    @Test
    fun resolveStreamForSession_laguBerikut_menimpaMetaLaguLama() {
        val (repo, _) = repoWith()

        repo.resolveStreamForSession("song-1")
        assertEquals("Negoro Angin", repo.currentTrackMeta?.title)

        // Stream kedua (judul berbeda) harus menimpa — bukan menempel
        // di lagu lama (notifikasi menampilkan judul lagu yang salah).
        val repo2 = PlayerRepository(
            FakeAudioSource(
                StreamInfo(
                    url = "https://example.com/dua",
                    expiresInSeconds = 3600,
                    itag = 251,
                    title = "Lagu Kedua",
                    artist = "Artis Kedua",
                ),
            ),
            RecordingPlayer(),
            FakeScheduler(),
        )
        repo2.resolveStreamForSession("song-2")
        assertEquals("Lagu Kedua", repo2.currentTrackMeta?.title)
        assertEquals("song-2", repo2.currentTrackMeta?.id)
    }

    @Test
    fun play_memperbaruiCurrentTrackMeta() {
        val (repo, _) = repoWith()

        repo.play("song-1")

        assertEquals("song-1", repo.currentTrackMeta?.id)
        assertEquals("Negoro Angin", repo.currentTrackMeta?.title)
    }

    // ---- toStreamInfo memetakan judul/artis ----

    @Test
    fun toStreamInfo_memetakanJudulDanArtis() {
        val stream = SongStream(
            id = "BLQPNaBklGA",
            title = "Negoro Angin",
            author = "Denny Caknan",
            duration = "5:13",
            durationSeconds = 313uL,
            expiresInSeconds = 3600uL,
            expiresAt = null,
            best = AudioFormat(
                itag = null,
                mimeType = "audio/mp3",
                url = "https://example.com/snapyt-audio.mp3",
                bitrate = 320_000uL,
                quality = null,
            ),
            fetchedAtUnix = 0uL,
        )

        val info = stream.toStreamInfo()

        assertEquals("Negoro Angin", info.title)
        assertEquals("Denny Caknan", info.artist)
        assertEquals("https://example.com/snapyt-audio.mp3", info.url)
    }

    // ---- Kompatibilitas mundur overload default ----

    @Test
    fun setMediaUrlDuaArg_defaultMendelegasikanKeSatuArg() {
        // Fake lama (hanya 1-arg) dipanggil lewat overload 2-arg:
        // harus tetap menerima URL, bukan crash / no-op.
        val player = LegacyPlayer()
        val repo = PlayerRepository(FakeAudioSource(), player, FakeScheduler())

        repo.play("song-1")

        assertEquals(listOf("https://example.com/stream"), player.urls)
    }

    @Test
    fun trackMeta_defaultKosong_bukanNull() {
        // Konstruksi tanpa argumen tidak boleh NPE di pemakai yang
        // membaca field-nya (mis. builder MediaMetadata).
        val meta = TrackMeta()
        assertEquals("", meta.id)
        assertEquals("", meta.title)
        assertEquals("", meta.artist)
        assertNull(meta.artworkUri)
        assertTrue(meta == TrackMeta(id = "", title = "", artist = "", artworkUri = null))
    }
}
