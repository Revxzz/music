# UX States Review — Empty State & Error State per Layar

| Field | Isi |
|---|---|
| Worker | U4 — UX review empty-state / error-state |
| Repo | `~/workspace/musictoday-rebuild` |
| Branch | `plan/rebuild-2026-12-20` |
| HEAD | `4126baf` (terverifikasi saat review) |
| Tanggal | 2026-12-21 |
| Sifat | **Baca-saja.** Tidak ada kode diubah, tidak ada file lain ditulis, tidak ada commit. Gradle **tidak** dijalankan dalam bentuk apa pun (blokir total). |
| Cakupan | Semua Screen + ViewModel: Home, Search, Detail (Album, Artis, Playlist), Moods, Library, Player, Lyrics (+ MiniPlayer sebagai pelengkap). |
| Metode | Baca statis seluruh `app/src/main/java/com/musictoday/ui/**/*.kt`, kontrak `data/MusicRepository.kt`, binding UniFFI, dan jalur Rust terkait (`core/src/api.rs`, `core/src/local.rs`) sejauh memengaruhi state yang sampai ke UI. |
| Batasan | 353 `@Test` (terhitung di `app/src/test`) **belum dieksekusi** — Gradle diblokir — jadi semua temuan adalah hasil baca kode, bukan hasil run. Tidak ada pengujian di perangkat/emulator. |

> Konvensi penyebutan: semua `file:baris` relatif terhadap root repo. "Ada" berarti state itu dimodelkan di ViewModel **dan** dirender di Screen. "Tidak ada" berarti tidak dimodelkan atau tidak dirender.

---

## 1. Ringkasan eksekutif

**Kondisi umum: bagus di layar daftar, memburuk di layar pemutaran.**

- **Home dan Search adalah layar paling lengkap.** Keduanya punya Loading, Sukses, Kosong, dan Error, semuanya dengan pesan Bahasa Indonesia dan tombol coba lagi. Search bahkan punya empty-state per filter dengan CTA "Tampilkan Semua" — pola terbaik di repo ini.
- **Layar detail (Album/Artis/Playlist) dan Moods lengkap secara struktur**, tapi pesan error-nya membocorkan mentahan exception Rust ke pengguna (`"Gagal memuat album: v1=404"`), dan empty-state-nya buntu (teks saja, tanpa tombol muat ulang).
- **Library lengkap di permukaan, rapuh di bawahnya.** Error apa pun — termasuk error dari aksi hapus favorit/playlist — menelan keempat seksi yang sudah termuat dan menggantinya dengan satu layar error penuh. Dan yang lebih parah: **tidak ada satu pun layar yang bisa mengisi Favorit** (tidak ada pemanggil `addFavorite()` di UI), jadi empty-state "Belum ada favorit" adalah jalan buntu permanen, bukan undangan.
- **Player dan Lyrics adalah celah terburuk.** Keduanya tidak punya tombol coba lagi sama sekali. Di Player, gagal memuat metadata membuat judul/artis kosong permanen — tombol "Putar" tidak memuat ulang metadata, jadi lagu bisa berbunyi sementara layarnya tetap tanpa judul. Di Lyrics, satu-satunya "retry" adalah keluar lalu masuk lagi ke layar.
- **Offline tidak ditangani di layar mana pun.** Tidak ada deteksi konektivitas, tidak ada state offline khusus, dan semua error — dari mati internet sampai rate-limit 429 — disamaratakan menjadi "Periksa koneksi internet". Satu-satunya penanda mode cadangan (banner fallback) hanya ada di Home.

**Hitungan cepat:** dari 9 layar yang dipetakan (Home, Search, Album, Artis, Playlist, Moods, Library, Player, Lyrics), **2 layar (Player, Lyrics) tidak punya tombol coba lagi untuk error apa pun**, **1 layar (Library) kehilangan seluruh konten saat error parsial**, **5 layar menampilkan mentahan exception ke pengguna**, dan **0 layar punya state offline eksplisit**.

---

## 2. Matriks layar × state

Legenda: ✅ ada & memadai · ⚠️ ada tapi bermasalah · ❌ tidak ada · ➖ tidak relevan

| Layar | Loading | Sukses | Kosong (pesan membantu?) | Error (pesan jelas?) | Tombol coba lagi | Offline khusus |
|---|---|---|---|---|---|---|
| Home | ✅ spinner — `ui/home/HomeScreen.kt:100` | ✅ — `ui/home/HomeScreen.kt:148` | ✅ "Belum ada musik untuk ditampilkan." + tombol "Muat ulang" — `ui/home/HomeScreen.kt:125` | ✅ "Gagal memuat Beranda. Periksa koneksi internet, lalu coba lagi." — `ui/home/HomeViewModel.kt:86` | ✅ "Coba lagi" — `ui/home/HomeScreen.kt:112` | ❌ (hanya banner fallback, lihat §5) |
| Search | ✅ spinner — `ui/search/SearchScreen.kt:76` | ✅ — `ui/search/SearchScreen.kt:137` | ✅ per filter, sebut query + saran ganti filter — `ui/search/SearchScreen.kt:107` | ✅ "Pencarian gagal. Periksa koneksi internet, lalu coba lagi." — `ui/search/SearchViewModel.kt:129` | ✅ "Coba lagi" — `ui/search/SearchScreen.kt:100` | ❌ |
| Album | ✅ spinner + label "Memuat album…" — `ui/detail/AlbumScreen.kt:47`, `ui/detail/ArtistScreen.kt:133` | ✅ — `ui/detail/AlbumScreen.kt:50` | ⚠️ "Album ini belum berisi lagu." — teks saja, tanpa jalan keluar — `ui/detail/AlbumScreen.kt:49`, `ui/detail/ArtistScreen.kt:159` | ⚠️ "Gagal memuat album: `<mentahan exception>`" — `ui/detail/AlbumViewModel.kt:55` | ✅ "Coba lagi" — `ui/detail/ArtistScreen.kt:153` | ❌ |
| Artis | ✅ spinner + label "Memuat artis…" — `ui/detail/ArtistScreen.kt:189` | ✅ — `ui/detail/ArtistScreen.kt:192` | ⚠️ "Belum ada lagu atau album untuk artis ini." — teks saja — `ui/detail/ArtistScreen.kt:191` | ⚠️ "Gagal memuat artis: `<mentahan exception>`" — `ui/detail/ArtistViewModel.kt:74` | ✅ "Coba lagi" — `ui/detail/ArtistScreen.kt:190` | ❌ |
| Playlist | ✅ spinner + label "Memuat playlist…" — `ui/detail/PlaylistScreen.kt:47` | ✅ — `ui/detail/PlaylistScreen.kt:50` | ⚠️ "Playlist ini belum berisi lagu." — teks saja — `ui/detail/PlaylistScreen.kt:49` | ⚠️ "Gagal memuat playlist: `<mentahan exception>`" — `ui/detail/PlaylistViewModel.kt:55` | ✅ "Coba lagi" — `ui/detail/PlaylistScreen.kt:48` | ❌ |
| Moods | ✅ spinner + label "Memuat mood…" — `ui/detail/MoodsScreen.kt:49` | ✅ — `ui/detail/MoodsScreen.kt:54` | ✅ daftar: "Belum ada mood untuk ditampilkan." — `ui/detail/MoodsScreen.kt:52`; ✅ per mood: "Tidak ada playlist untuk mood ini." — `ui/detail/MoodsScreen.kt:129` | ⚠️ daftar: teks + "Coba lagi" — `ui/detail/MoodsScreen.kt:50`; ❌ seksi: teks merah saja, **tanpa tombol** — `ui/detail/MoodsScreen.kt:119` | ⚠️ hanya untuk error daftar; error seksi tidak ada | ❌ |
| Library | ✅ spinner + label "Memuat library…" — `ui/library/LibraryScreen.kt:76`, `ui/library/LibraryScreen.kt:165` | ✅ — `ui/library/LibraryScreen.kt:80` | ⚠️ per seksi: "Belum ada favorit / unduhan / riwayat / playlist" — teks saja, tanpa CTA/panduan — `ui/library/LibraryScreen.kt:100` | ⚠️ "Gagal memuat library: `<mentahan exception>`" + "Coba lagi" — `ui/library/LibraryViewModel.kt:78`, `ui/library/LibraryScreen.kt:172` | ✅ "Coba lagi" (tapi lihat G3: harganya seluruh konten) | ❌ (konten lokal Room — secara alami tahan offline, tapi error-nya tidak pernah bilang begitu) |
| Player | ⚠️ teks "Memuat…" saja, **tanpa spinner** — `ui/player/PlayerScreen.kt:57` | ✅ (konten tampil) — `ui/player/PlayerScreen.kt:62` | ➖ tidak ada konsep kosong (selalu ada lagu aktif) | ⚠️ teks merah inline, **tanpa tombol coba lagi**, judul/artis dibiarkan kosong — `ui/player/PlayerScreen.kt:81` | ❌ **tidak ada di layar mana pun** | ❌ |
| Lyrics | ⚠️ teks "Memuat lirik…" saja, **tanpa spinner** — `ui/player/LyricsScreen.kt:74` | ✅ — `ui/player/LyricsScreen.kt:89` | ✅ "lirik tidak tersedia" (tapi huruf kecil, inkonsisten) — `ui/player/LyricsScreen.kt:84` | ⚠️ "Gagal memuat lirik. Coba lagi nanti." — teks merah saja — `ui/player/LyricsViewModel.kt:156`, `ui/player/LyricsScreen.kt:79` | ❌ **tidak ada; satu-satunya retry adalah keluar-masuk layar** | ❌ |

**Bukti per sel (file:baris) — ringkas, per layar:**

- **Home** — state: `ui/home/HomeViewModel.kt:14` (Loading), `:24` (Success), `:30` (Error), `:31` (Empty); guard `success=false` → Error: `:85`; retry: `:61`; render: `ui/home/HomeScreen.kt:100` (Loading), `:108` (Error), `:125` (Empty), `:148` (Success); banner fallback: `:81`.
- **Search** — state: `ui/search/SearchViewModel.kt:13` (Idle), `:14` (Loading), `:15` (Success), `:16` (Error), `:17` (Empty); keputusan Empty: `:122`; retry: `:102`; render: `ui/search/SearchScreen.kt:74` (Idle), `:76` (Loading), `:84` (Error), `:107` (Empty), `:137` (Success).
- **Album** — state: `ui/detail/AlbumViewModel.kt:15`; Empty bila `tracks.isEmpty()`: `:47`; Error: `:55`; retry: `:67`; render: `ui/detail/AlbumScreen.kt:47`.
- **Artis** — state: `ui/detail/ArtistViewModel.kt:15`; Empty bila semua section kosong: `:64`; Error: `:74`; retry: `:83`; render: `ui/detail/ArtistScreen.kt:187`; helper bersama `LoadingState`/`ErrorState`/`EmptyState`: `:133`, `:144`, `:159`.
- **Playlist** — state: `ui/detail/PlaylistViewModel.kt:15`; Empty: `:48`; Error: `:55`; retry: `:67`; render: `ui/detail/PlaylistScreen.kt:47`.
- **Moods** — state: `ui/detail/MoodsViewModel.kt:11` (data class, `isLoading`/`error`/`moods`/`sections` — tanpa varian Empty eksplisit); `loadMoods`: `:42`; `selectMood`: `:61`; `retry`: `:93`; render: `ui/detail/MoodsScreen.kt:48` (when), `:107` (loading seksi), `:119` (error seksi), `:129` (kosong seksi).
- **Library** — state: `ui/library/LibraryViewModel.kt:27`; `refresh`: `:57`; `removeFavorite`: `:84`; `deletePlaylist`: `:105`; render: `ui/library/LibraryScreen.kt:75` (when), `:100`/`:117`/`:134`/`:150` (kosong per seksi), `:165` (loading), `:177` (error).
- **Player** — state: `ui/player/PlayerViewModel.kt:26` (data class, `isLoading`/`error` — tanpa varian Empty); `load` gagal: `:355`; render: `ui/player/PlayerScreen.kt:57` (loading), `:62` (konten), `:81` (error inline).
- **Lyrics** — state: `ui/player/LyricsViewModel.kt:24` (`hasLyrics` di `:31`); `load` gagal: `:156`; render: `ui/player/LyricsScreen.kt:74` (loading), `:79` (error), `:84` (kosong), `:89` (sukses).

---

## 3. Temuan per layar

### 3.1 Home — paling lengkap, satu-satunya yang sadar fallback

- **Loading** ✅ Spinner tengah layar (`HomeScreen.kt:100`). Tanpa teks label — bisa diterima karena spinner-nya jelas, tapi inkonsisten dengan layar detail yang memakai label ("Memuat album…").
- **Sukses** ✅ Section kosong disaring (`HomeViewModel.kt:99`), grup "Jelajahi"/"Tangga Lagu" hanya tampil bila berisi (`HomeScreen.kt:156`, `:165`).
- **Kosong** ✅ "Belum ada musik untuk ditampilkan." + tombol "Muat ulang" (`HomeScreen.kt:136`, `:139`). Komentar di kode (`HomeScreen.kt:133`) secara eksplisit menolak teks buntu — pola yang benar.
- **Error** ✅ Pesan tetap Bahasa Indonesia + "Coba lagi" (`HomeViewModel.kt:86`, `HomeScreen.kt:112`). Guard `success=false` → Error (`HomeViewModel.kt:85`) menutup lubang "error diam-diam jadi Empty" — dan ada tesnya (`HomeViewModelTest.kt:240`, `:253`).
- **Celah kecil:**
  - **Explore/charts gagal secara diam-diam** — sengaja best-effort (`HomeViewModel.kt:117`), tapi pengguna tidak bisa membedakan "Tangga Lagu memang kosong" dari "endpoint charts mati". Tidak ada penanda apa pun. Dampak kecil; ini keputusan desain yang terdokumentasi, bukan bug.
  - **Banner fallback hanya di sini** (`HomeScreen.kt:81`). Begitu pengguna pindah ke Search/Detail/Player, tidak ada lagi penanda bahwa hasil berasal dari jalur lokal yang terbatas (lihat §5).

### 3.2 Search — pola terbaik untuk empty-state

- **Idle** ✅ "Ketik untuk mulai mencari." (`SearchScreen.kt:74`). Query kosong tidak memanggil repository (`SearchViewModel.kt:78`) — tidak ada panggilan sia-sia.
- **Loading** ✅ Spinner (`SearchScreen.kt:76`). Debounce 300 ms + `collectLatest` membatalkan pencarian basi (`SearchViewModel.kt:52`, `:64`) — hasil basi tidak pernah menimpa hasil baru.
- **Kosong** ✅ **Terbaik di repo.** Pesan menyebut query dan filter aktif (`SearchScreen.kt:121`), memberi saran ("Coba ubah filter atau kata kunci.", `:127`), dan — bila filter bukan Semua — tombol "Tampilkan Semua" (`:130`). Ini satu-satunya empty-state yang memberi jalan keluar kontekstual, bukan sekadar "coba lagi".
- **Error** ✅ Pesan tetap + "Coba lagi" (`SearchViewModel.kt:129`, `SearchScreen.kt:100`). `retry()` memakai query + filter terakhir (`SearchViewModel.kt:102`).
- **Celah (laten, G7): `response.success` tidak pernah diperiksa.** `SearchResponse` punya field `success` (`rust/uniffi/musictoday_core/musictoday_core.kt:2696`), tapi `search()` (`SearchViewModel.kt:110`) langsung memutuskan Empty vs Success dari `topResult`/`results` saja (`:122`). Bila suatu hari bridge mengembalikan `success=false` dengan hasil kosong, pengguna melihat "Tidak ada hasil untuk …" (menyalahkan kata kunci) tanpa tombol coba lagi — persis lubang yang ditutup di Home (`HomeViewModel.kt:85`). **Saat ini tertutup oleh lapisan Rust**: jalur primer menolak `success=false` lewat `check_success` (`core/src/api.rs:275`) sebelum sampai ke Kotlin, dan fallback lokal selalu mengembalikan `success: true` (`core/src/local.rs:816`). Jadi ini celah pertahanan-berlapis, bukan bug aktif — tapi tidak ada satu pun tes yang menguncinya (berbeda dengan Home yang punya 2 tes `success=false`).

### 3.3 Detail — Album, Artis, Playlist (satu pola, tiga layar)

Ketiganya memakai pola identik dan helper bersama di `ui/detail/ArtistScreen.kt:133` (`LoadingState`, `ErrorState`, `EmptyState`).

- **Loading** ✅ Spinner + label ("Memuat album… / artis… / playlist…").
- **Sukses** ✅ Header + daftar track/section; tap lagu mengisi antrean (F3).
- **Kosong** ⚠️ Ada dan berpesan ("Album ini belum berisi lagu." — `AlbumScreen.kt:49`; "Belum ada lagu atau album untuk artis ini." — `ArtistScreen.kt:191`; "Playlist ini belum berisi lagu." — `PlaylistScreen.kt:49`), **tapi `EmptyState` (`ArtistScreen.kt:159`) hanya teks — tanpa tombol apa pun.** Kosong bisa bersifat sementara (API mengembalikan 0 track), dan satu-satunya jalan keluar adalah tombol "← Kembali" lalu masuk lagi. Bandingkan dengan Home Empty yang punya "Muat ulang".
- **Error** ⚠️ Ada + tombol "Coba lagi" (`ArtistScreen.kt:144`, `:153`), **tapi pesannya membocorkan mentahan exception**: `"Gagal memuat album: ${e.message}"` (`AlbumViewModel.kt:55`, pola sama di `ArtistViewModel.kt:74`, `PlaylistViewModel.kt:55`). `BridgeException.message` di binding UniFFI secara harfiah adalah `"v1=..."` (`rust/uniffi/musictoday_core/musictoday_core.kt:2950`) — pengguna bisa melihat `"Gagal memuat album: v1=404"` atau `"v1=..."` berbahasa Inggris/teknis. Ini inkonsisten dengan Home/Search/Player/Lyrics yang memakai pesan tetap Bahasa Indonesia.
- **Tidak ada state tak tertangani** di ketiga layar — `when` atas sealed interface bersifat exhaustive, dan `CancellationException` diteruskan, bukan ditelan jadi Error.

### 3.4 Moods — dua tingkat muat, dua tingkat masalah

Satu-satunya layar dengan **dua pemuatan berlapis**: daftar mood, lalu section per mood terpilih (`MoodsViewModel.kt:42`, `:61`). State-nya data class tunggal (`MoodsViewModel.kt:11`), bukan sealed interface — konsekuensinya terlihat di bawah.

- **Loading daftar** ✅ Spinner + "Memuat mood…" (`MoodsScreen.kt:49`).
- **Kosong daftar** ✅ "Belum ada mood untuk ditampilkan." (`MoodsScreen.kt:52`) — tapi tanpa tombol coba lagi (lihat §3.3: `EmptyState` yang sama).
- **Error daftar** ✅ Teks + "Coba lagi" (`MoodsScreen.kt:50`) — **hanya bila `moods` kosong**. Begitu daftar berhasil dimuat sekali, cabang ini tidak pernah tercapai lagi.
- **Loading seksi** ✅ Spinner kecil di bawah judul mood (`MoodsScreen.kt:107`). Daftar mood tetap tampil selama seksi dimuat — bagus, tidak memblokir layar.
- **Kosong seksi** ✅ "Tidak ada playlist untuk mood ini." (`MoodsScreen.kt:129`), dan benar ditekan saat error ada (`error == null` di kondisi) — tidak ada pesan kosong yang menutupi error.
- **Error seksi** ❌ **Teks merah saja, tanpa tombol coba lagi** (`MoodsScreen.kt:119`). Satu-satunya "retry" implisit adalah men-tap ulang kartu mood yang sama — tidak ada yang memberi tahu pengguna tentang itu.
- **Celah terburuk di layar ini — atribusi error bisa tertukar (G5):**
  - `retry()` (`MoodsViewModel.kt:93`) meluncurkan `loadMoods()` dan `selectMood(selected)` sebagai **dua coroutine bersamaan** tanpa urutan. Keduanya menulis field `error` yang sama. Bila `loadMoods` memulai setelah `selectMood` gagal, update `error = null`-nya (`MoodsViewModel.kt:45`) dapat **menghapus error seksi** — hasilnya: seksi kosong, tanpa error, dan pesan "Tidak ada playlist untuk mood ini." yang salah (mood itu sebenarnya gagal dimuat, bukan kosong).
  - Sebaliknya, bila `loadMoods` gagal **setelah** daftar berhasil dimuat sekali, cabang `error != null && moods.isEmpty()` (`MoodsScreen.kt:50`) tidak tercapai — error daftar itu dirender **inline di bawah judul mood terpilih** (`MoodsScreen.kt:119`), seolah-olah section mood-nya yang gagal. Pengguna membaca error yang salah tempat.
  - Akar masalah: satu field `error` untuk dua sumber kegagalan yang berbeda. Perlu `moodsError` dan `sectionsError` terpisah.

### 3.5 Library — error parsial menelan seluruh layar (G3)

- **Loading** ✅ Spinner + "Memuat library…" (`LibraryScreen.kt:76`, `:165`).
- **Sukses** ✅ Empat seksi (Favorit, Unduhan, Riwayat, Playlist) dengan empty-state per seksi (`LibraryScreen.kt:100`, `:117`, `:134`, `:150`).
- **Kosong** ⚠️ Per seksi ada teks ("Belum ada favorit" dst.) — tapi **tanpa CTA dan tanpa panduan**. Yang paling parah: **Favorit tidak pernah bisa terisi dari UI mana pun.** `addFavorite()` hanya ada sebagai definisi di `data/local/LibraryRepository.kt:18`; tidak satu pun Screen / ViewModel / `NavGraph` / `MainActivity` memanggilnya (grep menyeluruh atas `addFavorite`/`isFavorite` di `ui/` kosong). Jadi "Belum ada favorit" bukan undangan — itu jalan buntu permanen. Pengguna tidak punya cara apa pun untuk membuat seksi itu tidak kosong. Hal yang sama berlaku untuk pembuatan playlist (tidak ada UI buat playlist — hanya hapus).
- **Error** ⚠️ Ada + "Coba lagi" (`LibraryViewModel.kt:78`, `LibraryScreen.kt:172`), tapi dengan dua cacat:
  1. **Error menelan konten (G3).** Cabang `when` di `LibraryScreen.kt:75` mendahulukan `state.error != null` di atas segalanya. `refresh()` yang gagal **mempertahankan daftar lama di state** (`LibraryViewModel.kt:72` hanya mengubah `isLoading`/`error`), tapi Screen membuangnya dan menampilkan satu layar error penuh. Lebih parah lagi: `removeFavorite`/`deletePlaylist` yang gagal (`LibraryViewModel.kt:84`, `:105`) hanya menyetel `error` — daftar tetap utuh di state — tapi Screen tetap mengganti **seluruh** Library dengan layar error. Pengguna menekan "Hapus", gagal, dan kehilangan pandangan atas keempat seksinya sekaligus. Yang benar: error aksi ditampilkan inline/snackbar dengan konten tetap terlihat.
  2. **Pesan membocorkan mentahan exception** — `"Gagal memuat library: ${e.message}"` (`LibraryViewModel.kt:78`; sama di `:95`, `:114` untuk hapus). Lihat §3.3 untuk bentuk `v1=...`-nya.
- **Unduhan** ⚠️ Baris unduhan menampilkan **mentahan `songId`** sebagai judul (`LibraryScreen.kt:236`) karena model `Download` tidak menyimpan judul/artis — pengguna melihat ID seperti `dQw4w9WgXcQ`, bukan nama lagu. Status "Gagal" (`LibraryScreen.kt:214`) tidak punya aksi coba lagi; men-tap unduhan gagal langsung membuka Player yang akan mencoba memutarnya lagi tanpa penjelasan.

### 3.6 Player — celah terburuk (G1)

- **Loading** ⚠️ Hanya teks "Memuat…" (`PlayerScreen.kt:57`) — **tanpa `CircularProgressIndicator`**, satu-satunya layar loading tanpa spinner bersama Lyrics. Selama pemuatan, seluruh kontrol (Putar/Jeda, Sebelumnya/Berikutnya) hilang dari layar — pengguna yang membuka dari MiniPlayer saat lagu berjalan tidak bisa menjeda selama loading. Tidak ada timeout yang terlihat: bila `audio()` menggantung, teks statis itu yang tampil sampai tenggat Rust 20 detik.
- **Sukses** ✅ Judul/artis/durasi/cover tampil; cover null → placeholder "Tidak ada sampul" (`PlayerScreen.kt:99`); judul/artis kosong diganti teks pengganti oleh ViewModel (`PlayerViewModel.kt:317`).
- **Kosong** ➖ Tidak ada konsep kosong — selalu ada lagu aktif. Bukan celah.
- **Error** ❌❌ **Tidak ada tombol coba lagi di layar mana pun, dan tidak ada jalur pemulihan metadata:**
  - Error hanya teks merah inline di atas cover (`PlayerScreen.kt:81`). Tidak ada `Button`, tidak ada `TextButton` "Coba lagi" di seluruh file.
  - `load()` gagal (`PlayerViewModel.kt:355`) menyetel `isLoading = false` + `error`, tapi **judul tetap `""` dan artis tetap `""`** (nilai awal `PlayerUiState`, `PlayerViewModel.kt:26`). Layar menampilkan `Text("")` kosong (`PlayerScreen.kt:111`) — judul hilang, hanya ada teks error merah di atasnya.
  - **Tombol "Putar" tidak memulihkan keadaan.** `togglePlayPause()` → `playNow()` (`PlayerViewModel.kt:377`) memanggil `player.play(id)` langsung — **tidak memanggil `load()` lagi**. Bila metadata gagal dimuat tapi stream sebenarnya bisa diputar, lagu akan berbunyi sementara judul/durasi tetap kosong selamanya. Satu-satunya pemulihan adalah keluar-masuk layar (VM baru) atau pindah lagu.
  - **Metadata basi saat `next()`/`previous()` gagal.** Bila `next(id)` gagal (`PlayerViewModel.kt:438`), `isPlaying` jadi false + error tampil, tapi `title`/`artist` masih milik lagu **sebelumnya** — layar menampilkan judul lagu lama dengan pesan "Gagal memutar lagu berikutnya". Pengguna tidak bisa membedakan lagu mana yang gagal.
  - **Error dari jalur background (I2) tidak bisa dihapus pengguna.** `playbackError` dari `PlayerRepository` mengalir ke `state.error` (`PlayerViewModel.kt:262`); error itu hilang hanya bila ada play/load sukses berikutnya — tidak ada tombol tutup/dismiss.
  - Catatan positif yang terverifikasi: sinyal `STATE_ENDED` **sudah** di-wiring dari `MainActivity.kt:123` ke `PlayerViewModel` (`playbackEnded`, `NavGraph.kt:242`), jadi auto-advance bukan celah — jangan dilaporkan sebagai masalah.
- **Tidak ada state tak tertangani lain**: `isPlaying`/`isShuffleEnabled`/`repeatMode`/`sleepTimerMinutes` semuanya dirender; antrean kosong di `next()`/`previous()` ditangani tanpa merusak state (`PlayerViewModel.kt:505`, `:560`).

### 3.7 Lyrics — error tanpa jalan keluar (G2)

- **Loading** ⚠️ Teks "Memuat lirik…" saja (`LyricsScreen.kt:74`) — tanpa spinner, sama seperti Player.
- **Sukses** ✅ Baris sinkron di-highlight, lirik biasa tampil tanpa highlight (`LyricsScreen.kt:89`; logika `isSynced` di `LyricsViewModel.kt:31`). Pembeda lirik kosong vs error sudah benar: kosong bukan error (`LyricsViewModel.kt:7`).
- **Kosong** ✅ "lirik tidak tersedia" (`LyricsScreen.kt:84`) — tapi **huruf kecil di awal kalimat**, inkonsisten dengan semua pesan lain ("Belum ada…", "Gagal…"). Kosmetik, tapi terlihat.
- **Error** ❌ **Tidak ada tombol coba lagi.** `load()` bersifat publik (`LyricsViewModel.kt:127`) dan bahkan ada tes "gagal lalu berhasil saat dimuat ulang" (`LyricsViewModelTest.kt:270`) — tapi `LyricsScreen` **tidak pernah memanggilnya**; cabang error (`LyricsScreen.kt:79`) hanya `Text` merah. Satu-satunya retry adalah tombol kembali + buka lagi (VM baru → `init { load() }`).
- **Celah tambahan — artis placeholder bisa memicu error yang sebenarnya bisa dihindari:** `NavGraph` mengoper `s.artist`/`s.title` dari state Player ke route lirik. Bila metadata Player gagal dimuat (G1), `artist` berisi placeholder `"Artis tidak diketahui"` (`PlayerViewModel.kt:317`) — dan kontrak API lirik menolak artis/title kosong/tidak valid (`MusicRepository.kt`, `LyricsViewModel.kt` KDoc; Rust `lyrics()` memakai keduanya sebagai parameter wajib). Hasilnya: pengguna men-tap "Lirik" dari lagu yang gagal dimuat, hampir pasti mendapat error lirik, tanpa tahu penyebabnya ada di layar sebelumnya. Tombol "Lirik" sebaiknya nonaktif (atau lirik memakai metadata antrean) bila metadata belum berhasil dimuat.

### 3.8 MiniPlayer (pelengkap)

- Stateless murni; judul/artis kosong diganti teks pengganti (`MiniPlayer.kt:44`). Tidak ada state loading/error/empty sendiri — tampil hanya bila ada lagu aktif, sesuai kontraknya. **Tidak ada celah di komponen ini.** Satu catatan: MiniPlayer tidak menampilkan error playback apa pun — bila lagu gagal, bar tetap menampilkan judul lama dengan tombol "Putar" — tapi itu konsekuensi G1, bukan cacat MiniPlayer sendiri.

---

## 4. Celah terburuk (peringkat)

| # | Celah | Layar | Bukti | Dampak |
|---|---|---|---|---|
| **G1** | **Player: error tanpa tombol coba lagi + metadata tidak pernah dimuat ulang.** `load()` gagal → judul/artis kosong permanen; "Putar" memanggil `play()` langsung, bukan `load()`. | Player | `ui/player/PlayerScreen.kt:81` (error inline, tanpa tombol); `ui/player/PlayerViewModel.kt:355` (error load), `:377` (`playNow` tanpa `load`); `ui/player/PlayerScreen.kt:57` (loading teks saja) | **Tertinggi.** Layar utama pemutaran: satu kegagalan `audio()` membuat layar kehilangan judul selamanya sampai keluar-masuk. |
| **G2** | **Lyrics: error tanpa tombol coba lagi; satu-satunya retry adalah keluar-masuk layar.** Pesan "Coba lagi nanti." tanpa aksi. Plus: artis placeholder `"Artis tidak diketahui"` diteruskan ke API lirik → error turunan dari G1. | Lyrics | `ui/player/LyricsScreen.kt:79` (error, tanpa tombol); `ui/player/LyricsViewModel.kt:127` (`load()` publik tapi tak dipanggil Screen); `ui/navigation/NavGraph.kt` (~`onShowLyrics`, oper `s.artist`/`s.title`); `ui/player/PlayerViewModel.kt:317` | Tinggi. Lirik gagal = pengguna terjebak; tidak ada pemulihan dalam layar. |
| **G3** | **Library: error apa pun menelan keempat seksi.** `removeFavorite`/`deletePlaylist` gagal → seluruh layar jadi layar error, padahal daftar tetap utuh di state. | Library | `ui/library/LibraryScreen.kt:75` (error didahulukan atas konten); `ui/library/LibraryViewModel.kt:84`, `:105` (error aksi hanya set `error`); `:72` (refresh gagal mempertahankan daftar, tapi Screen membuangnya) | Tinggi. Aksi hapus yang gagal menghukum pengguna dengan kehilangan pandangan atas seluruh library. |
| **G4** | **Favorit tidak pernah bisa terisi — empty-state jalan buntu permanen.** Tidak ada pemanggil `addFavorite()` di UI mana pun; tidak ada UI buat playlist. | Library | `data/local/LibraryRepository.kt:18` (definisi tanpa pemanggil); grep `addFavorite`/`isFavorite` di `ui/`, `NavGraph.kt`, `MainActivity.kt` kosong | Tinggi. "Belum ada favorit" bukan undangan — tidak ada jalan untuk mengubahnya. |
| **G5** | **Pesan error membocorkan mentahan `BridgeException` (`"v1=404"`) ke pengguna** di 5 layar (Album, Artis, Playlist, Moods, Library). | Detail, Moods, Library | `ui/detail/AlbumViewModel.kt:55`, `ArtistViewModel.kt:74`, `PlaylistViewModel.kt:55`, `MoodsViewModel.kt:64`, `LibraryViewModel.kt:78`; bentuk pesan: `rust/uniffi/musictoday_core/musictoday_core.kt:2950` | Sedang. Pesan teknis/bahasa Inggris di depan pengguna; inkonsisten dengan Home/Search yang memakai pesan tetap. |
| **G6** | **Moods: satu field `error` untuk dua sumber gagal + `retry()` berpacu.** Error seksi bisa terhapus oleh `loadMoods`, atau error daftar bisa tampil sebagai error seksi; error seksi tanpa tombol coba lagi. | Moods | `ui/detail/MoodsViewModel.kt:11` (satu `error`), `:93` (dua coroutine bersamaan), `:45` (`error=null`); `ui/detail/MoodsScreen.kt:50`, `:119` | Sedang. Error hilang atau salah tempat — pengguna membaca diagnosis yang salah. |
| **G7** | **Tidak ada state offline di layar mana pun.** Semua error disamaratakan "Periksa koneksi internet" (termasuk 429/500/`success=false`); banner fallback hanya di Home; tidak ada deteksi konektivitas di seluruh `ui/`. | Semua | grep `connectivity`/`NetworkCapabilities`/`isOnline` di `app/src/main/java` kosong; `ui/home/HomeScreen.kt:81` (satu-satunya banner); `ui/home/HomeViewModel.kt:53` (satu-satunya pembaca `isFallbackActive`) | Sedang. Pengguna offline vs server mati mendapat pesan dan perlakuan yang sama; hasil jalur lokal tak bertanda di 8 dari 9 layar. |
| **G8** | **Inkonsistensi loading & empty-state.** Player/Lyrics loading teks polos tanpa spinner; `EmptyState` detail tanpa tombol muat ulang; empty Library tanpa CTA/panduan; "lirik tidak tersedia" huruf kecil. | Player, Lyrics, Detail, Library | `ui/player/PlayerScreen.kt:57`, `ui/player/LyricsScreen.kt:74`; `ui/detail/ArtistScreen.kt:159`; `ui/library/LibraryScreen.kt:100`; `ui/player/LyricsScreen.kt:84` | Rendah–sedang. Bukan bug fungsional, tapi membuat produk terasa belum selesai di tepi-tepinya. |
| G9 (laten) | **Search tidak memeriksa `response.success`.** Saat ini ditutup lapisan Rust (`check_success`, `core/src/api.rs:275`; fallback lokal `success: true`, `core/src/local.rs:816`) dan tidak ada tes yang menguncinya. | Search | `ui/search/SearchViewModel.kt:110` (tanpa cek `success`); `rust/uniffi/musictoday_core/musictoday_core.kt:2696` (field ada) | Rendah (laten). Perlu satu cek + satu tes, menyamakan dengan Home. |

---

## 5. Offline & mode cadangan — temuan khusus

1. **Tidak ada deteksi konektivitas.** Pencarian `offline`/`connectivity`/`NetworkCapabilities`/`isOnline` di seluruh `app/src/main/java` tidak menghasilkan satu pun pemakaian di UI. Tidak ada layar yang tahu perangkat sedang offline sebelum mencoba request dan gagal.
2. **Semua error berbunyi seperti error jaringan.** "Periksa koneksi internet, lalu coba lagi." dipakai Home (`HomeViewModel.kt:86`), Search (`SearchViewModel.kt:129`), dan Player (`PlayerViewModel.kt:355`) untuk **segala** penyebab — padahal penyebabnya bisa 429 rate-limit, 500 server, tenggat 20 detik, atau `success=false`. Pengguna yang kehabisan kuota API dan pengguna yang mematikan Wi-Fi mendapat instruksi yang sama.
3. **Banner fallback hanya di Home.** `isFallbackActive` hanya dibaca `HomeViewModel` (`HomeViewModel.kt:53`, `:81`, `:105`) dan hanya dirender `HomeScreen` (`HomeScreen.kt:81`). Search, Detail, Player, dan Lyrics tidak menampilkan apa pun saat hasil berasal dari jalur lokal (fitur terbatas, sebagian data tidak ada). Pengguna bisa mengira pencarian lokal yang kosong adalah "tidak ada hasil" — padahal itu keterbatasan jalur cadangan.
4. **Library adalah satu-satunya layar yang tahan offline secara alami** (Room lokal), tapi tidak ada pesan yang menyatakannya — dan error Room-nya tetap berbunyi seperti error jaringan (`LibraryViewModel.kt:78`).
5. **Tidak ada pemuatan dari cache saat offline.** Tidak ada layar yang menampilkan data terakhir yang tersimpan sambil menandai "offline, menampilkan data lama" — semuanya all-or-nothing: sukses penuh atau error penuh. (Pengecualian parsial: Home tetap menampilkan section yang berhasil bila explore/charts gagal — tapi itu best-effort antar-endpoint, bukan cache offline.)

---

## 6. Yang sudah benar (jangan dirusak saat perbaikan)

- **Home:** guard `success=false` → Error + tesnya; Empty dengan tombol "Muat ulang"; explore/charts best-effort yang terdokumentasi.
- **Search:** empty-state per filter dengan CTA "Tampilkan Semua"; Idle yang tidak memanggil API; debounce + pembatalan pencarian basi.
- **Detail:** sealed interface exhaustive — tidak ada state yang jatuh ke cabang diam; `CancellationException` diteruskan, bukan dijadikan Error.
- **Lyrics:** kosong dibedakan dari error (`hasLyrics` vs `error`); lirik biasa tidak pernah di-highlight; posisi terakhir diingat saat muat ulang.
- **Player:** auto-advance `STATE_ENDED` sudah di-wiring dari `MainActivity.kt:123` ke ViewModel — terverifikasi, bukan celah; antrean kosong tidak merusak state; judul/artis kosong diganti teks pengganti.
- **Semua layar:** tidak ada layar blank tanpa keterangan — setiap state yang dimodelkan dirender dengan teks. Tidak ditemukan kasus "layar putih" dari state yang tidak tertangani; yang ada adalah pesan yang salah tempat (G6), error yang tak bisa dipulihkan (G1/G2), dan konten yang tertelan error (G3).

---

## 7. Rekomendasi perbaikan (urut prioritas)

1. **P1 — Player: tombol "Coba lagi" yang memanggil `load()` ulang** (`PlayerScreen.kt:81`), plus tampilkan judul/artis terakhir yang diketahui saat load gagal (jangan kosongkan). Pertimbangkan memanggil `load()` dari `togglePlayPause` bila metadata belum termuat.
2. **P1 — Lyrics: tombol "Coba lagi" yang memanggil `load()`** (`LyricsScreen.kt:79`) — ViewModel dan tesnya sudah siap; yang kurang hanya satu tombol. Nonaktifkan tombol "Lirik" di Player bila metadata belum berhasil dimuat (hindari error turunan dari placeholder artis).
3. **P1 — Library: error aksi (hapus favorit/playlist) tampil inline/snackbar, bukan layar penuh.** Pisahkan `error` pemuatan awal dari error aksi; pertahankan konten saat refresh gagal.
4. **P1 — Library: beri jalan mengisi Favorit** (tombol favorit di Player/detail) atau hapus seksi Favorit sampai jalurnya ada. Empty-state tanpa jalan masuk adalah dead-end.
5. **P2 — Pesan error tetap Bahasa Indonesia di semua layar** (ganti interpolasi `${e.message}` di Album/Artis/Playlist/Moods/Library dengan pesan tetap seperti Home/Search; petakan `BridgeException` ke pesan ramah di satu tempat, jangan di tiap ViewModel).
6. **P2 — Moods: pisahkan `moodsError` dan `sectionsError`; buat `retry()` berurutan** (muat daftar dulu, lalu seksi bila ada yang terpilih); beri tombol coba lagi pada error seksi.
7. **P2 — Offline: deteksi konektivitas + pesan berbeda untuk offline vs server vs rate-limit;** tampilkan penanda fallback di luar Home (minimal Search dan Detail).
8. **P3 — Samakan loading (spinner + label di semua layar) dan beri tombol muat ulang pada `EmptyState` detail;** perbaiki kapitalisasi "Lirik tidak tersedia"; tambahkan CTA/panduan pada empty-state Library (mis. "Cari lagu untuk mulai" dengan tautan ke Search).
9. **P3 — Search: tambahkan cek `response.success` + satu tes**, menyamakan dengan Home (G9).

---

## 8. Catatan verifikasi

- Semua temuan di atas berasal dari baca kode statis. **Tidak satu pun dari 353 `@Test` dieksekusi** dalam review ini (Gradle diblokir total sesuai tugas) — termasuk tes-tes state yang relevan: `HomeViewModelTest` (22 tes, termasuk `success=false`), `SearchViewModelTest` (14), `PlayerViewModelTest` (53), `LyricsViewModelTest` (18), `MoodsViewModelTest` (12), `LibraryViewModelTest` (7), `Album/Artist/PlaylistViewModelTest` (8/14/8). Perilaku runtime (mis. apakah `BridgeException` benar-benar sampai sebagai `v1=404` di perangkat) belum terkonfirmasi lewat run.
- File yang dibaca (14 Screen/ViewModel + pendukung): `ui/home/HomeScreen.kt`, `HomeViewModel.kt`; `ui/search/SearchScreen.kt`, `SearchViewModel.kt`; `ui/detail/AlbumScreen.kt`, `AlbumViewModel.kt`, `ArtistScreen.kt`, `ArtistViewModel.kt`, `PlaylistScreen.kt`, `PlaylistViewModel.kt`, `MoodsScreen.kt`, `MoodsViewModel.kt`; `ui/library/LibraryScreen.kt`, `LibraryViewModel.kt`; `ui/player/PlayerScreen.kt`, `PlayerViewModel.kt`, `LyricsScreen.kt`, `LyricsViewModel.kt`, `MiniPlayer.kt`; plus `ui/navigation/NavGraph.kt` (wiring Player/Lyrics), `MainActivity.kt` (wiring `STATE_ENDED`), `data/MusicRepository.kt`, dan binding `rust/uniffi/musictoday_core/musictoday_core.kt`.
