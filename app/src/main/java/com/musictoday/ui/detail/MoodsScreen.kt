package com.musictoday.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musictoday.data.MoodItem
import uniffi.musictoday_core.MusicItem

/**
 * Layar mood & genre: grid mood (2 kolom) dari repository.moods().
 * Tap mood memanggil repository.mood(id) dan menampilkan sections di bawah
 * grid. Tap item section diserahkan ke [onItemClick] — pemanggil
 * mengarahkan berdasarkan [MusicItem.itemType].
 *
 * Mood tidak punya thumbnail di API, jadi kartu hanya berisi judul teks.
 */
@Composable
fun MoodsScreen(
    viewModel: MoodsViewModel,
    onItemClick: (MusicItem) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
            Text("← Kembali")
        }
        when {
            state.isLoading -> LoadingState("Memuat mood…")
            state.error != null && state.moods.isEmpty() ->
                ErrorState(state.error!!, onRetry = { viewModel.retry() })
            !state.isLoading && state.error == null && state.moods.isEmpty() ->
                EmptyState("Belum ada mood untuk ditampilkan.")
            else -> MoodsContent(state, viewModel, onItemClick)
        }
    }
}

@Composable
private fun MoodsContent(
    state: MoodsUiState,
    viewModel: MoodsViewModel,
    onItemClick: (MusicItem) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    "Mood & Genre",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            // Grid 2 kolom dari daftar mood (chunked agar tetap satu LazyColumn).
            items(state.moods.chunked(2)) { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { mood ->
                        MoodCard(
                            mood = mood,
                            selected = mood.id == state.selectedMood?.id,
                            onClick = { viewModel.selectMood(mood) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Ratakan baris ganjil.
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            state.selectedMood?.let { selected ->
                item {
                    Spacer(Modifier.height(8.dp))
                    SectionTitle(selected.title)
                }
                if (state.isSectionsLoading) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
                state.error?.let { error ->
                    item {
                        Text(
                            error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                state.sections.forEach { section ->
                    item { SectionTitle(section.title) }
                    items(section.items) { item ->
                        MusicItemRow(item = item, onClick = { onItemClick(item) })
                    }
                }
                if (!state.isSectionsLoading && state.error == null && state.sections.isEmpty()) {
                    item {
                        Text(
                            "Tidak ada playlist untuk mood ini.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoodCard(
    mood: MoodItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = if (selected) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Text(
            text = mood.title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(16.dp),
        )
    }
}
