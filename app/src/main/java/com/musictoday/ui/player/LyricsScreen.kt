package com.musictoday.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictoday.player.PlaybackService
import kotlinx.coroutines.delay

/** L2: interval polling posisi playback untuk highlight lirik (ms). */
private const val POSITION_POLL_MS = 500L

/**
 * Layar Lirik sinkron (Task 5C): baris yang sedang berjalan di-highlight,
 * baris lain tampil biasa. Bila lirik kosong/tidak ada → teks
 * "lirik tidak tersedia", bukan error/crash. Bila gagal muat → pesan error.
 *
 * Lirik biasa (fallback `plainLyrics`, N4 — `state.isSynced` false)
 * ditampilkan apa adanya TANPA highlight per baris: semua baris tampil
 * biasa apa pun posisi playbacknya, karena tidak ada timestamp nyata.
 *
 * [positionMs] adalah posisi playback saat ini (ms); pemutar (PlayerScreen /
 * PlaybackService) yang mengumpankannya agar highlight bergerak.
 *
 * L2 (Fix Pass 2): bila pemanggil tidak memasok posisi (default 0 — yang
 * dilakukan NavGraph saat ini), layar ini mengambil posisi NYATA dari
 * mesin playback bersama ([PlaybackService.getEngine] →
 * `PlayerRepository.positionMs`, yaitu `ExoPlayer.currentPosition`),
 * dipolling tiap 500 ms selama layar tampil, lalu meneruskannya ke
 * [LyricsViewModel.updatePosition]. Tanpa mesin (mis. preview), posisi
 * tetap memakai parameter [positionMs] apa adanya.
 *
 * N4 dipertahankan: lirik biasa (fallback `plainLyrics`, tidak sinkron)
 * tetap TIDAK di-highlight — [LyricsViewModel.updatePosition] menjaga
 * `activeIndex = -1` untuk lirik tak sinkron apa pun posisinya.
 */
@Composable
fun LyricsScreen(
    viewModel: LyricsViewModel,
    positionMs: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // L2: sumber posisi nyata — repository bersama (mesin tunggal).
    // Diingat sekali per context; null bila mesin tidak bisa diambil
    // (preview / tes Compose tanpa Application) → fallback ke parameter.
    val context = LocalContext.current
    val positionProvider = remember(context) {
        try {
            { PlaybackService.getEngine(context).repository.positionMs }
        } catch (e: Exception) {
            null
        }
    }
    var livePositionMs by remember { mutableStateOf(positionMs) }
    LaunchedEffect(positionProvider) {
        val provider = positionProvider ?: return@LaunchedEffect
        while (true) {
            livePositionMs = provider()
            delay(POSITION_POLL_MS)
        }
    }

    LaunchedEffect(livePositionMs) {
        viewModel.updatePosition(livePositionMs)
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Text("Lirik", style = MaterialTheme.typography.titleLarge)
        when {
            state.isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Memuat lirik…")
                }
            }
            state.error != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                }
            }
            !state.hasLyrics -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("lirik tidak tersedia")
                }
            }
            else -> {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(state.lines) { index, line ->
                        // Pertahanan kedua di samping ViewModel (yang sudah
                        // menjaga activeIndex = -1 untuk lirik biasa):
                        // lirik tidak sinkron tidak pernah di-highlight.
                        val active = state.isSynced && index == state.activeIndex
                        Text(
                            text = line.text,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (active) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
