package com.musictoday.ui.detail

import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage

import com.musictoday.ui.player.QueueTrack
import com.musictoday.ui.player.isSongItem
import com.musictoday.ui.player.songQueueTracks

/**
 * Layar detail playlist: info playlist + daftar track bernomor.
 * Tap track memanggil [onPlaySong] dengan SELURUH daftar track + indeks
 * yang ditap (F3) — pemutar mengisi antrean dari daftar itu lalu langsung
 * memutar (UX-07), bukan hanya membuka player.
 */
@Composable
fun PlaylistScreen(
    viewModel: PlaylistViewModel,
    onPlaySong: (List<QueueTrack>, Int) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
            Text("← Kembali")
        }
        when (val s = state) {
            is PlaylistUiState.Loading -> LoadingState("Memuat playlist…")
            is PlaylistUiState.Error -> ErrorState(s.message, onRetry = { viewModel.retry() })
            is PlaylistUiState.Empty -> EmptyState("Playlist ini belum berisi lagu.")
            is PlaylistUiState.Success -> {
                val playlist = s.playlist
                // F3: antrean = semua track playlist, urutan tampil.
                // FR3-12 B5: pakai songQueueTracks (filter isSongItem) —
                // item non-lagu (mis. video) tidak boleh masuk antrean.
                val tracks = songQueueTracks(playlist.tracks)
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val thumb = playlist.thumbnails.smallThumbnail()
                            if (thumb != null) {
                                AsyncImage(
                                    model = thumb.url,
                                    contentDescription = "Cover ${playlist.title}",
                                    contentScale = ContentScale.Crop,
                                    placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                                    error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                                    modifier = Modifier.size(120.dp),
                                )
                            } else {
                                // C8: tanpa thumbnail, cover hilang total dan
                                // header bergeser — tampilkan placeholder
                                // seukuran cover supaya layout stabil.
                                Box(
                                    Modifier
                                        .size(120.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                            }
                            Column(Modifier.padding(start = 16.dp)) {
                                Text(playlist.title, style = MaterialTheme.typography.headlineSmall)
                                playlist.author?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val meta = buildList {
                                    playlist.year?.let { add(it.toString()) }
                                    add("${playlist.trackCount} lagu")
                                    playlist.duration?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }.joinToString(" • ")
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        playlist.description?.takeIf { it.isNotBlank() }?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                it,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    item { SectionTitle("Daftar lagu") }
                    itemsIndexed(playlist.tracks) { index, track ->
                        MusicItemRow(
                            item = track,
                            // BUG-SWEEP-B1 butir 19 (lengkapkan filter
                            // FR3-12 B5 di atas): `tracks` sudah terfilter
                            // isSongItem, jadi indeks tampil belum tentu
                            // sama dengan indeks antrean — hitung posisi
                            // lagu ini di antrean dari jumlah lagu sebelum
                            // indeks tampil (benar juga bila id lagu
                            // duplikat). Baris non-lagu tidak memutar
                            // apa-apa, bukan lagu yang salah.
                            onClick = {
                                if (isSongItem(track)) {
                                    val queueIndex = playlist.tracks.take(index).count(::isSongItem)
                                    onPlaySong(tracks, queueIndex)
                                }
                            },
                            leading = {
                                Text(
                                    (index + 1).toString(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
