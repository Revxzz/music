package com.musictoday.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tes edge case lirik untuk parser LRC kanonis lapisan data ([parseLrc],
 * `app/src/main/java/com/musictoday/data/MusicRepository.kt:39-67`).
 *
 * STATUS: BELUM TERVERIFIKASI — Gradle tidak bisa dijalankan di VM ini
 * (blocker approval, timeout 3x). Tes ini ditulis saja, belum pernah
 * dieksekusi. JANGAN klaim lolos sebelum `./gradlew :app:testDebugUnitTest`
 * (atau task tes setara) benar-benar dijalankan dan hijau.
 *
 * Semua ekspektasi di bawah ini diturunkan dari MEMBACA implementasi
 * (regex tag, pemindaian tag dari awal baris, `sortedBy { timeMs }`),
 * bukan dari menjalankan kode. Bila sebuah tes gagal saat dijalankan,
 * itu berarti implementasi berperilaku lain dari yang dibaca di sini —
 * perbaiki tes atau parsernya, jangan diam-diam mengubah ekspektasi.
 *
 * Pembagian tugas dengan `ParseLrcTest.kt` (agen QA Kotlin #12, file
 * BERBEDA — jangan digabung):
 * - `ParseLrcTest.kt` = parser dasar: multi-tag, fraksi 1/2/3 digit,
 *   metadata, baris tanpa tag, urutan, detik >= 60, format jam,
 *   `[offset:+1000]` / `[offset:-500]` di AWAL file.
 * - File ini = EDGE CASE lirik: kosong/hanya-metadata, offset di
 *   posisi lain dan nilai lain, multi-bahasa/non-Latin, timestamp
 *   tidak berurut (termasuk duplikat), baris tanpa timestamp DI TENGAH
 *   file (lanjutan baris, header section), dan LRC non-sinkron
 *   (plain text tanpa tag sama sekali).
 * Satu-satunya tumpang tindih yang disengaja adalah tema offset —
 * di sini offset diuji di posisi/nilai yang TIDAK diuji di sana.
 *
 * Tes murni JUnit4, tanpa Robolectric: [parseLrc] fungsi top-level
 * murni (hanya `Regex` + `String.lines()`), tanpa dependensi Android.
 */
class LrcParserTest {

    // --- (a) Lirik kosong / hanya metadata ---------------------------------

    @Test
    fun blankInputReturnsEmptyList() {
        assertTrue(parseLrc("").isEmpty())
        assertTrue(parseLrc("   \n\t\n").isEmpty())
        assertTrue(parseLrc("\r\n\r\n").isEmpty())
    }

    @Test
    fun metadataOnlyReturnsEmptyList() {
        // File yang hanya berisi tag metadata (tanpa satu pun baris lirik
        // bertimestamp) menghasilkan list kosong — dan di UI berarti
        // "lirik tidak tersedia", bukan error.
        val result = parseLrc(
            "[ti:Judul Lagu]\n" +
                "[ar:Nama Artis]\n" +
                "[al:Nama Album]\n" +
                "[by:si pembuat]\n" +
                "[length:03:12]\n" +
                "[offset:+1000]\n",
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun tagOnlyLinesForInstrumentalBreaksAreDropped() {
        // Tag tanpa teks dilewati — termasuk jeda instrumental yang di
        // file LRC kadang ditulis sebagai tag kosong. Konsekuensinya:
        // selama jeda, baris aktif tetap baris sebelumnya (tidak ada
        // baris "kosong" yang ditandai).
        val result = parseLrc(
            "[00:01.00]intro\n" +
                "[00:10.00]\n" +
                "[00:20.00]   \n" +
                "[00:30.00]outro",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "intro"),
                LyricsLine(30_000, "outro"),
            ),
            result,
        )
    }

    @Test
    fun realSampleFromLyricsJsonParses() {
        // Tiga baris pertama syncedLyrics dari
        // docs/api-samples/lyrics.json ("Negoro Angin" — Denny Caknan).
        // [00:17.81] = 17 detik + 81 centidetik = 17_810 ms.
        val result = parseLrc(
            "[00:17.81] Tak tempuh sewelas sewu kilometer\n" +
                "[00:24.07] Nyusul awakmu\n" +
                "[00:27.30] Sing nate janji mulih ning aku",
        )
        assertEquals(
            listOf(
                LyricsLine(17_810, "Tak tempuh sewelas sewu kilometer"),
                LyricsLine(24_070, "Nyusul awakmu"),
                LyricsLine(27_300, "Sing nate janji mulih ning aku"),
            ),
            result,
        )
    }

    // --- (b) Tag offset [offset:...] — TIDAK didukung -----------------------
    //
    // Perilaku nyata (bukan asumsi): parser tidak mengenal tag offset.
    // Baris `[offset:...]` dilewati begitu saja dan waktu baris lirik
    // TIDAK digeser. `ParseLrcTest.offsetTagDoesNotShiftTimes` sudah
    // membuktikan ini untuk offset di awal file (+1000 / -500); tes di
    // sini membuktikan perilaku yang sama untuk posisi dan nilai lain.
    // Bila offset harus didukung (file lrclib kadang membawanya),
    // parser perlu diubah dulu dan SEMUA tes offset di kedua file ini
    // harus ikut diubah.

    @Test
    fun offsetTagMidFileIsIgnored() {
        val result = parseLrc(
            "[00:01.00]satu\n" +
                "[offset:+1000]\n" +
                "[00:02.00]dua",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "satu"),
                LyricsLine(2_000, "dua"),
            ),
            result,
        )
    }

    @Test
    fun negativeOffsetThatWouldShiftBeforeZeroIsIgnored() {
        // Bila offset diterapkan, 1000 ms - 2000 ms = -1000 ms (waktu
        // negatif, perlu dijepit ke 0). Nyatanya offset diabaikan total:
        // baris tetap 1000 ms, bukan 0 ms dan bukan negatif.
        val result = parseLrc("[offset:-2000]\n[00:01.00]lirik")
        assertEquals(listOf(LyricsLine(1_000, "lirik")), result)
    }

    @Test
    fun unsignedOffsetValueIsIgnored() {
        // Varian tanpa tanda + juga diabaikan, bukan cuma "+1000"/"-500".
        val result = parseLrc("[offset:500]\n[00:01.00]lirik")
        assertEquals(listOf(LyricsLine(1_000, "lirik")), result)
    }

    // --- (c) Multi-bahasa / karakter non-Latin ------------------------------

    @Test
    fun nonLatinScriptsArePreservedVerbatim() {
        // Parser tidak menyentuh isi teks selain trim — aksara Jepang,
        // Korea, Arab (RTL), dan Tionghoa harus lolos utuh beserta
        // timestamp-nya.
        val result = parseLrc(
            "[00:01.00]日本語の歌詞\n" +
                "[00:02.00]한국어 가사\n" +
                "[00:03.00]كلمات عربية\n" +
                "[00:04.00]中文歌词",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "日本語の歌詞"),
                LyricsLine(2_000, "한국어 가사"),
                LyricsLine(3_000, "كلمات عربية"),
                LyricsLine(4_000, "中文歌词"),
            ),
            result,
        )
    }

    @Test
    fun emojiAndAccentedLatinTextArePreserved() {
        val result = parseLrc(
            "[00:01.00]Halo 🎵 dunia 🌧️\n" +
                "[00:02.00]Café — naïve façade",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "Halo 🎵 dunia 🌧️"),
                LyricsLine(2_000, "Café — naïve façade"),
            ),
            result,
        )
    }

    @Test
    fun bracketedNonTagTextIsKeptAsLyricText() {
        // "[bagian]" bukan tag waktu (tidak cocok dengan regex
        // `\[(\d+):(\d+)...\]`) sehingga tetap menjadi bagian teks.
        val result = parseLrc("[00:01.00]teks [bagian] lagi")
        assertEquals(listOf(LyricsLine(1_000, "teks [bagian] lagi")), result)
    }

    @Test
    fun inlineTimestampMidLineBecomesLiteralText() {
        // MENGEJUTKAN: tag waktu yang tidak menempel di awal baris TIDAK
        // diurai — pemindaian berhenti di tag pertama yang tidak
        // bersebelahan dengan tag sebelumnya, dan sisa baris (termasuk
        // tag itu) menjadi teks lirik. Jadi baris di bawah menghasilkan
        // SATU baris, bukan dua.
        val result = parseLrc("[00:01.00]satu [00:02.00]dua")
        assertEquals(listOf(LyricsLine(1_000, "satu [00:02.00]dua")), result)
    }

    // --- (d) Timestamp tidak berurut ----------------------------------------

    @Test
    fun fullyReversedInputIsSorted() {
        val result = parseLrc(
            "[00:05.00]lima\n" +
                "[00:04.00]empat\n" +
                "[00:03.00]tiga\n" +
                "[00:02.00]dua\n" +
                "[00:01.00]satu",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "satu"),
                LyricsLine(2_000, "dua"),
                LyricsLine(3_000, "tiga"),
                LyricsLine(4_000, "empat"),
                LyricsLine(5_000, "lima"),
            ),
            result,
        )
    }

    @Test
    fun unsortedDuplicateTimestampsKeepFileOrder() {
        // sortedBy bersifat stabil: baris dengan waktu sama tetap dalam
        // urutan file, walau inputnya sendiri tidak berurut. (Untuk
        // highlight, baris terakhir dengan waktu <= posisi yang menang —
        // lihat activeLineIndex di LyricsViewModel.kt.)
        val result = parseLrc(
            "[00:05.00]lima\n" +
                "[00:01.00]satu\n" +
                "[00:05.00]lima lagi\n" +
                "[00:01.00]satu lagi",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "satu"),
                LyricsLine(1_000, "satu lagi"),
                LyricsLine(5_000, "lima"),
                LyricsLine(5_000, "lima lagi"),
            ),
            result,
        )
    }

    // --- (e) Baris lirik tanpa timestamp di TENGAH file ----------------------
    //
    // Perilaku nyata: baris tanpa tag dilewati (`times.isEmpty()` →
    // continue). Baris itu TIDAK mewarisi timestamp baris sebelumnya —
    // isinya hilang diam-diam dari hasil parse.

    @Test
    fun untaggedContinuationLineIsDroppedNotInherited() {
        // Kasus nyata: satu kalimat lirik terpotong menjadi dua baris
        // di file, hanya baris pertama yang bertag. Lanjutannya hilang —
        // pengguna hanya melihat "baris satu" tanpa kelanjutannya.
        val result = parseLrc(
            "[00:01.00]baris satu\n" +
                "lanjutan baris satu\n" +
                "[00:05.00]baris dua",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "baris satu"),
                LyricsLine(5_000, "baris dua"),
            ),
            result,
        )
    }

    @Test
    fun untaggedLineWithTimeLikeTextIsDropped() {
        // Teks "jam 00:02 mulai" mengandung angka mirip waktu, tapi
        // tanpa kurung siku + format tag → tetap dilewati.
        val result = parseLrc(
            "[00:01.00]satu\n" +
                "jam 00:02 mulai\n" +
                "[00:03.00]tiga",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "satu"),
                LyricsLine(3_000, "tiga"),
            ),
            result,
        )
    }

    @Test
    fun sectionHeaderLinesAreDropped() {
        // File LRC sering memakai header section seperti [Chorus] atau
        // [Verse 1] — semuanya dilewati karena bukan tag waktu.
        val result = parseLrc(
            "[00:01.00]satu\n" +
                "[Chorus]\n" +
                "[00:05.00]dua\n" +
                "[Bridge]",
        )
        assertEquals(
            listOf(
                LyricsLine(1_000, "satu"),
                LyricsLine(5_000, "dua"),
            ),
            result,
        )
    }

    // --- (f) LRC bukan sinkron: plain text tanpa tag sama sekali ------------

    @Test
    fun plainTextWithoutAnyTagReturnsEmptyList() {
        // Seluruh isi plain text → list kosong dari parseLrc SAJA.
        // CATATAN (N4, diperbaiki): `parseLrc` tetap mengembalikan
        // kosong untuk plain text, TAPI `RustMusicRepository.lyrics`
        // kini memakai [resolveLyrics] — bila hasil parse synced
        // kosong, `plainLyrics` dipakai sebagai fallback tidak sinkron
        // (lihat `PlainLyricsFallbackTest`). Jadi lagu yang hanya punya
        // lirik plain TIDAK lagi tampil "lirik tidak tersedia" di UI.
        // Tes ini tetap mengunci perilaku parseLrc-nya, bukan repository.
        val plain = "Tak tempuh sewelas sewu kilometer\n" +
            "Nyusul awakmu\n" +
            "Sing nate janji mulih ning aku"
        assertTrue(parseLrc(plain).isEmpty())
    }

    @Test
    fun plainTextFromLyricsJsonSampleReturnsEmptyList() {
        // Kutipan langsung field plainLyrics dari
        // docs/api-samples/lyrics.json — membuktikan bahwa field plain
        // dari sampel API nyata pun menghasilkan list kosong bila
        // diumpankan ke parseLrc.
        val plain = "Tak tempuh sewelas sewu kilometer\n" +
            "Nyusul awakmu\n" +
            "Sing nate janji mulih ning aku\n" +
            "Sak wise rampungke urusanmu"
        assertTrue(parseLrc(plain).isEmpty())
    }

    @Test
    fun plainTextWithSectionHeadersReturnsEmptyList() {
        // Plain text yang memakai header section ala LRC ([Intro],
        // [Verse 1]) tetap kosong — header itu bukan tag waktu.
        val plain = "[Intro]\n" +
            "[Verse 1]\n" +
            "Lirik baris pertama\n" +
            "Lirik baris kedua"
        assertTrue(parseLrc(plain).isEmpty())
    }

    // --- Perilaku tepi lain (didokumentasikan dari implementasi) ------------

    @Test
    fun zeroTimestampLineParsesAsStart() {
        // [00:00.00] valid (0 ms) — baris pembuka yang aktif sejak
        // posisi 0. Tidak ada perlakuan khusus untuk waktu nol.
        val result = parseLrc("[00:00.00]intro\n[00:01.00]satu")
        assertEquals(
            listOf(
                LyricsLine(0, "intro"),
                LyricsLine(1_000, "satu"),
            ),
            result,
        )
    }

    @Test
    fun bomBeforeFirstTagDropsFirstLine() {
        // MENGEJUTKAN: file LRC diawali BOM UTF-8 (U+FEFF) kehilangan
        // baris pertamanya. `trim()` tidak menghapus BOM (bukan
        // whitespace menurut definisi trim), sehingga tag pertama tidak
        // berada di posisi 0, pemindaian berhenti, dan baris dilewati.
        // Baris kedua (tanpa BOM) tetap ter-parse.
        val result = parseLrc("\uFEFF[00:01.00]satu\n[00:02.00]dua")
        assertEquals(listOf(LyricsLine(2_000, "dua")), result)
    }
}
