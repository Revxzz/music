package com.musictoday.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tes parser LRC kanonis lapisan data ([parseLrc], `MusicRepository.kt`).
 *
 * STATUS: BELUM TERVERIFIKASI — Gradle tidak bisa dijalankan di VM ini
 * (blocker approval, timeout 3x). Tes ini ditulis saja, belum pernah
 * dieksekusi. JANGAN klaim lolos sebelum `./gradlew testDebugUnitTest`
 * (atau task tes setara) benar-benar dijalankan dan hijau.
 *
 * Tes murni JUnit4, tanpa Robolectric: [parseLrc] adalah fungsi top-level
 * murni (hanya `Regex` + `String.lines()`), tanpa dependensi Android.
 *
 * Perilaku parser yang dites di sini dibaca langsung dari implementasi
 * (`app/src/main/java/com/musictoday/data/MusicRepository.kt`):
 * - Tag `[mm:ss.xx]`, multi-tag per baris, fraksi 1/2/3 digit.
 * - Tag metadata & baris tanpa tag dilewati; hasil terurut menurut waktu.
 *
 * Perilaku yang MENGEJUTKAN / perlu perhatian (didokumentasikan lewat tes
 * di bawah, bukan diasumsikan):
 * - `[offset:...]` TIDAK didukung: baris offset dilewati dan waktu baris
 *   lain TIDAK digeser (lihat [offsetTagDoesNotShiftTimes]).
 * - Detik >= 60 hanya membatalkan pemindaian tag pada posisi itu: bila
 *   tag valid sudah terbaca sebelumnya, baris TIDAK dilewati utuh —
 *   sisa baris (termasuk tag tak valid) menjadi teks lirik
 *   (lihat [invalidTagAfterValidTagBecomesLiteralText]).
 * - Fraksi 4+ digit dipotong ke 3 digit, bukan dibulatkan
 *   (lihat [fractionLongerThanThreeDigitsIsTruncated]).
 * - Menit tidak dibatasi (< 60 tidak dipaksakan) dan pemisah fraksi
 *   boleh `:` selain `.` (lihat [minutesAreNotCappedAt59] dan
 *   [colonAsFractionSeparator]).
 * - Format jam `[hh:mm:ss.xx]` TIDAK dipahami dan barisnya dilewati
 *   (lihat [hourFormatLineIsSkipped]).
 */
class ParseLrcTest {

    // --- 1. Multi-tag -------------------------------------------------------

    @Test
    fun multiTagSingleLineProducesOneEntryPerTag() {
        val result = parseLrc("[00:01.00][00:05.00]lirik")

        assertEquals(
            listOf(
                LyricsLine(1_000, "lirik"),
                LyricsLine(5_000, "lirik"),
            ),
            result,
        )
    }

    @Test
    fun multiTagThreeTagsOnOneLine() {
        val result = parseLrc("[00:01.00][00:02.00][00:03.00]refrain")

        assertEquals(
            listOf(
                LyricsLine(1_000, "refrain"),
                LyricsLine(2_000, "refrain"),
                LyricsLine(3_000, "refrain"),
            ),
            result,
        )
    }

    // --- 2. Fraksi 1, 2, dan 3 digit ----------------------------------------

    @Test
    fun fractionOneDigitIsHundredsOfMilliseconds() {
        assertEquals(listOf(LyricsLine(1_500, "lirik")), parseLrc("[00:01.5]lirik"))
    }

    @Test
    fun fractionTwoDigitsAreCentiseconds() {
        assertEquals(listOf(LyricsLine(1_500, "lirik")), parseLrc("[00:01.50]lirik"))
    }

    @Test
    fun fractionThreeDigitsAreMilliseconds() {
        assertEquals(listOf(LyricsLine(1_500, "lirik")), parseLrc("[00:01.500]lirik"))
    }

    @Test
    fun fractionDigitsMapToDistinctMillisecondValues() {
        val result = parseLrc(
            "[00:01.234]a\n" +
                "[00:01.05]b\n" +
                "[00:01.005]c\n" +
                "[00:01.9]d",
        )

        assertEquals(
            listOf(
                LyricsLine(1_005, "c"),
                LyricsLine(1_050, "b"),
                LyricsLine(1_234, "a"),
                LyricsLine(1_900, "d"),
            ),
            result,
        )
    }

    @Test
    fun fractionLongerThanThreeDigitsIsTruncated() {
        // Perilaku nyata: fraksi dipotong ke 3 digit pertama (take(3)),
        // bukan dibulatkan — [00:01.5009] = 1500 ms, bukan 1501 ms.
        assertEquals(listOf(LyricsLine(1_500, "lirik")), parseLrc("[00:01.5009]lirik"))
        assertEquals(listOf(LyricsLine(1_234, "lirik")), parseLrc("[00:01.2349]lirik"))
    }

    @Test
    fun tagWithoutFractionMeansZeroMilliseconds() {
        assertEquals(listOf(LyricsLine(1_000, "lirik")), parseLrc("[00:01]lirik"))
    }

    @Test
    fun colonAsFractionSeparator() {
        // Perilaku nyata: regex menerima `[.:]` sebagai pemisah fraksi,
        // jadi [00:01:50] dibaca sebagai 1 detik + 50 centidetik.
        assertEquals(listOf(LyricsLine(1_500, "lirik")), parseLrc("[00:01:50]lirik"))
    }

    // --- 3. Metadata / tanpa tag / kosong dilewati ---------------------------

    @Test
    fun metadataLinesAreSkipped() {
        val result = parseLrc(
            "[ti:Judul Lagu]\n" +
                "[ar:Nama Artis]\n" +
                "[al:Nama Album]\n" +
                "[by:si pembuat]\n" +
                "[length:03:30]\n" +
                "[00:01.00]lirik asli",
        )

        assertEquals(listOf(LyricsLine(1_000, "lirik asli")), result)
    }

    @Test
    fun offsetTagDoesNotShiftTimes() {
        // PERILAKU NYATA (bukan asumsi): tag [offset:...] TIDAK didukung.
        // Baris offset dilewati begitu saja dan waktu baris lirik TIDAK
        // digeser — lirik di bawah tetap 1000 ms, bukan 2000 ms (offset
        // +1000) atau 0 ms (offset -1000). Bila offset harus didukung,
        // parser perlu diubah dulu; tes ini harus ikut diubah.
        val positive = parseLrc("[offset:+1000]\n[00:01.00]lirik")
        assertEquals(listOf(LyricsLine(1_000, "lirik")), positive)

        val negative = parseLrc("[offset:-500]\n[00:01.00]lirik")
        assertEquals(listOf(LyricsLine(1_000, "lirik")), negative)
    }

    @Test
    fun linesWithoutTagAreSkipped() {
        val result = parseLrc(
            "baris pembuka tanpa tag\n" +
                "[00:01.00]baris pertama\n" +
                "baris tengah tanpa tag\n" +
                "[00:02.00]baris kedua",
        )

        assertEquals(
            listOf(
                LyricsLine(1_000, "baris pertama"),
                LyricsLine(2_000, "baris kedua"),
            ),
            result,
        )
    }

    @Test
    fun emptyAndWhitespaceOnlyLinesAreSkipped() {
        val result = parseLrc("\n   \n[00:01.00]lirik\n\n\t\n[00:02.00]lagi\n")

        assertEquals(
            listOf(
                LyricsLine(1_000, "lirik"),
                LyricsLine(2_000, "lagi"),
            ),
            result,
        )
    }

    @Test
    fun emptyInputReturnsEmptyList() {
        assertTrue(parseLrc("").isEmpty())
        assertTrue(parseLrc("\n\n").isEmpty())
        assertTrue(parseLrc("   \n  ").isEmpty())
    }

    @Test
    fun tagWithoutTextIsSkipped() {
        val result = parseLrc("[00:01.00]\n[00:02.00]   \n[00:03.00]ada teks")

        assertEquals(listOf(LyricsLine(3_000, "ada teks")), result)
    }

    @Test
    fun textBeforeTagCausesLineToBeSkipped() {
        // Tag harus menempel di awal baris (setelah trim); teks sebelum
        // tag membuat seluruh baris dilewati.
        assertTrue(parseLrc("intro [00:01.00]lirik").isEmpty())
    }

    @Test
    fun leadingWhitespaceBeforeTagStillParses() {
        // Baris di-trim dulu, jadi spasi di depan tag tidak menghalangi.
        assertEquals(
            listOf(LyricsLine(1_000, "lirik")),
            parseLrc("   [00:01.00]lirik"),
        )
    }

    // --- 4. Urutan -----------------------------------------------------------

    @Test
    fun unsortedInputIsSortedByTime() {
        val result = parseLrc(
            "[00:05.00]kelima\n" +
                "[00:01.00]pertama\n" +
                "[00:03.00]ketiga",
        )

        assertEquals(
            listOf(
                LyricsLine(1_000, "pertama"),
                LyricsLine(3_000, "ketiga"),
                LyricsLine(5_000, "kelima"),
            ),
            result,
        )
    }

    @Test
    fun equalTimestampsKeepFileOrder() {
        val result = parseLrc("[00:01.00]satu\n[00:01.00]dua")

        assertEquals(
            listOf(
                LyricsLine(1_000, "satu"),
                LyricsLine(1_000, "dua"),
            ),
            result,
        )
    }

    // --- Perilaku tepi lain (didokumentasikan dari implementasi) ------------

    @Test
    fun secondsSixtyOrMoreAreSkipped() {
        assertTrue(parseLrc("[00:60.00]lirik").isEmpty())
        assertTrue(parseLrc("[99:99]lirik").isEmpty())
        assertTrue(parseLrc("[00:61.50]lirik").isEmpty())
    }

    @Test
    fun invalidTagAfterValidTagBecomesLiteralText() {
        // MENGEJUTKAN — menyimpang dari klaim dok KDoc LyricsViewModel
        // ("detik >= 60 → baris dilewati"): klaim itu hanya benar bila tag
        // tak valid adalah tag PERTAMA di baris. Bila tag valid sudah
        // terbaca, pemindaian berhenti di tag tak valid dan sisa baris
        // (termasuk tag tak valid itu) menjadi teks lirik.
        val result = parseLrc("[00:01.00][00:61.00]lirik")

        assertEquals(listOf(LyricsLine(1_000, "[00:61.00]lirik")), result)
    }

    @Test
    fun minutesAreNotCappedAt59() {
        // Perilaku nyata: menit berupa angka bebas, tidak dibatasi < 60.
        assertEquals(
            listOf(LyricsLine(3_660_000, "lirik")),
            parseLrc("[61:00.00]lirik"),
        )
    }

    @Test
    fun hourFormatLineIsSkipped() {
        // Perilaku nyata: format jam [hh:mm:ss.xx] tidak dipahami regex
        // (butuh tepat satu ':' pemisah menit-detik) → baris dilewati.
        assertTrue(parseLrc("[01:00:00.00]lirik").isEmpty())
    }

    @Test
    fun lyricTextIsTrimmed() {
        assertEquals(
            listOf(LyricsLine(1_000, "lirik dengan spasi")),
            parseLrc("[00:01.00]   lirik dengan spasi   "),
        )
    }

    @Test
    fun windowsLineEndingsAreHandled() {
        val result = parseLrc("[00:01.00]satu\r\n[00:02.00]dua\r\n")

        assertEquals(
            listOf(
                LyricsLine(1_000, "satu"),
                LyricsLine(2_000, "dua"),
            ),
            result,
        )
    }
}
