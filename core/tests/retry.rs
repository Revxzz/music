//! Retry/backoff tests for YtapiClient (bug I5).
//!
//! A tiny local HTTP server (std TcpListener, no extra deps) returns
//! canned statuses; the client must retry 429/5xx with backoff, never
//! retry 4xx, and surface a dedicated rate-limit error when retries
//! are exhausted. No network beyond loopback.

use musictoday_core::api::YtapiClient;
use musictoday_core::models::Error;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

const SEARCH_OK: &str = r#"{"success":true,"query":"x","results":[]}"#;
const ERROR_BODY: &str = r#"{"success":false,"error":"boom","status":400}"#;

/// One canned response: (status, extra headers, body).
type Canned = (u16, Vec<(&'static str, &'static str)>, &'static str);

/// Start a server that answers each request with `responses[i]`
/// (the last entry repeats). Returns (port, request count).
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
            // Read the request headers (GET has no body).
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
                400 => "Bad Request",
                429 => "Too Many Requests",
                500 => "Internal Server Error",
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

fn client(port: u16) -> YtapiClient {
    YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_retry_policy(2, 10) // 2 retries, 10 ms base backoff — fast tests
}

#[test]
fn retries_429_then_succeeds() {
    let (port, count) = start_server(vec![
        (429, vec![], ERROR_BODY),
        (429, vec![], ERROR_BODY),
        (200, vec![], SEARCH_OK),
    ]);
    let result = client(port).search("x", None);
    assert!(
        result.is_ok(),
        "expected success after retries, got {result:?}"
    );
    assert_eq!(count.load(Ordering::SeqCst), 3);
}

#[test]
fn rate_limited_error_after_retries_exhausted() {
    let (port, count) = start_server(vec![(429, vec![("Retry-After", "0")], ERROR_BODY)]);
    let result = client(port).search("x", None);
    assert_eq!(count.load(Ordering::SeqCst), 3, "1 try + 2 retries");
    match result {
        Err(Error::RateLimited { retry_after_secs }) => {
            assert_eq!(retry_after_secs, Some(0));
        }
        other => panic!("expected Error::RateLimited, got {other:?}"),
    }
}

#[test]
fn no_retry_on_400() {
    let (port, count) = start_server(vec![(400, vec![], ERROR_BODY)]);
    let result = client(port).search("x", None);
    assert!(matches!(result, Err(Error::Api(_))));
    assert_eq!(count.load(Ordering::SeqCst), 1, "4xx must not be retried");
}

#[test]
fn retries_500_then_succeeds() {
    let (port, count) = start_server(vec![(500, vec![], ERROR_BODY), (200, vec![], SEARCH_OK)]);
    let result = client(port).search("x", None);
    assert!(
        result.is_ok(),
        "expected success after 500 retry, got {result:?}"
    );
    assert_eq!(count.load(Ordering::SeqCst), 2);
}
