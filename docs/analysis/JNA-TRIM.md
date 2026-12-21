# JNA-TRIM — Buang native lib JNA platform tak terpakai dari APK

Worker: JNA-TRIM · Tim "optimasi gila" · 2026-12-22 WIB
Sumber ukur: APK CI run #6 yang sudah diverifikasi di
`~/workspace/musictoday-apk/extracted/` + `jna-5.16.0.jar` resmi dari
Maven Central (repo1.maven.org, diverifikasi isinya di VM ini).
Gradle lokal TIDAK bisa dijalankan (socket Java→Java loopback rusak);
angka "sesudah" di bawah ini adalah ESTIMASI dari byte yang dibuang,
bukan hasil build. CI adalah ground truth — verifikasi ukuran APK
baru di CI run berikutnya.

## 1. Pengukuran: kontribusi JNA di dalam APK (sebelum trim)

Kedua APK berisi **7 file JNA yang identik** (semua di bawah
`com/sun/jna/`; tidak ada satupun `libjnidispatch` di `lib/<abi>/`).

| File di APK | Tak terkompresi | Terkompresi (di APK) |
|---|---:|---:|
| `com/sun/jna/aix-ppc/libjnidispatch.a` | 613.721 B | 159.893 B |
| `com/sun/jna/aix-ppc64/libjnidispatch.a` | 657.335 B | 163.600 B |
| `com/sun/jna/darwin-aarch64/libjnidispatch.jnilib` | 159.800 B | 27.862 B |
| `com/sun/jna/darwin-x86-64/libjnidispatch.jnilib` | 109.824 B | 37.113 B |
| `com/sun/jna/win32-aarch64/jnidispatch.dll` | 274.432 B | 102.358 B |
| `com/sun/jna/win32-x86-64/jnidispatch.dll` | 273.408 B | 116.486 B |
| `com/sun/jna/win32-x86/jnidispatch.dll` | 226.304 B | 107.156 B |
| **TOTAL JNA per APK** | **2.314.824 B (~2,21 MiB)** | **714.468 B (~0,68 MiB)** |

Per platform (tak terkompresi / terkompresi):

| Platform | File | Tak terkompresi | Terkompresi |
|---|---:|---:|---:|
| AIX (ppc + ppc64) | 2 | 1.271.056 B | 323.493 B |
| macOS / Darwin (aarch64 + x86-64) | 2 | 269.624 B | 64.975 B |
| Windows (aarch64 + x86-64 + x86) | 3 | 774.144 B | 326.000 B |
| **Total** | **7** | **2.314.824 B** | **714.468 B** |

Pangsa terhadap APK (sebelum trim):

| APK | Ukuran APK | JNA tak terkompresi | JNA terkompresi |
|---|---:|---:|---:|
| arm64-v8a | 20.567.273 B | 11,25% | 3,47% |
| armeabi-v7a | 18.789.097 B | 12,32% | 3,80% |

## 2. Konteks: isi jar JNA 5.16.0 vs isi APK

`jna-5.16.0.jar` (dependensi di `app/build.gradle.kts:119`) membawa
**28 file libjnidispatch native, total 5.412.606 B** tak terkompresi —
untuk AIX, Darwin, Linux (x86, x86-64, arm, armel, aarch64, ppc,
ppc64le, mips64el, loongarch64, s390x, riscv64), SunOS, DragonFlyBSD,
FreeBSD, OpenBSD, dan Windows. Hanya 7 yang sampai ke APK, dan
polanya jelas: **semua 21 file berekstensi `.so` (3.097.782 B)
sudah dibuang AGP sendiri** — file `.so` di dalam Java resource
sebuah jar (bukan di layout `jniLibs`/`lib/<abi>/`) tidak dipaketkan
ke APK. Yang lolos hanya file non-`.so`: `.a`, `.jnilib`, `.dll`.

Fakta kunci lain (cek langsung ke isi jar):

- **Jar JNA 5.16.0 TIDAK mengandung direktori `android-*` sama sekali**
  — tidak ada `com/sun/jna/android-aarch64/` maupun
  `com/sun/jna/android-arm/`.
- **APK juga tidak mengandung `lib/<abi>/libjnidispatch.so`.**
- Jadi saat ini APK tidak membawa dispatch library JNA untuk Android
  dalam bentuk apapun. Lihat §5 (risiko) — ini kondisi pra-eksisting,
  bukan akibat trim ini.

## 3. Keputusan: dibuang vs dipertahankan

### DIBUANG (7 file, via `packaging.resources.excludes`)

| Kelompok | Alasan |
|---|---|
| AIX ppc + ppc64 (`.a`) | AIX adalah OS server IBM; tidak ada perangkat Android yang menjalankan AIX. JNA di Android tidak pernah mencari prefix `aix-*`. |
| Darwin aarch64 + x86-64 (`.jnilib`) | macOS; tidak ada perangkat Android yang menjalankan macOS. JNA di Android tidak pernah mencari prefix `darwin-*`. |
| Win32 aarch64 + x86-64 + x86 (`.dll`) | Windows; tidak ada perangkat Android yang menjalankan Windows. JNA di Android tidak pernah mencari prefix `win32-*`. |

JNA memilih dispatch library berdasarkan platform runtime
(`Platform.RESOURCE_PREFIX`): di Android prefix-nya `android-<abi>`,
bukan `aix-*`/`darwin-*`/`win32-*`. Ketiga kelompok ini mati secara
definisi di perangkat Android — tidak ada jalur kode yang bisa
memuatnya di runtime Android.

### DIPERTAHANKAN (tidak ada file Android yang dibuang)

- **Tidak ada file `android-*` yang dibuang — karena tidak ada.**
  Tidak ada yang perlu dipertahankan dari kelompok JNA Android di APK
  ini; trim ini tidak menyentuh apapun yang berhubungan dengan
  runtime Android.
- File `.so` JNA untuk Linux dkk. sudah tidak ada di APK (dibuang AGP);
  tidak ditambahkan exclude untuk mereka — sengaja, supaya perubahan
  ini minimal dan hanya menyentuh file yang terbukti ada di APK.
  (Bila AGP berubah perilaku di masa depan, exclude bisa ditambah;
  hari ini itu no-op.)
- Kelas Java `com.sun.jna.*` di dalam dex TIDAK disentuh — itu wilayah
  R8/minify (worker R8), bukan trim resource ini.
- `META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory`
  (52 B) bukan file JNA — dipertahankan, tidak disentuh.

### Yang TIDAK diubah

- Kode Kotlin/Rust: nol perubahan. Binding UniFFI
  (`app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`,
  `Native.load("musictoday_core", ...)`) tidak disentuh.
- `lib/<abi>/libmusictoday_core.so` dan
  `lib/<abi>/libandroidx.graphics.path.so` tidak disentuh.
- Base URL API, fallback Lokal, Hilt, TLS pinning S-01, keystore:
  tidak disentuh. `LEDGER.md`: tidak diedit.

## 4. Perubahan konfigurasi

Hanya `app/build.gradle.kts`, hanya blok `packaging` (blok
`buildTypes`/minify milik worker R8 tidak disentuh):

```kotlin
packaging {
    resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // JNA-TRIM (docs/analysis/JNA-TRIM.md): ...
        excludes += "com/sun/jna/aix-ppc/libjnidispatch.a"
        excludes += "com/sun/jna/aix-ppc64/libjnidispatch.a"
        excludes += "com/sun/jna/darwin-aarch64/libjnidispatch.jnilib"
        excludes += "com/sun/jna/darwin-x86-64/libjnidispatch.jnilib"
        excludes += "com/sun/jna/win32-aarch64/jnidispatch.dll"
        excludes += "com/sun/jna/win32-x86-64/jnidispatch.dll"
        excludes += "com/sun/jna/win32-x86/jnidispatch.dll"
    }
}
```

Mekanisme yang dipilih: `packaging.resources.excludes` — tepat
karena file-file ini adalah **Java resource** di bawah
`com/sun/jna/`, bukan jniLibs di `lib/<abi>/`
(`packaging.jniLibs.excludes` tidak berlaku untuk mereka).
Path eksplisit per file (bukan glob) supaya yang dibuang persis
yang terukur di §1 dan mudah diaudit.

## 5. Estimasi penghematan (ESTIMASI — belum diukur dari build nyata)

APK adalah zip terkompresi, jadi yang menentukan ukuran APK adalah
byte **terkompresi** yang dibuang, bukan byte mentah:

| | Tak terkompresi dibuang | Terkompresi dibuang (≈ hemat APK) |
|---|---:|---:|
| Per APK (kedua ABI sama) | 2.314.824 B (~2,21 MiB) | **~714.468 B (~0,68 MiB)** |

Perkiraan ukuran APK sesudah trim (ESTIMASI, sebelum verifikasi CI):

| APK | Sebelum | Estimasi sesudah | Estimasi hemat |
|---|---:|---:|---:|
| arm64-v8a | 20.567.273 B (~19,62 MiB) | ~19.852.805 B (~18,94 MiB) | ~714 KB (~3,5%) |
| armeabi-v7a | 18.789.097 B (~17,92 MiB) | ~18.074.629 B (~17,24 MiB) | ~714 KB (~3,8%) |

Catatan kejujuran angka:

- Hemat APK tidak akan persis 714.468 B: entri central directory zip
  ikut hilang (kecil, puluhan byte per file), dan kompresi ulang
  seluruh APK bisa menggeser total beberapa KB. Orde besarnya
  (~0,7 MB per APK) dapat dipegang; angka pastinya hanya dari CI.
- Trim ini saja TIDAK membawa APK ke target ≤5 MB — JNA hanya
  ~3,5–3,8% dari APK. Penyumbang besar tetap dex (~33,9 MB tak
  terkompresi) dan `.so` Rust (5,76 MB arm64 / 3,98 MB armv7),
  wilayah worker R8 dan worker Rust-strip.
- Verifikasi yang harus dilakukan koordinator/CI: build ulang,
  `unzip -l` APK baru dan pastikan 0 entri `com/sun/jna/*`
  ber-platform non-Android tersisa, lalu bandingkan ukuran APK
  dengan tabel di atas.

## 6. Risiko runtime yang tersisa

1. **Risiko trim ini sendiri: praktis nol.** File yang dibuang
   (AIX/Darwin/Windows) tidak dapat dimuat di perangkat Android
   dalam kondisi apapun — JNA tidak pernah mencari prefix itu di
   Android. Tidak ada jalur kode di binding UniFFI yang merujuk
   ke path-path tersebut.
2. **Risiko pra-eksisting (BUKAN akibat trim ini, perlu tindak lanjut
   terpisah): APK saat ini tidak mengandung dispatch library JNA
   untuk Android sama sekali** — tidak ada `android-*` di jar JNA
   5.16.0, tidak ada `lib/<abi>/libjnidispatch.so` di APK, dan semua
   `.so` resource JNA dibuang AGP. Bila `Native.load` JNA di runtime
   Android membutuhkan `libjnidispatch.so`, pemanggilan pertama ke
   Rust core via binding UniFFI berpotensi gagal
   (`UnsatisfiedLinkError`) — terlepas dari trim ini. Ini perlu
   diputuskan koordinator/Malik: opsi yang umum adalah memaketkan
   `libjnidispatch.so` Android ke `jniLibs`, memakai AAR JNA, atau
   migrasi binding UniFFI ke JNI. **Trim ini tidak memperbaiki dan
   tidak memperburuk kondisi tersebut** — sebelum dan sesudah trim,
   himpunan file JNA Android di APK sama-sama kosong.
3. **Risiko build:** pola `excludes` memakai path eksplisit yang
   sudah terbukti ada di APK run #6; bila versi JNA berubah dan
   nama file berubah, exclude menjadi no-op (aman, hanya tidak
   menghemat) — bukan kegagalan build.
4. **Tidak ada pengujian lokal yang mungkin:** Gradle lokal rusak
   (bukan oleh pekerjaan ini). Verifikasi wajib lewat CI.
