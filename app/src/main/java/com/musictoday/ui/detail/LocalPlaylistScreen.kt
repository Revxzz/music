package com.musictoday.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.musictoday.data.local.Playlist
import com.musictoday.data.local.Song
import com.musictoday.ui.player.QueueTrack

/** Metadata antrean dari satu lagu lokal (Room) — sama dengan LibraryScreen. */
internal fun Song.toLocalQueueTrack(): QueueTrack =
    QueueTrack(
        id = id,
        title = title,
        artist = artistName,
        durationSeconds = durationSeconds.toLong(),
        coverUrl = thumbnailUrl,
    )

/**
 * Layar detail playlist lokal (C8, sapu bug runtime 2026-12-22): info
 * playlist + daftar lagu bernomor + putar semua + hapus lagu per baris +
 * hapus playlist. Tap lagu memanggil [onPlaySong] dengan SELURUH daftar
 * lagu + indeks yang ditap (F3) — pemutar mengisi antrean dari daftar itu
 * lalu langsung memutar, sama seperti PlaylistScreen remote.
 *
 * Cover: [Playlist.coverImageUrl] bila ada, kalau tidak thumbnail lagu
 * pertama; bila keduanya kosong, tampil kotak placeholder (bukan hilang).
 */
@Composable
fun LocalPlaylistScreen(
    viewModel: LocalPlaylistViewModel,
    onPlaySong: (List<QueueTrack>, Int) -> Unit,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state) {
        if (state is LocalPlaylistUiState.Deleted) onDeleted()
    }

    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
            Text("← Kembali")
        }
        when (val s = state) {
            is LocalPlaylistUiState.Loading -> LoadingState("Memuat playlist…")
            is LocalPlaylistUiState.Error -> ErrorState(s.message, onRetry = { viewModel.retry() })
            is LocalPlaylistUiState.Deleted -> LoadingState("Playlist dihapus…")
            is LocalPlaylistUiState.Empty -> EmptyState(
                "Playlist \"${s.playlist.name}\" belum berisi lagu.",
            )
            is LocalPlaylistUiState.Success -> {
                val playlist = s.playlist.playlist
                val songs = s.playlist.songs
                val tracks = songs.map { it.toLocalQueueTrack() }
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val coverUrl = playlist.coverImageUrl
                                ?: songs.firstOrNull()?.thumbnailUrl
                            // A9: "" / spasi dari DB diperlakukan seperti
                            // null — AsyncImage(model = "") gagal diam-diam
                            // (konvensi smallThumbnail).
                            if (!coverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = coverUrl,
                                    contentDescription = "Cover ${playlist.name}",
                                    contentScale = ContentScale.Crop,
                                    placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                                    error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                                    modifier = Modifier.size(120.dp),
                                )
                            } else {
                                // Tanpa cover: kotak placeholder seukuran
                                // cover supaya header tidak bergeser.
                                Box(
                                    Modifier
                                        .size(120.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                            }
                            Column(Modifier.padding(start = 16.dp)) {
                                Text(playlist.name, style = MaterialTheme.typography.headlineSmall)
                                playlist.description?.takeIf { it.isNotBlank() }?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    "${songs.size} lagu",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(onClick = { onPlaySong(tracks, 0) }) {
                                Text("▶ Putar semua")
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { viewModel.deletePlaylist() }) {
                                Text("Hapus playlist")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    item { SectionTitle("Daftar lagu") }
                    itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPlaySong(tracks, index) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                (index + 1).toString(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 16.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    song.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${song.artistName} • ${formatDurationSeconds(song.durationSeconds.toULong())}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { viewModel.removeSong(song.id) }) {
                                Text("Hapus")
                            }
                        }
                    }
                }
            }
        }
    }
}
