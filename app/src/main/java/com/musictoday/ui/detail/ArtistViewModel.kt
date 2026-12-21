package com.musictoday.ui.detail

import androidx.lifecycle.ViewModel
import com.musictoday.data.ArtistDetail
import com.musictoday.data.MusicRepository
import com.musictoday.ui.player.QueueTrack
import com.musictoday.ui.player.songQueueTracks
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

/** State layar detail artis. Error ditampilkan sebagai teks, bukan crash. */
sealed interface ArtistUiState {
    data object Loading : ArtistUiState
    data class Success(val artist: ArtistDetail) : ArtistUiState
    data class Error(val message: String) : ArtistUiState
    /** Artis ditemukan tapi tidak ada section berisi item — pola Home. */
    data object Empty : ArtistUiState
}

/**
 * Antrean F3 layar artis (Fix Pass 3): semua lagu dari SEMUA section
 * artis ([ArtistDetail.sections] digabung, urutan tampil dipertahankan);
 * album/playlist/artis tersaring oleh [songQueueTracks]. Pemanggil
 * ([onSongFromList] di NavGraph) mencari posisi lagu yang ditap di
 * daftar ini, mengisi antrean, lalu memutarnya. Murni — bisa dites
 * tanpa Compose/NavController.
 */
fun artistSongQueue(artist: ArtistDetail): List<QueueTrack> =
    songQueueTracks(artist.sections.flatMap { it.items })

/**
 * ViewModel layar detail artis (Task 5B).
 * Hanya bergantung pada [MusicRepository]; tidak memanggil bridge UniFFI
 * langsung. Dispatcher bisa di-inject supaya unit test memakai
 * TestDispatcher tanpa Dispatchers.Main.
 */
class ArtistViewModel(
    private val repository: MusicRepository,
    private val artistId: String,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _uiState = MutableStateFlow<ArtistUiState>(ArtistUiState.Loading)
    val uiState: StateFlow<ArtistUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        scope.launch {
            _uiState.value = ArtistUiState.Loading
            try {
                val artist = repository.artist(artistId)
                // Seperti Home: section tanpa item tidak ditampilkan; bila
                // tidak ada satupun section berisi item → state Empty.
                val sections = artist.sections.filter { it.items.isNotEmpty() }
                _uiState.value = if (sections.isEmpty()) {
                    ArtistUiState.Empty
                } else {
                    ArtistUiState.Success(artist.copy(sections = sections))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = ArtistUiState.Error(
                    "Gagal memuat artis: ${e.message ?: "kesalahan tidak diketahui"}",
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
