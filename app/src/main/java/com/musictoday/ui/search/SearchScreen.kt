package com.musictoday.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.musictoday.data.local.Song
import com.musictoday.data.smallThumbnail
import com.musictoday.ui.library.AddToPlaylistDialog
import com.musictoday.ui.library.AddToPlaylistViewModel
import com.musictoday.ui.player.QueueTrack
import com.musictoday.ui.player.isSongItem
import com.musictoday.ui.player.songQueueTracks
import com.musictoday.ui.player.toQueueTrack
import com.musictoday.ui.player.toSong
import uniffi.musictoday_core.MusicItem

/**
 * Layar Search (Task 5A): kolom cari + chip filter
 * (Semua/Lagu/Album/Artis/Playlist) + hasil teratas + daftar hasil.
 * Thumbnail memakai [MusicItem.smallThumbnail] (w60/w120).
 * Tanpa animasi berat.
 *
 * Fix Pass 2 (F3): [onItemClick] menerima item yang ditap + antrean
 * lagu dari hasil pencarian saat itu, supaya tap lagu mengisi antrean
 * dari hasil tersebut (bukan hanya membuka player).
 *
 * D1: [addToPlaylistViewModel] (opsional) — bila diisi, tiap baris lagu
 * mendapat tombol "+ Playlist" yang membuka dialog pilih/buat playlist
 * untuk lagu itu (tanpa mengubah perilaku tap baris).
 */
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onItemClick: (MusicItem, List<QueueTrack>) -> Unit,
    addToPlaylistViewModel: AddToPlaylistViewModel? = null,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val query by viewModel.query.collectAsState()
    val selectedFilter by viewModel.selectedFilter.collectAsState()
    // D1: lagu yang sedang dipilih untuk dialog "Tambah ke playlist".
    var pendingSong by remember { mutableStateOf<Song?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { viewModel.onQueryChange(it) },
            placeholder = { Text("Cari lagu, artis, album...") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(SearchFilter.entries) { filter ->
                FilterChip(
                    selected = filter == selectedFilter,
                    onClick = { viewModel.onFilterSelected(filter) },
                    label = { Text(filter.label) },
                )
            }
        }

        when (val state = uiState) {
            SearchUiState.Idle -> CenteredText("Ketik untuk mulai mencari.")

            SearchUiState.Loading -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            is SearchUiState.Error -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { viewModel.retry() }) {
                        Text("Coba lagi")
                    }
                }
            }

            // Empty menjelaskan filter yang aktif: chip tidak pernah tahu
            // jumlah hasil tiap filter tanpa 5 panggilan API (boros kuota
            // HP kentang), jadi penjelasan ditampilkan di sini, bukan
            // dengan menyembunyikan chip.
            SearchUiState.Empty -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    val message = if (selectedFilter == SearchFilter.ALL) {
                        "Tidak ada hasil untuk \"$query\"."
                    } else {
                        "Tidak ada ${selectedFilter.label.lowercase()} untuk \"$query\"."
                    }
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                    if (selectedFilter != SearchFilter.ALL) {
                        Text(
                            "Coba ubah filter atau kata kunci.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = { viewModel.onFilterSelected(SearchFilter.ALL) }) {
                            Text("Tampilkan Semua")
                        }
                    }
                }
            }

            is SearchUiState.Success -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // F3: antrean = lagu-lagu hasil pencarian (teratas + daftar).
                val topResult = state.topResult
                val queue = songQueueTracks(listOfNotNull(topResult) + state.results)
                if (topResult != null) {
                    item {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                "Hasil teratas",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            MusicItemRow(
                                item = topResult,
                                onClick = { onItemClick(topResult, queue) },
                                // D1: hanya lagu yang bisa masuk playlist.
                                onAddToPlaylist = if (addToPlaylistViewModel != null && isSongItem(topResult)) {
                                    { pendingSong = topResult.toQueueTrack().toSong() }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
                items(state.results) { item ->
                    MusicItemRow(
                        item = item,
                        onClick = { onItemClick(item, queue) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                        // D1: hanya lagu yang bisa masuk playlist.
                        onAddToPlaylist = if (addToPlaylistViewModel != null && isSongItem(item)) {
                            { pendingSong = item.toQueueTrack().toSong() }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
    // D1: dialog "Tambah ke playlist" untuk lagu yang dipilih di atas.
    if (pendingSong != null && addToPlaylistViewModel != null) {
        AddToPlaylistDialog(
            viewModel = addToPlaylistViewModel,
            song = pendingSong,
            onDismiss = { pendingSong = null },
        )
    }
}

@Composable
private fun CenteredText(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(24.dp),
        )
    }
}

/** Baris hasil pencarian: thumbnail kecil di kiri, judul + subtitle di kanan. */
@Composable
fun MusicItemRow(
    item: MusicItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // D1: bila diisi, tampil tombol "+ Playlist" di ujung baris.
    onAddToPlaylist: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = item.smallThumbnail()?.url,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
            error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(6.dp)),
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            // D1: bobot supaya tombol "+ Playlist" menempel di ujung
            // kanan; tanpa tombol, kolom tetap selebar sebelumnya
            // (weight hanya membagi sisa ruang di baris).
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = item.subtitle
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onAddToPlaylist != null) {
            TextButton(onClick = onAddToPlaylist) {
                Text("+ Playlist")
            }
        }
    }
}
