# Audit Guava di APK v3 (pasca-R8) — worker B3, 2026-12-22

## Ringkasan eksekutif

**Tidak ada kemenangan aman yang tersisa pada Guava.** R8 sudah memangkas
Guava dari 503.044 B kode (pre-R8, `docs/analysis/DEX-AUDIT-GILA.md` §3:
2.134 kelas / 16.093 method / 6,4% byte kode) menjadi **77.352 B kode**
di APK v3 — potongan **−85%**. Sisa 77 KB itu adalah kode hidup yang
dijangkau Media3/WorkManager; meng-`exclude` Guava akan merusak ExoPlayer
di runtime. Angka "6,4%" dari audit sebelumnya adalah **pre-R8 dan sudah
kedaluwarsa untuk APK v3** — jangan dipakai lagi sebagai dasar keputusan.

Kontribusi Guava di APK v3: **~79 KB terkompresi ≈ 0,6% dex, ≈ 0,7%
APK arm64** — dua orde di bawah ambang yang berarti untuk target ≤5 MB.
Jalan ke ≤5 MB bukan lewat Guava.

## 1. Angka terukur (APK v3, `~/workspace/musictoday-apk/v3/`)

Metode: parser DEX minimal (`/tmp/apk-v3/dex_measure.py`, ditulis worker
ini — baca header dex, `string_ids`/`type_ids`/`method_ids`/`class_defs`,
jumlahkan `insns_size` per method + `class_data` per class). Tidak ada
`dexdump`/`apkanalyzer` di VM ini; parser ini menghitung langsung dari
`classes*.dex` APK, bukan estimasi dari ukuran jar.

| | classes.dex | classes2.dex | Total |
|---|---|---|---|
| File dex (tak terkompresi) | 12.210.064 B | 3.045.080 B | 15.255.144 B |
| Kelas total | 11.900 | 2.493 | 14.393 |
| Method total | 65.533 | 14.355 | 79.888 |
| Byte kode total | 4.305.612 B | 870.560 B | 5.176.172 B |
| **Kelas Guava** | **254** | **0** | **254 (1,77%)** |
| **Method Guava** | **1.617** | **0** | **1.617 (2,02%)** |
| **Byte kode Guava** | **77.352 B** | **0** | **77.352 B (1,49% byte kode)** |
| class_data Guava | 13.095 B | 0 | 13.095 B |
| **Kode + class_data Guava** | **90.447 B** | **0** | **90.447 B** |

Estimasi terkompresi: rasio kompresi dex keseluruhan APK v3 =
13.255.134 / 15.255.144 = 86,9% (baseline dex terkompresi dari tim
optimasi). Guava ≈ 90.447 × 0,869 ≈ **78.600 B terkompresi**
(≈ 0,59% dex terkompresi; ≈ 0,71% APK arm64 11.085.727 B;
≈ 0,81% APK armv7 9.669.005 B). Ini estimasi berbasis rasio — bukan
pengukuran per-entry zip — dan dinyatakan sebagai estimasi, bukan angka
pasti. Angka tak terkompresi di atas adalah pengukuran pasti.
Tidak dihitung: string/type-id yang dirujuk Guava (overhead kecil,
membuat total riil sedikit di atas 90.447 B, tetap < 100 KB).

### Sub-package Guava yang tersisa (pasca-R8)

| Sub-package | Kelas | Method | Byte kode |
|---|---|---|---|
| `com/google/common/collect` | 143 | 1.153 | 49.242 |
| `com/google/common/util` (concurrent) | 53 | 239 | 12.002 |
| `com/google/common/base` | 37 | 132 | 6.804 |
| `com/google/common/math` | 8 | 27 | 5.454 |
| `com/google/common/primitives` | 11 | 57 | 3.342 |
| `com/google/common/io` | 2 | 9 | 508 |

`org.checkerframework` (anotasi nullness Guava): 6 kelas, 0 method, 0 B
kode — hanya anotasi, tanpa biaya runtime.

### Perbandingan pre-R8 → pasca-R8 (Guava)

| | Pre-R8 (DEX-AUDIT-GILA) | Pasca-R8 (APK v3, audit ini) |
|---|---|---|
| Kelas | 2.134 | 254 (−88%) |
| Method | 16.093 | 1.617 (−90%) |
| Byte kode | 503.044 B | 77.352 B (−85%) |

## 2. Rantai dependensi — dari mana Guava masuk

Guava **bukan dependensi langsung**: tidak ada baris `guava` di
`app/build.gradle.kts` (diperiksa 2026-12-22). Masuk secara transitif
dari dua jalur, dikonfirmasi dua cara independen:

1. **Media3 1.5.0** (`media3-exoplayer`, `media3-session`,
   `media3-common`) — pemakai Guava terbesar. Bukti dex: pemindaian
   instruksi `invoke` di `classes.dex` menemukan **482 kelas non-Guava
   yang memanggil method Guava**, di antaranya **257 kelas
   `androidx.media3.*`** (paling banyak: `Util` 66 invoke,
   `AudioCapabilities` 35, `MediaSessionStub` 33,
   `DefaultTrackSelector$AudioTrackInfo` 31, `QueueTimeline` 28,
   `MediaControllerImplBase` 26, `MediaLibrarySessionImpl` 26).
   Kelas Guava yang paling banyak dipanggil dari luar: `ImmutableList`,
   `ImmutableSet`, `ImmutableMap`/`RegularImmutableMap`,
   `AbstractFuture`, `CompactHashMap`/`CompactHashSet`,
   `AbstractMapBasedMultimap`. Konsisten dengan DEX-AUDIT-GILA §3
   (398 kelas merujuk Guava: media3 350, work 29 — angka itu pre-R8,
   dari referensi deskriptor; angka 482 di sini pasca-R8, dari invoke
   badan method, jadi tidak sebanding langsung — keduanya menunjuk
   Media3 sebagai sumber dominan).
2. **WorkManager 2.10.0** (`work-runtime-ktx`) — pemakai kecil tapi
   nyata: 5 kelas `androidx.work.*` memanggil method Guava
   (ListenableFuture), plus `androidx.concurrent` (23 kelas /
   5.300 B kode pre-R8, DEX-AUDIT-GILA §3) sebagai jembatan future.
3. **Kode aplikasi sendiri** — hanya `PlaybackService.kt:9-10`
   (`import com.google.common.util.concurrent.ListenableFuture`,
   `SettableFuture`), dipakai di `onAddMediaItems` (baris ~262-263).
   Ini **wajib**: signature `MediaSession.Callback.onAddMediaItems`
   mengembalikan `ListenableFuture`, jadi aplikasi tidak bisa lepas
   dari tipe Guava di titik ini tanpa meninggalkan API Media3.

Tidak ada dependensi lain yang menarik Guava: JNA 5.17.0@aar, OkHttp
4.12.1, Coil 3.0.4, Room 2.6.1, Compose BOM 2024.12.01 tidak
bergantung pada Guava (tidak ada kelas Guava di luar jalur di atas
yang teridentifikasi dari pemindaian invoke; Gradle tidak bisa
dijalankan di VM ini untuk `./gradlew :app:dependencies`, jadi
konfirmasi resolusi Gradle tetap terbuka — lihat §4).

## 3. Kandidat pemangkasan — semuanya ditolak, dengan alasan

| # | Kandidat | Putusan | Alasan (bukti) |
|---|---|---|---|
| G1 | `exclude group: 'com.google.guava'` penuh dari semua dependensi | **DITOLAK** | Media3 memanggil `ImmutableList`/`ImmutableMap`/`ImmutableSet`/`AbstractFuture` dari 257 kelasnya di runtime; exclude = `NoClassDefFoundError` saat ExoPlayer jalan. Sama dengan penolakan P3 di DEX-AUDIT-GILA §4.3 — kini didukung angka pasca-R8. |
| G2 | Exclude Guava, sisakan `listenablefuture`/`concurrent-futures` saja | **DITOLAK** | Hanya menutup pemakaian `ListenableFuture` (app + WorkManager); Media3 butuh `collect`/`base`/`util.concurrent` lengkap (143 kelas `collect` saja yang tersisa, semua terjangkau). |
| G3 | Ganti pemakaian Guava di kode app (PlaybackService) dengan coroutine | **DITOLAK — hemat 0** | Signature `onAddMediaItems` Media3 mengharuskan return `ListenableFuture`; `SettableFuture` tetap dibutuhkan. Dan kalaupun dihapus, kelas `util/concurrent` tetap dipertahankan Media3 — penghematan dex = 0 B. |
| G4 | `-keep`/`-assumenosideeffects` tambahan untuk memangkas Guava lebih jauh | **TIDAK ADA TARGET** | `app/proguard-rules.pro` tidak punya satu pun `-keep` Guava — 254 kelas yang tersisa dipertahankan R8 murni lewat reachability, bukan keep rule. Tidak ada kelas Guava "mati tapi di-keep" yang bisa ditunjuk tanpa `usage.txt` R8 (tidak tersedia lokal; workflow CI saat ini tidak meng-upload mapping — lihat §4). |
| G5 | Turunkan Guava ke varian `guava-android` / pin versi lebih kecil | **TIDAK DAPAT DIBUKTIKAN** | Versi Guava transitif yang ter-resolve tidak dapat dibaca di VM ini (Gradle rusak, tidak ada cache Gradle lokal berisi Guava). Media3 1.5.0 sudah memakai varian Android Guava bila tersedia; tanpa `dependencies` resolution, perubahan ini spekulatif dan berisiko. |

**Kesimpulan §3: R8 sudah menjadi pemangkas Guava. Sisa 77 KB adalah
batas bawah praktis selama Media3 + WorkManager dipakai.**

## 4. Yang masih terbuka / butuh CI

1. **Versi Guava transitif** — butuh `./gradlew :app:dependencies
   --configuration debugRuntimeClasspath` di mesin yang Gradle-nya
   hidup (CI atau laptop Malik). Bila ternyata yang ter-resolve adalah
   Guava JRE (bukan `-android`), pin ke varian Android bisa menghemat
   beberapa KB — tapi tetap orde KB, bukan penentu target 5 MB.
2. **`usage.txt` / `mapping.txt` R8** — workflow CI saat ini tidak
   meng-upload mapping (dicatat di `proguard-rules.pro` header).
   Bila koordinator menambahkan upload mapping, audit berikutnya bisa
   membuktikan apakah ada kelas Guava yang dipertahankan tanpa
   reachability (target G4) — hari ini tidak ada bukti semacam itu.
3. **Kompilasi** — audit ini tidak mengubah satu baris pun kode
   produksi / build (hanya menambah dokumen ini), jadi tidak ada yang
   perlu dibuktikan CI dari sisi worker B3. Gradle lokal rusak
   (socket Java→Java loopback) — tidak dicoba, sesuai arahan tugas.
4. **Angka "6,4% Guava" di DEX-AUDIT-GILA.md §3 dan
   SIZE-BEFORE-AFTER.md §137 sudah kedaluwarsa** untuk APK v3
   (pre-R8). Koordinator sebaiknya menandai kedua dokumen itu agar
   tidak dipakai sebagai dasar keputusan ukuran lagi.

## 5. Metode & reproduksi

- APK: `~/workspace/musictoday-apk/v3/app-arm64-v8a-debug.apk`
  (11.085.727 B) — Guava hanya di `classes.dex`; `classes2.dex`
  berisi 0 kelas Guava.
- Parser: `/tmp/apk-v3/dex_measure.py` (ephemeral, di `/tmp` —
  tidak dikomit; logika: parse header dex + `type_ids` +
  `method_ids` + `class_defs`, jumlahkan `insns_size*2 + 16` per
  method dan `class_data` per class; pemindaian invoke memakai
  opcode `0x6e-0x72, 0x74-0x78` pada `code_item`).
- Verifikasi silang: total dex 15.255.144 B tak terkompresi vs
  13.255.134 B terkompresi (baseline tim) konsisten; jumlah kelas
  14.393 dan method 79.888 masuk akal untuk APK R8 ini.
- Keterbatasan yang diakui: estimasi terkompresi Guava (~78,6 KB)
  memakai rasio kompresi dex keseluruhan, bukan pengukuran per-entry
  zip; string/type-id Guava tidak dihitung (menaikkan total riil
  sedikit, tetap < 100 KB tak terkompresi).
