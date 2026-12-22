package com.musictoday.ui.library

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.musictoday.crash.CrashLog
import com.musictoday.data.local.Download
import com.musictoday.data.local.DownloadStatus
import com.musictoday.data.local.PlaylistWithSongs
import com.musictoday.data.local.Song
import com.musictoday.ui.player.QueueTrack

/** Metadata antrean dari satu lagu lokal (Room). */
private fun Song.toQueueTrack(): QueueTrack =
    QueueTrack(
        id = id,
        title = title,
        artist = artistName,
        durationSeconds = durationSeconds.toLong(),
        coverUrl = thumbnailUrl,
    )

/**
 * Layar Library (Task 5, fix pass N2): favorit, unduhan, riwayat, dan
 * playlist buatan pengguna — semua dari [LibraryUiState] milik
 * [LibraryViewModel]. Tap lagu memanggil [onSongClick] dengan antrean
 * seksi itu + indeks yang ditap (F3, fix pass 2); pemutar mengisi
 * antrean dari seksi tersebut lalu langsung memutar (UX-07).
 * Unduhan tidak menyimpan judul/artis — antreannya hanya id, metadata
 * dimuat pemutar lewat audio() (N9: jalur ini tetap 2 panggilan).
 *
 * Error ditampilkan sebagai teks Indonesia + tombol coba lagi, bukan crash
 * (pola layar detail). Seksi yang kosong menampilkan empty state teks.
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onSongClick: (List<QueueTrack>, Int) -> Unit,
    onPlaylistClick: (Long) -> Unit = {},
    // D1 (opsional): bila diisi, baris lagu mendapat tombol "Playlist"
    // dan seksi Playlist mendapat tombol "Buat playlist" — keduanya
    // membuka dialog pilih/buat playlist; playlist baru langsung muncul
    // di seksi ini karena dialog memicu refresh() lewat onPlaylistChanged.
    addToPlaylistViewModel: AddToPlaylistViewModel? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // D1: lagu yang dipilih untuk dialog, atau dialog buat-baru saja.
    var pendingSong by remember { mutableStateOf<Song?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    // Ada data = salah satu seksi sudah terisi dari muatan sebelumnya.
    val hasData = state.favorites.isNotEmpty() || state.history.isNotEmpty() ||
        state.playlists.isNotEmpty() || state.downloads.isNotEmpty()
    val errorMessage = state.error

    Column(modifier.fillMaxSize()) {
        Text(
            text = "Library",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        when {
            // C4: spinner / error layar penuh HANYA bila belum ada data.
            // Dulu error != null selalu menelan seluruh layar: gagal hapus
            // favorit / hapus playlist / refresh ulang membuat library
            // yang sudah valid (state tetap menyimpan list-nya) hilang
            // di balik layar error, dan tiap hapus mem-flash spinner
            // karena refresh() menyalakan isLoading. Kini data yang
            // sudah ada tetap tampil; error jadi banner di atas konten.
            state.isLoading && !hasData -> LibraryLoadingState("Memuat library…")
            errorMessage != null && !hasData -> LibraryErrorState(
                message = errorMessage,
                onRetry = { viewModel.refresh() },
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (errorMessage != null) {
                    item {
                        LibraryErrorBanner(
                            message = errorMessage,
                            onRetry = { viewModel.refresh() },
                        )
                    }
                }
                // F3: antrean tiap seksi, dibangun sekali dari state.
                val favoriteTracks = state.favorites.map { it.toQueueTrack() }
                val downloadTracks = state.downloads.map { QueueTrack(it.songId) }
                val historyTracks = state.history.map { it.toQueueTrack() }
                item { LibrarySectionTitle("Favorit") }
                if (state.favorites.isEmpty()) {
                    item { LibraryEmptyText("Belum ada favorit") }
                } else {
                    itemsIndexed(state.favorites, key = { _, song -> song.id }) { index, song ->
                        LibrarySongRow(
                            song = song,
                            onClick = { onSongClick(favoriteTracks, index) },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // D1: tambah lagu favorit ke playlist.
                                    if (addToPlaylistViewModel != null) {
                                        TextButton(onClick = { pendingSong = song }) {
                                            Text("Playlist")
                                        }
                                    }
                                    TextButton(onClick = { viewModel.removeFavorite(song.id) }) {
                                        Text("Hapus")
                                    }
                                }
                            },
                        )
                    }
                }
                item { LibrarySectionTitle("Unduhan") }
                if (state.downloads.isEmpty()) {
                    item { LibraryEmptyText("Belum ada unduhan") }
                } else {
                    itemsIndexed(state.downloads, key = { _, download -> download.songId }) { index, download ->
                        LibraryDownloadRow(
                            download = download,
                            onClick = { onSongClick(downloadTracks, index) },
                        )
                    }
                }
                item { LibrarySectionTitle("Riwayat") }
                if (state.history.isEmpty()) {
                    item { LibraryEmptyText("Belum ada riwayat") }
                } else {
                    itemsIndexed(state.history, key = { _, song -> song.id }) { index, song ->
                        LibrarySongRow(
                            song = song,
                            onClick = { onSongClick(historyTracks, index) },
                            // D1: tambah lagu riwayat ke playlist.
                            trailing = if (addToPlaylistViewModel != null) {
                                {
                                    TextButton(onClick = { pendingSong = song }) {
                                        Text("Playlist")
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
                item {
                    LibrarySectionTitle(
                        title = "Playlist",
                        // D1: buat playlist baru (dialog mode buat saja).
                        trailing = if (addToPlaylistViewModel != null) {
                            {
                                TextButton(onClick = { showCreateDialog = true }) {
                                    Text("Buat playlist")
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
                if (state.playlists.isEmpty()) {
                    item { LibraryEmptyText("Belum ada playlist") }
                } else {
                    items(state.playlists, key = { it.playlist.id }) { playlistWithSongs ->
                        LibraryPlaylistRow(
                            playlistWithSongs = playlistWithSongs,
                            onClick = { onPlaylistClick(playlistWithSongs.playlist.id) },
                            onDelete = {
                                viewModel.deletePlaylist(playlistWithSongs.playlist.id)
                            },
                        )
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
                // A12 (2026-12-22): akses persisten ke log crash — tidak
                // ada layar Settings di aplikasi, jadi tombol "Bagikan
                // log crash" tinggal di sini (tab Library). Seksi hanya
                // muncul bila ada file log; tanpa log, layar tidak
                // berubah sama sekali.
                item { CrashLogSection() }
            }
        }
    }
    // D1: dialog "Tambah ke playlist" (lagu favorit/riwayat) dan dialog
    // "Buat playlist" (seksi Playlist). Perubahan yang berhasil memicu
    // refresh() supaya playlist baru langsung muncul di seksi ini.
    if (addToPlaylistViewModel != null && pendingSong != null) {
        AddToPlaylistDialog(
            viewModel = addToPlaylistViewModel,
            song = pendingSong,
            onPlaylistChanged = { viewModel.refresh() },
            onDismiss = { pendingSong = null },
        )
    }
    if (addToPlaylistViewModel != null && showCreateDialog) {
        AddToPlaylistDialog(
            viewModel = addToPlaylistViewModel,
            song = null,
            onPlaylistChanged = { viewModel.refresh() },
            onDismiss = { showCreateDialog = false },
        )
    }
}

/**
 * Seksi log crash (A12, 2026-12-22): hanya tampil bila ada file log
 * dari crash sebelumnya. "Bagikan log crash" membuka chooser share
 * sistem (Intent biasa, tanpa kirim otomatis); file dipertahankan
 * setelah dibagikan, "Hapus" menghapusnya dan menyembunyikan seksi.
 */
@Composable
private fun CrashLogSection() {
    val context = LocalContext.current
    var logExists by remember { mutableStateOf(CrashLog.hasCrashLog(context)) }
    if (!logExists) return
    LibrarySectionTitle("Log crash")
    Text(
        text = "Aplikasi pernah tertutup tiba-tiba. Log berisi info " +
            "perangkat dan stack trace, tanpa data pribadi.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        TextButton(onClick = { CrashLog.shareCrashLog(context) }) {
            Text("Bagikan log crash")
        }
        TextButton(
            onClick = {
                if (CrashLog.deleteCrashLog(context)) logExists = false
            },
        ) {
            Text("Hapus")
        }
    }
}

/** Judul seksi di layar Library (pola SectionTitle layar detail). */
@Composable
private fun LibrarySectionTitle(
    title: String,
    // D1: tombol di ujung kanan judul (mis. "Buat playlist").
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/** Status memuat (tengah layar). */
@Composable
private fun LibraryLoadingState(text: String) {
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
private fun LibraryErrorState(message: String, onRetry: () -> Unit) {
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

/** Banner error di atas konten (dipakai bila data sudah ada): library tetap terlihat. */
@Composable
private fun LibraryErrorBanner(message: String, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) { Text("Coba lagi") }
        }
    }
}

/** Empty state satu seksi: teks saja, bukan baris kosong tanpa keterangan. */
@Composable
private fun LibraryEmptyText(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** "m:ss" dari durasi detik. */
private fun formatDuration(seconds: Int): String =
    "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/** Satu baris lagu lokal: thumbnail + judul + artis + durasi, bisa diklik. */
@Composable
private fun LibrarySongRow(
    song: Song,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A9: "" / spasi dari DB diperlakukan seperti null — AsyncImage
        // (model = "") gagal diam-diam (konvensi smallThumbnail);
        // tampilkan Spacer supaya layout tidak bergeser.
        if (!song.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = song.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.size(48.dp),
            )
        } else {
            Spacer(Modifier.size(48.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (song.artistName.isNotBlank()) {
                Text(
                    text = song.artistName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = formatDuration(song.durationSeconds),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/** Label status unduhan dalam Bahasa Indonesia. */
private fun downloadStatusLabel(download: Download): String = when (download.status) {
    DownloadStatus.PENDING -> "Menunggu"
    DownloadStatus.DOWNLOADING -> "Mengunduh ${download.progress}%"
    DownloadStatus.COMPLETED -> "Tersimpan di perangkat"
    DownloadStatus.FAILED -> "Gagal"
    DownloadStatus.CANCELLED -> "Dibatalkan"
    else -> download.status
}

/**
 * Satu baris unduhan: thumbnail (bila ada) + id lagu + status.
 * Model [Download] tidak menyimpan judul/artis, jadi id lagu yang
 * ditampilkan; tap membuka lagu di player seperti baris lagu biasa.
 */
@Composable
private fun LibraryDownloadRow(
    download: Download,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A9: "" / spasi dari DB diperlakukan seperti null (lihat di atas).
        if (!download.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = download.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                error = ColorPainter(MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.size(48.dp),
            )
        } else {
            Spacer(Modifier.size(48.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = download.songId,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = downloadStatusLabel(download),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Satu baris playlist buatan pengguna: nama + jumlah lagu + tombol hapus. */
@Composable
private fun LibraryPlaylistRow(
    playlistWithSongs: PlaylistWithSongs,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = playlistWithSongs.playlist.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${playlistWithSongs.songs.size} lagu",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onDelete) {
            Text("Hapus")
        }
    }
}
