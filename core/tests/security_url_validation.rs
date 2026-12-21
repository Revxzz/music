//! Fix Pass 3 — S-05/S-02: URL dari server harus ber-skema https.
//! Tes gagal dulu (TDD): parse_download / parse_audio harus menolak
//! URL `http://` (cleartext) sebelum URL itu dipakai pemutar/unduhan.
//! Tidak ada jaringan: JSON dibuat inline.

use musictoday_core::models::*;

/// Minimal download/v3: download.url + proxyUrl + satu format audio.
fn download_json(download_url: &str, proxy_url: Option<&str>) -> String {
    let proxy = match proxy_url {
        Some(u) => format!(r#""proxyUrl": "{u}","#),
        None => String::new(),
    };
    format!(
        r#"{{
            "success": true,
            "videoId": "BLQPNaBklGA",
            "title": "Lagu Tes",
            "download": {{
                "url": "{download_url}",
                {proxy}
                "filename": "Lagu Tes.mp3"
            }},
            "availableFormats": {{ "items": [
                {{ "group": "Audio Only", "label": "Opus Audio · 71 kbps",
                   "kind": "audio-only", "extension": "opus", "bitrateKbps": 71 }}
            ] }}
        }}"#
    )
}

/// Minimal audio: track.best.url saja yang wajib.
fn audio_json(best_url: &str) -> String {
    format!(
        r#"{{
            "success": true,
            "track": {{
                "id": "BLQPNaBklGA",
                "best": {{ "itag": 251, "url": "{best_url}" }}
            }}
        }}"#
    )
}

#[test]
fn download_rejects_http_proxy_url() {
    // S-05: proxy_url http:// harus ditolak — bukan diteruskan ke
    // DownloadWorker / ExoPlayer sebagai cleartext.
    let json = download_json(
        "https://www.snapyt.app/file.mp3",
        Some("http://ytapi.apime.cyou/api/download/stream?id=BLQPNaBklGA"),
    );
    let err = parse_download(&json).unwrap_err();
    assert!(
        err.to_string().contains("https"),
        "error harus menyebut skema https, dapat: {err}"
    );
}

#[test]
fn download_rejects_http_download_url() {
    let json = download_json("http://www.snapyt.app/file.mp3", None);
    assert!(parse_download(&json).is_err());
}

#[test]
fn download_accepts_https_urls() {
    let json = download_json(
        "https://www.snapyt.app/file.mp3",
        Some("https://ytapi.apime.cyou/api/download/stream?id=BLQPNaBklGA"),
    );
    let dl = parse_download(&json).unwrap();
    assert_eq!(dl.download_url, "https://www.snapyt.app/file.mp3");
    assert_eq!(
        dl.proxy_url.as_deref(),
        Some("https://ytapi.apime.cyou/api/download/stream?id=BLQPNaBklGA")
    );
}

#[test]
fn audio_rejects_http_best_url() {
    // S-05: stream URL http:// dari /api/music/audio harus ditolak.
    let json = audio_json("http://redirector.googlevideo.com/videoplayback?x=1");
    let err = parse_audio(&json).unwrap_err();
    assert!(
        err.to_string().contains("https"),
        "error harus menyebut skema https, dapat: {err}"
    );
}

#[test]
fn audio_accepts_https_best_url() {
    let json = audio_json("https://redirector.googlevideo.com/videoplayback?x=1");
    let stream = parse_audio(&json).unwrap();
    assert!(stream.best.url.starts_with("https://"));
}
