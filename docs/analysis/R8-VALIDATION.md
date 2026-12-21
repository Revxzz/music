# R8 Validation — aktivasi minify+shrinkResources untuk DEBUG

**Tanggal:** 2026-12-22 WIB (worker R8, tim "optimasi gila")
**Commit:** (lihat laporan akhir worker R8 — hash di pesan commit)
**Branch:** `plan/rebuild-2026-12-20` (tidak diubah)
**Cakupan:** `app/build.gradle.kts`, `app/proguard-rules.pro`, file ini.
**Tidak disentuh:** base URL API (tetap `https://yt.apime.cyou`), fallback Lokal,
Hilt, TLS pinning S-01, keystore/signing/release.

---

## 1. Yang diubah

### 1.1 `app/build.gradle.kts` — R8 aktif untuk build type DEBUG

```kotlin
debug {
    isMinifyEnabled = true
    isShrinkResources = true
    proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro"
    )
}
```

Alasan: CI (`.github/workflows/android.yml`) hanya build `:app:assembleDebug`,
jadi satu-satunya cara mengukur efek R8 tanpa keystore adalah mengaktifkannya
di debug. Blok `release` **tetap `isMinifyEnabled = false`** — keputusan
keystore K1-K6 milik Malik masih terbuka, dan tidak ada signing/release yang
disentuh.

### 1.2 `app/proguard-rules.pro` — validasi vs kode + perbaikan

Draft 261 baris (2026-12-21) diperiksa baris demi baris terhadap kode sumber
nyata. Hasilnya di §2. Perbaikan yang dilakukan:

| # | Perbaikan | Alasan |
|---|-----------|--------|
| P1 | Tambah keep untuk 5 POJO Room: `Song`, `Playlist`, `Download`, `PlaylistWithSongs`, `PlaylistSongPair` (`com.musictoday.data.local`) | **Celah nyata di draf lama.** Kelimanya data class biasa (bukan `@Entity`), jadi tidak cocok dengan pola `*Entity`. `PlaylistSongPair` adalah return type `@Query` (`MusicDao.kt:107`, `getAllSongsByPlaylist()`), `PlaylistWithSongs` dipakai `@Relation`, `Song`/`Playlist`/`Download` model antar-lapisan (`Song.toEntity()` / `SongEntity.toSong()`, `SongEntity.kt:49,58`). Secara teori R8 mempertahankan anggotanya lewat reachability dari kode `_Impl` yang di-keep, tapi aturan eksplisit menutup celah bila perilaku reachability berubah. Biaya ukuran nyaris nol. |
| P2 | Hapus `-keep class androidx.startup.**` | Manifest me-remove `InitializationProvider` (`tools:node="remove"`, `AndroidManifest.xml`) dan tidak ada satu pun referensi kode ke `androidx.startup` (hanya komentar di `MusicTodayApp.kt:114`). Keep lama adalah dead weight yang bertentangan dengan manifest. Bila auto-init WorkManager dihidupkan lagi, kembalikan aturan ini. |
| P3 | Perbaiki komentar §5.1: `UniffiLib` (+ `IntegrityCheckingUniffiLib`), bukan "interface Lib" | `Lib` di `loadIndirect` hanyalah parameter generic (`musictoday_core.kt:381-385`); interface JNA yang sebenarnya adalah `UniffiLib` (baris 803). Aturannya sendiri (package-wide keep) sudah benar — yang salah hanya komentarnya. |
| P4 | Perbaiki nomor versi di komentar: OkHttp 4.12.0 → 4.12.1, Compose BOM 2024.12.00 → 2024.12.01 | Sesuai `app/build.gradle.kts` (2024.12.00 404 di Google Maven). |
| P5 | Header ditulis ulang: status "DRAF belum pernah diuji" → "divalidasi vs kode, R8 aktif di DEBUG, RELEASE tetap off" | Supaya tidak ada yang membaca file ini dan mengira R8 sudah teruji end-to-end. Peringatan tetap berlaku: **belum ada satu pun build R8 yang sukses di repo ini.** |

---

## 2. Bukti validasi per area (dicek terhadap kode, 2026-12-22)

| Area | Aturan | Bukti di kode | Status |
|------|--------|---------------|--------|
| UniFFI / JNA (§5.1) | `-keep class/interface uniffi.musictoday_core.**` | Package `uniffi.musictoday_core`, `musictoday_core.kt` (3.454 baris): `RustBuffer`/`ForeignBytes`/`UniffiRustCallStatus` (Structure), `UniffiRustFutureContinuationCallback` dkk (Callback), `UniffiLib : Library` (baris 803, `Native.load` baris 384, lib `"musictoday_core"`), `MusicToday` (baris 1560), `BridgeException` sealed class (baris 2953). `Class.forName("java.lang.ref.Cleaner")` baris 1178 adalah class JDK. | ✅ Benar |
| Room (§5.2) | `MusicDatabase`, `*Entity`, `*Dao`, `**_Impl`, `* extends RoomDatabase` | 7 entitas + 7 DAO terverifikasi di `data/local/` (`MusicDatabase.kt:14-26`: Song, Favorite, History, Playlist, PlaylistSong, Queue, Download). | ✅ Benar (+ P1) |
| WorkManager (§5.3) | `DownloadWorker`, `DownloadWorker$Factory`, `MusicTodayApp`, `<init>(...)`, `* extends Worker/ListenableWorker/WorkerFactory`, `Configuration$Provider`, `androidx.work.**` | `DownloadWorker.kt:82` konstruktor `(Context, WorkerParameters, db, urlProvider, httpClient)`; `Factory` baris 372 membandingkan `workerClassName == DownloadWorker::class.java.name` (baris 382) — **nama class HARUS stabil**, itulah yang dilindungi keep ini. `MusicTodayApp.kt:50` `Application(), Configuration.Provider`. | ✅ Benar |
| Media3 (§5.4) | `PlaybackService`, `PlaybackService$*`, `* implements MediaSession$Callback`, package `exoplayer/common/session/datasource/extractor` | `PlaybackService.kt:55` `MediaSessionService`; `SessionCallback : MediaSession.Callback` baris 254 (nested class → tertutup `PlaybackService$*`). Service terdaftar di manifest (`foregroundServiceType="mediaPlayback"`). | ✅ Benar |
| OkHttp/Okio (§5.5) | `okhttp3.**`, `okio.**` | `DownloadWorker` memakai `OkHttpClient` (default `DEFAULT_CLIENT`); versi 4.12.1. | ✅ Benar, lebar (lihat §4) |
| Coil 3 (§5.6) | `coil3.**`, `Decoder`, `Fetcher` | Hanya `coil3.compose.AsyncImage` yang dipakai (7 layar). `coil3.decode.Decoder` / `coil3.fetch.Fetcher` adalah nama interface yang benar di Coil 3.0.4. | ✅ Benar, lebar (lihat §4) |
| Compose/ViewModel (§5.7) | `ui.**.*ViewModel`, `ui.**.*ViewModel$*` | 9 ViewModel terverifikasi (`Home`, `Library`, `Player`, `Lyrics`, `Album`, `Artist`, `Moods`, `Playlist` + factory `LibraryViewModelFactory`, `LyricsViewModelFactory`). Factory memakai `modelClass.isAssignableFrom(XViewModel::class.java)` (referensi langsung → aman dari rename konsisten R8). | ✅ Benar |
| Kotlin/coroutines (§5.8) | `kotlin.coroutines.**`, `kotlinx.coroutines.**`, enum `values()/valueOf()`, `MainActivity`, `MusicTodayApp` | `MainActivity.kt:110`, `MusicTodayApp.kt:50`, keduanya juga dirujuk manifest (R8 otomatis keep). | ✅ Benar |
| kotlinx.serialization (§5.9) | Aturan ada, no-op | **Terverifikasi tidak ada dependensi** `kotlinx.serialization` di `app/build.gradle.kts` (grep kosong). JSON di-parse di sisi Rust. Aturan dipertahankan sebagai pengaman bila dependensi ditambah. | ✅ Benar (no-op) |
| Shrink resource (§5.10) | Tidak ada `-keepresource`; `**.R$*` di-keep | Resource proyek nyaris kosong (`res/`: `values` + `mipmap-*` launcher saja, tanpa `res/raw/keep.xml`). Tidak ada `getIdentifier()` di kode main (grep kosong). | ✅ Benar |
| Refleksi lain | — | Grep `Class.forName` / `getDeclared` / `::class.java` di `app/src/main` (di luar binding UniFFI): hanya `MusicDatabase::class.java`, `PlaybackService::class.java`, `DownloadWorker::class.java.name` — semuanya referensi langsung atau dilindungi keep. Tidak ada Gson/Moshi/Hilt/Parcelize. | ✅ Tidak ada celah refleksi lain |

---

## 3. Yang TIDAK bisa dibuktikan di VM ini (harus dicek di CI + perangkat)

Gradle lokal rusak (socket Java→Java loopback broken — sudah diputuskan tidak
bisa diperbaiki di VM ini). Artinya **semua poin di bawah ini belum terbukti
dan tidak boleh diklaim lolos** sampai CI run pertama setelah commit ini +
smoke test perangkat selesai.

### 3.1 CI run pertama (ground truth kompilasi R8)

- [ ] `:app:assembleDebug` sukses dengan R8 aktif (tidak ada error R8 /
      missing class / `-dontwarn` baru yang dibutuhkan).
- [ ] Baca `app/build/outputs/mapping/debug/`: `mapping.txt`, `usage.txt`,
      `seeds.txt`, `configuration.txt`.
- [ ] Audit `usage.txt`: **TIDAK BOLEH** ada class `com.musictoday.**` atau
      `uniffi.musictoday_core.**` yang terbuang. Bila ada → tambah keep
      spesifik, jangan lanjut ke perangkat.
- [ ] Ukur APK per ABI dari artifact CI vs baseline run #6
      (arm64 20.567.273 B, armv7 18.789.097 B). Catat delta dex + resource
      secara terpisah. **Jangan klaim angka sebelum artifact CI dibaca.**
- [ ] Periksa ukuran `.so` TIDAK berubah (R8 tidak menyentuh native) —
      bila berubah, itu pekerjaan worker strip, bukan R8.

### 3.2 Risiko: unit test debug + R8

Step "Unit tests" di workflow memakai `continue-on-error: true`, jadi tidak
menggagalkan APK — tapi perhatikan hasilnya di CI run pertama. `testDebugUnitTest`
berjalan pada varian debug; dengan `minifyEnabled = true`, ada risiko test
gagal (`ClassNotFoundException` / `NoClassDefFoundError`) karena test berjalan
di atas class hasil R8. Bila step ini yang tadinya hijau menjadi merah tepat
setelah commit ini, kemungkinan penyebabnya adalah interaksi R8-debug —
mitigasi (keputusan koordinator): pisahkan konfigurasi test dari R8, atau
terima sebagai known limitation debug dan andalkan CI assemble sebagai
ground truth. **Jangan sembunyikan kegagalan ini sebagai "flaky".**

### 3.3 Risiko runtime — smoke test perangkat (PERF-R8-CONFIG.md §8.2 A–F)

Satu pun belum dijalankan pada APK R8. Urutan sesuai risiko:

| Uji | Risiko bila gagal | Yang menguji |
|-----|-------------------|--------------|
| A. Start & Rust core (R1–R5) | Crash di launch; home/search/lirik kosong | JNA/UniffiLib rename, `libmusictoday_core.so` tidak ke-load |
| B. Playback & Media3 (R11–R12) | Lagu tidak berbunyi; Opus/MP3 tidak dikenali; notification mati | `DefaultRenderersFactory` / `DefaultExtractorsFactory` ter-strip |
| C. Room / Library (R6–R7) | Favorit/riwayat/playlist hilang atau crash buka DB | Entity/DAO/POJO rename (termasuk P1) |
| D. Download & WorkManager (R8–R10) — **termasuk restart HP + update dari baseline** | Unduhan hilang **diam-diam**; work antrean lama tidak pulih | Nama class `DownloadWorker` berubah antar-build (R10) |
| E. Gambar & UI (R14, R17) | Cover kosong; `Resources$NotFoundException` | Coil component / resource ter-shrink |
| F. Soak 2–3 hari | Crash / anomali lambat | Apa pun di atas yang lolos smoke test singkat |

**R10 (update dari baseline) adalah satu-satunya uji yang tidak bisa digantikan
oleh uji lain:** enqueue unduhan di APK baseline (run #6), lalu update ke APK R8
tanpa menghapus data → work antrean lama harus tetap dieksekusi.

### 3.4 `mapping.txt` belum di-upload CI

Workflow saat ini tidak meng-upload `app/build/outputs/mapping/debug/`.
Tanpa `mapping.txt`, crash pada APK R8 tidak bisa di-deobfuscate (stack trace
menjadi huruf acak). **Koordinator: tambahkan upload mapping.txt sebagai
artifact CI** sebelum APK R8 dipakai untuk pengujian serius. Bukan file saya,
jadi tidak saya ubah di sini.

---

## 4. Keep rule yang sengaja lebar — kandidat persempitan (SETELAH usage.txt ada)

Aturan-aturan ini benar tapi mengorbankan sebagian manfaat R8. Jangan
dipersempit sebelum `usage.txt` dari CI run pertama dibaca — persempitan tanpa
bukti adalah cara paling cepat merusak runtime.

| Aturan lebar | Perkiraan biaya | Cara mempersempit |
|--------------|-----------------|-------------------|
| `androidx.work.** { *; }` | Seluruh WorkManager tidak di-shrink | Ganti dengan keep spesifik (Worker/Factory/Provider + consumer rules AAR), verifikasi §8.2 D |
| `androidx.media3.exoplayer/common/session/datasource/extractor.**` | Seluruh Media3 tidak di-shrink | Persempit ke factory/renderer/extractor yang dipakai, verifikasi §8.2 B (Opus + MP3) |
| `okhttp3.**`, `okio.**` | Seluruh OkHttp/Okio tidak di-shrink | Andalkan consumer rules OkHttp; verifikasi §8.2 D |
| `coil3.**` | Seluruh Coil tidak di-shrink | Persempit ke `coil3.compose.*` + decoder/fetcher yang dipakai, verifikasi §8.2 E |
| `com.sun.jna.**` | Seluruh JNA tidak di-shrink | Jangan dipersempit dulu — JNA adalah jalur hidup UniFFI; risiko >> hemat ukuran |

---

## 5. Keputusan yang TIDAK diambil di sini (milik koordinator / Malik)

- **Release R8:** tetap `isMinifyEnabled = false`. Aktivasi release butuh
  keystore K1–K6 (Malik) + §8.2 lolos + `mapping.txt` tersimpan.
- **Target ≤5 MB:** R8 saja tidak cukup (tidak menyentuh `.so`).
  Pemenuhan target adalah gabungan strip `.so` + split ABI + R8.
- **Rekomendasi P2 di PERF-R8-CONFIG.md §7** ("R8 ditunda untuk v1.0.0")
  sebagian disupersede oleh perintah tim "optimasi gila" 2026-12-22
  (aktivasi R8 di debug untuk pengukuran). Rekomendasi itu tetap berlaku
  untuk **release** v1.0.0 sampai §8.2 lolos.
