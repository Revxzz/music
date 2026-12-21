# Review Copy Bahasa Indonesia — MusicToday Rebuild

- **Agen:** U3 — UX (review copy Bahasa Indonesia)
- **Tanggal:** 21 Desember 2026 (01:51 WIB)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Ruang lingkup:** semua teks yang tampil ke pengguna dari kode Kotlin di `app/src/main` (label tombol, judul layar, empty state, pesan error, banner, sleep timer, status unduhan, contentDescription) + `app/src/main/res/values/strings.xml` + string error dari `PlayerRepository` yang diteruskan ke UI. String dari API (judul lagu, nama artis/album/playlist, deskripsi, nama mood, judul section Home) **tidak dinilai** — itu data, bukan copy aplikasi.
- **Metode:** baca-saja (grep string literal + baca 12 file UI, 5 ViewModel, `PlayerRepository`, `MainActivity`, `NavGraph`). **Tidak ada Gradle/gradlew dijalankan, tidak ada kode diubah, tidak ada commit.** Tidak ada uji runtime — semua temuan dibuktikan dari kode yang dibaca.
- **Catatan posisi:** laporan ini hanya soal **teks**. Temuan alur/navigasi/fungsi sudah dicakup `docs/analysis/UX-REVIEW.md` (agen #19) dan tidak diulang di sini, kecuali bila bersinggungan dengan teks.

## Ringkasan eksekutif

Copy aplikasi **sebagian besar sudah Bahasa Indonesia dan konsisten pada istilah inti** ("Putar"/"Jeda", "Unduhan" bukan "Download", "Coba lagi", "← Kembali" di 5 tempat). Masalah terbesar bukan ejaan, melainkan tiga hal:

1. **Satu kebocoran data teknis ke layar:** baris unduhan menampilkan ID lagu mentah (`songId`, mis. kode video YouTube) sebagai "judul" lagu.
2. **Pesan error membocorkan `e.message` mentah** di 8 tempat (Album/Artis/Playlist/Moods/Library) — pengguna bisa melihat teks Inggris/teknis yang tidak bisa ditindaklanjuti.
3. **Sisa bahasa Inggris pada nama produk/layar:** "Library" (judul + tab bawah + 2 pesan error) dan "Mood & Genre" / "Playlist" yang belum diputuskan statusnya sebagai istilah serapan vs istilah Indonesia.

| Severity | Jumlah | Arti |
|---|---|---|
| Critical | 3 | Teks menyesatkan / membocorkan data teknis ke pengguna |
| Important | 12 | Inkonsistensi istilah, pesan error kurang membantu, teks Inggris |
| Minor | 10 | Tanda baca, singkatan, kejelasan kecil |
| **Total** | **25** | |

**Yang sudah baik (jangan diubah):** "Putar"/"Jeda" konsisten di Player + MiniPlayer; "Unduh/Unduhan" konsisten (tidak ada "Download" di UI); "Coba lagi" konsisten di semua error state; pola error generik Home/Search/Player ("Gagal … Periksa koneksi internet, lalu coba lagi.") sudah benar dan bisa ditindaklanjuti; empty state spesifik per layar ("Album ini belum berisi lagu.", "Tidak ada playlist untuk mood ini."); "Jelajahi" / "Tangga Lagu" / "Hasil teratas" / "Daftar lagu" berbahasa Indonesia yang natural.

---

## 1. Inventaris lengkap string yang tampil ke pengguna

Total ±70 string berbeda di 12 file UI + 5 ViewModel + `PlayerRepository`. Tabel ini adalah hasil grep lengkap (bukan sampel).

### 1.1 Navigasi & kerangka (`MainActivity.kt`, `NavGraph.kt`)

| String | Lokasi | Nilai |
|---|---|---|
| Tab bawah | `MainActivity.kt:259` | "Beranda" ✅ |
| Tab bawah | `MainActivity.kt:272` | "Cari" ✅ |
| Tab bawah | `MainActivity.kt:285` | "Library" ⚠️ Inggris (COPY-03) |
| Tombol kembali | `NavGraph.kt:152` (+ Album/Artis/Playlist/Moods `…:44-45,186`) | "← Kembali" ✅ konsisten 5 tempat |

### 1.2 Beranda (`HomeScreen.kt`, `HomeViewModel.kt`)

| String | Lokasi | Nilai |
|---|---|---|
| Banner mode cadangan | `HomeScreen.kt:78` | "Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas" ⚠️ (COPY-14) |
| Error | `HomeViewModel.kt:87,107` | "Gagal memuat Beranda. Periksa koneksi internet, lalu coba lagi." ✅ |
| Tombol error | `HomeScreen.kt:113` | "Coba lagi" ✅ |
| Empty | `HomeScreen.kt:130` | "Belum ada musik untuk ditampilkan." ✅ |
| Tombol empty | `HomeScreen.kt:134` | "Muat ulang" ⚠️ (COPY-11) |
| Grup section | `HomeScreen.kt:151,157` | "Jelajahi" / "Tangga Lagu" ✅ |

### 1.3 Pencarian (`SearchScreen.kt`, `SearchViewModel.kt`)

| String | Lokasi | Nilai |
|---|---|---|
| Placeholder kolom cari | `SearchScreen.kt:62` | "Cari lagu, artis, album..." ⚠️ (COPY-08) |
| Chip filter | `SearchViewModel.kt:37-41` | "Semua" / "Lagu" / "Album" / "Artis" / "Playlist" ⚠️ (COPY-13) |
| Idle | `SearchScreen.kt:82` | "Ketik untuk mulai mencari." ✅ |
| Error | `SearchViewModel.kt:130` | "Pencarian gagal. Periksa koneksi internet, lalu coba lagi." ✅ |
| Tombol error | `SearchScreen.kt:102` | "Coba lagi" ✅ |
| Empty (filter Semua) | `SearchScreen.kt:121` | "Tidak ada hasil untuk \"…\"." ✅ |
| Empty (filter spesifik) | `SearchScreen.kt:123` | "Tidak ada ${label.lowercase()} untuk \"…\"." ✅ (catatan COPY-22) |
| Saran empty | `SearchScreen.kt:128` | "Coba ubah filter atau kata kunci." ✅ |
| Tombol empty | `SearchScreen.kt:133` | "Tampilkan Semua" ✅ |
| Judul hasil | `SearchScreen.kt:154` | "Hasil teratas" ✅ |

### 1.4 Player & MiniPlayer (`PlayerScreen.kt`, `PlayerViewModel.kt`, `MiniPlayer.kt`, `PlayerRepository.kt`)

| String | Lokasi | Nilai |
|---|---|---|
| Loading | `PlayerScreen.kt:59` | "Memuat…" ⚠️ (COPY-04) |
| contentDescription cover | `PlayerScreen.kt:87` | "Sampul album" ✅ |
| Placeholder cover | `PlayerScreen.kt:96` | "Tidak ada sampul" ✅ (minor COPY-19) |
| Kontrol | `PlayerScreen.kt:114,117,120` | "Sebelumnya" / "Putar"/"Jeda" / "Berikutnya" ✅ |
| Shuffle | `PlayerScreen.kt:131` | "Acak: Aktif" / "Acak: Mati" ⚠️ (COPY-07) |
| Repeat | `PlayerScreen.kt:142-144` | "Ulang: Mati" / "Ulang: Semua" / "Ulang: Satu" ⚠️ (COPY-07) |
| Tombol lirik | `PlayerScreen.kt:156` | "Lirik" ✅ |
| Judul sleep timer | `PlayerScreen.kt:160` | "Timer tidur" ✅ |
| Opsi timer | `PlayerScreen.kt:168` | "15 mnt" / "30 mnt" / "60 mnt" ⚠️ (COPY-18) |
| Matikan timer | `PlayerScreen.kt:178` | "Matikan" ⚠️ (COPY-21) |
| Status timer | `PlayerScreen.kt:182` | "Timer tidur aktif: $it menit" ⚠️ (COPY-17) |
| Fallback judul/artis | `MiniPlayer.kt:50,56`, `PlayerViewModel.kt:310,331-332` | "Judul tidak diketahui" / "Artis tidak diketahui" ✅ |
| Error muat lagu | `PlayerViewModel.kt:348` | "Gagal memuat lagu. Periksa koneksi lalu coba lagi." ⚠️ (COPY-06) |
| Error putar (fallback) | `PlayerViewModel.kt:395,421` | "Gagal memutar lagu. Coba lagi." ✅ |
| Error next/prev | `PlayerViewModel.kt:444,543,570,622` | "Gagal memutar lagu berikutnya/sebelumnya. Coba lagi." ✅ |
| Error playback (repo) | `PlayerRepository.kt:236-239` | "Gagal memutar lagu. Periksa koneksi internet lalu coba lagi." / "Lagu tidak bisa diputar saat ini. Coba lagi nanti." / "Gagal memutar lagu. Coba lagi." ⚠️ (COPY-06, koma) |

### 1.5 Lirik (`LyricsScreen.kt`, `LyricsViewModel.kt`)

| String | Lokasi | Nilai |
|---|---|---|
| Judul | `LyricsScreen.kt:88` | "Lirik" ✅ |
| Loading | `LyricsScreen.kt:92` | "Memuat lirik…" ✅ (tanpa spinner — lih. UX-10/UX-14) |
| Empty | `LyricsScreen.kt:102` | "lirik tidak tersedia" ⚠️ (COPY-05) |
| Error | `LyricsViewModel.kt:164` | "Gagal memuat lirik. Coba lagi nanti." ⚠️ (COPY-05) |

### 1.6 Detail: Album / Artis / Playlist (`AlbumScreen.kt`, `ArtistScreen.kt`, `PlaylistScreen.kt`, ViewModel masing-masing)

| String | Lokasi | Nilai |
|---|---|---|
| Loading | `AlbumScreen.kt:47`, `ArtistScreen.kt:189`, `PlaylistScreen.kt:47` | "Memuat album… / artis… / playlist…" ✅ |
| Empty | `AlbumScreen.kt:49`, `PlaylistScreen.kt:49` | "Album/Playlist ini belum berisi lagu." ✅ |
| Empty | `ArtistScreen.kt:191` | "Belum ada lagu atau album untuk artis ini." ✅ |
| contentDescription | `AlbumScreen.kt:66`, `PlaylistScreen.kt:66` | "Cover ${…}" ⚠️ (COPY-10) |
| contentDescription | `ArtistScreen.kt:204` | "Foto ${artist.name}" ✅ |
| Meta jumlah lagu | `AlbumScreen.kt:80`, `PlaylistScreen.kt:82` | "${trackCount} lagu" ✅ |
| Judul daftar | `AlbumScreen.kt:100`, `PlaylistScreen.kt:102` | "Daftar lagu" ✅ |
| Jumlah pelanggan | `ArtistScreen.kt:215` | "${it} pelanggan" ⚠️ (COPY-09) |
| Error (bocor `e.message`) | `AlbumViewModel.kt:61`, `ArtistViewModel.kt:77`, `PlaylistViewModel.kt:61` | "Gagal memuat album/artis/playlist: ${e.message …}" ⚠️ (COPY-02) |

### 1.7 Mood & Genre (`MoodsScreen.kt`, `MoodsViewModel.kt`)

| String | Lokasi | Nilai |
|---|---|---|
| Judul | `MoodsScreen.kt:67` | "Mood & Genre" ⚠️ (COPY-12) |
| Loading | `MoodsScreen.kt:48` | "Memuat mood…" ✅ |
| Empty | `MoodsScreen.kt:52` | "Belum ada mood untuk ditampilkan." ✅ |
| Empty section | `MoodsScreen.kt:128` | "Tidak ada playlist untuk mood ini." ✅ |
| Error (bocor `e.message`) | `MoodsViewModel.kt:64,85-86` | "Gagal memuat mood…: ${e.message …}" ⚠️ (COPY-02) |

### 1.8 Library (`LibraryScreen.kt`, `LibraryViewModel.kt`)

| String | Lokasi | Nilai |
|---|---|---|
| Judul | `LibraryScreen.kt:70` | "Library" ⚠️ Inggris (COPY-03) |
| Loading | `LibraryScreen.kt:75` | "Memuat library…" ⚠️ Inggris (COPY-03) |
| Seksi | `LibraryScreen.kt:85,101,112,120` | "Favorit" / "Unduhan" / "Riwayat" / "Playlist" ✅ kecuali "Playlist" (COPY-13) |
| Empty seksi | `LibraryScreen.kt:87,103,114,122` | "Belum ada favorit / unduhan / riwayat / playlist" ⚠️ tanpa titik (COPY-19) |
| Tombol hapus | `LibraryScreen.kt:95,329` | "Hapus" ✅ (catatan COPY-16) |
| Tombol error | `LibraryScreen.kt:172` | "Coba lagi" ✅ |
| Status unduhan | `LibraryScreen.kt:247-251` | "Menunggu" / "Mengunduh ${progress}%" / "Selesai" / "Gagal" / "Dibatalkan" ✅ |
| Status tak dikenal | `LibraryScreen.kt:252` | `else -> download.status` (mentah) ⚠️ (COPY-15) |
| Judul baris unduhan | `LibraryScreen.kt:293` | `download.songId` mentah ⚠️ (COPY-01) |
| Jumlah lagu playlist | `LibraryScreen.kt:323` | "${size} lagu" ✅ |
| Error (bocor `e.message`) | `LibraryViewModel.kt:78,95,114` | "Gagal memuat library / menghapus favorit / menghapus playlist: ${e.message …}" ⚠️ (COPY-02 + COPY-03) |

### 1.9 Lain-lain

| String | Lokasi | Nilai |
|---|---|---|
| Nama aplikasi | `res/values/strings.xml:2` | "Music Today" ✅ (nama produk, bukan copy) |
| Notifikasi | — | **Tidak ada string notifikasi kustom**: `PlaybackService` memakai notifikasi sistem MediaSession (judul/artis dari metadata), `DownloadWorker` tidak menampilkan notifikasi foreground. Tidak ada copy notifikasi untuk direview. |
| Label antrean | — | **Tidak ada**: tidak satu pun layar menampilkan label "Antrean"/"Queue" (COPY-23). |

---

## 2. Temuan

### Critical

#### COPY-01 — Baris unduhan menampilkan ID lagu mentah sebagai judul

- **Bukti:** `LibraryScreen.kt:293` — `Text(text = download.songId, …)`. Komentar di `LibraryScreen.kt:268-271` mengakui model `Download` "tidak menyimpan judul/artis, jadi id lagu yang ditampilkan". Pengguna melihat kode seperti `MPZ…` / ID video, bukan nama lagu — teks yang tidak bermakna dan tidak bisa dibedakan antar unduhan.
- **Perbaikan:** tampilkan judul lagu (ambil dari `Song`/Room saat unduhan dibuat, atau muat metadata lewat `audio()` seperti jalur Player N9). Bila judul belum tersedia, tampilkan "Lagu yang diunduh" + status, jangan ID mentah. Ini butuh perubahan data, bukan sekadar ganti string — dicatat di sini karena dampaknya murni copy/UX.
- **String yang disarankan:** judul lagu asli; fallback sementara: `"Lagu tanpa judul"`.

#### COPY-02 — 8 pesan error membocorkan teks exception mentah (`e.message`) ke pengguna

- **Bukti:** `AlbumViewModel.kt:61`, `ArtistViewModel.kt:77`, `PlaylistViewModel.kt:61`, `MoodsViewModel.kt:64,85-86`, `LibraryViewModel.kt:78,95,114` — semuanya membentuk `"Gagal memuat …: ${e.message ?: "kesalahan tidak diketahui"}"`. `e.message` bisa berupa teks Inggris/teknis (mis. pesan HTTP, timeout, bridge Rust) yang tidak bisa ditindaklanjuti pengguna. Pola yang benar sudah ada di Home/Search/Player (`HomeViewModel.kt:87`, `SearchViewModel.kt:130`, `PlayerViewModel.kt:348`): pesan generik Indonesia + `e.message` hanya ke Logcat.
- **Perbaikan:** ganti semua dengan pesan generik (lihat §3), dan log `e.message` ke Logcat saja. (Temuan yang sama dari sisi UX: UX-REVIEW.md UX-11.)

#### COPY-03 — "Library" masih bahasa Inggris di 4 tempat

- **Bukti:** judul layar `LibraryScreen.kt:70`, tab bawah `MainActivity.kt:285`, loading `LibraryScreen.kt:75` ("Memuat library…"), error `LibraryViewModel.kt:78` ("Gagal memuat library: …"). Satu-satunya nama layar yang Inggris — "Beranda" dan "Cari" sudah Indonesia, dan isi layarnya sendiri sudah Indonesia ("Favorit", "Unduhan", "Riwayat").
- **Perbaikan (keputusan istilah):** ganti menjadi **"Koleksi"** — istilah yang dipakai aplikasi musik berbahasa Indonesia (Spotify ID: "Koleksi Anda"). Bila tim memutuskan mempertahankan "Library" sebagai nama produk, putuskan secara eksplisit dan catat di glosarium (§4); yang tidak boleh adalah setengah-setengah ("Memuat library…" di bawah judul "Library" tapi seksi "Favorit").

### Important

#### COPY-04 — Player: loading hanya "Memuat…" tanpa kata benda dan tanpa spinner

- **Bukti:** `PlayerScreen.kt:59` — `Text("Memuat…")`. Semua layar lain menyebut objeknya ("Memuat album…", "Memuat lirik…", "Memuat library…"). Pengguna tidak tahu apa yang sedang dimuat.
- **Perbaikan:** `"Memuat lagu…"` + `CircularProgressIndicator` (samakan pola `ArtistScreen.kt:130-137` / `LibraryScreen.kt:147-154`).

#### COPY-05 — Lirik: "lirik tidak tersedia" huruf kecil tanpa titik; error-nya jalan buntu

- **Bukti:** `LyricsScreen.kt:102` — satu-satunya empty state di aplikasi yang huruf kecil dan tanpa titik (bandingkan "Belum ada musik untuk ditampilkan.", "Album ini belum berisi lagu."). `LyricsViewModel.kt:164` — "Gagal memuat lirik. Coba lagi nanti." — "nanti" tanpa tombol "Coba lagi" di layar (UX-10) membuat pesan ini instruksi yang tidak bisa dijalankan.
- **Perbaikan:** `"Lirik tidak tersedia."`; error → `"Gagal memuat lirik. Periksa koneksi internet, lalu coba lagi."` + tombol "Coba lagi" (perbaikan tombol di luar copy, dicatat di UX-10).

#### COPY-06 — "Gagal memuat lagu" kehilangan kata "internet" dan koma; pola yang sama di `PlayerRepository`

- **Bukti:** `PlayerViewModel.kt:348` — "Gagal memuat lagu. Periksa koneksi lalu coba lagi." vs pola baku Home/Search — "Periksa koneksi internet, lalu coba lagi." (`HomeViewModel.kt:87`, `SearchViewModel.kt:130`). `PlayerRepository.kt:236` — "Gagal memutar lagu. Periksa koneksi internet lalu coba lagi." — kata "internet" ada, komanya hilang.
- **Perbaikan:** samakan ke pola baku: `"Gagal memuat lagu. Periksa koneksi internet, lalu coba lagi."` dan `"Gagal memutar lagu. Periksa koneksi internet, lalu coba lagi."`.

#### COPY-07 — "Ulang: Satu" ambigu; "Mati" kurang baku untuk sakelar fitur

- **Bukti:** `PlayerScreen.kt:131,142-144` — "Acak: Aktif / Mati", "Ulang: Mati / Semua / Satu". "Ulang: Satu" tidak menjelaskan "satu" apa (satu lagu? satu kali?). "Mati" lazim untuk perangkat ("lampu mati"), bukan untuk fitur — istilah baku UI Indonesia: "Nonaktif".
- **Perbaikan:** "Acak: Aktif" / "Acak: Nonaktif"; "Ulang: Nonaktif" / "Ulang: Semua lagu" / "Ulang: Satu lagu".

#### COPY-08 — Placeholder kolom cari memakai "..." (ASCII) dan tidak menyebut playlist

- **Bukti:** `SearchScreen.kt:62` — "Cari lagu, artis, album..." — satu-satunya elipsis tiga-titik ASCII di aplikasi; 7 pemakaian lain memakai "…" (karakter tunggal). Placeholder juga menyebut 3 dari 4 jenis yang bisa dicari (chip ke-5: "Playlist").
- **Perbaikan:** `"Cari lagu, artis, album, playlist…"`.

#### COPY-09 — Jumlah pelanggan tanpa pemisah ribuan

- **Bukti:** `ArtistScreen.kt:215` — `"$it pelanggan"`. Angka mentah dari API (mis. `1234567 pelanggan`) sulit dibaca sekilas.
- **Perbaikan:** format dengan pemisah ribuan locale Indonesia (`1.234.567 pelanggan`) atau singkatan (`1,2 jt pelanggan`) untuk angka besar. Istilah "pelanggan" sendiri sudah tepat (padanan "subscriber").

#### COPY-10 — contentDescription: "Cover …" (Album/Playlist) vs "Sampul album" (Player)

- **Bukti:** `AlbumScreen.kt:66` dan `PlaylistScreen.kt:66` memakai `"Cover ${…}"`, sementara `PlayerScreen.kt:87` memakai `"Sampul album"`. Dua istilah untuk hal yang sama; "Cover" juga istilah Inggris.
- **Perbaikan:** `"Sampul ${album.title}"` / `"Sampul ${playlist.title}"`.

#### COPY-11 — Dua label untuk aksi yang sama: "Coba lagi" vs "Muat ulang"

- **Bukti:** semua error state memakai "Coba lagi" (Home, Search, detail, Library — 5+ tempat), tetapi empty state Home memakai "Muat ulang" (`HomeScreen.kt:134`). Keduanya memanggil `retry()`/`load()` yang sama.
- **Perbaikan:** samakan menjadi `"Coba lagi"` di mana-mana (atau putuskan "Muat ulang" sebagai label khusus empty state dan dokumentasikan — yang penting satu keputusan, bukan dua label kebetulan).

#### COPY-12 — "Mood & Genre" masih bahasa Inggris

- **Bukti:** `MoodsScreen.kt:67`. Sementara itu loading-nya "Memuat mood…" dan error-nya "Gagal memuat mood" sudah memakai "mood" sebagai serapan yang dinaturalisasi.
- **Perbaikan (keputusan istilah):** dua opsi yang sama-sama dapat dibela — (a) pertahankan "Mood & Genre" karena kedua kata sudah jadi istilah umum aplikasi musik Indonesia; (b) ganti ke "Suasana & Genre". Rekomendasi U3: **pertahankan "Mood & Genre"** (konsisten dengan "Memuat mood…"), tetapi catat keputusannya di glosarium agar tidak muncul "Suasana hati" di tempat lain nanti.

#### COPY-13 — "Playlist": serapan yang dipakai di 6 tempat tanpa keputusan eksplisit

- **Bukti:** chip filter (`SearchViewModel.kt:41`), judul seksi Library (`LibraryScreen.kt:120`), empty state (`LibraryScreen.kt:122`, `MoodsScreen.kt:128`), error (`PlaylistViewModel.kt:61`, `LibraryViewModel.kt:114`).
- **Perbaikan (keputusan istilah):** rekomendasi U3: **pertahankan "Playlist"** — istilah ini sudah baku di aplikasi musik Indonesia dan padanan KBBI "daftar putar" justru terasa asing bagi pengguna musik. Konsekuensinya: jangan pernah menulis "Daftar putar" di tempat lain; "Daftar lagu" (`AlbumScreen.kt:100`, `PlaylistScreen.kt:102`) adalah istilah berbeda (track list) dan boleh tetap.

#### COPY-14 — Banner mode cadangan memakai jargon "jalur lokal"

- **Bukti:** `HomeScreen.kt:78` — "Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas". "Jalur lokal" adalah istilah teknis internal (Task 8: jalur fallback lokal vs proxy); pengguna tidak tahu apa itu "jalur".
- **Perbaikan:** `"Mode cadangan — memakai data tersimpan di perangkat, sebagian fitur mungkin terbatas"`. Kata "Mode cadangan" sendiri sudah baik dan konsisten dengan `MusicTodayApp.kt:26` (komentar "banner Mode cadangan").

#### COPY-15 — Status unduhan tak dikenal bocor sebagai teks mentah Inggris

- **Bukti:** `LibraryScreen.kt:252` — `else -> download.status`. `Download.status` adalah String dari kolom Room (`DownloadEntity.kt:7-13`: `"PENDING"`, `"DOWNLOADING"`, dst.). Bila suatu saat ada nilai di luar kelima yang dipetakan (mis. status lama `"QUEUED"`/`"PAUSED"`), pengguna melihat teks Inggris kapital.
- **Perbaikan:** `else -> "Tidak diketahui"` (atau `"Status tidak diketahui"`).

#### COPY-16 — "Hapus" untuk aksi destruktif tanpa teks konfirmasi

- **Bukti:** `LibraryScreen.kt:95` (hapus favorit) dan `LibraryScreen.kt:329` (hapus playlist) — `TextButton("Hapus")` langsung menghapus tanpa dialog. Dari sisi copy, label "Hapus" sendiri benar; yang hilang adalah konfirmasi ("Hapus lagu ini dari favorit?" / "Hapus playlist \"…\"?") — ini temuan UX, dicatat di sini karena teks konfirmasinya belum ada dan harus ditulis saat dialog ditambahkan.
- **Perbaikan (saat dialog ditambahkan):** judul `"Hapus dari favorit?"` / `"Hapus playlist?"`, tombol `"Hapus"` + `"Batal"`.

#### COPY-17 — Status sleep timer tanpa hitung mundur

- **Bukti:** `PlayerScreen.kt:182` — "Timer tidur aktif: 15 menit". Pengguna tidak tahu kapan musik berhenti (sudah dicatat UX-20 dari sisi fungsi). Dari sisi copy, "aktif: N menit" juga ambigu: N menit adalah durasi yang dipilih, bukan sisa waktu.
- **Perbaikan:** bila hitung mundur ditambahkan: `"Berhenti dalam 13:42"`; bila belum: `"Timer tidur aktif — berhenti sekitar 15 menit lagi"`.

#### COPY-18 — "mnt" (chip timer) vs "menit" (status) dalam satu komponen

- **Bukti:** `PlayerScreen.kt:168` ("15 mnt") vs `PlayerScreen.kt:182` ("15 menit"). Singkatan "mnt" sendiri lazim dan dapat diterima di chip kecil.
- **Perbaikan:** pertahankan "mnt" di chip, "menit" di kalimat — ini bukan inkonsistensi yang salah, hanya dicatat agar tidak "diperbaiki" menjadi seragam dengan cara yang salah (mis. menulis "15 menit" di chip sempit). Tidak ada perubahan wajib.

### Minor

#### COPY-19 — Tanda titik tidak konsisten pada empty state

- **Bukti:** empty state Library (`LibraryScreen.kt:87,103,114,122`) — "Belum ada favorit / unduhan / riwayat / playlist" tanpa titik; semua empty state lain bertitik ("Belum ada musik untuk ditampilkan.", "Album ini belum berisi lagu."). Placeholder cover "Tidak ada sampul" (`PlayerScreen.kt:96`) juga tanpa titik.
- **Perbaikan:** tambahkan titik: `"Belum ada favorit."` dst. ("Tidak ada sampul" boleh tetap tanpa titik karena itu label placeholder, bukan kalimat — putuskan satu aturan: kalimat → titik; label → tanpa titik.)

#### COPY-20 — "Matikan" (tombol timer) kurang eksplisit

- **Bukti:** `PlayerScreen.kt:178` — "Matikan" berdiri sendiri di baris opsi timer. Dalam konteks barisnya masih jelas, tetapi label yang berdiri sendiri lebih baik menyebut objeknya.
- **Perbaikan (opsional):** `"Matikan timer"`.

#### COPY-21 — `lowercase()` tanpa Locale di pesan empty Search

- **Bukti:** `SearchScreen.kt:123` — `selectedFilter.label.lowercase()`. Dengan locale default perangkat, hasilnya saat ini benar ("Lagu"→"lagu", "Playlist"→"playlist"), tetapi rawan locale aneh (mis. locale Turki mengubah "I"). Bukan masalah copy yang terlihat pengguna hari ini — dicatat agar perbaikan copy tidak menyentuh baris ini tanpa menambahkan `lowercase(Locale("id"))` bila disentuh.
- **Perbaikan:** tidak ada perubahan teks; bila baris disentuh, pakai locale Indonesia.

#### COPY-22 — Istilah antrean belum diputuskan: tidak ada label "Antrean" di UI mana pun

- **Bukti:** grep `Antrean|Queue|antrean` di `ui/` hanya menemukan komentar/kode (`PlayerViewModel.kt:115-116`, `NavGraph.kt`), tidak ada teks UI. Fitur antrean sudah ada (F3: antrean per section), tetapi pengguna tidak pernah melihat kata untuknya.
- **Perbaikan:** putuskan sekarang agar layar antrean mendatang konsisten: **"Antrean"** (bukan "Queue", bukan "Daftar putar" — yang terakhir sudah dipakai untuk "Playlist"). Catat di glosarium §4.

#### COPY-23 — "Selesai" sebagai status unduhan kurang informatif

- **Bukti:** `LibraryScreen.kt:249` — status `COMPLETED` → "Selesai". Benar, tetapi "Selesai" tanpa objek bisa dibaca sebagai "selesai diunduh" atau "selesai diputar".
- **Perbaikan (opsional):** `"Unduhan selesai"`.

#### COPY-24 — "Gagal" sebagai status unduhan tanpa jalan keluar

- **Bukti:** `LibraryScreen.kt:250` — status `FAILED` → "Gagal", tanpa tombol coba lagi di baris unduhan (`LibraryDownloadRow`, `LibraryScreen.kt:261-306`). Pesan "Gagal" saja tidak memberi tahu pengguna apa yang bisa dilakukan.
- **Perbaikan:** bila tombol unduh-ulang ditambahkan, labelnya `"Coba lagi"` (konsisten dengan semua error state lain).

#### COPY-25 — "Memuat lirik…" tanpa spinner

- **Bukti:** `LyricsScreen.kt:92` — teks saja, berbeda dengan layar lain yang memakai `CircularProgressIndicator` + teks (`ArtistScreen.kt:130-137`, `LibraryScreen.kt:147-154`).
- **Perbaikan:** tambah spinner (seperti COPY-04); teks "Memuat lirik…" sudah benar.

---

## 3. Daftar perbaikan per string (lama → saran)

Satu-satunya perubahan yang diusulkan laporan ini. "—" = tidak ada perubahan teks (dicatat karena sudah benar / keputusan).

| # | Lokasi | Teks lama | Teks yang disarankan |
|---|---|---|---|
| 1 | `LibraryScreen.kt:293` | `download.songId` (ID mentah) | Judul lagu asli; fallback `"Lagu tanpa judul"` |
| 2 | `AlbumViewModel.kt:61` | `"Gagal memuat album: ${e.message ?: "kesalahan tidak diketahui"}"` | `"Gagal memuat album. Periksa koneksi internet, lalu coba lagi."` |
| 3 | `ArtistViewModel.kt:77` | `"Gagal memuat artis: ${e.message …}"` | `"Gagal memuat artis. Periksa koneksi internet, lalu coba lagi."` |
| 4 | `PlaylistViewModel.kt:61` | `"Gagal memuat playlist: ${e.message …}"` | `"Gagal memuat playlist. Periksa koneksi internet, lalu coba lagi."` |
| 5 | `MoodsViewModel.kt:64` | `"Gagal memuat mood: ${e.message …}"` | `"Gagal memuat mood. Periksa koneksi internet, lalu coba lagi."` |
| 6 | `MoodsViewModel.kt:85-86` | `"Gagal memuat mood ${mood.title}: ${e.message …}"` | `"Gagal memuat mood ${mood.title}. Periksa koneksi internet, lalu coba lagi."` |
| 7 | `LibraryViewModel.kt:78` | `"Gagal memuat library: ${e.message …}"` | `"Gagal memuat Koleksi. Periksa koneksi internet, lalu coba lagi."` |
| 8 | `LibraryViewModel.kt:95` | `"Gagal menghapus favorit: ${e.message …}"` | `"Gagal menghapus favorit. Coba lagi."` |
| 9 | `LibraryViewModel.kt:114` | `"Gagal menghapus playlist: ${e.message …}"` | `"Gagal menghapus playlist. Coba lagi."` |
| 10 | `LibraryScreen.kt:70` | `"Library"` | `"Koleksi"` |
| 11 | `MainActivity.kt:285` | `"Library"` (tab) | `"Koleksi"` |
| 12 | `LibraryScreen.kt:75` | `"Memuat library…"` | `"Memuat Koleksi…"` |
| 13 | `PlayerScreen.kt:59` | `"Memuat…"` | `"Memuat lagu…"` (+ spinner) |
| 14 | `LyricsScreen.kt:102` | `"lirik tidak tersedia"` | `"Lirik tidak tersedia."` |
| 15 | `LyricsViewModel.kt:164` | `"Gagal memuat lirik. Coba lagi nanti."` | `"Gagal memuat lirik. Periksa koneksi internet, lalu coba lagi."` |
| 16 | `PlayerViewModel.kt:348` | `"Gagal memuat lagu. Periksa koneksi lalu coba lagi."` | `"Gagal memuat lagu. Periksa koneksi internet, lalu coba lagi."` |
| 17 | `PlayerRepository.kt:236` | `"Gagal memutar lagu. Periksa koneksi internet lalu coba lagi."` | `"Gagal memutar lagu. Periksa koneksi internet, lalu coba lagi."` |
| 18 | `PlayerScreen.kt:131` | `"Acak: Mati"` | `"Acak: Nonaktif"` |
| 19 | `PlayerScreen.kt:142` | `"Ulang: Mati"` | `"Ulang: Nonaktif"` |
| 20 | `PlayerScreen.kt:143` | `"Ulang: Semua"` | `"Ulang: Semua lagu"` |
| 21 | `PlayerScreen.kt:144` | `"Ulang: Satu"` | `"Ulang: Satu lagu"` |
| 22 | `SearchScreen.kt:62` | `"Cari lagu, artis, album..."` | `"Cari lagu, artis, album, playlist…"` |
| 23 | `ArtistScreen.kt:215` | `"$it pelanggan"` | Angka berformat ribuan, mis. `"1.234.567 pelanggan"` / `"1,2 jt pelanggan"` |
| 24 | `AlbumScreen.kt:66` | `"Cover ${album.title}"` | `"Sampul ${album.title}"` |
| 25 | `PlaylistScreen.kt:66` | `"Cover ${playlist.title}"` | `"Sampul ${playlist.title}"` |
| 26 | `HomeScreen.kt:134` | `"Muat ulang"` | `"Coba lagi"` |
| 27 | `HomeScreen.kt:78` | `"Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas"` | `"Mode cadangan — memakai data tersimpan di perangkat, sebagian fitur mungkin terbatas"` |
| 28 | `LibraryScreen.kt:252` | `else -> download.status` | `else -> "Tidak diketahui"` |
| 29 | `LibraryScreen.kt:87` | `"Belum ada favorit"` | `"Belum ada favorit."` |
| 30 | `LibraryScreen.kt:103` | `"Belum ada unduhan"` | `"Belum ada unduhan."` |
| 31 | `LibraryScreen.kt:114` | `"Belum ada riwayat"` | `"Belum ada riwayat."` |
| 32 | `LibraryScreen.kt:122` | `"Belum ada playlist"` | `"Belum ada playlist."` |
| 33 | `PlayerScreen.kt:178` | `"Matikan"` | `"Matikan timer"` (opsional) |
| 34 | `PlayerScreen.kt:182` | `"Timer tidur aktif: $it menit"` | `"Berhenti dalam ${sisa}"` bila hitung mundur ada; bila belum: `"Timer tidur aktif — berhenti sekitar $it menit lagi"` |
| 35 | `LibraryScreen.kt:249` | `"Selesai"` | `"Unduhan selesai"` (opsional) |
| 36 | `MoodsScreen.kt:67` | `"Mood & Genre"` | — pertahankan (keputusan, lih. COPY-12) |
| 37 | `SearchViewModel.kt:41` + 5 tempat lain | `"Playlist"` | — pertahankan (keputusan, lih. COPY-13) |
| 38 | `PlayerScreen.kt:168` | `"15 mnt"` | — pertahankan (lih. COPY-18) |

---

## 4. Glosarium istilah yang disarankan (keputusan untuk dicatat)

| Istilah | Pakai | Jangan pakai | Catatan |
|---|---|---|---|
| Play | "Putar" | "Mainkan", "Play" | Sudah konsisten di Player + MiniPlayer |
| Pause | "Jeda" | "Berhenti", "Pause" | "Berhenti" = stop, bukan pause |
| Download | "Unduh" / "Unduhan" | "Download" | Sudah konsisten |
| Queue | "Antrean" | "Queue", "Daftar putar" | Belum ada di UI; putuskan sekarang (COPY-22) |
| Library | "Koleksi" | "Library" | Perlu diganti di 4 tempat (COPY-03) |
| Playlist | "Playlist" (serapan) | "Daftar putar" | Keputusan eksplisit (COPY-13) |
| Mood | "Mood" (serapan) | "Suasana hati" | Keputusan eksplisit (COPY-12) |
| Shuffle | "Acak" | "Shuffle" | Sudah dipakai |
| Repeat | "Ulang" | "Repeat" | Sudah dipakai |
| Retry | "Coba lagi" | "Muat ulang", "Coba Lagi" | Samakan (COPY-11) |
| Back | "← Kembali" | "Kembali" tanpa panah | Sudah konsisten 5 tempat |
| Sleep timer | "Timer tidur" | "Sleep timer" | Sudah dipakai |
| Cover | "Sampul" | "Cover" | Samakan (COPY-10) |
| Favorite | "Favorit" | "Favorite" | Sudah dipakai |
| History | "Riwayat" | "History" | Sudah dipakai |
| Search | "Cari" | "Search" | Sudah dipakai (tab + judul) |
| Home | "Beranda" | "Home" | Sudah dipakai |
| Error pola baku | "Gagal … Periksa koneksi internet, lalu coba lagi." | "…: ${e.message}", "… lalu coba lagi" (tanpa koma) | Pola Home/Search (COPY-02, COPY-06) |
| Elipsis | "…" (satu karakter) | "..." (tiga titik ASCII) | Samakan (COPY-08) |
| Kalimat | diakhiri titik | tanpa titik | Samakan empty state (COPY-19) |

---

## 5. Pesan error: membantu vs membingungkan

**Membantu (pola yang benar — pertahankan dan jadikan baku):**

| Pesan | Lokasi | Kenapa membantu |
|---|---|---|
| "Gagal memuat Beranda. Periksa koneksi internet, lalu coba lagi." | `HomeViewModel.kt:87,107` | Menyebut apa yang gagal + penyebab yang mungkin + aksi |
| "Pencarian gagal. Periksa koneksi internet, lalu coba lagi." | `SearchViewModel.kt:130` | Sama; + tombol "Coba lagi" di layar |
| "Gagal memutar lagu. Periksa koneksi internet, lalu coba lagi." | `PlayerRepository.kt:236` | Membedakan penyebab (IOException) dari jenis error lain |
| "Lagu tidak bisa diputar saat ini. Coba lagi nanti." | `PlayerRepository.kt:237-238` | Jujur soal kondisi sementara tanpa menyalahkan koneksi |
| "Tidak ada hasil untuk \"…\"." + "Coba ubah filter atau kata kunci." | `SearchScreen.kt:121,128` | Menjelaskan filter aktif + jalan keluar konkret |

**Membingungkan / perlu diperbaiki:**

| Pesan | Lokasi | Masalah |
|---|---|---|
| "Gagal memuat album/artis/playlist/mood: ${e.message}" | 8 tempat (§2 COPY-02) | Bocor teks teknis/Inggris; pengguna tidak bisa bertindak |
| "Gagal memuat lirik. Coba lagi nanti." | `LyricsViewModel.kt:164` | "Nanti" tanpa tombol coba lagi = jalan buntu |
| "Gagal memuat lagu. Periksa koneksi lalu coba lagi." | `PlayerViewModel.kt:348` | Kehilangan kata "internet" — "koneksi" apa? |
| "Gagal" (status unduhan) | `LibraryScreen.kt:250` | Tanpa penyebab dan tanpa tombol coba lagi |
| Status unduhan mentah (`else` branch) | `LibraryScreen.kt:252` | Bisa tampil "PENDING"/"QUEUED" berbahasa Inggris |

**Catatan:** tidak ada pesan error yang memakai kata "Error", "Failed", atau kode HTTP di UI — itu sudah benar. Satu-satunya kebocoran bahasa Inggris pada error adalah lewat `e.message` (COPY-02) dan `else` branch status unduhan (COPY-15).

---

## 6. Teks yang masih berbahasa Inggris (ringkas)

| Teks | Lokasi | Status |
|---|---|---|
| "Library" (judul, tab, loading, error) | `LibraryScreen.kt:70,75`, `MainActivity.kt:285`, `LibraryViewModel.kt:78` | **Ganti → "Koleksi"** |
| "Mood & Genre" | `MoodsScreen.kt:67` | Pertahankan (keputusan, COPY-12) |
| "Playlist" (6 tempat) | `SearchViewModel.kt:41`, `LibraryScreen.kt:120,122`, `MoodsScreen.kt:128`, `PlaylistViewModel.kt:61`, `LibraryViewModel.kt:114` | Pertahankan (keputusan, COPY-13) |
| "Cover ${…}" | `AlbumScreen.kt:66`, `PlaylistScreen.kt:66` | **Ganti → "Sampul …"** |
| `download.songId` mentah | `LibraryScreen.kt:293` | **Ganti → judul lagu** |
| `download.status` mentah (else) | `LibraryScreen.kt:252` | **Ganti → "Tidak diketahui"** |
| `e.message` mentah | 8 tempat (COPY-02) | **Ganti → pesan generik** |
| "Music Today" | `strings.xml:2` | Bukan copy — nama produk, pertahankan |

Tidak ditemukan kata "Download", "Queue", "Favorite", "Loading", "Error", "Failed", "Offline", "Search", "Play", "Pause", "Shuffle", "Repeat" sebagai teks UI — istilah-istilah itu hanya muncul di nama variabel/kode dan komentar.

---

## 7. Catatan struktural (di luar teks, tapi penyebab inkonsistensi)

1. **Semua string hardcode di Kotlin; `strings.xml` hanya berisi `app_name`.** Inilah akar inkonsistensi ("Library" vs "Beranda", "Muat ulang" vs "Coba lagi", "Cover" vs "Sampul", "..." vs "…"): tidak ada satu tempat yang memaksa satu istilah. Rekomendasi untuk agen revisi: pindahkan string UI ke `strings.xml` (atau satu objek `UiStrings`) saat memperbaiki §3 — bukan keharusan untuk perbaikan copy, tetapi mencegah regresi istilah.
2. **Duplikasi string yang sama di banyak file** ("← Kembali" ×5, "Coba lagi" ×5, "Gagal memutar lagu berikutnya/sebelumnya. Coba lagi." ×2 di `PlayerViewModel.kt:444,543,570,622`) — perbaikan satu string harus dilakukan di semua salinannya; tabel §3 sudah mencantumkan semuanya.
3. **Tidak ada string notifikasi** untuk direview (lihat §1.9). Bila `DownloadWorker` kelak menampilkan notifikasi progres, copy-nya harus ditulis baru mengikuti glosarium §4 ("Mengunduh …%", "Unduhan selesai", "Unduhan gagal — ketuk untuk mencoba lagi").
4. **Konten dari API tidak dinilai.** Judul section Home ("Jelajahi" adalah grup buatan aplikasi — sudah dinilai; judul section dari API tidak), nama mood, deskripsi artis/album, dan subtitle hasil pencarian berasal dari API dan bisa berbahasa Inggris — itu di luar kendali copy aplikasi.

---

## 8. Urutan perbaikan yang disarankan

1. **COPY-01 + COPY-02 + COPY-03** (Critical): judul unduhan dari ID → judul lagu; hapus `e.message` dari 8 pesan error; "Library" → "Koleksi" di 4 tempat. Ketiganya adalah teks yang dilihat pengguna hari ini dan langsung merusak kepercayaan.
2. **COPY-04 s.d. COPY-08**: "Memuat lagu…", "Lirik tidak tersedia.", pola error baku, "Ulang: Satu lagu", placeholder cari. Kecil, satu baris tiap tempat.
3. **COPY-09 s.d. COPY-15**: "Sampul …", format pelanggan, "Coba lagi" vs "Muat ulang", banner mode cadangan, status unduhan `else`.
4. **COPY-12, COPY-13, COPY-22**: catat keputusan glosarium (§4) — tanpa perubahan kode bila keputusan = pertahankan.
5. **Minor (COPY-18 s.d. COPY-25)**: tanda titik, "Matikan timer", "Unduhan selesai", spinner lirik — masuk revision round berikutnya.

---

## Lampiran — file yang dibaca

`MainActivity.kt`; `ui/navigation/NavGraph.kt`; `ui/home/HomeScreen.kt`, `HomeViewModel.kt`; `ui/search/SearchScreen.kt`, `SearchViewModel.kt`; `ui/detail/AlbumScreen.kt`, `AlbumViewModel.kt`, `ArtistScreen.kt`, `ArtistViewModel.kt`, `MoodsScreen.kt`, `MoodsViewModel.kt`, `PlaylistScreen.kt`, `PlaylistViewModel.kt`; `ui/library/LibraryScreen.kt`, `LibraryViewModel.kt`; `ui/player/PlayerScreen.kt`, `PlayerViewModel.kt`, `LyricsScreen.kt`, `LyricsViewModel.kt`, `MiniPlayer.kt`; `player/PlayerRepository.kt` (pesan error), `player/PlaybackService.kt` + `player/DownloadWorker.kt` (pengecekan string notifikasi — nihil); `data/local/DownloadEntity.kt` (status unduhan); `res/values/strings.xml`; `docs/analysis/UX-REVIEW.md` (acuan, tidak diulang).

**Batasan:** review statis dari kode; tidak ada uji runtime dan Gradle tidak dijalankan (aturan tim). Teks yang hanya muncul saat runtime (mis. judul section Home dari API, nama mood dari API, `playbackError` dari bridge Rust bila berisi teks selain yang dipetakan `PlayerRepository.kt:236-239`) tidak bisa diverifikasi tampilannya di sini.
