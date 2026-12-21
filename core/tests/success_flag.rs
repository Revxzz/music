//! Tests for bug M5 (+ REVISION-CANDIDATES #2): an HTTP 200 carrying
//! `{"success": false, ...}` must surface as `Error::Api`, not as a
//! confusing serde error (or, for home/search, a silent empty success).
//! Also pins that `api.rs` uses `envelope()` (via the parse_* helpers)
//! so a missing key is reported by name, not as "invalid type: null".
//!
//! Local server only (std TcpListener, loopback) — same pattern as
//! core/tests/retry.rs. No network beyond loopback.

use musictoday_core::api::YtapiClient;
use musictoday_core::models::Error;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

const SUCCESS_FALSE: &str = r#"{"success":false,"error":"boom","status":400}"#;
const SUCCESS_TRUE_NO_KEY: &str = r#"{"success":true}"#;

/// Start a server that always answers with `body` (status 200).
/// Returns (port, request count).
fn start_server(body: &'static str) -> (u16, Arc<AtomicUsize>) {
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

#[test]
fn home_200_success_false_returns_api_error() {
    let (port, count) = start_server(SUCCESS_FALSE);
    let result = client(port).home();
    assert_eq!(count.load(Ordering::SeqCst), 1, "must not retry a 200");
    match result {
        Err(Error::Api(e)) => assert_eq!(e.message, "boom"),
        other => panic!("expected Error::Api(boom), got {other:?}"),
    }
}

#[test]
fn search_200_success_false_returns_api_error() {
    let (port, count) = start_server(SUCCESS_FALSE);
    let result = client(port).search("x", None);
    assert_eq!(count.load(Ordering::SeqCst), 1, "must not retry a 200");
    match result {
        Err(Error::Api(e)) => assert_eq!(e.message, "boom"),
        other => panic!("expected Error::Api(boom), got {other:?}"),
    }
}

#[test]
fn song_200_success_true_without_song_key_names_the_key() {
    // REVISION-CANDIDATES #2: api.rs must use envelope(), so the error
    // names the missing key instead of "invalid type: null".
    let (port, _) = start_server(SUCCESS_TRUE_NO_KEY);
    let result = client(port).song("id-1");
    match result {
        Err(Error::Api(e)) => assert!(
            e.message.contains("missing key 'song'"),
            "error must name the missing key, got: {}",
            e.message
        ),
        other => panic!("expected Error::Api(missing key 'song'), got {other:?}"),
    }
}

#[test]
fn audio_200_success_true_without_track_key_names_the_key() {
    let (port, _) = start_server(SUCCESS_TRUE_NO_KEY);
    let result = client(port).audio("id-1");
    match result {
        Err(Error::Api(e)) => assert!(
            e.message.contains("missing key 'track'"),
            "error must name the missing key, got: {}",
            e.message
        ),
        other => panic!("expected Error::Api(missing key 'track'), got {other:?}"),
    }
}
