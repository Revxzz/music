# Rencana Pengukuran Cold Start + RAM — Prosedur + Instrumen (E4)

- **Agen:** E4 (rencana ukur TTFD + PSS), gelombang perbaikan pasca-APK-v4
- **Tanggal:** 2026-12-22 WIB
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **Base:** `48da0bd` (= GitHub `76d46257`, APK v4 / run #22)
- **Target (Task 6):** TTFD **median < 2.000 ms** (skenario A, HP RAM 2–3 GB);
  PSS TOTAL **< 100 MB saat memutar**

## 0. Status jujur — baca ini dulu

**Tidak ada satu pun angka waktu atau RAM di dokumen ini yang terukur.**
Tidak ada perangkat/emulator di VM ini, Gradle rusak di VM ini, dan APK v4
dilaporkan Malik 2026-12-22 20:37 WIB **masih crash saat dibuka** — logcat
belum ada. Yang diserahkan dokumen + komit ini adalah **prosedur yang bisa
dieksekusi + instrumen di kode**, bukan hasil. Siapa pun yang mengutip
dokumen ini sebagai bukti "TTFD lolos" atau "PSS lolos" adalah salah baca.

**Prasyarat batch ukur #1: aplikasi bisa dibuka sampai Beranda tampil.**
Bila APK v4 tetap crash di perangkat ukur, tidak ada TTFD/PSS yang bisa
diukur — batch #1 berubah menjadi run reproduksi crash: ambil logcat
lengkap + `adb bugreport`, kirim ke tim crash, dan pengukuran ditunda
sampai ada APK yang bisa launch. Jangan mengukur APK lain (mis. v3) lalu
melaporkan angkanya sebagai angka v4.

**Kompilasi Kotlin instrumen di komit ini BELUM terbukti** — hanya bisa
dibuktikan CI (Gradle rusak di VM). Instrumen ini sengaja dibuat minimal
(1 file baru + 6 pemanggilan `Log.d`, tanpa library baru) supaya risiko
kompilasinya kecil, tapi tetap: **jangan klaim kompilasi lolos sebelum
CI hijau**. Rust tidak disentuh komit ini.

## Hubungan dengan dokumen sebelumnya (baca dulu, jangan ulangi)

| Dokumen | Isi | Hubungan dengan dokumen ini |
|---|---|---|
| `docs/analysis/PERF-COLDSTART-PLAN.md` (P4) | Definisi TTID/TTFD, skenario A/B/C, daftar pelambat, optimasi P0–P2 | Acuan definisi + skenario + playbook perbaikan. Dokumen ini tidak menulis ulang analisisnya. |
| `docs/analysis/PERF-RAM-PLAN.md` (P5) | PSS vs RSS, skenario RAM S0–S8, diagnosis per kategori `dumpsys` | Acuan RAM. §4 dokumen ini hanya memberi prosedur baca + gate; detail diagnosis tetap di P5. |
| `docs/STARTUP-MEASURE-PLAN-2026-12-22.md` (D6) | Rencana eksekusi lengkap + angka dex/APK v3 tanpa-perangkat + perintah adb siap-tempel | **Acuan prosedur.** Dokumen ini TIDAK mengulang tabel dex D6 §2 atau perintah batch D6 §5 — ia menambahkan yang belum ada di D6: **(a)** instrumen stempel di kode (§1), **(b)** prosedur baca PSS langkah-demi-langkah termasuk Android Studio Profiler (§4), **(c)** gate lolos/gagal + playbook bila gagal (§5–§6). Bila ada konflik definisi, P4 yang berlaku; bila ada konflik prosedur, dokumen ini yang berlaku untuk batch pasca-v4 karena instrumennya baru. |
| `docs/analysis/COLDSTART-RAM.md` §8 | Peta startup + klaim stempel `Log.d` | Koreksi D6 §3.4 tetap berlaku: stempel itu **tidak ada** di kode sebelum komit ini. Komit ini yang menambahkannya (§1) — bukan COLDSTART-RAM.md. |
| `docs/PERF-BUDGET.md` | Anggaran ukuran + status SKIP cold start/RAM | Hasil batch #1 diringkas ke sini oleh pelaksana (bukan oleh E4). |

---

## 1. Instrumen di kode (baru di komit ini — §1 adalah yang dieksekusi E4)

### 1.1 Apa yang ditambahkan

Satu objek baru `app/src/main/java/com/musictoday/ColdStartTrace.kt`
(+ 6 pemanggilan di 3 file yang sudah ada). Tanpa library baru, tanpa
dependensi baru, tanpa perubahan perilaku: hanya `Log.d` — 6 baris per
cold start, tanpa alokasi di luar string log, tanpa I/O.

| Stempel (`mark=`) | Lokasi | Makna |
|---|---|---|
| `app_onCreate_start` | `MusicTodayApp.onCreate`, baris pertama | Awal `Application.onCreate` |
| `core_built ok=<true/false>` | `MusicTodayApp.onCreate`, setelah `sharedCore` terisi | Akhir `createSharedCore()` (JNA load `.so` + reqwest + FileCache) |
| `app_onCreate_end` | `MusicTodayApp.onCreate`, baris terakhir | Akhir `Application.onCreate` |
| `activity_onCreate_start` | `MainActivity.onCreate`, baris pertama | Awal `Activity.onCreate` |
| `first_frame` | `MainActivity`, `LaunchedEffect` setelah `withFrameNanos` (satu frame diproduksi — efek yang sama dengan `startService`) | Frame pertama tergambar |
| `fully_drawn` | `HomeScreen`, tepat setelah `reportFullyDrawn()` | Konten Beranda pertama tergambar (TTFD sisi aplikasi) |

Format tiap baris (tag logcat `ColdStart`):

```
D/ColdStart: mark=fully_drawn t=123456789ms sinceProcessStart=1843ms
```

- `t` = `SystemClock.elapsedRealtime()` (monotonik — benar untuk durasi).
- `sinceProcessStart` = selisih terhadap
  `Process.getStartElapsedRealtime()` (API 24 = `minSdk` 24), jadi TTFD
  dari proses dibuat bisa dibaca **tanpa** `am start -W`.
  `sinceProcessStart=-1` berarti jangkar proses tidak terbaca — pakai
  selisih antar-stempel saja.
- Seluruh badan `mark()` dibungkus try/catch: bila jam/log tidak
  tersedia, stempel diam-diam tidak dicatat. Pengukuran tidak boleh
  memecahkan aplikasi. Di bawah Robolectric, `Log.d`/`SystemClock`
  dibayangi framework, jadi tes `MusicTodayApp` yang ada
  (`SharedCoreWiringTest`, `CoreUnavailableTest`) tetap jalan —
  verifikasi final tetap CI (§7).

### 1.2 Dekomposisi TTFD dari stempel (yang dihitung pelaksana)

```
TTFD (sisi aplikasi)  = sinceProcessStart(fully_drawn)
Waktu core            = t(core_built) − t(app_onCreate_start)
Waktu Application     = t(app_onCreate_end) − t(app_onCreate_start)
Waktu Activity→frame  = t(first_frame) − t(activity_onCreate_start)   (≈ getEngine/ExoPlayer build)
Waktu frame→konten    = t(fully_drawn) − t(first_frame)               (≈ load Home: cache/jaringan + render)
```

Periksa silang: `sinceProcessStart(fully_drawn)` harus cocok dengan
`Fully drawn ... in ...ms` sistem di logcat yang sama (selisih wajar
< ~100 ms, satu-dua frame). Bila keduanya jauh berbeda, selidiki dulu
(mis. stempel dicatat sebelum frame benar-benar digambar, atau
`reportFullyDrawn` tidak terpanggil) sebelum memutuskan gate.

### 1.3 Yang TIDAK diinstrumen — dan kenapa

- **Tap → lagu pertama berbunyi:** tetap diukur tanpa ubah kode (rekam
  layar + `adb shell input tap`, resep D6 §4.4). Satu baris log
  sementara di `PlayerRepository` hanya bila metode rekaman memberi
  angka > 2 detik yang butuh pemisahan — bukan sekarang.
- **PSS:** tidak ada instrumen kode — PSS dibaca dari sistem (§4).
  Jangan menambah `Debug.getPss()`/polling memori di aplikasi untuk
  pengukuran ini: `dumpsys` adalah sumber resmi dan polling mengubah
  angka yang diukur.
- **Perfetto/Macrobenchmark:** tetap alat cadangan/resmi berikutnya
  (D6 §5.5–§5.6). Stempel §1.1 membuat batch #1 bisa jalan **tanpa**
  menunggu modul `:benchmark` atau Gradle lolos — logcat saja cukup.

---

## 2. Definisi + gate (mengikuti P4 §1.2, D6 §4.2)

| Metrik | Definisi operasional | Sumber | Gate |
|---|---|---|---|
| **TTID** | `am start -W` → `TotalTime`; dikonfirmasi logcat `Displayed com.musictoday/.MainActivity: +Xms` | `am start -W`, logcat | < 1.000 ms (anggaran internal P4) |
| **TTFD** | Beranda keluar dari Loading (konten pertama tampil, thumbnail TIDAK ditunggu) | `Fully drawn ... in ...ms` sistem, disilang `mark=fully_drawn sinceProcessStart` (§1.2) | **Median < 2.000 ms DAN p90 < 2.500 ms, skenario A** |
| **PSS TOTAL** | RAM resident saat memutar (S2-A, §4) | `dumpsys meminfo com.musictoday` → baris `TOTAL` | **Median < 100 MB** (= 102.400 KB di `dumpsys`) |
| **PSS S0** | RAM resident setelah Beranda tampil + 30 detik stabil | `dumpsys meminfo` (§4) | Dicatat, **tidak** digagalkan |
| **Tap → lagu pertama berbunyi** | Ketuk lagu pertama di Beranda → audio terdengar | Rekaman layar + audio (D6 §4.4) | Dilaporkan; gate usul D6 < 3.000 ms — **belum diputuskan** koordinator; bila ditolak, tetap laporkan angkanya tanpa gate |

**Keputusan lolos/gagal batch (semua harus terpenuhi):**

- **LOLOS** bila median TTFD skenario A < 2.000 ms **DAN** p90 A < 2.500 ms
  **DAN** median PSS S2-A < 100 MB — pada APK **release** (atau debug
  dengan catatan eksplisit, lihat §3.3).
- **GAGAL** bila salah satu tidak terpenuhi. Satu angka gagal = batch
  gagal; jangan meloloskan dengan "TTFD lolos, RAM hampir lolos".
- Skenario B (instal baru/cache dingin) dan C (offline) dilaporkan
  terpisah, **tidak** digagalkan dengan ambang yang sama (P4 §1.2).

---

## 3. Perangkat + APK yang diukur

### 3.1 Perangkat (wajib)

- HP Android fisik **RAM 2–3 GB**, API 24+ (ideal API 30–34), ABI
  **arm64-v8a** (ukur APK arm64; bila sempat, ukur juga armeabi-v7a di
  HP 32-bit dan laporkan terpisah — jangan dirata-rata).
- Verifikasi: `adb shell cat /proc/meminfo | grep MemTotal`,
  `adb shell getprop ro.product.model ro.build.version.sdk`.
- Baterai > 50%, battery saver mati, suhu normal, orientasi portrait
  terkunci, Wi-Fi/4G dicatat (SSID/pita atau operator + sinyal).
- **Cadangan:** emulator arm64-v8a RAM 2048 MB, 2 vCPU, API 33/34 —
  hanya regresi relatif, **bukan** bukti lolos < 2 detik. Emulator
  x86_64 **dilarang** (APK hanya membawa `.so` arm64/armv7).

### 3.2 APK yang diukur (identitas wajib dicatat)

Batch #1 memakai **artifact CI run #22 (komit `76d46257`)** — APK v4
yang sama dengan yang dilaporkan crash. Identitas yang dicatat di
lembar hasil (§7): file APK, SHA-256, debug/release, R8 ya/tidak,
`.so` strip ya/tidak, komit sumber. **Jangan ukur APK tanpa identitas.**
Angka dex D6 §2 adalah angka **APK v3** — kedaluwarsa terhadap HEAD;
jangan bandingkan angka waktu v4 dengan angka ukuran v3.

### 3.3 Caveat debug vs release

Bila artifact yang tersedia ternyata **debug** (seperti v3/v4),
catat itu di lembar hasil: dex tanpa R8 penuh + `.so` debug membuat
angka debug lebih lambat dari release. Gate resmi memakai **release**;
angka debug hanya boleh dilaporkan sebagai "debug, bukan angka gate"
dan tidak boleh dipakai untuk menyatakan lolos/gagal final. Bila hanya
debug yang ada, batch tetap jalan sebagai baseline — tapi verdictnya
"baseline debug", bukan "lolos/gagal".

---

## 4. Prosedur ukur (langkah-demi-langkah, siap eksekusi)

Package: `com.musictoday`, activity: `.MainActivity`.
Perintah lengkap batch (persiapan sesi, loop 10×, skenario B/C):
**D6 §5.1–§5.3** — dipakai apa adanya, tidak diulang di sini. Bagian
ini hanya menambahkan cara **membaca** kedua metrik dari hasil batch
itu, yang belum ditulis eksplisit di D6.

### 4.1 Satu ulangan TTFD — cara baca dari logcat

Setelah tiap `am start -W` (D6 §5.2), jalankan:

```bash
# TTFD sistem + stempel aplikasi (satu perintah, dua sumber — §1.2)
adb logcat -d | grep -E "Displayed com.musictoday|Fully drawn|ColdStart" | tail -10
```

Contoh hasil yang diharapkan (angka ilustrasi — BUKAN hasil ukur):

```
I/ActivityTaskManager: Displayed com.musictoday/.MainActivity: +812ms
D/ColdStart: mark=app_onCreate_start t=123450000ms sinceProcessStart=210ms
D/ColdStart: mark=core_built ok=true t=123450310ms sinceProcessStart=520ms
D/ColdStart: mark=app_onCreate_end t=123450315ms sinceProcessStart=525ms
D/ColdStart: mark=activity_onCreate_start t=123450400ms sinceProcessStart=610ms
D/ColdStart: mark=first_frame t=123450780ms sinceProcessStart=990ms
D/ColdStart: mark=fully_drawn t=123451640ms sinceProcessStart=1850ms
I/ActivityTaskManager: Fully drawn com.musictoday/.MainActivity: +1843ms
```

Cara baca per ulangan:

1. **TTFD** = `Fully drawn ... +Xms` (sistem). Cocokkan dengan
   `sinceProcessStart` pada `mark=fully_drawn` — selisih harus < ~100 ms.
2. **TTID** = `Displayed ... +Xms` dan/atau `TotalTime` dari `am start -W`.
3. **Dekomposisi** (§1.2): core = 520−210 = **310 ms**;
   Activity→frame = 990−610 = **380 ms**; frame→konten = 1850−990 =
   **860 ms**. Tulis ketiganya di lembar hasil tiap ulangan — tanpa
   ketiganya, TTFD gagal tidak bisa didiagnosis (§6).
4. **Bila `Fully drawn` tidak muncul** (Home tidak pernah keluar dari
   Loading — jaringan menggantung): TTFD ulangan itu = **gagal ukur,
   bukan 0 dan bukan angka besar**. Catat alasannya (mis. timeout
   jaringan), jangan isi angka karangan. Bila `mark=fully_drawn` ada
   tapi `Fully drawn` sistem tidak ada (atau sebaliknya), catat
   keduanya — itu temuan instrumen.
5. **Bila tidak ada satu pun baris `ColdStart`** di logcat: instrumen
   tidak ada di APK yang diukur (APK lebih tua dari komit ini, atau
   log terpotong). Hentikan batch, verifikasi identitas APK (§3.2),
   jangan lanjut mengukur tanpa stempel — dekomposisi §6 butuh itu.

### 4.2 Skenario + ulangan (P4 §1.3, D6 §4.3 — dipertahankan)

| Skenario | Persiapan tiap ulangan | Ulangan | Yang diukur |
|---|---|---|---|
| **A — cache hangat (UTAMA, digagalkan)** | Buka sekali sampai Beranda tampil, tunggu 5 dtk, `am force-stop` saja (**JANGAN** `pm clear` — itu menghapus FileCache Rust) | **10** | Startup lokal + baca cache disk |
| **B — instal baru / cache dingin** | `pm clear` sebelum tiap ulangan | 5 | Startup lokal + 3 request jaringan pertama |
| **C — offline** | Mode pesawat ON, cache hangat | 5 | Apakah Beranda tetap tampil dari cache; berapa lama sampai Error bila cache kosong |

**Statistik:** buang ulangan pertama tiap skenario dari median
(pemanasan JIT/ART + page cache OS + DNS) — tapi **laporkan juga angka
ulangan pertama secara terpisah** (itulah yang dialami pengguna nyata).
Laporkan per skenario: **min, median, p90, maks** (bukan rata-rata).
Jeda antar ulangan ≥ 5 detik setelah force-stop; bila perangkat hangat,
jeda 2 menit. Ulangi seluruh batch bila kondisi berubah di tengah jalan
(ganti Wi-Fi, update OS, perangkat panas).

### 4.3 PSS — cara baca `dumpsys meminfo` (tiga sampel, median)

Lakukan di **setiap batch**, menyertai TTFD (bukan batch terpisah):

**S0 — baseline idle (setelah Beranda tampil):**

```bash
# Tunggu 30 detik setelah Beranda tampil (stabil), lalu 3 sampel berjeda 30 detik:
adb shell dumpsys meminfo com.musictoday > meminfo-S0-<tanggal>-<n>.txt
```

**S2-A — gate RAM (saat memutar):** dari cold start → Home → cari lagu
→ putar sampai benar-benar berbunyi → tunggu 30 detik → 3 sampel
berjeda 30 detik, perintah sama, simpan sebagai `meminfo-S2A-*.txt`.

Cara baca satu file `meminfo` (contoh potongan — angka ilustrasi):

```
** MEMINFO in pid 12345 [com.musictoday] **
                   Pss      Pss   Shared  Private   Private
                   Total    Clean    Dirty    Dirty    Clean    SwapPss
  Java Heap:     18234     5120        0    13114        0        0
  Native Heap:   12480        0        0    12480        0        0
  ...
  Graphics:      21504        0        0    21504        0        0
  .so mmap:       8192     2048        0     6144        0        0
  ...
  TOTAL:         89340    15230     1234    72876        0        0
```

1. **Angka gate = baris `TOTAL`, kolom `Pss Total` (KB).**
   100 MB = **102.400 KB**. Contoh di atas: 89.340 KB ≈ 87,2 MiB → **lolos**
   (bila itu median 3 sampel S2-A).
2. Ambil **median dari 3 sampel** per titik (S0, S2-A) — jangan pakai
   satu sampel, jangan pakai rata-rata.
3. Catat juga pemecahan kategori tiap titik (median per kategori):
   `Java Heap`, `Native Heap`, `Graphics`, `.so mmap`, `TOTAL` —
   pemecahan inilah yang dipakai diagnosis bila gate gagal (§6.2).
4. **Yang BUKAN PSS:** kolom `RSS` (tidak ada di `dumpsys meminfo`
   standar — bila alat lain menampilkan RSS, jangan pakai sebagai gate),
   angka "Memory" di Settings → Apps (dibulatkan, tidak membedakan
   PSS/RSS), dan `Private Dirty` saja (bukan total resident).
5. Simpan file `meminfo` mentah tiap titik sebagai lampiran batch —
   angka tanpa file mentah tidak bisa diaudit ulang.

### 4.4 PSS — cara baca Android Studio Profiler (alternatif/konfirmasi)

Bila `dumpsys` memberi angka yang meragukan (mis. berfluktuasi > 20%
antar sampel), konfirmasi dengan Profiler — bukan pengganti `dumpsys`
sebagai sumber gate:

1. Android Studio → **View → Tool Windows → Profiler** → pilih
   perangkat + proses `com.musictoday` (aplikasi harus `debuggable`;
   APK debug bisa, APK release perlu `profileable` — bila release
   tidak bisa di-profile, pakai `dumpsys` saja, jangan memaksa).
2. Jalankan skenario yang sama (cold start → Beranda → putar 30 detik).
3. Baca grafik **Memory → Java / Native / Graphics / Stack / Code**:
   angka yang dibandingkan dengan gate adalah **Total** (PSS) pada
   timeline saat memutar stabil — bukan puncak sesaat saat decode
   gambar pertama, bukan nilai Java saja.
4. Bila Profiler dan `dumpsys` berbeda > 10% pada titik yang sama,
   catat keduanya dan pakai `dumpsys` sebagai angka gate (sumber
   resmi batch ini); selisihnya adalah temuan metodologi, bukan
   alasan memilih angka yang lebih kecil.

### 4.5 Tap → lagu pertama berbunyi (pelengkap wajib tiap batch)

Resep D6 §4.4 dipakai apa adanya (rekam layar + `adb shell input tap`,
median 5 ulangan + maks). Laporkan berdampingan dengan TTFD — cold
start yang cepat tidak boleh dibayar dengan tap pertama yang lambat.
Bila median > 3.000 ms, itu temuan tersendiri (kemungkinan
`getEngine`/`MediaController` yang ditunda) — laporkan bersama angka
TTFD, jangan sembunyikan di balik "cold start lolos".

---

## 5. Gate — tabel keputusan

| # | Syarat | Ambang | Hasil bila tidak terpenuhi |
|---|---|---|---|
| G1 | Median TTFD skenario A | < 2.000 ms | **GAGAL** → §6.1 |
| G2 | p90 TTFD skenario A | < 2.500 ms | **GAGAL** → §6.1 |
| G3 | Median PSS TOTAL S2-A (saat memutar) | < 100 MB (102.400 KB) | **GAGAL** → §6.2 |
| G4 | TTID (`TotalTime` / `Displayed`) | < 1.000 ms | Peringatan — bukan gate rilis, tapi wajib diselidiki bila G1/G2 gagal (TTID adalah bagian dari TTFD) |
| G5 | Tap → lagu pertama (usul, belum diputuskan) | < 3.000 ms | Temuan — laporkan; gate hanya bila koordinator memutuskan |

**Verdict batch:** LOLOS hanya bila G1 **dan** G2 **dan** G3 terpenuhi
pada APK yang sama, perangkat yang sama, batch yang sama. Satu syarat
gagal = batch GAGAL. Tulis verdict + keempat angka (median/p90 TTFD,
median PSS S2-A, TTID) di lembar hasil (§7) dan ringkas ke
`docs/PERF-BUDGET.md`.

---

## 6. Bila gagal — playbook (urut; ukur ulang tiap langkah)

Aturan umum: **satu perubahan per ukur ulang, revert yang tidak
terbukti.** Jangan menerapkan tiga optimasi sekaligus lalu mengklaim
"optimasi berhasil" — tidak ada yang tahu mana yang bekerja. Setiap
langkah di bawah diukur ulang dengan prosedur §4 yang sama (skenario A
10× + S2-A), dan hasilnya dicatat sebelum langkah berikutnya.

### 6.1 TTFD gagal (G1/G2) — diagnosis dulu dari stempel, baru perbaiki

**Langkah 0 — verifikasi pengukuran (sebelum menyentuh kode):**

- Ulangi batch A sekali penuh. Bila median kedua < 2.000 ms, batch
  pertama adalah outlier kondisi (perangkat panas, jaringan, update
  latar) — catat itu, jangan optimasi buta.
- Bandingkan skenario B vs A: bila A gagal tapi B jauh lebih lambat
  lagi, komponen jaringan mendominasi (frame→konten besar) — lihat
  langkah 3. Bila A dan B hampir sama, komponen lokal mendominasi
  (core/engine) — lihat langkah 1–2.
- Periksa `sinceProcessStart(app_onCreate_start)`: bila > ~500 ms,
  waktu habis **sebelum** kode aplikasi (load dex/`.so` + ART) — itu
  ranah ukuran dex/`.so`/Baseline Profile (langkah 4), bukan kode
  `onCreate`.

**Langkah 1 — komponen core dominan** (`core_built − app_onCreate_start`
besar, patokan awal D6 §4.5: ≥ 100 ms di HP 2 GB layak diselidiki):

- Kandidat: async-init core — `musicRepository`/`audioSource` diisi
  dari thread latar dengan kontrak "core belum siap" di NavGraph/
  ViewModel. **Ini pekerjaan desain, bukan tambalan:** `lateinit`
  yang dibaca sinkron di komposisi pertama akan crash bila core
  belum siap, dan `PlaybackService.getEngine` punya fallback yang
  membuat instance `MusicToday` kedua (melanggar invarian satu-core
  F1/F4) — lihat komentar `MusicTodayApp.onCreate`. Jangan kerjakan
  tanpa desain + persetujuan koordinator.
- Alternatif yang lebih murah dulu: kurangi yang dimuat core saat
  start (FileCache `mkdir`/validasi ditunda, pool reqwest malas) —
  ukur tiap item, revert bila < 50 ms.

**Langkah 2 — komponen Activity→frame dominan** (`first_frame −
activity_onCreate_start` besar):

- Kandidat: tunda `getEngine()` (ExoPlayer build) dari komposisi
  pertama ke setelah frame pertama — sama polanya dengan
  `startService`/`MediaController` yang sudah ditunda. Risiko:
  `PlayerViewModel` butuh repository; butuh kontrak "engine belum
  siap" + fallback yang sama seperti `MediaController`. Ukur dulu
  berapa besar komponen ini — bila < 100 ms, jangan kerjakan.
- Periksa juga komposisi pertama Home yang berat (bukan `getEngine`):
  Perfetto (D6 §5.6) bila stempel tidak cukup memisahkan.

**Langkah 3 — komponen frame→konten dominan** (`fully_drawn −
first_frame` besar):

- Ini hampir selalu jaringan/cache Home (3 request paralel
  `home()`+`explore()`+`charts()`, TTFD = request paling lambat).
  Periksa: skenario A (cache hangat) seharusnya kecil — bila A besar
  di komponen ini, FileCache tidak terpakai / TTL habis / cache
  dihapus `pm clear` yang tidak sengaja. Bila hanya B besar, itu
  wajar (jaringan pertama) dan B memang tidak digagalkan.
- Kandidat: tampilkan konten cache dulu lalu refresh (stale-while-
  revalidate) — perubahan perilaku produk, butuh keputusan Malik;
  jangan kerjakan diam-diam. Atau: turunkan TTFD definisi ke "konten
  cache tampil" — itu mengubah definisi gate, juga butuh keputusan.
- Bila Home menggantung (tidak pernah keluar dari Loading): itu bug
  timeout/retry, bukan optimasi — laporkan sebagai bug, bukan angka.

**Langkah 4 — komponen pra-aplikasi dominan** (load dex/`.so`):

- Baseline Profile (`baseline-prof.txt`, modul `:baselineprofile`) —
  efeknya hanya terlihat di skenario B (instal baru); ukur A/B
  terpisah. Belum ada di repo (D6 §8).
- R8 sudah aktif di debug (APK v3/v4); efek R8 terhadap **waktu**
  (bukan ukuran) belum terukur — klaim "R8 mempercepat" tanpa A/B
  di perangkat adalah tebakan.
- Jangan kejar pengecualian sebelum langkah 1–4 diukur: bila P0–P2
  (P4 §6) habis dan median A tetap > 2.000 ms, catat pengecualian
  dengan angka nyata (P4 §6 P2-5) — **keputusan koordinator/Malik,
  bukan agen ukur.**

### 6.2 PSS gagal (G3) — diagnosis dari pemecahan kategori, baru perbaiki

**Langkah 0 — verifikasi pengukuran:** ulangi S2-A (3 sampel baru,
tunggu stabil 30 detik). Bila median kedua < 100 MB, batch pertama
adalah outlier (mis. Coil cache masih penuh dari sesi sebelumnya, atau
lagu sebelumnya belum dilepas) — catat, jangan optimasi buta. Periksa
juga S2-D P5 (ganti lagu 3×): bila PSS naik > 15 MB dari S2-A, ada
retensi antar-lagu — laporkan meski gate lolos.

**Langkah 1 — baca pemecahan kategori (`dumpsys`, §4.3 butir 3):**

| Kategori dominan | Dugaan pertama (hipotesis — buktikan dari angka, jangan asumsi) | Kandidat perbaikan |
|---|---|---|
| `Java Heap` besar | Cache gambar Coil / daftar Home menahan bitmap; koleksi ViewModel menahan respons | Turunkan `ImageLoader` memory cache / `BitmapPool`; pastikan `AsyncImage` downsample ke ukuran tampil (sudah — D6 §3.3); lepas respons Home lama |
| `Native Heap` besar | Buffer ExoPlayer / Rust (reqwest pool, FileCache) | Turunkan buffer ExoPlayer; periksa alokasi native Rust per sesi putar |
| `Graphics` besar | Bitmap tampil lebih besar dari layar / overdraw | Periksa ukuran bitmap vs ukuran tampil; kurangi layer Compose yang menahan gambar |
| `.so mmap` besar | Halaman `.so` Rust yang tersentuh | Normal sebagian (`.text` arm64 ~2,4 MB) — hanya masalah bila jauh di atas itu; jangan kejar strip lebih jauh sebelum kategori lain diperiksa |

**Langkah 2 — satu perbaikan, ukur ulang S2-A.** Tiap kandidat di
atas diukur dampaknya sendiri; revert bila < 5 MB. Jangan gabungkan
tiga perubahan lalu mengklaim "hemat 20 MB".

**Langkah 3 — bila semua kandidat habis dan PSS tetap ≥ 100 MB:**
catat pemecahan kategori + angka tiap kandidat yang dicoba (termasuk
yang gagal) sebagai pengecualian — keputusan koordinator/Malik apakah
gate 100 MB direvisi atau pekerjaan lanjutan dijadwalkan. Jangan
mengubah gate sendiri.

### 6.3 Yang TIDAK dilakukan bila gagal

- Mengubah definisi (mis. mengukur TTFD sampai thumbnail selesai lalu
  mengklaim "lebih akurat", atau memakai RSS agar angka kecil).
- Mengukur di perangkat lain yang lebih kencang lalu melaporkan angka
  itu sebagai angka HP 2–3 GB.
- Mengurangi ulangan (mis. 3× lalu ambil yang tercepat) agar median
  turun.
- Mengklaim "lolos" dari satu ulangan tercepat atau dari rata-rata.

---

## 7. Lembar hasil (template — isi per batch, simpan di `docs/analysis/`)

| Ulangan | Skenario | TotalTime (ms) | TTID logcat (ms) | TTFD / Fully drawn (ms) | Stempel core (ms) | Stempel act→frame (ms) | Stempel frame→konten (ms) | PSS S0 (MiB) | Keterangan |
|---|---|---|---|---|---|---|---|---|---|
| 1 | A | | | | | | | | dibuang dari median / dilaporkan terpisah |
| 2–10 | A | | | | | | | | |
| 1–5 | B | | | | | | | | |
| 1–5 | C | | | | | | | | |

**Blok konteks (wajib di setiap batch):** perangkat (model/API/RAM/SoC),
APK (file, SHA-256, debug/release, R8 ya/tidak, `.so` strip ya/tidak,
komit sumber), jaringan (Wi-Fi SSID/pita atau 4G + operator/sinyal),
baterai + battery saver, suhu, tap → lagu pertama (median 5 ulangan +
maks), file log `dumpsys` mentah (lampirkan), dan verdict vs gate §5.
Simpan lembar hasil sebagai file baru di `docs/analysis/` (jangan
menimpa dokumen ini) dan ringkas verdictnya ke `docs/PERF-BUDGET.md`.

**Statistik yang dilaporkan per skenario:** min, median, p90, maks
untuk TotalTime, TTID, TTFD; median PSS S0 dan S2-A; median tiap
komponen stempel (§1.2). Jangan laporkan rata-rata saja — rata-rata
menyembunyikan outlier lambat di HP kentang.

---

## 8. Urutan kerja (checklist eksekusi)

1. [ ] **Sekarang (tanpa APK baru / tanpa perangkat):** dokumen + instrumen
   ini selesai. Tidak ada angka waktu/RAM yang terukur — keduanya
   dinyatakan BELUM TERUKUR di §0.
2. [ ] **CI hijau untuk komit instrumen ini** (Kotlin hanya terbukti
   lewat CI). Bila CI merah pada file instrumen, perbaiki dulu —
   batch ukur tidak boleh memakai APK tanpa stempel (§4.1 butir 5).
3. [ ] **APK yang bisa launch tersedia** (perbaikan crash v4 selesai +
   diverifikasi Malik/perangkat). Bila v4 tetap crash, batch #1
   adalah run reproduksi crash (§0), bukan batch ukur.
4. [ ] **Siapkan perangkat** (§3.1) + lembar hasil (§7).
5. [ ] **Batch ukur #1 (baseline):** skenario A (10×), B (5×), C (5×)
   + S0/S2-A RAM + tap → lagu pertama (5×). Tulis hasilnya ke
   `docs/analysis/` + ringkas ke `docs/PERF-BUDGET.md`.
6. [ ] **Keputusan:** LOLOS (§5) → Task 6 Step 2/4 selesai, lanjut
   Task 7. GAGAL → §6 satu langkah per ukur ulang.
7. [ ] **(Setelah Gradle lolos)** Buat modul `:benchmark` (D6 §5.5);
   jadikan angka Macrobenchmark sumber resmi berikutnya; bandingkan
   dengan batch #1 — bila keduanya jauh berbeda, selidiki dulu
   sebelum memutuskan gate mana yang dipakai.
8. [ ] **Gate rilis:** G1+G2+G3 (§5) di HP 2 GB (atau pengecualian
   tercatat P4 §6 P2-5) → Task 6 Step 4 selesai.

---

## 9. Terbuka / yang masih butuh perangkat, CI, atau keputusan

- **Semua angka waktu dan RAM BELUM TERUKUR** — TTID, TTFD, PSS,
  tap → lagu pertama. Dokumen ini adalah prosedur + instrumen; bukan
  bukti lolos.
- **APK v4 dilaporkan crash saat dibuka (Malik, 20:37 WIB)** — batch #1
  terblokir sampai ada APK yang bisa launch; logcat/bug report masih
  ditunggu dari Malik.
- **Kompilasi Kotlin instrumen ini hanya bisa dibuktikan CI** — Gradle
  rusak di VM ini; Rust tidak disentuh komit ini.
- **Gate tap → lagu pertama 3.000 ms adalah usul D6**, belum diputuskan
  koordinator/Malik. Bila ditolak, metriknya tetap dilaporkan tanpa gate.
- **Baseline Profile belum ada** (tidak ada `baseline-prof.txt` /
  `profileinstaller` di repo) — efeknya hanya terukur di skenario B;
  jangan klaim angka sebelum modulnya dibuat (D6 §5.5).
- **Angka dex D6 §2 adalah angka APK v3** — kedaluwarsa terhadap HEAD;
  ulangi pada artifact run #22 begitu tersedia (D6 §7 langkah 2).
- Bila APK pertama yang tersedia untuk batch #1 ternyata **debug**
  (bukan release), verdictnya "baseline debug", bukan "lolos/gagal"
  (§3.3).
