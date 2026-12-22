package com.musictoday.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tes unit `parseLrc` untuk stempel waktu "mirip jam" dan angka raksasa.
 *
 * Latar: `FIX-PASS-KOTLIN.md` §3a butir 3–4 mencatat dua perilaku
 * `parseLrc` (`MusicRepository.kt:69-97`) yang belum diputuskan
 * produknya — dan butir 3 menyarankan "kunci perilaku saat ini dengan
 * tes, atau ubah regex". File ini mengunci perilaku saat ini:
 *
 * - `[01:02:03]` (tiga komponen, fraksi 2 digit lewat `:`) BUKAN
 *   format jam — regex `[.:]` menerima `:` sebagai pemisah fraksi,
 *   jadi dibaca sebagai 1 menit + 2 detik + 3 centidetik = 62_030 ms.
 *   (Bandingkan: `[01:00:00.00]` empat komponen memang dilewati —
 *   sudah dikunci `ParseLrcTest.hourFormatLineIsSkipped`.)
 * - Angka yang meluap `Int`/`Long` TIDAK lagi melempar (diubah worker
 *   BUG-SWEEP-B1 di working tree, REVIEW-TEST-LRC B2): tag yang
 *   angkanya meluap diperlakukan seperti tag tak valid — baris itu
 *   dilewati, lirik lain tetap jalan. Sebelumnya satu baris rusak
 *   melempar `NumberFormatException` dan menggagalkan seluruh lirik.
 *
 * Perilaku tetangga yang sudah dikunci file lain (jangan diduplikasi):
 * `ParseLrcTest.colonAsFractionSeparator` (`[00:01:50]` → 1_500 ms),
 * `ParseLrcTest.minutesAreNotCappedAt59`, `ParseLrcTest.hourFormatLineIsSkipped`.
 *
 * BELUM DIEKSEKUSI / BELUM TERVERIFIKASI: Gradle rusak di VM ini
 * (socket Java→Java loopback mati), jadi tes di file ini ditulis
 * saja, belum terbukti lolos. Ground truth adalah log CI
 * (`./gradlew :app:testDebugUnitTest`).
 */
class LrcHourLikeTimestampTest {

    @Test
    fun tigaKomponenJamSemu_dibacaSebagaiMenitDetikFraksi() {
        // Perilaku saat ini: [01:02:03] = 1 menit + 2 detik +
        // 03 centidetik (fraksi 2 digit = *10 ms) = 62_030 ms.
        // Bukan 1 jam 2 menit 3 detik.
        assertEquals(
            listOf(LyricsLine(62_030, "lirik")),
            parseLrc("[01:02:03]lirik"),
        )
    }

    @Test
    fun tigaKomponenJamSemuDenganFraksiTitik_dilewati() {
        // [01:02:03.456]: regex gagal cocok (butuh ']' setelah fraksi
        // ":03", tapi ketemu '.') → baris dilewati, seperti format jam
        // empat komponen.
        assertTrue(parseLrc("[01:02:03.456]lirik").isEmpty())
    }

    @Test
    fun jamSemuMultiTag_denganTagNormal_diurutkan() {
        // Tag jam-semu dan tag normal dalam satu baris: keduanya jadi
        // baris lirik, hasil terurut naik.
        assertEquals(
            listOf(
                LyricsLine(5_000, "lirik"),
                LyricsLine(62_030, "lirik"),
            ),
            parseLrc("[01:02:03][00:05.00]lirik"),
        )
    }

    @Test
    fun jamSemuNol_dibacaNol() {
        assertEquals(
            listOf(LyricsLine(0, "lirik")),
            parseLrc("[00:00:00]lirik"),
        )
    }

    @Test
    fun menitSangatBesarYangMeluapLong_barisDilewati() {
        // A8 (triase tes 2026-12-22): menit 15 digit MUAT di Long tapi
        // `min * 60_000` meluap — tanpa guard, baris ini lolos dengan
        // timeMs NEGATIF. Sekarang diperlakukan seperti tag tak valid.
        assertTrue(parseLrc("[999999999999999:00]lirik").isEmpty())
        assertTrue(parseLrc("[153722867280912:59.999]lirik").isEmpty())
        // Batas eksak masih diterima: 153722867280911 menit + 59,999 dtk
        // = Long.MAX_VALUE - 55_808 — tidak meluap.
        assertEquals(
            listOf(LyricsLine(Long.MAX_VALUE - 55_808, "lirik")),
            parseLrc("[153722867280911:59.999]lirik"),
        )
    }

    @Test
    fun angkaRaksasa_barisDilewatiLirikLainTetapJalan() {
        // Perilaku saat ini (diubah worker BUG-SWEEP-B1 di working tree,
        // REVIEW-TEST-LRC B2): angka yang meluap diperlakukan seperti
        // tag tak valid — parsing tag baris itu berhenti, baris itu
        // dilewati, lirik lain tetap jalan. Sebelumnya angka raksasa
        // melempar NumberFormatException dan menggagalkan SELURUH lirik
        // (fallback plain di resolveLyrics tak tercapai).
        assertTrue(parseLrc("[00:99999999999999999999]lirik").isEmpty())
        assertTrue(parseLrc("[99999999999999999999:00]lirik").isEmpty())
        assertTrue(parseLrc("[00:01.99999999999999999999]lirik").isEmpty())
        assertEquals(
            listOf(LyricsLine(1_000, "valid")),
            parseLrc("[00:99999999999999999999]rusak\n[00:01.00]valid"),
        )
    }
}
