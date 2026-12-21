//! Domain switch — wiring base URL di level loopback.
//!
//! Pindah base URL dari `https://ytapi.apime.cyou` ke
//! `https://yt.apime.cyou` (alias domain yang sama, 2026-12-21).
//! Tes konstanta `BASE_URL` + tes live `#[ignore]` atas domain baru
//! sudah dikunci worker lain di `core/tests/api_domain_switch.rs`
//! (JANGAN diduplikasi di sini). File ini mengunci sisi yang belum
//! teruji di sana: client benar-benar membangun request dari base URL
//! yang dikonfigurasi — path `/api/music/...` menempel pada base,
//! bukan hardcode domain lama — dan base ber-`/` akhir tidak
//! menggandakan slash. Semua tes offline (loopback, pola
//! `core/tests/retry.rs`).

use musictoday_core::api::YtapiClient;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;

const SEARCH_OK: &str = r#"{"success":true,"query":"payung teduh","results":[]}"#;
const HOME_OK: &str = r#"{"success":true,"sections":[]}"#;

/// Server loopback yang menjawab tiap request dengan `body` dan
/// merekam request target (`GET /api/music/...?q=...`) tiap request.
/// Mengembalikan (port, jumlah request, daftar target yang direkam).
fn start_server(body: &'static str) -> (u16, Arc<AtomicUsize>, Arc<Mutex<Vec<String>>>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let count = Arc::new(AtomicUsize::new(0));
    let count2 = Arc::clone(&count);
    let targets: Arc<Mutex<Vec<String>>> = Arc::new(Mutex::new(Vec::new()));
    let targets2 = Arc::clone(&targets);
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
            let request = String::from_utf8_lossy(&buf[..got]).into_owned();
            let target = request
                .lines()
                .next()
                .unwrap_or("")
                .split_whitespace()
                .nth(1)
                .unwrap_or("")
                .to_string();
            targets2.lock().unwrap().push(target);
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
    (port, count, targets)
}

fn client(port: u16) -> YtapiClient {
    YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_retry_policy(0, 10)
}

#[test]
fn home_uses_configured_base_url_path() {
    let (port, count, targets) = start_server(HOME_OK);
    let home = client(port).home().unwrap();
    assert!(home.sections.is_empty());
    assert_eq!(count.load(Ordering::SeqCst), 1);
    assert_eq!(targets.lock().unwrap()[0], "/api/music/home");
}

#[test]
fn search_sends_query_to_configured_base() {
    let (port, count, targets) = start_server(SEARCH_OK);
    let search = client(port).search("payung teduh", None).unwrap();
    assert_eq!(search.query, "payung teduh");
    assert_eq!(count.load(Ordering::SeqCst), 1);
    let target = &targets.lock().unwrap()[0];
    assert!(
        target.starts_with("/api/music/search?"),
        "target harus /api/music/search?... , got: {target}"
    );
    assert!(
        target.contains("q=payung"),
        "query q harus ikut terkirim, got: {target}"
    );
}

#[test]
fn audio_uses_configured_base_url_path() {
    let audio_json = std::fs::read_to_string(format!(
        "{}/tests/fixtures/audio-snapyt.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .expect("fixture audio-snapyt.json missing");
    let audio_json: &'static str = Box::leak(audio_json.into_boxed_str());
    let (port, count, targets) = start_server(audio_json);
    let audio = client(port).audio("BLQPNaBklGA").unwrap();
    assert_eq!(audio.id, "BLQPNaBklGA");
    assert_eq!(count.load(Ordering::SeqCst), 1);
    let target = &targets.lock().unwrap()[0];
    assert!(
        target.starts_with("/api/music/audio?"),
        "target harus /api/music/audio?... , got: {target}"
    );
    assert!(
        target.contains("id=BLQPNaBklGA"),
        "query id harus ikut terkirim, got: {target}"
    );
}

#[test]
fn trailing_slash_base_does_not_double_slash() {
    // with_base memangkas '/' akhir — request harus tetap
    // `/api/music/home`, bukan `//api/music/home`.
    let (port, _, targets) = start_server(HOME_OK);
    let c = YtapiClient::with_base(&format!("http://127.0.0.1:{port}/"))
        .unwrap()
        .with_retry_policy(0, 10);
    c.home().unwrap();
    assert_eq!(targets.lock().unwrap()[0], "/api/music/home");
}
