# Review Tes Kotlin — Parser LRC (ParseLrcTest & LrcParserTest)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal review:** 2026-12-21 WIB
- **Reviewer:** worker T5 (Review tes Kotlin — LRC parser tests)
- **Ruang lingkup (baca-saja, tanpa mengubah kode):**
  - `app/src/test/java/com/musictoday/data/ParseLrcTest.kt` (25 `@Test`)
  - `app/src/test/java/com/musictoday/data/LrcParserTest.kt` (21 `@Test`)
  - Implementasi kanonis: `parseLrc` di `app/src/main/java/com/musictoday/data/MusicRepository.kt:69-97`
  - Pemakaian: delegasi `parseLrc` di `app/src/main/java/com/musictoday/ui/player/LyricsViewModel.kt:64`,
    `resolveLyrics` / `parsePlainLyrics` di `MusicRepository.kt:44-61`,
    serta tes terkait `LyricsViewModelTest.kt` (4 tes `parseLrc`) dan `PlainLyricsFallbackTest.kt`
    (batas cakupan `resolveLyrics`).
- **Status eksekusi: 0 tes dijalankan.** Gradle BLOKIR TOTAL dan tidak dijalankan dalam bentuk apa pun
  (sesuai tugas). Semua penilaian di bawah ini adalah hasil penalaran dari membaca kode dan
  menelusuri tiap assertion terhadap implementasi — **JANGAN klaim tes lolos** sebelum
  `./gradlew :app:testDebugUnitTest` (atau task setara) benar-benar dijalankan dan hijau.

## Ringkasan eksekutif

| Kategori | Jumlah | Isi |
|---|---|---|
| (a) Tes hampir pasti gagal bila dijalankan | **0** | Tidak ditemukan. Semua 46 assertion di kedua file tertelusur benar terhadap implementasi (lihat tabel verifikasi §5). |
| (b) Meragukan | **2** | B1 — klaim "format jam tidak dipahami" terlalu luas: `[01:02:03]` justru ter-parse sebagai `mm:ss:ff`. B2 — angka raksasa membuat `parseLrc` melempar `NumberFormatException` (tidak ada tes yang mengunci perilaku ini). |
| (c) Hanya catatan | **8** | C1 KDoc usang di `LyricsViewModel.kt:48`; C2 klaim "satu-satunya tumpang tindih adalah offset" di header `LrcParserTest` salah; C3 sitasi baris `MusicRepository.kt:39-67` salah; C4–C8 duplikasi, celah cakupan, dan kekuatan tes. |

**Keputusan keseluruhan:** kedua file tes secara substansi **benar** — termasuk tes-tes "mengejutkan"
yang memang sengaja mengunci perilaku aneh implementasi (offset diabaikan, tag tak valid setelah tag
valid menjadi teks literal, BOM membuang baris pertama). Tidak ada assertion yang salah. Yang perlu
diperbaiki adalah dokumentasi yang menyimpang (KDoc + header file tes) dan celah cakupan pada
§4. Tidak ada temuan yang mengharuskan perubahan implementasi parser sekarang — B1/B2 adalah
keputusan produk (kunci perilaku saat ini dengan tes, atau ubah parser dulu lalu ubah tes).

## 1. Implementasi acuan (yang dipakai sebagai kebenaran)

`MusicRepository.kt:69-97` (satu-satunya parser kanonis; `LyricsViewModel.kt:64` hanya delegasi
satu baris, jadi tidak ada dua parser yang bisa divergen):

```kotlin
fun parseLrc(raw: String): List<LyricsLine> {                                  // :69
    val tagRegex = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?\]""")                  // :70
    val out = mutableListOf<LyricsLine>()
    for (rawLine in raw.lines()) {
        val line = rawLine.trim()                                               // :73
        var end = 0
        val times = mutableListOf<Long>()
        while (true) {
            val match = tagRegex.find(line, end) ?: break                       // :77
            if (match.range.first != end) break                                 // :78
            val (minutes, seconds, fraction) = match.destructured               // :79
            val sec = seconds.toInt()                                           // :80
            if (sec >= 60) break                                                // :81
            val fractionMs = when (fraction.length) {                           // :82
                0 -> 0
                1 -> fraction.toInt() * 100
                2 -> fraction.toInt() * 10
                else -> fraction.take(3).toInt()
            }
            times.add(minutes.toLong() * 60_000 + sec * 1_000 + fractionMs)    // :88
            end = match.range.last + 1                                          // :89
        }
        if (times.isEmpty()) continue                                            // :91
        val text = line.substring(end).trim()                                   // :92
        if (text.isEmpty()) continue                                            // :93
        for (timeMs in times) out.add(LyricsLine(timeMs, text))                 // :94
    }
    return out.sortedBy { it.timeMs }                                           // :96
}
```

Aturan yang diturunkan dari kode ini (dipakai sebagai oracle untuk semua assertion):

1. `:70` — Tag = `[` + digit + `:` + digit + (opsional pemisah `.` **atau** `:` + digit) + `]`.
   Menit dan detik tidak dibatasi jumlah digit maupun nilai maksimum (menit bebas; detik hanya
   dicek `< 60` di `:81`). Fraksi boleh 1 digit berapa pun panjangnya.
2. `:73` — Baris di-`trim()` dulu. `trim()` Kotlin hanya membuang karakter `<= ' '` (U+0020):
   BOM U+FEFF dan NBSP U+00A0 **tidak** dibuang.
3. `:77-:78` — Pemindaian tag hanya berlanjut bila tag berikutnya **menempel persis** di posisi
   `end`. Tag pertama yang tidak menempel (atau tidak cocok regex) menghentikan pemindaian;
   **bukan** dilewati untuk mencari tag berikutnya.
4. `:81` — Detik `>= 60` hanya menghentikan pemindaian **pada posisi itu**. Bila belum ada tag
   valid, `times` kosong → baris dilewati (`:91`). Bila sudah ada tag valid, baris tetap jadi
   entri dengan sisa baris (termasuk tag tak valid itu) sebagai teks (`:92`).
5. `:82-:87` — Fraksi: 0 digit → 0; 1 digit → `×100`; 2 digit → `×10`; 3+ digit → `take(3)`
   (dipotong, **bukan** dibulatkan). Grup fraksi yang absen menghasilkan string kosong.
6. `:91-:93` — Baris tanpa tag, atau tag tanpa teks (setelah trim), dilewati seluruhnya.
7. `:94` — Satu entri per tag; teks yang sama dipakai ulang untuk semua tag pada baris itu.
8. `:96` — Hasil diurutkan `sortedBy { timeMs }` (sort stabil di Kotlin: entri berwaktu sama
   mempertahankan urutan file).
9. Konsumen: `resolveLyrics` (`MusicRepository.kt:57-61`) — `synced` menang bila `parseLrc`
   menghasilkan ≥ 1 baris; bila kosong, fallback `parsePlainLyrics` (semua baris `timeMs = 0`,
   `:44-48`). `RustMusicRepository.lyrics` (`:222`) memakai `resolveLyrics`. Perilaku fallback
   ini sudah diuji di `PlainLyricsFallbackTest.kt` (15 `@Test`, termasuk
   `resolveLyrics_syncedHanyaMetadata_plainDipakaiSebagaiFallback` dan
   `resolveLyrics_syncedValid_menangAtasPlain`) — **bukan** celah kedua file ini.

## 2. Kategori (a) — Tes yang hampir pasti gagal: TIDAK ADA

Setiap assertion dari 46 tes ditelusuri baris demi baris terhadap aturan §1 (tabel lengkap di §5).
Tidak satu pun yang salah hitung atau bertentangan dengan implementasi. Tiga assertion yang paling
mudah dicurigai — dan semuanya ternyata **benar**:

- `invalidTagAfterValidTagBecomesLiteralText` (`ParseLrcTest.kt:261-271`):
  `"[00:01.00][00:61.00]lirik"` → `[LyricsLine(1_000, "[00:61.00]lirik")]`. Benar: tag pertama
  lolos (`:80-89`, `end = 10`), tag kedua cocok regex di posisi 10 tapi `sec = 61` → `break` di
  `:81` dengan `times = [1000]`; teks = `substring(10).trim()` = `"[00:61.00]lirik"` (`:92`).
- `bomBeforeFirstTagDropsFirstLine` (`LrcParserTest.kt:374-382`):
  `"\uFEFF[00:01.00]satu"` → baris pertama hilang, baris kedua lolos. Benar: `trim()` (`:73`)
  tidak membuang U+FEFF, jadi `find` di `:77` menemukan tag di indeks 1 ≠ `end = 0` → `break`
  di `:78`, `times` kosong → `continue` di `:91`.
- `hourFormatLineIsSkipped` (`ParseLrcTest.kt:282-287`): `"[01:00:00.00]lirik"` dilewati. Benar:
  regex `:70` tidak bisa cocok — setelah `01:00`, pemisah `:` + fraksi `00` lalu butuh `]` tapi
  menemukan `.`; tanpa grup fraksi butuh `]` tapi menemukan `:`; tidak ada `[` lain di baris itu.

Juga terverifikasi benar terhadap sampel API nyata: `realSampleFromLyricsJsonParses`
(`LrcParserTest.kt:87-108`) memakai tiga baris pertama `syncedLyrics` dari
`docs/api-samples/lyrics.json` ("Negoro Angin" — Denny Caknan) secara verbatim
(`[00:17.81]`, `[00:24.07]`, `[00:27.30]` → 17_810 / 24_070 / 27_300 ms), dan kedua tes
plain-text (`LrcParserTest.kt:334-358`) mengutip empat baris pertama `plainLyrics` dari file
yang sama secara verbatim. Komentar sampel di `LyricsViewModelTest.kt:81-92` (`sampleLrc` /
`sampleLines`, empat baris) konsisten dengan keduanya.

## 3. Kategori (b) — Meragukan

### B1. Klaim "format jam tidak dipahami" terlalu luas — `[01:02:03]` justru ter-parse

- **Tes terkait:** `hourFormatLineIsSkipped`, `ParseLrcTest.kt:282-287` (assertion-nya **benar**
  untuk input `"[01:00:00.00]lirik"`), dan komentar header `ParseLrcTest.kt:33-34`
  ("Format jam `[hh:mm:ss.xx]` TIDAK dipahami dan barisnya dilewati").
- **Produksi:** `MusicRepository.kt:70` — regex `\[(\d+):(\d+)(?:[.:](\d+))?\]` menerima `:` sebagai
  pemisah fraksi. Akibatnya waktu **tiga komponen tanpa fraksi desimal** cocok dengan pola
  `mm:ss:ff`:
  - `"[01:02:03]lirik"` → menit 1, detik 2, fraksi `"03"` (2 digit → `×10` = 30 ms) → **62_030 ms**,
    bukan dilewati.
  - `"[01:00:00]lirik"` → **60_000 ms** (dibaca sebagai 1 menit 0,00 detik, bukan 1 jam).
  - Hanya bentuk **empat komponen** `"[01:00:00.00]"` yang dilewati, karena `]` tidak ditemukan
    setelah fraksi (lihat §2).
- **Mengapa meragukan:** generalisasi di header/komentar ("format jam TIDAK dipahami") salah
  untuk separuh kasus. Seseorang yang membaca komentar itu lalu menulis
  `assertTrue(parseLrc("[01:02:03]lirik").isEmpty())` akan mendapat tes yang **gagal**.
  `colonAsFractionSeparator` (`ParseLrcTest.kt:121-126`, `"[00:01:50]"` → 1_500 ms) sebenarnya
  sudah mengunci separuh perilaku ini, tapi tidak ada tes yang mengunci bentuk tiga komponen
  `[hh:mm:ss]` — perilaku paling mungkin muncul dari file LRC nyata.
- **Tindakan yang disarankan:** putuskan salah satu, jangan biarkan implisit: (i) tambahkan tes
  yang mengunci perilaku saat ini (`"[01:02:03]"` → 62_030 ms, `"[01:00:00]"` → 60_000 ms) dan
  perbaiki komentar header menjadi "format jam empat komponen `[hh:mm:ss.xx]` dilewati, tetapi
  tiga komponen `[hh:mm:ss]` dibaca sebagai `[mm:ss:ff]`"; atau (ii) ubah regex agar menolak
  `:` sebagai pemisah fraksi bila itu bukan yang diinginkan, lalu sesuaikan
  `colonAsFractionSeparator`. Opsi (i) lebih murah dan tidak mengubah perilaku produksi.

### B2. Angka raksasa melempar `NumberFormatException` — perilaku crash tidak diuji

- **Tes terkait:** tidak ada. Tidak satu pun tes di kedua file menguji angka di luar rentang `Int`/`Long`.
- **Produksi:** `MusicRepository.kt:80` (`seconds.toInt()`) dieksekusi **sebelum** cek `sec >= 60`
  di `:81`, dan `MusicRepository.kt:88` (`minutes.toLong()`) dieksekusi setelahnya:
  - `"[00:9999999999]lirik"` (detik 10 digit, > `Int.MAX_VALUE`) → `toInt()` melempar
    `NumberFormatException` — cek `>= 60` tidak pernah tercapai.
  - `"[99999999999999999999:00]lirik"` (menit 20 digit, > `Long.MAX_VALUE`) → `toLong()` melempar.
  - Fraksi aman: 1–2 digit tidak bisa overflow, 3+ digit dipotong `take(3)` dulu (`:86`).
  - (Sekadar catatan: menit yang muat di `Long` tapi `× 60_000` melampaui `Long` akan melipat
    diam-diam menjadi negatif — contoh `"[153722867280912931:00]lirik"` — jauh di luar kasus nyata.)
- **Dampak bila terjadi:** exception keluar dari `parseLrc`, sehingga `resolveLyrics` (`:57-61`)
  tidak pernah mencapai fallback `plainLyrics`; di `RustMusicRepository.lyrics` (`:222`) exception
  merambat ke `LyricsViewModel.load()`, yang menangkapnya sebagai error muat
  ("Gagal memuat lirik. Coba lagi nanti.") — bukan crash aplikasi, tapi satu baris `syncedLyrics`
  yang rusak menggagalkan **seluruh** lirik lagu, padahal fallback plain tersedia.
  Data lrclib normal tidak mengandung angka sebesar ini, jadi risiko praktis rendah; tetapi
  `syncedLyrics` adalah string dari jaringan (tidak tepercaya sepenuhnya).
- **Tindakan yang disarankan:** tambahkan tes yang mengunci perilaku yang diinginkan — idealnya
  baris dilewati (bukan throw), misalnya
  `assertTrue(parseLrc("[00:9999999999]lirik").isEmpty())` — dan bila tes itu gagal (yang
  diperkirakan terjadi saat ini), perbaiki parser (mis. batasi digit dengan `take(...)` atau
  tangkap `NumberFormatException` per baris) lalu jalankan ulang. Sampai diputuskan, jangan
  menulis tes yang mengasumsikan baris dilewati, karena tes itu akan gagal dengan exception.

## 4. Kategori (c) — Hanya catatan

### C1. KDoc di `LyricsViewModel.kt:44-52` usang dan bertentangan dengan tes yang benar

- Baris 48: *"Detik harus < 60, kalau tidak baris dilewati (mis. `[99:99]`)."* Pernyataan ini
  hanya benar bila tag tak valid adalah tag **pertama** di baris. `ParseLrcTest.kt:261-271`
  (`invalidTagAfterValidTagBecomesLiteralText`) membuktikan sebaliknya untuk tag tak valid
  setelah tag valid — dan tes itu benar terhadap implementasi (`MusicRepository.kt:81,92`).
  KDoc harus berbunyi: "Detik ≥ 60 menghentikan pemindaian tag pada posisi itu; bila belum ada
  tag valid, baris dilewati; bila sudah ada, sisa baris menjadi teks lirik."
- Blok KDoc yang sama (baris ~40-58) masih mendeskripsikan parser seolah-olah implementasi
  kanonis lapisan UI, padahal kode di bawahnya (`LyricsViewModel.kt:64`) hanya delegasi satu
  baris ke `com.musictoday.data.parseLrc`. Dokumentasi ganda ini adalah sumber divergensi
  berikutnya (sudah terbukti divergen di butir detik ≥ 60). Perbaiki KDoc-nya; **tesnya sudah
  benar, jangan diubah**.

### C2. Klaim pembagian tugas di header `LrcParserTest` salah soal tumpang tindih

- Header `LrcParserTest.kt:24-35` menyatakan: *"Satu-satunya tumpang tindih yang disengaja adalah
  tema offset."* Faktanya tumpang tindih dengan `ParseLrcTest.kt` jauh lebih luas (lihat tabel
  C4). Klaim ini menyesatkan pembaca berikutnya — seolah-olah duplikasi lain tidak disengaja
  atau tidak diketahui. Perbaiki kalimatnya menjadi daftar tumpang tindih yang diakui, atau
  hapus klaim "satu-satunya".

### C3. Sitasi baris di header `LrcParserTest` salah

- Header `LrcParserTest.kt:13-14` mengutip parser kanonis di
  `MusicRepository.kt:39-67`. Rentang itu sebenarnya mencakup `parsePlainLyrics` (`:44`),
  `resolveLyrics` (`:57`), dan KDoc `parseLrc`; **badan fungsi `parseLrc` ada di `:69-97`**.
  Perbaiki sitasi menjadi `MusicRepository.kt:69-97`. (`ParseLrcTest.kt` tidak mencantumkan
  nomor baris, jadi tidak punya masalah ini.)

### C4. Duplikasi / ketidakcocokan antara kedua file tes (dan file ketiga)

Tidak ada duplikasi yang **bertentangan** — semua pasangan di bawah ini saling konsisten
(ekspektasi sama untuk perilaku sama). Duplikasi bersifat redundan, bukan salah; yang bermasalah
hanya klaim C2. Rincian:

| Perilaku | `ParseLrcTest.kt` | `LrcParserTest.kt` | Catatan |
|---|---|---|---|
| Input kosong / hanya whitespace | `emptyInputReturnsEmptyList` (:189) | `blankInputReturnsEmptyList` (:43) | Hampir identik; yang kedua menambah `"\r\n\r\n"` dan `"\t"` |
| Hanya metadata → kosong | `metadataLinesAreSkipped` (:130) | `metadataOnlyReturnsEmptyList` (:50) | Set metadata sama persis; yang kedua menambah `[offset:+1000]` dan tanpa baris lirik |
| Tag tanpa teks dilewati | `tagWithoutTextIsSkipped` (:196) | `tagOnlyLinesForInstrumentalBreaksAreDropped` (:66) | Perilaku sama, konteks berbeda (jeda instrumental); keduanya benar |
| Input tak berurut diurutkan | `unsortedInputIsSortedByTime` (:221) | `fullyReversedInputIsSorted` (:210) | Perilaku sama; yang kedua lebih kuat (terbalik penuh, 5 baris) |
| Timestamp sama, urutan file dipertahankan | `equalTimestampsKeepFileOrder` (:239) | `unsortedDuplicateTimestampsKeepFileOrder` (:231) | Perilaku sama; yang kedua lebih kuat (duplikat + tak berurut digabung) |
| Baris tanpa tag dilewati | `linesWithoutTagAreSkipped` (:158) | `untaggedContinuationLineIsDroppedNotInherited` (:260), `untaggedLineWithTimeLikeTextIsDropped` (:279), `sectionHeaderLinesAreDropped` (:297) | Tiga varian kedua lebih spesifik; tidak bertentangan |
| Offset diabaikan | `offsetTagDoesNotShiftTimes` (:144, `+1000`/`-500` di awal file) | `offsetTagMidFileIsIgnored` (:118), `negativeOffsetThatWouldShiftBeforeZeroIsIgnored` (:134, `-2000`), `unsignedOffsetValueIsIgnored` (:143, `500`) | Pembagian yang **disengaja dan terdokumentasi**; posisi/nilai tidak beririsan — ini satu-satunya pemisahan yang benar-benar bersih |
| Sampel nyata "Negoro Angin" | — (tidak ada) | `realSampleFromLyricsJsonParses` (:87, 3 baris) | — |
| Plain text → kosong | — (tidak ada) | `plainTextWithoutAnyTagReturnsEmptyList` (:318) + 2 varian (:334, :347) | Komentar di `:322-326` soal fallback `resolveLyrics` terverifikasi benar (lihat §1 butir 9) |

Di luar kedua file ini, `LyricsViewModelTest.kt` menguji **fungsi yang sama** lewat delegasi
`ui.player.parseLrc` (`LyricsViewModel.kt:64`) dalam 4 tes (`:114`, `:121`, `:143`, `:308`):
`parseLrcMenguraiWaktuDanTeksDenganBenar`, `parseLrcMengabaikanTagMetadataDanBarisRusak`
(`[99:99]` dilewati — konsisten dengan `secondsSixtyOrMoreAreSkipped`),
`parseLrcMenanganiDetikTanpaFraksiMilidetikTigaDigitDanMultiTag`, dan
`parseLrcStringKosongDanBarisTanpaTeksMengembalikanListKosong`. Keempatnya konsisten dengan
kedua file yang direview; tidak ada ketidakcocokan. Total tes `parseLrc` di repo: 25 + 21 + 4 = 50.

### C5. Celah cakupan penting (diurutkan berdasarkan nilai)

1. **Tag tak valid pertama lalu tag valid — asimetri yang belum diuji (penting).**
   `"[00:61.00][00:02.00]lirik"` → `break` di `MusicRepository.kt:81` saat tag pertama, `times`
   kosong → **seluruh baris dilewati, termasuk tag valid kedua** (`:91`). Ini kebalikan dari
   kasus yang sudah diuji (`ParseLrcTest.kt:261`, tag valid dulu lalu tak valid). Perilaku ini
   mengejutkan dan tidak dikunci tes mana pun.
2. **Tiga komponen `[hh:mm:ss]` (B1).** `"[01:02:03]"` → 62_030 ms, `"[01:00:00]"` → 60_000 ms.
   Belum ada tes; lihat §3 B1.
3. **Angka raksasa (B2).** Belum ada tes; lihat §3 B2.
4. **Tag duplikat identik pada satu baris.** `"[00:01.00][00:01.00]lirik"` → dua entri
   `LyricsLine(1_000, "lirik")` yang identik (`:94` menambah satu entri per tag tanpa
   deduplikasi). Belum diuji; relevan untuk `activeLineIndex` (duplikat terakhir yang menang).
5. **Multi-tag tak berurut dalam satu baris.** `"[00:05.00][00:01.00]lirik"` → dua entri yang
   kemudian diurutkan global (`:96`). Belum diuji (pengurutan hanya diuji antar-baris).
6. **Pemisah fraksi tanpa digit / pemisah lain.** `"[00:01.]lirik"` (regex `:70` butuh `\d+`
   setelah pemisah → tidak cocok → baris dilewati) dan `"[00:01,50]lirik"` (koma bukan pemisah
   → dilewati). Belum diuji.
7. **NBSP (U+00A0) sebelum tag.** Seperti BOM (C5-butir 8 di bawah, sudah diuji di
   `LrcParserTest.kt:374`), `trim()` (`:73`) tidak membuang U+00A0, jadi
   `"\u00A0[00:01.00]lirik"` kehilangan barisnya. Hanya BOM yang diuji; NBSP adalah sepupu
   dekatnya dan sama-sama mungkin dari file hasil copy-paste.
8. **Pemisah baris `\r` tunggal dan U+2028.** `windowsLineEndingsAreHandled`
   (`ParseLrcTest.kt:297`) menguji `\r\n`; `lines()` Kotlin juga membelah `\r` tunggal, tetapi
   **tidak** membelah U+2028 (line separator). Keduanya belum diuji.
9. **Format angka longgar.** `"[0:01.00]lirik"` (menit 1 digit, `\d+` di `:70` mengizinkan →
   1_000 ms) dan `"[00:007.00]lirik"` (detik `"007"` → 7 detik → 7_000 ms). Belum diuji.
10. **Multi-tag tanpa teks.** `"[00:01.00][00:02.00]"` (tanpa teks sama sekali) → kedua tag
    dibuang (`:92-93`). Hanya varian satu tag yang diuji (`ParseLrcTest.kt:196`,
    `LrcParserTest.kt:66`).
11. **Fraksi 4 digit yang akan membulat ke atas.** `"[00:01.9999]lirik"` → `take(3)` = 999 →
    1_999 ms, bukan 2_000 ms. Trunkasi sudah diuji (`.5009`, `.2349` di `ParseLrcTest.kt:108`),
    tetapi kasus `.9999` adalah yang paling membedakan potong vs. bulat.
12. **Interaksi quirk teks-literal dengan `resolveLyrics`.** Bila satu-satunya "baris" synced
    berasal dari quirk tag-tak-valid-setelah-tag-valid (`ParseLrcTest.kt:261`), `resolveLyrics`
    menganggap synced **menang** (≥ 1 baris) dan plain tidak dipakai. Perilaku ini mengikuti
    langsung dari `MusicRepository.kt:57-61` dan tidak diuji di file mana pun; prioritasnya
    rendah karena `PlainLyricsFallbackTest.kt` sudah mengunci precedence umumnya.

### C6. Kekuatan tes (yang sudah bagus — dipertahankan)

- Tes "mengejutkan" ditulis sebagai dokumentasi perilaku, bukan asumsi: offset diabaikan
  (3 posisi/nilai berbeda di kedua file), tag tak valid menjadi teks literal, BOM, format jam
  empat komponen, menit ≥ 60, `:` sebagai pemisah fraksi, trunkasi fraksi 4+ digit.
- Sampel nyata dari `docs/api-samples/lyrics.json` dipakai verbatim (synced + plain), bukan
  data karangan — dan terverifikasi cocok dengan file tersebut.
- Stabilitas `sortedBy` diuji secara eksplisit, termasuk kombinasi duplikat + tak berurut
  (`LrcParserTest.kt:231`); komentarnya soal `activeLineIndex` ("baris terakhir dengan waktu
  ≤ posisi yang menang") terverifikasi benar terhadap `LyricsViewModel.kt:89-97`.
- Non-Latin/emoji dipertahankan verbatim (`LrcParserTest.kt:152-187`); header section
  (`[Chorus]`, `[Verse 1]`) dan lanjutan baris tanpa tag dipastikan hilang, bukan diwarisi
  (`:260-315`).
- Kedua file secara konsisten menyatakan status BELUM TERVERIFIKASI dan melarang klaim lolos
  sebelum Gradle hijau — tidak ada klaim palsu di dalam file tes.

### C7. Catatan kecil lain

- `ParseLrcTest.kt:21-22` (header) menyatakan fraksi "1/2/3 digit" — benar, dengan catatan
  trunkasi 4+ digit didokumentasikan terpisah di `:30-31`. Tidak ada masalah.
- Komentar `LrcParserTest.kt:322-326` menyebut "`PlainLyricsFallbackTest`" dan perilaku
  `resolveLyrics` — terverifikasi akurat (file itu ada; `resolveLyrics` di
  `MusicRepository.kt:57-61` dan dipakai `RustMusicRepository.lyrics` di `:222`).
- `LrcParserTest.kt:236-238` mengutip `activeLineIndex` di `LyricsViewModel.kt` — lokasinya
  benar (`LyricsViewModel.kt:89-97`).

## 5. Tabel verifikasi lengkap (46 tes, penalaran terhadap `MusicRepository.kt:69-97`)

Legenda: ✓ = assertion tertelusur benar. Nomor baris tes = baris `fun` (kecuali dinyatakan lain).

### 5.1 `ParseLrcTest.kt` (25 tes)

| # | Tes (baris) | Putusan | Alasan singkat (impl) |
|---|---|---|---|
| 1 | `multiTagSingleLineProducesOneEntryPerTag` (:44) | ✓ | `:70,:88,:94` → 1_000 & 5_000, teks sama |
| 2 | `multiTagThreeTagsOnOneLine` (:57) | ✓ | Idem, 3 entri |
| 3 | `fractionOneDigitIsHundredsOfMilliseconds` (:73) | ✓ | `:84` → 1×100 = 1_500 |
| 4 | `fractionTwoDigitsAreCentiseconds` (:78) | ✓ | `:85` → 50×10 = 1_500 |
| 5 | `fractionThreeDigitsAreMilliseconds` (:83) | ✓ | `:86` take(3) = 500 → 1_500 |
| 6 | `fractionDigitsMapToDistinctMillisecondValues` (:88) | ✓ | `.234`→1_234, `.05`→1_050, `.005`→1_005, `.9`→1_900; `:96` mengurutkan c,b,a,d |
| 7 | `fractionLongerThanThreeDigitsIsTruncated` (:108) | ✓ | `:86` `.5009`→500, `.2349`→234 |
| 8 | `tagWithoutFractionMeansZeroMilliseconds` (:116) | ✓ | `:82-83` fraksi kosong → 0 |
| 9 | `colonAsFractionSeparator` (:121) | ✓ | `:70` `[.:]` → `:50` = 500 ms |
| 10 | `metadataLinesAreSkipped` (:130) | ✓ | `[ti:…]` dst. tidak cocok `:70` → `:91`; `[length:03:30]` juga tidak cocok |
| 11 | `offsetTagDoesNotShiftTimes` (:144) | ✓ | `[offset:…]` tidak cocok `:70`; waktu lain tidak digeser |
| 12 | `linesWithoutTagAreSkipped` (:158) | ✓ | `:77` null → `:91` |
| 13 | `emptyAndWhitespaceOnlyLinesAreSkipped` (:176) | ✓ | `:73` trim + `:91` |
| 14 | `emptyInputReturnsEmptyList` (:189) | ✓ | `"".lines()` = `[""]` → `:91` |
| 15 | `tagWithoutTextIsSkipped` (:196) | ✓ | `:92-93` teks kosong setelah trim |
| 16 | `textBeforeTagCausesLineToBeSkipped` (:203) | ✓ | `:78` match di indeks 6 ≠ 0 → `:91` |
| 17 | `leadingWhitespaceBeforeTagStillParses` (:210) | ✓ | `:73` trim dulu |
| 18 | `unsortedInputIsSortedByTime` (:221) | ✓ | `:96` |
| 19 | `equalTimestampsKeepFileOrder` (:239) | ✓ | `:96` sort stabil |
| 20 | `secondsSixtyOrMoreAreSkipped` (:254) | ✓ | `:81` `60`/`99`/`61` → `:91` |
| 21 | `invalidTagAfterValidTagBecomesLiteralText` (:261) | ✓ | `:81` break dengan `times=[1000]`; `:92` teks `"[00:61.00]lirik"` |
| 22 | `minutesAreNotCappedAt59` (:273) | ✓ | `:88` 61×60_000 = 3_660_000 |
| 23 | `hourFormatLineIsSkipped` (:282) | ✓ | `:70` tidak cocok untuk 4 komponen (lihat §2); tetapi lihat B1 untuk 3 komponen |
| 24 | `lyricTextIsTrimmed` (:289) | ✓ | `:92` trim |
| 25 | `windowsLineEndingsAreHandled` (:297) | ✓ | `lines()` membelah `\r\n` |

### 5.2 `LrcParserTest.kt` (21 tes)

| # | Tes (baris) | Putusan | Alasan singkat (impl) |
|---|---|---|---|
| 1 | `blankInputReturnsEmptyList` (:43) | ✓ | `:73,:91`; `"\r\n\r\n".lines()` → baris kosong |
| 2 | `metadataOnlyReturnsEmptyList` (:50) | ✓ | Semua tag metadata/offset tidak cocok `:70` |
| 3 | `tagOnlyLinesForInstrumentalBreaksAreDropped` (:66) | ✓ | `:92-93` |
| 4 | `realSampleFromLyricsJsonParses` (:87) | ✓ | Verbatim dari `docs/api-samples/lyrics.json`; 17_810/24_070/27_300; spasi setelah tag di-trim `:92` |
| 5 | `offsetTagMidFileIsIgnored` (:118) | ✓ | Offset di tengah file juga dilewati `:91` |
| 6 | `negativeOffsetThatWouldShiftBeforeZeroIsIgnored` (:134) | ✓ | `-2000` diabaikan; tetap 1_000, bukan 0/negatif |
| 7 | `unsignedOffsetValueIsIgnored` (:143) | ✓ | `[offset:500]` tidak cocok `:70` |
| 8 | `nonLatinScriptsArePreservedVerbatim` (:152) | ✓ | `:92` hanya trim; isi tidak disentuh |
| 9 | `emojiAndAccentedLatinTextArePreserved` (:174) | ✓ | Idem; `🌧️` berakhiran U+FE0F, bukan whitespace |
| 10 | `bracketedNonTagTextIsKeptAsLyricText` (:189) | ✓ | `[bagian]` tidak cocok `:70`; jadi teks `:92` |
| 11 | `inlineTimestampMidLineBecomesLiteralText` (:197) | ✓ | `:78` tag kedua di indeks 15 ≠ `end` 10 → berhenti; satu entri |
| 12 | `fullyReversedInputIsSorted` (:210) | ✓ | `:96` |
| 13 | `unsortedDuplicateTimestampsKeepFileOrder` (:231) | ✓ | `:96` sort stabil; komentar `activeLineIndex` benar |
| 14 | `untaggedContinuationLineIsDroppedNotInherited` (:260) | ✓ | `:91`; tidak ada pewarisan timestamp |
| 15 | `untaggedLineWithTimeLikeTextIsDropped` (:279) | ✓ | Tanpa `[…]` → tidak cocok `:70` |
| 16 | `sectionHeaderLinesAreDropped` (:297) | ✓ | `[Chorus]`/`[Bridge]` tidak cocok `:70` |
| 17 | `plainTextWithoutAnyTagReturnsEmptyList` (:318) | ✓ | `parseLrc` saja → kosong; komentar fallback `resolveLyrics` akurat (lihat §1.9) |
| 18 | `plainTextFromLyricsJsonSampleReturnsEmptyList` (:334) | ✓ | Verbatim 4 baris pertama `plainLyrics` dari `lyrics.json` |
| 19 | `plainTextWithSectionHeadersReturnsEmptyList` (:347) | ✓ | Header bukan tag waktu |
| 20 | `zeroTimestampLineParsesAsStart` (:360) | ✓ | `[00:00.00]` → 0, tanpa perlakuan khusus |
| 21 | `bomBeforeFirstTagDropsFirstLine` (:374) | ✓ | `:73` trim tidak membuang U+FEFF → `:78` break → `:91` |

## 6. Rekomendasi (berurutan)

1. **Tambahkan tes pengunci untuk C5 butir 1** (`"[00:61.00][00:02.00]lirik"` dilewati utuh) —
   asimetri paling mengejutkan yang belum dikunci.
2. **Putuskan B1 lalu kunci dengan tes** — opsi termurah: tambahkan tes `"[01:02:03]"` → 62_030 ms
   dan `"[01:00:00]"` → 60_000 ms, dan perbaiki komentar header `ParseLrcTest.kt:33-34`.
3. **Putuskan B2 lalu kunci dengan tes** — idealnya baris dengan angka di luar `Int`/`Long`
   dilewati, bukan melempar; bila parser diubah, tes baru membuktikannya.
4. **Perbaiki dokumentasi (tanpa mengubah tes/produksi):** KDoc `LyricsViewModel.kt:48` (C1),
   klaim tumpang tindih `LrcParserTest.kt:24-35` (C2), sitasi `LrcParserTest.kt:13-14` (C3).
5. **Tambahkan tes celah C5 butir 4–11** (duplikat tag identik, multi-tag tak berurut, `[00:01.]`,
   NBSP, `\r` tunggal, `[0:01.00]`, multi-tag tanpa teks, `[00:01.9999]`) — semuanya murah,
   masing-masing satu assertion.
6. **Jangan gabungkan kedua file** hanya demi menghilangkan duplikasi C4: pemisahan
   dasar-vs-edge-case sudah jelas dan duplikasi yang ada tidak bertentangan; cukup perbaiki
   klaim C2. Bila digabung nanti, tabel C4 adalah peta duplikasinya.
7. **Setelah semua di atas, jalankan** `./gradlew :app:testDebugUnitTest` (butuh approval Gradle
   dari Malik — di luar wewenang review ini) dan laporkan hasil riil; review ini bukan pengganti
   eksekusi.

## 7. Batasan review

- Baca-saja; tidak ada file kode/tes yang diubah, tidak ada commit, tidak ada Gradle yang
  dijalankan, tidak ada secret/password/keystore yang ditulis.
- Penilaian semata-mata penalaran dari membaca implementasi; ada kemungkinan kecil perilaku
  runtime (mis. detail `trim()`/`lines()` Kotlin di JVM vs. ekspektasi) menyimpang dari yang
  ditelusuri di sini — itulah yang harus dibuktikan oleh eksekusi Gradle nanti.
- `~/workspace/ai-animation-factory` tidak disentuh.
