package com.musictoday

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.musictoday.crash.CrashLog
import com.musictoday.data.local.MusicDatabase
import com.musictoday.launch.LaunchStep
import com.musictoday.launch.LaunchStepStatus
import com.musictoday.launch.SafeLaunch
import com.musictoday.player.PlaybackService
import com.musictoday.player.PlayerRepository
import com.musictoday.ui.navigation.MusicTodayNavGraph
import com.musictoday.ui.navigation.Routes
import com.musictoday.ui.player.MiniPlayer
import com.musictoday.ui.theme.MusicTodayTheme
import com.musictoday.ui.theme.ThemePreferences
import com.musictoday.ui.theme.resolveDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Status "lagu yang sedang dibuka" untuk MiniPlayer (wiring agen #9).
 *
 * Fix Pass 2 (WIRING §4.1): status ini sekarang mencerminkan SATU mesin
 * playback bersama (milik [PlaybackService]) — bukan lagi dicerminkan
 * dari dua mesin yang bisa divergen. [syncFromPlayer] (dari
 * PlayerViewModel, yang memakai repository bersama) dan listener
 * MediaController di bawah menulis field yang sama dari mesin yang sama.
 */
class NowPlayingState {
    var songId: String? by mutableStateOf(null)
        private set
    var title: String by mutableStateOf("")
        private set
    var artist: String by mutableStateOf("")
        private set
    var coverUrl: String? by mutableStateOf(null)
        private set
    var isPlaying: Boolean by mutableStateOf(false)

    fun open(songId: String, title: String, artist: String, coverUrl: String?) {
        this.songId = songId
        this.title = title
        this.artist = artist
        this.coverUrl = coverUrl
        this.isPlaying = false
    }

    /** Cerminkan status PlayerViewModel; hanya untuk lagu yang sedang dibuka. */
    fun syncFromPlayer(songId: String, title: String, artist: String, isPlaying: Boolean) {
        if (this.songId != songId) return
        if (title.isNotBlank()) this.title = title
        if (artist.isNotBlank()) this.artist = artist
        this.isPlaying = isPlaying
    }
}

// W1: blok `override fun play()/pause()/stop()` + `}` liar di sini
// (sisa NoOpPlayer A2 yang header objeknya hilang saat integrasi)
// DIHAPUS — peran pemain terdegradasi sudah dipegang UnavailablePlayer
// (A11, di bawah, dipakai degradedPlayerRepository); tidak ada pemakai
// NoOpPlayer yang tersisa di file ini.

/**
 * Activity utama: tema Material3 + NavGraph + MiniPlayer (Task 5A, wiring agen #9).
 *
 * Fix Pass 2 (WIRING §4.1): MainActivity TIDAK LAGI memiliki mesin
 * playback sendiri — tidak ada lagi `ExoPlayer.Builder`,
 * `PlayerRepository(...)`, `RustAudioSource()`, atau adapter
 * `ExoPlayerPlayer` privat di file ini (semuanya dihapus; satu-satunya
 * adapter yang tersisa ada di [PlaybackService]). Yang dipakai di sini:
 * - [MusicTodayApp.musicRepository] (data, di atas instance MusicToday
 *   bersama) untuk semua ViewModel;
 * - [PlaybackService.getEngine] — SATU mesin playback (ExoPlayer +
 *   PlayerRepository) yang dimiliki service — untuk semua PlayerViewModel;
 * - [MediaController] ke sesi service untuk kontrol transport MiniPlayer
 *   (putar/jeda lewat MediaSession, bukan memanggil repository langsung)
 *   + sinkronisasi status putar/jeda.
 *
 * Pemutaran dari UI dengan demikian berjalan lewat MediaSession /
 * foreground service: ada notifikasi media, background playback, dan
 * kontrol lock-screen. Service di-start SETELAH frame pertama
 * (cold start, lihat [onCreate]) supaya `PlaybackService.onCreate`
 * (MediaSession + executor resolve) tidak menahan frame pertama;
 * tetap started service, bukan hanya bound, supaya playback lanjut
 * di background saat activity dihancurkan. Bila pengguna mengetuk
 * lagu sebelum service sempat di-start, `getEngine` sudah memasang
 * `onPlaybackStarted` yang me-start service sendiri — jadi tidak ada
 * jalur putar yang kehilangan service.
 *
 * SAFE MODE launch (A11, 2026-12-22): tiga langkah berat launch —
 * CORE (core native + repository/audio source), DATABASE (Room), dan
 * PLAYER (mesin ExoPlayer) — TIDAK LAGI berjalan sinkron sebelum /
 * selama komposisi pertama. Komposisi pertama hanya menggambar shell
 * (navigasi bawah + "Memuat…"); langkah-langkah berjalan di
 * `LaunchedEffect` setelah frame pertama, masing-masing di dispatcher
 * yang tepat (CORE di Default, DATABASE di IO, PLAYER di Main karena
 * ExoPlayer butuh main looper) dan masing-masing dibungkus try/catch
 * Throwable sendiri oleh [SafeLaunch], sehingga satu langkah gagal
 * tidak membunuh langkah lain dan tidak membunuh launch. Bila ada
 * langkah gagal, tampil layar/kartu error ramah bahasa Indonesia +
 * tombol "Coba Lagi" (retry langkah itu saja), sementara bagian
 * aplikasi yang langkahnya berhasil tetap tampil: CORE gagal →
 * layar error penuh + navigasi bawah tetap ada; PLAYER gagal →
 * NavGraph tetap tampil dengan repository pemutar terdegradasi
 * ([UnavailablePlayer]: `play()` gagal graceful lewat
 * `playbackError`, bukan crash); DATABASE gagal → kartu error di
 * atas NavGraph (hanya Library/playlist lokal yang terdampak).
 * Bila semua langkah sukses, perilaku SAMA seperti sebelumnya:
 * NavGraph + MiniPlayer + service yang di-start seperti biasa.
 * Service hanya di-start bila langkah PLAYER Ready — bila PLAYER
 * gagal, `PlaybackService.onCreate` akan memanggil `getEngine` yang
 * sama dan melempar yang sama, jadi men-start-nya hanya mengulang
 * crash; pemutaran pertama lewat `onPlaybackStarted` tetap
 * me-start service sendiri bila mesin berhasil dibangun belakangan.
 */
class MainActivity : ComponentActivity() {
    // D5: intent deep link (ACTION_VIEW) yang menunggu diteruskan ke
    // NavController lewat handleDeepLink — navController baru ada di
    // dalam setContent, jadi intent dititipkan di flow ini. Cold start:
    // diisi di onCreate; aplikasi sudah jalan: diisi di onNewIntent
    // (activity singleTop, lihat manifest). Hanya ACTION_VIEW yang
    // disimpan; intent launcher biasa (MAIN) tidak pernah masuk sini.
    private val deepLinkIntent = MutableStateFlow<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            deepLinkIntent.value = intent
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // E4 (2026-12-22): stempel cold start — lihat ColdStartTrace.
        ColdStartTrace.mark("activity_onCreate_start")
        // Splash berbasis tema (worker F3, 2026-12-22; logo final F2
        // oleh H2, 2026-12-22): MainActivity dideklarasikan di manifest
        // dengan Theme.MusicToday.Splash (starting window: latar teal +
        // logo MusicToday). Kembalikan ke tema aplikasi SEBELUM
        // super.onCreate supaya latar splash tidak menetap sebagai latar
        // activity. Splash hilang otomatis saat frame pertama tergambar
        // — tanpa delay buatan, tanpa installSplashScreen (library
        // core-splashscreen belum ada; usulan penambahannya ada di
        // docs/analysis/SPLASH-F3-2026-12-22.md). Sinyal "konten siap"
        // tetap reportFullyDrawn() di HomeScreen (worker D4, TTFD),
        // bukan splash ini (TTID).
        // Fallback H2 (lihat SplashTheme): verifikasi drawable splash
        // bisa dimuat; bila rusak (hilang/korup/strip R8), launch TETAP
        // lanjut dengan tema biasa + peringatan di logcat — bukan crash.
        // Batasnya: starting window digambar sistem sebelum onCreate,
        // jadi kegagalan di tahap itu tidak bisa diselamatkan dari sini;
        // yang dijaga adalah jalur activity setelah onCreate.
        // setTheme(plain) tidak bersyarat: apa pun hasil verifikasi,
        // tema splash tidak boleh menetap sebagai tema activity.
        if (!SplashTheme.splashUsable {
                ResourcesCompat.getDrawable(resources, R.drawable.splash_background, theme)
            }
        ) {
            Log.w("MainActivity", "Resource splash bermasalah — lanjut dengan Theme.MusicToday")
        }
        setTheme(R.style.Theme_MusicToday)
        super.onCreate(savedInstanceState)
        // D5: cold start lewat deep link — intent ACTION_VIEW dititipkan
        // untuk handleDeepLink di setContent (di bawah).
        if (intent?.action == Intent.ACTION_VIEW) {
            deepLinkIntent.value = intent
        }
        // Cold start (COLDSTART-RAM.md §2.2): JANGAN startService di sini.
        // Dulu `startService(PlaybackService)` dipanggil sebelum
        // `setContent`, sehingga `PlaybackService.onCreate` (MediaSession
        // + executor resolve, di main thread) menahan frame pertama.
        // Service sekarang di-start dari `LaunchedEffect` setelah frame
        // pertama diproduksi (lihat di bawah) — penundaan ~1 frame, dan
        // tidak ada perilaku yang berubah: tidak ada yang bisa mengetuk
        // putar sebelum UI tergambar, dan `onPlaybackStarted` di getEngine
        // tetap me-start service sendiri bila putar dimulai lebih dulu.
        setContent {
            val context = LocalContext.current
            // D6 + H3: preferensi tema dibaca SEKALI di sini (D6)
            // dan skema teal H3 dipakai MusicTodayTheme (lihat
            // ui/theme/Theme.kt) — dulu MaterialTheme polos = primer
            // ungu default #6750A4.
            // D6 (dark mode): preferensi dibaca SEKALI di sini (nilai awal
            // flow = nilai tersimpan, jadi tidak ada kilatan tema salah
            // saat restart); perubahan pilihan mengalir lewat flow dan
            // seluruh pohon Compose digambar ulang dengan skema baru.
            val themePreferences = remember { ThemePreferences(context) }
            val themeMode by themePreferences.themeMode.collectAsStateWithLifecycle()
            MusicTodayTheme(
                darkTheme = resolveDarkTheme(themeMode, isSystemInDarkTheme()),
            ) {
                val navController = rememberNavController()
                val app = context.applicationContext as? MusicTodayApp
                val scope = rememberCoroutineScope()
                val nowPlaying = remember { NowPlayingState() }
                // A12 (2026-12-22): bila peluncuran sebelumnya berakhir
                // crash, CrashLog sudah menulis filesDir/crash-logs/
                // last-crash.txt. Tawarkan dialog sekali saat buka
                // berikutnya: bagikan log (Intent share biasa, tanpa
                // kirim otomatis) atau nanti. File SENGAJA dipertahankan
                // setelah dibagikan (bila pengguna membatalkan chooser,
                // log tetap ada) — dialog muncul lagi di peluncuran
                // berikut sampai log dihapus dari Library. "Nanti"
                // = tutup dialog via onDismissRequest.
                var showCrashDialog by remember {
                    mutableStateOf(CrashLog.hasCrashLog(context))
                }
                // D5: deep link — handleDeepLink mencocokkan intent dengan
                // navDeepLink yang didaftarkan di NavGraph (song/album/
                // artist/playlist). Link tak dikenal mengembalikan false
                // dan tidak mengubah apa pun: aplikasi tetap di beranda,
                // bukan crash. Dijalankan sekali per intent (lalu
                // dikosongkan) dan setelah NavHost terkomposisi, supaya
                // navigasi tidak hilang. Navigasi dalam aplikasi tidak
                // berubah: jalur ini hanya aktif untuk intent ACTION_VIEW.
                val pendingDeepLink by deepLinkIntent.collectAsStateWithLifecycle()
                LaunchedEffect(pendingDeepLink) {
                    val deepLink = pendingDeepLink ?: return@LaunchedEffect
                    navController.handleDeepLink(deepLink)
                    deepLinkIntent.value = null
                }
                // Fix Pass 3 item 3: sinyal STATE_ENDED dari ExoPlayer untuk
                // PlayerViewModel (autoplay) — diteruskan ke NavGraph.
                val playbackEnded = remember { MutableSharedFlow<String>(extraBufferCapacity = 1) }
                // SAFE MODE (A11): langkah-langkah berat launch — JANGAN
                // panggil `app.musicRepository` / `PlaybackService
                // .getEngine()` sinkron di komposisi seperti sebelumnya:
                // `getEngine()` di dalam `remember { }` akan melempar
                // saat komposisi bila ExoPlayer gagal dibangun, dan
                // komposisi yang melempar = activity crash. Sebagai
                // gantinya: komposisi pertama hanya menggambar shell,
                // langkah berjalan setelah frame pertama (lihat
                // LaunchedEffect di bawah), dan NavGraph baru dipasang
                // bila repository-nya sudah ada (lihat Scaffold).
                val engineState = remember {
                    mutableStateOf<PlaybackService.PlaybackEngine?>(null)
                }
                val safeLaunch = remember {
                    SafeLaunch(
                        mapOf(
                            LaunchStep.CORE to {
                                withContext(Dispatchers.Default) {
                                    // A2 (maksud diterapkan ulang di atas
                                    // A11): `as?` di atas — bila
                                    // applicationContext bukan MusicTodayApp
                                    // (manifest salah merge / harness tes),
                                    // langkah CORE gagal jujur (layar error
                                    // + "Coba Lagi"), bukan crash cast.
                                    val a = app ?: throw IllegalStateException(
                                        CORE_UNAVAILABLE_MESSAGE,
                                    )
                                    if (!a.buildCore()) {
                                        throw IllegalStateException(
                                            CORE_UNAVAILABLE_MESSAGE,
                                        )
                                    }
                                }
                            },
                            LaunchStep.DATABASE to {
                                withContext(Dispatchers.IO) {
                                    MusicDatabase.getInstance(context)
                                }
                            },
                            LaunchStep.PLAYER to {
                                // Main thread: ExoPlayer memakai main
                                // looper; jangan pindah ke Default/IO.
                                engineState.value =
                                    PlaybackService.getEngine(context)
                            },
                        ),
                    )
                }
                val launchSnapshot by safeLaunch.state.collectAsStateWithLifecycle()
                // Repository pemutar untuk NavGraph/MiniPlayer — null
                // sampai langkah PLAYER selesai (Ready/Failed).
                // Ready → mesin bersama seperti sebelumnya. Failed →
                // repository terdegradasi di atas [UnavailablePlayer]:
                // `play()` gagal graceful (playbackError + Error state
                // di PlayerViewModel), `pause()`/`stop()` no-op — jadi
                // menjelajah/cari tetap jalan walau lagu belum bisa
                // diputar. Dibangun malas saat status jadi Failed
                // (remember ber-kunci): saat itu core SUDAH di-cache
                // langkah CORE, jadi baca `app.audioSource` di sini
                // murah dan tidak memblokir frame pertama.
                val playerStatus = launchSnapshot.status(LaunchStep.PLAYER)
                val degradedPlayerRepository = remember(playerStatus) {
                    if (playerStatus is LaunchStepStatus.Failed) {
                        PlayerRepository(
                            audioSource = app?.audioSource ?: UnavailableAudioSource,
                            player = UnavailablePlayer,
                            retryDelayMillis = 0,
                        )
                    } else {
                        null
                    }
                }
                val playerRepository: PlayerRepository? = when (playerStatus) {
                    LaunchStepStatus.Ready -> engineState.value?.repository
                    is LaunchStepStatus.Failed -> degradedPlayerRepository
                    else -> null
                }
                // Holder polos (bukan Compose state) supaya listener
                // MediaController yang di-remember sekali tetap membaca
                // repository TERBARU — mis. setelah retry PLAYER sukses
                // dan mesin asli menggantikan yang terdegradasi.
                val playerRepoHolder = remember { PlayerRepoHolder() }
                playerRepoHolder.repo = playerRepository
                // Cold start (COLDSTART-RAM.md §2.2) + SAFE MODE (A11):
                // start PlaybackService SETELAH frame pertama DAN setelah
                // langkah launch selesai — dan HANYA bila langkah PLAYER
                // Ready (lihat KDoc kelas soal alasannya). Service tetap
                // started (bukan hanya bound) seperti sebelumnya bila
                // semua langkah sukses.
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    // E4: frame pertama sudah diproduksi — selisih
                    // dengan activity_onCreate_start mencakup langkah
                    // launch SafeLaunch yang berjalan setelahnya.
                    ColdStartTrace.mark("first_frame")
                    safeLaunch.runAll()
                    if (safeLaunch.state.value.status(LaunchStep.PLAYER)
                        is LaunchStepStatus.Ready
                    ) {
                        try {
                            context.startService(
                                Intent(context, PlaybackService::class.java),
                            )
                        } catch (e: Exception) {
                            Log.w(
                                "MainActivity",
                                "startService PlaybackService gagal: ${e.message}",
                            )
                        }
                    }
                }
                // MediaController ke sesi service (WIRING §4.1): kontrol
                // transport MiniPlayer lewat MediaSession. Dibangun saat
                // lagu pertama dibuka (lihat gating di bawah); dilepas
                // saat komposisi hilang. Bila controller belum terhubung
                // (service baru di-start), MiniPlayer memakai
                // repository bersama sebagai fallback — mesinnya sama.
                // A2: SessionToken + MediaController.Builder.buildAsync()
                // sebelumnya tanpa perlindungan di komposisi — kegagalan
                // di sini (mis. ROM menolak sesi) = crash saat lagu
                // pertama dibuka. Keduanya dijaga; bila gagal, controller
                // tetap null dan MiniPlayer memakai repository bersama
                // sebagai fallback — jalur fallback itu sudah ada.
                val sessionToken = remember {
                    runCatching {
                        SessionToken(
                            context,
                            ComponentName(context, PlaybackService::class.java),
                        )
                    }.onFailure { e ->
                        Log.w(
                            "MainActivity",
                            "SessionToken gagal dibuat — MiniPlayer pakai repository: ${e.message}",
                        )
                    }.getOrNull()
                }
                // Cold start (COLDSTART-RAM.md §2.3, P2-1): MediaController
                // hanya dipakai MiniPlayer, dan MiniPlayer hanya tampil
                // bila ada lagu dibuka (`nowPlaying.songId != null`).
                // Jangan bangun controller + IPC bind ke service di
                // komposisi pertama saat pengguna baru membuka Beranda.
                // Saat lagu pertama dibuka, `needsController` jadi true,
                // future dibuat, dan LaunchedEffect di bawah menghubungkan
                // controller seperti sebelumnya. Jalur fallback (controller
                // null → repository bersama) sudah ada, jadi tidak ada
                // perilaku yang berubah.
                val needsController = nowPlaying.songId != null
                val controllerFuture = remember(needsController, sessionToken) {
                    val token = sessionToken
                    if (needsController && token != null) {
                        runCatching {
                            MediaController.Builder(context, token).buildAsync()
                        }.onFailure { e ->
                            Log.w(
                                "MainActivity",
                                "MediaController gagal dibuat — pakai repository: ${e.message}",
                            )
                        }.getOrNull()
                    } else {
                        null
                    }
                }
                var mediaController by remember { mutableStateOf<MediaController?>(null) }
                val controllerListener = remember {
                    object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            nowPlaying.isPlaying = isPlaying
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            // Fix Pass 3 item 3: lagu selesai (STATE_ENDED) —
                            // emit id lagu saat ini ke PlayerViewModel supaya
                            // autoplay maju ke lagu berikut (bukan timer).
                            if (playbackState == Player.STATE_ENDED) {
                                playerRepoHolder.repo?.currentSongId?.let { playbackEnded.tryEmit(it) }
                            }
                        }
                    }
                }
                LaunchedEffect(controllerFuture) {
                    // controllerFuture null = belum ada lagu dibuka; tidak
                    // ada yang perlu dihubungkan.
                    val future = controllerFuture ?: return@LaunchedEffect
                    future.addListener(
                        {
                            try {
                                val controller = future.get()
                                controller.addListener(controllerListener)
                                mediaController = controller
                            } catch (e: Exception) {
                                Log.w(
                                    "MainActivity",
                                    "MediaController gagal terhubung: ${e.message}",
                                )
                            }
                        },
                        ContextCompat.getMainExecutor(context),
                    )
                }
                DisposableEffect(controllerFuture) {
                    onDispose {
                        mediaController?.removeListener(controllerListener)
                        controllerFuture?.let { MediaController.releaseFuture(it) }
                    }
                }
                Scaffold(
                    bottomBar = {
                        Column {
                            val navBackStackEntry by navController.currentBackStackEntryAsState()
                            val route = navBackStackEntry?.destination?.route
                            val onPlayerScreen = route?.startsWith("player/") == true
                            val songId = nowPlaying.songId
                            if (songId != null && !onPlayerScreen) {
                                MiniPlayer(
                                    title = nowPlaying.title,
                                    artist = nowPlaying.artist,
                                    isPlaying = nowPlaying.isPlaying,
                                    onTogglePlayPause = {
                                        try {
                                            val controller = mediaController
                                            // SAFE MODE (A11): repository bisa
                                            // null sebelum langkah PLAYER
                                            // selesai — MiniPlayer hanya tampil
                                            // bila ada lagu dibuka, dan lagu
                                            // hanya bisa dibuka setelah NavGraph
                                            // tampil (repository non-null),
                                            // jadi ini pertahanan saja.
                                            val repo = playerRepository ?: return@MiniPlayer
                                            if (controller != null) {
                                                // Jalur utama: lewat MediaSession.
                                                if (controller.isPlaying) controller.pause()
                                                else controller.play()
                                            } else if (nowPlaying.isPlaying) {
                                                repo.pause()
                                                nowPlaying.isPlaying = false
                                            } else {
                                                // Controller belum terhubung:
                                                // putar ulang dari awal lewat
                                                // mesin bersama (sama seperti
                                                // tombol Putar di PlayerScreen).
                                                // play() blocking (jaringan) →
                                                // di Dispatchers.IO.
                                                nowPlaying.isPlaying = true
                                                scope.launch(Dispatchers.IO) {
                                                    try {
                                                        repo.play(songId)
                                                    } catch (e: Exception) {
                                                        Log.w(
                                                            "MainActivity",
                                                            "MiniPlayer play gagal: ${e.message}",
                                                        )
                                                        // State Compose ditulis dari Main.
                                                        withContext(Dispatchers.Main) {
                                                            nowPlaying.isPlaying = false
                                                        }
                                                    }
                                                }
                                            }
                                        } catch (e: Exception) {
                                            Log.w(
                                                "MainActivity",
                                                "MiniPlayer toggle gagal: ${e.message}",
                                            )
                                        }
                                    },
                                    onClick = {
                                        // C10: launchSingleTop — tap MiniPlayer
                                        // berulang tidak menumpuk player yang sama.
                                        navController.navigate(
                                            Routes.player(songId, nowPlaying.coverUrl),
                                        ) {
                                            launchSingleTop = true
                                        }
                                    },
                                )
                            }
                            BottomNavBar(navController)
                        }
                    },
                ) { padding ->
                    Column(Modifier.padding(padding)) {
                        // SAFE MODE (A11): kartu error per langkah gagal
                        // (kecuali CORE — ia mendapat layar penuh di
                        // bawah). Kartu tampil DI ATAS konten supaya
                        // bagian aplikasi yang berhasil tetap terlihat
                        // dan bisa dipakai; tiap kartu punya tombol
                        // "Coba Lagi" yang mengulang langkah itu saja.
                        for (step in launchSnapshot.failedSteps) {
                            if (step == LaunchStep.CORE) continue
                            SafeModeErrorCard(
                                step = step,
                                message = launchSnapshot.failureMessage(step),
                                onRetry = {
                                    scope.launch { safeLaunch.retry(step) }
                                },
                            )
                        }
                        when (val coreStatus = launchSnapshot.status(LaunchStep.CORE)) {
                            LaunchStepStatus.Pending,
                            LaunchStepStatus.Running -> SafeModeLoading(
                                text = "Memuat MusicToday…",
                                modifier = Modifier.weight(1f),
                            )
                            is LaunchStepStatus.Failed -> SafeModeErrorScreen(
                                message = coreStatus.message,
                                onRetry = {
                                    scope.launch { safeLaunch.retry(LaunchStep.CORE) }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            LaunchStepStatus.Ready -> {
                                val repo = playerRepository
                                if (repo == null) {
                                    // CORE sudah siap, langkah PLAYER
                                    // masih jalan — jeda singkat sebelum
                                    // NavGraph dipasang (ExoPlayer build
                                    // biasanya hitungan ms).
                                    SafeModeLoading(
                                        text = "Menyiapkan pemutar…",
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    MusicTodayNavGraph(
                                        navController = navController,
                                        repository = app?.musicRepository ?: UnavailableMusicRepository,
                                        playerRepository = repo,
                                        nowPlaying = nowPlaying,
                                        playbackEnded = playbackEnded,
                                        themePreferences = themePreferences,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
                // A12: dialog "aplikasi sebelumnya crash" (lihat state
                // showCrashDialog di atas). Hanya tampil bila ada file
                // log dari peluncuran sebelumnya.
                if (showCrashDialog) {
                    AlertDialog(
                        onDismissRequest = { showCrashDialog = false },
                        title = { Text("Aplikasi sebelumnya crash") },
                        text = {
                            Text(
                                "Aplikasi tertutup tiba-tiba saat terakhir dibuka. " +
                                    "Log crash tersimpan di perangkat — berisi info " +
                                    "perangkat dan stack trace, tanpa data pribadi. " +
                                    "Bagikan log ini ke pengembang untuk membantu " +
                                    "perbaikan.",
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    CrashLog.shareCrashLog(context)
                                    showCrashDialog = false
                                },
                            ) { Text("Bagikan log") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCrashDialog = false }) {
                                Text("Nanti")
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Holder polos untuk repository pemutar terbaru (lihat pemakaian di MainActivity). */
private class PlayerRepoHolder {
    var repo: PlayerRepository? = null
}

/**
 * SAFE MODE (A11): [Player] pengganti bila langkah PLAYER gagal
 * dibangun (mis. ExoPlayer melempar saat `Builder.build()`).
 *
 * Kontrak gagal-yang-jujur, mengikuti [UnavailableAudioSource]:
 * - `setMediaUrl`/`play` melempar [IllegalStateException] — sebuah
 *   `Exception` biasa. [PlayerRepository.play] menangkapnya lewat
 *   `playGuarded` (isi `playbackError` berbahasa Indonesia + lempar
 *   lagi), lalu PlayerViewModel menampilkan state Error — bukan crash,
 *   bukan status "memutar" palsu tanpa suara.
 * - `pause()`/`stop()` TIDAK melempar (no-op): keduanya dipanggil
 *   dari jalur cleanup (MiniPlayer, `PlaybackService.onDestroy`,
 *   sleep timer) yang tidak menangkap exception — melempar di sana
 *   justru bisa membunuh launch/activity.
 * - `positionMs()` memakai default interface (0): belum ada yang
 *   diputar, jadi tidak ada posisi.
 */
internal object UnavailablePlayer : com.musictoday.player.Player {
    override fun setMediaUrl(url: String): Unit =
        throw IllegalStateException(PLAYER_UNAVAILABLE_MESSAGE)

    override fun play(): Unit =
        throw IllegalStateException(PLAYER_UNAVAILABLE_MESSAGE)

    override fun pause() {
        // Tidak ada yang sedang diputar.
    }

    override fun stop() {
        // Tidak ada yang dihentikan.
    }
}

/** Pesan pemutar-tidak-tersedia (bahasa Indonesia, tampil ke pengguna). */
internal const val PLAYER_UNAVAILABLE_MESSAGE =
    "Pemutar audio tidak tersedia di perangkat ini. Coba lagi nanti."

/** Penjelasan ramah per langkah launch yang gagal (bahasa Indonesia). */
private fun LaunchStep.friendlyExplanation(): String = when (this) {
    LaunchStep.CORE ->
        "Mesin musik tidak bisa dimuat di perangkat ini. " +
            "Musik, pencarian, dan pemutaran belum tersedia."
    LaunchStep.DATABASE ->
        "Database lokal (favorit, riwayat, dan playlist) tidak bisa " +
            "dibuka. Musik online tetap bisa dipakai."
    LaunchStep.PLAYER ->
        "Pemutar audio tidak bisa disiapkan. Menjelajah tetap bisa; " +
            "lagu belum bisa diputar sampai pemutar berhasil disiapkan."
}

/**
 * SAFE MODE (A11): kartu error satu langkah launch yang gagal.
 * Tampil DI ATAS konten (bukan menggantikannya) supaya bagian
 * aplikasi yang langkahnya berhasil tetap terlihat dan bisa dipakai.
 * Tombol "Coba Lagi" mengulang langkah itu saja.
 */
@Composable
private fun SafeModeErrorCard(
    step: LaunchStep,
    message: String?,
    onRetry: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = step.friendlyExplanation(),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Button(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) {
                Text("Coba Lagi")
            }
        }
    }
}

/**
 * SAFE MODE (A11): layar error penuh bila langkah CORE gagal — tanpa
 * core tidak ada data musik yang bisa ditampilkan, jadi NavGraph
 * diganti layar ini (navigasi bawah tetap tampil). Tombol "Coba Lagi"
 * mengulang langkah CORE saja.
 */
@Composable
private fun SafeModeErrorScreen(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "MusicToday belum bisa memuat musik",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = "Mesin musik tidak bisa dimuat di perangkat ini. " +
                "Coba tutup lalu buka lagi aplikasi — atau ketuk " +
                "tombol di bawah untuk mencoba lagi.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        // Detail teknis (mis. "dlopen failed…") hanya bila pesannya
        // bukan pesan standar — jangan tampilkan kalimat yang sama
        // dua kali.
        if (message.isNotBlank() && message != CORE_UNAVAILABLE_MESSAGE) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Button(onClick = onRetry, modifier = Modifier.padding(top = 16.dp)) {
            Text("Coba Lagi")
        }
    }
}

/** SAFE MODE (A11): placeholder ringan selama langkah launch masih jalan (frame pertama sudah tergambar). */
@Composable
private fun SafeModeLoading(text: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Bar navigasi bawah minimal: Beranda, Cari, Library, Mood, dan Pengaturan (tanpa ikon, tanpa dependensi baru). */
@Composable
private fun BottomNavBar(navController: androidx.navigation.NavHostController) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    Surface {
        Row(Modifier.fillMaxWidth()) {
            BottomNavItem(
                label = "Beranda",
                selected = currentDestination?.hierarchy?.any { it.route == Routes.HOME } == true,
                onClick = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
            BottomNavItem(
                label = "Cari",
                selected = currentDestination?.hierarchy?.any { it.route == Routes.SEARCH } == true,
                onClick = {
                    navController.navigate(Routes.SEARCH) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
            BottomNavItem(
                label = "Library",
                selected = currentDestination?.hierarchy?.any { it.route == Routes.LIBRARY } == true,
                onClick = {
                    navController.navigate(Routes.LIBRARY) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
            // C10: tab Mood — rute "moods" sudah didaftarkan di NavGraph;
            // pola sama dengan tab lain (popUpTo + saveState/restoreState).
            BottomNavItem(
                label = "Mood",
                selected = currentDestination?.hierarchy?.any { it.route == Routes.MOODS } == true,
                onClick = {
                    navController.navigate(Routes.MOODS) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
            // D3 + D6: tab Pengaturan — rute "settings" di NavGraph;
            // rumah bagi info aplikasi + hapus cache (D3) dan pilihan
            // tema (D6). Pola sama dengan tab lain.
            BottomNavItem(
                label = "Pengaturan",
                selected = currentDestination?.hierarchy?.any { it.route == Routes.SETTINGS } == true,
                onClick = {
                    navController.navigate(Routes.SETTINGS) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BottomNavItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.weight(1f),
    ) {
        Text(
            text = label,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}
