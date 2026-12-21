package com.musictoday.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.musictoday.data.LyricsLine
import com.musictoday.data.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * State layar Lirik (Task 5C). Lirik kosong BUKAN error: [hasLyrics] false
 * dan [error] null → UI menampilkan "lirik tidak tersedia". Error hanya
 * untuk kegagalan muat (mis. API mati) dan tampil sebagai teks.
 */
data class LyricsUiState(
    val isLoading: Boolean = true,
    val lines: List<LyricsLine> = emptyList(),
    val activeIndex: Int = -1,
    val error: String? = null,
) {
    val hasLyrics: Boolean get() = lines.isNotEmpty()

    /**
     * Apakah lirik ini sinkron (punya timestamp nyata). Lirik biasa dari
     * fallback `plainLyrics` memakai `timeMs = 0` di semua baris (lihat
     * [com.musictoday.data.parsePlainLyrics]) → tidak sinkron → UI tidak
     * boleh me-highlight baris mana pun. Lihat [isSyncedLyrics].
     */
    val isSynced: Boolean get() = isSyncedLyrics(lines)
}

/**
 * Parser LRC murni: `"[mm:ss.xx] teks"` → [LyricsLine].
 *
 * - Satu baris boleh membawa beberapa tag waktu (`[02:00.00][02:05.00] teks`)
 *   → satu [LyricsLine] per tag.
 * - Fraksi detik: 1 digit = ratusan ms, 2 digit = puluhan ms (centisecond),
 *   3+ digit = milidetik (dipotong ke 3 digit). Tanpa fraksi = 0.
 * - Tag metadata (`[ti:...]`, `[ar:...]`) dan baris tanpa tag dilewati.
 * - Detik harus < 60, kalau tidak baris dilewati (mis. `[99:99]`).
 * - Hasil diurutkan menurut waktu.
 *
 * Catatan kontrak: `MusicRepository.lyrics()` sudah mengembalikan
 * `List<LyricsLine>` ter-parse (lihat `MusicRepository.kt`), jadi
 * [LyricsViewModel] mengonsumsi baris itu langsung. Parser ini adalah
 * parser kanonis lapisan UI untuk string LRC mentah (mis. sumber fallback
 * `syncedLyrics` dari endpoint lirik / lrclib) dan diuji di
 * `LyricsViewModelTest`.
 */
/**
 * Parser LRC — mendelegasikan ke parser kanonis lapisan data
 * ([com.musictoday.data.parseLrc]) agar tidak ada dua parser yang divergen.
 * Dipertahankan di sini supaya tes yang sudah ada tetap mengimpornya dari
 * paket ini.
 */
fun parseLrc(raw: String): List<LyricsLine> = com.musictoday.data.parseLrc(raw)

/**
 * Apakah daftar baris ini lirik sinkron (punya timestamp nyata).
 *
 * Lirik biasa (fallback `plainLyrics`) dikodekan sebagai baris-baris
 * dengan `timeMs = 0` (lihat `parsePlainLyrics` di lapisan data), jadi
 * "ada baris dengan waktu > 0" membedakannya dari LRC sinkron — LRC
 * sinkron nyata selalu punya minimal satu baris setelah detik ke-0.
 * Pengecualian yang diterima: file LRC sinkron yang HANYA berisi satu
 * baris `[00:00.00]` ikut terklasifikasi tidak sinkron; kerugiannya
 * hanya kosmetik (satu baris itu tidak di-highlight, tapi tetap tampil).
 * Lirik kosong → false (tidak ada yang perlu di-highlight).
 */
fun isSyncedLyrics(lines: List<LyricsLine>): Boolean =
    lines.any { it.timeMs > 0L }

/**
 * Indeks baris yang sedang berjalan pada [positionMs]: baris terakhir yang
 * waktunya <= posisi. -1 bila belum ada baris yang mulai (atau lirik kosong).
 * [lines] harus terurut menurut waktu (dijamin [LyricsViewModel]).
 * Hanya dipanggil untuk lirik sinkron — untuk lirik biasa (semua
 * `timeMs = 0`) hasilnya akan menunjuk baris terakhir, jadi pemanggil
 * WAJIB memeriksa [isSyncedLyrics] dulu (lihat [LyricsViewModel]).
 */
fun activeLineIndex(lines: List<LyricsLine>, positionMs: Long): Int {
    var index = -1
    for ((i, line) in lines.withIndex()) {
        if (line.timeMs <= positionMs) index = i else break
    }
    return index
}

/**
 * ViewModel layar Lirik.
 *
 * - Mengambil lirik via `repository.lyrics(id, artist, title)` — artist dan
 *   title wajib diisi (kontrak API: endpoint lirik menolak bila salah
 *   satunya kosong).
 * - Lirik kosong/tidak ada → [LyricsUiState.hasLyrics] false, error null →
 *   UI menampilkan "lirik tidak tersedia", bukan error/crash.
 * - Lagu yang hanya punya lirik biasa (fallback `plainLyrics`, N4):
 *   repository mengembalikan baris-baris `timeMs = 0` → [LyricsUiState.isSynced]
 *   false → [LyricsUiState.activeIndex] tetap -1 dan UI menampilkan semua
 *   baris tanpa highlight, apa pun posisi playbacknya.
 * - [updatePosition] dipanggil pemutar dengan posisi playback (ms) untuk
 *   highlight baris aktif. Posisi terakhir diingat ([lastPositionMs])
 *   supaya muat ulang lirik tidak me-reset highlight ke -1 di tengah lagu.
 */
class LyricsViewModel(
    private val songId: String,
    private val artist: String,
    private val title: String,
    private val repository: MusicRepository,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LyricsUiState())
    val uiState: StateFlow<LyricsUiState> = _uiState.asStateFlow()

    /** Posisi playback terakhir (ms) dari [updatePosition]; dipakai ulang saat [load]. */
    private var lastPositionMs: Long = 0L

    init {
        load()
    }

    /** Muat lirik; gagal → pesan error, bukan crash. */
    fun load() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val lines = withContext(dispatcher) {
                    repository.lyrics(songId, artist, title)
                }.sortedBy { it.timeMs }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        lines = lines,
                        // Lirik biasa (fallback plainLyrics, semua timeMs
                        // = 0) tidak pernah di-highlight: activeIndex -1.
                        // Jangan reset ke -1 untuk lirik sinkron: bila lagu
                        // sudah berjalan, highlight langsung ke baris yang
                        // sesuai posisi terakhir.
                        activeIndex = if (isSyncedLyrics(lines)) {
                            activeLineIndex(lines, lastPositionMs)
                        } else {
                            -1
                        },
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        lines = emptyList(),
                        activeIndex = -1,
                        error = "Gagal memuat lirik. Coba lagi nanti.",
                    )
                }
            }
        }
    }

    /** Perbarui baris aktif dari posisi playback saat ini (ms). */
    fun updatePosition(positionMs: Long) {
        lastPositionMs = positionMs
        _uiState.update { state ->
            state.copy(
                activeIndex = if (isSyncedLyrics(state.lines)) {
                    activeLineIndex(state.lines, positionMs)
                } else {
                    // Lirik biasa (fallback plainLyrics): tidak ada baris
                    // aktif — tanpa ini activeLineIndex akan menunjuk baris
                    // terakhir karena semua timeMs = 0 <= posisi.
                    -1
                },
            )
        }
    }
}

/** Factory manual (tanpa Hilt) untuk [LyricsViewModel]. */
class LyricsViewModelFactory(
    private val songId: String,
    private val artist: String,
    private val title: String,
    private val repository: MusicRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LyricsViewModel::class.java)) {
            return LyricsViewModel(songId, artist, title, repository) as T
        }
        throw IllegalArgumentException("ViewModel tidak dikenal: ${modelClass.name}")
    }
}
