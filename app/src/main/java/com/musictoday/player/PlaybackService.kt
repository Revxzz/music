package com.musictoday.player

import android.util.Log
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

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
        val sessionPlayer = SessionPlayer(player, repository) { stopSelf() }
        // Perbaikan crash-on-launch APK v3 (2026-12-22): bila build
        // MediaSession gagal (mis. perangkat/ROM menolak sesi), service
        // TIDAK BOLEH membunuh aplikasi — lanjut tanpa media session
        // (mediaSession null → onGetSession null, yang diizinkan
        // MediaSessionService). Pemutaran dari UI tetap jalan lewat
        // mesin bersama (getEngine) + repository; yang hilang hanya
        // notifikasi media / kontrol lock-screen / Android Auto.
        // Executor resolve tetap dibuat di atas dan tetap dimatikan di
        // onDestroy seperti sebelumnya.
        mediaSession = try {
            MediaSession.Builder(this, sessionPlayer)
                .setCallback(SessionCallback(repository, executor))
                .build()
        } catch (e: Exception) {
            Log.e(
                "PlaybackService",
                "MediaSession.Builder.build() gagal — lanjut tanpa media session",
                e,
            )
            null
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
                val audioSource = audioSourceFactory?.invoke()
                    ?: app?.audioSource
                    ?: com.musictoday.rust.RustAudioSource()
                val player = ExoPlayer.Builder(appContext).build()
                val repository = PlayerRepository(
                    audioSource = audioSource,
                    player = ExoPlayerPlayer(player),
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
                return PlaybackEngine(player, repository).also { engine = it }
            }
        }
    }

    /**
     * Satu mesin playback: ExoPlayer + repository yang menggerakkannya.
     * Dibuat sekali oleh [getEngine]; jangan membuat instance lain.
     */
    class PlaybackEngine internal constructor(
        val exoPlayer: ExoPlayer,
        val repository: PlayerRepository,
    )

    /**
     * Adapter ExoPlayer ke abstraksi [Player] milik repository — SATU-SATUNYA
     * adapter di aplikasi (duplikat di MainActivity dihapus, WIRING §4.1).
     */
    private class ExoPlayerPlayer(private val exoPlayer: ExoPlayer) : Player {
        override fun setMediaUrl(url: String) {
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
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
                        repository.pause()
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
         */
        private fun resolveMediaItem(item: MediaItem): MediaItem {
            val songId = item.mediaId
            if (songId.isBlank() || item.localConfiguration?.uri != null) return item
            val stream = repository.resolveStreamForSession(songId)
            return item.buildUpon().setUri(stream.url).build()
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
        private val stopService: () -> Unit = {},
    ) : ForwardingPlayer(player) {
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
            else repository.pause()
            super.setPlayWhenReady(playWhenReady)
        }

        override fun pause() {
            repository.pause()
            super.pause()
        }

        override fun stop() {
            // Perbaikan #15: stop berarti STOP — hentikan player +
            // batalkan sleep timer (repository.stop), lalu lepas
            // service. Dulu hanya pause(), sehingga perintah stop dari
            // notifikasi/media tidak pernah benar-benar menghentikan
            // playback.
            repository.stop()
            stopService()
            super.stop()
        }
    }
}
