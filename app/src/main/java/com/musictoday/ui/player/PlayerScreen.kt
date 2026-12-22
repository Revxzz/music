package com.musictoday.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.musictoday.player.DownloadWorker
import com.musictoday.player.RepeatMode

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
 */
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    onPrevious: () -> Unit = { viewModel.previous() },
    onNext: () -> Unit = { viewModel.next() },
    onShowLyrics: () -> Unit = {},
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
            playerContent(state, viewModel, onPrevious, onNext, onShowLyrics)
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
) {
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
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onShowLyrics) {
                Text("Lirik")
            }
            TextButton(
                onClick = {
                    viewModel.currentSongForDownload()?.let { song ->
                        DownloadWorker.enqueue(context, song.id, song)
                    }
                },
                enabled = state.songId.isNotBlank() && !state.isLoading,
            ) {
                Text("Unduh")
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
