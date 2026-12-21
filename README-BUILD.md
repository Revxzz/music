# Cara Build APK — MusicToday Rebuild

APK **tidak bisa** di-build di VM Muse: socket Java → Java di loopback rusak
di sana, dan Gradle butuh itu untuk berkomunikasi dengan daemon-nya
(lihat `LEDGER.md`, diagnosis 2026-12-21 03:15 WIB). Dua jalur yang bisa:

## Jalur A — GitHub Actions (utama, gratis, tanpa install apa pun)

1. Buat repo baru di https://github.com/new — nama bebas, mis. `musictoday-rebuild`.
   Public boleh, private boleh. **Jangan** centang "Add a README".
2. Upload isi folder ini ke repo itu: buka repo → **Add file → Upload files** →
   drag-drop **seluruh isi folder** (bukan file zip-nya) → **Commit changes**.
   File `.github/workflows/android.yml` harus ikut ter-upload.
3. Buka tab **Actions** → jalankan workflow **"Build APK (debug)"**
   (otomatis jalan setelah upload; kalau belum, klik **Run workflow**).
4. Tunggu sampai selesai (sekitar 10–15 menit pertama kali, karena SDK +
   Gradle di-download dulu). Kalau hijau, buka hasil run → bagian
   **Artifacts** → download **`musictoday-debug-apks`** → di dalamnya ada 2 APK:
   `app-arm64-v8a-debug.apk` (HP modern) dan `app-armeabi-v7a-debug.apk`
   (HP lama). Install yang cocok dengan HP kamu.

**Jujur:** build pertama kemungkinan **GAGAL di tahap kompilasi** — audit statis
menemukan error kompilasi di `PlaybackService.kt` dan beberapa file lain yang
belum pernah bisa diverifikasi (Gradle tidak pernah jalan). Kalau gagal, buka
log langkah "Build debug APK", salin baris error-nya, kirim ke Muse — error itu
diperbaiki, lalu upload ulang dan build lagi. Sekali pipeline-nya hijau,
setiap upload baru otomatis menghasilkan APK.

## Jalur B — Android Studio di PC Windows (cadangan)

1. Install [Android Studio](https://developer.android.com/studio) (gratis).
2. Buka folder ini di Android Studio (**Open** → pilih folder).
3. Tunggu sync Gradle selesai (pertama kali download SDK + Gradle 8.9,
   bisa 15–30 menit).
4. Menu **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
5. APK ada di `app/build/outputs/apk/debug/` (2 file, split per ABI).

## Catatan

- APK yang dihasilkan adalah **debug** (bukan release): bisa langsung
  di-install untuk dicoba, tapi tidak bisa menimpa APK MusicToday asli
  (beda keystore) dan belum dioptimasi ukuran.
- Target ukuran ≤ 5 MB per APK per ABI; hasil ukurannya dicek di Task 6
  setelah APK pertama berhasil.
- `.so` Rust (jembatan UniFFI) sudah ada di `core/jniLibs/` — build Kotlin
  tidak perlu Rust/cargo-ndk.
