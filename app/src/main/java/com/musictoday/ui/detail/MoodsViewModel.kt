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
import java.util.concurrent.atomic.AtomicInteger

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
 *
 * Hardening (wave/b8): tiap panggilan repository ditangkap sampai
 * [Throwable] — bukan hanya [Exception] — karena jalur bridge UniFFI/JNI
 * bisa melempar [Error] (UnsatisfiedLinkError / NoClassDefFoundError /
 * ExceptionInInitializerError saat `.so` gagal dimuat; lihat
 * MusicTodayApp.createSharedCore) dan Error yang lolos dari `launch`
 * akan crash aplikasi. [CancellationException] tetap diteruskan.
 * Respons basi (load lama yang selesai setelah load baru dimulai, mis.
 * tap dua mood cepat) dibuang lewat nomor urut request, supaya sections
 * / error tidak tertukar mood. [retry] berjalan sekuensial: daftar mood
 * dulu, sections mood terpilih hanya bila daftar berhasil dimuat dan
 * mood itu masih ada di daftar baru.
 */
class MoodsViewModel(
    private val repository: MusicRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _uiState = MutableStateFlow(MoodsUiState())
    val uiState: StateFlow<MoodsUiState> = _uiState.asStateFlow()

    /** Nomor urut load daftar mood / sections; respons dari nomor lama dibuang. */
    private val moodsRequestSeq = AtomicInteger(0)
    private val sectionsRequestSeq = AtomicInteger(0)

    init {
        loadMoods()
    }

    fun loadMoods() {
        scope.launch { loadMoodsInternal() }
    }

    /**
     * Memuat daftar mood. Mengembalikan true bila muat berhasil dan masih
     * menjadi request terbaru (tidak disalip load lain); false bila gagal
     * atau basi. Error apa pun (termasuk [Error] dari bridge native)
     * menjadi state Error, bukan crash.
     */
    private suspend fun loadMoodsInternal(): Boolean {
        val requestId = moodsRequestSeq.incrementAndGet()
        _uiState.update { it.copy(isLoading = true, error = null) }
        try {
            val moods = repository.moods()
            if (requestId != moodsRequestSeq.get()) return false
            _uiState.update { it.copy(isLoading = false, moods = moods) }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (requestId != moodsRequestSeq.get()) return false
            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = "Gagal memuat mood: ${e.message ?: "kesalahan tidak diketahui"}",
                )
            }
            return false
        }
    }

    fun selectMood(mood: MoodItem) {
        scope.launch { selectMoodInternal(mood) }
    }

    /**
     * Memuat sections satu mood. Mengembalikan true bila muat berhasil dan
     * masih menjadi request terbaru untuk mood yang masih terpilih.
     * Respons basi (mood sudah diganti sebelum respons tiba) dibuang:
     * sections / error milik mood lama tidak boleh menimpa mood baru.
     */
    private suspend fun selectMoodInternal(mood: MoodItem): Boolean {
        val requestId = sectionsRequestSeq.incrementAndGet()
        _uiState.update {
            it.copy(selectedMood = mood, isSectionsLoading = true, sections = emptyList(), error = null)
        }
        try {
            val sections = repository.mood(mood.id)
            if (!isCurrentSectionsRequest(requestId, mood)) return false
            _uiState.update { it.copy(isSectionsLoading = false, sections = sections) }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!isCurrentSectionsRequest(requestId, mood)) return false
            _uiState.update {
                it.copy(
                    isSectionsLoading = false,
                    error = "Gagal memuat mood ${mood.title}: " +
                        (e.message ?: "kesalahan tidak diketahui"),
                )
            }
            return false
        }
    }

    /** True bila request sections ini masih terbaru dan mood-nya masih terpilih. */
    private fun isCurrentSectionsRequest(requestId: Int, mood: MoodItem): Boolean =
        requestId == sectionsRequestSeq.get() && _uiState.value.selectedMood?.id == mood.id

    /**
     * Muat ulang daftar mood; bila ada mood terpilih, muat ulang
     * sections-nya juga — sekuensial, bukan bersamaan: load sections
     * hanya jalan bila daftar berhasil dimuat dan mood terpilih masih
     * ada di daftar baru. Bila daftar gagal dimuat, error daftar yang
     * tampil dan sections lama tidak dimuat ulang (percuma: kemungkinan
     * besar jaringan yang sama yang gagal). Bila mood terpilih hilang
     * dari daftar baru, pilihan + sections dibersihkan dan pengguna
     * diberi tahu lewat state Error.
     */
    fun retry() {
        scope.launch {
            val selected = _uiState.value.selectedMood
            val loaded = loadMoodsInternal()
            if (selected != null && loaded) {
                val stillListed = _uiState.value.moods.any { it.id == selected.id }
                if (stillListed) {
                    selectMoodInternal(selected)
                } else {
                    _uiState.update {
                        it.copy(
                            selectedMood = null,
                            sections = emptyList(),
                            isSectionsLoading = false,
                            error = "Mood ${selected.title} sudah tidak tersedia. Pilih mood lain.",
                        )
                    }
                }
            }
        }
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }
}
