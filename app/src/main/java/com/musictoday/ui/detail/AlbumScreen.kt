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
import androidx.compose.material3.Button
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
 * Layar detail album: cover, info album, daftar track bernomor.
 * Tap track memanggil [onPlaySong] dengan SELURUH daftar track + indeks
 * yang ditap (F3) — pemutar mengisi antrean dari daftar itu lalu langsung
 * memutar (UX-07), bukan hanya membuka player.
 */
@Composable
fun AlbumScreen(
    viewModel: AlbumViewModel,
    onPlaySong: (List<QueueTrack>, Int) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
            Text("← Kembali")
        }
        when (val s = state) {
            is AlbumUiState.Loading -> LoadingState("Memuat album…")
            is AlbumUiState.Error -> ErrorState(s.message, onRetry = { viewModel.retry() })
            // BUG-SWEEP-C7: EmptyState bersama tidak punya tombol muat
            // ulang — pengguna terjebak di layar kosong tanpa jalan
            // kembali kecuali tombol back. Album bisa kosong sesaat
            // (API mengembalikan daftar track kosong), jadi tampilkan
            // tombol "Coba lagi" yang memanggil retry().
            is AlbumUiState.Empty -> AlbumEmptyState(
                message = "Album ini belum berisi lagu.",
                onRetry = { viewModel.retry() },
            )
            is AlbumUiState.Success -> {
                val album = s.album
                // F3: antrean = semua track album, urutan tampil.
                // FR3-12 B5: pakai songQueueTracks (filter isSongItem) —
                // item non-lagu (mis. video) tidak boleh masuk antrean.
                val tracks = songQueueTracks(album.tracks)
                // BUG-SWEEP-C7: album berisi track tapi NOL lagu yang bisa
                // diputar (semua item non-lagu) sebelumnya menampilkan
                // header + "Daftar lagu" tanpa satu pun baris dan tanpa
                // penjelasan — daftar mati yang tidak bisa diputar maupun
                // dimuat ulang. Perlakukan seperti Empty.
                if (tracks.isEmpty()) {
                    AlbumEmptyState(
                        message = "Album ini belum berisi lagu yang bisa diputar.",
                        onRetry = { viewModel.retry() },
                    )
                } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val thumb = album.thumbnails.smallThumbnail()
                            if (thumb != null) {
                                AsyncImage(
                                    model = thumb.url,
                                    contentDescription = "Cover ${album.title}",
                                    contentScale = ContentScale.Crop,
                                    placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                                    error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                                    modifier = Modifier.size(120.dp),
                                )
                            } else {
                                // BUG-SWEEP-C7: tanpa cover, sebelumnya
                                // tidak ada kotak sama sekali — kolom judul
                                // bergeser ke tepi kiri dan header terlihat
                                // berbeda dari album ber-cover. Cadangkan
                                // kotak 120dp sewarna placeholder (pola
                                // MusicItemRow yang mencadangkan Spacer
                                // 48dp bila thumb null).
                                Box(
                                    modifier = Modifier
                                        .size(120.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                            }
                            Column(Modifier.padding(start = 16.dp)) {
                                Text(album.title, style = MaterialTheme.typography.headlineSmall)
                                // BUG-SWEEP-C7: artists kosong sebelumnya
                                // merender Text("") — baris kosong di
                                // header. Sembunyikan bila tidak ada nama.
                                val artistText = album.artists.joinToString(", ")
                                if (artistText.isNotBlank()) {
                                    Text(
                                        artistText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val meta = buildList {
                                    album.year?.let { add(it.toString()) }
                                    add("${album.trackCount} lagu")
                                    album.duration?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }.joinToString(" • ")
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        album.description?.takeIf { it.isNotBlank() }?.let {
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
                    itemsIndexed(album.tracks) { index, track ->
                        // Nomor dari API (index 0-based) bila ada, kalau tidak urutan tampil.
                        val number = (track.index?.toInt()?.plus(1) ?: (index + 1)).toString()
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
                                    val queueIndex = album.tracks.take(index).count(::isSongItem)
                                    onPlaySong(tracks, queueIndex)
                                }
                            },
                            leading = {
                                Text(
                                    number,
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
}

/**
 * Status kosong khusus album (BUG-SWEEP-C7): pesan + tombol muat ulang.
 * Sengaja lokal di file ini, bukan mengubah [EmptyState] bersama di
 * ArtistScreen.kt (dipakai Artist/Playlist/Moods — di luar modul ini).
 */
@Composable
private fun AlbumEmptyState(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Text(message, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRetry) { Text("Coba lagi") }
        }
    }
}
