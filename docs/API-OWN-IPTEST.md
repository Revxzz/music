# Hasil Tes IP — Gate 0 API Sendiri (Cadangan ytapi)

Skrip: `scripts/gate0-ip-test.sh` (browse + player + lrclib).
Keputusan pohon: lihat `docs/API-OWN-DESIGN.md` §6.

## Baseline — VM Muse (bukan VPS), 2026-12-21 03:00 WIB

| Tes | Hasil |
|---|---|
| browse (home, WEB_REMIX) | PASS — contents diterima |
| player (audio, iOS, BLQPNaBklGA) | PASS — status OK, 2 format audio, itag terbaik 139 |
| lrclib (Denny Caknan — Negoro Angin) | PASS — lirik ditemukan, 1722 karakter |
| IP egress (ifconfig.me) | `2a04:4e41:34:5f45::93d1:5f45` (IPv6) |

Tes ulang dengan `curl -4` dan `curl -6` (paksa IPv4 / IPv6): keduanya
status OK — jadi bukan perbedaan keluarga IP.

## TEMUAN PENTING — blokir YouTube itu INTERMITEN

Tes live Rust `local_fallback` yang SAMA, dari VM yang sama:

- **02:14 WIB: 2 gagal** — `live_local_home_search_audio` dan
  `live_fallback_search_and_audio_when_ytapi_dead` gagal dengan
  `LOGIN_REQUIRED: Sign in to confirm you're not a bot`.
- **03:00 WIB: 4 lolos, 0 gagal** — semua tes live fallback lolos,
  termasuk audio Lokal.

Artinya: **satu kali PASS tidak membuktikan IP aman selamanya, dan
satu kali FAIL tidak membuktikan IP diblokir permanen.** Blokirnya
datang-pergi dalam hitungan jam. Konsekuensi untuk Gate 0 di VPS:

- Bila tes VPS PASS → lanjut bangun, tapi monitoring (§7 desain) wajib;
  ulangi tes berkala.
- Bila tes VPS FAIL → **ulangi di jam berbeda sebelum menyimpulkan.**
  Hanya bila gagal berulang kali (mis. 3x di waktu berbeda) barulah
  simpulkan IP VPS diblokir dan hentikan proyek API sendiri.

## VPS Boxd — MENUNGGU (dijalankan Malik)

| Tes | Hasil | Waktu |
|---|---|---|
| browse (home, WEB_REMIX) | — | — |
| player (audio, iOS, BLQPNaBklGA) | — | — |
| lrclib | — | — |
| IP VPS | — | — |
