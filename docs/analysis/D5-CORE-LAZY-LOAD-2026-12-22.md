# D5 — Core/JNA Load Timing: Analisis Biaya + Usulan Lazy-Load

- **Worker:** D5 (paket cold start + performa), gelombang 50 agent rebuild MusicToday
- **Tanggal:** 2026-12-22
- **Repo / branch:** `~/workspace/musictoday-rebuild`, `plan/rebuild-2026-12-20`
- **HEAD saat analisis:** lokal `ddfdd51` (GitHub `7e06948` pada penugasan; HEAD bergerak karena 50 agent bekerja paralel — angka baris dikutip dari tree saat analisis, bisa bergeser ±beberapa baris)
- **Sifat dokumen:** ANALISIS + USULAN SAJA. **Tidak ada file produksi yang diubah worker ini.**
  `MusicTodayApp.kt` adalah file D2 — usulan yang menyentuhnya disajikan sebagai diff persis di §6,
  bukan diterapkan. Diff Rust di §7 juga usulan (belum diterapkan, belum diuji).
- **Kompilasi Kotlin hanya bisa dibuktikan CI** (Gradle rusak di VM ini) — tidak ada klaim kompilasi di sini.

Dokumen terkait: `docs/analysis/COLDSTART-RAM.md` (§2.1, §3.1 — alasan init core tetap sinkron),
`docs/analysis/PERF-COLDSTART-PLAN.md` (§5.1, P0-2), `docs/PERF-BUDGET.md` (§2.1),
`docs/analysis/PERF-ABI-SPLIT.md`.

---

## 1. Ringkasan jawaban

**Kapan core dimuat:** sekali, sinkron, di main thread, di `Application.onCreate` —
`MusicTodayApp.createSharedCore()` → `MusicToday.newWithCache(cacheDir)` (baris ~87/193).
Pemuat pertama itulah yang memicu seluruh rantai JNA + `.so` + Rust (lihat §2).

**Berapa biayanya:** belum pernah diukur di perangkat. Satu-satunya angka keras adalah ukuran
`.so` (arm64 saat ini **3.780.896 B, stripped** — turun dari 5.759.288 B belum-strip).
Komponen biaya, dari yang paling mungkin dominan: (a) `dlopen` + relokasi dinamis `.so`
3,78 MB dari storage lambat, (b) bootstrap JNA + **dua kali** `Native.load` (UniFFI
`loadIndirect` ganda) + ~17 panggilan checksum FFI, (c) dua kali `reqwest::Client::build`
(ytapi + Lokal) termasuk init rustls, (d) `FileCache::new` — sepele (satu `mkdir`).
Tidak ada network saat konstruksi. **Tidak ada `JNI_OnLoad` di `musictoday_core`**
(koreksi terhadap asumsi tugas — lihat §3).

**Bisakah ditunda (lazy)?** Ya — dengan satu syarat: **bukan `by lazy`**, melainkan
**async-init di `Dispatchers.IO` + wrapper repository/audio/download yang menunggu core**
(Usulan 1, §6). Alasannya:

- Frame pertama **tidak butuh core sama sekali** (Home menampilkan state Loading statis).
- Data pertama (TTFD) butuh core, tapi `HomeViewModel.init → load()` sudah berjalan async
  dan sudah menampilkan Loading — menunda core hanya memperpanjang Loading, bukan memblokir frame.
- Putar pertama butuh core, tapi tidak terjadi sebelum pengguna mengetuk lagu — jauh setelah start.
- Jebakan yang harus ditutup: `PlaybackService.getEngine` punya fallback `RustAudioSource()`
  yang membangun instance `MusicToday` **kedua** bila `audioSource` belum siap; wrapper yang
  diisi sinkron di `onCreate` menutup jebakan ini, plus fallback itu harus diganti
  `UnavailableAudioSource` (satu baris, §6.4).

**Keputusan go/no-go sudah ada gerbangnya:** `MusicTodayApp.kt` sudah mencatat stempel
`Log.d("ColdStart", "createSharedCore: X ms")` dengan aturan: **bila < 100 ms di HP 2 GB,
async-init TIDAK dikerjakan**. Angka itu belum ada (belum ada batch ukur perangkat).
Usulan 1 baru dieksekusi bila angka itu ≥ 100 ms. Sementara itu, Usulan 2 (lazy `LocalClient`
di Rust, §7) adalah kemenangan murah yang tidak mengubah perilaku Kotlin sama sekali dan
bisa dikerjakan tanpa menunggu angka perangkat — tapi tetap butuh rebuild `.so` + `cargo test`
136/0/20.

---

## 2. Jalur load saat ini — fakta kode

Rantai lengkap, sekali per proses, sinkron di main thread:

```
Application.onCreate()                                    MusicTodayApp.kt (~87-172)
 └─ createSharedCore()                                    MusicTodayApp.kt (~193-208)
     ├─ MusicToday.newWithCache(cacheDir.absolutePath)     binding: constructor new_with_cache
     │   └─ (sentuhan pertama ke UniffiLib.INSTANCE)       musictoday_core.kt:804-835, 1593-1596
     │       ├─ JNA bootstrap: Native.<clinit> + muat libjnidispatch.so (AAR JNA 5.17.0)
     │       ├─ loadIndirect<IntegrityCheckingUniffiLib>   Native.load #1 + checksum ~17 fn
     │       ├─ loadIndirect<UniffiLib>                    Native.load #2 (dlopen kedua = handle cache OS)
     │       └─ dlopen libmusictoday_core.so (3,78 MB arm64, stripped) + relokasi
     │   └─ Rust: MusicToday::new_with_cache              core/src/bridge.rs:72-79
     │       ├─ YtapiClient::new()                         core/src/api.rs:94-96 → with_base
     │       │   ├─ reqwest Client::builder().build() #1   api.rs:112-116
     │       │   └─ LocalClient::new()                     api.rs:125 → local.rs:120-146
     │       │       └─ reqwest Client::builder().build() #2 (client Lokal kedua!)
     │       ├─ FileCache::new(cache_dir)                  core/src/cache.rs:20-33 (create_dir_all)
     │       └─ .with_fallback()                           flag bool, tanpa biaya
     └─ (bila newWithCache gagal) fallback MusicToday()    MusicTodayApp.kt (~197) — jalur gagal saja
```

Bukti per langkah (semua diverifikasi dengan membaca sumber, bukan asumsi):

| # | Langkah | Bukti |
|---|---|---|
| 1 | Load terjadi di `onCreate`, sinkron, main thread | `MusicTodayApp.kt` — `coreFactory?.invoke(this) ?: createSharedCore()` di dalam `onCreate`; komentar di file yang sama menyebutnya eksplisit "satu-satunya pekerjaan berat di sini dan ia BLOCKING di main thread" |
| 2 | Sentuhan pertama ke binding = konstruktor `MusicToday` | `musictoday_core.kt:1593-1596` — `constructor()` memanggil `UniffiLib.INSTANCE.uniffi_musictoday_core_fn_constructor_musictoday_new(...)`; `UniffiLib.INSTANCE` adalah `by lazy` (baris 804) |
| 3 | Double `loadIndirect` | `musictoday_core.kt:818-831` — komentar UniFFI: tidak bisa cast proxy `IntegrityCheckingUniffiLib` ke `UniffiLib`, jadi `Native.load` dipanggil dua kali; komentar menyebut "~50ms" di Mac M1 (bukan perangkat) |
| 4 | Checksum FFI ~17 panggilan | `musictoday_core.kt:1049-1061` — `uniffiCheckApiChecksums` memanggil satu `checksum_*` per method/constructor (14 method + 2 constructor + contract version) |
| 5 | Rust membangun DUA client reqwest | `bridge.rs:72-79` → `api.rs:94-129`: `YtapiClient::new()` lalu `LocalClient::new()?` di `with_base` (baris 125) |
| 6 | `FileCache::new` = `create_dir_all` saja | `cache.rs:26-33` — tidak ada scan direktori, tidak ada eviksi saat konstruksi (eviksi hanya di `put`) |
| 7 | **Tidak ada network saat konstruksi** | `bridge.rs:57` — komentar "No network access happens here"; `Client::build()` hanya menyiapkan pool kosong |
| 8 | `.so` arm64 saat ini 3.780.896 B, stripped | `ls -l core/jniLibs/arm64-v8a/` + `file` (12 Des 21 23:12 WIB). Dulu 5.759.288 B belum-strip (`docs/PERF-BUDGET.md` §2.1); `strip = true` di `core/Cargo.toml` `[profile.release]` sudah diterapkan + `.so` sudah di-rebuild |

### 2.1 Yang TIDAK terjadi di jalur ini (kabar baik)

- Room **tidak** dibangun di `onCreate`. `workManagerConfiguration` hanya dievaluasi saat
  `WorkManager.getInstance()` pertama (jalur enqueue unduhan, `DownloadWorker.kt:362`).
- Tidak ada pemanggilan `home()`/`search()`/`audio()` sinkron di start — semua lewat
  `Dispatchers.IO` (`MusicRepository.kt:218` dst: `withContext(Dispatchers.IO) { bridge.home() }`).
- `PlaybackService` **tidak** di-start sebelum frame pertama (sudah ditunda ke `LaunchedEffect`
  + `withFrameNanos`, `MainActivity.kt` ~156); `MediaController` hanya saat lagu pertama dibuka.

---

## 3. Koreksi: tidak ada `JNI_OnLoad` di `musictoday_core`

Tugas menyebut "load .so, JNI_OnLoad, inisialisasi reqwest/client". Setelah grep seluruh
`core/` dan `app/`:

- **Tidak ada `JNI_OnLoad` di crate Rust ini.** `core/src/lib.rs` hanya berisi
  `uniffi::setup_scaffolding!()` — UniFFI mengekspor simbol C biasa (`extern "C"`),
  bukan JNI. Tidak ada `#[no_mangle] extern fn JNI_OnLoad`, tidak ada kode JNI di Rust.
- Satu-satunya `JNI_OnLoad` dalam rantai ini adalah milik **`libjnidispatch.so` JNA**
  (library dispatch JNA sendiri, dibundel AAR `net.java.dev.jna:jna:5.17.0@aar`).
  Itulah yang SIGSEGV di Android 15 page-size 16 KB pada JNA 5.16.0 (issue #1647) dan
  sudah diperbaiki dengan bump ke 5.17.0 (`app/build.gradle.kts:167-173`).
- Konsekuensi untuk analisis biaya: tidak ada biaya init JNI dari sisi Rust; biaya load
  `.so` murni `dlopen` + relokasi + konstruktor statis Rust (`ring` CPU-feature detection
  sekali per proses, dan init lazy internal reqwest/rustls — semuanya terjadi di dalam
  `Client::build()` / panggilan FFI pertama, bukan di `JNI_OnLoad`).

---

## 4. Analisis biaya per komponen

Tidak ada satu pun komponen di bawah ini yang sudah diukur di perangkat — statusnya
ditandai jujur. Urutan = dugaan dominansi, untuk diverifikasi lewat stempel `Log.d`
yang sudah ada + pemecahan stempel per sub-langkah (lihat §10).

| Komponen | Apa yang terjadi | Perkiraan biaya | Status bukti |
|---|---|---|---|
| `dlopen` + relokasi `libmusictoday_core.so` (3,78 MB arm64) | Page-in dari storage (eMMC/UFS lambat), relokasi dinamis atas `.text` 2,40 MB + `.eh_frame`/`.gcc_except_table` ~604 KB | Paling besar; skala dengan ukuran `.so` + kecepatan storage | **Ukuran terukur** (3.780.896 B, stripped). Waktu load **belum diukur** |
| Bootstrap JNA + `libjnidispatch.so` | `Native.<clinit>`, muat dispatch lib JNA, `JNI_OnLoad`-nya | Sekali per proses; kecil–sedang | Belum diukur |
| Double `Native.load` + proxy JNA + 17 checksum FFI | Dua kali pembuatan proxy JNA + symbol lookup ±40 fungsi + 17 round-trip FFI checksum | Puluhan ms (komentar UniFFI: ~50 ms untuk SATU `loadIndirect` di Mac M1; SoC entry-level ARM hampir pasti lebih besar) | **Belum diukur di ARM**; angka M1 bukan bukti perangkat |
| `reqwest Client::build` × 2 | Pool koneksi (kosong), `rustls::ClientConfig` (tambah ~140 root webpki ke `RootCertStore` + probe native roots via openssl-probe — di Android stok praktis tidak menemukan store, lihat komentar `core/Cargo.toml`), init `ring` | Kecil per client (kemungkinan satu digit ms), tapi dibayar 2× tanpa alasan — client Lokal hanya dipakai bila ytapi gagal | Belum diukur; **yang pasti: 2× lipat dan separuhnya sia-sia di jalur sukses** |
| `FileCache::new` | `create_dir_all` (satu syscall, direktori biasanya sudah ada) | < 1 ms | Sepele, dari kode |
| Konstruksi objek UniFFI | Satu panggilan FFI `new_with_cache` + alokasi `RustBuffer` | < 1 ms | Sepele, dari kode |
| Fallback `MusicToday()` | Hanya bila `newWithCache` gagal; `.so` sudah termuat, hanya `Client::build` × 2 lagi | Tidak memperlambat start normal | Dari kode |

**Total `createSharedCore` di perangkat: TIDAK DIKETAHUI.** Stempel sementara
`Log.d("ColdStart", "createSharedCore: X ms")` di `MusicTodayApp.kt` sudah dipasang
untuk batch ukur (dihapus sebelum rilis, per komentar di sana) — angka itulah gerbang
keputusan §1. Jangan klaim angka sebelum batch ukur itu ada.

---

## 5. Kapan core pertama kali DIBUTUHKAN (bukan dimuat)

| Momen | Butuh core? | Bukti |
|---|---|---|
| Frame pertama (TTID) | **Tidak.** Home tampil dengan state `Loading` statis; tidak ada pemanggilan bridge sebelum/setelah frame pertama yang menahan gambar | `HomeViewModel` state awal `Loading`; `MainActivity` tidak memanggil repository saat komposisi |
| Data pertama (TTFD) | **Ya, segera setelah komposisi pertama.** `HomeViewModel.init → load()` → 3 request paralel `home()` + `explore()` + `charts()` di `viewModelScope` | `HomeViewModel.kt` (`init { load() }`, `load()` ~baris 95-130) |
| Putar pertama (tap lagu) | **Ya, tapi jauh setelah start.** `PlayerRepository` → `audioSource.getAudio(id)` → `core.audio(id)`; tidak ada pemanggilan core saat `getEngine` dibangun | `PlayerRepository.kt:373,414,417`; `RustAudioSource.kt:83-96` |
| Unduhan pertama | **Ya, di background thread.** `DownloadWorker.doWork` → `getDownloadUrl` | `DownloadWorker.kt:46,59` |
| Banner "Mode cadangan" | **Ya, setelah `home()` pertama.** `HomeViewModel.load()` membaca `repository.isFallbackActive()` → `bridge.fallbackActive()` | `HomeViewModel.kt` (~baris 140); `RustMusicRepository.kt:258` |

**Implikasi:** memindahkan load core dari `onCreate` ke background TIDAK merusak frame
pertama (frame pertama memang tidak butuh core) dan TIDAK merusak TTFD secara struktural
(Home sudah dalam keadaan Loading; yang berubah hanya *kapan* request `home()` bisa
dimulai — lihat §6.5 untuk kuantifikasi). Satu-satunya momen yang sensitif adalah bila
pengguna mengetuk lagu dalam <1 detik setelah buka aplikasi — saat itu core mungkin belum
siap; wrapper di §6 menanganinya dengan menunggu (bukan crash, bukan core kedua).

---

## 6. Usulan 1 (utama): async-init core + wrapper yang menunggu core

### 6.1 Prinsip

- `onCreate` tetap mengisi `musicRepository` / `audioSource` / `downloadUrlProvider`
  **secara sinkron** (kontrak `lateinit` + `MainActivity`/`NavGraph` tidak berubah),
  tapi yang diisi adalah **wrapper** yang menunda pemakaian core sampai core siap.
- Core dibangun di `Dispatchers.IO` segera di `onCreate` (head start sebelum komposisi
  pertama), hasilnya disimpan di satu `Deferred<MusicToday?>` bersama.
- Mode terdegradasi dipertahankan: bila core gagal total, `await()` melempar
  `IllegalStateException(CORE_UNAVAILABLE_MESSAGE)` — pesan dan perilaku yang sama
  seperti `Unavailable*` hari ini, hanya waktunya bergeser dari "saat `onCreate`"
  ke "saat pemanggilan pertama".

### 6.2 File baru (tanpa konflik — file baru, bukan edit): `CoreHolder` + 3 wrapper

```kotlin
// FILE BARU: app/src/main/java/com/musictoday/CoreHolder.kt
package com.musictoday

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import uniffi.musictoday_core.MusicToday

/**
 * D5 (usulan, belum diimplementasi): satu Deferred untuk instance MusicToday bersama.
 * Dibangun di Dispatchers.IO segera di Application.onCreate — JNA load .so +
 * YtapiClient::new() + FileCache::new() keluar dari main thread.
 * Logika konstruksi (newWithCache → fallback MusicToday() → null) SAMA PERSIS
 * dengan MusicTodayApp.createSharedCore() hari ini; hanya tempat eksekusinya pindah.
 */
class CoreHolder(
    scope: CoroutineScope,
    private val context: Context,
    private val coreFactory: ((Context) -> MusicToday)?,
) {
    private val deferred: Deferred<MusicToday?> = scope.async(Dispatchers.IO) {
        try {
            coreFactory?.invoke(context) ?: createSharedCore(context)
        } catch (e: Throwable) {
            android.util.Log.e("MusicTodayApp", "Core gagal dibuat — mode terdegradasi", e)
            null
        }
    }

    /** Suspend: dipakai repository (sudah di Dispatchers.IO). */
    suspend fun await(): MusicToday =
        deferred.await() ?: throw IllegalStateException(CORE_UNAVAILABLE_MESSAGE)

    /** Null bila core gagal dibuat (mode terdegradasi); tidak melempar. */
    suspend fun awaitOrNull(): MusicToday? = deferred.await()

    /** Blocking: dipakai AudioSource/DownloadUrlProvider — kontrak keduanya
     *  SUDAH "blocking, jangan pernah dari main thread" (AudioSource.kt butir 6;
     *  DownloadWorker.doWork berjalan di background thread). */
    fun awaitBlocking(): MusicToday = runBlocking { await() }

    /** Non-blocking, untuk isFallbackActive(): null/false bila core belum siap. */
    fun peek(): MusicToday? = if (deferred.isCompleted) deferred.getCompleted() else null

    private fun createSharedCore(context: Context): MusicToday? {
        // Pindahkan isi MusicTodayApp.createSharedCore() ke sini tanpa perubahan logika.
        return try {
            MusicToday.newWithCache(context.cacheDir.absolutePath)
        } catch (e: Throwable) {
            android.util.Log.w("MusicTodayApp", "newWithCache gagal — coba tanpa cache", e)
            try {
                MusicToday()
            } catch (e2: Throwable) {
                android.util.Log.e("MusicTodayApp", "MusicToday() juga gagal", e2)
                null
            }
        }
    }
}
```

```kotlin
// FILE BARU (sketsa): wrapper repository — satu pola untuk ketiga konsumen.
class DeferredMusicRepository(private val holder: CoreHolder) : MusicRepository {
    override suspend fun home(): HomeResponse =
        withContext(Dispatchers.IO) { holder.await().home() }
    // ... pola sama untuk explore/charts/search/audio/album/artist/playlist/moods/mood/lyrics
    override fun isFallbackActive(): Boolean = holder.peek()?.fallbackActive() ?: false
}

class DeferredAudioSource(private val holder: CoreHolder) : AudioSource {
    override fun getAudio(id: String): StreamInfo {
        val core = holder.awaitBlocking()
        return RustAudioSource(core).getAudio(id)   // mapping + IOException tetap di RustAudioSource
    }
}

class DeferredDownloadUrlProvider(private val holder: CoreHolder) : DownloadUrlProvider {
    override fun getDownloadUrl(songId: String): String =
        RustDownloadUrlProvider(holder.awaitBlocking()).getDownloadUrl(songId)
    override fun getDownloadUrlWithExtension(songId: String): Pair<String, String> =
        RustDownloadUrlProvider(holder.awaitBlocking()).getDownloadUrlWithExtension(songId)
}
```

Catatan: `RustAudioSource(core)` / `RustDownloadUrlProvider(core)` per panggilan hanyalah
pembungkus murah (menyimpan referensi); tidak ada `MusicToday()` baru, tidak ada load `.so`
baru. Alternatif yang sedikit lebih hemat: cache delegate di holder setelah core siap —
opsional, bukan keharusan.

### 6.3 Diff minimal ke `MusicTodayApp.kt` (FILE D2 — DIFF INI UNTUK D2/KOORDINATOR, JANGAN DIAPLIKASIKAN WORKER INI)

```diff
 // onCreate(): ganti blok createSharedCore() sinkron dengan:
-        val coreInitStartMs = SystemClock.elapsedRealtime()
-        val core: MusicToday? = try {
-            coreFactory?.invoke(this) ?: createSharedCore()
-        } catch (e: Throwable) { ... null }
-        sharedCore = core
-        isCoreAvailable = core != null
-        Log.d("ColdStart", "createSharedCore: ${...} ms")
-        if (core != null) {
-            musicRepository = RustMusicRepository(core)
-            audioSource = RustAudioSource(core)
-            downloadUrlProvider = RustDownloadUrlProvider(core)
-        } else {
-            musicRepository = UnavailableMusicRepository
-            audioSource = UnavailableAudioSource
-            downloadUrlProvider = UnavailableDownloadUrlProvider
-        }
+        // D5: init core pindah ke Dispatchers.IO; konsumen diisi wrapper sinkron.
+        val holder = CoreHolder(applicationScope, this, coreFactory)
+        coreHolder = holder
+        musicRepository = DeferredMusicRepository(holder)
+        audioSource = DeferredAudioSource(holder)
+        downloadUrlProvider = DeferredDownloadUrlProvider(holder)
+        // sharedCore/isCoreAvailable diisi saat holder selesai (lihat §6.6):
+        applicationScope.launch {
+            val core = holder.peekOrAwaitNull()
+            sharedCore = core
+            isCoreAvailable = core != null
+        }
         PlaybackService.audioSourceFactory = { audioSource }
```

`applicationScope` = `CoroutineScope(SupervisorJob() + Dispatchers.Default)` milik Application
(dibatalkan di `onTerminate` — tidak relevan di produksi, tapi benar secara lifecycle).
`createSharedCore()` lama dihapus dari `MusicTodayApp` (pindah ke `CoreHolder`).

### 6.4 Perubahan pendukung wajib (di luar `MusicTodayApp.kt`)

| File | Perubahan | Alasan |
|---|---|---|
| `player/PlaybackService.kt` (`getEngine`, ~baris 177-180) | Fallback `?: com.musictoday.rust.RustAudioSource()` → `?: com.musictoday.UnavailableAudioSource` | Hari ini fallback itu tidak pernah tercapai di produksi (factory selalu terpasang + `audioSource` lateinit terisi). Dengan wrapper, `app?.audioSource` selalu non-null sejak `onCreate`, jadi fallback tetap tidak tercapai — tapi bila suatu hari tercapai (mis. `getEngine` dipanggil sebelum `onCreate`), fallback lama akan membangun instance `MusicToday` **kedua** (load `.so` sudah terjadi, tapi pool reqwest + flag fallback kedua — melanggar invarian satu-core F1/F4). Satu baris ini membuat core-kedua mustahil secara konstruksi. |
| — (tidak ada) | `MainActivity.kt`, `NavGraph.kt` | Tidak berubah: `musicRepository`/`playerRepository` tetap non-null dan terisi sinkron di komposisi pertama |
| — (tidak ada) | `workManagerConfiguration` getter | Tidak berubah: `downloadUrlProvider` tetap terisi sinkron (wrapper); `WorkManager.getInstance()` pertama tetap setelah `onCreate` |

### 6.5 Dampak yang diharapkan (perkiraan, bukan janji angka)

- **TTID turun sebesar biaya `createSharedCore`** (yang hari ini blocking di main thread
  sebelum `setContent`): itulah seluruh tujuan. Besarnya = angka `Log.d` yang belum ada.
- **TTFD: tidak memburuk secara material.** Request `home()` pertama dimulai setelah
  (a) komposisi pertama + (b) core siap. Core mulai dibangun di `onCreate`, sebelum
  `setContent`; `HomeViewModel.load()` baru mulai setelah komposisi pertama. Jadi
  core punya head start sepanjang `onCreate → setContent → komposisi pertama → ViewModel.init`.
  TTFD hanya bertambah bila core belum siap saat `home()` dipanggil — yaitu sebesar
  `max(0, coreSiap − homeDimulai)`. Di perangkat lambat, yang bertambah adalah durasi
  state Loading (yang memang sudah ada), bukan frame yang terblokir.
- **Tap→putar pertama:** bila pengguna mengetuk lagu sebelum core siap, `getAudio`
  menunggu core (ratusan ms, sekali saja) lalu berjalan normal. Setelah core siap,
  tidak ada overhead per panggilan (wrapper hanya satu `await()` yang langsung kembali;
  `Deferred.await()` pada deferred yang selesai = tanpa suspensi).

### 6.6 Risiko + mitigasi

| Risiko | Penjelasan | Mitigasi |
|---|---|---|
| Mode terdegradasi terlambat diketahui | Hari ini `isCoreAvailable=false` diketahui di `onCreate`; setelah async, kegagalan core baru diketahui saat pemanggilan pertama. UI tidak punya sinyal "core mati" sebelum itu | Bukan masalah praktis: sebelum pemanggilan pertama, UI menampilkan Loading (Home) — sama seperti saat core sehat tapi jaringan lambat. Saat `home()` melempar `IllegalStateException`, `HomeViewModel` sudah memetakan ke state Error + tombol coba lagi. `isCoreAvailable` tetap diisi async (diff §6.3) untuk telemetri/tes |
| Tes `SharedCoreWiringTest` / `CoreUnavailableTest` berasumsi sinkron | Keduanya membaca `app.sharedCore` / `app.isCoreAvailable` langsung setelah `onCreate` | Tes harus menunggu kesiapan holder (mis. `runBlocking { holder.awaitOrNull() }` / IdlingResource). Ini perubahan tes yang sah (menyesuaikan kontrak baru), bukan pelemahan — assertion tetap sama, hanya titik tunggunya bergeser. `coreFactory` seam tetap berlaku (dipanggil di dalam blok IO holder; fake `MusicToday(NoPointer)` tidak menyentuh native, aman di thread mana pun) |
| `runBlocking` di wrapper sync | `awaitBlocking()` memblokir thread pemanggil sampai core siap | Diizinkan kontrak: `AudioSource.getAudio` butir 6 sudah "blocking, jangan pernah dari main thread"; `DownloadWorker.doWork` di background thread. Bila ada pemanggil baru dari main thread di masa depan, ia sudah melanggar kontrak yang ada — bukan regresi usulan ini |
| Double-core via jalur lain | `RustMusicRepository()` / `RustAudioSource()` / `RustDownloadUrlProvider()` masih punya default `MusicToday()` di konstruktor (dipakai tes + fallback `getEngine`) | §6.4 menutup jalur produksi (`getEngine`). Default konstruktor tetap ada untuk tes; tambahkan komentar "jangan dipakai di produksi" bila koordinator setuju. Invarian satu-core tetap dijaga oleh fakta bahwa produksi selalu melewati holder |
| Core gagal di tengah proses (bukan saat start) | Di luar cakupan: core yang sudah berhasil dibuat tidak tiba-tiba hilang | Tidak berubah dari hari ini |

### 6.7 Gerbang go/no-go (sudah diputuskan di `MusicTodayApp.kt`, ditegaskan lagi)

1. Jalankan batch ukur (§5.4 `COLDSTART-RAM.md`): baca `Log.d("ColdStart", "createSharedCore: X ms")`
   di HP RAM 2 GB.
2. **X < 100 ms → JANGAN kerjakan Usulan 1.** Kompleksitas tidak sebanding; dokumen ini ditutup
   sebagai "diukur, tidak perlu".
3. **X ≥ 100 ms → kerjakan Usulan 1**, lalu ukur ulang TTID/TTFD A/B + tap→putar pertama
   sebelum menyatakan berhasil.

---

## 7. Usulan 2 (murah, tanpa ubah Kotlin): lazy `LocalClient` di Rust

**Temuan:** setiap start membangun **dua** client reqwest — `YtapiClient` (primer) dan
`LocalClient` (cadangan Innertube) — padahal `LocalClient` hanya dipakai bila request ytapi
gagal dengan error yang layak difallback (`api.rs:351,383,415`, hanya 3 call site).
Di jalur sukses (mayoritas start), biaya `Client::build` kedua + init rustls keduanya
dibayar tanpa pernah dipakai.

**Usulan:** jadikan `LocalClient` malas dibangun — `Option<LocalClient>` yang diisi saat
fallback pertama kali dibutuhkan. Signature FFI tidak berubah (tidak ada perubahan binding
Kotlin, tidak ada perubahan `.so` dari sisi interface) — tapi `.so` tetap harus di-rebuild
+ di-stage ulang seperti biasa, dan `cargo test` harus tetap 136/0/20.

```diff
 // core/src/api.rs
 pub struct YtapiClient {
     ...
-    local: LocalClient,
+    /// D5: dibangun malas — hanya saat fallback pertama dibutuhkan (api.rs:351/383/415).
+    /// Menghemat 1x reqwest Client::build + init rustls di setiap start.
+    local: Option<LocalClient>,
     ...
 }

     pub fn with_base(base_url: &str) -> Result<Self> {
         ...
         Ok(Self {
             ...
-            local: LocalClient::new()?,
+            local: None,
             fallback: false,
             ...
         })
     }

     pub fn with_local_client(mut self, local: LocalClient) -> Self {
-        self.local = local;
+        self.local = Some(local);
         self
     }
+
+    /// Ambil (atau bangun) client Lokal. Gagal membangun = error Network
+    /// (bukan panic): fallback yang gagal membangun sama saja dengan
+    /// fallback yang gagal request — error primer dikembalikan pemanggil.
+    fn local_client(&mut self) -> Result<&LocalClient, Error> {
+        if self.local.is_none() {
+            self.local = Some(LocalClient::new()?);
+        }
+        Ok(self.local.as_ref().unwrap())
+    }
```

Tiga call site berubah dari `self.local.<m>` menjadi `self.local_client()?.<m>`
(`api.rs:351` `home`, `:383` `search`, `:415` `audio`). Perhatian: `local_client`
butuh `&mut self` — periksa apakah `home`/`search`/`audio` mengambil `&self` atau
`&mut self` saat implementasi; bila `&self`, pakai `std::sync::OnceLock<LocalClient>`
sebagai gantinya (sekali init, thread-safe, tanpa `&mut`):

```rust
// Alternatif bila metode-metode itu &self (lebih mungkin):
local: std::sync::OnceLock<LocalClient>,
fn local_client(&self) -> Result<&LocalClient, Error> {
    self.local.get_or_try_init(LocalClient::new)
}
```

(`OnceLock::get_or_try_init` stabil sejak Rust 1.70; cek versi toolchain di `core/` bila
memakai bentuk ini.)

**Yang tidak berubah:** `YtapiClient::new()` tetap `Result` (build client ytapi bisa gagal);
`with_local_client` tetap ada untuk tes (`local_fallback.rs`, `fallback_flag.rs`,
`fallback_domain.rs` memakai seam ini — tidak ada perubahan tes yang dibutuhkan);
perilaku fallback identik (client dibangun paling lambat di fallback pertama, di thread
IO yang memang sedang melakukan request jaringan yang gagal — tidak ada penundaan yang
terlihat pengguna).

**Risiko:** kecil. Satu-satunya perilaku baru: bila `LocalClient::new()` gagal (build
reqwest gagal — praktis hanya kehabisan memori / TLS init gagal), error itu kini muncul
di fallback pertama, bukan di start. Dampaknya sama dengan hari ini bila build gagal di
start (konstruksi `MusicToday` gagal → mode terdegradasi) — hanya waktunya bergeser ke
momen fallback; dan di momen itu error primer ytapi sudah ada, jadi pengguna tidak
kehilangan apa pun yang hari ini berhasil.

---

## 8. Yang DITOLAK / jangan dilakukan

| Opsi | Alasan ditolak |
|---|---|
| `by lazy` untuk `sharedCore` | Sudah ditolak di `COLDSTART-RAM.md` §3.1 butir 1: hanya memindahkan blokir yang sama ke komposisi pertama (saat `musicRepository` pertama dibaca), tanpa keuntungan, plus risiko crash `lateinit` dan core kedua via fallback `getEngine`. Usulan 1 (§6) adalah bentuk yang benar dari ide yang sama. |
| Patch binding hasil generate untuk single `loadIndirect` | `musictoday_core.kt` adalah output `uniffi-bindgen` — patch manual akan tertimpa regenerasi. Double-load adalah perilaku UniFFI 0.29 untuk interface besar; menghilangkannya butuh bump/downgrade UniFFI atau opsi generator (bila ada) — pekerjaan agen bridge, bukan D5, dan keuntungannya (~puluhan ms, belum diukur) lebih kecil dari Usulan 1. |
| Preload `.so` lebih awal (mis. di `ContentProvider` / `attachBaseContext`) | Hanya memindahkan biaya ke tempat yang lebih awal; TTID tidak membaik. |
| Menunda core sampai tap putar pertama | Merusak TTFD: `home()` butuh core segera setelah komposisi pertama. Penundaan maksimal yang aman adalah "sampai setelah frame pertama", bukan "sampai dibutuhkan pengguna" — dan itulah tepatnya yang dilakukan Usulan 1 (init dimulai di `onCreate`, hanya tidak blocking). |

---

## 9. Yang masih butuh perangkat untuk membuktikan

1. **Angka `createSharedCore` (ms) di HP RAM 2 GB** — stempel `Log.d("ColdStart", ...)`
   sudah ada di `MusicTodayApp.kt`; butuh batch ukur APK (rencana `PERF-COLDSTART-PLAN.md`
   §5.4). Ini gerbang go/no-go Usulan 1.
2. **Pemecahan biaya per sub-langkah** (bila angka total ≥ 100 ms): stempel tambahan
   sementara di sekitar `Native.load` pertama vs `newWithCache` vs `Client::build` —
   untuk memastikan yang dominan memang `.so`/JNA, bukan reqwest. Tanpa ini, Usulan 2
   tidak bisa diklaim menghemat angka tertentu.
3. **TTID/TTFD A/B + tap→putar pertama** setelah Usulan 1 (bila dikerjakan):
   `adb shell am start -W`, `reportFullyDrawn` (sudah ada per `COLDSTART-RAM.md` §8),
   dan stopwatch tap→audio pertama.
4. **Tidak ada klaim di dokumen ini yang membutuhkan perangkat selain di atas.**
   Semua angka lain (ukuran `.so`, jumlah client, jumlah checksum) adalah fakta kode/repo.

## 10. Yang masih terbuka

- [ ] Angka `createSharedCore` di HP 2 GB (gerbang §6.7) — belum ada; batch ukur milik
      rencana P4, bukan worker ini.
- [ ] Keputusan koordinator/D2: eksekusi Usulan 1 (menyentuh `MusicTodayApp.kt` milik D2,
      `PlaybackService.kt` §6.4, dan 2 file tes) — D5 hanya mengusulkan.
- [ ] Eksekusi Usulan 2: siapa yang mengerjakan + rebuild `.so` + `cargo test` 136/0/20
      sebagai gerbang. Perlu dipastikan dulu apakah metode `home`/`search`/`audio` di
      `api.rs` memakai `&self` (→ `OnceLock`) atau `&mut self` (→ `Option` + `local_client(&mut self)`).
- [ ] Apakah `LocalClient::new()` yang malas akan mengubah perilaku tes mock yang
      mengandalkan kegagalan konstruksi di `YtapiClient::new()` — perlu grep tes saat
      implementasi (tidak ada dalam cakupan analisis ini).
- [ ] CI run #15 sedang berjalan saat analisis ini ditulis — tidak disentuh; tidak ada
      komit yang bergantung pada hasilnya.
