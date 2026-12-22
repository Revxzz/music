package com.musictoday.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.Thumbnail

/**
 * Tes helper antrean (Fix Pass 2, F3): membangun [QueueTrack] dari
 * [MusicItem] dan menyaring daftar jadi antrean lagu saja.
 * Murni — tidak butuh Robolectric / NavController.
 *
 * BELUM TERVERIFIKASI: Gradle tidak bisa dijalankan di VM ini (blocker
 * approval, Malik belum memutuskan). Tes ditulis, belum terbukti lolos.
 */
class QueueTracksTest {

    private fun item(
        type: String,
        id: String,
        title: String = "Judul $id",
        artists: List<ArtistRef> = listOf(ArtistRef("Artis $id", null)),
        durationSeconds: ULong? = 180uL,
        thumbnails: List<Thumbnail> = emptyList(),
    ) = MusicItem(
        itemType = type,
        id = id,
        title = title,
        subtitle = null,
        artists = artists,
        album = null,
        duration = null,
        durationSeconds = durationSeconds,
        plays = null,
        year = null,
        index = null,
        thumbnails = thumbnails,
        url = null,
        explicit = false,
    )

    @Test
    fun isSongItemBenarUntukLaguDanTipeTakDikenal() {
        assertTrue(isSongItem(item("song", "s1")))
        assertTrue(isSongItem(item("video", "v1")))
        assertFalse(isSongItem(item("artist", "a1")))
        assertFalse(isSongItem(item("album", "al1")))
        assertFalse(isSongItem(item("playlist", "p1")))
    }

    @Test
    fun songQueueTracksMenyaringAlbumArtisPlaylistDanMempertahankanUrutan() {
        val items = listOf(
            item("song", "s1"),
            item("album", "al1"),
            item("song", "s2"),
            item("artist", "a1"),
            item("playlist", "p1"),
            item("song", "s3"),
        )

        assertEquals(listOf("s1", "s2", "s3"), songQueueTracks(items).map { it.id })
    }

    @Test
    fun toQueueTrackMemetakanJudulArtisDanDurasi() {
        val track = item(
            "song",
            "s1",
            title = "Negoro Angin",
            artists = listOf(ArtistRef("Denny Caknan", null), ArtistRef("Guyon Waton", null)),
            durationSeconds = 313uL,
        ).toQueueTrack()

        assertEquals("s1", track.id)
        assertEquals("Negoro Angin", track.title)
        assertEquals("Denny Caknan, Guyon Waton", track.artist)
        assertEquals(313L, track.durationSeconds)
    }

    @Test
    fun toQueueTrackMemakaiThumbnailKecilSebagaiCover() {
        val thumbs = listOf(
            Thumbnail(url = "https://example.com/w480", width = 480U, height = 480U),
            Thumbnail(url = "https://example.com/w60", width = 60U, height = 60U),
            Thumbnail(url = "https://example.com/w120", width = 120U, height = 120U),
        )
        val track = item("song", "s1", thumbnails = thumbs).toQueueTrack()

        assertEquals("https://example.com/w120", track.coverUrl)
    }

    @Test
    fun toQueueTrackTanpaThumbnailCoverNull() {
        assertEquals(null, item("song", "s1").toQueueTrack().coverUrl)
    }

    @Test
    fun toQueueTrackUrlGambarKosongCoverNull() {
        // B6: thumbnail yang ada tapi URL-nya kosong tidak boleh jadi
        // coverUrl "" — tap lagu dari detail akan membawa coverUrl
        // kosong ke rute player. smallThumbnail() (paket data) sudah
        // menyaring URL kosong; tes ini mengunci wiring-nya lewat
        // toQueueTrack.
        val withBlankThumbs = item("song", "s1").copy(
            thumbnails = listOf(Thumbnail(url = "", width = 60u, height = 60u)),
        )
        assertEquals(null, withBlankThumbs.toQueueTrack().coverUrl)
    }

    @Test
    fun songQueueTracksDaftarKosongTetapKosong() {
        assertTrue(songQueueTracks(emptyList()).isEmpty())
    }

    @Test
    fun toSongMemetakanIdJudulArtisDurasiDanCover() {
        val song = item(
            "song",
            "s1",
            title = "Negoro Angin",
            artists = listOf(ArtistRef("Denny Caknan", null)),
            durationSeconds = 313uL,
            thumbnails = listOf(
                Thumbnail(url = "https://example.com/w120", width = 120U, height = 120U),
            ),
        ).toQueueTrack().toSong()

        assertEquals("s1", song.id)
        assertEquals("Negoro Angin", song.title)
        assertEquals("Denny Caknan", song.artistName)
        assertEquals(313, song.durationSeconds)
        assertEquals("https://example.com/w120", song.thumbnailUrl)
    }

    @Test
    fun toSongTanpaDurasiDanCoverPakaiDefault() {
        val song = item("song", "s1", durationSeconds = null).toQueueTrack().toSong()

        assertEquals(0, song.durationSeconds)
        assertEquals(null, song.thumbnailUrl)
    }
}
