package com.musictoday.ui.navigation

import android.net.Uri

/**
 * Deep link (D5): aplikasi bisa dibuka lewat link ke lagu/album/artis/
 * playlist dengan skema sendiri `musictoday://`.
 *
 * Bentuk yang dikenali:
 * - musictoday://song/<id>     -> layar player lagu itu (autoplay)
 * - musictoday://album/<id>    -> layar detail album
 * - musictoday://artist/<id>   -> layar detail artis
 * - musictoday://playlist/<id> -> layar detail playlist
 *
 * Link lain (skema/host lain, host dikenal tanpa id, id kosong) ->
 * [DeepLinkTarget.Unknown] dan pemanggil mengarahkan ke beranda, bukan
 * crash. Parsing murni (tanpa NavController) supaya bisa dites unit.
 * Id di-decode oleh Uri lalu di-encode lagi oleh Routes.*, jadi id yang
 * mengandung '/' tidak memecah rute (pola yang sama seperti C10).
 */
sealed interface DeepLinkTarget {
    data class Song(val id: String) : DeepLinkTarget
    data class Album(val id: String) : DeepLinkTarget
    data class Artist(val id: String) : DeepLinkTarget
    data class Playlist(val id: String) : DeepLinkTarget
    data object Unknown : DeepLinkTarget
}

fun parseDeepLink(uri: Uri?): DeepLinkTarget {
    if (uri == null) return DeepLinkTarget.Unknown
    if (!uri.scheme.equals("musictoday", ignoreCase = true)) return DeepLinkTarget.Unknown
    val id = uri.pathSegments.firstOrNull().orEmpty()
    if (id.isBlank()) return DeepLinkTarget.Unknown
    return when (uri.host?.lowercase()) {
        "song" -> DeepLinkTarget.Song(id)
        "album" -> DeepLinkTarget.Album(id)
        "artist" -> DeepLinkTarget.Artist(id)
        "playlist" -> DeepLinkTarget.Playlist(id)
        else -> DeepLinkTarget.Unknown
    }
}

/** Rute NavGraph untuk satu target deep link; Unknown -> beranda. */
fun routeForDeepLink(target: DeepLinkTarget): String = when (target) {
    is DeepLinkTarget.Song -> Routes.player(target.id)
    is DeepLinkTarget.Album -> Routes.album(target.id)
    is DeepLinkTarget.Artist -> Routes.artist(target.id)
    is DeepLinkTarget.Playlist -> Routes.playlist(target.id)
    DeepLinkTarget.Unknown -> Routes.HOME
}

/** Rute NavGraph untuk satu URI deep link; link tak dikenal -> beranda. */
fun deepLinkRoute(uri: Uri?): String = routeForDeepLink(parseDeepLink(uri))
