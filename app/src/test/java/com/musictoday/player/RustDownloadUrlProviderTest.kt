package com.musictoday.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.musictoday_core.DownloadFormat
import uniffi.musictoday_core.DownloadInfo
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer

/**
 * Tes [RustDownloadUrlProvider] (perbaikan I6 — sebelumnya 0 tes).
 *
 * Fix pass 2026-12-20 (I6-tes#3 + N5): `proxyUrl` kosong/blank fallback
 * ke `downloadUrl`, dan [RustDownloadUrlProvider.getDownloadUrlWithExtension]
 * memetakan sumber URL ke ekstensi (proxy → opus, downloadUrl → mp3).
 *
 * BELUM TERVERIFIKASI: tidak bisa dieksekusi di VM ini (Gradle memicu
 * approval yang timeout, lihat LEDGER.md blocker). Ditulis sebagai unit
 * test JVM murni (JUnit4, tanpa Robolectric, tanpa jaringan nyata).
 * Jalankan dengan: `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.player.RustDownloadUrlProviderTest"` setelah blocker
 * Gradle teratasi.
 *
 * Fake bridge: [MusicToday] adalah `open class` hasil generate UniFFI,
 * TAPI `download()` di-generate sebagai `override fun` tanpa `open` —
 * di Kotlin itu berarti final dan TIDAK bisa di-override. Karena itu
 * `download()` sengaja ditandai `open` secara manual di binding
 * (lihat komentar di atas `open class MusicToday` di
 * musictoday_core.kt); bila binding di-regenerate, `open` itu harus
 * diterapkan ulang, kalau tidak fake ini tidak lagi kompil. Fake
 * memakai konstruktor `MusicToday(NoPointer)` yang memang disediakan
 * UniFFI "Only used for tests" — tidak ada pemanggilan native, tidak
 * ada jaringan.
 *
 * Konteks (LEDGER.md caveat I6): `availableFormats` TIDAK membawa URL
 * per format. `download_url` adalah file hasil resolve server (sampel
 * MP3 320 kbps), `selected_format` Opus 71 kbps hanya label pilihan
 * hemat, dan `proxy_url` (/api/download/stream) adalah jalur resumable
 * yang dipakai [DownloadWorker] untuk resume via header Range.
 */
class RustDownloadUrlProviderTest {

    /**
     * Fake bridge: mengembalikan [DownloadInfo] yang sudah ditentukan,
     * mencatat `songId` yang diteruskan provider ke `core.download()`.
     */
    private class FakeMusicToday(private val info: DownloadInfo) : MusicToday(NoPointer) {
        val calls = mutableListOf<String>()

        override fun download(id: String): DownloadInfo {
            calls.add(id)
            return info
        }
    }

    /** Format Opus 71 kbps audio-only — persis label yang dipilih Rust
     *  (`select_audio_format` di core/src/models.rs). */
    private val opus71 = DownloadFormat(
        group = "Opus",
        label = "Opus · 71 kbps",
        kind = "audio-only",
        extension = "opus",
        resolution = null,
        bitrateKbps = 71u,
        sizeDisplay = "≈ 2.76 MB",
        recommended = true,
    )

    /** Format MP3 320 kbps — file yang benar-benar di-resolve server
     *  pada sampel download/v3 (docs/api-samples/download_v3.json). */
    private val mp3_320 = DownloadFormat(
        group = "MP3",
        label = "MP3 · 320 kbps",
        kind = "audio-only",
        extension = "mp3",
        resolution = null,
        bitrateKbps = 320u,
        sizeDisplay = "≈ 11.94 MB",
        recommended = false,
    )

    private fun downloadInfo(
        downloadUrl: String = MP3_URL,
        proxyUrl: String? = PROXY_URL,
        selectedFormat: DownloadFormat = opus71,
        formats: List<DownloadFormat> = listOf(mp3_320, opus71),
    ) = DownloadInfo(
        videoId = SONG_ID,
        title = "Lagu Tes",
        channel = "Artis Tes",
        thumbnail = null,
        duration = "5:13",
        durationSeconds = 313uL,
        downloadUrl = downloadUrl,
        filename = "Lagu Tes.opus",
        contentType = "audio/opus",
        sizeBytes = 12520000uL,
        sizeMb = 11.94,
        proxyUrl = proxyUrl,
        formats = formats,
        selectedFormat = selectedFormat,
    )

    private fun providerFor(info: DownloadInfo): Pair<RustDownloadUrlProvider, FakeMusicToday> {
        val fake = FakeMusicToday(info)
        return RustDownloadUrlProvider(fake) to fake
    }

    @Test
    fun proxyUrlAda_dikembalikanSebagaiUrlResumable() {
        val (provider, fake) = providerFor(downloadInfo())

        val url = provider.getDownloadUrl(SONG_ID)

        // Jalur resumable menang atas file hasil resolve server, agar
        // DownloadWorker bisa resume via Range → 206.
        assertEquals(PROXY_URL, url)
        assertEquals(listOf(SONG_ID), fake.calls)
    }

    @Test
    fun proxyUrlNull_fallbackKeDownloadUrl() {
        val (provider, _) = providerFor(downloadInfo(proxyUrl = null))

        assertEquals(MP3_URL, provider.getDownloadUrl(SONG_ID))
    }

    /**
     * I6-tes#3 (DIPERBAIKI 2026-12-20): `proxyUrl` kosong jatuh ke
     * `downloadUrl` — provider memakai
     * `info.proxyUrl?.takeIf { it.isNotBlank() } ?: info.downloadUrl`,
     * bukan `?:` saja (yang hanya menangani null). Sebelum perbaikan,
     * tes ini GAGAL: `require(url.isNotBlank())` melempar
     * IllegalArgumentException alih-alih memakai `downloadUrl`.
     */
    @Test
    fun proxyUrlKosong_fallbackKeDownloadUrl() {
        val (provider, _) = providerFor(downloadInfo(proxyUrl = ""))

        assertEquals(MP3_URL, provider.getDownloadUrl(SONG_ID))
    }

    @Test
    fun proxyUrlHanyaSpasi_fallbackKeDownloadUrl() {
        val (provider, _) = providerFor(downloadInfo(proxyUrl = "   "))

        assertEquals(MP3_URL, provider.getDownloadUrl(SONG_ID))
    }

    @Test
    fun keduaUrlKosong_melemparErrorJelas_bukanStringKosong() {
        val (provider, _) = providerFor(
            downloadInfo(downloadUrl = "", proxyUrl = null)
        )

        val error = assertThrows(IllegalArgumentException::class.java) {
            provider.getDownloadUrl(SONG_ID)
        }
        // Pesan harus menyebut songId + sumbernya (download/v3), supaya
        // kegagalan bisa didiagnosis — bukan string kosong yang diam-diam
        // diteruskan ke DownloadWorker lalu gagal sebagai HTTP error.
        assertTrue(error.message!!.contains(SONG_ID))
        assertTrue(error.message!!.contains("download/v3"))
    }

    @Test
    fun downloadUrlBlankDanProxyKosong_melemparErrorJelas() {
        val (provider, _) = providerFor(
            downloadInfo(downloadUrl = "   ", proxyUrl = "")
        )

        val error = assertThrows(IllegalArgumentException::class.java) {
            provider.getDownloadUrl(SONG_ID)
        }
        assertTrue(error.message!!.contains(SONG_ID))
    }

    /**
     * Caveat I6 — `selectedFormat` Opus 71 kbps HANYA LABEL.
     *
     * Respons download/v3 tidak membawa URL per format: tidak ada field
     * URL di [DownloadFormat] (hanya group/label/kind/extension/
     * bitrateKbps/sizeDisplay), jadi tidak ada cara bagi provider untuk
     * memilih "URL Opus 71 kbps". Yang dikembalikan provider adalah URL
     * generik — proxy stream atau file hasil resolve server (sampel:
     * MP3 320 kbps) — dan TIDAK BOLEH diklaim sebagai Opus 71 kbps.
     * Bila DownloadWorker butuh file Opus 71 kbps yang sebenarnya,
     * perlu probe lanjutan apakah download/v3 menerima parameter
     * quality/format (lihat LEDGER.md caveat I6).
     */
    @Test
    fun selectedFormatOpus71_hanyaLabel_urlBukanKlaimOpus() {
        val (provider, _) = providerFor(
            downloadInfo(selectedFormat = opus71)
        )

        val url = provider.getDownloadUrl(SONG_ID)

        // URL yang dikembalikan adalah endpoint stream generik, bukan
        // file per-format: URL-nya sendiri tidak mengandung informasi
        // format apa pun (tidak ada "opus"/"71" di dalamnya).
        assertEquals(PROXY_URL, url)
        assertFalse(url.contains("opus", ignoreCase = true))
        assertFalse(url.contains("71"))
        // Label tetap Opus 71 kbps di info — provider tidak mengubah
        // atau "memperbaiki" label itu, ia hanya tidak memakainya untuk
        // memilih URL.
        assertEquals(71u, opus71.bitrateKbps)
        assertEquals("opus", opus71.extension)
    }

    // ---- N5: URL + ekstensi (dipakai DownloadWorker untuk nama file) ----

    @Test
    fun proxyUrlAda_ekstensiOpus() {
        val (provider, _) = providerFor(downloadInfo())

        assertEquals(PROXY_URL to "opus", provider.getDownloadUrlWithExtension(SONG_ID))
    }

    @Test
    fun proxyUrlNull_ekstensiMp3() {
        val (provider, _) = providerFor(downloadInfo(proxyUrl = null))

        assertEquals(MP3_URL to "mp3", provider.getDownloadUrlWithExtension(SONG_ID))
    }

    @Test
    fun proxyUrlKosong_ekstensiMp3() {
        val (provider, _) = providerFor(downloadInfo(proxyUrl = ""))

        // Fallback I6-tes#3 + N5: URL yang dipakai adalah downloadUrl
        // (file resolve server, MP3 320 di sampel) → ekstensi .mp3,
        // bukan .opus.
        assertEquals(MP3_URL to "mp3", provider.getDownloadUrlWithExtension(SONG_ID))
    }

    @Test
    fun proxyUrlHanyaSpasi_ekstensiMp3() {
        val (provider, _) = providerFor(downloadInfo(proxyUrl = "  "))

        assertEquals(MP3_URL to "mp3", provider.getDownloadUrlWithExtension(SONG_ID))
    }

    @Test
    fun keduaUrlKosong_getDownloadUrlWithExtension_melemparErrorJelas() {
        val (provider, _) = providerFor(
            downloadInfo(downloadUrl = "", proxyUrl = "")
        )

        val error = assertThrows(IllegalArgumentException::class.java) {
            provider.getDownloadUrlWithExtension(SONG_ID)
        }
        assertTrue(error.message!!.contains(SONG_ID))
        assertTrue(error.message!!.contains("download/v3"))
    }

    @Test
    fun getDownloadUrl_mendelegasikanKeGetDownloadUrlWithExtension() {
        // getDownloadUrl adalah .first dari pasangan — satu-satunya
        // pemanggilan core.download(), jadi kedua method tidak boleh
        // berbeda pendapat tentang URL mana yang dipakai.
        val (provider, fake) = providerFor(downloadInfo(proxyUrl = null))

        assertEquals(provider.getDownloadUrlWithExtension(SONG_ID).first, provider.getDownloadUrl(SONG_ID))
        assertEquals(listOf(SONG_ID, SONG_ID), fake.calls)
    }

    // ---- S-05 (Fix Pass 3): URL non-https ditolak ----
    //
    // BELUM TERVERIFIKASI (sama seperti seluruh file ini): Gradle tidak
    // bisa dijalankan di VM ini. Jalankan dengan perintah di header file
    // setelah blocker Gradle teratasi. Rust sudah menolak URL non-https
    // di parse_download (core/tests/security_url_validation.rs, hijau);
    // tes-tes ini mengunci pertahanan berlapis di sisi Kotlin.

    @Test
    fun proxyUrlHttp_ditolak_bukanFallbackDiamDiam() {
        val (provider, _) = providerFor(
            downloadInfo(proxyUrl = "http://ytapi.apime.cyou/api/download/stream?id=$SONG_ID")
        )

        // downloadUrl di info ini https dan valid — tetap ditolak:
        // respons yang membawa cleartext mencurigakan sebagai satu
        // kesatuan, jangan fallback diam-diam.
        val error = assertThrows(IllegalArgumentException::class.java) {
            provider.getDownloadUrl(SONG_ID)
        }
        assertTrue(error.message!!.contains(SONG_ID))
        assertTrue(error.message!!.contains("download/v3"))
    }

    @Test
    fun downloadUrlHttp_ditolak() {
        val (provider, _) = providerFor(
            downloadInfo(
                downloadUrl = "http://www.snapyt.app/file.mp3",
                proxyUrl = null,
            )
        )

        val error = assertThrows(IllegalArgumentException::class.java) {
            provider.getDownloadUrl(SONG_ID)
        }
        assertTrue(error.message!!.contains(SONG_ID))
    }

    @Test
    fun proxyUrlHttpsHurufBesar_diterima() {
        // Skema tidak case-sensitive (RFC 3986 §3.1): HTTPS:// sah.
        val (provider, _) = providerFor(
            downloadInfo(proxyUrl = "HTTPS://ytapi.apime.cyou/api/download/stream?id=$SONG_ID")
        )

        assertEquals(
            "HTTPS://ytapi.apime.cyou/api/download/stream?id=$SONG_ID",
            provider.getDownloadUrl(SONG_ID),
        )
    }

    companion object {
        const val SONG_ID = "BLQPNaBklGA"

        /** Jalur resumable ytapi (/api/download/stream). */
        const val PROXY_URL =
            "https://ytapi.apime.cyou/api/download/stream?id=BLQPNaBklGA&type=audio"

        /** File hasil resolve server pada sampel (MP3 320 kbps). */
        const val MP3_URL =
            "https://www.snapyt.app/wp-admin/admin-ajax.php?action=snapyt_force_download&fmt=22&mp3=320"
    }
}
