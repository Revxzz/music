package com.musictoday

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.musictoday.player.PlaybackService
import com.musictoday.ui.navigation.MusicTodayNavGraph
import com.musictoday.ui.navigation.Routes
import com.musictoday.ui.player.MiniPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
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
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Splash berbasis tema (worker F3, 2026-12-22): MainActivity
        // dideklarasikan di manifest dengan Theme.MusicToday.Splash
        // (starting window teal + play putih). Kembalikan ke tema
        // aplikasi SEBELUM super.onCreate supaya latar splash tidak
        // menetap sebagai latar activity. Splash hilang otomatis saat
        // frame pertama tergambar — tanpa delay buatan, tanpa
        // installSplashScreen (library core-splashscreen belum ada;
        // usulan penambahannya ada di
        // docs/analysis/SPLASH-F3-2026-12-22.md). Sinyal "konten siap"
        // tetap reportFullyDrawn() di HomeScreen (worker D4, TTFD),
        // bukan splash ini (TTID).
        setTheme(R.style.Theme_MusicToday)
        super.onCreate(savedInstanceState)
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
            MaterialTheme {
                val context = LocalContext.current
                val navController = rememberNavController()
                val app = context.applicationContext as MusicTodayApp
                val repository = app.musicRepository
                // SATU mesin playback bersama (milik PlaybackService).
                val playerRepository = remember {
                    PlaybackService.getEngine(context).repository
                }
                val nowPlaying = remember { NowPlayingState() }
                // Fix Pass 3 item 3: sinyal STATE_ENDED dari ExoPlayer untuk
                // PlayerViewModel (autoplay) — diteruskan ke NavGraph.
                val playbackEnded = remember { MutableSharedFlow<String>(extraBufferCapacity = 1) }
                val scope = rememberCoroutineScope()
                // Cold start (COLDSTART-RAM.md §2.2): start PlaybackService
                // SETELAH frame pertama. `withFrameNanos` menunggu satu
                // frame diproduksi, jadi `PlaybackService.onCreate`
                // (MediaSession.Builder.build + executor resolve, main
                // thread) tidak lagi berada di jalur TTID. Service tetap
                // started (bukan hanya bound) seperti sebelumnya.
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    context.startService(Intent(context, PlaybackService::class.java))
                }
                // MediaController ke sesi service (WIRING §4.1): kontrol
                // transport MiniPlayer lewat MediaSession. Dibangun saat
                // lagu pertama dibuka (lihat gating di bawah); dilepas
                // saat komposisi hilang. Bila controller belum terhubung
                // (service baru di-start), MiniPlayer memakai
                // repository bersama sebagai fallback — mesinnya sama.
                val sessionToken = remember {
                    SessionToken(
                        context,
                        ComponentName(context, PlaybackService::class.java),
                    )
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
                val controllerFuture = remember(needsController) {
                    if (needsController) {
                        MediaController.Builder(context, sessionToken).buildAsync()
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
                                playerRepository.currentSongId?.let { playbackEnded.tryEmit(it) }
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
                                        val controller = mediaController
                                        if (controller != null) {
                                            // Jalur utama: lewat MediaSession.
                                            if (controller.isPlaying) controller.pause()
                                            else controller.play()
                                        } else if (nowPlaying.isPlaying) {
                                            playerRepository.pause()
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
                                                    playerRepository.play(songId)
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
                    MusicTodayNavGraph(
                        navController = navController,
                        repository = repository,
                        playerRepository = playerRepository,
                        nowPlaying = nowPlaying,
                        playbackEnded = playbackEnded,
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        }
    }
}

/** Bar navigasi bawah minimal: Beranda, Cari, Library, dan Mood (tanpa ikon, tanpa dependensi baru). */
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
