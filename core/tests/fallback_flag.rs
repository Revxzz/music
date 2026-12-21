//! Fallback-flag reset tests (F5, FINAL-REVIEW-2 §3).
//!
//! Before this fix `fallback_active` was sticky: once any request
//! succeeded via the Local path it stayed `true` for the rest of the
//! process, so the "Mode cadangan" banner never disappeared even
//! after ytapi recovered. Now every successful primary ytapi request
//! resets the flag to false, so the banner reflects the LAST request.
//!
//! Both the ytapi side and the Local (Innertube) side are served by
//! local TcpListener servers — no network beyond loopback. The ytapi
//! server answers 500 (non-JSON body, so it is fallback-eligible) on
//! the first request and 200 afterwards; the Innertube server answers
//! POST /search and /browse with the recorded fixtures
//! (`core/tests/fixtures/innertube-*.json`).

use musictoday_core::api::YtapiClient;
use musictoday_core::local::LocalClient;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

const SEARCH_OK: &str = r#"{"success":true,"query":"x","results":[]}"#;
/// Non-JSON 500 body: `get_json` cannot parse it as `ApiError`, so it
/// surfaces `Error::Http(500)` — which IS fallback-eligible.
const PLAIN_500: &str = "internal error";

fn fixture(name: &str) -> Vec<u8> {
    std::fs::read(format!(
        "{}/tests/fixtures/{name}",
        env!("CARGO_MANIFEST_DIR")
    ))
    .unwrap_or_else(|e| panic!("missing fixture {name}: {e}"))
}

fn sample(name: &str) -> String {
    std::fs::read_to_string(format!(
        "{}/../docs/api-samples/{name}.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .unwrap_or_else(|e| panic!("missing sample {name}.json: {e}"))
}

/// Start a server whose response for request `i` (0-based) is picked
/// by `handler(i, path, body)`. Reads the full request body
/// (Content-Length) so POST clients are not cut off mid-send.
/// Returns (port, request count).
fn start_server<F>(handler: F) -> (u16, Arc<AtomicUsize>)
where
    F: Fn(usize, &str, &[u8]) -> (u16, Vec<u8>) + Send + Sync + 'static,
{
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let count = Arc::new(AtomicUsize::new(0));
    let count2 = Arc::clone(&count);
    let handler = Arc::new(handler);
    thread::spawn(move || {
        for stream in listener.incoming().take(32) {
            let mut stream = match stream {
                Ok(s) => s,
                Err(_) => continue,
            };
            // Read headers, then the body per Content-Length.
            let mut buf = Vec::new();
            let mut chunk = [0u8; 4096];
            let header_end = loop {
                match stream.read(&mut chunk) {
                    Ok(0) => break None,
                    Ok(n) => {
                        buf.extend_from_slice(&chunk[..n]);
                        if let Some(pos) = find_subslice(&buf, b"\r\n\r\n") {
                            break Some(pos + 4);
                        }
                    }
                    Err(_) => break None,
                }
            };
            let header_end = match header_end {
                Some(p) => p,
                None => continue,
            };
            let headers = String::from_utf8_lossy(&buf[..header_end]).into_owned();
            let path = headers
                .lines()
                .next()
                .unwrap_or("")
                .split_whitespace()
                .nth(1)
                .unwrap_or("")
                .to_string();
            let content_len = headers
                .lines()
                .find_map(|l| {
                    let (k, v) = l.split_once(':')?;
                    if k.trim().eq_ignore_ascii_case("content-length") {
                        v.trim().parse::<usize>().ok()
                    } else {
                        None
                    }
                })
                .unwrap_or(0);
            while buf.len() < header_end + content_len {
                match stream.read(&mut chunk) {
                    Ok(0) => break,
                    Ok(n) => buf.extend_from_slice(&chunk[..n]),
                    Err(_) => break,
                }
            }
            let body = buf[header_end..].to_vec();
            let i = count2.fetch_add(1, Ordering::SeqCst);
            let (status, resp_body) = handler(i, &path, &body);
            let reason = match status {
                200 => "OK",
                500 => "Internal Server Error",
                _ => "Status",
            };
            let head = format!(
                "HTTP/1.1 {status} {reason}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                resp_body.len()
            );
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(&resp_body);
            let _ = stream.flush();
        }
    });
    (port, count)
}

fn find_subslice(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    haystack.windows(needle.len()).position(|w| w == needle)
}

fn client(ytapi_port: u16, local_port: u16) -> YtapiClient {
    let local = LocalClient::with_bases(
        &format!("http://127.0.0.1:{local_port}"),
        &format!("http://127.0.0.1:{local_port}"),
    )
    .unwrap();
    YtapiClient::with_base(&format!("http://127.0.0.1:{ytapi_port}"))
        .unwrap()
        .with_fallback()
        .with_local_client(local)
        .with_retry_policy(0, 10) // no retries: request 1 must be the 500
}

/// F5 (search): flag goes true after a fallback success, then back
/// to false after the next primary ytapi success.
#[test]
fn fallback_flag_resets_after_primary_search_success() {
    let search_ok = SEARCH_OK.to_string();
    let (ytapi_port, _) = start_server(move |i, _path, _body| {
        if i == 0 {
            (500, PLAIN_500.as_bytes().to_vec())
        } else {
            (200, search_ok.as_bytes().to_vec())
        }
    });
    let search_fixture = fixture("innertube-search.json");
    let (local_port, _) = start_server(move |_i, _path, _body| (200, search_fixture.clone()));

    let c = client(ytapi_port, local_port);
    assert!(!c.fallback_active(), "flag starts false");

    let first = c.search("x", None);
    assert!(
        first.is_ok(),
        "first search must succeed via Lokal: {first:?}"
    );
    assert!(
        c.fallback_active(),
        "flag must be true after a fallback success"
    );

    let second = c.search("x", None);
    assert!(
        second.is_ok(),
        "second search must succeed via ytapi: {second:?}"
    );
    assert!(
        !c.fallback_active(),
        "F5: flag must reset to false once ytapi succeeds again"
    );
}

/// F5 (home): same reset behaviour on the home path — the banner on
/// the Home screen is the one the user actually sees.
#[test]
fn fallback_flag_resets_after_primary_home_success() {
    let home_json = sample("home");
    let (ytapi_port, _) = start_server(move |i, _path, _body| {
        if i == 0 {
            (500, PLAIN_500.as_bytes().to_vec())
        } else {
            (200, home_json.as_bytes().to_vec())
        }
    });
    let browse_fixture = fixture("innertube-browse.json");
    let (local_port, _) = start_server(move |_i, _path, _body| (200, browse_fixture.clone()));

    let c = client(ytapi_port, local_port);
    let first = c.home();
    assert!(
        first.is_ok(),
        "first home must succeed via Lokal: {first:?}"
    );
    assert!(!first.unwrap().sections.is_empty());
    assert!(
        c.fallback_active(),
        "flag must be true after a fallback success"
    );

    let second = c.home();
    assert!(
        second.is_ok(),
        "second home must succeed via ytapi: {second:?}"
    );
    assert!(
        !c.fallback_active(),
        "F5: flag must reset to false once ytapi succeeds again"
    );
}
