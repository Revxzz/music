package com.musictoday.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musictoday.data.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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

    /**
     * Baca ulang flag fallback dari repository.
     *
     * Dipakai [HomeScreen] tiap kali layar masuk komposisi: flag hanya
     * dibaca di dalam [load], jadi bila fallback aktif saat pengguna di
     * layar lain (mis. Search) lalu kembali ke Home, banner "Mode
     * cadangan" tidak tampil sampai Home di-retry — padahal flag di Rust
     * bersifat sticky dan banner dimaksudkan tampil selama proses hidup
     * bila sekali saja jalur lokal terpakai.
     *
     * Best-effort, tidak pernah melempar ke pemanggil: pembacaan flag
     * tidak boleh merusak state UI. `repository.isFallbackActive()` pada
     * implementasi nyata adalah panggilan UniFFI
     * (`MusicToday.fallbackActive()`) yang bisa melempar bila pointer
     * native sudah di-dispose / JNA gagal. Sebelum perbaikan ini, lemparan
     * itu di jalur sukses menurunkan load yang sudah berhasil jadi Error
     * (data hilang), dan di jalur catch lolos dari `launch` → uncaught di
     * viewModelScope → crash aplikasi. Bila gagal dibaca, nilai terakhir
     * dipertahankan.
     */
    fun refreshFallbackFlag() {
        try {
            _isFallbackActive.value = repository.isFallbackActive()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Pertahankan nilai terakhir; flag gagal dibaca bukan error UI.
            // A2: Throwable, bukan Exception — pembacaan flag adalah
            // panggilan UniFFI yang bisa melempar Error JNA (lihat load()).
        }
    }

    /**
     * Job load yang sedang berjalan, bila ada.
     *
     * BUG (audit gelombang perbaikan tes 2026-12-22, lanjutan perbaikan
     * 07:48 WIB): [load] sebelumnya meluncurkan `viewModelScope.launch`
     * baru tanpa membatalkan load lama. Dua load yang tumpang tindih
     * (mis. pengguna mengetuk "Coba lagi" dua kali cepat, atau `retry()`
     * saat load pertama masih menunggu jaringan) sama-sama menulis
     * [_uiState]: load lama yang selesai belakangan menimpa hasil load
     * baru dengan data basi — state akhir tidak mencerminkan request
     * terakhir — plus request jaringan ganda yang sia-sia. Karena itu
     * load lama dibatalkan dulu di [load]; pembatalan bersifat kooperatif
     * dan aman di sini: load yang dibatalkan sedang tersuspensi di
     * `await()` (satu-satunya titik suspensi di badan load), jadi
     * CancellationException diteruskan di titik itu dan catch di bawah
     * melemparnya ulang tanpa pernah menulis state; penulisan state di
     * luar titik suspensi berjalan atomik di Main sehingga load lama
     * tidak bisa menyela di tengah penulisan load baru. Anak `async`
     * ikut dibatalkan sebagai child Job (structured concurrency), dan
     * CancellationException tidak pernah ditelan — `homeDeferred`
     * melemparnya ulang di dalam `async`, `loadExtraSections` juga.
     */
    private var loadJob: Job? = null

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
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
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                }
                val exploreDeferred = async { loadExtraSections { repository.explore() } }
                val chartsDeferred = async { loadExtraSections { repository.charts() } }
                val response = homeDeferred.await().getOrThrow()
                // Baca flag fallback setiap kali muat — termasuk saat
                // respons error (success=false) maupun saat home() melempar,
                // karena fallback bisa sudah aktif dari request sebelumnya.
                // Best-effort via refreshFallbackFlag(): lemparan dari
                // pembacaan flag tidak boleh menurunkan load sukses jadi
                // Error (lihat dok fungsi itu).
                refreshFallbackFlag()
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
            } catch (e: Throwable) {
                // A2: Throwable, bukan Exception — repository.home() adalah
                // panggilan UniFFI/JNA yang bisa melempar Error
                // (UnsatisfiedLinkError / ExceptionInInitializerError /
                // NoClassDefFoundError dari binding native yang baru
                // dimuat saat pertama dipanggil), bukan hanya Exception.
                // Error seperti itu sebelumnya lolos dari launch →
                // uncaught di viewModelScope → crash saat Beranda
                // pertama dimuat. Sekarang jadi state Error + tombol
                // coba lagi, seperti kegagalan jaringan. CancellationException
                // tetap dilempar ulang di atas (bukan Error).
                // Best-effort: lemparan dari pembacaan flag tidak boleh
                // lolos dari launch (→ crash) saat menangani error load.
                refreshFallbackFlag()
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
        } catch (e: Throwable) {
            // A2: Throwable seperti load() — panggilan UniFFI pelengkap
            // yang melempar Error jangan membunuh load Home.
            emptyList()
        }
    }
}
