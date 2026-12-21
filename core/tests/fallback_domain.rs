//! Regresi fallback (ytapi → Lokal) setelah pindah domain.
//!
//! Pindah base URL ke `https://yt.apime.cyou` tidak boleh mengubah
//! perilaku fallback (Task 8): bila primer gagal dengan error yang
//! layak difallback (jaringan mati / 403 / 5xx), home/search/audio
//! tetap pulang dari jalur Lokal; bila primer gagal dengan 400/429,
//! TIDAK ada fallback. Versi live dari perilaku ini ada di
//! `core/tests/local_fallback.rs` (`live_fallback_*`, `#[ignore]`);
//! file ini adalah versi offline-nya (loopback, pola
//! `core/tests/fallback_flag.rs`) supaya terkunci di setiap run CI.
//! Aturan reset flag F5 sudah dikunci `fallback_flag.rs` — tidak
//! diduplikasi di sini.

use musictoday_core::api::YtapiClient;
use musictoday_core::local::LocalClient;
use musictoday_core::models::Error;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

const PLAIN_500: &str = "internal error";
const ERROR_400: &str = r#"{"success":false,"error":"invalid video id or url","status":400}"#;
const ERROR_429: &str = r#"{"success":false,"error":"rate limited","status":429}"#;

fn fixture(name: &str) -> Vec<u8> {
    std::fs::read(format!(
        "{}/tests/fixtures/{name}",
        env!("CARGO_MANIFEST_DIR")
    ))
    .unwrap_or_else(|e| panic!("missing fixture {name}: {e}"))
}

/// Server loopback yang menjawab tiap request dengan hasil
/// `handler(i, path, body)`; membaca body penuh (POST). Mengembalikan
/// (port, jumlah request).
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
                400 => "Bad Request",
                429 => "Too Many Requests",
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

/// Client dengan primer loopback + Lokal loopback (fixture Innertube).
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
        .with_retry_policy(0, 10) // tanpa retry: 1 percobaan primer saja
}

/// Server primer yang selalu 500 (fallback-eligible).
fn dead_primary() -> (u16, Arc<AtomicUsize>) {
    start_server(|_i, _path, _body| (500, PLAIN_500.as_bytes().to_vec()))
}

/// Server Lokal yang menjawab semua POST dengan fixture `name`.
fn local_fixture(name: &'static str) -> (u16, Arc<AtomicUsize>) {
    let data = fixture(name);
    start_server(move |_i, _path, _body| (200, data.clone()))
}

#[test]
fn fallback_home_on_500_uses_local() {
    let (ytapi_port, _) = dead_primary();
    let (local_port, local_count) = local_fixture("innertube-browse.json");
    let c = client(ytapi_port, local_port);
    assert!(!c.fallback_active(), "flag mulai false");

    let home = c.home().unwrap();
    assert!(!home.sections.is_empty(), "home harus pulang dari Lokal");
    assert!(
        local_count.load(Ordering::SeqCst) >= 1,
        "Lokal harus dipanggil"
    );
    assert!(c.fallback_active(), "flag harus true setelah fallback");
}

#[test]
fn fallback_search_and_audio_on_500_use_local() {
    let (ytapi_port, _) = dead_primary();
    let search_fixture = fixture("innertube-search.json");
    let player_fixture = fixture("innertube-player.json");
    // Satu server Lokal melayani search + player: bedakan dari path.
    let (local_port, _) = start_server(move |_i, path, _body| {
        if path.contains("search") {
            (200, search_fixture.clone())
        } else {
            (200, player_fixture.clone())
        }
    });
    let c = client(ytapi_port, local_port);

    let search = c.search("payung teduh", None).unwrap();
    assert_eq!(search.query, "payung teduh");
    assert!(!search.results.is_empty(), "search harus pulang dari Lokal");
    assert!(c.fallback_active());

    let audio = c.audio("BLQPNaBklGA").unwrap();
    assert_eq!(audio.id, "BLQPNaBklGA");
    assert!(audio.best.url.starts_with("https://"));
    assert!(!audio.is_expired_soon(60));
    assert!(c.fallback_active());
}

#[test]
fn no_fallback_on_400() {
    // 400 bukan fallback-eligible: error primer dikembalikan apa adanya,
    // jalur Lokal tidak pernah disentuh.
    let (ytapi_port, _) = start_server(|_i, _path, _body| (400, ERROR_400.as_bytes().to_vec()));
    let (local_port, local_count) = local_fixture("innertube-browse.json");
    let c = client(ytapi_port, local_port);

    let err = c.home().unwrap_err();
    assert!(
        matches!(err, Error::Api(_)),
        "400 harus jadi Error::Api, got: {err:?}"
    );
    assert!(
        err.to_string().contains("invalid video id"),
        "pesan error primer harus dipertahankan, got: {err}"
    );
    assert_eq!(
        local_count.load(Ordering::SeqCst),
        0,
        "Lokal tidak boleh dipanggil untuk 400"
    );
    assert!(!c.fallback_active());
}

#[test]
fn no_fallback_on_429() {
    // 429 bukan fallback-eligible: rate-limit dikembalikan apa adanya.
    let (ytapi_port, _) = start_server(|_i, _path, _body| (429, ERROR_429.as_bytes().to_vec()));
    let (local_port, local_count) = local_fixture("innertube-browse.json");
    let c = client(ytapi_port, local_port);

    let err = c.home().unwrap_err();
    assert!(
        matches!(err, Error::RateLimited { .. }),
        "429 harus jadi Error::RateLimited, got: {err:?}"
    );
    assert_eq!(
        local_count.load(Ordering::SeqCst),
        0,
        "Lokal tidak boleh dipanggil untuk 429"
    );
    assert!(!c.fallback_active());
}

#[test]
fn both_dead_returns_combined_error() {
    // Primer 500 + Lokal mati: error menyebut kedua sumber, bukan panic.
    let (ytapi_port, _) = dead_primary();
    let local = LocalClient::with_bases("http://127.0.0.1:9", "http://127.0.0.1:9").unwrap();
    let c = YtapiClient::with_base(&format!("http://127.0.0.1:{ytapi_port}"))
        .unwrap()
        .with_fallback()
        .with_local_client(local)
        .with_retry_policy(0, 10);

    let err = c.home().unwrap_err();
    let msg = format!("{err}");
    assert!(
        msg.contains("ytapi") && msg.contains("Lokal"),
        "error harus menyebut kedua sumber yang gagal, got: {msg}"
    );
    assert!(!c.fallback_active(), "flag tetap false bila keduanya gagal");
}
