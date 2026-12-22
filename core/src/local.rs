//! Jalur Lokal — Innertube langsung (cadangan bila ytapi mati).
//!
//! Pola mengikuti `LocalScraper.java` hasil decode APK asli
//! (musictoday-decode-2026-12-20.zip), diverifikasi live 2026-12-20:
//! - browse/search memakai konteks WEB_REMIX (Chrome desktop) — konteks
//!   iOS ditolak browse dengan 400 INVALID_ARGUMENT.
//! - player memakai konteks iOS di music.youtube.com; cadangan memakai
//!   konteks IOS_PRODUCER di www.youtube.com (seperti LocalScraper).
//! - `visitorData` (X-Goog-Visitor-Id) opsional: ketiga endpoint di atas
//!   bekerja tanpa itu di sandbox ini.
//!
//! Cakupan minimal (PLAN.md Task 8): home/search/audio saja. Parser
//! toleran — field yang hilang dilewati, bukan panic; bila tidak ada
//! stream audio atau video tidak bisa diputar, error jelas dikembalikan.

use crate::api::PER_ATTEMPT_TIMEOUT_SECS;
use crate::body_limit::{read_body_limited, MAX_RESPONSE_BODY_BYTES};
use crate::models::*;
use reqwest::blocking::Client;
use serde_json::{json, Value};
use std::time::Duration;

pub const INNERTUBE_MUSIC_BASE: &str = "https://music.youtube.com/youtubei/v1";
pub const INNERTUBE_WWW_BASE: &str = "https://www.youtube.com/youtubei/v1";

pub const IOS_UA: &str =
    "com.google.ios.youtube/21.03.38 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)";
pub const PRODUCER_UA: &str =
    "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)";
pub const WEB_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 \
    (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

/// Search filter -> Innertube `params` (dari LocalScraper.FILTERS).
fn search_params(filter: Option<&str>) -> Option<&'static str> {
    match filter {
        Some("songs") => Some("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
        Some("videos") => Some("EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"),
        Some("albums") => Some("EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"),
        Some("artists") => Some("EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"),
        Some("playlists") => Some("EgWKAQIoAWoKEAkQChAFEAMQBA%3D%3D"),
        _ => None,
    }
}

fn web_remix_context() -> Value {
    json!({
        "client": {
            "clientName": "WEB_REMIX",
            "clientVersion": "1.20261117.06.00",
            "hl": "en", "gl": "ID",
            "userAgent": WEB_UA,
            "platform": "DESKTOP",
            "browserName": "Chrome", "browserVersion": "124.0.0.0",
            "osName": "Windows", "osVersion": "10.0",
        }
    })
}

fn ios_context() -> Value {
    json!({
        "client": {
            "clientName": "IOS",
            "clientVersion": "21.03.38",
            "deviceModel": "iPhone16,2",
            "hl": "en", "gl": "ID",
            "userAgent": IOS_UA,
            "osName": "iPhone", "osVersion": "18.1.0.22B83",
        }
    })
}

fn producer_context() -> Value {
    json!({
        "client": {
            "clientName": "IOS_PRODUCER",
            "clientVersion": "0.147.945",
            "deviceMake": "Apple",
            "deviceModel": "iPhone16,2",
            "hl": "en", "gl": "ID",
            "userAgent": PRODUCER_UA,
            "osName": "iPhone", "osVersion": "18.3.2.22D82",
        }
    })
}

pub struct LocalClient {
    client: Client,
    music_base: String,
    www_base: String,
}

/// Profil klien Innertube: origin + header X-YouTube-Client-* + User-Agent
/// (LocalScraper.postJson). Satu struct agar `post` tidak punya 8 argumen.
struct ClientProfile {
    origin: &'static str,
    client_name: &'static str,
    client_version: &'static str,
    user_agent: &'static str,
}

const MUSIC_WEB: ClientProfile = ClientProfile {
    origin: "https://music.youtube.com",
    client_name: "67",
    client_version: "1.20261117.06.00",
    user_agent: WEB_UA,
};
const MUSIC_IOS: ClientProfile = ClientProfile {
    origin: "https://music.youtube.com",
    client_name: "5",
    client_version: "21.03.38",
    user_agent: IOS_UA,
};
const WWW_PRODUCER: ClientProfile = ClientProfile {
    origin: "https://www.youtube.com",
    client_name: "92",
    client_version: "0.147.945",
    user_agent: PRODUCER_UA,
};

impl LocalClient {
    pub fn new() -> Result<Self> {
        Self::with_bases(INNERTUBE_MUSIC_BASE, INNERTUBE_WWW_BASE)
    }

    pub fn with_bases(music_base: &str, www_base: &str) -> Result<Self> {
        // S-05 (Fix Pass 3): https_only — seperti client ytapi, jangan
        // ikuti redirect https→http (default reqwest: sampai 10 hop).
        // Diberlakukan hanya bila KEDUA base https (produksi: base
        // Innertube). Base http hanya dipakai tes dengan mock server
        // loopback; lihat komentar yang sama di api.rs::with_base.
        let https_only = [music_base, www_base]
            .iter()
            .all(|b| b.trim_start().to_ascii_lowercase().starts_with("https://"));
        let client = Client::builder()
            .https_only(https_only)
            // C9 (2026-12-22): dulunya literal `15` di sini — nilai yang
            // sama dengan PER_ATTEMPT_TIMEOUT_SECS di api.rs tapi sebagai
            // sumber kedua, jadi perubahan timeout bisa separuh jalan
            // (ytapi 15 detik, Lokal tetap 15 detik lama). Satu sumber
            // kebenaran: konstanta yang sama dengan klien ytapi.
            .timeout(Duration::from_secs(PER_ATTEMPT_TIMEOUT_SECS))
            .build()?;
        Ok(Self {
            client,
            music_base: music_base.trim_end_matches('/').to_string(),
            www_base: www_base.trim_end_matches('/').to_string(),
        })
    }

    /// POST Innertube. `client_name`/`client_version`/`user_agent` adalah
    /// header X-YouTube-Client-* + User-Agent (LocalScraper.postJson).
    fn post(
        &self,
        base: &str,
        endpoint: &str,
        profile: &ClientProfile,
        mut body: Value,
    ) -> Result<Value> {
        body["context"] = match profile.client_name {
            "5" => ios_context(),
            "92" => producer_context(),
            _ => web_remix_context(),
        };
        let url = format!("{base}/{endpoint}?prettyPrint=false");
        let resp = self
            .client
            .post(&url)
            .header("Content-Type", "application/json")
            .header("Accept", "*/*")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Origin", profile.origin)
            .header("Referer", format!("{}/", profile.origin))
            .header("X-YouTube-Client-Name", profile.client_name)
            .header("X-YouTube-Client-Version", profile.client_version)
            .header("User-Agent", profile.user_agent)
            .json(&body)
            .send()?;
        let status = resp.status();
        // S-02 (Fix Pass 4): batas ukuran body seperti di api.rs —
        // streaming + hitungan byte sendiri, Content-Length diabaikan.
        // Lihat body_limit.rs.
        let text = read_body_limited(resp, MAX_RESPONSE_BODY_BYTES)?;
        if !status.is_success() {
            return Err(Error::Http(status.as_u16()));
        }
        let v: Value = serde_json::from_str(&text)?;
        if let Some(err) = v
            .get("error")
            .and_then(|e| e.get("message"))
            .and_then(|m| m.as_str())
        {
            return Err(Error::Api(ApiError {
                message: format!("innertube: {err}"),
                status: status.as_u16(),
                success_false: false,
            }));
        }
        Ok(v)
    }

    fn post_music(&self, endpoint: &str, body: Value) -> Result<Value> {
        self.post(&self.music_base.clone(), endpoint, &MUSIC_WEB, body)
    }

    fn post_music_ios(&self, endpoint: &str, body: Value) -> Result<Value> {
        self.post(&self.music_base.clone(), endpoint, &MUSIC_IOS, body)
    }

    fn post_www_producer(&self, endpoint: &str, body: Value) -> Result<Value> {
        self.post(&self.www_base.clone(), endpoint, &WWW_PRODUCER, body)
    }

    /// Home YouTube Music: POST browse (WEB_REMIX; tanpa browseId pun
    /// pulang ke home, tapi FEmusic_home dikirim eksplisit).
    pub fn home(&self) -> Result<HomeResponse> {
        let v = self.post_music("browse", json!({ "browseId": "FEmusic_home" }))?;
        parse_home_response(&v)
    }

    /// Search: POST search (WEB_REMIX — format klasik
    /// musicResponsiveListItemRenderer; konteks iOS mengembalikan format
    /// elementRenderer/model yang tidak diparse).
    pub fn search(&self, q: &str, filter: Option<&str>) -> Result<SearchResponse> {
        let mut body = json!({ "query": q });
        if let Some(params) = search_params(filter) {
            body["params"] = json!(params);
        }
        let v = self.post_music("search", body)?;
        parse_search_response(&v, q)
    }

    /// Audio: player IOS_PRODUCER di www.youtube.com dulu, lalu player
    /// iOS di music.youtube.com (urutan LocalScraper.getPlayerInfo).
    /// Bila keduanya gagal, error terakhir yang dikembalikan.
    pub fn audio(&self, id: &str) -> Result<SongStream> {
        let body = json!({
            "videoId": id,
            "contentCheckOk": true,
            "racyCheckOk": true,
            "playbackContext": {},
        });
        let mut last_err: Option<Error> = None;
        for attempt in 0..2 {
            let res = if attempt == 0 {
                self.post_www_producer("player", body.clone())
            } else {
                self.post_music_ios("player", body.clone())
            };
            match res.and_then(|v| parse_player_response(&v, id)) {
                Ok(stream) => return Ok(stream),
                Err(e) => last_err = Some(e),
            }
        }
        Err(last_err.unwrap_or_else(|| {
            Error::Api(ApiError {
                message: "player gagal".to_string(),
                status: 0,
                success_false: false,
            })
        }))
    }
}

// --- JSON helpers ---------------------------------------------------------

fn obj<'a>(v: &'a Value, key: &str) -> Option<&'a Value> {
    v.get(key).filter(|x| x.is_object())
}

fn arr<'a>(v: &'a Value, key: &str) -> Option<&'a [Value]> {
    v.get(key).and_then(|x| x.as_array()).map(|a| a.as_slice())
}

fn s<'a>(v: &'a Value, key: &str) -> Option<&'a str> {
    v.get(key).and_then(|x| x.as_str())
}

fn u(v: &Value, key: &str) -> Option<u64> {
    v.get(key).and_then(|x| x.as_u64()).or_else(|| {
        v.get(key)
            .and_then(|x| x.as_str())
            .and_then(|t| t.parse().ok())
    })
}

/// Gabungkan `runs[].text` — cara Innertube menyimpan judul/subtitle.
fn runs_text(v: &Value) -> String {
    let mut out = String::new();
    if let Some(runs) = v.get("runs").and_then(|r| r.as_array()) {
        for run in runs {
            if let Some(t) = run.get("text").and_then(|t| t.as_str()) {
                out.push_str(t);
            }
        }
    } else if let Some(t) = v.get("simpleText").and_then(|t| t.as_str()) {
        out.push_str(t);
    }
    out
}

/// `runs` mentah (untuk deteksi artis/album dari navigationEndpoint).
fn runs(v: &Value) -> &[Value] {
    v.get("runs")
        .and_then(|r| r.as_array())
        .map(|a| a.as_slice())
        .unwrap_or(&[])
}

fn thumbs(item: &Value) -> Vec<Thumbnail> {
    // Bentuk two-row: thumbnailRenderer.musicThumbnailRenderer.thumbnail.thumbnails
    // Bentuk responsive: thumbnail.musicThumbnailRenderer.thumbnail.thumbnails
    let mut out = Vec::new();
    for root_key in ["thumbnailRenderer", "thumbnail"] {
        if let Some(list) = item
            .get(root_key)
            .and_then(|t| obj(t, "musicThumbnailRenderer"))
            .and_then(|t| obj(t, "thumbnail"))
            .and_then(|t| arr(t, "thumbnails"))
        {
            for t in list {
                if let Some(url) = s(t, "url") {
                    out.push(Thumbnail {
                        url: url.to_string(),
                        width: t.get("width").and_then(|w| w.as_u64()).map(|w| w as u32),
                        height: t.get("height").and_then(|h| h.as_u64()).map(|h| h as u32),
                    });
                }
            }
            if !out.is_empty() {
                break;
            }
        }
    }
    out
}

/// Semua `sectionListRenderer` di respons browse/search, dari semua
/// bentuk wadah yang dipakai Innertube (LocalScraper.sectionLists).
fn section_lists<'a>(root: &'a Value) -> Vec<&'a Value> {
    let mut out: Vec<&'a Value> = Vec::new();
    let contents = match obj(root, "contents") {
        Some(c) => c,
        None => return out,
    };
    if let Some(sl) = obj(contents, "sectionListRenderer") {
        out.push(sl);
    }
    for key in [
        "singleColumnBrowseResultsRenderer",
        "twoColumnBrowseResultsRenderer",
        "tabbedSearchResultsRenderer",
    ] {
        if let Some(renderer) = obj(contents, key) {
            if let Some(tabs) = arr(renderer, "tabs") {
                for tab in tabs {
                    if let Some(sl) = obj(tab, "tabRenderer")
                        .and_then(|t| obj(t, "content"))
                        .and_then(|c| obj(c, "sectionListRenderer"))
                    {
                        out.push(sl);
                    }
                }
            }
        }
    }
    out
}

fn page_type_of(run: &Value) -> Option<&str> {
    run.get("navigationEndpoint")
        .and_then(|n| obj(n, "browseEndpoint"))
        .and_then(|b| obj(b, "browseEndpointContextSupportedConfigs"))
        .and_then(|c| obj(c, "browseEndpointContextMusicConfig"))
        .and_then(|c| s(c, "pageType"))
}

fn browse_id_of(run: &Value) -> Option<&str> {
    run.get("navigationEndpoint")
        .and_then(|n| obj(n, "browseEndpoint"))
        .and_then(|b| s(b, "browseId"))
}

/// "3:45" / "1:02:03" -> detik.
fn parse_duration_str(text: &str) -> Option<u64> {
    let parts: Vec<&str> = text.trim().split(':').collect();
    if parts.len() < 2
        || parts.len() > 3
        || !parts.iter().all(|p| p.chars().all(|c| c.is_ascii_digit()))
    {
        return None;
    }
    let mut secs: u64 = 0;
    for p in parts {
        secs = secs * 60 + p.parse::<u64>().ok()?;
    }
    Some(secs)
}

fn format_duration(secs: u64) -> String {
    let h = secs / 3600;
    let m = (secs % 3600) / 60;
    let s = secs % 60;
    if h > 0 {
        format!("{h}:{m:02}:{s:02}")
    } else {
        format!("{m}:{s:02}")
    }
}

/// Detik Unix -> ISO 8601 UTC ("2026-12-20T15:00:00Z"), tanpa chrono.
fn iso8601_utc(secs: u64) -> String {
    let days = (secs / 86400) as i64;
    let tod = secs % 86400;
    // Algoritma civil-from-days (Howard Hinnant).
    let z = days + 719468;
    let era = if z >= 0 { z } else { z - 146096 } / 146097;
    let doe = z - era * 146097;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = if m <= 2 { y + 1 } else { y };
    format!(
        "{y:04}-{m:02}-{d:02}T{:02}:{:02}:{:02}Z",
        tod / 3600,
        (tod % 3600) / 60,
        tod % 60
    )
}

/// Jenis item dari endpoint + pageType + awalan browseId.
fn detect_type(
    watch_video_id: Option<&str>,
    browse_id: Option<&str>,
    page_type: Option<&str>,
) -> &'static str {
    if watch_video_id.is_some() {
        return "song";
    }
    match page_type {
        Some("MUSIC_PAGE_TYPE_ALBUM") => return "album",
        Some("MUSIC_PAGE_TYPE_ARTIST") | Some("MUSIC_PAGE_TYPE_USER_CHANNEL") => return "artist",
        Some("MUSIC_PAGE_TYPE_PLAYLIST") => return "playlist",
        _ => {}
    }
    match browse_id {
        Some(id) if id.starts_with("MPRE") => "album",
        Some(id) if id.starts_with("UC") => "artist",
        Some(id) if id.starts_with("VL") || id.starts_with("PL") || id.starts_with("RDCLAK") => {
            "playlist"
        }
        _ => "song",
    }
}

fn music_url(item_type: &str, id: &str) -> String {
    match item_type {
        "song" => format!("https://music.youtube.com/watch?v={id}"),
        _ => format!("https://music.youtube.com/browse/{id}"),
    }
}

/// Analisis subtitle runs: artis (pageType ARTIST), album (pageType
/// ALBUM), durasi, plays, tahun. Segmen dipisah " • ".
/// Hasil analisis subtitle runs (artis, album, durasi, plays, tahun).
/// Struct bernama agar `analyze_subtitle` tidak mengembalikan tuple 6 elemen.
struct SubtitleInfo {
    artists: Vec<ArtistRef>,
    album: Option<AlbumRef>,
    duration: Option<String>,
    duration_seconds: Option<u64>,
    plays: Option<String>,
    year: Option<u32>,
}

fn analyze_subtitle(runs: &[Value], subtitle: &str) -> SubtitleInfo {
    let mut artists = Vec::new();
    let mut album = None;
    for run in runs {
        let text = run.get("text").and_then(|t| t.as_str()).unwrap_or("");
        match page_type_of(run) {
            Some("MUSIC_PAGE_TYPE_ARTIST") | Some("MUSIC_PAGE_TYPE_USER_CHANNEL") => {
                artists.push(ArtistRef {
                    name: text.to_string(),
                    id: browse_id_of(run).map(|s| s.to_string()),
                });
            }
            Some("MUSIC_PAGE_TYPE_ALBUM") => {
                album = Some(AlbumRef {
                    name: text.to_string(),
                    id: browse_id_of(run).map(|s| s.to_string()),
                });
            }
            _ => {}
        }
    }
    let mut duration = None;
    let mut duration_seconds = None;
    let mut plays = None;
    let mut year = None;
    for seg in subtitle.split(" • ") {
        let seg = seg.trim();
        if duration.is_none() {
            if let Some(d) = parse_duration_str(seg) {
                duration = Some(seg.to_string());
                duration_seconds = Some(d);
                continue;
            }
        }
        if plays.is_none()
            && (seg.contains("plays")
                || seg.contains("views")
                || seg.contains("monthly audience")
                || seg.contains("subscribers"))
        {
            plays = Some(seg.to_string());
            continue;
        }
        if year.is_none() && seg.len() == 4 && seg.chars().all(|c| c.is_ascii_digit()) {
            year = seg.parse().ok();
        }
    }
    SubtitleInfo {
        artists,
        album,
        duration,
        duration_seconds,
        plays,
        year,
    }
}

fn explicit_of(v: &Value) -> bool {
    v.get("badges")
        .and_then(|b| b.as_array())
        .map(|badges| {
            badges.iter().any(|b| {
                b.get("musicInlineBadgeRenderer")
                    .and_then(|r| obj(r, "icon"))
                    .and_then(|i| s(i, "iconType"))
                    .map(|t| t.contains("EXPLICIT"))
                    .unwrap_or(false)
            })
        })
        .unwrap_or(false)
}

/// ID + tipe dari navigationEndpoint / playlistItemData / overlay play.
fn nav_id_type(v: &Value) -> (Option<String>, Option<String>, Option<String>) {
    // (video_id, browse_id, page_type)
    if let Some(nav) = obj(v, "navigationEndpoint") {
        if let Some(w) = obj(nav, "watchEndpoint") {
            return (s(w, "videoId").map(|x| x.to_string()), None, None);
        }
        if let Some(b) = obj(nav, "browseEndpoint") {
            let page = b
                .get("browseEndpointContextSupportedConfigs")
                .and_then(|c| obj(c, "browseEndpointContextMusicConfig"))
                .and_then(|c| s(c, "pageType"))
                .map(|x| x.to_string());
            return (None, s(b, "browseId").map(|x| x.to_string()), page);
        }
    }
    if let Some(pid) = obj(v, "playlistItemData") {
        if let Some(vid) = s(pid, "videoId") {
            return (Some(vid.to_string()), None, None);
        }
    }
    if let Some(play) = obj(v, "overlay")
        .and_then(|o| obj(o, "musicItemThumbnailOverlayRenderer"))
        .and_then(|o| obj(o, "content"))
        .and_then(|c| obj(c, "musicPlayButtonRenderer"))
        .and_then(|p| obj(p, "playNavigationEndpoint"))
        .and_then(|n| obj(n, "watchEndpoint"))
    {
        return (s(play, "videoId").map(|x| x.to_string()), None, None);
    }
    (None, None, None)
}

fn parse_item_two_row(v: &Value) -> Option<MusicItem> {
    let title = runs_text(v.get("title")?);
    if title.is_empty() {
        return None;
    }
    let subtitle_val = v.get("subtitle").cloned().unwrap_or(Value::Null);
    let subtitle = runs_text(&subtitle_val);
    let (video_id, browse_id, page_type) = nav_id_type(v);
    let item_type = detect_type(
        video_id.as_deref(),
        browse_id.as_deref(),
        page_type.as_deref(),
    );
    let id = video_id.clone().or(browse_id.clone()).unwrap_or_default();
    let info = analyze_subtitle(runs(&subtitle_val), &subtitle);
    Some(MusicItem {
        item_type: item_type.to_string(),
        id: id.clone(),
        title,
        subtitle: if subtitle.is_empty() {
            None
        } else {
            Some(subtitle)
        },
        artists: info.artists,
        album: info.album,
        duration: info.duration,
        duration_seconds: info.duration_seconds,
        plays: info.plays,
        year: info.year,
        index: None,
        thumbnails: thumbs(v),
        url: if id.is_empty() {
            None
        } else {
            Some(music_url(item_type, &id))
        },
        explicit: explicit_of(v),
    })
}

fn parse_item_responsive(v: &Value) -> Option<MusicItem> {
    let columns = arr(v, "flexColumns")?;
    let title_col = columns
        .first()
        .and_then(|c| obj(c, "musicResponsiveListItemFlexColumnRenderer"))?;
    let title = runs_text(title_col.get("text")?);
    if title.is_empty() {
        return None;
    }
    let (subtitle, subtitle_val) = match columns.get(1) {
        Some(c) => {
            let col = obj(c, "musicResponsiveListItemFlexColumnRenderer")?;
            let text = col.get("text").cloned().unwrap_or(Value::Null);
            (runs_text(&text), text)
        }
        None => (String::new(), Value::Null),
    };
    let (video_id, browse_id, page_type) = nav_id_type(v);
    let item_type = detect_type(
        video_id.as_deref(),
        browse_id.as_deref(),
        page_type.as_deref(),
    );
    let id = video_id.clone().or(browse_id.clone()).unwrap_or_default();
    let info = analyze_subtitle(runs(&subtitle_val), &subtitle);
    Some(MusicItem {
        item_type: item_type.to_string(),
        id: id.clone(),
        title,
        subtitle: if subtitle.is_empty() {
            None
        } else {
            Some(subtitle)
        },
        artists: info.artists,
        album: info.album,
        duration: info.duration,
        duration_seconds: info.duration_seconds,
        plays: info.plays,
        year: info.year,
        index: None,
        thumbnails: thumbs(v),
        url: if id.is_empty() {
            None
        } else {
            Some(music_url(item_type, &id))
        },
        explicit: explicit_of(v),
    })
}

fn shelf_title(header: Option<&Value>) -> String {
    let Some(h) = header else {
        return String::new();
    };
    for key in [
        "musicCarouselShelfBasicHeaderRenderer",
        "musicShelfHeaderRenderer",
    ] {
        if let Some(r) = obj(h, key) {
            if let Some(t) = r.get("title") {
                let text = runs_text(t);
                if !text.is_empty() {
                    return text;
                }
            }
        }
    }
    if let Some(t) = h.get("title") {
        return runs_text(t);
    }
    String::new()
}

/// Parse respons browse (home) -> HomeResponse. Shelf yang tidak dikenal
/// (mis. tastebuilder) dilewati.
pub fn parse_home_response(root: &Value) -> Result<HomeResponse> {
    let mut sections = Vec::new();
    for sl in section_lists(root) {
        let Some(contents) = arr(sl, "contents") else {
            continue;
        };
        for entry in contents {
            if let Some(shelf) = obj(entry, "musicCarouselShelfRenderer") {
                let items: Vec<MusicItem> = arr(shelf, "contents")
                    .map(|c| {
                        c.iter()
                            .filter_map(|i| {
                                obj(i, "musicTwoRowItemRenderer")
                                    .and_then(parse_item_two_row)
                                    .or_else(|| {
                                        obj(i, "musicResponsiveListItemRenderer")
                                            .and_then(parse_item_responsive)
                                    })
                            })
                            .collect()
                    })
                    .unwrap_or_default();
                if items.is_empty() {
                    continue;
                }
                sections.push(Section {
                    title: shelf_title(shelf.get("header")),
                    subtitle: None,
                    items,
                });
            } else if let Some(shelf) = obj(entry, "musicShelfRenderer") {
                let items: Vec<MusicItem> = arr(shelf, "contents")
                    .map(|c| {
                        c.iter()
                            .filter_map(|i| {
                                obj(i, "musicResponsiveListItemRenderer")
                                    .and_then(parse_item_responsive)
                            })
                            .collect()
                    })
                    .unwrap_or_default();
                if items.is_empty() {
                    continue;
                }
                sections.push(Section {
                    title: shelf_title(shelf.get("header")),
                    subtitle: None,
                    items,
                });
            }
        }
    }
    Ok(HomeResponse {
        success: true,
        sections,
    })
}

/// Parse respons search -> SearchResponse. Top result (musicCardShelf)
/// diambil bila ada; hasil dari itemSection/musicShelf.
pub fn parse_search_response(root: &Value, query: &str) -> Result<SearchResponse> {
    let mut results = Vec::new();
    let mut top_result = None;
    for sl in section_lists(root) {
        let Some(contents) = arr(sl, "contents") else {
            continue;
        };
        for entry in contents {
            if let Some(card) = obj(entry, "musicCardShelfRenderer") {
                if top_result.is_none() {
                    let title = card.get("title").map(runs_text).unwrap_or_default();
                    if !title.is_empty() {
                        let (video_id, browse_id, page_type) = nav_id_type(card);
                        let item_type = detect_type(
                            video_id.as_deref(),
                            browse_id.as_deref(),
                            page_type.as_deref(),
                        );
                        let id = video_id.clone().or(browse_id.clone()).unwrap_or_default();
                        top_result = Some(MusicItem {
                            item_type: item_type.to_string(),
                            id: id.clone(),
                            title,
                            subtitle: card.get("subtitle").map(runs_text),
                            artists: Vec::new(),
                            album: None,
                            duration: None,
                            duration_seconds: None,
                            plays: None,
                            year: None,
                            index: None,
                            thumbnails: thumbs(card),
                            url: if id.is_empty() {
                                None
                            } else {
                                Some(music_url(item_type, &id))
                            },
                            explicit: false,
                        });
                    }
                }
            } else if let Some(section) = obj(entry, "itemSectionRenderer") {
                if let Some(cs) = arr(section, "contents") {
                    for c in cs {
                        if let Some(r) = obj(c, "musicResponsiveListItemRenderer") {
                            if let Some(item) = parse_item_responsive(r) {
                                results.push(item);
                            }
                        }
                    }
                }
            } else if let Some(shelf) = obj(entry, "musicShelfRenderer") {
                if let Some(cs) = arr(shelf, "contents") {
                    for c in cs {
                        if let Some(r) = obj(c, "musicResponsiveListItemRenderer") {
                            if let Some(item) = parse_item_responsive(r) {
                                results.push(item);
                            }
                        }
                    }
                }
            }
        }
    }
    Ok(SearchResponse {
        success: true,
        query: query.to_string(),
        filter: None,
        page: None,
        continuation: None,
        top_result,
        results,
    })
}

/// S-05 / FR3-13: tolak URL stream Lokal yang bukan https.
/// Kembaran lokal dari `require_https_url` di `models.rs` (yang privat
/// dan dipakai jalur ytapi) — aturan leksikalnya sama persis: skema
/// harus `https`, diikuti `://`, host tidak kosong, tanpa spasi /
/// karakter kontrol. Diduplikasi di sini (bukan diubah visibilitasnya
/// di models.rs) karena models.rs di luar cakupan sapu ini; bila suatu
/// hari allowlist host diterapkan, kedua tempat harus disatukan.
fn require_https_stream_url(url: &str, field: &str) -> Result<()> {
    let trimmed = url.trim();
    let lower = trimmed.to_ascii_lowercase();
    let ok = match lower.strip_prefix("https://") {
        Some(rest) => {
            !rest.is_empty()
                && !rest.starts_with('/')
                && !trimmed.chars().any(|c| c.is_whitespace() || c.is_control())
        }
        None => false,
    };
    if ok {
        Ok(())
    } else {
        let shown: String = url.chars().take(80).collect();
        Err(Error::Api(ApiError {
            message: format!("{field} bukan https (ditolak S-05): {shown}"),
            status: 0,
            success_false: false,
        }))
    }
}

/// Parse respons player -> SongStream. Format audio terbaik = bukan
/// audio/mp4 dulu (opus/webm didahulukan, seperti LocalScraper), lalu
/// bitrate tertinggi. Hanya format dengan URL langsung dipakai
/// (signatureCipher tidak dipecahkan — format itu dilewati).
pub fn parse_player_response(root: &Value, id: &str) -> Result<SongStream> {
    if let Some(status) = obj(root, "playabilityStatus").and_then(|p| s(p, "status")) {
        if status != "OK" {
            let reason = obj(root, "playabilityStatus")
                .and_then(|p| s(p, "reason"))
                .unwrap_or("");
            return Err(Error::Api(ApiError {
                message: format!("player: {status}: {reason}")
                    .trim_end_matches(": ")
                    .to_string(),
                status: 0,
                success_false: false,
            }));
        }
    }
    let sd = match obj(root, "streamingData") {
        Some(sd) => sd,
        None => {
            return Err(Error::Api(ApiError {
                message: "player: tidak ada streamingData".to_string(),
                status: 0,
                success_false: false,
            }))
        }
    };
    let mut audio: Vec<AudioFormat> = Vec::new();
    for key in ["formats", "adaptiveFormats"] {
        if let Some(formats) = arr(sd, key) {
            for f in formats {
                let mime = s(f, "mimeType").unwrap_or("");
                if !mime.starts_with("audio/") {
                    continue;
                }
                let url = s(f, "url").unwrap_or("");
                if url.is_empty() {
                    continue; // signatureCipher — tidak dipecahkan
                }
                audio.push(AudioFormat {
                    // Innertube always reports a numeric itag; None
                    // only when the key is absent (never for real data).
                    itag: u(f, "itag").map(|v| v as u32),
                    mime_type: mime.to_string(),
                    url: url.to_string(),
                    bitrate: u(f, "bitrate"),
                    quality: s(f, "audioQuality").map(|x| x.to_string()),
                });
            }
        }
    }
    if audio.is_empty() {
        return Err(Error::Api(ApiError {
            message: "player: tidak ada stream audio".to_string(),
            status: 0,
            success_false: false,
        }));
    }
    // Bukan audio/mp4 dulu, lalu bitrate tertinggi.
    audio.sort_by(|a, b| {
        let a_mp4 = a.mime_type.starts_with("audio/mp4");
        let b_mp4 = b.mime_type.starts_with("audio/mp4");
        a_mp4
            .cmp(&b_mp4)
            .then(b.bitrate.unwrap_or(0).cmp(&a.bitrate.unwrap_or(0)))
    });
    let best = audio.into_iter().next().unwrap();
    // FR3-13 (F-01): URL stream Innertube wajib https — seperti
    // parse_audio/parse_download jalur ytapi (S-05). Respons Innertube
    // yang sah selalu https://*.googlevideo.com; http:// di sini berarti
    // respons sudah dikompromikan / format berubah — tolak seluruhnya,
    // tanpa fallback diam-diam ke URL lain.
    require_https_stream_url(&best.url, "player best.url")?;
    let expires_in_seconds = u(sd, "expiresInSeconds").unwrap_or(0);
    let fetched_at_unix = now_unix_secs();
    let expires_at = if expires_in_seconds > 0 {
        Some(iso8601_utc(fetched_at_unix + expires_in_seconds))
    } else {
        None
    };
    let details = obj(root, "videoDetails");
    let title = details
        .and_then(|d| s(d, "title"))
        .unwrap_or("")
        .to_string();
    let author = details
        .and_then(|d| s(d, "author"))
        .unwrap_or("")
        .to_string();
    let duration_seconds = details.and_then(|d| u(d, "lengthSeconds"));
    Ok(SongStream {
        id: id.to_string(),
        title,
        author,
        duration: duration_seconds.map(format_duration),
        duration_seconds,
        expires_in_seconds,
        expires_at,
        best,
        fetched_at_unix,
    })
}
