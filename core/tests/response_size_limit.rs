//! S-02 (Fix Pass 4) — batas ukuran respons JSON.
//!
//! reqwest 0.12 tidak punya API batas body, jadi `get_json` / `post`
//! harus membaca body secara streaming dengan hitungan byte sendiri.
//! Header `Content-Length` TIDAK boleh dipercaya: dikontrol penyerang,
//! bisa absen (chunked) atau berbohong.
//!
//! Server di sini adalah TcpListener loopback seperti `retry.rs`.
//! Batas: [`MAX_RESPONSE_BODY_BYTES`] (10 MB) — lihat
//! `core/src/body_limit.rs` untuk justifikasi nilainya.
//!
//! Perilaku ambang yang didokumentasikan: body yang ukurannya TEPAT
//! sama dengan batas masih lolos; yang melewati batas walau 1 byte
//! ditolak dengan error yang menyebut batasnya.

use musictoday_core::api::YtapiClient;
use musictoday_core::body_limit::MAX_RESPONSE_BODY_BYTES;
use musictoday_core::local::LocalClient;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::thread;

/// Cara server mengirim body — untuk membuktikan Content-Length tidak
/// dipercaya: chunked (tanpa Content-Length) dan close-delimited
/// (tanpa Content-Length, baca sampai EOF) harus tetap dibatasi.
#[derive(Clone, Copy, PartialEq)]
enum Framing {
    ContentLength,
    Chunked,
    CloseDelimited,
}

/// Server sekali-pakai: menjawab tiap request dengan status 200 +
/// `body` yang sama, dengan framing yang dipilih. Mengembalikan port.
/// Untuk POST (LocalClient) server membaca dulu request body penuh
/// (sesuai Content-Length) sebelum menjawab, supaya client tidak kena
/// broken pipe saat server menutup koneksi.
fn start_server(body: Vec<u8>, framing: Framing) -> u16 {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    thread::spawn(move || {
        for stream in listener.incoming().take(10) {
            let mut stream = match stream {
                Ok(s) => s,
                Err(_) => continue,
            };
            // Baca request: header sampai \r\n\r\n, lalu body bila ada
            // Content-Length (POST Innertube).
            let mut buf = Vec::new();
            let mut chunk = [0u8; 8192];
            let mut header_end = None;
            while header_end.is_none() {
                match stream.read(&mut chunk) {
                    Ok(0) => break,
                    Ok(n) => {
                        buf.extend_from_slice(&chunk[..n]);
                        if let Some(pos) = find_subslice(&buf, b"\r\n\r\n") {
                            header_end = Some(pos + 4);
                        }
                    }
                    Err(_) => break,
                }
            }
            if let Some(end) = header_end {
                let headers = String::from_utf8_lossy(&buf[..end]).into_owned();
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
                let mut remaining = content_len.saturating_sub(buf.len() - end);
                while remaining > 0 {
                    let take = chunk.len().min(remaining);
                    match stream.read(&mut chunk[..take]) {
                        Ok(0) => break,
                        Ok(n) => remaining -= n,
                        Err(_) => break,
                    }
                }
            }
            let _ = match framing {
                Framing::ContentLength => {
                    let head = format!(
                        "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                        body.len()
                    );
                    stream
                        .write_all(head.as_bytes())
                        .and_then(|_| stream.write_all(&body))
                }
                Framing::Chunked => {
                    let head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n";
                    let mut out = head.as_bytes().to_vec();
                    for part in body.chunks(64 * 1024) {
                        out.extend_from_slice(format!("{:x}\r\n", part.len()).as_bytes());
                        out.extend_from_slice(part);
                        out.extend_from_slice(b"\r\n");
                    }
                    out.extend_from_slice(b"0\r\n\r\n");
                    stream.write_all(&out)
                }
                Framing::CloseDelimited => {
                    let head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n";
                    stream
                        .write_all(head.as_bytes())
                        .and_then(|_| stream.write_all(&body))
                }
            };
            let _ = stream.flush();
        }
    });
    port
}

fn find_subslice(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    haystack.windows(needle.len()).position(|w| w == needle)
}

/// JSON search valid dengan padding agar totalnya tepat `total` byte.
fn padded_search_json(total: usize) -> Vec<u8> {
    let prefix = r#"{"success":true,"query":"x","results":[],"pad":""#;
    let suffix = r#""}"#;
    assert!(
        total >= prefix.len() + suffix.len(),
        "total {total} too small for envelope"
    );
    let pad_len = total - prefix.len() - suffix.len();
    let mut s = String::with_capacity(total);
    s.push_str(prefix);
    s.push_str(&"x".repeat(pad_len));
    s.push_str(suffix);
    debug_assert_eq!(s.len(), total);
    s.into_bytes()
}

fn ytapi_client(port: u16) -> YtapiClient {
    YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
        .unwrap()
        .with_retry_policy(0, 10) // tanpa retry: 1 request per tes
}

fn assert_too_large<T: std::fmt::Debug>(result: Result<T, musictoday_core::models::Error>) {
    let err = result.expect_err("body di atas batas harus ditolak, bukan sukses");
    let msg = format!("{err}");
    assert!(
        msg.contains("10 MB") || msg.contains("10485760"),
        "error harus menyebut batas yang dilanggar, got: {msg}"
    );
}

#[test]
fn oversized_body_rejected() {
    let body = vec![b'x'; MAX_RESPONSE_BODY_BYTES + 1];
    let port = start_server(body, Framing::ContentLength);
    assert_too_large(ytapi_client(port).search("x", None));
}

#[test]
fn oversized_chunked_body_rejected_without_content_length() {
    // Tanpa Content-Length (chunked): batas tetap berlaku — header
    // tidak dipercaya, yang dihitung adalah byte yang benar-benar dibaca.
    let body = vec![b'x'; MAX_RESPONSE_BODY_BYTES + 1];
    let port = start_server(body, Framing::Chunked);
    assert_too_large(ytapi_client(port).search("x", None));
}

#[test]
fn oversized_body_without_content_length_rejected() {
    // Tanpa Content-Length dan tanpa chunked (baca sampai EOF): sama,
    // batas tetap berlaku.
    let body = vec![b'x'; MAX_RESPONSE_BODY_BYTES + 1];
    let port = start_server(body, Framing::CloseDelimited);
    assert_too_large(ytapi_client(port).search("x", None));
}

#[test]
fn body_just_under_limit_passes() {
    let body = padded_search_json(MAX_RESPONSE_BODY_BYTES - 100);
    let port = start_server(body, Framing::ContentLength);
    let result = ytapi_client(port).search("x", None);
    assert!(
        result.is_ok(),
        "body di bawah batas harus lolos, got {result:?}"
    );
}

#[test]
fn body_exactly_at_limit_passes() {
    // Ambang terdokumentasi: tepat di batas masih lolos, 1 byte di
    // atasnya ditolak (lihat oversized_body_rejected).
    let body = padded_search_json(MAX_RESPONSE_BODY_BYTES);
    let port = start_server(body, Framing::ContentLength);
    let result = ytapi_client(port).search("x", None);
    assert!(
        result.is_ok(),
        "body tepat di batas harus lolos, got {result:?}"
    );
}

#[test]
fn local_post_oversized_body_rejected() {
    // Jalur Lokal (post Innertube) memakai batas yang sama: respons
    // browse raksasa dari server harus ditolak sebelum diparse.
    let body = vec![b'x'; MAX_RESPONSE_BODY_BYTES + 1];
    let port = start_server(body, Framing::ContentLength);
    let base = format!("http://127.0.0.1:{port}");
    let local = LocalClient::with_bases(&base, &base).unwrap();
    assert_too_large(local.home());
}
