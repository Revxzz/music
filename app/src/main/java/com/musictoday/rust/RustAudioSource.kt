package com.musictoday.rust

import com.musictoday.player.AudioSource
import com.musictoday.player.StreamInfo
import uniffi.musictoday_core.BridgeException
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.SongStream
import java.io.IOException

/**
 * Ubah [SongStream] dari `audio()` menjadi [StreamInfo] — pemetaan yang
 * sama dengan yang dipakai [RustAudioSource.getAudio] (url =
 * `best.url`, `itag` = `best.itag`, sisa umur dikoreksi M1).
 *
 * N9 (Fix Pass 3): `PlayerViewModel.load()` sudah memegang `SongStream`
 * dari `MusicRepository.audio(id)` untuk metadata; lewat fungsi ini ia
 * bisa memasok stream yang sama ke
 * `PlayerRepository.playWithStream(id, stream)` tanpa memanggil
 * `audio()` kedua kalinya. Jangan membangun [StreamInfo] manual dari
 * `SongStream` di tempat lain — koreksi umur (M1) harus tetap di satu
 * tempat ini.
 */
fun SongStream.toStreamInfo(): StreamInfo {
    // M1: expiresInSeconds adalah sisa umur saat respons dibuat.
    // Kurangi waktu yang sudah berlalu sejak fetch (fetchedAtUnix);
    // bila Rust tidak mengisi stempel (0), anggap baru saja di-fetch.
    val elapsedSecs = if (fetchedAtUnix > 0UL) {
        (System.currentTimeMillis() / 1000L - fetchedAtUnix.toLong())
            .coerceAtLeast(0L)
    } else {
        0L
    }
    return StreamInfo(
        url = best.url,
        expiresInSeconds = (expiresInSeconds.toLong() - elapsedSecs)
            .coerceAtLeast(0L),
        // ytapi/SnapYT sejak 2026-12-21 mengembalikan best.itag = null
        // (MP3 320 kbps tanpa itag YouTube); binding UniFFI kini
        // `UInt?`. 0 = "server tidak melaporkan itag" (lihat
        // AudioSource.kt); tidak ada pemakai StreamInfo.itag yang
        // membutuhkan nilai itag asli untuk memutar.
        itag = best.itag?.toInt() ?: 0,
        // C12 (2026-12-22): metadata untuk MediaMetadata notifikasi —
        // SongStream sudah membawa judul + author dari /api/music/audio;
        // sebelumnya dibuang di sini, sehingga MediaItem tidak pernah
        // punya judul/artis (notifikasi/lock screen kosong).
        title = title,
        artist = author,
    )
}

/**
 * [AudioSource] backed by the Rust core via the UniFFI bridge
 * (`core/src/bridge.rs` → generated binding `uniffi.musictoday_core`).
 *
 * Maps the Rust [SongStream] record to [StreamInfo]:
 * - `url` = `stream.best.url` (the `track.best` format from
 *   `GET /api/music/audio`, per `docs/API-CONTRACT.md` § Audio)
 * - `expiresInSeconds` = sisa umur URL yang sebenarnya: `expiresInSeconds`
 *   dikurangi waktu sejak fetch (`fetchedAtUnix`, bug M1) — bukan snapshot
 *   mentah yang tetap terlihat "segar" bila objek disimpan lama.
 * - `itag` = `stream.best.itag` (Rust `Option<u32>` → `UInt?`;
 *   sejak 2026-12-21 SnapYT mengembalikan null — dipetakan ke 0,
 *   lihat `toStreamInfo()` di atas)
 *
 * The native library is loaded by the generated UniFFI binding itself
 * via JNA (`com.sun.jna.Native.load("musictoday_core", ...)`); the `.so`
 * must be packaged under `app/src/main/jniLibs/<abi>/libmusictoday_core.so`
 * (see `core/BRIDGE.md` for the ABI build commands).
 *
 * Errors from Rust surface as `uniffi.musictoday_core.BridgeException`
 * (sealed class: `Http(UShort)` / `Api(String)` / `Json(String)` /
 * `Network(String)` / `RateLimited(ULong?)` — 429 setelah retry habis,
 * putaran revisi 1) and are left to propagate — the caller
 * ([PlayerRepository]) decides how to present them, per the plan's
 * "error shown to user, not a crash" rule.
 *
 * Build note: the generated binding loads the native library through
 * JNA (`com.sun.jna`), so the app module needs the JNA dependency
 * (`net.java.dev.jna:jna`) and the `.so` packaged under
 * `app/src/main/jniLibs/<abi>/libmusictoday_core.so` (staged copies:
 * `core/jniLibs/<abi>/`). See `core/BRIDGE.md` for the rebuild commands.
 *
 * This class does no network caching: the Rust side never caches audio
 * URLs (they expire, ~6h), and [PlayerRepository] refreshes when
 * `expiresInSeconds < 60`.
 */
class RustAudioSource(
    private val core: MusicToday = MusicToday(),
) : AudioSource {
    override fun getAudio(id: String): StreamInfo {
        // #16: error jaringan Rust dipetakan ke IOException agar
        // PlayerRepository bisa me-retry-nya sekali. Error API
        // (Http/Api/Json/RateLimited) dibiarkan apa adanya — bukan
        // error sementara, tidak di-retry.
        val stream = try {
            core.audio(id)
        } catch (e: BridgeException.Network) {
            throw IOException("network: ${e.v1}", e)
        }
        return stream.toStreamInfo()
    }
}
