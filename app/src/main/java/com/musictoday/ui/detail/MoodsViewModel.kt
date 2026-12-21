package com.musictoday.ui.detail

import androidx.lifecycle.ViewModel
import com.musictoday.data.MoodItem
import com.musictoday.data.MusicRepository
import com.musictoday.data.SectionUi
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

/** State layar mood & genre. Error ditampilkan sebagai teks, bukan crash. */
data class MoodsUiState(
    val isLoading: Boolean = true,
    val moods: List<MoodItem> = emptyList(),
    val selectedMood: MoodItem? = null,
    val isSectionsLoading: Boolean = false,
    val sections: List<SectionUi> = emptyList(),
    val error: String? = null,
)

/**
 * ViewModel layar mood & genre (Task 5B).
 * Memuat daftar mood lewat [MusicRepository.moods]; tap mood memanggil
 * [MusicRepository.mood] dengan id mood (= `params` dari /api/music/moods)
 * dan menampilkan sections hasilnya. Hanya bergantung pada
 * [MusicRepository]; tidak memanggil bridge UniFFI langsung. Dispatcher
 * bisa di-inject supaya unit test memakai TestDispatcher tanpa
 * Dispatchers.Main.
 */
class MoodsViewModel(
    private val repository: MusicRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _uiState = MutableStateFlow(MoodsUiState())
    val uiState: StateFlow<MoodsUiState> = _uiState.asStateFlow()

    init {
        loadMoods()
    }

    fun loadMoods() {
        scope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val moods = repository.moods()
                _uiState.update { it.copy(isLoading = false, moods = moods) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = "Gagal memuat mood: ${e.message ?: "kesalahan tidak diketahui"}",
                    )
                }
            }
        }
    }

    fun selectMood(mood: MoodItem) {
        scope.launch {
            _uiState.update {
                it.copy(selectedMood = mood, isSectionsLoading = true, sections = emptyList(), error = null)
            }
            try {
                val sections = repository.mood(mood.id)
                _uiState.update { it.copy(isSectionsLoading = false, sections = sections) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSectionsLoading = false,
                        error = "Gagal memuat mood ${mood.title}: " +
                            (e.message ?: "kesalahan tidak diketahui"),
                    )
                }
            }
        }
    }

    /** Muat ulang daftar mood; bila ada mood terpilih, muat ulang sections-nya juga. */
    fun retry() {
        val selected = _uiState.value.selectedMood
        loadMoods()
        if (selected != null) {
            selectMood(selected)
        }
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }
}
