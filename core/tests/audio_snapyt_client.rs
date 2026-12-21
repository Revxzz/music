//! Regresi client-level untuk bentuk audio SnapYT (2026-12-21).
//!
//! `core/tests/audio_snapyt.rs` sudah mengunci PARSING
//! (`parse_audio`): itag null → None, MP3 320 kbps, expiry 3600,
//! URL kosong ditolak. File ini mengunci satu tingkat di atasnya:
//! `YtapiClient::audio()` ujung-ke-ujung lewat server loopback —
//! bentuk SnapYT yang sama harus lolos lewat client (termasuk stempel
//! `fetched_at_unix` M1), bentuk lama Opus tetap jalan, dan penolakan
//! M6 (URL kosong) + S-05 (URL non-https) tetap berlaku di jalur
//! client. Semua tes offline.

use musictoday_core::api::YtapiClient;
use musictoday_core::models::{now_unix_secs, parse_audio};
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::thread;

/// Server loopback yang menjawab tiap request dengan `body` (200).
/// Mengembalikan (port, jumlah request).
fn start_server(body: String) -> (u16, Arc<AtomicUsize>) {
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

fn snapyt_fixture() -> String {
    std::fs::read_to_string(format!(
        "{}/tests/fixtures/audio-snapyt.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .expect("fixture audio-snapyt.json missing")
}

fn old_sample() -> String {
    std::fs::read_to_string(format!(
        "{}/../docs/api-samples/audio.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .expect("old sample audio.json missing")
}

fn client(port: u16) -> YtapiClient {
    YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_retry_policy(0, 10)
}

#[test]
fn client_audio_returns_snapyt_shape_with_fetch_stamp() {
    let (port, count) = start_server(snapyt_fixture());
    let before = now_unix_secs();
    let audio = client(port).audio("BLQPNaBklGA").unwrap();
    let after = now_unix_secs();
    assert_eq!(count.load(Ordering::SeqCst), 1);

    assert_eq!(audio.id, "BLQPNaBklGA");
    // SnapYT: tidak ada itag, MP3 320 kbps, expiry 1 jam.
    assert_eq!(audio.best.itag, None);
    assert_eq!(audio.best.mime_type, "audio/mp3");
    assert_eq!(audio.best.bitrate, Some(320_000));
    assert!(audio.best.url.starts_with("https://"));
    assert!(audio.best.url.contains("snapyt.app"));
    assert_eq!(audio.expires_in_seconds, 3600);
    assert!(audio.expires_at.is_some(), "expiresAt harus ada");
    // M1: client menstempel waktu fetch — sisa umur dihitung dari sana.
    assert!(
        audio.fetched_at_unix >= before && audio.fetched_at_unix <= after,
        "fetched_at_unix harus waktu fetch, got {} ({}..={})",
        audio.fetched_at_unix,
        before,
        after
    );
    assert!(
        (3590..=3600).contains(&audio.remaining_secs()),
        "remaining_secs harus ~3600, got {}",
        audio.remaining_secs()
    );
    assert!(!audio.is_expired_soon(60));
}

#[test]
fn client_audio_legacy_opus_shape_still_works() {
    let (port, _) = start_server(old_sample());
    let audio = client(port).audio("BLQPNaBklGA").unwrap();
    assert_eq!(audio.best.itag, Some(251));
    assert!(audio.best.mime_type.starts_with("audio/webm"));
    assert_eq!(audio.expires_in_seconds, 21540);
    assert!(!audio.is_expired_soon(60));
}

#[test]
fn client_audio_empty_best_url_rejected() {
    // M6 di jalur client: URL kosong tetap error, bukan stream bisu.
    let empty_url = r#"{"success":true,"track":{"id":"x","best":{"itag":null,"mimeType":"audio/mp3","url":""}}}"#;
    let (port, _) = start_server(empty_url.to_string());
    let err = client(port).audio("x").unwrap_err();
    assert!(
        err.to_string().contains("empty best.url"),
        "error harus menyebut empty best.url, got: {err}"
    );
}

#[test]
fn client_audio_http_best_url_rejected() {
    // S-05 di jalur client: stream cleartext ditolak.
    let http_url = r#"{"success":true,"track":{"id":"x","best":{"itag":null,"mimeType":"audio/mp3","url":"http://example.com/a.mp3"}}}"#;
    let (port, _) = start_server(http_url.to_string());
    let err = client(port).audio("x").unwrap_err();
    assert!(
        err.to_string().contains("https"),
        "error harus menyebut https, got: {err}"
    );
}

#[test]
fn snapyt_fixture_envelope_shape_locked() {
    // Parser mengabaikan key-key ini, tapi bentuk amplop SnapYT
    // didokumentasikan di sini supaya perubahan backend ketahuan:
    // `audio` berisi SATU format yang identik dengan `best`,
    // `serverAbrStreamingUrl` null, dan tidak ada lagi `formats`.
    let v: serde_json::Value = serde_json::from_str(&snapyt_fixture()).unwrap();
    let track = &v["track"];
    let audio = track["audio"].as_array().expect("track.audio harus array");
    assert_eq!(audio.len(), 1, "track.audio harus tepat satu format");
    assert_eq!(
        audio[0], track["best"],
        "audio[0] harus identik dengan best"
    );
    assert!(track["serverAbrStreamingUrl"].is_null());
    assert!(track.get("formats").is_none(), "key formats harus hilang");
    // Dan parsing tetap lolos walau key-key itu ada/tidak ada.
    let parsed = parse_audio(&snapyt_fixture()).unwrap();
    assert_eq!(parsed.best.itag, None);
    assert_eq!(parsed.best.bitrate, Some(320_000));
}
