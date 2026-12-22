# Audit ukuran Kotlin stdlib + coroutines di APK v3 (worker B8)

- Tanggal: 2026-12-22, ~12:40 WIB
- APK: `~/workspace/musictoday-apk/v3/` — `app-arm64-v8a-debug.apk`
  (11.085.727 B), `app-armeabi-v7a-debug.apk` (9.669.005 B)
- HEAD lokal saat audit: `86d7dc8` (tugas menyebut `eb97e89`; repo sudah
  maju oleh worker lain — tidak relevan untuk pengukuran, APK v3 tidak berubah)
- Versi dari `app/build.gradle.kts` + root `build.gradle.kts`:
  Kotlin **2.1.0**, `kotlinx-coroutines-core/android` **1.9.0**,
  R8 minify + shrinkResources aktif di debug.
- CI run #15 sedang jalan — **tidak disentuh**; tidak ada perubahan
  kompilasi yang bisa dibuktikan lokal (Gradle rusak di VM ini).

## 1. Cara ukur (reprodusibel)

Parser DEX Python tulis-sendiri (`/tmp/b8/dexstats.py`, scratch — bukan
bagian repo): parse header, string/type/method/field/class_defs, lalu
untuk tiap kelas jumlahkan `insns_size * 2` dari `code_item` setiap
method (= **byte kode**), plus `class_data`.

Estimasi jejak dex per paket:

```
est_dex = byte_kode + class_data + 8B/method_id + 8B/field_id
        + 4B/type_id + string (deskriptor kelas + nama method/field)
        + 8B/method (bagian proto_ids)
```

Sisa yang tidak teratribusi (6.587.163 B) = annotations, debug info
(`DEBUG_INFO` ~3,4 MB hanya di build debug, per audit sebelumnya),
header, dan overhead string pool. Estimasi terkompresi = `est_dex × 0,430`
(rasio kompresi dex v3 terukur, lihat §2) — **perkiraan**, bukan angka
pasti, karena rasio kompresi berbeda per konten.

Verifikasi silang:

- `md5sum` dex arm64 vs armv7 **identik** (`classes.dex`
  `e1e8fe89…`, `classes2.dex` `52066e85…`) — satu pengukuran berlaku
  untuk kedua ABI.
- 0 kelas duplikat antar dex (`classes.dex` 10.432 kelas,
  `classes2.dex` 1.994 kelas, total 12.426).
- Total byte kode seluruh paket: 4.009.140 B.

## 2. Angka utama (APK v3)

| Paket | Kelas | Method | Byte kode | Est. dex (uncomp.) | Est. terkompresi* | % dex uncomp. |
|---|---|---|---|---|---|---|
| `kotlin.*` (stdlib) | 401 | 2.145 | 82.196 | 190.781 | ~82.072 | 1,25% |
| `kotlinx.coroutines*` | 885 | 4.791 | 221.080 | 503.735 | ~216.702 | 3,30% |
| `kotlinx.serialization*` | 256 | 1.638 | 53.640 | 139.018 | ~59.804 | 0,91% |
| **kotlin + kotlinx total** | **1.542** | **8.574** | **356.916** | **833.534** | **~358.578** | **5,46%** |

\* memakai rasio kompresi dex 0,430.

Konteks APK:

- Dex v3: uncompressed 15.255.144 B, compressed **6.562.603 B**
  (rasio 0,430). **Koreksi baseline tugas:** angka "dex 13.255.134 B
  terkompresi" di tugas berasal dari audit lama 11-dex pra-R8
  (`DEX-AUDIT-GILA.md`); dex v3 sudah jauh lebih kecil karena R8.
- Kotlin + kotlinx ≈ **3,23% APK arm64** (358.578 / 11.085.727),
  ≈ 3,71% APK armv7. Terhadap target Malik ≤5 MB per ABI:
  stdlib + coroutines saja ≈ 0,29 MB terkompresi — **bukan penghalang
  target**; sisa dex (~6,2 MB terkompresi) didominasi Compose +
  Media3 + OkHttp/Okio + Guava + WorkManager.
- R8 sudah memangkas stdlib sangat jauh: stdlib penuh ~1,3 MB jar
  menjadi 82.196 B byte kode yang tersisa (yang terjangkau saja).

### Rincian per subpaket (byte kode)

Stdlib terbesar: `kotlin.collections` 22.044, `kotlin.text` 12.188,
`kotlin.collections.builders` 9.902, `kotlin.time` 7.662,
`kotlin.jvm.internal` 7.470, `kotlin` (top-level) 6.630,
`kotlin.sequences` 3.530, `kotlin.coroutines` 2.982,
`kotlin.ranges` 2.556. `kotlin.reflect` hanya **18 kelas antarmuka
(272 B kode)** — artefak `kotlin-reflect` penuh **tidak** ada.

Coroutines terbesar: `channels` 58.942 (129 kelas),
`flow` 57.136 (299 kelas), `kotlinx.coroutines` (inti) 37.374,
`internal` 21.092, `flow.internal` 10.516, `debug.internal` 10.038,
`scheduling` 8.828, `selects` 6.000, `sync` 5.872, `android` 1.794
(10 kelas, `Dispatchers.Main` — dipakai `viewModelScope`),
`future` 1.322, `intrinsics` 1.016, `stream` 424, `time` 330,
`debug` 396.

## 3. Duplikasi stdlib: TIDAK ADA

- `META-INF/` APK hanya memuat **satu** `kotlin-stdlib.kotlin_module`
  (349 B); tidak ada `kotlin-stdlib-jdk7/8.kotlin_module`.
- 0 kelas duplikat antar dex.
- Sisa kelas bernama jdk7/jdk8 di dex hanya **6 kelas, ~492 B kode**,
  semuanya internal stdlib yang sudah digabung sejak Kotlin 1.8
  (bukan artefak terpisah):
  `kotlin.internal.jdk7.JDK7PlatformImplementations(+$ReflectSdkVersion)`,
  `kotlin.internal.jdk8.JDK8PlatformImplementations(+$ReflectSdkVersion)`,
  `kotlin.jdk7.AutoCloseableKt`, `kotlin.random.jdk8.PlatformThreadLocalRandom`.
- `kotlinx-coroutines-test` **tidak** ada di dex main (hanya
  `testImplementation`, benar).
- Kesimpulan: tidak ada `exclude` dependensi stdlib/coroutines yang
  bisa dihapus — tidak ada yang ganda.

## 4. Modul coroutines tak terpakai? Hampir semuanya terjangkau library

Pemakaian di `app/src/main` (40 file `.kt`, grep import):

- Dipakai aplikasi: `launch` (10 file), `flow/StateFlow/
  MutableStateFlow/asStateFlow` (10), `Dispatchers` (10),
  `SupervisorJob`, `CoroutineScope`, `withContext` (5),
  `delay`, `debounce`, `combine`, `collectLatest`,
  `MutableSharedFlow`, `async` (1), `NonCancellable`, `Job`.
- **Tidak** dipakai aplikasi: `Channel`, `Mutex`, `select`,
  `CompletableFuture`/`asCompletableFuture`, `DebugProbes`.
- Tetapi `channels` / `selects` / `sync` / `future` tetap ada di dex
  karena terjangkau dari Room, WorkManager, Media3, dan Compose
  internal (R8 hanya menyimpan yang terjangkau). Menghapusnya butuh
  aturan R8 yang memutus referensi library — **tidak aman** dan
  penghematannya kecil (selects + sync + future + stream + time =
  14.048 B kode, ~6 KB terkompresi).

## 5. Kemenangan yang dicari — hasil: TIDAK ADA yang aman dikomit

Tidak ada perubahan kode/build yang aman dari paket ini:

- Stdlib + coroutines yang tersisa sudah hasil pemangkasan R8
  berdasarkan keterjangkauan; sisanya dipakai aplikasi atau library.
- Tidak ada duplikasi untuk dibuang (§3).
- Kandidat yang tersisa hanya dua, keduanya **bukan** kemenangan aman
  dan keduanya menyentuh file bersama → hanya dilaporkan sebagai
  usulan dengan diff persis (§6), **tidak dikomit**.

## 6. Usulan (file bersama — TIDAK dikomit, butuh CI)

### P1 — `kotlinx.serialization` transitif dari `navigation-compose` 2.8.4

- Fakta v3: 256 kelas / 53.640 B kode / ~59.804 B terkompresi
  (0,54% APK arm64). Aplikasi memakai **0** `@Serializable`
  (rute string + `NavType.StringType` saja; grep bersih).
- **Koreksi terhadap audit lama:** `DEX-AUDIT-GILA.md` §3.3/P1
  mengklaim "pasca-R8 mendekati 0 (R8 sudah membuang serializer tak
  terjangkau)". **Salah untuk v3** — 256 kelas masih ada pasca-R8,
  karena terjangkau dari 10 kelas `androidx.navigation` (rute type-safe
  Navigation 2.8.x). Hematnya nyata (~60 KB terkompresi) tapi kecil.
- Jalur hapus: downgrade `navigation-compose` 2.8.4 → 2.7.7
  (2.7.7 belum menarik `kotlinx-serialization`).
  Diff persis (di `app/build.gradle.kts`):

```diff
-    implementation("androidx.navigation:navigation-compose:2.8.4")
+    implementation("androidx.navigation:navigation-compose:2.7.7")
```

- Rekomendasi: **tetap tidak dilakukan sekarang** (sejalan dengan
  audit lama) — downgrade versi tanpa kemampuan build lokal,
  risiko perilaku navigasi, hemat hanya ~60 KB (1,2% dari target
  5 MB). Hanya layak bila koordinator memutuskan butuh setiap KB dan
  CI bisa membuktikan build + tes hijau.

### P2 — `kotlinx.coroutines.debug(.internal)` (~10,4 KB kode, ~4,5 KB terkompresi)

- 33 kelas (`AgentPremain`, `DebugProbesImpl`, `ConcurrentWeakMap`,
  `DebugCoroutineInfoImpl`, …) ada di dex padahal aplikasi tidak
  pernah memanggil `DebugProbes`. Diduga kept oleh R8 lewat referensi
  internal coroutines-core, tapi akar keep-nya **belum dibuktikan**.
- Bukan kemenangan aman: butuh `-whyareyoukeeping` dari build R8
  (hanya tersedia lewat CI) sebelum aturan strip apa pun ditulis.
  Hematnya pun mikro (0,09% target 5 MB). Dicatat saja.

## 7. Yang masih butuh CI / masih terbuka

- Semua angka di atas diukur dari APK v3 (build CI lama); **bukan**
  dari build HEAD saat ini. Bila CI run #15 menghasilkan APK baru,
  pengukuran harus diulang pada APK itu (dex bisa bergeser).
- P1 dan P2 butuh pembuktian CI (build hijau + tes lolos) sebelum
  diterapkan; P1 juga butuh keputusan koordinator/Malik soal
  downgrade Navigation.
- Tidak ada file build/kode yang diubah oleh worker ini — hanya
  dokumen ini yang dikomit (file milik worker B8).
- Alat ukur: `dexstats.py` + `dexstats.json` + `dexfootprint.json` +
  `kotlin_classes.txt` disimpan di `/tmp/b8/` (scratch, tidak
  dikomit); ringkasan angka lengkap ada di dokumen ini.

## 8. Ringkasan satu baris

Stdlib 82 KB + coroutines 217 KB + serialization 60 KB terkompresi
(≈359 KB, 3,2% APK arm64): sudah dipangkas R8 sampai ke yang
terjangkau, tanpa duplikasi, tanpa modul aman-buang — tidak ada
penghematan aman dari paket Kotlin di APK v3.
