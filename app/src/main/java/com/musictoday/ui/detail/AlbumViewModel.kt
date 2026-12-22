package com.musictoday.ui.detail

import androidx.lifecycle.ViewModel
import com.musictoday.data.AlbumDetail
import com.musictoday.data.MusicRepository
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

    /** Pemuatan yang sedang berjalan (single-flight, lihat load()). */
    private var loadJob: Job? = null

    private val _uiState = MutableStateFlow<AlbumUiState>(AlbumUiState.Loading)
    val uiState: StateFlow<AlbumUiState> = _uiState.asStateFlow()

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
            } catch (e: LinkageError) {
                // B6: sama seperti ArtistViewModel — kegagalan jembatan
                // native (UnsatisfiedLinkError / NoClassDefFoundError)
                // adalah Error, bukan Exception; tanpa ini, muat album
                // crash saat bridge native gagal. Error fatal JVM lain
                // (mis. OutOfMemoryError) sengaja tidak ditangkap.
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
