# Rencana Pengukuran Cold Start — MusicToday Rebuild

- **Agen:** P4 (Performa — rencana ukur cold start), tim 50 agent
- **Tanggal:** 2026-12-21 WIB
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Target (Task 6, `docs/PLAN.md:128-142`):** cold start **< 2 detik di HP RAM 2–3 GB**
- **Status saat dokumen ini ditulis:** **BELUM ADA ANGKA.** Tidak ada APK
  (Gradle diblokir total — Gradle/gradlew **tidak** dijalankan untuk dokumen
  ini, sesuai instruksi tugas), tidak ada perangkat/emulator yang dipakai.
  Dokumen ini adalah rencana yang siap dieksekusi begitu APK pertama ada.
  Semua angka komponen yang dikutip berasal dari `docs/PERF-BUDGET.md`
  (agen #14) dan `scripts/measure-apk.sh`, bukan dari pengukuran baru.
- **Cakupan baca kode:** `MainActivity.kt`, `MusicTodayApp.kt`,
  `player/PlaybackService.kt`, `scripts/measure-apk.sh`, `docs/PLAN.md`
  (Task 6); pendukung yang dibaca untuk grounding: `AndroidManifest.xml`,
  `app/build.gradle.kts`, `ui/navigation/NavGraph.kt`,
  `ui/home/HomeViewModel.kt`, `data/local/MusicDatabase.kt`,
  `rust/RustAudioSource.kt`, binding UniFFI
  `rust/uniffi/musictoday_core/musictoday_core.kt`, `core/src/bridge.rs`.
  **Tidak ada kode yang diubah.**

---

## 1. Definisi cold start yang dipakai

### 1.1 Definisi resmi Android (yang dipakai di sini)

**Cold start** = proses aplikasi **belum berjalan sama sekali** saat
pengguna mengetuk ikon: sistem harus membuat proses, memuat Application,
memuat Activity pertama, meng-inflate/meng-compose layout pertama, dan
menggambar frame pertama. Lawannya: warm start (proses hidup, activity
baru) dan hot start (activity masih di back stack) — keduanya **bukan**
yang diukur di sini.

### 1.2 Metrik utama dan ambang lolos

| Metrik | Definisi operasional | Target |
|---|---|---|
| **TTID** (Time to Initial Display) | Waktu dari `am start` sampai frame pertama digambar (`Displayed` di logcat). Pengguna melihat *sesuatu* (splash/kerangka layar), belum tentu konten. | **< 1.000 ms** (anggaran internal; bukan target resmi Task 6, tapi pagar agar TTFD punya ruang) |
| **TTFD** (Time to Full Display) | Waktu dari `am start` sampai Beranda menampilkan konten lengkap (semua section, lihat §1.3). Diukur lewat `reportFullyDrawn()` / Macrobenchmark `StartupMode.COLD` + `CompilationMode`. | **< 2.000 ms** — ini target resmi Task 6 |
| **TotalTime** (`am start -W`) | Waktu sampai activity pertama selesai `onResume` + draw pertama (mirip TTID, diukur sisi sistem). Dipakai sebagai metrik murah harian; **bukan** pengganti TTFD. | Dilaporkan berdampingan dengan TTID; lolos bila **< 2.000 ms** juga |
| **PSS** (RAM resident) | `TOTAL PSS` dari `dumpsys meminfo` setelah cold start + Beranda tampil (bukan target dokumen ini, tapi dicatat tiap run agar regresi RAM ketahuan). | Target Task 6: < 100 MB saat memutar; di cold start dicatat saja, tidak digagalkan |

**Keputusan gate rilis:** Task 6 dinyatakan lolos bila **median TTFD
skenario A (cache hangat, §3.3) < 2.000 ms DAN p90 < 2.500 ms**.
Skenario B (cache dingin / instal baru) dan C (offline) **dilaporkan
terpisah dan tidak digagalkan dengan ambang yang sama** — alasannya di
§1.3. Bila median skenario A > 2.000 ms, jalankan rencana optimasi §6
berurutan dari P0, ukur ulang, dan hanya bila semua P0–P2 habis tanpa
lolos, catat sebagai pengecualian Task 6 Step 4 dengan angka nyata
(keputusan koordinator/Malik, bukan agen ini).

### 1.3 Apa arti "full display" untuk aplikasi ini — dan jebakannya

Start destination adalah `Routes.HOME` (`NavGraph.kt:205`), dan
`HomeViewModel` dibuat saat komposisi rute Home
(`NavGraph.kt:208-214`). Ini penting karena **TTFD aplikasi ini bukan
murni startup lokal — ia tergantung jaringan**:

- `HomeViewModel.init` langsung memanggil `load()` (`HomeViewModel.kt:56`).
- `load()` meluncurkan **tiga request paralel**: `home()`, `explore()`,
  `charts()` (`HomeViewModel.kt:74-76`).
- State `Success` **baru** di-emit setelah **ketiganya** selesai
  (`HomeViewModel.kt:93-94`: `exploreDeferred.await()` dan
  `chartsDeferred.await()` sebelum `HomeUiState.Success`). Artinya
  TTFD = waktu request **paling lambat** dari ketiganya, bukan hanya
  `home()`. `explore`/`charts` memang best-effort (gagal → grupnya
  hilang, bukan Error), tapi suksesnya tetap ditunggu sebelum layar
  tampil.
- Ketiga request lewat Rust core + FileCache (`MusicTodayApp.kt:87`,
  `core/src/bridge.rs:72-79`): TTL home **1 jam**, search 300 dtk
  (ruling M7). **Cache hit → TTFD hampir murni lokal. Cache miss →
  TTFD = startup lokal + RTT ytapi (+ fallback Lokal bila ytapi gagal).**

Karena itu TTFD harus selalu dilaporkan **dengan kondisi cachenya**,
kalau tidak angkanya tidak bisa dibandingkan antar run:

| Skenario | Kondisi | Yang diukur |
|---|---|---|
| **A — cache hangat (UTAMA, digagalkan)** | Aplikasi sudah dibuka sekali, home sudah ter-cache (< 1 jam), lalu force-stop. Proses dingin, cache hangat. | Startup lokal murni + baca cache disk. Inilah "cold start" yang dimaksud target < 2 dtk. |
| **B — instal baru / cache dingin** | `pm clear` atau instal baru, lalu cold start. | Startup lokal + 3 request jaringan pertama. Dilaporkan terpisah; target < 2 dtk **tidak** diterapkan kaku di sini (jaringan di luar kendali aplikasi), tapi dicatat sebagai pengalaman pengguna pertama. |
| **C — offline** | Mode pesawat / Wi-Fi mati, cache hangat. | Apakah Beranda tetap tampil dari cache, dan berapa lama sampai Error bila cache kosong. Ketahanan, bukan kecepatan. |

**Catatan metodologi penting:** `adb shell pm clear com.musictoday`
menghapus **seluruh** data aplikasi termasuk FileCache Rust — jadi
`pm clear` **tidak boleh** dipakai sebagai persiapan tiap ulangan
skenario A. Untuk skenario A, persiapan tiap ulangan adalah
`adb shell am force-stop com.musictoday` saja (proses mati, data +
cache utuh). `pm clear` hanya untuk skenario B.

### 1.4 Metode ukur yang dipakai (tiga lapis, dari murah ke akurat)

1. **`adb shell am start -W` (metode utama, murah, tanpa build khusus).**
   Keluaran `TotalTime` = TTID sisi sistem. Dijalankan dari host,
   tanpa modifikasi APK. Cukup untuk gate harian dan untuk semua
   skenario A/B/C.
2. **Logcat `Displayed` / `Fully drawn` (pelengkap, tanpa build khusus).**
   - `Displayed com.musictoday/.MainActivity: +Xms` → TTID.
   - `Fully drawn` hanya muncul bila aplikasi memanggil
     `Activity.reportFullyDrawn()` — **saat ini kode belum memanggilnya
     di mana pun** (grep: tidak ada `reportFullyDrawn` di
     `app/src/main`). Jadi baris ini **tidak akan ada** sampai
     optimasi P0-3 (§6) diterapkan. Sebelum itu, TTFD diukur dengan
     metode 3, atau dengan stempel waktu manual di logcat (lihat §4.3).
3. **Macrobenchmark (metode akurat, butuh build khusus — SETELAH Gradle lolos).**
   Modul `:benchmark` baru dengan `MacrobenchmarkRule`,
   `StartupMode.COLD`, metrik `StartupTimingMetric` (+ `FrameTimingMetric`
   untuk jank scroll Home, sesuai Task 6 Step 1). Ini satu-satunya
   metode yang memberi angka TTFD yang stabil, dengan kompilasi
   terkontrol (`CompilationMode.Partial` / `Full`) dan pengulangan
   otomatis. **Tidak bisa dibuat sekarang** (butuh Gradle + APK);
   disiapkan sebagai langkah pertama begitu gate Gradle lolos.
   Sampai saat itu, metode 1 + 2 adalah sumber angka resmi.

Yang **tidak** dipakai sebagai metrik cold start: waktu build, waktu
instal APK, `adb install` time, dan angka dari profiler desktop/VM
(runtime ini bukan HP).

---

## 2. Perangkat / emulator yang dibutuhkan

### 2.1 Perangkat utama: HP Android fisik RAM 2–3 GB (wajib)

Target Task 6 menyebut HP RAM 2–3 GB secara eksplisit — pengukuran di
HP 8–12 GB **tidak** memenuhi syarat dan angkanya tidak boleh dipakai
sebagai bukti lolos.

| Spesifikasi | Syarat minimal | Rekomendasi |
|---|---|---|
| RAM | **2–3 GB** (verifikasi: `adb shell cat /proc/meminfo \| grep MemTotal`) | 2 GB lebih baik (kasus terburuk); bila hanya ada 3 GB, catat itu dan jangan klaim mewakili 2 GB |
| SoC | Kelas entry-level (mis. Helio G/P-series, Snapdragon 4xx/6xx, Unisoc) | Hindari flagship/lama-tapi-kencang; SoC menentukan kecepatan load `.so` + dex |
| Android | API 24+ (minSdk 24), idealnya **API 30–34** (Android 11–14, yang masih umum di HP kentang) | Catat API + patch level tiap run |
| ABI | **arm64-v8a** (satu-satunya ABI yang mungkin lolos anggaran 5 MB, lihat `docs/PERF-BUDGET.md` §3) | Bila APK akhir ternyata split per ABI, ukur **kedua** varian di perangkat yang sesuai |
| Storage | eMMC/UFS kelas bawah, ≥ 500 MB kosong | Storage lambat memengaruhi load `.so` + dex; catat `adb shell df /data` |
| Baterai | > 50%, **tidak** dalam mode hemat baterai / battery saver | Battery saver men-throttle CPU dan merusak keterulangan |
| Kondisi | Suhu normal, tidak panas (thermal throttle merusak angka) | Istirahatkan perangkat 2 menit antar batch bila terasa hangat |

**Jumlah perangkat:** minimal **1 HP 2 GB** untuk gate resmi. Bila
tersedia HP kedua (3 GB atau SoC berbeda), ukur juga dan laporkan
sebagai data pembanding — jangan dirata-rata dengan HP pertama.

### 2.2 Emulator: hanya cadangan, dengan syarat ketat

- AVD: **arm64-v8a system image** (bukan x86_64), RAM **2048 MB**,
  heap 512 MB, 2 vCPU, API 33/34, skin tanpa Play Store bila mungkin
  (Play Store menambah proses latar).
- **Alasan arm64 wajib:** APK (rencana) hanya membawa `.so` arm64
  (`core/jniLibs/arm64-v8a/libmusictoday_core.so`); image x86_64 tidak
  bisa memuat `.so` arm64 tanpa binary translation, dan kalaupun bisa,
  angkanya tidak mewakili HP ARM. Emulator x86_64 **dilarang** untuk
  pengukuran ini.
- Angka emulator **hanya** untuk regresi relatif (apakah perubahan
  membuat lebih cepat/lambat), **bukan** bukti lolos < 2 dtk. Gate
  resmi tetap HP fisik.
- Emulator di VM ini (tanpa KVM/nested virt yang memadai) kemungkinan
  sangat lambat — bila emulator lokal tidak bisa berjalan wajar, jangan
  dipaksakan; tunggu HP fisik.

### 2.3 Host dan alat

- Host dengan `adb` (platform-tools) + kabel/USB debugging, atau
  `adb` via Wi-Fi dengan perangkat di jaringan yang sama.
- `scripts/measure-apk.sh` (sudah ada) untuk ukuran APK/`.so`/dex
  tiap APK yang diukur — jalankan **sebelum** sesi cold start dan
  catat SHA-256 APK + ukuran `.so` di lembar hasil, supaya angka
  cold start selalu terikat ke satu biner yang jelas.
- Opsional (setelah Gradle lolos): modul `:benchmark` Macrobenchmark
  + Perfetto (`adb shell perfetto`) untuk trace bila angka > 2 dtk
  dan penyebabnya belum jelas dari logcat.

---

## 3. Langkah-langkah pengukuran

### 3.1 Persiapan (sekali per sesi)

```bash
# 1. Perangkat terdeteksi, dan catat identitasnya
adb devices
adb shell getprop ro.product.model ro.build.version.sdk ro.build.version.release
adb shell cat /proc/meminfo | grep MemTotal
adb shell df -h /data | tail -1

# 2. Build yang diukur: catat identitas biner (jangan ukur APK tanpa identitas)
sha256sum app-release.apk            # atau app-debug.apk
./scripts/measure-apk.sh app-release.apk

# 3. Instal + beri izin notifikasi bila perlu (tanpa membuka aplikasi dulu)
adb install -r app-release.apk

# 4. Kondisi perangkat: matikan battery saver, kunci orientasi portrait,
#    tutup aplikasi latar lain, matikan sinkronisasi berat bila memungkinkan
adb shell settings put global low_power 0
adb shell dumpsys battery | grep -i saver

# 5. Skenario A: buat cache hangat dulu — buka aplikasi sekali sampai
#    Beranda tampil, tunggu 5 detik, lalu force-stop (JANGAN pm clear)
adb shell am start -n com.musictoday/.MainActivity
sleep 8
adb shell am force-stop com.musictoday
```

### 3.2 Satu ulangan cold start (skenario A)

```bash
# Persiapan ulangan: proses harus mati (verifikasi, jangan asumsi)
adb shell pidof com.musictoday || echo "proses mati — OK"

# Bersihkan logcat agar baris Displayed mudah ditemukan
adb logcat -c

# Ukur: -W menunggu sampai draw pertama; TotalTime = TTID sisi sistem
adb shell am start -W -n com.musictoday/.MainActivity
# Contoh keluaran yang dicatat: ThisTime / TotalTime / WaitTime

# Ambil baris Displayed (TTID) dari logcat
adb logcat -d | grep -E "Displayed com.musictoday|Fully drawn" | tail -3

# TTFD (sampai reportFullyDrawn tersedia, §4.3): catat waktu saat
# Beranda Success tampil — stempel logcat HomeViewModel / observasi layar.
# RAM setelah tampil:
adb shell dumpsys meminfo com.musictoday | grep -E "TOTAL|PSS"

# Tutup untuk ulangan berikutnya (proses dingin lagi, cache tetap hangat)
adb shell am force-stop com.musictoday
sleep 2
```

Untuk skenario B, sisipkan `adb shell pm clear com.musictoday` sebelum
`am start -W` (lalu ulangi persiapan cache? Tidak — skenario B memang
cache dingin; setelah satu run B, cache sudah hangat, jadi run B
berikutnya butuh `pm clear` lagi). Untuk skenario C, aktifkan mode
pesawat (`adb shell cmd connectivity airplane-mode enable`) sebelum run,
matikan lagi setelahnya.

### 3.3 Jumlah ulangan dan statistik

- **10 ulangan per skenario** (A utama; B dan C masing-masing 5 ulangan
  sudah cukup karena keduanya hanya pelaporan, bukan gate).
- **Buang ulangan pertama** tiap skenario (pemanasan: JIT/ART profile,
  page cache OS, DNS) — atau, bila ulangan pertama justru yang paling
  mewakili pengguna nyata, **laporkan dua angka**: "ulangan pertama"
  dan "median ulangan 2–10". Jangan menyembunyikan ulangan pertama.
- Laporkan per skenario: **min, median, p90, maks** (bukan rata-rata —
  rata-rata menyembunyikan outlier lambat di HP kentang). Gate §1.2
  memakai **median + p90**.
- Jeda antar ulangan: **≥ 5 detik** setelah force-stop (beri waktu
  sistem melepas proses + mendinginkan scheduler). Bila perangkat
  terasa hangat, jeda 2 menit.
- Ulangi **seluruh batch** bila ada perubahan kondisi di tengah jalan
  (mis. update OS, ganti jaringan Wi-Fi, perangkat sempat panas).

### 3.4 Kondisi HP selama pengukuran (wajib dicatat di lembar hasil)

- [ ] Baterai > 50%, battery saver mati, tidak sedang mengisi daya
      (atau catat bila mengisi — pengisian mengubah thermal/CPU).
- [ ] Jaringan: Wi-Fi (catat SSID/pita) **atau** 4G (catat operator +
      sinyal) — satu jenis per batch, jangan campur.
- [ ] Aplikasi latar lain ditutup; sinkronisasi akun berat dimatikan
      bila memungkinkan.
- [ ] Perangkat tidak panas; suhu ruangan normal.
- [ ] Mode gelap/terang: default (tema aplikasi saat ini terang,
      `themes.xml`); jangan ganti di tengah batch.
- [ ] Versi APK + SHA-256 + hasil `measure-apk.sh` terlampir.

---

## 4. Apa saja yang diukur (dan cara membacanya)

### 4.1 Tabel metrik per ulangan

| # | Metrik | Sumber | Catatan |
|---|---|---|---|
| 1 | `TotalTime` (`am start -W`) | stdout `am start -W` | TTID sisi sistem; termasuk IPC + window |
| 2 | TTID logcat | `Displayed com.musictoday/.MainActivity` | TTID sisi aplikasi; bandingkan dengan #1 — selisih besar = waktu di window manager |
| 3 | **TTFD** | `Fully drawn` (bila sudah ada, §6 P0-3) atau stempel manual §4.3 | Metrik gate; selalu beserta skenario cache (A/B/C) |
| 4 | Waktu `Application.onCreate` | Trace manual: logcat `I/MusicTodayApp` / systrace / Perfetto (setelah ada) | Mencakup load `.so` + `newWithCache` (§5.1) |
| 5 | Waktu `MainActivity.onCreate` → frame pertama | Systrace/Perfetto; atau selisih TTID − onCreate | Mencakup `startService` + `getEngine` + komposisi pertama (§5.2) |
| 6 | Waktu muat Home (cache hit vs miss) | Log di `RustMusicRepository.home()` / `HomeViewModel` (tambahkan stempel log sementara saat sesi ukur, hapus sebelum rilis) | Pisahkan: durasi `home()` vs `explore()` vs `charts()` — TTFD ditentukan yang paling lambat (§1.3) |
| 7 | PSS TOTAL setelah Beranda tampil | `dumpsys meminfo com.musictoday` | Pantau `.so` Rust + ExoPlayer + Coil; target Task 6 < 100 MB saat memutar |
| 8 | Jank scroll Home (pelengkap Task 6 Step 1) | Macrobenchmark `FrameTimingMetric` (setelah Gradle lolos) atau `dumpsys gfxinfo com.musictoday framestats` | Jumlah frame > 16,7 ms saat scroll; bukan cold start, tapi satu sesi ukur |
| 9 | Ukuran APK / `.so` / dex | `scripts/measure-apk.sh <apk>` | Konteks wajib tiap batch (§3.1 langkah 2) |

### 4.2 Pemisahan komponen waktu (supaya optimasi tepat sasaran)

Targetnya adalah memecah TTFD menjadi potongan yang masing-masing bisa
disalahkan/dibebaskan:

```
TTFD = T_proses+load dex/.so          (sistem + class loading + JNA)
     + T_Application.onCreate         (§5.1: Rust core + cache)
     + T_MainActivity.onCreate        (§5.2: service + engine + komposisi)
     + T_TTID→TTFD                    (§5.4: jaringan/cache Home + render)
```

Bila TTFD > 2 dtk, lihat potongan mana yang dominan **sebelum**
memilih optimasi — jangan menebak. Alat pemisah: Perfetto/systrace
(`adb shell perfetto -c - --txt ...` atau Android Studio Profiler)
dengan seksi: `Application.onCreate`, `MainActivity.onCreate`,
`PlaybackService.onCreate`, `getEngine`, `HomeViewModel.load`.
Bila Perfetto belum tersedia, pakai stempel `Log.d` sementara +
`SystemClock.elapsedRealtime()` di titik-titik itu (hapus sebelum
commit rilis).

### 4.3 Cara ukur TTFD sebelum `reportFullyDrawn()` ada

Sampai optimasi P0-3 diterapkan, tidak ada sinyal `Fully drawn`.
Pengganti sementara yang masih bisa dipertanggungjawabkan:

1. Tambahkan **sementara** (di branch ukur, bukan di branch rilis)
   satu baris log di `HomeScreen` saat state pertama kali menjadi
   `Success` (atau `Error`/`Empty`), berisi
   `SystemClock.elapsedRealtime() - startElapsed` dengan
   `startElapsed` dicatat di `MusicTodayApp.onCreate`.
2. TTFD = selisih itu, dibaca dari logcat per ulangan.
3. Alternatif tanpa ubah kode: rekam layar (`adb shell screenrecord`)
   dan hitung frame saat section pertama tampil — lebih kasar, hanya
   bila opsi 1 tidak memungkinkan.

Begitu P0-3 diterapkan, ganti ke `reportFullyDrawn()` + logcat
`Fully drawn` sebagai sumber resmi dan hapus log sementara.

### 4.4 Lembar hasil (template — isi per batch)

| Ulangan | Skenario | TotalTime (ms) | TTID logcat (ms) | TTFD (ms) | PSS (MB) | Keterangan |
|---|---|---|---|---|---|---|
| 1 | A | | | | | dibuang dari median / dilaporkan terpisah |
| 2–10 | A | | | | | |
| … | B/C | | | | | |

Ditambah blok konteks: perangkat (model/API/RAM), APK (SHA-256,
ukuran, `.so` strip/tidak), jaringan, baterai, suhu. Simpan lembar
hasil sebagai lampiran di `docs/analysis/` (file baru, bukan menimpa
dokumen ini) dan ringkas verdictnya ke `docs/PERF-BUDGET.md`.

---

## 5. Hal di kode yang berpotensi memperlambat startup

Diidentifikasi dari pembacaan kode HEAD `4126baf`. Urutan = urutan
eksekusi saat cold start, bukan urutan bahaya. "Potensi" berarti
**dugaan berbasis kode yang harus dibuktikan angka** (§4.2) — bukan
vonis. Tidak ada angka waktu di bawah ini yang diukur; semua angka
waktu yang disebut adalah ukuran file/konfigurasi yang sudah
terverifikasi di `docs/PERF-BUDGET.md`.

### 5.1 `MusicTodayApp.onCreate` — semua pekerjaan berat di main thread, sebelum UI apa pun

- `MusicTodayApp.kt:72-80` — `onCreate()` memanggil berurutan:
  `createSharedCore()` → `RustMusicRepository(...)` →
  `RustAudioSource(...)` → `RustDownloadUrlProvider(...)` →
  `PlaybackService.audioSourceFactory = ...`. Semuanya sinkron di
  **main thread**, sebelum `MainActivity` sempat dibuat.
- `MusicTodayApp.kt:87` — `MusicToday.newWithCache(cacheDir.absolutePath)`.
  Di sisi Rust (`core/src/bridge.rs:72-79`) ini membangun
  `YtapiClient::new()` (pool reqwest) + `FileCache::new(cache_dir)`
  (membuat direktori bila belum ada) + `with_fallback()`. Konstruksi
  client HTTP + akses filesystem di main thread saat start.
- **Load `.so` terjadi di sini, pertama kali.** Binding UniFFI memuat
  library lewat JNA: `musictoday_core.kt:384`
  (`Native.load<Lib>(...)`) — dan, per komentar di binding,
  `loadIndirect` dipanggil **dua kali** (integrity check + load
  sebenarnya, `musictoday_core.kt:818-831`; komentar di sana menyebut
  ~50 ms di Mac M1 — di SoC entry-level ARM angkanya hampir pasti
  lebih besar, tapi **belum diukur**). JNA sendiri (`jna:5.16.0`,
  `app/build.gradle.kts`) juga punya biaya load + dispatch FFI.
- **Ukuran `.so` yang harus di-page-in:** arm64 mentah **5.743.688 B**,
  setelah strip **3.772.112 B** (`docs/PERF-BUDGET.md` §2.1). `.so`
  saat ini **belum di-strip** (masih ada `.symtab`), dan APK membawa
  **kedua ABI** (total 9.721.384 B) karena tidak ada `abiFilters`/
  `splits` (`app/build.gradle.kts` — tidak ada konfigurasi ABI).
  `.so` yang lebih besar = lebih banyak page-in dari storage lambat
  HP kentang + lebih banyak relokasi dinamis saat load. Ini satu-satunya
  komponen startup yang **sudah terbukti** besar dari sisi ukuran.
- Fallback `MusicToday()` tanpa cache (`MusicTodayApp.kt:94`) hanya
  bila `newWithCache` gagal — jalur ini tidak memperlambat start
  normal, tapi menyembunyikan kegagalan cache (hanya `Log.w`).
- **Yang TIDAK terjadi di `onCreate` (kabar baik):** Room
  **tidak** dibangun di sini. `workManagerConfiguration`
  (`MusicTodayApp.kt:98-103`) memang memanggil
  `MusicDatabase.getInstance(this)`, tapi getter itu hanya dievaluasi
  saat WorkManager pertama kali diinisialisasi (lazy, via
  `Configuration.Provider`) — bukan saat `Application.onCreate`.
  Verifikasi saat sesi ukur: pastikan tidak ada pemanggil
  `WorkManager.getInstance()` di jalur start (grep saat ini: hanya
  `DownloadWorker.kt:362`, di jalur enqueue unduhan).

### 5.2 `MainActivity.onCreate` + `PlaybackService` — mesin playback dibangun sebelum frame pertama

- `MainActivity.kt:111` — `startService(Intent(this, PlaybackService::class.java))`
  dipanggil **sebelum** `setContent` (baris 112). Service dibuat
  (proses sama, main thread sama) dan `PlaybackService.onCreate`
  (`PlaybackService.kt:74-84`) langsung memanggil `getEngine()` +
  membuat `HandlerThread("playback-session")` + `MediaSession.Builder(...).build()`.
- `PlaybackService.kt:136-151` — `getEngine()` membangun
  `ExoPlayer.Builder(appContext).build()` (baris 148) beserta
  `PlayerRepository` — **sekali per proses, tapi terjadi di jalur
  start**. ExoPlayer menarik decoder, audio focus, dan sejumlah class
  Media3 ke memori sebelum pengguna menekan putar apa pun.
- `MainActivity.kt:119-121` — di dalam `setContent`, komposisi pertama
  memanggil lagi `PlaybackService.getEngine(context).repository`
  (murah untuk panggilan kedua karena `engine` sudah di-cache
  `@Volatile`, tapi panggilan pertama yang mahal sudah terjadi di
  `startService` di atas).
- `MainActivity.kt:138-139` — `MediaController.Builder(...).buildAsync()`
  bersifat async (bagus — tidak memblokir), tapi listener-nya dipasang
  di main executor (`MainActivity.kt:150-168`) dan controller
  menghubungkan IPC ke service yang baru dibuat.
- **Intinya:** pengguna yang hanya membuka aplikasi untuk melihat
  Beranda tetap membayar biaya **seluruh mesin playback** (ExoPlayer +
  MediaSession + thread) sebelum frame pertama. Ini kandidat
  penundaan terbesar (§6 P0-1).

### 5.3 Tidak ada splash screen — TTID terlihat sebagai jendela kosong

- `app/src/main/res/values/themes.xml` — `Theme.MusicToday` hanya
  `parent="android:Theme.Material.Light.NoActionBar"`, tanpa
  `windowSplashScreenBackground`, tanpa `windowSplashScreenAnimatedIcon`,
  dan tidak ada pemakaian SplashScreen API (`installSplashScreen`)
  di `MainActivity.kt`. Manifest (`AndroidManifest.xml:23-27`)
  juga tidak mendeklarasikan splash.
- Akibat: selama `Application.onCreate` + `MainActivity.onCreate`
  berjalan, sistem menampilkan jendela kosong (putih, sesuai tema
  terang) — TTID yang terukur mungkin "cepat" secara teknis tapi
  pengalaman pengguna adalah layar kosong. SplashScreen API tidak
  mempercepat TTFD, tapi membuat TTID **terasa** instan dan memberi
  sinyal visual bahwa aplikasi hidup. Lihat §6 P0-3.

### 5.4 Jalur TTFD: Beranda menunggu 3 request, bukan 1

- `NavGraph.kt:205,208-214` — start destination Home; `HomeViewModel`
  dibuat saat komposisi.
- `HomeViewModel.kt:56` (`init` → `load()`), `:74-76` (tiga `async`
  paralel: `home()`, `explore()`, `charts()`), `:93-94`
  (`exploreDeferred.await()` + `chartsDeferred.await()` sebelum
  `Success`). **TTFD = max(home, explore, charts)**, bukan home saja.
  Satu endpoint lambat menahan seluruh Beranda, padahal section
  `home()` saja sudah cukup untuk tampilan awal.
- `HomeViewModel.kt:28` — state awal `Loading`: sebelum `Success`,
  layar menampilkan indikator loading, bukan konten. Bila `home()`
  cache-miss di skenario B, TTFD = startup + RTT jaringan penuh.
- `HomeScreen.kt:213` — cover memakai Coil `AsyncImage`: gambar
  di-load **setelah** state Success; TTFD yang didefinisikan sebagai
  "section tampil" tidak menunggu gambar selesai (keputusan sadar —
  catat di lembar hasil bila definisi diubah).
- `MusicRepository.kt:190` — `home()` berjalan di `Dispatchers.IO`
  dan memanggil `bridge.home()` (blocking FFI ke Rust) — benar
  tidak di main thread, tapi tetap mengunci TTFD pada jaringan/cache.

### 5.5 Dex / class loading — belum dioptimasi, belum terukur

- `app/build.gradle.kts` — `isMinifyEnabled = false` (release) dan
  `proguard-rules.pro` hanya placeholder 1 baris komentar. Artinya
  dex dikirim tanpa shrink: semua class Compose + Material3 +
  Navigation + Media3 + Room + WorkManager + OkHttp + JNA + Coil
  (`app/build.gradle.kts`, dependencies) ikut, dan class loading
  saat start lebih berat dari yang seharusnya.
- **Tidak ada Baseline Profile** di repo (tidak ada modul/profile
  `baseline-prof.txt`, tidak ada dependensi `profileinstaller`).
  Tanpa itu, ART menginterpretasi/JIT-compile jalur start di
  HP kentang pada cold start pertama — biaya yang berulang tiap
  instal baru.
- Ukuran dex **BELUM TERVERIFIKASI** (`docs/PERF-BUDGET.md` §2.3) —
  jangan klaim dex besar/kecil sebelum `measure-apk.sh <apk>` pada
  APK pertama. Yang bisa dikatakan sekarang: konfigurasi build
  **tidak melakukan apa pun** untuk mengecilkan dex.

### 5.6 Hal lain yang diperiksa dan dinyatakan BUKAN masalah start

- **Manifest minimal** (`AndroidManifest.xml`): hanya 1 activity +
  1 service; tidak ada `ContentProvider`, `BroadcastReceiver`, atau
  `BOOT_COMPLETED` (permission-nya sudah dihapus, komentar
  `AndroidManifest.xml:10-11`). Tidak ada inisialisasi provider
  pihak ketiga di jalur start.
- **Room 7 entitas** (`MusicDatabase.kt:12-27`, `43-49`:
  `Room.databaseBuilder(...).fallbackToDestructiveMigration().build()`):
  biaya build hanya terjadi saat DB pertama dipakai (unduhan/library),
  bukan saat start — **kecuali** bila ada pemanggil tak terduga di
  jalur start; verifikasi dengan grep saat sesi ukur.
- **`PlaybackService.onDestroy`** (`PlaybackService.kt:103-125`):
  sengaja tidak melepas engine (process-scoped) — benar untuk
  warm start, dan tidak berpengaruh ke cold start.
- **`RustMusicRepository` / `RustAudioSource` / `RustDownloadUrlProvider`**:
  konstruktornya ringan (hanya menyimpan `sharedCore`); biaya ada di
  `sharedCore` itu sendiri (§5.1), bukan di wrapper-nya.

---

## 6. Rencana optimasi bila hasil > 2 detik

**Aturan:** optimasi dilakukan **satu per satu**, diurutkan dari
prioritas, dengan **pengukuran ulang penuh (§3) setelah tiap item**
dan commit terpisah per item. Jangan menerapkan 3 item sekaligus lalu
mengukur — penyebab perbaikan tidak akan ketahuan. Item yang tidak
terbukti memperbaiki angka di HP 2 GB **di-revert**. Semua estimasi
dampak di bawah ini adalah **hipotesis yang harus dibuktikan angka**,
bukan klaim.

### P0 — Lakukan dulu (mengubah kapan pekerjaan dilakukan, bukan apa yang dilakukan)

| # | Optimasi | Lokasi kode | Alasan / efek yang diharapkan |
|---|---|---|---|
| P0-1 | **Tunda mesin playback sampai dibutuhkan.** Jangan `startService` + `getEngine()` di `MainActivity.onCreate` (`MainActivity.kt:111`, `119-121`). Pindahkan ke: (a) `LaunchedEffect` setelah frame pertama ter-compose, atau (b) saat pengguna pertama kali menekan putar / membuka PlayerScreen. Service tetap started-service seperti sekarang, hanya waktunya digeser. | `MainActivity.kt:111-121`, `PlaybackService.kt:136-151` | Mengeluarkan ExoPlayer + MediaSession + HandlerThread dari jalur TTID→TTFD. Kandidat penghemat terbesar; risiko: putaran pertama dari Beranda butuh engine siap — ukur waktu tap→putar setelah perubahan (jangan sampai cold start cepat tapi tap pertama jadi lambat). |
| P0-2 | **Pindahkan `newWithCache` dari main thread** — atau paling tidak, ukur dulu (§4.2) lalu putuskan. Opsi: (a) init `sharedCore` di coroutine/`Dispatchers.IO` di `Application.onCreate` dan buat `musicRepository` menunggu kesiapannya (Home menampilkan Loading sementara — sudah begitu sekarang); (b) bila pengukuran menunjukkan JNA load < 100 ms, **jangan** ubah — kompleksitas tidak sebanding. | `MusicTodayApp.kt:72-80,87` | JNA double-load `.so` 3,77–5,74 MB di main thread adalah blokir paling awal; memindahkannya membebaskan main thread untuk menggambar frame pertama. Risiko: race antara repository dan UI — butuh state "core belum siap" yang eksplisit, jangan `lateinit` yang bisa crash. |
| P0-3 | **Pasang SplashScreen API + `reportFullyDrawn()`.** `installSplashScreen()` di `MainActivity.onCreate` sebelum `setContent`; `reportFullyDrawn()` saat `HomeUiState.Success` pertama tampil. | `MainActivity.kt:110-112`, `themes.xml`, `HomeScreen`/`NavGraph` | Tidak mempercepat TTFD, tapi (a) TTID terasa instan (ikon + background, bukan jendela putih), (b) memberi sinyal `Fully drawn` resmi untuk pengukuran §1.4 metode 2. Syarat pengukuran yang benar — kerjakan ini **sebelum** batch ukur resmi, bukan sesudah. |
| P0-4 | **Render Beranda dari `home()` dulu; `explore`/`charts` menyusul.** Ubah `HomeViewModel.load()` agar `Success` di-emit setelah `homeDeferred.await()` saja, lalu `explore`/`charts` di-emit sebagai update state berikutnya (section bertambah saat tiba). | `HomeViewModel.kt:74-76,93-99` | Memutus ketergantungan TTFD pada request paling lambat dari tiga. Ini perubahan perilaku UI (section muncul bertahap) — perlu persetujuan UX/koordinator, tapi dari sisi performa ini P0. |

### P1 — Setelah P0 (mengecilkan yang dimuat)

| # | Optimasi | Lokasi kode | Alasan / efek yang diharapkan |
|---|---|---|---|
| P1-1 | **Strip `.so` + single-ABI arm64** (sudah direncanakan `docs/PERF-BUDGET.md` §5.1–5.2 — ulangi di sini karena berdampak langsung ke cold start, bukan hanya ukuran APK). `[profile.release] strip = true` di `core/Cargo.toml`; `abiFilters "arm64-v8a"` atau split/AAB. | `core/Cargo.toml`, `app/build.gradle.kts`, `core/jniLibs/` | `.so` arm64 5,74 MB → 3,77 MB (−34%); lebih sedikit page-in + relokasi saat JNA load. Keputusan single-ABI vs split adalah keputusan produk (HP 32-bit) — perlu ruling Malik/koordinator. |
| P1-2 | **Aktifkan R8 + isi `proguard-rules.pro`.** `isMinifyEnabled = true`, `isShrinkResources = true`, aturan keep untuk UniFFI/JNA (`musictoday_core.kt`, `RustAudioSource`), Room (entity/DAO), Media3, WorkManager. | `app/build.gradle.kts`, `app/proguard-rules.pro` | Dex lebih kecil → class loading lebih cepat + APK lebih kecil. Risiko: aturan keep yang salah merusak runtime — wajib diikuti batch tes + cold start ulang. Jangan klaim angka sebelum APK pertama diukur. |
| P1-3 | **Baseline Profile.** Tambah modul `:baselineprofile` (atau `baselineProfile {}` di app) dengan aturan perjalanan start: `MainActivity` → Home. | Baru: modul baseline profile | ART mengkompilasi jalur start lebih dulu (AOT saat instal) — mengurangi JIT di cold start pertama di HP kentang. Efek hanya terlihat di **instal baru** (skenario B); ukur A dan B terpisah. |
| P1-4 | **Optimasi ukuran Rust** (setelah P1-1): `opt-level = "z"`, `lto = true`, `codegen-units = 1`, `panic = "abort"` di `[profile.release]`. | `core/Cargo.toml` | `.text` arm64 2,39 MB adalah ruang tekan (`docs/PERF-BUDGET.md` §2.1). Ukur ulang `.so` + cold start tiap perubahan; `lto`/`codegen-units=1` memperlambat build Rust — timbang terhadap waktu build. |

### P2 — Bila masih > 2 detik setelah P0–P1 (arsitektur / trade-off produk)

| # | Optimasi | Keterangan |
|---|---|---|
| P2-1 | **Tunda `MediaController.buildAsync()`** sampai MiniPlayer benar-benar dibutuhkan (ada lagu dibuka). Saat ini dibangun di setiap komposisi pertama (`MainActivity.kt:138-139`) meski `nowPlaying.songId == null`. | Penghemat kecil; lakukan hanya bila trace menunjukkan IPC controller berkontribusi. |
| P2-2 | **Cache-first Home yang lebih agresif.** Pastikan `FileCache` dipakai untuk render pertama bahkan saat TTL lewat (stale-while-revalidate: tampilkan cache lama + refresh di latar), daripada menunggu jaringan. Perlu perubahan kontrak cache di Rust (`core/src/bridge.rs`, `FileCache`) + persetujuan produk (konten bisa basi ≤ 1 jam). | Mengubah skenario B menjadi mendekati skenario A. |
| P2-3 | **Kurangi beban komposisi pertama.** Audit `HomeScreen` + `BottomNavBar` (`MainActivity.kt:230-260`): hindari pekerjaan berat di komposisi pertama (mis. Coil preload, daftar panjang langsung penuh). Ukur dengan `FrameTimingMetric` sebelum mengubah. | Hanya bila trace menunjukkan komposisi/measure/layout sebagai penyumbang. |
| P2-4 | **Evaluasi JNA → JNI langsung.** JNA menambah lapisan dispatch + load ganda (`musictoday_core.kt:818-831`). JNI langsung lebih cepat tapi butuh penulisan ulang binding — biaya besar, hanya bila profiling membuktikan JNA sebagai penyumbang dominan. **Jangan** mulai ini tanpa angka Perfetto. | Opsi terakhir; butuh keputusan arsitektur koordinator. |
| P2-5 | **Pengecualian Task 6 Step 4.** Bila P0–P2 habis dan median skenario A tetap > 2.000 ms di HP 2 GB, catat pengecualian dengan angka nyata (median/p90, perangkat, APK, potongan waktu §4.2) dan ajukan ke koordinator/Malik: terima angka itu, turunkan target, atau alihkan sumber daya. **Bukan** kegagalan agen ukur — ini hasil yang sah dari Task 6 Step 4. | |

### Yang TIDAK dilakukan (agar tidak buang waktu)

- Mengecilkan `res/` (7.531 B — tidak relevan, `docs/PERF-BUDGET.md` §2.2).
- Menghapus `WorkManager`/`Room` dari start — keduanya sudah lazy (§5.6).
- Optimasi berdasarkan asumsi tanpa trace (§4.2) — dilarang Task 6 Step 3
  ("perbaiki hanya yang melanggar target, berdasarkan hasil profiling,
  bukan asumsi").

---

## 7. Urutan kerja (checklist eksekusi)

1. [ ] **Sekarang (tanpa APK):** dokumen ini selesai; P0-3 (SplashScreen +
    `reportFullyDrawn`) **boleh** dikerjakan agen lain karena tidak butuh
    APK untuk ditulis — tapi verifikasinya tetap butuh APK.
2. [ ] **Gate Gradle lolos → APK pertama:** jalankan
    `./scripts/measure-apk.sh <apk>`; catat SHA-256 + ukuran (P1-1/P1-2
    belum tentu sudah diterapkan — catat apa adanya).
3. [ ] **Siapkan perangkat** (§2.1) + lembar hasil (§4.4).
4. [ ] **Batch ukur #1 (baseline):** skenario A (10×), B (5×), C (5×).
    Tulis hasilnya ke `docs/analysis/` + ringkas ke `docs/PERF-BUDGET.md`.
5. [ ] **Keputusan:** median A < 2.000 ms → Task 6 Step 2 selesai,
    lanjut Task 7. Median A ≥ 2.000 ms → §6 P0 satu per satu +
    ukur ulang tiap item.
6. [ ] **(Setelah Gradle lolos)** Buat modul `:benchmark`
    Macrobenchmark; jadikan angka Macrobenchmark sebagai sumber resmi
    berikutnya dan bandingkan dengan angka `am start -W` batch #1.
7. [ ] **Gate rilis:** median A < 2.000 ms + p90 < 2.500 ms di HP 2 GB
    (atau pengecualian tercatat §6 P2-5) → Task 6 Step 4 selesai.

---

## 8. Batasan dan hal yang belum bisa dijawab dokumen ini

- **Tidak ada angka cold start** — semua metrik di atas adalah rencana;
  angka pertama baru ada setelah APK + perangkat tersedia.
- **Gradle diblokir** — modul Macrobenchmark, Baseline Profile, R8,
  dan APK apa pun tidak bisa dibuat/diverifikasi sekarang. Dokumen ini
  sengaja tidak mendiagnosis Gradle (di luar tugas P4).
- **Estimasi dampak optimasi (§6) adalah hipotesis**, bukan janji —
  tiap item harus dibuktikan dengan pengukuran ulang di HP 2 GB.
- **Kotlin: 353 `@Test`, 0 dieksekusi; Rust: `cargo test` 115 lolos,
  0 gagal, 18 ignored** — status verifikasi saat HEAD `4126baf`;
  tidak ada kaitan langsung dengan cold start, dicatat agar pembaca
  tidak mengira angka di dokumen ini berasal dari tes yang sudah jalan.
- Bila APK pertama ternyata **debug** (bukan release), catat itu di
  lembar hasil: dex tanpa R8 + `.so` tanpa strip membuat angka debug
  **lebih lambat** dari release — jangan bandingkan angka debug dengan
  target 2 dtk tanpa kualifikasi; gate resmi memakai **release**
  (atau debug dengan catatan eksplisit bila release belum ada).
