//! Parsing tests against real API samples (docs/api-samples/*.json).
//! No network: these pin the contract from Task 1.

use musictoday_core::models::*;
use std::fs;

fn sample(name: &str) -> String {
    fs::read_to_string(format!("../docs/api-samples/{name}.json"))
        .unwrap_or_else(|_| panic!("sample {name}.json missing — run scripts/probe-api.sh first"))
}

#[test]
fn home_parses_first_section_and_first_song() {
    let home = parse_home(&sample("home")).unwrap();
    assert_eq!(home.sections[0].title, "Song mixes");
    assert!(!home.sections[0].items.is_empty());
    let first = &home.sections[0].items[0];
    assert_eq!(first.id, "BLQPNaBklGA");
    assert_eq!(first.title, "Negoro Angin");
    assert_eq!(first.item_type, "song");
    assert_eq!(first.artists[0].name, "Denny Caknan");
}

#[test]
fn search_parses_query_top_result_and_results() {
    let search = parse_search(&sample("search")).unwrap();
    assert_eq!(search.query, "payung teduh");
    assert_eq!(search.top_result.as_ref().unwrap().title, "Parade Hujan");
    assert!(!search.results.is_empty());
    assert_eq!(search.results[0].title, "Payung Teduh");
}

#[test]
fn song_detail_parses_duration() {
    let song = parse_song(&sample("song")).unwrap();
    assert_eq!(song.id, "BLQPNaBklGA");
    assert_eq!(song.duration_seconds, Some(313));
    assert_eq!(song.album.as_ref().unwrap().name, "Negoro Angin");
}

#[test]
fn audio_parses_best_format_and_expiry() {
    let audio = parse_audio(&sample("audio")).unwrap();
    assert_eq!(audio.id, "BLQPNaBklGA");
    assert_eq!(audio.best.itag, Some(251));
    assert!(audio.best.url.starts_with("https://"));
    assert!(
        audio.expires_in_seconds > 3600,
        "stream URL should live hours, not minutes"
    );
    assert!(
        !audio.is_expired_soon(60),
        "fresh sample must not be expiring soon"
    );
}

fn now_unix() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap()
        .as_secs()
}

#[test]
fn audio_stream_without_fetch_time_is_treated_as_fresh() {
    // M1: a stream parsed from JSON has no fetch timestamp (0) — it must
    // behave exactly like before: remaining == expires_in_seconds.
    let audio = parse_audio(&sample("audio")).unwrap();
    assert_eq!(audio.fetched_at_unix, 0);
    assert_eq!(audio.remaining_secs(), audio.expires_in_seconds);
    assert!(!audio.is_expired_soon(60));
}

#[test]
fn audio_stream_ages_from_fetch_time() {
    // M1: a stream fetched long ago must report its true remaining life.
    let mut audio = parse_audio(&sample("audio")).unwrap();
    let total = audio.expires_in_seconds;
    audio.fetched_at_unix = now_unix() - (total - 30);
    assert_eq!(audio.remaining_secs(), 30);
    assert!(
        audio.is_expired_soon(60),
        "30s left must count as expiring soon"
    );
    audio.fetched_at_unix = now_unix() - (total + 3600);
    assert_eq!(
        audio.remaining_secs(),
        0,
        "fully expired stream has 0s left"
    );
    assert!(audio.is_expired_soon(60));
}

#[test]
fn is_expired_soon_boundary_uses_strict_less_than() {
    // M1: Rust used `<=` while Kotlin uses `< 60`; at exactly 60s left
    // they disagreed. Both sides now use `<`.
    let mut audio = parse_audio(&sample("audio")).unwrap();
    audio.fetched_at_unix = now_unix();
    audio.expires_in_seconds = 60;
    assert_eq!(audio.remaining_secs(), 60);
    assert!(
        !audio.is_expired_soon(60),
        "exactly 60s left is NOT expiring soon (< 60)"
    );
    audio.expires_in_seconds = 59;
    assert!(audio.is_expired_soon(60));
}

#[test]
fn lyrics_parses_plain_text() {
    let lyrics = parse_lyrics(&sample("lyrics")).unwrap();
    assert_eq!(lyrics.title, "Negoro Angin");
    assert_eq!(lyrics.artist, "Denny Caknan");
    assert!(lyrics.plain_lyrics.contains("Tak tempuh"));
}

#[test]
fn error_response_parses_instead_of_panicking() {
    let err = parse_error(&sample("edge_song_invalid")).unwrap();
    assert_eq!(err.status, 400);
    assert!(err.message.contains("invalid video id"));
}

#[test]
fn malformed_json_is_an_error_not_a_panic() {
    assert!(parse_home("{not json").is_err());
    assert!(parse_search("").is_err());
}

// --- I3: detail endpoints (album / artist / playlist / moods / mood / download) ---

#[test]
fn album_parses_detail_and_tracks() {
    let album = parse_album(&sample("album")).unwrap();
    assert_eq!(album.id, "MPREb_Td7gsVHlRUa");
    assert_eq!(album.title, "Negoro Angin");
    assert_eq!(album.track_count, Some(1));
    assert_eq!(album.artists[0].name, "Denny Caknan");
    assert_eq!(album.tracks.len(), 1);
    assert_eq!(album.tracks[0].title, "Negoro Angin");
    assert!(album.url.starts_with("https://music.youtube.com/browse/"));
}

#[test]
fn artist_parses_name_and_sections() {
    let artist = parse_artist(&sample("artist")).unwrap();
    assert_eq!(artist.id, "UCrXRY_7SVVmc6TykwhRGUNQ");
    assert_eq!(artist.name, "Denny Caknan");
    assert_eq!(artist.subscribers.as_deref(), Some("7.16M"));
    assert!(!artist.sections.is_empty());
    assert_eq!(artist.sections[0].title, "Songs");
    assert!(artist.url.starts_with("https://music.youtube.com/channel/"));
}

#[test]
fn playlist_parses_detail_and_tracks() {
    let playlist = parse_playlist(&sample("playlist")).unwrap();
    assert_eq!(playlist.id, "RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg");
    assert_eq!(playlist.title, "Mellow Pop Classics");
    assert_eq!(playlist.track_count, Some(49));
    assert_eq!(playlist.tracks.len(), 49);
    assert_eq!(playlist.tracks[0].title, "Thinking out Loud");
    assert_eq!(playlist.author.as_deref(), Some("YouTube Music"));
}

#[test]
fn moods_parses_list_with_params() {
    let moods = parse_moods(&sample("moods")).unwrap();
    assert_eq!(moods.total, Some(36));
    assert_eq!(moods.moods.len(), 36);
    let chill = &moods.moods[0];
    assert_eq!(chill.name, "Chill");
    assert_eq!(chill.params, "ggMPOg1uX1JOQWZFeDByc2Jm");
    assert_eq!(chill.browse_id, "FEmusic_moods_and_genres_category");
}

#[test]
fn mood_parses_sections_like_home() {
    let mood = parse_mood(&sample("mood")).unwrap();
    assert!(!mood.sections.is_empty());
    assert_eq!(mood.sections[0].title, "Coffee shop blends");
    assert_eq!(mood.sections[0].items[0].item_type, "playlist");
}

#[test]
fn download_parses_formats_and_selects_opus_71k() {
    let dl = parse_download(&sample("download_v3")).unwrap();
    assert_eq!(dl.video_id, "BLQPNaBklGA");
    assert_eq!(dl.title, "Negoro Angin");
    assert_eq!(dl.formats.len(), 27);
    assert!(dl.download_url.starts_with("https://"));
    // Default hemat (API-CONTRACT § Download): Opus audio-only 71 kbps.
    assert_eq!(dl.selected_format.extension, "opus");
    assert_eq!(dl.selected_format.bitrate_kbps, Some(71));
    assert_eq!(dl.selected_format.kind, "audio-only");
}

#[test]
fn download_selection_falls_back_without_opus_71k() {
    // No 71 kbps opus: nearest opus audio-only wins; no opus at all:
    // any audio-only format wins; otherwise the first format.
    let opus54 = DownloadFormat {
        group: "Audio Only".into(),
        label: "Opus Audio · 54 kbps".into(),
        kind: "audio-only".into(),
        extension: "opus".into(),
        resolution: None,
        bitrate_kbps: Some(54),
        size_display: Some("2 MB".into()),
        recommended: false,
    };
    let mp3 = DownloadFormat {
        group: "Audio".into(),
        label: "MP3 · 128 kbps".into(),
        kind: "audio-only".into(),
        extension: "mp3".into(),
        resolution: None,
        bitrate_kbps: Some(128),
        size_display: Some("4.78 MB".into()),
        recommended: false,
    };
    assert_eq!(
        select_audio_format(&[mp3.clone(), opus54.clone()])
            .unwrap()
            .bitrate_kbps,
        Some(54)
    );
    assert_eq!(
        select_audio_format(std::slice::from_ref(&mp3))
            .unwrap()
            .extension,
        "mp3"
    );
    assert!(select_audio_format(&[]).is_none());
}

#[test]
fn parse_home_rejects_success_false() {
    // M5: HTTP 200 + {"success": false} must not parse as an empty home.
    assert!(parse_home(r#"{"success":false,"error":"boom","status":400}"#).is_err());
}

#[test]
fn parse_search_rejects_success_false() {
    assert!(parse_search(r#"{"success":false,"error":"boom","status":400}"#).is_err());
}

#[test]
fn parse_song_rejects_success_false() {
    assert!(parse_song(r#"{"success":false,"error":"boom","status":400}"#).is_err());
}

#[test]
fn parse_song_missing_key_names_the_key() {
    // M5 + REVISION-CANDIDATES #2: envelope() names the missing key.
    let err = parse_song(r#"{"success":true}"#).unwrap_err();
    assert!(
        err.to_string().contains("missing key 'song'"),
        "error must name the missing key, got: {err}"
    );
}

#[test]
fn music_item_missing_id_or_title_is_an_error() {
    // M6: MusicItem.id / .title are key fields — no silent "" default.
    let no_id = r#"{"success":true,"sections":[{"title":"S","items":[{"title":"T"}]}]}"#;
    assert!(parse_home(no_id).is_err());
    let no_title = r#"{"success":true,"sections":[{"title":"S","items":[{"id":"abc"}]}]}"#;
    assert!(parse_home(no_title).is_err());
}

#[test]
fn audio_format_missing_url_is_an_error_but_missing_itag_parses() {
    // M6: AudioFormat.url is still a key field — a track whose best
    // format has no URL must fail parsing.
    // itag, by contrast, is OPTIONAL since the 2026-12-21 SnapYT
    // change (best.itag: null): a missing/null itag parses as None.
    let no_url =
        r#"{"success":true,"track":{"id":"x","best":{"itag":251,"mimeType":"audio/webm"}}}"#;
    assert!(parse_audio(no_url).is_err());
    let no_itag = r#"{"success":true,"track":{"id":"x","best":{"url":"https://example.com/a","mimeType":"audio/webm"}}}"#;
    let audio = parse_audio(no_itag).unwrap();
    assert_eq!(audio.best.itag, None);
}

#[test]
fn song_stream_missing_best_is_an_error() {
    // M6: SongStream.best is required — a track without a format is unusable.
    let no_best = r#"{"success":true,"track":{"id":"x","title":"T"}}"#;
    assert!(parse_audio(no_best).is_err());
}

#[test]
fn song_detail_missing_id_or_title_is_an_error() {
    // M6: SongDetail.id / .title are key fields, like the other details.
    assert!(parse_song(r#"{"success":true,"song":{"title":"T"}}"#).is_err());
    assert!(parse_song(r#"{"success":true,"song":{"id":"abc"}}"#).is_err());
}

#[test]
fn detail_missing_key_field_is_an_error_not_a_default() {
    // Bug M6: id/title/url must NOT silently default to "".
    assert!(
        parse_album(r#"{"success":true,"album":{"title":"X","url":"https://example.com"}}"#)
            .is_err()
    );
    assert!(parse_artist(r#"{"success":true,"artist":{"id":"UCx","description":"d"}}"#).is_err());
    assert!(parse_playlist(r#"{"success":true,"playlist":{"id":"PLx","title":"P"}}"#).is_err());
    assert!(
        parse_moods(r#"{"success":true,"total":1,"moods":[{"name":"Chill","browseId":"B"}]}"#)
            .is_err()
    );
}

#[test]
fn parse_audio_rejects_success_false() {
    // M5 for audio: the real edge sample (invalid video id) must fail
    // parsing, not produce a stream with empty fields. Previously only
    // home/search/song pinned the success:false rejection.
    let err = parse_audio(&sample("edge_audio_invalid")).unwrap_err();
    assert!(
        err.to_string().contains("invalid video id"),
        "error must carry the envelope message, got: {err}"
    );
}

#[test]
fn parse_lyrics_rejects_success_false_id_only() {
    // Real edge sample: /api/music/lyrics called with id only (no
    // artist) returns success:false — must be an error, not empty
    // lyrics. The sample was previously unreferenced by any test.
    let err = parse_lyrics(&sample("edge_lyrics_id_only")).unwrap_err();
    assert!(
        err.to_string()
            .contains("missing required query parameter 'artist'"),
        "error must name the missing artist param, got: {err}"
    );
}

#[test]
fn parse_download_rejects_success_false() {
    // M5 for download: same envelope check as the other parsers.
    let err = parse_download(r#"{"success":false,"error":"boom","status":400}"#).unwrap_err();
    assert!(
        err.to_string().contains("boom"),
        "error must carry the envelope message, got: {err}"
    );
}
