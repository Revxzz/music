//! Tests for the UniFFI bridge (core/src/bridge.rs) — TDD: these fail
//! until the bridge exists. Offline tests pin error mapping and
//! construction; live tests (ignored) pin the exported audio/home/search
//! calls against the real API.

use musictoday_core::bridge::{BridgeError, MusicToday};
use musictoday_core::models::{
    now_unix_secs, parse_audio, parse_download, parse_home, parse_lyrics, parse_song, Error,
};
use std::fs;

fn sample(name: &str) -> String {
    fs::read_to_string(format!("../docs/api-samples/{name}.json"))
        .unwrap_or_else(|_| panic!("sample {name}.json missing"))
}

#[test]
fn bridge_constructs_without_network() {
    // Building the client must not touch the network.
    let core = MusicToday::new().expect("client construction must succeed");
    let _ = core;
}

#[test]
fn bridge_fallback_active_false_before_any_request() {
    // with_fallback() is on (MusicToday::new), but no request has
    // succeeded via the Local path yet, so the indicator starts false.
    let core = MusicToday::new().expect("client construction must succeed");
    assert!(!core.fallback_active());
}

/// M3 (RUST3): `MusicToday::clear_fallback()` terekspos dan bisa
/// dipanggil dari Kotlin — di sini hanya dibuktikan keterpanggilannya
/// pada client baru (flag sudah false). Perilaku reset setelah
/// fallback dibuktikan di level `YtapiClient`
/// (`fallback_flag_manual_clear_via_client`, tests/fallback_flag.rs),
/// karena `MusicToday` meng-hardcode base URL ytapi produksi sehingga
/// fallback tidak bisa dipicu offline.
#[test]
fn bridge_clear_fallback_is_callable_and_keeps_flag_false() {
    let core = MusicToday::new().expect("client construction must succeed");
    core.clear_fallback();
    assert!(!core.fallback_active());
    // Idempotent: aman dipanggil berulang.
    core.clear_fallback();
    assert!(!core.fallback_active());
}

#[test]
fn bridge_error_maps_api_error_message() {
    let err = Error::Api(musictoday_core::models::ApiError {
        message: "invalid video id or url".to_string(),
        status: 400,
        success_false: false,
    });
    let bridge: BridgeError = err.into();
    assert!(format!("{bridge}").contains("invalid video id"));
}

#[test]
fn bridge_error_maps_http_status() {
    let bridge: BridgeError = Error::Http(403).into();
    assert!(format!("{bridge}").contains("403"));
}

#[test]
fn bridge_audio_sample_shape_matches_exported_record() {
    // The SongStream record the bridge returns must carry exactly what
    // Kotlin's StreamInfo needs: best.url, best.itag, expires_in_seconds.
    // (Old Opus sample: itag Some(251). Live SnapYT: itag None.)
    let audio = parse_audio(&sample("audio")).unwrap();
    assert_eq!(audio.best.itag, Some(251));
    assert!(audio.best.url.starts_with("https://"));
    assert!(audio.expires_in_seconds > 3600);
    assert!(!audio.is_expired_soon(60));
}

#[test]
fn bridge_song_sample_shape_matches_exported_record() {
    // The SongDetail record the bridge returns must carry id, title,
    // artists, album and duration_seconds.
    let song = parse_song(&sample("song")).unwrap();
    assert_eq!(song.id, "BLQPNaBklGA");
    assert_eq!(song.title, "Negoro Angin");
    assert_eq!(song.duration_seconds, Some(313));
    assert_eq!(song.artists[0].name, "Denny Caknan");
    assert_eq!(song.album.as_ref().unwrap().name, "Negoro Angin");
}

#[test]
fn bridge_lyrics_sample_shape_matches_exported_record() {
    // The Lyrics record the bridge returns must carry plain + synced lyrics.
    let lyrics = parse_lyrics(&sample("lyrics")).unwrap();
    assert_eq!(lyrics.title, "Negoro Angin");
    assert_eq!(lyrics.artist, "Denny Caknan");
    assert!(lyrics.plain_lyrics.contains("Tak tempuh"));
    assert!(lyrics
        .synced_lyrics
        .as_ref()
        .unwrap()
        .contains("[00:17.81]"));
}

#[test]
fn bridge_download_sample_shape_matches_exported_record() {
    // The DownloadInfo record the bridge returns must carry the download
    // URL plus the frugal Opus 71 kbps default selection.
    let dl = parse_download(&sample("download_v3")).unwrap();
    assert_eq!(dl.video_id, "BLQPNaBklGA");
    assert_eq!(dl.title, "Negoro Angin");
    assert!(dl.download_url.starts_with("https://"));
    assert_eq!(dl.selected_format.extension, "opus");
    assert_eq!(dl.selected_format.bitrate_kbps, Some(71));
    assert_eq!(dl.selected_format.kind, "audio-only");
}

#[test]
fn bridge_explore_sample_shape_matches_exported_record() {
    // N8: explore() returns HomeResponse, same shape as home().
    let explore = parse_home(&sample("explore")).unwrap();
    assert!(!explore.sections.is_empty());
    assert!(explore.sections.iter().all(|s| !s.title.is_empty()));
}

#[test]
fn bridge_charts_sample_shape_matches_exported_record() {
    // N8: charts() returns HomeResponse, same shape as home().
    let charts = parse_home(&sample("charts")).unwrap();
    assert!(!charts.sections.is_empty());
    assert!(charts.sections.iter().all(|s| !s.title.is_empty()));
}

#[test]
fn bridge_error_maps_rate_limited_with_retry_after() {
    // Bug I5: 429 after all retries must reach Kotlin as RateLimited
    // carrying the server's Retry-After value, not as a generic Api error.
    let bridge: BridgeError = Error::RateLimited {
        retry_after_secs: Some(30),
    }
    .into();
    assert!(matches!(bridge, BridgeError::RateLimited(Some(30))));
    let msg = format!("{bridge}");
    assert!(msg.contains("429"), "message must name the status: {msg}");
    assert!(msg.contains("30"), "message must carry retry-after: {msg}");
}

#[test]
fn bridge_error_maps_rate_limited_without_retry_after() {
    // Same variant, no Retry-After header: payload is None, still 429.
    let bridge: BridgeError = Error::RateLimited {
        retry_after_secs: None,
    }
    .into();
    assert!(matches!(bridge, BridgeError::RateLimited(None)));
    assert!(format!("{bridge}").contains("429"));
}

#[test]
fn bridge_audio_sample_has_no_fetch_time_until_audio_sets_it() {
    // Bare JSON parse: fetched_at_unix == 0 (unknown fetch time), so
    // remaining_secs() reports the full TTL — the "treated as fresh"
    // contract from models.rs. Only YtapiClient::audio() stamps it.
    let audio = parse_audio(&sample("audio")).unwrap();
    assert_eq!(audio.fetched_at_unix, 0);
    assert_eq!(audio.remaining_secs(), audio.expires_in_seconds);
    assert!(!audio.is_expired_soon(60));
}

#[test]
fn bridge_song_stream_remaining_secs_counts_from_fetch_time() {
    // Bug M1: remaining lifetime must count from the fetch time, not
    // from when the object happens to be read.
    let mut audio = parse_audio(&sample("audio")).unwrap();
    let ttl = audio.expires_in_seconds;
    assert_eq!(ttl, 21540);

    // Fresh fetch just now: nearly the full TTL remains (<= 5s slop
    // for the wall clock ticking between stamp and assertion).
    audio.fetched_at_unix = now_unix_secs();
    let remaining = audio.remaining_secs();
    assert!(remaining <= ttl);
    assert!(remaining >= ttl.saturating_sub(5));

    // Aged 1h: ~3600s less remains (1s tolerance for a clock tick
    // between the stamp and the remaining_secs() call).
    audio.fetched_at_unix = now_unix_secs().saturating_sub(3600);
    let aged = audio.remaining_secs();
    assert!(aged <= ttl.saturating_sub(3600));
    assert!(aged >= ttl.saturating_sub(3601));
    assert!(!audio.is_expired_soon(60));

    // Fully expired: 0 remain, flagged as expiring soon.
    audio.fetched_at_unix = now_unix_secs().saturating_sub(ttl + 100);
    assert_eq!(audio.remaining_secs(), 0);
    assert!(audio.is_expired_soon(60));
}

#[test]
#[ignore]
fn live_bridge_audio_returns_fresh_stream() {
    let core = MusicToday::new().unwrap();
    let audio = core.audio("BLQPNaBklGA".to_string()).unwrap();
    assert!(audio.best.url.starts_with("https://"));
    // Proxy berpindah bentuk (terbukti 2x sehari 2026-12-21): bentuk SnapYT
    // (itag null, MP3 320 kbps, expiry 3600) atau bentuk lama (itag 251,
    // Opus, expiry 21540). Keduanya valid; yang dikunci: URL https, bentuk
    // yang dikenal, dan stream belum kedaluwarsa.
    let snapyt = audio.best.itag.is_none()
        && audio.best.mime_type == "audio/mp3"
        && audio.expires_in_seconds == 3600;
    let opus = audio.best.itag == Some(251)
        && audio.best.mime_type.contains("opus")
        && audio.expires_in_seconds == 21540;
    assert!(
        snapyt || opus,
        "bentuk audio tak dikenal: itag={:?} mime={} expires={}",
        audio.best.itag,
        audio.best.mime_type,
        audio.expires_in_seconds
    );
    assert!(!audio.is_expired_soon(60));
}

#[test]
#[ignore]
fn live_bridge_audio_carries_fetch_time() {
    // Bug M1, live: SongStream from audio() must carry fetched_at_unix
    // > 0 (stamped by YtapiClient::audio, api.rs) and remaining_secs()
    // must be consistent: positive, never above the TTL.
    let core = MusicToday::new().unwrap();
    let audio = core.audio("BLQPNaBklGA".to_string()).unwrap();
    assert!(
        audio.fetched_at_unix > 0,
        "audio() must stamp fetched_at_unix (bug M1)"
    );
    assert!(audio.remaining_secs() > 0);
    assert!(audio.remaining_secs() <= audio.expires_in_seconds);
    assert!(!audio.is_expired_soon(60));
}

#[test]
#[ignore]
fn live_bridge_explore_and_charts() {
    // N8: explore()/charts() must reach the real API through the
    // bridge and return sections, like home().
    let core = MusicToday::new().unwrap();
    let explore = core.explore().unwrap();
    assert!(!explore.sections.is_empty(), "explore must have sections");
    let charts = core.charts().unwrap();
    assert!(!charts.sections.is_empty(), "charts must have sections");
}

#[test]
#[ignore]
fn live_bridge_home_and_search() {
    let core = MusicToday::new().unwrap();
    let home = core.home().unwrap();
    assert!(!home.sections.is_empty());
    let search = core.search("payung teduh".to_string(), None).unwrap();
    assert_eq!(search.query, "payung teduh");
    assert!(!search.results.is_empty());
}

#[test]
#[ignore]
fn live_bridge_audio_invalid_id_is_api_error() {
    let core = MusicToday::new().unwrap();
    let err = core.audio("invalid123xyz".to_string()).unwrap_err();
    assert!(format!("{err}").contains("invalid video id"));
}

#[test]
#[ignore]
fn live_bridge_song_lyrics_download() {
    let core = MusicToday::new().unwrap();
    let song = core.song("BLQPNaBklGA".to_string()).unwrap();
    assert_eq!(song.id, "BLQPNaBklGA");
    assert_eq!(song.title, "Negoro Angin");
    // lyrics REQUIRES artist+title (API returns 400 otherwise).
    let lyrics = core
        .lyrics(
            "BLQPNaBklGA".to_string(),
            "Denny Caknan".to_string(),
            "Negoro Angin".to_string(),
        )
        .unwrap();
    assert_eq!(lyrics.title, "Negoro Angin");
    assert!(lyrics.plain_lyrics.contains("Tak tempuh"));
    let dl = core.download("BLQPNaBklGA".to_string()).unwrap();
    assert_eq!(dl.video_id, "BLQPNaBklGA");
    assert!(dl.download_url.starts_with("https://"));
    assert_eq!(dl.selected_format.extension, "opus");
}
