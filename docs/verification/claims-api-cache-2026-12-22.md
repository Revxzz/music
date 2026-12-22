# Verifikasi Klaim Lama — API ytapi / Fallback / Cache (Worker G1)

- **Tanggal:** 2026-12-22 (~12:41–13:05 WIB)
- **Worker:** G1 (paket verifikasi klaim lama), gelombang 50 agent rebuild MusicToday
- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`
- **HEAD jangkar:** `d3372b8` ("B10: audit ukuran APK kode aplikasi + resources (APK v3)")
-- **Metode:** baca `~/workspace/custom-skills/verify-delegated-claims/SKILL.md`;
  kumpulkan klaim dari `LEDGER.md` + `docs/API-CONTRACT.md` +
  `docs/API-OWN-DESIGN.md` + `docs/analysis/RUST-CACHE-FALLBACK-REVIEW.md` +
  `docs/analysis/FALLBACK-F2-LIMITATIONS.md` +
  `docs/analysis/FALLBACK-VERIFY-PLAN.md` +
  `docs/analysis/RUST-API-REPROBE.md`; periksa satu per satu terhadap kode
  HEAD; jalankan sendiri `cargo test` (offline + live `-- --ignored`) di
  worktree terisolasi pada HEAD yang sama (bukan di tree kerja bersama,
  karena tree itu dimutasi worker lain selama verifikasi berjalan).
- **CI run #15 TIDAK disentuh.** Kompilasi Kotlin HANYA bisa dibuktikan CI
  (Gradle rusak di VM ini — socket Java→Java loopback rusak, temuan
  2026-12-21 03:15 WIB); semua klaim sisi Kotlin di bawah ini maksimal L1
  di sini, jujur dinyatakan begitu.

## Tangga bukti (skill verify-delegated-claims)

- **L1 tertulis** — kode/teks ada di file. Tidak membuktikan ia jalan.
- **L2 terkompilasi** — build/typecheck/lint lolos pada tree saat ini.
- **L3 tereksekusi** — tes/perintah dijalankan sendiri dan lolos; perintah
  + hitungan dicantumkan.
- **L4 terhubung (wired)** — jalur produksi benar-benar mencapai perubahan
  itu; bila tidak ada pemanggil produksi, itu kode mati, bukan perbaikan.

## Hasil eksekusi yang dijalankan sendiri (bukan klaim worker lain)

Perintah (di worktree `~/workspace/.verify-head`, HEAD `d3372b8`,
`CARGO_TARGET_DIR=~/workspace/.verify-head-target`):

```
cargo test --manifest-path core/Cargo.toml
# exit 0 → 142 passed, 0 failed, 20 ignored

cargo test --manifest-path core/Cargo.toml -- --ignored   (live, ke server nyata)
# exit 101 → 19 live passed, 1 live FAILED:
#   live_fallback_search_and_audio_when_ytapi_dead — kaki audio, LOGIN_REQUIRED
#   (kegagalan yang DIDOKUMENTASIKAN sebagai keterbatasan F2 yang diterima,
#   bukan regresi; kaki search dalam tes yang sama LOLOS)
```

Per-suite offline (dijumlah dari `test result` tiap suite):
api_parsing 29, bridge 14 (+6 ignored), bridge_cache 4 (+1 ignored),
cache 7, edge_cases 18, fallback_flag 2, local_fallback 5 (+4 ignored),
operation_deadline 4, regression_r2 14, response_size_limit 6, retry 4,
search_cache 5 (+1 ignored), security_url_validation 5, success_flag 4,
audio_snapyt 6, audio_snapyt_client 5, api_domain_switch 1 (+2 ignored),
domain_switch_loopback 4, fallback_domain 5. Total **142/0/20**.

Per-suite live (`-- --ignored`): api_domain_switch 2/2, bridge 6/6,
bridge_cache 1/1, live_api 2/2, live_filters 4/4, local_fallback 3/4
(1 gagal = audio Lokal LOGIN_REQUIRED, lihat atas).

**Koreksi angka LEDGER:** klaim "cargo test 136/0/20" di LEDGER sudah
KEDALUWARSA — HEAD saat ini 142/0/20. Selisih +6 adalah tes baru yang
mendarat setelah angka 136 dicatat (domain switch, audio_snapyt_client,
fallback_domain, +3 tes C11). Angka-angka lama lain ("52 passed" Task 8,
"93 passed" tim 25, "104/115 passed") juga kedaluwarsa sebagai hitungan,
substansinya tetap diperiksa di bawah.

**Catatan tree bergerak:** selama verifikasi, HEAD maju `ddfdd51` →
`889c01f` → `d3372b8`; commit `48aadaa` (C11, perbaikan racun cache,
worker lain) mendarat di tengah jalan. Semua grade di bawah memakai HEAD
`d3372b8` kecuali dinyatakan lain. Perubahan kotor (uncommitted) milik
worker lain yang sempat terlihat di tree kerja (perbaikan C11 sebelum
di-commit) TIDAK saya sentuh, TIDAK saya komit, dan TIDAK dihitung
sebagai selesai sebelum commit-nya ada.

## Ringkasan

- **Terverifikasi (L3/L4): 13 klaim** — base URL + live, fallback
  home/search (mock + live), search TTL 300, TTL home 3600, audio tidak
  di-cache, cap cache 10 MB + eviksi, F1 Rust (`new_with_cache`), F5
  reset flag, F7 deadline, audio SnapYT (`itag: Option<u32>`), F2
  (keterbatasan audio Lokal live — direproduksi sendiri), wiring
  fallback sisi Rust, banner + `isFallbackActive` sisi Kotlin (kode).
- **Gagal / masih terbuka: 6 klaim** — RUST3 C1 (403/5xx ber-body JSON
  tidak memicu fallback), C2 (tabrakan kunci cache), M1 (cache hit tidak
  reset `fallback_active`), M3 (tidak ada `clear_fallback` di bridge),
  M7 (kunci cache `mood` tanpa `browse_id`), dan klaim "`.so` + binding
  sinkron dengan source" (`.so` kini STALE: 2 perubahan `core/src/`
  sejak rebuild terakhir).
- **Sudah diperbaiki sejak review RUST3: 1 celah** — C3 (cache rusak =
  gagal keras) DITUTUP commit `48aadaa` (C11, worker lain), L3.
- **Bukan klaim selesai (klarifikasi):** switching 3 tingkat
  (ytapi → API sendiri → Lokal) HANYA desain; tidak ada kode.
- **Dua kasus wiring mati di riwayat — putusan:** keduanya SUDAH
  diperbaiki di jalur normal (lihat §1–§2), dengan SATU celah tepi yang
  masih hidup di Kotlin (`PlaybackService.getEngine` bisa membuat
  instance `MusicToday` kedua — lihat klaim G-bawah).

## §1. Kasus wiring mati #1 — "fallback tidak pernah dipanggil"

**Putusan: SUDAH DIPERBAIKI (L4 sisi Rust, L1 sisi Kotlin).**

- `core/src/bridge.rs:57-60` — `MusicToday::new()` memanggil
  `YtapiClient::new()?.with_fallback()`.
- `core/src/bridge.rs:72-78` — `new_with_cache()` juga
  `.with_cache(...).with_fallback()`.
- `core/src/api.rs:78-84` — `fallback_eligible()`: `Network` ya;
  `Http(403 | 500..=599)` ya; sisanya tidak.
- `core/src/api.rs:351-358, 382-389, 415-421` — lengan fallback hanya di
  `home()`/`search()`/`audio()`; bila Lokal juga gagal,
  `fallback_err()` (api.rs:86-91) mengembalikan satu error yang menyebut
  kedua sumber, bukan panic.
- Bukti eksekusi (saya): `local_fallback.rs` 5/5 offline lolos;
  `fallback_flag.rs` 2/2 lolos; live `live_fallback_home_when_ytapi_dead`
  LOLOS, kaki search dari
  `live_fallback_search_and_audio_when_ytapi_dead` LOLOS (tes mencapai
  kaki audio, baris 157), `live_both_dead_returns_clear_error_not_panic`
  LOLOS. Pemanggil produksi: `MusicToday::new()`/`new_with_cache()`
  adalah satu-satunya konstruktor yang dipakai `MusicTodayApp` —
  rantai `bridge → YtapiClient::with_fallback → home/search/audio`
  utuh. **L4 (Rust).**
- Sisi Kotlin: `MusicTodayApp.onCreate()` memakai `sharedCore` tunggal
  dan menyuntikkannya ke `RustMusicRepository`/`RustAudioSource`/
  `RustDownloadUrlProvider` (`MusicTodayApp.kt:143-145`). **L1 di sini**
  (kode ada; kompilasi/eksekusi Kotlin hanya bisa dibuktikan CI —
  run #15 sedang jalan, tidak disentuh).

## §2. Kasus wiring mati #2 — "cache tidak terhubung"

**Putusan: SUDAH DIPERBAIKI (L3 sisi Rust, L1 sisi Kotlin).**

- `core/src/bridge.rs:72-78` — `new_with_cache(cache_dir)` memakai
  `FileCache::new(cache_dir)` (cap default 10 MB) + fallback ON.
- `app/src/main/java/com/musictoday/MusicTodayApp.kt:175-196`
  (`createSharedCore()`) — memakai `MusicToday.newWithCache(
  cacheDir.absolutePath)`; gagal → fallback `MusicToday()` tanpa cache
  + `Log.w`; bila itu pun gagal (Error JNA) → `null` → mode
  terdegradasi (perbaikan crash-on-launch `d55c116`, sudah commit).
- Bukti eksekusi (saya): `bridge_cache.rs`
  `home_second_call_served_from_cache` LOLOS — request ke-2 home
  dilayani cache (hitungan request server tetap 1); live
  `live_bridge_home_second_call_served_from_cache` LOLOS terhadap
  server nyata. Binding UniFFI `newWithCache` ada
  (`musictoday_core.kt:1910`, file 3.464 baris). **L3 (Rust).**
- Sisi Kotlin: klaim "cache home/search aktif di aplikasi" tetap **L1
  di sini** — kode `createSharedCore()` ada dan benar secara baca,
  tetapi aktivasi cache di aplikasi nyata (perangkat/CI) belum
  terbukti dari VM ini; butuh CI #15 (kompilasi) + run perangkat
  (perilaku). Jangan laporkan sebagai "terbukti aktif di aplikasi"
  sebelum itu.

## Tabel klaim satu per satu

| # | Klaim (sumber) | Grade | Bukti (file:baris + cara verifikasi) |
|---|---|---|---|
| A1 | Base URL `https://yt.apime.cyou` (pindah dari `ytapi.apime.cyou`, alias sama) — `docs/API-CONTRACT.md`, LEDGER | **L4** | `core/src/api.rs:16` `BASE_URL`; `YtapiClient::new()` → `with_base(BASE_URL)` (api.rs:95). Live (saya, HEAD d3372b8): home/search/song/audio/lyrics/download/explore/charts/moods semua OK ke domain itu — `live_api` 2/2, bridge live 6/6, `live_filters` 4/4, `api_domain_switch` 2/2. Tidak ada base URL lain di `app/src/main` (grep `ytapi.apime\|yt.apime` hanya kena `core/src`). |
| A2 | User-Agent browser wajib; tanpa API key/auth — `API-CONTRACT.md` | **L3** | `core/src/api.rs:17-18` `USER_AGENT` (Chrome Android); grep `api-key\|Authorization` di `core/src` bersih kecuali komentar "no API key". Live lolos = Cloudflare tidak menolak (bukti tak langsung, konsisten). |
| B1 | Task 8: `with_fallback()` + `with_local_client()` + `fallback_active()`; home/search/audio fallback ke Lokal bila ytapi gagal (eligible); keduanya gagal → error gabungan — LEDGER Task 8 | **L4** (home/search), **L3** (audio, mock) | Lihat §1. `core/src/local.rs:208,216,228` hanya `home/search/audio` — cakupan Task 8 tepat, tidak lebih. Live: home+search fallback LOLOS; audio fallback live GAGAL `LOGIN_REQUIRED` (lihat F2) — lengan fallback-nya bekerja (mencoba Lokal lalu membungkus error), yang gagal adalah isi respons Lokal, bukan wiring. |
| B2 | `fallback_active()` diekspos via UniFFI; `MusicRepository.isFallbackActive()` + `HomeViewModel.isFallbackActive` (StateFlow) + banner Home "Mode cadangan…" — LEDGER fix pass | **L3** (Rust) / **L1** (Kotlin) | Rust: `bridge.rs:83-85` `fallback_active()`; binding `musictoday_core.kt:1514,1769` (4 kemunculan `fallbackActive` incl. doc); tes `bridge_fallback_active_false_before_any_request` (`core/tests/bridge.rs:25`) LOLOS dalam suite saya. Kotlin: `MusicRepository.kt:259` `bridge.fallbackActive()`; `HomeViewModel.kt:54-55,131,155` dibaca tiap load (incl. catch); `HomeScreen.kt:130` teks banner. Kompilasi/eksekusi Kotlin: BELUM TERBUKTI di sini (Gradle rusak; CI #15). |
| B3 | F5: `clear_fallback()` pada tiap `get_json` sukses; flag false→true→false — LEDGER fix pass 2 Wave 1 | **L3** | `core/src/api.rs:283` `clear_fallback()` di jalur sukses `get_json_deadline`; `fallback_flag.rs` 2/2 LOLOS (saya). |
| B4 | F7: deadline total 30 dtk (umum) / 20 dtk (audio); error deadline TIDAK fallback-eligible — `API-CONTRACT.md`, LEDGER | **L3** | `core/src/api.rs:46-51` konstanta; `deadline_err()` api.rs:209-...; `operation_deadline.rs` 4/4 LOLOS (saya). |
| C1 | M7 BARU: search DI-CACHE, TTL 300 dtk, kunci per query+filter — LEDGER ruling 22:56 WIB | **L3** | `core/src/api.rs:27` `SEARCH_TTL_SECS = 300`; `search()` api.rs:379 kunci `search:<query>:<filter>`, `none` untuk filter kosong; `search_cache.rs` 5/5 LOLOS (saya). 1 tes ke-6 (`search_is_fetched_again_after_ttl_expires`) di-`ignore` manual — butuh TTL 300 dtk penuh, tidak bisa diuji cepat; dicatat, bukan disembunyikan. Ruling M7 LAMA ("search tanpa cache") sudah digantikan secara eksplisit di LEDGER — bukan klaim yang masih berlaku. |
| C2 | Home TTL 3600; explore/charts/album/artist/playlist/moods/mood TTL 3600 — RUST3 B1, LEDGER | **L3** | `core/src/api.rs:21` `CACHE_TTL_SECS = 3600`; pemakaian di `get_cached_q`/`get_cached_q_ttl` (home api.rs:363, explore 377, charts, album, artist, playlist, moods, mood); `bridge_cache.rs` 2nd-call-from-cache LOLOS. |
| C3 | Audio (dan download/song/lyrics) TIDAK di-cache — RUST3 B2 | **L3** | `audio()` api.rs:403-413 memakai `get_json_deadline` langsung ("Never cached: stream URLs expire"); `download()`/`song()`/`lyrics()` juga tanpa `get_cached*` (grep: hanya home/search/explore/charts/album/artist/playlist/moods/mood yang memanggilnya). Live `live_bridge_audio_returns_fresh_stream` + `live_bridge_audio_carries_fetch_time` LOLOS. |
| C4 | FileCache cap 10 MB + eviksi entri tertua (mtime); tulis gagal = best-effort — RUST3 B3 | **L3** | `core/src/cache.rs:12` `DEFAULT_MAX_BYTES = 10 MiB`; `put()` → `evict_if_needed()` (cache.rs:66-85); `core/tests/cache.rs` 7/7 LOLOS incl. `eviction_removes_oldest_when_over_limit` (saya). |
| C5 | Hasil fallback TIDAK ditulis ke cache — RUST3 B5 | **L3** | Lengan fallback `home/search/audio` mengembalikan hasil `LocalClient` langsung tanpa `cache.put` (api.rs:353-356, 385-388, 417-420); satu-satunya `put` di `get_cached_parsed` setelah parse primer sukses (api.rs:349-352). Suite hijau (saya); tidak ada tes khusus untuk properti ini — grade L3 bertumpu pada baca kode + suite, bukan tes negatif khusus. |
| C6 | Audio ytapi bentuk SnapYT: `best.itag` null → `Option<u32>`, MP3 320 kbps, expiry 3600 — LEDGER 2026-12-21, `API-CONTRACT.md` §Audio | **L4** | `core/src/models.rs:113-118` `pub itag: Option<u32>`; `audio_snapyt.rs` 6/6 + `audio_snapyt_client.rs` 5/5 LOLOS (saya); live `live_bridge_audio_*` 3/3 LOLOS ke server nyata (saya) — parser lolos bentuk SnapYT saat ini. |
| D1 | F2 (ruling Malik 2026-12-21 00:18 WIB): ytapi TETAP jalur utama; Lokal HANYA cadangan home/search; audio Lokal gagal live (`LOGIN_REQUIRED`) = keterbatasan yang DITERIMA, tidak diperbaiki — LEDGER | **L4** (fakta keterbatasan) | Direproduksi sendiri, 2x (HEAD 889c01f dan d3372b8): `live_fallback_search_and_audio_when_ytapi_dead` GAGAL di kaki audio dengan `ApiError { "ytapi tidak tersedia (network…); jalur Lokal juga gagal: API 0: player: LOGIN_REQUIRED: Sign in to confirm you're not a bot" }` — persis `fallback_err` + `parse_player_response` (`core/src/local.rs:860-...` menolak `playabilityStatus != OK`). `live_local_home_search_audio` LOLOS pada kedua run saya (intermiten — kadang lolos, kadang gagal — sesuai `FALLBACK-F2-LIMITATIONS.md` §2.2). Ruling-nya sendiri adalah keputusan Malik, bukan klaim kode; yang diverifikasi di sini adalah faktanya. |
| D2 | API sendiri sebagai cadangan — switching 3 tingkat ytapi → API sendiri → Lokal — `docs/API-OWN-DESIGN.md` | **BUKAN klaim selesai — hanya desain (L1 sebagai dokumen)** | Desain lengkap 308 baris ada (`docs/API-OWN-DESIGN.md` §4 rantai 3 tingkat; `scripts/gate0-ip-test.sh` ada). **Tidak ada kode implementasi:** grep `own_api\|ownapi\|api_sendiri` di `core/src` + `app/src/main` = 0 (hanya komentar "API sendiri" di `api.rs:188` yang merujuk desain). Gate 0 (tes IP VPS) BELUM dijalankan di VPS — `FALLBACK-VERIFY-PLAN.md:366` "Status: belum dijalankan; butuh keputusan/akses dari Malik", dan `API-OWN-IPTEST.md` hanya berisi baseline VM Muse. Jangan laporkan tier API-sendiri sebagai "selesai" — ia belum dibangun. |
| E1 | RUST3 C1 [BERAT]: 403/5xx ber-body JSON tidak memicu fallback — `RUST-CACHE-FALLBACK-REVIEW.md` §3 | **MASIH TERBUKA (klaim perbaikan: tidak ada; celah masih hidup)** | `core/src/api.rs:304-307`: status non-2xx → coba parse `ApiError` DULU; bila berhasil (dan `ApiError` memakai `#[serde(default)]` di kedua field — JSON object apa pun lolos parse), error jadi `Error::Api` dan status HTTP hilang; `fallback_eligible()` (api.rs:78-84) mengembalikan `false` untuk `Error::Api`. Tidak ada commit sejak review RUST3 (2026-12-21 02:00 WIB) yang menyentuh logika ini (`git log --since=2026-12-21 -- core/src/api.rs` kosong sebelum C11; C11 tidak menyentuh jalur ini). Bukti tes yang ada mengonfirmasi secara implisit: `fallback_flag.rs:25-27` sengaja memakai body 500 NON-JSON ("Non-JSON 500 body… which IS fallback-eligible") — tidak ada tes 403/5xx ber-body JSON. Perbaikan yang disarankan RUST3 (periksa status sebelum parse `ApiError`) BELUM dilakukan. |
| E2 | RUST3 C2 [SEDANG]: tabrakan kunci cache akibat sanitasi nama file — §3 | **MASIH TERBUKA** | `core/src/cache.rs:35-48` `path()`: semua karakter non-alnum (kecuali `-_`) → `_`. Maka `search:a b:none` dan `search:a_b:none` → file `search_a_b_none.json` yang sama — pengguna bisa menerima hasil cache dari query berbeda dalam TTL 300 dtk. Tidak ada perubahan sejak RUST3; tidak ada tes tabrakan (`cache.rs` hanya menguji sanitasi traversal). |
| E3 | RUST3 C3 [SEDANG]: entri cache rusak = gagal keras — §3 | **DITUTUP (L3) — oleh worker lain, commit `48aadaa`** | HEAD `d3372b8` berisi perbaikan C11: `get_cached_parsed()` (`core/src/api.rs:333-357`) — entri gagal parse dianggap miss, di-`invalidate()`, lalu jaringan dicoba; hanya badan yang lolos parse yang disimpan. `FileCache::invalidate()` baru (`cache.rs:62-...`). Tes baru 3/3 LOLOS dalam run saya: `corrupt_cache_entry_is_treated_as_miss`, `wrong_shape_cache_entry_is_treated_as_miss`, `invalidate_removes_entry_and_missing_key_is_fine`. Sisa: `put()` masih `fs::write` non-atomik (cache.rs:77) — sumber racun belum dihilangkan, hanya dampaknya yang dijinakkan. Bukan temuan saya; saya hanya memverifikasi. |
| E4 | RUST3 M1: cache hit tidak me-reset `fallback_active` — §2 | **MASIH TERBUKA** | `get_cached_parsed()` (api.rs:340-347): cache hit valid → `return Ok(parsed)` tanpa `clear_fallback()`. Skenario RUST3 masih berlaku: request terakhir via Lokal (flag `true`), lalu `home()` dari cache ytapi — banner "mode cadangan" tetap menyala padahal data dari ytapi. Dampak kosmetik (indikator UI), perlu keputusan (F5 menulis "tiap request ytapi yang sukses"; cache hit bukan request). |
| E5 | RUST3 M3: tidak ada `clear_fallback` manual di bridge — §2 | **MASIH TERBUKA** | `grep clear_fallback core/src/bridge.rs` = 0 kemunculan di HEAD. Kotlin tidak bisa me-reset flag manual (saat start aplikasi / pull-to-refresh / ganti jaringan). Satu-satunya reset: sukses primer otomatis (B3). |
| E6 | RUST3 M7: kunci cache `mood` tidak memuat `browse_id` — §2 | **MASIH TERBUKA** | `core/src/api.rs:517` kunci `format!("mood:{params}")`, sedangkan query menyertakan `browseId` (api.rs:520-524). Dua panggilan `params` sama + `browse_id` berbeda berbagi satu entri. Dampak praktis kecil (`browse_id` default konstan; Kotlin kemungkinan selalu default) — tetap cacat kunci. |
| E7 | RUST3 M4/M5/M8 (minor) — §2 | **MASIH ADA (sesuai catatan review)** | M4: eviksi hanya dari `put()` (`cache.rs:78` satu-satunya pemanggil `evict_if_needed`) — tidak ada pembersihan saat start. M5: retry 429/5xx (api.rs:288) berjalan SEBELUM lengan fallback — trade-off yang disengaja (I5 vs Task 8), bukan bug. M8: urutan eviksi saat mtime identik tak tentu — dampak minimal. |
| F1 | Klaim "`.so` + binding sinkron dengan source" — LEDGER (berulang) | **GAGAL / STALE pada HEAD** | `.so` terakhir di-rebuild commit `cbb74ad` (strip). Sejak itu 2 perubahan `core/src/` fungsional: `b1598ed` (C9, konsolidasi konstanta — netral perilaku, nilai sama) dan `48aadaa` (C11 — MENGUBAH perilaku: penanganan cache rusak). `.so` di `core/jniLibs/` (arm64 + armv7) mendahului C11, jadi perilaku `.so` ≠ source saat ini untuk kasus cache rusak. Binding tetap sinkron: `bridge.rs` terakhir berubah fungsional di `08e5d59`, hanya `cargo fmt` (`006b9a3`) sesudahnya — interface UniFFI tidak berubah. **Tindak lanjut: rebuild `.so` (cargo ndk) + upload via browser Malik sesuai proses proyek; jangan klaim sinkron sebelum itu.** |
| F2 | H3 (temuan laten): 3 konstruktor punya default `MusicToday()` baru — pelanggaran laten invarian F1/F4 (satu instance, satu pool reqwest + satu flag fallback) — LEDGER Gelombang 4 | **MASIH ADA (laten; 1 jalur hidup di tepi)** | `MusicRepository.kt:218` `RustMusicRepository(bridge: MusicToday = MusicToday())`, `RustDownloadUrlProvider.kt:31`, `RustAudioSource.kt:83` — ketiganya masih ber-default `MusicToday()` di HEAD. Jalur normal aman (MusicTodayApp menyuntikkan sharedCore). TAPI `PlaybackService.getEngine()` (`PlaybackService.kt:179`) punya fallback hidup: `audioSourceFactory?.invoke() ?: app?.audioSource ?: RustAudioSource()` — bila dipanggil sebelum `MusicTodayApp.onCreate` selesai (atau context bukan MusicTodayApp), sebuah instance `MusicToday` KEDUA dibuat: tanpa cache, pool reqwest sendiri, flag fallback sendiri. Komentar kode di `MusicTodayApp.kt:105-...` sendiri mengakui ini melanggar invarian F1/F4. Ini celah tepi, bukan kegagalan jalur normal — tetapi klaim "satu instance MusicToday" tidak mutlak. |
| G1 | Kotlin: 353 `@Test` di 23 file, 0 dieksekusi (angka LEDGER) | **ANGKA KEDALUWARSA; status "0 dieksekusi di VM" tetap benar** | Hitungan saya di HEAD: **453 `@Test` di 32 file**. 0 dieksekusi di VM ini (Gradle rusak — bukan klaim, blocker yang tercatat). Pembuktian kompilasi + eksekusi tes Kotlin sepenuhnya bergantung pada CI (run #15 sedang jalan). Tidak ada tes yang saya lemahkan — saya tidak mengubah kode produksi maupun tes apa pun. |

## Yang masih butuh CI / perangkat

1. **Kompilasi + eksekusi tes Kotlin** (453 `@Test`, 32 file) — hanya CI
   (run #15) yang bisa membuktikan; Gradle tidak jalan di VM ini.
2. **Aktivasi cache di aplikasi nyata** (klaim F1 Kotlin, C5, banner
   "mode cadangan" tampil/hilang dengan benar) — butuh APK + perangkat.
3. **`.so` rebuild pasca-C11** — `.so` di repo stale; APK CI berikutnya
   masih memakai perilaku cache lama sampai `.so` di-rebuild + di-upload.
4. **Live ulang setelah perbaikan C1/C2** (bila dikerjakan) — butuh tes
   mock baru (403/500 ber-body JSON harus fallback; `"a b"` vs `"a_b"`
   harus file berbeda) + live `-- --ignored`.

## Yang masih terbuka (untuk parent/Malik — bukan untuk saya putuskan)

- **C1 (RUST3, BERAT):** 403/5xx ber-body JSON tidak memicu fallback.
  Ini satu-satunya celah yang mematikan fitur fallback tepat pada
  kondisi yang menjadi alasan fallback ada. Perbaikan yang disarankan
  review: periksa status sebelum parse `ApiError` (atau sertakan status
  HTTP ke `ApiError`). Belum dikerjakan siapa pun.
- **C2:** tabrakan kunci cache — perlu kunci berbasis hash/encoding
  injektif + tes tabrakan.
- **M1/M3:** apakah cache hit boleh me-reset `fallback_active`, dan
  apakah `clear_fallback` perlu diekspos ke Kotlin — perlu keputusan
  (F5 menulis "request ytapi yang sukses"; cache hit bukan request).
- **M7 (mood key):** sertakan `browse_id` dalam kunci (satu baris).
- **F2:** celah tepi `PlaybackService.getEngine` (instance kedua) —
  putuskan apakah fallback itu dihapus/diperketat atau diterima sebagai
  pengaman darurat yang terdokumentasi.
- **Gate 0 API sendiri:** belum dijalankan di VPS Malik; rantai 3
  tingkat belum dibangun (T1–T8 menunggu Gate 0 lolos).
- **Angka LEDGER "136/0/20"** kedaluwarsa → 142/0/20 (HEAD ini);
  angka tes Kotlin "353/23" → 453/32.

## Batasan verifikasi ini

- Tidak mengubah satu baris pun kode produksi atau tes (tidak ada bug
  nyata baru yang saya temukan yang membenarkan komit perbaikan
  terpisah; celah yang masih terbuka di atas sudah diketahui dari
  review RUST3 dan belum ada mandat perbaikan di tugas ini).
- Tidak menyentuh CI run #15, tidak push, tidak mengubah
  `.github/workflows/*`, tidak melemahkan tes.
- Tree kerja bersama dimutasi worker lain selama verifikasi; semua
  angka eksekusi di atas berasal dari worktree terisolasi pada HEAD
  yang disebutkan, bukan dari tree kerja yang bergerak.
- Worktree verifikasi (`~/workspace/.verify-head`,
  `~/workspace/.verify-head-target`, log di `~/workspace/.verify-head*.log`)
  adalah scratch saya — dihapus setelah laporan ini selesai agar tidak
  mengotori workspace. Perintah + hasilnya tercatat lengkap di atas
  sehingga dapat diulang.
