package com.musictoday.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Bar mini-player (Task 5C) untuk dipasang di bawah layar lain: judul +
 * artis + tombol putar/jeda. Tanpa animasi berat; ketuk bar membuka
 * layar Player penuh lewat [onClick].
 *
 * Stateless murni: tidak menyimpan state apa pun, semua tampil dari
 * parameter. Pemanggil WAJIB hanya me-render MiniPlayer saat ada lagu
 * aktif (ada songId yang sedang diputar/dijeda) — komponen ini tidak
 * memutuskan sendiri kapan tampil. Judul/artis kosong diganti teks
 * pengganti supaya bar tidak pernah tampil kosong.
 */
@Composable
fun MiniPlayer(
    title: String,
    artist: String,
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title.ifBlank { "Judul tidak diketahui" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = artist.ifBlank { "Artis tidak diketahui" },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onTogglePlayPause) {
                Text(if (isPlaying) "Jeda" else "Putar")
            }
        }
    }
}
