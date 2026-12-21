//! Regression tests for revision round 2 (R2-VERIFICATION).
//!
//! Pins the Rust fixes of round 2 beyond what `success_flag.rs` and
//! `api_parsing.rs` already cover:
//! - M5: every remaining endpoint (lyrics/album/artist/playlist/moods)
//!   must surface HTTP 200 + `{"success": false}` as `Error::Api`
//!   (not a serde error, not a silent empty success), exactly once,
//!   with the envelope's message/status carried through; a missing
//!   `success` field stays OK.
//! - M6: key serde fields are required in the detail/track/mood shapes
//!   too (album url, song title, search/home item id/title, mood
//!   params, audio-format url) — a missing key must fail parsing.
//!
//! Local server only (std TcpListener, loopback) — same pattern as
//! core/tests/success_flag.rs. No network beyond loopback.

use musictoday_core::api::YtapiClient;
use musictoday_core::models::{
    parse_album, parse_artist, parse_audio, parse_home, parse_lyrics, parse_moods, parse_playlist,
    parse_search, parse_song, Error,
};
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

const SUCCESS_FALSE: &str = r#"{"success":false,"error":"boom","status":400}"#;
const SUCCESS_FALSE_NO_ERROR: &str = r#"{"success":false}"#;
const SUCCESS_FALSE_WITH_STATUS: &str = r#"{"success":false,"error":"nope","status":429}"#;

/// Start a server that always answers with `body` (status 200).
/// Returns (port, request count).
fn start_server(body: &'static str) -> (u16, Arc<AtomicUsize>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let count = Arc::new(AtomicUsize::new(0));
    let count2 = Arc::clone(&count);
    thread::spawn(move || {
        for stream in listener.incoming().take(20) {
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
            count2.fetch_add(1, Ordering::SeqCst);
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                body.len()
            );
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body.as_bytes());
            let _ = stream.flush();
        }
    });
    (port, count)
}

fn client(port: u16) -> YtapiClient {
    YtapiClient::with_base(&format!("http://127.0.0.1:{port}")).unwrap()
}

fn expect_api_boom<T: std::fmt::Debug>(result: Result<T, Error>) {
    match result {
        Err(Error::Api(e)) => assert_eq!(e.message, "boom"),
        other => panic!("expected Error::Api(boom), got {other:?}"),
    }
}

// ---- M5, live path: remaining endpoints -------------------------------

#[test]
fn lyrics_200_success_false_returns_api_error() {
    let (port, count) = start_server(SUCCESS_FALSE);
    let result = client(port).lyrics("id-1", "artist", "title");
    assert_eq!(count.load(Ordering::SeqCst), 1, "must not retry a 200");
    expect_api_boom(result);
}

#[test]
fn album_artist_playlist_moods_200_success_false_returns_api_error() {
    // success_flag.rs covers home/search/song/audio only; the other
    // endpoints must go through the same get_json check (M5).
    let (port, count) = start_server(SUCCESS_FALSE);
    let c = client(port);
    expect_api_boom(c.album("id-1"));
    expect_api_boom(c.artist("id-1"));
    expect_api_boom(c.playlist("id-1"));
    expect_api_boom(c.moods());
    assert_eq!(
        count.load(Ordering::SeqCst),
        4,
        "one request per endpoint, no retries on 200"
    );
}

#[test]
fn success_false_without_error_field_uses_default_message() {
    let (port, _) = start_server(SUCCESS_FALSE_NO_ERROR);
    match client(port).home() {
        Err(Error::Api(e)) => assert_eq!(e.message, "API returned success:false"),
        other => panic!("expected Error::Api(default message), got {other:?}"),
    }
}

#[test]
fn success_false_status_is_carried_into_api_error() {
    let (port, _) = start_server(SUCCESS_FALSE_WITH_STATUS);
    match client(port).search("x", None) {
        Err(Error::Api(e)) => {
            assert_eq!(e.message, "nope");
            assert_eq!(e.status, 429);
        }
        other => panic!("expected Error::Api(nope/429), got {other:?}"),
    }
}

// ---- M5, parse level: remaining parsers + missing flag is OK ----------

#[test]
fn parse_lyrics_album_artist_playlist_moods_reject_success_false() {
    for (name, r) in [
        ("lyrics", parse_lyrics(SUCCESS_FALSE).map(|_| ())),
        ("album", parse_album(SUCCESS_FALSE).map(|_| ())),
        ("artist", parse_artist(SUCCESS_FALSE).map(|_| ())),
        ("playlist", parse_playlist(SUCCESS_FALSE).map(|_| ())),
        ("moods", parse_moods(SUCCESS_FALSE).map(|_| ())),
    ] {
        match r {
            Err(Error::Api(e)) => assert_eq!(e.message, "boom", "{name}"),
            other => panic!("{name}: expected Error::Api(boom), got {other:?}"),
        }
    }
}

#[test]
fn parse_home_without_success_field_parses_ok() {
    // M5 rule: only an explicit `success: false` is rejected; a
    // missing flag must not break endpoints that do not send one.
    let ok = parse_home(r#"{"sections":[]}"#);
    assert!(ok.is_ok(), "missing success field must parse, got {ok:?}");
}

#[test]
fn parse_search_success_true_empty_parses_ok() {
    let ok = parse_search(r#"{"success":true,"results":[]}"#);
    assert!(
        ok.is_ok(),
        "success:true with empty results must parse, got {ok:?}"
    );
}

// ---- M6, parse level: key fields required in more shapes -------------

#[test]
fn parse_audio_track_format_missing_url_is_an_error() {
    // M6: AudioFormat.url is required — a track whose best format has
    // no URL must fail parsing, not hand the player an empty URL.
    let err = parse_audio(
        r#"{"success":true,"track":{"id":"x","best":{"itag":140,"mimeType":"audio/mp4"}}}"#,
    )
    .unwrap_err();
    assert!(
        err.to_string().contains("url"),
        "error must mention the missing 'url', got: {err}"
    );
}

#[test]
fn parse_search_item_missing_title_is_an_error() {
    let err = parse_search(r#"{"success":true,"results":[{"id":"x","type":"song"}]}"#).unwrap_err();
    assert!(
        err.to_string().contains("title"),
        "error must mention the missing 'title', got: {err}"
    );
}

#[test]
fn parse_home_section_item_missing_id_is_an_error() {
    let err = parse_home(
        r#"{"success":true,"sections":[{"title":"S","items":[{"title":"No id here"}]}]}"#,
    )
    .unwrap_err();
    assert!(
        err.to_string().contains("id"),
        "error must mention the missing 'id', got: {err}"
    );
}

#[test]
fn parse_song_detail_missing_title_is_an_error() {
    let err = parse_song(r#"{"success":true,"song":{"id":"x"}}"#).unwrap_err();
    assert!(
        err.to_string().contains("title"),
        "error must mention the missing 'title', got: {err}"
    );
}

#[test]
fn parse_album_missing_url_is_an_error() {
    let err = parse_album(r#"{"success":true,"album":{"id":"a1","title":"T"}}"#).unwrap_err();
    assert!(
        err.to_string().contains("url"),
        "error must mention the missing 'url', got: {err}"
    );
}

#[test]
fn parse_moods_mood_missing_params_is_an_error() {
    // M6: Mood.params is required (it is what mood() is called with).
    let err =
        parse_moods(r#"{"success":true,"total":1,"moods":[{"name":"Chill","browseId":"b1"}]}"#)
            .unwrap_err();
    assert!(
        err.to_string().contains("params"),
        "error must mention the missing 'params', got: {err}"
    );
}

#[test]
fn parse_playlist_track_missing_id_is_an_error() {
    let err = parse_playlist(
        r#"{"success":true,"playlist":{"id":"p1","title":"P","tracks":[{"title":"No id"}]}}"#,
    )
    .unwrap_err();
    assert!(
        err.to_string().contains("id"),
        "error must mention the missing 'id', got: {err}"
    );
}
