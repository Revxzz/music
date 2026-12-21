# Rencana Verifikasi Fallback Home/Search (Worker F2)

- **Repo:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Tanggal rencana:** 2026-12-21 (dini hari WIB)
- **Status dokumen:** RENCANA + HASIL VERIFIKASI AWAL (baca-saja; tidak ada kode diubah, tidak ada commit)
- **Batasan yang dipatuhi:** Gradle TIDAK dijalankan dalam bentuk apa pun, TIDAK diminta approval-nya, TIDAK didiagnosis. Tidak menyentuh `~/workspace/ai-animation-factory`. Tidak menulis secret/password/keystore. Audio Lokal TIDAK diperbaiki.

---

## 1. Ruling yang mengikat rencana ini (F2, LEDGER.md)

Keputusan Malik 2026-12-21 00:18 WIB (LEDGER.md, ruling F2):

> ytapi TETAP jalur utama aplikasi. Jalur Lokal HANYA cadangan (home/search);
> audio Lokal yang gagal live (`LOGIN_REQUIRED`) dicatat sebagai keterbatasan
> yang diterima dan TIDAK diperbaiki sekarang. Aplikasi TIDAK boleh menjadi
> local-only.

Konsekuensi untuk rencana ini:

- **Gate (menentukan lolos/gagal):** fallback **home** dan **search** saja.
- **Bukan gate (informatif saja):** fallback **audio** Lokal. Gagal live dengan
  `LOGIN_REQUIRED` adalah hasil yang **diharapkan dan diterima**, bukan
  kegagalan rencana. Tidak ada perbaikan, tidak ada retry khusus, tidak ada
  perubahan konteks client — apa pun hasilnya.
- **Di luar ruang lingkup:** `explore`/`charts`/`album`/`artist`/`playlist`/
  `moods`/`lyrics`/`song`/`download` — tidak punya jalur fallback
  (`api.rs`: hanya `home()`, `search()`, `audio()` yang punya cabang fallback).

---

## 2. Cara kerja fallback (yang diverifikasi rencana ini)

Referensi kode di HEAD `4126baf` — baca ini dulu sebelum menjalankan apa pun:

| Aspek | Lokasi | Perilaku |
|---|---|---|
| Saklar fallback | `core/src/api.rs:138` `with_fallback()`; `core/src/bridge.rs:54-60` `MusicToday::new()` mengaktifkannya | Selalu ON di produksi |
| Kapan fallback dicoba | `core/src/api.rs:78-84` `fallback_eligible()` | Hanya bila error ytapi adalah `Error::Network`, atau `Error::Http(403)`, atau `Error::Http(5xx)`. **Tidak** eligible: 400, 404, 429 rate-limit, JSON rusak, `Error::Api` |
| Flag | `core/src/api.rs:71,150-162` `fallback_active: AtomicBool` | `true` = request terakhir yang berhasil lewat jalur Lokal. `mark_fallback()` saat sukses Lokal; `clear_fallback()` di `get_json` pada **setiap** respons ytapi 200 yang sukses (`api.rs:282-283`) — jadi flag mencerminkan request terakhir, bukan "pernah fallback sekali" (perbaikan F5) |
| Error bila keduanya mati | `core/src/api.rs:86-91` `fallback_err()` | Satu error `Api` status 0 yang menyebut **kedua** sumber: `"ytapi tidak tersedia (...); jalur Lokal juga gagal: ..."` — bukan panic |
| Ekspos ke Kotlin | `core/src/bridge.rs:81-85` `fallback_active()` → `fallbackActive()` | Dibaca `MusicRepository.isFallbackActive()` (`app/src/main/java/com/musictoday/data/MusicRepository.kt:230`) |
| Banner UI | `app/src/main/java/com/musictoday/ui/home/HomeScreen.kt:55-78` | `FallbackBanner()` di atas konten Home bila `isFallbackActive` true; teks: *"Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas"*. `HomeViewModel` membaca flag setelah tiap load (`HomeViewModel.kt:81,105`) |
| Batas waktu | `core/src/api.rs:30,47-49` | Deadline per operasi: home/search 30 dtk, audio 20 dtk; retry default 3x, backoff dasar 500 ms. Satu operasi tidak pernah menggantung lebih dari deadline |

**Catatan celah yang sudah diketahui (bukan bagian dari gate ini, dicatat agar tidak diklaim tertutup):**

- Banner hanya ada di **Home**. Layar Search **tidak** menampilkan banner
  fallback (tidak ada `isFallbackActive` di kode Search); fallback di Search
  hanya terlihat dari isi hasil. Verifikasi banner di §6 hanya berlaku untuk Home.
- Flag `fallback_active` hidup per instance `YtapiClient`; aplikasi
  membangun `MusicToday()` 4 kali (repository, download provider, 2 audio
  source) — banner Home hanya membaca flag instance repository (temuan F4 di
  `docs/analysis/FINAL-REVIEW-2.md`). Rencana ini memverifikasi flag di level
  Rust (satu instance); penyatuan instance adalah pekerjaan terpisah.
- Komentar lama di `HomeScreen.kt` ("flag fallback di Rust bersifat sticky")
  dan `HomeViewModel.kt:48` ("true bila setidaknya satu request…") sudah
  kedaluwarsa sejak perbaikan F5 — semantik sekarang adalah "request terakhir".
  Ini drift komentar, bukan bug perilaku; tidak diubah dalam rencana ini.

---

## 3. Cara mematikan ytapi secara simulasi

Metode yang disahkan (sudah dipakai tes live yang ada — jangan pakai cara lain):

### 3.1 Metode utama: base URL ke port discard (connection refused)

```rust
let client = YtapiClient::with_base("http://127.0.0.1:9")
    .unwrap()
    .with_fallback();
```

Port 9 adalah discard port — tidak ada yang mendengarkan, koneksi langsung
ditolak (`connection refused`) → `Error::Network` → fallback-eligible.
Tidak perlu mematikan server/proxy sungguhan, tidak perlu mengubah konfigurasi
jaringan, tidak perlu root. Inilah yang dipakai tes
`live_fallback_home_when_ytapi_dead` dan
`live_fallback_search_and_audio_when_ytapi_dead`
(`core/tests/local_fallback.rs`).

### 3.2 Metode kedua: mock server loopback yang menjawab 500 non-JSON

Dipakai `core/tests/fallback_flag.rs` untuk menguji reset flag (§7): server
`TcpListener` di `127.0.0.1:0` menjawab **500 dengan body non-JSON**
(`"internal error"`) pada request pertama — `get_json` tidak bisa mem-parse-nya
sebagai `ApiError` sehingga muncul `Error::Http(500)` (fallback-eligible) —
lalu menjawab **200** pada request berikutnya (ytapi "pulih"). Server Lokal
kedua menyajikan fixture Innertube yang direkam (`core/tests/fixtures/
innertube-*.json`). Tidak ada trafik keluar dari loopback.

### 3.3 Yang TIDAK dipakai

- Mematikan/mem-block proxy ytapi sungguhan (`ytapi.apime.cyou`) — tidak perlu
  dan tidak aman untuk diuji dari VM ini.
- Mengubah `BASE_URL` produksi atau environment variable — tidak ada jalur
  seperti itu; base URL dikontrol kode (`api.rs`).
- Mengubah konteks Innertube Lokal (visitorData, client lain) untuk
  "memperbaiki" audio — dilarang oleh ruling F2.

---

## 4. Tes yang dijalankan

Semua perintah dari root repo. Rust di VM ini ada di `~/.cargo/bin`
(bukan di PATH default shell) — awali dengan
`export PATH="$HOME/.cargo/bin:$PATH"`.

### 4.1 Tes offline (tanpa jaringan; jalan di `cargo test` biasa)

```bash
cargo test --manifest-path core/Cargo.toml --test local_fallback --test fallback_flag
```

Isi:

| Tes | File | Yang dicek |
|---|---|---|
| `parse_browse_fixture_returns_sections` | `local_fallback.rs` | Fixture `innertube-browse.json` → home sukses, 2 section ("The holiday season" 10 item, "Song mixes" 20 item), tiap item bertitel, ada id + thumbnail |
| `parse_search_fixture_returns_results` | `local_fallback.rs` | Fixture `innertube-search.json` query "payung teduh" → ≥20 hasil, hasil pertama "Payung Teduh", ada song + artist |
| `parse_player_fixture_returns_stream` | `local_fallback.rs` | Fixture player → id `BLQPNaBklGA`, "Negoro Angin", Denny Caknan, 313 dtk / "5:13", best audio opus itag 251, `expires_in_seconds` 21540, tidak expired-segera |
| `parse_player_unplayable_is_clear_error` | `local_fallback.rs` | `LOGIN_REQUIRED` → error jelas menyebut status (bukan panic) |
| `parse_player_no_audio_is_clear_error` | `local_fallback.rs` | Hanya format video → error "tidak ada stream audio" |
| `fallback_flag_resets_after_primary_search_success` | `fallback_flag.rs` | Flag: false → true (fallback) → **false** (ytapi sukses lagi), jalur search |
| `fallback_flag_resets_after_primary_home_success` | `fallback_flag.rs` | Sama, jalur home |

### 4.2 Tes live (butuh jaringan ke YouTube/Innertube; di-ignore default)

```bash
cargo test --manifest-path core/Cargo.toml --test local_fallback -- --ignored
```

Empat tes live di `core/tests/local_fallback.rs`:

| Tes | Yang dicek |
|---|---|
| `live_fallback_home_when_ytapi_dead` | ytapi `127.0.0.1:9` + fallback → `home()` sukses, sections tidak kosong, `fallback_active()` true |
| `live_fallback_search_and_audio_when_ytapi_dead` | Sama untuk `search("payung teduh")` (hasil tidak kosong) lalu `audio("BLQPNaBklGA")` (URL https, tidak expired-segera) — **lihat §5.3: kaki audio tes ini diharapkan GAGAL dari VM ini** |
| `live_local_home_search_audio` | Jalur Lokal murni (`LocalClient::new()`): home + search + audio live |
| `live_both_dead_returns_clear_error_not_panic` | ytapi `127.0.0.1:9` + Lokal `127.0.0.1:9` → error (bukan panic), pesan menyebut "ytapi" dan "Lokal" |

**Jalankan tes live satu per satu bila perlu memisahkan hasil** (filter nama
tes di akhir perintah), karena `live_fallback_search_and_audio_when_ytapi_dead`
menggabungkan kaki search (gate) dan kaki audio (bukan gate) dalam satu tes —
lihat rekomendasi pemisahan di §9.

### 4.3 Hasil verifikasi awal (dijalankan saat menyusun rencana ini, 2026-12-21)

| Perintah | Hasil |
|---|---|
| `cargo test --test local_fallback --test fallback_flag` (offline) | **7 passed, 0 failed** — `local_fallback` 5 passed / 4 ignored; `fallback_flag` 2 passed |
| `-- --ignored live_fallback_home_when_ytapi_dead live_both_dead_returns_clear_error_not_panic` | **2 passed, 0 failed** (0,97 dtk) — home fallback live OK, error keduanya-mati OK |
| `-- --ignored live_fallback_search_and_audio_when_ytapi_dead` | **FAILED — tepat di kaki audio** (baris 157, `audio().unwrap()`): `player: LOGIN_REQUIRED: Sign in to confirm you're not a bot`. Kaki search dalam tes yang sama **lolos** (tes mencapai baris audio, artinya `search()` sudah sukses dan mengembalikan hasil). Ini persis hasil FINAL-REVIEW-2 §F2 dan sesuai ruling F2: **diterima, bukan kegagalan** |

---

## 5. Apa yang dicek (checklist per item)

### 5.1 Home fallback (GATE)

- [ ] `home()` dengan ytapi mati (`127.0.0.1:9`) mengembalikan `Ok`, bukan error.
- [ ] `sections` tidak kosong; tiap section punya `title` tidak kosong; tiap
      item punya `title` tidak kosong; minimal satu item punya `id` +
      `thumbnails` (bentuk respons sama dengan jalur ytapi — UI Home tidak
      perlu cabang khusus).
- [ ] `fallback_active()` == `true` segera setelah `home()` sukses via Lokal.
- [ ] Waktu respons dalam deadline 30 dtk (praktiknya ~1 dtk dari VM ini karena
      connection refused langsung gagal; bila ytapi lambat merespons, retry
      3x + deadline tetap membatasi).

### 5.2 Search fallback (GATE)

- [ ] `search("payung teduh", None)` dengan ytapi mati mengembalikan `Ok`,
      `results` tidak kosong, `query` echo "payung teduh".
- [ ] Minimal satu hasil `item_type == "song"` dengan `id` + `thumbnails`,
      dan hasil artist "Payung Teduh" hadir (ekspektasi dari fixture; live
      boleh longgar: cukup hasil tidak kosong + ada song ber-id).
- [ ] `fallback_active()` == `true` setelah search sukses via Lokal.
- [ ] Deadline 30 dtk.

### 5.3 Audio fallback (BUKAN GATE — informatif, hasil gagal diterima)

- [ ] Dicatat apa adanya: sukses (URL https, itag audio, `expires_in_seconds`
      > 0, `is_expired_soon(60)` false) ATAU gagal `LOGIN_REQUIRED`.
- [ ] Bila gagal: pastikan gagalnya **jelas dan sopan** — error menyebut
      kedua sumber (`fallback_err`), bukan panic, bukan hang. Deadline audio
      20 dtk dipatuhi.
- [ ] **Tidak ada** tindak lanjut perbaikan apa pun dari hasil ini.

### 5.4 Keduanya mati (GATE — kualitas error)

- [ ] `home()` dengan ytapi DAN Lokal mati (`127.0.0.1:9` untuk keduanya)
      mengembalikan `Err` (bukan panic, bukan hang).
- [ ] Pesan error menyebut "ytapi" dan "Lokal" (pengguna/developer tahu kedua
      jalur sudah dicoba).

### 5.5 Flag fallback (GATE — §7)

- [ ] Flag mulai `false`.
- [ ] Setelah satu sukses via Lokal → `true`.
- [ ] Setelah satu sukses via ytapi (primer) → kembali `false` (home dan
      search, masing-masing).
- [ ] Flag mencerminkan **request terakhir**, bukan "pernah fallback sekali".

### 5.6 Banner UI (GATE — sebatas yang bisa diverifikasi tanpa Gradle)

- [ ] Statis (bisa sekarang): `HomeScreen.kt:61-78` menampilkan
      `FallbackBanner()` bila `isFallbackActive` true; teks banner persis
      *"Mode cadangan — memakai jalur lokal, sebagian fitur mungkin terbatas"*;
      `HomeViewModel` membaca `repository.isFallbackActive()` setelah load
      sukses (baris 81) dan setelah retry (baris 105).
- [ ] Statis (bisa sekarang): tes Kotlin yang mengunci perilaku ini ada —
      `HomeViewModelTest.kt:308-362` (banner true/false/refresh) dan
      `SharedCoreWiringTest.kt:181-186` (banner mencerminkan instance bersama).
- [ ] **TIDAK bisa dieksekusi sekarang:** 353 tes Kotlin, 0 dieksekusi —
      Gradle blokir total. Verifikasi runtime banner (banner muncul saat
      fallback, hilang saat ytapi pulih, di perangkat) **tertunda sampai gate
      Gradle** (menunggu keputusan Malik). Jangan jalankan Gradle untuk ini.
- [ ] Dicatat sebagai celah: Search tidak punya banner (§2).

### 5.7 Fallback TIDAK menulis cache (GATE — Rust level, §8)

- [ ] Hasil home/search dari jalur Lokal **tidak** tertulis ke `FileCache`.
- [ ] File cache yang sudah ada dari ytapi **tidak** ditimpa/dirusak oleh
      respons Lokal.
- [ ] Setelah ytapi pulih, cache kembali terisi dari respons ytapi.

---

## 6. Cara verifikasi banner UI (tanpa Gradle — statis; runtime tertunda)

Karena Gradle blokir, verifikasi banner hari ini hanya bisa statis:

1. Baca `HomeScreen.kt:55-78` — banner dirender kondisional di atas
   `HomeContent`, di semua state.
2. Baca `HomeViewModel.kt:48-54,81,105` — `_isFallbackActive` di-update dari
   `repository.isFallbackActive()` setelah `load()` dan `retry()`.
3. Baca `MusicRepository.kt:149-171,230` — `isFallbackActive()` pada
   implementasi Rust mendelegasikan ke `bridge.fallbackActive()`; pada fake
   mengembalikan `false`.
4. Baca tes pengunci: `HomeViewModelTest.kt:308-362`,
   `SharedCoreWiringTest.kt:181-186`.

**Verifikasi runtime (setelah Gradle bisa jalan — bukan sekarang):**

1. Jalankan aplikasi (debug build) dengan ytapi normal → Home tampil tanpa
   banner.
2. Matikan ytapi dari sisi pengujian (tidak bisa dari aplikasi — base URL
   dikontrol kode; gunakan build/flavor atau proxy pengujian yang
   mengembalikan connection-refused/500 untuk host ytapi, atau jalankan
   melawan mock server — ini pekerjaan tim build, bukan F2).
3. Refresh Home → konten tetap tampil (dari Lokal) + banner "Mode cadangan"
   muncul di atas.
4. Pulihkan ytapi → refresh Home → banner **hilang** (flag reset, F5).
5. Ulangi langkah 2–4 untuk Search — ekspektasi saat ini: hasil tampil,
   **tanpa banner** (celah §2; bila Malik memutuskan Search juga perlu banner,
   itu pekerjaan UI terpisah).

---

## 7. Cara verifikasi flag di-reset saat ytapi pulih

Sudah ada tes otomatis yang mengunci perilaku ini — jalankan dan harus hijau:

```bash
export PATH="$HOME/.cargo/bin:$PATH"
cargo test --manifest-path core/Cargo.toml --test fallback_flag
```

Hasil saat rencana disusun: **2 passed, 0 failed** (0,21 dtk, tanpa jaringan
luar — semua server loopback).

Cara kerja tes (pola yang bisa dipakai ulang untuk verifikasi manual):

1. Server ytapi tiruan: request ke-1 → `500 "internal error"` (non-JSON →
   `Error::Http(500)`, fallback-eligible); request ke-2+ → `200` dengan
   respons ytapi asli (`docs/api-samples/home.json` / `{"success":true,...}`).
2. Server Lokal tiruan: selalu `200` dengan fixture Innertube
   (`innertube-browse.json` / `innertube-search.json`).
3. Urutan yang dicek: flag `false` → `search()`/`home()` pertama sukses via
   Lokal, flag `true` → `search()`/`home()` kedua sukses via ytapi, flag
   **`false`**.

Verifikasi manual (bila ingin melihat sendiri tanpa tes otomatis): bangun
`YtapiClient` dengan `with_base(mock_500_lalu_200)` + `with_fallback()` +
`with_local_client(LocalClient::with_bases(mock_local, mock_local))` dan
`.with_retry_policy(0, 10)` (tanpa retry — supaya request pertama benar-benar
yang 500), lalu panggil `home()` dua kali dan baca `fallback_active()` di
antaranya. Pola lengkap ada di `core/tests/fallback_flag.rs` — salin dari sana,
jangan tulis dari nol.

**Jebakan:** `get_json` me-reset flag pada **setiap** sukses primer — termasuk
sukses dari cache? Tidak: cache hit (`get_cached_q_ttl`) mengembalikan nilai
tanpa memanggil `get_json`, jadi flag **tidak** berubah saat respons disajikan
dari cache. Untuk verifikasi reset yang bersih, pakai client **tanpa cache**
(`YtapiClient::with_base(...)` biasa, `cache: None`) atau direktori cache baru
yang kosong (§8).

---

## 8. Cara verifikasi fallback TIDAK menulis cache

### 8.1 Bukti kode (sudah dibaca — ini yang diuji)

- `api.rs:328-346` `get_cached_q_ttl`: `cache.put()` hanya dipanggil setelah
  `get_json()` (primer) sukses. `cache.get()` hanya dibaca sebelum request primer.
- `api.rs:349-357` `home()` dan `:380-392` `search()`: cabang fallback
  memanggil `self.local.home()` / `self.local.search()` **langsung** — melewati
  `get_cached_q_ttl`, jadi tidak ada `put()` di jalur fallback.
- `api.rs:404` `audio()`: tidak pernah di-cache (URL stream kedaluwarsa ~6 jam).
- TTL: home 3600 dtk, search 300 dtk (`CACHE_TTL_SECS` / `SEARCH_TTL_SECS`,
  `api.rs:21,27`).

### 8.2 Prosedur verifikasi (Rust level)

Jalankan dengan client ber-cache eksplisit (perintah di bawah adalah
**prosedur tertulis** — jalankan sebagai skrip/tes kecil mengikuti pola
`fallback_flag.rs`; jangan ubah kode produksi):

```rust
// 1. Direktori cache sementara yang kosong, mis. /tmp/fallback-cache-cek
let dir = "/tmp/fallback-cache-cek"; // hapus dulu bila ada
let client = YtapiClient::with_base("http://127.0.0.1:9")?   // ytapi mati
    .with_fallback()
    .with_cache(FileCache::new(dir));

// 2. Fallback home + search
let home = client.home()?;              // sukses via Lokal
let search = client.search("payung teduh", None)?; // sukses via Lokal
assert!(client.fallback_active());

// 3. CEK: direktori cache tetap KOSONG (tidak ada file baru).
//    Perintah shell: find /tmp/fallback-cache-cek -type f | wc -l  → 0
//    Bila ada file → GAGAL (fallback menulis cache).

// 4. Pulihkan ytapi: client kedua ke mock server 200 (pola fallback_flag.rs),
//    atau ke ytapi asli bila tersedia. Panggil home() + search() → sukses primer.
// 5. CEK: sekarang ada file cache (home + search:<query>:none), isinya
//    respons ytapi (cek field khas ytapi, bukan struktur Innertube Lokal).
// 6. Matikan ytapi lagi (client pertama) → home()/search() fallback lagi.
// 7. CEK: isi + mtime file cache TIDAK BERUBAH (respons Lokal tidak menimpa).
//    Perintah shell: sha256sum /tmp/fallback-cache-cek/* sebelum vs sesudah
//    langkah 6 — hash harus identik.
```

### 8.3 Catatan batas

- Di produksi saat ini `MusicToday::new()` (`bridge.rs:60`) **tidak** memasang
  cache (`cache: None`, `api.rs:120`) — tidak ada pemanggil produksi
  `new_with_cache` (temuan F1/M7 di FINAL-REVIEW-2). Jadi verifikasi §8.2
  adalah **Rust level**; perilaku cache di aplikasi (Kotlin) baru bisa
  diverifikasi setelah wiring `new_with_cache(cacheDir)` dikerjakan tim lain.
  Rencana ini TIDAK mengerjakan wiring itu.
- Cache hit men-short-circuit request primer (§7 jebakan): bila cache berisi
  respons ytapi yang masih segar, `home()`/`search()` tidak pernah mencoba
  jaringan — fallback tidak terpicu dan flag tidak berubah. Itu perilaku
  benar, bukan bug — tapi berarti skenario "ytapi mati + cache segar" =
  pengguna melihat data cache tanpa banner. Catat sebagai perilaku yang
  diharapkan, bukan temuan.

---

## 9. Verifikasi dari IP berbeda (VPS Boxd) — OPSI, BUTUH MALIK

**Status: belum dijalankan; butuh keputusan/akses dari Malik.**

Latar: dari VM ini, audio Lokal konsisten gagal `LOGIN_REQUIRED` (2/2 run
FINAL-REVIEW-2 + 1 run saat rencana ini disusun). Dugaan terkuat: reputasi IP
egress VM ini (datacenter/proxy) — bukan blokir permanen YouTube terhadap
konteks iOS. Satu-satunya cara membedakan "lingkungan" vs "permanen" adalah
probe dari IP lain.

### 9.1 Yang disiapkan

- VPS Boxd: host `zigma.nyc.boxd.sh`, port `17238`, user `boxd` — login
  token-password sudah pernah berhasil (2026-12-20 13:40 WIB); token tersimpan
  di Secure Vault (bukan di file/chat). Audit VPS: 8 vCPU AMD EPYC, 31 Gi RAM,
  Ubuntu 24.04.5, FFmpeg 6.1.1, Python 3.12.3, Docker 29.1.3, **tanpa GPU**,
  NumPy belum terpasang. Detail: `docs/SSH-BOXD-TEST-2026-12-20.md`
  (di proyek AI Animation Factory — jangan ubah file itu).
- Perintah yang dijalankan di VPS sama persis dengan §4 (repo harus ada di VPS
  — clone/checkout branch `plan/rebuild-2026-12-20` HEAD `4126baf`, pasang
  Rust bila belum ada; **jangan** jalankan Gradle di VPS).

### 9.2 Langkah (setelah Malik menyetujui akses VPS untuk tugas ini)

```bash
# di VPS Boxd, dari root repo:
export PATH="$HOME/.cargo/bin:$PATH"
cargo test --manifest-path core/Cargo.toml --test local_fallback -- --ignored
cargo test --manifest-path core/Cargo.toml --test local_fallback --test fallback_flag
```

Bandingkan dengan hasil VM ini (§4.3) dan catat per tes: lolos/gagal + pesan
error persis + IP egress VPS (`curl -s ifconfig.me` atau setara, sebelum tes).

### 9.3 Interpretasi hasil (dan batasnya)

| Hasil di VPS | Artinya | Tindak lanjut |
|---|---|---|
| Home + search fallback lolos; audio **tetap** `LOGIN_REQUIRED` | Dugaan IP melemah; kemungkinan blokir lebih luas / konteks iOS memang ditolak | Tetap sesuai ruling F2: **tidak diperbaiki**. Fallback = home/search saja, dicatat permanen |
| Home + search lolos; audio **sukses** | Terbukti soal reputasi IP egress VM ini | Tetap sesuai ruling F2: **tidak diperbaiki sekarang** (ruling tidak berubah oleh hasil ini). Catat di LEDGER bahwa audio Lokal bekerja dari IP VPS — berguna bila Malik mengubah ruling nanti |
| Home/search fallback **gagal** di VPS | Ada faktor lingkungan lain (DNS/egress VPS) | Selidiki dari sisi VPS (bukan dari kode); fallback tetap dinyatakan lolos berdasarkan VM ini |

**Yang TIDAK dilakukan apa pun hasilnya:** mengubah konteks Innertube,
menambah `visitorData`, mengganti client, atau memperbaiki audio Lokal —
ruling F2 melarang itu sampai Malik mengubah keputusan. Probe ini hanya
menghasilkan **fakta**, bukan perbaikan.

### 9.4 Alternatif bila VPS tidak disetujui

- Probe dari perangkat Android pengguna (IP seluler/residensial) lewat
  aplikasi debug — butuh Gradle/APK, jadi tertunda bersama gate Gradle.
- Probe dari IP residensial lain yang Malik sediakan. Prinsipnya sama:
  jalankan §4.2, bandingkan, catat — tanpa mengubah kode.

---

## 10. Kriteria lolos / gagal

### 10.1 Lolos (semua harus hijau)

| # | Kriteria | Bukti |
|---|---|---|
| G1 | Home fallback live lolos (`live_fallback_home_when_ytapi_dead`) | `cargo test --test local_fallback -- --ignored` → pass |
| G2 | Search fallback live lolos (kaki search dari `live_fallback_search_and_audio_when_ytapi_dead`, atau tes terpisah bila sudah dipisah — §9) | Tes mencapai kaki audio (search sukses) atau tes search mandiri pass |
| G3 | `fallback_active()` true setelah sukses Lokal (home & search) | G1/G2 + asersi flag di tes |
| G4 | Flag reset ke `false` setelah sukses primer (home & search) | `cargo test --test fallback_flag` → 2 passed |
| G5 | Keduanya mati → error jelas menyebut ytapi + Lokal, tanpa panic/hang | `live_both_dead_returns_clear_error_not_panic` pass |
| G6 | Fallback tidak menulis cache; cache ytapi tidak tertimpa | Prosedur §8.2: direktori cache kosong setelah fallback; hash file tak berubah setelah fallback kedua |
| G7 | Banner Home: statis terverifikasi (kode + teks + tes Kotlin pengunci ada) | §6 checklist statis; runtime tertunda gate Gradle (dicatat, bukan gagal) |
| G8 | Tes offline parser (fixture) hijau | `cargo test --test local_fallback` (tanpa `--ignored`) → 5 passed |

### 10.2 Gagal (satu saja cukup untuk menyatakan fallback BELUM lolos)

- `home()`/`search()` dengan ytapi mati mengembalikan error/panic/hang melewati
  deadline 30 dtk.
- Hasil Lokal kosong, atau bentuknya tidak bisa dipakai UI Home/Search
  (section tanpa title / item tanpa title).
- `fallback_active()` tidak true setelah sukses Lokal.
- Flag tetap `true` setelah satu sukses primer (sticky — regresi F5).
- Error keduanya-mati tidak menyebut salah satu sumber, atau panic.
- File cache muncul setelah fallback, atau hash cache ytapi berubah oleh
  respons Lokal.
- Fallback terpicu oleh error yang **tidak** eligible (400/404/429/JSON rusak)
  — itu menutupi error yang seharusnya terlihat apa adanya.

### 10.3 Bukan kegagalan (dicatat, tidak menggagalkan)

- Audio fallback live gagal `LOGIN_REQUIRED` (ruling F2).
- Tes Kotlin banner belum bisa dieksekusi (Gradle blokir — gate terpisah).
- Search tanpa banner (celah UI yang diketahui, bukan gate F2).
- Komentar kedaluwarsa "flag sticky" di `HomeScreen.kt`/`HomeViewModel.kt`.

---

## 11. Runbook singkat (urutan eksekusi)

```bash
# 0. Persiapan (sekali)
cd ~/workspace/musictoday-rebuild
git rev-parse HEAD            # harus 4126baf
export PATH="$HOME/.cargo/bin:$PATH"

# 1. Offline — harus 7 passed
cargo test --manifest-path core/Cargo.toml --test local_fallback --test fallback_flag

# 2. Live home + both-dead — harus 2 passed
cargo test --manifest-path core/Cargo.toml --test local_fallback -- --ignored \
  live_fallback_home_when_ytapi_dead live_both_dead_returns_clear_error_not_panic

# 3. Live search (+ audio informatif) — ekspektasi: search lolos, audio
#    gagal LOGIN_REQUIRED (diterima). Bila search yang gagal → GAGAL (G2).
cargo test --manifest-path core/Cargo.toml --test local_fallback -- --ignored \
  live_fallback_search_and_audio_when_ytapi_dead

# 4. Flag reset — harus 2 passed (sudah termasuk di langkah 1; ulangi mandiri
#    bila perlu bukti terpisah)
cargo test --manifest-path core/Cargo.toml --test fallback_flag

# 5. Cache non-write — prosedur §8.2 (skrip/tes kecil pola fallback_flag.rs)

# 6. (Opsi, butuh Malik) Ulangi langkah 1–4 di VPS Boxd — §9
```

Perkiraan waktu: langkah 1–4 sekitar **< 10 detik** total dari VM ini
(offline 0,21 dtk; live ~1–2 dtk per tes karena connection refused langsung).
Tidak ada langkah yang memakan waktu lama bila ytapi disimulasikan mati lewat
`127.0.0.1:9`; bila memakai mock 500, retry 3x + backoff tetap di bawah
deadline 30 dtk.

---

## 12. Rekomendasi untuk koordinator (bukan tugas F2, dicatat saja)

1. **Pisah tes live search dari audio** (`local_fallback.rs`):
   `live_fallback_search_and_audio_when_ytapi_dead` menggabungkan gate
   (search) dan non-gate (audio) — hari ini tes itu merah walau search-nya
   lolos, sehingga status gate tidak terbaca dari `cargo test` saja. Usulan:
   `live_fallback_search_when_ytapi_dead` (gate) dan
   `live_fallback_audio_when_ytapi_dead` (informatif, boleh gagal) sebagai
   tes terpisah. Perubahan tes, bukan produksi — perlu persetujuan koordinator.
2. **Banner Search**: putuskan apakah Search perlu banner yang sama dengan
   Home; bila ya, itu pekerjaan UI Kotlin (butuh Gradle).
3. **Perbaiki komentar kedaluwarsa** "flag sticky" di `HomeScreen.kt` dan
   `HomeViewModel.kt:48` agar tidak menyesatkan reviewer berikutnya.
4. **Keputusan Malik yang masih ditunggu untuk rencana ini:** (a) akses VPS
   Boxd untuk probe IP berbeda (§9); (b) gate Gradle untuk verifikasi runtime
   banner (§6).

---

## 13. Referensi

- `core/src/api.rs` — `fallback_eligible` (:78), `fallback_err` (:86),
  `with_fallback` (:138), `fallback_active` (:150), `home` (:349),
  `search` (:380), `audio` (:404), cache (:328-346)
- `core/src/bridge.rs:54-85` — fallback ON, `fallback_active()`
- `core/tests/local_fallback.rs` — 5 offline + 4 live
- `core/tests/fallback_flag.rs` — reset flag (F5), mock server loopback
- `core/tests/fixtures/innertube-*.json` — respons Innertube direkam 2026-12-20
- `docs/api-samples/home.json` — sampel respons ytapi (dipakai mock primer)
- `app/src/main/java/com/musictoday/ui/home/HomeScreen.kt:55-78` — banner
- `app/src/main/java/com/musictoday/ui/home/HomeViewModel.kt:48-54,81,105`
- `app/src/test/java/com/musictoday/ui/home/HomeViewModelTest.kt:308-362`
- `app/src/test/java/com/musictoday/SharedCoreWiringTest.kt:181-186`
- `LEDGER.md` — ruling F2 (2026-12-21 00:18 WIB)
- `docs/analysis/FINAL-REVIEW-2.md` §F2 (audio gagal live), §F4 (flag
  terpecah), §F5 (sticky — sudah diperbaiki)
- `docs/analysis/TASK8-INTEGRATION.md` — integrasi Task 8
