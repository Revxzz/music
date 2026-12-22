package com.musictoday.ui.navigation

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes parsing + routing deep link (D5).
 *
 * Butuh Robolectric karena parsing memakai android.net.Uri.parse
 * (pola yang sama seperti RoutesTest).
 */
@RunWith(RobolectricTestRunner::class)
class DeepLinkTest {

    @Test
    fun `link lagu ke rute player`() {
        assertEquals(
            DeepLinkTarget.Song("abc123"),
            parseDeepLink(Uri.parse("musictoday://song/abc123")),
        )
        assertEquals("player/abc123", deepLinkRoute(Uri.parse("musictoday://song/abc123")))
    }

    @Test
    fun `link album ke rute detail album`() {
        assertEquals(
            DeepLinkTarget.Album("MPRE456"),
            parseDeepLink(Uri.parse("musictoday://album/MPRE456")),
        )
        assertEquals("album/MPRE456", deepLinkRoute(Uri.parse("musictoday://album/MPRE456")))
    }

    @Test
    fun `link artis ke rute detail artis`() {
        assertEquals(
            DeepLinkTarget.Artist("UC123"),
            parseDeepLink(Uri.parse("musictoday://artist/UC123")),
        )
        assertEquals("artist/UC123", deepLinkRoute(Uri.parse("musictoday://artist/UC123")))
    }

    @Test
    fun `link playlist ke rute detail playlist`() {
        assertEquals(
            DeepLinkTarget.Playlist("PL789"),
            parseDeepLink(Uri.parse("musictoday://playlist/PL789")),
        )
        assertEquals("playlist/PL789", deepLinkRoute(Uri.parse("musictoday://playlist/PL789")))
    }

    @Test
    fun `host tak dikenal ke beranda bukan crash`() {
        assertEquals(
            DeepLinkTarget.Unknown,
            parseDeepLink(Uri.parse("musictoday://video/abc123")),
        )
        assertEquals(Routes.HOME, deepLinkRoute(Uri.parse("musictoday://video/abc123")))
    }

    @Test
    fun `skema lain ke beranda bukan crash`() {
        assertEquals(
            DeepLinkTarget.Unknown,
            parseDeepLink(Uri.parse("https://example.com/song/abc123")),
        )
        assertEquals(Routes.HOME, deepLinkRoute(Uri.parse("https://example.com/song/abc123")))
    }

    @Test
    fun `id kosong ke beranda bukan crash`() {
        assertEquals(DeepLinkTarget.Unknown, parseDeepLink(Uri.parse("musictoday://song")))
        assertEquals(DeepLinkTarget.Unknown, parseDeepLink(Uri.parse("musictoday://song/")))
        assertEquals(DeepLinkTarget.Unknown, parseDeepLink(Uri.parse("musictoday://")))
        assertEquals(DeepLinkTarget.Unknown, parseDeepLink(null))
        assertEquals(Routes.HOME, deepLinkRoute(Uri.parse("musictoday://song")))
        assertEquals(Routes.HOME, deepLinkRoute(null))
    }

    @Test
    fun `id dengan slash ter-encode kembali di rute`() {
        // Uri men-decode %2F jadi '/', Routes.player meng-encode lagi —
        // rute tidak pecah (pola yang sama seperti C10).
        assertEquals(
            "player/abc%2F123",
            deepLinkRoute(Uri.parse("musictoday://song/abc%2F123")),
        )
    }

    @Test
    fun `host tidak peka huruf besar`() {
        assertEquals(
            DeepLinkTarget.Song("abc123"),
            parseDeepLink(Uri.parse("musictoday://SONG/abc123")),
        )
    }
}
