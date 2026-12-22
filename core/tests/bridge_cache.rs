//! FileCache wiring tests (F1, FINAL-REVIEW-2 §3).
//!
//! Before this fix `FileCache` was dead code at runtime: `with_cache`
//! had no production caller and `MusicToday::new()` built a client
//! with `cache: None`, so every `home()`/`search()` hit the network.
//! `MusicToday::new_with_cache(cache_dir)` (bridge.rs) now wires the
//! cache in; these tests prove the second call is served from cache.
//!
//! Offline tests use a local TcpListener server (pattern from
//! `core/tests/retry.rs`). The bridge-level proof needs the real API
//! (`MusicToday` hardcodes the ytapi base URL) and is a live test
//! (`#[ignore]`): it poisons the cache file with the recorded sample
//! after the first call and asserts the second call returns the
//! sample — which only happens if the bridge really reads the cache.

use musictoday_core::api::YtapiClient;
use musictoday_core::bridge::MusicToday;
use musictoday_core::cache::FileCache;
use musictoday_core::models::parse_home;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

/// Cache file name for the `home` key under the RUST3 C2 scheme
/// (`<tag>-<fnv1a-64(key)>.json`, see `cache.rs`): FNV-1a-64 of
/// "home" is 402d1bcc7e6f9d6e. The literal is pinned here on purpose
/// — if the scheme changes, these tests fail loudly instead of
/// silently testing nothing (a stale `home.json` would simply be
/// ignored by the new `path()`).
const HOME_CACHE_FILE: &str = "home-402d1bcc7e6f9d6e.json";

fn sample(name: &str) -> String {
    std::fs::read_to_string(format!(
        "{}/../docs/api-samples/{name}.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .unwrap_or_else(|e| panic!("missing sample {name}.json: {e}"))
}

fn tmpdir(name: &str) -> std::path::PathBuf {
    let dir = std::env::temp_dir().join(format!(
        "musictoday-bridge-cache-test-{name}-{}",
        std::process::id()
    ));
    let _ = std::fs::remove_dir_all(&dir);
    dir
}

/// Start a server that always answers 200 with `body`.
/// Returns (port, request count).
fn start_server(body: String) -> (u16, Arc<AtomicUsize>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let count = Arc::new(AtomicUsize::new(0));
    let count2 = Arc::clone(&count);
    thread::spawn(move || {
        for stream in listener.incoming().take(16) {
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

/// F1: `new_with_cache` constructs without touching the network and
/// creates the cache directory (FileCache::new does create_dir_all).
#[test]
fn new_with_cache_constructs_and_creates_dir() {
    let dir = tmpdir("construct");
    assert!(!dir.exists());
    let core = MusicToday::new_with_cache(dir.to_string_lossy().into_owned())
        .expect("new_with_cache must succeed");
    assert!(dir.exists(), "F1: new_with_cache must create the cache dir");
    assert!(!core.fallback_active());
}

/// F1: `home()` through the same `with_cache` chain the bridge uses
/// serves the second call from cache — 1 network request for 2 calls
/// — and writes the `home-<hash>.json` cache file (TTL 1h).
#[test]
fn home_second_call_served_from_cache() {
    let (port, count) = start_server(sample("home"));
    let dir = tmpdir("home");
    let c = YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_cache(FileCache::new(&dir))
        .with_retry_policy(0, 10);
    let first = c.home().expect("first home");
    let second = c.home().expect("second home");
    assert_eq!(first, second, "cached home must equal the first response");
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "F1: second home() must not hit the network again"
    );
    assert!(
        dir.join(HOME_CACHE_FILE).exists(),
        "F1: home() must write the cache file"
    );
}

/// F1 (live, `#[ignore]`): bridge-level proof. `MusicToday::
/// new_with_cache` hits the real API, writes `home-<hash>.json`, and the
/// second `home()` returns the POISONED cache content (the recorded
/// sample) instead of fresh live data — only possible if the bridge
/// client really reads the cache.
#[test]
#[ignore]
fn live_bridge_home_second_call_served_from_cache() {
    let dir = tmpdir("live-bridge");
    let core = MusicToday::new_with_cache(dir.to_string_lossy().into_owned())
        .expect("new_with_cache must succeed");
    let first = core.home().expect("live home() must succeed");
    assert!(!first.sections.is_empty());
    let cache_file = dir.join(HOME_CACHE_FILE);
    assert!(
        cache_file.exists(),
        "F1: bridge home() must write home-<hash>.json in the given dir"
    );
    // Poison the cache with the recorded sample, then call again.
    let sample_json = sample("home");
    std::fs::write(&cache_file, &sample_json).expect("poison cache file");
    let expected = parse_home(&sample_json).expect("sample must parse");
    let second = core.home().expect("second home() must succeed");
    assert_eq!(
        second, expected,
        "F1: second home() must be served from the cache file, not the network"
    );
}

/// C11 (sapu bug runtime 2026-12-22): entri cache yang isinya JSON
/// terpotong (tulis non-atomik + proses mati di tengah jalan) dulu
/// membuat `home()` gagal keras dengan `Error::Json` TANPA mencoba
/// jaringan — dan racun itu bertahan sampai TTL habis (1 jam).
/// Kini entri rusak dianggap miss: jaringan dicoba, respons segar
/// dikembalikan, dan file cache diganti isi yang valid.
#[test]
fn corrupt_cache_entry_is_treated_as_miss() {
    let (port, count) = start_server(sample("home"));
    let dir = tmpdir("corrupt");
    std::fs::create_dir_all(&dir).unwrap();
    std::fs::write(
        dir.join(HOME_CACHE_FILE),
        "{\"success\":true,\"sections\":[{",
    )
    .unwrap();
    let c = YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_cache(FileCache::new(&dir))
        .with_retry_policy(0, 10);
    let got = c
        .home()
        .expect("home() must recover from a corrupt cache entry");
    let expected = parse_home(&sample("home")).expect("sample must parse");
    assert_eq!(got, expected);
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "C11: corrupt cache entry must trigger exactly one network fetch"
    );
    // File racun sudah diganti isi yang valid — panggilan berikut
    // dilayani dari cache tanpa jaringan lagi.
    let second = c.home().expect("second home()");
    assert_eq!(second, expected);
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "second call must hit cache"
    );
}

/// C11: badan JSON valid tapi bentuknya tidak cocok dengan
/// `HomeResponse` (mis. API berubah bentuk) yang tertulis di cache
/// dulu meracuni semua panggilan berikut sampai TTL habis — karena
/// badan disimpan SEBELUM validasi bentuk. Kini badan seperti itu
/// dianggap miss dan tidak pernah disimpan.
#[test]
fn wrong_shape_cache_entry_is_treated_as_miss() {
    let (port, count) = start_server(sample("home"));
    let dir = tmpdir("wrong-shape");
    std::fs::create_dir_all(&dir).unwrap();
    std::fs::write(
        dir.join(HOME_CACHE_FILE),
        r#"{"success":true,"sections":"bukan-array"}"#,
    )
    .unwrap();
    let c = YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_cache(FileCache::new(&dir))
        .with_retry_policy(0, 10);
    let got = c
        .home()
        .expect("home() must recover from a wrong-shape cache entry");
    let expected = parse_home(&sample("home")).expect("sample must parse");
    assert_eq!(got, expected);
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "C11: wrong-shape cache entry must trigger exactly one network fetch"
    );
    let second = c.home().expect("second home()");
    assert_eq!(second, expected);
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "second call must hit cache"
    );
}
