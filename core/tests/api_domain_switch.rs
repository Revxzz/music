//! Pindah base URL API dari https://ytapi.apime.cyou ke
//! https://yt.apime.cyou (alias domain yang sama, 2026-12-21).
//!
//! - Tes non-live: konstanta BASE_URL harus domain baru.
//! - Tes live (#[ignore], butuh jaringan + API nyata):
//!   home+search+audio, dan song+lyrics+download, semuanya lewat
//!   YtapiClient::new() — jadi lewat BASE_URL yang baru.
//!   Jalankan: cargo test --test api_domain_switch -- --ignored

use musictoday_core::{YtapiClient, BASE_URL};

#[test]
fn base_url_is_new_domain() {
    assert_eq!(BASE_URL, "https://yt.apime.cyou");
    assert!(!BASE_URL.contains("ytapi.apime.cyou"));
    // Klien default harus bisa dibangun di atas base URL baru.
    let _client = YtapiClient::new().unwrap();
}

#[test]
#[ignore]
fn live_home_search_audio_on_new_domain() {
    let client = YtapiClient::new().unwrap();

    let home = client.home().unwrap();
    assert!(!home.sections.is_empty(), "home harus punya sections");

    let search = client.search("payung teduh", None).unwrap();
    assert_eq!(search.query, "payung teduh");
    assert!(!search.results.is_empty());

    // Bentuk audio SnapYT (best.itag bisa null, mime audio/mp3 320kbps,
    // expiresInSeconds 3600) maupun bentuk lama (itag 251 Opus,
    // expiresInSeconds 21540) harus sama-sama lolos parsing.
    let audio = client.audio("BLQPNaBklGA").unwrap();
    assert!(audio.best.url.starts_with("https://"));
    assert!(!audio.is_expired_soon(60));
}

#[test]
#[ignore]
fn live_song_lyrics_download_on_new_domain() {
    let client = YtapiClient::new().unwrap();

    let song = client.song("BLQPNaBklGA").unwrap();
    assert_eq!(song.title, "Negoro Angin");

    let lyrics = client
        .lyrics("BLQPNaBklGA", "Denny Caknan", "Negoro Angin")
        .unwrap();
    assert!(lyrics.plain_lyrics.contains("Tak tempuh"));

    let dl = client.download("BLQPNaBklGA").unwrap();
    assert_eq!(dl.video_id, "BLQPNaBklGA");
    assert!(!dl.formats.is_empty());
}
