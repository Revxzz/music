# Daftar Periksa Aset — MusicToday (F4: paket ikon + polish)

Tanggal: 2026-12-22. Worker F4, gelombang 50 agent rebuild MusicToday.
Repo: `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`.
Status saat daftar ini ditulis: **F1 (adaptive icon), F2 (logo baru), F3 (splash) BELUM selesai**
— tidak ada komit maupun file dari ketiganya di repo (dicek via `git log --all`
dan `find app/src/main/res`). Item mereka di bawah ditandai ⏳ BELUM TERVERIFIKASI,
bukan selesai. Kompilasi Kotlin hanya bisa dibuktikan CI (Gradle rusak di VM ini);
perubahan F4 di sini adalah 1 baris atribut manifest + dokumen ini saja.

## 1. AndroidManifest — ikon launcher

| Item | Status |
|---|---|
| `android:icon="@mipmap/ic_launcher"` | ✅ ada |
| `android:roundIcon="@mipmap/ic_launcher_round"` | ✅ **DITAMBAHKAN F4, komit ini** (sebelumnya hilang) |
| `android:label="@string/app_name"` → "Music Today" | ✅ ada |
| `android:theme="@style/Theme.MusicToday"` | ✅ ada |

Justifikasi `roundIcon`: file `ic_launcher_round.png` SUDAH ada di semua 5 densitas
(byte-identik dengan `ic_launcher.png`, md5 cocok per densitas), jadi atribut ini
hanya mengaktifkan aset yang sudah terpasang — tanpa `roundIcon`, launcher yang
meminta ikon bundar memakai `icon` dan memotongnya sendiri; dengan atribut ini
sistem memakai aset bundar yang benar. Tidak ada perubahan perilaku lain.

## 2. Densitas mipmap — ikon lama (generik, teal + play putih)

| Densitas | `ic_launcher.png` | `ic_launcher_round.png` | Ukuran | md5 cocok (square == round) |
|---|---|---|---|---|
| mdpi | ✅ | ✅ | 48×48 | ✅ |
| hdpi | ✅ | ✅ | 72×72 | ✅ |
| xhdpi | ✅ | ✅ | 96×96 | ✅ |
| xxhdpi | ✅ | ✅ | 144×144 | ✅ |
| xxxhdpi | ✅ | ✅ | 192×192 | ✅ |

Semua ukuran sesuai standar Android. Sudut PNG transparan (alpha 0) — ikon bukan
kotak penuh, jadi pemotongan bundar oleh launcher tidak memotong isi.

## 3. Warna ikon vs warna tema aplikasi — ⚠️ KETIDAKCOCOKAN TERBUKTI

- Warna dominan ikon (diukur dari piksel PNG, semua densitas sama):
  **teal `#0D9488` (RGB 13,148,136)**, aksen putih `#FFFFFF` (simbol play).
- Tema aplikasi: `app/src/main/res/values/themes.xml` hanya
  `Theme.MusicToday` parent `android:Theme.Material.Light.NoActionBar` —
  **tidak ada `colors.xml`, tidak ada `values-night/`, tidak ada atribut warna
  kustom di XML**.
- UI Compose (`MainActivity.kt:124`) memakai `MaterialTheme {` polos tanpa
  `colorScheme` kustom; tidak ada `lightColorScheme`/`darkColorScheme` di
  seluruh `app/src/main/java`. Artinya warna primer in-app adalah **default
  Material 3 light: ungu `#6750A4`**, BUKAN teal ikon.
- **Ketidakcocokan: ikon teal `#0D9488` vs primer in-app ungu `#6750A4`.**
  Perbaikan yang benar (bukan tugas kecil F4 — butuh keputusan desain F2):
  definisikan `colorScheme` Compose kustom berbasis teal `#0D9488` (dan varian
  gelapnya) lalu pakai di `MainActivity`, atau ganti warna ikon mengikuti tema.
  F4 TIDAK mengubahnya di sini agar tidak mengubah tampilan aplikasi tanpa
  persetujuan desain. Setelah F2 selesai, cocokkan ulang: warna primer,
  `onPrimary`, dan warna latar splash harus satu keluarga dengan ikon baru.

## 4. Aset F1 / F2 / F3 — ⏳ BELUM TERVERIFIKASI (belum ada saat F4 bekerja)

| Item | Pemilik | Status saat F4 bekerja | Yang harus dicek saat aset mendarat |
|---|---|---|---|
| Adaptive icon: `res/mipmap-anydpi-v26/ic_launcher.xml` + `ic_launcher_round.xml` | F1 | ⏳ belum ada | XML merujuk `@mipmap/ic_launcher_foreground` + `@color/ic_launcher_background` (atau drawable background); foreground/background ada di `res/drawable/` atau `res/mipmap-*` |
| Foreground/background adaptive icon (108dp safe zone 72dp) | F1 | ⏳ belum ada | Foreground tidak terpotong di safe zone; background warna solid cocok tema |
| Logo baru (ganti ikon generik) di 5 densitas + `ic_launcher_round` baru | F2 | ⏳ belum ada | md5 square vs round per densitas; ukuran 48/72/96/144/192; warna logo vs `colorScheme` baru (lihat §3) |
| Splash: drawable/tema splash (`Theme.Splash` / `windowSplashScreenBackground`, Android 12+) | F3 | ⏳ belum ada | `res/drawable/` saat ini TIDAK ADA SAMA SEKALI — F3 harus membuat folder + aset; tema splash dipakai `MainActivity` (`android:theme` atau `installSplashScreen`); warna latar splash = warna latar ikon/tema |
| `android:roundIcon` tetap valid setelah logo baru | F4/F2 | ✅ atribut sudah ada (komit ini) | Setelah F2 mengganti PNG, pastikan `ic_launcher_round.png` baru juga diganti (bukan tertinggal ikon lama) |

## 5. Catatan lain

- Tidak ada perubahan Rust di komit ini; `cargo test` tidak disentuh (tidak ada
  kode Rust yang diubah).
- `android:usesCleartextTraffic="false"`, permission, dan service tidak diubah.
- Verifikasi akhir (setelah F1/F2/F3 mendarat + CI hijau): rebuild APK, periksa
  ikon di launcher (bentuk kotak & bundar), periksa splash saat cold start,
  dan cocokkan warna primer in-app dengan ikon baru di perangkat.

## Perubahan komit ini (F4)

1. `app/src/main/AndroidManifest.xml`: tambah `android:roundIcon="@mipmap/ic_launcher_round"`.
2. `docs/ASSET-CHECKLIST-2026-12-22.md`: dokumen ini.
