# Signing Config Rilis — Draf (MusicToday Rebuild)

- **Tanggal dokumen:** 21 Desember 2026
- **Pemilik:** Release Engineer (agen R5, tim 50 agent)
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Status dokumen:** DRAF — **bukan perubahan build file**. Dokumen ini TIDAK
  mengubah `app/build.gradle.kts`, TIDAK membuat keystore, TIDAK menulis
  password/keystore path nyata apa pun. Semua nilai sensitif di bawah ini
  berupa placeholder yang jelas (`<...>`, `System.getenv(...)`).
- **Sumber yang dibaca:** `app/build.gradle.kts` (HEAD `4126baf`) dan
  `docs/RELEASE.md` (draf rilis agen #22, Task 7). Tidak ada perintah Gradle
  yang dijalankan untuk dokumen ini — Gradle masih BLOKIR TOTAL.
- **Dokumen induk:** `docs/RELEASE.md` §1.3 poin 3 dan §3 (keputusan
  keystore K1–K6). Dokumen ini adalah lampiran teknis dari §3 RELEASE.md:
  *bagaimana* signing config ditulis, setelah keputusan K1–K6 dijawab Malik.

---

## 1. Temuan dari pembacaan file sumber

### 1.1 `app/build.gradle.kts` saat ini: belum ada signing sama sekali

| Pemeriksaan | Hasil |
|---|---|
| Kemunculan kata `signing` di `app/build.gradle.kts` | **0** — tidak ada blok `signingConfigs` |
| Blok `buildTypes` | Hanya `release`; **tidak ada blok `debug`** (debug memakai bawaan AGP) |
| `buildTypes.release` saat ini | Hanya `isMinifyEnabled = false` + `proguardFiles(...)` — **tanpa `signingConfig = ...`** |
| `applicationId` / `versionName` / `versionCode` | `com.musictoday` / `1.0.0` / `1` (sama dengan APK asli — lihat RELEASE.md §1.1) |
| `minSdk` / `targetSdk` / `compileSdk` | 24 / 35 / 35 |
| `namespace` | `com.musictoday` |

**Artinya:** bila hari ini seseorang menjalankan build rilis, hasilnya
adalah APK **unsigned** (AGP tidak menandatangani `release` tanpa
`signingConfig`) — APK seperti itu tidak bisa dipasang di perangkat dan
tidak bisa dirilis. Signing config adalah prasyarat mutlak sebelum build
rilis pertama, dan draf di §3 dokumen ini adalah bentuk finalnya.

### 1.2 `.gitignore` sudah melindungi file sensitif — verifikasi

`.gitignore` repo sudah berisi (dicek 2026-12-21, HEAD `4126baf`):

```
*.keystore
*.jks
local.properties
app/release/
```

Ini bagus, tapi **bukan alasan untuk menaruh keystore di dalam repo**:
RELEASE.md §3.1 K1 merekomendasikan keystore di perangkat Malik + salinan
cadangan terenkripsi di vault milik Malik — bukan di repo, bukan di VPS,
bukan di Drive bersama. `.gitignore` adalah jaring pengaman terakhir, bukan
tempat penyimpanan.

### 1.3 `gradle.properties` di repo: TER-TRACK, jangan diisi kredensial

- `gradle.properties` di root repo **masuk git** (`git ls-files`
  mencantumkannya). Isinya saat ini **tidak mengandung properti signing
  apa pun** (dicek dengan grep `keystore|signing|store` — nihil).
- Karena file ini ter-track, **properti signing TIDAK BOLEH ditulis di
  `gradle.properties` repo**. Tempat yang benar adalah variabel lingkungan
  saat build, atau `~/.gradle/gradle.properties` (properti global milik
  pengguna, di luar repo) — lihat §4.
- `local.properties` tidak masuk git (sudah di-ignore), tetapi secara
  konvensi file itu untuk lokasi SDK, bukan untuk password keystore.
  Jangan pakai `local.properties` untuk signing.

### 1.4 Keputusan yang masih terbuka (di luar wewenang dokumen ini)

Keputusan K1–K6 di RELEASE.md §3.1 masih menunggu jawaban Malik:
di mana keystore disimpan (K1), siapa memegang password (K2), alias &
masa berlaku kunci (K3), kunci baru vs kunci lama (K4 — wajib kunci baru),
cadangan keystore (K5), dan status update menimpa APK asli (K6 — hampir
pasti TIDAK mungkin, instalasi baru). **Draf di dokumen ini tidak
mengambil satu pun keputusan itu** — draf ini bekerja dengan keputusan
apa pun, selama keystore + kredensialnya tersedia di mesin build pada
saat build (lihat §5).

### 1.5 Catatan selisih angka (untuk koordinator, bukan bagian signing)

RELEASE.md (refresh 2026-12-21) menghitung **252 `@Test`** Kotlin,
sementara brief tugas R5 menyebut **304+ `@Test`**. Selisih ini tidak
berpengaruh pada signing config, tetapi koordinator perlu memastikan
angka mana yang benar sebelum rilis. Yang tidak berubah: **0 tes Kotlin
dieksekusi** — gate Gradle masih BLOKIR, dan build APK pertama (debug
maupun rilis) belum pernah terjadi.

---

## 2. Prinsip desain signing config ini

1. **Tidak ada kredensial di repo.** `storeFile`, `storePassword`,
   `keyAlias`, `keyPassword` tidak pernah ditulis literal di
   `app/build.gradle.kts` maupun file ter-track lainnya. Build file hanya
   *membaca* nilai dari luar repo.
2. **Gagal keras, bukan gagal diam-diam.** Bila kredensial tidak tersedia
   saat build rilis, build harus BERHENTI dengan pesan jelas — bukan
   diam-diam menghasilkan APK unsigned atau APK yang ditandatangani
   debug keystore. (Lihat `?: throw GradleException(...)` di §3.1.)
3. **Release tidak pernah memakai debug keystore.** Debug keystore
   dibuat otomatis per mesin (`~/.android/debug.keystore`), passwordnya
   publik (`android`), dan berbeda di tiap mesin. APK rilis yang
   ditandatangani kunci debug = APK yang bisa dipalsukan siapa saja.
4. **Satu keystore untuk semua rilis berikutnya.** Sejak v1.0.0 dirilis
   dengan keystore baru, v1.0.1 dan seterusnya WAJIB memakai keystore
   yang sama (RELEASE.md §3.4). Kehilangan keystore = pengguna harus
   uninstall + instal ulang selamanya; tidak ada jalan pemulihan.
5. **Skema penandatanganan bawaan AGP.** Android Gradle Plugin 8.x
   secara default mengaktifkan penandatanganan APK Signature Scheme
   v1 + v2 (v2 wajib untuk Android 7.0+; v1 untuk kompatibilitas lama).
   Tidak perlu override `isV1SigningEnabled` / `isV2SigningEnabled`
   kecuali ada alasan khusus — biarkan default.
6. **Minify tetap mati untuk v1.0.0.** `isMinifyEnabled = false` dipertahankan
   apa adanya sesuai RELEASE.md §1.3 poin 2, sampai koordinator/Malik
   memutuskan R8 — bila R8 diaktifkan nanti, wajib ada aturan keep untuk
   `uniffi.musictoday_core` dan JNA, lalu APK diuji ulang penuh.

---

## 3. Draf blok signingConfigs + buildTypes release

Draf di bawah ini ditulis dalam Kotlin DSL, mengikuti gaya
`app/build.gradle.kts` yang ada. **Ini draf dokumen — jangan tempel ke
build file sebelum:** (a) keputusan K1–K6 dijawab Malik, (b) keystore
dibuat di luar repo (§5), (c) revisi putaran 2 selesai (file panas),
dan (d) gate Gradle selesai sehingga build bisa diuji.

### 3.1 Blok `signingConfigs` (draf — ditempatkan di dalam `android { ... }`, sebelum `buildTypes`)

```kotlin
signingConfigs {
    create("release") {
        // Semua nilai dibaca dari LUAR repo, dengan urutan:
        //   1. variabel lingkungan (dipakai saat build rilis oleh pemegang kunci)
        //   2. properti Gradle pengguna (~/.gradle/gradle.properties, di luar repo)
        // Bila tidak ada di keduanya, build BERHENTI (bukan fallback ke debug).
        val storeFilePath = System.getenv("MUSICTODAY_STORE_FILE")
            ?: project.findProperty("MUSICTODAY_STORE_FILE") as String?
            ?: throw GradleException(
                "Signing rilis tidak dikonfigurasi: set variabel lingkungan " +
                "MUSICTODAY_STORE_FILE (atau properti MUSICTODAY_STORE_FILE " +
                "di ~/.gradle/gradle.properties). Lihat docs/analysis/RELEASE-SIGNING.md §4."
            )
        storeFile = file(storeFilePath)
        storePassword = System.getenv("MUSICTODAY_STORE_PASSWORD")
            ?: project.findProperty("MUSICTODAY_STORE_PASSWORD") as String?
            ?: throw GradleException("MUSICTODAY_STORE_PASSWORD belum di-set.")
        keyAlias = System.getenv("MUSICTODAY_KEY_ALIAS")
            ?: project.findProperty("MUSICTODAY_KEY_ALIAS") as String?
            ?: throw GradleException("MUSICTODAY_KEY_ALIAS belum di-set.")
        keyPassword = System.getenv("MUSICTODAY_KEY_PASSWORD")
            ?: project.findProperty("MUSICTODAY_KEY_PASSWORD") as String?
            ?: throw GradleException("MUSICTODAY_KEY_PASSWORD belum di-set.")
    }
}
```

### 3.2 Blok `buildTypes` lengkap (draf — menggantikan blok `buildTypes` yang ada)

```kotlin
buildTypes {
    debug {
        // Sengaja eksplisit: debug memakai debug keystore bawaan AGP
        // (~/.android/debug.keystore, dibuat otomatis per mesin).
        // Debug keystore TIDAK PERNAH dipakai untuk rilis — lihat §3.3.
        // isDebuggable default true untuk debug; jangan ubah.
        signingConfig = signingConfigs.getByName("debug")
    }
    release {
        // WAJIB: rilis memakai signing config rilis di atas.
        // Tanpa baris ini, assembleRelease menghasilkan APK unsigned.
        signingConfig = signingConfigs.getByName("release")
        isMinifyEnabled = false
        proguardFiles(
            getDefaultProguardFile("proguard-android-optimize.txt"),
            "proguard-rules.pro"
        )
    }
}
```

### 3.3 Penjelasan tiap baris

| Baris | Maksud | Mengapa begitu |
|---|---|---|
| `signingConfigs { create("release") { ... } }` | Mendefinisikan satu konfigurasi signing bernama `release`. | Nama `release` adalah konvensi AGP; `buildTypes.release` merujuknya lewat `getByName("release")`. |
| `System.getenv("MUSICTODAY_STORE_FILE")` | Baca path file keystore dari variabel lingkungan. | Path keystore hanya diketahui pemegang kunci (Malik) dan hanya ada di mesin build; tidak pernah masuk repo. |
| `?: project.findProperty("MUSICTODAY_STORE_FILE") as String?` | Fallback: baca dari properti Gradle pengguna. | Memungkinkan build lewat `~/.gradle/gradle.properties` (di luar repo) bila variabel lingkungan tidak dipakai. `findProperty` mengembalikan `null` bila tidak ada — aman, tidak throw. |
| `?: throw GradleException("Signing rilis tidak dikonfigurasi: ...")` | Bila kedua sumber kosong, build berhenti dengan pesan jelas. | **Ini pengaman terpenting.** Tanpa ini, build rilis bisa lolos diam-diam tanpa signing (APK unsigned) atau — lebih buruk — jatuh ke debug keystore. Pesan error menunjuk ke dokumen ini. |
| `storeFile = file(storeFilePath)` | File keystore (`.jks` / `.keystore`) yang dipakai. | `file(...)` menerima path absolut maupun relatif terhadap direktori proyek — pakai path absolut ke lokasi di luar repo (lihat §4). |
| `storePassword = ...` | Password pembuka keystore. | Hanya pemegang kunci yang tahu (K2: hanya Malik). Tidak pernah ditulis di file mana pun di repo. |
| `keyAlias = ...` | Nama alias kunci di dalam keystore. | Dicatat Malik bersama keystore (K3). Alias yang salah = build gagal dengan `key not found` — gagal keras, mudah didiagnosis. |
| `keyPassword = ...` | Password kunci (bisa sama dengan `storePassword`, bisa berbeda). | Dipisah dari `storePassword` karena `keytool` mengizinkan keduanya berbeda; draf ini membaca keduanya terpisah agar tidak berasumsi. |
| `debug { signingConfig = signingConfigs.getByName("debug") }` | Debug memakai signing config `debug` bawaan AGP. | Dibuat eksplisit agar terlihat di file: debug punya jalurnya sendiri dan **tidak pernah** dipakai `release`. Sebelumnya blok `debug` tidak ada (implisit) — eksplisit lebih aman untuk audit. |
| `release { signingConfig = signingConfigs.getByName("release") }` | Rilis memakai signing config rilis. | Satu baris ini yang membedakan APK rilis yang bisa dipasang dari APK unsigned. |
| `isMinifyEnabled = false` (di release) | Tidak berubah dari kondisi saat ini. | Keputusan R8 masih terbuka (RELEASE.md §1.3 poin 2). Jangan ubah di pekerjaan signing ini. |
| `proguardFiles(...)` (di release) | Tidak berubah dari kondisi saat ini. | File ProGuard sudah ada; dengan minify mati, file ini tidak berpengaruh — dibiarkan agar pengaktifan R8 nanti tidak lupa memakainya. |

### 3.4 Yang sengaja TIDAK ada di draf ini

- **Tidak ada nilai literal kredensial.** Tidak ada path keystore nyata,
  alias nyata, atau password — semuanya placeholder/env var.
- **Tidak ada `isV1SigningEnabled` / `isV2SigningEnabled`.** Default AGP 8.x
  (v1 + v2 aktif) sudah benar untuk `minSdk 24` / `targetSdk 35`.
  Bila nanti ada alasan menonaktifkan v1 (mis. kebijakan Play Store),
  itu keputusan terpisah, bukan bagian draf ini.
- **Tidak ada `buildTypes` lain** (mis. `staging` / `benchmark`).
  Proyek ini hanya punya debug + release; menambah varian adalah
  keputusan koordinator, bukan kebutuhan rilis v1.0.0.
- **Tidak ada perubahan `defaultConfig`.** `versionCode = 1` /
  `versionName = "1.0.0"` / `applicationId = "com.musictoday"` sudah
  benar untuk v1.0.0 (RELEASE.md §1.3 poin 1).

---

## 4. Di mana kredensial disimpan (di luar repo)

Dua opsi yang disetujui — pilih salah satu per build, jangan campur
kredensial yang sama di dua tempat. **Keduanya di luar repo.**

### Opsi A (disarankan): variabel lingkungan saat build

Diisi oleh pemegang kunci di shell mesin build, hanya untuk durasi build:

```bash
export MUSICTODAY_STORE_FILE="<PATH_KEYSTORE_MILIK_MALIK>"
export MUSICTODAY_STORE_PASSWORD="<PASSWORD_KEYSTORE_MILIK_MALIK>"
export MUSICTODAY_KEY_ALIAS="<ALIAS_KUNCI_MILIK_MALIK>"
export MUSICTODAY_KEY_PASSWORD="<PASSWORD_KUNCI_MILIK_MALIK>"
```

Kelebihan: tidak ada file yang menyimpan password; nilai hilang saat
shell ditutup (atau di-`unset` setelah build). Kekurangan: harus diisi
ulang tiap sesi build. Setelah build selesai, jalankan `unset` untuk
keempat variabel.

> Catatan keamanan: jangan menulis keempat baris di atas dengan nilai
> asli ke file `.bash_history`, skrip, atau chat. Ketik langsung di
> shell interaktif, atau isi lewat prompt password manager.

### Opsi B: `~/.gradle/gradle.properties` (properti global pengguna)

File di home directory pemegang kunci — **bukan** `gradle.properties` di
root repo (yang ter-track, lihat §1.3). Isi dengan placeholder berikut,
diganti nilai asli oleh Malik:

```properties
MUSICTODAY_STORE_FILE=<PATH_KEYSTORE_MILIK_MALIK>
MUSICTODAY_STORE_PASSWORD=<PASSWORD_KEYSTORE_MILIK_MALIK>
MUSICTODAY_KEY_ALIAS=<ALIAS_KUNCI_MILIK_MALIK>
MUSICTODAY_KEY_PASSWORD=<PASSWORD_KUNCI_MILIK_MALIK>
```

Kelebihan: build rilis bisa dijalankan tanpa mengetik ulang tiap kali.
Kekurangan: password tersimpan di file teks di disk — file ini harus
berada di perangkat milik Malik dengan permission ketat
(`chmod 600 ~/.gradle/gradle.properties`) dan TIDAK PERNAH disalin ke
VPS, repo, atau Drive bersama.

### Yang dilarang (diulang dari RELEASE.md §3.2)

1. Password keystore TIDAK BOLEH masuk repo, chat, log, screenshot,
   atau file mana pun di workspace ini. Bila pernah tertulis, password
   dianggap bocor dan keystore harus diganti sebelum rilis.
2. File keystore (`.jks` / `.keystore`) TIDAK BOLEH masuk repo —
   tidak di-commit, tidak di-upload, tidak dilampirkan di chat.
3. Signing config TIDAK ditulis di `build.gradle.kts` sebagai nilai
   literal — hanya sebagai pembacaan properti (draf §3.1).

---

## 5. Langkah penerapan setelah keystore dibuat (di luar repo)

Urutan ini dijalankan **setelah** keputusan K1–K6 dijawab Malik dan
**setelah** gate Gradle selesai (build harus bisa diuji). Langkah 1–3
dilakukan Malik/pemegang kunci; langkah 4–5 oleh koordinator/agen revisi;
langkah 6–7 di mesin build.

### Langkah 1 — Buat keystore baru (Malik, di perangkatnya)

Keystore WAJIB baru (K4 — bukan kunci debug APK asli, yang memang tidak
kita miliki). Perintah contoh — ganti semua `<...>` dengan nilai asli,
jangan simpan perintah berisi nilai asli ke file:

```bash
keytool -genkeypair -v \
  -keystore "<PATH_KEYSTORE_MILIK_MALIK>" \
  -alias "<ALIAS_KUNCI_MILIK_MALIK>" \
  -keyalg RSA -keysize 2048 \
  -validity 9125 \
  -storepass "<PASSWORD_KEYSTORE_MILIK_MALIK>" \
  -keypass "<PASSWORD_KUNCI_MILIK_MALIK>"
```

- `-validity 9125` = 25 tahun (standar Android yang disarankan, K3).
  Jangan pakai validity pendek — kunci yang kedaluwarsa tidak bisa
  diganti tanpa memaksa semua pengguna instal ulang.
- `keytool` akan meminta data sertifikat (nama, organisasi, kota,
  negara). Isi dengan data Malik — ini sertifikat self-signed, bukan
  sertifikat dari CA, dan itu normal untuk sideload (sama seperti APK
  asli yang self-signed).
- Simpan jawaban `-dname` beserta alias dan tanggal pembuatan bersama
  keystore (K3).

### Langkah 2 — Cadangkan keystore SEBELUM rilis pertama (Malik, K5)

1. Salin file keystore ke media kedua milik Malik (mis. USB / vault
   kedua) — cadangan terenkripsi.
2. Catat di tempat yang sama amannya dengan password: path keystore,
   alias, tanggal pembuatan, masa berlaku, dan fingerprint SHA-256
   (lihat langkah 3).
3. Uji cadangan: salin kembali ke perangkat lain dan verifikasi
   fingerprint-nya cocok (langkah 3) — cadangan yang tidak pernah diuji
   sama dengan tidak punya cadangan.

### Langkah 3 — Catat fingerprint sertifikat rilis (Malik)

```bash
keytool -list -v -keystore "<PATH_KEYSTORE_MILIK_MALIK>" \
  -alias "<ALIAS_KUNCI_MILIK_MALIK>"
```

Salin nilai `SHA256` dan `SHA1` ke RELEASE.md §3.3 (yang saat ini masih
`(BELUM ADA)`) dan ke catatan rilis. Fingerprint inilah yang dipakai
pengguna/koordinator memverifikasi APK (§6). **Fingerprint boleh
dicatat dan disebar — fingerprint bukan rahasia.** Yang rahasia hanya
file keystore dan kedua password.

### Langkah 4 — Tempel draf §3 ke `app/build.gradle.kts` (koordinator/agen revisi)

1. Tunggu revisi putaran 2 selesai — `app/build.gradle.kts` saat ini
   file panas yang sedang diubah agen revisi.
2. Tempel blok `signingConfigs` (§3.1) di dalam `android { ... }`,
   sebelum `buildTypes`.
3. Ganti blok `buildTypes` yang ada dengan draf §3.2 (tambah blok
   `debug` eksplisit + satu baris `signingConfig` di `release`).
4. Jangan ubah apa pun selain itu: `defaultConfig`, `isMinifyEnabled`,
   `proguardFiles`, dependensi, dan `sourceSets` tidak disentuh.
5. Verifikasi dengan `git diff app/build.gradle.kts`: diff hanya
   menunjukkan dua blok tersebut, dan **tidak ada nilai kredensial
   literal** di diff.

### Langkah 5 — Isi kredensial di mesin build (pemegang kunci, saat build)

Pilih Opsi A atau Opsi B dari §4. Bila memakai Opsi A, isi keempat
variabel lingkungan di shell yang sama dengan perintah build, dan
`unset` setelah build selesai.

### Langkah 6 — Build APK rilis pertama (mesin build, setelah gate Gradle)

```bash
./gradlew :app:assembleRelease
```

- Build HARUS gagal keras bila kredensial tidak di-set (pesan
  `GradleException` dari §3.1) — itu perilaku yang benar, bukan bug.
- Bila build gagal dengan `key not found` / `Keystore was tampered
  with` / `Cannot recover key`, yang salah adalah alias atau password
  (K2/K3) — periksa nilai di §4, jangan ubah build file.
- APK hasil build ada di `app/build/outputs/apk/release/app-release.apk`
  (path ini sudah di-ignore git via `app/release/`).

### Langkah 7 — Verifikasi (lihat §6), lalu lanjutkan checklist rilis

Build rilis pertama yang lolos verifikasi §6 menutup item 3 dan 11
checklist RELEASE.md §2 (build APK + verifikasi signature). Item 4–7
(ukuran ≤5 MB, cold start, RAM, uji HP kentang) tetap harus diukur
terhadap APK ini sebelum rilis.

---

## 6. Daftar verifikasi setelah build pertama

Jalankan semua pemeriksaan di bawah ini terhadap
`app/build/outputs/apk/release/app-release.apk` sebelum APK dibagikan
ke siapa pun. Semua perintah memakai `apksigner` / `zipalign` /
`aapt2` dari Android SDK build-tools — tidak perlu Gradle.

### 6.1 Verifikasi tanda tangan (wajib)

```bash
# 1. Verifikasi lengkap: skema v1/v2 + rantai sertifikat
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

Yang harus terlihat:

- [ ] `Verifies` / `Verified using v1 scheme (JAR signing): true`
- [ ] `Verified using v2 scheme (APK Signature Scheme v2): true`
- [ ] `Number of signers: 1`
- [ ] Fingerprint `SHA-256 digest` pada sertifikat **cocok persis**
      dengan yang dicatat di RELEASE.md §3.3 (langkah 3 dari §5).
      Bila tidak cocok, APK ditandatangani kunci yang salah — JANGAN
      dibagikan.
- [ ] Tidak ada `WARNING` tentang sertifikat debug atau `CN=Android Debug`.

```bash
# 2. Periksa alignment (APK rilis wajib zipalign; assembleRelease sudah melakukannya,
#    perintah ini hanya konfirmasi)
zipalign -c -v 4 app/build/outputs/apk/release/app-release.apk
```

- [ ] Keluaran berakhir tanpa error (`Verification succesful`).

```bash
# 3. Pemeriksaan silang dengan jarsigner (opsional, untuk skema v1)
jarsigner -verify -verbose -certs app/build/outputs/apk/release/app-release.apk
```

- [ ] `jar verified.` dan nama alias kunci rilis tercantum (bukan
      `Android Debug`).

### 6.2 Verifikasi APK BUKAN debug keystore (wajib — jebakan §3.3)

```bash
# Fingerprint debug keystore mesin build (untuk perbandingan — harus BERBEDA)
keytool -list -v -keystore ~/.android/debug.keystore -storepass android -alias androiddebugkey \
  | grep -E "SHA256|SHA1"
```

- [ ] Fingerprint APK rilis (§6.1) **berbeda** dari fingerprint debug
      keystore di atas. Bila sama, APK rilis keliru ditandatangani kunci
      debug — build ulang setelah memeriksa `signingConfig` di §3.2.
- [ ] `aapt2 dump badging` tidak menunjukkan `application-debuggable`
      (APK rilis tidak boleh debuggable):

```bash
aapt2 dump badging app/build/outputs/apk/release/app-release.apk | grep -E "package:|application-debuggable|sdkVersion|targetSdkVersion"
```

- [ ] `package: name='com.musictoday' versionCode='1' versionName='1.0.0'`
- [ ] `sdkVersion:'24'` dan `targetSdkVersion:'35'`
- [ ] Tidak ada baris `application-debuggable` (bila ada, build
      keliru memakai varian debug — periksa perintah build: harus
      `assembleRelease`, bukan `assembleDebug`).

### 6.3 Verifikasi ukuran & instalasi (wajib sebelum rilis)

- [ ] Ukuran APK dicatat dan dibandingkan dengan target **≤5 MB**
      (RELEASE.md §2 item 4). Bila melebihi, gate rilis berlaku: tidak
      rilis kecuali pengecualian dicatat dan disetujui Malik. Ukur juga
      dengan `scripts/measure-apk.sh` (Task 6).
- [ ] APK terpasang di perangkat uji **setelah uninstall APK asli**
      (RELEASE.md §3.4 — update menimpa hampir pasti tidak mungkin
      karena kunci berbeda; jangan uji instalasi menimpa sebagai skenario
      sukses).
- [ ] Setelah instalasi, jalankan alur utama: cari → putar → lirik →
      favorit → unduh (RELEASE.md §2 item 7), termasuk skenario layar
      terkunci 30 menit bila perangkat tersedia.
- [ ] `adb shell dumpsys package com.musictoday | grep -i version`
      menunjukkan `versionCode=1 versionName=1.0.0`.

### 6.4 Pencatatan hasil verifikasi

- [ ] Fingerprint SHA-256 APK rilis dicatat di RELEASE.md §3.3.
- [ ] Hasil `apksigner verify` (ringkas: v1/v2 true, 1 signer,
      fingerprint cocok) dicatat di RELEASE.md §2 item 11 → status
      berubah dari BELUM menjadi SIAP.
- [ ] Ukuran APK + hasil `measure-apk.sh` dicatat di RELEASE.md §2
      item 4 dan §4 (tabel target performa).
- [ ] Bila ada satu saja item §6.1–§6.2 gagal, APK TIDAK dibagikan —
      ulangi dari langkah yang relevan di §5, jangan "memperbaiki"
      dengan menandatangani ulang memakai kunci lain.

---

## 7. Risiko & jebakan yang sudah diantisipasi

| # | Risiko | Antisipasi di draf ini |
|---|---|---|
| R1 | Build rilis lolos tanpa signing (APK unsigned) | `signingConfig = signingConfigs.getByName("release")` wajib di `release` (§3.2) + `GradleException` bila kredensial kosong (§3.1). |
| R2 | Rilis keliru memakai debug keystore | Blok `debug` eksplisit dengan jalurnya sendiri (§3.2); verifikasi §6.2 membandingkan fingerprint dan memeriksa `application-debuggable`. |
| R3 | Password/path keystore bocor ke repo | Tidak ada nilai literal di draf; kredensial hanya lewat env var / `~/.gradle/gradle.properties`; `gradle.properties` repo ter-track sehingga tidak boleh diisi (§1.3, §4). |
| R4 | Keystore hilang sebelum/sesudah rilis | K5: cadangan wajib SEBELUM rilis pertama + uji cadangan (§5 langkah 2). Tidak ada pemulihan bila kunci hilang. |
| R5 | Kunci kedaluwarsa di tengah jalan | `-validity 9125` (25 tahun) di langkah 1 §5; dicatat bersama keystore (K3). |
| R6 | Alias salah / password salah saat build | Gagal keras dengan pesan `keytool`/Gradle yang jelas — periksa nilai §4, jangan ubah build file (§5 langkah 6). |
| R7 | Pengguna APK asli gagal update menimpa | Sudah diputuskan di RELEASE.md §3.4/§3.6: instalasi baru + uninstall dulu; ditulis jujur di release notes (§4 RELEASE.md). Bukan masalah signing config. |
| R8 | R8/minify merusak binding UniFFI/JNA | Di luar cakupan draf ini — `isMinifyEnabled` tetap `false` (§2 poin 6); bila diaktifkan nanti, wajib aturan keep + uji ulang penuh. |

---

## 8. Yang TIDAK dilakukan dokumen ini

- Tidak mengubah `app/build.gradle.kts` (file panas, revisi putaran 2).
- Tidak membuat keystore, tidak meminta/menyimpan password.
- Tidak menjalankan Gradle dalam bentuk apa pun (BLOKIR TOTAL).
- Tidak memutuskan K1–K6 (menunggu Malik), tidak memilih kanal update
  (RELEASE.md §3.5), tidak memutuskan R8/minify atau APK per-ABI.
- Tidak mengklaim tes Kotlin lolos atau APK sudah bisa di-build —
  keduanya masih menunggu gate Gradle.

---

## Riwayat dokumen

| Tanggal | Perubahan |
|---|---|
| 2026-12-21 | Dibuat (agen R5). Sumber: `app/build.gradle.kts` + `docs/RELEASE.md` (HEAD `4126baf`). Temuan: 0 kemunculan `signing` di build file; `.gitignore` sudah melindungi `*.keystore`/`*.jks`/`local.properties`; `gradle.properties` repo ter-track dan kosong dari properti signing. Draf signingConfigs + buildTypes release (§3), dua opsi penyimpanan kredensial di luar repo (§4), langkah penerapan 7 langkah (§5), daftar verifikasi §6. |
