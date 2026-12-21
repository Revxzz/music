# Review Lirik End-to-End — LRC, ViewModel, Screen

- **Tanggal:** 2026-12-20 ~23:05 WIB
- **Reviewer:** agen LYRICS SPECIALIST (#21) — read-only terhadap
  implementasi. Tidak ada file implementasi yang diedit; semua perbaikan
  di bawah ini adalah PROPOSAL untuk lapisan data / Rust / UI.
- **Cakupan:** `core/src/api.rs` + `core/src/models.rs` (endpoint +
  parsing Rust) → `app/src/main/java/com/musictoday/data/MusicRepository.kt`
  (parseLrc kanonis + `RustMusicRepository.lyrics`) →
  `app/src/main/java/com/musictoday/ui/player/LyricsViewModel.kt` →
  `app/src/main/java/com/musictoday/ui/player/LyricsScreen.kt` →
  `app/src/main/java/com/musictoday/ui/navigation/NavGraph.kt` (wiring).
- **Acuan sampel:** `docs/api-samples/lyrics.json` ("Negoro Angin" —
  Denny Caknan, `syncedLyrics` + `plainLyrics` keduanya ada),
  `docs/api-samples/edge_lyrics_id_only.json` (400, artist hilang),
  `docs/analysis/WIRING-REVIEW.md` §4.3 (posisi playback).
- **Status verifikasi keseluruhan: BELUM TERVERIFIKASI.** Review ini
  adalah pembacaan kode statis saja. Gradle tidak bisa dijalankan di VM
  ini (blocker approval, timeout 3x), endpoint lirik tidak dipanggil
  live oleh agen ini, dan tes baru (`LrcParserTest.kt`, 21 tes) belum
  pernah dieksekusi. Jangan klaim temuan "terbukti" atau "lolos" sebelum
  `./gradlew :app:testDebugUnitTest` hijau dan alur lirik dicoba di
  aplikasi. Catatan: file di repo ini sedang diubah paralel oleh agen
  lain (revisi putaran 2, wiring #9) — nomor baris di bawah adalah
  keadaan file pada saat review ini ditulis (2026-12-20 ~23:05 WIB).

## Ringkasan

| # | Temuan | Severity | Bukti utama |
|---|---|---|---|
| L1 | `plainLyrics` diabaikan — lagu yang hanya punya lirik plain tampil "lirik tidak tersedia" | **High** | `MusicRepository.kt:162-165` |
| L2 | Highlight tidak pernah bergerak — `positionMs` selalu 0, tidak ada sumber posisi playback | **High** | `NavGraph.kt` (rute LYRICS), `LyricsScreen.kt:31-40`; sudah didokumentasikan `WIRING-REVIEW.md` §4.3 |
| L3 | Tidak ada auto-scroll ke baris aktif | Medium | `LyricsScreen.kt:61-62` |
| L4 | Error generik, penyebab hilang, tanpa tombol retry | Medium | `LyricsViewModel.kt:121-133`, `LyricsScreen.kt:50-54` |
| L5 | Tag `[offset:...]` tidak diterapkan — sinkronisasi meleset sebesar offset | Medium | `MusicRepository.kt:39-67` |
| L6 | Lirik tidak di-cache dan tanpa fallback lokal — tiap buka = network | Medium | `core/src/api.rs:273-279` |
| L7 | Artist/title kosong tidak divalidasi lokal — 400 API jadi error generik | Medium | `NavGraph.kt` (default `""`), `LyricsViewModel.kt:102-108` |
| L8 | Baris tanpa timestamp hilang diam-diam (lanjutan baris, header section, plain text) | Low | `MusicRepository.kt:62` |
| L9 | Perilaku parser mengejutkan lain (tag tak valid jadi teks literal, format jam dilewati, BOM menghapus baris pertama) | Low | `MusicRepository.kt:39-67` |
| L10 | Sisa kecil: sort ganda, duplikat timestamp, `source`/`duration` tak dipakai | Low | `LyricsViewModel.kt:108`, `core/src/models.rs:177-189` |

Yang SUDAH benar (jangan dirusak saat memperbaiki): parser kanonis
tunggal + delegasi UI ke data (`LyricsViewModel.kt:56`); hasil parse
terurut; kontrak "lirik kosong BUKAN error" (`LyricsViewModel.kt:23-30`,
`LyricsScreen.kt:55-59`); `CancellationException` dilempar ulang dengan
benar (`LyricsViewModel.kt:119-120`); posisi terakhir diingat agar
muat ulang tidak me-reset highlight (`LyricsViewModel.kt:95,115`);
rute LYRICS sudah terhubung ke layar asli (bukan placeholder);
artist/title di-encode di URL rute (`NavGraph.kt`, `Routes.lyrics`).

## L1 — `plainLyrics` diabaikan (High)

- **Bukti:** `RustMusicRepository.lyrics` (`MusicRepository.kt:162-165`)
  hanya mem-parse `bridge.lyrics(...).syncedLyrics.orEmpty()`:
  `parseLrc(bridge.lyrics(id, artist, title).syncedLyrics.orEmpty())`.
  Field `plainLyrics` tidak pernah dibaca di Kotlin. Di Rust pun
  `Lyrics.plain_lyrics` (`core/src/models.rs:185`) hanya di-parse, tidak
  dipakai sebagai fallback — dan tes Rust `core/tests/api_parsing.rs:98-102`
  (`lyrics_parses_plain_text`) membuktikan field itu ter-parse dengan baik.
- **Dampak nyata:** sampel `docs/api-samples/lyrics.json` punya KEDUA
  field, tapi banyak lagu di lrclib hanya punya `plainLyrics`
  (`syncedLyrics: null`). Untuk lagu-lagu itu pengguna melihat
  "lirik tidak tersedia" (`LyricsScreen.kt:55-59`) padahal liriknya ADA
  di respons API. Ini gagal diam-diam: tidak ada error, tidak ada
  petunjuk bahwa lirik sebenarnya tersedia.
- **Bukti tambahan dari tes:** `LrcParserTest.kt`
  (`plainTextWithoutAnyTagReturnsEmptyList`,
  `plainTextFromLyricsJsonSampleReturnsEmptyList`) — `parseLrc` atas
  plain text mengembalikan list kosong, sesuai desain parser; jadi
  fallback TIDAK bisa dilakukan dengan memasukkan `plainLyrics` ke
  `parseLrc` begitu saja.
- **Perbaikan yang disarankan (lapisan data, proposal — jangan
  diimplementasikan tanpa keputusan koordinator):** bila `syncedLyrics`
  kosong/null tapi `plainLyrics` tidak kosong, kembalikan lirik plain
  sebagai tampilan statis — mis. `LyricsLine` dengan `timeMs = -1` /
  mode "plain" di `LyricsUiState`, atau tipe hasil terpisah
  (`Synced(lines)` vs `Plain(text)`). UI menampilkan teks plain tanpa
  highlight. Alternatif minimal: `RustMusicRepository.lyrics` tetap
  mengembalikan list kosong, tapi ViewModel membedakan "tidak ada lirik
  sama sekali" vs "hanya ada plain" — itu butuh perubahan kontrak
  `MusicRepository.lyrics()` (interface, `MusicRepository.kt:120`).

## L2 — Highlight tidak pernah bergerak, `positionMs` selalu 0 (High)

- **Bukti:** `NavGraph.kt` (composable `Routes.LYRICS`) memanggil
  `LyricsScreen(viewModel = viewModel)` tanpa `positionMs`, dengan
  komentar di kode: "positionMs = 0: tidak ada sumber posisi playback".
  `LyricsScreen` (`LyricsScreen.kt:31-40`) punya parameter
  `positionMs: Long = 0L` dan `LaunchedEffect(positionMs) {
  viewModel.updatePosition(positionMs) }` — efek ini tidak pernah
  terpanggil dengan nilai lain, jadi `activeIndex` tetap -1 (atau hasil
  `activeLineIndex(lines, 0)` saat load — juga -1 kecuali ada baris
  `[00:00.00]`). Grep `position|Position` di `PlayerViewModel.kt`,
  `PlayerRepository.kt`, `PlaybackService.kt`: kosong — tidak ada yang
  mengekspos posisi playback. Temuan ini SUDAH didokumentasikan di
  `docs/analysis/WIRING-REVIEW.md` §4.3; review ini mengonfirmasi
  masih berlaku pada kode saat ini dan menambahkan konsekuensinya
  untuk lirik.
- **Konsekuensi:** seluruh fitur "lirik sinkron" (highlight baris aktif,
  `activeLineIndex` di `LyricsViewModel.kt:63-69`) mati di praktik —
  layar lirik berfungsi sebagai daftar teks statis. Mekanisme
  `lastPositionMs` (`LyricsViewModel.kt:95`, dipakai ulang di `:115`
  saat load agar highlight tidak reset) juga menjadi kode mati sampai
  ada sumber posisi.
- **Perbaikan yang disarankan:** polling `exoPlayer.currentPosition`
  (mis. tiap 200–500 ms) atau callback posisi dari `PlayerRepository` /
  `PlaybackService`, teruskan sebagai `StateFlow<Long>` ke
  `LyricsScreen` → `updatePosition()`. Perlu diputuskan pemiliknya
  (agen playback vs agen lirik) karena sumber posisi ada di lapisan
  player, bukan lirik.

## L3 — Tidak ada auto-scroll ke baris aktif (Medium)

- **Bukti:** `LyricsScreen.kt:61-62` — `LazyColumn(Modifier.fillMaxSize())`
  tanpa `LazyListState`, tanpa `scrollToItem` / `animateScrollToItem`
  di mana pun di file. `activeIndex` hanya mengubah bold/warna
  (`LyricsScreen.kt:63-80`).
- **Dampak:** bahkan setelah L2 diperbaiki, highlight akan berjalan
  keluar layar dan pengguna harus menggulir manual mengikuti lagu.
  Untuk lagu 3–5 menit (sampel: 40+ baris), ini membuat fitur sinkron
  hampir tidak berguna.
- **Perbaikan yang disarankan:** `rememberLazyListState()` +
  `LaunchedEffect(state.activeIndex) { listState.animateScrollToItem(
  maxOf(0, activeIndex - 2)) }` — jaga 2 baris konteks di atas.
  Pertimbangkan jeda scroll saat pengguna sedang menggulir manual
  (jangan rebut scroll).

## L4 — Error generik, penyebab hilang, tanpa tombol retry (Medium)

- **Bukti:** `LyricsViewModel.kt:121-133` — `catch (e: Exception)`
  membuang exception dan mengembalikan satu pesan tetap: "Gagal memuat
  lirik. Coba lagi nanti." Semua penyebab (400 parameter hilang,
  500 server, timeout, JSON rusak, offline) tampil identik. Tidak ada
  logging error di blok catch. `LyricsScreen.kt:50-54` — cabang error
  hanya `Text(...)`, tanpa tombol "Coba lagi" (padahal `load()` publik
  dan bisa dipanggil ulang). Satu-satunya jalan keluar pengguna adalah
  keluar-masuk layar (ViewModel baru → `init { load() }`,
  `LyricsViewModel.kt:97-99`).
- **Dampak:** pengguna dan pengembang tidak bisa membedakan "lagu ini
  memang tidak ada liriknya" (bukan error) vs "API mati" vs "parameter
  salah" — dan tidak bisa mencoba lagi dari tempat yang sama.
- **Perbaikan yang disarankan:** bedakan pesan berdasarkan penyebab
  (mis. 400 → "Data lagu tidak lengkap"; jaringan/timeout → "Tidak ada
  koneksi"; 5xx → "Server lirik bermasalah"), log exception, tambah
  tombol retry di cabang error yang memanggil `viewModel.load()`.
  Catatan positif: `catch (e: CancellationException) { throw e }`
  (`LyricsViewModel.kt:119-120`) sudah benar — pembatalan tidak
  disalahartikan sebagai error.

## L5 — Tag `[offset:...]` tidak diterapkan (Medium)

- **Bukti:** `parseLrc` (`MusicRepository.kt:39-67`) hanya mengenali
  tag waktu lewat regex `\[(\d+):(\d+)(?:[.:](\d+))?\]`. Baris
  `[offset:+1000]` tidak cocok dengan regex → `times` kosong →
  `continue` (`:62`). Tidak ada pembacaan offset di mana pun.
- **Dampak:** file LRC dari lrclib yang membawa offset akan
  tersinkronisasi meleset konsisten sebesar offset (biasanya ratusan
  ms–beberapa detik) — cukup untuk terasa "nggak nempel" saat
  bernyanyi, tapi tidak cukup besar untuk terlihat seperti bug.
- **Bukti dari tes:** `ParseLrcTest.offsetTagDoesNotShiftTimes` (QA #12)
  + `LrcParserTest.kt` (offset di tengah file, offset negatif besar,
  offset tanpa tanda) — semuanya mendokumentasikan perilaku nyata ini.
- **Perbaikan yang disarankan (lapisan data):** parse `[offset:±N]`
  sekali per file, terapkan ke semua `timeMs` (jepit ke >= 0), dan
  ubah SEMUA tes offset di kedua file tes bila perilaku berubah.

## L6 — Lirik tidak di-cache dan tanpa fallback lokal (Medium)

- **Bukti:** `core/src/api.rs:273-279` — `lyrics()` memakai
  `get_json` langsung, tanpa `get_cached_q` (bandingkan `album()` di
  `:283` yang memakai `get_cached_q("album:{id}", ...)`). Tidak ada
  cabang fallback lokal seperti `home`/`search`/`audio` (yang memakai
  `fallback_eligible`, `api.rs:49`).
- **Dampak:** setiap buka layar lirik = satu request jaringan; buka
  ulang lagu yang sama, ganti lagu lalu kembali, atau offline sesaat
  → muat ulang / error. Lirik adalah konten yang nyaris tidak pernah
  berubah — kandidat cache paling murah di aplikasi ini.
- **Perbaikan yang disarankan (Rust):** cache per kunci
  `lyrics:{id}:{artist}:{title}` seperti album, atau simpan hasil
  parse terakhir di Kotlin (cache in-memory per songId di repository).
  Tidak ada fallback lokal untuk lirik (tidak seperti audio) — itu
  wajar, tapi cache akan menutupi sebagian besar kasus offline-ulang.

## L7 — Artist/title kosong tidak divalidasi lokal (Medium)

- **Bukti:** rute LYRICS memberi default `""` untuk artist/title
  (`NavGraph.kt`, `navArgument("artist")` / `("title")` dengan
  `defaultValue = ""`); `LyricsViewModel.load()`
  (`LyricsViewModel.kt:102-108`) meneruskan apa adanya ke
  `repository.lyrics(songId, artist, title)` tanpa cek kosong; Rust
  selalu mengirim ketiganya (`core/src/api.rs:273-279`). API menolak
  dengan 400 — bukti sampel:
  `docs/api-samples/edge_lyrics_id_only.json` →
  `{"success":false,"error":"missing required query parameter
  'artist'","status":400}`.
- **Dampak:** satu round-trip jaringan yang pasti gagal, lalu tampil
  sebagai error generik L4. Jalur yang rawan: `onPlaySong` di NavGraph
  membuka player dengan title/artist `""` (tap track album/playlist
  hanya membawa id) — bila `PlayerViewModel` belum sempat mengisi
  judul/artis saat pengguna menekan "Lirik", panggilan lirik berangkat
  dengan parameter kosong.
- **Perbaikan yang disarankan:** validasi `artist.isBlank() ||
  title.isBlank()` di `LyricsViewModel.load()` sebelum memanggil
  repository (pesan spesifik "Data lagu belum lengkap"), atau
  nonaktifkan tombol "Lirik" di `PlayerScreen` sampai judul/artis
  terisi.

## L8 — Baris tanpa timestamp hilang diam-diam (Low)

- **Bukti:** `parseLrc` (`MusicRepository.kt:62`) — `if
  (times.isEmpty()) continue`. Baris tanpa tag dilewati tanpa jejak.
- **Dampak:** lanjutan baris yang terpotong, header section
  (`[Chorus]`, `[Verse 1]`), dan seluruh plain text hilang dari hasil
  parse — pengguna melihat lirik yang "bolong" tanpa tahu ada yang
  hilang. Terkait L1: ini alasan plain text tidak bisa sekadar
  diumpankan ke `parseLrc`.
- **Bukti dari tes:** `LrcParserTest.kt`
  (`untaggedContinuationLineIsDroppedNotInherited`,
  `sectionHeaderLinesAreDropped`,
  `plainTextWithoutAnyTagReturnsEmptyList`).
- **Perbaikan yang disarankan:** tidak wajib — perilaku ini benar
  untuk parser sinkron. Bila L1 dikerjakan (mode plain), kasus ini
  tertutup dengan sendirinya. Minimal: jangan pernah menampilkan
  hasil parse seolah-olah lengkap bila `syncedLyrics` mengandung
  baris tanpa tag dalam jumlah besar (tidak ada sinyal seperti itu
  saat ini).

## L9 — Perilaku parser mengejutkan lain (Low)

Semua didokumentasikan lewat tes (bukan asumsi) — dirangkum di sini
agar tidak hilang saat parser diubah:

- **Tag tak valid setelah tag valid menjadi teks literal.**
  `MusicRepository.kt:50-55` — pemindaian berhenti (`break`) di tag
  pertama yang tidak cocok, dan sisa baris menjadi teks. Jadi
  `[00:01.00][00:61.00]lirik` → `LyricsLine(1000, "[00:61.00]lirik")`,
  bukan baris dilewati. Ini MENYIMPANG dari klaim KDoc
  `LyricsViewModel.kt:32-42` ("Detik harus < 60, kalau tidak baris
  dilewati") — klaim itu hanya benar bila tag tak valid adalah tag
  PERTAMA. Tes: `ParseLrcTest.invalidTagAfterValidTagBecomesLiteralText`.
- **Format jam `[hh:mm:ss.xx]` tidak dipahami** → baris dilewati.
  Tes: `ParseLrcTest.hourFormatLineIsSkipped`.
- **Menit tidak dibatasi < 60** (`[61:00.00]` = 3_660_000 ms) dan
  **pemisah fraksi boleh `:`** (`[00:01:50]` = 1500 ms). Tes:
  `ParseLrcTest.minutesAreNotCappedAt59`,
  `ParseLrcTest.colonAsFractionSeparator`.
- **Fraksi 4+ digit dipotong, bukan dibulatkan** (`[00:01.5009]` =
  1500 ms). Tes: `ParseLrcTest.fractionLongerThanThreeDigitsIsTruncated`.
- **BOM UTF-8 menghapus baris pertama.** File diawali U+FEFF
  kehilangan baris pertamanya karena `trim()` tidak menghapus BOM.
  Tes: `LrcParserTest.bomBeforeFirstTagDropsFirstLine`.
- **Perbaikan yang disarankan:** tetapkan spesifikasi parser tertulis
  (mana perilaku yang disengaja vs bug), selaraskan KDoc
  `LyricsViewModel.kt:32-42` dengan perilaku nyata, dan pertimbangkan
  `removePrefix("\uFEFF")` sebelum parse (perbaikan satu baris,
  risiko kecil).

## L10 — Sisa kecil (Low)

- **Sort ganda:** `parseLrc` sudah `sortedBy { timeMs }`
  (`MusicRepository.kt:66`); `LyricsViewModel.load()` mengurutkan
  lagi (`.sortedBy { it.timeMs }`, `LyricsViewModel.kt:108`).
  Tidak berbahaya, hanya redundan — hapus salah satu bila
  membersihkan kode.
- **Timestamp duplikat:** `activeLineIndex`
  (`LyricsViewModel.kt:63-69`) memilih baris TERAKHIR dengan waktu
  <= posisi. Untuk dua baris bertimestamp sama (mis. dari multi-tag),
  baris kedua yang menang. Dapat diterima; jangan diubah diam-diam.
- **`source` dan `duration` tidak dipakai:** `Lyrics.source`
  (`"lrclib"`, `core/src/models.rs:187`) dan `duration` (`:184`)
  tidak pernah tampil — tidak ada atribusi sumber lirik di UI, dan
  durasi tidak dipakai untuk memvalidasi timestamp terakhir (mis.
  baris lirik melewati durasi lagu). Pertimbangkan atribusi kecil
  "Lirik: lrclib" di bawah daftar.

## Tes baru (agen #21)

- `app/src/test/java/com/musictoday/data/LrcParserTest.kt` — **21 tes**,
  semuanya BELUM TERVERIFIKASI (Gradle tidak bisa jalan di VM ini).
  Kelompok: (a) kosong/hanya-metadata (4), (b) offset (3),
  (c) multi-bahasa/non-Latin (4), (d) timestamp tidak berurut (2),
  (e) baris tanpa timestamp di tengah file (3), (f) plain text
  non-sinkron (3), plus timestamp nol dan BOM (2).
- Tidak bentrok dengan `ParseLrcTest.kt` (agen QA Kotlin #12, parser
  dasar): file berbeda, cakupan dibedakan di header kedua file; satu
  tema yang sama (offset) diuji di posisi/nilai yang berbeda.

## Urutan perbaikan yang disarankan

1. L2 (posisi playback) + L1 (fallback plain) — keduanya menentukan
   apakah layar lirik berfungsi sebagai fitur, bukan pajangan.
2. L3 (auto-scroll) — menyusul segera setelah L2, kalau tidak
   highlight yang sudah bergerak tetap tidak terlihat.
3. L4 (pesan error + retry) + L7 (validasi parameter) — satu paket
   kecil di ViewModel/Screen.
4. L5 (offset) + L9 (spesifikasi parser + BOM) — satu paket kecil di
   `parseLrc`, beserta pembaruan kedua file tes.
5. L6 (cache lirik) — Rust, setelah perilaku tampilannya stabil.
