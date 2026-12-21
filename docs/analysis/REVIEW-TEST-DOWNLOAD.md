# REVIEW TES — DownloadWorkerTest & RustDownloadUrlProviderTest (T4)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal review:** 2026-12-21 WIB
- **Reviewer:** worker T4 (tim 50 agent rebuild MusicToday)
- **File yang direview:**
  - `app/src/test/java/com/musictoday/player/DownloadWorkerTest.kt` (255 baris, 7 `@Test`)
  - `app/src/test/java/com/musictoday/player/RustDownloadUrlProviderTest.kt` (333 baris, 16 `@Test`)
- **Kode produksi yang dibandingkan:**
  - `app/src/main/java/com/musictoday/player/DownloadWorker.kt` (369 baris)
  - `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt` (75 baris)
  - `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt` (`markDownloaded`, baris 116–132)
  - `app/src/main/java/com/musictoday/data/local/MusicDao.kt` (`SongDao`, `DownloadDao`)
  - `app/src/main/java/com/musictoday/data/local/DownloadEntity.kt`, `SongEntity.kt`, `MusicDatabase.kt`
  - Binding UniFFI hasil generate `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`
    (`MusicToday` baris 1560, `download()` baris 1725, `DownloadFormat` baris 2205, `DownloadInfo` baris 2272)
- **Metode:** baca-saja, penalaran terhadap kode produksi, **tanpa eksekusi Gradle**
  (Gradle diblokir total — tidak dijalankan, tidak didiagnosis). Sebagai pengganti eksekusi,
  dua pola Kotlin yang meragukan diuji dengan kotlinc 1.9.23 dari distribusi Gradle lokal
  (`/home/hatch/gradle-8.9`, JDK 17) — lihat §A1 dan §5. Proyek memakai Kotlin 2.1.0;
  aturan bahasa yang diverifikasi bersifat stabil antar versi tersebut (dinyatakan di tiap
  butir). **Tidak ada tes yang diklaim lolos** — semua verdict di bawah adalah hasil
  penalaran + uji kompilasi spot-check, bukan hasil eksekusi test suite.

## Ringkasan eksekutif

| Kategori | Jumlah | Isi |
|---|---|---|
| **(a) Hampir pasti gagal bila dijalankan** | **1** | A1 — `DownloadWorkerTest.kt` **gagal kompilasi** (SAM pada interface biasa). Akibatnya **seluruh 7 tes di file itu tidak bisa berjalan sama sekali**, bukan hanya tes yang memakai provider default. |
| **(b) Meragukan** | **3** | B1 — Robolectric 4.13 maks. SDK 34 vs `targetSdk` 35; B2 — `requireHttps` memvalidasi URL yang di-trim tapi mengembalikan URL yang belum di-trim; B3 — jalur gagal-provider meng-hardcode `.opus`, berpotensi mengorbankan baris COMPLETED `.mp3`. |
| **(c) Hanya catatan / celah cakupan** | **9** | C1–C9 — pola assertion rapuh, kosmetik fake, dan daftar celah cakupan penting (M11, pembatalan I10, `IOException`, dsb.). |
| **Terverifikasi benar** | — | §5 — semua assertion di `RustDownloadUrlProviderTest` (16/16) dan assertion di `DownloadWorkerTest` (7/7) konsisten dengan kode produksi; setup Robolectric/`TestListenableWorkerBuilder`/Room in-memory sah. |

**Verdict satu kalimat:** `RustDownloadUrlProviderTest` bersih dari kesalahan assertion dan
siap dieksekusi (16/16 konsisten dengan produksi); `DownloadWorkerTest` secara isi juga
konsisten dengan produksi, tetapi **file-nya tidak kompil** karena A1 — perbaiki satu baris
itu dulu sebelum eksekusi apa pun.

---

## (a) Hampir pasti gagal bila dijalankan

### A1 — `DownloadWorkerTest.kt:108`: konversi SAM pada interface Kotlin biasa → error kompilasi

**Tes (baris 106–110):**

```kotlin
private fun buildWorker(
    client: OkHttpClient,
    provider: DownloadUrlProvider = DownloadUrlProvider { FAKE_URL },
): DownloadWorker {
```

**Produksi (baris 36, `DownloadWorker.kt`):**

```kotlin
interface DownloadUrlProvider {   // <-- interface BIASA, bukan `fun interface`
```

Konversi SAM (`NamaInterface { lambda }`) untuk interface **Kotlin** hanya berlaku bila
interface ditandai `fun interface` (aturan sejak Kotlin 1.4, tidak berubah di 2.x).
`DownloadUrlProvider` adalah interface biasa dengan satu method abstrak
(`getDownloadUrl`, baris 37) + satu method default (`getDownloadUrlWithExtension`,
baris 55–57). Pemakaian `DownloadUrlProvider { FAKE_URL }` menghasilkan error kompilator:

> `error: interface DownloadUrlProvider does not have constructors`

**Bukti verifikasi (bukan tebakan):** pola persis ini direproduksi dengan kotlinc 1.9.23
(interface biasa + 1 method abstrak + 1 method default, dipakai sebagai nilai default
parameter persis seperti baris 108) → error yang sama pada baris tersebut; varian dengan
`fun interface` pada definisi yang identik → kompil bersih. Catatan: kotlinc yang dipakai
1.9.23 sedangkan proyek memakai Kotlin 2.1.0 (`build.gradle.kts:4`); aturan SAM untuk
interface Kotlin tidak berubah antar versi tersebut, tetapi bukti definitif tetap
eksekusi `./gradlew :app:testDebugUnitTest` pertama setelah blocker Gradle teratasi.

**Dampak:** nilai default parameter `buildWorker()` membuat **seluruh file gagal kompil**,
jadi ketujuh `@Test` tidak berjalan — termasuk 3 tes N5 (baris 187–249) yang sebenarnya
tidak memakai provider default, karena mereka berada di file yang sama. Source set `main`
**tidak** terkena: tidak ada kode produksi yang memakai pola `DownloadUrlProvider { ... }`
(grep seluruh `app/src` hanya menemukan baris 108; `MusicTodayApp.kt:77` memakai
`RustDownloadUrlProvider(...)` biasa). Jadi yang rusak hanya kompilasi `:app:testDebugUnitTest`,
bukan build aplikasi.

**Klaim yang ikut gugur:** komentar produksi `DownloadWorker.kt:47–50` menyatakan
"konversi SAM (`DownloadUrlProvider { url }`) tetap kompil" — klaim ini **salah** untuk
interface biasa. Komentar header tes (baris 36–42) yang mengandalkan perilaku default
`"opus"` lewat SAM juga ikut tidak berlaku sampai A1 diperbaiki.

**Perbaikan (pilih satu):**

1. **Minimal, hanya-tes (disarankan):** ubah baris 108 menjadi object expression, konsisten
   dengan baris 80 dan 239 di file yang sama:
   ```kotlin
   provider: DownloadUrlProvider = object : DownloadUrlProvider {
       override fun getDownloadUrl(songId: String): String = FAKE_URL
   },
   ```
2. **Atau ubah kontrak produksi:** `DownloadWorker.kt:36` menjadi
   `fun interface DownloadUrlProvider` — sah (hanya 1 method abstrak; method default dan
   implementasi `object :` / class seperti `RustDownloadUrlProvider.kt:32` tetap kompil),
   dan membuat klaim di `DownloadWorker.kt:49` menjadi benar. Ini perubahan API publik
   antar-task; putuskan bersama koordinator sebelum diambil.

---

## (b) Meragukan

### B1 — Robolectric 4.13 hanya mendukung s.d. SDK 34, sementara `targetSdk`/`compileSdk` = 35

- **Tes:** `DownloadWorkerTest.kt:51` (`@RunWith(RobolectricTestRunner::class)`).
- **Fakta terverifikasi:** `app/build.gradle.kts:9,14` → `compileSdk = 35`, `targetSdk = 35`;
  `app/build.gradle.kts:102` → `testImplementation("org.robolectric:robolectric:4.13")`.
  README pada tag `robolectric-4.13` menyatakan dukungan "14 versions … Lollipop (API 21)
  to U (API 34)"; dukungan SDK 35 (V) baru ada di 4.14.
- **Yang meragukan:** perilaku Robolectric saat `targetSdk` (35) di luar SDK yang didukung —
  yang diharapkan adalah fallback ke SDK 34 tertinggi dengan peringatan, **bukan** gagal,
  tetapi itu belum terbukti di repo ini dan tidak bisa dibuktikan tanpa Gradle. Bila ternyata
  Robolectric menolak SDK 35, seluruh file Robolectric (bukan hanya tes ini) gagal dieksekusi.
- **Dampak bila fallback ke 34:** rendah untuk tes ini (yang dipakai hanya `filesDir`,
  Room in-memory, OkHttp, dan `Dispatchers.IO` — tidak ada API khusus SDK 35), tetapi
  runtime tes ≠ runtime target aplikasi; catat sebagai risiko eksekusi, bukan sebagai
  penyebab gagal yang pasti.
- **Tindak lanjut:** saat Gradle pertama kali jalan, periksa log Robolectric untuk baris
  SDK yang dipakai; bila perlu naikkan ke Robolectric 4.14+ atau pin `@Config(sdk = [34])`.

### B2 — `requireHttps` memvalidasi URL yang di-trim, tetapi mengembalikan URL yang belum di-trim

- **Produksi (`RustDownloadUrlProvider.kt:65–74`):**
  ```kotlin
  private fun requireHttps(url: String, songId: String, source: String): String {
      val uri = runCatching { java.net.URI(url.trim()) }.getOrNull()   // baris 66: trim untuk validasi
      val ok = uri != null && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
      require(ok) { "download/v3 mengembalikan URL non-https untuk $songId dari $source — ditolak (S-05)" }
      return url                                                        // baris 73: mentah, tanpa trim
  }
  ```
- **Konsekuensi:** `proxyUrl`/`downloadUrl` ber-padding spasi (mis. `" https://… "`, mungkin
  dari JSON server) **lolos** validasi, lalu diteruskan ke `DownloadWorker.kt:146`
  (`Request.Builder().url(url)`) — OkHttp menolak URL ber-spasi (`IllegalArgumentException`),
  ditangkap `catch (e: Exception)` di `DownloadWorker.kt:225–227` → unduhan berakhir FAILED
  padahal provider "menerima" URL itu. Validasi dan nilai yang dikembalikan tidak konsisten.
- **Tes:** tidak ada tes URL ber-padding spasi di `RustDownloadUrlProviderTest.kt`
  (semua URL tes persis tanpa spasi), jadi celah ini tidak terkunci. Tes yang dibutuhkan:
  `proxyUrl = "  $PROXY_URL  "` dan `downloadUrl` ber-spasi → harapkan URL yang
  dikembalikan sudah di-trim (atau ditolak — putuskan dulu perilaku yang diinginkan).
- **Klasifikasi (b), bukan (a):** butuh respons server ber-spasi untuk terpicu; secara kode
  alurnya terbukti dari baris 66 vs 73. Perbaikan satu baris: `return url.trim()`.

### B3 — Jalur gagal-provider meng-hardcode `.opus`, padahal ekstensi saat itu belum diketahui

- **Produksi (`DownloadWorker.kt:120–127`):**
  ```kotlin
  val (url, extension) = try {
      urlProvider.getDownloadUrlWithExtension(songId)
  } catch (e: CancellationException) { throw e }
  catch (e: Exception) {
      return@withContext fail(songId, File(downloadsDir, "$safeId.opus"), DownloadStatus.FAILED)  // baris 125
  }
  ```
- **Tes yang ada (`DownloadWorkerTest.kt:230–249`,
  `doWork_providerGagal_mencatatFailedDanMembersihkanParsial`):** hanya membuat parsial
  `.opus` (baris 232–235), sehingga `fail()` di baris 125 menghapus file yang tepat dan
  tes ini lolos — **tetapi varian `.mp3` tidak pernah diuji.**
- **Skenario yang tidak tercakup dan perilakunya meragukan:**
  1. Percobaan lama meninggalkan parsial `.mp3`, lalu provider gagal (mis. download/v3
     tanpa URL). `fail()` di baris 125 hanya menghapus `.opus` (yang tidak ada) — parsial
     `.mp3` **tidak pernah dibersihkan** (file yatim di `filesDir/downloads/`).
  2. Lebih serius: bila unduhan `.mp3` sebelumnya sudah **COMPLETED**, lalu percobaan ulang
     gagal di provider — guard M11 di `fail()` (`DownloadWorker.kt:258–261`) mengevaluasi
     file `.opus` (tidak ada) → `complete = false` → cabang baris 265–274 **menimpa baris
     COMPLETED menjadi FAILED** (`filePath = null`, `fileSize = 0`), sementara file `.mp3`
     yang bagus tetap ada di disk dan baris `songs` (`MusicDao.kt:21–25`) tetap
     `isDownloaded = 1` dengan `downloadedPath` menunjuk ke file itu. Keadaan akhir tidak
     konsisten: `downloads` = FAILED, `songs` = terunduh, file ada.
  3. Komentar produksi baris 282–289 ("Unduhan yang sudah COMPLETED tidak pernah sampai
     ke sini") **tidak berlaku** untuk jalur ini, karena `targetFile` yang diteruskan ke
     `fail()` bukan file hasil unduhan melainkan tebakan `.opus`.
- **Klasifikasi (b):** alur di atas terbaca langsung dari baris 125 + 258–274, tetapi
  memerlukan rangkaian kejadian (sukses `.mp3` → provider gagal) yang belum pernah
  dieksekusi; belum ada tes yang membuktikan atau membantahnya.
- **Tes yang dibutuhkan:** (i) parsial `.mp3` + provider gagal → harapkan `.mp3` terhapus
  dan baris FAILED; (ii) baris COMPLETED `.mp3` + file lengkap + provider gagal →
  harapkan baris tetap COMPLETED dan file utuh. Perbaikan produksi yang mungkin: pada
  kegagalan provider, bersihkan **kedua** kandidat (`.opus` dan `.mp3`) atau teruskan
  `targetFile` yang benar bila ekstensi bisa diketahui; guard M11 perlu mengevaluasi
  file yang sebenarnya, bukan tebakan ekstensi.

---

## (c) Hanya catatan / celah cakupan

### C1 — Assertion di dalam lambda interceptor: redundan dan mengubah mode kegagalan tes

- **Tes:** `DownloadWorkerTest.kt:145` dan `:218` —
  `assertEquals("bytes=2-", seenRange)` di dalam lambda interceptor.
- **Masalah:** `AssertionError` adalah `Error`, bukan `Exception`, sehingga lolos dari
  `catch (e: IOException)` / `catch (e: Exception)` di `DownloadWorker.kt:221–227` dan
  keluar dari `doWork()` mentah-mentah → `runBlocking` melemparkannya → tes **error**,
  bukan **fail**; assertion file/DB sesudah `doWork()` (baris 150–153, 223–227) tidak
  pernah berjalan. Verdict-nya tetap benar (tes tidak lolos diam-diam bila Range salah),
  tetapi diagnosisnya lebih buruk dan state DB/file tidak ikut diperiksa.
- **Catatan:** assertion yang sama sudah ada di luar interceptor (baris 151 dan 224,
  memeriksa `seenRange` yang direkam) — assertion di dalam lambda **redundan dan sebaiknya
  dihapus**, sisakan yang di luar.

### C2 — Fake `response()`: `message("OK")` untuk 404

- **Tes:** `DownloadWorkerTest.kt:99–100` — `message(if (code == 206) "Partial Content" else "OK")`,
  sehingga respons 404 di baris 178 membawa pesan `"OK"`.
- **Dampak:** nihil — OkHttp tidak memvalidasi pesan terhadap kode, dan worker hanya
  memeriksa `response.isSuccessful` (`DownloadWorker.kt:151`). Kosmetik; perbaiki bila
  menyentuh helper itu (`"Not Found"` untuk 404).

### C3 — `Content-Range` tidak pernah divalidasi — oleh worker maupun fake

- **Tes:** `DownloadWorkerTest.kt:147, 220` — fake mengirim `Content-Range: bytes 2-4/5`
  dengan body 3 byte; worker (`DownloadWorker.kt:163–167`) hanya memakai `response.code`
  dan `body.contentLength()`, **mengabaikan header `Content-Range` sepenuhnya**.
- **Dampak:** fake dengan `Content-Range` yang inkonsisten terhadap body tetap membuat tes
  lolos; ini celah fidelitas fake, bukan kesalahan assertion. Tidak ada tes 206 dengan
  panjang body yang salah / `Content-Range` yang tidak cocok dengan offset resume.

### C4 — Inkonsistensi sepele antar tes spasi

- **Tes:** `RustDownloadUrlProviderTest.kt:145` memakai `"   "` (3 spasi),
  `:240` memakai `"  "` (2 spasi) — keduanya blank, keduanya lolos. Bukan bug; samakan
  bila menyentuh file (gunakan satu konstanta).

### C5 — Tes sukses tidak mengunci kolom DB selain status/progress/`isDownloaded`

- **Tes:** `DownloadWorkerTest.kt:123–134` meng-assert `status == COMPLETED`,
  `progress == 100`, `isDownloaded == true` — ketiganya cocok dengan
  `LibraryRepository.markDownloaded` (`LibraryRepository.kt:121–131`: `status = COMPLETED`,
  `progress = 100`, `songDao().markDownloaded(...)`).
- **Yang tidak pernah di-assert di file ini:** `downloads.filePath` (harapan:
  `…/downloads/abc123.opus`), `fileSize == 5`, `downloadedSize == 5`,
  `completedAt != null`, dan — pada tes range-ignored (baris 156–169) — efek re-upsert
  M11 (`DownloadWorker.kt:173–178`: `downloadedSize = 0`, `fileSize = totalSize`,
  `progress = 0` setelah reset). Satu-satunya assertion kolom tambahan adalah
  `quality == "mp3"` di baris 204. Rekomendasi: tambah assertion `filePath`/`fileSize`/
  `downloadedSize` pada tes sukses dan assertion baris DOWNLOADING setelah reset pada
  tes range-ignored.

### C6 — `RustDownloadUrlProviderTest`: tidak ada tes propagasi error dari core

- **Celah:** `FakeMusicToday` (`RustDownloadUrlProviderTest.kt:50–57`) hanya mengembalikan
  `DownloadInfo` tetap; tidak ada fake yang melempar `BridgeException` (subclass
  `kotlin.Exception`, `musictoday_core.kt:2950`) seperti yang terjadi bila `core.download()`
  gagal jaringan di produksi. Provider (`RustDownloadUrlProvider.kt:36–55`) tidak
  menangkap apa pun — exception itu diteruskan ke `DownloadWorker.kt:120–125` dan baru
  di sana menjadi FAILED. Tidak ada tes yang mengunci rantai ini.
- **Celah kecil terkait:** `fake.calls` hanya di-assert pada jalur `getDownloadUrl`
  (baris 120, 273); tes `getDownloadUrlWithExtension` (baris 216–257) tidak pernah
  meng-assert `songId` diteruskan ke `core.download()`; `selectedFormat` hanya diuji
  dengan `opus71` (baris 193–213) — tidak ada varian `selectedFormat = mp3_320` untuk
  mengunci bahwa label format tidak mengubah URL.

### C7 — `RustDownloadUrlProviderTest`: varian URL S-05 yang belum diuji

- Sudah diuji dan benar: `http://` proxy (baris 279–292), `http://` downloadUrl (295–307),
  `HTTPS://` huruf besar (310–321) — ketiganya cocok dengan `requireHttps`
  (`RustDownloadUrlProvider.kt:65–74`).
- Belum diuji: URL tanpa host (`"https://"`), skema lain (`ftp://`, `file://`),
  `"HTTP://"` huruf besar (harus ditolak — `scheme.equals("https", ignoreCase = true)`
  gagal), dan URL ber-padding spasi (terkait B2).

### C8 — `DownloadWorkerTest`: jalur produksi tanpa tes

Daftar jalur `DownloadWorker.kt` yang tidak punya satu pun `@Test` di file ini
(produksi dibaca, tes tidak ada — bukan klaim bahwa jalurnya salah):

| Jalur produksi | Baris produksi | Keterangan |
|---|---|---|
| `KEY_SONG_ID` absen → `Result.failure()` | `DownloadWorker.kt:88–89` | Input kosong belum diuji |
| Pembatalan coroutine dilempar ulang (I10) | `DownloadWorker.kt:219–222` | Belum ada tes `CancellationException` / `isStopped` → CANCELLED |
| `IOException` saat streaming | `DownloadWorker.kt:221–224` | Belum ada tes interceptor melempar `IOException` (jaringan putus di tengah) |
| HTTP non-2xx selain 404 (mis. 500) | `DownloadWorker.kt:151–152` | Jalur sama dengan 404; satu varian 500 cukup |
| Body respons null | `DownloadWorker.kt:154–155` | Tidak terjangkau lewat interceptor sederhana (perlu `Response.Builder.body(null)`) |
| Provider mengembalikan URL kosong/blank | `DownloadWorker.kt:146` | `Request.Builder.url("")` melempar → FAILED; belum diuji |
| Guard M11: unduhan COMPLETED + gagal HTTP → file & baris dipertahankan | `DownloadWorker.kt:256–288` | **Perilaku yang sengaja dibuat (M11) tanpa satu pun tes** — prioritas tertinggi di daftar ini |
| Progres menengah (`reportProgress`) | `DownloadWorker.kt:234–245` | Ambang 1 MB (`PROGRESS_REPORT_BYTES`, baris 326) tidak pernah tercapai file 5 byte; perlu body > 1 MB untuk menguji |
| `createRequest` / `enqueue` / `Factory` untuk worker lain | `DownloadWorker.kt:283–303, 333–369` | `Factory` mengembalikan `null` untuk nama worker lain — belum diuji |

### C9 — Parsial lintas-ekstensi yang yatim tidak pernah dibersihkan

- **Perilaku produksi:** bila percobaan lama meninggalkan parsial `.opus`, lalu provider
  kini mengembalikan `.mp3`, worker (`DownloadWorker.kt:127, 181`) menulis `.mp3` dan
  tidak pernah menyentuh `.opus` lama. Tes `doWork_providerMp3_resumeDariParsialMp3`
  (baris 207–228) meng-assert `.opus` tidak ada (baris 226) — tetapi hanya karena tes itu
  tidak pernah membuat file `.opus`; skenario "parsial `.opus` sudah ada, lalu unduh
  `.mp3` sukses" tidak diuji, dan file yatim itu tetap ada di disk. Terkait keluarga
  masalah B3; sekadar catatan karena belum diputuskan apakah pembersihan lintas-ekstensi
  adalah perilaku yang diinginkan.

---

## §5 — Yang sudah diperiksa dan dinyatakan benar (agar tidak diulang)

1. **Pola `fakeClient` kompil dan berjalan** — `DownloadWorkerTest.kt:87–88`
   (`OkHttpClient.Builder().addInterceptor(answer)` dengan `answer` bertipe fungsi)
   awalnya dicurigai sebagai kesalahan SAM; **dibuktikan kompil + jalan** dengan kotlinc
   1.9.23 pada repro yang identik (fun interface + nilai bertipe fungsi → `SamCheck4Kt`
   mencetak `fakeClient OK`). Bukan temuan.
2. **Fake UniFFI sah** — `MusicToday` adalah `open class` (`musictoday_core.kt:1560`),
   `download()` adalah `override fun` tanpa `final` (`:1725`), konstruktor
   `MusicToday(NoPointer)` memang disediakan "Only used for tests" (`:1570`-an). Peringatan
   di header tes (baris 28–35) tentang regenerasi UniFFI yang suatu hari menandai
   `download()` sebagai `final` adalah benar.
3. **Konstruktor `DownloadInfo`/`DownloadFormat` di tes cocok dengan binding hasil generate**
   (`DownloadFormat` `:2205–2214`: `bitrateKbps: UInt?` ← `71u`/`320u` benar;
   `DownloadInfo` `:2272–2290`: `durationSeconds: ULong?` ← `313uL`,
   `sizeBytes: ULong?` ← `12520000uL`, `sizeMb: Double?` ← `11.94` — semua cocok).
4. **Semua 16 assertion `RustDownloadUrlProviderTest` cocok dengan produksi** — fallback
   null/kosong/spasi → `downloadUrl` (`RustDownloadUrlProvider.kt:40`), keduanya kosong →
   `IllegalArgumentException` berisi songId + `"download/v3"` (`:51–53, 70–72`), pemetaan
   proxy→`"opus"` / downloadUrl→`"mp3"` (`:48, 54`), delegasi `getDownloadUrl` =
   `.first` dari pasangan (`:33–34`, 2 pemanggilan `core.download()` di-assert benar di
   baris 273), dan penolakan `http://` tanpa fallback diam-diam (`:41–48`). Termasuk
   `proxyUrlHttpsHurufBesar_diterima` — `uri.scheme.equals("https", ignoreCase = true)`
   (`:68`) memang menerima `HTTPS://`.
5. **Semua 7 assertion `DownloadWorkerTest` cocok dengan produksi** (dengan asumsi A1
   diperbaiki) — sukses 200 (`:215` `markDownloaded` → COMPLETED/100/`isDownloaded`),
   resume 206 + `Range: bytes=2-` (`DownloadWorker.kt:146–148, 163–164, 181` append),
   200-mengabaikan-Range → hapus parsial + tulis penuh (`:158–161`),
   404 → `fail()` + FAILED (`:151–152, 256–274`), `.mp3` + `quality = "mp3"`
   (`:142–144` upsert `quality = extension`; `markDownloaded` mempertahankan `quality`
   lewat `copy()` di `LibraryRepository.kt:121–130`), dan provider-gagal → baris FAILED
   dibuat bila belum ada (`DownloadWorker.kt:283–285`).
6. **Setup sah** — `TestListenableWorkerBuilder.setWorkerFactory` ada di API work-testing
   (developer.android.com, `androidx.work.testing`); `work-testing:2.10.0` dan
   `robolectric:4.13` memang terdaftar di `app/build.gradle.kts:102,107` seperti diklaim
   header tes; `DownloadWorker.Factory` mengembalikan worker hanya bila nama kelas cocok
   (`DownloadWorker.kt:295–303`); Room in-memory + `allowMainThreadQueries()` +
   `ApplicationProvider.getApplicationContext()` adalah pola standar; `SONG_ID = "abc123"`
   lolos filter `safeId` (`DownloadWorker.kt:113`) tanpa perubahan.
7. **`BridgeException` adalah `kotlin.Exception`** (`musictoday_core.kt:2950`) — jadi
   propagasinya dari provider ke `catch (e: Exception)` worker adalah jalur yang valid
   (lihat C6 untuk tes yang belum ada).

---

## Rekomendasi perbaikan (urut prioritas)

1. **(a, blokir)** Perbaiki A1 — ubah `DownloadWorkerTest.kt:108` ke object expression
   (atau jadikan `DownloadUrlProvider` `fun interface` di `DownloadWorker.kt:36` bila
   koordinator menyetujui perubahan kontrak). Sampai ini diperbaiki, **tidak satu pun**
   dari 7 tes `DownloadWorkerTest` dapat dieksekusi; jangan simpulkan apa pun tentang
   kualitas worker dari file ini.
2. **(b)** Putuskan perilaku `requireHttps` untuk URL ber-spasi (B2) — satu baris
   `return url.trim()` — dan tambah tes padding-spasi di `RustDownloadUrlProviderTest`.
3. **(b)** Tambah tes B3 (parsial `.mp3` + provider gagal; COMPLETED `.mp3` + provider
   gagal) sebelum memutuskan perbaikan produksi di `DownloadWorker.kt:125`.
4. **(c)** Tambah tes guard M11 (C8, baris pertama tabel) — perilaku yang sengaja dibuat
   tanpa perlindungan tes apa pun.
5. **(c)** Hapus assertion redundan di dalam interceptor (C1); tambah assertion
   `filePath`/`fileSize`/`downloadedSize` dan efek re-upsert M11 (C5); tambah tes
   `BridgeException` dari core (C6) dan varian URL S-05 (C7).
6. **(b)** Saat Gradle pertama kali jalan, catat SDK Robolectric yang dipakai (B1);
   pertimbangkan naik ke Robolectric 4.14+ bila 4.13 menolak `targetSdk` 35.

---

## Batasan review ini

- **Tidak ada eksekusi Gradle** (sesuai tugas; Gradle diblokir total). Semua verdict
  "lolos/gagal" di atas adalah hasil penalaran terhadap kode + uji kompilasi spot-check
  kotlinc 1.9.23 untuk dua pola (A1 terbukti error, `addInterceptor` terbukti kompil).
  Bukti definitif A1 tetap `./gradlew :app:testDebugUnitTest --tests
  "com.musictoday.player.DownloadWorkerTest"` setelah blocker Gradle teratasi — yang
  diharapkan adalah error kompilasi `interface DownloadUrlProvider does not have constructors`
  pada baris 108, bukan kegagalan assertion.
- Tidak menyentuh `~/workspace/ai-animation-factory`; tidak menulis secret/password/keystore;
  tidak mengubah kode apa pun — hanya file laporan ini yang ditulis, tidak di-commit.
