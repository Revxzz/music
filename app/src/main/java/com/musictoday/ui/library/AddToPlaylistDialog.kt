package com.musictoday.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictoday.data.local.Song

/**
 * Dialog "Tambah ke playlist" (D1, gelombang wave/d1).
 *
 * - [song] tidak null: daftar playlist yang ada (tap = tambah lagu),
 *   plus kolom "Buat playlist baru" (buat + langsung tambah lagu).
 * - [song] null: hanya kolom buat playlist baru (dipakai tombol
 *   "Buat playlist" di Library).
 * - Setelah berhasil, isi dialog diganti pesan sukses + tombol "Tutup";
 *   [onPlaylistChanged] dipanggil sekali saat pesan sukses muncul
 *   supaya layar di belakang (Library) memuat ulang daftarnya.
 * - Gagal simpan / gagal muat tampil sebagai teks Indonesia, bukan crash.
 * - Dialog tidak bisa ditutup selagi [AddToPlaylistUiState.isSaving].
 */
@Composable
fun AddToPlaylistDialog(
    viewModel: AddToPlaylistViewModel,
    song: Song?,
    onPlaylistChanged: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var newName by remember { mutableStateOf("") }

    LaunchedEffect(state.addedMessage) {
        if (state.addedMessage != null) {
            onPlaylistChanged()
        }
    }

    val close: () -> Unit = {
        viewModel.clearMessage()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = { if (!state.isSaving) close() },
        title = {
            Text(if (song != null) "Tambah ke playlist" else "Buat playlist")
        },
        text = {
            when {
                state.addedMessage != null -> {
                    Text(state.addedMessage!!, style = MaterialTheme.typography.bodyMedium)
                }
                state.isLoading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Memuat playlist…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        state.error?.let { error ->
                            Text(
                                text = error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        if (song != null) {
                            if (state.playlists.isEmpty()) {
                                Text(
                                    text = "Belum ada playlist — buat yang baru di bawah.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            } else {
                                state.playlists.forEach { playlistWithSongs ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !state.isSaving) {
                                                viewModel.addToPlaylist(
                                                    playlistWithSongs.playlist.id,
                                                    song,
                                                )
                                            }
                                            .padding(vertical = 10.dp),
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
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        Text(
                            text = "Buat playlist baru",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            placeholder = { Text("Nama playlist") },
                            singleLine = true,
                            enabled = !state.isSaving,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (state.addedMessage != null) {
                TextButton(onClick = close) { Text("Tutup") }
            } else if (!state.isLoading) {
                Button(
                    onClick = { viewModel.createPlaylistAndAdd(newName, song) },
                    enabled = newName.isNotBlank() && !state.isSaving,
                ) {
                    Text("Buat")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (!state.isSaving) close() }) { Text("Batal") }
        },
    )
}
