package com.musictoday.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musictoday.data.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import uniffi.musictoday_core.MusicItem

/** State layar Search. Error memakai teks Bahasa Indonesia, bukan crash. */
sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data class Success(val topResult: MusicItem?, val results: List<MusicItem>) : SearchUiState
    data class Error(val message: String) : SearchUiState
    data object Empty : SearchUiState
}

/**
 * Filter pencarian. [apiValue] adalah nilai parameter `filter` API
 * (`null` = Semua, tanpa parameter filter).
 *
 * CATATAN: hanya `songs` yang teruji live (docs/API-CONTRACT.md);
 * `albums`/`artists`/`playlists` mengikuti pola penamaan yang sama dan
 * perlu diprove saat pengujian manual.
 */
enum class SearchFilter(val label: String, val apiValue: String?) {
    ALL("Semua", null),
    SONGS("Lagu", "songs"),
    ALBUMS("Album", "albums"),
    ARTISTS("Artis", "artists"),
    PLAYLISTS("Playlist", "playlists"),
}

/**
 * ViewModel layar Search (Task 5A).
 *
 * Hanya bergantung pada [MusicRepository]. Query di-debounce
 * ([debounceMillis], default 300 ms) supaya tiap ketikan tidak langsung
 * memanggil API; ganti filter memicu pencarian ulang dengan query yang
 * sama. Query kosong tidak memanggil repository.
 *
 * Pencarian memakai `collectLatest` + [runSearch] single-flight: saat
 * query/filter berubah (atau retry dipanggil), pencarian yang sedang
 * berjalan dibatalkan (mid-flight) dan pencarian baru dimulai dengan
 * state [SearchUiState.Loading], sehingga hasil basi tidak pernah
 * menimpa hasil terbaru.
 */
@OptIn(FlowPreview::class)
class SearchViewModel(
    private val repository: MusicRepository,
    private val debounceMillis: Long = 300,
) : ViewModel() {

    private val queryFlow = MutableStateFlow("")
    private val filterFlow = MutableStateFlow(SearchFilter.ALL)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _selectedFilter = MutableStateFlow(SearchFilter.ALL)
    val selectedFilter: StateFlow<SearchFilter> = _selectedFilter.asStateFlow()

    private val _uiState = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                queryFlow.debounce(debounceMillis),
                filterFlow,
            ) { query, filter -> query to filter }
                .collectLatest { (query, filter) ->
                    // BUG (audit C3 2026-12-22): `combine` memakai query
                    // hasil debounce, tapi `filterFlow` tidak di-debounce:
                    // filter yang diganti selagi query baru masih dalam
                    // jendela debounce memicu pencarian dengan query
                    // basi (query mentah terbaru belum lolos debounce) —
                    // panggilan API boros + kedip Loading + hasil yang
                    // langsung dibuang begitu pencarian query terbaru
                    // jalan. Lewati emisi basi ini; emisi debounce
                    // berikutnya membawa query terbaru + filter baru.
                    if (query != queryFlow.value) return@collectLatest
                    if (query.isBlank()) {
                        // Query dihapus saat pencarian berjalan: batalkan
                        // pencarian itu, kalau tidak hasilnya akan muncul
                        // belakangan dan menimpa Idle.
                        searchJob?.cancel()
                        _uiState.value = SearchUiState.Idle
                    } else {
                        runSearch(query.trim(), filter)
                    }
                }
        }
    }

    fun onQueryChange(newQuery: String) {
        _query.value = newQuery
        queryFlow.value = newQuery
    }

    fun onFilterSelected(filter: SearchFilter) {
        _selectedFilter.value = filter
        filterFlow.value = filter
    }

    /** Ulangi pencarian terakhir (dipakai tombol "Coba lagi"). */
    fun retry() {
        val currentQuery = _query.value
        if (currentQuery.isBlank()) return
        runSearch(currentQuery.trim(), _selectedFilter.value)
    }

    /**
     * Jalur tunggal pencarian (dipakai collectLatest DAN retry()).
     *
     * BUG (audit tes 2026-12-22): retry() dulu meluncurkan coroutine
     * sendiri di luar collectLatest, sehingga pencarian retry bisa jalan
     * bersamaan dengan pencarian dari ketikan/filter baru — dan bila
     * retry (query lama, lambat) selesai belakangan, hasilnya menimpa
     * hasil terbaru, melanggar janji "hasil basi tidak pernah menimpa
     * hasil terbaru". Di sini pencarian lama selalu dibatalkan dulu
     * (single-flight); pembatalan bukan error (diteruskan ulang oleh
     * search(), dan guard ensureActive menahan hasil dari repository
     * yang tidak kooperatif terhadap pembatalan). Guard yang sama
     * berlaku untuk kegagalan: Error dari pencarian basi yang
     * repository-nya mengabaikan pembatalan dibuang, bukan menimpa
     * state terbaru (B2).
     */
    private var searchJob: Job? = null

    private fun runSearch(query: String, filter: SearchFilter) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            search(query, filter)
        }
    }

    private suspend fun search(query: String, filter: SearchFilter) {
        _uiState.value = SearchUiState.Loading
        try {
            val response = repository.search(query, filter.apiValue)
            // Guard hasil basi: bila pencarian ini sudah dibatalkan
            // (mis. repository tidak kooperatif terhadap pembatalan,
            // seperti panggilan blocking), jangan publikasikan hasilnya.
            currentCoroutineContext().ensureActive()
            _uiState.value =
                if (response.topResult == null && response.results.isEmpty()) {
                    SearchUiState.Empty
                } else {
                    SearchUiState.Success(response.topResult, response.results)
                }
        } catch (e: CancellationException) {
            // Pembatalan oleh collectLatest bukan error: lempar ulang
            // supaya tidak tertelan catch Throwable dan menjadi Error.
            throw e
        } catch (e: Throwable) {
            // B2: tangkap Throwable, bukan hanya Exception — repository
            // nyata turun ke jembatan UniFFI/JNI, dan kegagalan
            // level-Java di sana (mis. UnsatisfiedLinkError bila .so
            // gagal dimuat) adalah Error, bukan Exception; tanpa ini ia
            // lolos dari viewModelScope dan crash aplikasi (celah yang
            // sama dengan yang ditutup B1 di HomeViewModel).
            // Guard hasil basi (error): bila pencarian ini sudah
            // dibatalkan (pencarian baru sedang/sudah jalan, atau query
            // sudah dihapus), jangan publikasikan Error-nya — state
            // terbaru tidak boleh ditimpa kegagalan pencarian basi.
            // ensureActive() melempar CancellationException bila sudah
            // dibatalkan, yang diteruskan sebagai pembatalan, bukan Error.
            currentCoroutineContext().ensureActive()
            _uiState.value = SearchUiState.Error(
                "Pencarian gagal. Periksa koneksi internet, lalu coba lagi.",
            )
        }
    }
}
