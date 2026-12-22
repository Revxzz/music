# C2 — Trim Ukuran: Dependensi Animasi Compose — Audit + Verdict

- **Tanggal:** 2026-12-22 ~14:15 WIB
- **Worker:** C2 (wave trim ukuran)
- **Repo:** `~/workspace/musictoday-rebuild-wave/c2`, branch `wave/c2`, base `48da0bd` (= GitHub `76d46257`)
- **Sumber ukur:** `~/workspace/musictoday-apk/v4/app-arm64-v8a-debug.apk` (11.138.707 B, SHA-256 `f8abdf57…`)
  — APK v4 pasca-R8 (run #22, tes 0 FAILED), dex identik di kedua ABI.
- **Alat:** `docs/analysis/tools/dexmap.py` (B1) + `docs/analysis/tools/dexxref.py`
  (baru, komit ini — parser xref DEX tulisan sendiri, Python stdlib).
  **Gradle TIDAK dijalankan** (rusak di VM ini); **tidak ada perubahan
  produksi di komit ini, jadi tidak ada yang perlu dibuktikan CI.**
- **Dokumen acuan (dibaca dulu):** `docs/analysis/COMPOSE-SIZE-AUDIT-2026-12-22.md`
  (B1, gelombang 50 agent — estimasi ~131 KB), `app/build.gradle.kts`.

## 0. Verdict: TIDAK ADA YANG DIHAPUS — dan ini hasil auditnya, bukan batal kerja

Tidak ada dependensi animasi Compose yang bisa dihapus dengan aman.
Angka ~131 KB dari B1 **terkonfirmasi di dex v4** (§1), pemakaian nol
oleh kode aplikasi **terkonfirmasi** (§2), tapi potongan itu **tidak
bisa diambil tanpa menyentuh kode yang sedang berjalan** — dan setiap
jalur penghapusannya gagal di satu dari tiga titik: tidak ada artefak
langsung untuk dihapus (§3), `foundation` ikut menarik `animation`
(§4), dan 103 kelas di luar `animation` mereferensikannya di dex
pasca-R8 (§5). Satu-satunya jalur yang benar-benar membuang
`animation` adalah menulis ulang UI tanpa `foundation` — di luar
mandat, dan berisiko crash tepat saat APK v4 dilaporkan crash saat
dibuka (logcat belum ada). Jadi: **biarkan, dengan alasan yang
terbukti di bawah — bukan karena tidak dicek.**

## 1. Ukuran di dex v4 (terukur ulang, bukan kutip B1)

`dexmap.py` pada dex v4 (identik dengan v3 sampai ke byte):

| | v3 (B1) | v4 (C2, ukur ini) |
|---|---|---|
| `androidx.compose.animation` kelas | 276 | **276** |
| Byte kode | 80.098 B | **80.098 B** |
| Byte kode dex total | 4.009.140 B | 4.018.530 B |
| Dex terkompresi total | 6.562.603 B | **6.528.241 B** |
| Rasio dex terkompresi / byte kode | 1,637 | **1,625** |
| **Estimasi kontribusi animation ke dex terkompresi** | ~131.000 B | **~130.100 B (127,1 KB)** |

Rincian sub-paket (type_ids dex v4): `animation.core` = 181 tipe,
paket `animation` root (`AnimatedContent`, `AnimatedVisibility`,
`EnterTransition`, dsb.) = 96 tipe; total 277 type_ids vs 276
class_defs (selisih 1 = tipe dirujuk tanpa class_def sendiri).

Pangsa: 2,0% byte kode dex; 1,99% dex terkompresi; **1,17% APK arm64**.
Hemat maksimum teoretis bila seluruh paket hilang: **~130 KB dari
APK 11,1 MB** — kecil, dan (§5) tidak bisa dicapai tanpa rewrite.

## 2. Pemakaian oleh kode aplikasi: NOL (grep seluruh `app/src`)

Perintah (dijalankan di worktree, base 48da0bd, 74 file `.kt`):

```
grep -rn "androidx\.compose\.animation" app/src --include="*.kt"            # 0
grep -rniE "AnimatedContent|AnimatedVisibility|animate[A-Za-z]+AsState
  |rememberInfiniteTransition|updateTransition|Crossfade|animateContentSize
  |Animatable|TweenSpec|spring\(|keyframes\(" app/src/main app/src/test
  --include="*.kt" | grep -v uniffi                                        # 0
grep -rn "animation" app/build.gradle.kts build.gradle.kts
  settings.gradle.kts gradle.properties                                     # 0
```

Satu-satunya hit "animation" di seluruh `app/src` adalah komentar
bahasa Inggris di file hasil generate UniFFI
(`musictoday_core.kt:1411`, kata "concurrent" — false positive grep
kasar sebelumnya, bukan API animasi). Tidak ada `import
androidx.compose.animation.*` di main **maupun test**. Tidak ada
`libs.versions.toml` (tidak ada version catalog). Ini mengonfirmasi
temuan B1 §5: aplikasi memakai **0 API animasi**.

## 3. Tidak ada artefak langsung untuk dihapus

`app/build.gradle.kts` **tidak mendeklarasikan satu pun** artefak
`androidx.compose.animation:*` (tidak ada `animation`,
`animation-core`, `animation-graphics`, dsb.). Yang dideklarasikan
hanya BOM `compose-bom:2024.12.01` + `ui`, `material3`,
`activity-compose`, `navigation-compose`, `lifecycle-*-compose`,
`coil-compose`. Jadi tidak ada baris `implementation(...)` yang bisa
dihapus — `animation` masuk **hanya sebagai transitif**.

## 4. Siapa yang menarik `animation` — bukti POM (Maven Google, live)

POM resmi yang diunduh 2026-12-22 (versi persis yang dipakai build):

| Artefak pemakai | Dep. `androidx.compose.animation:animation` |
|---|---|
| `navigation-compose:2.8.4` | **compile, non-optional** |
| `foundation:1.7.5` | **runtime, non-optional** |
| `material3:1.3.1` | tidak langsung — tapi menarik `foundation` (runtime) |

Koreksi atas asumsi B1 §5: B1 menulis animation "ditarik NavHost".
Itu benar tapi **tidak lengkap** — `foundation` juga menariknya, dan
`foundation` dipakai di mana-mana (`Column`/`Row`/`LazyColumn`/
`clickable`, dst.). Akibatnya: **mengganti NavHost dengan navigasi
manual pun TIDAK membuang `animation`** — `foundation` tetap
menariknya. Jalur (b) B1 sudah gugur sebelum menyentuh risiko
navigasi.

## 5. Bukti dex: 103 kelas di luar `animation` mereferensikannya

`dexxref.py` (baru, komit ini) mem-parsing kedua dex v4 dan mencari
referensi ke tipe `androidx.compose.animation.*` — struktural
(superclass/interface/field/signature method) + kode (decode
instruksi Dalvik: invoke/field/type refs). Validasi decode:
`classes.dex` 55.637 method berkode, **30 mismatch (0,05%)**;
`classes2.dex` 12.464 method, **0 mismatch**. Mismatch 30 itu
kemungkinan payload switch/polymorphic edge case; tidak memengaruhi
kesimpulan (103 kelas pemakai vs 30 method yang gagal decode).

Pemakai per paket (gabungan kedua dex, 103 kelas, 46 kelas animation
berbeda dirujuk):

| Paket pemakai | Kelas | Contoh pemakai |
|---|---|---|
| `androidx.navigation.compose` | 17 | `NavHostKt$NavHost$23/24/28`, `ComposableSingletons$ComposeNavigatorKt` |
| `androidx.compose.foundation.gestures` | 13 | fling/scroll — `animation-core` (decay/spline) |
| `androidx.compose.foundation.lazy.layout` | 13 | `LazyLayout` — animasi scroll |
| `androidx.compose.material3` | 11 | komponen M3 (indikator/elevasi) |
| `com.musictoday.ui.navigation` | 10 | `NavGraphKt$MusicTodayNavGraph$1$1$*` — lambda `composable()` ber-receiver `AnimatedContentScope` |
| `androidx.compose.material.ripple` | 9 | `RippleAnimation$fadeIn/fadeOut` |
| `androidx.compose.material3.internal` | 8 | `TextFieldImplKt$TextFieldTransitionScope$*` |
| `androidx.compose.foundation.text.selection` | 6 | `rememberAnimatedMagnifierPosition` |
| `androidx.compose.foundation.lazy` | 3 | `LazyListState` |
| `androidx.compose.foundation` (+`.text`, `.text.input.internal`) | 5 | `MutatorMutex`, `TextFieldCursorKt` (kedip kursor) |
| `androidx.compose.runtime`, `.snapshots`, `.ui`, `.ui.graphics.colorspace`, `.ui.text.input` | 5 | referensi internal framework |
| `androidx.media3.*`, `kotlinx.coroutines.flow` | 2 | **outlier 1 kelas masing-masing** — hampir pasti artefak decode/sintetik R8 (`Cea708Decoder$CueInfoBuilder → VectorizedKeyframesSpec`; `StateFlowSlot → MutatorMutex$$ExternalSyntheticBackportWithForwarding0`); dicatat, tidak dihitung sebagai bukti |

Dua hal penting dari tabel ini:

1. **Kode aplikasi sendiri ikut mereferensikan animation.**
   10 kelas `NavGraphKt$…` — lambda tiap `composable()` di
   `NavGraph.kt` (10 destinasi) ber-receiver `AnimatedContentScope`,
   jadi bertipe animation meski tak ada API animasi yang dipanggil.
   `enterTransition = { EnterTransition.None }` **tidak** menghapus
   referensi ini (receiver lambda tetap `AnimatedContentScope`;
   `AnimatedContent` tetap dirujuk statis oleh `NavHost`).
2. **`animation-core` pun load-bearing.** Gestur fling, scroll
   `LazyList`, ripple, dan kedip kursor text field semuanya memakai
   `animation-core` (181 dari 277 tipe). Menghapus `animation`
   berarti menghapus juga fondasi interaksi scroll/ripple/kursor —
   bukan "animasi hiasan" yang bisa dicopot.

## 6. Tiga jalur penghapusan — semuanya ditolak, dengan alasan

| Jalur | Hasil | Alasan penolakan |
|---|---|---|
| (a) `exclude group: "androidx.compose.animation"` di Gradle untuk `navigation-compose`/`foundation` | Crash runtime | `NavHost`, `foundation.gestures`, `ripple`, `TextField` memanggil kelas animation saat jalan → `NoClassDefFoundError`. Ini persis kategori "berisiko crash" yang dilarang mandat; v4 sedang crash saat dibuka tanpa logcat — menambah sumber crash baru tidak dapat dipertanggungjawabkan. |
| (b) NavHost → navigasi manual (state + `when`), lalu harap R8 membuang `animation` | Hemat ≈ 0 KB, perilaku berubah | §4: `foundation` tetap menarik `animation`. §5: `foundation`/`material3`/`ripple` tetap mereferensikannya, jadi R8 tetap mempertahankannya. Yang hilang hanya transisi antar-tab + 10 destinasi `NavGraph` (argumen rute, `viewModel()` per destinasi, `navigateToItem`) harus ditulis ulang — rewrite navigasi demi hemat yang terbukti nol. |
| (c) `NavHost(enterTransition = { EnterTransition.None }, …)` | Hemat tidak terbukti (kemungkinan 0 KB), perilaku berubah | Transisi default antar-tab hilang, tapi §5 butir 1: referensi `AnimatedContentScope`/`AnimatedContent` tetap ada secara statis, jadi R8 kemungkinan besar **tidak** membuang apa pun. Perubahan perilaku tanpa penghematan terukur. |

Tidak ada jalur (d): tidak ada dependensi langsung (§3), tidak ada
pemakaian satu-tempat yang bisa diganti alternatif tanpa dependensi
(§2: pemakaiannya nol di app, semua pemakai adalah framework
`foundation`/`navigation`/`material3` sendiri — tidak ada "satu
tempat" di kode aplikasi).

## 7. Yang TIDAK dilakukan — dan kenapa

- `app/build.gradle.kts`: **tidak diubah** (tidak ada baris untuk dihapus).
- `NavGraph.kt` / navigasi: **tidak disentuh** (10 destinasi, wiring
  ViewModel + argumen rute; rewrite = risiko regresi navigasi).
- `proguard-rules.pro`: **tidak diubah** (R8 full mode sudah membuang
  semua yang tak terjangkau — buktinya §5: yang tersisa adalah yang
  terjangkau; aturan `-assumenosideeffects`/keep-negatif pada kelas
  framework berisiko runtime, cf. B1 §5 P3).
- Rust: **tidak disentuh** → `cargo test` tidak dijalankan (tidak ada
  yang berubah di Rust; aturan "jalankan bila sentuh Rust" tidak
  terpicu).
- Tidak ada push; komit lokal di `wave/c2` saja.

## 8. Angka akhir (jujur)

- Hemat yang **terukur dari dex v4**: 0 KB — tidak ada yang dihapus.
- Hemat **teoretis maksimum** bila seluruh paket `animation` hilang:
  ~130 KB (127,1 KB) dex terkompresi, 1,17% APK arm64 — **tidak
  tercapai** dengan cara apa pun yang aman (§6).
- Angka akhir APK hanya bisa terbukti lewat CI sesudah ada perubahan
  build; karena tidak ada perubahan, tidak ada klaim CI yang dibuat.

## 9. Bila nanti tetap mau mengejar 130 KB ini

Syaratnya bukan "hapus dependensi" melainkan **keluar dari
`foundation` Compose** (tulis UI tanpa `foundation`/`material3`/
`navigation-compose`) — rewrite total UI, bukan trim. Itu keputusan
arsitektur + produk, bukan tugas trim; dan wajib didahului logcat
crash v4 (saat ini crash on launch belum terdiagnosis — menambah
rewrite UI di atas crash yang belum jelas adalah urutan kerja yang
salah). Rekomendasi: **tutup C2 sebagai "tidak ada yang aman
dihapus"; jangan buka ulang tanpa keputusan arsitektur.**

## 10. File komit ini

- `docs/analysis/C2-ANIMATION-TRIM-2026-12-22.md` (laporan ini)
- `docs/analysis/tools/dexxref.py` (alat xref DEX; reproduksi:
  `unzip -o app-arm64-v8a-debug.apk classes.dex classes2.dex` lalu
  `python3 docs/analysis/tools/dexxref.py classes.dex classes2.dex`)
- `docs/ledger-wave/c2.md` (fragmen ledger)

Reproduksi angka §1: `python3 docs/analysis/tools/dexmap.py
classes.dex classes2.dex` di direktori berisi dex hasil unzip APK v4.
