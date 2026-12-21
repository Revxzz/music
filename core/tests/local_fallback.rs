//! Task 8 — Mode cadangan Lokal (Innertube langsung).
//!
//! Offline tests parse recorded real Innertube responses
//! (core/tests/fixtures/innertube-*.json, fetched 2026-12-20 from
//! music.youtube.com with the same WEB_REMIX / iOS contexts
//! LocalScraper uses). Live tests are ignored by default:
//!   cargo test --test local_fallback -- --ignored

use musictoday_core::local::{
    parse_home_response, parse_player_response, parse_search_response, LocalClient,
};
use musictoday_core::YtapiClient;

fn fixture(name: &str) -> String {
    std::fs::read_to_string(format!(
        "{}/tests/fixtures/{name}",
        env!("CARGO_MANIFEST_DIR")
    ))
    .unwrap_or_else(|e| panic!("missing fixture {name}: {e}"))
}

// --- Offline parser tests (run by default) -------------------------------

#[test]
fn parse_browse_fixture_returns_sections() {
    let json: serde_json::Value = serde_json::from_str(&fixture("innertube-browse.json")).unwrap();
    let home = parse_home_response(&json).unwrap();
    assert!(home.success, "home.success must be true");
    assert_eq!(home.sections.len(), 2, "tastebuilder shelf is skipped");
    assert_eq!(home.sections[0].title, "The holiday season");
    assert_eq!(home.sections[1].title, "Song mixes");
    assert_eq!(home.sections[0].items.len(), 10);
    assert_eq!(home.sections[1].items.len(), 20);
    for item in home.sections.iter().flat_map(|s| &s.items) {
        assert!(!item.title.is_empty(), "every item must have a title");
    }
    assert!(
        home.sections
            .iter()
            .flat_map(|s| &s.items)
            .any(|i| !i.id.is_empty() && !i.thumbnails.is_empty()),
        "at least one item must carry an id and thumbnails"
    );
}

#[test]
fn parse_search_fixture_returns_results() {
    let json: serde_json::Value = serde_json::from_str(&fixture("innertube-search.json")).unwrap();
    let search = parse_search_response(&json, "payung teduh").unwrap();
    assert!(search.success);
    assert_eq!(search.query, "payung teduh");
    assert!(search.results.len() >= 20, "got {}", search.results.len());
    assert_eq!(search.results[0].title, "Payung Teduh");
    assert!(
        search
            .results
            .iter()
            .any(|i| i.item_type == "song" && !i.id.is_empty() && !i.thumbnails.is_empty()),
        "at least one song result with id + thumbnail"
    );
    assert!(
        search
            .results
            .iter()
            .any(|i| i.item_type == "artist" && i.title == "Payung Teduh"),
        "artist result for Payung Teduh must be present"
    );
}

#[test]
fn parse_player_fixture_returns_stream() {
    let json: serde_json::Value = serde_json::from_str(&fixture("innertube-player.json")).unwrap();
    let stream = parse_player_response(&json, "BLQPNaBklGA").unwrap();
    assert_eq!(stream.id, "BLQPNaBklGA");
    assert_eq!(stream.title, "Negoro Angin");
    assert!(
        stream.author.contains("Denny Caknan"),
        "author: {}",
        stream.author
    );
    assert_eq!(stream.duration_seconds, Some(313));
    assert_eq!(stream.duration.as_deref(), Some("5:13"));
    // Best audio = opus itag 251, like ytapi's best format.
    assert_eq!(stream.best.itag, Some(251));
    assert!(stream.best.mime_type.starts_with("audio/webm"));
    assert!(stream.best.url.starts_with("https://"));
    assert_eq!(stream.expires_in_seconds, 21540);
    assert!(stream.expires_at.is_some());
    assert!(!stream.is_expired_soon(60));
}

#[test]
fn parse_player_unplayable_is_clear_error() {
    let json: serde_json::Value = serde_json::from_str(
        r#"{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm your age"}}"#,
    )
    .unwrap();
    let err = parse_player_response(&json, "xxxx").unwrap_err();
    let msg = format!("{err}");
    assert!(
        msg.contains("LOGIN_REQUIRED"),
        "error must name the status, got: {msg}"
    );
}

#[test]
fn parse_player_no_audio_is_clear_error() {
    let json: serde_json::Value = serde_json::from_str(
        r#"{"playabilityStatus":{"status":"OK"},"streamingData":{"expiresInSeconds":21540,"adaptiveFormats":[{"itag":137,"mimeType":"video/mp4; codecs=\"avc1.640028\"","url":"https://example.com/v","bitrate":1000}]},"videoDetails":{"videoId":"xxxx","title":"T","author":"A","lengthSeconds":"10"}}"#,
    )
    .unwrap();
    let err = parse_player_response(&json, "xxxx").unwrap_err();
    assert!(
        format!("{err}").contains("tidak ada stream audio"),
        "got: {err}"
    );
}

// --- Live tests (ignored by default; need network + YouTube) -----------

#[test]
#[ignore]
fn live_local_home_search_audio() {
    let local = LocalClient::new().unwrap();
    let home = local.home().unwrap();
    assert!(!home.sections.is_empty(), "local home must have sections");

    let search = local.search("payung teduh", None).unwrap();
    assert!(!search.results.is_empty());

    let audio = local.audio("BLQPNaBklGA").unwrap();
    assert!(audio.best.url.starts_with("https://"));
    assert!(!audio.is_expired_soon(60));
}

#[test]
#[ignore]
fn live_fallback_home_when_ytapi_dead() {
    // ytapi base URL is unreachable (connection refused) -> home must
    // still come back from the Lokal path, same shape (sections non-empty).
    let client = YtapiClient::with_base("http://127.0.0.1:9")
        .unwrap()
        .with_fallback();
    let home = client.home().unwrap();
    assert!(!home.sections.is_empty());
    assert!(client.fallback_active(), "fallback flag must be set");
}

#[test]
#[ignore]
fn live_fallback_search_and_audio_when_ytapi_dead() {
    let client = YtapiClient::with_base("http://127.0.0.1:9")
        .unwrap()
        .with_fallback();
    let search = client.search("payung teduh", None).unwrap();
    assert!(!search.results.is_empty());
    let audio = client.audio("BLQPNaBklGA").unwrap();
    assert!(audio.best.url.starts_with("https://"));
    assert!(!audio.is_expired_soon(60));
}

#[test]
#[ignore]
fn live_both_dead_returns_clear_error_not_panic() {
    let local = LocalClient::with_bases("http://127.0.0.1:9", "http://127.0.0.1:9").unwrap();
    let client = YtapiClient::with_base("http://127.0.0.1:9")
        .unwrap()
        .with_fallback()
        .with_local_client(local);
    let err = client.home().unwrap_err();
    let msg = format!("{err}");
    assert!(
        msg.contains("ytapi") && msg.contains("Lokal"),
        "error must name both failed sources, got: {msg}"
    );
}
