package com.musictoday.player

import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Abstraksi ExoPlayer agar PlayerRepository bisa diuji tanpa Android. */
interface Player {
    fun setMediaUrl(url: String)

    /**
     * C12 (2026-12-22): pasang URL + metadata lagu sekaligus, supaya
     * MediaItem yang dibuat implementasi membawa `mediaId` + `MediaMetadata`
     * (judul/artis/cover) untuk notifikasi media / lock screen / Android
     * Auto. Default mendelegasikan ke [setMediaUrl] satu argumen —
     * implementasi lama / fake di tes tidak rusak (mereka tetap menerima
     * URL; hanya metadata yang tidak diteruskan). Implementasi produksi
     * ([PlaybackService.ExoPlayerPlayer]) meng-override versi ini.
     * `metadata` null = tidak ada metadata yang diketahui (perilaku lama).
     */
    fun setMediaUrl(url: String, metadata: TrackMeta?) {
        setMediaUrl(url)
    }

    fun play()
    fun pause()
    fun stop()

    /**
     * Posisi playback saat ini (ms) — L2: sumber posisi nyata untuk
     * highlight lirik. Default 0 supaya fake [Player] lama di tes tetap
     * kompilasi; implementasi ExoPlayer mengembalikan `currentPosition`.
     */
    fun positionMs(): Long = 0L

    /**
     * Durasi lagu saat ini (ms) — D4: batas atas progress bar + seek.
     * Default 0 supaya fake [Player] lama di tes tetap kompilasi;
     * implementasi ExoPlayer mengembalikan `duration` (0 bila belum
     * diketahui / TIME_UNSET). 0 = "durasi tidak diketahui".
     */
    fun durationMs(): Long = 0L

    /**
     * Lompat ke posisi (ms) — D4: seek. Default no-op supaya fake lama
     * tetap kompilasi; implementasi ExoPlayer memanggil
     * `exoPlayer.seekTo(positionMs)`. Pemanggil menjepit ke [0, durasi].
     */
    fun seekTo(positionMs: Long) {}
}

/**
 * Metadata minimal satu lagu untuk MediaItem (C12, 2026-12-22).
 * Pure Kotlin (tanpa Android) supaya bisa dibangun + diuji di JVM.
 * `artworkUri` opsional — `SongStream` tidak membawa thumbnail, jadi
 * jalur stream mengisinya null; cover dari cache ViewModel belum
 * dirutekan ke sini (item terbuka, lihat laporan C12).
 */
data class TrackMeta(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val artworkUri: String? = null,
)

/** Penjadwal sekali-jalan untuk sleep timer; abstraksi agar bisa diuji tanpa waktu nyata. */
interface SleepTimerScheduler {
    fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle

    /** M12: matikan sumber daya penjadwal (default no-op untuk fake). */
    fun shutdown() {}
}

fun interface SleepTimerHandle {
    fun cancel()
}

/** Implementasi nyata di atas ScheduledExecutorService (thread daemon). */
class RealSleepTimerScheduler(
    private val executor: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "sleep-timer").apply { isDaemon = true }
        }
) : SleepTimerScheduler {
    private val lock = Any()

    /** Executor yang sedang aktif; diganti bila dibuat ulang setelah [shutdown]. */
    private var current: ScheduledExecutorService = executor

    /** True bila executor saat ini sudah dimatikan dan belum dibuat ulang. */
    private var shutDown = false

    override fun schedule(delayMillis: Long, action: () -> Unit): SleepTimerHandle {
        // C1-B4: penjadwalan HARUS di dalam lock — di luar lock,
        // shutdown() dari thread lain bisa mematikan executor di antara
        // pengambilan referensi dan pemanggilan schedule() → balapan
        // yang berakhir RejectedExecutionException. schedule() sendiri
        // non-blocking (hanya mendaftarkan tugas), jadi tidak ada deadlock.
        val future: ScheduledFuture<*> = synchronized(lock) {
            if (shutDown) {
                // Fix Pass 3 item 4: mesin playback process-scoped dan
                // dipakai bersama UI — onDestroy service mematikan
                // executor ini, tapi sleep timer harus tetap bisa dipakai
                // setelahnya (service dibuat lagi di atas mesin yang
                // sama). Karena itu executor dibuat ulang secara malas
                // di sini, bukan melempar RejectedExecutionException.
                current = Executors.newSingleThreadScheduledExecutor { r ->
                    Thread(r, "sleep-timer").apply { isDaemon = true }
                }
                shutDown = false
            }
            current.schedule({ action() }, delayMillis, TimeUnit.MILLISECONDS)
        }
        return SleepTimerHandle { future.cancel(false) }
    }

    /**
     * M12: matikan executor — tanpa ini thread "sleep-timer" hidup
     * selamanya. Idempotent; executor dibuat ulang secara malas oleh
     * [schedule] bila sleep timer dipakai lagi setelahnya.
     */
    override fun shutdown() {
        synchronized(lock) {
            if (!shutDown) {
                current.shutdownNow()
                shutDown = true
            }
        }
    }
}

/** Mode pengulangan antrean (N3). */
enum class RepeatMode {
    /** Berhenti di ujung antrean. */
    OFF,
    /** Kembali ke awal antrean setelah lagu terakhir. */
    ALL,
    /** Ulangi lagu yang sedang diputar. */
    ONE,
}

/**
 * Repository playback (Task 3). Dipakai Task 5 dan PlaybackService.
 *
 * - play(songId): ambil audio; bila expiresInSeconds < 60, ambil ulang
 *   sekali (refresh). Bila hasil refresh JUGA hampir kedaluwarsa, batal
 *   dengan error yang jelas — jangan mainkan URL basi (perbaikan M2).
 *   URL kosong/blank ditolak sebelum menyentuh player.
 * - next(songId): stop dulu bila sedang memutar, lalu play(songId).
 * - setSleepTimer(menit): hitung mundur; saat habis pause() + onElapsed();
 *   setSleepTimer(0) membatalkan timer yang berjalan.
 *
 * Jalur error bersama (I2): setiap kegagalan `play()` — termasuk
 * kegagalan `AudioSource.getAudio()` — mengisi [playbackError] dengan
 * pesan Bahasa Indonesia yang bisa ditampilkan ke user (tanpa stack
 * trace), SELAIN melempar exception seperti sebelumnya (kontrak throw
 * dipertahankan agar pemanggil lama tidak rusak). Play yang sukses
 * menghapus error sebelumnya. `PlaybackService` melaporkan kegagalan
 * lewat jalur ini juga, dan `PlayerViewModel` mengamatinya.
 *
 * Antrean in-memory (N3): [setQueue]/[next]/[previous] tanpa argumen,
 * [setShuffleMode], [setRepeatMode]. Antrean ini HANYA untuk pemutaran
 * dan TIDAK dicampur dengan antrean Room `queue` (persistensi unduhan).
 *
 * Thread-safety (perbaikan M3): `playing` dan `sleepTimerHandle` hanya
 * dibaca/ditulis di dalam `synchronized(lock)`; pemanggilan jaringan
 * (`getAudio`) sengaja DI LUAR lock agar thread lain tidak terblokir
 * selama request jaringan berlangsung. State antrean juga dilindungi
 * `lock`; posisi antrean baru di-commit SETELAH `play()` sukses, dan
 * `setQueue()` yang terjadi selama `play()` berjalan membatalkan commit
 * itu (generation check) supaya posisi tidak menunjuk antrean lama.
 *
 * Fix Pass 2 (WIRING §4.1 + L2): SATU instance repository ini dipakai
 * bersama UI dan [PlaybackService] (mesin playback tunggal — lihat
 * [PlaybackService.getEngine]); [positionMs] mengekspos posisi ExoPlayer
 * untuk highlight lirik, dan [onPlaybackStarted] memberi tahu pemilik
 * mesin tiap kali pemutaran berhasil dimulai.
 *
 * Fix Pass 3 (N9): pemutaran dengan stream yang SUDAH diambil pemanggil
 * (mis. `PlayerViewModel.load()` sudah memanggil `audio()` untuk
 * metadata) memakai [playWithStream] / [nextWithStream] — `getAudio`
 * TIDAK dipanggil lagi bila stream yang dipasok masih segar, jadi satu
 * lagu hanya memanggil `audio()` sekali. Tanpa stream yang dipasok,
 * [play] / [next] tetap mengambil stream sendiri seperti sebelumnya.
 *
 * Fix Pass 4 item 1 (residu N9): jalur antrean tanpa argumen ([next] /
 * [previous]) tidak punya stream yang dipasok karena id lagu berikut
 * baru diketahui saat diputar — `PlayerViewModel` memutar dulu lewat
 * `play()` (1x `audio()`), lalu `load(id)` memanggil `audio()` lagi
 * untuk metadata bila `trackMeta` miss (total 2x). [peekNextId] /
 * [peekPreviousId] menutup residu itu: id berikut bisa diketahui
 * SEBELUM memutar, supaya pemanggil bisa prefetch (metadata + stream)
 * dulu lalu memakai [nextWithStream] — total 1x `audio()`. Peek itu
 * murni: tanpa memutar, tanpa stop, tanpa `getAudio`, tanpa mengubah
 * antrean — dan mengembalikan null di ujung antrean (repeat OFF),
 * sama seperti [next] yang tidak punya lagu berikut.
 */
class PlayerRepository(
    private val audioSource: AudioSource,
    private val player: Player,
    private val sleepTimerScheduler: SleepTimerScheduler = RealSleepTimerScheduler(),
    /** Jeda sebelum satu retry jaringan (#16); 0 di tes agar cepat. */
    private val retryDelayMillis: Long = 500,
    /** Sumber acak untuk shuffle; bisa di-seed di tes agar deterministik. */
    private val shuffleRandom: Random = Random.Default,
    /**
     * WIRING §4.1: dipanggil tiap kali [play] BERHASIL memulai pemutaran
     * (di luar lock, setelah `playing = true`). Pemilik mesin playback
     * ([PlaybackService]) memasang callback ini untuk memastikan
     * foreground service berjalan saat ada audio — tanpa callback ini,
     * pemutaran yang dimulai dari UI setelah service di-stop (tombol Stop
     * notifikasi / sleep timer habis) akan jalan tanpa service dan tanpa
     * notifikasi. Default null: pemakaian lama/tes tidak berubah. Callback
     * TIDAK boleh melempar — pemanggil yang butuh startService defensif
     * (mis. batas background Android 12+) menangkap sendiri di dalamnya.
     * B3: pemanggilan tetap dibungkus [notifyPlaybackStarted] — bila
     * callback melempar juga, pemutaran tidak boleh berubah jadi error.
     */
    private val onPlaybackStarted: (() -> Unit)? = null,
    /**
     * D2 (2026-12-22): sumber audio lokal (file unduhan). Bila diisi,
     * [resolveStream] memeriksa unduhan dulu: file ada → putar lokal
     * tanpa jaringan; baris COMPLETED tapi file hilang → lempar
     * [LocalFileMissingException] (error ramah, BUKAN fallback
     * streaming diam-diam); tidak ada unduhan → streaming seperti
     * sebelumnya. Default null: pemakaian lama/tes tanpa unduhan
     * tidak berubah sedikit pun.
     */
    private val localAudioSource: LocalAudioSource? = null,
) {
    private val lock = Any()

    private var playing = false

    private var sleepTimerHandle: SleepTimerHandle? = null

    /** I2: error pemutaran terakhir, atau null bila tidak ada / sudah sukses. */
    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    /**
     * B3: beri tahu pemilik mesin bahwa pemutaran jalan, tanpa
     * membiarkan lemparan callback merusak pemutaran. Sebelum B3,
     * lemparan dari callback di [playInternal] ditangkap [playGuarded]
     * dan mengubah play yang SUKSES jadi error + lemparan — pemutaran
     * jalan tapi UI menampilkan "Gagal memutar". Kegagalan callback
     * diabaikan diam-diam di sini; yang penting pemutaran tetap jalan.
     */
    private fun notifyPlaybackStarted() {
        try {
            onPlaybackStarted?.invoke()
        } catch (_: Exception) {
            // Callback pemilik mesin gagal — pemutaran tetap jalan.
        }
    }

    /** N3: shuffle aktif atau tidak. */
    private val _shuffleEnabled = MutableStateFlow(false)
    val shuffleEnabled: StateFlow<Boolean> = _shuffleEnabled.asStateFlow()

    /** N3: mode pengulangan antrean. */
    private val _repeatMode = MutableStateFlow(RepeatMode.OFF)
    val repeatMode: StateFlow<RepeatMode> = _repeatMode.asStateFlow()

    // ---- State antrean in-memory (N3) — dilindungi `lock` ----
    /** ID lagu dalam antrean, sesuai urutan yang diberikan ke [setQueue]. */
    private var queueIds: List<String> = emptyList()
    /**
     * Urutan putar sebagai indeks ke [queueIds]: natural bila shuffle mati,
     * lagu saat ini di depan diikuti sisa lagu yang diacak bila shuffle hidup.
     */
    private var playOrder: List<Int> = emptyList()
    /** Posisi di dalam [playOrder]; -1 = antrean kosong / lagu di luar antrean. */
    private var orderPos: Int = -1
    /** Dinaikkan setiap [setQueue]; commit posisi batal bila berubah selama play(). */
    private var queueGeneration: Int = 0
    /** ID lagu yang terakhir berhasil diputar / dipilih lewat [setQueue]. */
    private var currentId: String? = null
    /**
     * C12 (2026-12-22): metadata lagu saat ini (judul/artis dari
     * [StreamInfo]), diset bersama [currentId] di [playInternal] dan
     * [resolveStreamForSession]. Dibaca [PlaybackService] untuk mengisi
     * `MediaMetadata` item yang di-resolve lewat MediaSession (jalur
     * notifikasi / Android Auto). Null bila belum ada lagu yang diputar.
     * Dilindungi `lock` seperti [currentId].
     */
    private var currentMeta: TrackMeta? = null

    /** Apakah sedang memutar. */
    val isPlaying: Boolean
        get() = synchronized(lock) { playing }

    /**
     * Posisi playback saat ini (ms) dari player (L2 — sumber posisi nyata
     * untuk highlight lirik di [com.musictoday.ui.player.LyricsScreen]).
     * 0 bila player belum memutar / tidak melaporkan posisi.
     *
     * B3: player TIDAK BOLEH melempar ke pemanggil — posisi dibaca dari
     * loop polling tanpa try/catch ([LyricsScreen] dan pengamat posisi
     * [PlayerViewModel.startPositionWatch]), jadi satu lemparan dari
     * ExoPlayer akan membunuh coroutine polling itu. Kegagalan baca
     * posisi didegradasi ke 0 (= posisi tidak diketahui, sama seperti
     * buffering — pengamat posisi tidak memajukan lagu).
     */
    val positionMs: Long
        get() = try {
            player.positionMs()
        } catch (_: Exception) {
            0L
        }

    /**
     * Durasi lagu saat ini (ms) dari player (D4 — batas atas progress
     * bar + seek). 0 bila player belum memutar / tidak melaporkan durasi.
     */
    val durationMs: Long
        get() = player.durationMs()

    /**
     * Antrean dalam urutan putar (D4 — tampilan antrean): sama dengan
     * [queue] bila shuffle mati; bila shuffle hidup, lagu saat ini di
     * depan diikuti sisa lagu yang diacak (urutan [playOrder]).
     */
    val queueInPlayOrder: List<String>
        get() = synchronized(lock) { playOrder.map { queueIds[it] } }

    /**
     * Lompat ke posisi (ms) lagu saat ini (D4 — seek). Posisi dijepit
     * ke [0, durasi] bila durasi diketahui; tanpa durasi, hanya batas
     * bawah 0 yang dijaga. Tidak menyentuh antrean / status putar —
     * lagu yang dijeda tetap dijeda, yang diputar tetap diputar dari
     * posisi baru. Mendelegasikan ke [Player.seekTo] (ExoPlayer).
     */
    fun seekTo(positionMs: Long) {
        val duration = durationMs
        val clamped = if (duration > 0) positionMs.coerceIn(0L, duration)
            else positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
    }

    /** ID lagu saat ini, atau null bila belum ada lagu yang diputar/dipilih. */
    val currentSongId: String?
        get() = synchronized(lock) { currentId }

    /** C12: metadata lagu saat ini, atau null bila belum ada lagu yang diputar. */
    val currentTrackMeta: TrackMeta?
        get() = synchronized(lock) { currentMeta }

    /** Salinan antrean saat ini (urutan asli [setQueue], bukan urutan acak). */
    val queue: List<String>
        get() = synchronized(lock) { queueIds.toList() }

    /**
     * Pesan error Bahasa Indonesia untuk user dari sebuah exception.
     * Tanpa stack trace, tanpa detail teknis — hanya yang perlu user tahu.
     */
    fun errorMessageFor(error: Throwable): String = when (error) {
        // D2: subclass IllegalStateException — HARUS di atas cabang
        // IllegalStateException di bawah, kalau tidak pesan spesifik
        // ini tidak pernah tercapai.
        is LocalFileMissingException ->
            "File lagu tidak ditemukan di perangkat. Unduh ulang lagu ini."
        is IOException -> "Gagal memutar lagu. Periksa koneksi internet lalu coba lagi."
        is IllegalStateException -> "Lagu tidak bisa diputar saat ini. Coba lagi nanti."
        is IllegalArgumentException -> "Lagu tidak bisa diputar saat ini. Coba lagi nanti."
        else -> "Gagal memutar lagu. Coba lagi."
    }

    /**
     * I2: laporkan kegagalan pemutaran dari luar (mis. PlaybackService)
     * ke jalur error bersama. `play()` sendiri sudah mengisi
     * [playbackError] sebelum melempar; metode ini untuk jalur yang
     * gagal di luar `play()`.
     */
    fun reportPlaybackError(message: String) {
        _playbackError.value = message
    }

    /** Hapus error yang sedang ditampilkan (mis. setelah user menutupnya). */
    fun clearPlaybackError() {
        _playbackError.value = null
    }

    /**
     * Putar lagu. Gagal → isi [playbackError] dengan pesan Indonesia,
     * lalu lempar exception seperti sebelumnya. Sukses → hapus error lama.
     */
    fun play(songId: String) {
        playGuarded { playInternal(songId) }
    }

    /**
     * N9 (Fix Pass 3): putar lagu dengan stream yang SUDAH diambil
     * pemanggil — mis. `SongStream` dari `MusicRepository.audio(id)` yang
     * sudah dipanggil `PlayerViewModel.load()` untuk metadata, diubah
     * jadi [StreamInfo] lewat `SongStream.toStreamInfo()` (lihat
     * `RustAudioSource.kt`). `getAudio` TIDAK dipanggil bila stream yang
     * dipasok masih segar (`expiresInSeconds >= 60`), jadi satu lagu
     * hanya memanggil `audio()` sekali (panggilan metadata pemanggil).
     * Bila stream yang dipasok hampir kedaluwarsa, perilakunya sama
     * dengan [play]: refresh sekali lewat `getAudio`, dan bila hasil
     * refresh JUGA hampir kedaluwarsa, batal dengan error (M2). URL
     * kosong/blank ditolak sebelum menyentuh player. Kontrak error sama
     * dengan [play]: isi [playbackError] lalu lempar; sukses menghapus
     * error lama. Pemanggil WAJIB memasok stream yang diambil untuk
     * `songId` ini — repository tidak bisa memverifikasi kecocokannya
     * ([StreamInfo] tidak membawa id).
     */
    fun playWithStream(songId: String, stream: StreamInfo) {
        playGuarded { playInternal(songId, prefetched = stream) }
    }

    /** Jalur error bersama untuk [play] / [playWithStream]. */
    private inline fun playGuarded(block: () -> Unit) {
        try {
            block()
            _playbackError.value = null
        } catch (e: Exception) {
            _playbackError.value = errorMessageFor(e)
            throw e
        }
    }

    /**
     * Media3 (FR3-01 — seam untuk `PlaybackService`): resolve stream
     * untuk pemutaran yang dijalankan MediaSession sendiri. Sama seperti
     * [play] soal pengambilan stream (fetch + refresh M2 + tolak URL
     * kosong), TAPI tidak menyentuh player: pemanggil
     * (`PlaybackService.SessionCallback.onAddMediaItems`) mengembalikan
     * item ter-resolve ke sesi, dan SESI-lah yang memasang item itu ke
     * player dan memutarnya. Bila metode ini juga memanggil
     * `player.play()`, sesi akan memasang item yang sama sekali lagi —
     * double-play / lagu restart.
     *
     * State repository tetap disinkronkan (playing, currentId, posisi
     * antrean, [onPlaybackStarted]) supaya antrean/sleep timer/UI tidak
     * divergen dari pemutaran yang jalan — tanpa Player.Listener
     * (FR3-07, di luar pass ini) ini sinkronisasi terbaik yang ada:
     * bila sesi akhirnya tidak memutar item yang sudah di-resolve
     * (mis. controller hanya menambah antrean tanpa play), `playing`
     * bisa tertinggal true sampai pause/play berikutnya.
     *
     * Kontrak error sama dengan [playInternal]: lempar apa adanya;
     * pemanggil yang mengisi [playbackError]
     * (`PlaybackService.SessionCallback`).
     */
    fun resolveStreamForSession(songId: String): StreamInfo {
        val info = resolveStream(songId)
        synchronized(lock) {
            playing = true
            currentId = songId
            // C12: simpan metadata untuk MediaItem sesi (judul/artis).
            currentMeta = TrackMeta(id = songId, title = info.title, artist = info.artist)
            // Jaga antrean tetap sinkron: bila lagu ini ada di antrean,
            // posisi antrean mengikuti lagu yang sedang diputar.
            val idx = queueIds.indexOf(songId)
            if (idx >= 0) orderPos = playOrder.indexOf(idx)
        }
        // WIRING §4.1: beri tahu pemilik mesin bahwa pemutaran jalan
        // (dipanggil di luar lock; hanya di jalur sukses).
        notifyPlaybackStarted()
        return info
    }

    /**
     * BUG-SWEEP-A #B2: tandai `playing = true` dari jalur sesi yang
     * tidak melewati [play] / [resolveStreamForSession] — resume tanpa
     * mediaId (tombol play notifikasi / media key / controller) yang
     * masuk lewat `PlaybackService.SessionPlayer.play()` /
     * `setPlayWhenReady(true)`. Tanpa ini `playing` tertinggal `false`
     * sementara audio jalan, dan `PlayerViewModel.playNowAsync()`
     * memutar ulang lagu dari awal saat PlayerScreen dibuka (ia
     * mengira belum ada yang memutar). Idempotent; TIDAK menyentuh
     * player (sesi yang menggerakkannya) dan tidak mengubah `currentId`
     * (lagu tidak berganti saat resume). [onPlaybackStarted] dipanggil
     * di luar lock, seperti [playInternal] / [resolveStreamForSession].
     *
     * Ini BUKAN pengganti `Player.Listener` (FR3-07): sinkronisasi
     * penuh (error pemutaran, STATE_ENDED, sesi yang tidak memutar
     * item ter-resolve) tetap butuh listener.
     */
    fun markPlayingFromSession() {
        synchronized(lock) {
            playing = true
        }
        notifyPlaybackStarted()
    }

    /**
     * D2: true bila file lagu ini ada di perangkat (unduhan COMPLETED
     * + file ada) — siap diputar offline. False bila tidak ada
     * [localAudioSource] atau lagunya belum diunduh / file-nya hilang.
     * Dipakai [com.musictoday.ui.player.PlayerViewModel.load] supaya
     * metadata lagu lokal tidak wajib memanggil `audio()` (jaringan).
     */
    fun isLocallyAvailable(songId: String): Boolean =
        localAudioSource?.isLocallyAvailable(songId) == true

    /**
     * D2: true bila unduhan lagu ini tercatat COMPLETED tapi file-nya
     * sudah tidak ada di perangkat. Dipakai
     * [com.musictoday.ui.player.PlayerViewModel.load] supaya pesan
     * error-nya spesifik ("unduh ulang"), bukan "periksa koneksi".
     */
    fun isLocalFileMissing(songId: String): Boolean =
        localAudioSource?.isFileMissing(songId) == true

    /**
     * Ambil + validasi stream, dipakai bersama [playInternal] dan
     * [resolveStreamForSession]: fetch (dengan retry #16) atau stream
     * yang dipasok pemanggil, refresh sekali bila hampir kedaluwarsa,
     * dan tolak URL kosong/blank sebelum menyentuh player.
     *
     * D2: bila [localAudioSource] diisi, unduhan diperiksa DULU
     * (satu lookup) — sebelum stream yang dipasok pemanggil maupun
     * fetch jaringan: file ada → kembalikan [StreamInfo] lokal
     * (URI `file:`, tidak kedaluwarsa, tidak di-refresh); file hilang
     * → lempar [LocalFileMissingException] tanpa menyentuh jaringan
     * (tidak ada fallback streaming diam-diam); tidak diunduh →
     * streaming seperti sebelumnya.
     */
    private fun resolveStream(songId: String, prefetched: StreamInfo? = null): StreamInfo {
        localAudioSource?.let { local ->
            when (val resolved = local.resolveLocal(songId)) {
                is LocalResolution.Available -> return resolved.info
                LocalResolution.Missing -> throw LocalFileMissingException(songId)
                LocalResolution.NotDownloaded -> { /* streaming seperti biasa */ }
            }
        }
        // N9: stream yang dipasok dipakai apa adanya — tanpa getAudio.
        // Stream segar dari pemanggil tidak perlu di-fetch ulang; yang
        // hampir kedaluwarsa di-refresh sekali (tanpa retry #16: ini
        // sudah percobaan kedua), sama seperti jalur play() biasa.
        var info = prefetched ?: fetchAudio(songId)
        if (info.expiresInSeconds < 60) {
            info = audioSource.getAudio(songId)
            // M2: hasil refresh kedua juga hampir kedaluwarsa → jangan putar.
            if (info.expiresInSeconds < 60) {
                throw IllegalStateException(
                    "URL stream masih hampir kedaluwarsa setelah refresh — " +
                        "batal memutar $songId"
                )
            }
        }
        // URL kosong/blank tidak boleh sampai ke ExoPlayer (gagal opak).
        require(info.url.isNotBlank()) { "URL stream kosong untuk $songId" }
        return info
    }

    private fun playInternal(songId: String, prefetched: StreamInfo? = null) {
        val info = resolveStream(songId, prefetched)
        synchronized(lock) {
            // C12: metadata ikut ke player supaya MediaItem membawa
            // mediaId + MediaMetadata (judul/artis) — sebelumnya hanya
            // URL mentah, notifikasi/lock screen kosong.
            val meta = TrackMeta(id = songId, title = info.title, artist = info.artist)
            player.setMediaUrl(info.url, meta)
            player.play()
            playing = true
            currentId = songId
            currentMeta = meta
            // Jaga antrean tetap sinkron: bila lagu ini ada di antrean,
            // posisi antrean mengikuti lagu yang sedang diputar.
            val idx = queueIds.indexOf(songId)
            if (idx >= 0) orderPos = playOrder.indexOf(idx)
        }
        // WIRING §4.1: beri tahu pemilik mesin bahwa pemutaran jalan
        // (dipanggil di luar lock; hanya di jalur sukses — play() yang
        // gagal tidak memanggil ini karena exception keluar sebelumnya).
        notifyPlaybackStarted()
    }

    /**
     * #16: satu retry khusus error jaringan sementara (IOException).
     * Error API (4xx/5xx/rate-limit) TIDAK di-retry di sini — Rust core
     * sudah me-retry 429/5xx sendiri (I5), dan error API bukan sementara.
     * Panggilan refresh (URL hampir kedaluwarsa) tidak ikut di-retry:
     * itu sudah percobaan kedua.
     */
    private fun fetchAudio(songId: String): StreamInfo {
        try {
            return audioSource.getAudio(songId)
        } catch (e: IOException) {
            if (retryDelayMillis > 0) Thread.sleep(retryDelayMillis)
            return audioSource.getAudio(songId)
        }
    }

    /**
     * B3: kegagalan `player.pause()` dicatat di jalur error bersama
     * (pesan Indonesia khusus jeda) lalu dilempar seperti sebelumnya —
     * pemanggil yang sudah menangkap (mis. `PlayerViewModel`) menampilkan
     * error itu; pemanggil background (sleep timer, listener ExoPlayer,
     * `SessionPlayer`) menangkap sendiri di tempatnya supaya satu
     * kegagalan jeda tidak mematikan teardown berikutnya. `playing`
     * sengaja TIDAK diubah bila pause gagal: audio kemungkinan masih
     * jalan, jadi menandainya berhenti akan berbohong ke UI.
     */
    fun pause() {
        try {
            synchronized(lock) {
                player.pause()
                playing = false
            }
        } catch (e: Exception) {
            _playbackError.value = "Gagal menjeda lagu. Coba lagi."
            throw e
        }
    }

    /**
     * Stop penuh (perbaikan #15): hentikan player + batalkan sleep timer.
     * B3: sama seperti [pause] — kegagalan `player.stop()` dicatat di
     * jalur error bersama ("Gagal menghentikan lagu…") lalu dilempar;
     * `playing` dan timer tidak diubah bila stop gagal.
     */
    fun stop() {
        try {
            synchronized(lock) {
                player.stop()
                playing = false
                sleepTimerHandle?.cancel()
                sleepTimerHandle = null
            }
        } catch (e: Exception) {
            _playbackError.value = "Gagal menghentikan lagu. Coba lagi."
            throw e
        }
    }

    /**
     * Fix Pass 3 item 4: matikan HANYA executor sleep timer (dan
     * batalkan timer yang sedang berjalan). TIDAK menyentuh player,
     * antrean, atau status pemutaran — mesin playback process-scoped
     * dan dipakai bersama UI, jadi [PlaybackService.onDestroy]
     * memanggil ini. Sleep timer yang dipasang setelahnya tetap jalan:
     * [RealSleepTimerScheduler] membuat ulang executor-nya secara malas.
     */
    fun shutdownTimers() {
        synchronized(lock) {
            sleepTimerHandle?.cancel()
            sleepTimerHandle = null
        }
        sleepTimerScheduler.shutdown()
    }

    /** M12: tutup executor sleep timer (dipanggil saat service dihancurkan). */
    fun close() {
        shutdownTimers()
    }

    fun next(songId: String) {
        nextInternal(songId)
    }

    /**
     * N9 (Fix Pass 3): pasangan [next] untuk stream yang sudah diambil
     * pemanggil — stop dulu bila sedang memutar, lalu [playWithStream].
     * Dipakai jalur `PlayerViewModel.next(id)` / `previous(id)` yang
     * sudah memanggil `audio()` untuk metadata lagu tujuan.
     */
    fun nextWithStream(songId: String, stream: StreamInfo) {
        nextInternal(songId, prefetched = stream)
    }

    private fun nextInternal(songId: String, prefetched: StreamInfo? = null) {
        // B3: stop inline ini sengaja TIDAK memakai stop() — stop()
        // membatalkan sleep timer, sedangkan ganti lagu tidak boleh
        // membatalkannya. Kegagalan stop dicatat di jalur error bersama
        // (sebelum B3 lemparan mentah ini tidak mengisi playbackError,
        // jadi ViewModel hanya menampilkan pesan fallback) lalu dilempar.
        synchronized(lock) {
            if (playing) {
                try {
                    player.stop()
                } catch (e: Exception) {
                    _playbackError.value = errorMessageFor(e)
                    throw e
                }
                playing = false
            }
        }
        if (prefetched != null) playWithStream(songId, prefetched) else play(songId)
    }

    // ---- Antrean / shuffle / repeat (N3) ----

    /**
     * Isi antrean pemutaran (in-memory saja; TIDAK menyentuh antrean Room).
     * Tidak memulai pemutaran — pemanggil memutar lagu awal sendiri
     * (mis. `play()` / `PlayerViewModel.setQueue()`).
     * `startIndex` di luar batas dijepit ke lagu pertama/terakhir.
     */
    fun setQueue(ids: List<String>, startIndex: Int = 0) {
        synchronized(lock) {
            queueIds = ids.toList()
            queueGeneration++
            if (queueIds.isEmpty()) {
                currentId = null
                playOrder = emptyList()
                orderPos = -1
            } else {
                currentId = queueIds[startIndex.coerceIn(0, queueIds.lastIndex)]
                rebuildOrderLocked()
            }
        }
    }

    /**
     * Nyalakan/matikan shuffle. Lagu yang sedang diputar TIDAK berubah —
     * urutan dihitung ulang di sekelilingnya (bila shuffle hidup, lagu
     * saat ini di depan diikuti sisa lagu yang diacak; bila mati, kembali
     * ke urutan asli antrean).
     */
    fun setShuffleMode(enabled: Boolean) {
        synchronized(lock) {
            if (_shuffleEnabled.value == enabled) return
            _shuffleEnabled.value = enabled
            if (queueIds.isNotEmpty()) rebuildOrderLocked()
        }
    }

    /** Atur mode pengulangan antrean. */
    fun setRepeatMode(mode: RepeatMode) {
        _repeatMode.value = mode
    }

    /**
     * Maju ke lagu berikutnya dalam antrean, mengikuti shuffle/repeat.
     * Mengembalikan id lagu yang mulai diputar, atau null bila tidak ada
     * lagu berikutnya: antrean kosong, atau ujung antrean dengan repeat
     * OFF (playback ikut berhenti). Repeat ONE memutar ulang lagu yang
     * sama; repeat ALL kembali ke awal antrean.
     */
    fun next(): String? = step(forward = true)

    /**
     * Fix Pass 4 item 1 (residu N9): id lagu yang AKAN diputar [next]
     * berikutnya — tanpa memutar, tanpa stop, tanpa `getAudio`, tanpa
     * mengubah antrean. Pemanggil (mis. `PlayerViewModel`) memakai ini
     * untuk prefetch (metadata + stream) SEBELUM memutar, lalu memutar
     * lewat [nextWithStream] supaya total hanya 1x `audio()`.
     * Mengembalikan null bila tidak ada lagu berikut: antrean kosong,
     * atau ujung antrean dengan repeat OFF (tempat [next] berhenti).
     * Repeat ONE mengembalikan lagu saat ini; repeat ALL mengembalikan
     * lagu pertama antrean. Hasilnya konsisten dengan [next] selama
     * antrean/shuffle/repeat tidak diubah di antaranya.
     */
    fun peekNextId(): String? = peekStep(forward = true)

    /**
     * Pasangan [peekNextId] untuk [previous]: id lagu yang AKAN diputar
     * [previous] berikutnya, tanpa efek samping. Di awal antrean dengan
     * repeat OFF mengembalikan lagu saat ini (yang akan diputar ulang);
     * dengan repeat ALL mengembalikan lagu terakhir antrean.
     */
    fun peekPreviousId(): String? = peekStep(forward = false)

    /** Peek bersama untuk [peekNextId] / [peekPreviousId]: murni, tanpa efek samping. */
    private fun peekStep(forward: Boolean): String? {
        synchronized(lock) {
            val step = computeStepLocked(forward) ?: return null
            if (step.stop) return null // ujung antrean, OFF: tidak ada lagu berikut
            return step.songId
        }
    }

    /**
     * Mundur ke lagu sebelumnya dalam antrean, mengikuti shuffle/repeat.
     * Mengembalikan id lagu yang mulai diputar, atau null bila antrean
     * kosong. Di awal antrean dengan repeat OFF, lagu saat ini diputar
     * ulang dari awal; dengan repeat ALL, kembali ke lagu terakhir.
     * Repeat ONE memutar ulang lagu yang sama.
     */
    fun previous(): String? = step(forward = false)

    /** Langkah antrean bersama untuk [next] / [previous]. */
    private data class QueueStep(val songId: String, val newOrderPos: Int, val stop: Boolean = false)

    private fun step(forward: Boolean): String? {
        val target: QueueStep?
        val generation: Int
        synchronized(lock) {
            generation = queueGeneration
            target = computeStepLocked(forward)
            if (target != null && target.stop) {
                // OFF + ujung antrean: berhenti, bukan diam di lagu terakhir.
                // B3: kegagalan stop dicatat di jalur error bersama lalu
                // dilempar (sebelum B3 lemparan mentah tanpa playbackError).
                try {
                    player.stop()
                } catch (e: Exception) {
                    _playbackError.value = errorMessageFor(e)
                    throw e
                }
                playing = false
                return null
            }
        }
        if (target == null) return null
        // play() di luar lock (jaringan) — posisi baru di-commit setelah sukses.
        play(target.songId)
        synchronized(lock) {
            if (generation == queueGeneration) {
                orderPos = target.newOrderPos
                currentId = target.songId
            }
        }
        return target.songId
    }

    /** Hitung langkah berikutnya; harus dipanggil di dalam `synchronized(lock)`. */
    private fun computeStepLocked(forward: Boolean): QueueStep? {
        if (queueIds.isEmpty() || orderPos !in playOrder.indices) return null
        val current = queueIds[playOrder[orderPos]]
        if (_repeatMode.value == RepeatMode.ONE) return QueueStep(current, orderPos)
        val nextPos = if (forward) orderPos + 1 else orderPos - 1
        if (nextPos in playOrder.indices) {
            return QueueStep(queueIds[playOrder[nextPos]], nextPos)
        }
        // Ujung antrean.
        if (_repeatMode.value == RepeatMode.ALL) {
            val wrapPos = if (forward) 0 else playOrder.lastIndex
            return QueueStep(queueIds[playOrder[wrapPos]], wrapPos)
        }
        // OFF: next() di ujung = berhenti; previous() di awal = ulangi lagu.
        return if (forward) QueueStep(current, orderPos, stop = true)
        else QueueStep(current, orderPos)
    }

    /**
     * Hitung ulang [playOrder] di sekeliling lagu saat ini; harus
     * dipanggil di dalam `synchronized(lock)`.
     */
    private fun rebuildOrderLocked() {
        val currentIdx = currentId?.let { queueIds.indexOf(it) } ?: -1
        if (currentIdx < 0) {
            playOrder = emptyList()
            orderPos = -1
            return
        }
        playOrder = if (_shuffleEnabled.value) {
            // Lagu saat ini tetap di depan; sisanya diacak.
            listOf(currentIdx) + (queueIds.indices - currentIdx).shuffled(shuffleRandom)
        } else {
            queueIds.indices.toList()
        }
        orderPos = playOrder.indexOf(currentIdx)
    }

    fun setSleepTimer(minutes: Int, onElapsed: () -> Unit = {}) {
        synchronized(lock) {
            sleepTimerHandle?.cancel()
            sleepTimerHandle = null
            if (minutes <= 0) return
            val delayMillis = minutes * 60_000L
            sleepTimerHandle = sleepTimerScheduler.schedule(delayMillis) {
                // B3: bila pause() gagal (player melempar), onElapsed
                // TETAP harus jalan — sebelum B3 lemparan ini membunuh
                // aksi timer di thread scheduler dan callback onElapsed
                // (mis. UI tidak pernah menghapus penanda timer) tidak
                // pernah dipanggil. pause() sendiri sudah mencatat error
                // ke playbackError, jadi kegagalan tetap tampil ke user.
                try {
                    pause()
                } catch (_: Exception) {
                    // Error sudah direkam playbackError oleh pause().
                }
                onElapsed()
            }
        }
    }
}
