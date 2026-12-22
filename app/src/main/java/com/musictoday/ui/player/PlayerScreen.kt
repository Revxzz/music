package com.musictoday.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.musictoday.player.DownloadWorker
import com.musictoday.player.RepeatMode
import com.musictoday.ui.library.AddToPlaylistDialog
import com.musictoday.ui.library.AddToPlaylistViewModel

/**
 * Layar Player (Task 5C): judul/artis/cover, kontrol play/pause/next,
 * sleep timer, dan tombol ke lirik. Bahasa Indonesia; tanpa animasi berat;
 * cover memakai thumbnail kecil (w60/w120) yang dipasok ViewModel.
 *
 * Cover null/blank → placeholder "Tidak ada sampul", bukan crash.
 * Judul/artis kosong dari API sudah diganti teks pengganti oleh ViewModel.
 *
 * [onPrevious]/[onNext] dipanggil saat tombol "Sebelumnya"/"Berikutnya"
 * ditekan — default-nya memakai antrean nyata milik ViewModel
 * (`viewModel.previous()` / `viewModel.next()`, N3); pemanggil BOLEH
 * menimpa dengan logikanya sendiri (mis. `viewModel.previous(id)` /
 * `viewModel.next(id)` dengan id dari antrean pemanggil).
 * [onShowLyrics] membuka [LyricsScreen].
 * [addToPlaylistViewModel] (D1, opsional): bila diisi, tampil tombol
 * "Tambah ke playlist" yang membuka dialog pilih/buat playlist untuk
 * lagu yang sedang diputar.
 */
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    onPrevious: () -> Unit = { viewModel.previous() },
    onNext: () -> Unit = { viewModel.next() },
    onShowLyrics: () -> Unit = {},
    addToPlaylistViewModel: AddToPlaylistViewModel? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Memuat…")
            }
        } else {
            playerContent(state, viewModel, onPrevious, onNext, onShowLyrics, addToPlaylistViewModel)
        }
    }
}

@Composable
private fun playerContent(
    state: PlayerUiState,
    viewModel: PlayerViewModel,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onShowLyrics: () -> Unit,
    addToPlaylistViewModel: AddToPlaylistViewModel?,
) {
    // D1: dialog "Tambah ke playlist" untuk lagu yang sedang diputar.
    var showAddToPlaylist by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        state.error?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        if (state.coverUrl != null) {
            AsyncImage(
                model = state.coverUrl,
                contentDescription = "Sampul album",
                placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.size(240.dp),
            )
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(240.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("Tidak ada sampul")
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(state.title, style = MaterialTheme.typography.titleLarge)
        Text(state.artist, style = MaterialTheme.typography.bodyMedium)
        state.duration?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

        Spacer(Modifier.height(16.dp))
        // D4: progress bar + seek — posisi mengikuti ExoPlayer lewat
        // state (pengamat posisi ViewModel, tick 500 ms); geser =
        // seekPreview saat drag + seekTo sekali saat jari dilepas.
        // Slider mati bila durasi belum diketahui (tidak ada batas atas
        // yang benar untuk dijepit). dragPositionMs lokal supaya nilai
        // yang dilepas adalah nilai drag terakhir, bukan state yang
        // mungkin tertinggal satu frame recomposition.
        var dragPositionMs by remember { mutableStateOf<Long?>(null) }
        val sliderValue = dragPositionMs ?: state.positionMs
        val sliderMax = state.durationMs.coerceAtLeast(1L)
        Column(modifier = Modifier.fillMaxWidth()) {
            Slider(
                value = sliderValue.coerceIn(0L, sliderMax).toFloat(),
                onValueChange = {
                    dragPositionMs = it.toLong()
                    viewModel.seekPreview(it.toLong())
                },
                onValueChangeFinished = {
                    viewModel.seekTo(dragPositionMs ?: state.positionMs)
                    dragPositionMs = null
                },
                valueRange = 0f..sliderMax.toFloat(),
                enabled = state.durationMs > 0,
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(formatMs(sliderValue), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(formatMs(state.durationMs), style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(24.dp))
        // Baris kontrol: Sebelumnya/Putar/Berikutnya. Sebelumnya &
        // Berikutnya TextButton supaya ketiganya muat di layar 360dp.
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onPrevious) {
                Text("Sebelumnya")
            }
            Button(onClick = { viewModel.togglePlayPause() }) {
                Text(if (state.isPlaying) "Jeda" else "Putar")
            }
            TextButton(onClick = onNext) {
                Text("Berikutnya")
            }
        }
        Spacer(Modifier.height(12.dp))
        // N3: shuffle / repeat — warna primer = aktif.
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { viewModel.toggleShuffle() }) {
                Text(
                    if (state.isShuffleEnabled) "Acak: Aktif" else "Acak: Mati",
                    color = if (state.isShuffleEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            TextButton(onClick = { viewModel.toggleRepeatMode() }) {
                Text(
                    when (state.repeatMode) {
                        RepeatMode.OFF -> "Ulang: Mati"
                        RepeatMode.ALL -> "Ulang: Semua"
                        RepeatMode.ONE -> "Ulang: Satu"
                    },
                    color = if (state.repeatMode != RepeatMode.OFF) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        // C5-1: tombol Unduh — satu-satunya pemicu DownloadWorker di
        // aplikasi. Sebelumnya tidak ada UI yang memanggil
        // DownloadWorker.enqueue, jadi fitur unduh tidak terjangkau.
        // Metadata (judul/artis/durasi/cover) dari ViewModel supaya
        // worker bisa memastikan baris `songs` ada sebelum
        // markDownloaded (perbaikan I9). Enqueue unik (KEEP): tap
        // ganda tidak membuat duplikat.
        val context = LocalContext.current
        // B7: tap Unduh bisa gagal SEBELUM worker berjalan (WorkManager
        // tidak ter-init) — enqueue() mengembalikan false, bukan crash.
        // Tampilkan pesan ramah di tempat, jangan diam-diam tidak terjadi
        // apa-apa; status unduhan yang sudah antre/berjalan tetap tampil
        // di Library ("Gagal" bila worker mencatat FAILED).
        var downloadEnqueueError by remember { mutableStateOf(false) }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onShowLyrics) {
                Text("Lirik")
            }
            TextButton(
                onClick = {
                    downloadEnqueueError = false
                    viewModel.currentSongForDownload()?.let { song ->
                        if (!DownloadWorker.enqueue(context, song.id, song)) {
                            downloadEnqueueError = true
                        }
                    }
                },
                enabled = state.songId.isNotBlank() && !state.isLoading,
            ) {
                Text("Unduh")
            }
            // D1: tambah lagu yang sedang diputar ke playlist (pilih
            // yang ada / buat baru). Lagu diambil dari metadata yang
            // sama dengan jalur Unduh di atas.
            if (addToPlaylistViewModel != null) {
                TextButton(
                    onClick = { showAddToPlaylist = true },
                    enabled = state.songId.isNotBlank() && !state.isLoading,
                ) {
                    Text("Tambah ke playlist")
                }
            }
        }
        if (showAddToPlaylist && addToPlaylistViewModel != null) {
            AddToPlaylistDialog(
                viewModel = addToPlaylistViewModel,
                song = viewModel.currentSongForDownload(),
                onDismiss = { showAddToPlaylist = false },
            )
        }
        if (downloadEnqueueError) {
            Text(
                "Unduhan gagal dimulai. Coba lagi.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(Modifier.height(24.dp))
        // D4: antrean — daftar yang akan diputar dalam urutan putar
        // (shuffle ikut di sini); lagu saat ini ditandai dan tidak bisa
        // ditap (sudah diputar); tap lagu lain pindah ke lagu itu.
        // Judul/artis kosong = metadata belum diketahui pemutar.
        if (state.queue.isNotEmpty()) {
            Text("Antrean", style = MaterialTheme.typography.titleSmall)
            LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                itemsIndexed(state.queue) { index, track ->
                    val isCurrent = index == state.queueCurrentIndex
                    TextButton(
                        onClick = { viewModel.playQueueTrack(track.id) },
                        enabled = !isCurrent,
                    ) {
                        Text(
                            text = track.title.ifBlank { "Judul tidak diketahui" } +
                                " — " + track.artist.ifBlank { "Artis tidak diketahui" } +
                                if (isCurrent) " (Sedang diputar)" else "",
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Text("Timer tidur", style = MaterialTheme.typography.titleSmall)
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (minutes in listOf(15, 30, 60)) {
                TextButton(onClick = { viewModel.setSleepTimer(minutes) }) {
                    Text(
                        "$minutes mnt",
                        color = if (state.sleepTimerMinutes == minutes) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
            TextButton(onClick = { viewModel.setSleepTimer(0) }) {
                Text("Matikan")
            }
        }
        state.sleepTimerMinutes?.let {
            Text("Timer tidur aktif: $it menit", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** D4: "m:ss" dari milidetik (label waktu progress bar). */
private fun formatMs(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000
    return "${totalSeconds / 60}:${(totalSeconds % 60).toString().padStart(2, '0')}"
}
