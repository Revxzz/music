package com.musictoday.ui.detail

import androidx.lifecycle.ViewModel
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.Playlist
import com.musictoday.data.local.PlaylistWithSongs
import com.musictoday.data.local.Song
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

/** State layar detail playlist lokal (buatan pengguna, Room). */
sealed interface LocalPlaylistUiState {
    data object Loading : LocalPlaylistUiState
    data class Success(val playlist: PlaylistWithSongs) : LocalPlaylistUiState
    /** Playlist ada tapi tidak berisi lagu — nama dibawa supaya pesan tidak generik. */
    data class Empty(val playlist: Playlist) : LocalPlaylistUiState
    data class Error(val message: String) : LocalPlaylistUiState
    /** Playlist berhasil dihapus — layar menutup diri (lihat onDeleted). */
    data object Deleted : LocalPlaylistUiState
}

/**
 * ViewModel layar detail playlist lokal (C8, sapu bug runtime 2026-12-22).
 *
 * BUG YANG DIPERBAIKI: tap playlist di Library tidak melakukan apa-apa —
 * `LibraryScreen.onPlaylistClick` default `{}` dan NavGraph tidak pernah
 * meneruskannya, dan tidak ada rute/layar detail playlist lokal sama
 * sekali (PlaylistScreen hanya melayani playlist remote ytapi via
 * MusicRepository). ViewModel ini yang menghidupkan rute
 * `local-playlist/{id}`: muat 2 query ([LibraryRepository.getPlaylist]:
 * playlist + lagu JOIN ORDER BY position), hapus lagu, hapus playlist.
 *
 * Hanya bergantung pada [LibraryRepository]; tidak menyentuh DAO langsung.
 * Pola sama dengan [PlaylistViewModel]: scope sendiri + dispatcher bisa
 * di-inject supaya unit test memakai TestDispatcher tanpa Dispatchers.Main.
 */
class LocalPlaylistViewModel(
    private val repository: LibraryRepository,
    private val playlistId: Long,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    /** Pemuatan yang sedang berjalan (single-flight, seperti PlaylistViewModel). */
    private var loadJob: Job? = null

    private val _uiState = MutableStateFlow<LocalPlaylistUiState>(LocalPlaylistUiState.Loading)
    val uiState: StateFlow<LocalPlaylistUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun load() {
        // Single-flight: load() publik dan dipanggil ulang setelah
        // removeSong; tanpa pembatalan, respons lama yang selesai
        // belakangan akan menimpa hasil terbaru. Pembatalan bukan error.
        loadJob?.cancel()
        loadJob = scope.launch {
            _uiState.value = LocalPlaylistUiState.Loading
            try {
                val playlist = repository.getPlaylist(playlistId)
                _uiState.value = when {
                    playlist == null -> LocalPlaylistUiState.Error(
                        "Playlist tidak ditemukan.",
                    )
                    playlist.songs.isEmpty() -> LocalPlaylistUiState.Empty(playlist.playlist)
                    else -> LocalPlaylistUiState.Success(playlist)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = LocalPlaylistUiState.Error(
                    "Gagal memuat playlist: ${e.message ?: "kesalahan tidak diketahui"}",
                )
            }
        }
    }

    fun retry() = load()

    /** Hapus satu lagu dari playlist, lalu muat ulang (urutan posisi terjaga). */
    fun removeSong(songId: String) {
        scope.launch {
            try {
                repository.removeFromPlaylist(playlistId, songId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = LocalPlaylistUiState.Error(
                    "Gagal menghapus lagu: ${e.message ?: "kesalahan tidak diketahui"}",
                )
                return@launch
            }
            load()
        }
    }

    /**
     * Tambah satu lagu ke playlist, lalu muat ulang (B5).
     *
     * Sebelumnya [LibraryRepository.addToPlaylist] tidak punya pembungkus
     * ViewModel sama sekali — tidak ada jalur yang mengubah kegagalan DB
     * saat menambah lagu menjadi state Error yang ramah. Pola sama dengan
     * [removeSong]. Belum dipanggil layar mana pun (belum ada tombol /
     * pemilih lagu di LocalPlaylistScreen), jadi tidak ada perubahan
     * perilaku aplikasi; yang ditambah hanya jalur terlindung + tesnya.
     */
    fun addSong(song: Song) {
        scope.launch {
            try {
                repository.addToPlaylist(playlistId, song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = LocalPlaylistUiState.Error(
                    "Gagal menambah lagu: ${e.message ?: "kesalahan tidak diketahui"}",
                )
                return@launch
            }
            load()
        }
    }

    /** Hapus playlist beserta lagu-lagunya (transaksional di repository). */
    fun deletePlaylist() {
        scope.launch {
            try {
                repository.deletePlaylist(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = LocalPlaylistUiState.Error(
                    "Gagal menghapus playlist: ${e.message ?: "kesalahan tidak diketahui"}",
                )
                return@launch
            }
            _uiState.value = LocalPlaylistUiState.Deleted
        }
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }
}
