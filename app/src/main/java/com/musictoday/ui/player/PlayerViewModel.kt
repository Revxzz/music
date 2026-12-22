package com.musictoday.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.musictoday.data.MusicRepository
import com.musictoday.data.local.Song
import com.musictoday.data.smallThumbnail
import com.musictoday.player.PlayerRepository
import com.musictoday.player.RepeatMode
import com.musictoday.player.StreamInfo
import com.musictoday.rust.toStreamInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.musictoday_core.MusicItem

/**
 * State layar Player (Task 5C). Error tampil sebagai teks Indonesia,
 * bukan crash — lihat [PlayerViewModel].
 */
data class PlayerUiState(
    val isLoading: Boolean = true,
    val songId: String = "",
    val title: String = "",
    val artist: String = "",
    val coverUrl: String? = null,
    val duration: String? = null,
    val isPlaying: Boolean = false,
    /** D4: posisi playback saat ini (ms) — progress bar; 0 bila belum ada. */
    val positionMs: Long = 0,
    /** D4: durasi lagu saat ini (ms) — batas atas progress bar; 0 = tidak diketahui. */
    val durationMs: Long = 0,
    /** D4: antrean dalam urutan putar (lihat [PlayerRepository.queueInPlayOrder]). */
    val queue: List<QueueTrack> = emptyList(),
    /** D4: indeks lagu saat ini di dalam [queue]; -1 bila di luar antrean. */
    val queueCurrentIndex: Int = -1,
    val sleepTimerMinutes: Int? = null,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val error: String? = null,
)

/**
 * Satu lagu dalam antrean putar (Fix Pass 2, F3/N9): id + metadata yang
 * sudah diketahui pemanggil (judul/artis/durasi/cover) supaya
 * [PlayerViewModel] tidak perlu memanggil `repository.audio(id)` lagi
 * hanya untuk metadata — satu pemutaran cukup memanggil `audio()` sekali
 * lewat jalur play (lihat N9 di bawah).
 */
data class QueueTrack(
    val id: String,
    val title: String = "",
    val artist: String = "",
    val durationSeconds: Long? = null,
    val coverUrl: String? = null,
)

/** Lagu (dan tipe tak dikenal) masuk antrean; album/artis/playlist tidak. */
fun isSongItem(item: MusicItem): Boolean =
    item.itemType != "artist" && item.itemType != "album" && item.itemType != "playlist"

/** Metadata antrean dari satu [MusicItem] (judul/artis/durasi/cover kecil). */
fun MusicItem.toQueueTrack(): QueueTrack = QueueTrack(
    id = id,
    title = title,
    artist = artists.joinToString(", ") { it.name },
    durationSeconds = durationSeconds?.toLong(),
    coverUrl = smallThumbnail()?.url,
)

/**
 * [Song] lokal dari satu [QueueTrack] — dipakai aksi "Tambah ke playlist"
 * (D1): lagu dari daftar remote (Home/Search) disimpan ke Room lewat
 * [com.musictoday.data.local.LibraryRepository.addToPlaylist], yang
 * lebih dulu menyisipkan metadata lagu ke tabel `songs`.
 */
fun QueueTrack.toSong(): Song = Song(
    id = id,
    title = title,
    artistName = artist,
    albumName = "",
    durationSeconds = durationSeconds?.toInt() ?: 0,
    thumbnailUrl = coverUrl,
)

/**
 * Antrean lagu dari sebuah daftar item (section Home, hasil Search,
 * track album/playlist): hanya lagu, urutan tampil dipertahankan.
 * Murni — bisa dites tanpa NavController.
 */
fun songQueueTracks(items: List<MusicItem>): List<QueueTrack> =
    items.filter(::isSongItem).map { it.toQueueTrack() }

/** "m:ss" dari durasi detik (dipakai bila durasi hanya diketahui angkanya). */
private fun formatDuration(seconds: Long): String =
    "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/**
 * ViewModel layar Player.
 *
 * - Memuat judul/artis/durasi lewat `MusicRepository.audio(id)`. Catatan:
 *   `SongStream` (kontrak Task 2) tidak membawa thumbnail, jadi cover
 *   dipasok pemanggil dari `MusicItem.smallThumbnail()` (w60/w120) lewat
 *   parameter [coverUrl] — bukan thumbnail besar. `coverUrl` null ATAU
 *   blank (string kosong/spasi) berarti "tidak ada sampul" dan TIDAK
 *   boleh membuat layar crash — dinormalisasi jadi null.
 * - Judul/artis kosong dari API diganti teks pengganti ("Judul tidak
 *   diketahui" / "Artis tidak diketahui") supaya layar tidak pernah
 *   menampilkan judul/artis kosong.
 * - Kontrol play/pause/next/previous + sleep timer didelegasikan ke
 *   [PlayerRepository] yang diterima lewat constructor (injeksi) supaya
 *   bisa dites dengan fake Player.
 * - Jalur error bersama (I2): ViewModel mengamati
 *   `PlayerRepository.playbackError`, sehingga kegagalan pemutaran dari
 *   jalur background/media session (PlaybackService) juga tampil di
 *   state `error` — bukan hanya kegagalan dari `player.play()` milik
 *   ViewModel sendiri. Pesan error yang ditampilkan adalah pesan
 *   Indonesia dari repository; catch lokal hanya memakai pesan fallback
 *   bila jalur itu kosong. Kolektor hanya memiliki error playback:
 *   emisi null (nilai awal / play sukses) tidak menghapus error muat
 *   lagu dari [load] — null hanya menghapus error playback yang
 *   sedang tampil (lihat komentar di init).
 * - Antrean/shuffle/repeat (N3): [setQueue], [toggleShuffle],
 *   [toggleRepeatMode], [next]/[previous] tanpa argumen memakai antrean
 *   in-memory milik [PlayerRepository] (terpisah dari antrean Room).
 * - `PlayerRepository.play()` bersifat blocking (panggilan bridge Rust)
 *   sehingga selalu dijalankan di [dispatcher] (default [Dispatchers.IO]),
 *   bukan di Main.
 *
 * Fix Pass 2:
 * - F3: antrean diisi pemanggil lewat [initialQueue]/[playQueue] (NavGraph
 *   mengisinya dari daftar yang sedang ditap). [next] tanpa argumen
 *   membedakan "antrean kosong" (audio masih jalan — `isPlaying` TIDAK
 *   diubah) dari "ujung antrean" (repository sudah stop — `isPlaying`
 *   jadi false), dibaca dari `player.isPlaying` setelah `next()` null.
 * - UX-07: autoplay — tap lagu langsung memutar ([playQueue], dan
 *   [autoplay] di init), dan lagu berikutnya putar otomatis saat lagu
 *   selesai ([onSongFinished], dipicu sinyal selesai nyata — lihat bawah).
 * - N9: satu pemutaran hanya memanggil `audio()` sekali BILA metadata
 *   lagu sudah diketahui pemanggil (tap dari daftar → [QueueTrack] masuk
 *   cache [trackMeta], [load] tidak memanggil `repository.audio(id)`;
 *   satu-satunya panggilan `audio()` adalah lewat `AudioSource` di dalam
 *   `player.play()`). Tanpa metadata, [load] memanggil `audio()` sekali
 *   untuk metadata DAN stream-nya dipakai [playNow] lewat
 *   `playWithStream` (Fix Pass 3) — tetap 1x. Jalur antrean tanpa
 *   argumen ([next]/[previous]/auto-advance) memakai `peekNextId`/
 *   `peekPreviousId` + prefetch + `nextWithStream` (Fix Pass 4 item 1)
 *   — juga 1x, termasuk saat `trackMeta` miss. Sisa 2x: `next(id)` /
 *   `previous(id)` berargumen bila `trackMeta` miss (hanya dipakai
 *   lewat override callback PlayerScreen / tes — UI produksi memakai
 *   jalur tanpa argumen), dan bila prefetch advance gagal lalu jatuh
 *   ke jalur lama (prefetch + load masing-masing 1x).
 *
 * Sinyal lagu selesai (UX-07, Fix Pass 3 item 3): [PlayerRepository]
 * dan antarmuka `Player` tidak mengekspos callback "lagu selesai"
 * maupun state playback ExoPlayer — jadi [PlayerViewModel] menerima
 * sinyal itu dari pemanggil lewat parameter [playbackEnded]: sebuah
 * `Flow` id lagu yang baru saja selesai, yang di produksi dipasok
 * dari `Player.Listener.onPlaybackStateChanged(STATE_ENDED)` pada
 * MediaController milik MainActivity — wiring itu SUDAH ada
 * (MainActivity: listener STATE_ENDED → SharedFlow → NavGraph →
 * factory ViewModel ini).
 *
 * `onMediaItemTransition` TIDAK cocok sebagai pengganti: ExoPlayer di
 * sini hanya memegang SATU media item (`setMediaUrl` menggantinya
 * tiap lagu) — antrean hidup di repository, bukan di ExoPlayer —
 * sehingga tidak ada transisi item saat lagu habis; yang ada hanya
 * STATE_ENDED.
 *
 * Bila [playbackEnded] null (belum di-wiring / pemakaian lama), yang
 * jalan adalah pengamat posisi fallback ([startPositionWatch]): posisi
 * playback nyata ExoPlayer (`PlayerRepository.positionMs`, sudah
 * dipakai highlight lirik) dicuplik tiap 500 ms selama lagu diputar,
 * dan [onSongFinished] dipanggil saat posisi mencapai durasi lagu
 * yang diketahui. Ini BUKAN timer durasi lama: timer lama
 * (`delay(durasi)`) menghitung waktu dinding dan meleset saat
 * buffering — posisi ExoPlayer diam saat buffering, jadi pengamat ini
 * tidak bisa memajukan lagu lebih cepat dari audio yang benar-benar
 * sudah diputar. Timer durasi dihapus total (Fix Pass 3 item 3).
 * Keterbatasan fallback: butuh durasi metadata yang benar; bila
 * durasi tidak diketahui/salah, deteksi selesai tidak jalan (sama
 * seperti timer lama) — jalur listener tidak punya keterbatasan ini.
 *
 * D4: pengamat yang sama JUGA memutakhirkan progress bar — cuplikan
 * posisi/durasi ditulis ke state (`positionMs`/`durationMs`) tiap
 * 500 ms selama lagu diputar, TERLEPAS dari [playbackEnded] dan
 * auto-advance. Hanya deteksi selesai yang tetap khusus fallback
 * (lihat [startPositionWatch]); dengan [playbackEnded] dipasok
 * (jalur produksi), pengamat tidak memajukan lagu.
 *
 * Anti autoplay ganda: [onSongFinished] menerima id lagu yang selesai
 * dan hanya bereaksi bila id itu MASIH lagu saat ini, plus penanda
 * sekali-tangani per lagu ([endedHandledFor], direset tiap [load]) —
 * jadi STATE_ENDED yang terkirim dua kali, atau pengamat posisi yang
 * menembak bersamaan dengan listener, hanya memajukan SATU lagu.
 */
class PlayerViewModel(
    songId: String,
    private val repository: MusicRepository,
    private val player: PlayerRepository,
    private val coverUrl: String? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** UX-07: bila true, lagu dimuat di init langsung diputar (bukan hanya dibuka). */
    private val autoplay: Boolean = false,
    /** F3: antrean awal (dari daftar yang ditap); kosong = tanpa antrean. */
    private val initialQueue: List<QueueTrack> = emptyList(),
    private val initialQueueIndex: Int = 0,
    /**
     * Fix Pass 3 item 3: sinyal selesai nyata dari ExoPlayer — Flow id
     * lagu yang baru selesai (`Player.Listener.onPlaybackStateChanged`
     * STATE_ENDED pada MediaController MainActivity; wiring sudah ada:
     * MainActivity → NavGraph → factory ini). Null = pakai pengamat
     * posisi fallback ([startPositionWatch]). Default null supaya
     * pemakaian lama (tes) tidak berubah.
     */
    private val playbackEnded: Flow<String>? = null,
) : ViewModel() {

    private var currentSongId: String = songId

    /**
     * Cache metadata per id (N9): judul/artis/durasi yang sudah diketahui
     * — dari [initialQueue]/[playQueue] atau dari satu panggilan
     * `audio()` sebelumnya. [load] memakai ini dan tidak memanggil
     * `audio()` lagi untuk id yang sama. Hanya URL stream yang TIDAK
     * di-cache di sini (URL kedaluwarsa; `play()` selalu mengambil baru).
     */
    private val trackMeta = mutableMapOf<String, QueueTrack>()

    /**
     * Stream yang baru diambil [load] untuk lagu saat ini (N9, Fix Pass 3):
     * supaya [playNow] memakai `player.playWithStream` dan tidak memanggil
     * `audio()` kedua kalinya. Hanya berlaku untuk id yang sama; dibersihkan
     * tiap [load] lagu lain dan setelah dipakai sekali.
     */
    private var prefetchedStream: StreamInfo? = null
    private var prefetchedStreamId: String? = null

    /** Pengamat posisi (Fix Pass 3 item 3, diperluas D4): progress bar + deteksi selesai fallback. */
    private var positionWatchJob: Job? = null

    /**
     * D4: true selama user menggeser slider seek — pengamat posisi
     * tidak boleh menimpa posisi yang sedang digeser (slider akan
     * meloncat kembali). Direset [seekTo].
     */
    private var isSeeking: Boolean = false

    /**
     * Id lagu yang ended-nya sudah ditangani (anti autoplay ganda);
     * direset tiap [load] supaya lagu yang diputar ulang (repeat ONE)
     * tetap bisa maju saat selesai lagi.
     */
    private var endedHandledFor: String? = null

    /**
     * Auto-advance aktif bila ViewModel dibuat dengan [autoplay] ATAU
     * lagu dimulai lewat [playQueue] (tap lagu = niat memutar sampai
     * habis). Manual `togglePlayPause` pada VM tanpa autoplay tidak
     * mengaktifkannya — supaya tes lama tanpa autoplay tidak berubah.
     */
    private var autoAdvanceEnabled: Boolean = autoplay

    private val _uiState = MutableStateFlow(
        // coverUrl blank ("" / spasi) diperlakukan sama dengan null: tidak ada sampul.
        PlayerUiState(songId = songId, coverUrl = coverUrl?.takeIf { it.isNotBlank() }),
    )
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    init {
        // C1-B1: tangkap SEBELUM setQueue di bawah — setQueue menimpa
        // currentSongId repository ke lagu awal antrean, sehingga
        // pemeriksaan "repository sudah memutar lagu ini" di
        // playNowAsync (yang membaca player.currentSongId) akan selalu
        // benar bila ada lagu yang sedang diputar: tap lagu lain saat
        // lagu berjalan tidak pernah memutar lagu baru (UI menampilkan
        // lagu baru, audio tetap lagu lama). Tangkapan memakai id target
        // yang akan dimuat (initialQueue bisa menggesernya dari songId).
        val targetId = if (initialQueue.isNotEmpty()) {
            initialQueue[initialQueueIndex.coerceIn(initialQueue.indices)].id
        } else {
            songId
        }
        val alreadyPlayingTarget = player.isPlaying && player.currentSongId == targetId
        // F3: isi antrean repository dari daftar yang ditap sebelum memuat.
        if (initialQueue.isNotEmpty()) {
            initialQueue.forEach { if (it.title.isNotBlank()) trackMeta[it.id] = it }
            // B3: setQueue di konstruktor TIDAK BOLEH membunuh pembuatan
            // ViewModel (crash saat membuka layar Player) — kegagalan
            // antrean ditangkap dan load() tetap jalan untuk lagu
            // target, supaya lagu masih bisa diputar manual. Error di
            // sini bisa terhapus oleh load() yang sukses (load selalu
            // mereset error di awal — semantik yang sudah ada); yang
            // dijamin adalah konstruksi tidak pernah melempar.
            try {
                player.setQueue(initialQueue.map { it.id }, initialQueueIndex)
                currentSongId = player.currentSongId
                    ?: initialQueue[initialQueueIndex.coerceIn(initialQueue.indices)].id
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "Gagal memuat antrean lagu. Coba lagi.") }
            }
            _uiState.update { it.copy(songId = currentSongId) }
        }
        refreshQueueState()
        load(currentSongId, autoplayAfterLoad = autoplay, alreadyPlayingThis = alreadyPlayingTarget)
        // I2: amati jalur error bersama milik repository — kegagalan dari
        // PlaybackService (jalur background) tampil di state error juga.
        // Play yang sukses menghapus error (playbackError jadi null).
        // Kolektor HANYA memiliki error playback: emisi null (nilai awal
        // StateFlow, atau play sukses) TIDAK boleh menghapus error muat
        // lagu dari load() — dulu emisi null awal ini menimpa error
        // "Gagal memuat lagu" yang baru diset load() di init, sehingga
        // tes memuatGagalMenampilkanPesanErrorIndonesiaBukanCrash gagal
        // (assertNotNull error) di bawah UnconfinedTestDispatcher, dan
        // di produksi pun emisi null yang sama bisa menghapus error muat
        // lagu yang sedang tampil (mis. play sukses di background
        // setelah load gagal). Karena itu kolektor mengingat error
        // playback terakhir yang diterapkannya; null hanya menghapus
        // error yang sedang tampil bila error itu memang error playback.
        var lastPlaybackError: String? = null
        viewModelScope.launch {
            player.playbackError.collect { error ->
                if (error != null) {
                    lastPlaybackError = error
                    _uiState.update { it.copy(error = error) }
                } else if (lastPlaybackError != null) {
                    val shown = lastPlaybackError
                    lastPlaybackError = null
                    _uiState.update { current ->
                        if (current.error == shown) current.copy(error = null) else current
                    }
                }
            }
        }
        // N3: amati state shuffle/repeat milik repository.
        viewModelScope.launch {
            player.shuffleEnabled.collect { enabled ->
                _uiState.update { it.copy(isShuffleEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            player.repeatMode.collect { mode ->
                _uiState.update { it.copy(repeatMode = mode) }
            }
        }
        // Fix Pass 3 item 3: sinyal selesai nyata dari ExoPlayer
        // (STATE_ENDED, lihat KDoc kelas). Hanya sesi auto-advance
        // (autoplay / playQueue) yang bereaksi — manual togglePlayPause
        // pada VM tanpa autoplay tidak mengaktifkannya, seperti dulu.
        playbackEnded?.let { ended ->
            viewModelScope.launch {
                ended.collect { endedSongId ->
                    if (autoAdvanceEnabled) onSongFinished(endedSongId)
                }
            }
        }
    }

    /**
     * Muat info lagu; gagal → pesan error, bukan crash.
     *
     * N9: bila metadata id ini sudah ada di cache ([trackMeta] — dari
     * antrean atau pemutaran sebelumnya), `repository.audio(id)` TIDAK
     * dipanggil; bila belum ada, satu panggilan `audio()` mengisi cache.
     * [autoplayAfterLoad] true → lagu langsung diputar setelah metadata
     * siap (dipakai init autoplay + [playQueue]); false untuk
     * [next]/[previous] karena lagunya sudah diputar duluan oleh
     * repository.
     *
     * C1-B1: [alreadyPlayingThis] adalah hasil tangkapan "repository
     * sudah memutar lagu ini" SEBELUM setQueue (init / playQueue).
     * Null = tidak ada tangkapan (load langsung) — playNowAsync
     * menentukan sendiri dari state repository saat ini. Non-null =
     * pakai tangkapan ini, karena setQueue sudah menimpa currentSongId
     * repository sehingga pemeriksaan langsung di playNowAsync tidak
     * lagi bisa dipercaya.
     */
    fun load(
        id: String,
        autoplayAfterLoad: Boolean = false,
        alreadyPlayingThis: Boolean? = null,
    ) {
        currentSongId = id
        endedHandledFor = null
        if (prefetchedStreamId != id) {
            prefetchedStream = null
            prefetchedStreamId = null
        }
        stopPositionWatch()
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val cached = trackMeta[id]?.takeIf { it.title.isNotBlank() }
                if (cached != null) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            songId = id,
                            title = cached.title,
                            artist = cached.artist.ifBlank { "Artis tidak diketahui" },
                            duration = cached.durationSeconds?.let(::formatDuration),
                            durationMs = cached.durationSeconds?.times(1000) ?: 0L,
                            positionMs = 0L,
                            error = null,
                        )
                    }
                } else {
                    val stream = withContext(dispatcher) { repository.audio(id) }
                    // N9: simpan stream untuk playNow — playWithStream
                    // memakainya tanpa memanggil audio() kedua kalinya.
                    prefetchedStream = stream.toStreamInfo()
                    prefetchedStreamId = id
                    trackMeta[id] = QueueTrack(
                        id = id,
                        title = stream.title,
                        artist = stream.author,
                        durationSeconds = stream.durationSeconds?.toLong(),
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            songId = id,
                            title = stream.title.ifBlank { "Judul tidak diketahui" },
                            artist = stream.author.ifBlank { "Artis tidak diketahui" },
                            duration = stream.duration,
                            durationMs = stream.durationSeconds?.toLong()?.times(1000) ?: 0L,
                            positionMs = 0L,
                            error = null,
                        )
                    }
                }
                // D4: metadata lagu ini bisa melengkapi judul antrean.
                refreshQueueState()
                // Lagu sedang diputar (mis. setelah next()/previous()):
                // mulai pengamat posisi fallback untuk lagu ini.
                if (_uiState.value.isPlaying) startPositionWatch()
                if (autoplayAfterLoad) playNowAsync(alreadyPlayingThis)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // D2: metadata lagu lokal tidak butuh jaringan — bila
                // audio() gagal (mis. offline) tapi file unduhannya
                // ada, tampilkan lagu dengan judul pengganti dan tetap
                // autoplay (playNow → player.play → resolve lokal);
                // bila file-nya hilang, pesannya spesifik ("unduh
                // ulang"), bukan "periksa koneksi". Pemeriksaan lokal
                // jalan di [dispatcher] (IO): lookup produksi membaca
                // Room secara blocking dan tidak boleh menahan main
                // thread. Tanpa localAudioSource kedua pemeriksaan
                // false dan perilaku lama tidak berubah.
                val (isMissing, isLocal) = withContext(dispatcher) {
                    player.isLocalFileMissing(id) to player.isLocallyAvailable(id)
                }
                when {
                    isMissing -> _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = "File lagu tidak ditemukan di perangkat. " +
                                "Unduh ulang lagu ini.",
                        )
                    }
                    isLocal -> {
                        val cached = trackMeta[id]?.takeIf { it.title.isNotBlank() }
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                songId = id,
                                title = cached?.title ?: "Judul tidak diketahui",
                                artist = cached?.artist?.ifBlank { "Artis tidak diketahui" }
                                    ?: "Artis tidak diketahui",
                                duration = cached?.durationSeconds?.let(::formatDuration),
                                error = null,
                            )
                        }
                        if (_uiState.value.isPlaying) startPositionWatch()
                        if (autoplayAfterLoad) playNowAsync(alreadyPlayingThis)
                    }
                    else -> _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = "Gagal memuat lagu. Periksa koneksi lalu coba lagi.",
                        )
                    }
                }
            } catch (e: LinkageError) {
                // B6: sama seperti Artist/AlbumViewModel — kegagalan
                // jembatan native dari repository.audio(id) adalah Error,
                // bukan Exception; tanpa ini, tap lagu dari layar detail
                // (initialQueue + autoplay → load ini) crash saat bridge
                // native gagal. Error fatal JVM lain sengaja tidak
                // ditangkap.
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = "Gagal memuat lagu. Periksa koneksi lalu coba lagi.",
                    )
                }
            }
        }
    }

    /**
     * Putar lagu saat ini (suspend): play repository + tandai + mulai pengamat posisi.
     *
     * N9 (Fix Pass 3): bila [load] baru saja mengambil stream lagu ini,
     * pakai `playWithStream` supaya `audio()` tidak dipanggil kedua kalinya.
     * Stream yang sudah dipakai dibersihkan; pemutaran ulang memakai `play()`.
     */
    private suspend fun playNow() {
        val prefetched = prefetchedStream.takeIf { prefetchedStreamId == currentSongId }
        prefetchedStream = null
        prefetchedStreamId = null
        // C1-B3: tangkap id di Main SEBELUM withContext — membaca
        // currentSongId di dalam withContext(dispatcher) berarti
        // membacanya dari thread IO, dan load() lagu lain bisa
        // mengubahnya di sela penangguhan: stream prefetched lagu lama
        // bisa dipasangkan ke id lagu baru (audio lagu lama, UI lagu baru).
        val id = currentSongId
        withContext(dispatcher) {
            if (prefetched != null) player.playWithStream(id, prefetched)
            else player.play(id)
        }
        _uiState.update { it.copy(isPlaying = true, error = null) }
        startPositionWatch()
    }

    /**
     * Putar lagu saat ini di coroutine sendiri (dipakai autoplay [load]).
     * Bila repository SUDAH memutar lagu ini (mis. dibuka dari MiniPlayer
     * saat lagu jalan), jangan putar ulang dari awal — cukup sinkronkan
     * state dan mulai pengamat posisi.
     */
    private fun playNowAsync(alreadyPlayingThis: Boolean? = null) {
        viewModelScope.launch {
            try {
                // C1-B1: bila pemanggil sudah menangkap sebelum setQueue,
                // pakai tangkapan itu (lihat load()); bila tidak ada
                // tangkapan, baca state repository saat ini — benar untuk
                // load langsung karena tidak ada setQueue di antaranya.
                val alreadyPlaying = alreadyPlayingThis
                    ?: (player.isPlaying && player.currentSongId == currentSongId)
                if (alreadyPlaying) {
                    _uiState.update { it.copy(isPlaying = true, error = null) }
                    startPositionWatch()
                    return@launch
                }
                playNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = player.playbackError.value
                            ?: "Gagal memutar lagu. Coba lagi.",
                    )
                }
            } catch (e: LinkageError) {
                // B6: sama seperti load() di atas — kegagalan jembatan
                // native dari player.play(id) (AudioSource → audio())
                // adalah Error; tanpa ini, tap lagu dari layar detail
                // (autoplay → playNowAsync ini) crash saat bridge native
                // gagal. playGuarded di PlayerRepository tidak mengisi
                // playbackError untuk Error ini, jadi pesan fallback yang
                // tampil.
                _uiState.update {
                    it.copy(
                        error = player.playbackError.value
                            ?: "Gagal memutar lagu. Coba lagi.",
                    )
                }
            }
        }
    }

    /** Putar bila sedang jeda, jeda bila sedang memutar. */
    fun togglePlayPause() {
        viewModelScope.launch {
            try {
                if (_uiState.value.isPlaying) {
                    stopPositionWatch()
                    withContext(dispatcher) { player.pause() }
                    _uiState.update { it.copy(isPlaying = false) }
                } else {
                    playNow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // I2: utamakan pesan dari jalur error repository (sudah
                // diisi play() sebelum melempar); fallback hanya bila kosong.
                _uiState.update {
                    it.copy(
                        error = player.playbackError.value
                            ?: "Gagal memutar lagu. Coba lagi.",
                    )
                }
            }
        }
    }

    /**
     * C5-1: metadata lagu saat ini untuk DownloadWorker.enqueue —
     * dipakai tombol "Unduh" di PlayerScreen. Sebelum perbaikan ini
     * tidak ada satu pun pemanggil DownloadWorker.enqueue di aplikasi,
     * jadi fitur unduh (worker + DownloadUrlProvider yang sudah
     * ter-wiring di Application) tidak pernah bisa dipakai dari UI.
     * Judul/artis dari state; durasi + cover dari cache antrean bila ada
     * (durasi di state hanya string terformat "m:ss"). Null bila belum
     * ada lagu (songId kosong) — tombol Unduh juga dinonaktifkan.
     */
    fun currentSongForDownload(): Song? {
        val state = _uiState.value
        if (state.songId.isBlank()) return null
        val meta = trackMeta[state.songId]
        return Song(
            id = state.songId,
            title = state.title,
            artistName = state.artist,
            albumName = "",
            durationSeconds = meta?.durationSeconds?.toInt() ?: 0,
            thumbnailUrl = state.coverUrl ?: meta?.coverUrl,
        )
    }

    /** Pindah ke lagu berikutnya (stop dulu bila sedang memutar, lalu muat infonya). */
    fun next(nextSongId: String) {
        viewModelScope.launch {
            try {
                withContext(dispatcher) { player.next(nextSongId) }
                _uiState.update { it.copy(isPlaying = true, error = null) }
                load(nextSongId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // next() sudah stop dulu sebelum play gagal — playback
                // berhenti, jadi isPlaying harus false (bukan tertinggal true).
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        error = player.playbackError.value
                            ?: "Gagal memutar lagu berikutnya. Coba lagi.",
                    )
                }
            }
        }
    }

    /**
     * Maju ke lagu berikutnya dalam antrean repository (N3).
     *
     * Fix Pass 4 item 1 (residu N9): id berikut diintip dulu lewat
     * `player.peekNextId()`, lalu metadata + stream-nya di-prefetch
     * SEBELUM memutar ([prefetchStream]) dan diputar lewat
     * `player.nextWithStream` — total 1x `audio()` per lagu, bukan 2x
     * (play + load). Bila prefetch gagal, jatuh kembali ke jalur lama
     * (`player.next()` lalu `load()`), supaya lagu tetap jalan dan
     * error metadata tampil seperti sebelumnya.
     *
     * F3: `player.next()` null punya DUA arti yang dibedakan lewat
     * `player.isPlaying` — antrean kosong (repository tidak menyentuh
     * player, audio masih jalan → `isPlaying` TIDAK diubah) vs ujung
     * antrean dengan repeat OFF (repository sudah stop → `isPlaying`
     * jadi false). [autoAdvance] true (lagu selesai) berarti lagu sudah
     * habis: tidak ada lagu berikut → berhenti juga bila antrean kosong.
     */
    fun next() {
        advance(autoAdvance = false)
    }

    /**
     * Fix Pass 4 item 1 (residu N9): ambil metadata + stream lagu [id]
     * SEBELUM diputar — satu panggilan `repository.audio(id)` yang
     * mengisi [trackMeta] dan mengembalikan stream-nya untuk
     * `player.nextWithStream`. Mengembalikan null (tanpa panggilan
     * audio) bila metadata sudah ada di cache. Stream TIDAK disimpan
     * ke [prefetchedStream] dengan sengaja: stream ini langsung dipakai
     * pemutar, dan menyimpannya akan membuat `playNow()` berikutnya
     * memutar ulang dari awal (lewat `playWithStream`) alih-alih
     * melanjutkan. Melempar bila `audio()` gagal — pemanggil jatuh
     * kembali ke jalur lama (lihat [advance]).
     */
    private suspend fun prefetchStream(id: String): StreamInfo? {
        if (trackMeta[id]?.title?.isNotBlank() == true) return null
        val stream = withContext(dispatcher) { repository.audio(id) }
        trackMeta[id] = QueueTrack(
            id = id,
            title = stream.title,
            artist = stream.author,
            durationSeconds = stream.durationSeconds?.toLong(),
        )
        return stream.toStreamInfo()
    }

    private fun advance(autoAdvance: Boolean, forSongId: String? = null) {
        viewModelScope.launch {
            // Ended-event yang telat (ganti lagu manual sudah jalan
            // duluan): jangan majukan antrean dua kali.
            if (forSongId != null && currentSongId != forSongId) return@launch
            // C1-B2: tangkap id lagu saat advance dimulai — prefetch di
            // bawah menangguhkan coroutine 1–4 detik (jaringan); selama
            // itu user bisa mengetuk lagu lain (playQueue/load mengubah
            // currentSongId secara sinkron). Penjaga sesudah prefetch
            // membatalkan advance yang sudah basi.
            val startId = currentSongId
            try {
                val peeked = player.peekNextId()
                var prefetchFailed = false
                var prefetched: StreamInfo? = null
                if (peeked != null) {
                    try {
                        prefetched = prefetchStream(peeked)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Prefetch gagal: jalur lama di bawah (player
                        // .next() memutar, load() menampilkan error
                        // metadata seperti sebelumnya).
                        prefetchFailed = true
                    }
                }
                // C1-B2: lagu berganti selama prefetch — advance ini basi.
                // Tanpa penjaga ini, lagu hasil peek lama tetap diputar
                // dan load(peeked) menimpa pilihan user (audio ≠ UI).
                // Penjaga juga melindungi jalur fallback player.next() di
                // bawah: antrean sudah milik lagu baru, bukan lagu lama.
                if (currentSongId != startId) return@launch
                if (peeked != null && !prefetchFailed) {
                    withContext(dispatcher) {
                        if (prefetched != null) player.nextWithStream(peeked, prefetched)
                        else player.next(peeked)
                    }
                    _uiState.update { it.copy(isPlaying = true, error = null) }
                    load(peeked)
                    return@launch
                }
                val id = withContext(dispatcher) { player.next() }
                if (id == null) {
                    if (autoAdvance || !player.isPlaying) {
                        _uiState.update { it.copy(isPlaying = false) }
                    }
                    return@launch
                }
                _uiState.update { it.copy(isPlaying = true, error = null) }
                load(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        error = player.playbackError.value
                            ?: "Gagal memutar lagu berikutnya. Coba lagi.",
                    )
                }
            }
        }
    }

    /**
     * Pindah ke lagu sebelumnya (stop dulu bila sedang memutar, lalu muat infonya).
     *
     * `PlayerRepository` tidak punya `previous()` khusus — pergantian lagu
     * selalu lewat `next(id)` (stop dulu lalu play) — jadi previous memakai
     * jalur yang sama dengan id lagu sebelumnya dari antrean pemanggil.
     */
    fun previous(previousSongId: String) {
        viewModelScope.launch {
            try {
                withContext(dispatcher) { player.next(previousSongId) }
                _uiState.update { it.copy(isPlaying = true, error = null) }
                load(previousSongId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        error = player.playbackError.value
                            ?: "Gagal memutar lagu sebelumnya. Coba lagi.",
                    )
                }
            }
        }
    }

    /**
     * Mundur ke lagu sebelumnya dalam antrean repository (N3).
     * Antrean kosong → `player.previous()` null → tidak ada yang berubah
     * (F3: state tidak dirusak).
     *
     * Fix Pass 4 item 1 (residu N9): sama seperti [advance] — id
     * sebelumnya diintip lewat `player.peekPreviousId()`, di-prefetch,
     * lalu diputar lewat `player.nextWithStream` (total 1x `audio()`);
     * prefetch gagal → jatuh ke jalur lama (`player.previous()`).
     */
    fun previous() {
        viewModelScope.launch {
            // C1-B2: sama seperti advance — tangkap id sebelum prefetch,
            // batal bila lagu berganti selama prefetch menangguhkan.
            val startId = currentSongId
            try {
                val peeked = player.peekPreviousId()
                var prefetchFailed = false
                var prefetched: StreamInfo? = null
                if (peeked != null) {
                    try {
                        prefetched = prefetchStream(peeked)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        prefetchFailed = true
                    }
                }
                // C1-B2: lagu berganti selama prefetch — previous ini basi.
                if (currentSongId != startId) return@launch
                if (peeked != null && !prefetchFailed) {
                    withContext(dispatcher) {
                        if (prefetched != null) player.nextWithStream(peeked, prefetched)
                        else player.next(peeked)
                    }
                    _uiState.update { it.copy(isPlaying = true, error = null) }
                    load(peeked)
                    return@launch
                }
                val id = withContext(dispatcher) { player.previous() }
                if (id == null) return@launch // Antrean kosong: tidak ada yang berubah.
                _uiState.update { it.copy(isPlaying = true, error = null) }
                load(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        error = player.playbackError.value
                            ?: "Gagal memutar lagu sebelumnya. Coba lagi.",
                    )
                }
            }
        }
    }

    /**
     * D4: pratinjau geser slider — posisi state ikut jari user TANPA
     * memanggil ExoPlayer (seek tiap tick drag akan tersendat); seek
     * nyata terjadi sekali di [seekTo] saat jari dilepas. Posisi
     * dijepit ke [0, durasi] bila durasi diketahui.
     */
    fun seekPreview(positionMs: Long) {
        val duration = _uiState.value.durationMs
        val clamped = if (duration > 0) positionMs.coerceIn(0L, duration)
            else positionMs.coerceAtLeast(0L)
        isSeeking = true
        _uiState.update { it.copy(positionMs = clamped) }
    }

    /**
     * D4: lompat ke posisi (ms) — dipanggil saat geser slider selesai.
     * Mendelegasikan ke [PlayerRepository.seekTo] (ExoPlayer) lewat
     * [dispatcher] seperti kontrol putar lainnya; posisi state
     * diperbarui optimistis supaya slider tidak meloncat balik sebelum
     * tick pengamat berikutnya. Gagal → pesan error Indonesia, bukan crash.
     * Tanpa lagu (songId kosong) = no-op.
     */
    fun seekTo(positionMs: Long) {
        if (_uiState.value.songId.isBlank()) return
        val duration = _uiState.value.durationMs
        val clamped = if (duration > 0) positionMs.coerceIn(0L, duration)
            else positionMs.coerceAtLeast(0L)
        isSeeking = false
        _uiState.update { it.copy(positionMs = clamped) }
        viewModelScope.launch {
            try {
                withContext(dispatcher) { player.seekTo(clamped) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        error = player.playbackError.value
                            ?: "Gagal melompat ke posisi lagu. Coba lagi.",
                    )
                }
            }
        }
    }

    /**
     * D4: tap lagu di antrean tampilan → pindah ke lagu itu (stop dulu
     * lalu putar, jalur yang sama dengan [next] berargumen). Tap lagu
     * yang sedang diputar = no-op (tidak memutar ulang dari awal);
     * id di luar antrean diabaikan.
     */
    fun playQueueTrack(id: String) {
        if (id == currentSongId) return
        if (id !in player.queue) return
        next(id)
    }

    /**
     * D4: sinkronkan antrean tampilan dari antrean putar repository +
     * cache metadata [trackMeta]. Lagu yang metadatanya belum diketahui
     * (belum pernah diputar / bukan dari daftar yang ditap) tampil
     * dengan judul kosong — layar menggantinya "Judul tidak diketahui".
     * Dipanggil tiap kali antrean atau metadata berubah (init /
     * setQueue / playQueue / load selesai).
     */
    private fun refreshQueueState() {
        val ids = player.queueInPlayOrder
        _uiState.update {
            it.copy(
                queue = ids.map { id -> trackMeta[id] ?: QueueTrack(id = id) },
                queueCurrentIndex = ids.indexOf(currentSongId),
            )
        }
    }

    /**
     * Isi antrean pemutaran (N3) dan muat info lagu awalnya.
     * Tidak memulai pemutaran — user menekan Putar sendiri.
     * B3: kegagalan setQueue (repository/engine) → error Indonesia,
     * bukan lemparan ke pemanggil UI (onClick Compose yang melempar =
     * crash). Tanpa antrean yang terisi, load() tidak dipanggil.
     */
    fun setQueue(ids: List<String>, startIndex: Int = 0) {
        try {
            player.setQueue(ids, startIndex)
        } catch (e: Exception) {
            _uiState.update { it.copy(error = "Gagal memuat antrean lagu. Coba lagi.") }
            return
        }
        val id = player.currentSongId ?: return
        currentSongId = id
        refreshQueueState()
        load(id)
    }

    /**
     * Isi antrean dari daftar yang ditap lalu LANGSUNG memutar lagu awal
     * (F3 + UX-07: tap lagu = antrean terisi + suara jalan, tanpa
     * menekan Putar dulu). Metadata daftar masuk cache sehingga
     * pemutaran ini hanya memanggil `audio()` sekali (N9, lewat play).
     */
    fun playQueue(tracks: List<QueueTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        autoAdvanceEnabled = true
        // C1-B1: tangkap SEBELUM setQueue (alasan sama seperti init —
        // setQueue menimpa currentSongId repository ke lagu target).
        val targetId = tracks[startIndex.coerceIn(tracks.indices)].id
        val alreadyPlayingTarget = player.isPlaying && player.currentSongId == targetId
        tracks.forEach { if (it.title.isNotBlank()) trackMeta[it.id] = it }
        // B3: sama seperti setQueue — kegagalan mengisi antrean → error
        // Indonesia, bukan lemparan ke pemanggil UI; lagu tidak diputar.
        try {
            player.setQueue(tracks.map { it.id }, startIndex)
        } catch (e: Exception) {
            _uiState.update { it.copy(error = "Gagal memuat antrean lagu. Coba lagi.") }
            return
        }
        val id = player.currentSongId
            ?: tracks[startIndex.coerceIn(tracks.indices)].id
        currentSongId = id
        refreshQueueState()
        load(id, autoplayAfterLoad = true, alreadyPlayingThis = alreadyPlayingTarget)
    }

    /**
     * Dipanggil saat lagu saat ini selesai (UX-07, Fix Pass 3 item 3):
     * maju ke lagu berikutnya dalam antrean; di lagu terakhir (repeat
     * OFF) atau antrean kosong, playback berhenti. Pemanggil: sinyal
     * selesai nyata [playbackEnded] (STATE_ENDED) atau pengamat posisi
     * fallback ([startPositionWatch]) — BUKAN timer durasi (dihapus).
     * Tidak melakukan apa-apa bila sedang dijeda.
     *
     * Anti autoplay ganda: hanya bereaksi bila [endedSongId] MASIH lagu
     * saat ini DAN lagu itu belum pernah ditangani ended-nya
     * ([endedHandledFor]) — STATE_ENDED yang terkirim dua kali, atau
     * event basi untuk lagu yang sudah diganti manual, diabaikan.
     * Versi tanpa argumen = untuk lagu saat ini (pemanggil lama / tes).
     */
    fun onSongFinished() = onSongFinished(currentSongId)

    fun onSongFinished(endedSongId: String) {
        if (!_uiState.value.isPlaying) return
        if (endedSongId != currentSongId) return // event basi: lagu sudah ganti
        if (endedHandledFor == endedSongId) return // sudah ditangani sekali
        endedHandledFor = endedSongId
        advance(autoAdvance = true, forSongId = endedSongId)
    }

    /**
     * Pengamat posisi (Fix Pass 3 item 3, diperluas D4): cuplik posisi
     * playback nyata ExoPlayer (`player.positionMs`) tiap
     * [POSITION_SAMPLE_INTERVAL_MS] selama lagu diputar, dan tulis ke
     * state (`positionMs`/`durationMs`) supaya progress bar BERJALAN.
     * Durasi diambil dari player bila diketahui, kalau tidak dari
     * metadata antrean ([trackMeta]) — jadi bar tetap punya batas atas
     * meski ExoPlayer belum melaporkan durasi. Selama user menggeser
     * slider ([isSeeking]) posisi state TIDAK ditimpa.
     *
     * Deteksi lagu selesai (fallback) TIDAK berubah: hanya bila
     * [playbackEnded] null DAN auto-advance aktif DAN durasi metadata
     * diketahui, posisi yang mencapai durasi memanggil
     * [onSongFinished]. Bila [playbackEnded] dipasok (sinyal STATE_ENDED
     * listener), pengamat HANYA memutakhirkan progress — tidak
     * memajukan lagu (tes `pengamatPosisiMatiBilaFlowEndedDipasok`).
     *
     * Loop while(true)+delay ini sengaja TIDAK diubah strukturnya:
     * tes membatalkan viewModelScope di `finally` runVmTest (perbaikan
     * hang cd18f73) — jangan ganti pola ini dengan timer lain.
     */
    private fun startPositionWatch() {
        stopPositionWatch()
        val durationMs = trackMeta[currentSongId]?.durationSeconds?.times(1000)
        val endDetection = playbackEnded == null && autoAdvanceEnabled &&
            durationMs != null && durationMs > 0
        val watchingId = currentSongId
        positionWatchJob = viewModelScope.launch {
            while (true) {
                delay(POSITION_SAMPLE_INTERVAL_MS)
                if (currentSongId != watchingId) return@launch
                if (!_uiState.value.isPlaying) return@launch
                // B3: baca posisi TIDAK BOLEH membunuh coroutine pengamat
                // (lemparan tak tertangkap di viewModelScope = crash).
                // Repository sudah mendegradasi posisi gagal ke 0, jadi
                // cabang ini hanya pertahanan kedua; bila tetap melempar,
                // pengamat berhenti + error tampil, audio tidak terganggu.
                val pos = try {
                    player.positionMs
                } catch (e: Exception) {
                    stopPositionWatch()
                    _uiState.update {
                        it.copy(
                            error = "Gagal memantau posisi lagu. " +
                                "Lagu berikutnya mungkin tidak diputar otomatis.",
                        )
                    }
                    return@launch
                }
                val dur = player.durationMs.takeIf { it > 0 } ?: durationMs ?: 0L
                if (!isSeeking) {
                    _uiState.update { it.copy(positionMs = pos, durationMs = dur) }
                }
                if (endDetection && pos >= durationMs!!) {
                    onSongFinished(watchingId)
                    return@launch // sudah ditangani; lagu berikut memulai pengamat baru
                }
            }
        }
    }

    private fun stopPositionWatch() {
        positionWatchJob?.cancel()
        positionWatchJob = null
    }

    companion object {
        /** Interval cuplik posisi playback pengamat fallback (ms). */
        private const val POSITION_SAMPLE_INTERVAL_MS = 500L
    }

    /**
     * Nyalakan/matikan shuffle antrean (N3).
     * B3: kegagalan repository → error Indonesia, bukan lemparan ke
     * pemanggil UI (tombol di PlayerScreen).
     */
    fun toggleShuffle() {
        try {
            player.setShuffleMode(!player.shuffleEnabled.value)
        } catch (e: Exception) {
            _uiState.update { it.copy(error = "Gagal mengubah mode acak. Coba lagi.") }
        }
    }

    /**
     * Putar mode pengulangan: OFF → ALL → ONE → OFF (N3).
     * B3: sama seperti [toggleShuffle] — kegagalan repository → error.
     */
    fun toggleRepeatMode() {
        try {
            val nextMode = when (player.repeatMode.value) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            player.setRepeatMode(nextMode)
        } catch (e: Exception) {
            _uiState.update { it.copy(error = "Gagal mengubah mode pengulangan. Coba lagi.") }
        }
    }

    /**
     * Sleep timer dalam menit; 0 membatalkan timer yang berjalan.
     * Saat timer habis, playback dijeda dan penanda timer dihapus.
     * B3: kegagalan memasang timer (mis. scheduler ditolak) → error
     * Indonesia, dan penanda menit TIDAK diubah — sebelum B3 lemparan
     * dari repository lolos ke pemanggil UI (crash) padahal timer belum
     * terpasang. Penanda hanya diubah bila pemasangan sukses.
     */
    fun setSleepTimer(minutes: Int) {
        try {
            player.setSleepTimer(minutes) {
                _uiState.update { it.copy(isPlaying = false, sleepTimerMinutes = null) }
            }
        } catch (e: Exception) {
            _uiState.update { it.copy(error = "Gagal memasang sleep timer. Coba lagi.") }
            return
        }
        _uiState.update { it.copy(sleepTimerMinutes = minutes.takeIf { it > 0 }) }
    }
}

/** Factory manual (tanpa Hilt) untuk [PlayerViewModel]. */
class PlayerViewModelFactory(
    private val songId: String,
    private val repository: MusicRepository,
    private val player: PlayerRepository,
    private val coverUrl: String? = null,
    private val autoplay: Boolean = false,
    private val initialQueue: List<QueueTrack> = emptyList(),
    private val initialQueueIndex: Int = 0,
    /** Fix Pass 3 item 3: sinyal STATE_ENDED dari ExoPlayer, di-wiring MainActivity → NavGraph (lihat [PlayerViewModel]). */
    private val playbackEnded: Flow<String>? = null,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(PlayerViewModel::class.java)) {
            return PlayerViewModel(
                songId,
                repository,
                player,
                coverUrl,
                autoplay = autoplay,
                initialQueue = initialQueue,
                initialQueueIndex = initialQueueIndex,
                playbackEnded = playbackEnded,
            ) as T
        }
        throw IllegalArgumentException("ViewModel tidak dikenal: ${modelClass.name}")
    }
}
