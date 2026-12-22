package com.musictoday.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musictoday.data.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.Section

/** State layar Home. Error memakai teks Bahasa Indonesia, bukan crash. */
sealed interface HomeUiState {
    data object Loading : HomeUiState

    /**
     * Fix Pass 3 item 6 (N8 lanjutan): [exploreSections] dan
     * [chartSections] adalah section dari `explore()` / `charts()` —
     * pelengkap home, tampil sebagai grup "Jelajahi" / "Tangga Lagu".
     * Keduanya boleh kosong (endpoint gagal/kosong) tanpa mengubah
     * state jadi Error; Empty hanya bila ketiganya kosong.
     */
    data class Success(
        val sections: List<Section>,
        val exploreSections: List<Section> = emptyList(),
        val chartSections: List<Section> = emptyList(),
    ) : HomeUiState

    data class Error(val message: String) : HomeUiState
    data object Empty : HomeUiState
}

/**
 * ViewModel layar Home (Task 5A).
 *
 * Hanya bergantung pada [MusicRepository] — tidak pernah memanggil
 * jembatan UniFFI langsung — supaya bisa dites dengan fake.
 */
class HomeViewModel(private val repository: MusicRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /**
     * Mode cadangan aktif (Task 8): true bila setidaknya satu request
     * sudah jatuh ke jalur lokal. Dibaca ulang setiap kali home dimuat
     * (termasuk `retry()`), karena flag di Rust bersifat sticky — sekali
     * aktif, tetap aktif selama proses hidup.
     */
    private val _isFallbackActive = MutableStateFlow(false)
    val isFallbackActive: StateFlow<Boolean> = _isFallbackActive.asStateFlow()

    init {
        load()
    }

    /** Muat ulang home (dipakai tombol "Coba lagi"). */
    fun retry() {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            _uiState.value = HomeUiState.Loading
            try {
                // Fix Pass 3 item 6 (N8 lanjutan): home + explore + charts
                // dimuat paralel. Hanya home yang menentukan Error/Empty;
                // explore/charts bersifat pelengkap (best-effort) — gagal
                // atau success=false → grupnya tidak tampil, bukan Error,
                // supaya Home tetap berguna bila satu endpoint bermasalah.
                // BUG (gelombang perbaikan tes 2026-12-22, CI run 50933865595):
                // exception yang lolos dari blok `async` membatalkan Job
                // induk (structured concurrency): bila home() melempar,
                // anak async gagal -> induk (launch load()) dibatalkan ->
                // `await()` bisa melempar CancellationException, bukan
                // exception asli, lalu catch CancellationException di bawah
                // melemparnya ulang sebagai "bukan error" sehingga state
                // macet di Loading tanpa tombol coba lagi. Kelima tes
                // error-path gagal karena ini; explore/charts lolos karena
                // loadExtraSections menelan exception DI DALAM blok async
                // sehingga anak tak pernah gagal. Karena itu exception home
                // ditangkap di dalam async dan dibawa sebagai Result: anak
                // tidak pernah gagal, induk tidak dibatalkan, dan
                // getOrThrow() melempar exception asli di dalam try di
                // bawah, yang dipetakan ke Error. CancellationException
                // diteruskan apa adanya (bukan Error) — lihat catch bawah.
                val homeDeferred = async {
                    try {
                        Result.success(repository.home())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
                val exploreDeferred = async { loadExtraSections { repository.explore() } }
                val chartsDeferred = async { loadExtraSections { repository.charts() } }
                val response = homeDeferred.await().getOrThrow()
                // Baca flag fallback setiap kali muat — termasuk saat
                // respons error (success=false) maupun saat home() melempar,
                // karena fallback bisa sudah aktif dari request sebelumnya.
                _isFallbackActive.value = repository.isFallbackActive()
                // Bentuk error API (docs/API-CONTRACT.md §2): success=false.
                // Tanpa cek ini, respons error dengan sections kosong akan
                // tampil sebagai Empty (diam, tanpa tombol coba lagi).
                if (!response.success) {
                    _uiState.value = HomeUiState.Error(
                        "Gagal memuat Beranda. Periksa koneksi internet, lalu coba lagi.",
                    )
                    return@launch
                }
                // Section tanpa item tidak ditampilkan.
                val sections = response.sections.filter { it.items.isNotEmpty() }
                val exploreSections = exploreDeferred.await()
                val chartSections = chartsDeferred.await()
                _uiState.value =
                    if (sections.isEmpty() && exploreSections.isEmpty() && chartSections.isEmpty()) {
                        HomeUiState.Empty
                    } else {
                        HomeUiState.Success(sections, exploreSections, chartSections)
                    }
            } catch (e: CancellationException) {
                // Pembatalan coroutine bukan error: jangan diubah jadi Error.
                throw e
            } catch (e: Exception) {
                _isFallbackActive.value = repository.isFallbackActive()
                _uiState.value = HomeUiState.Error(
                    "Gagal memuat Beranda. Periksa koneksi internet, lalu coba lagi.",
                )
            }
        }
    }

    /**
     * Muat satu sumber pelengkap (explore/charts): success=false atau
     * exception → list kosong (grup tidak tampil). Pembatalan coroutine
     * diteruskan, bukan ditelan jadi list kosong.
     */
    private suspend fun loadExtraSections(
        call: suspend () -> HomeResponse,
    ): List<Section> {
        return try {
            val response = call()
            if (!response.success) emptyList()
            else response.sections.filter { it.items.isNotEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }
}
