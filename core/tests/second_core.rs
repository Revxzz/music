//! F5 (gelombang rombak total 2026-12-22): `getEngine` boleh membangun
//! core KEDUA.
//!
//! Skenario produksi: `PlaybackService.getEngine` memakai instance
//! `MusicToday` bersama milik `MusicTodayApp`, TAPI jalur fallback-nya
//! (`RustAudioSource()` tanpa argumen, plus default `MusicToday()` di
//! `RustMusicRepository` / `RustDownloadUrlProvider`) membangun core
//! kedua bila core bersama belum siap. Dua core hidup bersamaan harus
//! aman: pemanggilan kedua tidak boleh merusak state core pertama
//! dan tidak boleh crash.
//!
//! Satu-satunya state bersama antar core adalah direktori cache file
//! (dua `new_with_cache(dir-yang-sama)`); sisanya per-instance
//! (pool reqwest sendiri, flag `fallback_active` sendiri —
//! `YtapiClient` tidak punya global/static). Sebelum perbaikan ini
//! `FileCache::put` menulis LANGSUNG ke file akhir, jadi dua core
//! yang menulis kunci yang sama bersamaan bisa menghasilkan badan
//! tercampur/terpotong (racun yang dulu ditangani C11). `put` kini
//! atomik (temp + rename) — tes di sini membuktikannya.
//!
//! Semua tes offline: server mock loopback (pola `bridge_cache.rs`)
//! dan cache lokal; tidak ada panggilan ke API asli.

use musictoday_core::api::YtapiClient;
use musictoday_core::bridge::MusicToday;
use musictoday_core::cache::FileCache;
use musictoday_core::models::parse_home;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::{Arc, Barrier};
use std::thread;

fn tmpdir(name: &str) -> std::path::PathBuf {
    let dir = std::env::temp_dir().join(format!(
        "musictoday-second-core-test-{name}-{}",
        std::process::id()
    ));
    let _ = std::fs::remove_dir_all(&dir);
    dir
}

fn sample(name: &str) -> String {
    std::fs::read_to_string(format!(
        "{}/../docs/api-samples/{name}.json",
        env!("CARGO_MANIFEST_DIR")
    ))
    .unwrap_or_else(|e| panic!("missing sample {name}.json: {e}"))
}

/// Server mock yang selalu menjawab 200 dengan `body`.
/// Menerima sampai 64 koneksi (tes konkurensi memanggil `home()`
/// berkali-kali dari banyak thread).
fn start_server(body: String) -> u16 {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    thread::spawn(move || {
        for stream in listener.incoming().take(64) {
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
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                body.len()
            );
            let _ = stream.write_all(head.as_bytes());
            let _ = stream.write_all(body.as_bytes());
            let _ = stream.flush();
        }
    });
    port
}

/// F5: dua `MusicToday` (satu dengan cache, satu tanpa) plus dua
/// `new_with_cache` di direktori YANG SAMA bisa hidup bersamaan —
/// konstruksi semuanya berhasil, dan state per-instance (flag
/// `fallback_active`) tidak saling mengganggu: keduanya tetap false
/// karena belum ada request yang berhasil lewat jalur Lokal.
#[test]
fn two_cores_coexist_without_shared_state() {
    let dir = tmpdir("construct");
    let first = MusicToday::new_with_cache(dir.to_string_lossy().into_owned()).expect("core 1");
    let second = MusicToday::new_with_cache(dir.to_string_lossy().into_owned()).expect("core 2");
    let third = MusicToday::new().expect("core 3 tanpa cache");
    let fourth = MusicToday::new().expect("core 4 tanpa cache");
    assert!(dir.exists(), "new_with_cache harus membuat direktori cache");
    for (i, core) in [&first, &second, &third, &fourth].iter().enumerate() {
        assert!(
            !core.fallback_active(),
            "core {}: fallback_active harus false sebelum ada request",
            i + 1
        );
    }
    // Core pertama tetap utuh setelah core kedua dibangun: flag-nya
    // tidak berubah dan direktorinya tidak rusak oleh konstruksi kedua.
    assert!(!first.fallback_active());
    assert!(dir.is_dir());
}

/// F5: dua `FileCache` (dua core) di direktori yang sama menulis kunci
/// yang sama dari 8 thread bersamaan — setiap `get` hanya boleh
/// melihat SATU badan lengkap (A atau B), tidak pernah badan
/// tercampur/terpotong; isi akhir file juga harus satu badan lengkap.
/// Dengan `put` non-atomik lama, tulis 256 KiB yang bersamaan ke satu
/// path hampir pasti tercampur.
#[test]
fn two_caches_same_dir_concurrent_put_never_tears() {
    let dir = tmpdir("tear");
    let body_a = format!(r#"{{"k":"{}"}}"#, "a".repeat(256 * 1024));
    let body_b = format!(r#"{{"k":"{}"}}"#, "b".repeat(256 * 1024));
    assert_ne!(body_a, body_b);
    let cache_a = Arc::new(FileCache::new(&dir));
    let cache_b = Arc::new(FileCache::new(&dir));
    let barrier = Arc::new(Barrier::new(8));
    let mut handles = Vec::new();
    for t in 0..8 {
        let (ca, cb, bar) = (
            Arc::clone(&cache_a),
            Arc::clone(&cache_b),
            Arc::clone(&barrier),
        );
        let (a, b) = (body_a.clone(), body_b.clone());
        handles.push(thread::spawn(move || {
            bar.wait();
            for _ in 0..25 {
                let cache = if t % 2 == 0 { &ca } else { &cb };
                let body = if t % 2 == 0 { &a } else { &b };
                cache.put("home", body).expect("put harus berhasil");
                match cache.get("home", 3600) {
                    Some(got) => assert!(
                        got == a || got == b,
                        "get di tengah tulis bersamaan harus mengembalikan SATU badan lengkap, bukan campuran (panjang {})",
                        got.len()
                    ),
                    None => panic!("get tidak boleh miss: tidak ada evict/invalidate di tes ini"),
                }
            }
        }));
    }
    for h in handles {
        h.join().expect("thread penulis tidak boleh panic");
    }
    let final_body = cache_a.get("home", 3600).expect("isi akhir harus ada");
    assert!(
        final_body == body_a || final_body == body_b,
        "isi akhir file harus satu badan lengkap"
    );
    // Tidak ada file sementara yang tertinggal: tiap `put` memindahkan
    // temp-nya (rename) atau membersihkannya saat gagal.
    let leftovers: Vec<_> = std::fs::read_dir(&dir)
        .unwrap()
        .filter_map(|e| e.ok())
        .map(|e| e.file_name().to_string_lossy().into_owned())
        .filter(|n| n.ends_with(".tmp"))
        .collect();
    assert!(
        leftovers.is_empty(),
        "tidak boleh ada file .tmp tertinggal: {leftovers:?}"
    );
}

/// F5: dua klien (dua core) berbagi satu direktori cache memanggil
/// `home()` bersamaan dari 4 thread — semua panggilan mengembalikan
/// respons sampel yang sama (tidak ada yang gagal parse karena badan
/// cache tercampur), dan `home.json` akhir bisa di-parse.
#[test]
fn two_clients_share_one_cache_dir_concurrent_home() {
    let port = start_server(sample("home"));
    let dir = tmpdir("clients");
    let expected = Arc::new(parse_home(&sample("home")).expect("sample must parse"));
    let make = || {
        YtapiClient::with_base(&format!("http://127.0.0.1:{port}"))
            .unwrap()
            .with_cache(FileCache::new(&dir))
            .with_retry_policy(0, 10)
    };
    let client_a = Arc::new(make());
    let client_b = Arc::new(make());
    let barrier = Arc::new(Barrier::new(4));
    let mut handles = Vec::new();
    for t in 0..4 {
        let (ca, cb, bar, exp) = (
            Arc::clone(&client_a),
            Arc::clone(&client_b),
            Arc::clone(&barrier),
            Arc::clone(&expected),
        );
        handles.push(thread::spawn(move || {
            bar.wait();
            for _ in 0..5 {
                let client = if t % 2 == 0 { &ca } else { &cb };
                let got = client.home().expect("home() bersamaan tidak boleh gagal");
                assert_eq!(got, *exp, "home() dari core kedua harus sama");
            }
        }));
    }
    for h in handles {
        h.join().expect("thread home() tidak boleh panic");
    }
    // (Integrasi F2×F5: nama file cache BUKAN lagi `home.json`.
    // Skema F2 menamai file `<tag>-<hash>.json`, jadi file home adalah
    // `home-<hash>.json`. Tes tetap menegaskan hal yang sama — tepat
    // satu file cache home yang isinya utuh dan bisa di-parse — hanya
    // cara menemukannya yang mengikuti skema nama baru.)
    let home_files: Vec<_> = std::fs::read_dir(&dir)
        .unwrap()
        .filter_map(|e| e.ok())
        .map(|e| e.file_name().to_string_lossy().into_owned())
        .filter(|n| n.starts_with("home-") && n.ends_with(".json"))
        .collect();
    assert_eq!(
        home_files.len(),
        1,
        "tepat satu file cache home harus ada (home-<hash>.json): {home_files:?}"
    );
    let cached =
        std::fs::read_to_string(dir.join(&home_files[0])).expect("file cache home harus ada");
    assert_eq!(
        parse_home(&cached).expect("home.json akhir harus bisa di-parse"),
        *expected,
        "isi akhir home.json harus respons sampel yang lengkap"
    );
}
