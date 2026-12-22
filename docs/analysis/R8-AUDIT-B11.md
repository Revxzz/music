# Audit R8 — Worker B11 (Gelombang 50 Agent, Paket Ukuran APK)

- **Tanggal:** 2026-12-22 ~12:40 WIB
- **Worker:** B11 (pemilik `app/proguard-rules.pro`)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD lokal `eb97e89` (GitHub `7e06948`)
- **Ruang lingkup:** `app/proguard-rules.pro` (edit) + `app/build.gradle.kts` (baca saja — TIDAK diedit; usulan di §4)
- **Batasan jujur:** Gradle rusak di VM ini; kompilasi Kotlin + build R8 HANYA bisa dibuktikan CI (run #15 sedang jalan — TIDAK disentuh). Semua klaim di bawah ini adalah audit statis + ukur dex APK, bukan bukti build.

## 0. Ringkasan eksekutif

1. **Satu temuan ukuran yang terbukti:** blanket keep `kotlinx.serialization.**` di §5.9 BUKAN no-op seperti klaim file lama — ia menahan **257 class mati** di APK v3 (build R8). Dihapus; R8 kini boleh membuangnya (~56 KB kode pre-R8).
2. **Satu celah yang ditutup:** fetcher network Coil 3 (baru dari commit `e819a4b`) ditemukan lewat ServiceLoader; ditambah keep eksplisit sebagai sabuk pengaman bila `coil3.**` dipersempit.
3. **Dua pembersihan kecil:** duplikat keep `MusicTodayApp`, keep `**.R$*` yang redundan.
4. **Tidak ada keep lebar lain yang dipersempit** — Media3, WorkManager, OkHttp/Okio, JNA, coroutines semuanya kandidat, tapi penyempitan buta tanpa `usage.txt` dari build R8 yang sukses = risiko runtime. Daftar kandidat + bukti yang dibutuhkan ada di §3.
5. **Usulan worker B1–B10: TIDAK DITERAPKAN** — tidak ditemukan sebagai file di repo (mereka melapor ke koordinator); tidak ada usulan eksternal yang masuk ke file ini.

## 1. Aturan lama vs baru

| # | Aturan | Keputusan | Alasan (bukti di §2) |
|---|---|---|---|
| 1 | §5.9 `-keep class kotlinx.serialization.** { *; }` | **DIHAPUS** | Menahan 257 class mati di APK v3 R8; satu-satunya penahan; 0 `@Serializable` + 0 rute bertipe di app |
| 2 | §5.9 `-keepclassmembers class kotlinx.serialization.json.** { *; }` | **DIHAPUS** | Vacuous: 0 class `kotlinx/serialization/json/` di dex |
| 3 | §5.9 `-keepattributes *Annotation*, Signature` | **DIHAPUS** | Duplikat §5.0 |
| 4 | §5.9 aturan targeted (`@Serializable <fields>`, `**$$serializer`, `$$serializer INSTANCE`) | **DIPERTAHANKAN** | No-op sejati hari ini; perlindungan nyata bila model `@Serializable` ditambah |
| 5 | §5.6 `-keep class coil3.network.okhttp.internal.OkHttpNetworkFetcherServiceLoaderTarget { *; }` | **BARU** | ServiceLoader target fetcher network Coil; gagal diam-diam bila hilang |
| 6 | §5.6 `-keep class coil3.network.okhttp.OkHttpNetworkFetcher { *; }` | **BARU** | Fasad JVM `@file:JvmName` dari `OkHttpNetworkFetcherFactory()` (bukan `...Kt`) |
| 7 | §5.8 `-keep class com.musictoday.MusicTodayApp { *; }` (duplikat) | **DIHAPUS** | Sudah ada di §5.3 |
| 8 | §5.10 `-keep class **.R$* { *; }` | **DIHAPUS** | R8 mempertahankan class R lewat reachability; aturan menahan semua R$styleable tak terjangkau |
| 9 | Semua aturan lain (§5.0–5.8, §5.11) | **TIDAK DIUBAH** | Diverifikasi masih cocok dengan kode (§2.5); penyempitan butuh `usage.txt` (§3) |

## 2. Bukti

### 2.1 Temuan utama — 257 class serialization mati di APK v3

APK v3 (`~/workspace/musictoday-apk/v3/`, build R8, 2 file dex, 15.255.144 B stored) dipindai langsung:

- 257 deskriptor tipe `Lkotlinx/serialization/*` berbeda: `internal/` 135, `descriptors/` 38, `modules/` 18, `encoding/` 14, sisanya class inti; **0 `$$serializer`, 0 class `json/`**.
- Praktis identik dengan 255 class pre-R8 (DEX-AUDIT-GILA.md §3, ~56.010 B kode) — R8 hampir tidak membuang satu pun, persis seperti yang dilakukan blanket keep.
- Penahan lain disingkirkan satu per satu:
  - App: 0 `@Serializable`, 0 `composable<...>` (rute bertipe), semua argumen `NavType.StringType` (NavGraph.kt).
  - `navigation-compose-2.8.4.aar` → `classes.jar`: **0** class merujuk `kotlinx/serialization`. AAR ini juga **tidak membawa consumer rules**.
  - `navigation-runtime-2.8.4`: 1 class (`NavController`, hanya di overload typed `navigate<T>()` yang tidak pernah dipanggil).
  - `navigation-common-2.8.4`: 21 class — semuanya mesin rute bertipe (`androidx.navigation.serialization.*`: RouteBuilder/Encoder/Decoder/Serializer) atau method typed-route (`toRoute<T>`, `composable<T>`) yang tidak terjangkau dari rute string. Consumer rules-nya (`proguard.txt`) hanya menahan NavArgs + Navigator, **bukan** serialization.
  - `kotlinx-serialization-core-jvm-1.7.3` consumer rules (`META-INF/proguard/kotlinx-serialization-common.pro`): semuanya kondisional `-if @Serializable class **` — inert bila 0 `@Serializable`. Tidak ada blanket keep di sana.
- Kesimpulan: blanket keep §5.9 adalah satu-satunya penahan. Menghapusnya aman; R8 reachability level-method akan membuang method typed-route yang tak terpanggil beserta rantai serialization-nya.

### 2.2 Coil 3 network fetcher — verifikasi ServiceLoader

- Sources jar Maven Central `coil-network-okhttp-3.0.4` (`commonMain/coil3/network/okhttp/`):
  - `OkHttpNetworkFetcher.kt`: fungsi top-level `OkHttpNetworkFetcherFactory(...)` dengan `@file:JvmName("OkHttpNetworkFetcher")` → fasad JVM bernama `coil3.network.okhttp.OkHttpNetworkFetcher`.
  - `internal/OkHttpNetworkFetcherServiceLoaderTarget.kt`: `internal class OkHttpNetworkFetcherServiceLoaderTarget : FetcherServiceLoaderTarget<Uri>` — ditemukan via `META-INF/services/coil3.util.FetcherServiceLoaderTarget`.
- APK v3: 0 kemunculan `coil3/network` (wajar — v3 dibangun sebelum commit `e819a4b`).
- R8 `ServiceLoaderRewriter` melewati rewrite bila tipe service di-keep — dan `coil3.**` memang men-keep-nya — jadi discovery tetap lewat runtime + file `META-INF/services`. Aturan eksplisit baru adalah subset dari keep yang sudah ada (nol perubahan perilaku) + dokumentasi: bila `coil3.**` dipersempit, dua aturan ini wajib hidup, kalau tidak cover art remote mati diam-diam (pola yang sama pernah menimpa `coil-video`).

### 2.3 R$* — redundan

Komentar lama §5.10 mengakuinya sendiri ("R8 mempertahankannya otomatis"). DEX-AUDIT: 169 class `R$styleable`, ~70 KB stored di `classes2.dex` pre-R8, hampir tanpa kode. Aplikasi tidak memakai `getIdentifier()` / nama resource string, jadi tidak ada jalur refleksi ke class R. Yang terjangkau tetap dipertahankan lewat reachability.

### 2.4 `-dontwarn java.awt.**` — DIPERTAHANKAN, terbukti perlu

CI run 50923301151 (`:app:minifyDebugWithR8`, 2026-12-22): R8 abort "Missing classes detected" tanpa aturan ini. Bertarget (hanya `java.awt`), bukan global. Tidak disentuh.

### 2.5 Re-validasi aturan lama terhadap kode saat ini (HEAD eb97e89)

| Aturan | Verifikasi |
|---|---|
| §5.1 `uniffi.musictoday_core.**` | Paket + `internal interface UniffiLib : Library` (baris 803) cocok; binding 3.454 baris |
| §5.2 Room: 7 entitas + 7 DAO + `**_Impl` | 7 file `*Entity.kt`, 7 interface `*Dao` di `MusicDao.kt`, `entities = [...]` 7 entri di `MusicDatabase.kt` — cocok |
| §5.3 WorkManager: `DownloadWorker`, `Factory`, `MusicTodayApp` | `DownloadWorker` (baris 82), `class Factory` (baris 372) cocok; auto-init `androidx.startup` di-remove di manifest — keep startup tetap terhapus dengan benar |
| §5.4 Media3: service + callback + 5 package | `PlaybackService` + callback `MediaSession.Callback` (baris 275) cocok; app hanya import 8 class Media3 langsung (ExoPlayer, MediaSession, MediaSessionService, MediaController, SessionToken, Player, MediaItem, ForwardingPlayer) — keep 5 package jauh lebih lebar dari pemakaian langsung (§3, kandidat #1) |
| §5.7 ViewModel `ui.**.*ViewModel` | 9 ViewModel cocok polanya |
| §5.8 enum `values()/valueOf()` | `RepeatMode` (PlayerRepository.kt:92) + `SearchFilter` (SearchViewModel.kt:36) — hanya dipakai in-memory, tapi keep murah dan melindungi bila kelak dipersist |
| §5.0 `-keepattributes`, `kotlin.Metadata` | Standar; dipertahankan |
| Tidak ada `@Keep` di kode | grep: 0 — semua perlindungan lewat file ini + consumer rules |

## 3. Keep lebar yang TIDAK dipersempit (kandidat + bukti yang dibutuhkan)

| Kandidat | Ukuran yang ditahan (pre-R8) | Alasan belum dipersempit | Bukti yang dibutuhkan |
|---|---|---|---|
| Media3: 5 package `** { *; }` (§5.4) | 3.081 class / 1.116.756 B kode (14,2% dex) — TERBESAR | ExoPlayer memakai ServiceLoader/refleksi internal untuk renderer/extractor; app hanya import 8 class, tapi rantai internalnya tidak dipetakan di audit ini | `usage.txt` build R8 sukses: persempit ke package yang muncul sebagai dipakai; lalu smoke test §8.2 (playback) |
| WorkManager `androidx.work.**` (§5.3) | 520 class / 157.354 B kode | Work yang sudah di-enqueue tersimpan dengan nama class di DB internal (R10: rename = work hilang diam-diam setelah update/restart) | `usage.txt` + uji restart HP + update dari baseline (PERF-R8-CONFIG §8.2, R10) |
| OkHttp `okhttp3.**` + Okio `okio.**` (§5.5) | gabungan 304.206 B kode | Consumer rules OkHttp sendiri minimal (`okhttp3.pro`: hanya `dontwarn` + `keepnames PublicSuffixDatabase`) — TIDAK menahan class; blanket keep kita yang bekerja | `usage.txt` + smoke test unduhan DownloadWorker |
| JNA `com.sun.jna.**` (§5.1) | 128 class / 69.340 B kode — KECIL | Proxy Library + Structure + Callback via refleksi; biaya kecil, risiko crash-di-start fatal | `usage.txt`; penyempitan ke class JNA yang dipakai binding |
| Coroutines `kotlinx.coroutines.**` + `kotlin.coroutines.**` (§5.8) | 876 class / 235.088 B kode | `Dispatchers.Main` (`viewModelScope` di 9 ViewModel) dimuat via ServiceLoader `MainDispatcherFactory`; status consumer rules `kotlinx-coroutines-android` **tidak terverifikasi** di VM ini (AAR KMP tidak terunduh) | Periksa consumer rules coroutines-android; `usage.txt` |
| Coil `coil3.**` (§5.6) | 415 class / 112.046 B kode | ServiceLoader Decoder/Fetcher/NetworkFetcher (§2.2) | `usage.txt` + pastikan `OkHttpNetworkFetcherServiceLoaderTarget` selamat di dex APK R8 |

## 4. Usulan untuk `app/build.gradle.kts` (TIDAK diedit — pemilik file lain)

1. **Upload `mapping.txt` dari CI** (sudah dicatat R8-VALIDATION.md §4, belum dikerjakan): tanpa itu crash APK R8 tidak bisa di-deobfuscate. Workflow TIDAK boleh disentuh worker ini; koordinator yang menambahkan.
2. **Tidak ada perubahan R8 lain yang diusulkan dari audit ini.** Blok debug (`isMinifyEnabled + isShrinkResources`) sudah benar; release tetap `false` sampai keystore K1–K6 diputuskan Malik — jangan diubah di sini.

## 5. Yang masih butuh CI / perangkat (TIDAK terbukti di sini)

- [ ] Build R8 sukses dengan file ini (CI run berikutnya setelah commit ini; run #15 sedang jalan untuk HEAD lama — JANGAN dipakai sebagai bukti file ini).
- [ ] `usage.txt` dari build itu: (a) TIDAK BOLEH ada `com.musictoday.**` atau `uniffi.musictoday_core.**` yang terbuang; (b) `kotlinx/serialization/*` HARUS hilang dari dex (bukti penghapusan §5.9 bekerja); (c) `coil3.network.okhttp.internal.OkHttpNetworkFetcherServiceLoaderTarget` HARUS ada di dex.
- [ ] Seluruh smoke test PERF-R8-CONFIG.md §8.2 (A–F) pada APK R8, termasuk uji restart HP + update dari baseline (R10).
- [ ] Ukur ulang ukuran dex/APK per ABI setelah perubahan ini (proyeksi: −257 class serialization ≈ −56 KB kode stored, kontribusi terkompresi belum diukur — jangan klaim angka APK sebelum CI).
- [ ] Status consumer rules `kotlinx-coroutines-android` (tidak terverifikasi di VM ini).
