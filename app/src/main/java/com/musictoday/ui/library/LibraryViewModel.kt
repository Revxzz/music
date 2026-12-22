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

    /**
     * Muat ulang semua bagian library: favorit, riwayat, playlist, unduhan.
     * B4: tiap seksi dimuat terpisah — satu seksi gagal TIDAK membuang
     * seksi lain yang sudah berhasil (dulu satu `try` untuk keempat
     * query: gagal di getHistory() saja membuat favorit/playlist/unduhan
     * yang sudah terambil ikut hilang, layar jadi kosong + error).
     * Seksi yang gagal memakai data muatan sebelumnya (bukan dikosongkan),
     * dan semua kegagalan dikumpulkan jadi satu pesan error ramah
     * ("Gagal memuat library: <seksi>: <pesan>; ..."). Bila semua seksi
     * berhasil, state yang dihasilkan identik dengan sebelumnya
     * (error null) — perilaku sukses tidak berubah.
     */
    fun refresh() {
        scope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val previous = _uiState.value
            val failures = mutableListOf<String>()
            val favorites = loadSection("favorit", previous.favorites, failures) {
                repository.getFavorites()
            }
            val history = loadSection("riwayat", previous.history, failures) {
                repository.getHistory()
            }
            val playlists = loadSection("playlist", previous.playlists, failures) {
                repository.getPlaylists()
            }
            val downloads = loadSection("unduhan", previous.downloads, failures) {
                repository.getDownloads()
            }
            _uiState.value = LibraryUiState(
                isLoading = false,
                favorites = favorites,
                history = history,
                playlists = playlists,
                downloads = downloads,
                error = if (failures.isEmpty()) {
                    null
                } else {
                    "Gagal memuat library: ${failures.joinToString("; ")}"
                },
            )
        }
    }

    /**
     * Muat satu seksi library; bila gagal, catat pesannya (dengan label
     * seksi) dan kembalikan data muatan sebelumnya supaya konten yang
     * sudah ada tidak hilang. CancellationException diteruskan — sama
     * seperti pola catch di ViewModel lain — supaya pembatalan scope
     * tidak disamarkan jadi error.
     */
    private suspend fun <T> loadSection(
        label: String,
        previous: T,
        failures: MutableList<String>,
        load: suspend () -> T,
    ): T {
        return try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures += "$label: ${e.message ?: "kesalahan tidak diketahui"}"
            previous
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

    /**
     * Buat playlist baru, lalu muat ulang library (B5).
     *
     * Sebelumnya [LibraryRepository.createPlaylist] tidak punya pembungkus
     * ViewModel sama sekali — tidak ada jalur yang mengubah kegagalan DB
     * saat membuat playlist menjadi state Error yang ramah. Pola sama
     * dengan [deletePlaylist]. Belum dipanggil layar mana pun, jadi tidak
     * ada perubahan perilaku aplikasi; yang ditambah hanya jalur
     * terlindung + tesnya.
     */
    fun createPlaylist(name: String) {
        scope.launch {
            try {
                repository.createPlaylist(name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = "Gagal membuat playlist: ${e.message ?: "kesalahan tidak diketahui"}",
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
