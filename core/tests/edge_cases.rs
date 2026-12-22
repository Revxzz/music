//! Edge-case tests (QA Rust, agen #11) — expiry boundaries, cache
//! key sanitisation, parser edge inputs, and the Retry-After cap.
//!
//! Coverage this file adds over the existing suites:
//! - expiry: expires_in_seconds 0/1/59/60/61 with a fetch time in the
//!   past, plus the strict `< 60` boundary (bug M1).
//! - cache: traversal/space/unicode keys stay inside the cache dir;
//!   TTL 0 is always stale.
//! - parsing: empty `best` / empty URL in parse_audio; empty search
//!   results are OK; `{"success": false}` is Error::Api in every parser.
//! - retry: a huge Retry-After (3600s) is capped, never waited out
//!   (bug I5, MAX_BACKOFF_MS).
//!
//! RED TESTS (known gaps, left failing on purpose — do NOT weaken the
//! test to make them pass; fix the code instead):
//! 1. `parse_audio_empty_best_url_is_an_error` — parse_audio currently
//!    ACCEPTS `"best": {"itag": 251, "url": ""}` (empty String passes
//!    serde); the player would then try to play an empty URL (bug M6).
//! 2. `parse_download_success_false_is_api_error` — parse_download does
//!    NOT call check_success (unlike every other parser), so
//!    `{"success": false, ...}` surfaces as Error::Json
//!    ("missing field `video_id`") instead of Error::Api (bug M5).
//!
//! Local loopback servers only (same std TcpListener pattern as
//! core/tests/retry.rs). No network beyond loopback, no live API.

use musictoday_core::api::{YtapiClient, MAX_BACKOFF_MS};
use musictoday_core::cache::FileCache;
use musictoday_core::models::{
    now_unix_secs, parse_album, parse_artist, parse_audio, parse_download, parse_home,
    parse_lyrics, parse_mood, parse_moods, parse_playlist, parse_search, parse_song, AudioFormat,
    Error, SongStream,
};
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant};

const SUCCESS_FALSE: &str = r#"{"success":false,"error":"boom","status":400}"#;

// ---------------------------------------------------------------------------
// 1. Expiry boundaries
// ---------------------------------------------------------------------------

fn stream_with(expires_in_seconds: u64, fetched_at_unix: u64) -> SongStream {
    SongStream {
        id: "BLQPNaBklGA".to_string(),
        title: "Negoro Angin".to_string(),
        author: "Denny Caknan".to_string(),
        duration: Some("5:13".to_string()),
        duration_seconds: Some(313),
        expires_in_seconds,
        expires_at: None,
        best: AudioFormat {
            itag: Some(251),
            mime_type: "audio/webm; codecs=\"opus\"".to_string(),
            url: "https://example.com/videoplayback".to_string(),
            bitrate: Some(152_000),
            quality: Some("high".to_string()),
        },
        fetched_at_unix,
    }
}

#[test]
fn expiry_fetched_long_ago_has_zero_remaining_for_every_boundary_value() {
    // fetched_at_unix far in the past: elapsed dwarfs every expiry, so
    // remaining must saturate at 0 (never underflow) and every stream
    // counts as expiring soon — for expires_in_seconds 0, 1, 59, 60, 61.
    let long_ago = now_unix_secs().saturating_sub(1_000_000);
    for expires in [0u64, 1, 59, 60, 61] {
        let s = stream_with(expires, long_ago);
        assert_eq!(
            s.remaining_secs(),
            0,
            "expires={expires}: must saturate at 0"
        );
        assert!(
            s.is_expired_soon(60),
            "expires={expires} fetched long ago must be expiring soon"
        );
    }
}

#[test]
fn expiry_boundary_uses_strict_less_than_at_each_value() {
    // fetched_at_unix == 0 means "unknown fetch time": the stream is
    // treated as freshly fetched, so remaining == expires_in_seconds
    // exactly (no wall-clock involved — fully deterministic).
    // is_expired_soon(60) is strict `<`: 0/1/59 are soon, 60/61 are not.
    for (expires, soon) in [
        (0u64, true),
        (1, true),
        (59, true),
        (60, false),
        (61, false),
    ] {
        let s = stream_with(expires, 0);
        assert_eq!(s.remaining_secs(), expires, "expires={expires}");
        assert_eq!(
            s.is_expired_soon(60),
            soon,
            "expires={expires}: is_expired_soon(60) must be {soon}"
        );
    }
}

#[test]
fn expiry_fresh_fetch_near_the_boundary() {
    // fetched_at_unix = now: elapsed is 0 or 1 seconds (second-granularity
    // clock), so only values with 1s of slack on either side are asserted.
    let now = now_unix_secs();
    let s61 = stream_with(61, now);
    assert!(
        (60..=61).contains(&s61.remaining_secs()),
        "61s expiry, just fetched"
    );
    assert!(!s61.is_expired_soon(60), "60-61s left is NOT expiring soon");
    let s59 = stream_with(59, now);
    assert!(
        (58..=59).contains(&s59.remaining_secs()),
        "59s expiry, just fetched"
    );
    assert!(s59.is_expired_soon(60), "58-59s left IS expiring soon");
}

#[test]
fn expiry_future_fetch_time_is_treated_as_fresh_not_panic() {
    // Clock skew: fetched_at_unix ahead of now. elapsed saturates at 0,
    // so remaining is the full expiry and nothing underflows/panics.
    let future = now_unix_secs() + 3600;
    let s = stream_with(60, future);
    assert_eq!(s.remaining_secs(), 60);
    assert!(!s.is_expired_soon(60));
}

// ---------------------------------------------------------------------------
// 2. Cache: hostile keys + TTL 0
// ---------------------------------------------------------------------------

fn edge_tmpdir(name: &str) -> std::path::PathBuf {
    let dir = std::env::temp_dir().join(format!("musictoday-edge-cache-{name}"));
    let _ = std::fs::remove_dir_all(&dir);
    dir
}

#[test]
fn cache_traversal_keys_stay_inside_cache_dir() {
    // Keys that would escape the dir if used raw: ../, backslashes,
    // dot-runs. Every put must land inside the cache dir and round-trip.
    let parent = edge_tmpdir("traversal");
    let cache_dir = parent.join("cache");
    let cache = FileCache::new(&cache_dir);
    let keys = [
        "../../etc/passwd",
        "a/../../b",
        "..\\..\\windows",
        "....//....//x",
        "/absolute/path",
    ];
    for (i, key) in keys.iter().enumerate() {
        cache.put(key, &format!("body-{i}")).unwrap();
        assert_eq!(
            cache.get(key, 3600).as_deref(),
            Some(format!("body-{i}").as_str()),
            "key {key:?} must round-trip"
        );
    }
    // Nothing escaped: the parent dir contains exactly the cache dir.
    let entries: Vec<_> = std::fs::read_dir(&parent)
        .unwrap()
        .map(|e| e.unwrap().file_name())
        .collect();
    assert_eq!(
        entries,
        vec!["cache"],
        "no file may be written outside the cache dir"
    );
    // And the cache dir itself holds exactly one file per key.
    assert_eq!(std::fs::read_dir(&cache_dir).unwrap().count(), keys.len());
}

#[test]
fn cache_keys_with_spaces_and_unicode_round_trip() {
    let cache = FileCache::new(edge_tmpdir("unicode"));
    let keys = [
        "my song query",
        "lagu \u{1f3b5} caf\u{e9}",
        "a&b=c?d#e",
        "  leading/trailing  ",
    ];
    for (i, key) in keys.iter().enumerate() {
        cache.put(key, &format!("v{i}")).unwrap();
        assert_eq!(
            cache.get(key, 3600).as_deref(),
            Some(format!("v{i}").as_str())
        );
    }
}

#[test]
fn cache_ttl_zero_is_always_stale() {
    // TTL 0: even an entry written a millisecond ago is stale.
    let cache = FileCache::new(edge_tmpdir("ttl-zero"));
    cache.put("home", r#"{"success":true}"#).unwrap();
    assert_eq!(cache.get("home", 0), None, "TTL 0 must always miss");
    // Sanity: the same entry is fresh with a real TTL.
    assert_eq!(
        cache.get("home", 3600).as_deref(),
        Some(r#"{"success":true}"#)
    );
}

#[test]
fn cache_distinct_keys_that_sanitize_the_same_collide() {
    // RUST3 C2 (fixed wave/f2): "a/b" and "a_b" used to both sanitise
    // to "a_b.json", so the second put overwrote the first and one
    // request could be served another's cached data. The file name is
    // now `<tag>-<fnv1a-64(key)>.json`, so the two keys keep separate
    // entries — this test pins the FIXED behaviour.
    let cache_dir = edge_tmpdir("collision");
    let cache = FileCache::new(&cache_dir);
    cache.put("a/b", "first").unwrap();
    cache.put("a_b", "second").unwrap();
    assert_eq!(cache.get("a/b", 3600).as_deref(), Some("first"));
    assert_eq!(cache.get("a_b", 3600).as_deref(), Some("second"));
    assert_eq!(
        std::fs::read_dir(&cache_dir).unwrap().count(),
        2,
        "each key gets its own file"
    );
}

#[test]
fn cache_empty_key_stays_inside_dir() {
    let cache_dir = edge_tmpdir("empty-key");
    let cache = FileCache::new(&cache_dir);
    cache.put("", "empty").unwrap();
    assert_eq!(cache.get("", 3600).as_deref(), Some("empty"));
    assert_eq!(std::fs::read_dir(&cache_dir).unwrap().count(), 1);
}

// ---------------------------------------------------------------------------
// 3. Parsing edge inputs
// ---------------------------------------------------------------------------

#[test]
fn parse_audio_empty_best_object_is_an_error() {
    // `best: {}` — no itag, no url. Must fail, not parse a track with
    // an unplayable (defaulted) format.
    let err = parse_audio(r#"{"success":true,"track":{"id":"x","best":{}}}"#).unwrap_err();
    assert!(
        err.to_string().contains("itag") || err.to_string().contains("url"),
        "error must name the missing field, got: {err}"
    );
}

#[test]
fn parse_audio_null_best_is_an_error() {
    assert!(parse_audio(r#"{"success":true,"track":{"id":"x","best":null}}"#).is_err());
    assert!(parse_audio(r#"{"success":true,"track":null}"#).is_err());
}

// RED (known gap, bug M6): parse_audio currently ACCEPTS
// `"best": {"itag": 251, "url": ""}` — an empty String passes serde,
// so the player would be handed an empty stream URL. The fix is a
// post-parse validation (reject empty best.url) in models.rs.
#[test]
fn parse_audio_empty_best_url_is_an_error() {
    let result = parse_audio(
        r#"{"success":true,"track":{"id":"x","best":{"itag":251,"mimeType":"audio/webm","url":""}}}"#,
    );
    assert!(
        result.is_err(),
        "empty best.url must be an error, not a silent success — got Ok: {result:?}"
    );
}

#[test]
fn parse_search_empty_results_is_ok_with_empty_list() {
    // A query with no matches is a successful empty page, not an error.
    let search = parse_search(r#"{"success":true,"query":"zzz-no-match","results":[]}"#).unwrap();
    assert_eq!(search.query, "zzz-no-match");
    assert!(search.results.is_empty());
    assert!(search.top_result.is_none());
}

#[test]
fn parse_search_empty_results_without_query_field_is_ok() {
    let search = parse_search(r#"{"success":true,"results":[]}"#).unwrap();
    assert_eq!(search.query, "");
    assert!(search.results.is_empty());
}

/// Satu parser envelope -> () — alias agar tipenya tidak terlalu kompleks.
type EnvelopeParser = fn(&str) -> musictoday_core::models::Result<()>;

#[test]
fn success_false_is_api_error_in_every_envelope_parser() {
    // {"success": false} must surface as Error::Api carrying the
    // envelope's own message — in every parser, not just some.
    let parsers: Vec<(&str, EnvelopeParser)> = vec![
        ("parse_home", |j| parse_home(j).map(|_| ())),
        ("parse_search", |j| parse_search(j).map(|_| ())),
        ("parse_song", |j| parse_song(j).map(|_| ())),
        ("parse_audio", |j| parse_audio(j).map(|_| ())),
        ("parse_lyrics", |j| parse_lyrics(j).map(|_| ())),
        ("parse_album", |j| parse_album(j).map(|_| ())),
        ("parse_artist", |j| parse_artist(j).map(|_| ())),
        ("parse_playlist", |j| parse_playlist(j).map(|_| ())),
        ("parse_moods", |j| parse_moods(j).map(|_| ())),
        ("parse_mood", |j| parse_mood(j).map(|_| ())),
    ];
    for (name, parse) in parsers {
        match parse(SUCCESS_FALSE) {
            Err(Error::Api(e)) => assert_eq!(e.message, "boom", "{name}: wrong message"),
            other => panic!("{name}: expected Error::Api(boom), got {other:?}"),
        }
    }
}

// RED (known gap, bug M5): parse_download does NOT call check_success,
// unlike every other parser, so {"success": false} surfaces as
// Error::Json ("missing field `video_id`") instead of Error::Api.
// The fix is one check_success() call at the top of parse_download.
#[test]
fn parse_download_success_false_is_api_error() {
    match parse_download(SUCCESS_FALSE) {
        Err(Error::Api(e)) => assert_eq!(e.message, "boom"),
        other => panic!("parse_download: expected Error::Api(boom), got {other:?}"),
    }
}

// ---------------------------------------------------------------------------
// 4. Retry: a huge Retry-After must be capped, never waited out
// ---------------------------------------------------------------------------

/// One canned response: (status, extra headers, body).
type Canned = (u16, Vec<(&'static str, &'static str)>, &'static str);

/// Same tiny loopback server as core/tests/retry.rs.
fn start_server(responses: Vec<Canned>) -> (u16, Arc<AtomicUsize>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let count = Arc::new(AtomicUsize::new(0));
    let count2 = Arc::clone(&count);
    thread::spawn(move || {
        for stream in listener.incoming().take(10) {
            let mut stream = match stream {
                Ok(s) => s,
                Err(_) => continue,
            };
            let mut buf = [0u8; 8192];
            let mut got = 0usize;
            while got < buf.len() {
                match stream.read(&mut buf[got..]) {
                    Ok(0) => break,
                    Ok(n) => {
                        got += n;
                        if buf[..got].windows(4).any(|w| w == b"\r\n\r\n") {
                            break;
                        }
                    }
                    Err(_) => break,
                }
            }
            let i = count2.fetch_add(1, Ordering::SeqCst);
            let (status, headers, body) = &responses[if i < responses.len() {
                i
            } else {
                responses.len() - 1
            }];
            let reason = match status {
                200 => "OK",
                429 => "Too Many Requests",
                _ => "Status",
            };
            let mut head = format!(
                "HTTP/1.1 {status} {reason}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n",
                body.len()
            );
            for (k, v) in headers {
                head.push_str(&format!("{k}: {v}\r\n"));
            }
            head.push_str("\r\n");
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body.as_bytes());
            let _ = stream.flush();
        }
    });
    (port, count)
}

const SEARCH_OK: &str = r#"{"success":true,"query":"x","results":[]}"#;
const ERROR_BODY: &str = r#"{"success":false,"error":"boom","status":429}"#;

#[test]
fn retry_after_3600_is_capped_then_succeeds() {
    // Server asks for a 1-hour wait, twice. Uncapped this test would
    // take 2 hours; capped at MAX_BACKOFF_MS (5s) it takes ~10s.
    let (port, count) = start_server(vec![
        (429, vec![("Retry-After", "3600")], ERROR_BODY),
        (429, vec![("Retry-After", "3600")], ERROR_BODY),
        (200, vec![], SEARCH_OK),
    ]);
    let client = YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_retry_policy(2, 10);
    let started = Instant::now();
    let result = client.search("x", None);
    let elapsed = started.elapsed();
    assert!(
        result.is_ok(),
        "expected success after capped retries, got {result:?}"
    );
    assert_eq!(count.load(Ordering::SeqCst), 3, "1 try + 2 retries");
    // Two capped waits: at least ~2x the cap, well under the 2 hours an
    // uncapped client would sleep (generous upper bound for slow CI).
    let cap = Duration::from_millis(MAX_BACKOFF_MS);
    assert!(
        elapsed >= 2 * cap - Duration::from_millis(500),
        "waits must actually honour the cap (elapsed {elapsed:?})"
    );
    assert!(
        elapsed < 2 * cap + Duration::from_secs(10),
        "must NOT wait anywhere near 3600s (elapsed {elapsed:?})"
    );
}

#[test]
fn retry_after_3600_is_capped_when_retries_exhausted() {
    // All 429 with Retry-After: 3600, 1 retry: ~5s of waiting, then a
    // dedicated RateLimited error that still reports the server value.
    let (port, count) = start_server(vec![(429, vec![("Retry-After", "3600")], ERROR_BODY)]);
    let client = YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_retry_policy(1, 10);
    let started = Instant::now();
    let result = client.search("x", None);
    let elapsed = started.elapsed();
    assert_eq!(count.load(Ordering::SeqCst), 2, "1 try + 1 retry");
    match result {
        Err(Error::RateLimited { retry_after_secs }) => {
            assert_eq!(retry_after_secs, Some(3600));
        }
        other => panic!("expected Error::RateLimited, got {other:?}"),
    }
    let cap = Duration::from_millis(MAX_BACKOFF_MS);
    assert!(
        elapsed >= cap - Duration::from_millis(500),
        "wait must actually honour the cap (elapsed {elapsed:?})"
    );
    assert!(
        elapsed < cap + Duration::from_secs(10),
        "must NOT wait anywhere near 3600s (elapsed {elapsed:?})"
    );
}
