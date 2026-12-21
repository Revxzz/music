//! Total operation deadline tests (F7, FINAL-REVIEW-2 §3).
//!
//! Before this fix the 15s timeout applied PER attempt and 429/5xx
//! retried up to 3x, so one call on a slow server could block for
//! ~67s (4 attempts x 15s + backoff) before returning an error — and
//! `home()`/`audio()` would then try the Local fallback on top.
//! `YtapiClient` now enforces a TOTAL deadline per operation
//! (30s default, 20s for audio), checked between attempts and
//! bounding each in-flight attempt by the time left.
//!
//! Pattern (local TcpListener server, no extra deps) from
//! `core/tests/retry.rs`. No network beyond loopback.

use musictoday_core::api::YtapiClient;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant};

const SEARCH_OK: &str = r#"{"success":true,"query":"x","results":[]}"#;
const ERROR_BODY: &str = r#"{"success":false,"error":"boom","status":400}"#;

/// Start a server that answers every request with 429 immediately.
/// Returns (port, request count).
fn start_429_server() -> (u16, Arc<AtomicUsize>) {
    start_server(Duration::from_millis(0), 429, ERROR_BODY)
}

/// Start a server that sleeps `delay` before answering every request
/// with 429 — a server that responds, but slowly.
fn start_slow_429_server(delay: Duration) -> (u16, Arc<AtomicUsize>) {
    start_server(delay, 429, ERROR_BODY)
}

fn start_server(delay: Duration, status: u16, body: &'static str) -> (u16, Arc<AtomicUsize>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let count = Arc::new(AtomicUsize::new(0));
    let count2 = Arc::clone(&count);
    thread::spawn(move || {
        for stream in listener.incoming().take(256) {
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
            count2.fetch_add(1, Ordering::SeqCst);
            if !delay.is_zero() {
                thread::sleep(delay);
            }
            let head = format!(
                "HTTP/1.1 {status} Too Many Requests\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                body.len()
            );
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body.as_bytes());
            let _ = stream.flush();
        }
    });
    (port, count)
}

fn client(
    port: u16,
    max_retries: u8,
    op_deadline: Duration,
    audio_deadline: Duration,
) -> YtapiClient {
    YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_retry_policy(max_retries, 10) // tiny backoff — fast tests
        .with_operation_deadlines(op_deadline, audio_deadline)
}

/// F7: a server that answers 429 forever must NOT be retried until
/// the retry cap runs out at ~67s — the total deadline must stop it
/// at ~3s with a deadline error, even with 100 retries allowed.
#[test]
fn deadline_stops_endless_429_retries() {
    let (port, count) = start_429_server();
    let c = client(port, 100, Duration::from_secs(3), Duration::from_secs(2));
    let start = Instant::now();
    let err = c.search("x", None).unwrap_err();
    let elapsed = start.elapsed();
    let msg = format!("{err}");
    assert!(
        msg.contains("batas waktu"),
        "deadline error must say so, got: {msg}"
    );
    assert!(
        elapsed < Duration::from_secs(10),
        "F7: must finish well before the old ~67s worst case, took {elapsed:?}"
    );
    assert!(
        elapsed >= Duration::from_secs(2),
        "must actually wait until the deadline, took {elapsed:?}"
    );
    assert!(
        count.load(Ordering::SeqCst) > 4,
        "the DEADLINE (not the retry cap of 100) must stop the retries"
    );
}

/// F7: a server that takes 5s to answer each 429 must not stretch
/// the call past the deadline — the in-flight attempt itself is
/// bounded by the time left, so the call ends at ~3s, not 5s+.
#[test]
fn deadline_bounds_slow_429_server() {
    let (port, count) = start_slow_429_server(Duration::from_secs(5));
    let c = client(port, 100, Duration::from_secs(3), Duration::from_secs(2));
    let start = Instant::now();
    let err = c.search("x", None).unwrap_err();
    let elapsed = start.elapsed();
    let msg = format!("{err}");
    assert!(
        msg.contains("batas waktu"),
        "deadline error must say so, got: {msg}"
    );
    assert!(
        elapsed < Duration::from_secs(10),
        "F7: slow server must not stretch the call, took {elapsed:?}"
    );
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "only the first attempt may start — it is killed by the deadline"
    );
}

/// F7: audio uses its own SHORTER deadline (20s in production, 2s
/// here) — it must fail fast even when the general deadline is 30s,
/// so playback does not stall the player.
#[test]
fn audio_uses_shorter_deadline() {
    let (port, _count) = start_429_server();
    let c = client(port, 100, Duration::from_secs(30), Duration::from_secs(2));
    let start = Instant::now();
    let err = c.audio("BLQPNaBklGA").unwrap_err();
    let elapsed = start.elapsed();
    let msg = format!("{err}");
    assert!(
        msg.contains("batas waktu"),
        "deadline error must say so, got: {msg}"
    );
    assert!(
        elapsed < Duration::from_secs(8),
        "F7: audio must fail on ITS deadline, not the 30s general one, took {elapsed:?}"
    );
    assert!(
        elapsed >= Duration::from_secs(1),
        "must actually wait until the audio deadline, took {elapsed:?}"
    );
}

/// Sanity: retries that succeed WITHIN the deadline still succeed —
/// the deadline must not break the normal retry path (bug I5).
#[test]
fn retries_still_succeed_within_deadline() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let count = Arc::new(AtomicUsize::new(0));
    let count2 = Arc::clone(&count);
    thread::spawn(move || {
        for stream in listener.incoming().take(8) {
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
            let (status, body): (u16, &str) = if i < 2 {
                (429, ERROR_BODY)
            } else {
                (200, SEARCH_OK)
            };
            let reason = if status == 200 {
                "OK"
            } else {
                "Too Many Requests"
            };
            let head = format!(
                "HTTP/1.1 {status} {reason}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                body.len()
            );
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body.as_bytes());
            let _ = stream.flush();
        }
    });
    let c = client(port, 3, Duration::from_secs(5), Duration::from_secs(5));
    let result = c.search("x", None);
    assert!(result.is_ok(), "429,429,200 must succeed: {result:?}");
    assert_eq!(count.load(Ordering::SeqCst), 3);
}
