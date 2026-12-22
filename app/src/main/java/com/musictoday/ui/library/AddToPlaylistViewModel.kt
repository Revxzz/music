package com.musictoday.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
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
 * State dialog "Tambah ke playlist" (D1, gelombang wave/d1).
 * Daftar playlist dimuat dari [LibraryRepository]; [addedMessage]
 * adalah konfirmasi sekali tampil ("Ditambahkan ke ...") yang dihapus
 * pemanggil lewat [AddToPlaylistViewModel.clearMessage] saat dialog
 * ditutup — bukan state persisten.
 */
data class AddToPlaylistUiState(
    val isLoading: Boolean = true,
    val playlists: List<PlaylistWithSongs> = emptyList(),
    val isSaving: Boolean = false,
    val addedMessage: String? = null,
    val error: String? = null,
)

/**
 * ViewModel dialog "Tambah ke playlist" (D1).
 *
 * Hanya bergantung pada [LibraryRepository]; tidak menyentuh DAO langsung.
 * Mengikuti pola [LibraryViewModel]: CoroutineScope sendiri (bukan
 * viewModelScope) + dispatcher bisa di-inject supaya unit test memakai
 * TestDispatcher tanpa Dispatchers.setMain. Error ditampilkan sebagai
 * teks Indonesia, bukan crash.
 *
 * Perilaku:
 * - [addToPlaylist] menolak id playlist yang tidak ada (cek
 *   [LibraryRepository.getPlaylist] dulu) — tanpa cek ini, insert ke
 *   `playlist_songs` akan membuat baris yatim karena tabel itu tidak
 *   punya foreign key ke `playlists`.
 * - Menambah lagu yang sama dua kali tidak menggandakan baris: insert
 *   DAO memakai REPLACE pada PK (playlistId, songId), jadi lagu hanya
 *   pindah ke posisi akhir.
 * - [createPlaylistAndAdd] dengan lagu null hanya membuat playlist
 *   (dipakai tombol "Buat playlist" di Library); nama kosong ditolak
 *   sinkron sebelum coroutine jalan.
 */
class AddToPlaylistViewModel(
    private val repository: LibraryRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _uiState = MutableStateFlow(AddToPlaylistUiState())
    val uiState: StateFlow<AddToPlaylistUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    /** Muat ulang daftar playlist (dipakai init + setelah mutasi). */
    fun refresh() {
        load(showLoading = true)
    }

    private fun load(showLoading: Boolean) {
        scope.launch {
            if (showLoading) {
                _uiState.update { it.copy(isLoading = true, error = null) }
            }
            try {
                val playlists = repository.getPlaylists()
                _uiState.update { it.copy(isLoading = false, playlists = playlists) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = "Gagal memuat playlist: ${e.message ?: "kesalahan tidak diketahui"}",
                    )
                }
            }
        }
    }

    /** Tambah [song] ke playlist [playlistId], lalu muat ulang daftar. */
    fun addToPlaylist(playlistId: Long, song: Song) {
        scope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, addedMessage = null) }
            try {
                val target = repository.getPlaylist(playlistId)
                if (target == null) {
                    _uiState.update {
                        it.copy(isSaving = false, error = "Playlist tidak ditemukan.")
                    }
                    return@launch
                }
                repository.addToPlaylist(playlistId, song)
                // Daftar dimuat ulang di coroutine yang sama, SEBELUM
                // pesan sukses di-set — supaya state yang dibaca pemanggil
                // (dan tes) selalu konsisten: pesan sukses + daftar segar
                // (jumlah lagu berubah) dalam satu update.
                val playlists = repository.getPlaylists()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        playlists = playlists,
                        addedMessage = "Ditambahkan ke \"${target.playlist.name}\"",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = "Gagal menambahkan lagu: ${e.message ?: "kesalahan tidak diketahui"}",
                    )
                }
            }
        }
    }

    /**
     * Buat playlist baru bernama [name]; bila [song] tidak null, lagu
     * langsung ditambahkan ke playlist baru itu. Nama kosong ditolak
     * sinkron (tanpa coroutine) supaya pemanggil bisa mengandalkan
     * error tampil segera.
     */
    fun createPlaylistAndAdd(name: String, song: Song?) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(error = "Nama playlist tidak boleh kosong.") }
            return
        }
        scope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, addedMessage = null) }
            try {
                val playlistId = repository.createPlaylist(trimmed)
                if (song != null) {
                    repository.addToPlaylist(playlistId, song)
                }
                // Seperti addToPlaylist: daftar segar + pesan sukses dalam
                // satu update, supaya playlist baru langsung terlihat di
                // dialog dan di Library (yang refresh lewat onPlaylistChanged).
                val playlists = repository.getPlaylists()
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        playlists = playlists,
                        addedMessage = if (song != null) {
                            "Playlist \"$trimmed\" dibuat dan lagu ditambahkan"
                        } else {
                            "Playlist \"$trimmed\" dibuat"
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = "Gagal membuat playlist: ${e.message ?: "kesalahan tidak diketahui"}",
                    )
                }
            }
        }
    }

    /** Hapus pesan sukses/error sekali tampil (dipakai saat dialog ditutup). */
    fun clearMessage() {
        _uiState.update { it.copy(addedMessage = null, error = null) }
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }
}

/** Factory manual (tanpa Hilt) untuk [AddToPlaylistViewModel]. */
class AddToPlaylistViewModelFactory(
    private val repository: LibraryRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AddToPlaylistViewModel::class.java)) {
            return AddToPlaylistViewModel(repository) as T
        }
        throw IllegalArgumentException("ViewModel tidak dikenal: ${modelClass.name}")
    }
}
