# UX Review 2 — MusicToday Rebuild (review ulang pada HEAD 4126baf)

- **Agen:** U1 — UX (tim 50 agent)
- **Tanggal:** 21 Desember 2026, 01:51 WIB
- **Branch:** `plan/rebuild-2026-12-20`
- **HEAD:** `4126baf` ("Ledger: diagnosis daemon Gradle 01:09 WIB")
- **Ruang lingkup:** semua Screen Compose (Home, Search, Detail, Player, Lyrics, Library, MiniPlayer) + `NavGraph.kt` + `MainActivity.kt` (bottom bar / MiniPlayer). Baca-saja; tidak ada kode diubah.
- **Metode:** review kode statis (baca kode + grep pemakaian). **Tidak ada Gradle/gradlew dijalankan** (blokir total), tidak ada APK, tidak ada uji runtime. Semua temuan dibuktikan dari kode yang dibaca; yang belum bisa dibuktikan ditandai **DUGAAN** di §6.
- **Acuan pembanding:** `docs/analysis/UX-REVIEW.md` (agen #19, 20 Des 2026, 20 temuan UX-01 s.d. UX-20). Laporan ini **bukan salinan** review lama: tiap temuan lama dinilai ulang terhadap HEAD ini dan dinyatakan **TERJAWAB / SEBAGIAN / MASIH BERLAKU**, lalu ditambah temuan baru (N-01 s.d. N-10).

## Ringkasan

| Kategori | Jumlah |
|---|---|
| Temuan lama **TERJAWAB** penuh | 6 (UX-01, UX-02, UX-03, UX-06, + 2 dugaan lama) |
| Temuan lama **SEBAGIAN** terjawab | 5 (UX-04, UX-07, UX-09, UX-10, UX-16) |
| Temuan lama **MASIH BERLAKU** | 11 (UX-05, UX-08, UX-11, UX-12, UX-13, UX-14, UX-15, UX-17, UX-18, UX-19, UX-20; lihat §4) |
| **Temuan BARU** | 10 (N-01 s.d. N-10), 1 Critical + 4 Important + 5 Minor |

**Kesimpulan satu kalimat:** alur inti **cari → putar → lirik → antrean** kini tersambung di kode (UX-01/02/03/06/07a terjawab, Library sudah ada), tetapi alur **favorit → unduh → library** masih putus di sisi masukan — tidak ada satu pun tombol di UI yang bisa menambahkan favorit, memulai unduhan, atau membuat playlist — dan Player masih buta posisi/antrean (tanpa seek, tanpa tampilan antrean, tanpa hitung mundur sleep timer).

**3 temuan terpenting:** (1) **N-02 [Critical]** — tidak ada pemicu favorit/unduhan di UI mana pun; `DownloadWorker.enqueue()` tidak punya pemanggil; (2) **N-05/N-06 [Important]** — Player tanpa tampilan antrean dan tanpa progress/seek, padahal antrean dan posisi sudah ada di lapisan bawah; (3) **UX-05 [Critical, lama]** — `MoodsScreen` masih tidak bisa dicapai pengguna (tanpa rute, tanpa tautan).

---

## 1. Alur utama end-to-end (dinilai ulang pada HEAD ini)

Alur yang diuji: buka app → cari → putar → lirik → antrean → unduh → library.

| Langkah alur | Status | Bukti |
|---|---|---|
| Buka app → Beranda | ✅ Berfungsi (di kode) | `NavGraph.kt` startDestination `HOME`; `HomeScreen.kt:49-103` Loading/Error/Empty/Success; banner mode cadangan `HomeScreen.kt:69-78` |
| Cari lagu | ✅ Berfungsi (di kode) | `SearchScreen.kt:52-162`, debounce + `collectLatest`; tap hasil → player (lihat bawah) |
| Ketuk hasil → detail artis/album/playlist | ✅ Berfungsi (di kode) | `NavGraph.kt:227-282` rute nyata + ViewModel; `ArtistScreen`/`AlbumScreen`/`PlaylistScreen` terpasang |
| Ketuk lagu → Player + autoplay | ✅ Berfungsi (di kode) | `NavGraph.kt:283-332` rute `player/{songId}?coverUrl={coverUrl}`, `autoplay = true`, antrean titipan `PendingQueueState` (`NavGraph.kt:131-149,297`) |
| Player → Lirik | ✅ Berfungsi (di kode) | `NavGraph.kt:326-330` `onShowLyrics` → rute `lyrics/{songId}?artist&title`; `LyricsScreen` mem-poll posisi nyata dari `PlaybackService` (`LyricsScreen.kt:48-66`) |
| Antrean (berikutnya/sebelumnya) | ⚠️ Berfungsi tapi **buta** | `PlayerViewModel.next()/previous()` terisi dari antrean (F3); **tidak ada tampilan antrean di UI** (N-05) |
| Favorit (tambah) | ❌ **TIDAK ADA** | Tidak ada tombol favorit di `PlayerScreen`, baris lagu, atau layar mana pun (N-02) |
| Unduh (mulai) | ❌ **TIDAK ADA** | `DownloadWorker.enqueue()` tidak punya pemanggil di `app/src/main` (N-02) |
| Library (lihat favorit/unduhan/riwayat/playlist) | ✅ Ada tampilannya | `LibraryScreen.kt` + rute `LIBRARY` + tab bottom nav (`MainActivity.kt:253-...`, tab "Library"); tapi playlist tidak bisa dibuka (N-01) dan unduhan gagal tidak bisa di-resume (N-03) |
| Mood & Genre | ❌ **TIDAK TERJANGKAU** | `MoodsScreen` tanpa rute di `NavGraph.kt`, tanpa tautan dari layar mana pun (UX-05, masih berlaku) |
| Kembali ke lagu yang sedang diputar | ✅ Berfungsi (di kode) | `MiniPlayer` terpasang di `MainActivity.kt:188-232`, tampil saat `songId != null` dan bukan di layar Player; ketuk bar → rute Player; tombol Putar/Jeda lewat MediaController + fallback repository |

**Artinya:** dari 11 langkah, 7 berfungsi di kode, 1 berfungsi-tapi-buta (antrean), 3 putus/tidak ada (tambah favorit, mulai unduh, Mood & Genre). Kemajuan besar dibanding review lama (dulu hanya 2 dari 8 langkah berfungsi); sisa putusnya kini terkonsentrasi di **sisi masukan Library/unduhan** dan **discovery Mood**.

---

## 2. Temuan BARU

### N-02 — [Critical] Tidak ada satu pun UI yang bisa menambah favorit, memulai unduhan, atau membuat playlist

- **Bukti:** grep `favorite|favorit|download|unduh` di `ui/` + `MainActivity.kt` hanya mengenai `LibraryScreen`/`LibraryViewModel` (menampilkan + menghapus). `PlayerScreen.kt` tidak punya tombol favorit maupun unduh; baris lagu (`MusicItemRow`, `MusicItemCard`, `LibrarySongRow`) tidak punya keduanya. `LibraryViewModel.kt` hanya punya `removeFavorite()` (`:86`) dan `deletePlaylist()` (`:105`) — tidak ada `addFavorite`/`createPlaylist` yang dipanggil UI (padahal `LibraryRepository.addFavorite()` dan `createPlaylist()` ada di lapisan data). `DownloadWorker.enqueue()` (`DownloadWorker.kt:361`) **tidak punya satu pun pemanggil** di `app/src/main` (grep: 0 call site).
- **Dampak pengguna:** Library hanya etalase baca + hapus. Pengguna tidak bisa menyimpan lagu yang disukai, tidak bisa mengunduh untuk offline, tidak bisa membuat playlist — tiga janji alur "favorit → unduh → library" tidak bisa dimulai dari mana pun. Prioritas rating #4 (unduhan Opus) dan #7 (resume unduhan) tetap tidak bisa dinilai dari sisi UI.
- **Perbaikan:** tombol favorit (♥/☆) + tombol unduh di `PlayerScreen` dan di baris lagu; tombol "Buat playlist" di `LibraryScreen`; sambungkan ke `LibraryRepository.addFavorite` / `DownloadWorker.enqueue` / `LibraryRepository.createPlaylist`.

### N-05 — [Important] Player tidak menampilkan antrean sama sekali

- **Bukti:** `PlayerScreen.kt` (185 baris) tidak mengandung satu pun tampilan antrean — tidak ada daftar "Berikutnya", tidak ada judul lagu berikut, tidak ada indikator posisi di antrean. `PlayerViewModel` menyimpan antrean (`setQueue`/`playQueue`, `PlayerViewModel.kt:633-646`) dan `next()/previous()` memakainya, tapi `PlayerUiState` (`PlayerViewModel.kt:28-42`) tidak mengekspos daftar antrean maupun indeks saat ini ke UI.
- **Dampak pengguna:** tombol "Sebelumnya"/"Berikutnya" bekerja secara buta — pengguna tidak tahu lagu apa yang akan diputar, tidak bisa melompat ke lagu tertentu, tidak bisa melihat apakah antreannya dari album, pencarian, atau favorit. Ini melemahkan klaim F3 (antrean terisi dari daftar yang ditap) karena hasilnya tidak terlihat.
- **Perbaikan:** ekspos `queue: List<QueueTrack>` + `currentQueueIndex` di `PlayerUiState`, tampilkan seksi "Berikutnya" di bawah kontrol Player (ketuk item → `playQueue(queue, index)`).

### N-06 — [Important] Player tanpa progress/seek bar, tanpa waktu berjalan/sisa

- **Bukti:** `PlayerUiState` (`PlayerViewModel.kt:28-42`) hanya punya `duration: String?` (durasi total, statis) — **tidak ada field posisi** (`positionMs`). `PlayerScreen.kt:108` hanya menampilkan `state.duration` sebagai teks. Tidak ada `Slider`/`seekTo` di `PlayerScreen.kt` maupun `PlayerViewModel.kt`. Ironisnya posisi nyata **sudah ada** di lapisan bawah: `PlayerRepository.positionMs` dipakai `LyricsScreen.kt:48-66` (polling 500 ms) dan pengamat posisi fallback `PlayerViewModel.kt:692-714`.
- **Dampak pengguna:** pengguna tidak tahu lagu sudah berjalan berapa lama, tidak bisa menggeser ke bagian lagu (intro/chorus), tidak bisa memperkirakan sisa lagu. Untuk lagu panjang ini terasa seperti pemutar yang rusak.
- **Perbaikan:** ekspos `positionMs` (polling seperti `LyricsScreen`, atau `StateFlow` dari repository) di `PlayerUiState`; tambahkan Slider + teks "berjalan / total" + `seekTo()` di ViewModel/repository.

### N-01 — [Important] Baris playlist buatan pengguna di Library tidak bisa dibuka (ketukan mati)

- **Bukti:** `LibraryScreen.kt:63` — `onPlaylistClick: (Long) -> Unit = {}` (default no-op); `NavGraph.kt` (rute `LIBRARY`) **tidak memasok** `onPlaylistClick` sama sekali (grep: hanya definisi + pemakaian di `LibraryScreen.kt:127`). Jadi ketuk baris playlist di Library memanggil `{}` — diam total, tanpa pesan, tanpa navigasi. Tidak ada pula rute detail untuk playlist lokal (playlist buatan pengguna ≠ playlist API `Routes.playlist`).
- **Dampak pengguna:** satu-satunya cara melihat isi playlist buatan pengguna tidak ada; tombol "Hapus" di sebelahnya justru berfungsi, jadi pengguna bisa menghapus playlist yang bahkan tidak pernah bisa dibukanya.
- **Perbaikan:** buat rute/layar detail playlist lokal (atau dialog daftar lagu), dan jadikan `onPlaylistClick` parameter wajib supaya ketiadaan handler ketahuan saat compile.

### N-03 — [Important] Unduhan gagal tidak bisa di-resume/di-coba-lagi dari UI; tanpa progress bar

- **Bukti:** `LibraryScreen.kt:246-300` — `LibraryDownloadRow` hanya menampilkan teks status (`"Mengunduh N%"` / `"Gagal"` / `"Selesai"`, `downloadStatusLabel`) tanpa `LinearProgressIndicator` dan tanpa tombol apa pun untuk status `FAILED` (tidak ada retry/resume; grep `resume` di `ui/` → 0 hasil). Resume memang didukung mesin (`DownloadWorker.kt:63,115` — header `Range`, file parsial), tapi tidak ada permukaan UI-nya.
- **Dampak pengguna:** unduhan yang gagal di tengah jalan hanya bisa dilihat, tidak bisa dilanjutkan — pengguna harus menghapus dan (bila tombol unduh sudah ada nanti) mengunduh ulang dari nol. Prioritas rating #7 tetap tidak terpenuhi dari sisi pengguna.
- **Perbaikan:** progress bar nyata pada baris `DOWNLOADING`; tombol "Lanjutkan"/"Coba lagi" pada baris `FAILED` yang memanggil ulang `DownloadWorker.enqueue()` untuk `songId` itu.

### N-04 — [Important] Baris unduhan menampilkan ID lagu mentah, bukan judul/artis

- **Bukti:** `LibraryScreen.kt:285` — `Text(text = download.songId, ...)`; komentar di `LibraryScreen.kt:255-258` mengakui: "Model `Download` tidak menyimpan judul/artis, jadi id lagu yang ditampilkan". `downloadTracks` (`LibraryScreen.kt:83`) juga hanya berisi id (`QueueTrack(it.songId)`), sehingga tap unduhan pun memutar lewat `audio()` tanpa metadata (komentar `:77-80` mengakui "jalur ini tetap 2 panggilan").
- **Dampak pengguna:** daftar unduhan berisi deretan ID seperti `MPREb_...` yang tidak bisa dibedakan pengguna — tidak tahu lagu apa yang sudah diunduh tanpa mengetuk satu per satu.
- **Perbaikan:** simpan judul/artis/cover saat enqueue (tambah kolom di `Download` / isi dari `Song`), atau muat metadata saat `LibraryViewModel` memuat daftar; tampilkan judul + artis seperti `LibrarySongRow`.

### N-07 — [Minor] Tombol "Lirik" selalu tampil, juga untuk lagu yang liriknya tidak ada

- **Bukti:** `PlayerScreen.kt:155` — `Button(onClick = onShowLyrics) { Text("Lirik") }` tanpa syarat; tidak ada pengecekan ketersediaan lirik di `PlayerUiState`. Pengguna yang mengetuknya untuk lagu tanpa lirik mendarat di `LyricsScreen` yang hanya menampilkan "lirik tidak tersedia" (`LyricsScreen.kt:99-103`).
- **Dampak pengguna:** satu ketukan + satu layar sia-sia; kesan fitur rusak untuk lagu-lagu tanpa lirik (yang jumlahnya tidak sedikit).
- **Perbaikan:** sembunyikan/nonaktifkan tombol bila lagu diketahui tak berlirik, atau tampilkan status ketersediaan lirik di Player (butuh field di state; bila tidak diketahui sebelum memuat, biarkan — tapi beri judul layar yang kembali ke Player dengan jelas).

### N-08 — [Minor] Fallback MiniPlayer saat MediaController belum terhubung memutar ulang lagu dari awal

- **Bukti:** `MainActivity.kt:200-221` — bila `mediaController == null` dan lagu sedang jeda, fallback memanggil `playerRepository.play(songId)` (putar dari awal) sambil menandai `nowPlaying.isPlaying = true` secara optimistis. Tidak ada resume dari posisi jeda pada jalur ini.
- **Dampak pengguna:** pengguna yang menjeda di tengah lagu lalu menekan "Putar" di MiniPlayer sebelum controller terhubung akan mendengar lagu mulai dari awal, bukan lanjut dari posisi jeda.
- **Perbaikan:** pada fallback, pakai resume (bila repository menyediakan) atau tunggu controller; minimal jangan tandai `isPlaying = true` sebelum pemutaran benar-benar jalan.

### N-09 — [Minor] Antrean Search bisa berisi lagu yang sama dua kali (topResult + daftar hasil)

- **Bukti:** `SearchScreen.kt:147` — antrean dibangun dari `songQueueTracks(listOfNotNull(topResult) + state.results)` **tanpa dedupe** (grep `distinct|dedup` di `ui/search/` → 0 hasil). Bila API mengembalikan lagu teratas itu juga di dalam `results`, antrean berisi duplikat.
- **Dampak pengguna:** menekan "Berikutnya" bisa memutar lagu yang sama dua kali beruntun — terasa seperti bug antrean.
- **Catatan kejujuran:** apakah API benar-benar menduplikasi `topResult` di `results` **belum dibuktikan** (butuh uji live); yang terbukti dari kode hanyalah tidak adanya dedupe. Bila API tidak menduplikasi, temuan ini tidak berdampak.
- **Perbaikan:** dedupe berdasarkan `id` saat membangun antrean (`distinctBy { it.id }`) — satu baris, tanpa menunggu uji live.

### N-10 — [Minor] Komentar header NavGraph sudah kedaluwarsa soal antrean ArtistScreen

- **Bukti:** `NavGraph.kt:60-66` masih menulis "Tap lagu di section artis (ArtistScreen) belum mengisi antrean: ArtistScreen memakai `navigateToItem` lama" — tetapi kode saat ini sudah memasok `onSongFromList` ke `ArtistScreen` (rute `ARTIST`) dan `ArtistScreen.kt` membangun `artistSongQueue` + memanggil `onItemClick(item, queue)`. Komentar menyesatkan reviewer berikutnya.
- **Dampak pengguna:** tidak langsung; risiko regresi karena pengelola kode mengira antrean artis belum dikerjakan.
- **Perbaikan:** perbarui komentar header (hapus butir itu).

---

## 3. Temuan lama — TERJAWAB (dengan bukti pada HEAD ini)

| ID lama | Bukti terjawab |
|---|---|
| **UX-01** — semua ketukan berakhir di placeholder | **TERJAWAB.** Tidak ada lagi pemanggilan `PlaceholderScreen` di `NavGraph.kt` (satu-satunya kemunculan kata itu adalah komentar header `:60` yang menyatakan "tidak ada lagi PlaceholderScreen"). Semua rute (`HOME`, `SEARCH`, `LIBRARY`, `ARTIST`, `ALBUM`, `PLAYLIST`, `PLAYER`, `LYRICS`) memanggil layar nyata + ViewModel-nya. |
| **UX-02** — ID lagu hilang ke Player | **TERJAWAB.** `Routes.PLAYER = "player/{songId}?coverUrl={coverUrl}"` dan `Routes.LYRICS = "lyrics/{songId}?artist={artist}&title={title}"` (`NavGraph.kt:99-100`), lengkap dengan builder `player()`/`lyrics()` yang meng-encode argumen (`:103-111`) dan `navArgument` di destinasi (`:283-296, 334-347`). `PlayerViewModelFactory` menerima `songId` + `coverUrl` + `initialQueue`. |
| **UX-03** — PlayerScreen impor Coil 2 | **TERJAWAB.** `PlayerScreen.kt:23` kini `import coil3.compose.AsyncImage`, konsisten dengan semua layar lain dan dependensi `coil-compose:3.0.4`. (Compile tetap belum terbukti — Gradle diblokir; yang terjawab adalah inkonsistensi impornya.) |
| **UX-06** — MiniPlayer tidak pernah dipakai | **TERJAWAB.** `MiniPlayer` terpasang di `MainActivity.kt:188-232`: tampil bila `songId != null` dan bukan di layar Player; ketuk bar → `Routes.player(songId, coverUrl)`; Putar/Jeda lewat MediaController dengan fallback repository. Sumber state bersama sudah ada (`NowPlayingState` + satu mesin `PlaybackService`). |
| **UX-07(a)** — ketuk lagu tidak langsung memutar | **TERJAWAB.** Autoplay aktif: `NavGraph.kt:297-310` mengambil antrean titipan dan membuat `PlayerViewModel` dengan `autoplay = true`; `PlayerViewModel.load(..., autoplayAfterLoad)` → `playNowAsync()` (`PlayerViewModel.kt:292-360, 380-401`). Tap lagu = antrean terisi + langsung diputar (F3/UX-07). |
| Dugaan lama §7.1 — tidak ada state "lagu aktif" bersama | **TERJAWAB.** `NowPlayingState` di `MainActivity.kt` + `syncFromPlayer` dari `PlayerViewModel` (`NavGraph.kt:312-320`) + listener `MediaController` — satu mesin bersama, bukan state per-ViewModel. |
| Dugaan lama §7.2 — lirik biasa tidak pernah tampil | **TERJAWAB.** Fallback `plainLyrics` diimplementasikan (N4): `LyricsScreen.kt:31-40` + `LyricsViewModel.load()` menampilkan lirik biasa apa adanya tanpa highlight (`activeIndex = -1` untuk tak-sinkron). |

---

## 4. Temuan lama — SEBAGIAN terjawab / MASIH BERLAKU

### Sebagian terjawab

| ID lama | Yang sudah terjawab | Yang masih berlaku |
|---|---|---|
| **UX-04** — tidak ada UI favorit/unduhan/library | Library **tampilannya** ada: `LibraryScreen.kt` (Favorit/Unduhan/Riwayat/Playlist) + rute `LIBRARY` + tab bottom nav. `removeFavorite` dan `deletePlaylist` berfungsi. | **Sisi masukannya masih nol** — lihat N-02 (tidak bisa tambah favorit / mulai unduh / buat playlist). Status unduhan juga tanpa progress bar dan tanpa resume — lihat N-03. |
| **UX-07(b)** — tombol Putar tanpa respons langsung | Autoplay menutupi sebagian besar kasus (lagu sudah jalan saat Player dibuka). | `playNow()` (`PlayerViewModel.kt:362-380`) masih menandai `isPlaying = true` **setelah** `player.play()` blocking selesai; tidak ada state optimistis "sedang memulai". Ketuk "Putar" saat jeda masih berpotensi diam sejenak sebelum label berubah. |
| **UX-09** — Player tanpa progress/seek/antrean; tombol no-op | Tombol Sebelumnya/Berikutnya kini **berfungsi** (default `viewModel.previous()`/`next()` memakai antrean nyata, `PlayerScreen.kt:40-41`; `onShowLyrics` disambungkan di `NavGraph.kt:326-330`). Shuffle/repeat tampil dan berfungsi (N3, `PlayerScreen.kt:138-167`). | **Tanpa progress/seek** (N-06), **tanpa tampilan antrean** (N-05). Sisa: `onShowLyrics` masih punya default `{}` di signature (`PlayerScreen.kt:42`) — pemanggil lain yang lupa memasoknya tetap diam saat runtime. |
| **UX-10** — Lirik: tanpa auto-scroll, tanpa retry, tanpa tombol kembali | **Tombol kembali kini ada** — `NavGraph.kt:351` memasang `BackButton` di atas `LyricsScreen` (pola yang sama dengan Player, `:321`). Highlight baris aktif kini **bergerak** mengikuti posisi nyata (polling 500 ms dari `PlaybackService`, `LyricsScreen.kt:48-66`) — catatan lama "positionMs = 0" di header NavGraph sudah tidak akurat untuk highlight-nya. | **Tanpa auto-scroll** — `LazyColumn` (`LyricsScreen.kt:106`) tanpa `LazyListState`/`scrollToItem`; baris aktif tetap bisa keluar layar pada lagu panjang. **Tanpa tombol coba lagi** saat error (`LyricsScreen.kt:95-99` hanya teks merah, padahal `LyricsViewModel.load()` publik, `:132`). **Loading tanpa spinner** (teks "Memuat lirik…" saja, `:90-94`). |
| **UX-16** — bottom nav 2 tab teks, selalu tampil | Tab **Library** ditambahkan (`MainActivity.kt:253-...`, 3 tab: Beranda/Cari/Library). MiniPlayer disembunyikan di layar Player (`MainActivity.kt:186-188`). | Masih **teks saja tanpa ikon** dan tanpa indikator terpilih selain warna teks; bar bawah **tetap tampil di semua layar** termasuk Player/Lirik/Detail (Scaffold `bottomBar` tanpa syarat rute, `MainActivity.kt:181-234`), memakan ruang layar Player yang imersif. |

### Masih berlaku (belum ada perubahan kode yang menjawabnya)

| ID lama | Bukti masih berlaku pada HEAD ini |
|---|---|
| **UX-05 [Critical]** — MoodsScreen tidak terjangkau | Tidak ada rute `MOODS` di `NavGraph.kt` (`Routes` hanya sampai `LYRICS`); tidak ada `composable` MoodsScreen; tidak ada tombol/tautan ke Mood dari `HomeScreen` (grep `mood` di `ui/home/` → 0 hasil) maupun layar lain. `MoodsScreen.kt` lengkap tapi mati. |
| **UX-08 [Important]** — Search tidak mengecek `success=false` | `SearchViewModel.search()` (`SearchViewModel.kt:110-137`) tetap langsung memakai `topResult`/`results` tanpa mengecek `response.success` — berbeda dengan `HomeViewModel.kt:85` yang mengecek. API error tetap bisa tampil sebagai Empty "Tidak ada hasil". |
| **UX-11 [Important]** — error detail membocorkan `e.message` mentah | Tidak berubah: `AlbumViewModel.kt:61`, `ArtistViewModel.kt:77`, `PlaylistViewModel.kt:61`, `MoodsViewModel.kt:64,85-86` masih membentuk `"Gagal memuat …: ${e.message ...}"`. |
| **UX-12 [Important]** — error section mood tanpa retry | `MoodsScreen.kt:109-121` (sekarang ~baris yang sama) error section masih teks merah tanpa tombol; `MoodsViewModel.retry()` (`MoodsViewModel.kt:94-100`) sudah memuat ulang mood terpilih tapi tidak disambungkan ke error section. |
| **UX-13 [Important]** — thumbnail tanpa placeholder/error | Grep `placeholder|error` pada pemakaian `AsyncImage` di `ui/` → 0 hasil (satu-satunya "placeholder" adalah teks kolom cari). `HomeScreen.kt:211`, `SearchScreen.kt:191`, `AlbumScreen.kt`, `ArtistScreen.kt:55-60`, `LibraryScreen.kt` — semua tanpa placeholder/error; `thumb == null` tetap berarti ruang kosong (`Spacer` 48dp). |
| **UX-14 [Important]** — Player loading teks saja, error tanpa retry | `PlayerScreen.kt:51-59` loading masih `Text("Memuat…")` tanpa spinner; error (`:73-79`) teks merah tanpa tombol "Coba lagi" padahal `PlayerViewModel.load()` bisa dipanggil ulang. |
| **UX-15 [Important]** — Search tanpa tombol cari keyboard / hapus / riwayat | `SearchScreen.kt:53-61` `OutlinedTextField` masih tanpa `keyboardOptions` (`imeAction = Search`), tanpa `keyboardActions`, tanpa trailing icon hapus; grep `history|riwayat` di `ui/search/` → 0 hasil. |
| **UX-17 [Minor]** — `SearchViewModel.retry()` di luar `collectLatest` | `SearchViewModel.kt:102-108` — `retry()` masih meluncurkan coroutine sendiri yang memanggil `search()` langsung, berpotensi menimpa hasil terbaru dengan hasil basi. |
| **UX-18 [Minor]** — Empty layar detail tanpa tombol | `EmptyState` (`ArtistScreen.kt:146-152`) masih teks saja; dipakai Album/Artis/Playlist/Moods tanpa tombol "Muat ulang". |
| **UX-19 [Minor]** — filter Album/Artis/Playlist belum teruji live | Komentar masih ada verbatim di `SearchViewModel.kt:32-35`: "hanya `songs` yang teruji live … perlu diprove saat pengujian manual." |
| **UX-20 [Minor]** — sleep timer tanpa hitung mundur | `PlayerScreen.kt:181-183` masih teks statis "Timer tidur aktif: N menit"; `PlayerUiState.sleepTimerMinutes` hanya menyimpan menit awal, tanpa sisa waktu. |

---

## 5. Per layar: state loading/error/empty & tombol mati (diperbarui)

| Layar | Loading | Error + retry | Empty | Tombol yang tidak berfungsi / callback hilang |
|---|---|---|---|---|
| Home | ✅ spinner | ✅ pesan + "Coba lagi" | ✅ pesan + "Muat ulang" | Tidak ada entri Mood (UX-05); thumbnail tanpa placeholder (UX-13) |
| Search | ✅ spinner | ✅ pesan + "Coba lagi" | ✅ pesan + "Tampilkan Semua" | Tanpa imeAction/hapus/riwayat (UX-15); antrean bisa duplikat topResult (N-09) |
| Album | ✅ spinner + teks | ✅ pesan + retry | ⚠️ teks saja (UX-18) | Semua tap berfungsi (F3); tanpa favorit/unduh per track (N-02) |
| Artis | ✅ spinner + teks | ✅ pesan + retry | ⚠️ teks saja (UX-18) | Semua tap berfungsi (F3, antrean artis); tanpa favorit/unduh (N-02) |
| Playlist | ✅ spinner + teks | ✅ pesan + retry | ⚠️ teks saja (UX-18) | Semua tap berfungsi (F3); tanpa favorit/unduh (N-02) |
| Moods | ✅ spinner | ⚠️ retry hanya bila daftar mood kosong (UX-12) | ✅ teks | **Layar tidak terjangkau sama sekali (UX-05)** |
| Player | ⚠️ teks "Memuat…" tanpa spinner (UX-14) | ⚠️ teks saja, tanpa retry (UX-14) | n/a | Tanpa seek/progress (N-06); tanpa tampilan antrean (N-05); tanpa favorit/unduh (N-02); tombol "Lirik" tampil walau tak ada lirik (N-07); `onShowLyrics` default `{}` (UX-09 sisa) |
| Lirik | ⚠️ teks tanpa spinner | ⚠️ teks saja, tanpa retry (UX-10) | ✅ "lirik tidak tersedia" | Tanpa auto-scroll (UX-10); tombol kembali kini ada via NavGraph |
| Library | ✅ spinner + teks | ✅ pesan + "Coba lagi" | ✅ teks per seksi | **Playlist tidak bisa dibuka (N-01)**; unduhan gagal tanpa resume (N-03); baris unduhan tampilkan ID mentah (N-04); tanpa buat-playlist/tambah-favorit/unduh (N-02) |
| MiniPlayer | n/a | n/a | n/a | Berfungsi; fallback saat controller belum terhubung memutar ulang dari awal (N-08) |
| Bottom nav | n/a | n/a | n/a | 3 tab teks tanpa ikon, selalu tampil di semua layar (UX-16 sisa) |

**Tidak ada layar kosong tanpa keterangan** — semua state Loading/Error/Empty menampilkan teks/spinner. Masalahnya kini bukan layar yang tidak terjangkau (kecuali Moods), melainkan **fitur tanpa pemicu** (favorit/unduh/buat playlist), **Player yang buta** (tanpa antrean/progress), dan **Library yang setengah jalan**.

---

## 6. DUGAAN (tanpa bukti kode — perlu verifikasi, bukan temuan)

1. **DUGAAN — Tap baris unduhan yang "Selesai" memutar lewat streaming, bukan file lokal.** `LibraryScreen.kt:83,108` membangun antrean unduhan hanya dari `songId`; `PlayerViewModel` memutar lewat `repository.audio(id)` — tidak ada cabang yang membaca file unduhan lokal. Bila benar, label "Selesai" tidak berarti bisa diputar offline. Perlu cek agen player/download.
2. **DUGAAN — Musik tetap/mati di background dan waktu tap → suara <1 detik tidak bisa dinilai dari UI.** `PlaybackService` + foreground service + battery optimization di luar ruang lingkup ini; tidak ada panduan battery optimization di UI mana pun. (Sama seperti dugaan lama §7.3/§7.4 — masih berlaku.)
3. **DUGAAN — Duplikat topResult di antrean Search (N-09).** Apakah API menduplikasi `topResult` di `results` belum dibuktikan; dedupe satu baris tetap disarankan sebagai pertahanan.
4. **DUGAAN — `MiniPlayer` menampilkan lagu yang gagal dimuat.** `nowPlaying.open()` dipanggil sebelum pemutaran (`NavGraph.kt:186-196`); bila `load()` gagal, bar tetap tampil dengan tombol "Putar" — yang sebenarnya berfungsi sebagai retry (menekan Putar memanggil `play()` ulang). Perilaku ini bisa jadi disengaja; belum diputuskan apakah ini bug atau fitur.

---

## 7. Pemetaan ke 10 prioritas RATING-ANALYSIS.md (diperbarui)

| # Prioritas | Status dari sisi UX pada HEAD ini |
|---|---|
| #1 Musik tidak mati di background | ⚠️ Membaik — pemutaran lewat foreground service + MiniPlayer memberi jalan kembali; tapi tanpa panduan battery optimization di UI dan tanpa indikator background (DUGAAN §6.2) |
| #2 Lagu mulai <1 detik setelah tap | ⚠️ Membaik — autoplay + antrean + metadata sekali panggil (N9); tersisa feedback `isPlaying` yang belum optimistis (UX-07b) |
| #3 APK ≤5 MB, RAM <100 MB | — Di luar ruang lingkup UI |
| #4 Unduhan Opus 71 kbps default | ❌ Tidak ada UI unduhan sama sekali dari sisi pemicu (N-02); mesin unduhan ada tapi tak terjangkau |
| #5 Jalur cadangan saat proxy mati | ✅ **Membaik** — banner "Mode cadangan" tampil di Home (`HomeScreen.kt:69-78`, Task 8); penanda mode cadangan kini terlihat pengguna |
| #6 Lirik benar-benar sinkron | ⚠️ Membaik — layar terpasang, highlight bergerak dari posisi nyata, fallback lirik biasa tampil; tersisa tanpa auto-scroll dan tanpa retry (UX-10) |
| #7 Unduhan bisa di-resume | ❌ Mesin resume ada, UI resume tidak ada (N-03); daftar unduhan pun tak terbaca judulnya (N-04) |
| #8 Pencarian/discovery pintar | ⚠️ Sebagian — Search bagus (debounce, topResult, filter, antrean), Explore/Charts tampil di Home (Fix Pass 3 item 6); tapi tanpa riwayat/saran (UX-15) dan Moods tidak terjangkau (UX-05) |
| #9 Baterai | ⚠️ Sleep timer ada tapi tanpa hitung mundur (UX-20) |
| #10 Dirawat + kanal feedback | ❌ Tidak ada nomor versi/changelog/tombol "Laporkan masalah" di UI mana pun (grep `versi|version|laporkan|feedback` di `ui/` + `MainActivity.kt` → 0 hasil) |

---

## 8. Urutan perbaikan yang disarankan

1. **N-02 [Critical]** — tombol favorit + unduh di Player/baris lagu + "Buat playlist" di Library; sambungkan `addFavorite` / `DownloadWorker.enqueue` / `createPlaylist`. Ini satu-satunya Critical yang tersisa dan membuka alur favorit → unduh.
2. **UX-05 [Critical, lama]** — rute `MOODS` + entry point (chip/section "Mood & Genre" di Home, mengikuti grup Explore/Charts yang sudah ada).
3. **N-05 + N-06 [Important]** — tampilan antrean + progress/seek di Player (posisi dan antrean sudah ada di lapisan bawah; hanya perlu diekspos ke `PlayerUiState`).
4. **N-01 + N-03 + N-04 [Important]** — detail playlist lokal, tombol resume unduhan + progress bar, judul/artis pada baris unduhan.
5. **UX-08, UX-11, UX-14, UX-10 (retry + auto-scroll), UX-13** — perbaikan Important per layar, kebanyakan kecil.
6. **UX-15, UX-16 (ikon + sembunyikan bar di Player), UX-12, UX-17, UX-18, UX-19, UX-20, N-07, N-08, N-09, N-10** — Minor, bisa masuk revision round berikutnya.

---

## Lampiran — file yang dibaca

`MainActivity.kt`; `ui/navigation/NavGraph.kt`; `ui/home/HomeScreen.kt`, `HomeViewModel.kt`; `ui/search/SearchScreen.kt`, `SearchViewModel.kt`; `ui/detail/AlbumScreen.kt`, `AlbumViewModel.kt`, `ArtistScreen.kt`, `ArtistViewModel.kt`, `MoodsScreen.kt`, `MoodsViewModel.kt`, `PlaylistScreen.kt`, `PlaylistViewModel.kt`; `ui/player/PlayerScreen.kt`, `PlayerViewModel.kt`, `LyricsScreen.kt`, `LyricsViewModel.kt`, `MiniPlayer.kt`; `ui/library/LibraryScreen.kt`, `LibraryViewModel.kt`; pendukung: `player/DownloadWorker.kt` (hanya `enqueue()` + komentar resume), `data/local/LibraryRepository.kt` (hanya `addFavorite`/`createPlaylist`/`enqueue`), `docs/analysis/UX-REVIEW.md` (pembanding).

**Batasan:** review kode statis; tidak ada Gradle/gradlew dijalankan, tidak ada APK, tidak ada uji runtime — semua status "berfungsi (di kode)" berarti tersambung di kode, bukan teruji jalan. Jumlah `@Test` Kotlin pada HEAD ini: 353 (tidak dieksekusi, Gradle diblokir).
