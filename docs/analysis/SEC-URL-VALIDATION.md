# Validasi URL (S-05) — Audit Jalur URL Stream & Unduhan

- **Tanggal:** 2026-12-21
- **Auditor:** worker S3 (Keamanan — S-05 validasi URL), tim 50 agent rebuild MusicToday
- **Repo/branch/HEAD:** `~/workspace/musictoday-rebuild`, branch `plan/rebuild-2026-12-20`, HEAD `4126baf`
- **Acuan:** `docs/analysis/SECURITY-AUDIT.md` (§2 S-05, §4, D-02), `docs/analysis/SECURITY-FIXES.md` (Fix Pass 3, S-05), `docs/API-CONTRACT.md` (§ Audio, § Download)
- **Metode:** baca-saja, analisis statis. Tidak ada kode yang diubah, tidak ada commit, **tidak ada Gradle/gradlew yang dijalankan** (blokir total masih berlaku). Tidak ada `cargo test` yang dijalankan dalam audit ini; klaim tes yang dikutip di bawah berasal dari `SECURITY-FIXES.md` dan dari isi file tes yang dibaca. Kasus tepi pada §3 diuji lewat **replikasi logika** `require_https_url` (bukan eksekusi kode repo) — hasilnya konsisten dengan pembacaan kode baris demi baris.
- **File yang dibaca:** `core/src/models.rs` (`require_https_url`, `parse_audio`, `parse_download`), `core/src/local.rs` (`LocalClient::with_bases`, `parse_player_response`), `core/src/api.rs` (`YtapiClient::with_base`), `core/src/bridge.rs` (`audio`, `download`), `core/tests/security_url_validation.rs`, `core/tests/local_fallback.rs`, `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt`, `PlayerRepository.kt`, `AudioSource.kt`, `PlaybackService.kt` (`ExoPlayerPlayer`), `DownloadWorker.kt`, `app/src/main/java/com/musictoday/rust/RustAudioSource.kt`, `app/src/test/java/com/musictoday/player/RustDownloadUrlProviderTest.kt`, `app/src/main/AndroidManifest.xml:19`, `app/src/main/java/com/musictoday/MusicTodayApp.kt` (wiring).

---

## 0. Ringkasan eksekutif

Fix Pass 3 **menutup S-05 untuk jalur primer (ytapi) dan jalur unduhan, tetapi TIDAK menutup jalur fallback Lokal (Innertube)**. Akibatnya S-05 saat ini berstatus **SEBAGIAN — satu jalur produksi masih terbuka penuh untuk cleartext**.

| # | Jalur URL | Status | Bukti |
|---|---|---|---|
| 1 | Stream ytapi — `parse_audio`, `track.best.url` | ✅ **Sudah diperbaiki** | `core/src/models.rs:497-507` |
| 2 | Unduhan ytapi — `parse_download`, `download.url` + `proxyUrl` | ✅ **Sudah diperbaiki** | `core/src/models.rs:582-597` |
| 3 | Unduhan Kotlin — `RustDownloadUrlProvider.requireHttps` | ✅ **Sudah diperbaiki** (pertahanan berlapis; tes Kotlin belum terverifikasi karena Gradle) | `RustDownloadUrlProvider.kt:36-80` |
| 4 | **Stream fallback Lokal — `parse_player_response`, URL `streamingData.*Formats[].url`** | ❌ **BELUM diperbaiki — celah utama** | `core/src/local.rs:831-936` — tidak ada pemanggilan `require_https_url` |
| 5 | Last-mile sebelum ExoPlayer — `PlayerRepository.playInternal` + `AudioSource.getAudioValidated` | ❌ **Belum** — hanya cek `isNotBlank()` | `PlayerRepository.kt:314-316`, `AudioSource.kt:91-99` |
| 6 | Redirect **setelah** validasi (URL https yang me-redirect ke http saat di-fetch ExoPlayer/OkHttp) | ⚠️ **Sebagian** — `https_only` reqwest tidak mencakup fetch media; tidak ada konfigurasi redirect di ExoPlayer/OkHttp | §7 |
| 7 | Thumbnail (`Thumbnail.url` → Coil `AsyncImage`) | ❌ **Belum** (risiko rendah — gambar saja) | §8 |
| 8 | `https_only` pada kedua builder reqwest (API ytapi + Innertube) | ✅ **Sudah diperbaiki** (kondisional pada skema base; produksi = https → efektif penuh) | `core/src/api.rs:98-114`, `core/src/local.rs:124-136` |
| 9 | Allowlist host (`ytapi.apime.cyou`, `*.googlevideo.com`, host SnapYT) | ❌ **Belum** — sengaja ditunda di Fix Pass 3 (S-02 butir 2) | §9 |

**Dampak praktis celah #4:** bila ytapi gagal (network/403/5xx) dan fallback Lokal aktif, respons `player` Innertube yang membawa `streamingData` ber-URL `http://` akan lolos tanpa satu pun pemeriksaan, diteruskan lewat `RustAudioSource.toStreamInfo()` → `PlayerRepository.playInternal()` (hanya `isNotBlank`) → `PlaybackService.ExoPlayerPlayer.setMediaUrl()` → `MediaItem.fromUri(url)` — ExoPlayer mengambil audio lewat **cleartext**. Prasyaratnya adalah Innertube/proxy yang sudah jahat/terkompromi (sama seperti prasyarat S-05 di audit: ini pertahanan berlapis, bukan kerentanan yang berdiri sendiri). Namun perlu dicatat: **jalur fallback adalah jalur yang justru dipakai saat jalur primer sudah bermasalah** — tepat pada saat kepercayaan pada server sedang paling rendah, validasi malah tidak ada. Selain itu ada satu perbedaan penting dengan jalur primer: URL stream Innertube **tidak melewati `https_only` reqwest** (yang hanya melindungi request API `POST player`, bukan fetch media oleh ExoPlayer), jadi tidak ada lapisan kedua apa pun di jalur ini.

**Yang TIDAK ditemukan dalam audit ini:** tidak ada jalur URL lain yang memakai `http://` secara eksplisit; tidak ada `danger_accept_invalid`/`NoVerifier`/`HostnameVerifier` kustom; tidak ada secret di jalur URL. Temuan ini murni soal validasi yang belum merata, bukan soal kredensial.

---

## 1. Peta jalur URL (inventaris lengkap)

Setiap URL yang berasal dari server, dari hulu (parser) sampai hilir (fetch):

| Jalur | Sumber URL | Parser / validator | Konsumen akhir (fetch) | Validasi https? |
|---|---|---|---|---|
| A. Stream ytapi | `GET /api/music/audio` → `track.best.url` | `parse_audio` → `require_https_url` | ExoPlayer (`MediaItem.fromUri`) via `RustAudioSource` → `PlayerRepository` | ✅ Ya |
| B. Stream fallback Lokal | `POST …/player` (Innertube) → `streamingData.formats[]/adaptiveFormats[].url` | `parse_player_response` — **tanpa validasi** | ExoPlayer, jalur yang sama dengan A | ❌ **Tidak** |
| C. Unduhan (Rust) | `GET /api/download/v3` → `download.url`, `download.proxyUrl` | `parse_download` → `require_https_url` (keduanya) | OkHttp `DownloadWorker` via `RustDownloadUrlProvider` | ✅ Ya |
| D. Unduhan (Kotlin) | `DownloadInfo` dari UniFFI (sudah divalidasi di C) | `requireHttps` (lapis kedua) | OkHttp `DownloadWorker` (`Request.Builder().url(url)`) | ✅ Ya |
| E. Thumbnail | `home/search/album/artist/playlist` (ytapi) + `browse/search` (Innertube) → `thumbnails[].url` | serde langsung, tanpa validasi | Coil 3 `AsyncImage(model = thumb.url)` | ❌ Tidak |
| F. URL item musik | Dibangun internal `music_url()` → `https://music.youtube.com/watch?v=…` | — (bukan dari server) | Tidak di-fetch sebagai media; dipakai sebagai `MusicItem.url` | ✅ Aman by construction |
| G. Request API itu sendiri | `BASE_URL`, `INNERTUBE_*_BASE` (konstanta kode) | `https_only` kondisional di builder | reqwest | ✅ Ya (produksi) |

Catatan jalur B: `YtapiClient::audio()` (`core/src/api.rs`, `audio()`) memanggil `local.audio(id)` hanya bila error ytapi masuk kategori `fallback_eligible` (Network, HTTP 403, 5xx — `core/src/api.rs` `fallback_eligible`). `LocalClient::audio()` (`core/src/local.rs`) mencoba `player` IOS_PRODUCER dulu, lalu iOS, dan mengembalikan `Ok(stream)` pada percobaan pertama yang berhasil — **tanpa validasi URL di antara keduanya**. Jadi satu respons `player` ber-URL `http://` langsung menjadi `SongStream` yang dipakai.

Catatan jalur C/D: `DownloadInfo.thumbnail` (`Option<String>`, dari `raw.thumbnail`) juga tidak divalidasi, tetapi field itu hanya dipakai untuk tampilan (disimpan sebagai `thumbnailUrl` di `SongEntity`/`DownloadEntity`), bukan untuk fetch media — lihat §8.

---

## 2. Yang sudah diperbaiki (bukti file:baris)

### 2.1 `require_https_url` — `core/src/models.rs:420-440`

Helper privat baru (Fix Pass 3). Logika leksikal, tanpa crate `url` (bukan dependensi langsung core):

```rust
fn require_https_url(url: &str, field: &str) -> Result<()> {
    let trimmed = url.trim();
    let lower = trimmed.to_ascii_lowercase();
    let ok = match lower.strip_prefix("https://") {
        Some(rest) => {
            !rest.is_empty()
                && !rest.starts_with('/')
                && !trimmed.chars().any(|c| c.is_whitespace() || c.is_control())
        }
        None => false,
    };
    // …bila gagal: Error::Api("… bukan https (ditolak S-05): …", status 0),
    // URL dipotong maks 80 karakter di pesan error.
}
```

Sifat-sifatnya yang terverifikasi dari pembacaan kode:

- **Skema case-insensitive (benar):** `to_ascii_lowercase()` sebelum `strip_prefix("https://")`, jadi `HTTPS://…` diterima — sesuai RFC 3986 §3.1. Tes Kotlin `proxyUrlHttpsHurufBesar_diterima` mengunci perilaku yang sama di sisi Kotlin.
- **Spasi / karakter kontrol di mana pun dalam URL ditolak:** `trimmed.chars().any(|c| c.is_whitespace() || c.is_control())`. Ini menutup `https://exa mple.com`, tab/newline di tengah URL, dan `https://example.com\n@evil.com`.
- **Host kosong bentuk `https://` dan `https:///path` ditolak:** `rest` kosong atau diawali `/`.
- **Gagal = tolak seluruh respons, tanpa fallback diam-diam:** pemanggil memakai `?`, jadi satu URL `http://` menggagalkan `parse_audio`/`parse_download` sepenuhnya (bukan fallback ke URL lain). Ini perilaku yang benar untuk respons yang sudah mencurigakan sebagai satu kesatuan.

### 2.2 `parse_audio` — `core/src/models.rs:497-507`

```rust
pub fn parse_audio(json: &str) -> Result<SongStream> {
    let stream: SongStream = envelope(json, "track")?;
    if stream.best.url.is_empty() { /* …Error::Api "audio response has an empty best.url" */ }
    require_https_url(&stream.best.url, "audio best.url")?;
    Ok(stream)
}
```

✅ Sudah diperbaiki. Hanya `best.url` yang divalidasi — itu sudah cukup di sini karena `SongStream` hanya membawa satu format (`best`); format lain dari respons ytapi dibuang saat parsing dan tidak pernah sampai ke player.

### 2.3 `parse_download` — `core/src/models.rs:582-597`

```rust
require_https_url(&raw.download.url, "download.url")?;
if let Some(proxy) = &raw.download.proxy_url {
    require_https_url(proxy, "download.proxyUrl")?;
}
```

✅ Sudah diperbaiki — **kedua** URL divalidasi, termasuk `proxyUrl` yang opsional. Validasi dilakukan sebelum `select_audio_format`, jadi respons ber-URL cleartext ditolak sebelum format apa pun dipilih.

### 2.4 `RustDownloadUrlProvider.requireHttps` — `app/src/main/java/com/musictoday/player/RustDownloadUrlProvider.kt:36-80`

- `getDownloadUrlWithExtension()` (baris 36): `proxyUrl` (bila tidak blank) → `requireHttps(proxyUrl, …) to "opus"` (baris 48); bila tidak ada, `downloadUrl` → `requireHttps(url, …) to "mp3"` (baris 54). Kedua cabang divalidasi; `http://` di `proxyUrl` **ditolak, bukan fallback diam-diam** ke `downloadUrl` (komentar baris 43-47 menjelaskan alasannya).
- `requireHttps()` (baris 65-80): `java.net.URI(url.trim())`, syarat `scheme.equals("https", ignoreCase = true)` dan `host` tidak blank; gagal → `IllegalArgumentException` yang menyebut `songId` + sumber (`proxyUrl`/`downloadUrl`). Dipakai `java.net.URI` (bukan `android.net.Uri`) agar bisa diuji sebagai unit test JVM murni.
- Wiring produksi memakai implementasi ini: `MusicTodayApp.kt:77` (`downloadUrlProvider = RustDownloadUrlProvider(sharedCore)`).

**Status tes:** Rust — `core/tests/security_url_validation.rs`, 5 tes (2 tolak `http` download, 1 terima `https` download, 1 tolak `http` audio, 1 terima `https` audio). Menurut `SECURITY-FIXES.md`, TDD: 3 tes gagal sebelum perbaikan, 5/5 hijau sesudahnya, dan `cargo test` penuh saat itu 109 lolos / 0 gagal / 18 ignored. **Audit ini tidak mengeksekusi ulang tes tersebut** (baca-saja, statis). Kotlin — 3 tes S-05 di `RustDownloadUrlProviderTest.kt` (`proxyUrlHttp_ditolak_bukanFallbackDiamDiam`, `downloadUrlHttp_ditolak`, `proxyUrlHttpsHurufBesar_diterima`): **belum terverifikasi** karena Gradle tidak bisa dijalankan (blocker yang sama seperti seluruh tes Kotlin).

### 2.5 `.https_only(...)` pada kedua builder reqwest

- `core/src/api.rs:98-114` (`YtapiClient::with_base`): `https_only = base_url.trim_start().to_ascii_lowercase().starts_with("https://")`, lalu `.https_only(https_only)`.
- `core/src/local.rs:124-136` (`LocalClient::with_bases`): `https_only` true hanya bila **kedua** base `https://`, lalu `.https_only(https_only)`.

✅ Sudah diperbaiki untuk produksi: base produksi (`https://ytapi.apime.cyou`, `https://music.youtube.com/youtubei/v1`, `https://www.youtube.com/youtubei/v1`) semuanya `https://`, jadi `https_only(true)` efektif dan redirect downgrade `https→http` pada **request API** diblokir reqwest. Penyimpangan sadar dari rekomendasi audit (yang menyarankan tanpa syarat): kondisional dibuat agar harness tes mock-server `http://127.0.0.1` (9 file tes) tidak mati — `SECURITY-FIXES.md` mencatat `BadScheme` terbukti terjadi sebelum kondisional diterapkan. Base URL dikontrol kode, bukan server, jadi server tidak bisa mengubah base menjadi `http`. Lihat §9 untuk residu kondisional ini.

---

## 3. Bedah `require_https_url`: kasus apa yang lolos, apa yang tidak

Tabel di bawah adalah hasil pembacaan kode `models.rs:420-440` + replikasi logika leksikalnya. "Lolos" = `require_https_url` mengembalikan `Ok(())` (URL diteruskan apa adanya ke pemakai).

### 3.1 Ditolak dengan benar

| Input | Alasan ditolak |
|---|---|
| `http://example.com/x` | Bukan prefix `https://` |
| `https://` | `rest` kosong |
| `https:///path` | `rest` diawali `/` |
| `https://exa mple.com/x`, `https://example.com/foo bar` | Mengandung whitespace |
| `https://example.com\t/x`, `https://example.com\n@evil.com` (tab/newline asli) | Karakter kontrol / whitespace |
| `https: //example.com`, `https%3a//example.com`, `//example.com/x`, `javascript:alert(1)`, `ftp://…`, `file:///…` | Bukan prefix `https://` |
| `https:// ` (hanya spasi setelah skema) | Setelah `trim()`, `rest` kosong |

### 3.2 Lolos validasi (celah / kelemahan validator)

| Input | Mengapa lolos | Risiko |
|---|---|---|
| `HTTPS://EXAMPLE.COM/x` | Skema di-lowercase dulu — **ini benar** (RFC 3986 §3.1), bukan celah. Dicantumkan agar tidak "diperbaiki" keliru. | — (bukan risiko) |
| `https://?q=1`, `https://#frag` | `rest` = `?q=1` / `#frag`: tidak kosong, tidak diawali `/`, tanpa whitespace → lolos, **padahal tidak ada host sama sekali**. | Rendah: URL tanpa host akan gagal di fetch (ExoPlayer/OkHttp error), bukan cleartext. Tapi ini menunjukkan validator **bukan parser URL** — ia tidak benar-benar memastikan ada host. |
| `https://:8080/x` | `rest` = `:8080/x` → lolos, host kosong + port saja. | Rendah (gagal fetch), sama seperti di atas. |
| `https://user:pass@evil.com/x` | Lolos — userinfo tidak diperiksa. | Sedang-rendah: kredensial di URL bisa bocor ke log/server; host efektif tetap `evil.com` (https), jadi bukan cleartext, tapi pola ini lazim dipakai untuk mengaburkan host asli. |
| `https://evil.com@googlevideo.com/x` | Lolos — host efektif `googlevideo.com`, userinfo `evil.com`. | Rendah-sedang: tanpa allowlist host, trik userinfo tidak menambah banyak (host apa pun sudah lolos), tapi relevan bila allowlist host diterapkan nanti — allowlist yang hanya memeriksa substring/prefix akan tertipu pola ini. |
| `https://127.0.0.1/x`, `https://192.168.1.1/x`, `https://10.0.0.5/x`, `https://[::1]/x` | Lolos — tidak ada pembedaan IP publik vs privat/loopback. | Rendah-sedang: server bisa mengarahkan player/unduhan ke host internal perangkat/jaringan lokal (SSRF via ExoPlayer/OkHttp). Dampak di HP umumnya terbatas (tidak ada layanan lokal yang sensitif), tetapi ini celah kelas yang sama dengan "host apa pun lolos". |
| `https://evil.com/x` (host arbitrer mana pun) | Lolos — **tidak ada allowlist host** (sengaja ditunda, S-02 butir 2). | Sedang: ini inti sisa S-02 — proxy yang jahat bisa mengarahkan stream/unduhan ke servernya sendiri lewat https (dengan sertifikat valid), dan tidak ada yang menolaknya. |
| `https://example.com\ @evil.com/x` / `https://example.com\evil.com` | Backslash bukan whitespace/kontrol → lolos. Parser URL gaya WHATWG (browser) memperlakukan `\` sebagai `/`, jadi host/path yang dipahami pemakai bisa berbeda dari yang dipahami validator. | Rendah: ExoPlayer/OkHttp memakai parser yang berbeda-beda; inkonsistensi parser adalah celah klasik, walau dampak konkretnya di sini kecil. |
| `https://example.com/foo%20bar`, `https://exam%00ple.com` | `%`-encoding bukan karakter literal → lolos. | Rendah: `%00` di host umumnya ditolak parser downstream; `%20` di path tidak berbahaya. |
| `https://\u200bexample.com` (zero-width space), `https://exam\u00adple.com` (soft hyphen) | Bukan `char::is_whitespace` / kontrol Rust → lolos. | Rendah: host dengan karakter tak terlihat akan gagal resolusi DNS; lebih ke arah kebingungan daripada eksploitasi. |
| ` https://example.com/x ` (spasi di ujung) | `trim()` membuat cek lolos — **tetapi nilai yang diteruskan adalah string asli yang belum di-trim** (lihat §3.3). | Rendah (lihat §3.3). |
| `https://.com`, `https://example.com:443/x?y=1#z` | Lolos (host sintaktis aneh / port+query+fragment tidak diperiksa). | Rendah. |

### 3.3 Kelemahan struktural validator (bukan sekadar kasus tepi)

1. **Validator leksikal, bukan parser URL.** `require_https_url` tidak mem-parse URL menjadi (skema, host, port, path). Akibatnya ia tidak bisa memastikan "ada host yang valid" — hanya "ada sesuatu setelah `https://` yang bukan `/`". Kasus `https://?q=1` dan `https://:8080/x` adalah buktinya. Perbandingan: `requireHttps` Kotlin memakai `java.net.URI` dan memeriksa `uri.host` — strictly lebih kuat di titik ini (lihat §4).
2. **Nilai yang divalidasi ≠ nilai yang diteruskan.** `require_https_url` memeriksa `trimmed`, tetapi `parse_audio`/`parse_download` menyimpan dan meneruskan **string asli** (`stream.best.url`, `raw.download.url`) tanpa `trim()`. URL dengan spasi di ujung lolos cek lalu diteruskan apa adanya ke ExoPlayer/OkHttp. Praktiknya pemakai downstream umumnya gagal/mentoleransi, tetapi ini inkonsistensi: validasi seharusnya mengembalikan nilai yang sudah dinormalisasi, atau pemanggil memakai nilai hasil trim.
3. **Tidak ada batasan host/IP/userinfo/port.** Lihat tabel §3.2. Ini keputusan sadar Fix Pass 3 (allowlist host ditunda karena host SnapYT tidak stabil), tetapi perlu dicatat sebagai sisa yang terbuka, bukan sebagai "selesai".
4. **Fungsi privat dan tidak dipakai ulang di `local.rs`.** `require_https_url` adalah `fn` privat di `models.rs`; `parse_player_response` di `local.rs` tidak memanggilnya (dan tidak punya padanannya sendiri). Inilah akar celah #4 — validasi hanya ada di tempat ia ditulis, bukan di titik konstruksi `SongStream` yang dipakai bersama.

---

## 4. Bedah `requireHttps` Kotlin — lebih kuat di satu titik, sama lemahnya di titik lain

`RustDownloadUrlProvider.kt:65-80`:

```kotlin
private fun requireHttps(url: String, songId: String, source: String): String {
    val uri = runCatching { java.net.URI(url.trim()) }.getOrNull()
    val ok = uri != null &&
        uri.scheme.equals("https", ignoreCase = true) &&
        !uri.host.isNullOrBlank()
    require(ok) { "download/v3 mengembalikan URL non-https untuk $songId dari $source — ditolak (S-05)" }
    return url
}
```

**Lebih kuat dari Rust di:**

| Aspek | Kotlin | Rust |
|---|---|---|
| Host benar-benar ada | `uri.host` harus tidak blank — `https://?q=1` dan `https://:8080/x` **ditolak** (`URI.getHost()` null) | Lolos (§3.2) |
| Spasi di dalam URL | `java.net.URI(...)` melempar `URISyntaxException` untuk spasi mentah → `getOrNull()` → ditolak | Ditolak juga (cek whitespace), setara |
| Skema huruf besar | `equals("https", ignoreCase = true)` → `HTTPS://` diterima (benar) | Diterima juga (lowercase), setara |

**Sama lemahnya dengan Rust di:**

- **Mengembalikan string asli, bukan yang di-trim/di-parse** (`return url`, baris 79 — bukan `url.trim()`). URL ber-spasi di ujung lolos cek lalu diteruskan ke `DownloadWorker`.
- **Tidak ada allowlist host, tidak ada blokir IP privat/loopback, tidak ada tolak userinfo.** `https://user:pass@evil.com/x` lolos (`URI.getHost()` = `evil.com`); `https://127.0.0.1/x` lolos.
- **Tidak ada pemeriksaan redirect** — hanya URL awal yang dicek (lihat §7).
- **Hanya ada di `RustDownloadUrlProvider`.** Implementasi `DownloadUrlProvider` lain (termasuk default interface `getDownloadUrlWithExtension` di `DownloadWorker.kt` yang mengembalikan `getDownloadUrl(songId) to "opus"` tanpa validasi) tidak ikut tervalidasi. Di produksi wiring memakai `RustDownloadUrlProvider` (`MusicTodayApp.kt:77`), jadi ini bukan celah produksi saat ini — tetapi validasi yang menempel pada satu implementasi, bukan pada interface/kontrak, adalah kerapuhan: implementasi baru (atau fake yang lolos ke produksi) akan melewatkannya.

**Status tes Kotlin:** 3 tes S-05 ada (`RustDownloadUrlProviderTest.kt`: `proxyUrlHttp_ditolak_bukanFallbackDiamDiam`, `downloadUrlHttp_ditolak`, `proxyUrlHttpsHurufBesar_diterima`) tetapi **belum terverifikasi** — Gradle tidak bisa dijalankan. Tidak ada tes Kotlin untuk kasus `https://?q=1`, `https://:8080/x`, IP privat, atau userinfo (di kedua sisi).

---

## 5. Celah utama: jalur fallback Lokal TIDAK divalidasi sama sekali

### 5.1 Bukti

`core/src/local.rs:831-936` — `parse_player_response(root, id)`:

```rust
// …cek playabilityStatus == "OK", ambil streamingData…
for key in ["formats", "adaptiveFormats"] {
    if let Some(formats) = arr(sd, key) {
        for f in formats {
            let mime = s(f, "mimeType").unwrap_or("");
            if !mime.starts_with("audio/") { continue; }
            let url = s(f, "url").unwrap_or("");
            if url.is_empty() { continue; }   // ← SATU-SATUNYA cek: kosong atau tidak
            audio.push(AudioFormat { itag, mime_type, url: url.to_string(), … });
        }
    }
}
// …sort (bukan audio/mp4 dulu, lalu bitrate tertinggi), ambil best…
let best = audio.into_iter().next().unwrap();
Ok(SongStream { …, best, … })
```

- **Tidak ada pemanggilan `require_https_url`** (grep `require_https_url` di `local.rs`: nol hasil). Satu-satunya penyaringan URL adalah `url.is_empty()` — `http://…` lolos, `ftp://…` lolos, `file:///…` lolos, `//evil.com/x` lolos.
- **Pemilihan `best` memperbesar peluang URL jahat terpilih:** sort mengutamakan bukan-`audio/mp4` lalu bitrate tertinggi. Bila penyerang menyisipkan satu format `audio/webm` ber-bitrate sangat tinggi dengan URL `http://`, format itulah yang menjadi `best` dan diputar.
- **Tidak ada fallback ke format lain bila `best` bermasalah** — karena tidak ada yang memeriksa, tidak ada yang bisa gagal; `Ok` langsung dikembalikan pada percobaan pertama yang berhasil (`LocalClient::audio`, `local.rs`: `audio()` mencoba producer lalu iOS, `Ok` pertama menang).
- **Tes yang ada tidak menutup celah ini:** `core/tests/local_fallback.rs:73-86` (`parse_player_fixture_returns_stream`) hanya menegaskan `stream.best.url.starts_with("https://")` pada fixture **jinak** (respons Innertube asli yang memang https). Tidak ada tes `parse_player_response` dengan URL `http://` — dan tes itu **akan lolos hari ini** (URL http diterima), yang justru membuktikan celah.

### 5.2 Rantai end-to-end celah (tanpa satu pun pemeriksaan)

```
Innertube POST /player  →  streamingData.adaptiveFormats[].url = "http://…"
  └─ parse_player_response (local.rs:831) — hanya cek kosong          ✗ tidak ada cek skema
  └─ LocalClient::audio() → YtapiClient::audio() fallback (api.rs)    ✗ error Api dari parse TIDAK
                                                                          fallback-eligible, tapi di sini
                                                                          tidak ada error sama sekali
  └─ bridge.rs:94 audio() — passthrough, tanpa validasi               ✗
  └─ RustAudioSource.getAudio() → SongStream.toStreamInfo()           ✗ hanya koreksi expiry (M1),
     (RustAudioSource.kt)                                               url diteruskan mentah
  └─ PlayerRepository.playInternal() (PlayerRepository.kt:314)        ✗ hanya require(isNotBlank)
  └─ PlaybackService.ExoPlayerPlayer.setMediaUrl()                    ✗ MediaItem.fromUri(url)
     (PlaybackService.kt:194-195)                                       tanpa cek apa pun
  └─ ExoPlayer fetch audio via http (cleartext)                        ← DAMPAK
```

Perbandingan dengan jalur primer: pada jalur A, rantai yang sama diputus di langkah pertama (`parse_audio` menolak `http://` dengan `Error::Api`, yang juga bukan fallback-eligible sehingga gagal keras dan jelas). Pada jalur B, tidak ada langkah yang memutus rantai.

### 5.3 Mengapa `https_only` tidak menolong jalur ini

`LocalClient::with_bases` (`local.rs:124-136`) memang memasang `.https_only(true)` untuk produksi — tetapi itu hanya mengatur **client reqwest yang memanggil API Innertube** (`POST …/player`). URL stream di dalam JSON respons **tidak di-fetch oleh reqwest**; ia di-fetch oleh **ExoPlayer** (Media3) di Kotlin, yang tidak memakai client reqwest dan tidak mengenal `.https_only`. Jadi lapisan redirect reqwest tidak relevan di sini — sama seperti pada jalur primer, di mana `https_only` melindungi request `/api/music/audio` tetapi bukan fetch media oleh ExoPlayer (lihat §7).

### 5.4 Risiko

- **Prasyarat:** Innertube (atau perantara di jalurnya) menyajikan URL `http://` — entah karena kompromi, kesalahan konfigurasi, atau respons `player` yang dimanipulasi. Prasyarat ini sama dengan prasyarat S-05 di audit (proxy/CDN jahat/terkompromi); S-05 adalah pertahanan berlapis, bukan kerentanan mandiri.
- **Dampak bila terjadi:** audio di-fetch lewat cleartext di jaringan pengguna (Wi-Fi publik) — dapat diintip (judul/lagu yang diputar) dan dimodifikasi (konten audio diganti — termasuk potensi penyisipan audio berbahaya/menyesatkan; file audio yang dimodifikasi tidak dieksekusi sebagai kode, jadi dampaknya pada integritas konten, bukan eksekusi kode).
- **Pemberat:** jalur fallback aktif justru saat ytapi gagal — saat kepercayaan pada infrastruktur sedang rendah. Dan tidak seperti jalur primer, **tidak ada satu pun lapisan** (Rust, Kotlin, maupun `https_only`) yang berdiri di antara URL `http://` Innertube dan ExoPlayer.
- **Severity (penilaian auditor):** Important — sama dengan S-05 aslinya. Bukan Critical, karena prasyaratnya mensyaratkan server/perantara yang sudah jahat.

---

## 6. Last-mile sebelum ExoPlayer: `PlayerRepository` & `AudioSource` — belum divalidasi

Ini adalah tempat **satu validasi terpusat** akan menutup SEMUA jalur stream sekaligus (termasuk jalur B dan jalur apa pun di masa depan). Hari ini tempat itu kosong:

| Lokasi | Cek yang ada | Cek https? |
|---|---|---|
| `PlayerRepository.kt:297-316` (`playInternal`) | `require(info.url.isNotBlank())` (baris 314), lalu `player.setMediaUrl(info.url)` (baris 316) | ❌ Tidak — `http://`, `ftp://`, `file://` semua lolos asal tidak blank. Berlaku untuk `play()` maupun `playWithStream()` (keduanya masuk `playInternal`). |
| `AudioSource.kt:91-99` (`getAudioValidated`) | `require(info.url.isNotBlank())` + `check(expiresInSeconds >= 0)` | ❌ Tidak ada cek skema. Dan metode ini **tidak dipakai oleh `PlayerRepository`** — `PlayerRepository.fetchAudio()` memanggil `audioSource.getAudio()` langsung, bukan `getAudioValidated()`. Satu-satunya pemakai `getAudioValidated` adalah tes kontrak (`AudioSourceContractTest.kt`). Jadi guard ini mati di produksi untuk kedua aspek (skema maupun pemakaian). |
| `AudioSource.kt` (dokumen kontrak, baris 1-22) | Invarian yang dijanjikan: URL tidak kosong/blank, tidak kedaluwarsa, tidak di-cache | Tidak menyebut skema https — kontraknya sendiri belum menuntut https. |
| `RustAudioSource.kt:34-38` (`toStreamInfo`) | Hanya koreksi sisa umur (M1) | ❌ Tidak — `url = best.url` diteruskan mentah. |
| `PlaybackService.kt:194-195` (`ExoPlayerPlayer.setMediaUrl`) | — | ❌ Tidak — `MediaItem.fromUri(url)` menerima string apa adanya. Ini titik terakhir sebelum fetch; tidak ada pertahanan di sini. |
| `PlayerRepository.kt` — `onPlayFromMediaId` (`PlaybackService.kt`, callback MediaSession) | Memanggil `repository.play(mediaId)` → jalur yang sama | ❌ Sama — controller eksternal (S-11) yang memicu play juga melewati jalur tanpa cek skema. |

**Implikasi:** bahkan bila `parse_player_response` diperbaiki (§5), tetap tidak ada pertahanan berlapis di sisi Kotlin untuk stream. Bila validasi Rust suatu hari regresi (atau ada `AudioSource` baru), URL `http://` akan sampai ke ExoPlayer tanpa hambatan. Rekomendasi P0 di §11 menutup kedua lapis ini sekaligus.

---

## 7. Redirect setelah validasi: validasi titik-waktu vs fetch

Validasi di §2–§4 memeriksa **URL awal**. Tidak satu pun memeriksa **ke mana URL itu me-redirect saat di-fetch**:

| Fetch | Redirect dikonfigurasi di kode? | Perlindungan terhadap downgrade https→http |
|---|---|---|
| Request API ytapi / Innertube (reqwest) | `.https_only(true)` (produksi) — `api.rs:114`, `local.rs:134` | ✅ Diblokir reqwest (semantik `https_only` reqwest 0.12.28; bukti dokumentasi crate, bukan tes runtime — sama dengan dugaan D-02 audit: belum ada tes redirect live di repo). |
| Stream oleh ExoPlayer (`MediaItem.fromUri`) | **Tidak ada konfigurasi** di `PlaybackService.kt` — `ExoPlayer.Builder(this).build()` polos; grep `allowCrossProtocolRedirects` / `followRedirect` di repo: **nol**. | ⚠️ **Tidak diketahui dari kode** — bergantung pada default Media3 `DefaultHttpDataSource` + `usesCleartextTraffic=false` (`AndroidManifest.xml:19`). Belum diuji runtime. |
| Unduhan oleh OkHttp (`DownloadWorker.kt:145`, `DEFAULT_CLIENT` baris 326-330) | **Tidak ada konfigurasi** — `OkHttpClient.Builder().connectTimeout(30s).readTimeout(60s)` saja; tidak ada `followRedirects(false)` / `followSslRedirects(false)`. | ⚠️ **Tidak diketahui dari kode** — bergantung pada default OkHttp (mengikuti redirect, termasuk lintas protokol bila `followSslRedirects` default true) + `usesCleartextTraffic=false` platform. Audit §9 D-01 sudah mencatat asumsi yang sama untuk OkHttp dan menandainya **belum terbukti runtime**. |

**Skenario konkret yang lolos semua validasi hari ini:** proxy mengembalikan `proxyUrl = https://ytapi.apime.cyou/api/download/stream?id=…` (lolos `require_https_url` + `requireHttps`), tetapi endpoint itu merespons `302 → http://evil.example/file.opus`. `DownloadWorker` (OkHttp) mengikuti redirect; bila platform tidak memblokir cleartext, file diunduh lewat http dan ditulis ke `filesDir/downloads/` lalu diputar sebagai lagu lokal. Skenario yang sama berlaku untuk stream ExoPlayer. Ini **bukan** kegagalan validator — validator tidak pernah dirancang memeriksa redirect — tetapi ini berarti "URL sudah https" **tidak sama dengan** "konten di-fetch lewat https". Satu-satunya mitigasi saat ini adalah `usesCleartextTraffic=false` di manifest — yang merupakan kebijakan platform (diduga berlaku untuk OkHttp/HttpURLConnection; untuk Media3 perlu verifikasi — lihat rekomendasi P1 §11).

---

## 8. Thumbnail & URL non-media — belum divalidasi, risiko rendah

| URL | Asal | Validasi | Konsumen | Risiko |
|---|---|---|---|---|
| `Thumbnail.url` | `MusicItem.thumbnails`, `AlbumDetail/ArtistDetail/PlaylistDetail.thumbnails` — serde langsung dari JSON ytapi/Innertube, tanpa validasi (`models.rs` `Thumbnail`, `local.rs` `thumbs()`) | ❌ Tidak | Coil 3 `AsyncImage(model = thumb.url)` di `HomeScreen.kt:214`, `SearchScreen.kt:200`, `PlayerScreen.kt:85`, `ArtistScreen.kt:74,203`, `AlbumScreen.kt:65`, `PlaylistScreen.kt:65`, `LibraryScreen.kt:208`; cover via `PlayerViewModel.kt:68,235` | **Rendah:** gambar saja — `http://` thumbnail bisa diintip/diganti (gambar menyesatkan / pelacak piksel), tetapi tidak dieksekusi dan tidak ditulis ke file unduhan. Mitigasi platform (`usesCleartextTraffic=false`) diduga memblokir fetch http Coil, belum diuji. |
| `DownloadInfo.thumbnail` | `download/v3` → `raw.thumbnail` (`models.rs`) | ❌ Tidak | Disimpan sebagai `thumbnailUrl` di `SongEntity`/`DownloadEntity`; ditampilkan, tidak di-fetch sebagai media | Rendah (sama seperti di atas). |
| `MusicItem.url` | Dibangun internal `music_url()` (`local.rs`): `https://music.youtube.com/watch?v={id}` / `…/browse/{id}` | ✅ Aman by construction (konstanta https + id) | Tidak di-fetch sebagai media | — |
| `SongDetail/AlbumDetail/… .url` | Serde langsung dari JSON ytapi (`models.rs`) | ❌ Tidak | Tidak ditemukan pemakaian sebagai URL fetch di `app/src` (hanya data) | Rendah — tetapi bila suatu hari dipakai untuk fetch/navigasi, ia belum tervalidasi. |

Thumbnail sengaja ditempatkan di prioritas terendah (§11 P2): menutupnya bagus untuk konsistensi, tetapi bukan jalur eksekusi media.

---

## 9. Sisa lain yang terkait (bukan celah baru, dicatat agar tidak hilang)

1. **Allowlist host belum diterapkan** (S-02 butir 2, `SECURITY-FIXES.md`). `require_https_url`/`requireHttps` hanya menegakkan skema. Host arbitrer https lolos (§3.2). Alasan penundaan yang dicatat Fix Pass 3: daftar host SnapYT tidak stabil/terdokumentasi (sampel memakai `www.snapyt.app` + `redirector.googlevideo.com`, host resolve bisa berubah) — allowlist yang salah justru mematikan unduhan/streaming sah. Keputusan ada di Malik/tim bila daftar host resmi sudah dipetakan dari sampel live. Rekomendasi §11 P1 merumuskan jalan tengah (allowlist longgar + log, bukan blokir keras buta).
2. **`https_only` kondisional** (`api.rs:108-114`, `local.rs:130-134`). Di produksi efektif penuh (kedua base https). Residu: (a) `LocalClient::with_bases` memakai AND atas kedua base — bila suatu hari satu base dipanggil dengan `http` (mis. tes/mode debug), **kedua** base kehilangan `https_only`, termasuk yang https; (b) `YtapiClient::with_base` memakai `trim_start()` saja — base dengan spasi di akhir (`"https://… "`) tetap lolos cek `starts_with` (tidak berbahaya, hanya ketidakrapian). Keduanya bukan celah produksi hari ini; rekomendasinya adalah per-base, bukan per-client (lihat §11 P2).
3. **Tidak ada tes redirect live** (D-02 audit, sisa S-05 butir 1 `SECURITY-FIXES.md`): `https_only` mengandalkan semantik reqwest yang terdokumentasi; belum ada tes yang membuktikan redirect `https→http` benar-benar diblokir saat runtime, di perangkat maupun di sandbox.
4. **Tidak ada batas ukuran / validasi konten pada URL yang di-fetch** — di luar lingkup S-05 (batas body JSON 10 MB sudah ada, Fix Pass 4, `body_limit.rs`), tetapi fetch media (ExoPlayer/OkHttp) tidak punya batas ukuran — dicatat saja, bukan rekomendasi di laporan ini.

---

## 10. Penilaian risiko (ringkas)

| Skenario | Prasyarat | Dampak | Jalur yang terbuka |
|---|---|---|---|
| Stream fallback Lokal cleartext | Innertube menyajikan `http://` di `streamingData` + ytapi gagal sehingga fallback aktif | Audio diintip/dimodifikasi di jaringan; konten menyesatkan | **B — terbuka penuh** (§5) |
| Stream ytapi cleartext | ytapi menyajikan `http://` di `track.best.url` | Sama | A — **tertutup** (`parse_audio`) |
| Unduhan cleartext | `download/v3` menyajikan `http://` | File audio diintip/dimodifikasi, ditulis ke storage lalu diputar | C/D — **tertutup** (dua lapis) |
| Redirect downgrade saat fetch media | Server https me-redirect ke `http://` | Sama, meski URL awal https | E/§7 — **terbuka, bergantung pada platform** |
| Stream ke host arbitrer https | Proxy jahat mengarahkan ke servernya sendiri (sertifikat valid) | Konten dari server tak dikenal; pelacakan | Semua jalur — **terbuka** (tanpa allowlist host) |
| Thumbnail cleartext | Server menyajikan `http://` thumbnail | Gambar diintip/diganti | §8 — **terbuka, risiko rendah** |

**Prasyarat umum semua skenario:** server/perantara yang sudah jahat atau terkompromi (S-02: operator proxy tak dikenal). Tanpa itu, tidak ada skenario yang terpicu dari jaringan biasa — inilah mengapa S-05 dinilai Important (pertahanan berlapis), bukan Critical. Tetapi celah jalur B (§5) adalah **ketidakkonsistenan internal**: pertahanan yang sudah diputuskan dan diterapkan di satu jalur, tidak diterapkan di jalur yang membawa data yang sama persis (`SongStream.best.url`) ke konsumen yang sama persis (ExoPlayer).

---

## 11. Rekomendasi perbaikan lanjutan (konkret — JANGAN ubah kode di laporan ini, hanya rencana)

Diurutkan berdasarkan prioritas. Setiap butir menyebut **langkah + file yang disentuh + kriteria selesai**. Tidak ada butir yang membutuhkan keputusan Malik kecuali yang ditandai — sisanya adalah kelanjutan langsung Fix Pass 3.

### P0 — Tutup celah fallback Lokal (wajib sebelum rilis pertama)

**R-1. Validasi `best.url` di `parse_player_response` — pakai validator yang sama dengan jalur primer.**

- Langkah:
  1. Buat `require_https_url` bisa dipakai dari `local.rs`: ubah dari `fn` privat di `models.rs:420` menjadi `pub(crate) fn` (atau pindahkan ke modul bersama), tanpa mengubah logikanya.
  2. Di `parse_player_response` (`core/src/local.rs:831-936`), setelah `best` dipilih (atau per format saat dikumpulkan — pilih satu titik, lihat catatan), panggil `require_https_url(&best.url, "player best.url")?` sebelum `Ok(SongStream { … })`. Bila gagal, kembalikan `Error::Api` seperti `parse_audio` — **tolak seluruh respons, jangan fallback diam-diam ke format lain** (format lain dari respons yang sama sama mencurigakannya; dan `LocalClient::audio()` sudah mencoba endpoint kedua bila yang pertama error).
  3. Catatan desain (pilih satu, dokumentasikan pilihannya): validasi **setelah sort, hanya pada `best`** (minimal, konsisten dengan `parse_audio` yang hanya memeriksa `best.url`) — ATAU validasi **tiap format saat dikumpulkan** lalu buang yang non-https (lebih toleran: satu format `http` tidak membunuh seluruh respons bila ada format https lain). Auditor merekomendasikan opsi pertama (tolak seluruh respons) agar konsisten dengan `parse_audio`/`parse_download`, kecuali tim memutuskan toleransi format-per-format secara sadar.
- File yang disentuh: `core/src/models.rs` (visibilitas `require_https_url`), `core/src/local.rs` (`parse_player_response`), `core/tests/security_url_validation.rs` atau file tes baru (lihat §12).
- Kriteria selesai: tes `parse_player_response` dengan `adaptiveFormats[].url = http://…` gagal dengan error yang menyebut https; fixture jinak tetap hijau; `cargo test` penuh tetap hijau.

**R-2. Validasi last-mile di `PlayerRepository` — satu gerbang sebelum `setMediaUrl`.**

- Langkah:
  1. Tambahkan fungsi `requireHttpsUrl(url: String): String` (atau perluas `AudioSource.getAudioValidated`) di `app/src/main/java/com/musictoday/player/` — satu implementasi bersama, memakai `java.net.URI` seperti `RustDownloadUrlProvider.requireHttps` (skema `https` case-insensitive + `host` tidak blank), dan **mengembalikan URL yang sudah di-trim** (menutup §3.3/§4).
  2. Panggil dari `PlayerRepository.playInternal()` (`PlayerRepository.kt:314`) **menggantikan** `require(info.url.isNotBlank())` — tepat sebelum `player.setMediaUrl(info.url)` (baris 316). Ini menutup `play()` dan `playWithStream()` sekaligus, termasuk jalur `onPlayFromMediaId` (S-11).
  3. Perbarui kontrak `AudioSource` (`AudioSource.kt:1-22` + `getAudioValidated` baris 91-99): tambahkan invarian "url harus `https://` dengan host tidak kosong" dan buat `getAudioValidated` menegakkannya; lalu ubah `PlayerRepository.fetchAudio()` agar memanggil `getAudioValidated()` — atau dokumentasikan secara eksplisit mengapa `playInternal` adalah satu-satunya gerbang (jangan biarkan dua guard yang satu mati).
  4. Opsional tapi dianjurkan: panggil guard yang sama di `PlaybackService.ExoPlayerPlayer.setMediaUrl()` (`PlaybackService.kt:194-195`) sebagai pertahanan terakhir — titik ini adalah satu-satunya adapter ExoPlayer di aplikasi, jadi biayanya satu baris.
- File yang disentuh: `app/src/main/java/com/musictoday/player/PlayerRepository.kt`, `AudioSource.kt`, `PlaybackService.kt` (opsional), dan satu file util baru atau perluasan `RustDownloadUrlProvider.kt` (bila `requireHttps` dijadikan fungsi bersama — lihat R-5).
- Kriteria selesai: `PlayerRepositoryTest` dengan `StreamInfo(url = "http://…")` ditolak sebelum `player.setMediaUrl` dipanggil (fake `Player` mencatat tidak ada panggilan); tes Kotlin dieksekusi setelah blocker Gradle teratasi.

### P1 — Tutup redirect pasca-validasi & host arbitrer

**R-3. Verifikasi + kunci perilaku redirect fetch media (bukan sekadar validasi URL awal).**

- Langkah:
  1. **Uji runtime (perangkat / mock server):** server https yang me-redirect `302 → http://` untuk (a) stream ExoPlayer dan (b) unduhan OkHttp `DownloadWorker`; catat apakah fetch diblokir (oleh `usesCleartextTraffic=false` / default library) atau berhasil cleartext. Ini menutup dugaan D-02 audit dan D-01 untuk jalur media.
  2. Berdasarkan hasil uji: bila downgrade lolos, matikan redirect lintas protokol secara eksplisit — `OkHttpClient.Builder().followSslRedirects(false)` di `DownloadWorker.kt:326-330` (`DEFAULT_CLIENT`), dan untuk ExoPlayer, konfigurasi `DefaultHttpDataSource` dengan redirect lintas protokol dimatikan (atau ganti ke `OkHttpDataSource` yang memakai client yang sama) di `PlaybackService.kt` (`ExoPlayer.Builder`). Bila uji membuktikan platform sudah memblokir, dokumentasikan hasil uji itu (file + tanggal + perangkat) dan jangan tambah konfigurasi yang tidak perlu.
  3. Tambahkan tes mock-server untuk redirect downgrade di Rust (`https_only` — butuh server TLS mock; bila terlalu berat, cukup tes dokumentasi + uji perangkat butir 1).
- File yang disentuh: `app/src/main/java/com/musictoday/player/DownloadWorker.kt`, `PlaybackService.kt`, dokumen hasil uji (baru, di `docs/analysis/`).
- Kriteria selesai: ada bukti uji (bukan asumsi) tentang perilaku redirect https→http untuk ExoPlayer dan OkHttp di perangkat; bila lolos, konfigurasi penutup sudah diterapkan + tesnya hijau.

**R-4. Allowlist host — jalan tengah (butuh pemetaan host dulu, keputusan Malik bila daftar dipersempit).**

- Langkah:
  1. Petakan host dari sampel live yang sudah ada (`docs/api-samples/download_v3.json`, fixture `innertube-player.json`, log live): kumpulkan host stream/unduhan yang sah (`*.googlevideo.com`, `redirector.googlevideo.com`, `www.snapyt.app`, `ytapi.apime.cyou`, …).
  2. Terapkan **mode observasi dulu**: log (bukan tolak) bila URL lolos `require_https_url` tetapi host-nya di luar daftar yang dipetakan — satu rilis pengamatan, tanpa risiko mematikan unduhan sah.
  3. Bila daftar stabil, naikkan ke **blokir**: tolak host di luar allowlist di `require_https_url` (Rust) dan `requireHttps` (Kotlin). Sertakan pengecualian eksplisit untuk host baru yang sah (prosedur penambahan host, bukan diam-diam melonggarkan).
  4. Saat allowlist diterapkan, pastikan pemeriksaan memakai **host hasil parse** (`URI.getHost()` / parser URL), bukan substring/prefix — pola `https://evil.com@googlevideo.com/x` (§3.2) harus tetap ditolak bila `googlevideo.com` ada di allowlist tetapi host efektifnya berbeda (dalam contoh itu host efektif memang `googlevideo.com`; pola yang harus ditolak adalah `https://googlevideo.com@evil.com/x`).
- File yang disentuh: `core/src/models.rs` (`require_https_url`), `RustDownloadUrlProvider.kt` (`requireHttps`), dokumen pemetaan host (baru).
- Kriteria selesai: daftar host sah terdokumentasi dari sampel live; mode observasi berjalan satu rilis tanpa false positive; keputusan blokir dicatat (oleh Malik/tim).

### P2 — Kerapian validator & sisa kecil

**R-5. Satukan validator menjadi satu implementasi per bahasa + kembalikan nilai ternormalisasi.**

- Langkah:
  1. Rust: ganti cek leksikal `require_https_url` (`models.rs:420-440`) dengan parse URL yang sesungguhnya — tanpa menambah dependensi bila memungkinkan (cek manual atas `://` + host: host = substring sampai `/`/`?`/`#`/`:` pertama, harus tidak kosong dan tidak mengandung userinfo yang lolos begitu saja); atau, bila tim menyetujui, jadikan `url` dependensi langsung core dan pakai `Url::parse` (perubahan `Cargo.toml`/`Cargo.lock` — butuh persetujuan karena Fix Pass 3 membatasi perubahan `Cargo.toml` hanya komentar; ajukan sebagai perubahan terpisah). Minimal: tolak `https://?`, `https://#`, `https://:port` (host kosong) dan tolak userinfo — menutup §3.2 baris 2-4.
  2. Kotlin: jadikan `requireHttps` fungsi bersama (mis. di `AudioSource.kt` atau file util `UrlValidation.kt` baru) yang dipakai `RustDownloadUrlProvider`, `PlayerRepository`, dan `PlaybackService` — hari ini logika yang sama ditulis dua kali (Rust + Kotlin) dan akan ditulis ketiga kalinya bila R-2 dibuat terpisah.
  3. Kedua validator harus **mengembalikan URL yang sudah di-trim** (dan pemanggil memakai nilai kembalian itu), bukan mengembalikan string asli — menutup §3.3 butir 2 / §4.
- File yang disentuh: `core/src/models.rs`, `core/Cargo.toml` (hanya bila opsi crate `url` dipilih), `RustDownloadUrlProvider.kt`, `PlayerRepository.kt`, `AudioSource.kt`, file util Kotlin baru (bila dibuat), `core/tests/security_url_validation.rs`.
- Kriteria selesai: kasus §3.2 (host kosong, userinfo, IP privat — bila diputuskan ditolak) berperilaku sesuai keputusan yang didokumentasikan; tidak ada duplikasi logika validasi di tiga tempat.

**R-6. `https_only` per-base, bukan per-client, di `LocalClient`.**

- Langkah: di `LocalClient::with_bases` (`core/src/local.rs:124-136`), bangun **dua client reqwest** (satu per base) atau terapkan `https_only` per request — agar satu base `http` (tes) tidak mematikan perlindungan base `https` yang lain. Ini perbaikan kecil; prioritas rendah karena produksi memakai kedua base https.
- File yang disentuh: `core/src/local.rs`.
- Kriteria selesai: `LocalClient::with_bases("http://127.0.0.1:9", "https://…")` tetap menegakkan `https_only` pada base https.

**R-7. Validasi thumbnail (risiko rendah — terakhir).**

- Langkah: di `thumbs()` (`core/src/local.rs`) dan saat serde `Thumbnail` (`core/src/models.rs`), tolak/buang thumbnail ber-skema non-https (buang itemnya, jangan gagalkan seluruh respons — thumbnail bukan media utama; satu thumbnail `http` tidak boleh membunuh satu halaman home). Di Kotlin, `AsyncImage` sudah punya `fallback`/`error` — pastikan placeholder dipakai bila thumbnail dibuang.
- File yang disentuh: `core/src/local.rs` (`thumbs()`), `core/src/models.rs` (`Thumbnail`), tes parser terkait.
- Kriteria selesai: respons dengan thumbnail `http://` tetap ter-parse, thumbnail itu tidak diteruskan ke Coil.

### Yang TIDAK direkomendasikan (dicatat agar tidak dikerjakan keliru)

- **Jangan "memperbaiki" `HTTPS://` menjadi ditolak** — skema case-insensitive adalah perilaku benar (RFC 3986 §3.1); tes `proxyUrlHttpsHurufBesar_diterima` sudah menguncinya.
- **Jangan menerapkan allowlist host secara buta tanpa pemetaan** — Fix Pass 3 sudah menjelaskan risikonya (host SnapYT tidak stabil; allowlist salah mematikan unduhan sah). Ikuti R-4 (observasi dulu).
- **Jangan memindahkan validasi ke `DownloadWorker` saja** — worker adalah konsumen terakhir unduhan, tetapi stream tidak melewatinya; gerbang yang benar adalah parser (R-1) + `PlayerRepository` (R-2).
- **Jangan mengubah `Cargo.toml`/`Cargo.lock` di luar prosedur** — opsi crate `url` di R-5 butuh persetujuan terpisah.

---

## 12. Tes yang perlu ditambah (rencana — belum ditulis/dieksekusi di audit ini)

### Rust (`core/tests/security_url_validation.rs` — perluasan, atau file baru `core/tests/security_url_local.rs`)

| Tes | Perilaku yang dikunci |
|---|---|
| `player_rejects_http_stream_url` | `parse_player_response` dengan `adaptiveFormats[].url = http://…` → `Err` menyebut https |
| `player_rejects_http_format_among_https` | Satu format `http` + satu `https` → (sesuai keputusan R-1) tolak seluruh respons ATAU buang format http; tes mengunci pilihan yang diputuskan |
| `player_accepts_https_stream_url` | Fixture `innertube-player.json` tetap `Ok` (regresi) |
| `audio_rejects_hostless_https_url` | `parse_audio` dengan `best.url = https://?q=1` → `Err` (bila R-5 diputuskan) |
| `audio_rejects_userinfo_url` | `best.url = https://user:pass@evil.com/x` → `Err` (bila R-5 diputuskan menolak userinfo) |
| `download_rejects_private_ip_url` | `download.url = https://127.0.0.1/x` → `Err` (bila diputuskan ditolak) |
| `redirect_https_to_http_blocked` | Tes mock-server redirect (bila infrastruktur TLS mock tersedia; bila tidak, ganti dengan uji perangkat R-3) |

### Kotlin (setelah blocker Gradle teratasi)

| Tes | File |
|---|---|
| `PlayerRepository` menolak `StreamInfo(url = "http://…")` sebelum `setMediaUrl` (fake `Player` mencatat nol panggilan) | `PlayerRepositoryTest.kt` (perluasan) |
| `getAudioValidated` menolak URL `http://` | `AudioSourceContractTest.kt` (perluasan) |
| `requireHttps` menolak `https://?q=1`, `https://:8080/x`, menerima `https://…` biasa | `RustDownloadUrlProviderTest.kt` (perluasan) |
| Verifikasi 3 tes S-05 yang sudah ada (`proxyUrlHttp_ditolak_bukanFallbackDiamDiam`, `downloadUrlHttp_ditolak`, `proxyUrlHttpsHurufBesar_diterima`) | `RustDownloadUrlProviderTest.kt` — jalankan `./gradlew :app:testDebugUnitTest --tests "com.musictoday.player.RustDownloadUrlProviderTest"` |

**Catatan:** tidak ada tes yang dieksekusi dalam audit ini (Gradle diblokir total; `cargo test` tidak dijalankan karena tugas ini baca-saja/statis). Semua klaim "hijau" di atas dikutip dari `SECURITY-FIXES.md`.

---

## 13. Batasan audit ini

- **Statis saja.** Tidak ada eksekusi kode, tidak ada tes yang dijalankan, tidak ada uji perangkat, tidak ada uji redirect live. Perilaku redirect ExoPlayer/OkHttp dan penegakan `usesCleartextTraffic=false` oleh Coil/Media3 **tidak dapat dipastikan dari kode** — semuanya ditandai sebagai "diduga / belum diuji" di §7, bukan sebagai fakta.
- **Tidak memeriksa isi sertifikat/TLS** (S-01) dan **tidak memeriksa operator proxy** (S-02) — keduanya di luar lingkup S-05; lihat `docs/analysis/SEC-TLS-FOLLOWUP.md` dan `docs/analysis/SEC-PROXY-TRUST.md` (dokumen tim paralel).
- **Tidak memeriksa dependensi** (versi reqwest/OkHttp/Media3) selain yang relevan dengan redirect/validasi.
- **Kotlin belum terverifikasi runtime.** Semua kesimpulan Kotlin berasal dari pembacaan kode + tes yang belum dieksekusi (Gradle diblokir).
- **Replikasi logika §3** adalah simulasi atas logika yang dibaca dari `models.rs:420-440`, bukan eksekusi fungsi aslinya. Bila ada keraguan atas satu kasus tepi, uji langsung dengan `cargo test` adalah penentunya (satu baris tes per kasus di `security_url_validation.rs`).

---

## Lampiran — ringkasan status S-05 (untuk koordinator)

- **S-05: SEBAGIAN.** Jalur primer + unduhan ✅; jalur fallback Lokal ❌; last-mile ExoPlayer ❌; redirect pasca-validasi ⚠️; allowlist host ❌ (ditunda sadar).
- **Satu-satunya celah Important yang tersisa dan konkret:** `parse_player_response` (`core/src/local.rs:831-936`) tidak memvalidasi URL stream fallback Lokal. Perbaikan P0 (R-1 + R-2) menutupnya di dua lapis dan tidak membutuhkan keputusan Malik.
- **Satu-satunya verifikasi yang masih menggantung:** 3 tes Kotlin S-05 + tes `PlayerRepository` baru — semuanya menunggu blocker Gradle teratasi.
- **File output audit ini:** `docs/analysis/SEC-URL-VALIDATION.md` (file ini). Tidak ada file lain yang ditulis/diubah oleh audit ini.
