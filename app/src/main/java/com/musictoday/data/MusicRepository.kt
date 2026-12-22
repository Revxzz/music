package com.musictoday.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.musictoday_core.AlbumDetail as BridgeAlbumDetail
import uniffi.musictoday_core.ArtistDetail as BridgeArtistDetail
import uniffi.musictoday_core.HomeResponse
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.PlaylistDetail as BridgePlaylistDetail
import uniffi.musictoday_core.SearchResponse
import uniffi.musictoday_core.SongStream
import uniffi.musictoday_core.Thumbnail

/**
 * Kontrak data untuk UI (Task 5). ViewModel hanya bergantung pada interface
 * ini — bukan langsung pada jembatan UniFFI — supaya bisa dites dengan fake.
 *
 * Tipe `MusicItem` / `HomeResponse` / `SearchResponse` / `SongStream` adalah
 * Record UniFFI dari `core/src/bridge.rs`. Tipe detail Kotlin di bawah
 * ([AlbumDetail], [ArtistDetail], [PlaylistDetail], [MoodItem]) adalah model
 * lapisan UI — bentuknya disederhanakan dari Record bridge (mis. `year`
 * jadi `Int?`, `trackCount` jadi `Int`, artis jadi `List<String>`); pemetaan
 * dari Record bridge dilakukan di [RustMusicRepository].
 *
 * Thumbnail: UI WAJIB memakai [MusicItem.smallThumbnail] (w60/w120) —
 * rencana Review Focus melarang thumbnail besar di HP kentang.
 */

/** Satu baris lirik sinkron (hasil parse LRC `[mm:ss.xx] teks`). */
data class LyricsLine(val timeMs: Long, val text: String)

/**
 * Parser lirik biasa (tidak sinkron) lapisan data: teks polos dipecah per
 * baris, baris kosong/whitespace-only dibuang, tiap baris jadi
 * [LyricsLine] dengan `timeMs = 0` (waktu tidak diketahui). Urutan file
 * dipertahankan. Dipakai sebagai fallback bila `syncedLyrics` kosong atau
 * tidak menghasilkan satu pun baris LRC (lihat [resolveLyrics]).
 *
 * Baris dipertahankan verbatim selain trim — termasuk header section
 * seperti `[Chorus]` bila memang tertulis di lirik biasa — karena di sini
 * teksnya adalah isi lirik, bukan tag waktu.
 */
fun parsePlainLyrics(raw: String): List<LyricsLine> =
    raw.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { LyricsLine(0L, it) }

/**
 * Aturan resolusi lirik (N4): `syncedLyrics` menang bila menghasilkan
 * minimal satu baris LRC; bila kosong ATAU hanya berisi metadata/baris
 * tanpa tag waktu (hasil [parseLrc] kosong), pakai `plainLyrics` sebagai
 * fallback tidak sinkron. Bila keduanya kosong → list kosong, dan UI
 * menampilkan "lirik tidak tersedia" (bukan error).
 */
fun resolveLyrics(syncedLyrics: String?, plainLyrics: String): List<LyricsLine> {
    val synced = parseLrc(syncedLyrics.orEmpty())
    if (synced.isNotEmpty()) return synced
    return parsePlainLyrics(plainLyrics)
}

/**
 * Parser LRC kanonis (lapisan data). Aturan: tag `[mm:ss.xx]`, multi-tag
 * per baris, fraksi 1/2/3 digit, tag metadata & detik ≥ 60 dilewati, hasil
 * terurut. Dipakai [RustMusicRepository.lyrics]; `ui.player.parseLrc`
 * mendelegasikan ke sini agar tidak ada dua parser yang bisa divergen.
 */
fun parseLrc(raw: String): List<LyricsLine> {
    val tagRegex = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?\]""")
    val out = mutableListOf<LyricsLine>()
    for (rawLine in raw.lines()) {
        val line = rawLine.trim()
        var end = 0
        val times = mutableListOf<Long>()
        while (true) {
            val match = tagRegex.find(line, end) ?: break
            if (match.range.first != end) break
            val (minutes, seconds, fraction) = match.destructured
            // BUG-SWEEP-B1 butir 4 (REVIEW-TEST-LRC B2): angka raksasa
            // melempar NumberFormatException dan menggagalkan SELURUH
            // lirik (fallback plain di resolveLyrics tak tercapai).
            // Tag yang angkanya meluap diperlakukan seperti tag tak valid
            // lainnya: hentikan parsing tag baris ini (sama seperti
            // `sec >= 60` di bawah) — baris itu dilewati, bukan seluruh
            // lirik yang dibatalkan.
            val min = minutes.toLongOrNull() ?: break
            val sec = seconds.toIntOrNull() ?: break
            if (sec >= 60) break
            // A8 (triase tes 2026-12-22): `min * 60_000` bisa meluap Long
            // untuk menit 15 digit (mis. "[999999999999999:00]" jadi
            // timeMs NEGATIF, bukan baris dilewati) — menit yang hasil
            // akhirnya tak muat di Long diperlakukan seperti tag tak valid.
            // Batas eksak: min terbesar yang masih muat beserta detik +
            // fraksi maksimum (59_999 ms) adalah
            // (Long.MAX_VALUE - 59_999) / 60_000 = 153722867280911.
            if (min > (Long.MAX_VALUE - 59_999L) / 60_000L) break
            val fractionMs = when (fraction.length) {
                0 -> 0
                1 -> (fraction.toIntOrNull() ?: break) * 100
                2 -> (fraction.toIntOrNull() ?: break) * 10
                else -> {
                    // Validasi dulu angka fraksi SELURUHNYA: fraksi yang
                    // meluap Long (mis. 20 digit) adalah tag tak valid —
                    // bila langsung take(3), overflow-nya tersembunyi dan
                    // baris lolos dengan waktu yang salah (mis.
                    // "[00:01.99999999999999999999]" jadi 1999 ms).
                    // Fraksi 4-18 digit tetap dipotong ke 3 digit seperti
                    // sebelumnya (ParseLrcTest).
                    fraction.toLongOrNull() ?: break
                    fraction.take(3).toInt()
                }
            }
            times.add(min * 60_000 + sec * 1_000 + fractionMs)
            end = match.range.last + 1
        }
        if (times.isEmpty()) continue
        val text = line.substring(end).trim()
        if (text.isEmpty()) continue
        for (timeMs in times) out.add(LyricsLine(timeMs, text))
    }
    return out.sortedBy { it.timeMs }
}

data class AlbumDetail(
    val id: String,
    val title: String,
    val artists: List<String>,
    val year: Int?,
    val trackCount: Int,
    val duration: String?,
    val description: String?,
    val thumbnails: List<Thumbnail>,
    val tracks: List<MusicItem>,
)

data class ArtistDetail(
    val id: String,
    val name: String,
    val description: String?,
    val subscribers: String?,
    val thumbnails: List<Thumbnail>,
    val sections: List<ArtistSection>,
)

data class ArtistSection(val title: String, val items: List<MusicItem>)

data class PlaylistDetail(
    val id: String,
    val title: String,
    val author: String?,
    val year: Int?,
    val trackCount: Int,
    val duration: String?,
    val description: String?,
    val thumbnails: List<Thumbnail>,
    val tracks: List<MusicItem>,
)

/**
 * Satu mood dari `/api/music/moods`. API tidak memberi thumbnail maupun id
 * terpisah: [id] adalah `params` (yang diteruskan ke `mood(id)`),
 * [title] adalah `name`.
 */
data class MoodItem(val id: String, val title: String, val thumbnails: List<Thumbnail>)

interface MusicRepository {
    suspend fun home(): HomeResponse

    /**
     * N8 lanjutan (Fix Pass 3 item 6): `GET /api/music/explore` dan
     * `/api/music/charts` — bentuk respons sama dengan home (`sections[]`,
     * cached 1h seperti home di Rust). Implementasi default mengembalikan
     * respons gagal kosong supaya fake tes lama tetap kompilasi (pola yang
     * sama dengan [isFallbackActive]); [HomeViewModel] memperlakukan
     * keduanya sebagai pelengkap (best-effort): gagal/kosong → seksinya
     * tidak tampil, bukan Error.
     */
    suspend fun explore(): HomeResponse = HomeResponse(success = false, sections = emptyList())
    suspend fun charts(): HomeResponse = HomeResponse(success = false, sections = emptyList())

    suspend fun search(query: String, filter: String? = null): SearchResponse
    suspend fun audio(id: String): SongStream
    suspend fun album(id: String): AlbumDetail
    suspend fun artist(id: String): ArtistDetail
    suspend fun playlist(id: String): PlaylistDetail
    suspend fun moods(): List<MoodItem>
    suspend fun mood(id: String): List<SectionUi>
    suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine>

    /**
     * Apakah mode cadangan (jalur lokal, Task 8) sedang aktif.
     * Implementasi default `false` supaya fake tes lama tetap kompilasi;
     * implementasi nyata mendelegasikan ke bridge. Pembacaan ini sinkron
     * dan murah (flag atomik di Rust) — bukan panggilan jaringan.
     */
    fun isFallbackActive(): Boolean = false
}

/** Satu section untuk layar mood (judul + item) — bentuk umum dari API. */
data class SectionUi(val title: String, val items: List<MusicItem>)

/** Thumbnail kecil (lebar <= 120) untuk daftar; null bila tidak ada. */
fun MusicItem.smallThumbnail(): Thumbnail? {
    // Abaikan URL kosong: AsyncImage(model = "") gagal diam-diam.
    val usable = thumbnails.filter { it.url.isNotBlank() }
    return usable.filter { (it.width?.toInt() ?: Int.MAX_VALUE) <= 120 }
        .maxByOrNull { it.width?.toInt() ?: 0 }
        ?: usable.minByOrNull { it.width?.toInt() ?: Int.MAX_VALUE }
}

/**
 * Implementasi nyata lewat jembatan UniFFI. Panggilan bridge bersifat
 * blocking (reqwest blocking di Rust) → selalu di [Dispatchers.IO].
 * Semua method detail/lirik kini memanggil bridge asli (rekonsiliasi setelah
 * agen bridge follow-up meregenerasi `.so` + binding dengan 8 method).
 */
class RustMusicRepository(private val bridge: MusicToday = MusicToday()) : MusicRepository {
    override suspend fun home(): HomeResponse = withContext(Dispatchers.IO) { bridge.home() }
    override suspend fun explore(): HomeResponse = withContext(Dispatchers.IO) { bridge.explore() }
    override suspend fun charts(): HomeResponse = withContext(Dispatchers.IO) { bridge.charts() }
    override suspend fun search(query: String, filter: String?): SearchResponse =
        withContext(Dispatchers.IO) { bridge.search(query, filter) }
    override suspend fun audio(id: String): SongStream =
        withContext(Dispatchers.IO) { bridge.audio(id) }

    override suspend fun album(id: String): AlbumDetail =
        withContext(Dispatchers.IO) { bridge.album(id).toUi() }
    override suspend fun artist(id: String): ArtistDetail =
        withContext(Dispatchers.IO) { bridge.artist(id).toUi() }
    override suspend fun playlist(id: String): PlaylistDetail =
        withContext(Dispatchers.IO) { bridge.playlist(id).toUi() }
    override suspend fun moods(): List<MoodItem> =
        withContext(Dispatchers.IO) {
            bridge.moods().moods.map {
                MoodItem(id = it.params, title = it.name, thumbnails = emptyList())
            }
        }
    override suspend fun mood(id: String): List<SectionUi> =
        withContext(Dispatchers.IO) {
            // id di sini adalah `params` dari moods(); browseId default di Rust.
            bridge.mood(id, null).sections.map { SectionUi(it.title, it.items) }
        }
    override suspend fun lyrics(id: String, artist: String, title: String): List<LyricsLine> =
        withContext(Dispatchers.IO) {
            // N4: syncedLyrics menang bila menghasilkan baris LRC; bila
            // kosong/tidak menghasilkan baris, plainLyrics dipakai sebagai
            // fallback tidak sinkron (baris timeMs = 0). Keduanya kosong
            // → list kosong; UI menampilkan "lirik tidak tersedia".
            val response = bridge.lyrics(id, artist, title)
            resolveLyrics(response.syncedLyrics, response.plainLyrics)
        }

    // Kontrak dengan agen bridge (Task 8): `MusicToday.fallbackActive()`
    // diekspos via UniFFI dari `YtapiClient::fallback_active()` di
    // `core/src/api.rs`; `core/src/bridge.rs` sudah mengekspos
    // `fallback_active()` (terverifikasi saat tugas ini selesai) — tinggal
    // regenerasi binding Kotlin/`.so` oleh agen bridge.
    override fun isFallbackActive(): Boolean = bridge.fallbackActive()
}

private fun BridgeAlbumDetail.toUi() = AlbumDetail(
    id = id,
    title = title,
    artists = artists.map { it.name },
    year = year?.toInt(),
    trackCount = trackCount?.toInt() ?: tracks.size,
    duration = duration,
    description = description,
    thumbnails = thumbnails,
    tracks = tracks,
)

private fun BridgeArtistDetail.toUi() = ArtistDetail(
    id = id,
    name = name,
    description = description,
    subscribers = subscribers,
    thumbnails = thumbnails,
    sections = sections.map { ArtistSection(it.title, it.items) },
)

private fun BridgePlaylistDetail.toUi() = PlaylistDetail(
    id = id,
    title = title,
    author = author,
    year = year?.toInt(),
    trackCount = trackCount?.toInt() ?: tracks.size,
    duration = duration,
    description = description,
    thumbnails = thumbnails,
    tracks = tracks,
)
