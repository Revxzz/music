package com.musictoday.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictoday.ui.theme.ThemeMode

/**
 * Layar Pengaturan (D3 + D6, 2026-12-22): info aplikasi + hapus cache
 * (D3) + pilihan tema (D6).
 *
 * Hapus cache memakai dialog konfirmasi dulu — penghapusan baru terjadi
 * setelah pengguna menekan "Hapus" di dialog, bukan saat tombol utama
 * ditekan. Yang dihapus: cache gambar Coil + cache file Rust (`*.json`
 * di cacheDir); lagu yang diunduh dan playlist lokal TIDAK ikut
 * terhapus (lihat [RealCacheCleaner]).
 *
 * Belum ada tautan ke layar error/log: layar itu (A12) belum ada di
 * base ini — tidak ada ErrorScreen/LogScreen/Diagnostics di repo —
 * jadi tidak ada yang bisa ditautkan tanpa menduplikasi pekerjaan A12.
 * Tautan ditambahkan saat layar A12 sudah ada.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
            Text("← Kembali")
        }
        Text(
            "Pengaturan",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Tema", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                ThemeOption(
                    label = "Ikuti sistem",
                    description = "Terang atau gelap mengikuti pengaturan perangkat",
                    selected = themeMode == ThemeMode.SYSTEM,
                    onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
                )
                ThemeOption(
                    label = "Terang",
                    description = "Selalu tampil terang",
                    selected = themeMode == ThemeMode.LIGHT,
                    onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
                )
                ThemeOption(
                    label = "Gelap",
                    description = "Selalu tampil gelap",
                    selected = themeMode == ThemeMode.DARK,
                    onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
                )
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Tentang aplikasi", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(state.appInfo.appName)
                Text("Versi ${state.appInfo.versionName} (build ${state.appInfo.versionCode})")
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Cache", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Hapus cache gambar dan data sementara. " +
                        "Lagu yang diunduh dan playlist lokal tidak ikut terhapus.",
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { viewModel.requestClearCache() },
                    enabled = !state.isClearing,
                ) {
                    Text("Hapus cache")
                }
                if (state.isClearing) {
                    Spacer(Modifier.height(12.dp))
                    CircularProgressIndicator()
                }
                if (state.cacheCleared) {
                    Spacer(Modifier.height(8.dp))
                    Text("Cache berhasil dihapus.")
                    TextButton(onClick = { viewModel.dismissMessage() }) {
                        Text("Tutup")
                    }
                }
                if (state.error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(state.error!!, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { viewModel.dismissMessage() }) {
                        Text("Tutup")
                    }
                }
            }
        }
    }

    if (state.showClearConfirm) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelClearCache() },
            title = { Text("Hapus cache?") },
            text = {
                Text(
                    "Cache gambar dan data sementara (beranda, pencarian) " +
                        "akan dihapus dan perlu diunduh ulang. Lagu yang " +
                        "diunduh dan playlist lokal tetap aman.",
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmClearCache() }) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelClearCache() }) {
                    Text("Batal")
                }
            },
        )
    }
}

/**
 * Satu pilihan tema (D6): radio + label + deskripsi. Semua warna memakai
 * token `MaterialTheme.colorScheme`, jadi terbaca di mode terang maupun
 * gelap tanpa warna khusus.
 */
@Composable
private fun ThemeOption(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.padding(start = 8.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
