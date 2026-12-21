# Rencana Pengukuran RAM — MusicToday Rebuild (Worker P5)

- **Tanggal:** 2026-12-21 01:47 WIB
- **Agen:** P5 (Performa — rencana ukur RAM), tim 50 agent rebuild MusicToday
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Target:** RAM resident **< 100 MB saat memutar musik** (docs/PLAN.md Task 6; docs/PERF-BUDGET.md §1)
- **Status dokumen ini:** RENCANA, bukan hasil ukur. **Belum ada satu pun angka RAM yang terukur** — tidak ada APK di repo dan Gradle diblokir total, sehingga semua skenario di bawah ini baru bisa dijalankan begitu APK pertama ada. Semua perkiraan besaran di §5 adalah **hipotesis dari pembacaan kode** (diberi label HIPOTESIS) dan harus diganti angka nyata setelah pengukuran pertama.
- **Batasan tugas:** baca-saja — tidak ada kode yang diubah, tidak ada Gradle yang dijalankan, tidak ada diagnosis Gradle. File ini satu-satunya file yang ditulis.

---

## 1. Ringkasan eksekutif

| Item | Isi |
|---|---|
| Metrik gate | **PSS TOTAL** dari `adb shell dumpsys meminfo com.musictoday` saat memutar musik, < 100 MB |
| Alat utama | `dumpsys meminfo` (angka resmi), Android Studio Profiler (tren + heap), Perfetto + heapprofd (bila perlu bedah native heap Rust) |
| Skenario | 8 skenario (§4): idle, memutar (foreground/background/layar mati), browsing/scroll, navigasi detail, lirik, unduh, stres, memori rendah |
| Temuan kode terpenting | Tidak ada konfigurasi memori eksplisit di mana pun: **Coil tanpa `ImageLoader` kustom** (default library berlaku), **ExoPlayer tanpa `LoadControl` kustom** (`PlaybackService.kt:148` memakai `ExoPlayer.Builder(appContext).build()` polos), **Room tanpa batas page-cache**, `largeHeap` tidak dipakai. Artinya perilaku RAM saat ini sepenuhnya ditentukan default library — pengukuran pertama akan mengukur default itu, bukan tuning kita |
| Risiko terbesar (hipotesis) | Lonjakan transien parsing JSON Rust: satu respons dibatasi 10 MB (`core/src/body_limit.rs`), dibaca jadi `String` lalu di-parse jadi `serde_json::Value` lalu di-`to_string()` lagi untuk cache (`core/src/api.rs`) — 2–3 salinan di memori sekaligus. Respons normal puluhan–ratusan KB sehingga ini kecil dalam praktik, tapi respons 10 MB bisa jadi spike ~20–40 MB |
| Penyumbang tetap terbesar (hipotesis) | Baseline ART + dex + framework (~25–35 MB), `.so` Rust yang di-`mmap` (~3–6 MB RSS efektif), Coil memory cache + bitmap (~5–15 MB saat browsing), ExoPlayer buffer audio Opus 71 kbps (kecil, < 1 MB) |
| Perkiraan kasar total saat memutar | **~50–70 MB PSS** (HIPOTESIS, §5.9) — di bawah target dengan headroom ~30 MB, tapi belum terbukti apa-apa sebelum diukur |

---

## 2. Metrik: PSS vs RSS — mana yang dipakai dan mengapa

### 2.1 Definisi

| Metrik | Arti | Cara baca |
|---|---|---|
| **RSS** (Resident Set Size) | Semua halaman memori yang sedang resident di proses ini, termasuk halaman shared yang juga dihitung di proses lain | `adb shell dumpsys meminfo` kolom `RSS`, atau `/proc/<pid>/status` `VmRSS` |
| **PSS** (Proportional Set Size) | RSS dengan halaman shared dibagi rata ke semua proses yang memakainya (halaman dipakai 4 proses dihitung ¼ untuk tiap proses) | `dumpsys meminfo` kolom `PSS`, baris `TOTAL` |
| **Private Dirty** | Halaman yang hanya milik proses ini dan sudah ditulis — memori yang benar-benar "milik" aplikasi dan tidak bisa dibebaskan tanpa membunuh proses | `dumpsys meminfo` kolom `Private Dirty`, baris `TOTAL` |
| **Java Heap** | Heap ART/Dalvik (objek Kotlin/Java) | Bagian `Java Heap` di `dumpsys meminfo` |
| **Native Heap** | Heap native (Rust, JNI, malloc) — tempat alokasi reqwest/serde/JNA tinggal | Bagian `Native Heap` di `dumpsys meminfo`; detailnya via Perfetto heapprofd |
| **Graphics / GL / EGL** | Buffer grafis (tekstur, framebuffer, bitmap yang di-upload ke GPU) | Bagian `Graphics` di `dumpsys meminfo` |
| **.so mmap** | Halaman file `.so` yang di-`mmap` ke memori | Bagian `.so mmap` di `dumpsys meminfo` |

### 2.2 Keputusan: PSS TOTAL adalah angka gate

- **Yang dinilai lolos/gagal: kolom `PSS`, baris `TOTAL`, dari `dumpsys meminfo com.musictoday`.** Target: **< 100 MB** (dalam satuan yang dilaporkan `dumpsys`, yaitu KB — 100 MB ≈ 102.400 KB).
- **Mengapa bukan RSS:** RSS menghitung penuh setiap halaman shared (framework Android, `.so` sistem, font) sekalipun halaman itu juga dipakai puluhan proses lain. Dua aplikasi identik bisa punya RSS berbeda hanya karena library sistemnya ikut dihitung penuh. RSS selalu ≥ PSS dan melebih-lebihkan beban aplikasi terhadap sistem — memakai RSS sebagai gate akan menghukum aplikasi atas memori bersama yang bukan kesalahannya.
- **Mengapa bukan Private Dirty saja:** Private Dirty memang ukuran "milik sendiri" yang paling jujur, tapi target proyek (PLAN.md Task 6, PERF-BUDGET.md) ditulis sebagai "memori resident" tanpa kualifikasi — dan PSS adalah konvensi Android untuk "berapa RAM yang dihabiskan aplikasi ini" (yang dipakai Android Vitals, `ActivityManager.getProcessMemoryInfo`, dan `dumpsys meminfo` sebagai angka headline). Private Dirty tetap dicatat di setiap pengukuran sebagai metrik kedua: bila PSS lolos tapi Private Dirty mendekati PSS, artinya aplikasi memang rakus memori sendiri; bila PSS tinggi tapi Private Dirty rendah, sebagian besar adalah halaman shared sistem.
- **Yang juga selalu dicatat (bukan gate, tapi diagnosis):** Java Heap, Native Heap, Graphics, `.so mmap`, dan `TOTAL` PSS per kategori (`App Summary` di bawah `dumpsys meminfo`). Kategori yang membengkak menunjukkan sumbernya tanpa perlu menebak — lihat §6.
- **Satuan:** laporkan dalam **MiB** (1 MiB = 1.048.576 B) agar konsisten dengan `scripts/measure-apk.sh` dan PERF-BUDGET.md; bila `dumpsys` melaporkan KB, konversi: MiB = KB ÷ 1024. Tulis satuan di setiap angka — jangan tulis "85" tanpa "MB/MiB".

### 2.3 Aturan baca angka yang benar

1. **Jangan baca satu sampel.** Ambil 3 sampel per skenario dengan jeda 30 detik setelah kondisi stabil, laporkan **median** (bukan rata-rata — median kebal terhadap satu spike GC).
2. **Tunggu stabil.** Setelah tiap aksi (buka layar, mulai putar, selesai scroll), tunggu **30 detik** sebelum sampel pertama — memberi waktu GC, Coil menyelesaikan decode, dan ExoPlayer mengisi buffer. Sampel yang diambil 2 detik setelah aksi mengukur transien, bukan kondisi tunak.
3. **Pisahkan cold vs warm.** Cold start = setelah `adb shell pm clear com.musictoday` + kill proses. Warm = aplikasi sudah pernah jalan. Angka gate (memutar) diukur dari cold start yang diikuti alur normal, karena itu kondisi pengguna nyata.
4. **Pakai APK release** (atau minimal `debuggable=false` + R8 sesuai konfigurasi rilis saat itu) untuk angka gate. APK debug membawa overhead JDWP + kode tanpa shrink; bila hanya APK debug yang ada, catat itu sebagai caveat dan jangan klaim angka rilis.
5. **Satu variabel berubah per pengukuran.** Jangan ganti APK, perangkat, dan skenario sekaligus lalu membandingkan hasilnya.

---

## 3. Alat ukur

### 3.1 Alat utama: `adb shell dumpsys meminfo` (wajib, angka resmi)

Perintah dasar (package name dari `app/build.gradle.kts:14`, `applicationId = "com.musictoday"`):

```bash
# Paket + aktivitas utama: com.musictoday / .MainActivity (app/src/main/AndroidManifest.xml)
adb shell dumpsys meminfo com.musictoday
```

Yang dibaca dari output:

- Baris `TOTAL` → kolom **PSS** (angka gate), **Private Dirty**, **RSS**.
- Blok `App Summary` → `Java Heap`, `Native Heap`, `Code`, `Stack`, `Graphics`, `Private Other`, `System`, `TOTAL` + `TOTAL SWAP PSS`.
- Blok `Objects` → `Views`, `Activities`, `AssetManagers` — naiknya `Views`/`Activities` yang tidak turun setelah back mengindikasikan layar bocor (leak) di backstack Compose/Navigation.
- Opsi `-d` (`dumpsys meminfo -d`) bila perlu rincian dalvik per kategori.

Perintah pendukung:

```bash
# PSS saja, cepat, untuk sampling berulang (dipakai skrip §3.4)
adb shell dumpsys meminfo com.musictoday | grep -E '^ *TOTAL'

# Status proses + OOM adj (apakah proses masih foreground service atau sudah di-kill sistem)
adb shell ps -A -o PID,PPID,VSZ,RSS,CMD | grep com.musictoday
adb shell dumpsys activity processes | grep -A 5 com.musictoday

# Memori sistem keseluruhan (apakah HP sudah tertekan saat pengukuran)
adb shell cat /proc/meminfo | grep -E 'MemTotal|MemFree|MemAvailable'
```

### 3.2 Android Studio Profiler — Memory Profiler (tren + heap, wajib untuk diagnosis)

- Jalankan APK dari Android Studio → tab **Profiler** → **Memory**.
- Yang dipakai: grafik **Java / Native / Graphics / Stack / Code** dari waktu ke waktu (melihat pola naik-turun, bukan satu titik), tombol **Dump Java heap** (mencari objek terbanyak — curigai `Bitmap`, `byte[]`, `String`, koleksi ViewModel), dan **Record native allocations** bila Native Heap yang membengkak.
- Kelebihan atas `dumpsys`: melihat *kapan* memori naik (saat scroll? saat `search()`? saat lagu berganti?) sehingga korelasi dengan aksi jelas. Kekurangan: butuh sesi interaktif, tidak bisa dipakai untuk angka gate formal — angka gate tetap dari `dumpsys` (Profiler sendiri menambah overhead pada proses yang diukur).
- Catat versi Android Studio + apakah pengukuran memakai `debuggable` build — Profiler membutuhkan build debuggable/profileable.

### 3.3 Perfetto (opsional, untuk bedah mendalam bila gate gagal)

- **System trace + heapprofd** (native heap Rust): `adb shell perfetto --config ... --out /data/misc/perfetto-traces/trace` atau via Android Studio → Profiler → System Trace. Heapprofd menunjukkan alokasi native per callstack — satu-satunya cara membuktikan apakah spike berasal dari `serde_json::Value`, buffer reqwest, atau JNA.
- **Kapan dipakai:** hanya bila §6 menunjukkan Native Heap sebagai biang (§6.3). Jangan jadikan Perfetto alat pertama — `dumpsys` + Memory Profiler cukup untuk 80% kasus.
- **Android GPU / Graphics:** bila kategori `Graphics` membengkak, tambahkan trace `gfx` Perfetto untuk melihat alokasi GraphicBuffer/tekstur.

### 3.4 Skrip sampling (dijalankan manual, bukan bagian repo)

Skrip ini **belum ada** di repo dan **tidak dibuat** dalam tugas ini (tugas ini hanya menulis dokumen ini). Bila koordinator menyetujui, skrip sampling dapat ditambahkan ke `scripts/measure-ram.sh` mengikuti pola `scripts/measure-apk.sh` — kerangka perintahnya:

```bash
#!/usr/bin/env bash
# Kerangka — BELUM dibuat, contoh untuk pelaksana pengukuran.
PKG=com.musictoday
# Ambil PSS TOTAL (KB) 3x dengan jeda 30 detik, laporkan median.
for i in 1 2 3; do
  adb shell dumpsys meminfo $PKG | awk '/^ *TOTAL/ {print $2}'
  sleep 30
done
# Catat juga App Summary per sampel penuh (satu kali, ke file log):
adb shell dumpsys meminfo $PKG > "meminfo-$(date +%Y%m%d-%H%M%S).txt"
```

Catatan: `scripts/measure-apk.sh` saat ini **tidak mengukur RAM sama sekali** — ia eksplisit `SKIP: RAM < 100 MB saat memutar (butuh emulator/perangkat)` (PERF-BUDGET.md §6). Jangan mengklaim `measure-apk.sh` sudah mencakup RAM; skrip RAM adalah pekerjaan lanjutan setelah APK ada.

### 3.5 Yang TIDAK dipakai sebagai alat ukur

- **Task Manager / Settings → Apps → Memory di HP:** angkanya dibulatkan, tidak membedakan PSS/RSS, dan tidak bisa diulang secara skrip. Hanya untuk kesan kasar.
- **Logcat `GC_` / `onTrimMemory`:** sinyal sekunder, bukan pengukuran.
- **Emulator dengan RAM host besar tanpa batas:** pengukuran harus di profil perangkat yang mewakili target (RAM 2–3 GB). Emulator default 4–8 GB menyembunyikan tekanan memori; set RAM emulator ke 2 GB (atau pakai HP fisik RAM 2–3 GB bila tersedia).

---

## 4. Skenario pengukuran

Perangkat ukur: **HP fisik atau emulator RAM 2–3 GB** (target PLAN.md Task 6), Android versi dicatat, APK release (atau debug bila release belum ada — catat sebagai caveat). Jaringan: Wi-Fi stabil; ytapi hidup (jalur primer — bila fallback Lokal aktif, catat karena `LocalClient` punya pola alokasi sendiri, `core/src/local.rs:176` memakai batas body yang sama).

Protokol umum tiap skenario: `pm clear` → cold start → jalankan langkah → tunggu stabil 30 detik → 3 sampel `dumpsys meminfo` berjeda 30 detik → catat median PSS TOTAL + Private Dirty + Java Heap + Native Heap + Graphics + `.so mmap`.

### S0 — Baseline idle (cold start, tanpa interaksi)

1. `adb shell pm clear com.musictoday`
2. `adb shell am start -W -n com.musictoday/.MainActivity` (catat juga `TotalTime` untuk cold start < 2 detik — Task 6 mengukur keduanya sekaligus)
3. Tunggu Home selesai muat + 30 detik stabil, jangan sentuh apa pun.
4. Sampel 3×.
5. **Ambang (hipotesis, bukan gate):** PSS < 60 MB. Baseline adalah lantai — semua skenario lain diukur sebagai *delta* terhadap angka ini. Bila baseline saja sudah > 80 MB, gate memutar hampir pasti gagal dan sumbernya ada di startup (`.so` load, Coil init, Room open, Compose first frame) — lihat §6.1.

### S1 — Idle 5 menit (deteksi leak pasif)

1. Dari S0, biarkan aplikasi idle 5 menit di Home (layar menyala, jangan sentuh).
2. Sampel pada menit ke-1, ke-3, ke-5.
3. **Ambang:** PSS menit ke-5 ≤ PSS menit ke-1 + 5 MB. Kenaikan lebih dari itu tanpa interaksi = alokasi latar yang tidak dibebaskan (curigai: retry/timer, `HandlerThread "playback-session"` yang tidak berhenti, WorkManager, atau cache yang tumbuh). Periksa juga `Objects → Activities/Views` tetap 1 layar.

### S2 — Memutar musik (SKENARIO GATE — angka yang dinilai)

1. Dari cold start → Home → cari lagu → putar satu lagu sampai benar-benar berbunyi (bukan hanya buffering).
2. Sampel A — **foreground + layar menyala, Player terbuka:** 3× setelah 30 detik pemutaran.
3. Sampel B — **background + layar menyala:** tekan Home (aplikasi ke background, foreground service + notifikasi media jalan), tunggu 30 detik, 3×.
4. Sampel C — **background + layar mati:** matikan layar (`adb shell input keyevent 26`), tunggu 60 detik, nyalakan kembali hanya untuk mengambil sampel via adb (layar boleh mati selama sampling — `dumpsys` lewat adb tetap jalan), 3×.
5. Sampel D — **ganti lagu 3× berturut-turut** (next/next/next, antrean `PlayerRepository.setQueue`, `PlayerRepository.kt:417`), tunggu 30 detik setelah lagu ketiga berbunyi, 3×. Ini menguji apakah metadata/cover lagu lama dibebaskan.
6. **Gate: median PSS TOTAL sampel A < 100 MB.** Sampel B/C/D dicatat sebagai pendukung; bila A lolos tapi D naik > 15 MB dari A, ada retensi antar-lagu (cover/bitmap lama, antrean, atau `ViewModel` yang menahan `PlayerUiState` lama) — tetap dilaporkan sebagai temuan meski gate lolos.

### S3 — Browsing & scroll Home/Search (tekanan bitmap terbesar)

1. Cold start → Home → scroll naik-turun seluruh Home 5× (melewati semua section).
2. Buka Search → ketik 3 query berbeda (mis. "payung teduh", "sheila on 7", "peterpan") → scroll tiap hasil sampai bawah.
3. Sampel 3× setelah scroll terakhir + 30 detik stabil.
4. **Ambang (hipotesis):** PSS < 90 MB, dan PSS 30 detik setelah kembali ke Home ≤ PSS sebelum browsing + 10 MB (bitmap hasil scroll harus dibebaskan kembali oleh Coil/LazyColumn; bila tidak turun, memory cache Coil menahan terlalu banyak — lihat §7 prioritas 1).

### S4 — Navigasi detail (Artist / Album / Playlist, 10 layar)

1. Dari Home, buka 10 layar detail bergantian (Artist → back → Album → back → Playlist → back …) — ini skenario "navigasi 10 layar tanpa OOM" dari PLAN.md Task 5 Step 5.
2. Sampel 3× setelah layar ke-10 + 30 detik stabil; catat `Objects → Activities` dan jumlah `ViewModel` bila terlihat di heap dump.
3. **Ambang (hipotesis):** PSS < 90 MB dan tidak naik monoton tiap layar (naik ~2 MB per layar yang tidak turun = backstack/ViewModel bocor).

### S5 — Lirik sinkron (tekanan kecil, verifikasi tidak ada parsing boros)

1. Putar lagu berlirik → buka Lyrics → biarkan lirik berjalan mengikuti `PlayerRepository.positionMs` (`PlaybackService.kt:212`, `PlayerScreen`/`LyricsScreen`) selama 60 detik.
2. Sampel 3×.
3. **Ambang (hipotesis):** delta terhadap S2-A < 5 MB. Lirik adalah teks (`List<LyricsLine>`, `MusicRepository.kt`) — bila delta besar, curigai pemuatan ulang `lyrics()` tiap tick atau `StateFlow` yang menahan seluruh lirik + highlight per baris.

### S6 — Unduh lagu (DownloadWorker + OkHttp streaming)

1. Dari Library/detail lagu → unduh 1 lagu Opus 71 kbps sampai selesai (file ke `downloads/`, `DownloadWorker.kt`).
2. Sampel selama unduhan berjalan (tengah jalan) 3×, dan setelah selesai + 30 detik 3×.
3. **Ambang (hipotesis):** delta terhadap idle < 10 MB selama mengunduh. Unduhan di-streaming dengan buffer 8 KB (`DownloadWorker.kt:185`) sehingga semestinya hampir tidak menambah RAM; bila naik besar, curigai OkHttp menahan body di memori atau progres Room tiap 1 MB (`DownloadWorker.kt:323-324`) menumpuk transaksi.

### S7 — Stres (shuffle + antrean panjang + putar berjam-jam, simulasi singkat)

1. Buat antrean panjang (playlist/album berisi ≥ 50 lagu) → `setQueue` → shuffle ON → putar, next 10× cepat (tiap lagu hanya 5 detik lalu next).
2. Sampel 3× setelah lagu ke-10 berbunyi + 30 detik stabil.
3. **Ambang (hipotesis):** PSS < 100 MB dan delta terhadap S2-A < 15 MB. Antrean hanya `List<String>` ID (`PlayerRepository.kt:197-198`) sehingga semestinya murah; kenaikan besar menunjuk retensi cover/metadata per lagu yang sudah lewat.

### S8 — Tekanan memori sistem (aplikasi di-background + beban lain)

1. Putar lagu (foreground service jalan) → tekan Home → buka 2–3 aplikasi berat lain (browser dengan beberapa tab / galeri) → kembali ambil `dumpsys meminfo com.musictoday`.
2. Catat apakah proses masih hidup, apakah pemutaran berlanjut, dan PSS saat itu; catat `MemAvailable` sistem.
3. **Ambang:** pemutaran tidak mati (service tidak di-kill) dan PSS tidak naik > 10 MB dari S2-B. Skenario ini bukan gate formal — HP 2 GB akan menekan semua aplikasi — tapi membuktikan aplikasi tidak menjadi korban pertama `lowmemorykiller` karena rakus. Bila proses mati, periksa `logcat` baris `lowmemorykiller`/`onTrimMemory` dan laporkan sebagai temuan keandalan, bukan sekadar angka.

### Tabel pencatatan (isi per pengukuran)

| Kolom | Isi |
|---|---|
| Tanggal/jam, perangkat (model, RAM, Android), APK (versi, release/debug, SHA) | — |
| Skenario (S0–S8), kondisi jaringan, ytapi primer/fallback | — |
| PSS TOTAL median (3 sampel + masing-masing nilai) | — |
| Private Dirty, Java Heap, Native Heap, Graphics, `.so mmap` | — |
| `Objects`: Activities, Views | — |
| `MemAvailable` sistem saat ukur | — |
| Lolos/gagal vs ambang skenario | — |
| File log `dumpsys` mentah (lampirkan) | — |

---

## 5. Sumber pemakaian RAM dari pembacaan kode

Semua referensi file:baris diperiksa pada HEAD `4126baf`. Perkiraan besaran berlabel **HIPOTESIS** (belum ada pengukuran yang membuktikan) atau **TERUKUR** (angka dari file/dokumen yang sudah diukur sebelumnya). Bila baris bergeser karena edit paralel agen lain, cari simbol yang sama.

### 5.1 Baseline proses: ART + dex + framework (terbesar, tidak terlihat di kode aplikasi)

- **Sumber:** tidak ada satu baris kode pun — ini biaya tetap setiap proses Android: runtime ART, class dex (Kotlin + Compose + Media3 + Room + WorkManager + OkHttp + JNA + Coil), framework, dan font/sistem.
- **Perkiraan (HIPOTESIS):** ~25–35 MB PSS untuk aplikasi Compose ukuran ini. Dex belum terverifikasi (PERF-BUDGET.md §2.3: "BELUM TERVERIFIKASI — tidak ada APK; Gradle diblokir"). Satu-satunya angka terkait: sumber Kotlin `app/src/main/java` 332.538 B / 40 file dan binding UniFFI 119.184 B (PERF-BUDGET.md §2.2) — itu ukuran *sumber*, bukan dex, dan tidak bisa dikonversi langsung ke RAM.
- **Cara memverifikasi:** S0 — kategori `Code` + `Java Heap` di `dumpsys meminfo` adalah lantai ini. Bila `Code` saja > 20 MB, R8/minify (saat ini `isMinifyEnabled = false`, `app/build.gradle.kts:24`) adalah tuas pertama untuk ukuran dex — tapi R8 memengaruhi ukuran APK, bukan RAM secara langsung; jangan klaim R8 menurunkan RAM sebelum diukur.

### 5.2 Rust `.so` — `core/jniLibs/*/libmusictoday_core.so` (TERUKUR sebagian)

- **Sumber:** `app/build.gradle.kts:44-47` — `jniLibs.srcDirs("../core/jniLibs")`; `.so` dimuat saat `MusicToday` pertama dipakai (JNA/UniFFI).
- **Ukuran file (TERUKUR 2026-12-21, perintah `ls -l`):** arm64-v8a **5.760.176 B** (~5,49 MiB), armeabi-v7a **3.995.888 B** (~3,81 MiB). Catatan: sedikit lebih besar dari PERF-BUDGET.md §2.1 (5.743.688 B / 3.977.696 B, diukur 2026-12-20) — `.so` di-rebuild sejak itu; angka PERF-BUDGET sudah kedaluwarsa untuk ukuran persisnya, jalankan ulang `scripts/measure-apk.sh` sebelum mengutip.
- **Dampak RAM (HIPOTESIS):** ukuran file ≠ RAM. `.so` di-`mmap` dari APK (tanpa kompresi) — hanya halaman yang benar-benar dieksekusi/dibaca yang menjadi resident. PERF-BUDGET.md §2.1 mencatat `.text` arm64 2.392.632 B (~2,39 MB) sebagai isi kode terbesar setelah strip. Perkiraan RSS efektif `.so`: **~3–6 MB** (kode yang tersentuh + data + relokasi). Kategori `dumpsys` yang membuktikan: `.so mmap`.
- **Catatan:** kedua `.so` masih `not stripped` (`file` melaporkan demikian, PERF-BUDGET.md §2.1) — simbol debug memperbesar file APK, tapi **tidak** menambah RAM runtime secara signifikan (halaman `.symtab` tidak disentuh saat eksekusi dan tidak di-`mmap` resident). Jangan klaim strip `.so` menghemat RAM — strip menghemat ukuran APK, bukan PSS. Yang memengaruhi RAM adalah *kode yang dieksekusi*, bukan simbolnya.

### 5.3 Rust heap: reqwest + rustls + serde (native heap)

- **Sumber:** `core/Cargo.toml` — `reqwest 0.12` (`blocking`, `rustls-tls`, `rustls-tls-native-roots`), `serde_json`, `uniffi 0.29`; satu instance bersama `MusicTodayApp.sharedCore` (`app/src/main/java/com/musictoday/MusicTodayApp.kt:56-58`) sehingga hanya **satu** pool koneksi reqwest untuk seluruh aplikasi (perbaikan F1/F4 — sebelumnya 4 instance). `core/src/bridge.rs:44-49` — satu `YtapiClient` per `MusicToday`.
- **Perkiraan (HIPOTESIS):** steady-state **~1–3 MB** native heap (pool koneksi, buffer TLS rustls, bundle webpki-roots yang sudah di-`mmap` dari `.so`). Lonjakan transien saat request: lihat §5.4.
- **Cara memverifikasi:** kategori `Native Heap` di `dumpsys`; bila membengkak, Perfetto heapprofd (§3.3) untuk membedakan alokasi Rust vs JNA vs OkHttp.

### 5.4 Respons JSON: batas 10 MB + 2–3 salinan transien (risiko spike terbesar)

- **Sumber:**
  - `core/src/body_limit.rs:33` — `MAX_RESPONSE_BODY_BYTES: usize = 10 * 1024 * 1024` (10.485.760 B); `core/src/api.rs:224-273` (`get_json_deadline`) membaca body secara streaming dengan hitungan byte sendiri dan menolak di atas batas; `core/src/local.rs:176` memakai batas yang sama untuk POST Innertube.
  - `core/src/api.rs:331-351` (`get_cached_q_ttl`): respons di-parse jadi `serde_json::Value`, lalu `cache.put(key, &value.to_string())` — **serialisasi ulang seluruh Value menjadi String kedua** sebelum ditulis ke disk.
  - `core/src/cache.rs:57-70` (`FileCache::get`): `fs::read_to_string` — seluruh file cache dibaca jadi satu `String` sekaligus.
  - `core/src/api.rs:224` + `core/src/body_limit.rs` (dokumen modul): respons sah ytapi/Innertube "puluhan–ratusan KB", sampel terbesar < 1 MB.
- **Perkiraan (HIPOTESIS, dihitung):** untuk respons ukuran `N` byte, memori transien puncak ≈ `N` (String body) + `~1,5–2×N` (`serde_json::Value` hasil parse — Value menyimpan string + struktur) + `N` (String hasil `to_string()` untuk cache) ≈ **3–4,5×N** sesaat, sebelum salinan lama di-drop Rust. Respons normal 200 KB → puncak ~0,6–0,9 MB (abaikan). Respons 1 MB → ~3–4,5 MB (terasa di HP 2 GB). Respons 10 MB (batas maksimum yang masih lolos) → **~30–45 MB spike** — sendiri sudah bisa mendorong total melewati 100 MB bila bertepatan dengan pemutaran + Coil penuh. Ini skenario terburuk teoritis, bukan kondisi normal.
- **Peredam yang sudah ada di kode:** batas 10 MB menolak respons raksasa sebelum menumpuk (`body_limit.rs`); baca streaming berhenti segera setelah melewati batas; TTL cache (home 1 jam `core/src/api.rs:20`, search 300 detik `core/src/api.rs:27`) membuat request berulang tidak mengulang spike; audio URL **tidak pernah** di-cache (`core/src/api.rs:416-417`).
- **Cara memverifikasi:** S3 dengan respons besar — pantau Native Heap di Memory Profiler saat `home()`/`search()` pertama kali (cache dingin) vs kedua kali (cache hangat). Spike yang hanya muncul saat cache dingin = sumbernya di sini.

### 5.5 FileCache Rust 10 MB — batas disk, bukan batas RAM

- **Sumber:** `core/src/cache.rs:12` — `DEFAULT_MAX_BYTES: u64 = 10 * 1024 * 1024`; `core/src/cache.rs:79-111` (`evict_if_needed`) — evict entri tertua (mtime) saat total dir melewati cap; satu entri oversized tidak pernah dihapus (`keep`).
- **Dampak RAM (HIPOTESIS):** kecil dan **tidak sebanding** dengan 10 MB. Cache tinggal di disk; yang masuk RAM hanya satu entri yang sedang dibaca (`fs::read_to_string`, §5.4) — bukan seluruh 10 MB sekaligus. Jadi "cache 10 MB" **bukan** berarti "+10 MB RAM". Yang perlu diawasi: jumlah entri (tiap `search:<query>:<filter>` adalah satu file, `core/src/api.rs:378`) — ratusan query berbeda = ratusan file kecil, tapi tetap hanya satu yang dibaca per request.
- **Satu kelemahan yang terbaca di kode:** `evict_if_needed` (`cache.rs:94-100`) memanggil `fs::read_dir` + `fs::metadata` untuk **semua** file tiap `put` — murah untuk puluhan file, tapi tidak ada batas jumlah entri; bila entri mencapai ribuan, tiap `put` memindai ribuan metadata (CPU/IO, bukan RAM). Bukan temuan RAM — dicatat agar tidak salah didiagnosis sebagai masalah memori.

### 5.6 ExoPlayer / Media3 — buffer audio kecil, tanpa konfigurasi kustom

- **Sumber:** `app/src/main/java/com/musictoday/player/PlaybackService.kt:148` — `ExoPlayer.Builder(appContext).build()` **tanpa** `setLoadControl`, `setTrackSelector`, atau `setMediaSourceFactory` kustom; `PlaybackService.kt:120-185` — satu mesin playback tunggal (`PlaybackEngine`: satu ExoPlayer + satu `PlayerRepository`) untuk seluruh proses; `PlaybackService.kt:193-212` — adapter `ExoPlayerPlayer` (`setMediaItem` + `prepare`, tanpa preload antrean ke ExoPlayer — antrean hidup di repository, `PlayerRepository.kt:412`).
- **Perkiraan (HIPOTESIS, dari default library — bukan dari kode):** Media3 `DefaultLoadControl` untuk audio memakai buffer berbasis waktu (default `minBufferMs` 50.000 ms, `maxBufferMs` 50.000 ms). Pada bitrate audio Opus 71 kbps (`core/src/api.rs` — `DownloadInfo` pre-select Opus 71 kbps; stream pemutaran sejenis): 50 detik × 71.000 bit/detik ÷ 8 ≈ **~444 KB** buffer audio. Ditambah extractor, decoder (Opus — software, tanpa buffer video), dan AudioTrack: total ExoPlayer **~2–5 MB**. Ini kecil karena tidak ada video — aplikasi musik tidak membayar buffer video yang biasanya mendominasi pemutar.
- **Yang TIDAK ada (dan bagus untuk RAM):** tidak ada `setMediaItems` dengan seluruh antrean (hanya satu `MediaItem` aktif per lagu), tidak ada video surface, tidak ada cache download ExoPlayer (`SimpleCache` tidak dipakai — unduhan lewat `DownloadWorker`/OkHttp, §5.8).
- **Risiko kecil yang terbaca:** mesin process-scoped dan **tidak pernah** di-`release` (`PlaybackService.kt:91-101`, `onDestroy` sengaja tidak melepas ExoPlayer) — benar secara desain (satu mesin bersama), tapi berarti buffer + decoder ExoPlayer tetap resident selama proses hidup, termasuk setelah pengguna berhenti memutar dan kembali ke Home. S2-B/C mengukur apakah ini berarti (bandingkan PSS memutar vs idle setelah stop).

### 5.7 Coil 3 — gambar/thumbnail: default library, tanpa konfigurasi kustom

- **Sumber:** `app/build.gradle.kts` — `io.coil-kt.coil3:coil-compose:3.0.4`; **tidak ada** `ImageLoader`, `SingletonImageLoader`, `DiskCache`, atau `MemoryCache` kustom di seluruh `app/src/main/java` (grep `ImageLoader|SingletonImageLoader|DiskCache|MemoryCache` di luar binding UniFFI: nihil). Semua pemakaian memakai `AsyncImage` default Coil 3:
  - `app/src/main/java/com/musictoday/ui/home/HomeScreen.kt:213-220` — `item.smallThumbnail()?.url`, tampil 120 dp.
  - `app/src/main/java/com/musictoday/ui/search/SearchScreen.kt:199-205` — `smallThumbnail`, 56 dp.
  - `app/src/main/java/com/musictoday/ui/detail/ArtistScreen.kt:73-78,202-209` — `smallThumbnail`, 48 dp dan 96 dp.
  - `app/src/main/java/com/musictoday/ui/detail/AlbumScreen.kt:64` dan `PlaylistScreen.kt:64` — `thumbnails.smallThumbnail()`, 120 dp.
  - `app/src/main/java/com/musictoday/ui/library/LibraryScreen.kt:207,273` — `song.thumbnailUrl` / `download.thumbnailUrl` **langsung** (bukan `smallThumbnail()` — lihat catatan di bawah), 48 dp.
  - `app/src/main/java/com/musictoday/ui/player/PlayerScreen.kt:85-89` — `state.coverUrl`, tampil 240 dp.
- **Pemilihan ukuran thumbnail (bagus):** `app/src/main/java/com/musictoday/data/MusicRepository.kt:177-181` — `smallThumbnail()` memilih thumbnail lebar ≤ 120 (terbesar di bawah 120) dan fallback ke yang terkecil bila tidak ada yang ≤ 120. `PlayerViewModel.kt:68` — `coverUrl` juga berasal dari `smallThumbnail()?.url`. Jadi **seluruh** UI memakai varian w60/w120 — sesuai Review Focus PLAN.md ("thumbnail harus diminta dalam ukuran kecil (w60/w120)"). Satu-satunya pengecualian: `LibraryScreen.kt:207,273` memakai `thumbnailUrl` mentah dari `SongEntity`/`DownloadEntity` (`SongEntity.kt:39,45-46`) — bila URL yang tersimpan di Room adalah varian besar (mis. dari `SongDetail` yang tidak melalui `smallThumbnail()`), Library bisa memuat gambar besar. **Verifikasi saat pengukuran:** periksa satu URL `thumbnailUrl` di database vs `smallThumbnail()` — bila varian besar, itu temuan P1 (§7).
- **Perkiraan bitmap (HIPOTESIS, dihitung — rumus: lebar_px × tinggi_px × 4 byte ARGB_8888):**
  - Thumbnail daftar 120 dp pada layar xxhdpi (×3) → 360×360 px → **~518 KB** per bitmap yang sedang tampil.
  - Cover Player 240 dp ×3 → 720×720 px → **~2,1 MB** (satu gambar — terbesar tunggal di UI).
  - Thumbnail 48–56 dp ×3 → ~144–168 px → **~83–113 KB** per bitmap.
  - Layar Home dengan ~20 kartu terlihat: 20 × ~518 KB ≈ **~10 MB** bila semua bitmap ditahan penuh di memori — tapi Coil men-downsample ke ukuran tampil dan memory cache-lah yang menentukan berapa yang ditahan (lihat di bawah).
- **Memory cache Coil (HIPOTESIS, dari default library — bukan dari kode, wajib diverifikasi):** Coil 3 tanpa konfigurasi memakai memory cache default berbasis `ActivityManager.memoryClass` (sekitar 25% dari heap yang tersedia untuk aplikasi, pada praktiknya belasan MB di HP 2–3 GB) dan disk cache ~2% storage (min 10 MB, maks 250 MB). Disk cache tidak memengaruhi RAM kecuali saat decode. Artinya: **Coil adalah penyumbang RAM terbesar yang bisa diatur** — dan saat ini tidak diatur sama sekali. S3 adalah skenario yang membuktikannya (naik saat scroll, turun-tidaknya setelah kembali ke Home).
- **Cara memverifikasi:** kategori `Graphics` + `Java Heap` di `dumpsys` saat S3; heap dump dan cari objek `Bitmap` terbanyak + ukurannya. Bila `Graphics` naik > 10 MB selama scroll dan tidak turun, memory cache Coil adalah tersangka pertama.

### 5.8 Room — 7 tabel, singleton, tanpa batas eksplisit

- **Sumber:** `app/src/main/java/com/musictoday/data/local/MusicDatabase.kt:12-27` — `@Database` 7 entitas (`SongEntity`, `FavoriteEntity`, `HistoryEntity`, `PlaylistEntity`, `PlaylistSongEntity`, `QueueEntity`, `DownloadEntity`), `version = 2`, `exportSchema = false`; `MusicDatabase.kt:43-52` — singleton `getInstance` + `fallbackToDestructiveMigration()`; `app/src/main/java/com/musictoday/data/local/LibraryRepository.kt:16` — satu `LibraryRepository` per `MusicDatabase`.
- **Perkiraan (HIPOTESIS):** steady-state **~2–4 MB** (koneksi SQLite + page cache default SQLite ~2 MB + objek hasil query yang sedang dipegang ViewModel). Room tidak memuat seluruh tabel ke memori — DAO mengembalikan `Flow`/`List` per query; yang menentukan adalah **ukuran hasil query terbesar** (mis. riwayat tanpa `LIMIT` bila ada — periksa DAO saat pengukuran; tidak ditemukan `LIMIT` yang eksplisit dalam pembacaan cepat ini, jadi catat sebagai hal yang harus diperiksa agen data bila S4/S7 membengkak).
- **Unduhan (`DownloadWorker`):** `app/src/main/java/com/musictoday/player/DownloadWorker.kt:181-198` — streaming OkHttp `body.byteStream()` → `FileOutputStream` dengan buffer **`ByteArray(8192)`** (8 KB) — benar-benar streaming, file audio tidak pernah masuk RAM utuh. Progres dilaporkan ke Room tiap ~1 MB (`DownloadWorker.kt:323-324`, `PROGRESS_REPORT_BYTES = 1_048_576L`) agar tidak membanjiri Room. OkHttp client default (`DownloadWorker.kt:326-330`, timeout connect 30 dtk / read 60 dtk) tanpa cache HTTP. **Perkiraan unduhan: < 2 MB RAM tambahan** — S6 membuktikannya.

### 5.9 Compose / UI / ViewModel — retensi layar dan antrean

- **Sumber:** `PlayerRepository.kt:197-207` — antrean in-memory hanya `List<String>` ID lagu + `playOrder` indeks (`queueIds.toList()` per akses, `PlayerRepository.kt:228-229`) — untuk 50 lagu ≈ 50 × ~20 byte ≈ **~1 KB** (abaikan). `PlayerRepository.kt:189` — `StateFlow` shuffle/repeat (kecil). `PlayerViewModel.kt:233-237` — `PlayerUiState` menahan `coverUrl` (String URL, bukan bitmap — bitmap-nya di Coil). Lirik: `List<LyricsLine>` teks — satu lagu ~100 baris × ~50 byte ≈ **~5 KB** (abaikan).
- **Risiko retensi (HIPOTESIS):** Navigation Compose backstack + `ViewModel` per layar (`HomeViewModel`, `SearchViewModel`, `PlayerViewModel`, …) menahan `StateFlow` berisi `List<MusicItem>` hasil `home()`/`search()` — tiap `MusicItem` membawa `List<Thumbnail>` (beberapa URL + lebar). Untuk Home dengan ratusan item: ratusan × ~500 byte ≈ **~0,1–0,5 MB** — kecil, tapi **tidak dibebaskan** selama layar masih di backstack. S4 mengukur apakah 10 layar menumpuk atau dibebaskan (periksa `Objects → Activities` dan heap dump `ViewModel` yang masih hidup setelah back).
- **Thread latar yang hidup terus:** `HandlerThread("playback-session")` (`PlaybackService.kt:76`) + executor sleep timer (`PlayerRepository` — `shutdownTimers()` di `onDestroy`, `PlaybackService.kt:101-107`) + `WorkManager`. Masing-masing thread ~1 MB stack virtual (bukan RSS penuh) — total < 2 MB, tapi dicatat karena thread yang tidak mati adalah penyebab klasik "idle naik terus" di S1.

### 5.10 Rekap anggaran hipotesis saat memutar (S2-A)

| Komponen | Perkiraan PSS (HIPOTESIS) | Bukti kode |
|---|---|---|
| Baseline ART + dex + framework | 25–35 MB | §5.1 |
| `.so` Rust (mmap efektif) | 3–6 MB | §5.2, `.so mmap` |
| Rust heap (reqwest/rustls/serde, steady) | 1–3 MB | §5.3, Native Heap |
| ExoPlayer + AudioTrack + buffer Opus | 2–5 MB | §5.6 |
| Coil memory cache + bitmap tampil (cover 240 dp + MiniPlayer) | 3–8 MB | §5.7, Graphics/Java Heap |
| Room + SQLite | 2–4 MB | §5.8 |
| Compose UI + ViewModel + antrean + lirik | 2–5 MB | §5.9 |
| Foreground service + MediaSession + notifikasi | 1–2 MB | `PlaybackService.kt`, manifest `foregroundServiceType="mediaPlayback"` |
| **Total hipotesis** | **~40–68 MB** | — |
| **Headroom ke 100 MB** | **~30–60 MB** | — |
| Spike transien JSON 10 MB (bila terjadi bersamaan) | +30–45 MB sesaat | §5.4 — satu-satunya skenario yang bisa menembus gate sendirian |

**Baca tabel ini dengan benar:** ini adalah *hipotesis kerja* untuk merencanakan pengukuran, bukan hasil. Bila S2-A mengukur 85 MB, tabel ini salah di suatu tempat dan §6 yang menentukan di mana — jangan paksa angka ukur cocok dengan tabel ini.

---

## 6. Diagnosis: bila angka menyimpang, ke mana melihat

Gunakan kategori `dumpsys meminfo` sebagai penunjuk arah — jangan menebak:

| Gejala (dari `dumpsys meminfo`) | Tersangka pertama | Perintah / alat lanjutan | Rujukan kode |
|---|---|---|---|
| `Code` / `.so mmap` tinggi (> 15 MB) | `.so` Rust + dex | `dumpsys meminfo -d`; `unzip -l` APK (`.so` + dex) | §5.2, PERF-BUDGET.md §2 |
| `Native Heap` tinggi / naik terus | Rust heap, reqwest, JNA, JSON spike | Perfetto heapprofd; Memory Profiler → Record native allocations | §5.3, §5.4 |
| `Java Heap` tinggi | Koleksi ViewModel, `List<MusicItem>`, hasil Room tanpa batas | Dump Java heap → dominator tree; cari `ArrayList`, `String`, `MusicItem` | §5.9, §5.8 |
| `Graphics` tinggi / tidak turun setelah back | Bitmap Coil, memory cache, cover besar | Heap dump → `Bitmap` terbesar; cek URL thumbnail di Library | §5.7 |
| `TOTAL` naik tiap layar di S4 | Backstack / ViewModel bocor | `Objects → Activities`; heap dump → `ViewModel` yang masih hidup setelah back | §5.9 |
| `TOTAL` naik saat S6 (unduh) | OkHttp / Room progress | Memory Profiler saat unduh; periksa `DownloadWorker` | §5.8 |
| PSS naik tapi Private Dirty rendah | Halaman shared sistem, bukan aplikasi | Bandingkan dengan aplikasi pembanding di perangkat sama; jangan optimasi aplikasi untuk ini | §2.2 |
| Proses mati di S8 | `lowmemorykiller` / OOM adj | `logcat \| grep -i lowmemorykiller`; `dumpsys activity processes` | §4 S8 |

---

## 7. Rencana optimasi bila hasil > 100 MB (prioritas pemangkasan)

**Aturan besi (PLAN.md Task 6 Step 3): perbaiki hanya yang melanggar target, berdasarkan hasil profiling — bukan asumsi.** Urutan di bawah ini adalah urutan *eksekusi setelah diagnosis §6 menunjuk biang*, bukan urutan tebakan. Setiap item: lakukan **satu** perubahan → ukur ulang S2-A + S0 → catat delta → lanjut hanya bila masih > 100 MB. Jangan terapkan 5 optimasi sekaligus lalu mengklaim yang mana yang berhasil.

### Prioritas 0 — Pastikan pengukurannya benar (sebelum mengubah kode apa pun)

1. Ulangi S2-A 3× di perangkat berbeda (bila ada) — pastikan > 100 MB bukan artefak satu perangkat/ROM.
2. Pastikan APK yang diukur adalah **release** (debug + Profiler menempel bisa menambah 10–20 MB sendiri).
3. Pastikan tidak ada aplikasi lain yang menekan sistem saat ukur (`MemAvailable` dicatat di §4).

### Prioritas 1 — Coil: batasi memory cache + paksa downsample (bila `Graphics`/`Java Heap` biang)

Paling besar dampaknya, paling kecil risikonya, dan saat ini **tanpa konfigurasi sama sekali** (§5.7):

1. Pasang `ImageLoader` kustom (via `SingletonImageLoader.Factory` di `MusicTodayApp`): `MemoryCache` dibatasi eksplisit — mis. **maks 16 MB** atau 10% `memoryClass` (pilih satu, ukur) — dan `DiskCache` dibatasi mis. 50 MB.
2. Pastikan semua `AsyncImage` memakai `size()` sesuai tampil (Coil sudah men-downsample ke ukuran `Modifier.size`, tapi kunci ini dengan `ImageRequest.Builder.size(...)` di titik yang memakai URL mentah — `LibraryScreen.kt:207,273`).
3. Perbaiki `LibraryScreen.kt:207,273` agar memakai `smallThumbnail()` (atau URL varian kecil yang tersimpan) — jangan biarkan satu layar memakai `thumbnailUrl` mentah yang bisa jadi varian besar.
4. Pertimbangkan `Bitmap.Config.RGB_565` untuk thumbnail daftar (2 byte/px, separuh ARGB_8888) bila kualitas masih dapat diterima — hemat ~50% bitmap daftar; cover Player tetap ARGB_8888.
5. **Perkiraan dampak (HIPOTESIS):** −5 sampai −15 MB saat browsing; −2 sampai −5 MB saat memutar (hanya cover + MiniPlayer yang tampil).

### Prioritas 2 — ExoPlayer: `LoadControl` kustom untuk audio-only (bila Native Heap / buffer biang)

1. `ExoPlayer.Builder(appContext).setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 30_000, 2_500, 5_000).build()).build()` di `PlaybackService.kt:148` — buffer audio 15–30 detik sudah sangat cukup untuk Opus 71 kbps di jaringan normal (hemat ~200–400 KB buffer + mengurangi alokasi extractor).
2. Jangan turunkan `bufferForPlaybackMs` di bawah 2.500 ms — risiko rebuffer di jaringan lemah lebih mahal daripada hemat RAM-nya.
3. **Perkiraan dampak (HIPOTESIS):** −0,5 sampai −2 MB. Kecil — jangan jadikan ini prioritas pertama bila `Graphics` yang membengkak.

### Prioritas 3 — JSON Rust: hilangkan salinan ganda (bila spike transien §5.4 terbukti)

1. Di `get_cached_q_ttl` (`core/src/api.rs:331-351`): simpan **body mentah** (`text`) ke cache, bukan `value.to_string()` hasil serialisasi ulang — menghilangkan satu salinan `String` penuh + biaya serialisasi.
2. Pertimbangkan parse langsung dari `&str` ke tipe akhir (`HomeResponse`/`SearchResponse`) tanpa `serde_json::Value` perantara di jalur cache-hangat — menghilangkan salinan `Value` (~1,5–2×N).
3. Turunkan `MAX_RESPONSE_BODY_BYTES` dari 10 MB ke mis. 2 MB **hanya bila** data sampel membuktikan respons sah tidak pernah mendekati 2 MB (sampel terbesar < 1 MB, `body_limit.rs`) — keputusan ini butuh persetujuan koordinator karena mengubah perilaku tolak respons besar.
4. **Perkiraan dampak (HIPOTESIS):** menghilangkan spike 30–45 MB pada respons 10 MB; pada respons normal 200 KB dampaknya < 1 MB (tidak terlihat di PSS tunak — hanya terlihat di trace waktu).

### Prioritas 4 — Room & data: batasi hasil query (bila `Java Heap` biang dan heap dump menunjuk koleksi data)

1. Tambah `LIMIT` pada query riwayat/antrean/playlist yang mengembalikan list panjang; paginkan `LazyColumn` (Paging 3 hanya bila list benar-benar panjang — jangan overengineering untuk list pendek).
2. Pastikan `HistoryEntity` dibersihkan berkala (mis. simpan 200 entri terakhir) — tabel yang tumbuh tanpa batas memperbesar file DB dan page cache.
3. **Perkiraan dampak (HIPOTESIS):** −1 sampai −5 MB, tergantung ukuran list.

### Prioritas 5 — Native: kurangi `.so` (bila `.so mmap` biang — perlu dicatat: ini terutama menghemat APK, bukan RAM)

1. Strip `.so` + `opt-level = "z"` + `lto` + `panic = "abort"` di `core/Cargo.toml` (PERF-BUDGET.md §5 — saat ini `[profile.release]` tidak ada). Dampak RAM kecil (halaman `.text` yang tersentuh sedikit berkurang), dampak APK besar.
2. Jangan kejar ini untuk RAM sebelum Prioritas 1–3 terbukti tidak cukup.

### Yang TIDAK dilakukan

- **`android:largeHeap="true"` — DILARANG sebagai solusi.** Manifest saat ini tidak memakainya (grep: nihil) dan harus tetap begitu. `largeHeap` hanya menaikkan batas heap aplikasi, bukan menurunkan pemakaian — ia menyembunyikan masalah, memperbesar peluang aplikasi menjadi korban `lowmemorykiller` justru karena sistem menganggapnya rakus, dan di HP 2 GB hampir tidak ada headroom tambahan yang nyata. Bila seseorang mengusulkan ini, tolak dengan alasan di atas.
- **Menonaktifkan cache (FileCache/Coil) sepenuhnya** — menghemat RAM dengan mengorbankan jaringan + baterai + UX (tiap buka Home memanggil jaringan). Cache yang dibatasi (§7 P1, P3) selalu lebih baik daripada cache yang dimatikan.
- **Mengecilkan target tanpa data** — bila setelah Prioritas 1–5 hasil tetap > 100 MB, yang dilakukan adalah **mencatat pengecualian dengan angka nyata** (klausul yang sama seperti PERF-BUDGET.md §4 untuk target 5 MB: keputusan di koordinator/Malik), bukan diam-diam mengubah target di dokumen ini.

---

## 8. Kriteria lolos / gagal dan tindak lanjut

| Hasil S2-A (median PSS TOTAL) | Status | Tindak lanjut |
|---|---|---|
| < 80 MB | **LOLOS dengan headroom sehat** | Catat angka di PERF-BUDGET.md; tidak ada optimasi RAM; lanjut Task 7 |
| 80–100 MB | **LOLOS, waspada** | Catat; jalankan S3/S7 untuk memastikan tidak ada skenario lain yang menembus 100 MB; pertimbangkan Prioritas 1 sebagai hygiene bila murah |
| > 100 MB | **GAGAL** | Diagnosis §6 → optimasi §7 satu per satu → ukur ulang S2-A + S0 tiap perubahan → ulangi sampai < 100 MB atau sampai semua prioritas habis |
| Semua prioritas habis, tetap > 100 MB | **GAGAL + pengecualian** | Laporkan angka nyata per skenario + bukti profiling ke koordinator/Malik; keputusan (terima pengecualian / ubah arsitektur / turunkan cakupan) ada di mereka, bukan di worker ini |

Setelah pengukuran pertama selesai, dokumen ini harus diperbarui dengan: tabel hasil S0–S8 (angka nyata), file log `dumpsys` mentah yang dilampirkan, dan pembaruan PERF-BUDGET.md §6 (bagian "RAM resident < 100 MB saat memutar (SKIP)" diganti angka nyata). Sampai saat itu, status RAM tetap **SKIP — belum terukur**.

---

## 9. Daftar periksa pelaksana pengukuran (checklist)

- [ ] APK ada (release lebih diutamakan; bila debug, catat sebagai caveat)
- [ ] Perangkat RAM 2–3 GB siap, `adb devices` terlihat, versi Android dicatat
- [ ] `adb shell pm clear com.musictoday` sebelum tiap skenario cold-start
- [ ] S0 baseline → S1 idle → S2 gate (A/B/C/D) → S3 → S4 → S5 → S6 → S7 → S8
- [ ] Tiap skenario: tunggu stabil 30 detik, 3 sampel berjeda 30 detik, median
- [ ] Tiap sampel: PSS TOTAL + Private Dirty + Java Heap + Native Heap + Graphics + `.so mmap` + `Objects`
- [ ] Log `dumpsys` mentah disimpan per skenario (nama file berisi tanggal + skenario)
- [ ] Hasil ditulis ke PERF-BUDGET.md §6 + tabel §4 dokumen ini (angka nyata menggantikan HIPOTESIS)
- [ ] Bila gagal: diagnosis §6 → optimasi §7 satu per satu → ukur ulang

---

## 10. Sumber yang dibaca (HEAD 4126baf)

- `docs/PLAN.md` — Task 6 (pengukuran, bukan tebak-tebakan), target < 100 MB, Review Focus thumbnail w60/w120
- `docs/PERF-BUDGET.md` — target, ukuran `.so`, status SKIP cold start & RAM, skenario vs anggaran 5 MB
- `scripts/measure-apk.sh` — mode komponen/APK; eksplisit SKIP untuk RAM (tidak ada pengukuran RAM di skrip ini)
- `core/src/cache.rs` — `DEFAULT_MAX_BYTES` 10 MB, evict tertua, `read_to_string`
- `core/src/api.rs` — TTL home 1 jam / search 300 detik, retry/backoff, deadline 30/20 detik, `to_string()` untuk cache, audio tidak di-cache
- `core/src/body_limit.rs` — batas respons 10 MB, baca streaming, respons sah < 1 MB
- `core/src/bridge.rs` — satu `YtapiClient` per `MusicToday`, fallback Task 8 aktif
- `core/src/local.rs:176` — batas body yang sama untuk jalur Lokal
- `core/Cargo.toml` — reqwest blocking + rustls, tanpa `[profile.release]`
- `app/build.gradle.kts` — Coil 3.0.4, Media3 1.5.0, Room 2.6.1, WorkManager 2.10.0, OkHttp 4.12.0, JNA 5.16.0; `isMinifyEnabled = false`; `jniLibs` dari `core/jniLibs`
- `app/src/main/java/com/musictoday/MusicTodayApp.kt` — satu `sharedCore` (F1/F4), `newWithCache(cacheDir)`
- `app/src/main/java/com/musictoday/player/PlaybackService.kt` — satu mesin ExoPlayer, `ExoPlayer.Builder(appContext).build()` tanpa LoadControl, tidak pernah di-release
- `app/src/main/java/com/musictoday/player/PlayerRepository.kt` — antrean `List<String>` ID, `peekNextId`, sleep timer
- `app/src/main/java/com/musictoday/player/DownloadWorker.kt:181-198,323-330` — buffer 8 KB streaming, progres tiap 1 MB, OkHttp tanpa cache
- `app/src/main/java/com/musictoday/data/MusicRepository.kt:177-181` — `smallThumbnail()` ≤ 120
- `app/src/main/java/com/musictoday/data/local/MusicDatabase.kt` — 7 entitas, singleton, `fallbackToDestructiveMigration`
- `app/src/main/java/com/musictoday/ui/home/HomeScreen.kt:213`, `ui/search/SearchScreen.kt:199`, `ui/player/PlayerScreen.kt:85`, `ui/detail/ArtistScreen.kt:73,202`, `ui/detail/AlbumScreen.kt:64`, `ui/detail/PlaylistScreen.kt:64`, `ui/library/LibraryScreen.kt:207,273` — seluruh pemakaian `AsyncImage` (tanpa `ImageLoader` kustom di mana pun)
- `app/src/main/AndroidManifest.xml` — tanpa `largeHeap`, `foregroundServiceType="mediaPlayback"`
- Ukuran `.so` terukur ulang 2026-12-21: arm64-v8a 5.760.176 B, armeabi-v7a 3.995.888 B (sedikit di atas PERF-BUDGET.md §2.1 — `.so` di-rebuild sejak pengukuran itu)
