package com.musictoday.ui.navigation

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.Thumbnail

/**
 * Tes route NavGraph (agen #9 wiring, TDD).
 *
 * Ditulis dulu sebelum rute player/lyrics diperbaiki — tes ini FAIL
 * (compile error: Routes.player / Routes.lyrics / routeForItem belum ada)
 * sampai NavGraph diimplementasi.
 *
 * BELUM DIEKSEKUSI: Gradle di VM ini butuh approval user yang belum ada,
 * jadi `./gradlew test` belum bisa dijalankan. Tes ditulis, belum terbukti
 * lolos.
 *
 * Butuh Robolectric karena builder rute memakai android.net.Uri.encode
 * (cover URL / nama artis / judul mengandung '?', '&', '/', spasi yang
 * wajib di-encode agar tidak memecah parsing argumen navigasi).
 */
@RunWith(RobolectricTestRunner::class)
class RoutesTest {

    private fun item(
        type: String,
        id: String,
        title: String = "Judul",
        artists: List<ArtistRef> = emptyList(),
        thumbnails: List<Thumbnail> = emptyList(),
    ) = MusicItem(
        itemType = type,
        id = id,
        title = title,
        subtitle = null,
        artists = artists,
        album = null,
        duration = null,
        durationSeconds = null,
        plays = null,
        year = null,
        index = null,
        thumbnails = thumbnails,
        url = null,
        explicit = false,
    )

    @Test
    fun `rute detail lama tidak berubah`() {
        assertEquals("artist/UC123", Routes.artist("UC123"))
        assertEquals("album/MPRE456", Routes.album("MPRE456"))
        assertEquals("playlist/PL789", Routes.playlist("PL789"))
    }

    @Test
    fun `rute settings terdaftar (D6)`() {
        assertEquals("settings", Routes.SETTINGS)
    }

    @Test
    fun `rute player membawa songId`() {
        assertEquals("player/abc123", Routes.player("abc123"))
    }

    @Test
    fun `rute player membawa coverUrl ter-encode`() {
        val cover = "https://example.com/w120-h120/cover.jpg?x=1&y=2"
        val route = Routes.player("abc123", cover)
        assertEquals("player/abc123?coverUrl=${Uri.encode(cover)}", route)
        // Nilai query tidak boleh mengandung '?' / '&' mentah dari URL cover.
        val query = route.substringAfter("?coverUrl=", "")
        assertTrue(query.none { it == '?' || it == '&' })
    }

    @Test
    fun `rute lirik membawa songId artis dan judul ter-encode`() {
        val route = Routes.lyrics("abc123", "Artis A/B", "Judul & Lagu")
        assertEquals(
            "lyrics/abc123?artist=${Uri.encode("Artis A/B")}&title=${Uri.encode("Judul & Lagu")}",
            route,
        )
    }

    @Test
    fun `rute player meng-encode songId yang mengandung slash`() {
        // C10: B1-16 hanya meng-encode id artist/album/playlist; songId
        // mentah di segmen path memecah rute bila mengandung '/'.
        assertEquals("player/abc%2F123", Routes.player("abc/123"))
        assertEquals("lyrics/abc%2F123?artist=&title=", Routes.lyrics("abc/123"))
    }

    @Test
    fun `rute moods terdaftar`() {
        // C10: MoodsScreen sudah jadi sejak Task 5B tapi tak punya rute.
        assertEquals("moods", Routes.MOODS)
    }

    @Test
    fun `rute playlist lokal membawa id`() {
        // B5 (C8): tap playlist di Library menavigasi ke rute ini
        // (NavGraph: onPlaylistClick -> Routes.localPlaylist(id)).
        // Sebelumnya tidak ada tes untuk builder rute ini.
        assertEquals("local-playlist/42", Routes.localPlaylist(42L))
    }

    @Test
    fun `routeForItem artis album playlist ke rute detail`() {
        assertEquals("artist/UC1", routeForItem(item("artist", "UC1")))
        assertEquals("album/MP1", routeForItem(item("album", "MP1")))
        assertEquals("playlist/PL1", routeForItem(item("playlist", "PL1")))
    }

    @Test
    fun `routeForItem lagu ke player dengan songId`() {
        assertEquals("player/song1", routeForItem(item("song", "song1")))
    }

    @Test
    fun `routeForItem tipe tak dikenal fallback ke player bukan placeholder`() {
        assertEquals("player/vid1", routeForItem(item("video", "vid1")))
    }

    @Test
    fun `routeForItem lagu memakai thumbnail kecil bukan yang besar`() {
        val thumbs = listOf(
            Thumbnail(url = "https://example.com/w480", width = 480U, height = 480U),
            Thumbnail(url = "https://example.com/w60", width = 60U, height = 60U),
            Thumbnail(url = "https://example.com/w120", width = 120U, height = 120U),
        )
        val route = routeForItem(item("song", "song1", thumbnails = thumbs))
        assertEquals(
            "player/song1?coverUrl=${Uri.encode("https://example.com/w120")}",
            route,
        )
    }

    @Test
    fun `rute settings D3 terdaftar`() {
        assertEquals("settings", Routes.SETTINGS)
    }
}
