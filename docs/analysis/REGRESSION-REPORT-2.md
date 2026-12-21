# Laporan Regression Test — Putaran 2 (Worker Q2)

| Field | Nilai |
|---|---|
| Worker | Q2 — Regression tester |
| Tanggal/waktu | 2026-12-21 02:00–02:10 WIB (19:00–19:10 UTC) |
| Repo | `~/workspace/musictoday-rebuild` |
| Branch | `plan/rebuild-2026-12-20` |
| HEAD | `4126baf9fb7f23c99998e66b62c3fdad606eef43` |
| Toolchain | cargo 1.100.1 (3acc79c0c 2026-11-05), rustc via `~/.cargo/bin` |
| Baseline pembanding | 115 passed / 0 failed / 18 ignored (Rust), clippy 0 warning, fmt bersih |

> **Batasan yang dipatuhi:** Gradle/gradlew TIDAK dijalankan dalam bentuk apa pun, tidak diminta approval-nya, tidak didiagnosis. Tidak ada kode yang diubah. Tidak ada file lain yang ditulis/diubah kecuali laporan ini. Tidak ada commit. `~/workspace/ai-animation-factory` tidak disentuh. Tidak ada secret/password/keystore yang ditulis.

> **Catatan working tree:** saat pengujian berjalan, `git status` menunjukkan perubahan uncommitted dari worker lain (README.md, docs/ARCHITECTURE.md, docs/PERF-BUDGET.md, docs/RELEASE.md, scripts/run-gradle-gate.sh, plus file-file baru docs/GRADLE-GATE-LOG.md, docs/TEAM-50.md, docs/analysis/*). Semua itu dibiarkan apa adanya; hasil di bawah ini adalah hasil terhadap isi working tree tersebut pada HEAD 4126baf, bukan terhadap HEAD murni.

## Ringkasan eksekutif

| Pemeriksaan | Hasil | vs Baseline |
|---|---|---|
| `cargo test` (non-live) | **115 passed / 0 failed / 18 ignored** | **TIDAK ADA PERUBAHAN — sama persis** |
| `cargo test -- --ignored` (tes live) | **14 passed / 4 failed / 0 ignored** (dari 18 tes ignored) | **REGRESI LIVE — 4 gagal** |
| `cargo clippy --all-targets` | **0 warning** | Tidak ada perubahan |
| `cargo fmt --check` | **Bersih (exit 0)** | Tidak ada perubahan |
| Kotlin `@Test` | **353 anotasi @Test di 23 file, 0 dieksekusi** (dihitung statis via grep; Gradle tidak dijalankan) | Tidak ada perubahan (tetap terblokir Gradle) |

**Verdict: Rust core non-live MASIH HIJAU penuh (115/0/18, identik dengan baseline). Namun 4 dari 18 tes live GAGAL — 3 di antaranya adalah kegagalan parsing audio ytapi yang sama (`invalid type: null, expected u32`), sudah terverifikasi akar penyebabnya di payload live (lihat §2.1). 1 kegagalan sisanya adalah `LOGIN_REQUIRED` jalur lokal, yang sudah diputuskan sebagai limitasi yang diterima (ruling F2, 2026-12-21 00:18 WIB).**

---

## 1. `cargo test` penuh (non-live)

Perintah: `cd core && cargo test` (durasi ~19 detik). Semua 18 target uji (16 file integration test + lib unittests + doc-tests) berstatus `ok`, tanpa satu pun `FAILED`.

| # | Suite (target) | Passed | Failed | Ignored | Durasi |
|---|---|---|---|---|---|
| 1 | unittests `src/lib.rs` | 0 | 0 | 0 | 0.00s |
| 2 | `tests/api_parsing.rs` | 26 | 0 | 0 | 0.02s |
| 3 | `tests/bridge.rs` | 14 | 0 | 6 | 0.14s |
| 4 | `tests/bridge_cache.rs` | 2 | 0 | 1 | 0.12s |
| 5 | `tests/cache.rs` | 6 | 0 | 0 | 0.04s |
| 6 | `tests/edge_cases.rs` | 18 | 0 | 0 | 10.07s |
| 7 | `tests/fallback_flag.rs` | 2 | 0 | 0 | 0.24s |
| 8 | `tests/live_api.rs` | 0 | 0 | 2 | 0.00s |
| 9 | `tests/live_filters.rs` | 0 | 0 | 4 | 0.00s |
| 10 | `tests/local_fallback.rs` | 5 | 0 | 4 | 0.03s |
| 11 | `tests/operation_deadline.rs` | 4 | 0 | 0 | 3.18s |
| 12 | `tests/regression_r2.rs` | 14 | 0 | 0 | 0.24s |
| 13 | `tests/response_size_limit.rs` | 6 | 0 | 0 | 0.79s |
| 14 | `tests/retry.rs` | 4 | 0 | 0 | 0.28s |
| 15 | `tests/search_cache.rs` | 5 | 0 | 1 | 0.27s |
| 16 | `tests/security_url_validation.rs` | 5 | 0 | 0 | 0.00s |
| 17 | `tests/success_flag.rs` | 4 | 0 | 0 | 0.21s |
| 18 | Doc-tests `musictoday_core` | 0 | 0 | 0 | 0.00s |
| | **TOTAL** | **115** | **0** | **18** | |

**Perbandingan dengan baseline 115/0/18: tidak ada perubahan apa pun — jumlah passed, failed, dan ignored identik per total.** (Per-suite baseline sebelumnya tidak tercatat di tugas ini, jadi perbandingan per-suite terhadap baseline lama tidak dapat dibuat; yang dapat dipastikan adalah totalnya identik.)

Catatan: suite `tests/regression_r2.rs` (14 passed) hadir di run ini — sesuai namanya ini adalah suite regresi putaran 2, dan seluruh isinya lolos.

---

## 2. `cargo test -- --ignored` (tes live, melawan ytapi asli)

### 2.1 Cara run & catatan fail-fast

- Run pertama (`cargo test -- --ignored`, tanpa flag tambahan) **berhenti setelah suite `bridge.rs` gagal** — perilaku default cargo adalah fail-fast antar target uji. Hasil parsial saat itu: 4 passed / 2 failed.
- Untuk mendapatkan gambaran lengkap, run diulang dengan **`cargo test --no-fail-fast -- --ignored`** (masih murni `cargo test`, bukan Gradle). Run lengkap ini memakan **~315 detik**, hampir seluruhnya karena satu tes TTL di `search_cache.rs` yang memang menunggu TTL 300 detik penuh (`finished in 301.14s`).
- **Hasil lengkap: 14 passed / 4 failed / 0 ignored** dari 18 tes live. Tiga target gagal: `bridge` (2), `live_api` (1), `local_fallback` (1).

### 2.2 Tes live yang LULUS (14)

| Suite | Lulus | Nama tes |
|---|---|---|
| `bridge.rs` | 4 | `live_bridge_audio_invalid_id_is_api_error`, `live_bridge_explore_and_charts`, `live_bridge_home_and_search`, `live_bridge_song_lyrics_download` |
| `bridge_cache.rs` | 1 | (1 tes live cache; nama tidak dicatat di ringkasan grep — lulus) |
| `live_api.rs` | 1 | (1 dari 2 tes live_api lulus) |
| `live_filters.rs` | 4 | seluruh 4 tes live filter lulus |
| `local_fallback.rs` | 3 | 3 dari 4 tes live lokal lulus |
| `search_cache.rs` | 1 | tes TTL 300 detik (menunggu penuh, lalu lulus) |

Home, search, filter, lyrics, download, dan explore melawan ytapi live **masih berfungsi**. Yang rusak spesifik adalah **audio**.

### 2.3 Tes live yang GAGAL (4) — dicatat apa adanya, tanpa ditutupi

#### Gagal 1 — `live_bridge_audio_returns_fresh_stream`
- Lokasi: `tests/bridge.rs:183`
- Pesan error:
  ```
  called `Result::unwrap()` on an `Err` value: Json("invalid type: null, expected u32")
  ```
- Jalur: `MusicToday::audio("BLQPNaBklGA")` → `parse_audio` gagal.

#### Gagal 2 — `live_bridge_audio_carries_fetch_time`
- Lokasi: `tests/bridge.rs:196`
- Pesan error: **identik** — `Json("invalid type: null, expected u32")`
- Jalur: sama, `audio("BLQPNaBklGA")` (tes ini memverifikasi bug M1: `fetched_at_unix` harus > 0 — tidak pernah sampai ke assertion itu karena parsing sudah gagal duluan).

#### Gagal 3 — `live_home_search_audio_lyrics`
- Lokasi: `tests/live_api.rs:19`
- Pesan error:
  ```
  called `Result::unwrap()` on an `Err` value: Json(Error("invalid type: null, expected u32", line: 0, column: 0))
  ```
- Jalur: sama, pemanggilan audio live di dalam tes gabungan home/search/audio/lyrics. Home dan search di tes ini sempat jalan (gagalnya di langkah audio).

#### Gagal 4 — `live_local_home_search_audio`
- Lokasi: `tests/local_fallback.rs:131`
- Pesan error:
  ```
  called `Result::unwrap()` on an `Err` value: Api(ApiError { message: "player: LOGIN_REQUIRED: Sign in to confirm you're not a bot", status: 0 })
  ```
- Jalur: jalur **Lokal** (Innertube langsung), bukan ytapi. Ini **BUKAN** kegagalan baru: sudah diputuskan sebagai limitasi yang diterima pada ruling F2 (2026-12-21 00:18 WIB — "Local audio failing live (LOGIN_REQUIRED) is an accepted limitation, not to be fixed now"). Dicatat di sini demi kelengkapan, bukan sebagai regresi baru.

### 2.4 Verifikasi laporan "3 gagal live audio ytapi: null di field u32"

**TERKONFIRMASI — laporan worker lain itu benar, dan akar penyebabnya sudah ditemukan.**

Verifikasi dilakukan dengan memanggil langsung endpoint yang sama seperti kode (`GET https://ytapi.apime.cyou/api/music/audio?id=BLQPNaBklGA`, HTTP 200, 1335 byte, `success: true`, lagu "Negoro Angin" — Denny Caknan). Isi payload live saat ini:

```json
"best": {
  "itag": null,
  "mimeType": "audio/mp3",
  "codecs": null,
  "bitrate": 320000,
  "averageBitrate": null,
  "quality": null,
  "audioQuality": "AUDIO_QUALITY_HIGH",
  "audioSampleRate": null,
  "audioChannels": null,
  "qualityLabel": "MP3 · 320 kbps",
  "width": null, "height": null, "fps": null,
  "contentLength": 12520000,
  "approxDurationMs": 313000,
  "url": "https://www.snapyt.app/wp-admin/admin-ajax.php?action=snapyt_force_download&...&tg=251&mp3=320"
}
```

- `"itag": null` muncul di **`best` maupun di `audio[0]`** (satu-satunya entri format audio).
- Di Rust, satu-satunya field `u32` non-optional di jalur parsing audio adalah **`AudioFormat.itag: u32`** (`core/src/models.rs:115`). Field `u32` lain semuanya `Option<u32>` (`width`, `height`, `bitrate_kbps`, dsb.), dan `expires_in_seconds` bertipe `u64`. Jadi error `invalid type: null, expected u32` **hampir pasti berasal dari `itag: null`** — serde menolak `null` untuk `u32` wajib.
- Ini adalah **perubahan kontrak di sisi server ytapi**, bukan regresi logika di kode Rust: sample/mock lokal (`tests/bridge.rs:53`) masih mengasumsikan `itag == 251`, sementara server sekarang menyajikan audio sebagai **MP3 320 kbps hasil transcode (via proxy snapyt.app)**, bukan lagi format itag 251 asli YouTube — `itag` tidak lagi dikirim sama sekali (null), dan URL stream-nya pun bukan lagi `googlevideo.com` melainkan `snapyt.app/...admin-ajax.php...`.
- Konsekuensi: **`MusicToday::audio()` gagal total untuk lagu live saat ini** — bukan sekadar metadata, melainkan seluruh pengambilan stream audio via ytapi. (Fallback Lokal bukan penyelamat di sini: error `Json` dari parsing bukan error yang memenuhi syarat fallback, dan jalur Lokal sendiri sedang `LOGIN_REQUIRED` — lihat Gagal 4.)

**Yang TIDAK saya lakukan:** saya tidak mengubah `itag` menjadi `Option<u32>` atau menambahkan `#[serde(default)]` — tugas ini melarang mengubah kode. Perbaikan menjadi wewenang koordinator / agen fix. Opsi perbaikan yang paling wajar (untuk diputuskan koordinator, bukan dieksekusi di sini): jadikan `itag` `Option<u32>` (atau beri default), dan sesuaikan assertion/contoh yang mengasumsikan `itag == 251` karena server tidak lagi menjamin nilai itu.

---

## 3. `cargo clippy --all-targets`

- Run pertama: `Finished` dalam 1.60s — dicurigai hasil cache (tidak ada kompilasi ulang), jadi diulang dengan sengaja membatalkan cache secara aman: `touch src/lib.rs` (hanya mengubah mtime, **isi file tidak berubah** — diverifikasi `git status`/`git diff` pada `core/` tetap kosong setelahnya).
- Run segar: `Checking musictoday-core v0.1.0`, selesai 2.70s.
- **Hasil: 0 warning, 0 error** (grep `warning`/`error[` pada output clippy kosong). Sesuai baseline (0 warning).

## 4. `cargo fmt --check`

- **Hasil: bersih, exit code 0.** Tidak ada file yang perlu diformat ulang. Sesuai baseline.

---

## 5. Kotlin — status (tanpa Gradle, sesuai larangan)

- Dihitung statis (grep, tanpa menjalankan build): **353 anotasi `@Test` di 23 file** (`app/src/test`, `app/src/androidTest`).
- **0 dieksekusi** — Gradle tidak dijalankan sama sekali dalam tugas ini, sehingga status "353 @Test, 0 dieksekusi" **tidak berubah** dan tidak dapat diverifikasi/diperbaiki dari sisi ini.
- Gate Kotlin (tes + APK build pertama) tetap menunggu keputusan/approval Malik di luar kewenangan worker ini.

---

## 6. Perbandingan baseline — tabel akhir

| Metrik | Baseline (diklaim) | Hasil putaran ini | Perubahan |
|---|---|---|---|
| `cargo test` passed | 115 | 115 | — |
| `cargo test` failed | 0 | 0 | — |
| `cargo test` ignored | 18 | 18 | — |
| Tes live passed | (tidak tercatat di baseline) | 14 dari 18 | — |
| Tes live failed | (tidak tercatat; laporan worker lain: 3 gagal audio) | **4** (3× `itag: null` u32 + 1× `LOGIN_REQUIRED` lokal) | **Laporan 3 gagal audio TERKONFIRMASI + 1 gagal lokal yang sudah diterima (F2)** |
| Clippy warnings | 0 | 0 | — |
| `fmt --check` | bersih | bersih (exit 0) | — |
| Kotlin `@Test` dieksekusi | 0 dari 353 | 0 dari 353 | — |

## 7. Kesimpulan & tindak lanjut yang disarankan

1. **Rust core non-live tetap hijau penuh** — tidak ada regresi dari sisi unit/integration test offline. Klaim "cargo test 115/0/18, clippy 0 warning, fmt bersih" **masih akurat untuk run non-live**.
2. **Regresi live nyata dan terverifikasi: audio ytapi rusak di sisi parsing** (`itag: null` vs `AudioFormat.itag: u32` wajib). Ini memutus pengambilan stream audio live — dampaknya setara pemutaran tidak bisa jalan via jalur primer. Perlu agen fix (bukan regression tester) untuk memutuskan penanganan `itag` null dan menyesuaikan ekspektasi itag 251.
3. **Gagal live ke-4 (`LOGIN_REQUIRED` lokal) adalah limitasi yang sudah diterima (F2)** — bukan untuk diperbaiki sekarang; hanya dicatat agar angka 4 gagal tidak disalahartikan sebagai 4 regresi baru.
4. **Kotlin tetap 0/353 dieksekusi** — gate Gradle masih menjadi satu-satunya penghambat verifikasi sisi Kotlin/APK; tidak ada kemajuan yang bisa dilaporkan dari worker ini.
5. **Tidak ada perubahan kode yang dibuat oleh worker ini.** Satu-satunya file yang ditulis adalah laporan ini.

## 8. Jejak perintah (untuk audit)

```sh
export PATH="$HOME/.cargo/bin:$PATH"
cd ~/workspace/musictoday-rebuild/core
cargo test                                        # 115 passed / 0 failed / 18 ignored
cargo test -- --ignored                           # fail-fast: berhenti setelah bridge (4 passed / 2 failed)
cargo test --no-fail-fast -- --ignored            # lengkap: 14 passed / 4 failed (~315 dtk, didominasi TTL 300 dtk)
cargo clippy --all-targets                        # 0 warning (diulang segar setelah `touch src/lib.rs`)
cargo fmt --check                                 # exit 0
curl -s "https://ytapi.apime.cyou/api/music/audio?id=BLQPNaBklGA"   # verifikasi payload live
grep -rn "@Test" app/src/test app/src/androidTest | wc -l            # 353 (statis, tanpa Gradle)
```

Log mentah run (ephemeral, di `/tmp`, bukan bagian repo): `/tmp/q2-cargo-test.log`, `/tmp/q2-cargo-test-ignored.log`, `/tmp/q2-cargo-test-ignored2.log`, `/tmp/q2-clippy.log`, `/tmp/q2-clippy-fresh.log`, `/tmp/q2-audio-live.json`.
