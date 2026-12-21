# Audit Statis Kotlin — Jalur Download (DownloadWorker)

- **Agen:** A3 (worker audit statis Kotlin — DownloadWorker), tim 50 agent rebuild MusicToday
- **Tanggal audit:** 2026-12-21 WIB
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Metode:** baca-saja (read-only). TIDAK menjalankan Gradle/gradlew dalam bentuk apa pun, TIDAK menjalankan tes, TIDAK mengubah kode. Semua temuan dibuktikan dengan `grep` + nama file + nomor baris pada HEAD tersebut.
- **Batasan yang diakui di depan:** audit statis TIDAK BISA membuktikan kompilasi. Tidak ada satu pun tes Kotlin yang tereksekusi di VM ini (Gradle blokir total, 0 dari 304+ `@Test` jalan). Semua simpulan "kompil" di bawah ini berarti "tidak ditemukan bukti statis adanya error kompilasi", bukan "terbukti kompil". Verifikasi akhir tetap butuh `./gradlew :app:testDebugUnitTest` / `:app:assembleDebug` setelah gate Gradle terbuka.
- **File yang dibaca penuh:** `app/src/main/java/com/musictoday/player/DownloadWorker.kt` (369 baris), `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt` (75 baris), `app/src/main/java/com/musictoday/MusicTodayApp.kt` (116 baris), `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt`, `MusicDao.kt`, `MusicDatabase.kt`, `DownloadEntity.kt`, `SongEntity.kt`, `app/src/main/AndroidManifest.xml`, `app/build.gradle.kts` (bagian dependensi), `app/src/test/java/com/musictoday/player/DownloadWorkerTest.kt`, `RustDownloadUrlProviderTest.kt`, dan potongan `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt` (deklarasi `MusicToday`, `download()`, `DownloadInfo`, `newWithCache`).

## Ringkasan eksekutif

| Kategori | Jumlah | Keterangan |
|---|---|---|
| (a) Pasti error kompilasi | **0** | Tidak ditemukan import hilang/salah, simbol tak ada, atau ketidakcocokan nama/tipe antar file di jalur download (main + tes). |
| (b) Kemungkinan error | **5** | 1 risiko fatal saat startup aplikasi (B-1), 4 bug perilaku/logika runtime (B-2 s.d. B-5). Bukan error kompilasi. |
| (c) Hanya catatan | **10** | Termasuk 2 fakta fungsional besar: tidak ada pemanggil `enqueue()` di kode main, dan file unduhan tidak pernah dipakai pemutar lokal. |

**Putusan:** jalur download **siap-kompilasi secara statis** (dengan catatan batasan di atas), tetapi **belum siap jalan end-to-end**: wiring WorkManager mengandung risiko crash startup (B-1) yang harus diperiksa saat pertama kali aplikasi diluncurkan, dan fitur unduh tidak terjangkau dari UI mana pun (C-1).

---

## (a) Pasti error kompilasi — TIDAK ADA

### a.1 Import di `DownloadWorker.kt` (baris 3–29) — semua ter-resolusi

| Import | Bukti resolusi |
|---|---|
| `android.content.Context`, `java.io.*`, `java.util.concurrent.TimeUnit` | SDK/JDK standar. |
| `androidx.work.*` (baris 4–14: `Constraints`, `CoroutineWorker`, `Data`, `ExistingWorkPolicy`, `ListenableWorker`, `NetworkType`, `OneTimeWorkRequest`, `OneTimeWorkRequestBuilder`, `WorkManager`, `WorkerFactory`, `WorkerParameters`) | Dependensi ada: `app/build.gradle.kts:91` — `implementation("androidx.work:work-runtime-ktx:2.10.0")`. Semua nama itu adalah API publik work-runtime-ktx. |
| `com.musictoday.data.local.DownloadEntity`, `DownloadStatus`, `LibraryRepository`, `MusicDatabase`, `Song`, `SongEntity` (baris 15–20) | Semua ada di paket `com.musictoday.data.local`: `DownloadEntity.kt`, `LibraryRepository.kt`, `MusicDatabase.kt`, `SongEntity.kt` (lihat a.2). |
| `kotlinx.coroutines.CancellationException`, `Dispatchers`, `withContext` (baris 21–23) | `kotlinx-coroutines` transitif dari `work-runtime-ktx` + `room-ktx`. |
| `okhttp3.OkHttpClient`, `okhttp3.Request` (baris 24–25) | `app/build.gradle.kts:94` — `implementation("com.squareup.okhttp3:okhttp:4.12.0")`. |
| Tidak ada import tak terpakai yang bersifat error (Kotlin: unused import hanya warning, bukan error) dan tidak ada import yang merujuk paket yang tidak ada. | — |

### a.2 Simbol yang dirujuk `DownloadWorker.kt` — semua ada

| Rujukan di `DownloadWorker.kt` | Definisi (file:baris) |
|---|---|
| `db.songDao().insertIfAbsent(SongEntity(...))` (baris 97–108) | `MusicDao.kt:13` `suspend fun insertIfAbsent(song: SongEntity)`; `SongEntity.kt:31` `data class SongEntity(...)` dengan parameter bernama `id`, `title`, `artistName`, `albumName`, `durationSeconds`, `thumbnailUrl` — semua yang dipakai di baris 99–106 ada. |
| `db.downloadDao().getBySongId / .upsert` (baris 133, 141, 178, 259, 274) | `MusicDao.kt:137` `suspend fun upsert(download: DownloadEntity)`, `MusicDao.kt:140` `suspend fun getBySongId(songId: String): DownloadEntity?`. |
| `DownloadEntity(songId = ..., startedAt = ...)` + `.copy(status/downloadedSize/progress/quality/filePath/fileSize/completedAt)` (baris 135–144, 178–183, 259–285) | `DownloadEntity.kt:26` — semua field yang di-`copy` ada (`filePath`, `fileSize`, `downloadedSize`, `status`, `progress`, `startedAt`, `completedAt`, `quality`). |
| `DownloadStatus.DOWNLOADING / FAILED / CANCELLED / COMPLETED` | `DownloadEntity.kt:11–17` — keempat konstanta ada (`PENDING` juga ada). |
| `LibraryRepository(db).markDownloaded(songId, targetFile.absolutePath)` (baris 215) | `LibraryRepository.kt:116` `suspend fun markDownloaded(songId: String, filePath: String)` — nama + arity + tipe cocok. Di dalamnya `db.songDao().markDownloaded(songId, filePath, now)` cocok dengan `MusicDao.kt:25` `suspend fun markDownloaded(songId: String, filePath: String, downloadedAt: Long)`. |
| `urlProvider.getDownloadUrlWithExtension(songId)` (baris 121) | Interface `DownloadUrlProvider` didefinisikan di file yang sama, `DownloadWorker.kt:36–57`: satu method abstrak `getDownloadUrl` + method default `getDownloadUrlWithExtension` (baris 55–56). |
| `inputData.getString(KEY_*)`, `getInt(KEY_SONG_DURATION, 0)` (baris 89, 100–105, 111–115) | API `androidx.work.Data`; semua konstanta kunci didefinisikan di companion yang sama (baris 315–320). |
| `OneTimeWorkRequestBuilder<DownloadWorker>()`, `.setInputData/.setConstraints/.addTag/.build()` (baris 348–356) | API work-runtime-ktx; `DownloadWorker` adalah `CoroutineWorker` (baris 79–86) sehingga valid sebagai parameter `ListenableWorker`. |
| `WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME_PREFIX + songId, ExistingWorkPolicy.KEEP, createRequest(...))` (baris 361–366) | API work-runtime-ktx; `WORK_NAME_PREFIX` ada di baris 321. |
| `Factory(db, urlProvider, httpClient)` + `createWorker` (baris 295–312) | `WorkerFactory()` + override `createWorker(appContext, workerClassName, workerParameters): ListenableWorker?` — signature cocok dengan `androidx.work.WorkerFactory`. Perbandingan `workerClassName == DownloadWorker::class.java.name` (baris 305) benar. |
| `isStopped`, `Result.success()`, `Result.failure()` | `ListenableWorker.isStopped` dan `ListenableWorker.Result` — dipakai di dalam `CoroutineWorker.doWork(): Result`, tipe cocok. |
| `FileOutputStream(targetFile, downloadedSize > 0)` (baris 184), `body.byteStream()`, `body.contentLength()` | JDK + OkHttp 4.12 API. |

### a.3 `RustDownloadUrlProvider.kt` — semua simbol ada

| Rujukan | Definisi |
|---|---|
| `import uniffi.musictoday_core.MusicToday` (baris 3) | `musictoday_core.kt:1560` `open class MusicToday`. |
| `MusicToday()` sebagai default parameter (baris 31) | Konstruktor tanpa argumen ada: `musictoday_core.kt:1579` `constructor() : this(uniffiRustCallWithError...)`. |
| `core.download(songId)` (baris 37) | Interface `musictoday_core.kt:1501` `fun download(id: String): DownloadInfo`; implementasi `musictoday_core.kt:1725` `override fun download(id: String): DownloadInfo`. |
| `info.proxyUrl` (baris 40), `info.downloadUrl` (baris 50) | `musictoday_core.kt:2284` `var proxyUrl: String?`, `musictoday_core.kt:2279` `var downloadUrl: String` (non-null) — pemakaian `?.takeIf { isNotBlank() }` untuk nullable dan `require(url.isNotBlank())` untuk non-null sudah tepat tipenya. |
| `requireHttps(...) to "opus" / to "mp3"` (baris 48, 54) | `requireHttps` didefinisikan di file yang sama (baris 65–71) dan mengembalikan `String`; `to` membentuk `Pair<String, String>` sesuai return type override (baris 36). |
| `getDownloadUrl` mendelegasikan ke `getDownloadUrlWithExtension(...).first` (baris 33–34) | Tipe `Pair<String, String>.first: String` cocok. |

### a.4 Wiring `MusicTodayApp.kt` — nama/tipe cocok

| Rujukan | Definisi |
|---|---|
| `DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)` (baris 100–102) | `DownloadWorker.Factory(db: MusicDatabase, urlProvider: DownloadUrlProvider, httpClient: OkHttpClient = DEFAULT_CLIENT)` (baris 295–299) — pemanggilan 2 argumen memakai default `httpClient`, sah. `MusicDatabase.getInstance(context)` ada di `MusicDatabase.kt` (companion). |
| `RustDownloadUrlProvider(sharedCore)` (baris 77) | Konstruktor `RustDownloadUrlProvider(private val core: MusicToday = MusicToday())` — argumen `MusicToday` cocok. |
| `MusicToday.newWithCache(cacheDir.absolutePath)` (baris 87) | `musictoday_core.kt:1900` `fun newWithCache(cacheDir: String): MusicToday` di `companion object` — pemanggilan statis sah. |
| `class MusicTodayApp : Application(), Configuration.Provider` + `override val workManagerConfiguration` (baris 25, 98–104) | `androidx.work.Configuration.Provider` — override sah. Manifest mendaftarkan aplikasi: `AndroidManifest.xml:13` `android:name=".MusicTodayApp"`. |

### a.5 File tes (`DownloadWorkerTest.kt`, `RustDownloadUrlProviderTest.kt`) — tidak ada error kompilasi pasti

- `DownloadUrlProvider { FAKE_URL }` (tes baris 108): SAM conversion sah — interface Kotlin dengan tepat satu method abstrak (`getDownloadUrl`); `getDownloadUrlWithExtension` punya implementasi default (`DownloadWorker.kt:55–56`), jadi bukan abstrak. Perilaku ini justru dikunci oleh tes.
- `TestListenableWorkerBuilder<DownloadWorker>(context).setWorkerFactory(DownloadWorker.Factory(db, provider, client)).build()` (tes baris 115–119): API `androidx.work:work-testing:2.10.0` — dependensi ada di `app/build.gradle.kts:107` (versi sama dengan runtime).
- `FakeMusicToday : MusicToday(NoPointer)` + `override fun download(id: String)` (`RustDownloadUrlProviderTest.kt:52–60`): konstruktor tes ada di `musictoday_core.kt:1574` (`constructor(noPointer: NoPointer)`); `MusicToday` adalah `open class` (baris 1560) dan member `override` di Kotlin tetap terbuka kecuali dideklarasi `final`, jadi override dari tes sah. (Rapuh terhadap regenerasi UniFFI — lihat C-7.)
- `Room.inMemoryDatabaseBuilder(...).allowMainThreadQueries().build()`, `runBlocking { ... doWork() ... }`, `Response.Builder().body(...toResponseBody("audio/opus".toMediaType()))` — semua API standar (room-testing, coroutines-test, OkHttp) dengan dependensi yang dideklarasikan.
- `assertThrows(IllegalArgumentException::class.java)` + `error.message!!` — sah di JUnit 4.13.2 (`app/build.gradle.kts` testImplementation).

---

## (b) Kemungkinan error — BUKAN error kompilasi, perlu verifikasi runtime

### B-1 — RISIKO FATAL SAAT STARTUP: `workManagerConfiguration` membaca `lateinit var` yang baru diisi di `onCreate()` (kemungkinan crash, prioritas tertinggi)

**Rantai bukti:**

1. `MusicTodayApp.kt:70` — `lateinit var downloadUrlProvider: DownloadUrlProvider` (belum ada nilai sampai `onCreate`).
2. `MusicTodayApp.kt:77` — `downloadUrlProvider = RustDownloadUrlProvider(sharedCore)` — pengisian terjadi di `onCreate()` (baris 72–79).
3. `MusicTodayApp.kt:98–104` — `override val workManagerConfiguration: Configuration get() = Configuration.Builder().setWorkerFactory(DownloadWorker.Factory(MusicDatabase.getInstance(this), downloadUrlProvider)).build()` — getter ini membaca `downloadUrlProvider`.
4. `AndroidManifest.xml` (seluruh file, 39 baris) — **tidak ada** elemen `<provider>` / `tools:node="remove"` / metadata yang menonaktifkan `WorkManagerInitializer` (`androidx.startup`). Tidak ada atribut `tools:` sama sekali di manifest. WorkManager 2.10.0 (`app/build.gradle.kts:91`) menginisialisasi dirinya secara otomatis lewat `androidx.startup.InitializationProvider` — sebuah `ContentProvider` yang dibuat **sebelum** `Application.onCreate()` — dan saat itu ia meminta konfigurasi dari `Configuration.Provider`, yaitu getter di butir 3.
5. Akibat bila rantai ini benar: getter diakses saat `downloadUrlProvider` masih `lateinit` kosong → `UninitializedPropertyAccessException` pada startup aplikasi, sebelum satu pun layar tampil.

**Klasifikasi:** (b), bukan (a). Audit statis tidak bisa membuktikan hasil manifest-merging maupun urutan init runtime; ada kemungkinan (kecil) WorkManager menunda pemanggilan getter sampai `getInstance()` pertama. **Jangan klaim pasti crash; klaimnya: risiko crash startup yang belum diperiksa.** Verifikasi yang dibutuhkan saat gate terbuka: luncurkan aplikasi (debug) dan lihat logcat baris pertama / apakah aplikasi hidup sampai `MainActivity`; bila crash, perbaikannya adalah menonaktifkan auto-init WorkManager di manifest (`tools:node="remove"` pada `WorkManagerInitializer`) ATAU membuat provider tidak bergantung pada `onCreate()` (mis. `by lazy` yang membangun `RustDownloadUrlProvider` sendiri).

**Catatan silang:** `docs/analysis/WIRING-REVIEW.md` §2 menyatakan wiring ini "TERTUTUP (di kode)" dengan nomor baris lama (`MusicTodayApp.kt:25,35,38`) yang sudah tidak cocok dengan HEAD ini (getter kini di baris 98–104, `lateinit` di baris 70). Review itu tidak membahas urutan init `androidx.startup` — temuan B-1 ini belum tercakup di sana.

### B-2 — Pembatalan coroutine sejati tidak mencatat CANCELLED dan tidak menghapus file parsial

**Bukti:** `DownloadWorker.kt:217–220`:

```kotlin
} catch (e: CancellationException) {
    // Perbaikan I10: jangan telan pembatalan coroutine — lempar ulang
    throw e
}
```

Lembar ulang itu benar (I10), tetapi tidak ada pemanggilan `fail()` sebelumnya. Bandingkan dengan jalur `isStopped` di dalam loop baca (baris 189–196) yang memanggil `fail(songId, targetFile, DownloadStatus.CANCELLED)` — jalur itu menghapus parsial dan meng-upsert baris CANCELLED (`fail()`, baris 256–287). Jalur `CancellationException` (tercapai bila pembatalan mendarat saat `reportProgress()` — satu-satunya titik suspensi di loop — atau saat `withContext` keluar setelah `execute()` yang blocking) melewatkan keduanya: baris `downloads` **tetap DOWNLOADING** selamanya dan file parsial **tetap di disk** tanpa status yang jelas. Upaya berikutnya memang bisa resume dari parsial itu (bukan kehilangan data), tetapi status yang macet di DOWNLOADING menyesatkan UI (`LibraryScreen.kt:248` menampilkan "Mengunduh …%" untuk unduhan yang sudah mati).

**Tambahan terkait:** `fail()` sendiri memanggil DAO `suspend` (`DownloadWorker.kt:259–285`); bila `fail()` dipanggil dari konteks yang sudah dibatalkan (mis. `return@withContext fail(...)` di baris 125/153/193 saat coroutine dibatalkan), pemanggilan Room di dalamnya dapat melempar `CancellationException` sebelum upsert selesai — mengubah FAILED yang dimaksud menjadi pembatalan tanpa jejak DB. Perlu pembungkus `NonCancellable` / `withContext(NonCancellable)` pada penulisan status akhir bila perilaku ini ingin dijamin (keputusan desain, bukan perbaikan kompilasi).

### B-3 — `fail()` jalur provider-gagal hanya menghapus parsial `.opus`, parsial `.mp3` jadi yatim

**Bukti:** `DownloadWorker.kt:120–127`:

```kotlin
val (url, extension) = try {
    urlProvider.getDownloadUrlWithExtension(songId)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    return@withContext fail(songId, File(downloadsDir, "$safeId.opus"), DownloadStatus.FAILED)
}
val targetFile = File(downloadsDir, "$safeId.$extension")
```

Pada titik ini ekstensi belum diketahui (provider gagal), jadi file yang dihapus di-hardcode `"$safeId.opus"` (baris 125) — padahal komentar baris 117–119 mengklaim "file parsial lama (.opus, ekstensi lama) dibersihkan". Bila percobaan sebelumnya memakai jalur `downloadUrl` (MP3, `RustDownloadUrlProvider.kt:54`) dan meninggalkan parsial `<id>.mp3`, file itu **tidak dihapus** dan baris DB dicatat FAILED sementara file yatim tetap di disk. Upaya berikutnya dengan ekstensi `.mp3` akan me-resume dari parsial yatim itu (mungkin diinginkan), tetapi upaya dengan `.opus` membiarkan `.mp3` yatim selamanya. Lebih umum: tidak ada pembersihan silang-ekstensi di mana pun — `downloadedSize` hanya dihitung dari `targetFile` (baris 133), parsial ber-ekstensi lain tidak pernah diperiksa/dihapus. Tes `doWork_providerGagal_mencatatFailedDanMembersihkanParsial` (`DownloadWorkerTest.kt:239–259`) hanya mengunci kasus `.opus`, sehingga celah `.mp3` ini tidak tercakup tes.

### B-4 — Resume 206 tidak memvalidasi `Content-Range`; `contentLength() == -1` merusak `totalSize`

**Bukti:** `DownloadWorker.kt:145–169`:

- Header dikirim benar: `requestBuilder.header("Range", "bytes=$downloadedSize-")` (baris 146–148).
- Server mengabaikan Range ditangani benar: `response.code == 200 && downloadedSize > 0` → hapus file, reset ke 0 (baris 159–164), lalu `FileOutputStream(targetFile, downloadedSize > 0)` (baris 184) memakai mode append hanya bila masih resume — urutannya benar.
- **Yang tidak diperiksa:** respons `206` diterima begitu saja tanpa membaca header `Content-Range` untuk memastikan range yang dikembalikan cocok dengan `bytes=$downloadedSize-` yang diminta. Bila server mengembalikan 206 untuk range yang salah (atau badan penuh berstatus 206), byte salah ditempel ke parsial dan file rusak tanpa deteksi.
- `totalSize` (baris 165–169): `if (response.code == 206) downloadedSize + body.contentLength() else body.contentLength()`. Bila `contentLength() == -1` (chunked / panjang tak diketahui), `totalSize` menjadi `downloadedSize - 1` (kasus 206) atau `-1` (kasus 200). `reportProgress()` (baris 229–244) memang menjaga pembagian (`if (totalSize > 0) ... else 0`), dan progres di-`coerceIn(0, 100)`, jadi tidak crash — tetapi progres yang dilaporkan dapat melompat ke 100% di tengah unduhan. Catatan logika, bukan kompilasi.

### B-5 — `fail()` selalu mengembalikan `Result.failure()`, bahkan untuk status CANCELLED

**Bukti:** `DownloadWorker.kt:256–287` — `fail()` mengembalikan `Result.failure()` tanpa membedakan `status` (baris 287). Pemanggil untuk pembatalan (`isStopped`, baris 189–196) meneruskan `DownloadStatus.CANCELLED` sebagai status DB, tetapi hasil WorkManager-nya tetap FAILURE, bukan pembatalan. Akibatnya: baris DB berkata CANCELLED sementara WorkManager mencatat FAILED — inkonsisten untuk observasi (`WorkInfo.State`) dan kebijakan retry. Bila pembatalan memang diniatkan sebagai hasil akhir, hasil yang konsisten adalah `Result.failure()` yang didokumentasikan sebagai "dibatalkan" atau penghentian lewat `isStopped` tanpa `Result` gagal; bila tidak, biarkan. Keputusan desain — dicatat karena komentar I10 (baris 218–219) mengklaim WorkManager akan "mencatat CANCELLED", yang hanya benar untuk jalur lempar-ulang `CancellationException`, bukan untuk jalur `fail(CANCELLED)`.

---

## (c) Hanya catatan

### C-1 — TIDAK ADA pemanggil `DownloadWorker.enqueue()` / `createRequest()` di kode main — fitur unduh tidak terjangkau dari UI

**Bukti grep** (seluruh `app/src/main/`):

- `DownloadWorker.enqueue` hanya muncul sebagai definisinya sendiri (`DownloadWorker.kt:361`).
- `createRequest` hanya muncul di definisi (`DownloadWorker.kt:339`) dan pemakaian internal oleh `enqueue` (baris 365).
- Satu-satunya `enqueue(` lain di main adalah `LibraryRepository.enqueue(song)` (`LibraryRepository.kt:102`) — itu antrean putar, bukan unduh.
- `grep -rni "download"` pada `ui/player/`, `ui/detail/`, dan `MainActivity.kt` menghasilkan **nol** kecocokan — tidak ada tombol/menu/aksi unduh di `PlayerViewModel`, `PlayerScreen`, `LibraryViewModel`, maupun layar detail.

Ini mengonfirmasi temuan lama `FINAL-REVIEW.md:158` ("tidak ada pemanggil `DownloadWorker.enqueue()`") yang **masih benar pada HEAD 4126baf**. Worker + Factory + provider sudah ter-wiring (lihat a.4), tetapi tidak ada jalur pengguna yang sampai ke sana. Bukan error kompilasi; ini gap produk/fitur. (Di luar lingkup agen ini untuk menambahkan pemanggil — tugas ini baca-saja.)

### C-2 — `downloadedPath` / `isDownloaded` tidak pernah dibaca pemutar lokal — file unduhan tidak pernah diputar

**Bukti grep** (seluruh `app/src/main/`, di luar `DownloadWorker.kt`):

- `downloadedPath` hanya muncul di definisi kolom (`SongEntity.kt:42`) dan query update-nya (`MusicDao.kt:22`).
- `isDownloaded` hanya muncul di definisi (`SongEntity.kt:43`) dan update yang sama.
- Tidak ada pembaca `DOWNLOADS_DIR`, `filesDir/.../downloads`, atau `downloadedPath` di `PlayerRepository.kt`, `PlaybackService.kt`, atau UI mana pun.

`markDownloaded` (`LibraryRepository.kt:116–132`) menulis path file ke dua tabel, dan `LibraryScreen.kt` menampilkan daftar unduhan (`LibraryViewModel.kt:64` → `getDownloads()`), tetapi klik pada baris unduhan memutar lagu lewat `QueueTrack(songId)` (`LibraryScreen.kt:83,108`) — yaitu jalur streaming biasa, bukan file lokal. Jadi unduhan yang berhasil pun tidak mengubah apa yang didengar pengguna. Gap produk, bukan kompilasi.

### C-3 — `markDownloaded()` tidak transaksional

`LibraryRepository.kt:116–132`: upsert tabel `downloads` (baris 124–131) dan `db.songDao().markDownloaded(...)` (baris 132) adalah dua penulisan terpisah tanpa `db.withTransaction { ... }` — padahal pola transaksi sudah dipakai di file yang sama (`addHistory` baris 37, `addToPlaylist` baris 62, `deletePlaylist` baris 77). Crash di antara keduanya meninggalkan `downloads = COMPLETED` sementara `songs.isDownloaded` tetap 0 (atau sebaliknya). Pola yang sama sudah diperbaiki untuk M4/M9 di fungsi lain; fungsi ini luput. Risiko kecil, mudah diperbaiki saat ada putaran perbaikan.

### C-4 — `requireHttps` mengembalikan URL asli yang tidak di-trim

`RustDownloadUrlProvider.kt:65–71`: URI di-parse dari `url.trim()`, tetapi yang dikembalikan adalah `url` mentah (baris 71, `return url`). URL dengan spasi di depan/belakang lolos validasi lalu diteruskan mentah ke `Request.Builder().url(url)` (`DownloadWorker.kt:145`) — OkHttp akan menolak URL ber-spasi sebagai `IllegalArgumentException` di `doWork`, yang memang ditangkap sebagai FAILED (baris 223–224), jadi dampaknya hanya kegagalan unduhan yang sebenarnya bisa dicegah dengan mengembalikan `url.trim()`. Minor.

### C-5 — Label `quality` kini berisi ekstensi, bukan bitrate

`DownloadWorker.kt:138–143` mengisi `quality = extension` (`"opus"`/`"mp3"`) — benar per N5, tetapi komentar `DownloadEntity.kt:47` masih berkata label kualitas mis. `"opus"` (file .opus 71 kbps)". Setelah N5, `"mp3"` di kolom itu berarti "file MP3 320 kbps (sampel)" dan `"opus"` berarti "stream proxy" — bukan lagi klaim bitrate 71 kbps yang terverifikasi (lihat juga caveat I6 di `RustDownloadUrlProviderTest.kt:184–200`: `selectedFormat` hanya label). Konsistensi dokumentasi saja; tidak ada yang perlu diubah di kode sebelum ada keputusan arti kolom `quality`.

### C-6 — Dokumen review lama mengutip nomor baris yang sudah kedaluwarsa

`docs/analysis/WIRING-REVIEW.md` §2–§3 mengutip `MusicTodayApp.kt:25,35,38`, `DownloadWorker.kt:104,244–255`, `RustDownloadUrlProvider.kt:20–27` — semuanya tidak cocok dengan HEAD 4126baf (mis. `workManagerConfiguration` kini di baris 98–104, `Factory` di baris 295–312, `getDownloadUrlWithExtension` di baris 36–55). Semua nomor baris dalam laporan ini diukur ulang pada HEAD ini; jangan gabungkan kedua set nomor baris tanpa pengecekan ulang.

### C-7 — Kerapuhan tes terhadap regenerasi UniFFI (sudah didokumentasikan di tes itu sendiri)

`RustDownloadUrlProviderTest.kt:28–40` sudah mencatat: fake `FakeMusicToday` bergantung pada `MusicToday` yang `open` dan `download()` yang tidak `final`. Bila regenerasi UniFFI suatu hari menandai `download()` sebagai `final`, fake tidak lagi kompil dan provider harus bergantung pada interface, bukan kelas konkret. Ini risiko perawatan, bukan temuan baru — dicatat di sini hanya sebagai konfirmasi bahwa audit ini memeriksanya dan kondisinya masih seperti yang didokumentasikan (lihat a.5).

### C-8 — Kebijakan `ExistingWorkPolicy.KEEP` + nama unik sudah benar untuk retry

`DownloadWorker.kt:361–366`: `enqueueUniqueWork(WORK_NAME_PREFIX + songId, ExistingWorkPolicy.KEEP, ...)`. Dengan KEEP, pemanggilan ulang saat pekerjaan masih ENQUEUED/RUNNING tidak menduplikat unduhan; setelah pekerjaan terminal (SUCCEEDED/FAILED/CANCELLED) pemanggilan baru tetap dijadwalkan. Perilaku ini sesuai dengan keinginan (tidak ada duplikat, retry manual mungkin). Tidak ada masalah.

### C-9 — Pembatalan tidak menginterupsi `execute()` OkHttp yang blocking

`doWork()` berjalan dalam `withContext(Dispatchers.IO)` (baris 88) dan `httpClient.newCall(...).execute()` (baris 150) adalah panggilan blocking yang tidak terikat pada coroutine — pembatalan coroutine tidak membatalkan panggilan HTTP yang sedang berjalan; penghentian baru teramati saat `execute()` kembali atau saat cek `isStopped` di loop baca (baris 189). Konsekuensinya adalah jeda respons terhadap pembatalan (terutama unduhan lambat), bukan error. Bila ingin responsif, panggilan harus dibatalkan eksplisit via `call.cancel()` di `onStopped()` — keputusan desain.

### C-10 — Resume percaya begitu saja pada file parsial (tanpa pemeriksaan integritas)

`DownloadWorker.kt:133` — `downloadedSize = targetFile.length()`; tidak ada pemeriksaan bahwa isi parsial adalah prefix yang benar dari konten yang diminta (tidak ada hash, tidak ada validasi `Content-Range` — lihat B-4). Parsial korup (mis. tulis sebelumnya terpotong di tengah byte, atau file yatim dari B-3) akan ditempeli byte lanjutan dan menghasilkan file rusak yang tetap dicatat COMPLETED oleh `markDownloaded` (baris 215). Mitigasi termurah: validasi `Content-Range` (B-4) sudah menutup sebagian besar kasus ini.

---

## Lampiran 1 — Logika Range/resume (penelusuran baris)

| Langkah | Baris | Penilaian |
|---|---|---|
| Hitung parsial dari file target berekstensi benar | `DownloadWorker.kt:127,133` | Benar; ekstensi ditentukan sebelum `targetFile` (N5). |
| Kirim `Range: bytes=<n>-` bila parsial ada | `DownloadWorker.kt:146–148` | Benar. |
| Respons non-2xx → `fail(FAILED)` + hapus parsial | `DownloadWorker.kt:151–153` | Benar (kecuali pengecualian COMPLETED di `fail()` — lihat bawah). |
| Respons 200 saat resume diminta → hapus file, mulai dari 0 | `DownloadWorker.kt:159–164` | Benar; `FileOutputStream` dibuka sesudah reset (baris 184) sehingga mode append tidak salah. |
| Respons 206 → `totalSize = downloadedSize + contentLength()` | `DownloadWorker.kt:165–169` | Benar bila `contentLength() >= 0`; rusak bila `-1` (B-4). |
| Reset baris DB setelah Range diabaikan (M11) | `DownloadWorker.kt:171–183` | Benar. |
| Append ke parsial saat 206 | `DownloadWorker.kt:184` | Benar. |
| Cek `isStopped` tiap iterasi baca → `fail(CANCELLED)` | `DownloadWorker.kt:189–196` | Benar untuk jalur polling; tidak mencakup `CancellationException` (B-2). |
| `fail()` tidak menghapus file yang SUDAH COMPLETED + terverifikasi | `DownloadWorker.kt:251–255` | Benar (M11): re-download yang gagal HTTP tidak menghancurkan file bagus. |
| `fail()` mengembalikan `Result.failure()` untuk semua status | `DownloadWorker.kt:287` | Inkonsisten untuk CANCELLED (B-5). |

## Lampiran 2 — Pemetaan `.opus` vs `.mp3` (N5)

| Sumber URL | Ekstensi | Bukti |
|---|---|---|
| `proxyUrl` (stream `/api/download/stream`, resumable) | `.opus` | `RustDownloadUrlProvider.kt:48` |
| `downloadUrl` (file hasil resolve server, sampel MP3 320 kbps) | `.mp3` | `RustDownloadUrlProvider.kt:54` |
| Default SAM / implementasi lama (tidak override) | `.opus` | `DownloadWorker.kt:55–56` |
| Nama file target | `filesDir/downloads/<safeId>.<ext>` | `DownloadWorker.kt:110,127` |
| Label `quality` di DB | = ekstensi | `DownloadWorker.kt:138–143` |
| Pengecualian: `fail()` sebelum ekstensi diketahui | hardcode `.opus` | `DownloadWorker.kt:125` → B-3 |

Pemetaan ini bertumpu pada sampel `download/v3` (komentar `RustDownloadUrlProvider.kt:19–25` mengakuinya); bila server suatu hari me-resolve format lain untuk `downloadUrl`, pemetaan harus direvisi — bukan temuan baru, hanya penegasan.

## Lampiran 3 — Pemakaian Room di worker

| Operasi | Lokasi | Kesesuaian |
|---|---|---|
| `db.songDao().insertIfAbsent(...)` sebelum `markDownloaded` (I9) | `DownloadWorker.kt:97–108` | Ada; memastikan baris `songs` ada. |
| `db.downloadDao().getBySongId / upsert(DOWNLOADING)` | `DownloadWorker.kt:132–144` | Ada; `upsert` REPLACE (`MusicDao.kt:137`). |
| `db.downloadDao().getBySongId / upsert` saat Range diabaikan (M11) | `DownloadWorker.kt:177–183` | Ada. |
| `reportProgress()` → `getBySongId` + `upsert` tiap ~1 MB | `DownloadWorker.kt:229–244`, ambang `PROGRESS_REPORT_BYTES` baris ~324 | Ada; `progress` dihitung aman dari `totalSize <= 0`. |
| `fail()` → `getBySongId` + `upsert` FAILED/CANCELLED (atau insert bila belum ada) | `DownloadWorker.kt:256–287` | Ada; cabang `existing == null` (baris 271–285) menutup kegagalan sebelum upsert DOWNLOADING. |
| `LibraryRepository(db).markDownloaded(...)` saat sukses | `DownloadWorker.kt:215` → `LibraryRepository.kt:116–132` | Ada; menulis `downloads` COMPLETED + `songs.downloadedPath/isDownloaded`. Tidak transaksional (C-3). |
| Semua akses DAO dari `Dispatchers.IO` (`withContext`, baris 88) | `DownloadWorker.kt:88` | Benar; DAO `suspend` Room tidak boleh dipanggil dari main thread tanpa `allowMainThreadQueries`. |

## Yang TIDAK diperiksa (di luar lingkup / tidak bisa statis)

- Kompilasi nyata (butuh Gradle — diblokir; bukan wewenang agen ini untuk menjalankan/mendiagnosis).
- Perilaku server `api/download/v3` dan `/api/download/stream` (klaim Range → 206 berasal dari `API-CONTRACT.md`, tidak diverifikasi terhadap server hidup di audit ini).
- Apakah `WorkManagerInitializer` benar-benar merged ke APK (butuh APK/manifest hasil merge — lihat B-1).
- Isi file unduhan (Opus vs MP3 yang sebenarnya) — pemetaan ekstensi bertumpu pada sampel, lihat Lampiran 2.
- File di luar jalur download (playback, UI, Room di luar worker) kecuali yang bersinggungan langsung.

## Daftar periksa untuk gate Gradle (saat terbuka)

1. `./gradlew :app:assembleDebug` — membuktikan (a) benar-benar 0 error kompilasi.
2. `./gradlew :app:testDebugUnitTest --tests "com.musictoday.player.DownloadWorkerTest" --tests "com.musictoday.player.RustDownloadUrlProviderTest"` — membuktikan (a.5).
3. Luncurkan aplikasi debug, pantau logcat dari proses pertama — membuktikan/membantah B-1 (crash `UninitializedPropertyAccessException` di `workManagerConfiguration` atau tidak).
4. Bila B-1 terbukti, perbaikan ada di manifest (nonaktifkan auto-init) atau di `MusicTodayApp` (hindari `lateinit` untuk `downloadUrlProvider`).
