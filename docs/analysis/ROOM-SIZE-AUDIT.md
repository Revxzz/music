# Audit Ukuran APK — Room (worker B5, gelombang 50 agent)

- Tanggal: 2026-12-22, ~12:40 WIB
- APK yang diukur: `~/workspace/musictoday-apk/v3/` — `app-arm64-v8a-debug.apk`
  (SHA-256 `c99e4e1eb6b9ef391e5b6c4e3cd4f8c4aec0999067040827f7a06654bc320c3a`)
  dan `app-armeabi-v7a-debug.apk` (SHA-256 `09cb3d2da1bbe992bfcd79b7ee1c081ce0e19c6f6835c626d118a1962742467c`).
  **Kedua ABI punya dex IDENTIK** (classes.dex + classes2.dex sama persis,
  jumlah class dan method ref sama); yang berbeda hanya `.so` native.
- APK v3 adalah build **pra-R8** (dex belum di-minify: 12.426 class) — angka di
  sini adalah batas atas pra-R8. Build R8 (CI run #15, head `7e06948`)
  akan jauh lebih kecil; efek R8 pada Room hanya bisa dibuktikan dari
  `usage.txt`/`mapping.txt` build itu (lihat §5).
- Metode ukur: parser dex Python tulisan sendiri (`/tmp/apkv3/dexcount.py`,
  `codebytes.py`, `roomsub.py` — baca header dex, `string_ids`/`type_ids`/
  `method_ids`/`class_defs`, lalu `class_data` → `code_item.insns_size × 2`
  per class). Angka "code" = bytecode instruksi saja, BUKAN ukuran dex
  penuh (dex juga memuat string, debug info, annotation). Estimasi porsi
  terkompresi = pangsa code × ukuran dex terkompresi (ZIP Deflate).

## 1. Angka utama (APK v3, arm64)

| Ukuran | Nilai |
|---|---|
| File APK | 11.085.727 B (~10,6 MB) |
| dex terkompresi (ZIP) | **6.562.603 B** (classes.dex 5.300.677 + classes2.dex 1.261.926) |
| dex tak terkompresi | 15.255.144 B |
| Total class dex | 12.426 (10.432 + 1.994) |
| Total method refs dex | 79.888 (65.533 + 14.355) |
| Total code (insns) dex | 4.009.140 B |

**KOREKSI BASELINE:** brief paket ini menyebut "dex 13.255.134 B
terkompresi". Angka itu **tidak cocok** dengan APK v3 yang terukur:
terkompresi 6.562.603 B, tak terkompresi 15.255.144 B. 13.255.134 B tidak
cocok dengan keduanya (kemungkinan angka dari APK lain / penjumlahan dua
ABI / salah salin). Semua angka Room di bawah memakai ukuran terukur,
bukan baseline itu.

### Kontribusi Room (room-runtime + room-ktx + sqlite + sqlite-framework + arch-core)

| Artefak | Class | Method refs | Code (insns) | Pangsa code dex |
|---|---|---|---|---|
| `androidx.room` | 110 | 603 | 33.326 B | 0,83% |
| `androidx.sqlite` (api + framework) | 38 | 188 | 6.010 B | 0,15% |
| `androidx.arch.core` (dipakai Room) | 16 | 77 | 2.206 B | 0,06% |
| **TOTAL Room** | **164** | **868** | **41.542 B** | **1,04%** |
| Estimasi porsi dex terkompresi | — | — | — | **~68 KB** (≈1,04% × 6.562.603 B) |

Konteks: Compose 31,8% code, Media3 27,9%, coroutines 5,5%,
`com.musictoday` sendiri 5,1%. **Room ≈ 1% dex — bukan tuas untuk
target ≤5 MB.** Bahkan menghapus SELURUH Room (tidak mungkin — Library
memakainya) hanya menghemat ~68 KB terkompresi dari APK ~10,6 MB.

### Per-artefak (pecahan `androidx.room` 110 class)

- `androidx.room` inti (RoomDatabase, RoomOpenHelper, util, generated
  support): mayoritas 33.326 B code.
- `androidx.sqlite:sqlite` (API `SupportSQLite*`): 17 class.
- `androidx.sqlite:sqlite-framework` (`FrameworkSQLite*`): 19 class.
- `androidx.sqlite:sqlite-ktx` TIDAK ADA di dex (tidak dideklarasi,
  tidak transitif terpakai) — sudah benar.
- `androidx.arch.core` (TaskExecutor, SafeIterableMap — dipakai
  InvalidationTracker): 16 class, 2.206 B code.

## 2. Skema database (7 tabel) — hasil periksa kode

`MusicDatabase.kt`: `@Database` v2, `exportSchema = false`,
`fallbackToDestructiveMigration()`, 7 entitas, 7 DAO, tanpa
`autoMigrations`, tanpa `createFromAsset/File`, tanpa `addMigrations`,
tanpa `addCallback`, tanpa `enableMultiInstanceInvalidation`, tanpa
`setAutoCloseTimeout`.

| Tabel | Entitas | PK |
|---|---|---|
| `songs` | SongEntity | `id: String` |
| `favorites` | FavoriteEntity | `songId: String` |
| `history` | HistoryEntity | `songId: String` |
| `playlists` | PlaylistEntity | `id: Long` AUTOINCREMENT |
| `playlist_songs` | PlaylistSongEntity | komposit (`playlistId`, `songId`) |
| `queue` | QueueEntity | `id: Long` AUTOINCREMENT |
| `downloads` | DownloadEntity | `songId: String` |

- **FTS: TIDAK ADA.** Nol class `androidx.room.fts` / `Fts3` / `Fts4` di
  dex; nol anotasi `@Fts3/@Fts4` di sumber. Tidak ada yang bisa di-trim.
- **Auto-migration: TIDAK DIPAKAI.** Hanya 3 class migrasi di dex
  (`Migration`, `AutoMigrationSpec` — interface kosong/ringan — dan
  `RoomDatabase$MigrationContainer`, total 642 B code). `Migration`
  dirujuk langsung oleh `RoomDatabase` sendiri, jadi tidak bisa dihapus
  lewat aturan R8 tanpa merusak Room. Bukan kemenangan.
- **Tidak ada `@Index` / `@ForeignKey`** di entitas mana pun (grep
  bersih). Tidak ada biaya indeks di sini.
- Semua DAO `suspend`, return `List<T>` / nilai tunggal / `Unit`.
  **Nol DAO return `Flow` atau `LiveData`** (grep `Flow|LiveData` di
  `data/local/` tidak menemukan satu pun kecocokan).
- `room-ktx` **WAJIB dipertahankan**: `LibraryRepository.kt` memakai
  `db.withTransaction { … }` 6×, dan semua DAO `suspend` memakai
  `CoroutinesRoom.execute` dari room-ktx. Menghapus room-ktx = kode
  tidak kompil.

## 3. Runtime Room yang tak terpakai (di dex v3 pra-R8)

| Subset (tak ada pemakaian di kode aplikasi) | Class | Code | Keterangan |
|---|---|---|---|
| AutoClosing (`AutoClosingRoomOpenHelper*`, `AutoCloser*`) | 20 | 3.848 B | Hanya dipakai bila `setAutoCloseTimeout` / `enableAutoClose` — tidak dipakai |
| MultiInstanceInvalidation (client + service + AIDL Stub) | 16 | 2.600 B | Hanya bila `enableMultiInstanceInvalidation` — tidak dipakai |
| `CoroutinesRoom.createFlow*` (+ `CoroutinesRoomKt`) | 5 | 1.294 B | Hanya bila DAO return `Flow` — tidak ada |
| Prepackaged DB (`SQLiteCopyOpenHelper*`, `PrepackagedDatabaseCallback`) | 3 | 1.174 B | Hanya bila `createFromAsset/File` — tidak dipakai |
| `RoomTrackingLiveData*` | 4 | 650 B | Hanya bila DAO return `LiveData` — tidak ada |
| **Subtotal yang secara teori bisa hilang** | **48** | **9.566 B** | ≈ 0,24% code dex; terkompresi ≈ **~4 KB** |
| `InvalidationTracker*` (+ `InvalidationLiveDataContainer`) | 10 | 5.252 B | **TIDAK bisa di-trim**: `RoomDatabase` membuat `InvalidationTracker` di konstruktornya sendiri (hard reference). Hanya internal R8 yang bisa mengecilkannya |

**Kesimpulan trim:** total kemenangan teoritis dari semua subset di atas
≈ **9,6 KB code / ~4 KB terkompresi di APK** — tiga orde di bawah yang
dibutuhkan untuk target ≤5 MB. Dan sebagian besar sudah ditangani
otomatis oleh R8 (lihat §4): tidak ada aksi manual yang memberi hasil
terukur.

## 4. Kemenangan AMAN yang diimplementasikan

**Tidak ada perubahan kode / dependensi / aturan R8 yang dikomit.**
Alasannya terukur, bukan malas:

1. **R8 sudah aktif di debug** (`app/build.gradle.kts`: `isMinifyEnabled
   = true`, `isShrinkResources = true`) dan akan membuang class yang
   tak terjangkau secara otomatis — termasuk 48 class subset §3 yang
   memang tidak dirujuk (kecuali yang di-keep eksplisit). Menambah aturan
   `-keep` / `-assumenosideeffects` manual untuk Room berisiko merusak
   runtime (Room memakai refleksi atas nama class `_Impl`, nama field
   entitas, dan nama kolom) demi penghematan ~4 KB.
2. **Tidak ada dependensi Room yang bisa dihapus:**
   - `room-runtime` — wajib (RoomDatabase, DAO generated).
   - `room-ktx` — wajib (`withTransaction` 6× + DAO `suspend`).
   - `room-compiler` (KSP) — compile-only, tidak masuk APK.
   - `androidx.sqlite` + `sqlite-framework` — **transitif** dari
     room-runtime 2.6.1 (bukan deklarasi langsung di `build.gradle.kts`;
     diverifikasi: room-runtime 2.6.1 bergantung pada `androidx.sqlite:
     sqlite:2.4.0` dan `sqlite-framework:2.4.0`), tidak bisa di-exclude
     tanpa memutus Room. `sqlite-ktx` sudah tidak ada.
   - `room-rxjava2/3`, `room-guava`, `room-paging`, `room-testing`
     — sudah **tidak** dideklarasi. `room-testing` sudah dihapus di audit
     sebelumnya (0 pemakaian). Tidak ada yang tersisa untuk dihapus.
3. **Tidak ada file bersama yang diubah.** `proguard-rules.pro` sudah
   benar untuk Room (§5.2): keep sempit hanya untuk class aplikasi
   (`MusicDatabase`, `*Entity`, `*Dao`, `**_Impl`), tanpa keep
   package-level untuk `androidx.room.**` — jadi R8 bebas membuang
   runtime Room yang tak terpakai. Tidak ada aturan yang perlu ditambah.

Satu-satunya artefak kerja ini adalah dokumen audit ini
(`docs/analysis/ROOM-SIZE-AUDIT.md`, file baru milik worker B5).

## 5. Usulan untuk koordinator (JANGAN dikomit oleh B5 — butuh keputusan / verifikasi CI)

### U1 — Verifikasi `usage.txt` build R8 (CI run #15) — WAJIB, tanpa perubahan kode
Setelah CI run #15 selesai, periksa `app/build/outputs/mapping/debug/
usage.txt`: 48 class subset §3 (khususnya `AutoClosingRoomOpenHelper`,
`MultiInstanceInvalidationClient/Service`, `CoroutinesRoom$Companion$
createFlow*`, `SQLiteCopyOpenHelper`, `RoomTrackingLiveData`) **HARUS**
terdaftar sebagai removed. Bila ada yang bertahan, cari tahu referensi
yang menahannya (kemungkinan: `RoomDatabase$Builder` / consumer rules
Room) sebelum menambah aturan apa pun. Bila semuanya hilang, topik Room
dinyatakan selesai — tidak ada tindak lanjut ukuran.

### U2 — JANGAN tambah aturan R8 untuk Room (usulan negatif, dengan diff yang DITOLAK)
Aturan berikut sengaja **tidak** diusulkan karena berbahaya dan tidak
memberi hasil terukur — dicatat di sini supaya worker lain tidak
mengulanginya:

```proguard
# DITOLAK — JANGAN TAMBAH ke app/proguard-rules.pro:
# -assumenosideeffects class androidx.room.AutoClosingRoomOpenHelper { *; }
# -keep / penghapusan paksa runtime Room lewat -whyareyoukeeping adalah
# pekerjaan R8; pemaksaan manual berisiko merusak invalidation/caching
# Room yang dipakai diam-diam oleh RoomDatabase. Hemat teoritis ~4 KB.
```

### U3 — Koreksi baseline dex di dokumen tim
Angka "dex 13.255.134 B terkompresi" di brief paket ini salah untuk APK
v3 (terukur 6.562.603 B terkompresi / 15.255.144 B tak terkompresi).
Koordinator diminta menelusuri sumber angka itu (APK lain? penjumlahan
dua ABI?) dan memperbaiki dokumen baseline (mis. `docs/analysis/
PERF-APK-COMPONENTS.md`, `DEX-AUDIT-GILA.md`) supaya worker lain tidak
menghitung dari angka yang salah.

### U4 — Catatan di luar lingkup Room (ditemukan saat mengukur, bukan tugas B5)
- `kotlinx.serialization` ada di dex v3: **256 class, 1.650 method refs,
  53.640 B code** — padahal `build.gradle.kts` tidak mendeklarasikannya
  dan `proguard-rules.pro` §5.9 mengklaim dependensinya "TIDAK ADA".
  Kemungkinan transitif dari `navigation-compose` (type-safe routes)
  — 6 class `androidx.navigation.serialization` terlihat. Bila benar
  tak terpakai, ini lebih besar dari seluruh Room. Diserahkan ke worker
  paket serialization/navigation, bukan B5.
- `androidx.startup` tersisa **1 class** (`R$string`) di dex padahal
  manifest sudah me-remove `InitializationProvider` — sisa resource,
  dapat diabaikan.

## 6. Yang masih butuh CI / masih terbuka

- **Butuh CI run #15** (head `7e06948`, sedang jalan — tidak disentuh):
  kompilasi Kotlin + hasil R8 (`usage.txt`/`mapping.txt`) hanya bisa
  dibuktikan di sana; Gradle rusak di VM ini. Secara khusus: (a) apakah
  48 class §3 terbuang oleh R8; (b) ukuran dex + APK pasca-R8 per ABI.
- **Terbuka:** sumber angka baseline dex 13.255.134 B (U3).
- **Terbuka (di luar B5):** kontribusi `kotlinx.serialization` 256 class
  (U4) — kandidat trim yang jauh lebih besar dari Room.
- **Tidak ada perubahan perilaku produksi** dalam paket ini (nol baris
  kode diubah), jadi tidak ada justifikasi perilaku yang perlu ditulis.
- Rust tidak disentuh: `cargo test` tidak dijalankan (tidak ada
  perubahan Rust; tetap 136/0/20 sesuai status terakhir).
