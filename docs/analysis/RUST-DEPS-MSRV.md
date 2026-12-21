# Audit Dependensi Rust + MSRV — musictoday-core

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal audit:** 2026-12-21 (WIB)
- **Auditor:** RUST1 (Rust — audit dependensi + MSRV)
- **Ruang lingkup:** `core/Cargo.toml`, `core/Cargo.lock`, profil release, ukuran `.so` hasil build
- **Sifat audit:** baca-saja terhadap kode. `Cargo.toml`/`Cargo.lock` TIDAK diubah, `cargo test` TIDAK
  dijalankan (tugas Q2), Gradle TIDAK disentuh sama sekali.

## 1. Ringkasan eksekutif

| Aspek | Hasil |
|---|---|
| Dependensi langsung | **5 crate**, semuanya terkunci di `Cargo.lock` |
| Kedaluwarsa signifikan | **2**: `uniffi` 0.29.5 (terbaru 0.33.0) dan `reqwest` 0.12.28 (lini baru 0.13.x tersedia). Keduanya **bukan** patch — keduanya menuntut migrasi, lihat §5 |
| Dependensi lain | Semua sudah di versi terbaru stabil (serde, serde_json, thiserror, tokio, ring, hyper, rustls 0.23.49, webpki-roots, url, bytes, indexmap) |
| MSRV efektif lockfile | **Rust 1.86** (dinyatakan `idna_adapter` 1.2.2); toolchain yang dipakai **1.100.1 — cocok, margin ~14 rilis minor** |
| Profil release | **TIDAK ADA `[profile.release]`** di `Cargo.toml` — semua default Cargo. Akibat langsung: `.so` **tidak di-strip** |
| Ukuran `.so` (rilis, belum strip) | arm64-v8a **5.760.176 B (5,49 MiB)**, armeabi-v7a **3.995.888 B (3,81 MiB)** — total **9,76 MB** untuk dua ABI |
| Potensi hemat dari strip | arm64 **−34,3%** → 3,61 MiB; armv7 **−39,4%** → 2,31 MiB (diuji pada salinan di `/tmp` dengan `llvm-strip` NDK 27.2.12479018; repo tidak disentuh) |
| Keamanan (advisory) | **0 advisory** pada 19 crate kunci yang diperiksa via OSV (pengganti `cargo audit`, lihat §2) |
| Temuan sampingan | **HTTP/2 tidak aktif** — tidak ada `h2` di dependency tree (`default-features = false` + fitur `http2` tidak diminta). Client hanya HTTP/1.1 |

**Keputusan singkat:** tidak ada keadaan darurat. Jangan update apa pun sebelum rilis pertama
kecuali menambahkan `[profile.release]` dengan `strip = true` (aman, terukur, hemat ~3,5 MB).
`uniffi` 0.29 → 0.33 dan `reqwest` 0.12 → 0.13 adalah pekerjaan migrasi pasca-rilis, bukan patch.

## 2. Metode dan batasan

Perintah read-only yang dijalankan (semua di `core/`, tanpa mengubah file):

- `cargo tree` (penuh dan `--depth 1`), `cargo tree -i <crate>` untuk melacak duplikasi
- `cargo metadata` tidak diperlukan — versi resolved dibaca dari `Cargo.lock` dan dikonfirmasi
  dengan `cargo tree`
- `rust-version` tiap crate dibaca dari `Cargo.toml` sumber crate di `~/.cargo/registry/src/`
  (cache registry lokal, sesuai versi yang terkunci di lockfile)
- Versi terbaru diperiksa lewat API publik crates.io (`https://crates.io/api/v1/crates/<nama>`,
  2026-12-21)
- Advisory diperiksa lewat OSV API batch (`https://api.osv.dev/v1/querybatch`, 19 crate)
- Ukuran `.so` diukur dari `core/jniLibs/<abi>/libmusictoday_core.so`; uji strip dilakukan pada
  **salinan di `/tmp`** dengan `llvm-strip` NDK, lalu salinan dihapus

Batasan yang perlu dicatat:

- **`cargo audit` tidak tersedia** di mesin ini (`cargo-audit` tidak terpasang). Pemeriksaan
  advisory memakai OSV API sebagai pengganti — cakupannya setara untuk RustSec advisory
  (OSV memirror RustSec), tetapi bukan `cargo audit` itu sendiri. Bila koordinator ingin hasil
  kanonis, jalankan `cargo install cargo-audit && cargo audit` sekali di mesin build.
- `cargo outdated` juga tidak terpasang; perbandingan "terbaru" dilakukan manual via API crates.io.
- `rust-version` adalah deklarasi sukarela penulis crate. Beberapa crate tidak mendeklarasikannya
  (termasuk `uniffi` itu sendiri) — MSRV mereka "tidak diketahui", bukan "nol". Yang diverifikasi
  adalah: seluruh tree **berhasil dibangun** dengan rustc 1.100.1 (bukti: `cargo test` 115 lulus,
  sesuai konteks tim) dan deklarasi tertinggi yang ada adalah 1.86.
- `cargo tree` di sini memakai target host default. Tree Android (`cargo tree --target
  aarch64-linux-android`) tidak dijalankan; tetapi `Cargo.lock` bersifat target-agnostik dan
  `.so` Android yang diukur adalah artefak build nyata dari repo ini.

## 3. Dependensi langsung (5 crate)

`core/Cargo.toml` — `[dependencies]`:

| Crate | Diminta di `Cargo.toml` | Terkunci (`Cargo.lock`) | Terbaru stabil (crates.io, 2026-12-21) | Status |
|---|---|---|---|---|
| `serde` | `"1"` + `derive` | **1.0.230** | 1.0.230 | ✅ terbaru |
| `serde_json` | `"1"` | **1.0.157** | 1.0.157 | ✅ terbaru |
| `thiserror` | `"2"` | **2.0.21** | 2.0.21 | ✅ terbaru |
| `uniffi` | `"0.29"` | **0.29.5** | 0.33.0 | ⚠️ tertinggal 4 minor (0.30–0.33) |
| `reqwest` | `"0.12"`, `default-features = false`, fitur `blocking`, `json`, `rustls-tls`, `rustls-tls-native-roots` | **0.12.28** | 0.13.5 (lini baru); **0.12.28 adalah yang terbaru di lini 0.12** | ⚠️ lini baru tersedia, lini lama masih dapat patch |

Total dependency tree: **184 package** di `Cargo.lock` (format lock v4), **288 baris** `cargo tree`.
`Cargo.toml` proyek sendiri: `musictoday-core` v0.1.0, edition 2021, `crate-type = ["cdylib", "rlib"]`,
tanpa field `rust-version`, tanpa `rust-toolchain.toml` (lihat §6.3).

### Dependensi transitif kunci (yang menopang keamanan & jaringan)

| Crate | Terkunci | Terbaru stabil | `rust-version` | Keterangan |
|---|---|---|---|---|
| `tokio` | 1.54.2 | 1.54.2 ✅ | 1.85 | runtime async di balik `reqwest` blocking |
| `rustls` | 0.23.49 | 0.23.49 ✅ (0.24 baru tahap `0.24.0-dev.4`, pra-rilis) | 1.71 | TLS murni-Rust |
| `rustls-webpki` | 0.103.17 | 0.103.17 ✅ (0.104 baru `alpha.9`) | 1.71 | verifikasi sertifikat |
| `webpki-roots` | 1.0.12 | 1.0.12 ✅ | 1.71 | bundle root Mozilla (frozen saat compile) |
| `ring` | 0.17.14 | 0.17.14 ✅ | 1.66.0 | kriptografi di balik rustls |
| `hyper` | 1.13.1 | 1.13.1 ✅ | 1.63 | HTTP/1.1 (HTTP/2 tidak aktif, §8) |
| `hyper-util` / `hyper-rustls` | 0.1.22 / 0.27.11 | terbaru ✅ | 1.85 | — |
| `url` | 2.5.9 | 2.5.9 ✅ | 1.63 | — |
| `bytes` | 1.12.2 | 1.12.2 ✅ | 1.57 | — |
| `indexmap` | 2.15.0 | 2.15.0 ✅ | 1.85 | — |
| `idna` / `idna_adapter` | 1.1.0 / 1.2.2 | terbaru ✅ | 1.57 / **1.86** | `idna_adapter` = MSRV tertinggi di tree |
| `uniffi_bindgen` / `uniffi_core` / `uniffi_macros` | 0.29.5 | 0.33.0 ⚠️ | tidak dinyatakan | ikut lini `uniffi` |
| `rustls-native-certs` / `openssl-probe` | 0.8.5 / 0.2.2 | terbaru ✅ | 1.71 / 1.60.0 | root native (catatan: di HP Android stok praktis tidak menemukan store — lihat komentar panjang di `Cargo.toml` dan `docs/analysis/SECURITY-FIXES.md`) |
| `getrandom` | 0.2.17 **dan** 0.4.4 | — | — | duplikat, lihat §4 |

## 4. Duplikasi versi di dalam lockfile (4 crate, dampak kecil)

| Crate | Versi di lock | Penyebab (dari `cargo tree -i`) | Dampak |
|---|---|---|---|
| `base64` | 0.22.1 + **0.23.1** | 0.23.1 ditarik `hyper-util`/`hyper-rustls`; 0.22.1 oleh jalur lain | Kecil — dua copy kecil ter-link; hilang bila dependensi lain naik ke 0.23 |
| `getrandom` | 0.2.17 + **0.4.4** | 0.4.4 ditarik `tempfile` ← `uniffi_pipeline` (**build-time saja**, tidak masuk `.so`) | Dapat diabaikan untuk ukuran APK |
| `syn` | 2.0.119 + **3.0.10** | 3.0.10 ditarik `displaydoc` 0.2.7 → `icu_collections`/`icu_normalizer` → `idna_adapter` → `idna` → `url` → `reqwest` | Kecil; `syn` 3 adalah proc-macro (build-time), tidak masuk `.so` |
| `windows-sys` | 0.52.0 + 0.61.2 | dependensi khusus-Windows | **Nol** untuk Android — tidak dikompilasi ke target Android sama sekali |

Tidak ada duplikasi yang membengkakkan `.so` Android secara material. Tidak perlu aksi.

## 5. Yang kedaluwarsa signifikan

### 5.1 `uniffi` 0.29.5 → 0.33.0 — TERTINGGAL, update BERISIKO (migrasi)

- Tertinggal 4 rilis minor 0.x: 0.30.0, 0.31.x, 0.32.x, 0.33.0 (terbaru per 2026-12-21).
- Pada crate 0.x, **setiap kenaikan minor boleh membawa breaking change** (semver). Ini bukan
  `cargo update` biasa: `Cargo.toml` meminta `"0.29"`, jadi menaikkan berarti mengubah requirement
  ke `"0.33"` + regenerasi binding Kotlin (`uniffi-bindgen`) + uji ulang bridge JNI.
- Risiko konkret: perubahan format scaffolding/macro, perubahan API `uniffi_bindgen`, dan
  kemungkinan perubahan pada kode Kotlin hasil generate yang harus di-review (tugas tim bridge).
- Tidak ada advisory keamanan pada 0.29.5 (OSV bersih, §7), jadi **tidak ada urgensi keamanan**.
- **Rekomendasi: TAHAN sampai setelah rilis pertama (APK pertama lolos).** Jadwalkan sebagai tugas
  migrasi khusus pasca-rilis dengan branch sendiri, regenerasi binding, dan pengujian bridge penuh.
  Jangan dicampur dengan perbaikan lain.

### 5.2 `reqwest` 0.12.28 → 0.13.x — LINI BARU TERSEDIA, update BERISIKO (migrasi)

- 0.12.28 **adalah rilis terbaru di lini 0.12** — bukti lini 0.12 masih menerima patch: daftar
  versi crates.io menunjukkan 0.12.28 diterbitkan setelah 0.13.0-rc.1. Tetap di 0.12 saat ini
  **bukan** posisi tidak-terawat.
- Lini 0.13.x (0.13.0–0.13.5) adalah lini API baru; pindah ke sana = perubahan requirement
  `"0.12"` → `"0.13"` + penyesuaian kode pemanggil bila ada API berubah + uji ulang jaringan.
- Tidak ada advisory pada 0.12.28 (OSV bersih).
- **Rekomendasi: TAHAN.** Evaluasi 0.13.x pasca-rilis bersamaan dengan evaluasi `uniffi` 0.33,
  karena keduanya menyentuh jalur yang sama (client HTTP yang diekspos lewat UniFFI). Bila 0.12
  berhenti menerima patch keamanan, prioritas naik menjadi tinggi.

### 5.3 Yang TIDAK perlu di-update

- `serde`, `serde_json`, `thiserror`, `tokio`, `ring`, `hyper`, `rustls` (0.23.49 = stabil
  terbaru; 0.24 masih dev), `rustls-webpki` (0.103.17 = stabil terbaru; 0.104 masih alpha),
  `webpki-roots`, `url`, `bytes`, `indexmap` — semuanya sudah di versi terbaru stabil.
- `cargo update` (tanpa mengubah requirement) saat ini praktis tidak akan mengubah apa pun
  kecuali patch kecil transitif; jalankan pun aman, tetapi tidak menghasilkan apa-apa. Bila
  dijalankan, lakukan di branch dan biarkan `Cargo.lock` berubah hanya bila ada diff yang
  bisa di-review.

## 6. MSRV (Minimum Supported Rust Version)

### 6.1 Temuan

- Toolchain terpasang: **rustc 1.100.1 (20ddd0171 2026-11-25)**, cargo 1.100.1.
- `rust-version` tertinggi yang dinyatakan di seluruh tree: **`1.86`** — oleh
  `idna_adapter` 1.2.2. Berikutnya klaster **1.85**: `tokio` 1.54.2, `hyper-rustls` 0.27.11,
  `hyper-util` 0.1.22, `indexmap` 2.15.0, `hashbrown` 0.17.2, `zeroize` 1.9.2.
- Dependensi langsung: `reqwest` 1.64.0, `ring` 1.66.0, `serde`/`serde_json` 1.71,
  `thiserror` 1.77, `uniffi` **tidak menyatakan `rust-version`** (tidak diketahui, tetapi
  terbukti build di 1.100.1).
- **MSRV efektif lockfile ≈ Rust 1.86.**
- Beberapa crate tidak mendeklarasikan `rust-version` sama sekali (`fs-err`, `getrandom` 0.2,
  `httparse`, `ipnet`, `smallvec`, `subtle`, `sync_wrapper`, `tower-layer`, `tower-service`,
  `try-lock`, `untrusted`, `want`, `serde_urlencoded`, seluruh keluarga `uniffi` 0.29.5) —
  MSRV mereka tidak dapat dipastikan dari metadata; yang pasti mereka build di 1.100.1.
- Beberapa dependensi sudah edition 2024 (`hashbrown`, `indexmap`, `zeroize`, `hyper-util`,
  `idna_adapter`) — edition 2024 mensyaratkan rustc ≥ 1.85, konsisten dengan angka MSRV di atas.
- Proyek sendiri masih edition 2021 — tidak ada keharusan pindah ke edition 2024.

### 6.2 Apakah toolchain 1.100.1 masih cocok?

**Ya, sangat cocok.** Margin antara MSRV efektif (1.86) dan toolchain (1.100.1) adalah ~14 rilis
minor. Tidak ada dependensi yang membutuhkan rustc lebih baru dari yang dipakai. Seluruh tree
terbukti membangun dan lulus `cargo test` 115/0/18 pada toolchain ini (sesuai konteks tim).

### 6.3 Kekurangan: MSRV tidak dipin di repo

- `core/Cargo.toml` **tidak punya field `rust-version`** dan repo **tidak punya
  `rust-toolchain.toml`**. Artinya: tidak ada yang mengunci toolchain maupun mendeklarasikan
  MSRV proyek. Kontributor/CI dengan toolchain lebih tua dari 1.86 bisa gagal build dengan
  pesan error yang membingungkan; kontributor dengan toolchain jauh lebih baru bisa tanpa sadar
  memakai fitur bahasa baru yang menaikkan MSRV diam-diam.
- **Rekomendasi (aman, murah):** tambahkan `rust-version = "1.86"` di `[package]`
  `core/Cargo.toml` dan file `rust-toolchain.toml` berisi `channel = "1.100.1"` (atau channel
  stable yang dipakai tim). Ini deklaratif, tidak mengubah hasil build, dan membuat CI
  deterministik. Lakukan bersamaan dengan penambahan `[profile.release]` (§7.2) — satu commit
  kecil, risiko nyaris nol. (Audit ini tidak mengubah file tersebut; itu keputusan koordinator.)

## 7. Profil release — TIDAK ADA, semua default

`core/Cargo.toml` **tidak mengandung `[profile.release]` sama sekali**. Maka yang berlaku adalah
default Cargo:

| Opsi | Default yang berlaku | Komentar |
|---|---|---|
| `opt-level` | `3` | ✅ sudah optimal untuk kecepatan |
| `debug` | `false` | ✅ tidak ada debug info di `.so` rilis |
| `strip` | `"none"` (simbol dipertahankan) | ❌ **penyebab utama `.so` gemuk** — lihat §8 |
| `lto` | `false` | ⚠️ tidak aktif; LTO `"fat"` biasanya mengecilkan + mempercepat cdylib, dengan biaya waktu build lebih lama |
| `codegen-units` | `16` | default; `1` membantu LTO/optimasi tapi memperlambat build |
| `panic` | `"unwind"` | default; `panic = "abort"` mengecilkan biner tetapi mengubah perilaku panic di FFI — **jangan** dipakai tanpa kajian JNI (panic yang melewati batas FFI = UB; `abort` memang menghentikan proses, tapi pastikan itu perilaku yang diinginkan di sisi Kotlin) |

Tidak ada `.cargo/config.toml` di repo yang menimpa profil ini (dicek: tidak ada direktori
`.cargo` di root repo maupun di `core/`). Script `scripts/measure-apk.sh` sudah memperingatkan
kondisi ini (baris ~160: "core/Cargo.toml tanpa [profile.release]").

### Rekomendasi profil (aman, diterapkan sekali, efek langsung)

```toml
[profile.release]
opt-level = 3
strip = true        # atau "symbols"; hemat ~34–39% ukuran .so (§8)
lto = "fat"         # opsional tahap 2 — ukur dulu dampak waktu build Android
codegen-units = 1   # opsional, pasangan LTO; ukur dampak waktu build
```

- `strip = true` adalah langkah **paling aman dan paling menguntungkan**: tidak mengubah kode,
  tidak mengubah perilaku runtime, hanya membuang tabel simbol. Wajib diuji ulang satu kali
  (build Android + smoke test) karena stack trace native kehilangan nama simbol — itu tradeoff
  yang dapat diterima untuk APK rilis (simbol tetap ada di artefak build bila dibutuhkan
  untuk debugging; simpan `.so` unstripped sebagai artefak build, bukan di APK).
- `lto = "fat"` + `codegen-units = 1`: **tahap 2, ukur dulu.** Manfaat ukuran/kecepatan nyata
  untuk cdylib, tetapi waktu build rilis Android naik (build 8-worker ~20 dtk saat ini untuk
  tahap render; build Rust rilis akan lebih lama). Terapkan hanya bila waktu build masih
  dapat diterima.
- `panic = "abort"`: **jangan** tanpa keputusan eksplisit — menyentuh semantik panic di
  perbatasan Rust↔Kotlin.

## 8. Ukuran `.so` hasil build

Artefak rilis yang diukur (dibangun 2026-12-20 17:19–17:20 WIB, `file` mengonfirmasi
"not stripped"):

| Artefak | Ukuran saat ini | Setelah `llvm-strip` (salinan `/tmp`) | Hemat |
|---|---|---|---|
| `core/jniLibs/arm64-v8a/libmusictoday_core.so` (juga `core/target/aarch64-linux-android/release/`) | 5.760.176 B (5,49 MiB) | 3.782.632 B (3,61 MiB) | **1.977.544 B (−34,3%)** |
| `core/jniLibs/armeabi-v7a/libmusictoday_core.so` (juga `core/target/armv7-linux-androideabi/release/`) | 3.995.888 B (3,81 MiB) | 2.420.676 B (2,31 MiB) | **1.575.212 B (−39,4%)** |
| **Total dua ABI** | **9.756.064 B (9,30 MiB)** | **6.203.308 B (5,92 MiB)** | **3.552.756 B (−36,4%)** |

Pembanding: `core/target/debug/libmusictoday_core.so` 59.793.168 B (~57 MiB) — debug, tidak relevan
untuk APK. Direktori `core/target/` total 3,1 GB (release 127 MB, debug 2,6 GB) — itu artefak
lokal, bukan isi APK.

### Implikasi terhadap target APK ≤ 5 MB

- Dua ABI **tanpa strip (9,76 MB .so saja)** sudah melampaui target APK sendirian — tidak mungkin.
- Dua ABI **dengan strip (5,92 MB .so saja)** masih melampaui target — juga tidak mungkin.
  (Angka ini sebelum kompresi APK dan sebelum komponen lain; lihat `docs/analysis/PERF-APK-COMPONENTS.md`
  dan `docs/analysis/PERF-ABI-SPLIT.md` untuk hitungan APK lengkap.)
- **Satu ABI arm64-v8a dengan strip (3,61 MB)** adalah satu-satunya konfigurasi yang menyisakan
  ruang untuk dex, resource, dan manifest di bawah 5 MB — konsisten dengan opsi "arm64-only"
  yang sudah dipertimbangkan tim. (Keputusan akhir tetap di tangan Malik/koordinator.)
- `strip` saja menghemat ~3,5 MB; digabung arm64-only, total beban `.so` di APK turun dari
  9,76 MB menjadi 3,61 MB (**−63%**). Ini langkah ukuran terbesar yang tersedia tanpa mengubah
  satu baris kode pun.

## 9. Keamanan dependensi

- OSV API batch (2026-12-21) untuk 19 crate — `serde`, `serde_json`, `thiserror`, `uniffi`,
  `reqwest`, `rustls`, `ring`, `tokio`, `hyper`, `webpki-roots`, `rustls-webpki`, `url`, `bytes`,
  `indexmap`, `idna`, `tower-http`, `smallvec`, `getrandom`, `base64` — pada versi yang
  terkunci: **tidak ada advisory (0)**.
- Catatan yang tetap berlaku (bukan temuan baru audit ini): trust anchor TLS efektif adalah
  bundle `webpki-roots` yang dibekukan saat compile; root native Android praktis tidak dipakai
  (lihat komentar panjang di `core/Cargo.toml` dan `docs/analysis/SECURITY-FIXES.md`). Itu
  keputusan arsitektur, bukan kerentanan dependensi — tetapi uji TLS wajib di HP nyata sebelum
  rilis pertama.
- Rutin: pasang `cargo audit` di mesin build dan jalankan sebagai bagian dari CI/gate rilis
  (saat ini belum ada yang menjalankannya secara rutin).

## 10. Temuan sampingan: HTTP/2 tidak aktif

`cargo tree` tidak mengandung `h2` sama sekali. Penyebab: `reqwest` diminta dengan
`default-features = false` dan fitur yang diminta (`blocking`, `json`, `rustls-tls`,
`rustls-tls-native-roots`) tidak menyertakan `http2`. Konsekuensi: client hanya berbicara
HTTP/1.1 ke `ytapi.apime.cyou`. Selama API bekerja baik di HTTP/1.1, ini bukan bug — tetapi
perlu dicatat karena (a) ini keputusan implisit, bukan eksplisit; (b) bila di kemudian hari
ada masalah performa/latensi ke API, mengaktifkan `http2` (yang menarik `h2` + menaikkan
ukuran `.so` sedikit) adalah salah satu tuas yang tersedia. Tidak ada aksi sekarang.

## 11. Rekomendasi — ringkas

### Aman, lakukan sekarang (sebelum/saat rilis pertama)

1. **Tambah `[profile.release]` dengan `strip = true`** (dan `opt-level = 3` eksplisit).
   Hemat ~3,5 MB untuk dua ABI. Satu commit, uji ulang build Android + smoke test.
2. **Tambah `rust-version = "1.86"`** di `[package]` dan **`rust-toolchain.toml`** (`1.100.1`).
   Deklaratif, tanpa efek build.
3. **Keputusan ABI:** arm64-only + strip agar target APK ≤ 5 MB realistis (keputusan Malik).
4. **Pasang `cargo audit`** di mesin build; jadikan gate rilis (OSV sudah bersih, tapi audit
   harus rutin, bukan sekali).

### Berisiko, tunda sampai pasca-rilis pertama

5. **`uniffi` 0.29.5 → 0.33.0** — migrasi 0.x (breaking), regenerasi binding Kotlin, uji bridge
   penuh. Branch khusus, jangan dicampur perbaikan lain.
6. **`reqwest` 0.12.28 → 0.13.x** — migrasi lini baru; evaluasi bersamaan dengan butir 5.
   Pemicu eskalasi: bila lini 0.12 berhenti menerima patch keamanan.

### Opsional, ukur dulu

7. **`lto = "fat"` + `codegen-units = 1`** — ukur penghematan ukuran vs kenaikan waktu build
   rilis Android sebelum diadopsi.
8. **Aktifkan `http2`** hanya bila ada bukti kebutuhan (latensi/throughput ke ytapi).
9. **`panic = "abort"`** — jangan tanpa kajian JNI eksplisit.

### Tidak perlu aksi

- Update patch `cargo update` (tidak ada patch tertinggal yang berarti).
- Duplikasi versi di lockfile (dampak nol/kecil, build-time atau Windows-only).
- Migrasi edition 2021 → 2024 (tidak ada keharusan).

## 12. Lampiran — perintah yang dijalankan

```sh
rustc --version            # rustc 1.100.1 (20ddd0171 2026-11-25)
cargo --version            # cargo 1.100.1 (3acc79c0c 2026-11-05)
cargo tree --depth 1       # 5 dependensi langsung
cargo tree                 # 288 baris; 184 package di Cargo.lock (v4)
cargo tree -i syn@3.0.10 / base64@0.23.1 / getrandom@0.4.4
file core/jniLibs/*/libmusictoday_core.so   # keduanya "not stripped"
# uji strip: salinan di /tmp + NDK llvm-strip 27.2.12479018, lalu salinan dihapus
curl https://crates.io/api/v1/crates/<crate>[/versions]   # versi terbaru (2026-12-21)
curl https://api.osv.dev/v1/querybatch                    # 19 crate, 0 advisory
```

File yang ditulis audit ini: **hanya file ini** (`docs/analysis/RUST-DEPS-MSRV.md`).
Tidak ada file lain yang diubah, tidak ada commit.
