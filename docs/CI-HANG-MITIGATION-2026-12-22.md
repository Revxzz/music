# Mitigasi Hang Tes di CI — Usulan (bukan perubahan yang diterapkan)

- Tanggal: 2026-12-22, ~12:41 WIB
- Penulis: worker E4 (gelombang 50 agent, paket akar hang runTest)
- Status: **USULAN SAJA.** Dokumen ini tidak mengubah satu baris pun kode,
  build, atau workflow. Perubahan workflow (`.github/workflows/*`) hanya
  boleh diterapkan lewat browser Malik; perubahan `app/build.gradle.kts`
  yang diusulkan di sini harus masuk sebagai komit terpisah dan dibuktikan
  CI seperti biasa.
- CI run #15 sedang jalan saat dokumen ini ditulis — **jangan sentuh CI**
  sampai run itu selesai atau diputuskan gagal oleh pemantau.

## 0. Situasi (fakta, bukan dugaan)

| Fakta | Sumber |
|---|---|
| Run 50938905488 macet 34+ menit di step Unit tests, log berhenti setelah baris 134 | laporan pemantau + `docs/TEST-TRIAGE-2026-12-22.md` §3.3 |
| Run #15 (head 7e06948f): step 6 ~8 menit, log macet di baris 101 — pola berulang | sinyal 12:37 WIB, triase §3.3 |
| Step Unit tests TANPA `timeout-minutes`, TANPA upload laporan tes, TANPA thread dump | `.github/workflows/android.yml` (dibaca 12:41 WIB) |
| Step Unit tests memakai `continue-on-error: true` — kegagalan disamarkan jadi "success" | `android.yml`, step "Unit tests" |
| Suite: 27 file tes, 406 `@Test`, 171 pemakaian `runTest`, 13 file Robolectric, **0 timeout tes di mana pun** | hitung repo 12:41 WIB |
| `app/build.gradle.kts` tidak punya blok `tasks.withType<Test>`: tanpa `testLogging`, tanpa `maxParallelForks`, tanpa `forkEvery`, tanpa `timeout` | dibaca 12:41 WIB |
| Satu sumber hang SUDAH diperbaiki: `PlayerViewModelTest` tearDown membatalkan `viewModelScope` (komit 65b5f11) | triase §3.3, MEMORY.md |
| Sumber hang kedua (bila hang run #15 terkonfirmasi) BELUM diketahui — kandidat terkuat satu `runTest` yang tidak pernah selesai, konsisten dengan pola lama: DAO Room di thread nyata di dalam `runTest` (scheduler `runTest` tidak mengendalikan thread nyata, jadi `advanceUntilIdle` tidak pernah kembali) | triase §3.3 — **hipotesis, belum terbukti** |

Prinsip yang dipegang semua mitigasi di bawah:

1. **Tidak melemahkan tes demi hijau.** Tidak ada tes yang dihapus,
   di-`@Ignore`, atau dilonggarkan. Timeout yang memotong tes yang macet
   adalah batas waktu, bukan pengampunan — tes yang kena timeout tetap
   GAGAL dan tetap terlihat.
2. **Biaya hang harus dibatasi, buktinya harus tersimpan.** Hari ini satu
   hang membakar 30+ menit runner tanpa meninggalkan jejak apa pun selain
   "log berhenti". Target: hang apa pun (a) mati sendiri ≤15 menit,
   (b) meninggalkan XML laporan tes + thread dump + baris log terakhir
   yang menunjukkan tes mana yang sedang jalan.
3. **Akar masalah tetap milik paket tes (A5/A6/A7).** Mitigasi di sini
   tidak memperbaiki `runTest` yang macet — itu pekerjaan pemilik tes.
   Mitigasi membuat hang itu murah, cepat ketahuan, dan bisa dilacak ke
   satu nama tes.

## 1. Urutan prioritas (ringkas)

| # | Mitigasi | Efek utama | Biaya | Prioritas |
|---|---|---|---|---|
| M1 | `timeout-minutes` di step + job workflow | Hang mati ≤15 mnt, bukan 34+ | Nol (1 baris YAML) | **P0 — lakukan pertama** |
| M2 | Upload laporan XML/HTML tes sebagai artifact (`if: always()`) | Bukti tes mana lolos/gagal/mac­et, tanpa baca log mentah | Nol | **P0** |
| M3 | `testLogging` + `timeout` pada task `Test` di `app/build.gradle.kts` | Nama tes yang sedang jalan terlihat di log; Gradle memotong task tes yang lewat batas | Kecil (1 blok Gradle) | **P0** |
| M4 | Watchdog heartbeat + `jstack` saat log diam | Thread dump di detik hang — satu-satunya bukti yang hari ini TIDAK ADA | Sedang (1 skrip ~40 baris) | **P1** |
| M5 | Verifikasi hasil tes terpisah dari `continue-on-error` | Kegagalan tes berhenti disamarkan jadi "success" | Kecil (1 step) | **P1** |
| M6 | Sharding suite per paket (3 shard berurutan) | Hang terlokalisasi ke satu shard; shard lain tetap memberi sinyal | Sedang (ubah 1 step jadi 3) | **P2** |
| M7 | `forkEvery` / `maxParallelForks` | Isolasi kebocoran state antar-tes (Room singleton, JNA statis) | Sedang; risiko OOM, lihat §7 | **P2, setelah M6** |
| M8 | Timeout per-tes (`runTest(timeout = …)` / `@Test(timeout = …)`) | Tes macet mati sendiri tanpa menunggu timeout task | Besar (171 call site) | **P3 — jangan dulu** |

Detail tiap mitigasi di bawah: implementasi persis (file + isi),
risiko, dan prioritas. Bagian yang menyentuh workflow ditandai
**[VIA BROWSER]** — tidak boleh masuk komit mana pun.

---

## 2. M1 — Timeout di workflow (P0) **[VIA BROWSER]**

### Masalah yang diselesaikan
Hari ini tidak ada batas waktu di mana pun: satu hang membakar runner
sampai GitHub mematikannya sendiri (batas default job 6 jam). Dua hang
berturut-turut sudah menghabiskan >1 jam runner dan 0 bukti.

### Implementasi persis
File: `.github/workflows/android.yml` — ubah job `build` dan step
"Unit tests":

```yaml
jobs:
  build:
    runs-on: ubuntu-latest
    timeout-minutes: 30          # <-- BARU: backstop seluruh job
    steps:
      # ... langkah checkout / JDK / SDK tidak berubah ...

      - name: Unit tests (tidak menggagalkan build APK)
        run: ./gradlew :app:testDebugUnitTest --stacktrace
        timeout-minutes: 15      # <-- BARU: hang tes mati di 15 menit
        continue-on-error: true
```

### Memilih angka 15 menit
- Bukan angka sakral. Suite 406 tes belum pernah sekali pun selesai
  normal di CI yang tercatat (run yang jalan selalu gagal cepat atau
  macet), jadi tidak ada baseline durasi normal.
- 15 menit = cukup longgar untuk 406 tes Robolectric + Room di runner
  4 vCPU, cukup ketat untuk memotong hang 34 menit jadi kurang dari
  setengahnya.
- **Aturan penalaan:** setelah 3 run hijau berturut-turut, set timeout =
  2× durasi tes normal terlama dari 3 run itu, dibulatkan ke atas
  kelipatan 5 menit. Bila timeout ini sampai memotong run yang sehat,
  naikkan — jangan hapus.

### Risiko
- **Rendah.** `timeout-minutes` hanya memotong, tidak mengubah hasil
  tes. Satu-satunya risiko: suite yang sehat tapi lambat terpotong —
  itu justru sinyal (lihat aturan penalaan di atas), bukan kerugian.
- Bila step mati karena timeout, GitHub menandai step `cancelled`/
  `failure` — bedakan dari gagal tes biasa lewat log ("The operation
  was canceled" / "timeout").

---

## 3. M2 — Laporan tes diunggah sebagai artifact (P0) **[VIA BROWSER]**

### Masalah yang diselesaikan
Hari ini bila tes macet, satu-satunya artefak adalah log mentah yang
berhenti di tengah baris. Tidak ada daftar tes mana yang sudah selesai,
mana yang gagal, mana yang sedang jalan saat macet. Laporan XML JUnit
(`app/build/test-results/testDebugUnitTest/*.xml`) dan HTML
(`app/build/reports/tests/testDebugUnitTest/`) sudah dihasilkan Gradle
di runner — hanya saja tidak pernah diunduh sebelum runner dibuang.

### Implementasi persis
File: `.github/workflows/android.yml` — tambah step SETELAH step
"Unit tests" (dan sebelum/sesudah "Build debug APK", tidak masalah —
yang penting `if: always()`):

```yaml
      - name: Upload test reports
        if: always()            # <-- PENTING: jalan juga saat step tes timeout/gagal
        uses: actions/upload-artifact@v4
        with:
          name: test-reports-${{ github.run_number }}
          path: |
            app/build/test-results/testDebugUnitTest/
            app/build/reports/tests/testDebugUnitTest/
          if-no-files-found: warn
          retention-days: 14
```

### Yang dibaca dari artefak ini saat hang
- File `TEST-*.xml` yang **tidak ada** padahal kelasnya ada di suite =
  kelas yang belum selesai saat hang (kandidat lokasi hang).
- Atribut `time` per `<testcase>` = durasi tiap tes; tes dengan `time`
  jauh di atas median = kandidat kedua.
- `<testcase>` tanpa `<failure>`/`<error>` tapi file XML-nya ada =
  tes selesai; yang tidak ada file-nya = tes sedang jalan / belum mulai.

### Risiko
- **Sangat rendah.** Hanya mengunggah file yang memang sudah dibuat.
  `retention-days: 14` menjaga kuota artifact Actions (gratis 500 MB).
- `if-no-files-found: warn` (bukan `error`) supaya step ini tidak
  menutupi kegagalan langkah tes bila Gradle mati sebelum menulis apa
  pun (mis. gagal resolve plugin seperti run 50949295999).

---

## 4. M3 — `testLogging` + `timeout` pada task Test di Gradle (P0)

### Masalah yang diselesaikan
Dua hal: (a) log CI hari ini tidak mencetak nama tes saat mulai —
ketika log berhenti di baris 101/134, tidak ada yang tahu tes apa yang
sedang jalan; (b) tidak ada batas waktu di level Gradle, jadi bila
workflow timeout lupa dipasang, tidak ada jaring pengaman kedua.

### Implementasi persis
File: `app/build.gradle.kts` — tambah blok di akhir file (di luar blok
`android { }`, sejajar dengan `dependencies { }`):

```kotlin
tasks.withType<Test> {
    // Jaring pengaman kedua setelah timeout-minutes workflow (M1).
    // Gradle memotong task tes yang melewati batas; tes yang terpotong
    // dilaporkan GAGAL, bukan dilewati.
    timeout.set(Duration.ofMinutes(15))

    testLogging {
        // Nama tiap tes + hasilnya masuk log CI — saat log berhenti,
        // baris terakhir = tes yang sedang jalan ketika hang.
        events("passed", "skipped", "failed", "standardOut", "standardError")
        exceptionFormat = TestExceptionFormat.FULL
        showStandardStreams = true
        showCauses = true
        showStackTraces = true
    }
}
```

Catatan implementasi:
- `Duration` = `java.time.Duration` — tidak perlu import di
  `build.gradle.kts` (Kotlin DSL sudah mengenalinya via Gradle API;
  bila editor protes, tambah `import java.time.Duration` di atas file).
- `timeout` adalah properti resmi task `Test` Gradle (bukan hack):
  saat habis, Gradle menginterupsi worker tes dan menggagalkan task.
- **Jangan** tambah `--info` ke perintah Gradle di workflow sebagai
  pengganti ini: `--info` membanjiri log dengan ribuan baris Robolectric
  dan membuat baris terakhir justru makin sulit dibaca. `testLogging`
  di atas memberi sinyal yang sama dengan volume log yang jauh lebih
  kecil.

### Risiko
- **Rendah.** `testLogging` hanya mengubah isi log. `timeout` 15 menit
  di level Gradle harus ≥ timeout workflow (M1) atau sama — bila lebih
  kecil dari M1, Gradle yang memotong duluan (itu tidak apa-apa, hasil
  akhirnya sama: task gagal + laporan XML tetap ditulis).
- Satu risiko nyata: `showStandardStreams = true` membuat log CI lebih
  panjang bila ada tes yang banyak mencetak ke stdout. Bila log
  membengkak melewati batas GitHub, turunkan ke `events("failed",
  "skipped")` saja — nama tes yang lolos tetap tercatat di XML (M2).

---

## 5. M4 — Watchdog heartbeat + thread dump saat log diam (P1)

### Masalah yang diselesaikan
M1–M3 membatasi durasi hang dan menyimpan hasil tes, tapi **tidak satu
pun memberi tahu APA yang sedang dilakukan JVM saat hang**. Tanpa thread
dump, hang kedua (bila terkonfirmasi) tidak bisa dibedakan antara:
(a) `runTest` menunggu `advanceUntilIdle` yang tak pernah kembali,
(b) deadlock dua thread (mis. Room + `viewModelScope`),
(c) tes menunggu I/O jaringan nyata (Room tidak; tapi `DownloadWorker`
atau HTTP OkHttp bisa),
(d) Robolectric sandbox macet saat inisialisasi.
Thread dump adalah satu-satunya bukti yang membedakan keempatnya — dan
hari ini tidak ada cara mendapatkannya setelah proses mati.

### Implementasi persis
File baru: `scripts/ci-test-watchdog.sh` (komit biasa, bukan workflow),
dijalankan dari workflow sebagai pembungkus step tes.

Isi skrip (rancangan, ~45 baris):

```bash
#!/usr/bin/env bash
# Watchdog tes CI: heartbeat + jstack saat log tes diam.
# Dipakai HANYA di GitHub Actions (JDK 17 Temurin sudah membawa jstack).
set -u
LOG_FILE="${1:?path log gradle}"
DUMP_DIR="${2:-thread-dumps}"
STALL_SECONDS="${STALL_SECONDS:-180}"   # log diam 3 menit = curiga hang
mkdir -p "$DUMP_DIR"
last_size=0; last_change=$(date +%s); n=0
while kill -0 "$GRADLE_PID" 2>/dev/null; do
  sleep 60
  size=$(stat -c%s "$LOG_FILE" 2>/dev/null || echo 0)
  now=$(date +%s)
  [ "$size" != "$last_size" ] && { last_size=$size; last_change=$now; }
  echo "[watchdog] heartbeat $((n+=1))m — log ${size} B, diam $((now-last_change)) dtk"
  if [ $((now-last_change)) -ge "$STALL_SECONDS" ]; then
    echo "[watchdog] STALL terdeteksi — mengambil thread dump"
    for pid in $(jps -l | awk '/Gradle|Test worker|Main/ {print $1}'); do
      jstack "$pid" > "$DUMP_DIR/jstack-$pid-$(date +%s).txt" 2>/dev/null || true
    done
    last_change=$now   # jangan dump tiap menit; ulangi tiap STALL_SECONDS
  fi
done
```

Perubahan workflow **[VIA BROWSER]** — step "Unit tests" menjadi:

```yaml
      - name: Unit tests (tidak menggagalkan build APK)
        run: |
          chmod +x scripts/ci-test-watchdog.sh
          ./gradlew :app:testDebugUnitTest --stacktrace > gradle-test.log 2>&1 &
          GRADLE_PID=$!
          STALL_SECONDS=180 ./scripts/ci-test-watchdog.sh gradle-test.log thread-dumps &
          WATCHDOG_PID=$!
          wait $GRADLE_PID; CODE=$?
          kill $WATCHDOG_PID 2>/dev/null || true
          tail -n 200 gradle-test.log
          exit $CODE
        timeout-minutes: 15
        continue-on-error: true

      - name: Upload thread dumps (bila ada)
        if: always()
        uses: actions/upload-artifact@v4
        with:
          name: thread-dumps-${{ github.run_number }}
          path: thread-dumps/
          if-no-files-found: ignore
          retention-days: 14
```

### Cara membaca thread dump saat hang
- Cari thread `Test worker` dengan state `WAITING`/`TIMED_WAITING`:
  stack `kotlinx.coroutines.test` + `advanceUntilIdle`/`runTest` =
  kandidat (a) — serahkan nama tesnya ke pemilik paket tes.
- Dua thread `BLOCKED` saling menunggu = kandidat (b) deadlock.
- Thread parkir di `SocketInputStream.read` / OkHttp = kandidat (c) —
  tes melakukan I/O nyata, bukan unit test murni.
- Bila TIDAK ADA thread `Test worker` sama sekali = Gradle macet
  sebelum/sesudah eksekusi tes (infrastruktur, bukan tes).

### Risiko
- **Sedang.** Ini satu-satunya mitigasi yang menambah kerumitan
  workflow: background process + `wait` + exit code harus dijaga
  (skrip di atas mempertahankan exit code Gradle asli — bila pola ini
  salah tulis, step bisa hijau padahal tes gagal; **uji pola ini di
  satu run `workflow_dispatch` sebelum diandalkan**).
- `jstack` butuh JDK yang sama dengan proses target — terpenuhi
  (satu JDK 17 Temurin di runner).
- Alternatif yang lebih sederhana bila M4 dinilai terlalu rumit:
  lewati M4, andalkan M1+M2+M3 saja, dan terima bahwa diagnosis hang
  berikutnya hanya bisa sampai "tes X yang sedang jalan" (dari XML +
  log), tanpa stack trace. Itu masih jauh lebih baik dari hari ini.

---

## 6. M5 — Kegagalan tes berhenti disamarkan (P1) **[VIA BROWSER]**

### Masalah yang diselesaikan
`continue-on-error: true` membuat step Unit tests selalu tampil
"success" — termasuk run 50938905488 yang 13 tesnya gagal, dan run
75-detik 50949295999 yang tesnya bahkan tidak jalan. Pesan ke Malik
09:36 WIB yang bilang "unit test lolos semua" lahir dari sini; koreksi
sudah dikirim, tapi lubangnya masih terbuka.

### Implementasi persis
**Jangan hapus `continue-on-error`** — APK tetap harus bisa dibangun
walau tes gagal (keputusan yang sudah berjalan). Tambah SATU step
verifikasi di AKHIR job, setelah "Upload APK":

```yaml
      - name: Fail the run if any unit test failed
        if: always()
        run: |
          python3 - <<'EOF'
          import glob, sys, xml.etree.ElementTree as ET
          bad = []
          for f in glob.glob("app/build/test-results/testDebugUnitTest/*.xml"):
              r = ET.parse(f).getroot()
              if int(r.get("failures", 0)) + int(r.get("errors", 0)) > 0:
                  bad.append(f)
          if bad:
              print(f"TES GAGAL di {len(bad)} file XML:")
              [print(" -", f) for f in bad]
              sys.exit(1)
          print("Semua XML tes bersih (atau tidak ada XML — lihat M2).")
          EOF
```

Catatan: step ini gagal (merah) bila ada tes gagal, TAPI artifact APK
sudah terunggah sebelumnya — jadi tidak ada yang kehilangan APK.
Bila tidak ada XML sama sekali (Gradle mati sebelum menulis, seperti
run KSP 50949295999), skrip di atas lolos diam-diam — itu disengaja:
tidak adanya XML adalah kegagalan infrastruktur, bukan kegagalan tes,
dan sudah tertangkap oleh step "Upload test reports" (`if-no-files-found:
warn`) + log Gradle. Bila parent mau, tambahkan pemeriksaan "XML harus
ada" sebagai aturan terpisah — lihat §10 pertanyaan Q3.

### Risiko
- **Rendah.** Python3 tersedia di `ubuntu-latest`. Tidak menyentuh
  build, tidak mengubah hasil tes, hanya mengubah warna lampu run
  (merah bila tes gagal) supaya tidak ada lagi laporan "tes lolos"
  yang salah.

---

## 7. M6 — Sharding suite per paket (P2) **[VIA BROWSER]**

### Masalah yang diselesaikan
Satu perintah `./gradlew :app:testDebugUnitTest` menjalankan 406 tes
sebagai satu balok: satu tes macet mengubur 405 tes lain yang mungkin
sehat, dan tidak ada yang tahu shard mana yang bermasalah. Sharding
memecah balok jadi 3 perintah berurutan (atau 3 job matriks paralel),
masing-masing dengan timeout sendiri — hang di satu shard tidak lagi
menenggelamkan sinyal dari shard lain.

### Implementasi persis (varian berurutan — direkomendasikan dulu)
File: `.github/workflows/android.yml` — ganti SATU step tes menjadi tiga
step, masing-masing `timeout-minutes: 8`, masing-masing
`continue-on-error: true` (APK tetap dibangun):

```yaml
      - name: Unit tests — shard 1 (data + player)
        run: ./gradlew :app:testDebugUnitTest --tests "com.musictoday.data.*" --tests "com.musictoday.player.*" --stacktrace
        timeout-minutes: 8
        continue-on-error: true

      - name: Unit tests — shard 2 (ui)
        run: ./gradlew :app:testDebugUnitTest --tests "com.musictoday.ui.*" --stacktrace
        timeout-minutes: 8
        continue-on-error: true

      - name: Unit tests — shard 3 (root + rust + lainnya)
        run: ./gradlew :app:testDebugUnitTest --tests "com.musictoday.*" --tests "com.musictoday.rust.*" --stacktrace
        timeout-minutes: 8
        continue-on-error: true
```

Pembagian di atas memakai hitungan 12:41 WIB (data ±49 tes, player
±96 tes, ui ±240 tes — shard 2 paling besar karena `PlayerViewModelTest`
53 + `HomeViewModelTest` + `LibraryViewModelTest`; bila shard 2 terbukti
paling lambat, pecah lagi jadi `ui.player.*` vs `ui.*` lain).
Catatan: filter `--tests "com.musictoday.*"` di shard 3 juga menangkap
paket shard 1–2 bila Gradle menafsirkan `*` rekursif — **verifikasi
bahwa tiap kelas hanya jalan sekali** (hitung dari XML M2: total
`<testsuite>` di 3 shard harus = 406, bukan lebih). Bila duplikasi
terjadi, ganti shard 3 dengan daftar kelas eksplisit
(`--tests "com.musictoday.SharedCoreWiringTest"` dst.).

### Varian matriks paralel (nanti, bukan sekarang)
Tiga job `test-shard` paralel dengan `matrix: { shard: [1,2,3] }`,
masing-masing checkout + setup JDK + satu perintah shard, lalu satu job
`build` yang `needs: test-shard` (atau tidak — APK tetap jalan).
Keuntungan: total waktu CI turun ~3×. Kerugian: 3× pemakaian menit
runner (tetap gratis di kuota Actions publik) dan 3× risiko gagal
resolve plugin sesaat (seperti insiden KSP) — karena itu **tunda
sampai varian berurutan terbukti stabil 3 run**.

### Risiko
- **Sedang.** Risiko utama duplikasi/kehilangan tes lewat filter
  (diatasi dengan hitung XML, di atas). Risiko kedua: tiap shard
  menjalankan ulang konfigurasi + kompilasi tes (Gradle daemon
  menyimpan cache di satu runner, jadi biaya tambahannya kecil, bukan
  3× penuh).
- Sharding TIDAK memperbaiki hang — hanya melokalisasinya. Jangan
  jual ini sebagai perbaikan akar masalah.

---

## 8. M7 — `forkEvery` / `maxParallelForks` (P2, setelah M6)

### Masalah yang diselesaikan
Kandidat penyebab hang kelas dua: state bocor antar-tes dalam satu JVM
— singleton Room, `MusicDatabase` in-memory yang tidak `close()`,
state statis JNA/UniFFI, `Dispatchers` yang diganti dan tidak
dikembalikan. `forkEvery` memaksa JVM tes baru tiap N kelas, memotong
rantai kontaminasi itu. `maxParallelForks` menjalankan kelas tes
paralel di JVM terpisah, mempersingkat total waktu — dan sebagai efek
samping, hang di satu fork tidak memblokir fork lain (mereka tetap
dilaporkan).

### Implementasi persis
File: `app/build.gradle.kts`, di dalam blok `tasks.withType<Test>` yang
sama dengan M3:

```kotlin
tasks.withType<Test> {
    // ... isi M3 ...
    maxParallelForks = 2
    forkEvery = 50
}
```

### Risiko — baca sebelum menyalakan
- **Risiko OOM (nyata).** Runner `ubuntu-latest` = 4 vCPU, 7 GB RAM.
  Tiap fork Robolectric memakan ~512 MB–1 GB (sandbox Android +
  Room). `maxParallelForks = 2` + Gradle daemon + Kotlin daemon sudah
  dekat dengan batas. **Nyalakan `forkEvery` dulu (aman, hanya
  memperlambat), `maxParallelForks` belakangan dan hanya bila M6
  menunjukkan suite sehat tapi lambat.**
- `forkEvery = 50` (per 50 kelas — suite ini hanya 27 kelas, jadi
  praktis 1 fork per… tidak: `forkEvery` menghitung KELAS, 27 < 50
  berarti tidak pernah fork ulang!). Koreksi: untuk suite 27 kelas,
  pakai `forkEvery = 10` agar ada ~3 JVM selama satu run. Angka ini
  harus ditulis dengan sadar, bukan disalin mentah dari proyek lain.
- Paralelisme bisa MENGUNGKAP race condition yang hari ini tersembunyi
  oleh eksekusi berurutan (tes yang saling berebut file/state global).
  Bila setelah menyalakan ini muncul gagal acak, itu BUKAN regresi
  mitigasi — itu bug tes yang akhirnya terlihat. Catat dan serahkan ke
  pemilik paket tes; jangan matikan paralelisme diam-diam untuk
  menghijaukan run.

---

## 9. M8 — Timeout per-tes (P3 — jangan dulu)

### Isi usulan (untuk arsip, bukan untuk dikerjakan sekarang)
- `runTest(timeout = 30.seconds)` pada 171 call site `runTest`, atau
  satu `TestScope` default di util tes bersama; dan/atau
  `@Test(timeout = 30_000)` JUnit4 pada tes non-coroutine yang berat
  (Room, WorkManager).
- Efek: tes macet mati sendiri dalam 30 detik tanpa menunggu timeout
  task 15 menit — diagnosis tercepat dan paling presisi (nama tes +
  stack trace langsung di XML).

### Kenapa P3, bukan P0
- **Biaya sentuh 171 call site** di 27 file yang sedang dikerjakan 50
  agent bersamaan — konflik merge besar, risiko merusak tes yang sehat.
- Timeout per-tes yang terlalu ketat menghasilkan gagal palsu pada
  runner yang lambat (Robolectric pertama kali di JVM dingin bisa
  >30 detik untuk satu kelas). Angka yang salah = noise, bukan sinyal.
- M1+M3 sudah memberi batas 15 menit yang sama fungsinya, dengan 0
  sentuhan ke file tes. Kerjakan M8 hanya bila, setelah M1–M7 jalan,
  hang masih terjadi DAN thread dump (M4) sudah menunjuk satu tes
  spesifik — pasang timeout HANYA pada tes itu dan tetangganya, bukan
  massal.

---

## 10. Keputusan yang masih butuh parent / Malik

| # | Pertanyaan | Opsi yang diusulkan E4 | Dampak bila tidak diputuskan |
|---|---|---|---|
| Q1 | Siapa yang menerapkan perubahan **[VIA BROWSER]** (M1, M2, M4-sebagian, M5, M6)? | Parent menugaskan satu agent/browser-run ke Malik, atau parent menerapkan sendiri saat Chrome Malik tersedia. Jangan 50 agent berebut mengedit workflow. | M1–M7 tetap di atas kertas; hang berikutnya tetap 30+ menit tanpa bukti. |
| Q2 | Berapa timeout final M1/M3? | 15 menit dulu; tala ulang setelah 3 run hijau (aturan §2). | Bila terlalu kecil: run sehat terpotong. Bila terlalu besar: hang tetap mahal. |
| Q3 | Apakah "tidak ada XML tes sama sekali" harus menggagalkan run (M5)? | Ya, sebagai step terpisah dengan pesan jelas "infrastruktur, bukan tes" — supaya insiden KSP 50949295999 tidak lagi tampil hijau. | Lubang pelaporan tetap ada untuk gagal sebelum tes jalan. |
| Q4 | Apakah M4 (watchdog `jstack`) layak dengan kerumitannya? | Ya, karena tanpa thread dump akar hang tidak akan pernah terbukti — tapi bila parent menilai risiko pola background-process terlalu besar, jatuhkan M4 dan terima diagnosis sebatas "tes X sedang jalan". | Tanpa M4, hang berikutnya tetap tidak punya stack trace. |
| Q5 | Apakah sharding (M6) boleh menaikkan total menit CI? | Varian berurutan: ya, sedikit (kompilasi ulang per shard, cache Gradle menahan biayanya). Varian matriks: tunda sampai stabil. | Tanpa sharding, satu hang tetap mengubur sinyal 405 tes lain. |

## 11. Yang masih terbuka (bukan keputusan, tapi fakta yang belum ada)

- **Konfirmasi hang run #15.** Sampai aturan macet >30 menit terpenuhi
  atau run selesai, semua yang di §0 soal run #15 adalah "sinyal",
  bukan vonis — sesuai triase §3.3.
- **Baseline durasi tes normal.** Belum pernah ada satu pun run CI
  yang menyelesaikan 406 tes secara normal; angka timeout 15 menit
  adalah tebakan beralasan, bukan pengukuran.
- **Akar hang.** Satu sumber sudah diperbaiki (65b5f11). Bila hang
  berulang, sumber kedua masih dicari paket A5/A6/A7 — dokumen ini
  sengaja tidak menebak nama tesnya.
- **Validasi kompilasi.** Gradle rusak di VM ini (socket Java→Java
  loopback, diagnosis 2026-12-21 03:15 WIB). Semua cuplikan Gradle di
  dokumen ini **belum dikompilasi** — kebenarannya hanya bisa dibuktikan
  CI setelah diterapkan. Cuplikan memakai API Gradle yang stabil
  (`Test.timeout`, `testLogging`, `maxParallelForks`, `forkEvery`,
  `--tests`), tapi satu kesalahan sintaks tetap mungkin; run pertama
  pasca-penerapan harus dibaca lognya sampai habis.
- **Tidak ada perubahan perilaku produksi** dalam dokumen ini — semua
  mitigasi menyentuh CI/build/test-infra saja. Tidak ada sentuhan Rust;
  `cargo test` tidak dijalankan (tidak ada perubahan Rust).

## 12. Checklist penerapan (untuk parent)

1. [ ] M1+M2+M3 — satu perubahan workflow via browser Malik + satu
       komit `app/build.gradle.kts` (blok `tasks.withType<Test>`).
2. [ ] Tunggu 1 run CI, baca log sampai habis: pastikan `testLogging`
       mencetak nama tes dan timeout 15 menit tidak memotong run sehat.
3. [ ] M5 — tambah step verifikasi XML di akhir job.
4. [ ] M4 — tambah `scripts/ci-test-watchdog.sh` + ubah step tes;
       uji pola background-process di satu run `workflow_dispatch`.
5. [ ] M6 — pecah step tes jadi 3 shard; hitung total `<testsuite>`
       di XML = 406 (tidak kurang, tidak lebih).
6. [ ] Setelah 3 run hijau: tala ulang timeout (aturan §2).
7. [ ] M7 — `forkEvery = 10` dulu; `maxParallelForks = 2` hanya bila
       suite sehat tapi lambat, dengan mata pada OOM.
8. [ ] M8 — hanya bila hang berulang DAN thread dump menunjuk satu tes.
