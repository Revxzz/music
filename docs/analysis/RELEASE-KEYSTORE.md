# Analisis Keputusan Keystore K1–K6 — Rilis MusicToday Rebuild v1.0.0

- **Tanggal analisis:** 21 Desember 2026
- **Penulis:** Worker R1 (Rilis — analisis keputusan keystore K1–K6), tim rebuild MusicToday
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Sumber yang dibaca:** `docs/RELEASE.md` (§3, keputusan K1–K6; §1 versioning; §2 checklist), `app/build.gradle.kts` (baca saja), `.gitignore`
- **Status dokumen ini:** BAHAN KEPUTUSAN untuk Malik — **bukan keputusan**. Tidak ada satu pun keputusan K1–K6 yang diputuskan di sini; setiap bagian ditutup dengan rekomendasi yang masih menunggu jawaban Malik.
- **Batasan yang dipatuhi:** analisis baca-saja; **tidak ada keystore dibuat**, tidak ada password/nilai kredensial ditulis di file mana pun, tidak ada perubahan kode, tidak ada Gradle/gradlew yang dijalankan, tidak ada commit.

---

## 0. Fakta dasar yang sudah terverifikasi dari sumber

Fakta-fakta ini adalah fondasi seluruh analisis di bawah. Semuanya dibaca langsung dari repo pada HEAD `4126baf`.

### 0.1 Keadaan `app/build.gradle.kts` saat ini

| Fakta | Nilai / keadaan |
|---|---|
| `applicationId` | `com.musictoday` (sama dengan APK asli — sengaja, lihat K6) |
| `versionName` / `versionCode` | `1.0.0` / `1` (sama dengan APK asli) |
| `minSdk` / `targetSdk` / `compileSdk` | 24 / 35 / 35 |
| Blok `signingConfigs` | **TIDAK ADA** — belum ada konfigurasi signing apa pun di file ini |
| Blok `buildTypes.release` | Hanya `isMinifyEnabled = false` + `proguardFiles(...)` |
| Referensi ke keystore / password / `key.properties` | **TIDAK ADA** |

Artinya: kondisi file saat ini sudah benar dari sisi keamanan — tidak ada rahasia apa pun yang bocor lewat build script. Signing rilis **harus** disuntikkan saat build lewat properti lokal / variabel lingkungan di mesin build, bukan ditulis di file ini. Bila suatu saat ada yang menambahkan `signingConfigs` ke file ini, aturannya tetap: hanya membaca path/password dari properti luar repo, tidak pernah menulis nilai literal.

### 0.2 Keadaan `.gitignore` saat ini — sudah bagus, ada satu celah

| Pola di `.gitignore` | Status |
|---|---|
| `*.keystore`, `*.jks` | ✅ Ada — file keystore tidak akan ter-commit |
| `local.properties` | ✅ Ada (tertulis dua kali) |
| `app/release/` | ✅ Ada — APK rilis tidak akan ter-commit |
| `key.properties` | ❌ **TIDAK ADA** — celah |

Celah ini penting karena pola signing Android yang paling umum memakai file `key.properties` (berisi `storePassword` dan `keyPassword` dalam teks polos). Bila seseorang nanti memakai pola itu tanpa menambahkan `key.properties` ke `.gitignore`, password akan ter-commit. Rekomendasi terkait ada di §5 dan §7. Sampai celah itu ditutup, pola yang aman adalah memakai `local.properties` (sudah di-ignore) atau variabel lingkungan, bukan `key.properties`.

### 0.3 Konteks rilis yang memengaruhi semua keputusan

- **Tidak ada Play Store.** Aplikasi ini didistribusikan sideload (APK dibagikan langsung lewat kanal yang belum diputuskan — RELEASE.md §3.5). Konsekuensinya besar: **tidak ada Play App Signing**, yaitu tidak ada Google yang menyimpan cadangan kunci. Keystore yang dibuat Malik adalah satu-satunya kunci di dunia yang bisa menandatangani update aplikasi ini. Hilang = hilang selamanya (lihat §6).
- **Keystore belum ada.** RELEASE.md §3.3 (fingerprint SHA-256/SHA-1, alias, masa berlaku) masih kosong. Build rilis tidak bisa dimulai sebelum K1–K5 diputuskan dan keystore dibuat.
- **Biaya target Rp0.** Semua alat yang dibutuhkan sudah gratis: `keytool` (bagian dari JDK yang sudah dipakai build), password manager gratis (KeePassXC / Bitwarden tier gratis), dan media cadangan milik sendiri (USB). Tidak ada satu pun keputusan di bawah ini yang membutuhkan layanan berbayar.
- **Satu kunci, satu identitas.** Sejak v1.0.0 dirilis dengan keystore baru, **semua** update berikutnya (v1.0.1 dst.) wajib memakai keystore yang sama. Keputusan K1–K6 karena itu bukan keputusan sekali rilis — ini keputusan permanen untuk seluruh umur aplikasi.

---

## 1. K1 — Di mana keystore disimpan?

### Pertanyaan

Di perangkat / media apa file keystore (`.jks` / `.keystore`) disimpan, dan siapa yang mengendalikannya?

### Opsi dan konsekuensi

| Opsi | Keamanan | Biaya | Kemudahan rilis sideload | Risiko kehilangan kunci |
|---|---|---|---|---|
| **(a) Di laptop/PC Malik sendiri, di luar repo dan di luar VPS** | Tinggi — file berada di perangkat fisik yang dikendalikan Malik; tidak ada pihak ketiga yang menyimpan salinannya. Risiko utama adalah perangkat hilang/rusak/dicuri. | Rp0 | Sedang — build rilis hanya bisa dilakukan di perangkat itu (atau file harus dipindahkan dengan aman tiap kali build, yang justru menambah risiko). | Tinggi bila tanpa cadangan (lihat K5); satu perangkat = satu titik kegagalan. |
| **(b) Di penyimpanan terenkripsi milik Malik (password manager / vault)** | Tinggi — file terenkripsi dengan kunci yang hanya diketahui Malik; aman dari pencurian perangkat dan dari intip isi. Keamanan setara dengan kekuatan master password vault. | Rp0 (KeePassXC gratis; Bitwarden tier gratis) | Sedang — file harus diunduh/diekstrak ke mesin build tiap kali rilis, lalu dihapus setelah build. Satu langkah tambahan, tapi langkah yang aman. | Rendah — vault biasanya tersinkron / punya cadangan sendiri, dan salinan tetap terenkripsi bila vault bocor. |
| **(c) Di mesin build khusus (mis. VPS / server build)** | Rendah — file berada di mesin yang terekspos internet, dioperasikan/diawasi pihak lain, dan bisa diakses siapa pun yang memegang akses server. Sekali server dibobol, kunci ikut bocor. Juga bertentangan dengan aturan tim ("bukan di VPS"). | Rp0 (VPS sudah ada) tapi biaya keamanannya mahal | Tinggi — build bisa dilakukan kapan saja dari mana saja. | Sedang — tergantung cadangan server; tapi kehilangan di sini sering berarti kebocoran, bukan sekadar kehilangan. |
| **(d) Di Google Drive / cloud bersama** | Rendah — file berada di server pihak ketiga, di luar kendali penuh Malik; tautan/salinan bisa tersebar tanpa jejak; akun yang diretas = kunci bocor. | Rp0 | Tinggi — mudah diakses dari mana saja. | Rendah (cloud jarang kehilangan file) — tapi risiko di sini bukan kehilangan, melainkan **kebocoran**. |
| **(e) Di repo (termasuk repo privat)** | Sangat rendah — repo disalin ke banyak mesin (agen, clone, backup), riwayat Git menyimpan file selamanya sekalipun dihapus dari commit terbaru; sekali ter-commit, kunci dianggap bocor. | Rp0 | Sangat tinggi — dan justru itu bahayanya. | Sangat rendah — tapi tidak relevan, karena kunci di repo sudah bocor sejak awal. |

### Rekomendasi: (a) + (b) — gabungan, bukan salah satu

File keystore utama di perangkat pribadi Malik (laptop/PC), **di luar repo dan di luar VPS**, dengan salinan cadangan terenkripsi di vault milik Malik (lihat K5 untuk detail cadangan). Alasannya:

1. **(a) saja tidak cukup** — satu perangkat tanpa cadangan adalah bom waktu (K5).
2. **(b) saja merepotkan tiap rilis** — mengekstrak file dari vault setiap build menambah langkah dan godaan untuk "menyimpan sementara" di tempat yang tidak aman.
3. **(c), (d), dan (e) ditolak** — ketiganya memindahkan kunci ke tangan pihak ketiga atau ke tempat yang tersebar. Untuk aplikasi sideload tanpa Play App Signing, kunci adalah satu-satunya identitas aplikasi; tidak ada alasan yang membenarkan menyerahkannya ke server/cloud/repo.
4. **Kombinasi (a)+(b) menjaga prinsip "kunci tidak pernah meninggalkan kendali Malik"** sambil menutup risiko kehilangan perangkat.

**Yang masih harus dijawab Malik:** perangkat mana tepatnya (laptop/PC yang mana), dan vault mana (KeePassXC lokal / Bitwarden / lainnya).

---

## 2. K2 — Siapa memegang password keystore?

### Pertanyaan

Siapa yang mengetahui password keystore (dan password kunci di dalamnya), dan bagaimana password itu disimpan?

### Klarifikasi penting: "siapa" dan "di mana" adalah dua pertanyaan berbeda

RELEASE.md §3.1 mencantumkan "(c) disimpan di password manager" sebagai pilihan *pemegang* password. Itu pencampuran dua hal: password manager adalah **tempat menyimpan**, bukan **orang yang memegang**. Rekomendasi di bawah memisahkan keduanya:

- **Pemegang:** hanya Malik (opsi a), atau Malik + satu orang kepercayaan (opsi b).
- **Tempat menyimpan:** password manager / vault milik pemegang — ini bukan opsi alternatif, melainkan cara penyimpanan yang wajib untuk opsi mana pun.

### Opsi dan konsekuensi

| Opsi (pemegang) | Keamanan | Biaya | Kemudahan rilis sideload | Risiko kehilangan kunci |
|---|---|---|---|---|
| **(a) Hanya Malik** | Tertinggi — satu orang = permukaan serangan terkecil; tidak ada risiko orang kedua bocor, lalai, atau berkonflik. | Rp0 | Paling lambat — setiap build rilis butuh Malik hadir / memasukkan password sendiri. Tidak ada rilis bila Malik tidak bisa dihubungi. | Risiko "bus factor 1": bila Malik lupa password atau tidak bisa mengaksesnya, kunci hilang (lihat §6). Risiko ini diatasi dengan penyimpanan yang benar, bukan dengan menambah pemegang. |
| **(b) Malik + satu orang kepercayaan** | Menurun — setiap pemegang tambahan adalah titik bocor tambahan; kepercayaan tidak bisa diaudit oleh alat. | Rp0 | Lebih cepat — rilis bisa jalan saat Malik berhalangan. | Lebih rendah terhadap kelupaan, lebih tinggi terhadap kebocoran dan perselisihan. |
| **(c) Password ditulis di catatan/file/chat agar "tidak lupa"** | Sangat rendah — ini bukan opsi pemegang, ini kebocoran yang tertunda. Sekali tertulis di tempat yang tersebar (chat, log, screenshot, file workspace), password dianggap bocor. | Rp0 | Tampak mudah — dan justru itu bahayanya. | Rendah terhadap lupa, fatal terhadap keamanan. **Ditolak mentah-mentah** (aturan tak bisa dinegosiasikan RELEASE.md §3.2 poin 1). |

### Rekomendasi: (a) — hanya Malik, disimpan di password manager milik Malik

1. **Release engineer / koordinator / agen TIDAK PERLU tahu password.** Build rilis dilakukan di hadapan Malik, atau password dimasukkan Malik sendiri saat build (diketik langsung, tidak dikirim lewat chat/file). Ini sudah rekomendasi RELEASE.md §3.1 dan saya dukung penuh.
2. **Password disimpan di password manager milik Malik** (bukan di kepala semata, bukan di catatan). Alasannya: manusia lupa; password manager tidak. Risiko "Malik lupa password" pada opsi (a) adalah risiko nyata, dan password manager adalah jawaban yang benar — bukan menambah orang kedua.
3. **Opsi (b) hanya dipertimbangkan bila** ada rencana suksesi yang nyata (mis. aplikasi ini akan diteruskan orang lain bila Malik berhenti). Sampai ada kebutuhan itu, (b) hanya menambah risiko tanpa manfaat.

**Yang masih harus dijawab Malik:** konfirmasi bahwa hanya Malik yang memegang password, dan password manager mana yang dipakai. Bila Malik memilih (b), nama orang kepercayaan itu harus dicatat (oleh Malik sendiri, di luar repo).

---

## 3. K3 — Alias kunci & masa berlaku kunci

### Pertanyaan

Alias apa yang dipakai untuk kunci di dalam keystore, berapa lama kunci berlaku, dan di mana informasi itu dicatat?

### Opsi dan konsekuensi

| Aspek | Opsi | Konsekuensi |
|---|---|---|
| **Alias** | Nama deskriptif, mis. `musictoday-release` | Mudah dikenali saat build/verify; tidak ada dampak keamanan (alias bukan rahasia — alias terlihat di output `keytool -list` dan `apksigner verify`). Hindari alias generik seperti `key0`/`mykey` yang membingungkan bila suatu saat ada lebih dari satu kunci di keystore yang sama. |
| **Alias** | Satu alias per keystore | Disarankan — keystore rilis berisi tepat satu kunci. Keystore dengan banyak kunci mengundang kesalahan (salah kunci saat signing = APK yang tidak bisa update dari versi sebelumnya). |
| **Masa berlaku: 25+ tahun (disarankan, standar Android)** | Keystore tetap bisa dipakai menandatangani update selama seperempat abad; praktisnya tidak pernah kedaluwarsa dalam umur aplikasi. | Keamanan: masa berlaku panjang tidak melemahkan kunci RSA 2048-bit; yang melindungi adalah kerahasiaan file+password, bukan tanggal kedaluwarsa. Biaya: Rp0. Risiko kehilangan: tidak ada — tanggal kedaluwarsa bukan penyebab kehilangan kunci. |
| **Masa berlaku: pendek (1–5 tahun)** | Kunci kedaluwarsa sebelum aplikasi berhenti dikembangkan. | Risiko besar dan tidak perlu: sertifikat kedaluwarsa dapat menghambat instalasi/update baru di perangkat dengan pemeriksaan ketat, dan memaksa rotasi kunci — yang untuk aplikasi sideload berarti memutus jalur update semua pengguna lama (lihat §6). Tidak ada keuntungan keamanan yang sepadan. |
| **Masa berlaku: sangat panjang (mis. 100 tahun)** | Secara teknis dimungkinkan keytool, tetapi di luar kebiasaan dan dapat menimbulkan kecurigaan pada alat verifikasi. | Tidak ada manfaat nyata di atas 25 tahun. |
| **Pencatatan alias & masa berlaku** | Dicatat bersama file keystore, di tempat yang sama amannya dengan password (vault Malik) | Alias dan masa berlaku bukan rahasia (keduanya terlihat dari sertifikat APK yang dibagikan ke publik), tetapi kehilangan catatannya membuat build berikutnya menebak-nebak. Mencatatnya di vault yang sama dengan password adalah praktis dan aman. |
| **Pencatatan alias & masa berlaku** | Dicatat di repo (mis. RELEASE.md §3.3) | Boleh untuk fingerprint/alias/masa berlaku **setelah** keystore dibuat — ini data publik sertifikat, bukan rahasia. Yang tidak boleh masuk repo hanyalah file keystore dan password. |

### Rekomendasi

- **Alias:** `musictoday-release`, satu kunci dalam satu keystore.
- **Algoritma & ukuran:** RSA 2048-bit (standar `keytool`; cukup untuk signing APK sideload).
- **Masa berlaku:** **25 tahun (9.125 hari)** — mengikuti standar Android Studio dan rekomendasi RELEASE.md. Jangan lebih pendek; tidak perlu lebih panjang.
- **Catatan:** alias, masa berlaku, dan kedua password dicatat Malik di vault yang sama dengan file cadangan keystore; fingerprint SHA-256/SHA-1 kemudian dicatat di RELEASE.md §3.3 (data publik, aman di-commit) sebagai acuan verifikasi pengguna.

**Yang masih harus dijawab Malik:** persetujuan alias `musictoday-release` dan masa berlaku 25 tahun (atau Malik menetapkan nama/masa lain).

---

## 4. K4 — Keystore baru atau kunci lama?

### Pertanyaan

Apakah rilis v1.0.0 memakai keystore yang baru dibuat, atau mencoba memakai kunci yang pernah menandatangani APK asli?

### Opsi dan konsekuensi

| Opsi | Keamanan | Biaya | Kemudahan rilis sideload | Risiko kehilangan kunci |
|---|---|---|---|---|
| **(a) Kunci baru** | Tinggi — kunci lahir bersih, hanya diketahui Malik, riwayatnya terkendali sejak hari pertama. | Rp0 (`keytool` gratis, bagian dari JDK) | Mudah — dibuat sekali, dipakai selamanya. Satu-satunya "biaya" adalah pengguna APK asli harus uninstall dulu (lihat K6). | Risiko kehilangan berlaku sejak hari pertama — karena itu K1/K2/K5 harus diputuskan **sebelum** kunci dibuat, bukan sesudahnya. |
| **(b) Kunci lama (kunci debug / kunci APK asli)** | Tidak berlaku / berbahaya — kunci debug APK asli **tidak kita miliki** (milik developer asli, sertifikat self-signed). Mencoba memakai kunci debug untuk rilis adalah kesalahan keamanan tersendiri: kunci debug bersifat umum dan tidak boleh dipakai menandatangani rilis. | Rp0 | Mustahil — kuncinya tidak ada di tangan kita. | — |
| **(c) Meminta kunci dari developer APK asli** | Sangat rendah — meminta kunci privat orang lain adalah permintaan yang tidak wajar; kalaupun diberikan, kunci itu sudah pernah berada di tangan pihak lain dan riwayatnya tidak terkendali. | Rp0 | Sangat sulit, hampir pasti ditolak, dan kalaupun berhasil hasilnya tidak bisa dipercaya. | — |

### Rekomendasi: (a) — wajib kunci baru

Ini bukan rekomendasi yang bisa ditawar: **kunci baru adalah satu-satunya opsi yang benar-benar tersedia**. Opsi (b) mustahil (kunci tidak kita miliki) dan opsi (c) tidak wajar dan tidak aman. Pernyataan ini sejalan dengan PLAN.md Task 7 Step 1 ("bukan kunci debug APK asli") dan RELEASE.md §3.1 K4.

Satu catatan urutan yang penting: **jangan membuat kunci baru sebelum K1, K2, dan K5 diputuskan**. Kunci yang dibuat tanpa rencana penyimpanan dan cadangan adalah kunci yang akan hilang atau bocor. Urutan yang benar: Malik memutuskan K1–K3 dan K5 → Malik membuat keystore → fingerprint dicatat di RELEASE.md §3.3 → barulah build rilis.

**Yang masih harus dijawab Malik:** konfirmasi "kunci baru" (ini hampir pasti hanya formalitas, karena tidak ada alternatif yang nyata).

---

## 5. K5 — Bagaimana cadangan (backup) keystore?

### Pertanyaan

Berapa salinan cadangan keystore yang dibuat, di mana disimpan, dan bagaimana cadangan itu diuji?

### Opsi dan konsekuensi

| Opsi | Keamanan | Biaya | Kemudahan rilis sideload | Risiko kehilangan kunci |
|---|---|---|---|---|
| **(a) Tanpa cadangan** | — (tidak relevan) | Rp0 | Paling mudah hari ini. | **Fatal** — kehilangan/kerusakan satu perangkat = kehilangan kemampuan update selamanya (lihat §6). Ini bukan risiko yang bisa diterima untuk aplikasi yang berniat hidup lama. |
| **(b) Satu salinan cadangan di media kedua milik Malik (USB / hard disk eksternal)** | Tinggi — media offline tidak bisa diretas dari jarak jauh; risiko utamanya pencurian fisik atau kerusakan media. | Rp0 (memakai media yang sudah dimiliki) | Sedang — cadangan harus diambil/dicolok saat dibutuhkan; bukan untuk dipakai sehari-hari. | Rendah — dua lokasi fisik yang berbeda menutup risiko satu perangkat rusak/hilang. |
| **(c) Salinan cadangan terenkripsi di vault kedua / password manager** | Tinggi — salinan terenkripsi; kalaupun vault bocor, isinya tetap terkunci tanpa master password. | Rp0 (vault gratis) | Sedang — perlu diekstrak tiap kali dipakai; satu langkah tambahan yang aman. | Sangat rendah — vault biasanya tersinkron dan punya cadangan sendiri. |
| **(d) Cadangan di cloud / Drive bersama / repo** | Rendah — sama dengan K1 opsi (d)/(e): file berpindah ke tangan pihak ketiga / tempat tersebar. Sekalipun terenkripsi, penempatan di cloud bersama adalah kebocoran yang menunggu terjadi. | Rp0 | Tinggi — dan justru itu bahayanya. **Ditolak.** | Rendah terhadap kehilangan, fatal terhadap kebocoran. |
| **(e) Cadangan tidak terenkripsi di perangkat kedua** | Sedang — lebih baik daripada tanpa cadangan, tetapi salinan polos di perangkat kedua adalah kunci cadangan yang perlindungannya hanya mengandalkan perangkat itu tidak dicuri. | Rp0 | Tinggi. | Rendah. |

### Rekomendasi: cadangan WAJIB ada SEBELUM rilis pertama — minimal dua salinan di dua tempat

Skema yang saya rekomendasikan (ketiganya Rp0):

1. **Salinan utama:** di perangkat pribadi Malik — K1 opsi (a).
2. **Salinan cadangan 1 (terenkripsi):** di vault/password manager milik Malik — K1 opsi (b). Ini cadangan yang paling mudah dipulihkan.
3. **Salinan cadangan 2 (offline):** di USB / media eksternal milik Malik, disimpan di lokasi fisik berbeda dari perangkat utama (mis. rumah vs. tempat lain). Ini cadangan yang bertahan bila akun/vault bermasalah.

Aturan tambahan:

- **Cadangan dibuat dan diverifikasi sebelum rilis pertama.** Verifikasi berarti: pulihkan salinan cadangan ke lokasi sementara, tandatangani APK uji dengannya, dan pastikan fingerprint SHA-256 hasil signing sama dengan fingerprint kunci utama. Cadangan yang belum pernah diuji pulihnya sama dengan tidak ada cadangan.
- **Cadangan diperbarui tiap kali kunci berubah** — yang praktisnya tidak pernah terjadi, karena kunci rilis tidak dirotasi. Jadi ini pekerjaan sekali saja, bukan rutinitas.
- **Jumlah salinan dibatasi.** Tiga salinan (1 utama + 2 cadangan) sudah cukup. Setiap salinan tambahan adalah permukaan serangan tambahan; jangan menyebar file keystore ke banyak tempat "untuk jaga-jaga".

**Yang masih harus dijawab Malik:** media cadangan mana (USB yang mana / vault yang mana), dan di mana lokasi fisik cadangan offline disimpan.

---

## 6. K6 — Apakah update menimpa APK asli mungkin?

### Pertanyaan

Bisakah pengguna yang sudah memasang APK asli MusicToday v1.0.0 memasang rebuild v1.0.0 sebagai update langsung (tanpa uninstall)?

### Jawaban singkat: hampir pasti TIDAK

Android mensyaratkan dua hal untuk update menimpa: (1) `applicationId` sama, dan (2) APK baru ditandatangani **dengan kunci yang sama** dengan APK yang terpasang. Syarat (1) terpenuhi — rebuild memakai `com.musictoday`, sama dengan APK asli. Syarat (2) **tidak terpenuhi dan tidak bisa dipenuhi**: APK asli memakai sertifikat self-signed milik developer aslinya, yang tidak kita miliki dan tidak bisa kita minta (lihat K4).

### Konsekuensi tiap skenario

| Skenario | Yang terjadi pada pengguna |
|---|---|
| Pengguna memasang rebuild di atas APK asli tanpa uninstall | Instalasi **gagal** (Android menolak: `INSTALL_FAILED_UPDATE_INCOMPATIBLE` — tanda tangan tidak cocok). Pengguna mengira aplikasi rusak. |
| Pengguna uninstall APK asli dulu, lalu memasang rebuild | Berhasil — tetapi **semua data lokal ikut terhapus**: favorit, riwayat, playlist buatan, dan unduhan offline. Ini harga yang harus dibayar dan harus ditulis jujur di release notes (sudah ada di RELEASE.md §4, poin 6). |
| Menjanjikan update menimpa di pengumuman rilis | Janji palsu — pengguna akan gagal memasang, kepercayaan hilang, dan kanal laporan masalah dibanjiri laporan instalasi gagal. **Jangan pernah dijanjikan.** |
| Update v1.0.0 → v1.0.1 (sesama rebuild) | **Bisa menimpa**, asal memakai keystore yang sama. Inilah alasan K1–K5 tidak bisa ditunda: sekali v1.0.0 dirilis dengan satu kunci, kunci itu mengunci seluruh masa depan update aplikasi. |

### Rekomendasi: perlakukan v1.0.0 rebuild sebagai instalasi baru

1. **Jangan janjikan update menimpa** di pengumuman, release notes, maupun kanal update.
2. **Tulis jujur di release notes** bahwa pengguna APK asli harus uninstall dulu dan data lokal lama akan hilang (sudah dirancang di RELEASE.md §4 — pertahankan).
3. **Beri panduan singkat di kanal rilis:** uninstall APK lama → pasang APK baru → periksa fingerprint SHA-256 (§3.3) sebelum memasang.
4. Bila memungkinkan di rilis mendatang, pertimbangkan fitur ekspor/impor data lokal (favorit/playlist) agar migrasi pengguna lama tidak kehilangan segalanya — ini di luar keputusan keystore, dicatat di sini sebagai tindak lanjut untuk koordinator.

**Yang masih harus dijawab Malik:** konfirmasi bahwa v1.0.0 diumumkan sebagai instalasi baru (bukan update), dan persetujuan atas teks pengumuman yang jujur soal kehilangan data lokal lama.

---

## 7. Di mana keystore HARUS disimpan — ringkasan aturan

Aturan ini merangkum K1, K2, dan K5 menjadi satu daftar periksa yang bisa ditempel di pintu rilis:

**BOLEH (dan wajib):**

- Di perangkat pribadi Malik (laptop/PC), di luar repo dan di luar VPS.
- Salinan cadangan terenkripsi di vault/password manager milik Malik.
- Salinan cadangan offline di USB/media eksternal milik Malik, di lokasi fisik berbeda.
- Fingerprint SHA-256/SHA-1, alias, dan masa berlaku dicatat di RELEASE.md §3.3 — ini data publik sertifikat, aman di-commit.

**TIDAK BOLEH — tanpa pengecualian:**

- Di repo (termasuk repo privat, termasuk commit yang "nantinya dihapus" — riwayat Git menyimpan selamanya).
- Di VPS / mesin build bersama / server siapa pun.
- Di Google Drive / cloud bersama / tautan berbagi.
- Di chat, log, screenshot, atau file mana pun di workspace ini.
- Dilampirkan di email / pesan / issue tracker.

**Catatan `.gitignore`:** pola `*.keystore`, `*.jks`, `local.properties`, dan `app/release/` sudah ada dan sudah benar. **Celah:** `key.properties` belum di-ignore. Sebelum build rilis pertama, koordinator harus menambahkan `key.properties` ke `.gitignore` — atau lebih baik, tidak memakai pola `key.properties` sama sekali dan memakai `local.properties` / variabel lingkungan. Periksa `.gitignore` dengan `git status` sebelum commit apa pun yang menyentuh direktori build.

---

## 8. Bagaimana password dikelola tanpa pernah masuk repo/chat

### Prinsip

Password keystore (store password) dan password kunci (key password) adalah dua nilai yang berbeda — keystore bisa memakai password yang sama untuk keduanya atau dua password yang berbeda. Keduanya **tidak pernah** ditulis di repo, chat, log, screenshot, atau file workspace. Sekali tertulis di salah satu tempat itu, password dianggap bocor dan keystore harus diganti sebelum rilis (RELEASE.md §3.2 poin 1).

### Cara yang benar (Rp0)

1. **Buat password di password manager milik Malik** (KeePassXC / Bitwarden gratis). Panjang dan acak — password manager yang membuatnya, bukan manusia. Manusia membuat password yang bisa ditebak; generator tidak.
2. **Dua password berbeda** (store password ≠ key password), keduanya tersimpan di password manager. Alasannya: bila satu password bocor, penyerang masih terkunci oleh password kedua. Kerugiannya hanya satu entri tambahan di vault — harga yang murah.
3. **Saat build rilis, Malik memasukkan password sendiri** — diketik langsung di terminal/mesin build, atau disalurkan dari password manager ke proses build tanpa pernah tampil di layar/chat/log. Perintah build **tidak boleh** menulis password di baris perintah (riwayat shell menyimpan baris perintah) — gunakan prompt interaktif atau variabel lingkungan yang tidak tercatat.
4. **Agen, koordinator, dan release engineer tidak pernah menerima password** dalam bentuk apa pun — bukan lewat chat, bukan lewat file, bukan lewat screenshot. Mereka hanya menerima APK yang sudah ditandatangani, atau build yang dilakukan di hadapan Malik.
5. **Pembuatan keystore dilakukan Malik sendiri** dengan `keytool` (bagian dari JDK, gratis), tanpa menulis password di perintah. Contoh pola perintah yang aman — perhatikan tidak ada password apa pun di dalamnya:

   ```sh
   keytool -genkeypair -v \
     -keystore /lokasi/di/luar/repo/musictoday-release.jks \
     -alias musictoday-release \
     -keyalg RSA -keysize 2048 -validity 9125
   ```

   `keytool` akan meminta store password dan key password secara interaktif (tidak tampil di layar, tidak masuk riwayat shell). Path di atas hanya contoh — lokasi sebenarnya ditentukan Malik di K1.
6. **Setelah keystore dibuat, catat fingerprint-nya** (data publik, aman dicatat):

   ```sh
   keytool -list -v -keystore /lokasi/di/luar/repo/musictoday-release.jks -alias musictoday-release
   apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   ```

   Nilai SHA-256/SHA-1 dari output tersebut dicatat di RELEASE.md §3.3 dan dipakai pengguna memverifikasi APK sebelum memasang.

### Yang harus terjadi bila password pernah tertulis

Bila password keystore pernah tertulis di repo, chat, log, atau screenshot — walaupun "hanya sebentar" dan "sudah dihapus":

1. Password dianggap bocor.
2. Bila keystore **belum pernah dipakai merilis APK**, buang keystore itu dan buat yang baru dengan password baru. Murah, karena belum ada pengguna.
3. Bila keystore **sudah dipakai merilis APK**, situasinya jauh lebih berat (lihat §9, skenario kebocoran): kunci harus ditinggalkan dan aplikasi harus pindah identitas. Karena itu aturan "tidak pernah tertulis" harus ditegakkan sejak sebelum rilis pertama.

---

## 9. Apa yang terjadi bila keystore hilang

Ini adalah bagian terpenting dari seluruh analisis, karena untuk aplikasi sideload tanpa Play App Signing, kehilangan keystore adalah **kerusakan permanen yang tidak bisa diperbaiki**.

### 9.1 Bila file keystore hilang (dan tidak ada cadangan)

| Dampak | Penjelasan |
|---|---|
| Update menimpa menjadi mustahil selamanya | Android menolak APK baru yang ditandatangani kunci berbeda. Tidak ada jalan memulihkan kunci dari APK yang sudah dirilis (APK hanya berisi sertifikat publik, bukan kunci privat). |
| Satu-satunya jalan: identitas baru | Rilis "v1.0.1" harus memakai `applicationId` baru (mis. `com.musictoday.v2`) dan/atau nama aplikasi baru — secara praktis itu aplikasi baru. Pengguna lama harus uninstall aplikasi lama dan memasang yang baru secara manual; tidak ada pemberitahuan update otomatis yang bisa menjangkau mereka. |
| Semua data lokal pengguna hilang | Uninstall menghapus favorit, riwayat, playlist, dan unduhan. Tidak ada migrasi otomatis antar `applicationId` yang berbeda. |
| Kepercayaan pengguna rusak | Pengguna yang sudah memasang aplikasi tidak mendapat update keamanan/fitur; sebagian tidak akan pernah tahu ada aplikasi pengganti. |
| Tidak ada yang bisa membantu | Google tidak bisa membantu (bukan aplikasi Play Store, tidak ada Play App Signing). Developer APK asli tidak bisa membantu. Tidak ada "lupa kunci" yang bisa di-reset. |

### 9.2 Bila password hilang tetapi file keystore masih ada

Sama saja dengan file hilang. Keystore tanpa password tidak bisa dipakai menandatangani apa pun. Tidak ada cara memulihkan password keystore (tidak ada "reset password" untuk file `.jks`). Seluruh dampak §9.1 berlaku penuh. Inilah alasan password wajib disimpan di password manager (K2), bukan di kepala semata.

### 9.3 Bila keystore bocor (dicuri / ter-commit / tersebar)

Kebocoran lebih buruk daripada kehilangan:

| Dampak | Penjelasan |
|---|---|
| Orang lain bisa menandatangani APK palsu atas nama aplikasi ini | APK palsu akan diterima perangkat pengguna sebagai update yang sah (tanda tangan cocok), termasuk APK berisi malware. |
| Kunci harus segera ditinggalkan | Satu-satunya respons adalah berhenti memakai kunci itu — yang berarti kembali ke skenario §9.1 (identitas baru, pengguna harus instal ulang). |
| Pengguna lama dalam bahaya sampai mereka pindah | Selama pengguna masih memakai aplikasi lama, mereka bisa menerima "update" palsu dari siapa pun yang memegang kunci bocor. Peringatan harus disebar lewat semua kanal yang ada. |
| Tidak bisa "mencabut" kunci | Tidak ada otoritas pencabutan untuk sertifikat self-signed sideload. Kunci bocor tetap "valid" selamanya di mata perangkat. |

### 9.4 Pencegahan — tiga lapis yang sudah dibahas

1. **Jangan sampai hilang:** cadangan di dua tempat (K5) + password di password manager (K2).
2. **Jangan sampai bocor:** kunci tidak pernah meninggalkan kendali Malik (K1), password tidak pernah tertulis (K2, §8).
3. **Uji pemulihan sebelum rilis:** pulihkan cadangan, tandatangani APK uji, cocokkan fingerprint. Cadangan yang belum diuji sama dengan tidak ada cadangan.

---

## 10. Ringkasan rekomendasi (untuk keputusan Malik)

| # | Keputusan | Rekomendasi R1 | Status |
|---|---|---|---|
| K1 | Di mana keystore disimpan? | **(a) + (b):** perangkat pribadi Malik (di luar repo/VPS) + salinan cadangan terenkripsi di vault milik Malik | ⏳ Menunggu jawaban Malik |
| K2 | Siapa memegang password? | **(a):** hanya Malik; disimpan di password manager milik Malik; agen/koordinator tidak pernah tahu password | ⏳ Menunggu jawaban Malik |
| K3 | Alias & masa berlaku? | Alias `musictoday-release`, RSA 2048, **25 tahun (9.125 hari)**, satu kunci per keystore; dicatat di vault + fingerprint di RELEASE.md §3.3 | ⏳ Menunggu jawaban Malik |
| K4 | Keystore baru atau kunci lama? | **Wajib kunci baru** — kunci lama tidak kita miliki dan tidak boleh dipakai | ⏳ Menunggu jawaban Malik |
| K5 | Bagaimana cadangan? | **Wajib sebelum rilis pertama:** 2 salinan cadangan (vault terenkripsi + USB offline di lokasi berbeda), dan **diuji pulihnya** (sign APK uji, cocokkan fingerprint) | ⏳ Menunggu jawaban Malik |
| K6 | Update menimpa APK asli? | **Hampir pasti TIDAK** — v1.0.0 diumumkan sebagai instalasi baru; pengguna APK asli uninstall dulu; jangan janjikan update menimpa | ⏳ Menunggu jawaban Malik |

**Urutan kerja yang benar setelah Malik menjawab:**

1. Malik memutuskan K1–K3 dan K5 (perangkat, vault, media cadangan, alias, masa berlaku).
2. Malik membuat keystore sendiri dengan `keytool` (pola perintah di §8 — tanpa password di baris perintah).
3. Fingerprint SHA-256/SHA-1 dicatat di RELEASE.md §3.3 oleh koordinator (data publik).
4. Cadangan dibuat dan **diuji pulihnya** sebelum build rilis pertama.
5. `key.properties` ditambahkan ke `.gitignore` (atau pola itu tidak dipakai sama sekali).
6. Barulah build rilis APK v1.0.0 dapat dimulai (setelah gate Gradle selesai — di luar cakupan analisis ini).

**Catatan penutup:** tidak ada satu pun keputusan di atas yang membutuhkan biaya. Total biaya skema yang direkomendasikan adalah **Rp0** (`keytool` + password manager gratis + media milik sendiri). Yang dibutuhkan hanyalah keputusan Malik dan kedisiplinan menjaga kunci di luar repo, di luar VPS, dan di luar chat — selamanya.
