package com.musictoday.ui.detail

import androidx.lifecycle.ViewModel
import com.musictoday.data.MusicRepository
import com.musictoday.data.PlaylistDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** State layar detail playlist. Error ditampilkan sebagai teks, bukan crash. */
sealed interface PlaylistUiState {
    data object Loading : PlaylistUiState
    data class Success(val playlist: PlaylistDetail) : PlaylistUiState
    data class Error(val message: String) : PlaylistUiState
    /** Playlist ditemukan tapi tidak berisi track — pola Home. */
    data object Empty : PlaylistUiState
}

/**
 * ViewModel layar detail playlist (Task 5B).
 * Hanya bergantung pada [MusicRepository]; tidak memanggil bridge UniFFI
 * langsung. Dispatcher bisa di-inject supaya unit test memakai
 * TestDispatcher tanpa Dispatchers.Main.
 */
class PlaylistViewModel(
    private val repository: MusicRepository,
    private val playlistId: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    /** Pemuatan yang sedang berjalan (single-flight, lihat load()). */
    private var loadJob: Job? = null

    private val _uiState = MutableStateFlow<PlaylistUiState>(PlaylistUiState.Loading)
    val uiState: StateFlow<PlaylistUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        // Single-flight (audit tes 2026-12-22): load() bersifat publik
        // dan retry() memanggilnya, jadi dua pemuatan bisa jalan
        // bersamaan; tanpa pembatalan, respons lama yang selesai
        // belakangan akan menimpa hasil terbaru. Di UI retry hanya
        // tampil saat Error (pemuatan lama sudah selesai), tapi
        // penjagaan ini membuat perilaku ViewModel benar apa pun
        // pemanggilnya. Pembatalan bukan error (diteruskan ulang).
        loadJob?.cancel()
        loadJob = scope.launch {
            _uiState.value = PlaylistUiState.Loading
            try {
                val playlist = repository.playlist(playlistId)
                _uiState.value = if (playlist.tracks.isEmpty()) {
                    PlaylistUiState.Empty
                } else {
                    PlaylistUiState.Success(playlist)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = PlaylistUiState.Error(
                    "Gagal memuat playlist: ${e.message ?: "kesalahan tidak diketahui"}",
                )
            }
        }
    }

    fun retry() = load()

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }
}
