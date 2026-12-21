# Proposal wiring Player/Lyrics/MiniPlayer — agen #8 (UI Player/Lyrics)

Tanggal: 2026-12-20. Penulis: agen #8. File ini PROPOSAL, bukan implementasi —
file yang disebut di bawah BUKAN milik agen #8, jadi tidak diedit.

## Temuan

Komponen `ui/player/*` sudah siap, tetapi **belum terhubung ke mana pun**:

1. `NavGraph.kt` rute `PLAYER` dan `LYRICS` masih `PlaceholderScreen`
   ("Player — segera hadir", "Lirik — segera hadir").
2. `navigateToItem()` mengarah ke `Routes.PLAYER` tanpa membawa id lagu —
   rute `PLAYER = "player"` tidak punya argumen `{id}`.
3. `MiniPlayer` tidak dipakai di file mana pun (grep: nol pemakaian di luar
   `ui/player/`).
4. Tidak ada sumber `positionMs` — `PlayerRepository` tidak mengekspos
   posisi playback, `PlaybackService` juga belum (dicek 2026-12-20).

## Akibat bila tidak di-wiring

- Prioritas #6 RATING-ANALYSIS ("lirik benar-benar sinkron") tidak
  tercapai: `LyricsScreen` menerima `positionMs` tapi tidak ada yang
  mengumpankannya, jadi highlight tidak pernah bergerak.
- Prioritas #1 (musik tidak mati di background) tetap di tangan
  `PlaybackService`; sisi UI sudah aman (gagal putar → teks error, bukan
  crash — lihat `PlayerViewModel.togglePlayPause`).
- MiniPlayer tidak pernah tampil, padahal kontraknya "hanya saat ada lagu".

## Proposal patch (untuk pemilik file terkait)

### A. NavGraph.kt (pemilik: agen 5A / koordinator)

- Ubah rute jadi `PLAYER = "player/{id}"` + `fun player(id: String)`.
- `navigateToItem()`: lagu → `navController.navigate(Routes.player(item.id))`,
  dan teruskan cover dari `item.smallThumbnail()?.url` ke
  `PlayerViewModelFactory(songId, repository, playerRepo, coverUrl)`.
- `composable(Routes.PLAYER)`: bangun `PlayerViewModel` via factory,
  `PlayerScreen(viewModel, onPrevious = { /* id sebelumnya dari antrean,
  lalu viewModel.previous(id) */ }, onNext = { ... viewModel.next(id) ... },
  onShowLyrics = { navController.navigate(Routes.LYRICS) })`.
  `PlayerRepository` perlu disediakan dari `MusicTodayApp`/DI yang sama
  dengan `PlaybackService` (jangan buat instance kedua).
- `composable(Routes.LYRICS)`: bangun `LyricsViewModel(songId, artist,
  title, repository)` + `LyricsScreen(viewModel, positionMs = <posisi>)`.

### B. MainActivity.kt — MiniPlayer kondisional (pemilik: koordinator)

- Render `MiniPlayer` di `Scaffold` (di atas `BottomNavBar`) HANYA bila ada
  lagu aktif; `onClick` → `navController.navigate(Routes.player(id))`,
  `onTogglePlayPause` → `viewModel.togglePlayPause()` / repository yang sama.
- Butuh satu sumber "now playing" bersama (songId + judul + artis +
  isPlaying) — saat ini belum ada; jangan duplikasi state di tiap layar.

### C. Sumber positionMs untuk lirik (pemilik: Playback Engineer)

- `PlaybackService`/`PlayerRepository` perlu mengekspos posisi playback
  (mis. `StateFlow<Long>` yang di-poll dari ExoPlayer tiap ~500 ms) lalu
  diumpankan ke `LyricsScreen(positionMs = ...)`.
- Sisi UI sudah siap: `LyricsViewModel.updatePosition()` + ingat posisi
  terakhir saat reload (`lastPositionMs`), jadi highlight tidak reset ke
  -1 bila lirik dimuat ulang di tengah lagu.

## Yang SUDAH dikerjakan agen #8 (bukan proposal)

- `PlayerViewModel.previous(id)` baru (via `PlayerRepository.next(id)`,
  karena repository tidak punya `previous()` khusus); `next()` gagal →
  `isPlaying = false`; judul/artis kosong → teks pengganti; `coverUrl`
  blank → null; `CancellationException` tidak lagi ditelan.
- `PlayerScreen`: tombol "Sebelumnya" (`onPrevious`), kontrol dua baris.
- `LyricsViewModel`: posisi terakhir dipertahankan saat reload.
- `MiniPlayer`: stateless + fallback judul/artis kosong; KDoc menegaskan
  pemanggil yang memutuskan visibilitas.
- Tes: +8 `PlayerViewModelTest`, +6 `LyricsViewModelTest`.
- Status tes: **BELUM TERVERIFIKASI** — Gradle tidak bisa jalan di VM ini
  (blocker approval, sama seperti Task 3/4/5).
