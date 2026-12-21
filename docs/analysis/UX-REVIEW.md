# UX Review — MusicToday Rebuild

- **Agen:** #19 — UX Reviewer
- **Tanggal:** 20 Desember 2026
- **Branch:** `plan/rebuild-2026-12-20` (tidak pindah branch)
- **Ruang lingkup:** semua file di `app/src/main/java/com/musictoday/ui/` (home, search, detail, player, navigation), `app/src/main/java/com/musictoday/MainActivity.kt`, dan `docs/analysis/RATING-ANALYSIS.md` sebagai acuan prioritas.
- **Metode:** review kode statis (baca kode + grep pemakaian). **Tidak ada uji runtime, tidak ada Gradle/gradlew dijalankan** (dilarang aturan tim), tidak ada APK diinstal. Semua temuan di bawah ini dibuktikan dari kode yang dibaca; yang belum bisa dibuktikan ditandai **DUGAAN** di §7.

## Ringkasan

| Severity | Jumlah |
|---|---|
| Critical | 7 |
| Important | 9 |
| Minor | 4 |
| **Total** | **20** |

**Kesimpulan satu kalimat:** layar-layarnya sendiri sebagian besar sudah menangani state loading/error/empty dengan baik (terutama Home dan Search), **tetapi alur utama aplikasi saat ini tidak bisa diselesaikan** — ketuk lagu/artis/album/playlist berakhir di layar placeholder, layar Player/Lirik/Detail/Mood sudah ditulis tapi tidak pernah dipasang di navigasi, dan tidak ada satu pun UI favorit, unduhan, atau library.

**3 temuan terpenting:** (1) UX-01 — semua ketukan dari Home/Search berakhir di placeholder "segera hadir"; (2) UX-02 + UX-03 — ID lagu hilang di rute Player dan `PlayerScreen` mengimpor Coil 2 yang tidak ada di dependensi; (3) UX-04 — tidak ada UI favorit/unduhan/library sama sekali.

---

## 1. Alur utama end-to-end

Alur yang diuji: buka app → cari → putar → lirik → favorit → unduh.

| Langkah alur | Status | Bukti |
|---|---|---|
| Buka app → Beranda | ✅ Berfungsi (di kode) | `MainActivity.kt:64` startDestination `HOME`; `HomeScreen.kt:49-103` menangani Loading/Error/Empty/Success |
| Cari lagu | ✅ Berfungsi (di kode) | `SearchScreen.kt:52-162`, debounce 300 ms (`SearchViewModel.kt:60`) |
| Ketuk hasil → detail artis/album/playlist | ❌ **PUTUS** | `NavGraph.kt:89-100` ketiga rute menampilkan `PlaceholderScreen` |
| Ketuk lagu → Player | ❌ **PUTUS** | `NavGraph.kt:101-103` rute `PLAYER` menampilkan `PlaceholderScreen("Player")`; `PlayerScreen` tidak pernah diinstansiasi di mana pun (grep: hanya definisi + komentar) |
| Player → Lirik | ❌ **PUTUS** | `NavGraph.kt:104-106` rute `LYRICS` placeholder; `LyricsScreen` tidak pernah diinstansiasi |
| Favorit | ❌ **TIDAK ADA** | grep `favorit|favorite|library` di `ui/` + `MainActivity.kt` → 0 hasil |
| Unduh / resume unduhan | ❌ **TIDAK ADA** | grep `download|unduh` di `ui/` + `MainActivity.kt` → 0 hasil |
| Mood & Genre | ❌ **TIDAK TERJANGKAU** | `MoodsScreen` tidak punya rute di `NavGraph.kt` dan tidak ada tombol menuju ke sana dari layar mana pun |
| Kembali ke lagu yang sedang diputar dari Home/Search | ❌ **TIDAK ADA** | `MiniPlayer` tidak pernah dipakai (lihat UX-06); bottom bar hanya Beranda/Cari |

**Artinya:** dari 8 langkah alur, hanya 2 yang mencapai layar nyata. Pengguna yang membuka aplikasi hari ini hanya bisa melihat Beranda, mencari, lalu mentok di "… — segera hadir." (`NavGraph.kt:118`).

### Yang sudah bagus di alur (patut dipertahankan)

- **Home:** Loading memakai spinner (`HomeScreen.kt:50-55`), Error memakai pesan Indonesia + tombol "Coba lagi" (`:57-71`), Empty memakai pesan + tombol "Muat ulang" (`:73-92`).
- **HomeViewModel** mengecek `response.success == false` sebelum menampilkan Empty (`HomeViewModel.kt:49-54`) — komentar di `:46-48` menjelaskan jebakan yang dihindari (error API tampil sebagai Empty diam-diam).
- **Search:** debounce 300 ms + `collectLatest` membatalkan pencarian lama (`SearchViewModel.kt:77-88`), guard hasil basi `ensureActive()` (`:117`), state Idle/Loading/Error/Empty/Success lengkap (`SearchScreen.kt:75-161`), Empty menjelaskan filter aktif + tombol "Tampilkan Semua" (`:105-131`).
- **Lirik:** kosong **bukan** error — dibedakan eksplisit (`LyricsViewModel.kt` state `hasLyrics`; `LyricsScreen.kt:44-48` menampilkan "lirik tidak tersedia").
- **Detail (Album/Artis/Playlist/Moods):** pola Loading/Error/Empty/Success konsisten lewat helper bersama `LoadingState`/`ErrorState`/`EmptyState` (`ArtistScreen.kt:115-152`).

---

## 2. Temuan — Critical

### UX-01 — [Critical] Semua ketukan dari Home/Search berakhir di placeholder "segera hadir"

- **Bukti:** `NavGraph.kt:89-106` — rute `ARTIST`, `ALBUM`, `PLAYLIST`, `PLAYER`, `LYRICS` semuanya memanggil `PlaceholderScreen(...)`, bukan `ArtistScreen`/`AlbumScreen`/`PlaylistScreen`/`PlayerScreen`/`LyricsScreen`. Komentar di `NavGraph.kt:25-31` mengakui ini ("layarnya dibuat agen lain — sampai saat itu tampil placeholder sederhana"). Grep pemakaian `PlayerScreen|LyricsScreen|AlbumScreen|ArtistScreen|PlaylistScreen|MoodsScreen` di `app/src/main` hanya menemukan definisi dan referensi di komentar — **tidak ada satu pun call site**.
- **Dampak pengguna:** alur inti (lihat §1) putus total. Pengguna tidak bisa memutar lagu apa pun dari UI. Ini juga menggagalkan prioritas rating #1 (musik tidak mati di background — tidak ada musik yang bisa mulai), #2 (tap → suara <1 detik — tidak ada suara), dan #6 (lirik sinkron).
- **Perbaikan:** ganti kelima rute placeholder dengan layar nyata + ViewModel-nya (ikuti pola `HOME`/`SEARCH` di `NavGraph.kt:67-88`: `viewModel(factory = ...)` lalu composable layar). Hapus `PlaceholderScreen` setelah semua rute terpasang, atau sisakan hanya untuk rute yang memang belum ada layarnya.

### UX-02 — [Critical] ID lagu hilang di perjalanan ke Player: rute `PLAYER` tidak membawa argumen

- **Bukti:** `NavGraph.kt:35-39` — `PLAYER = "player"` tanpa `{id}`; `navigateToItem` (`:47-54`) mengarahkan semua item non-artis/album/playlist ke `Routes.PLAYER` tanpa menyertakan `item.id`. Sementara itu `PlayerViewModel` **wajib** menerima `songId` di constructor (`PlayerViewModel.kt:44-48`) dan `load(id)` memanggil `repository.audio(id)` (`:74-95`).
- **Dampak pengguna:** bahkan setelah UX-01 diperbaiki dengan memasang `PlayerScreen` begitu saja, player tidak tahu lagu mana yang harus dimuat — `songId` tidak punya sumber. Perbaikan UX-01 tanpa UX-02 tetap menghasilkan player kosong/gagal.
- **Perbaikan:** ubah rute menjadi `PLAYER = "player/{id}"` (plus `fun player(id: String)` seperti `artist()/album()/playlist()` di `NavGraph.kt:41-43`), kirim `item.id` dari `navigateToItem`, dan buat `PlayerViewModel` lewat `PlayerViewModelFactory` yang sudah ada (`PlayerViewModel.kt:184-196`). Hal yang sama berlaku untuk rute `LYRICS` — butuh `songId` + `artist` + `title` (`LyricsViewModel.kt:99-104`, ketiganya wajib karena kontrak API lirik menolak bila artist/title kosong).

### UX-03 — [Critical] `PlayerScreen` mengimpor Coil 2 yang tidak ada di dependensi (kemungkinan gagal compile)

- **Bukti:** `PlayerScreen.kt:23` — `import coil.compose.AsyncImage`. Satu-satunya dependensi Coil di proyek adalah `app/build.gradle.kts:78` — `implementation("io.coil-kt.coil3:coil-compose:3.0.4")`. Semua layar lain memakai `coil3.compose.AsyncImage` (`HomeScreen.kt:30`, `SearchScreen.kt:32`, `AlbumScreen.kt:23`, `ArtistScreen.kt:31`, `PlaylistScreen.kt:23`). Grep `coil` di seluruh `*.kts`/`*.toml` hanya menemukan baris coil3 tersebut — tidak ada dependensi Coil 2.
- **Dampak pengguna:** bila benar tidak ada Coil 2 di classpath, modul app gagal compile dan **tidak ada APK sama sekali**. Ini temuan paling berisiko di luar UX-01.
- **Bukti belum lengkap (jujur):** Gradle dilarang dijalankan oleh aturan tim, jadi kegagalan compile **belum dibuktikan dengan build**. Yang terbukti dari kode: impor dan dependensi tidak konsisten.
- **Perbaikan:** ganti `PlayerScreen.kt:23` menjadi `import coil3.compose.AsyncImage` (satu baris, sama seperti layar lain), lalu minta agen build menjalankan `./gradlew :app:compileDebugKotlin` untuk membuktikan.

### UX-04 — [Critical] Tidak ada UI favorit, unduhan, atau library di mana pun

- **Bukti:** grep case-insensitive `favorit|favorite|library|download|unduh|isFavorite|toggleFavorite` di `app/src/main/java/com/musictoday/ui/` dan `MainActivity.kt` → **0 hasil**. Tidak ada rute, tab, tombol, atau layar untuk ketiganya. Bottom nav hanya Beranda + Cari (`MainActivity.kt:48-83`).
- **Dampak pengguna:** dua langkah alur dari paket kerja ini (favorit → unduh) tidak ada. Lagu yang disukai tidak bisa disimpan; tidak ada unduhan offline; tidak ada tempat melihat lagu yang sudah diunduh. Prioritas rating #7 (unduhan bisa di-resume, tidak corrupt) **tidak bisa dinilai dari sisi UI** karena tidak ada permukaan UI-nya — status/progress/resume unduhan tidak terlihat pengguna. Repository/library di lapisan data (`data/local/`) ada, tapi tidak tersambung ke UI.
- **Perbaikan:** tambahkan tab/rute Library (Favorit + Unduhan + Riwayat, mengikuti tabel Room yang sudah ada di lapisan data), tombol favorit + tombol unduh di `PlayerScreen` dan di baris lagu, serta layar status unduhan dengan progress nyata dan tombol resume (bukan spinner).

### UX-05 — [Critical] `MoodsScreen` sudah jadi tapi tidak bisa dicapai pengguna

- **Bukti:** `MoodsScreen.kt` lengkap (grid 2 kolom, pilih mood → sections, loading sections, error sections). Tetapi: tidak ada rute `MOODS` di `NavGraph.kt:32-44`, tidak ada `composable(...)` untuknya (`:67-107`), dan tidak ada tombol/link ke sana dari `HomeScreen`, `SearchScreen`, atau `MainActivity`.
- **Dampak pengguna:** fitur discovery mood/genre (prioritas rating #8 — discovery pintar, dan bagian dari Home di APK asli: Chill/Commute/Energize) mati total padahal kodenya sudah ada. Pengguna tidak pernah menemukan jalan masuknya.
- **Perbaikan:** tambahkan rute `MOODS` + entry point yang terlihat — mis. section/chip "Mood & Genre" di `HomeScreen` atau tab ketiga di bottom nav.

### UX-06 — [Critical] `MiniPlayer` tidak pernah dipakai — tidak ada jalan kembali ke lagu yang sedang diputar

- **Bukti:** `MiniPlayer.kt:19-61` mendefinisikan bar mini-player (judul + artis + Putar/Jeda + `onClick` ke Player penuh). Grep `MiniPlayer(` di `app/src/main` → **0 call site**. `MainActivity.kt:34-35` — `Scaffold(bottomBar = { BottomNavBar(...) })` hanya berisi bottom nav, tanpa slot MiniPlayer.
- **Dampak pengguna:** begitu pengguna meninggalkan layar Player (mis. kembali ke Beranda untuk mencari lagu lain), tidak ada indikator lagu sedang diputar, tidak ada cara cepat kembali ke Player, dan tidak ada kontrol putar/jeda dari layar lain. Ini memperparah prioritas #1 (pengguna mengira musik mati/hilang saat pindah layar) — padahal service mungkin masih memutar.
- **Perbaikan:** pasang `MiniPlayer` di atas bottom nav di `MainActivity` (tampil hanya saat ada lagu aktif), hubungkan `onClick` → rute Player dan `onTogglePlayPause` → `PlayerRepository`. Perlu sumber state "lagu aktif" yang dibagikan (saat ini tiap ViewModel memegang state sendiri — lihat §7 DUGAAN).

### UX-07 — [Critical] Ketuk lagu tidak langsung memutar; tombol "Putar" juga tidak memberi respons langsung

- **Bukti:** `PlayerViewModel.load()` (`PlayerViewModel.kt:74-95`) hanya memanggil `repository.audio(id)` untuk mengambil judul/artis/durasi — **tidak memanggil `player.play()`**. Jadi alur yang benar pun (setelah UX-01/UX-02 diperbaiki) adalah: ketuk lagu → layar Player terbuka dalam keadaan diam → pengguna harus mengetuk "Putar" sekali lagi. Dan `togglePlayPause()` (`:104-121`) baru mengubah `isPlaying = true` **setelah** `player.play()` (blocking, lewat bridge Rust di `Dispatchers.IO`) selesai — tidak ada state "sedang memulai" di antaranya.
- **Dampak pengguna:** melanggar langsung prioritas rating #2 (lagu mulai <1 detik setelah tap). Dua ketukan untuk satu lagu + jeda diam sebelum tombol berubah adalah pola "tap → diam" yang paling merusak kesan cepat — padahal "cepat" adalah klaim utama MusicToday.
- **Perbaikan:** (a) `load(id)` otomatis memanggil `player.play(id)` setelah info lagu didapat (atau langsung saat layar dibuka), dengan `isLoading`/indikator "Memulai…" sementara; (b) `togglePlayPause()` set `isPlaying` optimistis **sebelum** `await play()` dan kembalikan bila gagal (error sudah ada: `:117-120`).

---

## 3. Temuan — Important

### UX-08 — [Important] Search tidak mengecek `success=false` — API error bisa tampil sebagai "Tidak ada hasil"

- **Bukti:** `SearchResponse` punya field `success` (binding hasil generate `musictoday_core.kt:2558-2566`). `SearchViewModel.search()` (`SearchViewModel.kt:110-123`) langsung memakai `topResult`/`results` tanpa mengecek `success` — berbeda dengan `HomeViewModel.kt:49-54` yang mengecek dan menampilkan Error. Bila API mengembalikan `success=false` + hasil kosong, pengguna melihat Empty "Tidak ada hasil untuk …" (`SearchScreen.kt:114-119`) — pesan yang salah: masalahnya koneksi/API, bukan kata kunci. Bila `success=false` + hasil terisi (sisa cache?), pengguna melihat Success seolah semuanya normal.
- **Perbaikan:** tambahkan guard yang sama seperti Home: `if (!response.success) → Error("Pencarian gagal. Periksa koneksi internet, lalu coba lagi.")`.

### UX-09 — [Important] Player tanpa progress/seek bar, antrean, shuffle, repeat — dan tombol Sebelumnya/Berikutnya/Lirik default-nya no-op

- **Bukti:** grep `Slider|seekTo|shuffle|repeat|antrean|Queue` di `PlayerScreen.kt` + `PlayerViewModel.kt` → tidak ada (hanya komentar). `PlayerScreen` menampilkan judul/artis/durasi statis + tombol Sebelumnya/Putar/Berikutnya/Lirik + sleep timer (`PlayerScreen.kt:100-149`). `onPrevious`/`onNext`/`onShowLyrics` semuanya default `{}` (`PlayerScreen.kt:40-43`) — ditekan tanpa callback dari pemanggil = diam, tanpa pesan. `PlayerViewModel` punya `next()` (`:123-141`) dan `previous()` (`:151-166`) yang menunggu id lagu dari pemanggil — tidak ada antrean di lapisan UI yang memasok id itu.
- **Dampak pengguna:** pengguna tidak bisa menggeser posisi lagu, tidak tahu lagu sudah berjalan berapa lama, tidak bisa melihat/mengubah antrean, dan tombol navigasi lagu mati bila pemanggil lupa memasok callback (saat ini tidak ada pemanggil sama sekali).
- **Perbaikan:** tambahkan Slider posisi + waktu berjalan/sisa (butuh posisi playback berkala dari service — saat ini tidak ada aliran posisi ke UI selain parameter `LyricsScreen`), tampilkan antrean, dan buat `onPrevious`/`onNext`/`onShowLyrics` parameter wajib (tanpa default `{}`) supaya ketiadaan callback ketahuan saat compile, bukan diam saat runtime.

### UX-10 — [Important] Lirik: baris aktif tidak di-scroll otomatis, error tanpa tombol coba lagi, tanpa tombol kembali

- **Bukti:** `LyricsScreen.kt:61-72` — `LazyColumn` tanpa `LazyListState` dan tanpa `scrollToItem`/auto-scroll; baris aktif hanya dibedakan tebal + warna (`:63-70`). `LaunchedEffect(positionMs)` (`:38-40`) hanya memperbarui `activeIndex` — layar tidak mengikuti. State error hanya teks merah (`:50-53`), tanpa tombol retry padahal `LyricsViewModel.load()` bersifat publik dan bisa dipanggil ulang. Tidak ada `onBack`/tombol kembali di layar ini (bandingkan layar detail yang semuanya punya "← Kembali").
- **Dampak pengguna:** pada lagu panjang, baris yang sedang dinyanyikan akan keluar dari layar dan pengguna harus scroll manual — ini menggagalkan prioritas #6 (lirik yang benar-benar sinkron, yang dipamerkan situs asli sebagai "ketuk artwork untuk lirik yang bergerak mengikuti lagu"). Saat lirik gagal dimuat, pengguna mentok tanpa jalan keluar selain keluar layar.
- **Perbaikan:** tambahkan `LazyListState` + `scrollToItem(activeIndex)` saat `activeIndex` berubah (dengan toleransi agar tidak merebut scroll saat pengguna sedang membaca manual); tambahkan tombol "Coba lagi" pada state error; tambahkan tombol kembali.

### UX-11 — [Important] Pesan error layar detail membocorkan teks exception mentah ke pengguna

- **Bukti:** `AlbumViewModel.kt:61`, `ArtistViewModel.kt:64`, `PlaylistViewModel.kt:61`, `MoodsViewModel.kt:64,85` — semuanya membentuk pesan `"Gagal memuat …: ${e.message ?: ...}"`. Berbeda dengan Home/Search/Player/Lyrics yang memakai pesan Indonesia generik yang tetap (`HomeViewModel.kt:51,64`; `SearchViewModel.kt:130`; `PlayerViewModel.kt:96`).
- **Dampak pengguna:** pengguna bisa melihat teks teknis/Inggris dari exception (mis. pesan HTTP/bridge) yang tidak bisa mereka tindaklanjuti; inkonsisten dengan layar lain.
- **Perbaikan:** samakan dengan pola Home/Search: pesan generik Indonesia di UI, dan log `e.message` ke Logcat saja.

### UX-12 — [Important] Error saat memuat section mood tidak ada tombol coba lagi

- **Bukti:** `MoodsScreen.kt:109-121` — bila `repository.mood(id)` gagal setelah mood dipilih, error hanya ditampilkan sebagai `Text` merah di bawah grid; tidak ada tombol retry. `ErrorState` (dengan tombol "Coba lagi") hanya dipakai bila daftar mood-nya sendiri kosong (`MoodsScreen.kt:54-60`). `MoodsViewModel.retry()` (`MoodsViewModel.kt:100-106`) sudah memuat ulang mood terpilih — tinggal disambungkan.
- **Perbaikan:** tampilkan tombol "Coba lagi" di samping/di bawah pesan error section yang memanggil `viewModel.retry()` (atau `selectMood(selectedMood)`).

### UX-13 — [Important] Semua thumbnail tanpa placeholder/error — gambar gagal = kotak kosong

- **Bukti:** tidak ada `AsyncImage` di `ui/` yang memakai parameter `placeholder`/`error` (grep: 0 hasil; satu-satunya "placeholder" yang muncul adalah placeholder teks di kolom cari). `HomeScreen.kt:141-148` (kotak 120dp kosong bila gambar gagal), `SearchScreen.kt:191-198` (56dp), `AlbumScreen.kt:56-64` (bila `thumb == null`, tidak ada gambar sama sekali — kolom teks bergeser), `ArtistScreen.kt:55-60` (`MusicItemRow`: bila thumb null → `Spacer(48.dp)` kosong).
- **Dampak pengguna:** di jaringan lemah (segmen HP kentang, prioritas #2/#4) daftar lagu bisa tampil sebagai deretan kotak abu-abu kosong tanpa judul visual; pengguna tidak tahu apakah gambar sedang memuat atau gagal.
- **Perbaikan:** tambahkan `placeholder` (warna/skimmer) dan `error` (ikon/gambar fallback) pada semua `AsyncImage`, serta placeholder cover bila `thumb == null` di layar detail (jangan hilangkan ruang gambar).

### UX-14 — [Important] Player: loading hanya teks "Memuat…" tanpa spinner; error tanpa tombol coba lagi

- **Bukti:** `PlayerScreen.kt:51-57` — saat `isLoading`, seluruh layar diganti `Box` berisi `Text("Memuat…")` (tanpa `CircularProgressIndicator`, berbeda dengan semua layar lain yang memakai spinner + teks, mis. `ArtistScreen.kt:130-137`). Error ditampilkan sebagai teks merah di atas konten (`PlayerScreen.kt:73-79`) tanpa tombol retry, padahal `PlayerViewModel.load()` (`PlayerViewModel.kt:74`) bisa dipanggil ulang.
- **Perbaikan:** samakan dengan pola layar lain: spinner + teks "Memuat lagu…", dan tombol "Coba lagi" pada error yang memanggil `viewModel.load(currentSongId)`.

### UX-15 — [Important] Search tanpa tombol cari di keyboard, tanpa tombol hapus, tanpa riwayat/saran

- **Bukti:** `SearchScreen.kt:53-61` — `OutlinedTextField` tanpa `keyboardOptions` (`imeAction = Search`), tanpa `keyboardActions` (tombol cari di keyboard tidak memicu apa-apa; pencarian hanya terjadi lewat debounce ketikan), tanpa trailing icon hapus. Tidak ada riwayat pencarian lokal atau saran di kode Search mana pun (grep `history|riwayat|suggestion|saran` di `ui/search/` → 0 hasil).
- **Dampak pengguna:** pengguna keyboard (terutama yang mengetik lalu menekan "Cari") tidak mendapat respons yang diharapkan; menghapus query panjang harus menekan backspace berulang kali; tidak ada jalan pintas ke pencarian sebelumnya. Ini melemahkan prioritas #8 (pencarian & discovery pintar — riwayat lokal dan "karena kamu mendengarkan X" disebut eksplisit di RATING-ANALYSIS.md §5 #8).
- **Perbaikan:** tambahkan `imeAction = Search` + aksi submit (picu pencarian segera, lewati debounce), tombol hapus (X) saat query tidak kosong, dan riwayat pencarian lokal (Room sudah ada di lapisan data) di bawah kolom cari saat Idle.

### UX-16 — [Important] Bottom nav hanya 2 tab teks tanpa ikon, dan selalu tampil di semua layar

- **Bukti:** `MainActivity.kt:48-83` — hanya "Beranda" dan "Cari", berupa `TextButton` teks saja tanpa ikon dan tanpa indikator terpilih selain warna teks (`MainActivity.kt:86-104`). `Scaffold(bottomBar = ...)` di `:34-35` tidak bersyarat — bar tampil juga di layar Player/Lirik/Detail (layar yang seharusnya imersif). Tidak ada tab Library/Favorit/Unduhan (terkait UX-04).
- **Dampak pengguna:** navigasi utama sulit dipindai sekilas (teks saja, tanpa ikon), dan bar bawah memakan ruang di layar Player yang butuh ruang untuk cover + kontrol. Target sentuh tiap tab memang lebar (`weight(1f)`) — itu sudah benar.
- **Perbaikan:** pakai `NavigationBar` + `NavigationBarItem` Material3 dengan ikon + label (tanpa dependensi baru — ikon bisa dari `androidx.compose.material.icons`), sembunyikan bottom bar (atau ganti dengan MiniPlayer) saat di rute Player/Lyrics, dan tambahkan tab Library.

---

## 4. Temuan — Minor

### UX-17 — [Minor] `SearchViewModel.retry()` berjalan di luar aliran `collectLatest` — berisiko menimpa hasil terbaru dengan hasil basi

- **Bukti:** `SearchViewModel.kt:102-108` — `retry()` meluncurkan coroutine sendiri yang memanggil `search()` langsung, sementara pencarian normal berjalan lewat `collectLatest` (`:77-88`) yang membatalkan pencarian lama saat query berubah. Dua pemanggilan `search()` bisa berjalan bersamaan dan penulis state terakhir yang menang bisa jadi yang basi. (Berbeda dengan Home yang `retry()`-nya memanggil `load()` yang memang satu-satunya jalur muat.)
- **Perbaikan:** picu ulang lewat aliran yang sama (mis. `MutableSharedFlow` pemicu retry yang digabung ke `combine`), atau batalkan pencarian berjalan sebelum retry.

### UX-18 — [Minor] State Empty di layar detail tanpa tombol apa pun

- **Bukti:** `EmptyState` (`ArtistScreen.kt:146-152`) hanya menampilkan teks — dipakai Album (`AlbumScreen.kt:45`), Artis, Playlist. Berbeda dengan Home yang Empty-nya punya tombol "Muat ulang" (`HomeScreen.kt:73-92`). Bila Empty bersifat sementara (API mengembalikan 0 track sesaat), pengguna hanya bisa menekan "← Kembali".
- **Perbaikan:** tambahkan tombol "Muat ulang" pada `EmptyState` (opsional `onRetry`), atau biarkan bila Empty dijamin permanen — putuskan dan dokumentasikan.

### UX-19 — [Minor] Filter Album/Artis/Playlist belum teruji live (dicatat di kode sendiri)

- **Bukti:** komentar `SearchViewModel.kt:32-35` — "hanya `songs` yang teruji live (docs/API-CONTRACT.md); `albums`/`artists`/`playlists` mengikuti pola penamaan yang sama dan perlu diprove saat pengujian manual."
- **Dampak pengguna:** chip filter bisa diam-diam mengembalikan hasil kosong/salah untuk 3 dari 5 filter.
- **Perbaikan:** uji manual keempat nilai `apiValue` (`SearchFilter`, `SearchViewModel.kt:36-42`) sebelum rilis; bila ada yang tidak didukung API, sembunyikan chip-nya sementara dengan catatan.

### UX-20 — [Minor] Sleep timer tanpa hitung mundur

- **Bukti:** `PlayerScreen.kt:143-149` — setelah timer disetel hanya tampil teks statis "Timer tidur aktif: N menit"; tidak ada sisa waktu berjalan. `PlayerViewModel.setSleepTimer` (`PlayerViewModel.kt:174-180`) tidak mengekspos sisa waktu.
- **Perbaikan:** tampilkan hitung mundur (mis. "Berhenti dalam 13:42") atau setidaknya jam berakhir; ini juga membantu membuktikan prioritas #9 (sleep timer benar-benar melepas service).

---

## 5. Per layar: state loading/error/empty & tombol mati

| Layar | Loading | Error + retry | Empty | Tombol yang tidak berfungsi / callback hilang |
|---|---|---|---|---|
| Home | ✅ spinner | ✅ pesan + "Coba lagi" | ✅ pesan + "Muat ulang" | Ketuk item lagu/artis/album/playlist → placeholder (UX-01) |
| Search | ✅ spinner | ✅ pesan + "Coba lagi" | ✅ pesan + "Tampilkan Semua" | Ketuk item → placeholder (UX-01); tombol cari keyboard tidak ada (UX-15) |
| Album | ✅ spinner + teks | ✅ pesan + retry | ✅ teks saja (tanpa retry, UX-18) | Ketuk track → `onPlaySong` tidak pernah disambungkan (tidak ada pemanggil); tidak ada tombol favorit/unduh |
| Artis | ✅ spinner + teks | ✅ pesan + retry | ✅ teks saja (UX-18) | Ketuk item → `onItemClick` tidak pernah disambungkan |
| Playlist | ✅ spinner + teks | ✅ pesan + retry | ✅ teks saja (UX-18) | Ketuk track → `onPlaySong` tidak pernah disambungkan |
| Moods | ✅ spinner | ⚠️ retry hanya bila daftar mood kosong; error section tanpa retry (UX-12) | ✅ teks | Layar tidak terjangkau sama sekali (UX-05) |
| Player | ⚠️ teks "Memuat…" tanpa spinner (UX-14) | ⚠️ teks saja, tanpa retry (UX-14) | n/a | Sebelumnya/Berikutnya/Lirik default no-op (UX-09); tanpa seek/antrean (UX-09); tidak autoplay (UX-07); layar tidak terpasang (UX-01) |
| Lirik | ⚠️ teks "Memuat lirik…" tanpa spinner | ⚠️ teks saja, tanpa retry (UX-10) | ✅ "lirik tidak tersedia" | Tanpa tombol kembali; tanpa auto-scroll (UX-10); layar tidak terpasang (UX-01) |
| MiniPlayer | n/a | n/a | n/a | Tidak pernah dipakai (UX-06) |
| Bottom nav | n/a | n/a | n/a | Hanya 2 tab teks (UX-16); tanpa tab Library (UX-04) |

**Tidak ada layar kosong tanpa keterangan** — semua state Loading/Error/Empty menampilkan teks/spinner. Masalahnya bukan layar kosong, melainkan layar yang tidak terjangkau (placeholder) dan tombol yang diam.

---

## 6. Umpan balik pengguna (respons tap & pesan error)

| Pertanyaan | Jawaban dari kode |
|---|---|
| Apakah tap memberi respons langsung? | **Sebagian tidak.** Ketuk lagu → placeholder statis (UX-01). Ketuk "Putar" → `isPlaying` baru berubah setelah `play()` blocking selesai (UX-07). Ketuk Sebelumnya/Berikutnya/Lirik tanpa callback → diam total (UX-09). Ketuk mood → ada: `isSectionsLoading` menampilkan spinner (`MoodsScreen.kt:97-107`). Ketuk chip filter → ada: state Loading tampil (`SearchViewModel.kt:111`). Ketuk "Coba lagi" → ada: state kembali Loading. |
| Apakah error API ditampilkan sebagai pesan + coba lagi? | **Ya di Home/Search/Detail/Moods (daftar), tidak di Player/Lirik.** Home (`HomeScreen.kt:57-71`), Search (`SearchScreen.kt:85-99`), Album/Artis/Playlist (`ErrorState`, `ArtistScreen.kt:130-137`), Moods-daftar (`MoodsScreen.kt:54-60`) — semuanya pesan + tombol. Player (`PlayerScreen.kt:73-79`) dan Lirik (`LyricsScreen.kt:50-53`) — pesan saja. Error section mood (`MoodsScreen.kt:109-121`) — pesan saja. |
| Apakah pesan error bisa ditindaklanjuti pengguna? | **Tidak selalu.** Pesan detail membocorkan `e.message` mentah (UX-11). Pesan Search saat `success=false` bisa menyesatkan (UX-08). |
| Apakah ada loading state saat operasi berjalan? | **Ya, kecuali Player/Lirik** yang memakai teks polos tanpa spinner (UX-14, UX-10). |

---

## 7. DUGAAN (tanpa bukti kode — perlu verifikasi, bukan temuan)

1. **DUGAAN — Tidak ada sumber state "lagu sedang diputar" yang dibagikan antar layar.** Tiap ViewModel memegang state sendiri (`PlayerViewModel` punya `isPlaying`, `MiniPlayer` menerima semuanya sebagai parameter). Bila `MiniPlayer` dipasang di `MainActivity`, kemungkinan butuh state holder bersama (mis. mengamati `PlayerRepository`/service). Belum dibuktikan karena `PlayerRepository`/`PlaybackService` di luar ruang lingkup review ini.
2. **DUGAAN — Lirik plain (tidak sinkron) tidak pernah tampil.** `RustMusicRepository.lyrics()` (`MusicRepository.kt:162-166`) hanya mem-parse `syncedLyrics`; bila lagu hanya punya lirik biasa, UI menampilkan "lirik tidak tersedia" padahal teks lirik mungkin ada di respons bridge. Belum dibuktikan karena field respons bridge (`plainLyrics`?) tidak diperiksa dalam review ini — perlu cek agen data.
3. **DUGAAN — Musik tetap/mati di background tidak bisa dinilai dari UI.** Prioritas #1 bergantung pada `PlaybackService` + foreground service + battery optimization, semuanya di luar file UI yang direview. Yang bisa dikatakan dari UI: tidak ada panduan dalam aplikasi untuk menonaktifkan battery optimization dan tidak ada indikator background di UI mana pun.
4. **DUGAAN — Waktu tap → suara <1 detik (prioritas #2) tidak bisa dibuktikan dari kode UI saja.** Yang terbukti menghambat: tidak ada autoplay (UX-07) dan `play()` blocking sebelum `isPlaying` berubah. Angka sebenarnya butuh uji manual Task 6.

---

## 8. Pemetaan ke 10 prioritas RATING-ANALYSIS.md

| # Prioritas | Status dari sisi UX |
|---|---|
| #1 Musik tidak mati di background | ❌ Tidak bisa dicapai/dinilai — tidak ada alur putar; tidak ada panduan battery optimization di UI |
| #2 Lagu mulai <1 detik setelah tap | ❌ Gagal di UI — tidak ada autoplay, feedback tertunda (UX-07), alur putus (UX-01) |
| #3 APK ≤5 MB, RAM <100 MB | — Di luar ruang lingkup UI (Task 6) |
| #4 Unduhan Opus 71 kbps default | ❌ Tidak ada UI unduhan sama sekali (UX-04) |
| #5 Jalur cadangan saat proxy mati | ❌ Tidak ada penanda "mode cadangan" di UI mana pun; error hanya "periksa koneksi" |
| #6 Lirik benar-benar sinkron | ❌ Layar lirik tidak terpasang; tanpa auto-scroll (UX-10); DUGAAN plain-lyrics (§7.2) |
| #7 Unduhan bisa di-resume | ❌ Tidak ada UI unduhan (UX-04) |
| #8 Pencarian/discovery pintar | ⚠️ Sebagian — Search bagus (debounce, topResult, filter), tapi tanpa riwayat/saran (UX-15) dan Moods tidak terjangkau (UX-05) |
| #9 Baterai | ⚠️ Sleep timer ada di UI tapi tanpa hitung mundur (UX-20) |
| #10 Dirawat + kanal feedback | ❌ Tidak ada nomor versi/changelog/tombol "Laporkan masalah" di UI mana pun |

---

## 9. Urutan perbaikan yang disarankan

1. **UX-03** (1 baris) + minta agen build membuktikan compile — tanpa ini tidak ada APK.
2. **UX-01 + UX-02** — pasang layar nyata di NavGraph dengan argumen id; ini membuka seluruh alur.
3. **UX-07** — autoplay saat Player dibuka + feedback optimistis pada tombol Putar.
4. **UX-06 + UX-05** — pasang MiniPlayer di MainActivity; beri rute + entry point untuk Moods.
5. **UX-04** — Library + tombol favorit/unduh + status unduhan (pekerjaan terbesar; bisa dipecah per agen).
6. **UX-08 s.d. UX-16** — perbaikan Important (kebanyakan kecil, per layar).
7. **UX-17 s.d. UX-20** — Minor, bisa masuk revision round berikutnya.

---

## Lampiran — file yang dibaca

`MainActivity.kt`; `ui/navigation/NavGraph.kt`; `ui/home/HomeScreen.kt`, `HomeViewModel.kt`; `ui/search/SearchScreen.kt`, `SearchViewModel.kt`; `ui/detail/AlbumScreen.kt`, `AlbumViewModel.kt`, `ArtistScreen.kt`, `ArtistViewModel.kt`, `MoodsScreen.kt`, `MoodsViewModel.kt`, `PlaylistScreen.kt`, `PlaylistViewModel.kt`; `ui/player/PlayerScreen.kt`, `PlayerViewModel.kt`, `LyricsScreen.kt`, `LyricsViewModel.kt`, `MiniPlayer.kt`; `docs/analysis/RATING-ANALYSIS.md`; pendukung: `app/build.gradle.kts:78`, `data/MusicRepository.kt:100-175`, binding `musictoday_core.kt:2218-2224, 2558-2566`.
