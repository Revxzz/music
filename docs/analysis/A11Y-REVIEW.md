# A11Y Review — MusicToday Rebuild

- **Reviewer:** Agen #20 — Accessibility Reviewer
- **Tanggal:** 2026-12-20
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **Ruang lingkup:** semua file UI di `app/src/main/java/com/musictoday/ui/`
  (home, search, navigation, player, detail), `MainActivity.kt`,
  `app/src/main/res/values/themes.xml`, `strings.xml`, `app/build.gradle.kts`
  (Compose BOM 2024.12.00, Material3, `minSdk = 24`, `targetSdk = 35`).
- **Metode:** review kode statis saja (read-only). **Tidak** menjalankan Gradle,
  **tidak** membangun/menginstal APK, **tidak** menguji TalkBack/D-pad di
  perangkat. Semua temuan di bawah ini dibuktikan dari kode yang dibaca;
  hal yang hanya bisa dipastikan lewat runtime diberi label **DUGAAN** atau
  "perlu verifikasi runtime".
- **Ringkasan hasil:** **15 temuan — 3 Critical, 7 Important, 5 Minor.**

| Severity | Jumlah | ID |
|---|---|---|
| Critical | 3 | A11Y-01, A11Y-02, A11Y-03 |
| Important | 7 | A11Y-04 – A11Y-10 |
| Minor | 5 | A11Y-11 – A11Y-15 |

---

## 0. Temuan arsitektural yang memengaruhi seluruh review

### 0.1 Tema: tidak ada satu pun warna/tipe kustom di repo

- `app/src/main/res/values/themes.xml` hanya berisi stub (3 baris):
  `<style name="Theme.MusicToday" parent="android:Theme.Material.Light.NoActionBar" />`
  — tanpa atribut warna, tanpa `values-night/`, tanpa `colors.xml`
  (file `colors.xml` **tidak ada** di `app/src/main/res/`).
- `MainActivity.kt:31` memakai `MaterialTheme { … }` telanjang — tanpa
  `colorScheme`, tanpa `typography`, tanpa `isSystemInDarkTheme()`.
  Grep seluruh `app/src/main/java` + `res`: **0** kemunculan `Color(0x…`,
  kode hex `#RRGGBB`, `lightColorScheme`, `darkColorScheme`, `Typography(`,
  `FontFamily`, `isSystemInDarkTheme`, `dynamicColor`.
- **Konsekuensi:** seluruh warna & ukuran teks aplikasi **100% mengandalkan
  default library Material3**. Kontras di §1 dihitung dari palet default
  terang Material3 (bukan nilai di repo) — lihat catatan DUGAAN di §1.

### 0.2 Layar yang direview sebagian besar tidak terjangkau di aplikasi

- `NavGraph.kt:93-114` — rute `ARTIST`, `ALBUM`, `PLAYLIST`, `PLAYER`,
  `LYRICS` semuanya dirender sebagai `PlaceholderScreen("… — segera hadir.")`.
  Layar `ArtistScreen`, `AlbumScreen`, `PlaylistScreen`, `PlayerScreen`,
  `LyricsScreen`, `MoodsScreen` **tidak pernah dipanggil** dari mana pun
  (grep pemanggilan: hanya definisi `fun …Screen(`).
- `MiniPlayer` juga tidak pernah dipasang di `MainActivity.kt` maupun layar lain.
- Artinya temuan A11Y pada layar-layar itu adalah temuan **level kode**;
  yang benar-benar bisa diuji pengguna hari ini hanya Home, Search, dan
  bottom bar. Lihat A11Y-01.

### 0.3 Nol API aksesibilitas di seluruh kode UI

Grep `onClickLabel`, `stateDescription`, `Role.`, `heading()`, `liveRegion`,
`clearAndSetSemantics`, `mergeDescendants`, `Modifier.semantics`,
`focusable`, `focusRequester`, `traversalIndex`, `isTraversalGroup` di
`app/src/main/java` (di luar kode generated UniFFI): **0 hasil**.
Satu-satunya API a11y yang dipakai adalah `contentDescription` pada
`AsyncImage` (7 lokasi, §3). Lihat A11Y-02.

---

## 1. Kontras & teks

### Yang sudah benar (bukti)

- **Semua teks memakai `MaterialTheme.typography`** (`bodySmall`,
  `bodyMedium`, `bodyLarge`, `titleMedium`, `titleLarge`, `headlineSmall`)
  di semua layar. Grep `\.sp`, `fontSize`, `lineHeight` di UI: **0 hasil**
  — tidak ada ukuran teks hardcode yang mengunci skala. Karena tipografi
  Material3 memakai `sp`, teks **mengikuti skala font sistem** (pengaturan
  "Ukuran font" Android) secara default.
- **Pasangan warna yang ditemukan di kode** (semua berupa token
  `MaterialTheme.colorScheme`, bukan hex):
  - teks isi `onSurface` di atas `surface` — `PlayerScreen.kt:94`,
    `LyricsScreen.kt:71`, `SearchScreen.kt:202`, dll.
  - teks sekunder `onSurfaceVariant` di atas `surface` — `HomeScreen.kt:160`,
    `SearchScreen.kt:211`, `ArtistScreen.kt:95`, `AlbumScreen.kt:70`,
    `PlaylistScreen.kt:71`, `MainActivity.kt:100`.
  - teks `primary` di atas `surface` — `LyricsScreen.kt:69`,
    `PlayerScreen.kt:121`, `MainActivity.kt:98`.
  - teks `error` di atas `surface` — `PlayerScreen.kt:70`,
    `LyricsScreen.kt:52`, `MoodsScreen.kt:114`.
  - teks `onSurface` di atas `surfaceVariant` — `MiniPlayer.kt:33`
    (latar bar), `PlayerScreen.kt:83` (placeholder sampul).
  - teks `onSurface` di atas `primaryContainer` — `LyricsScreen.kt:77`
    (baris lirik aktif), `MoodsScreen.kt:150` (kartu mood terpilih).
- **Rasio kontras (dihitung dari palet default terang Material3,
  BUKAN nilai repo — repo tidak mendefinisikan warna apa pun):**

  | Pasangan | Rasio | Ambang WCAG AA |
  |---|---|---|
  | `onSurface #1D1B20` / `surface #FEF7FF` | **16.23:1** | 4.5:1 teks normal ✅ |
  | `onSurfaceVariant #49454F` / `surface #FEF7FF` | **8.88:1** | 4.5:1 ✅ |
  | `primary #6750A4` / `surface #FEF7FF` | **6.12:1** | 4.5:1 ✅ |
  | `error #B3261E` / `surface #FEF7FF` | **6.21:1** | 4.5:1 ✅ |
  | `onSurface` / `surfaceVariant #E7E0EC` | **13.23:1** | 4.5:1 ✅ |
  | `onSurface` / `primaryContainer #EADDFF` | **13.24:1** | 4.5:1 ✅ |
  | `primary` / `primaryContainer #EADDFF` | 5.00:1 | — (tidak dipakai sebagai pasangan teks di kode) |
  | putih / `primary` (teks di atas tombol berisi) | 6.44:1 | 4.5:1 ✅ |

  **DUGAAN (perlu verifikasi runtime):** rasio-rasio ini benar **hanya jika**
  build benar-benar memakai skema default terang Material3 dari BOM
  2024.12.00. Karena repo tidak mendefinisikan skema sendiri, tidak ada
  pasangan warna kustom yang bisa gagal — tapi juga tidak ada yang
  **diuji**: tidak ada satu pun tes aksesibilitas/kontras di
  `app/src/test` (hanya tes ViewModel, repository, parser — grep
  `accessibility|semantics|TalkBack|onNodeWith`: 0 hasil di luar UI).
  Jika suatu saat ditambahkan warna brand kustom, kontras harus dihitung
  ulang dari nilai hex-nya.

### Temuan §1

**A11Y-08 — Important — Tidak ada dark theme; aplikasi selalu terang.**
Bukti: `themes.xml` parent `Theme.Material.Light.NoActionBar`;
`MainActivity.kt:31` `MaterialTheme {}` tanpa percabangan gelap/terang;
tidak ada `values-night/`, `isSystemInDarkTheme()`, atau `darkColorScheme`.
Pengguna yang mengaktifkan mode gelap sistem (umum bagi pengguna low-vision /
sensitif cahaya) tetap mendapat UI terang menyilaukan. Ini bukan kegagalan
kontras pasangan tertentu, melainkan tidak adanya mode yang diminta sistem.
Perbaikan: definisikan `darkColorScheme()` + `lightColorScheme()` eksplisit
di file `ui/theme/Theme.kt`, hormati `isSystemInDarkTheme()`, dan uji ulang
semua pasangan di §1 dalam mode gelap.

**A11Y-09 — Important — `maxLines = 1` + `Ellipsis` di semua judul/subtitle:
teks terpotong saat skala font sistem diperbesar.**
Bukti: `HomeScreen.kt:149-163` (judul + subtitle kartu), `SearchScreen.kt:200-215`
(judul + subtitle baris hasil), `ArtistScreen.kt:84-106` (judul, subtitle,
durasi), `MiniPlayer.kt:43-54` (judul + artis). Semua memakai `maxLines = 1`
dan `TextOverflow.Ellipsis`. Pada skala font 1.3×–2.0× (pengaturan aksesibilitas
Android), judul lagu/artis yang tadinya pas akan terpotong menjadi "…"
tanpa cara membaca lengkapnya — TalkBack pun hanya membacakan teks yang
terpotong. Perbaikan: izinkan `maxLines = 2` untuk judul (dan pertahankan
`Ellipsis`), atau sediakan `contentDescription` lengkap pada kartu/baris.
Catatan: ini tidak membatalkan poin positif "memakai sp" di atas — teks
tetap membesar, hanya wadahnya yang tidak memberi ruang.

---

## 2. TalkBack

### Yang sudah benar (bukti)

- Gambar sampul/foto **mayoritas** punya `contentDescription` bermakna:
  `PlayerScreen.kt:78` `"Sampul album"`, `ArtistScreen.kt:195`
  `"Foto ${artist.name}"`, `AlbumScreen.kt:60` `"Cover ${album.title}"`,
  `PlaylistScreen.kt:60` `"Cover ${playlist.title}"`.
- Semua tombol utama memakai **teks**, bukan ikon saja (grep `Icon(``,
  `IconButton`: **0 hasil** di seluruh `app/src/main/java`):
  `"Putar"/"Jeda"`, `"Berikutnya"`, `"Lirik"`, `"Coba lagi"`,
  `"Muat ulang"`, `"Tampilkan Semua"`, `"Matikan"`, `"← Kembali"`,
  `"Beranda"`, `"Cari"` — TalkBack membacakan label tombol apa adanya.
- `ArtistScreen.kt:74` memakai `contentDescription = null` untuk thumbnail
  baris lagu — benar, karena gambar itu dekoratif/duplikat judul di sebelahnya.

### Temuan §2

**A11Y-02 — Critical — Tidak ada satu pun semantics kustom di seluruh UI:
semua elemen klik tanpa nama aksi, peran, dan status.**
Bukti: grep §0.3 = 0 hasil untuk `onClickLabel`, `Role.*`, `stateDescription`,
`heading()`, `liveRegion`, `Modifier.semantics`. Dampak per elemen:
- Kartu lagu Home (`HomeScreen.kt:137-139`, `.clickable`) dan baris hasil
  Search (`SearchScreen.kt:186`, `.clickable`) dan baris detail
  (`ArtistScreen.kt:63`, `.clickable`): TalkBack mengumumkan teks mentah
  (judul + subtitle) + aksi generik tanpa nama aksi — pengguna tidak mendengar
  *"Buka album X"* / *"Putar lagu Y"*, hanya tahu "bisa diketuk".
  Tidak ada `Role.Button`, tidak ada `onClickLabel`.
- Kartu mood (`MoodsScreen.kt:143-153`, `Card(onClick = …)`): status
  terpilih/tidak terpilih tidak diumumkan (`stateDescription` tidak ada);
  lihat juga A11Y-03.
- Tombol putar/jeda (`MiniPlayer.kt:56-58`, `PlayerScreen.kt:99-101`):
  label berubah "Putar"/"Jeda" (bagus), tapi status pemutaran tidak
  diekspos sebagai state — TalkBack tidak mengumumkan "sedang memutar".
- Judul section (`HomeScreen.kt:112-115`, `SearchScreen.kt:145`,
  `ArtistScreen.kt:115-119` `SectionTitle`, `MoodsScreen.kt:66-69`):
  tanpa `heading()` — pengguna TalkBack tidak bisa melompat antar-heading.
- Perubahan status loading/error/empty di semua layar: tanpa `liveRegion` —
  TalkBack tidak mengumumkan "Memuat…", "Gagal memuat", atau "Tidak ada hasil"
  saat state berubah (lihat juga A11Y-05).
Perbaikan: tambahkan `Modifier.semantics { onClick(label = "Putar lagu …",
action = …) }` / `Role.Button` pada semua `.clickable` dan `Card(onClick)`;
`stateDescription = "Terpilih"/"Sedang memutar"` pada kontrol status;
`heading()` pada judul section; `liveRegion = LiveRegionMode.Polite` pada
area status. Prioritaskan Home + Search + bottom bar karena itulah yang
terjangkau pengguna hari ini.

**A11Y-10 — Important — `contentDescription` gambar menduplikasi teks di
sebelahnya, sehingga TalkBack membacakan judul dua kali.**
Bukti: `HomeScreen.kt:143` `contentDescription = item.title` pada
`AsyncImage`, lalu `HomeScreen.kt:149-152` `Text(item.title)` tepat di
bawahnya; pola sama di `SearchScreen.kt:193` + `SearchScreen.kt:200-204`.
Karena kartu/baris tidak memakai `mergeDescendants`/semantics gabungan,
TalkBack membacakan judul dua kali ("<Judul>, <Judul>, <subtitle>").
Sebaliknya `ArtistScreen.kt:74` sudah benar (`null`). Perbaikan: ubah
`contentDescription` gambar pada kartu/baris menjadi `null` (dekoratif —
judul sudah ada sebagai teks), atau gabungkan kartu menjadi satu node
semantics dengan `mergeDescendants = true` + `onClickLabel`. Pengecualian
yang sudah benar dan jangan diubah: cover besar `AlbumScreen.kt:60` /
`PlaylistScreen.kt:60` / foto artis `ArtistScreen.kt:195` — di sana gambar
berdiri sendiri sebagai elemen informatif, bukan duplikat teks bersebelahan.

**A11Y-04 — Important — Kolom cari tidak punya label; hanya placeholder.**
Bukti: `SearchScreen.kt:52-60` — `OutlinedTextField(value, onValueChange,
placeholder = { Text("Cari lagu, artis, album...") }, singleLine = true)`
— parameter `label =` **tidak ada**. Placeholder bukan label: placeholder
hilang begitu pengguna mengetik, dan TalkBack mengumumkan field tanpa nama
tujuan yang stabil (hanya membaca placeholder sebagai petunjuk, bukan
sebagai label field). Perbaikan: tambahkan
`label = { Text("Cari lagu, artis, album") }` dan pertahankan placeholder
atau hapus placeholder yang duplikatif; tambahkan `keyboardOptions =
KeyboardOptions(imeAction = ImeAction.Search)` + `keyboardActions`
agar tombol Enter keyboard/D-pad memicu pencarian.

**A11Y-05 — Important — Status memuat/gagal tidak diumumkan ke TalkBack.**
Bukti:
- `HomeScreen.kt:54` dan `SearchScreen.kt:82`: `CircularProgressIndicator()`
  telanjang — tanpa teks pendamping, tanpa `contentDescription`, tanpa
  `liveRegion`. Pengguna TalkBack mendapat keheningan saat layar memuat.
- `MoodsScreen.kt:105`: `CircularProgressIndicator()` yang sama saat
  memuat sections.
- Positif yang perlu ditiru: `ArtistScreen.kt:127-129` `LoadingState`
  menampilkan teks `"Memuat artis…"` di bawah spinner, sehingga ada yang
  bisa dibacakan.
- Semua `ErrorState` (`ArtistScreen.kt:137-147`) dan pesan error
  (`PlayerScreen.kt:67-72`, `LyricsScreen.kt:51-53`) adalah `Text` biasa
  tanpa `liveRegion` — perubahan error tidak diumumkan.
Perbaikan: bungkus area status dengan
`Modifier.semantics { liveRegion = LiveRegionMode.Polite }`, atau sertakan
teks "Memuat…" seperti `LoadingState` di semua layar; beri
`contentDescription = "Memuat"` pada spinner bila tanpa teks.

**A11Y-12 — Minor — Baris lirik aktif berubah tanpa pengumuman dan tanpa
auto-scroll.**
Bukti: `LyricsScreen.kt:60-84` — baris aktif ditandai lewat warna + bold +
latar (lihat §1, isyarat non-warna sudah cukup), tetapi `LazyColumn` tidak
pernah `scrollToItem(activeIndex)` dan tidak ada `liveRegion`/`stateDescription`
pada baris aktif. Pengguna TalkBack tidak tahu baris mana yang sedang
dinyanyikan, dan pengguna low-vision harus menggulir manual mengikuti
highlight. Perbaikan: `LaunchedEffect(activeIndex) { listState.scrollToItem(...) }`
dan umumkan perubahan baris aktif secara sopan (jangan tiap baris — cukup
saat pengguna meminta, atau via `stateDescription`).

---

## 3. Navigasi tanpa sentuh (keyboard / D-pad / switch)

### Yang sudah benar (bukti)

- Semua kontrol memakai komponen Compose standar (`Button`, `TextButton`,
  `FilterChip`, `Card(onClick)`, `Modifier.clickable`, `OutlinedTextField`)
  yang **secara default bisa difokuskan** keyboard/D-pad. Tidak ada kontrol
  yang dibuat dari `Box`/`Row` polos tanpa `clickable`.
- Urutan komposisi layar pada umumnya logis (atas → bawah, kiri → kanan):
  Search = kolom cari → chip filter → hasil (`SearchScreen.kt:50-160`);
  Player = sampul → judul → kontrol → sleep timer (`PlayerScreen.kt:67-134`);
  detail = tombol kembali → header → daftar (`AlbumScreen.kt:38-108`).
  Tidak ada `traversalIndex`/`isTraversalGroup` yang mengacaukannya
  (grep = 0).

### Temuan §3

**A11Y-01 — Critical — Rute detail / player / lirik adalah jalan buntu
(placeholder) — pengguna keyboard/D-pad dan TalkBack tidak bisa mencapai
konten yang sudah ditulis.**
Bukti: `NavGraph.kt:93-114` — `composable(Routes.ARTIST/ALBUM/PLAYLIST/
PLAYER/LYRICS)` semuanya `PlaceholderScreen("… — segera hadir.")`
(`NavGraph.kt:117-123`, hanya `Text` + padding). Layar aslinya
(`ArtistScreen`, `AlbumScreen`, `PlaylistScreen`, `PlayerScreen`,
`LyricsScreen`, `MoodsScreen`) tidak dipanggil dari mana pun (grep §0.2).
Dampak a11y: pengguna yang menavigasi dengan D-pad/TalkBack dari Home
mengetuk kartu artis/album/lagu dan mendarat di layar tanpa konten dan
**tanpa tombol kembali** (placeholder tidak punya `onBack`; satu-satunya
jalan keluar adalah tombol Back sistem). Pengguna TalkBack mendengar
"Artis <id> — segera hadir." tanpa konteks apa yang terjadi.
Perbaikan: sambungkan rute ke layar aslinya (tugas agen navigasi), dan
sampai saat itu tampilkan placeholder dengan tombol "Kembali" yang
berlabel jelas + pengumuman state via `liveRegion`.

**A11Y-02 (bagian navigasi) — Critical — Tidak ada penataan fokus eksplisit
sama sekali; beberapa alur berisiko jebakan fokus.**
Bukti: grep `focusRequester`, `focusable`, `onKeyEvent`,
`traversalIndex` = 0. Rincian:
- `LazyRow` horizontal di Home (`HomeScreen.kt:117-123`) dan chip filter
  Search (`SearchScreen.kt:61-75`): D-pad kiri/kanan bergerak di dalam
  baris, tetapi tidak ada penanganan fokus saat mencapai ujung baris dan
  tidak ada indikator fokus kustom — pengguna D-pad bisa "tersangkut"
  menggulir horizontal tanpa tahu cara keluar ke daftar vertikal.
  **DUGAAN** (perlu verifikasi runtime): perilaku ini tergantung
  implementasi fokus Compose; tidak bisa dipastikan dari kode saja.
- Tidak ada `focusRequester` yang memindahkan fokus ke judul layar atau
  ke hasil pertama saat layar berganti / setelah pencarian selesai —
  fokus D-pad/TalkBack tertinggal di posisi lama.
- Tombol kembali `"← Kembali"` (`AlbumScreen.kt:39`, `PlaylistScreen.kt:39`,
  `ArtistScreen.kt:179`, `MoodsScreen.kt:44`) adalah `TextButton` di dalam
  `Column`, bukan TopAppBar dengan `navigationIcon` — urutan fokusnya
  tetap benar (paling atas), tapi tidak ada penanganan tombol Back D-pad
  yang eksplisit di layar mana pun.
Perbaikan: tambahkan `focusRequester` + `LaunchedEffect` untuk fokus awal
(judul layar / kolom cari) saat navigasi; uji alur D-pad penuh
(Home → Search → hasil → kembali) dan alur TalkBack; pertimbangkan
`TopAppBar` standar agar pola kembali konsisten.

---

## 4. Lainnya

### Target sentuh

**A11Y-07 — Important — Beberapa target interaktif di bawah 48dp dan
tanpa pembesaran eksplisit.**
Bukti kode (tidak ada `Modifier.size(48.dp)` /
`minimumInteractiveComponentSize` pada elemen-elemen ini):
- `FilterChip` (`SearchScreen.kt:68-73`): tinggi default Material3
  **32dp** — di bawah pedoman sentuh Android 48×48dp dan WCAG 2.2 AA
  24×24px. Chip filter adalah kontrol yang dipakai berulang di Search.
- `TextButton` / `Button` memakai tinggi default Material3 **~40dp**
  (tanpa modifier ukuran): bottom nav `MainActivity.kt:91-94`
  (`TextButton` + `weight(1f)` — lebar besar, tinggi 40dp),
  tombol sleep timer `PlayerScreen.kt:117-130` (empat `TextButton`
  berderet dengan `spacedBy(4.dp)` — jarak antar-target hanya 4dp,
  di bawah jarak aman ~8dp), tombol `"← Kembali"` di semua layar detail.
- Yang **lolos** (bukti): baris hasil Search (`SearchScreen.kt:186-188`)
  tinggi efektif 56dp thumbnail + 12dp padding = **68dp**; baris detail
  (`ArtistScreen.kt:63-64`) 48dp + 16dp padding = **64dp**; kartu Home
  120dp; kartu mood (`MoodsScreen.kt:155-158`) padding 16dp + teks
  ≈ 52dp; MiniPlayer (`MiniPlayer.kt:40`) ≈ 52dp.
  **DUGAAN:** angka 32dp/40dp adalah default library Material3
  (BOM 2024.12.00); ukuran ter-render harus dikonfirmasi lewat
  Layout Inspector / tes Compose, karena tidak ada modifier eksplisit
  di kode yang membuktikannya.
Perbaikan: tambahkan `Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)`
atau `minimumInteractiveComponentSize()` pada chip dan semua `TextButton`
kecil; naikkan `spacedBy` sleep timer dari 4dp menjadi ≥ 8dp.

### Status hanya lewat warna (selain A11Y-03)

**A11Y-03 — Critical — Tiga status hanya dibedakan lewat warna
(WCAG 1.4.1 "Use of Color").**
Bukti:
1. Sleep timer terpilih: `PlayerScreen.kt:118-124` — hanya
   `color = primary` vs `onSurface`. Rasio keduanya ke latar sama-sama
   lolos kontras (§1), tapi pengguna buta warna tidak bisa membedakan
   "15 mnt aktif" dari "30 mnt tidak aktif".
2. Bottom nav terpilih: `MainActivity.kt:95-101` — hanya
   `color = primary` vs `onSurfaceVariant`, tanpa ikon, tanpa indikator,
   tanpa semantics terpilih (lihat A11Y-02). Pengguna TalkBack juga
   tidak mendengar tab mana yang aktif.
3. Kartu mood terpilih: `MoodsScreen.kt:149-152` — hanya
   `containerColor = primaryContainer` vs default; teks judul sama persis.
Perbaikan: tambahkan isyarat non-warna di ketiganya — ikon cek /
teks "Aktif" / garis bawah / `fontWeight = Bold` pada item terpilih,
plus `stateDescription`/`selected = true` di semantics.
Pengecualian yang sudah benar: baris lirik aktif (`LyricsScreen.kt:66-82`)
memakai warna **+ bold + latar `primaryContainer`** — tiga isyarat,
lolos 1.4.1.

### Animasi & gerak

- **Tidak ada animasi di kode UI**: grep `animate*`, `Animated*`,
  `rememberInfiniteTransition`, `spring`, `tween` di `ui/` = 0 hasil
  (hanya komentar "Tanpa animasi berat" di `MiniPlayer.kt:20`,
  `PlayerScreen.kt:27`, `HomeScreen.kt:39`, `SearchScreen.kt:40`).
  Tidak ada yang perlu opsi "kurangi gerak" hari ini — **PASS**.
- Catatan: bila nanti ditambahkan transisi/animasi (mis. highlight lirik
  bergerak, transisi navigasi), wajib menghormati preferensi sistem
  (`AnimationScale` / `isSystemInDarkTheme` bukan — maksudnya pengaturan
  "Hapus animasi" Android) — belum ada kode yang membaca preferensi itu.

### Tombol hanya-ikon & label

- **Tidak ada tombol hanya-ikon**: grep `Icon(`, `IconButton` = 0 hasil.
  Semua kontrol punya label teks — **PASS** untuk poin ini.
- **A11Y-13 — Minor — Tombol kembali memakai karakter panah literal
  `"← Kembali"`.** Bukti: `AlbumScreen.kt:40`, `PlaylistScreen.kt:40`,
  `ArtistScreen.kt:180`, `MoodsScreen.kt:45`. TalkBack dapat membacakan
  karakter "←" sebagai "panah kiri" (tergantung mesin TTS) sehingga
  terdengar "panah kiri Kembali" — berisik tapi masih bisa dipahami.
  Perbaikan: pakai `Icon(Icons.AutoMirrored.Filled.ArrowBack,
  contentDescription = "Kembali")` + teks "Kembali", atau hapus karakter
  "←" dan biarkan teks saja.

### Lain-lain

**A11Y-11 — Minor — Tidak ada heading semantics.**
Bukti: judul section hanya `Text(style = titleMedium)` —
`HomeScreen.kt:112-115`, `SearchScreen.kt:145`, `ArtistScreen.kt:115-119`
(`SectionTitle`), `MoodsScreen.kt:66-69`, `LyricsScreen.kt:43`.
Pengguna TalkBack tidak bisa memakai navigasi heading untuk melompat
antar-section (mis. dari "Hasil teratas" ke daftar hasil).
Perbaikan: `Modifier.semantics { heading() }` pada semua judul section
dan judul layar.

**A11Y-14 — Minor — Semua string UI hardcode di Kotlin; `strings.xml`
hanya berisi `app_name`.**
Bukti: `strings.xml` 1 string (`app_name`); semua label, placeholder,
pesan error, dan `contentDescription` adalah literal di `.kt`
(mis. `SearchScreen.kt:56`, `PlayerScreen.kt:78`,
`HomeScreen.kt:143`). Ini bukan cacat TalkBack langsung (TalkBack
membaca literal dengan benar), tapi menghambat lokalisasi (pengguna
berbahasa lain) dan membuat label a11y tidak konsisten/terpusat.
Perbaikan: pindahkan semua string pengguna-ke-`strings.xml`
(termasuk `contentDescription`).

**A11Y-15 — Minor — Tidak ada tes aksesibilitas apa pun.**
Bukti: `app/src/test` berisi tes ViewModel/repository/parser saja;
grep `accessibility|semantics|onNodeWith|createAndroidComposeRule`
di `app/src` = 0 hasil. Semua temuan di dokumen ini belum terverifikasi
runtime. Perbaikan: tambahkan tes Compose — `onNodeWithContentDescription`,
`assertIsDisplayed`, `assertHasClickAction`, pemeriksaan
`minimumInteractiveComponentSize`, dan jalankan Accessibility Scanner /
TalkBack manual pada alur Home → Search → Player.

---

## 5. Daftar temuan (ringkas)

| ID | Severity | Temuan | Bukti |
|---|---|---|---|
| A11Y-01 | Critical | Rute detail/player/lirik hanya placeholder tanpa tombol kembali | `NavGraph.kt:93-123` |
| A11Y-02 | Critical | Nol API semantics/fokus: tanpa `onClickLabel`, `Role`, `stateDescription`, `heading()`, `liveRegion` | grep §0.3; `HomeScreen.kt:137-139`, `SearchScreen.kt:186`, `ArtistScreen.kt:63`, `MoodsScreen.kt:143-153`, `MiniPlayer.kt:56-58` |
| A11Y-03 | Critical | Status hanya lewat warna: sleep timer, bottom nav, kartu mood | `PlayerScreen.kt:118-124`, `MainActivity.kt:95-101`, `MoodsScreen.kt:149-152` |
| A11Y-04 | Important | Kolom cari tanpa `label=`; hanya placeholder | `SearchScreen.kt:52-60` |
| A11Y-05 | Important | Loading/error tidak diumumkan (spinner telanjang, tanpa `liveRegion`) | `HomeScreen.kt:54`, `SearchScreen.kt:82`, `MoodsScreen.kt:105` |
| A11Y-06 | Important | MiniPlayer: `clickable` bersarang (Surface + TextButton), tanpa label aksi/state | `MiniPlayer.kt:33-58` |
| A11Y-07 | Important | Target < 48dp: FilterChip 32dp, TextButton ~40dp, jarak sleep timer 4dp | `SearchScreen.kt:68-73`, `PlayerScreen.kt:113-130`, `MainActivity.kt:91-94` |
| A11Y-08 | Important | Tidak ada dark theme; selalu terang | `themes.xml`, `MainActivity.kt:31` |
| A11Y-09 | Important | `maxLines = 1` + Ellipsis di semua judul: terpotong saat font diperbesar | `HomeScreen.kt:149-163`, `SearchScreen.kt:200-215`, `ArtistScreen.kt:84-106`, `MiniPlayer.kt:43-54` |
| A11Y-10 | Important | `contentDescription` gambar menduplikasi judul teks | `HomeScreen.kt:143`, `SearchScreen.kt:193` |
| A11Y-11 | Minor | Judul section tanpa `heading()` | `HomeScreen.kt:112-115`, `SearchScreen.kt:145`, `ArtistScreen.kt:115-119` |
| A11Y-12 | Minor | Baris lirik aktif tanpa pengumuman/auto-scroll | `LyricsScreen.kt:60-84` |
| A11Y-13 | Minor | Tombol kembali memakai karakter `"←"` literal | `AlbumScreen.kt:40`, `PlaylistScreen.kt:40`, `ArtistScreen.kt:180`, `MoodsScreen.kt:45` |
| A11Y-14 | Minor | Semua string UI hardcode; `strings.xml` hanya `app_name` | `strings.xml`, `SearchScreen.kt:56`, `PlayerScreen.kt:78` |
| A11Y-15 | Minor | Tidak ada tes aksesibilitas | `app/src/test`, grep §1 |

### Yang sudah benar (tidak perlu diperbaiki)

- Kontras pasangan token Material3 (skema default terang) semuanya lolos
  WCAG AA 4.5:1 — rasio 6.12:1–16.23:1 (dihitung dari palet default, §1).
- Teks memakai `MaterialTheme.typography` (sp) — mengikuti skala font sistem;
  0 ukuran hardcode.
- Tidak ada tombol hanya-ikon (0 `Icon`/`IconButton`); semua kontrol berlabel teks.
- Tidak ada animasi berat; tidak ada yang butuh opsi kurangi gerak hari ini.
- `contentDescription = null` sudah benar untuk thumbnail dekoratif
  (`ArtistScreen.kt:74`); baris lirik aktif memakai 3 isyarat (warna + bold + latar).

---

## 6. Tiga temuan terpenting (untuk koordinator)

1. **A11Y-01 (Critical) — Jalan buntu navigasi.** Rute artis/album/playlist/
   player/lirik di `NavGraph.kt:93-114` masih `PlaceholderScreen` tanpa
   tombol kembali; layar aslinya tidak dipanggil dari mana pun. Semua
   perbaikan a11y di layar detail/player tidak ada artinya bagi pengguna
   sampai rute disambungkan.
2. **A11Y-02 (Critical) — Nol semantics di seluruh UI.** Tidak ada
   `onClickLabel`, `Role`, `stateDescription`, `heading()`, atau
   `liveRegion` di mana pun (grep = 0). TalkBack hanya mendengar teks
   mentah + aksi generik; status (terpilih/memutar/memuat) tidak pernah
   diumumkan. Ini satu perbaikan sistematis (semantics pada semua
   `.clickable`/tombol/status) yang menaikkan seluruh aplikasi.
3. **A11Y-03 (Critical) — Status hanya lewat warna.** Sleep timer
   (`PlayerScreen.kt:118-124`), tab bottom nav (`MainActivity.kt:95-101`),
   dan kartu mood (`MoodsScreen.kt:149-152`) membedakan "aktif" semata
   lewat warna — gagal WCAG 1.4.1 dan tidak terbaca TalkBack. Tambahkan
   isyarat non-warna (ikon cek / teks "Aktif" / bold) + semantics
   `selected/stateDescription`.

---

## 7. Catatan metode & batasan

- Review statis atas kode di branch `plan/rebuild-2026-12-20` per
  2026-12-20. Tidak ada build, APK, atau pengujian TalkBack/D-pad runtime —
  temuan yang bergantung pada perilaku runtime diberi label **DUGAAN**
  (rasio kontras dari palet default Material3; tinggi default
  FilterChip 32dp / TextButton ~40dp; perilaku fokus `LazyRow`).
- Bottom nav saat ini adalah `Row` + `TextButton` kustom
  (`MainActivity.kt:49-103`), bukan `NavigationBar`/`NavigationBarItem`
  Material3 — karena itu ia tidak mendapat semantics tab/selected
  bawaan komponen standar. Migrasi ke `NavigationBar` akan memperbaiki
  sebagian A11Y-02 + A11Y-03 + A11Y-07 sekaligus.
- File ini satu-satunya yang ditulis reviewer; tidak ada commit, tidak ada
  perubahan kode, `LEDGER.md` dan `docs/TEAM.md` tidak disentuh.
