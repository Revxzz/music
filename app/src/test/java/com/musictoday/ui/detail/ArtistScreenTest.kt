package com.musictoday.ui.detail

import com.musictoday.data.smallThumbnail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.Thumbnail

/**
 * Tes murni helper ArtistScreen (C6, sapu bug runtime 2026-12-22).
 * Tanpa Compose: [musicItemSubtitle], [List.smallThumbnail], dan
 * [formatDurationSeconds] adalah fungsi murni.
 */
class ArtistScreenTest {

    private fun item(subtitle: String?, artists: List<String> = listOf("Denny Caknan")) =
        MusicItem(
            itemType = "song",
            id = "s1",
            title = "Negoro Angin",
            subtitle = subtitle,
            artists = artists.map { ArtistRef(name = it, id = null) },
            album = null,
            duration = null,
            durationSeconds = 313uL,
            plays = null,
            year = null,
            index = null,
            thumbnails = emptyList(),
            url = null,
            explicit = false,
        )

    // ------------------------------------------------------------------
    // C6 BUG: subtitle "" menelan fallback nama artis.
    // `subtitle ?: artis` tidak jatuh ke artis bila subtitle string kosong
    // dari API (Rust: Option<String>, "" = Some("")), sehingga baris lagu
    // tampil tanpa baris kedua sama sekali. Home/Search sudah memakai
    // isNullOrBlank; helper detail ini yang tertinggal.
    // ------------------------------------------------------------------

    @Test
    fun musicItemSubtitle_subtitleAda_dipakai() {
        assertEquals("Denny Caknan • 2026", musicItemSubtitle(item("Denny Caknan • 2026")))
    }

    @Test
    fun musicItemSubtitle_subtitleKosong_jatuhKeArtis() {
        assertEquals("Denny Caknan", musicItemSubtitle(item("")))
    }

    @Test
    fun musicItemSubtitle_subtitleSpasiSaja_jatuhKeArtis() {
        assertEquals("Denny Caknan", musicItemSubtitle(item("   ")))
    }

    @Test
    fun musicItemSubtitle_subtitleNull_jatuhKeArtis() {
        assertEquals("Denny Caknan", musicItemSubtitle(item(null)))
    }

    @Test
    fun musicItemSubtitle_tanpaSubtitleTanpaArtis_kosong() {
        assertEquals("", musicItemSubtitle(item(null, emptyList())))
    }

    @Test
    fun musicItemSubtitle_beberapaArtis_digabungKoma() {
        assertEquals(
            "Denny Caknan, Guyon Waton",
            musicItemSubtitle(item("", listOf("Denny Caknan", "Guyon Waton"))),
        )
    }

    // ------------------------------------------------------------------
    // Verifikasi: smallThumbnail() (daftar) mengabaikan URL kosong.
    // AsyncImage(model = "") gagal diam-diam, jadi URL kosong tidak boleh
    // terpilih — baik sebagai kandidat <=120 maupun fallback terkecil.
    // ------------------------------------------------------------------

    @Test
    fun smallThumbnail_urlKosongDiabaikan_validKecilDipilih() {
        val thumbs = listOf(
            Thumbnail(url = "", width = 60u, height = 60u),
            Thumbnail(url = "https://example.com/w120", width = 120u, height = 120u),
        )
        assertEquals("https://example.com/w120", thumbs.smallThumbnail()?.url)
    }

    @Test
    fun smallThumbnail_semuaUrlKosong_null() {
        val thumbs = listOf(
            Thumbnail(url = "", width = 60u, height = 60u),
            Thumbnail(url = "   ", width = 120u, height = 120u),
        )
        assertNull(thumbs.smallThumbnail())
    }

    @Test
    fun smallThumbnail_daftarKosong_null() {
        assertNull(emptyList<Thumbnail>().smallThumbnail())
    }

    @Test
    fun smallThumbnail_urlKosongBesarDiabaikan_validTerkecilDipilih() {
        // Tanpa kandidat <=120 yang valid, fallback = valid terkecil —
        // bukan thumbnail besar ber-URL kosong.
        val thumbs = listOf(
            Thumbnail(url = "", width = 1000u, height = 1000u),
            Thumbnail(url = "https://example.com/w540", width = 540u, height = 540u),
        )
        assertEquals("https://example.com/w540", thumbs.smallThumbnail()?.url)
    }

    // ------------------------------------------------------------------
    // formatDurationSeconds (helper yang sama di file ini).
    // ------------------------------------------------------------------

    @Test
    fun formatDurationSeconds_detik_diformatMenitDetik() {
        assertEquals("5:13", formatDurationSeconds(313uL))
        assertEquals("0:05", formatDurationSeconds(5uL))
        assertEquals("1:00", formatDurationSeconds(60uL))
    }

    @Test
    fun formatDurationSeconds_null_strip() {
        assertEquals("-", formatDurationSeconds(null))
    }

    // ------------------------------------------------------------------
    // B6: MusicItem.smallThumbnail() (paket data — dipakai toQueueTrack
    // dan NavGraph saat tap lagu dari detail) juga mengabaikan URL
    // kosong. Bila cover kosong lolos, tap lagu membawa coverUrl "" ke
    // rute player. Verifikasi wiring: ekstensi daftar di atas sudah
    // dites, tapi ekstensi MusicItem ini belum pernah dites.
    // ------------------------------------------------------------------

    @Test
    fun itemSmallThumbnail_urlKosongDiabaikan_validKecilDipilih() {
        val withThumbs = item(null).copy(
            thumbnails = listOf(
                Thumbnail(url = "", width = 60u, height = 60u),
                Thumbnail(url = "https://example.com/w120", width = 120u, height = 120u),
            ),
        )
        assertEquals("https://example.com/w120", withThumbs.smallThumbnail()?.url)
    }

    @Test
    fun itemSmallThumbnail_semuaUrlKosong_null() {
        val withThumbs = item(null).copy(
            thumbnails = listOf(
                Thumbnail(url = "", width = 60u, height = 60u),
                Thumbnail(url = "   ", width = 120u, height = 120u),
            ),
        )
        assertNull(withThumbs.smallThumbnail())
    }
}
