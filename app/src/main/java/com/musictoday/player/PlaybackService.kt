package com.musictoday.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player as Media3Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ogg.OggExtractor
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.musictoday.UnavailableAudioSource
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking

/**
 * Foreground service playback (Task 3): MediaSession + MediaSessionService
 * dengan ExoPlayer asli. Notifikasi media diekspos lewat MediaSession.
 *
 * Play/pause didelegasikan ke PlayerRepository. Perintah dari notifikasi /
 * kontrol media masuk lewat pola Media3 (FR3-01): play-by-mediaId
 * (mediaId dipakai sebagai songId) di-resolve di
 * [MediaSession.Callback.onAddMediaItems] — sesi memanggilnya sebelum
 * item dipasang ke player, dan pemutaran oleh sesi memakai stream URL
 * hasil resolve itu; pause/stop dicegat di [SessionPlayer]
 * ([ForwardingPlayer]) supaya tetap sampai ke repository.
 * Perintah play/pause TANPA mediaId (tombol play notifikasi / resume)
 * diteruskan sesi langsung ke player, seperti perilaku Media3 standar.
 *
 * Fix Pass 2 (WIRING §4.1): SATU mesin playback. Service ini adalah
 * PEMILIK mesin tunggal (satu ExoPlayer + satu PlayerRepository) yang
 * dipakai bersama UI — lihat [getEngine]. MainActivity TIDAK lagi
 * membangun ExoPlayer/PlayerRepository sendiri; ia memakai mesin ini
 * (dan MediaController untuk kontrol transport MiniPlayer), jadi
 * pemutaran UI berjalan lewat MediaSession/foreground service: ada
 * notifikasi media, background playback, dan kontrol lock-screen.
 * Mesin ini hidup selama proses (process-scoped): [onDestroy] hanya
 * melepas MediaSession + executor resolve + executor sleep timer, TIDAK
 * melepas ExoPlayer / repository — service bisa mati (mis. tombol Stop
 * notifikasi) lalu dibuat lagi di atas mesin yang sama. [PlayerRepository.shutdownTimers]
 * (Fix Pass 3 item 4) hanya mematikan executor sleep timer — bukan
 * `repository.close()` + `exoPlayer.release()` seperti dulu yang
 * mematikan mesin bersama — dan scheduler membuat ulang executor-nya
 * secara malas bila UI memasang sleep timer lagi, jadi pemutaran
 * normal tidak berubah.
 *
 * AudioSource dipasok oleh agent jembatan UniFFI lewat
 * [PlaybackService.audioSourceFactory] sebelum service dipakai (atau oleh
 * Application saat start). Bila belum dipasok, mesin memakai
 * [RustAudioSource] di atas instance [MusicToday] bersama milik
 * [com.musictoday.MusicTodayApp] (F4) — bukan instance baru.
 *
 * Manifest (milik setup agent) harus mendeklarasikan service ini dengan
 * `android:foregroundServiceType="mediaPlayback"` + permission
 * FOREGROUND_SERVICE_MEDIA_PLAYBACK.
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private lateinit var repository: PlayerRepository

    /**
     * Executor latar untuk resolve stream di [SessionCallback]
     * (FR3-01, pengganti HandlerThread "playback-session" yang dihapus).
     *
     * `MediaSession.Callback` berjalan di application thread milik player
     * (main thread), dan `MediaSession.Builder` Media3 tidak menyediakan
     * cara mengganti thread itu — tidak ada `setCallback(callback,
     * handler)` seperti API lama. Sementara resolve stream memanggil
     * jaringan sinkron (reqwest blocking lewat UniFFI, ~1–4 detik);
     * menjalankannya di callback main thread = ANR. Karena itu
     * `onAddMediaItems` hanya mengembalikan `ListenableFuture`, dan
     * pekerjaan blocking-nya jalan di executor single-thread ini.
     * Single-thread: resolve berurutan, tidak ada dua `play` yang
     * berebut player.
     */
    private var resolveExecutor: ExecutorService? = null

    override fun onCreate() {
        super.onCreate()
        // WIRING §4.1: pakai mesin tunggal bersama (bukan ExoPlayer +
        // PlayerRepository baru). MediaSession dibangun di atas ExoPlayer
        // yang sama dengan yang dipakai UI.
        val engine = getEngine(this)
        repository = engine.repository
        val player = engine.exoPlayer
        // FR3-01: executor resolve dibuat di sini, dimatikan di onDestroy.
        val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "playback-resolve").apply { isDaemon = true }
        }
        resolveExecutor = executor
        // Media3 tidak punya onPlay/onPause/onStop/onPlayFromMediaId di
        // MediaSession.Callback (API lama) — perintah play/pause/stop
        // diteruskan sesi langsung ke Player, dan satu-satunya intersepsi
        // adalah onAddMediaItems (play-by-mediaId) + ForwardingPlayer
        // (pause/stop). setCallback hanya menerima satu argumen.
        // A3 (2026-12-22): bila ExoPlayer gagal dibangun, getEngine
        // mengembalikan mesin terdegradasi (exoPlayer null) — tidak ada
        // Player yang bisa dibungkus SessionPlayer / MediaSession.
        // Lanjut tanpa media session, sama seperti jalur MediaSession
        // gagal di bawah; repository tetap jalan (play gagal secara
        // jujur lewat UnavailablePlayer, bukan crash).
        mediaSession = if (player == null) {
            Log.w(
                "PlaybackService",
                "ExoPlayer tidak tersedia — lanjut tanpa media session",
            )
            null
        } else {
            val sessionPlayer = SessionPlayer(player, repository, executor) { stopSelf() }
            // Perbaikan crash-on-launch APK v3 (2026-12-22): bila build
            // MediaSession gagal (mis. perangkat/ROM menolak sesi), service
            // TIDAK BOLEH membunuh aplikasi — lanjut tanpa media session
            // (mediaSession null → onGetSession null, yang diizinkan
            // MediaSessionService). Pemutaran dari UI tetap jalan lewat
            // mesin bersama (getEngine) + repository; yang hilang hanya
            // notifikasi media / kontrol lock-screen / Android Auto.
            // Executor resolve tetap dibuat di atas dan tetap dimatikan di
            // onDestroy seperti sebelumnya.
            // A3 (2026-12-22): tangkap Throwable, bukan Exception — Error
            // dari Builder (mis. NoClassDefFoundError) juga tidak boleh
            // membunuh launch; alasannya sama seperti penangkap Throwable
            // ExoPlayer di getEngine dan core di MusicTodayApp.onCreate.
            try {
                MediaSession.Builder(this, sessionPlayer)
                    .setCallback(SessionCallback(repository, executor))
                    .build()
            } catch (e: Throwable) {
                Log.e(
                    "PlaybackService",
                    "MediaSession.Builder.build() gagal — lanjut tanpa media session",
                    e,
                )
                null
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        // WIRING §4.1: mesin (ExoPlayer + repository) TIDAK dilepas di
        // sini — ia process-scoped dan masih dipakai UI / akan dipakai
        // lagi bila service dibuat ulang. Hanya MediaSession + executor
        // resolve yang dilepas, plus executor sleep timer (Fix Pass 3
        // item 4): timer yang masih tertunda dibatalkan dan thread
        // "sleep-timer" dimatikan supaya tidak menahan referensi ke
        // service yang sudah dihancurkan. shutdownTimers() TIDAK
        // menyentuh player / antrean / status putar, dan scheduler
        // membuat ulang executor-nya bila sleep timer dipasang lagi —
        // jadi JANGAN ganti panggilan ini dengan repository.close() +
        // exoPlayer.release() seperti dulu: itu mematikan mesin bersama.
        repository.shutdownTimers()
        mediaSession?.release()
        mediaSession = null
        resolveExecutor?.shutdownNow()
        resolveExecutor = null
        super.onDestroy()
    }

    /** Sleep timer dari UI: matikan playback lalu lepas service. */
    fun setSleepTimer(minutes: Int) {
        repository.setSleepTimer(minutes) { stopSelf() }
    }

    companion object {
        /** Diisi agent jembatan UniFFI (atau Application) sebelum service dipakai. */
        var audioSourceFactory: (() -> AudioSource)? = null

        /**
         * A3 (2026-12-22): seam tes untuk pembangunan ExoPlayer — pola
         * yang sama dengan [audioSourceFactory] (C3) dan
         * [MusicTodayApp.coreFactory]. Produksi membiarkannya null
         * (jalur Builder asli); tes memasang pabrik yang melempar
         * untuk membuktikan gagal build tidak membunuh launch.
         * Direset ke null setelah tes (lihat @After di
         * PlaybackServiceExoPlayerFailureTest).
         */
        var playerFactory: ((android.content.Context) -> ExoPlayer)? = null

        /**
         * Reset mesin tunggal — HANYA untuk tes: [getEngine] meng-cache
         * mesin di [engine] untuk seluruh proses, jadi tiap tes
         * gagal-build harus mulai dari mesin kosong.
         */
        internal fun resetEngineForTests() {
            synchronized(this) {
                engine = null
            }
        }

        /**
         * Mesin playback tunggal (WIRING §4.1): satu ExoPlayer + satu
         * [PlayerRepository], dibuat sekali untuk seluruh proses.
         * Dipakai [PlaybackService.onCreate] (MediaSession) dan UI
         * (MainActivity → PlayerViewModel) — keduanya menggerakkan mesin
         * yang sama, jadi status putar/jeda tidak bisa divergen dan
         * audio focus tidak diperebutkan dua player.
         */
        @Volatile
        private var engine: PlaybackEngine? = null

        /**
         * Ambil (atau buat) mesin tunggal. Thread-safe; pemanggil
         * pertama yang menang membuat mesinnya. `context` hanya dipakai
         * untuk `applicationContext` — aman dipanggil dari Activity
         * maupun Service.
         */
        fun getEngine(context: android.content.Context): PlaybackEngine {
            engine?.let { return it }
            synchronized(this) {
                engine?.let { return it }
                val appContext = context.applicationContext
                val app = appContext as? com.musictoday.MusicTodayApp
                // F4: audio source di atas instance MusicToday bersama
                // milik Application; factory (bila dipasang) menang —
                // seam lama C3 dipertahankan untuk tes.
                // A7: fallback terakhir BUKAN LAGI `RustAudioSource()`
                // tanpa argumen — konstruktor default itu memanggil
                // `MusicToday()` → pemuatan JNA/`.so` TANPA pelindung
                // (Error lolos ke komposisi pertama → crash), dan
                // melanggar invarian satu-core F1/F4 (instance kedua).
                // Bila factory DAN audioSource aplikasi tidak ada
                // (konteks bukan MusicTodayApp — mis. harness tes),
                // pakai [UnavailableAudioSource] yang melempar
                // IllegalStateException graceful seperti mode
                // terdegradasi Application. Di produksi jalur ini tidak
                // terjangkau (factory dipasang di Application.onCreate
                // sebelum Activity mana pun dibuat).
                // (Integrasi, keputusan (h) — G2 V3: pemanggilan factory
                // audio source JUGA harus dijaga, bukan hanya build
                // ExoPlayer. A3 hanya menjaga buildExoPlayer; factory
                // yang melempar (mis. class-load JNA di
                // RustAudioSource()) lolos ke pemanggil getEngine dan
                // tes V3 gagal. Pola sama seperti build di bawah:
                // tangkap Throwable, pakai audioSource aplikasi bila
                // ada, atau UnavailableAudioSource yang gagal
                // graceful.)
                val audioSource = try {
                    audioSourceFactory?.invoke()
                } catch (e: Throwable) {
                    Log.e(
                        "PlaybackService",
                        "audioSourceFactory gagal — lanjut dengan audioSource aplikasi/terdegradasi",
                        e,
                    )
                    null
                } ?: app?.audioSource
                    ?: UnavailableAudioSource
                // A3 (2026-12-22): ExoPlayer.Builder.build() BELUM
                // terlindungi — ia dipanggil dari MainActivity
                // (remember { getEngine(...) }) di komposisi pertama dan
                // dari PlaybackService.onCreate, jadi lemparan di sini
                // (mis. UnsatisfiedLinkError / NoClassDefFoundError /
                // IllegalStateException di perangkat/ROM tertentu)
                // membunuh launch. Tangkap Throwable — Error dari
                // pemuatan native/kelas lolos dari catch (e: Exception)
                // — dan lanjut dengan mesin terdegradasi: repository di
                // atas UnavailablePlayer yang melempar
                // IllegalStateException (Exception biasa) saat play,
                // supaya PlayerViewModel menampilkan state Error, bukan
                // crash; MediaSession dilewati (onCreate, exoPlayer
                // null). Perilaku normal tidak berubah: build yang
                // sukses memakai jalur lama persis. Mesin terdegradasi
                // di-cache seperti mesin normal — tidak ada retry
                // otomatis; pengguna menutup lalu membuka lagi aplikasi
                // (sama seperti mode terdegradasi core).
                val player: ExoPlayer? = try {
                    playerFactory?.invoke(appContext) ?: buildExoPlayer(appContext)
                } catch (e: Throwable) {
                    Log.e(
                        "PlaybackService",
                        "ExoPlayer gagal dibangun — lanjut mode terdegradasi (tanpa audio)",
                        e,
                    )
                    null
                }
                // D2 (2026-12-22): sumber audio lokal untuk unduhan —
                // lookup membaca satu baris `downloads` (Room, suspend)
                // lewat runBlocking karena AudioSource sinkron; resolve
                // lokal hanya dipanggil dari thread IO / executor
                // resolve, bukan main thread, jadi blokir sesaat ini
                // aman. Bila DB tidak bisa dibuat, mesin tetap jalan
                // tanpa sumber lokal (streaming seperti sebelumnya),
                // bukan crash saat start.
                val localAudioSource = try {
                    val libraryRepository = LibraryRepository(
                        MusicDatabase.getInstance(appContext),
                    )
                    LocalAudioSource { songId ->
                        runBlocking { libraryRepository.getDownload(songId) }
                    }
                } catch (e: Exception) {
                    Log.w(
                        "PlaybackService",
                        "LocalAudioSource tidak bisa dibuat — unduhan " +
                            "tidak bisa diputar offline: ${e.message}",
                    )
                    null
                }
                val repository = PlayerRepository(
                    audioSource = audioSource,
                    player = if (player != null) ExoPlayerPlayer(player) else UnavailablePlayer,
                    localAudioSource = localAudioSource,
                    onPlaybackStarted = {
                        // Pastikan foreground service berjalan saat ada
                        // audio (mis. pemutaran dimulai dari UI setelah
                        // service di-stop lewat notifikasi / sleep timer).
                        // startService idempotent bila service sudah jalan.
                        try {
                            appContext.startService(
                                android.content.Intent(
                                    appContext,
                                    PlaybackService::class.java,
                                ),
                            )
                        } catch (e: Exception) {
                            // Batas start service dari background (Android
                            // 12+): service sudah jalan di jalur notifikasi
                            // yang memanggil play() ini — abaikan.
                            Log.w(
                                "PlaybackService",
                                "startService saat playback gagal: ${e.message}",
                            )
                        }
                    },
                )
                if (player != null) {
                    // C12 (2026-12-22) — pasangan perbaikan audio focus:
                    // AudioFocusManager / becoming-noisy milik ExoPlayer
                    // menjeda player MENTAH (internal), melewati pembungkus
                    // SessionPlayer — tanpa sinkronisasi ini,
                    // `repository.playing` tertinggal true sementara audio
                    // diam (MiniPlayer menampilkan "memutar", dan
                    // playNowAsync bisa memutar ulang lagu dari awal).
                    // Sinkronisasi idempotent (kelas yang sama dengan B2):
                    // pause() dari jalur sesi manapun sudah memanggil
                    // repository.pause(); pemanggilan ganda di sini no-op.
                    // Tidak ada rekursi: repository.pause() memanggil
                    // ExoPlayerPlayer.pause() (exoPlayer mentah), dan
                    // onPlayWhenReadyChanged hanya ditembak saat nilainya
                    // benar-benar berubah.
                    player.addListener(object : Media3Player.Listener {
                        override fun onPlayWhenReadyChanged(
                            playWhenReady: Boolean,
                            reason: Int,
                        ) {
                            if (playWhenReady) repository.markPlayingFromSession()
                            // B3: listener ExoPlayer TIDAK BOLEH melempar —
                            // repository.pause() mencatat kegagalan ke
                            // playbackError lalu melempar; tangkap di sini
                            // supaya callback listener tidak membunuh player.
                            else try {
                                repository.pause()
                            } catch (_: Exception) {
                            }
                        }
                    })
                }
                return PlaybackEngine(player, repository).also { engine = it }
            }
        }

        /**
         * Pembangunan ExoPlayer produksi (C12): audio focus ditangani
         * ExoPlayer + pause saat output jadi noisy. Dipisah dari
         * [getEngine] supaya jalur gagal-build (A3) bisa dibungkus
         * try/catch tanpa menyentuh kode Builder ini.
         */
        private fun buildExoPlayer(appContext: android.content.Context): ExoPlayer {
            // C12 (2026-12-22) — BUG audio focus: sebelumnya
            // `ExoPlayer.Builder(appContext).build()` tanpa
            // setAudioAttributes, dan default Media3 adalah
            // handleAudioFocus=false: musik aplikasi TIDAK pernah
            // meminta audio focus — telepon / navigasi / pemutar lain
            // berbunyi bersamaan di atas lagu, dan cabut headset
            // tidak menjeda. Sekarang focus ditangani ExoPlayer
            // (pause saat hilang permanen/sementara, ducking saat
            // TRANSIENT_CAN_DUCK) + pause saat output jadi noisy
            // (headset dicabut / Bluetooth putus).
            return ExoPlayer.Builder(appContext)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    /* handleAudioFocus = */ true,
                )
                .setHandleAudioBecomingNoisy(true)
                // C3 (trim ukuran Media3 audio-only, 2026-12-22):
                // aplikasi audio-only — factory default ExoPlayer
                // ikut membawa video/text/metadata/image renderer +
                // semua extractor + AdsMediaSource (APK v4: 3.276
                // class Media3 di dex). Factory di bawah mempersempit
                // ke yang dipakai; bukti + estimasi di
                // docs/ledger-wave/c3.md. Perilaku pemutaran audio
                // tidak berubah: renderer audio dibangun lewat helper
                // DefaultRenderersFactory dengan nilai default-nya,
                // dan source tetap progressive HTTP/file.
                // Extractor: Mp3 (MP3 320 kbps ytapi), Ogg (Opus
                // .opus), Matroska (Opus itag 251 = audio/webm —
                // WAJIB, koreksi atas B2 §1 yang mengira Ogg cukup),
                // Mp4/FragmentedMp4 (m4a lokal + MP4). Format di
                // luar ini (FLAC/WAV/TS/dll.) gagal dengan error
                // ExoPlayer yang jelas, bukan diam-diam.
                .setRenderersFactory(AudioOnlyRenderersFactory(appContext))
                .setMediaSourceFactory(
                    ProgressiveMediaSource.Factory(
                        DefaultDataSource.Factory(appContext),
                        ExtractorsFactory {
                            arrayOf(
                                Mp3Extractor(),
                                OggExtractor(),
                                MatroskaExtractor(),
                                Mp4Extractor(),
                                FragmentedMp4Extractor(),
                            )
                        },
                    ),
                )
                .build()
        }
    }

    /**
     * Satu mesin playback: ExoPlayer + repository yang menggerakkannya.
     * Dibuat sekali oleh [getEngine]; jangan membuat instance lain.
     *
     * A3 (2026-12-22): [exoPlayer] null bila ExoPlayer gagal dibangun
     * — mesin terdegradasi (repository di atas [UnavailablePlayer]);
     * pemanggil WAJIB menangani null (onCreate melewati MediaSession).
     */
    class PlaybackEngine internal constructor(
        val exoPlayer: ExoPlayer?,
        val repository: PlayerRepository,
    )

    /**
     * A3 (2026-12-22): Player pengganti bila ExoPlayer gagal dibangun
     * (mesin terdegradasi). Pola yang sama dengan implementasi
     * `Unavailable*` mode terdegradasi core (MusicTodayApp): gagal
     * secara JUJUR — setMediaUrl/play melempar IllegalStateException
     * (Exception biasa), jadi PlayerRepository.play() mengisi
     * playbackError ("Lagu tidak bisa diputar saat ini…") dan
     * PlayerViewModel menampilkan state Error; tidak ada pemutaran
     * palsu (isPlaying tidak pernah jadi true), tidak ada crash.
     * pause/stop/positionMs no-op/0: aman dipanggil dari jalur mana
     * pun (sleep timer, onDestroy, LyricsScreen).
     */
    private object UnavailablePlayer : Player {
        private const val MESSAGE =
            "Pemutar audio tidak tersedia di perangkat ini. " +
                "Coba tutup lalu buka lagi aplikasi."

        override fun setMediaUrl(url: String): Unit =
            throw IllegalStateException(MESSAGE)

        override fun play(): Unit = throw IllegalStateException(MESSAGE)

        override fun pause() {}

        override fun stop() {}

        override fun positionMs(): Long = 0L
    }

    /**
     * Adapter ExoPlayer ke abstraksi [Player] milik repository — SATU-SATUNYA
     * adapter di aplikasi (duplikat di MainActivity dihapus, WIRING §4.1).
     */
    private class ExoPlayerPlayer(private val exoPlayer: ExoPlayer) : Player {
        override fun setMediaUrl(url: String) {
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.prepare()
        }

        /**
         * C12 (2026-12-22): MediaItem membawa mediaId + MediaMetadata
         * (judul/artis/cover) — sebelumnya `MediaItem.fromUri(url)`
         * tanpa metadata, sehingga notifikasi media / lock screen /
         * Android Auto tidak menampilkan judul lagu. `metadata` null
         * = perilaku lama (tanpa metadata).
         */
        override fun setMediaUrl(url: String, metadata: TrackMeta?) {
            if (metadata == null) {
                setMediaUrl(url)
                return
            }
            val item = MediaItem.Builder()
                .setUri(url)
                .setMediaId(metadata.id)
                .setMediaMetadata(metadata.toMediaMetadata())
                .build()
            exoPlayer.setMediaItem(item)
            exoPlayer.prepare()
        }

        override fun play() {
            exoPlayer.play()
        }

        override fun pause() {
            exoPlayer.pause()
        }

        override fun stop() {
            exoPlayer.stop()
        }

        /** L2: posisi nyata untuk highlight lirik. */
        override fun positionMs(): Long = exoPlayer.currentPosition

        /**
         * D4: durasi lagu saat ini untuk progress bar. `duration`
         * ExoPlayer = C.TIME_UNSET bila belum diketahui — 0 di sini.
         */
        override fun durationMs(): Long =
            exoPlayer.duration.takeIf { it > 0 } ?: 0L

        /** D4: seek — ExoPlayer menerima pemanggilan dari thread mana pun. */
        override fun seekTo(positionMs: Long) {
            exoPlayer.seekTo(positionMs)
        }
    }

    /**
     * Callback MediaSession pola Media3 (FR3-01 — tulis ulang total).
     *
     * API lama (`onPlay`/`onPause`/`onStop`/`onPlayFromMediaId`,
     * `setCallback(callback, Handler)`, `SessionResult.RESULT_ERROR`)
     * TIDAK ADA di `androidx.media3.session.MediaSession.Callback`
     * (Media3 1.5.0): perintah play/pause/stop diteruskan sesi langsung
     * ke Player, dan satu-satunya titik intersepsi pemutaran-by-id
     * adalah [onAddMediaItems] — `onSetMediaItems` bawaan (dan
     * `playFromMediaId`/`prepareFromMediaId` controller legacy, mis.
     * Android Auto) juga dirutekan ke sini oleh Media3.
     *
     * Alurnya, tanpa double-play dan tanpa rekursi: sesi meminta item
     * (mediaId = songId) → [onAddMediaItems] me-resolve tiap item jadi
     * MediaItem dengan URI stream di [resolveExecutor] (jaringan
     * blocking, di luar main thread) lewat
     * [PlayerRepository.resolveStreamForSession] — yang HANYA mengambil
     * stream + menyinkronkan state repository (`playing`, `currentId`,
     * posisi antrean, `onPlaybackStarted`), TANPA menyentuh player —
     * lalu future diselesaikan dengan item ter-resolve dan SESI-lah yang
     * memasang item itu ke player dan memutarnya. Repository TIDAK
     * memanggil `play()` di sini: `play()` akan memasang item + play
     * sendiri, lalu sesi memasang item ter-resolve lagi — lagu
     * restart / double-play.
     */
    private class SessionCallback(
        private val repository: PlayerRepository,
        private val resolveExecutor: ExecutorService,
    ) : MediaSession.Callback {
        override fun onAddMediaItems(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            val future = SettableFuture.create<List<MediaItem>>()
            resolveExecutor.execute {
                var failingId: String? = null
                try {
                    val resolved = mediaItems.map { item ->
                        failingId = item.mediaId.ifBlank { null }
                        resolveMediaItem(item)
                    }
                    future.set(resolved)
                } catch (e: Exception) {
                    // I2 (temuan N10): kegagalan TIDAK boleh hilang
                    // diam-diam. Jalur error bersama yang sama seperti
                    // dulu: isi repository.playbackError (diamati
                    // PlayerViewModel → tampil ke user), catat di log,
                    // dan future gagal supaya sesi melaporkan error ke
                    // controller (pengganti RESULT_ERROR yang tidak ada
                    // di Media3).
                    //
                    // BUG-SWEEP-A #B1: player HANYA di-pause bila lagu
                    // yang gagal itu lagu yang sedang berjalan
                    // (currentSongId == failingId). Tanpa penjaga ini,
                    // resolve A yang gagal ikut mematikan lagu B yang
                    // sedang diputar dari UI — mis. B jalan, Android
                    // Auto meminta A, resolve A gagal jaringan → B
                    // berhenti padahal tidak ada hubungannya dengan A.
                    // Bila lagu lain sedang berjalan, jangan sentuh:
                    // error tetap dilaporkan lewat playbackError, dan
                    // lagu yang berjalan tidak terganggu. Bila tidak
                    // ada yang berjalan, pause() ini pun no-op — jadi
                    // tidak ada jalur yang kehilangan efeknya.
                    Log.e("PlaybackService", "play(${failingId ?: "?"}) gagal", e)
                    repository.reportPlaybackError(repository.errorMessageFor(e))
                    if (repository.currentSongId == failingId) {
                        // B3: pause() di jalur error ini TIDAK BOLEH
                        // membunuh penyelesaian future di bawah — bila
                        // pause melempar, future tidak pernah selesai
                        // dan controller menggantung. Error pause sudah
                        // direkam playbackError oleh repository.pause().
                        try {
                            repository.pause()
                        } catch (_: Exception) {
                        }
                    }
                    future.setException(e)
                }
            }
            return future
        }

        /**
         * Resolve satu item: mediaId yang tidak kosong dan belum punya
         * URI playable dianggap songId → ambil stream-nya; item yang
         * sudah punya URI, atau tanpa mediaId, diteruskan apa adanya.
         *
         * C12 (2026-12-22): item ter-resolve juga membawa MediaMetadata
         * dari [PlayerRepository.currentTrackMeta] (diisi
         * [PlayerRepository.resolveStreamForSession] dari StreamInfo) —
         * sebelumnya hanya URI yang dipasang, jadi notifikasi / lock
         * screen / Android Auto tidak menampilkan judul saat lagu
         * dimulai dari sesi (mis. perintah suara / Auto).
         */
        private fun resolveMediaItem(item: MediaItem): MediaItem {
            val songId = item.mediaId
            if (songId.isBlank() || item.localConfiguration?.uri != null) return item
            val stream = repository.resolveStreamForSession(songId)
            val builder = item.buildUpon().setUri(stream.url)
            repository.currentTrackMeta?.let { builder.setMediaMetadata(it.toMediaMetadata()) }
            return builder.build()
        }
    }

    /**
     * Pembungkus ExoPlayer untuk sesi (pola Media3 pengganti
     * `onPause`/`onStop` API lama).
     *
     * Dipilih atas `MediaSession.Callback.onPlayerCommandRequest`:
     * metode itu sudah deprecated di Media3 (arahan resminya hanya
     * soal menolak perintah, bukan efek samping), dan perintah
     * play/pause dari controller adalah SATU perintah toggle
     * (`COMMAND_PLAY_PAUSE`) — membedakan "akan pause" dari "akan
     * play" di callback berarti menebak dispatch sesi dari
     * `playWhenReady`. Di sini tidak ada tebakan: `pause()`/`stop()`
     * pembungkus ini dipanggil sesi tepat saat player memang akan
     * di-pause/di-stop, dari jalur perintah mana pun (controller,
     * notifikasi, media key, legacy compat). Hal yang sama berlaku
     * untuk `play()`/`setPlayWhenReady(true)`: sesi memanggil
     * `play()` langsung untuk resume tanpa mediaId, sementara
     * MediaController bisa memulai/menjeda lewat
     * `setPlayWhenReady(true/false)` — keduanya disinkronkan ke
     * repository di sini (BUG-SWEEP-A #B2), karena jalur itu tidak
     * melewati `resolveStreamForSession()` maupun `repository.play()`.
     *
     * Tidak ada rekursi: [repository] menggerakkan ExoPlayer mentah
     * lewat adapter `ExoPlayerPlayer`, BUKAN lewat pembungkus ini —
     * `repository.pause()`/`stop()` tidak pernah kembali ke sini.
     * `super.pause()`/`super.stop()` tetap dipanggil (idempotent
     * dengan yang sudah dilakukan repository) supaya kontrak Player
     * pembungkus terpenuhi.
     */
    private class SessionPlayer(
        player: ExoPlayer,
        private val repository: PlayerRepository,
        private val queueExecutor: ExecutorService,
        private val stopService: () -> Unit = {},
    ) : ForwardingPlayer(player) {
        /**
         * C12 (2026-12-22) — BUG tombol next/prev notifikasi: timeline
         * ExoPlayer hanya memegang SATU item (antrean hidup di
         * repository, bukan di player), jadi
         * `COMMAND_SEEK_TO_NEXT/PREVIOUS_MEDIA_ITEM` tidak pernah
         * tersedia dan `DefaultMediaNotificationProvider` tidak
         * menampilkan tombol next/prev sama sekali. Di sini command
         * itu diiklankan bila antrean repository punya lagu berikut /
         * sebelumnya (`peekNextId`/`peekPreviousId` murni — tanpa
         * jaringan, aman dipanggil dari thread manapun). Catatan:
         * ketersediaan ini dibaca ulang sesi tiap perubahan state
         * player; perubahan antrean saat paused baru tercermin di
         * notifikasi pada perubahan state berikutnya — menekan tombol
         * yang sudah basi tetap aman (`repository.next()` null = no-op).
         *
         * BENTUK OVERRIDE (perbaikan 2026-12-22): `override fun
         * getAvailableCommands()` — BUKAN `override val availableCommands`.
         * `ForwardingPlayer` (Java, media3-common 1.5.0) mendeklarasikan
         * `public Commands getAvailableCommands()` sebagai METODE; kompilasi
         * CI run #16 gagal dengan "'availableCommands' overrides nothing"
         * pada bentuk `val`. Bentuk `fun` mencerminkan signature Java
         * persis dan dikompilasi; pemanggil Kotlin tetap bisa memakai
         * properti `availableCommands` (getter Java = properti di Kotlin).
         */
        override fun getAvailableCommands(): Media3Player.Commands =
            super.getAvailableCommands().buildUpon()
                .addIf(
                    Media3Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    repository.peekNextId() != null,
                )
                .addIf(
                    Media3Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    repository.peekPreviousId() != null,
                )
                .build()

        /**
         * C12: next/prev dari notifikasi / media key / Android Auto
         * dirutekan ke antrean repository — `super` sengaja TIDAK
         * dipanggil (timeline 1 item: seekToNextMediaItem bawaan
         * no-op). Dijalankan di [queueExecutor] (bukan main thread):
         * `repository.next()`/`previous()` melakukan fetch jaringan
         * blocking di dalam `play()`; di main thread = ANR.
         */
        /**
         * A10 (2026-12-22): `repository.next()`/`previous()` melempar bila
         * `play()` gagal — `playGuarded` mengisi `playbackError` lalu
         * melempar ulang. Tanpa try/catch, lemparan itu lolos dari
         * Runnable `Executor.execute` sebagai uncaught exception di
         * thread "playback-resolve": thread mati (diganti executor) +
         * jejak uncaught di logcat tiap kali tombol next/prev notifikasi
         * gagal jaringan. Bukan crash aplikasi (bukan main thread),
         * tapi kegagalan tidak tercatat rapi dan bergantung pada
         * penggantian thread executor. Tangkap + Log di sini;
         * `playbackError` sudah diisi `playGuarded`, jadi UI tetap
         * menampilkan pesannya. Jalur sukses tidak berubah.
         */
        private fun runSessionQueueAction(block: () -> Unit) {
            try {
                block()
            } catch (e: Exception) {
                Log.e("PlaybackService", "next/previous dari sesi gagal", e)
            }
        }

        override fun seekToNextMediaItem() {
            queueExecutor.execute { runSessionQueueAction { repository.next() } }
        }

        override fun seekToPreviousMediaItem() {
            queueExecutor.execute { runSessionQueueAction { repository.previous() } }
        }

        override fun play() {
            // BUG-SWEEP-A #B2: resume tanpa mediaId (tombol play
            // notifikasi / media key / controller) tidak melewati
            // resolveStreamForSession() maupun repository.play() —
            // sesi memanggil play() ini langsung. Tanpa sinkronisasi,
            // repository.playing tertinggal false sementara audio
            // jalan, lalu PlayerViewModel.playNowAsync() mengira belum
            // ada yang memutar dan memutar ulang lagu dari awal saat
            // PlayerScreen dibuka. markPlayingFromSession() idempotent:
            // di jalur onAddMediaItems, resolve sudah menandainya.
            repository.markPlayingFromSession()
            super.play()
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            // BUG-SWEEP-A #B2 (pasangan play()): MediaController bisa
            // memulai/menjeda lewat setPlayWhenReady(true/false)
            // langsung, bukan play()/pause() — sinkronkan juga.
            // Asumsi: sesi hanya memanggil ini untuk perintah
            // play/pause asli, bukan saat sekadar memasang antrean;
            // bila log perangkat menunjukkan jeda spontan saat
            // antrean dipasang, cabut cabang false-nya saja
            // (cabang true wajib dipertahankan).
            if (playWhenReady) repository.markPlayingFromSession()
            // B3: repository.pause() mencatat kegagalan ke playbackError
            // lalu melempar — tangkap supaya perintah setPlayWhenReady
            // tetap sampai ke super (player benar-benar dijeda) walau
            // sinkronisasi repository gagal.
            else try {
                repository.pause()
            } catch (_: Exception) {
            }
            super.setPlayWhenReady(playWhenReady)
        }

        override fun pause() {
            // B3: kegagalan repository.pause() TIDAK BOLEH melewatkan
            // super.pause() — perintah pause dari sesi harus tetap
            // menjeda ExoPlayer. Error sudah direkam playbackError.
            try {
                repository.pause()
            } catch (_: Exception) {
            }
            super.pause()
        }

        override fun stop() {
            // Perbaikan #15: stop berarti STOP — hentikan player +
            // batalkan sleep timer (repository.stop), lalu lepas
            // service. Dulu hanya pause(), sehingga perintah stop dari
            // notifikasi/media tidak pernah benar-benar menghentikan
            // playback.
            // B3: kegagalan repository.stop() TIDAK BOLEH melewatkan
            // stopService() + super.stop() — service tetap harus lepas
            // dan player tetap harus berhenti.
            try {
                repository.stop()
            } catch (_: Exception) {
            }
            try {
                stopService()
            } catch (_: Exception) {
            }
            super.stop()
        }
    }
}

/**
 * C12 (2026-12-22): [TrackMeta] (pure Kotlin, tanpa Android) →
 * `MediaMetadata` Media3 untuk MediaItem. Field kosong dilewati
 * supaya metadata tidak menampilkan judul/artis blank.
 */
private fun TrackMeta.toMediaMetadata(): MediaMetadata =
    MediaMetadata.Builder().apply {
        if (title.isNotBlank()) setTitle(title)
        if (artist.isNotBlank()) setArtist(artist)
        artworkUri?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) }
    }.build()
