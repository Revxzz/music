//! ytapi `/api/music/audio` changed shape 2026-12-21 (SnapYT backend):
//! `best.itag` is now `null` (was 251 Opus), `best` is a single MP3
//! 320 kbps format, `expiresInSeconds` dropped 21540 -> 3600, the
//! `formats` list is gone (replaced by a single-entry `audio` list),
//! and a new key `serverAbrStreamingUrl` appears (null so far).
//! Fixture is a real live response (core/tests/fixtures/
//! audio-snapyt.json, fetched 2026-12-21). The old sample
//! docs/api-samples/audio.json (Opus itag 251, expiry 21540) is kept
//! untouched as the legacy shape — both must parse.

use musictoday_core::models::{parse_audio, SongStream};
use std::fs;

fn snapyt_fixture() -> String {
    fs::read_to_string(format!(
        "{}/tests/fixtures/audio-snapyt.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .expect("fixture audio-snapyt.json missing")
}

fn old_sample() -> String {
    fs::read_to_string(format!(
        "{}/../docs/api-samples/audio.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .expect("old sample audio.json missing")
}

#[test]
fn snapyt_audio_parses_null_itag_mp3_320() {
    let audio = parse_audio(&snapyt_fixture()).unwrap();
    assert_eq!(audio.id, "BLQPNaBklGA");
    // SnapYT reports no itag at all — null must parse, not fail.
    assert_eq!(audio.best.itag, None);
    assert_eq!(audio.best.mime_type, "audio/mp3");
    assert_eq!(audio.best.bitrate, Some(320_000));
    assert!(audio.best.url.starts_with("https://"));
    assert!(audio.best.url.contains("snapyt.app"));
}

#[test]
fn snapyt_audio_expiry_is_3600_not_21540() {
    let audio = parse_audio(&snapyt_fixture()).unwrap();
    assert_eq!(audio.expires_in_seconds, 3600);
    // Freshly fetched: 1h of life is far above the 60s refresh threshold.
    assert!(!audio.is_expired_soon(60));
    assert_eq!(audio.remaining_secs(), 3600);
}

#[test]
fn snapyt_audio_expiry_threshold_still_works_at_60s() {
    // A stream fetched 3590s ago has 10s left — the 60s refresh
    // threshold must still flag it, even with the shorter 1h expiry.
    let mut audio: SongStream = parse_audio(&snapyt_fixture()).unwrap();
    let now = musictoday_core::models::now_unix_secs();
    audio.fetched_at_unix = now.saturating_sub(3590);
    assert_eq!(audio.remaining_secs(), 10);
    assert!(audio.is_expired_soon(60));
}

#[test]
fn old_opus_audio_sample_still_parses_with_itag_251() {
    let audio = parse_audio(&old_sample()).unwrap();
    assert_eq!(audio.id, "BLQPNaBklGA");
    assert_eq!(audio.best.itag, Some(251));
    assert!(audio.best.mime_type.starts_with("audio/webm"));
    assert_eq!(audio.expires_in_seconds, 21540);
}

#[test]
fn snapyt_audio_missing_itag_key_parses_as_none() {
    // itag absent entirely (not just null) must also parse as None.
    let no_itag = r#"{"success":true,"track":{"id":"x","best":{"mimeType":"audio/mp3","url":"https://example.com/a","bitrate":320000}}}"#;
    let audio = parse_audio(no_itag).unwrap();
    assert_eq!(audio.best.itag, None);
    assert_eq!(audio.best.url, "https://example.com/a");
}

#[test]
fn snapyt_audio_empty_best_url_still_rejected() {
    // M6 is kept: an empty best.url is an error, never a silent pass —
    // even in the new SnapYT shape.
    let empty_url = r#"{"success":true,"track":{"id":"x","best":{"itag":null,"mimeType":"audio/mp3","url":""}}}"#;
    let err = parse_audio(empty_url).unwrap_err();
    assert!(
        err.to_string().contains("empty best.url"),
        "error must mention empty best.url, got: {err}"
    );
}
