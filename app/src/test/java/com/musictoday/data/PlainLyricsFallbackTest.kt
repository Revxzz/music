package com.musictoday.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.Lyrics
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer

/**
 * Tes fallback lirik biasa / plainLyrics (N4, FINAL-REVIEW-2 §4).
 *
 * Sebelum perbaikan, `RustMusicRepository.lyrics` hanya mem-parse
 * `syncedLyrics` — `plainLyrics` tidak pernah dipakai, jadi lagu yang
 * hanya punya lirik biasa menampilkan "lirik tidak tersedia" padahal
 * liriknya ADA di respons API. Perilaku baru ([resolveLyrics]):
 * synced menang bila menghasilkan >= 1 baris LRC; bila synced kosong
 * ATAU tidak menghasilkan baris, `plainLyrics` dipecah per baris dan
 * ditampilkan sebagai lirik tidak sinkron (semua `timeMs = 0`, tanpa
 * highlight per baris — lihat `isSyncedLyrics` di LyricsViewModel).
 *
 * STATUS: BELUM TERVERIFIKASI — Gradle tidak bisa dijalankan di VM ini
 * (blocker approval, `gradlew` tidak ada di repo). Tes ini ditulis
 * saja, belum pernah dieksekusi. JANGAN klaim lolos sebelum
 * `./gradlew :app:testDebugUnitTest` (atau task tes setara) benar-benar
 * dijalankan dan hijau.
 *
 * Tes murni JUnit4, tanpa Robolectric, tanpa jaringan. Tes wiring
 * bridge memakai fake `MusicToday(NoPointer)` seperti
 * `RustDownloadUrlProviderTest` (konstruktor UniFFI "Only used for
 * tests"); `RustMusicRepository.lyrics` memakai `Dispatchers.IO`
 * (panggilan bridge blocking), jadi tes wiring memanggilnya dari
 * `runTest` dan menunggu hop ke thread IO nyata. `lyrics()` di-generate
 * UniFFI sebagai `override fun` tanpa `open` (final di Kotlin); method
 * itu sengaja ditandai `open` secara manual di binding (lihat komentar
 * di atas `open class MusicToday` di musictoday_core.kt) agar fake ini
 * bisa meng-override-nya — bila binding di-regenerate, `open` itu
 * harus diterapkan ulang, kalau tidak fake ini tidak lagi kompil.
 */
class PlainLyricsFallbackTest {

    // --- parsePlainLyrics: pecah per baris, timeMs = 0 ----------------------

    @Test
    fun parsePlainLyrics_memecahPerBarisDenganWaktuNol() {
        val result = parsePlainLyrics(
            "Tak tempuh sewelas sewu kilometer\n" +
                "Nyusul awakmu\n" +
                "Sing nate janji mulih ning aku",
        )
        assertEquals(
            listOf(
                LyricsLine(0, "Tak tempuh sewelas sewu kilometer"),
                LyricsLine(0, "Nyusul awakmu"),
                LyricsLine(0, "Sing nate janji mulih ning aku"),
            ),
            result,
        )
    }

    @Test
    fun parsePlainLyrics_membuangBarisKosongDanMemangkasSpasi() {
        val result = parsePlainLyrics(
            "  Baris satu  \n" +
                "\n" +
                "   \n" +
                "Baris dua\n" +
                "\t\n" +
                "Baris tiga  ",
        )
        assertEquals(
            listOf(
                LyricsLine(0, "Baris satu"),
                LyricsLine(0, "Baris dua"),
                LyricsLine(0, "Baris tiga"),
            ),
            result,
        )
    }

    @Test
    fun parsePlainLyrics_menanganiCrlfDanBarisTerakhirTanpaNewline() {
        val result = parsePlainLyrics("satu\r\ndua\r\ntiga")
        assertEquals(
            listOf(
                LyricsLine(0, "satu"),
                LyricsLine(0, "dua"),
                LyricsLine(0, "tiga"),
            ),
            result,
        )
    }

    @Test
    fun parsePlainLyrics_kosongMengembalikanListKosong() {
        assertTrue(parsePlainLyrics("").isEmpty())
        assertTrue(parsePlainLyrics("   \n\t\n").isEmpty())
    }

    @Test
    fun parsePlainLyrics_mempertahankanUrutanDanIsiVerbatim() {
        // Termasuk baris berulang dan header section: di lirik biasa
        // "[Chorus]" adalah isi teks, bukan tag waktu, jadi dipertahankan.
        val result = parsePlainLyrics("[Chorus]\nIsih tak kangeni\nIsih tak kangeni")
        assertEquals(
            listOf(
                LyricsLine(0, "[Chorus]"),
                LyricsLine(0, "Isih tak kangeni"),
                LyricsLine(0, "Isih tak kangeni"),
            ),
            result,
        )
    }

    // --- resolveLyrics: aturan precedence -----------------------------------

    @Test
    fun resolveLyrics_syncedNull_plainDipakaiSebagaiFallback() {
        val result = resolveLyrics(
            syncedLyrics = null,
            plainLyrics = "Tak tempuh sewelas sewu kilometer\nNyusul awakmu",
        )
        assertEquals(
            listOf(
                LyricsLine(0, "Tak tempuh sewelas sewu kilometer"),
                LyricsLine(0, "Nyusul awakmu"),
            ),
            result,
        )
    }

    @Test
    fun resolveLyrics_syncedKosong_plainDipakaiSebagaiFallback() {
        val result = resolveLyrics(
            syncedLyrics = "",
            plainLyrics = "Baris satu\nBaris dua",
        )
        assertEquals(
            listOf(LyricsLine(0, "Baris satu"), LyricsLine(0, "Baris dua")),
            result,
        )
    }

    @Test
    fun resolveLyrics_syncedHanyaMetadata_plainDipakaiSebagaiFallback() {
        // Kasus kunci N4: syncedLyrics ADA isinya tapi tidak menghasilkan
        // satu pun baris LRC (hanya tag metadata) → tetap fallback ke
        // plain, bukan list kosong.
        val result = resolveLyrics(
            syncedLyrics = "[ti:Negoro Angin]\n[ar:Denny Caknan]\n[al:Negoro Angin]\n",
            plainLyrics = "Tak tempuh sewelas sewu kilometer\nNyusul awakmu",
        )
        assertEquals(
            listOf(
                LyricsLine(0, "Tak tempuh sewelas sewu kilometer"),
                LyricsLine(0, "Nyusul awakmu"),
            ),
            result,
        )
    }

    @Test
    fun resolveLyrics_syncedValid_menangAtasPlain() {
        val result = resolveLyrics(
            syncedLyrics = "[00:17.81] Tak tempuh sewelas sewu kilometer\n" +
                "[00:24.07] Nyusul awakmu",
            plainLyrics = "TEKS PLAIN YANG BERBEDA\nJANGAN DIPAKAI",
        )
        assertEquals(
            listOf(
                LyricsLine(17_810, "Tak tempuh sewelas sewu kilometer"),
                LyricsLine(24_070, "Nyusul awakmu"),
            ),
            result,
        )
    }

    @Test
    fun resolveLyrics_syncedValidDanPlainKosong_syncedDipakai() {
        val result = resolveLyrics(
            syncedLyrics = "[00:01.00]satu",
            plainLyrics = "",
        )
        assertEquals(listOf(LyricsLine(1_000, "satu")), result)
    }

    @Test
    fun resolveLyrics_keduanyaKosong_listKosong() {
        // → UI menampilkan "lirik tidak tersedia", bukan error.
        assertTrue(resolveLyrics(null, "").isEmpty())
        assertTrue(resolveLyrics("", "   \n").isEmpty())
        assertTrue(resolveLyrics("[ti:Judul]\n", "").isEmpty())
    }

    // --- Wiring: RustMusicRepository.lyrics lewat bridge fake ---------------

    /** Fake bridge: mengembalikan respons `Lyrics` yang sudah ditentukan. */
    private class FakeMusicToday(private val lyrics: Lyrics) : MusicToday(NoPointer) {
        val calls = mutableListOf<Triple<String, String, String>>()

        override fun lyrics(id: String, artist: String, title: String): Lyrics {
            calls.add(Triple(id, artist, title))
            return lyrics
        }
    }

    private fun lyricsResponse(
        plainLyrics: String,
        syncedLyrics: String?,
    ) = Lyrics(
        title = "Negoro Angin",
        artist = "Denny Caknan",
        album = "Negoro Angin",
        duration = 312uL,
        plainLyrics = plainLyrics,
        syncedLyrics = syncedLyrics,
        source = "lrclib",
    )

    @Test
    fun repository_syncedNull_plainTampil() = runTest {
        val repo = RustMusicRepository(
            FakeMusicToday(
                lyricsResponse(
                    plainLyrics = "Tak tempuh sewelas sewu kilometer\nNyusul awakmu",
                    syncedLyrics = null,
                ),
            ),
        )

        val lines = repo.lyrics("BLQPNaBklGA", "Denny Caknan", "Negoro Angin")

        assertEquals(
            listOf(
                LyricsLine(0, "Tak tempuh sewelas sewu kilometer"),
                LyricsLine(0, "Nyusul awakmu"),
            ),
            lines,
        )
    }

    @Test
    fun repository_syncedHanyaMetadata_plainTampil() = runTest {
        val repo = RustMusicRepository(
            FakeMusicToday(
                lyricsResponse(
                    plainLyrics = "Baris satu\nBaris dua",
                    syncedLyrics = "[ti:Negoro Angin]\n[ar:Denny Caknan]\n",
                ),
            ),
        )

        val lines = repo.lyrics("BLQPNaBklGA", "Denny Caknan", "Negoro Angin")

        assertEquals(
            listOf(LyricsLine(0, "Baris satu"), LyricsLine(0, "Baris dua")),
            lines,
        )
    }

    @Test
    fun repository_syncedValid_plainDiabaikan() = runTest {
        val repo = RustMusicRepository(
            FakeMusicToday(
                lyricsResponse(
                    plainLyrics = "TEKS PLAIN YANG BERBEDA",
                    syncedLyrics = "[00:17.81] Tak tempuh sewelas sewu kilometer\n" +
                        "[00:24.07] Nyusul awakmu",
                ),
            ),
        )

        val lines = repo.lyrics("BLQPNaBklGA", "Denny Caknan", "Negoro Angin")

        assertEquals(
            listOf(
                LyricsLine(17_810, "Tak tempuh sewelas sewu kilometer"),
                LyricsLine(24_070, "Nyusul awakmu"),
            ),
            lines,
        )
    }

    @Test
    fun repository_keduanyaKosong_listKosong() = runTest {
        val fake = FakeMusicToday(
            lyricsResponse(plainLyrics = "", syncedLyrics = null),
        )
        val repo = RustMusicRepository(fake)

        val lines = repo.lyrics("BLQPNaBklGA", "Denny Caknan", "Negoro Angin")

        assertTrue(lines.isEmpty())
        assertEquals(
            listOf(Triple("BLQPNaBklGA", "Denny Caknan", "Negoro Angin")),
            fake.calls,
        )
    }
}
