//! Search-cache tests for ruling M7 (2026-12-20 22:56 WIB, LEDGER.md).
//!
//! Ruling M7 (BARU, menggantikan ruling lama "search tanpa cache"):
//! `search()` DI-CACHE dengan TTL PENDEK 300 detik, kunci per
//! query+filter (`search:<query>:<filter>`).
//!
//! Status saat file ini ditulis: RED — `search()` di `core/src/api.rs`
//! masih memakai `get_json` langsung (tanpa cache), jadi tes (a) GAGAL
//! terhadap kode saat ini. Tes (b) dan (c) LULUS sebelum implementasi
//! secara trivial (tanpa cache, semua panggilan memang ke jaringan);
//! mereka adalah penjaga regresi terhadap kunci yang terlalu luas
//! (mis. kunci tanpa query, atau tanpa filter), bukan tes RED.
//! Tes (d) ditandai manual (`#[ignore]`): TTL 300 detik belum bisa
//! disuntik dari luar — lihat catatan di tes tersebut.
//!
//! Pola server lokal (TcpListener, tanpa dependensi tambahan) diambil
//! dari `core/tests/retry.rs`. Tidak ada jaringan selain loopback.

use musictoday_core::api::YtapiClient;
use musictoday_core::cache::FileCache;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

/// TTL ruling M7: 300 detik. Belum ada konstanta / setter untuk ini di
/// `api.rs` (belum diimplementasikan); tes (d) memakai literal ini.
const SEARCH_TTL_SECS: u64 = 300;

const SEARCH_OK: &str = r#"{"success":true,"query":"x","results":[]}"#;

/// Start a server that always answers 200 with SEARCH_OK.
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
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                SEARCH_OK.len()
            );
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(SEARCH_OK.as_bytes());
            let _ = stream.flush();
        }
    });
    (port, count)
}

fn tmpdir(name: &str) -> std::path::PathBuf {
    let dir = std::env::temp_dir().join(format!(
        "musictoday-search-cache-test-{name}-{}",
        std::process::id()
    ));
    let _ = std::fs::remove_dir_all(&dir);
    dir
}

/// Client dengan cache file (seperti pemakaian produksi) dan tanpa retry,
/// supaya hitungan request = jumlah panggilan `search()` yang sampai ke
/// jaringan, tanpa noise retry.
fn client(port: u16, cache_dir: &str) -> YtapiClient {
    YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_cache(FileCache::new(tmpdir(cache_dir)))
        .with_retry_policy(0, 10)
}

/// (a) RED: dua `search()` dengan query+filter sama dalam 300 detik
/// hanya boleh menghasilkan 1 panggilan jaringan — panggilan kedua
/// harus disajikan dari cache.
#[test]
fn same_query_and_filter_is_cached_within_ttl() {
    let (port, count) = start_server();
    let c = client(port, "same");
    let first = c.search("x", None);
    assert!(first.is_ok(), "first search failed: {first:?}");
    let second = c.search("x", None);
    assert!(second.is_ok(), "second search failed: {second:?}");
    assert_eq!(first.unwrap(), second.unwrap(), "cached result must match");
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "M7: same query+filter within 300s must hit the cache (1 network call)"
    );
}

/// (a, varian filter): query+filter sama dengan filter terisi juga
/// harus di-cache — kunci mencakup filter, bukan hanya query.
#[test]
fn same_query_and_filter_with_filter_is_cached() {
    let (port, count) = start_server();
    let c = client(port, "same-filter");
    assert!(c.search("x", Some("songs")).is_ok());
    assert!(c.search("x", Some("songs")).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        1,
        "M7: same query+filter (with filter) within 300s must hit the cache"
    );
}

/// (b) Query berbeda harus memanggil jaringan terpisah (kunci mencakup
/// query). Lulus sebelum implementasi secara trivial; penjaga regresi
/// terhadap kunci yang mengabaikan query.
#[test]
fn different_query_is_a_separate_network_call() {
    let (port, count) = start_server();
    let c = client(port, "diff-query");
    assert!(c.search("x", None).is_ok());
    assert!(c.search("y", None).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "different queries must not share a cache entry"
    );
}

/// (c) Filter berbeda dengan query sama harus memanggil jaringan
/// terpisah (kunci mencakup filter). Lulus sebelum implementasi secara
/// trivial; penjaga regresi terhadap kunci tanpa filter — implementasi
/// yang mengunci hanya pada query akan GAGAL di tes ini.
#[test]
fn different_filter_is_a_separate_network_call() {
    let (port, count) = start_server();
    let c = client(port, "diff-filter");
    assert!(c.search("x", Some("songs")).is_ok());
    assert!(c.search("x", Some("albums")).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "M7: cache key must include the filter"
    );
}

/// (c, varian): `None` vs `Some` filter untuk query sama juga entri
/// cache yang berbeda.
#[test]
fn none_vs_some_filter_is_a_separate_network_call() {
    let (port, count) = start_server();
    let c = client(port, "none-vs-some");
    assert!(c.search("x", None).is_ok());
    assert!(c.search("x", Some("songs")).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "None filter and Some filter must not share a cache entry"
    );
}

/// RUST3 C2: query yang bertabrakan di bawah skema sanitasi file
/// lama ("a b" vs "a_b" sama-sama menjadi `search_a_b_none.json`)
/// harus memanggil jaringan masing-masing — panggilan kedua TIDAK
/// boleh disajikan hasil cache panggilan pertama.
#[test]
fn queries_colliding_under_old_sanitization_are_separate_network_calls() {
    let (port, count) = start_server();
    let c = client(port, "collide-space");
    assert!(c.search("a b", None).is_ok());
    assert!(c.search("a_b", None).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "RUST3 C2: 'a b' and 'a_b' must not share a cache entry"
    );
}

/// RUST3 C2 (ambiguitas pemisah): ("a:b", filter "c") dan ("a",
/// filter "b:c") dulu membangun string kunci yang IDENTIK
/// (`search:a:b:c`); kunci length-prefix harus memisahkan keduanya.
#[test]
fn query_filter_separator_ambiguity_is_a_separate_network_call() {
    let (port, count) = start_server();
    let c = client(port, "collide-sep");
    assert!(c.search("a:b", Some("c")).is_ok());
    assert!(c.search("a", Some("b:c")).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "RUST3 C2: ('a:b','c') and ('a','b:c') must not share a cache entry"
    );
}

/// (d) TES MANUAL (`#[ignore]`): setelah TTL 300 detik lewat, `search()`
/// dengan query+filter sama harus memanggil jaringan lagi.
///
/// Mengapa manual: TTL 300 detik saat ini TIDAK BISA disuntik —
/// tidak ada setter/konstanta TTL search di `api.rs`, dan `get_cached_q`
/// memakai `CACHE_TTL_SECS` (3600) secara hardcoded. Satu-satunya cara
/// menguji kedaluwarsa hari ini adalah menunggu 301 detik.
/// `cargo test --test search_cache -- --ignored` — durasi ±5 menit 1 detik.
/// Bila agen implementasi menambahkan TTL yang bisa disuntik (lihat
/// M7-PROPOSAL.md §3), ubah tes ini menjadi tes cepat: suntik TTL 1
/// detik, tidur 2 detik, lalu hapus `#[ignore]`.
#[test]
#[ignore = "manual: menunggu TTL 300 detik penuh; butuh TTL yang bisa disuntik agar cepat"]
fn search_is_fetched_again_after_ttl_expires() {
    let (port, count) = start_server();
    let c = client(port, "expired");
    assert!(c.search("x", None).is_ok());
    assert_eq!(count.load(Ordering::SeqCst), 1);
    std::thread::sleep(std::time::Duration::from_secs(SEARCH_TTL_SECS + 1));
    assert!(c.search("x", None).is_ok());
    assert_eq!(
        count.load(Ordering::SeqCst),
        2,
        "M7: after the 300s TTL expires, the same query must hit the network again"
    );
}
