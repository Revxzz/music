# CROSSCHECK-REPORT — Verifikasi Independen Klaim Tim 50 Agent (Gelombang 1–4)

- **Repo:** `~/workspace/musictoday-rebuild`
- **Branch:** `plan/rebuild-2026-12-20`
- **HEAD saat pemeriksaan:** `4126baf9fb7f23c99998e66b62c3fdad606eef43`
- **Tanggal pemeriksaan:** 2026-12-21 02:00–02:15 WIB
- **Pemeriksa:** worker Q5 (Cross-checker)
- **Metode:** baca-saja + `grep` langsung ke kode. Tidak ada file kode yang diubah. **Gradle/gradlew tidak dijalankan dalam bentuk apa pun** (blokir total, sesuai tugas). Tidak ada diagnosis Gradle, tidak ada permintaan approval.
- **Batasan metode:** semua putusan "akan gagal kompilasi" di bawah ini adalah putusan berbasis teks + aturan bahasa/API resmi, **bukan** hasil kompilasi — karena kompilasi tidak dapat dijalankan (Gradle diblokir). Yang dapat dipastikan dari grep adalah: (a) konstruksi/pemanggilan yang tertulis di kode, (b) definisi yang dirujuk, (c) ketiadaan/keberadaan sesuatu di repo. Di mana kepastian penuh butuh compiler, laporan ini menuliskannya secara eksplisit.

## Ringkasan putusan

| # | Klaim yang diperiksa | Putusan | Dampak bila benar |
|---|---|---|---|
| 1 | `onPlay`/`onPause`/`onStop` **bukan** bagian dari `MediaSession.Callback` media3 1.5.0 | ✅ **TERKONFIRMASI** | `PlaybackService.kt` tidak kompil (4 override atas method yang tidak ada) |
| 2 | `PlayerViewModel.kt:68` pemanggilan extension fully-qualified | ✅ **TERKONFIRMASI** (secara tekstual; keabsahan kompilasi bentuk ini **belum dapat dipastikan** tanpa compiler) | Perlu pembuktian kompilasi saat gate Gradle terbuka |
| 3 | `SongStream` tanpa `fetchedAtUnix` di `PlayerViewModelTest` | ✅ **TERKONFIRMASI** | `PlayerViewModelTest.kt` tidak kompil (argumen wajib hilang; +3 type mismatch `UInt`→`ULong`, lihat §3) |
| 4 | `LibraryTest` tanpa `@RunWith` Robolectric | ✅ **TERKONFIRMASI** | `LibraryTest` tidak dapat jalan sebagai unit test JVM biasa |
| 5 | `DownloadWorkerTest` memakai SAM `DownloadUrlProvider`, padahal interface itu **bukan** `fun interface` | ✅ **TERKONFIRMASI** — dan klaim tim yang berlawanan (**SALAH**, lihat §5) | `DownloadWorkerTest.kt` tidak kompil |
| 6 | `MoodsScreen` tanpa rute di `NavGraph` | ✅ **TERKONFIRMASI** | Layar mood tidak terjangkau dari mana pun (kode mati) |
| 7 | `DownloadWorker.enqueue` tanpa pemanggil | ✅ **TERKONFIRMASI** | Fitur unduh tidak pernah terpicu (kode mati) |
| 8 | Compose Compiler 1.5.15 vs Kotlin 2.1.0 | ⚠️ **KLAIM TIM BERTENTANGAN — satu pihak SALAH** (lihat §8) | Ketidakcocokan versi di build file; pasangan ini tidak didukung tabel resmi |
| 9 | Hitungan 353 `@Test` | ✅ **TERKONFIRMASI persis** | — (hitungan anotasi, bukan tes yang lolos) |
| 10 | Ukuran `.so` arm64/armv7 | ✅ **TERKONFIRMASI persis** | `.so` arm64 mentah (5.760.176 B) saja sudah > target APK ≤5 MB |

**Tidak ada satu pun dari 10 klaim yang diperiksa yang terbukti salah arah secara keseluruhan** — 9 terkonfirmasi, dan 1 (no. 8) terkonfirmasi sebagai pasangan versi yang memang tidak cocok, tetapi laporan tim sendiri terbelah: satu dokumen mengklaimnya "kompatibel (bukan error)" — klaim itu **SALAH** — sementara dokumen lain (B1) sudah menandainya dengan benar sebagai kemungkinan error.

**Temuan tambahan dari cross-check ini (di luar 10 butir tugas):**
- **(A)** Klaim di `docs/analysis/AUDIT-KOTLIN-DOWNLOAD.md` §a.5 bahwa SAM conversion `DownloadUrlProvider { FAKE_URL }` itu "sah" adalah **SALAH** (aturan Kotlin: SAM hanya untuk interface Java atau `fun interface`). Komentar yang sama salahnya juga tertulis di dalam kode (`DownloadWorker.kt:49-50`). Ini adalah satu **kesalahan faktual tim** yang perlu dikoreksi.
- **(B)** `PlayerViewModelTest.kt:150-166` mengandung **3 type mismatch tambahan** di konstruktor yang sama: literal `313u`/`21540u`/`152514u` bertipe `UInt`, sementara field-nya `ULong?`/`ULong`/`ULong?` (sudah ditemukan `REVIEW-TEST-BRIDGE.md:72-78`; saya verifikasi ulang tipe field-nya — benar).
- **(C)** Klaim "kompatibel" pada no. 8 di `docs/analysis/AUDIT-KOTLIN-HOME-SEARCH.md:124` bertentangan dengan temuan B1 di `docs/analysis/AUDIT-KOTLIN-LIBRARY.md:253-275` dan dengan tabel resmi. Ini **kontradiksi internal antar-laporan tim**.

**Implikasi gabungan (penting untuk koordinator):** dari 353 `@Test` yang terhitung, setidaknya **2 file tes tidak kompil** (`PlayerViewModelTest.kt` — klaim 3+B; `DownloadWorkerTest.kt` — klaim 5), **1 file tes tidak dapat jalan tanpa runner** (`LibraryTest.kt` — klaim 4), dan **1 file main tidak kompil** (`PlaybackService.kt` — klaim 1). Ditambah ketidakcocokan Compose Compiler/Kotlin (klaim 8) yang berpotensi menggagalkan kompilasi **semua** file `@Composable`. Artinya: angka "353 @Test" **bukan** "353 tes siap jalan" — dan "0 dieksekusi" tetap berstatus demikian sampai gate Gradle terbuka. Semua putusan kompilasi di atas tetap menunggu pembuktian build.

---

## 1. SessionCallback Media3 — `onPlay`/`onPause`/`onStop` bukan anggota `MediaSession.Callback`

### Putusan: ✅ TERKONFIRMASI

### Bukti grep (kode)

Versi Media3 yang dipakai (pin di build file):

```text
app/build.gradle.kts:62:    val media3 = "1.5.0"
app/build.gradle.kts:81:    implementation("androidx.media3:media3-exoplayer:$media3")
app/build.gradle.kts:82:    implementation("androidx.media3:media3-session:$media3")
app/build.gradle.kts:83:    implementation("androidx.media3:media3-common:$media3")
```

Import di file yang diperiksa — yang di-import adalah kelas **Media3**, bukan framework:

```text
app/src/main/java/com/musictoday/player/PlaybackService.kt:9:import androidx.media3.session.MediaSession
```

Pemakaian — `SessionCallback` meng-override 4 method dengan kata kunci `override` dan return `Int`:

```text
PlaybackService.kt:215:    private class SessionCallback(
PlaybackService.kt:219:    ) : MediaSession.Callback {
PlaybackService.kt:220:        override fun onPlay(session: MediaSession, controller: MediaSession.ControllerInfo): Int {
PlaybackService.kt:225:        override fun onPlayFromMediaId(
PlaybackService.kt:250:        override fun onPause(session: MediaSession, controller: MediaSession.ControllerInfo): Int {
PlaybackService.kt:255:        override fun onStop(session: MediaSession, controller: MediaSession.ControllerInfo): Int {
```

### Bukti eksternal (referensi resmi)

Referensi API resmi `androidx.media3.session.MediaSession.Callback` (developer.android.com/reference/androidx/media3/session/MediaSession.Callback, diakses 2026-12-21) mencantumkan daftar method lengkap interface ini: `onAddMediaItems`, `onConnect`, `onConnectAsync`, `onCustomCommand`, `onDisconnected`, `onMediaButtonEvent`, `onPlaybackResumption`, `onPlayerCommandRequest`, `onPlayerInteractionFinished`, `onPostConnect`, `onSetMediaItems`, `onSetRating`. **Tidak ada** `onPlay`, `onPause`, `onStop`, atau `onPlayFromMediaId`. Pencarian `onPause` di halaman itu menghasilkan **0 hasil**; pencarian `onPlay` hanya mengenai `onPlaybackResumption`, `onPlayerCommandRequest`, dan `onPlayerInteractionFinished`.

### Penjelasan kesalahan (mengapa kode ini salah)

- Di Media3, perintah play/pause/stop **bukan** callback — melainkan `Player.Commands` yang dieksekusi langsung oleh `Player` di bawah session; interface `Callback` hanya menangani koneksi, resolusi media item, custom command, dan sejenisnya (jalur yang tersedia: `onPlayerCommandRequest`, yang pun sudah deprecated).
- `onPlay()`/`onPause()`/`onStop()` tanpa parameter milik **framework** `android.media.session.MediaSession.Callback` (dan `MediaSessionCompat.Callback`) — kelas yang **berbeda**, dengan tanda tangan yang juga berbeda (tanpa parameter, return `Unit`). File ini tidak meng-import kelas itu.
- Konsekuensi: keempat `override` di `PlaybackService.kt:220,225,250,255` meng-override sesuatu yang tidak ada ("overrides nothing") → file ini **tidak kompil** menurut aturan Kotlin. Akibat fungsionalnya bila diperbaiki dengan menghapus override begitu saja: perintah play/pause/stop dari notifikasi/media tidak lagi ditangani khusus (perilaku default Media3 atas `Player` yang berlaku; logika `HandlerThread` + `RESULT_ERROR` di `onPlayFromMediaId` ikut hilang dan harus dipindah ke jalur yang sah).
- Catatan kejujuran metode: halaman referensi yang dicek adalah versi terbaru Media3, bukan salinan yang dipin ke 1.5.0. Namun interface `Callback` Media3 tidak pernah memiliki `onPlay`/`onPause`/`onStop`/`onPlayFromMediaId` — dan temuan yang sama sudah dicatat tim sendiri di `docs/analysis/AUDIT-KOTLIN-PLAYER.md:52-104` (A1), yang saya verifikasi ulang secara independen lewat referensi resmi di atas.

---

## 2. `PlayerViewModel.kt:68` — pemanggilan extension fully-qualified

### Putusan: ✅ TERKONFIRMASI (secara tekstual)

### Bukti grep

```text
app/src/main/java/com/musictoday/ui/player/PlayerViewModel.kt:68:    coverUrl = com.musictoday.data.smallThumbnail()?.url,
```

Konteks — baris 68 berada di dalam extension function dengan receiver `MusicItem`, jadi receiver-nya implisit (`this`):

```text
PlayerViewModel.kt:70: fun MusicItem.toQueueTrack(): QueueTrack = QueueTrack(
PlayerViewModel.kt:71:     id = id,
...
PlayerViewModel.kt:76: )
```

Definisi extension yang dirujuk (package `com.musictoday.data`, sesuai qualifier):

```text
app/src/main/java/com/musictoday/data/MusicRepository.kt:178: fun MusicItem.smallThumbnail(): Thumbnail? =
```

Daftar import `PlayerViewModel.kt` (baris 1–22) **tidak** mengandung import `smallThumbnail` — pemanggilan memang dilakukan dengan nama fully-qualified, bukan lewat import.

### Catatan / batas kepastian

Bentuk `com.musictoday.data.smallThumbnail()?.url` — nama extension ditulis fully-qualified **tanpa receiver eksplisit** — adalah bentuk yang tidak lazim (situs lain di repo memakai `item.smallThumbnail()?.url`). Apakah compiler Kotlin menerima bentuk ini dengan receiver implisit `this: MusicItem` **tidak dapat dipastikan tanpa kompilasi**, dan kompilasi tidak dapat dijalankan (Gradle diblokir). Audit tim (`docs/analysis/AUDIT-KOTLIN-PLAYER-UI.md:56-64`) sudah mencatat keraguan yang sama dan merekomendasikan bentuk `smallThumbnail()?.url`. Cross-check ini **menyetujui kehati-hatian audit tersebut**: klaim faktual "ada pemanggilan fully-qualified di baris 68" terkonfirmasi; klaim "pasti kompil / pasti tidak kompil" **tidak** dapat diputuskan dari grep saja. Perbaikan yang disarankan audit (hapus qualifier, andalkan receiver implisit) bersifat aman dan tidak mengubah perilaku.

---

## 3. `SongStream` tanpa `fetchedAtUnix` di `PlayerViewModelTest`

### Putusan: ✅ TERKONFIRMASI

### Bukti grep

Definisi `SongStream` — data class UniFFI hasil generate, **tanpa nilai default pada satu pun field**, termasuk `fetchedAtUnix` (field terakhir, wajib diisi):

```text
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2839: data class SongStream (
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2840:     var `id`: kotlin.String,
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2841:     var `title`: kotlin.String,
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2842:     var `author`: kotlin.String,
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2843:     var `duration`: kotlin.String?,
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2844:     var `durationSeconds`: kotlin.ULong?,
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2845:     var `expiresInSeconds`: kotlin.ULong,
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2846:     var `expiresAt`: kotlin.String?,
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2852:     var `best`: AudioFormat,
app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt:2857:     var `fetchedAtUnix`: kotlin.ULong
```

Konstruksi di tes — `fetchedAtUnix` **tidak** diisi (helper dipakai oleh tes-tes PlayerViewModel):

```text
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:150:     private fun songStream(id: String, title: String, author: String) = SongStream(
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:151:         id = id,
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:152:         title = title,
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:153:         author = author,
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:154:         duration = "5:13",
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:155:         durationSeconds = 313u,
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:156:         expiresInSeconds = 21540u,
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:157:         expiresAt = null,
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:158:         best = AudioFormat(
...
app/src/test/java/com/musictoday/ui/player/PlayerViewModelTest.kt:166:     )
```

Pembanding — satu-satunya konstruksi `SongStream` lain di tes **mengisi** `fetchedAtUnix`:

```text
app/src/test/java/com/musictoday/SharedCoreWiringTest.kt:74:            return SongStream(
app/src/test/java/com/musictoday/SharedCoreWiringTest.kt:89:                fetchedAtUnix = (System.currentTimeMillis() / 1000L).toULong(),
```

### Penjelasan

Kotlin mewajibkan semua parameter konstruktor tanpa default diisi. `fetchedAtUnix` tidak punya default → konstruksi di `PlayerViewModelTest.kt:150-166` kekurangan satu argumen wajib (`No value passed for parameter 'fetchedAtUnix'`) → file tes ini **tidak kompil**. Temuan ini sudah dicatat `docs/analysis/REVIEW-TEST-BRIDGE.md:72-78`; cross-check ini memverifikasi ulang definisi dan kedua situs konstruksi dan **menyetujuinya**.

### Temuan tambahan (B) — 3 type mismatch di konstruktor yang sama

Tipe field (dari definisi di atas) vs literal di tes:

| Argumen | Literal di tes | Tipe field | Hasil |
|---|---|---|---|
| `durationSeconds` | `313u` (`UInt`) | `ULong?` | ❌ type mismatch |
| `expiresInSeconds` | `21540u` (`UInt`) | `ULong` | ❌ type mismatch |
| `best.bitrate` | `152514u` (`UInt`) | `ULong?` (`AudioFormat`, `musictoday_core.kt:2163`) | ❌ type mismatch |

Kotlin tidak mengonversi implisit `UInt` → `ULong`; sufiks yang benar adalah `uL` (seperti yang dipakai `SharedCoreWiringTest.kt:85-89`: `180uL`, `3600uL`, `160_000uL`). Jadi helper `songStream()` ini mengandung **4 kesalahan kompilasi sekaligus** (1 argumen hilang + 3 type mismatch). Perbaikan: tambahkan `fetchedAtUnix = 0uL` (atau nilai epoch) dan ganti sufiks `u` → `uL` pada ketiga literal di atas.

---

## 4. `LibraryTest` tanpa `@RunWith` Robolectric

### Putusan: ✅ TERKONFIRMASI

### Bukti grep

`LibraryTest.kt` — tidak ada anotasi `@RunWith` dan tidak ada import Robolectric di seluruh file (grep `RunWith|Robolectric` = 0 hasil), tetapi memakai API yang membutuhkan runtime Android:

```text
app/src/test/java/com/musictoday/data/local/LibraryTest.kt:5:import androidx.test.core.app.ApplicationProvider
app/src/test/java/com/musictoday/data/local/LibraryTest.kt:42:        val context = ApplicationProvider.getApplicationContext<Context>()
app/src/test/java/com/musictoday/data/local/LibraryTest.kt:43:        db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java)
```

Pembanding — file tetangga dengan pola yang sama **memakai** runner:

```text
app/src/test/java/com/musictoday/data/local/EntityTest.kt:16:import org.junit.runner.RunWith
app/src/test/java/com/musictoday/data/local/EntityTest.kt:17:import org.robolectric.RobolectricTestRunner
app/src/test/java/com/musictoday/data/local/EntityTest.kt:38:@RunWith(RobolectricTestRunner::class)
```

Tidak ada jalan pintas lain di repo: tidak ada file `robolectric.properties` di mana pun, dan `app/build.gradle.kts` hanya mendeklarasikan dependensi (`:102: testImplementation("org.robolectric:robolectric:4.13")`) tanpa runner default / `testOptions`.

### Penjelasan

`ApplicationProvider.getApplicationContext()` dan `Room.inMemoryDatabaseBuilder` membutuhkan kelas-kelas Android (`android.content.Context`, dst.) yang di unit test JVM biasa hanya berupa stub yang melempar (`"Method ... not mocked"` / `RuntimeException`). Tanpa `@RunWith(RobolectricTestRunner::class)` — seperti yang dipakai `EntityTest.kt` dan `DownloadWorkerTest.kt:51` — `LibraryTest` (10 `@Test`, lihat §9) **tidak dapat berjalan** sebagai unit test JVM. Perbaikan: tambahkan `@RunWith(RobolectricTestRunner::class)` + import seperti `EntityTest.kt:16-17,38`.

---

## 5. `DownloadWorkerTest` SAM `DownloadUrlProvider` — interface bukan `fun interface`

### Putusan: ✅ TERKONFIRMASI — dan klaim tim yang berlawanan adalah **SALAH** (temuan A)

### Bukti grep

Definisi interface — interface Kotlin **biasa**, bukan `fun interface`:

```text
app/src/main/java/com/musictoday/player/DownloadWorker.kt:36: interface DownloadUrlProvider {
app/src/main/java/com/musictoday/player/DownloadWorker.kt:37:     fun getDownloadUrl(songId: String): String
app/src/main/java/com/musictoday/player/DownloadWorker.kt:55:     fun getDownloadUrlWithExtension(songId: String): Pair<String, String> =
app/src/main/java/com/musictoday/player/DownloadWorker.kt:56:         getDownloadUrl(songId) to "opus"
```

Pemakaian SAM di tes — lambda dipakai sebagai konstruktor interface:

```text
app/src/test/java/com/musictoday/player/DownloadWorkerTest.kt:108:         provider: DownloadUrlProvider = DownloadUrlProvider { FAKE_URL },
```

(Situs lain di file yang sama memakai `object : DownloadUrlProvider { ... }` — `:79-80` dan `:239` — bentuk itu sah dan tidak bermasalah.)

### Penjelasan kesalahan — termasuk kesalahan tim

Aturan Kotlin: **SAM conversion hanya berlaku untuk interface Java, atau interface Kotlin yang dideklarasikan `fun interface`**. Interface Kotlin biasa — berapa pun jumlah method abstraknya — **tidak** dapat diinstansiasi dengan lambda. `DownloadUrlProvider` punya tepat satu method abstrak (`getDownloadUrl`; `getDownloadUrlWithExtension` punya implementasi default), tetapi itu **tidak cukup**: tanpa kata kunci `fun`, `DownloadUrlProvider { FAKE_URL }` adalah error kompilasi.

Yang membuat temuan ini berbobot: **klaim sebaliknya tertulis di dua tempat** dan keduanya salah dengan penalaran yang sama ("satu method abstrak ⇒ SAM sah"):

1. Komentar di dalam kode produksi:
   ```text
   DownloadWorker.kt:49-50: "interface ini tetap punya satu method abstrak, jadi konversi SAM
   (`DownloadUrlProvider { url }`) tetap kompil."
   ```
2. Laporan audit tim:
   ```text
   docs/analysis/AUDIT-KOTLIN-DOWNLOAD.md §a.5: "`DownloadUrlProvider { FAKE_URL }` (tes baris 108):
   SAM conversion sah — interface Kotlin dengan tepat satu method abstrak (`getDownloadUrl`)"
   ```

Kedua pernyataan itu **SALAH** dan perlu dikoreksi (komentar kode menyesatkan pembaca berikutnya). Pembanding yang benar ada di repo yang sama: `PlayerRepository.kt:36` mendeklarasikan `fun interface SleepTimerHandle` — itulah bentuk yang membuat SAM legal. Perbaikan: ubah `DownloadWorker.kt:36` menjadi `fun interface DownloadUrlProvider` (satu kata kunci; implementasi `object :` dan `RustDownloadUrlProvider` tetap sah), atau ganti situs `:108` dengan `object : DownloadUrlProvider { override fun getDownloadUrl(...) = FAKE_URL }`.

---

## 6. `MoodsScreen` tanpa rute di `NavGraph`

### Putusan: ✅ TERKONFIRMASI

### Bukti grep

Layarnya ada dan lengkap dengan ViewModel:

```text
app/src/main/java/com/musictoday/ui/detail/MoodsScreen.kt:36: fun MoodsScreen(
app/src/main/java/com/musictoday/ui/detail/MoodsScreen.kt:37:     viewModel: MoodsViewModel,
app/src/main/java/com/musictoday/ui/detail/MoodsScreen.kt:38:     onItemClick: (MusicItem) -> Unit,
app/src/main/java/com/musictoday/ui/detail/MoodsScreen.kt:39:     onBack: () -> Unit,
```

Tetapi **nol pemanggil**: grep `MoodsScreen(` di seluruh `app/src/` hanya mengenai definisinya sendiri. Tidak ada `Moods`/`mood` di `NavGraph.kt` (grep = 0 hasil).

Daftar rute yang benar-benar ada — `Routes` object dan `composable()` di `NavGraph.kt` hanya mengenal 8 rute:

```text
NavGraph.kt:76-87:  object Routes { HOME="home", SEARCH="search", LIBRARY="library",
                     ARTIST="artist/{id}", ALBUM="album/{id}", PLAYLIST="playlist/{id}",
                     PLAYER="player/{songId}?coverUrl={coverUrl}",
                     LYRICS="lyrics/{songId}?artist={artist}&title={title}" }
NavGraph.kt:208:     composable(Routes.HOME)
NavGraph.kt:219:     composable(Routes.SEARCH)
NavGraph.kt:230:     composable(Routes.LIBRARY)
NavGraph.kt:243:     composable(Routes.ARTIST)
NavGraph.kt:256:     composable(Routes.ALBUM)
NavGraph.kt:269:     composable(Routes.PLAYLIST)
NavGraph.kt:282:     composable(route = Routes.PLAYER, ...)
NavGraph.kt:333:     composable(route = Routes.LYRICS, ...)
```

Tidak ada konstanta `MOODS`, tidak ada `composable` mood, dan `routeForItem()` (`:100-104`) tidak pernah mengarahkan ke mood. `MoodsViewModel` + `MoodsViewModelTest` (12 `@Test`) ada, tetapi layarnya **unreachable** — kode mati dari sudut pandang navigasi. Temuan yang sama sudah dicatat `docs/analysis/A11Y-REVIEW-2.md:118-120` ("`MoodsScreen` masih tidak terjangkau dari mana pun"); cross-check ini memverifikasi ulang dengan grep rute dan pemanggil dan **menyetujuinya**.

---

## 7. `DownloadWorker.enqueue` tanpa pemanggil

### Putusan: ✅ TERKONFIRMASI

### Bukti grep

Definisi — satu-satunya titik masuk publik untuk memicu unduhan:

```text
app/src/main/java/com/musictoday/player/DownloadWorker.kt:361:         fun enqueue(context: Context, songId: String, song: Song? = null) {
app/src/main/java/com/musictoday/player/DownloadWorker.kt:362:             WorkManager.getInstance(context).enqueueUniqueWork(
```

Pemanggil: grep `DownloadWorker.enqueue` di `app/src/main/` **dan** `app/src/test/` = **0 hasil**. Satu-satunya referensi `DownloadWorker` di kode main selain file-nya sendiri adalah pendaftaran factory (bukan pemicu kerja):

```text
app/src/main/java/com/musictoday/MusicTodayApp.kt:101: DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)
```

(`RustDownloadUrlProvider.kt` hanya menyebut `DownloadWorker` di komentar/dokumentasi.)

Jangan tertukar dengan fungsi bernama sama yang berbeda: `LibraryRepository.enqueue(song: Song)` (`LibraryRepository.kt:102`) adalah antrean Room (dipakai `LibraryTest.kt:144-145`), bukan WorkManager — bukan pemanggil `DownloadWorker.enqueue`.

### Penjelasan

Factory terdaftar di `MusicTodayApp` supaya WorkManager *bisa* membangun worker, tetapi tidak ada satu baris kode pun — UI, ViewModel, repository, maupun tes — yang pernah memanggil `enqueue()`. Artinya fitur unduh **tidak pernah terpicu**: tidak ada tombol/menu yang mengunduh, dan `createRequest()` (`DownloadWorker.kt:339`) pun hanya dipanggil dari dalam `enqueue()` itu sendiri. Ini adalah dead entry point; temuan yang sama sudah dicatat `docs/analysis/AUDIT-KOTLIN-DOWNLOAD.md:147-152` (C-1); cross-check ini memverifikasi ulang dan **menyetujuinya**.

---

## 8. Compose Compiler 1.5.15 vs Kotlin 2.1.0

### Putusan: ⚠️ **KLAIM TIM BERTENTANGAN — klaim "kompatibel" SALAH; temuan B1 BENAR**

### Bukti grep (fakta di build file — tidak diperselisihkan)

```text
build.gradle.kts:4:    id("org.jetbrains.kotlin.android") version "2.1.0" apply false
app/build.gradle.kts:47:        compose = true
app/build.gradle.kts:51:        kotlinCompilerExtensionVersion = "1.5.15"
```

Dan plugin Compose Compiler Gradle **tidak diterapkan di mana pun**: grep `org.jetbrains.kotlin.plugin.compose|plugin.compose` di `build.gradle.kts`, `app/build.gradle.kts`, `settings.gradle.kts` = 0 hasil.

### Bukti eksternal (tabel resmi)

Tabel "Compose to Kotlin Compatibility Map" (developer.android.com/jetpack/androidx/releases/compose-kotlin):

| Compose Compiler | Compatible Kotlin Version |
|---|---|
| Gunakan Compose Compiler Gradle plugin | 2.0.0+ |
| 1.5.15 | **1.9.25** |
| 1.5.14 | 1.9.24 |

Release notes Compose Compiler 1.5.15 (7 Agu 2024): "This compiler release is targeting Kotlin 1.9.25." Sejak Kotlin 2.0.0, Compose Compiler digabung ke repo Kotlin dan **versinya harus sama dengan versi Kotlin** (plugin `org.jetbrains.kotlin.plugin.compose`); `kotlinCompilerExtensionVersion` gaya lama tidak lagi menjadi cara yang didukung.

### Penjelasan — di mana letak kesalahan tim

Dua dokumen tim menyatakan hal yang **bertentangan** tentang pasangan yang sama:

1. **SALAH** — `docs/analysis/AUDIT-KOTLIN-HOME-SEARCH.md:124`:
   > "Compose compiler 1.5.15 vs Kotlin 2.1.0 — `app/build.gradle.kts:60` `kotlinCompilerExtensionVersion = "1.5.15"` kompatibel dengan Kotlin 2.1 (bukan error)."
   
   Pernyataan ini **tidak terkonfirmasi dan bertentangan dengan tabel resmi**: 1.5.15 menargetkan Kotlin 1.9.25, bukan 2.1.0. (Nomor baris yang dikutip dokumen itu pun sudah meleset — nilai itu ada di baris 51, bukan 60.)
2. **BENAR (dengan caveat yang tepat)** — `docs/analysis/AUDIT-KOTLIN-LIBRARY.md:253-275` (B1): menandai pasangan ini sebagai kemungkinan error kompilasi, mengutip tabel resmi yang sama, dan secara eksplisit menyatakan status pastinya belum terbukti karena build tidak dijalankan. Cross-check ini **menyetujui B1** dan **menolak klaim HOME-SEARCH**.

### Batas kepastian

Apakah build *pasti* gagal dengan error `This version (1.5.15) of the Compose Compiler requires Kotlin version 1.9.25` **belum dapat dibuktikan** tanpa menjalankan Gradle (diblokir). Yang terbukti dari grep + tabel resmi: pasangan versi ini **tidak didukung** dan merupakan pola yang lazimnya menghasilkan error tersebut; bila benar, dampaknya proyek-luas (semua file `@Composable` gagal kompilasi). Perbaikan yang benar (di luar kewenangan tugas baca-saja ini): hapus `kotlinCompilerExtensionVersion` dan terapkan plugin `org.jetbrains.kotlin.plugin.compose` versi 2.1.0 — atau turunkan Kotlin ke 1.9.25 (tidak disarankan).

---

## 9. Hitungan 353 `@Test`

### Putusan: ✅ TERKONFIRMASI persis

### Bukti grep

```text
$ grep -rn "@Test" --include="*.kt" app/src/test/ | wc -l
353
$ grep -rn "@Test" --include="*.kt" app/src/main/ | wc -l
0
$ grep -rA1 "@Test" --include="*.kt" app/src/test/ | grep -c "fun "
353
```

Semua 353 anotasi berdiri sendiri di barisnya dan masing-masing diikuti sebuah `fun` (tidak ada `@Test` di dalam komentar/string, tidak ada anotasi tanpa method). Rincian per file (23 file):

| File | `@Test` |
|---|---:|
| `ui/player/PlayerViewModelTest.kt` | 53 |
| `player/PlayerRepositoryTest.kt` | 48 |
| `data/ParseLrcTest.kt` | 25 |
| `ui/home/HomeViewModelTest.kt` | 22 |
| `data/LrcParserTest.kt` | 21 |
| `data/local/EntityTest.kt` | 20 |
| `ui/player/LyricsViewModelTest.kt` | 18 |
| `player/RustDownloadUrlProviderTest.kt` | 16 |
| `data/PlainLyricsFallbackTest.kt` | 15 |
| `ui/search/SearchViewModelTest.kt` | 14 |
| `ui/detail/ArtistViewModelTest.kt` | 14 |
| `ui/detail/MoodsViewModelTest.kt` | 12 |
| `data/local/LibraryTest.kt` | 10 |
| `ui/navigation/RoutesTest.kt` | 8 |
| `ui/detail/PlaylistViewModelTest.kt` | 8 |
| `ui/detail/AlbumViewModelTest.kt` | 8 |
| `player/PlaybackEngineWiringTest.kt` | 8 |
| `ui/library/LibraryViewModelTest.kt` | 7 |
| `player/DownloadWorkerTest.kt` | 7 |
| `player/AudioSourceContractTest.kt` | 7 |
| `ui/player/QueueTracksTest.kt` | 6 |
| `ui/search/SearchCancelTest.kt` | 3 |
| `SharedCoreWiringTest.kt` | 3 |
| **Total** | **353** |

Jumlah per file di atas dijumlahkan manual = 353, cocok dengan hitungan grep. Angka ini juga cocok dengan yang dikutip `docs/analysis/A11Y-REVIEW-2.md:93,326` dan `docs/analysis/AUDIT-KOTLIN-DETAIL.md:10,176`.

### Catatan

Hitungan ini adalah **hitungan anotasi, bukan tes yang lolos**: 0 dari 353 pernah dieksekusi (Gradle diblokir). Lebih dari itu, cross-check ini membuktikan 3 file di antaranya tidak dapat kompilasi/jalan apa adanya (§3: `PlayerViewModelTest` 53 tes; §5: `DownloadWorkerTest` 7 tes; §4: `LibraryTest` 10 tes). Jadi "353 @Test" benar sebagai jumlah, tetapi **bukan** ukuran kesiapan tes.

---

## 10. Ukuran `.so` arm64/armv7

### Putusan: ✅ TERKONFIRMASI persis

### Bukti (`stat`, bukan perkiraan)

```text
$ stat -c "%n %s bytes" core/jniLibs/arm64-v8a/libmusictoday_core.so core/jniLibs/armeabi-v7a/libmusictoday_core.so
core/jniLibs/arm64-v8a/libmusictoday_core.so 5760176 bytes
core/jniLibs/armeabi-v7a/libmusictoday_core.so 3995888 bytes
```

| ABI | Ukuran mentah (byte) | MiB | MB |
|---|---|---:|---:|
| `arm64-v8a` | 5.760.176 | 5,49 | 5,76 |
| `armeabi-v7a` | 3.995.888 | 3,81 | 4,00 |

Angka ini **identik** dengan yang dilaporkan `docs/analysis/PERF-APK-COMPONENTS.md:60-61` (termasuk konversi MiB/MB-nya). Konteks tambahan yang saya verifikasi: hanya ada 2 ABI di `core/jniLibs/` (tidak ada x86/x86_64); salinan di `core/target/aarch64-linux-android/release/` dan `core/target/armv7-linux-androideabi/release/` berukuran sama persis (salinan build release cargo-ndk); tidak ada `splits`/`abiFilters` di `app/build.gradle.kts` — kedua ABI ikut ke semua APK. Ada juga `core/target/debug/libmusictoday_core.so` sebesar 59.793.168 B, tetapi itu artefak debug yang tidak dipaketkan (`jniLibs.srcDirs("../core/jniLibs")`, `app/build.gradle.kts:41`).

Angka strip (3.782.632 B arm64 / 2.420.676 B armv7) yang dikutip PERF-APK-COMPONENTS **tidak** saya verifikasi ulang (di luar butir tugas ini); yang terkonfirmasi di sini adalah ukuran mentah di `core/jniLibs/`. Implikasi yang tetap berlaku: `.so` arm64 mentah saja (5,49 MiB) sudah melebihi target APK ≤5 MB — relevan dengan keputusan APK arm64-only vs split (PERF-ABI-SPLIT).

---

## Daftar kesalahan tim yang ditemukan cross-check ini

1. **SAM conversion `DownloadUrlProvider`** — `docs/analysis/AUDIT-KOTLIN-DOWNLOAD.md` §a.5 menyatakan SAM "sah"; **salah**. Aturan Kotlin mengharuskan `fun interface` (atau interface Java). Komentar yang sama salahnya ada di `DownloadWorker.kt:49-50`. (§5)
2. **"Compose 1.5.15 kompatibel dengan Kotlin 2.1 (bukan error)"** — `docs/analysis/AUDIT-KOTLIN-HOME-SEARCH.md:124`; **salah** menurut tabel resmi (1.5.15 → Kotlin 1.9.25) dan bertentangan dengan temuan B1 yang benar di `AUDIT-KOTLIN-LIBRARY.md`. (§8)
3. Bukan kesalahan baru, tetapi dikonfirmasi ulang: `REVIEW-TEST-BRIDGE.md` sudah benar soal `fetchedAtUnix` + 3 type mismatch `UInt`→`ULong` (§3); `A11Y-REVIEW-2.md` sudah benar soal `MoodsScreen` unreachable (§6); `AUDIT-KOTLIN-DOWNLOAD.md` C-1 sudah benar soal `enqueue` tanpa pemanggil (§7); `AUDIT-KOTLIN-PLAYER.md` A1 sudah benar soal `onPlay` (§1).

## Yang TIDAK diperiksa / tetap terbuka

- **Kompilasi & eksekusi tes:** tidak ada satu pun putusan "gagal kompilasi" di atas yang dibuktikan dengan build — Gradle diblokir total sesuai tugas. Semua tetap menunggu gate Gradle.
- **Klaim 2:** keabsahan kompilasi bentuk `paket.fungsiExtension()` tanpa receiver eksplisit hanya bisa diputuskan compiler.
- **Klaim 8:** apakah build *pasti* error (vs hanya warning/berhasil) hanya bisa diputuskan build.
- **Klaim 10:** angka strip `.so` tidak diverifikasi ulang.
- File ini adalah satu-satunya file yang saya tulis/diubah. Tidak ada commit. Tidak ada file lain yang disentuh. Tidak ada secret/password/keystore yang ditulis atau dibaca.
