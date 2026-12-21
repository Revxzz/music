package com.musictoday.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.musictoday.data.local.Download
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.PlaylistWithSongs
import com.musictoday.data.local.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State layar Library. Bentuk data class ini adalah kontrak antar-task
 * (agen layar paralel memakai field yang sama) — jangan ubah nama/tipe.
 */
data class LibraryUiState(
    val isLoading: Boolean = true,
    val favorites: List<Song> = emptyList(),
    val history: List<Song> = emptyList(),
    val playlists: List<PlaylistWithSongs> = emptyList(),
    val downloads: List<Download> = emptyList(),
    val error: String? = null,
)

/**
 * ViewModel layar Library (Task 5 — fix pass N2).
 * Hanya bergantung pada [LibraryRepository]; tidak menyentuh DAO langsung.
 * Mengikuti pola [com.musictoday.ui.detail.ArtistViewModel]: CoroutineScope
 * sendiri (bukan viewModelScope) + dispatcher bisa di-inject supaya unit
 * test memakai TestDispatcher tanpa Dispatchers.setMain.
 * Error ditampilkan sebagai teks Indonesia, bukan crash.
 */
class LibraryViewModel(
    private val repository: LibraryRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    /** Muat ulang semua bagian library: favorit, riwayat, playlist, unduhan. */
    fun refresh() {
        scope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val favorites = repository.getFavorites()
                val history = repository.getHistory()
                val playlists = repository.getPlaylists()
                val downloads = repository.getDownloads()
                _uiState.value = LibraryUiState(
                    isLoading = false,
                    favorites = favorites,
                    history = history,
                    playlists = playlists,
                    downloads = downloads,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = "Gagal memuat library: ${e.message ?: "kesalahan tidak diketahui"}",
                    )
                }
            }
        }
    }

    /** Hapus lagu dari favorit, lalu muat ulang library. */
    fun removeFavorite(songId: String) {
        scope.launch {
            try {
                repository.removeFavorite(songId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = "Gagal menghapus favorit: ${e.message ?: "kesalahan tidak diketahui"}",
                    )
                }
                return@launch
            }
            refresh()
        }
    }

    /** Hapus playlist beserta lagu-lagunya, lalu muat ulang library. */
    fun deletePlaylist(playlistId: Long) {
        scope.launch {
            try {
                repository.deletePlaylist(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = "Gagal menghapus playlist: ${e.message ?: "kesalahan tidak diketahui"}",
                    )
                }
                return@launch
            }
            refresh()
        }
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }
}

/** Factory manual (tanpa Hilt) untuk [LibraryViewModel]. */
class LibraryViewModelFactory(
    private val repository: LibraryRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LibraryViewModel::class.java)) {
            return LibraryViewModel(repository) as T
        }
        throw IllegalArgumentException("ViewModel tidak dikenal: ${modelClass.name}")
    }
}
