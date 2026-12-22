# JNA dispatch — risiko NYATA, diperbaiki dengan JNA jar → AAR

Worker: JNA (worker 5) · 2026-12-22 WIB
Keputusan: **risiko NYATA** — panggilan pertama ke Rust core akan crash di
perangkat dengan `UnsatisfiedLinkError` bila JNA tetap dipakai sebagai JAR.
Perbaikan: `implementation("net.java.dev.jna:jna:5.16.0@aar")` (commit ini).
Gradle lokal TIDAK bisa dijalankan (socket Java→Java loopback rusak);
verifikasi akhir tetap lewat CI — APK hasil CI harus dicek berisi
`lib/<abi>/libjnidispatch.so`.

## 1. Rantai bukti: apa yang dimuat, kapan, dari mana

### a. Binding UniFFI memuat native lib lewat JNA, bukan System.loadLibrary

`app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`:

- Baris 381–385 — satu-satunya jalur load:
  ```kotlin
  private inline fun <reified Lib : Library> loadIndirect(
      componentName: String
  ): Lib {
      return Native.load<Lib>(findLibraryName(componentName), Lib::class.java)
  }
  ```
  dengan `findLibraryName` (baris 372–379) mengembalikan `"musictoday_core"`.
- Baris 813–831 — `UniffiLib.INSTANCE` (lazy) memanggil `loadIndirect`
  dua kali: sekali sebagai `IntegrityCheckingUniffiLib` (baris 820), sekali
  sebagai `UniffiLib` (baris 831). Jadi **pemanggilan pertama API Rust
  mana pun** (mis. konstruktor `Musictoday`) menyentuh `UniffiLib.INSTANCE`.
- Grep seluruh `app/src/main/` (di luar file binding): **nol** kemunculan
  `System.loadLibrary` / `loadLibrary`. Tidak ada jalur yang memuat
  `libmusictoday_core.so` secara langsung — satu-satunya pemuat adalah
  `Native.load` di atas. (`.so` Rust sendiri ada di APK lewat
  `core/jniLibs/<abi>/libmusictoday_core.so`, tapi JNA-lah yang harus
  menemukannya — dan JNA tidak bisa bekerja tanpa dispatch lib-nya sendiri.)

### b. `Native.load` memicu `com.sun.jna.Native.<clinit>`, yang wajib memuat libjnidispatch

Sumber resmi JNA 5.16.0 (`jna-5.16.0-sources.jar`, Maven Central):

- `com/sun/jna/Native.java` baris 219–221 (blok `static {`):
  ```java
  static {
      loadNativeDispatchLibrary();
  ```
  Setiap pemanggilan `Native.load(...)` menginisialisasi kelas `Native`,
  dan blok statis itu **selalu** memanggil `loadNativeDispatchLibrary()`
  lebih dulu — sebelum JNA sempat menyentuh `libmusictoday_core.so`.
- `Native.java` baris 939–1015 (`loadNativeDispatchLibrary()`), tiga
  percobaan berurutan, semuanya gagal di APK ini:
  1. `jna.boot.library.path` — tidak di-set di aplikasi → dilewati.
  2. Baris 997–1008: di Android (`Platform.isAndroid()` true) coba
     `System.loadLibrary("jnidispatch")` → mencari
     `lib/<abi>/libjnidispatch.so` di dalam APK. **APK run #6 tidak
     punya file ini** (dokumen JNA-TRIM: 0 file `libjnidispatch` di
     `lib/<abi>/`; hanya 7 resource `com/sun/jna/` tak terpakai).
     → `UnsatisfiedLinkError` ditangkap, lanjut.
  3. Baris 1011 → `loadNativeDispatchLibraryFromClasspath()` (baris
     1023–1056): mencari resource
     `/com/sun/jna/<RESOURCE_PREFIX>/libjnidispatch.so`, dengan
     `RESOURCE_PREFIX` di Android = `android-<arch>` (`Platform.java`
     baris 318–322: `osPrefix = "android-" + arch`, `arm`/`aarch64`).
     → resource tidak ada (lihat §2) → baris 1034–1037:
     `throw new UnsatisfiedLinkError("Could not find JNA native support")`.
- Kegagalan itu keluar dari `<clinit>` sebagai `ExceptionInInitializerError`
  / `UnsatisfiedLinkError` dan menggagalkan `Native.load` — crash pada
  pemanggilan Rust pertama, **sebelum satu pun fungsi FFI dipanggil**.

### c. Tidak ada jalur penyelamat

- `libmusictoday_core.so` di APK tidak membantu: JNA butuh dispatch lib
  untuk memanggil fungsi native apa pun, termasuk `dlsym` ke `.so` Rust.
- Resource `linux-aarch64/libjnidispatch.so` di dalam jar (ada, 162.288 B)
  tidak dipakai: di Android JNA hanya mencari prefix `android-*`, bukan
  `linux-*`. Lagi pula AGP tidak memaketkan `.so` dari dalam jar sebagai
  native lib.
- `jna.nosys` / `jna.noclasspath` / `jna.boot.library.path` tidak di-set
  di aplikasi, dan mengandalkan properti sistem itu bukan perbaikan.

## 2. Bukti isi artifact: jar vs AAR (Maven Central, diverifikasi di VM ini)

`jna-5.16.0.jar` (2.003.058 B, SHA-1 `ebea09f91dc9f7048099f963fb8d6f919f0a4d9c`
= cocok dengan `jna-5.16.0.jar.sha1` resmi):

- `unzip -l`: 28 native lib desktop (`linux-*`, `win32-*`, `darwin-*`,
  `sunos-*`, `freebsd-*`, `aix-*`, …). **Nol entri `android-*`.**
- Jadi klaim "jar tidak mengandung dispatch lib android-*" TERBUKTI,
  bukan asumsi.

`jna-5.16.0.aar` (522.366 B, SHA-1 `0b2555c3f50ce208700c7daec533550a42b53d70`
= cocok dengan `jna-5.16.0.aar.sha1` resmi), daftar isi:

| Entri | Ukuran |
|---|---:|
| `jni/arm64-v8a/libjnidispatch.so` | 168.328 B |
| `jni/armeabi-v7a/libjnidispatch.so` | 126.496 B |
| `jni/x86_64/libjnidispatch.so`, `jni/x86/…`, `jni/armeabi/…`, `jni/mips/…`, `jni/mips64/…` | ada |
| `classes.jar` (164 file: `Native.class`, `Library.class`, …) | 220.929 B, **tanpa** resource native |

AGP memaketkan `jni/<abi>/*.so` dari AAR ke `lib/<abi>/` APK — persis
lokasi yang dicari `System.loadLibrary("jnidispatch")` pada langkah (b).2.
Split ABI aplikasi (`app/build.gradle.kts` baris 52–59) sudah membatasi ke
`arm64-v8a` + `armeabi-v7a`, jadi `.so` AAR untuk x86/x86_64/mips/armeabi
tidak ikut masuk APK.

## 3. Perbaikan (commit ini)

`app/build.gradle.kts`:

- `implementation("net.java.dev.jna:jna:5.16.0")` →
  `implementation("net.java.dev.jna:jna:5.16.0@aar")`.
  Notasi `@aar` memaksa Gradle mengambil artifact AAR dari koordinat yang
  sama; JNA tidak punya dependensi runtime transitif, jadi tidak ada yang
  hilang. Binding UniFFI **tidak disentuh**.
- Komentar blok JNA-TRIM diperbarui: dengan AAR, `classes.jar` tidak lagi
  mengandung resource native, jadi 7 `excludes` di `packaging.resources`
  menjadi no-op — dipertahankan sebagai pengaman bila dependensi kembali
  ke jar. Tidak ada aturan ProGuard baru yang dibutuhkan (aturan
  `-dontwarn java.awt.**` yang sudah ada tidak berubah).

Perkiraan dampak ukuran APK: +~168 KB (arm64) / +~126 KB (armv7)
tak terkompresi per APK (hanya satu ABI per APK karena split) — jauh di
bawah penghematan trim lain, dan ini adalah `.so` yang **wajib** ada.

## 4. Yang masih harus dibuktikan (CI / perangkat)

1. **CI**: build sukses dengan `@aar` (tidak ada error resolusi artifact).
2. **CI**: APK hasil build berisi `lib/arm64-v8a/libjnidispatch.so` dan
   `lib/armeabi-v7a/libjnidispatch.so` (cek via `unzip -l` pada artifact,
   seperti yang dilakukan JNA-TRIM untuk run #6).
3. **Perangkat**: aplikasi dibuka dan satu panggilan Rust pertama
   (mis. home/search) berhasil tanpa `UnsatisfiedLinkError` — ini satu-satunya
   bukti final bahwa rantai load sudah lengkap.

## 5. Alternatif yang dipertimbangkan dan ditolak

- **Paketkan `libjnidispatch.so` manual ke `core/jniLibs/<abi>/`**: sama
  hasilnya dengan AAR, tapi menyalin biner hasil ekstrak AAR ke repo
  (duplikasi, risiko basi saat JNA naik versi). AAR adalah sumber resmi
  yang sama, tanpa biner di repo.
- **Ganti binding UniFFI ke JNI langsung / `System.loadLibrary`**: jauh
  lebih invasif (binding hasil generate, ~3.454 baris) dan tidak perlu —
  masalahnya bukan JNA-nya, melainkan artifact yang dipaketkan.
- **Set `jna.boot.library.path` / properti sistem**: rapuh, butuh jalur
  file di perangkat, bukan perbaikan build.
