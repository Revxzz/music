package com.musictoday.ui.detail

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.musictoday.data.smallThumbnail
import com.musictoday.ui.player.QueueTrack
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.Thumbnail

// ---------------------------------------------------------------------------
// Helper bersama layar detail (internal, satu paket ui.detail).
// ---------------------------------------------------------------------------

/** Thumbnail kecil (<= 120) dari daftar thumbnail detail; fallback ke yang terkecil. */
internal fun List<Thumbnail>.smallThumbnail(): Thumbnail? {
    // Abaikan URL kosong: AsyncImage(model = "") gagal diam-diam.
    val usable = filter { it.url.isNotBlank() }
    return usable.filter { (it.width?.toInt() ?: Int.MAX_VALUE) <= 120 }
        .maxByOrNull { it.width?.toInt() ?: 0 }
        ?: usable.minByOrNull { it.width?.toInt() ?: Int.MAX_VALUE }
}

/** "m:ss" dari durasi detik; "-" bila tidak ada. */
internal fun formatDurationSeconds(seconds: ULong?): String {
    if (seconds == null) return "-"
    val total = seconds.toLong()
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/** Subjudul baris item: subtitle bila ada isinya, bila kosong/null pakai nama artis. */
internal fun musicItemSubtitle(item: MusicItem): String =
    item.subtitle?.takeIf { it.isNotBlank() }
        ?: item.artists.joinToString(", ") { it.name }

/** Satu baris item musik: thumbnail kecil + judul + subjudul, bisa diklik. */
@Composable
internal fun MusicItemRow(
    item: MusicItem,
    onClick: () -> Unit,
    leading: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) { leading() }
        } else {
            val thumb = item.smallThumbnail()
            if (thumb != null) {
                AsyncImage(
                    model = thumb.url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                    error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.size(48.dp),
                )
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // C6: subtitle "" (bukan null) sebelumnya menelan fallback nama
            // artis — `subtitle ?: artis` tidak jatuh ke artis bila subtitle
            // string kosong dari API (Rust: Option<String>, "" = Some("")).
            val sub = musicItemSubtitle(item)
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val dur = formatDurationSeconds(item.durationSeconds)
        if (dur != "-") {
            Text(
                text = dur,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Judul section di layar detail. */
@Composable
internal fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** Status memuat (tengah layar). */
@Composable
internal fun LoadingState(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Status error sebagai teks + tombol coba lagi (bukan crash). */
@Composable
internal fun ErrorState(message: String, onRetry: () -> Unit) {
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

/** Status kosong sebagai teks (pola Home) — bukan layar kosong tanpa keterangan. */
@Composable
internal fun EmptyState(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(24.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Layar detail artis.
// ---------------------------------------------------------------------------

/**
 * Layar detail artis: header (nama, pelanggan, deskripsi) + sections.
 *
 * Fix Pass 3 (F3, sisa): [onItemClick] menerima item yang ditap +
 * antrean lagu artis itu ([artistSongQueue] — semua lagu dari semua
 * section, urutan tampil), pola yang sama dengan Home/Search. Pemanggil
 * ([onSongFromList] di NavGraph) mengisi antrean dari daftar itu lalu
 * memutar lagu yang ditap (UX-07); item non-lagu (album/playlist/artis)
 * tetap diarahkan ke layar detailnya.
 */
@Composable
fun ArtistScreen(
    viewModel: ArtistViewModel,
    onItemClick: (MusicItem, List<QueueTrack>) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
            Text("← Kembali")
        }
        when (val s = state) {
            is ArtistUiState.Loading -> LoadingState("Memuat artis…")
            is ArtistUiState.Error -> ErrorState(s.message, onRetry = { viewModel.retry() })
            is ArtistUiState.Empty -> EmptyState("Belum ada lagu atau album untuk artis ini.")
            is ArtistUiState.Success -> {
                val artist = s.artist
                // F3: antrean = semua lagu artis ini (semua section),
                // urutan tampil; dipakai tiap baris di bawah.
                val queue = artistSongQueue(artist)
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            val thumb = artist.thumbnails.smallThumbnail()
                            if (thumb != null) {
                                AsyncImage(
                                    model = thumb.url,
                                    contentDescription = "Foto ${artist.name}",
                                    contentScale = ContentScale.Crop,
                                    placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                                    error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                                    modifier = Modifier
                                        .size(96.dp)
                                        .clip(CircleShape),
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            Text(artist.name, style = MaterialTheme.typography.headlineSmall)
                            artist.subscribers?.let {
                                Text(
                                    "$it pelanggan",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            artist.description?.takeIf { it.isNotBlank() }?.let {
                                Spacer(Modifier.height(8.dp))
                                Text(it, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    artist.sections.forEach { section ->
                        item { SectionTitle(section.title) }
                        items(section.items) { item ->
                            MusicItemRow(item = item, onClick = { onItemClick(item, queue) })
                        }
                    }
                }
            }
        }
    }
}
