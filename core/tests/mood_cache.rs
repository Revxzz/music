//! Mood-cache tests for RUST3 M7 (same key-collision category as C2).
//!
//! `mood()` used to key its cache on `params` alone
//! (`mood:{params}`), dropping `browse_id` — two calls with the same
//! params but different browseIds shared one entry and served the
//! wrong playlists. The key is now per params AND browse_id
//! (length-prefixed, like `search`).
//!
//! Mock-server pattern (TcpListener, loopback only) taken from
//! `core/tests/search_cache.rs`.

use musictoday_core::api::YtapiClient;
use musictoday_core::cache::FileCache;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

const MOOD_OK: &str = r#"{"success":true,"sections":[]}"#;

/// Start a server that always answers 200 with MOOD_OK.
/// Returns (port, request count).
fn start_server() -> (u16, Arc<AtomicUsize>) {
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
                MOOD_OK.len()
            );
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(MOOD_OK.as_bytes());
            let _ = stream.flush();
        }
    });
    (port, count)
}

fn tmpdir(name: &str) -> std::path::PathBuf {
    let dir = std::env::temp_dir().join(format!(
        "musictoday-mood-cache-test-{name}-{}",
        std::process::id()
    ));
    let _ = std::fs::remove_dir_all(&dir);
    dir
}

fn client(port: u16, cache_dir: &str) -> YtapiClient {
    YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_cache(FileCache::new(tmpdir(cache_dir)))
        .with_retry_policy(0, 10)
}

/// Same params + same browse_id within TTL: one network call.
#[test]
fn same_params_and_browse_id_is_cached() {
    let (port, count) = start_server();
    let c = client(port, "same");
    assert!(c.mood("params-1", Some("B1")).is_ok());
    assert!(c.mood("params-1", Some("B1")).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "same params+browse_id must hit the cache"
    );
}

/// RUST3 M7: same params but a different browse_id must NOT share
/// the cache entry — the second call must hit the network.
#[test]
fn different_browse_id_is_a_separate_network_call() {
    let (port, count) = start_server();
    let c = client(port, "diff-browse");
    assert!(c.mood("params-1", Some("B1")).is_ok());
    assert!(c.mood("params-1", Some("B2")).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "RUST3 M7: browse_id must be part of the mood cache key"
    );
}

/// Default browse_id (`None`) vs an explicit one must also be
/// separate entries.
#[test]
fn default_vs_explicit_browse_id_is_a_separate_network_call() {
    let (port, count) = start_server();
    let c = client(port, "default-vs-explicit");
    assert!(c.mood("params-1", None).is_ok());
    assert!(c.mood("params-1", Some("B-other")).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "None browse_id and an explicit browse_id must not share a cache entry"
    );
}

// (Integrasi, keputusan (d): skema kunci yang dipakai adalah
// length-prefix F2 — `mood:{len}:{params}:{browse_id}` — bukan
// `mood:{params}:{browse_id}` F3. Dua tes F3 di bawah menguji
// PERILAKU (entri berbeda per browse_id, dibuktikan dari isi
// respons), bukan format kunci, jadi berlaku apa adanya di atas
// skema F2. Server pembeda-isi F3 ditransplantasi sebagai
// `start_content_server`.)

fn sample(name: &str) -> String {
    std::fs::read_to_string(format!(
        "{}/../docs/api-samples/{name}.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .unwrap_or_else(|e| panic!("missing sample {name}.json: {e}"))
}

/// Server mood: `browseId=BROWSE_B` dijawab dengan judul section yang
/// berbeda dari `browseId` lain, agar tabrakan kunci cache terlihat
/// dari isi respons. Returns (port, request count).
fn start_content_server() -> (u16, Arc<AtomicUsize>) {
    let mood_a = sample("mood");
    // Judul section pertama di sample adalah "Coffee shop blends"
    // (lihat `mood_parses_sections_like_home`, tests/api_parsing.rs).
    let mood_b = mood_a.replace("Coffee shop blends", "Late night focus");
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
            let request = String::from_utf8_lossy(&buf[..got]).into_owned();
            let path = request
                .lines()
                .next()
                .unwrap_or("")
                .split_whitespace()
                .nth(1)
                .unwrap_or("")
                .to_string();
            count2.fetch_add(1, Ordering::SeqCst);
            let body = if path.contains("browseId=BROWSE_B") {
                mood_b.clone()
            } else {
                mood_a.clone()
            };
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

/// M7: `params` sama + `browse_id` berbeda harus menghasilkan entri
/// cache berbeda — panggilan kedua harus ke jaringan dan membawa
/// judul section-nya sendiri, bukan judul dari entri `browse_id` lain.
#[test]
fn mood_cache_key_includes_browse_id() {
    let (port, count) = start_content_server();
    let c = client(port, "browse-id");

    let first = c.mood("PARAMS", Some("BROWSE_A")).expect("first mood");
    assert_eq!(first.sections[0].title, "Coffee shop blends");

    let second = c.mood("PARAMS", Some("BROWSE_B")).expect("second mood");
    assert_eq!(
        second.sections[0].title, "Late night focus",
        "M7: browse_id berbeda tidak boleh berbagi entri cache"
    );
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "M7: browse_id berbeda harus memicu 2 panggilan jaringan"
    );

    // `params`+`browse_id` sama -> cache hit, tanpa jaringan lagi.
    let third = c.mood("PARAMS", Some("BROWSE_B")).expect("third mood");
    assert_eq!(third.sections[0].title, "Late night focus");
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "M7: params+browse_id sama harus dilayani dari cache"
    );
}

/// `None` (default `FEmusic_moods_and_genres_category`) adalah kunci
/// sendiri — bukan `BROWSE_A`/`BROWSE_B` — dan panggilan `None` kedua
/// juga di-cache.
#[test]
fn mood_cache_default_browse_id_is_its_own_key() {
    let (port, count) = start_content_server();
    let c = client(port, "browse-default");

    let first = c.mood("PARAMS", None).expect("first mood");
    assert_eq!(first.sections[0].title, "Coffee shop blends");
    let second = c.mood("PARAMS", None).expect("second mood");
    assert_eq!(second, first);
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "default browse_id: panggilan kedua harus dari cache"
    );

    // `BROWSE_A` eksplisit tetap kunci lain (1 request jaringan lagi).
    let third = c.mood("PARAMS", Some("BROWSE_A")).expect("third mood");
    assert_eq!(third.sections[0].title, "Coffee shop blends");
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "browse_id eksplisit tidak boleh memakai entri default"
    );
}
