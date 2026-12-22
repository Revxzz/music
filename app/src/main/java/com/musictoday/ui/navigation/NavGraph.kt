package com.musictoday.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.musictoday.NowPlayingState
import kotlinx.coroutines.flow.Flow
import com.musictoday.data.MusicRepository
import com.musictoday.data.local.LibraryRepository
import com.musictoday.data.local.MusicDatabase
import com.musictoday.data.smallThumbnail
import com.musictoday.player.PlayerRepository
import com.musictoday.ui.detail.AlbumScreen
import com.musictoday.ui.detail.AlbumViewModel
import com.musictoday.ui.detail.ArtistScreen
import com.musictoday.ui.detail.ArtistViewModel
import com.musictoday.ui.detail.LocalPlaylistScreen
import com.musictoday.ui.detail.LocalPlaylistViewModel
import com.musictoday.ui.detail.MoodsScreen
import com.musictoday.ui.detail.MoodsViewModel
import com.musictoday.ui.detail.PlaylistScreen
import com.musictoday.ui.detail.PlaylistViewModel
import com.musictoday.ui.home.HomeScreen
import com.musictoday.ui.home.HomeViewModel
import com.musictoday.ui.library.AddToPlaylistViewModel
import com.musictoday.ui.library.AddToPlaylistViewModelFactory
import com.musictoday.ui.library.LibraryScreen
import com.musictoday.ui.library.LibraryViewModel
import com.musictoday.ui.library.LibraryViewModelFactory
import com.musictoday.ui.player.LyricsScreen
import com.musictoday.ui.player.LyricsViewModel
import com.musictoday.ui.player.LyricsViewModelFactory
import com.musictoday.ui.player.PlayerScreen
import com.musictoday.ui.player.PlayerViewModel
import com.musictoday.ui.player.PlayerViewModelFactory
import com.musictoday.ui.player.QueueTrack
import com.musictoday.ui.player.isSongItem
import com.musictoday.ui.player.toQueueTrack
import com.musictoday.ui.settings.SettingsScreen
import com.musictoday.ui.settings.SettingsViewModel
import com.musictoday.ui.theme.ThemePreferences
import com.musictoday.ui.search.SearchScreen
import com.musictoday.ui.search.SearchViewModel
import com.musictoday.ui.settings.RealCacheCleaner
import com.musictoday.ui.settings.SettingsScreen
import com.musictoday.ui.settings.SettingsViewModel
import com.musictoday.ui.settings.readAppInfo
import uniffi.musictoday_core.MusicItem

/**
 * Graf navigasi (Task 5A, wiring agen #9).
 *
 * Semua rute terhubung ke layar asli (5B/5C); tidak ada lagi
 * PlaceholderScreen. Argumen id diteruskan ke ViewModel tiap layar;
 * tombol "← Kembali" (dan back sistem) memanggil popBackStack.
 *
 * Catatan wiring yang masih terbuka (lihat docs/analysis/WIRING-REVIEW.md):
 * - Lirik menerima positionMs = 0: PlayerViewModel tidak mengekspos posisi
 *   playback, jadi highlight baris aktif belum bergerak.
 * - Tap lagu di section artis (ArtistScreen) belum mengisi antrean:
 *   ArtistScreen memakai [navigateToItem] lama yang hanya membawa id —
 *   antrean F3 hanya terisi dari Home/Search/Library/Album/Playlist.
 *
 * Fix Pass 2 (F3/UX-07/N9): tap lagu mengisi antrean lewat
 * [PendingQueueState] yang dibaca PlayerViewModel saat layar player
 * dibuat (initialQueue + autoplay) — jadi tap = antrean terisi + lagu
 * langsung diputar, dan metadata daftar dipakai supaya satu pemutaran
 * hanya memanggil audio() sekali.
 *
 * C10 (sapu bug navigasi): songId di-encode di Routes.player()/lyrics()
 * (B1-16 melewatkan keduanya); navigateToItem/onPlaySong/MiniPlayer
 * memakai launchSingleTop anti-duplikat; rute "moods" didaftarkan —
 * MoodsScreen sudah jadi sejak Task 5B tapi tak punya rute (layar mati).
 */
object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val LIBRARY = "library"
    const val ARTIST = "artist/{id}"
    const val ALBUM = "album/{id}"
    const val PLAYLIST = "playlist/{id}"
    const val LOCAL_PLAYLIST = "local-playlist/{id}"
    const val PLAYER = "player/{songId}?coverUrl={coverUrl}"
    const val LYRICS = "lyrics/{songId}?artist={artist}&title={title}"
    const val MOODS = "moods"
    /** D3 + D6: layar Pengaturan — info aplikasi + hapus cache (D3),
     * pilihan tema gelap/terang/ikuti sistem (D6). */
    const val SETTINGS = "settings"

    // BUG-SWEEP-B1 butir 16: id di-encode seperti coverUrl/artis/judul —
    // id yang mengandung '/' atau karakter rute lain akan memecah rute
    // bila mentah. Untuk id YouTube biasa (alphanumerik + '_'/'-')
    // encode adalah no-op, jadi rute yang sudah ada tidak berubah.
    fun artist(id: String) = "artist/${Uri.encode(id)}"
    fun album(id: String) = "album/${Uri.encode(id)}"
    fun playlist(id: String) = "playlist/${Uri.encode(id)}"

    /** Playlist lokal (Room, id Long) — rute terpisah dari playlist remote. */
    fun localPlaylist(id: Long) = "local-playlist/$id"

    // C10: songId di-encode juga — B1-16 hanya memperbaiki artist/album/
    // playlist, player()/lyrics() masih memakai songId mentah di segmen
    // path, jadi id yang mengandung '/' (mis. id gabungan/legacy) memecah
    // rute. NavHost men-decode argumen path, jadi ViewModel tetap menerima
    // id mentah; untuk id YouTube biasa encode adalah no-op.
    /** coverUrl di-encode: URL cover mengandung '?', '&', '=' yang akan memecah query bila mentah. */
    fun player(songId: String, coverUrl: String? = null): String =
        "player/${Uri.encode(songId)}" + if (coverUrl != null) "?coverUrl=${Uri.encode(coverUrl)}" else ""

    /** Artis/judul di-encode: bisa mengandung '/', '&', spasi. */
    fun lyrics(songId: String, artist: String = "", title: String = ""): String =
        "lyrics/${Uri.encode(songId)}?artist=${Uri.encode(artist)}&title=${Uri.encode(title)}"
}

/** Rute tujuan untuk satu item, murni (bisa dites tanpa NavController). */
fun routeForItem(item: MusicItem): String = when (item.itemType) {
    "artist" -> Routes.artist(item.id)
    "album" -> Routes.album(item.id)
    "playlist" -> Routes.playlist(item.id)
    else -> Routes.player(item.id, item.smallThumbnail()?.url)
}

/**
 * Arahkan item ke rute yang sesuai tipenya; lagu (dan tipe tak dikenal)
 * masuk ke player. [onSongOpened] dipanggil untuk lagu agar pemutar mini
 * di MainActivity tahu lagu apa yang dibuka.
 */
fun navigateToItem(
    navController: NavHostController,
    item: MusicItem,
    onSongOpened: (MusicItem) -> Unit = {},
) {
    if (item.itemType != "artist" && item.itemType != "album" && item.itemType != "playlist") {
        onSongOpened(item)
    }
    // C10: launchSingleTop — tap ganda cepat pada item yang sama (atau
    // tap ulang item yang sudah terbuka) tidak lagi menumpuk dua destinasi
    // identik di back stack; back tidak menampilkan layar yang sama 2x.
    navController.navigate(routeForItem(item)) {
        launchSingleTop = true
    }
}

/**
 * Antrean yang menunggu dimuat PlayerViewModel saat layar player dibuka
 * (F3). NavGraph tidak bisa memanggil `PlayerViewModel.setQueue` sebelum
 * navigasi — ViewModel-nya baru ada di destinasi player — jadi daftar
 * yang ditap dititipkan di sini, lalu destinasi player mengambilnya
 * sekali lewat [take] dan meneruskannya ke factory ViewModel.
 */
class PendingQueueState {
    private var tracks: List<QueueTrack> = emptyList()
    private var startIndex: Int = 0

    fun set(tracks: List<QueueTrack>, startIndex: Int) {
        this.tracks = tracks
        this.startIndex = startIndex
    }

    /** Ambil antrean titipan sekali; pemanggilan berikutnya kosong. */
    fun take(): Pair<List<QueueTrack>, Int> {
        val taken = tracks to startIndex
        tracks = emptyList()
        startIndex = 0
        return taken
    }
}

/** Tombol kembali gaya layar detail (konsisten dengan Artist/Album/PlaylistScreen). */
@Composable
private fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onBack, modifier = modifier.padding(start = 8.dp, top = 8.dp)) {
        Text("← Kembali")
    }
}

@Composable
fun MusicTodayNavGraph(
    navController: NavHostController,
    repository: MusicRepository,
    playerRepository: PlayerRepository,
    nowPlaying: NowPlayingState,
    /** Fix Pass 3 item 3: sinyal STATE_ENDED dari MainActivity untuk PlayerViewModel. */
    playbackEnded: Flow<String>? = null,
    /** D6: preferensi tema (dipakai layar Pengaturan); dibuat sekali di MainActivity. */
    themePreferences: ThemePreferences,
    modifier: Modifier = Modifier,
) {
    // popBackStack() mengembalikan Boolean; onBack disimpan sebagai
    // () -> Unit supaya bisa diteruskan ke layar yang menunggu callback
    // Unit (tanpa anotasi tipe, val ini terinferensi () -> Boolean dan
    // Kotlin menolak meneruskannya ke parameter () -> Unit — 5 error
    // compileDebugKotlin di run CI 50809564238).
    val onBack: () -> Unit = { navController.popBackStack() }
    val onSongOpened: (MusicItem) -> Unit = { item ->
        nowPlaying.open(
            songId = item.id,
            title = item.title,
            artist = item.artists.joinToString(", ") { it.name },
            coverUrl = item.smallThumbnail()?.url,
        )
    }
    // F3 + UX-07: titipkan antrean (daftar yang ditap) untuk PlayerViewModel,
    // buka MiniPlayer dengan metadata lagu, lalu navigasi ke player.
    // PlayerViewModel mengisi antrean + langsung memutar (autoplay).
    val pendingQueue = remember { PendingQueueState() }
    val onPlaySong: (List<QueueTrack>, Int) -> Unit = { tracks, index ->
        val track = tracks.getOrNull(index)
        if (track != null) {
            pendingQueue.set(tracks, index)
            nowPlaying.open(
                songId = track.id,
                title = track.title,
                artist = track.artist,
                coverUrl = track.coverUrl,
            )
            // C10: launchSingleTop — tap ganda cepat pada lagu yang sama
            // tidak menumpuk dua player identik; lagu berbeda tetap
            // membuka destinasi baru (rute berbeda) seperti sebelumnya.
            navController.navigate(Routes.player(track.id, track.coverUrl)) {
                launchSingleTop = true
            }
        }
    }
    /** Tap lagu dari Home/Search: antrean = lagu-lagu daftar itu; tap item lain = rute detail. */
    val onSongFromList: (MusicItem, List<QueueTrack>) -> Unit = { item, queue ->
        if (isSongItem(item)) {
            val index = queue.indexOfFirst { it.id == item.id }
            if (index >= 0) onPlaySong(queue, index)
            else onPlaySong(listOf(item.toQueueTrack()), 0)
        } else {
            navigateToItem(navController, item, onSongOpened)
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        modifier = modifier,
    ) {
        composable(Routes.HOME) {
            val viewModel: HomeViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { HomeViewModel(repository) }
                },
            )
            HomeScreen(
                viewModel = viewModel,
                onItemClick = onSongFromList,
            )
        }
        composable(Routes.SEARCH) {
            val viewModel: SearchViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { SearchViewModel(repository) }
                },
            )
            // D1: dialog "Tambah ke playlist" di baris lagu hasil cari.
            // Nama lengkap: `val viewModel` di atas membayangi fungsi
            // viewModel() yang diimpor.
            val context = LocalContext.current
            val libraryRepository = remember(context) {
                LibraryRepository(MusicDatabase.getInstance(context))
            }
            val addToPlaylistViewModel: AddToPlaylistViewModel =
                androidx.lifecycle.viewmodel.compose.viewModel(
                    factory = AddToPlaylistViewModelFactory(libraryRepository),
                )
            SearchScreen(
                viewModel = viewModel,
                onItemClick = onSongFromList,
                addToPlaylistViewModel = addToPlaylistViewModel,
            )
        }
        composable(Routes.LIBRARY) {
            val context = LocalContext.current
            val libraryRepository = remember(context) {
                LibraryRepository(MusicDatabase.getInstance(context))
            }
            val viewModel: LibraryViewModel = viewModel(
                factory = LibraryViewModelFactory(libraryRepository),
            )
            // D1: dialog "Tambah ke playlist" / "Buat playlist" di Library.
            // Nama lengkap: `val viewModel` di atas membayangi fungsi
            // viewModel() yang diimpor.
            val addToPlaylistViewModel: AddToPlaylistViewModel =
                androidx.lifecycle.viewmodel.compose.viewModel(
                    factory = AddToPlaylistViewModelFactory(libraryRepository),
                )
            LibraryScreen(
                viewModel = viewModel,
                onSongClick = onPlaySong,
                // C8: sebelumnya tidak diteruskan (default {}) sehingga tap
                // playlist lokal mati total — kini buka detail lokal.
                onPlaylistClick = { id -> navController.navigate(Routes.localPlaylist(id)) },
                addToPlaylistViewModel = addToPlaylistViewModel,
            )
        }
        composable(
            route = Routes.ARTIST,
            // BUG-SWEEP-B1 butir 16: navArgument eksplisit seperti
            // PLAYER/LYRICS (sebelumnya hanya dua rute itu yang punya).
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
            // D5: deep link musictoday://artist/<id> -> layar ini.
            deepLinks = listOf(navDeepLink { uriPattern = "musictoday://artist/{id}" }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id").orEmpty()
            val viewModel: ArtistViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { ArtistViewModel(repository, id) }
                },
            )
            ArtistScreen(
                viewModel = viewModel,
                onItemClick = onSongFromList,
                onBack = onBack,
            )
        }
        composable(
            route = Routes.ALBUM,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
            // D5: deep link musictoday://album/<id> -> layar ini.
            deepLinks = listOf(navDeepLink { uriPattern = "musictoday://album/{id}" }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id").orEmpty()
            val viewModel: AlbumViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { AlbumViewModel(repository, id) }
                },
            )
            AlbumScreen(
                viewModel = viewModel,
                onPlaySong = onPlaySong,
                onBack = onBack,
            )
        }
        composable(
            route = Routes.PLAYLIST,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
            // D5: deep link musictoday://playlist/<id> -> layar ini.
            deepLinks = listOf(navDeepLink { uriPattern = "musictoday://playlist/{id}" }),
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id").orEmpty()
            val viewModel: PlaylistViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { PlaylistViewModel(repository, id) }
                },
            )
            PlaylistScreen(
                viewModel = viewModel,
                onPlaySong = onPlaySong,
                onBack = onBack,
            )
        }
        composable(
            route = Routes.LOCAL_PLAYLIST,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { backStackEntry ->
            val context = LocalContext.current
            val libraryRepository = remember(context) {
                LibraryRepository(MusicDatabase.getInstance(context))
            }
            val id = backStackEntry.arguments?.getLong("id") ?: -1L
            val viewModel: LocalPlaylistViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { LocalPlaylistViewModel(libraryRepository, id) }
                },
            )
            LocalPlaylistScreen(
                viewModel = viewModel,
                onPlaySong = onPlaySong,
                onBack = onBack,
                // Setelah hapus: Library di bawah memakai ViewModel lama
                // (tidak refresh saat kembali), jadi buat ulang destinasi
                // Library supaya daftar termuat segar tanpa playlist itu.
                onDeleted = {
                    navController.navigate(Routes.LIBRARY) {
                        popUpTo(Routes.LIBRARY) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.MOODS) {
            // C10: MoodsScreen + MoodsViewModel sudah jadi sejak Task 5B
            // (beserta tesnya) tapi TIDAK PERNAH punya rute — layar mati
            // yang tak bisa dicapai dari mana pun. Didaftarkan di sini dan
            // diberi tab di BottomNavBar (MainActivity).
            val viewModel: MoodsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { MoodsViewModel(repository) }
                },
            )
            MoodsScreen(
                viewModel = viewModel,
                // Section mood tidak membawa daftar antrean ke callback
                // (hanya MusicItem), jadi tap lagu memakai navigateToItem:
                // lagu tetap diputar (autoplay via songId, antrean kosong),
                // hanya tanpa antrean daftar/next seperti Home/Search.
                onItemClick = { item -> navigateToItem(navController, item, onSongOpened) },
                onBack = onBack,
            )
        }
        composable(Routes.SETTINGS) {
            // D3 + D6: layar Pengaturan — info aplikasi (nama, versi) +
            // hapus cache (Coil + cache file Rust) + pilihan tema
            // (gelap/terang/ikuti sistem). RealCacheCleaner memakai
            // applicationContext supaya tidak menahan Activity. Info
            // aplikasi dibaca dari PackageManager saat destinasi dibuat;
            // themePreferences dibuat sekali di MainActivity.
            val context = LocalContext.current
            val viewModel: SettingsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        SettingsViewModel(
                            cacheCleaner = RealCacheCleaner(context.applicationContext),
                            appInfo = readAppInfo(context),
                            themePreferences = themePreferences,
                        )
                    }
                },
            )
            SettingsScreen(
                viewModel = viewModel,
                onBack = onBack,
            )
        }
        composable(
            route = Routes.PLAYER,
            arguments = listOf(
                navArgument("songId") { type = NavType.StringType },
                navArgument("coverUrl") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
            // D5: deep link musictoday://song/<id> -> layar ini (autoplay,
            // seperti tap lagu; antrean kosong seperti tap dari Moods).
            deepLinks = listOf(navDeepLink { uriPattern = "musictoday://song/{songId}" }),
        ) { backStackEntry ->
            val songId = backStackEntry.arguments?.getString("songId").orEmpty()
            val coverUrl = backStackEntry.arguments?.getString("coverUrl")
            // F3 + UX-07: antrean titipan dari daftar yang ditap (sekali
            // ambil) + autoplay — tap lagu langsung memutar.
            val (initialQueue, initialQueueIndex) = pendingQueue.take()
            val viewModel: PlayerViewModel = viewModel(
                factory = PlayerViewModelFactory(
                    songId,
                    repository,
                    playerRepository,
                    coverUrl,
                    autoplay = true,
                    initialQueue = initialQueue,
                    initialQueueIndex = initialQueueIndex,
                    playbackEnded = playbackEnded,
                ),
            )
            // Cerminkan status player ke MiniPlayer (judul/artis/isPlaying).
            val playerState by viewModel.uiState.collectAsStateWithLifecycle()
            LaunchedEffect(playerState.songId, playerState.title, playerState.isPlaying) {
                nowPlaying.syncFromPlayer(
                    songId = playerState.songId,
                    title = playerState.title,
                    artist = playerState.artist,
                    isPlaying = playerState.isPlaying,
                )
            }
            Column(Modifier.fillMaxSize()) {
                BackButton(onBack = onBack)
                // D1: dialog "Tambah ke playlist" untuk lagu yang diputar.
                // Nama lengkap: `val viewModel` di atas membayangi fungsi
                // viewModel() yang diimpor.
                val context = LocalContext.current
                val libraryRepository = remember(context) {
                    LibraryRepository(MusicDatabase.getInstance(context))
                }
                val addToPlaylistViewModel: AddToPlaylistViewModel =
                    androidx.lifecycle.viewmodel.compose.viewModel(
                        factory = AddToPlaylistViewModelFactory(libraryRepository),
                    )
                PlayerScreen(
                    viewModel = viewModel,
                    // Berikutnya/Sebelumnya memakai antrean repository yang
                    // diisi dari daftar yang ditap (F3, lihat header file).
                    onShowLyrics = {
                        val s = viewModel.uiState.value
                        // Guard: songId default "" tidak cocok dengan pola
                        // lyrics/{songId} — navigasi tanpa guard melempar
                        // IllegalArgumentException di runtime.
                        if (s.songId.isNotBlank()) {
                            navController.navigate(Routes.lyrics(s.songId, s.artist, s.title))
                        }
                    },
                    addToPlaylistViewModel = addToPlaylistViewModel,
                )
            }
        }
        composable(
            route = Routes.LYRICS,
            arguments = listOf(
                navArgument("songId") { type = NavType.StringType },
                navArgument("artist") { type = NavType.StringType; defaultValue = "" },
                navArgument("title") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { backStackEntry ->
            val args = backStackEntry.arguments
            val viewModel: LyricsViewModel = viewModel(
                factory = LyricsViewModelFactory(
                    songId = args?.getString("songId").orEmpty(),
                    artist = args?.getString("artist").orEmpty(),
                    title = args?.getString("title").orEmpty(),
                    repository = repository,
                ),
            )
            Column(Modifier.fillMaxSize()) {
                BackButton(onBack = onBack)
                // positionMs = 0: tidak ada sumber posisi playback (lihat header file).
                LyricsScreen(viewModel = viewModel)
            }
        }
    }
}
