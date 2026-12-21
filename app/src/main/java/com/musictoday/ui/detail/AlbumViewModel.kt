package com.musictoday.ui.detail

import androidx.lifecycle.ViewModel
import com.musictoday.data.AlbumDetail
import com.musictoday.data.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** State layar detail album. Error ditampilkan sebagai teks, bukan crash. */
sealed interface AlbumUiState {
    data object Loading : AlbumUiState
    data class Success(val album: AlbumDetail) : AlbumUiState
    data class Error(val message: String) : AlbumUiState
    /** Album ditemukan tapi tidak berisi track — pola Home. */
    data object Empty : AlbumUiState
}

/**
 * ViewModel layar detail album (Task 5B).
 * Hanya bergantung pada [MusicRepository]; tidak memanggil bridge UniFFI
 * langsung. Dispatcher bisa di-inject supaya unit test memakai
 * TestDispatcher tanpa Dispatchers.Main.
 */
class AlbumViewModel(
    private val repository: MusicRepository,
    private val albumId: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _uiState = MutableStateFlow<AlbumUiState>(AlbumUiState.Loading)
    val uiState: StateFlow<AlbumUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        scope.launch {
            _uiState.value = AlbumUiState.Loading
            try {
                val album = repository.album(albumId)
                _uiState.value = if (album.tracks.isEmpty()) {
                    AlbumUiState.Empty
                } else {
                    AlbumUiState.Success(album)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = AlbumUiState.Error(
                    "Gagal memuat album: ${e.message ?: "kesalahan tidak diketahui"}",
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
