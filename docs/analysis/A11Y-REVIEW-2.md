# A11Y Review 2 — MusicToday Rebuild

- **Reviewer:** Agen U2 — Accessibility Reviewer (tim 50 agent)
- **Tanggal:** 2026-12-21
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD yang direview:** `4126baf` ("Ledger: diagnosis daemon Gradle 01:09 WIB")
- **Ruang lingkup:** semua Screen Compose di `app/src/main/java/com/musictoday/ui/`
  (home, search, library, navigation, detail, player), `MainActivity.kt`,
  `app/src/main/res/values/themes.xml`, `strings.xml`.
- **Metode:** review kode statis saja (read-only). **Tidak** menjalankan Gradle,
  **tidak** membangun/menginstal APK, **tidak** menguji TalkBack/D-pad di
  perangkat. Semua temuan dibuktikan dari kode yang dibaca; hal yang hanya
  bisa dipastikan lewat runtime diberi label **DUGAAN** atau
  "perlu verifikasi runtime".
- **Perbandingan dengan review lama:** review ini adalah review **ulang**
  atas `docs/analysis/A11Y-REVIEW.md` (Agen #20, 2026-12-20, 15 temuan:
  3 Critical, 7 Important, 5 Minor). Setiap temuan lama di bawah ini
  dinyatakan statusnya pada HEAD ini — **MASIH BERLAKU**, **TERJAWAB
  SEBAGIAN**, atau **TERJAWAB** — dengan bukti baris baru, bukan salinan
  review lama. Perubahan kode UI sejak review lama diverifikasi lewat
  `git diff d9f76b0 HEAD` (commit yang memuat A11Y-REVIEW.md) untuk
  memastikan mana yang benar-benar berubah.
- **Ringkasan hasil:** **21 temuan terbuka — 3 Critical, 11 Important,
  7 Minor.** Dari 15 temuan lama: **0 terjawab penuh, 4 terjawab sebagian,
  11 masih berlaku penuh.** Ditambah **6 temuan baru** (A11Y-16 – A11Y-21),
  sebagian besar dari layar baru `LibraryScreen.kt` (332 baris, fix pass N2)
  dan perubahan Home/Player/Lyrics sejak review lama.

| Status temuan lama | Jumlah | ID |
|---|---|---|
| Terjawab penuh | 0 | — |
| Terjawab sebagian | 4 | A11Y-01, A11Y-03, A11Y-05, A11Y-12 |
| Masih berlaku penuh | 11 | A11Y-02, A11Y-04, A11Y-06, A11Y-07, A11Y-08, A11Y-09, A11Y-10, A11Y-11, A11Y-13, A11Y-14, A11Y-15 |
| **Temuan baru** | **6** | **A11Y-16 – A11Y-21** |

| Severity (temuan terbuka) | Jumlah | ID |
|---|---|---|
| Critical | 3 | A11Y-01 (sisa), A11Y-02, A11Y-03 (sisa) |
| Important | 11 | A11Y-04, A11Y-05, A11Y-06, A11Y-07, A11Y-08, A11Y-09, A11Y-10, A11Y-16, A11Y-17, A11Y-18, A11Y-19 |
| Minor | 7 | A11Y-11, A11Y-12 (sisa), A11Y-13, A11Y-14, A11Y-15, A11Y-20, A11Y-21 |

---

## 0. Apa yang berubah sejak review lama (konteks)

Perubahan UI yang relevan dengan aksesibilitas antara `d9f76b0` dan
`4126baf` (dari `git diff`, bukan dari ingatan):

1. **NavGraph di-wire tanpa placeholder** (commit `09aeb9f`):
   rute `ARTIST`, `ALBUM`, `PLAYLIST`, `PLAYER`, `LYRICS` kini merender
   layar aslinya (`NavGraph.kt:208-357`). `PlaceholderScreen` sudah tidak
   ada sebagai composable — satu-satunya sisa adalah penyebutan namanya
   di komentar `NavGraph.kt:60` (komentar basi, bukan kode).
   Ditambah `BackButton` bersama (`NavGraph.kt:173-178`) untuk rute
   Player dan Lyrics.
2. **Layar baru `LibraryScreen.kt`** (332 baris, fix pass N2) + rute
   `LIBRARY` (`NavGraph.kt:230-242`) + tab ketiga "Library" di bottom nav
   (`MainActivity.kt`).
3. **MiniPlayer kini dipasang** di `Scaffold.bottomBar`
   (`MainActivity.kt:189`) — pada review lama ia tidak pernah dipasang.
4. **PlayerScreen:** tombol shuffle/repeat baru (N3) dengan label teks
   status; loading kini menampilkan teks `"Memuat…"`; kontrol
   Sebelumnya/Berikutnya kini memakai antrean nyata.
5. **LyricsScreen:** polling posisi nyata dari `PlaybackService` (L2,
   `LyricsScreen.kt:54-75`) — highlight baris aktif kini bergerak,
   bukan diam di `positionMs = 0` seperti pada review lama.
6. **HomeScreen:** banner mode cadangan (`FallbackBanner`,
   `HomeScreen.kt:76-86`) + grup section "Jelajahi" / "Tangga Lagu"
   (`HomeScreen.kt:151-171`).
7. **ArtistScreen:** tap lagu kini mengisi antrean (F3) — perubahan
   wiring, tanpa dampak a11y langsung.
8. **Tidak ada** perubahan pada: `themes.xml`, `strings.xml`,
   `SearchScreen.kt` (selain wiring antrean), `MoodsScreen.kt`,
   `MiniPlayer.kt`, `AlbumScreen.kt` / `PlaylistScreen.kt` (selain wiring
   antrean), dan **nol** penambahan API aksesibilitas apa pun di mana pun.

### 0.1 Verifikasi ulang klaim arsitektural review lama

- **Nol API aksesibilitas — MASIH.** Grep `onClickLabel`,
  `stateDescription`, `Role.`, `heading()`, `liveRegion`,
  `clearAndSetSemantics`, `mergeDescendants`, `Modifier.semantics`,
  `focusable`, `focusRequester`, `traversalIndex`, `isTraversalGroup`,
  `minimumInteractiveComponentSize` di `app/src/main/java` (di luar
  generated UniFFI): **0 hasil** — sama persis seperti review lama,
  termasuk di file baru `LibraryScreen.kt`. Satu-satunya API a11y tetap
  `contentDescription` pada `AsyncImage` (9 lokasi, §3).
- **Tema — MASIH.** `themes.xml` tidak berubah (stub 3 baris, parent
  `Theme.Material.Light.NoActionBar`, tanpa `values-night/`, tanpa
  `colors.xml`). `MainActivity.kt:113` masih `MaterialTheme {}` telanjang.
  Grep `Color(0x`, hex `#RRGGBB`, `lightColorScheme`, `darkColorScheme`,
  `Typography(`, `FontFamily`, `isSystemInDarkTheme`, `dynamicColor`,
  `.sp`, `fontSize`: **0 hasil** di `app/src/main/java` + `res`.
- **Tes — MASIH NOL.** `grep -c "@Test"` di `app/src/test`: **353** tes
  (naik dari "300+" pada review lama), 0 yang menyentuh aksesibilitas;
  grep `accessibility|semantics|onNodeWith|createAndroidComposeRule`:
  0 hasil; direktori `app/src/androidTest` **tidak ada**.
- **Animasi — MASIH PASS.** Grep `animate|Animated` di `ui/` +
  `MainActivity.kt`: 0 hasil. Tidak ada yang butuh opsi kurangi gerak.
- **Tombol hanya-ikon — MASIH PASS.** Grep `Icon(`, `IconButton`: 0 hasil.
  Semua kontrol tetap berlabel teks. Satu-satunya gambar tetap
  `AsyncImage` (9 lokasi).

---

## 1. Status temuan lama (A11Y-01 – A11Y-15)

### A11Y-01 — Critical — TERJAWAB SEBAGIAN (sisa: MoodsScreen)

**Yang terjawab:** rute `ARTIST`, `ALBUM`, `PLAYLIST`, `PLAYER`, `LYRICS`
kini merender layar asli (`NavGraph.kt:243-357`), bukan
`PlaceholderScreen`. Layar detail punya tombol kembali sendiri
(`ArtistScreen.kt:180`, `AlbumScreen.kt:40`, `PlaylistScreen.kt:40`),
dan rute Player/Lyrics memakai `BackButton` (`NavGraph.kt:173-178`,
dipasang di `NavGraph.kt:318` dan `:351`). Jalan buntu tanpa tombol
kembali yang dideskripsikan review lama **sudah tidak ada** untuk
kelima rute ini.

**Yang tersisa (→ A11Y-21):** `MoodsScreen` masih tidak terjangkau dari
mana pun — grep `MoodsScreen|MoodsViewModel` di `NavGraph.kt` dan
`MainActivity.kt`: 0 hasil; tidak ada rute mood di `Routes`
(`NavGraph.kt:87-112`) dan tidak ada pemanggil di seluruh
`app/src/main/java`. Layarnya (161 baris, termasuk kartu mood dan
daftar section) tetap kode mati. Karena itu A11Y-01 dipertahankan
sebagai Critical-nya sisa, dengan rincian baru di A11Y-21.

### A11Y-02 — Critical — MASIH BERLAKU (memburuk: permukaan bertambah)

Bukti pada HEAD ini: grep §0.1 = 0 untuk semua API semantics. Tidak
satu pun dari perubahan fix pass 1–4 menambahkan `onClickLabel`,
`Role`, `stateDescription`, `heading()`, atau `liveRegion`. Malah
permukaan masalah **bertambah**: `LibraryScreen.kt` menambah 4 area
klik baru tanpa semantics apa pun — baris lagu
(`LibraryScreen.kt:199-201`, `.clickable`), baris unduhan
(`LibraryScreen.kt:276-278`, `.clickable`), baris playlist
(`LibraryScreen.kt:315-317`, `.clickable`), dan 2 tombol "Hapus"
(`LibraryScreen.kt:94`, `:328`). Judul layar baru "Library"
(`LibraryScreen.kt:74-78`) dan judul grup Home "Jelajahi" /
"Tangga Lagu" (`HomeScreen.kt:168-173`) juga tanpa `heading()`.
Semua dampak yang diuraikan review lama (aksi tanpa nama, status
tidak diumumkan, judul section tidak bisa dilompati, perubahan status
tidak diumumkan) berlaku utuh, kini di 10 layar, bukan 9.

### A11Y-03 — Critical — TERJAWAB SEBAGIAN (sisa: sleep timer, bottom nav, kartu mood)

**Yang terjawab — shuffle/repeat kini punya isyarat teks:**
`PlayerScreen.kt:124-151` menampilkan `"Acak: Aktif" / "Acak: Mati"`
dan `"Ulang: Mati" / "Ulang: Semua" / "Ulang: Satu"` — status
disampaikan lewat **teks**, bukan hanya warna (warna primer tetap
dipakai sebagai isyarat kedua). Ini perbaikan nyata atas WCAG 1.4.1
untuk dua kontrol baru N3 tersebut; pola ini layak ditiru untuk
ketiga sisa di bawah.

**Yang masih berlaku:**

1. Sleep timer: `PlayerScreen.kt:160-178` — tombol `"15 mnt"`,
   `"30 mnt"`, `"60 mnt"` masih dibedakan **hanya** lewat
   `color = primary` vs `onSurface` (`PlayerScreen.kt:169-175`).
   Mitigasi sebagian (baru): baris teks `"Timer tidur aktif: X menit"`
   (`PlayerScreen.kt:179-181`) memberi tahu pengguna yang membaca
   seluruh layar timer mana yang aktif — tapi tombol itu sendiri tetap
   tidak mengumumkan status terpilihnya ke TalkBack, dan saat timer
   mati (`null`) tidak ada teks apa pun.
2. Bottom nav: `MainActivity.kt` (`BottomNavItem`, `color = primary`
   vs `onSurfaceVariant`) — tidak berubah; kini dengan **3 tab**
   (Beranda/Cari/Library) alih-alih 2, tetap tanpa ikon, indikator,
   atau semantics `selected`.
3. Kartu mood: `MoodsScreen.kt:143-160` (`containerColor =
   primaryContainer` vs default) — tidak berubah satu baris pun.

### A11Y-04 — Important — MASIH BERLAKU

`SearchScreen.kt:52-60` — `OutlinedTextField` masih tanpa parameter
`label =`, hanya `placeholder = { Text("Cari lagu, artis, album...") }`.
Diff sejak review lama tidak menyentuh field ini sama sekali.
Tidak ada `keyboardOptions` / `imeAction = Search` juga. TalkBack
tetap mengumumkan field tanpa nama tujuan yang stabil.

### A11Y-05 — Important — TERJAWAB SEBAGIAN (sisa: spinner telanjang + nol liveRegion)

**Yang membaik:**

- `PlayerScreen.kt:64-67` — loading kini menampilkan `Text("Memuat…")`
  (dulu spinner telanjang, menurut review lama). Ada teks yang bisa
  dibacakan.
- `LibraryScreen.kt:153-160` — `LibraryLoadingState` mengikuti pola
  benar `LoadingState` layar detail: spinner + teks
  `"Memuat library…"` di bawahnya. Pola baik ini kini dipakai di 6
  layar (detail ×3, Library, Player, Lyrics).

**Yang masih berlaku:** spinner telanjang tanpa teks dan tanpa
`liveRegion` tetap ada di `HomeScreen.kt:99`
(`CircularProgressIndicator()` di `HomeContent.Loading`),
`SearchScreen.kt:88` (state Loading), dan
`MoodsScreen.kt:105` (spinner saat memuat sections, di dalam `Row`
tanpa teks). Semua `ErrorState` / pesan error tetap `Text` biasa tanpa
`liveRegion` (`ArtistScreen.kt:137-147` via helper, `HomeScreen.kt:111`,
`SearchScreen.kt:100`, `LibraryScreen.kt:163-176`,
`PlayerScreen.kt:69-75`, `LyricsScreen.kt:85-88`). **Tidak ada satu
pun `liveRegion` di repo** — perubahan loading/error/empty tetap tidak
diumumkan TalkBack di layar mana pun.

### A11Y-06 — Important — MASIH BERLAKU (kini user-facing, bukan lagi level kode)

`MiniPlayer.kt:33-62` tidak berubah: `Surface` dengan `.clickable`
(membuka Player) membungkus `TextButton` putar/jeda
(`MiniPlayer.kt:59-61`) — klik bersarang tanpa label aksi/state.
**Yang berubah adalah dampaknya:** pada review lama MiniPlayer
"tidak pernah dipasang"; kini ia dipasang di
`MainActivity.kt:189` dalam `Scaffold.bottomBar` dan tampil di semua
layar kecuali Player begitu ada lagu aktif. Pola klik-bersarang ini
sekarang benar-benar dihadapi pengguna TalkBack/D-pad setiap hari.
Perilaku fokus/klik pada area bersarang ini tetap DUGAAN (perlu
verifikasi runtime), tapi polanya sendiri adalah cacat yang
terkonfirmasi di kode.

### A11Y-07 — Important — MASIH BERLAKU (target kecil bertambah)

Tidak ada `sizeIn(48.dp)` / `minimumInteractiveComponentSize` di mana
pun (grep = 0). Yang lama tidak berubah:

- `FilterChip` (`SearchScreen.kt:68-75`): tinggi default Material3
  32dp.
- `TextButton` tinggi default ~40dp: bottom nav
  (`MainActivity.kt`, kini 3 item), `"← Kembali"` di semua layar
  detail + `BackButton` `NavGraph.kt:173-178`, kontrol Player
  (`PlayerScreen.kt:110-118`, `:126-151`, `:162-177`).
- Jarak antar-target sleep timer tetap `spacedBy(4.dp)`
  (`PlayerScreen.kt:162`).

**Baru:** dua tombol `"Hapus"` di Library (`LibraryScreen.kt:94`,
`:328`) memakai `TextButton` default yang sama (~40dp) — target kecil
untuk aksi destruktif (lihat juga A11Y-16). Yang lolos tetap sama:
baris hasil Search (~68dp), baris detail (~64dp), kartu Home 120dp,
kartu mood ~52dp, MiniPlayer ~52dp; baris Library baru juga lolos
(48dp thumbnail + padding vertikal 16dp = ~64dp,
`LibraryScreen.kt:199-201`, `:276-278`, `:315-317`).

### A11Y-08 — Important — MASIH BERLAKU

`themes.xml` tidak berubah (stub terang, tanpa `values-night/`,
tanpa `colors.xml`); `MainActivity.kt:113` masih `MaterialTheme {}`
tanpa percabangan gelap/terang. Pengguna mode gelap sistem tetap
mendapat UI terang. Tidak ada satu pun pasangan warna baru yang
didefinisikan di repo — semua warna tetap default library.

### A11Y-09 — Important — MASIH BERLAKU (meluas ke LibraryScreen)

`maxLines = 1` + `Ellipsis` tetap di semua judul lama
(`HomeScreen.kt:224,233`, `SearchScreen.kt:211,220`,
`ArtistScreen.kt:88,97`, `MiniPlayer.kt:52,58`) dan **bertambah 5
lokasi baru** di `LibraryScreen.kt:221,229` (baris lagu),
`:287,294` (baris unduhan), `:319` (baris playlist). Pada skala font
sistem 1.3×–2.0×, judul/artis/status di semua baris ini tetap
terpotong tanpa cara membaca lengkapnya. Catatan positif yang tetap
berlaku: 0 ukuran teks hardcode (grep `.sp`/`fontSize` = 0) — teks
tetap memakai `MaterialTheme.typography` dan mengikuti skala font
sistem; hanya wadahnya yang tidak memberi ruang.

### A11Y-10 — Important — MASIH BERLAKU (dengan satu contoh benar baru)

Duplikasi judul oleh `contentDescription` tetap ada:
`HomeScreen.kt:215` (`contentDescription = item.title` + `Text`
judul di `HomeScreen.kt:224`) dan `SearchScreen.kt:201` (pola sama,
judul di `SearchScreen.kt:211`). **Contoh benar baru:**
`LibraryScreen.kt:209` dan `:275` memakai `contentDescription = null`
untuk thumbnail baris — tepat seperti `ArtistScreen.kt:75` yang
dipuji review lama. Artinya pola benar sudah dikenal tim dan dipakai
di kode baru, tapi dua lokasi lama belum diperbaiki. Pengecualian yang
tetap benar: cover besar `AlbumScreen.kt:66`,
`PlaylistScreen.kt:66`, foto artis `ArtistScreen.kt:204`, sampul
`PlayerScreen.kt:87` — gambar informatif yang berdiri sendiri.

### A11Y-11 — Minor — MASIH BERLAKU (judul tanpa heading() bertambah)

Semua judul section/layar tetap `Text` biasa tanpa `heading()`:
`HomeScreen.kt:153-157` (judul section), `HomeScreen.kt:168-173`
(judul grup "Jelajahi"/"Tangga Lagu" — **baru**),
`SearchScreen.kt:146` ("Hasil teratas"), `ArtistScreen.kt:115-119`
(`SectionTitle`), `MoodsScreen.kt:66-69`, `LyricsScreen.kt:94`
("Lirik"), `LibraryScreen.kt:74-78` (judul layar "Library") dan
`LibraryScreen.kt:150-160` (`LibrarySectionTitle`: Favorit/Unduhan/
Riwayat/Playlist — **baru**). TalkBack tetap tidak bisa melompati
heading antar-section di layar mana pun.

### A11Y-12 — Minor — TERJAWAB SEBAGIAN (highlight bergerak; umumkan + auto-scroll belum)

**Yang terjawab:** highlight baris aktif kini bergerak mengikuti
playback — `LyricsScreen.kt:54-75` (L2) mengambil posisi nyata dari
`PlaybackService.getEngine(...).repository.positionMs` dan polling
tiap 500 ms, lalu `updatePosition` menggerakkan `activeIndex`.
Premis review lama ("highlight belum bergerak karena positionMs = 0")
sudah tidak berlaku.

**Yang masih berlaku:** `LazyColumn` di `LyricsScreen.kt:106` tidak
memiliki `listState` dan tidak pernah `scrollToItem(activeIndex)` —
pengguna low-vision tetap harus menggulir manual mengikuti highlight.
Tidak ada `liveRegion`/`stateDescription` pada baris aktif
(`LyricsScreen.kt:110-124`): TalkBack tetap tidak tahu baris mana
yang sedang dinyanyikan. Isyarat non-warna baris aktif tetap benar
(warna + bold + latar `primaryContainer`) — lolos WCAG 1.4.1.

### A11Y-13 — Minor — MASIH BERLAKU (lokasi bertambah satu)

Karakter panah literal `"← Kembali"` tetap dipakai di
`AlbumScreen.kt:40`, `PlaylistScreen.kt:40`,
`ArtistScreen.kt:180`, `MoodsScreen.kt:45`, dan **bertambah** di
`BackButton` bersama `NavGraph.kt:175` (dipakai rute Player dan
Lyrics). Total 5 lokasi (dulu 4). TalkBack dapat membacakan "←"
sebagai "panah kiri" sehingga terdengar "panah kiri Kembali".

### A11Y-14 — Minor — MASIH BERLAKU

`strings.xml` tetap hanya berisi `app_name`. Semua string UI baru
ikut hardcode di Kotlin: seluruh label Library
(`LibraryScreen.kt`: "Library", "Favorit", "Unduhan", "Riwayat",
"Playlist", "Hapus", "Menunggu", "Mengunduh …%", "Selesai", "Gagal",
"Dibatalkan", "Belum ada …"), teks banner
(`HomeScreen.kt:77`), label shuffle/repeat/timer
(`PlayerScreen.kt:130,137-143,170,177,180`). Semua
`contentDescription` juga tetap literal. Bukan cacat TalkBack
langsung, tapi label a11y tetap tidak terpusat dan tidak bisa
dilokalisasi.

### A11Y-15 — Minor — MASIH BERLAKU

353 `@Test` di `app/src/test` (23 file), **0** tes aksesibilitas;
tidak ada `app/src/androidTest`; grep
`accessibility|semantics|onNodeWith|createAndroidComposeRule` = 0.
Semua temuan dokumen ini (lama maupun baru) tetap belum
terverifikasi runtime — termasuk yang berlabel DUGAAN di review lama
(rasio kontras dari palet default, tinggi default FilterChip/
TextButton, perilaku fokus `LazyRow`).

---

## 2. Temuan baru (A11Y-16 – A11Y-21)

### A11Y-16 — Important — BARU — Tombol "Hapus" ganda berlabel identik, aksi destruktif tanpa konfirmasi

Bukti: `LibraryScreen.kt:94-96` (`TextButton` "Hapus" di tiap baris
favorit → `viewModel.removeFavorite(song.id)`) dan
`LibraryScreen.kt:328-330` (`TextButton` "Hapus" di tiap baris
playlist → `onDelete`). TalkBack mengumumkan setiap tombol hanya
sebagai "Hapus" — pengguna tidak mendengar **apa** yang akan dihapus
(lagu/playlist mana), karena tidak ada `contentDescription` /
`onClickLabel` yang menyertakan nama item. Lebih berat: penghapusan
langsung terjadi tanpa dialog konfirmasi — pengguna TalkBack atau
pengguna dengan tremor yang salah ketuk kehilangan favorit/playlist
tanpa jalan kembali. Perbaikan: beri label aksi berparameter
("Hapus <nama> dari favorit" / "Hapus playlist <nama>") dan tampilkan
dialog konfirmasi sebelum menghapus.

### A11Y-17 — Important — BARU — Baris unduhan menampilkan songId mentah; progres hanya teks persen tanpa semantics

Bukti: `LibraryScreen.kt:282-300` — `LibraryDownloadRow` menampilkan
`download.songId` sebagai teks utama (`LibraryScreen.kt:283-286`),
karena model `Download` tidak menyimpan judul/artis (diakui di
komentar `LibraryScreen.kt:264-267`). TalkBack membacakan ID mentah
(mis. deretan huruf/angka) yang tidak bermakna bagi pengguna — baris
ini tidak memberi tahu lagu apa yang diunduh. Status
(`LibraryScreen.kt:287-294`, via `downloadStatusLabel`,
`LibraryScreen.kt:250-258`) hanya teks: `"Mengunduh 42%"` tanpa
`ProgressIndicator` dan tanpa semantics progres — TalkBack tidak
mengumumkan nilai progres sebagai progres, dan perubahan persen tidak
diumumkan (tanpa `liveRegion`). Perbaikan: tampilkan judul/artis dari
metadata lagu bila tersedia (atau "Judul tidak diketahui" seperti
pola MiniPlayer), dan sertakan `LinearProgressIndicator(progress)`
dengan semantics progres; umumkan selesainya unduhan secara sopan.

### A11Y-18 — Important — BARU — Baris playlist Library: clickable bersarang (baris + tombol Hapus)

Bukti: `LibraryScreen.kt:311-332` — `LibraryPlaylistRow` memakai
`.clickable(onClick = onClick)` pada `Row` (membuka playlist) yang
membungkus `TextButton(onClick = onDelete)` ("Hapus"). Ini pola
persis A11Y-06 (MiniPlayer) di layar baru: dua target klik bersarang,
tanpa `onClickLabel` yang membedakan "buka playlist" dari "hapus
playlist". Pengguna TalkBack/D-pad berisiko memicu aksi yang salah.
Perbaikan: sama seperti A11Y-06 — pisahkan area klik atau beri
semantics eksplisit pada keduanya (`onClickLabel = "Buka playlist …"`
/ `"Hapus playlist …"`); jangan andalkan urutan fokus default.

### A11Y-19 — Important — BARU — Banner mode cadangan tidak diumumkan ke TalkBack

Bukti: `HomeScreen.kt:76-86` (`FallbackBanner`) — teks
"Mode cadangan — memakai jalur lokal, sebagian fitur mungkin
terbatas" muncul/hilang mengikuti flag `isFallbackActive`
(`HomeScreen.kt:55-63`, flag sticky selama proses hidup). Banner ini
adalah **perubahan status aplikasi** (fitur terbatas, jalur lokal),
tetapi berupa `Text` biasa tanpa `liveRegion`, tanpa semantics, dan
tanpa ikon — TalkBack tidak mengumumkan saat mode cadangan aktif,
sehingga pengguna tunanetra tidak tahu sebagian fitur (mis. audio
lokal yang gagal dengan LOGIN_REQUIRED) memang sedang terbatas.
Catatan kontras (DUGAAN, palet default terang Material3):
`onTertiaryContainer #31111D` di atas `tertiaryContainer #FFD8E4`
≈ **13.2:1** — lolos WCAG AA 4.5:1, jadi masalahnya bukan kontras,
melainkan pengumuman. Perbaikan: bungkus banner dengan
`Modifier.semantics { liveRegion = LiveRegionMode.Polite }` atau
umumkan sekali saat flag berubah.

### A11Y-20 — Minor — BARU — Player tidak mengekspos posisi putar / kontrol seek

Bukti: `PlayerScreen.kt:96-99` — satu-satunya info waktu adalah
`Text(state.duration)` (durasi total). Tidak ada `Slider`, tidak ada
teks posisi saat ini, tidak ada `seekTo` di UI (grep `Slider|seekTo`
di `PlayerScreen.kt`: 0). Pengguna TalkBack tidak bisa mengetahui
sudah berapa lama lagu berjalan dan tidak bisa melompat ke bagian
lagu — untuk podcast/lagu panjang ini membatasi navigasi mandiri.
(Catatan: ini temuan aksesibilitas atas fitur yang belum ada, bukan
regresi — prioritasnya di bawah temuan Critical/Important — tapi
bila kontrol seek ditambahkan nanti, ia wajib punya semantics
`stateDescription` posisi dan target ≥ 48dp sejak awal.)
Perbaikan: tambahkan Slider dengan `contentDescription` /
`stateDescription` posisi, atau minimal teks "posisi / durasi" yang
diperbarui.

### A11Y-21 — Minor — BARU (sisa A11Y-01) — MoodsScreen tetap tidak terjangkau

Bukti: `MoodsScreen.kt` (161 baris) tidak dirujuk dari mana pun —
grep `MoodsScreen|MoodsViewModel` di `NavGraph.kt` dan
`MainActivity.kt`: 0 hasil; tidak ada rute mood di `Routes`
(`NavGraph.kt:87-112`). Padahal `HomeScreen` kini punya grup
"Jelajahi" (`HomeScreen.kt:151-155`) — tidak ada satupun tautan ke
Moods dari Home, Search, atau bottom nav. Seluruh perbaikan a11y
yang dibutuhkan layar ini (A11Y-03 kartu mood, A11Y-05 spinner
sections, A11Y-11 heading, A11Y-13 tombol kembali) tidak ada
artinya bagi pengguna sampai ada rute + tautan masuk. Perbaikan:
sambungkan rute mood ke NavGraph + tautan dari Home/bottom nav,
atau hapus layar mati ini dari repo agar tidak menyesatkan review
berikutnya.

---

## 3. Kontras & teks (verifikasi ulang §1 review lama)

Pasangan warna yang **ditemukan di kode** pada HEAD ini — semuanya
tetap token `MaterialTheme.colorScheme`, bukan hex; tidak ada pasangan
kustom baru kecuali satu:

| Pasangan (baru / lama) | Lokasi | Rasio (DUGAAN, palet default terang M3) | WCAG AA 4.5:1 |
|---|---|---|---|
| `onSurface` / `surface` | seluruh layar | 16.23:1 | ✅ |
| `onSurfaceVariant` / `surface` | `HomeScreen.kt:233`, `SearchScreen.kt:220`, `LibraryScreen.kt:229` | 8.88:1 | ✅ |
| `primary` / `surface` | `PlayerScreen.kt:130,143,171`, `MainActivity.kt` (bottom nav) | 6.12:1 | ✅ |
| `error` / `surface` | `PlayerScreen.kt:70`, `LyricsScreen.kt:86`, `MoodsScreen.kt:120` | 6.21:1 | ✅ |
| `onSurface` / `surfaceVariant` | `MiniPlayer.kt:34`, `PlayerScreen.kt:83` | 13.23:1 | ✅ |
| `onSurface` / `primaryContainer` | `LyricsScreen.kt:118`, `MoodsScreen.kt:150` | 13.24:1 | ✅ |
| **`onTertiaryContainer` / `tertiaryContainer` (BARU)** | **`HomeScreen.kt:80,83` (banner)** | **≈13.2:1** | ✅ |
| putih / `primary` (tombol berisi) | `Button` di semua layar | 6.44:1 | ✅ |

**Kesimpulan §3:** tidak ada pasangan teks yang gagal kontras — dengan
catatan yang sama seperti review lama: rasio dihitung dari palet
**default** terang Material3 (BOM 2024.12.00), karena repo tetap tidak
mendefinisikan warna apa pun. Satu pasangan baru (banner) juga lolos.
Yang tetap belum teruji: kontras dalam mode gelap (tidak ada mode
gelap — A11Y-08) dan semua rasio di atas pada perangkat nyata.

**Teks:** tetap 0 ukuran hardcode; semua teks memakai
`MaterialTheme.typography` (sp) dan mengikuti skala font sistem.
Pengecualian yang tetap benar: deskripsi artis/album/playlist
(`ArtistScreen.kt:218`, `AlbumScreen.kt:96`, `PlaylistScreen.kt:96`)
tanpa `maxLines` — tidak terpotong saat font diperbesar.

---

## 4. TalkBack & navigasi tanpa sentuh (verifikasi ulang)

### Yang sudah benar — bertambah 3 bukti baru

- **Thumbnail dekoratif `null` di Library** (`LibraryScreen.kt:209`,
  `:275`) — pola benar yang sama seperti `ArtistScreen.kt:75`.
- **Loading berteks di layar baru** (`LibraryScreen.kt:153-160`) dan
  **Player** (`PlayerScreen.kt:64-67`) — ada teks yang bisa dibacakan.
- **Status shuffle/repeat lewat teks** (`PlayerScreen.kt:130-143`) —
  satu-satunya status di aplikasi yang kini punya isyarat non-warna
  **dan** terbaca TalkBack sebagai teks biasa.
- **FilterChip (DUGAAN positif):** `FilterChip` Search
  (`SearchScreen.kt:68-75`) adalah komponen standar Material3 yang
  mengekspos state `selected` lewat semantics bawaannya — bila benar,
  ini satu-satunya kontrol terpilih yang statusnya terumumkan ke
  TalkBack. **Perlu verifikasi runtime** (belum bisa dipastikan dari
  kode; tidak ada tes Compose yang membuktikannya).
- Tetap benar: semua tombol berlabel teks (0 `Icon`/`IconButton`);
  semua kontrol memakai komponen standar yang bisa difokuskan;
  urutan komposisi layar logis (atas → bawah); tidak ada animasi.

### Yang masih salah — ringkas

- **Semantics kustom: 0** di 10 layar + `MainActivity` (A11Y-02).
- **Heading: 0** (A11Y-11) — kini 11+ judul terdampak termasuk layar
  Library dan grup Home baru.
- **Live region: 0** (A11Y-05, A11Y-19) — loading/error/empty/banner
  tidak diumumkan.
- **Fokus eksplisit: 0** (`focusRequester`/`focusable`/`traversalIndex`
  = 0) — tidak ada fokus awal saat pindah layar, tidak ada penanganan
  ujung `LazyRow` Home (`HomeScreen.kt:159-167`) dan chip Search
  (`SearchScreen.kt:61-75`); DUGAAN perilaku D-pad di sana tetap
  seperti review lama.
- **MiniPlayer kini live** dengan klik bersarang (A11Y-06) —
  satu-satunya temuan yang dampak penggunanya **naik** sejak review
  lama, karena dulu hanya level kode.
- **MoodsScreen tetap mati** (A11Y-21) — satu-satunya layar yang
  masih tidak terjangkau.

---

## 5. Daftar temuan (ringkas, dengan status vs review lama)

| ID | Severity | Status vs review lama | Temuan | Bukti |
|---|---|---|---|---|
| A11Y-01 | Critical | TERJAWAB SEBAGIAN | Rute detail/player/lirik sudah terhubung; MoodsScreen masih jalan buntu (kode mati) | `NavGraph.kt:208-357`; sisa → A11Y-21 |
| A11Y-02 | Critical | MASIH BERLAKU | Nol API semantics/fokus di seluruh UI (kini 10 layar) | grep §0.1 = 0; `LibraryScreen.kt:199,276,315` |
| A11Y-03 | Critical | TERJAWAB SEBAGIAN | Status hanya lewat warna: shuffle/repeat TERJAWAB (label teks); sleep timer, bottom nav, kartu mood masih | `PlayerScreen.kt:124-151` (baik) vs `:169-175`; `MainActivity.kt` (BottomNavItem); `MoodsScreen.kt:149-152` |
| A11Y-04 | Important | MASIH BERLAKU | Kolom cari tanpa `label=`; hanya placeholder | `SearchScreen.kt:52-60` |
| A11Y-05 | Important | TERJAWAB SEBAGIAN | Loading/error tidak diumumkan; Player + Library kini berteks; spinner telanjang tersisa di Home/Search/Moods; 0 liveRegion | `HomeScreen.kt:99`; `SearchScreen.kt:88`; `MoodsScreen.kt:105` |
| A11Y-06 | Important | MASIH BERLAKU | MiniPlayer: `clickable` bersarang, tanpa label aksi/state — **kini dipasang & user-facing** | `MiniPlayer.kt:33-62`; `MainActivity.kt:189` |
| A11Y-07 | Important | MASIH BERLAKU | Target < 48dp: FilterChip 32dp, TextButton ~40dp, jarak sleep timer 4dp; tambah tombol "Hapus" Library | `SearchScreen.kt:68-75`; `PlayerScreen.kt:162`; `LibraryScreen.kt:94,328` |
| A11Y-08 | Important | MASIH BERLAKU | Tidak ada dark theme; selalu terang | `themes.xml`; `MainActivity.kt:113` |
| A11Y-09 | Important | MASIH BERLAKU | `maxLines = 1` + Ellipsis; tambah 5 lokasi di Library | `HomeScreen.kt:224,233`; `SearchScreen.kt:211,220`; `LibraryScreen.kt:221,229,287,294,319` |
| A11Y-10 | Important | MASIH BERLAKU | `contentDescription` gambar menduplikasi judul teks | `HomeScreen.kt:215`; `SearchScreen.kt:201` |
| A11Y-11 | Minor | MASIH BERLAKU | Judul section/layar tanpa `heading()`; tambah Library + grup Home | `HomeScreen.kt:168-173`; `LibraryScreen.kt:74,150` |
| A11Y-12 | Minor | TERJAWAB SEBAGIAN | Baris lirik aktif: highlight kini bergerak (L2); auto-scroll + pengumuman belum | `LyricsScreen.kt:54-75` (baik) vs `:106` (tanpa listState) |
| A11Y-13 | Minor | MASIH BERLAKU | Tombol kembali memakai karakter `"←"` literal; tambah BackButton NavGraph | `NavGraph.kt:175`; `AlbumScreen.kt:40`; `PlaylistScreen.kt:40`; `ArtistScreen.kt:180`; `MoodsScreen.kt:45` |
| A11Y-14 | Minor | MASIH BERLAKU | Semua string UI hardcode; `strings.xml` hanya `app_name` | `strings.xml`; `LibraryScreen.kt`; `HomeScreen.kt:77`; `PlayerScreen.kt:130-180` |
| A11Y-15 | Minor | MASIH BERLAKU | Tidak ada tes aksesibilitas (353 @Test, 0 a11y; tanpa androidTest) | `app/src/test`; grep §0.1 |
| A11Y-16 | Important | **BARU** | Tombol "Hapus" ganda berlabel identik; hapus destruktif tanpa konfirmasi | `LibraryScreen.kt:94-96,328-330` |
| A11Y-17 | Important | **BARU** | Baris unduhan tampilkan songId mentah; progres hanya teks "%" tanpa semantics | `LibraryScreen.kt:282-300,250-258` |
| A11Y-18 | Important | **BARU** | Baris playlist Library: clickable bersarang (baris + Hapus) | `LibraryScreen.kt:311-332` |
| A11Y-19 | Important | **BARU** | Banner mode cadangan tidak diumumkan (tanpa liveRegion) | `HomeScreen.kt:76-86` |
| A11Y-20 | Minor | **BARU** | Player tanpa posisi putar / kontrol seek | `PlayerScreen.kt:96-99` |
| A11Y-21 | Minor | **BARU** (sisa A11Y-01) | MoodsScreen tidak terjangkau (tanpa rute, tanpa pemanggil) | `MoodsScreen.kt`; `NavGraph.kt:87-112` |

---

## 6. Tiga temuan terpenting (untuk koordinator)

1. **A11Y-02 (Critical) — Nol semantics di seluruh UI, kini di 10
   layar.** Tidak ada satu pun `onClickLabel`, `Role`,
   `stateDescription`, `heading()`, atau `liveRegion` (grep = 0),
   dan layar baru Library menambah 4 area klik + 2 tombol tanpa
   semantics. Ini satu perbaikan sistematis yang menaikkan seluruh
   aplikasi; kerjakan sebelum menambah layar baru lagi, supaya
   setiap layar baru tidak mengulang cacat yang sama.
2. **A11Y-01/A11Y-21 (Critical, sisa) + A11Y-03 (Critical, sisa) —
   Dua rute/status yang belum selesai.** Lima rute sudah terhubung,
   tapi `MoodsScreen` masih kode mati; sleep timer, bottom nav
   (kini 3 tab), dan kartu mood masih membedakan "aktif" semata
   lewat warna. Pola perbaikan sudah ada di repo sendiri — tiru
   label teks shuffle/repeat (`PlayerScreen.kt:130-143`) untuk
   sleep timer dan kartu mood, dan ganti bottom nav kustom dengan
   `NavigationBar`/`NavigationBarItem` standar (memperbaiki
   A11Y-02 + A11Y-03 + A11Y-07 sekaligus, seperti disarankan review
   lama).
3. **A11Y-06 + A11Y-16/A11Y-18 (Important) — Klik bersarang dan
   aksi destruktif kini user-facing.** MiniPlayer sudah dipasang
   (`MainActivity.kt:189`) dengan klik bersarang yang sama seperti
   dulu; Library menambah pola yang sama di baris playlist plus dua
   tombol "Hapus" berlabel identik tanpa konfirmasi. Prioritaskan
   karena risikonya bukan sekadar tidak terbaca — pengguna bisa
   memicu aksi yang salah atau menghapus data tanpa jalan kembali.

---

## 7. Catatan metode & batasan

- Review statis atas kode di branch `plan/rebuild-2026-12-20`, HEAD
  `4126baf` (2026-12-21). Tidak ada build, APK, atau pengujian
  TalkBack/D-pad runtime — temuan yang bergantung pada perilaku
  runtime diberi label **DUGAAN** (rasio kontras dari palet default
  Material3 termasuk pasangan banner baru; tinggi default FilterChip
  32dp / TextButton ~40dp; perilaku fokus `LazyRow`; semantics
  `selected` bawaan FilterChip; perilaku klik/fokus pada area
  `clickable` bersarang).
- Status tiap temuan lama ditentukan dengan membandingkan isi file
  pada HEAD ini dan `git diff d9f76b0 HEAD` untuk file UI — bukan
  dengan menyalin review lama. Nomor baris di dokumen ini adalah
  nomor baris pada HEAD `4126baf`; nomor baris review lama sudah
  bergeser (mis. `ArtistScreen.kt:74` → `:75`,
  `HomeScreen.kt:143` → `:215`) dan tidak dipakai di sini.
- Bottom nav tetap `Row` + `TextButton` kustom
  (`MainActivity.kt`), bukan `NavigationBar` Material3 — karena itu
  ia tetap tidak mendapat semantics tab/selected bawaan.
- File ini satu-satunya yang ditulis reviewer; tidak ada commit,
  tidak ada perubahan kode, Gradle tidak dijalankan,
  `LEDGER.md` dan file lain tidak disentuh.
