# Tim Profesional — Rebuild MusicToday (minimal 25 AI agent)

- **Dibentuk:** 2026-12-20 ~23:00 WIB, atas perintah Malik.
- **Tech Lead / Koordinator:** koordinator tim (commit + LEDGER.md + ruling).
- **Cabang:** `plan/rebuild-2026-12-20`. **Aturan tim:** satu agen = satu paket
  kerja + satu area file; pekerja TIDAK commit, TIDAK edit LEDGER.md;
  TIDAK menjalankan Gradle (blocker approval, timeout 3x); yang tidak bisa
  diverifikasi ditulis BELUM TERVERIFIKASI; tidak ada instal APK, upload,
  atau commit secret/keystore/password/token.
- **Agen di luar tim ini (sejajar, jangan diduplikasi):** 1 agen Task 8
  (mode cadangan Lokal, sedang jalan) + 1 agen revisi putaran 2 (M4–M6,
  M9–M12, M14–M15, #12, #15, #16, sedang jalan). File yang sedang mereka
  ubah = file panas, TIDAK boleh disentuh tim ini.

## Daftar 25 agen pekerja

| # | Peran | Paket kerja | File yang boleh disentuh |
|---|-------|-------------|--------------------------|
| 2 | Rust Core Lead | Probe live filter search (albums/artists/playlists — belum ter-probe) | `scripts/probe_filters.py` (baru), `core/tests/live_filters.rs` (baru) |
| 3 | Rust Bridge Engineer | Verifikasi sinkron .so ↔ binding; tes bridge tambahan | `core/tests/bridge.rs`, `core/BRIDGE.md`, `docs/analysis/BRIDGE-VERIFICATION.md` (baru) |
| 4 | Playback Engineer | Kontrak AudioSource + review PlaybackService (read-only) | `app/.../player/AudioSource.kt`, `app/src/test/.../player/AudioSourceContractTest.kt` (baru), `docs/analysis/PLAYBACK-REVIEW.md` (baru) |
| 5 | Room/Library Engineer | Entity + MusicDatabase; tes entity baru | `app/.../data/local/*Entity.kt`, `MusicDatabase.kt`, `app/src/test/.../data/local/EntityTest.kt` (baru) |
| 6 | UI Home/Search Engineer | Perbaiki Home/Search UI (debounce, filter, state) | `app/.../ui/home/*`, `app/.../ui/search/SearchScreen.kt`, `app/src/test/.../ui/search/SearchViewModelTest.kt`, `app/src/test/.../ui/home/HomeViewModelTest.kt` |
| 7 | UI Detail Engineer | Perbaiki layar Artist/Album/Playlist/Moods | `app/.../ui/detail/*` (8 file + 4 file tes) |
| 8 | UI Player/Lyrics Engineer | Perbaiki Player/Lyrics/MiniPlayer | `app/.../ui/player/*` (5 file + 2 file tes) |
| 9 | Navigation & App Wiring Engineer | Navigasi + MainActivity; review wiring MusicTodayApp (read-only, file panas) | `app/.../ui/navigation/NavGraph.kt`, `app/.../MainActivity.kt`, `docs/analysis/WIRING-REVIEW.md` (baru) |
| 10 | QA Lead | Strategi tes + matriks cakupan | `docs/analysis/TEST-PLAN.md` (baru) |
| 11 | QA Rust | Tes Rust edge case tambahan | `core/tests/edge_cases.rs` (baru) |
| 12 | QA Kotlin | Tes parseLrc kanonis | `app/src/test/.../data/ParseLrcTest.kt` (baru) |
| 13 | QA Download | Tes RustDownloadUrlProvider | `app/src/test/.../player/RustDownloadUrlProviderTest.kt` (baru) |
| 14 | Performance Engineer | Ukur tanpa APK (.so, dex, resource); anggaran ≤5 MB / RAM <100 MB / cold start <2 dtk | `scripts/measure-apk.sh`, `docs/PERF-BUDGET.md` (baru) |
| 15 | Security Auditor | Audit keamanan | `docs/analysis/SECURITY-AUDIT.md` (baru) |
| 16 | Bug Fixer A | Verifikasi perbaikan putaran 2 (Rust via cargo test; Kotlin via review diff) | `core/tests/regression_r2.rs` (baru), `docs/analysis/R2-VERIFICATION.md` (baru) |
| 17 | Bug Fixer B | M7 (ruling BARU 22:56 WIB: search DI-CACHE, TTL 300 dtk, kunci per query+filter): tulis tes RED + proposal implementasi SAJA — implementasi dikerjakan agen revisi berikutnya, bukan tim ini | `core/tests/search_cache.rs` (baru), `docs/analysis/M7-PROPOSAL.md` (baru) |
| 18 | Bug Fixer C | SearchViewModel collect → collectLatest (batalkan pencarian mid-flight) | `app/.../ui/search/SearchViewModel.kt`, `app/src/test/.../ui/search/SearchCancelTest.kt` (baru) |
| 19 | UX Reviewer | Review alur pengguna, empty/error/loading state | `docs/analysis/UX-REVIEW.md` (baru) |
| 20 | Accessibility Reviewer | Kontras, ukuran teks, TalkBack, navigasi | `docs/analysis/A11Y-REVIEW.md` (baru) |
| 21 | Lyrics Specialist | Edge case LRC (kosong, offset, multi-bahasa, tak sinkron) | `app/src/test/.../data/LrcParserTest.kt` (baru), `docs/analysis/LYRICS-REVIEW.md` (baru) |
| 22 | Release Engineer | Task 7: versioning, release notes, checklist (TANPA keystore/password) | `docs/RELEASE.md` (baru) |
| 23 | Fallback Coordinator | Task 8: ambil hasil agen Task 8 dari repo, verifikasi via cargo test | `docs/analysis/TASK8-INTEGRATION.md` (baru) |
| 24 | Docs Writer | README + arsitektur | `README.md` (baru), `docs/ARCHITECTURE.md` (baru) |
| 25 | Final Reviewer | Review independen seluruh branch (hanya kode ter-commit di HEAD) | `docs/analysis/FINAL-REVIEW.md` (baru) |
| 26 | Regression Tester | Baseline cargo test + probe API, lalu ulangi setelah semua perbaikan | `docs/analysis/REGRESSION-REPORT.md` (baru) |

## Status (SELESAI — 25/25 agen menyerahkan laporan, 2026-12-20 ~23:55 WIB)

- Task 1–5 kode selesai & ter-commit; Rust `cargo test` **93 lolos, 0 gagal**
  (naik dari 52 setelah Task 8 + M7 + tes baru tim); live 15 lolos,
  1 flaky (LOGIN_REQUIRED YouTube intermiten di local_fallback live).
- Task 6: `scripts/measure-apk.sh` diperkuat + `docs/PERF-BUDGET.md` —
  kesimpulan: APK ≤5 MB hanya mungkin arm64-only + strip (perlu keputusan
  Malik). Task 7: `docs/RELEASE.md` + checklist (keystore K1–K6 menunggu
  Malik). Task 8: kode selesai + `.so` di-rebuild; sisa penanda UI
  "mode cadangan" + expose `fallback_active` via bridge.
- M7: DIIMPLEMENTASIKAN selama jendela tim (SEARCH_TTL_SECS = 300);
  tes RED search_cache kini hijau.
- Blocker utama: tes Kotlin 106+ buah (0 dieksekusi) + build APK terblokir
  approval Gradle (timeout 3x) — jangan retry tanpa Malik meminta.
- Fix pass berikutnya (belum dikerjakan): I2, N2, N3, N4, N5, N6, N7,
  S-01/S-02/S-05, M6-sisa, parse_download check_success, I6-tes#3,
  penanda UI mode cadangan, `@RunWith` LibraryTest. Detail: LEDGER.md.
- Target selesai tim: Task 6, 7, 8 selesai (atau tercatat blokir dengan
  jelas), semua bug Critical/Important habis, final review + fix pass
  Critical/Important selesai.
