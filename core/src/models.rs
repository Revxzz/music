//! Data models for simple-ytapi responses (see docs/API-CONTRACT.md).
//! Field shapes are pinned by core/tests/api_parsing.rs against real
//! samples in docs/api-samples/.
//!
//! Structs reachable from the UniFFI bridge (`bridge.rs`) also derive
//! `uniffi::Record` so Kotlin receives them as data classes. The serde
//! shapes are unchanged.

use serde::Deserialize;

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct Thumbnail {
    pub url: String,
    pub width: Option<u32>,
    pub height: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct ArtistRef {
    pub name: String,
    pub id: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct AlbumRef {
    pub name: String,
    pub id: Option<String>,
}

/// One song / artist / album / playlist row, as returned in sections and
/// search results. Unknown fields are ignored; missing optional fields
/// default so a new field from the API never breaks parsing.
#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct MusicItem {
    #[serde(rename = "type", default)]
    pub item_type: String,
    /// Key fields (bug M6): no #[serde(default)] — a missing id/title
    /// must fail parsing, not silently become "".
    pub id: String,
    pub title: String,
    pub subtitle: Option<String>,
    #[serde(default)]
    pub artists: Vec<ArtistRef>,
    pub album: Option<AlbumRef>,
    pub duration: Option<String>,
    pub duration_seconds: Option<u64>,
    pub plays: Option<String>,
    pub year: Option<u32>,
    pub index: Option<u32>,
    #[serde(default)]
    pub thumbnails: Vec<Thumbnail>,
    pub url: Option<String>,
    #[serde(default)]
    pub explicit: bool,
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct Section {
    #[serde(default)]
    pub title: String,
    pub subtitle: Option<String>,
    #[serde(default)]
    pub items: Vec<MusicItem>,
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct HomeResponse {
    #[serde(default)]
    pub success: bool,
    #[serde(default)]
    pub sections: Vec<Section>,
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct SearchResponse {
    #[serde(default)]
    pub success: bool,
    #[serde(default)]
    pub query: String,
    pub filter: Option<String>,
    pub page: Option<u32>,
    pub continuation: Option<String>,
    pub top_result: Option<MusicItem>,
    #[serde(default)]
    pub results: Vec<MusicItem>,
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct SongDetail {
    /// Key fields (bug M6): required, like the other detail structs.
    pub id: String,
    pub title: String,
    #[serde(default)]
    pub artists: Vec<ArtistRef>,
    pub album: Option<AlbumRef>,
    pub duration: Option<String>,
    pub duration_seconds: Option<u64>,
    #[serde(default)]
    pub thumbnails: Vec<Thumbnail>,
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct AudioFormat {
    /// itag is OPTIONAL since 2026-12-21: ytapi's SnapYT backend
    /// returns `best.itag: null` (MP3 320 kbps, no YouTube itag).
    /// The legacy Opus shape still carries itag 251 (Some).
    /// M6 kept: `url` is still the key field — an empty/missing URL
    /// fails parsing (see `parse_audio`); only itag went optional.
    pub itag: Option<u32>,
    #[serde(default)]
    pub mime_type: String,
    pub url: String,
    pub bitrate: Option<u64>,
    pub quality: Option<String>,
}

/// Current Unix time in seconds; 0 when the clock is unavailable.
pub fn now_unix_secs() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct SongStream {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub author: String,
    pub duration: Option<String>,
    pub duration_seconds: Option<u64>,
    #[serde(default)]
    pub expires_in_seconds: u64,
    pub expires_at: Option<String>,
    /// Required (bug M6): a track without a best format is unusable.
    pub best: AudioFormat,
    /// Unix seconds when this stream was fetched (bug M1). Set by
    /// `YtapiClient::audio()`; 0 when parsed from bare JSON (unknown
    /// fetch time — treated as freshly fetched). Exposed to Kotlin so
    /// `RustAudioSource` can report the true remaining lifetime.
    #[serde(default)]
    pub fetched_at_unix: u64,
}

impl SongStream {
    /// Seconds of stream life actually left, counting from the fetch
    /// time (bug M1). A stream parsed from JSON without a fetch time
    /// (fetched_at_unix == 0) reports its full `expires_in_seconds`.
    pub fn remaining_secs(&self) -> u64 {
        if self.fetched_at_unix == 0 {
            return self.expires_in_seconds;
        }
        let elapsed = now_unix_secs().saturating_sub(self.fetched_at_unix);
        self.expires_in_seconds.saturating_sub(elapsed)
    }

    /// True when the stream URL will expire within `within_secs`.
    /// The player refreshes the URL instead of playing an expiring one.
    /// Uses strict `<` to match the Kotlin side (`expiresInSeconds < 60`).
    pub fn is_expired_soon(&self, within_secs: u64) -> bool {
        self.remaining_secs() < within_secs
    }
}

#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct Lyrics {
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    pub album: Option<String>,
    pub duration: Option<u64>,
    #[serde(default)]
    pub plain_lyrics: String,
    pub synced_lyrics: Option<String>,
    pub source: Option<String>,
}

/// Album detail: {"success": true, "album": {...}} (docs/api-samples/album.json).
/// Key fields (id/title/url) are REQUIRED — no #[serde(default)] on them
/// (bug M6: a missing key must fail parsing, not silently become "").
#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct AlbumDetail {
    #[serde(rename = "type", default)]
    pub album_type: String,
    pub id: String,
    pub title: String,
    pub year: Option<u32>,
    pub track_count: Option<u32>,
    pub duration: Option<String>,
    pub description: Option<String>,
    #[serde(default)]
    pub artists: Vec<ArtistRef>,
    #[serde(default)]
    pub thumbnails: Vec<Thumbnail>,
    pub url: String,
    #[serde(default)]
    pub tracks: Vec<MusicItem>,
    #[serde(default)]
    pub sections: Vec<Section>,
    pub continuation: Option<String>,
    pub page: Option<u32>,
}

/// Artist detail: {"success": true, "artist": {...}} (artist.json).
/// Note: artists use `name`, not `title`.
#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct ArtistDetail {
    #[serde(rename = "type", default)]
    pub artist_type: String,
    pub id: String,
    pub name: String,
    pub description: Option<String>,
    pub subscribers: Option<String>,
    #[serde(default)]
    pub thumbnails: Vec<Thumbnail>,
    pub url: String,
    #[serde(default)]
    pub sections: Vec<Section>,
}

/// Playlist detail: {"success": true, "playlist": {...}} (playlist.json).
#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct PlaylistDetail {
    #[serde(rename = "type", default)]
    pub playlist_type: String,
    pub id: String,
    pub browse_id: Option<String>,
    pub title: String,
    pub author: Option<String>,
    pub year: Option<u32>,
    pub plays: Option<String>,
    pub track_count: Option<u32>,
    pub duration: Option<String>,
    pub description: Option<String>,
    #[serde(default)]
    pub thumbnails: Vec<Thumbnail>,
    pub url: String,
    #[serde(default)]
    pub tracks: Vec<MusicItem>,
    #[serde(default)]
    pub sections: Vec<Section>,
    pub continuation: Option<String>,
    pub page: Option<u32>,
}

/// One mood/genre: {"name": "Chill", "browseId": "...", "params": "..."}.
/// The live sample uses `name` (the contract doc said `title` — wrong).
/// `name` and `params` are REQUIRED: params is what `mood()` is called with.
#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct Mood {
    pub name: String,
    pub browse_id: String,
    pub params: String,
}

/// {"success": true, "total": 36, "moods": [...]} (moods.json).
#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct MoodsResponse {
    #[serde(default)]
    pub success: bool,
    pub total: Option<u32>,
    #[serde(default)]
    pub moods: Vec<Mood>,
}

/// One entry of `availableFormats.items` in a download/v3 response.
#[derive(Debug, Clone, PartialEq, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct DownloadFormat {
    pub group: String,
    pub label: String,
    pub kind: String,
    pub extension: String,
    pub resolution: Option<String>,
    pub bitrate_kbps: Option<u32>,
    pub size_display: Option<String>,
    #[serde(default)]
    pub recommended: bool,
}

/// Download info derived from a download/v3 response (download_v3.json).
/// Built by [`parse_download`], NOT by direct serde: the raw JSON nests
/// the URL under `download.url` and the chosen format is computed.
/// `selected_format` is the frugal default for HP kentang — audio-only
/// Opus 71 kbps (API-CONTRACT.md § Download) — chosen by
/// [`select_audio_format`]. Note the formats list carries no per-format
/// URL: `download_url` is the server-resolved file (MP3 320 kbps in the
/// sample), `proxy_url` is the resumable ytapi stream proxy; the selected
/// format is the label Task 4's DownloadWorker records/offers.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DownloadInfo {
    pub video_id: String,
    pub title: String,
    pub channel: Option<String>,
    pub thumbnail: Option<String>,
    pub duration: Option<String>,
    pub duration_seconds: Option<u64>,
    pub download_url: String,
    pub filename: Option<String>,
    pub content_type: Option<String>,
    pub size_bytes: Option<u64>,
    pub size_mb: Option<f64>,
    pub proxy_url: Option<String>,
    pub formats: Vec<DownloadFormat>,
    pub selected_format: DownloadFormat,
}

/// Pick the frugal audio default from a download/v3 format list:
/// audio-only Opus [`DEFAULT_DOWNLOAD_BITRATE_KBPS`] kbps; else the
/// nearest Opus audio-only bitrate; else any audio-only format; else
/// the first format; None when empty.
///
/// C9 (2026-12-22): bitrate default dulunya literal `71` di dua tempat
/// dalam fungsi ini — satu sumber kebenaran di sini, supaya perubahan
/// kebijakan hemat tidak bisa separuh jalan.
pub const DEFAULT_DOWNLOAD_BITRATE_KBPS: u32 = 71;

pub fn select_audio_format(formats: &[DownloadFormat]) -> Option<DownloadFormat> {
    if formats.is_empty() {
        return None;
    }
    if let Some(f) = formats.iter().find(|f| {
        f.kind == "audio-only"
            && f.extension == "opus"
            && f.bitrate_kbps == Some(DEFAULT_DOWNLOAD_BITRATE_KBPS)
    }) {
        return Some(f.clone());
    }
    if let Some(f) = formats
        .iter()
        .filter(|f| f.kind == "audio-only" && f.extension == "opus")
        .min_by_key(|f| {
            f.bitrate_kbps
                .unwrap_or(u32::MAX)
                .abs_diff(DEFAULT_DOWNLOAD_BITRATE_KBPS)
        })
    {
        return Some(f.clone());
    }
    if let Some(f) = formats.iter().find(|f| f.kind == "audio-only") {
        return Some(f.clone());
    }
    Some(formats[0].clone())
}

/// Error envelope: {"success": false, "error": "...", "status": 400}
#[derive(Debug, Clone, PartialEq, Deserialize)]
pub struct ApiError {
    #[serde(rename = "error", default)]
    pub message: String,
    #[serde(default)]
    pub status: u16,
    /// F4: true hanya bila error ini berasal dari envelope
    /// `{"success": false, ...}` pada HTTP 200 (`check_success`).
    /// Kegagalan lunak primer seperti ini layak fallback ke jalur
    /// berikutnya (API sendiri / Lokal): proxy menjawab 200 tapi
    /// badannya menyatakan gagal, jadi upstream-nya yang bermasalah,
    /// bukan request-nya. `false` untuk semua sumber lain — error
    /// HTTP non-200 yang di-deserialisasi dari body (400/429),
    /// missing-key, S-05, deadline, body-limit — sehingga aturan
    /// lama tetap berlaku: 400/429 tidak fallback.
    /// `#[serde(default)]`: field ini tidak ada di JSON server.
    #[serde(default)]
    pub success_false: bool,
}

#[derive(Debug)]
pub enum Error {
    Http(u16),
    Api(ApiError),
    Json(serde_json::Error),
    Network(reqwest::Error),
    /// 429 after all retries are exhausted (bug I5). `retry_after_secs`
    /// is the server's `Retry-After` value when it sent one.
    RateLimited {
        retry_after_secs: Option<u64>,
    },
}

impl std::fmt::Display for Error {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Error::Http(s) => write!(f, "HTTP {s}"),
            Error::Api(e) => write!(f, "API {}: {}", e.status, e.message),
            Error::Json(e) => write!(f, "JSON: {e}"),
            Error::Network(e) => write!(f, "network: {e}"),
            Error::RateLimited { retry_after_secs } => match retry_after_secs {
                Some(s) => write!(f, "rate limited (429), retry after {s}s"),
                None => write!(f, "rate limited (429)"),
            },
        }
    }
}

impl std::error::Error for Error {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        match self {
            Error::Json(e) => Some(e),
            Error::Network(e) => Some(e),
            _ => None,
        }
    }
}

impl From<serde_json::Error> for Error {
    fn from(e: serde_json::Error) -> Self {
        Error::Json(e)
    }
}

impl From<reqwest::Error> for Error {
    fn from(e: reqwest::Error) -> Self {
        Error::Network(e)
    }
}

pub type Result<T> = std::result::Result<T, Error>;

/// S-05 (Fix Pass 3): tolak URL hasil server yang bukan https.
/// Cek skema secara leksikal (tanpa crate `url` — bukan dependensi
/// langsung core): skema harus persis `https`, diikuti `://`, dengan
/// host tidak kosong; URL ber-spasi / karakter kontrol juga ditolak.
/// Ini BUKAN allowlist host: host unduhan SnapYT / googlevideo bisa
/// berubah, yang ditegakkan di sini adalah "tidak ada cleartext".
/// Redirect https→http juga dicegah di level client (`.https_only(true)`
/// di `api.rs` / `local.rs`).
fn require_https_url(url: &str, field: &str) -> Result<()> {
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
        // Pesan memotong URL (maks 80 karakter) agar error tidak
        // membawa URL raksasa ke log.
        let shown: String = url.chars().take(80).collect();
        Err(Error::Api(ApiError {
            message: format!("{field} bukan https (ditolak S-05): {shown}"),
            status: 0,
            success_false: false,
        }))
    }
}

/// Reject a response whose envelope says `"success": false` (bug M5).
/// A missing `success` field is treated as OK (not every endpoint sends
/// one); only an explicit `false` errors, carrying the envelope's own
/// `error` message and `status` when present.
pub(crate) fn check_success(v: &serde_json::Value) -> Result<()> {
    if v.get("success") == Some(&serde_json::Value::Bool(false)) {
        let message = v
            .get("error")
            .and_then(|e| e.as_str())
            .unwrap_or("API returned success:false")
            .to_string();
        let status = v.get("status").and_then(|s| s.as_u64()).unwrap_or(0) as u16;
        return Err(Error::Api(ApiError {
            message,
            status,
            success_false: true,
        }));
    }
    Ok(())
}

fn envelope<T: for<'de> Deserialize<'de>>(json: &str, key: &str) -> Result<T> {
    let v: serde_json::Value = serde_json::from_str(json)?;
    check_success(&v)?;
    let inner = v.get(key).ok_or_else(|| {
        Error::Api(ApiError {
            message: format!("missing key '{key}' in response"),
            status: 0,
            success_false: false,
        })
    })?;
    Ok(serde_json::from_value(inner.clone())?)
}

/// Parse a home/explore/charts/moods-style sections response.
pub fn parse_home(json: &str) -> Result<HomeResponse> {
    let v: serde_json::Value = serde_json::from_str(json)?;
    check_success(&v)?;
    Ok(serde_json::from_value(v)?)
}

/// Parse a search response.
pub fn parse_search(json: &str) -> Result<SearchResponse> {
    let v: serde_json::Value = serde_json::from_str(json)?;
    check_success(&v)?;
    Ok(serde_json::from_value(v)?)
}

/// Parse a {"success": true, "song": {...}} response.
pub fn parse_song(json: &str) -> Result<SongDetail> {
    envelope(json, "song")
}

/// Parse a {"success": true, "track": {...}} audio response.
/// Bug M6: an empty `best.url` is rejected — serde accepts an empty
/// String, but the player cannot play an empty URL.
/// S-05 (Fix Pass 3): a non-https `best.url` is rejected too — the
/// player must never fetch a stream over cleartext.
pub fn parse_audio(json: &str) -> Result<SongStream> {
    let stream: SongStream = envelope(json, "track")?;
    if stream.best.url.is_empty() {
        return Err(Error::Api(ApiError {
            message: "audio response has an empty best.url".to_string(),
            status: 0,
            success_false: false,
        }));
    }
    require_https_url(&stream.best.url, "audio best.url")?;
    Ok(stream)
}

/// Parse a {"success": true, "lyrics": {...}} response.
pub fn parse_lyrics(json: &str) -> Result<Lyrics> {
    envelope(json, "lyrics")
}

/// Parse a {"success": true, "album": {...}} response.
pub fn parse_album(json: &str) -> Result<AlbumDetail> {
    envelope(json, "album")
}

/// Parse a {"success": true, "artist": {...}} response.
pub fn parse_artist(json: &str) -> Result<ArtistDetail> {
    envelope(json, "artist")
}

/// Parse a {"success": true, "playlist": {...}} response.
pub fn parse_playlist(json: &str) -> Result<PlaylistDetail> {
    envelope(json, "playlist")
}

/// Parse a {"success": true, "total": N, "moods": [...]} response.
pub fn parse_moods(json: &str) -> Result<MoodsResponse> {
    let v: serde_json::Value = serde_json::from_str(json)?;
    check_success(&v)?;
    Ok(serde_json::from_value(v)?)
}

/// Parse a {"success": true, "sections": [...]} mood response.
/// Same shape as home/explore/charts.
pub fn parse_mood(json: &str) -> Result<HomeResponse> {
    parse_home(json)
}

/// Raw download/v3 envelope (only the fields DownloadInfo is built from).
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct RawDownload {
    video_id: String,
    title: String,
    channel: Option<RawChannel>,
    thumbnail: Option<String>,
    duration: Option<String>,
    duration_seconds: Option<u64>,
    download: RawDownloadFile,
    #[serde(default)]
    available_formats: Option<RawFormats>,
}

#[derive(Deserialize)]
struct RawChannel {
    name: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct RawDownloadFile {
    url: String,
    filename: Option<String>,
    content_type: Option<String>,
    size_bytes: Option<u64>,
    size_mb: Option<f64>,
    proxy_url: Option<String>,
}

#[derive(Deserialize)]
struct RawFormats {
    #[serde(default)]
    items: Vec<DownloadFormat>,
}

/// Parse a download/v3 response into [`DownloadInfo`], selecting the
/// frugal Opus 71 kbps audio-only format (see [`select_audio_format`]).
/// Errors when the response carries no usable format at all.
pub fn parse_download(json: &str) -> Result<DownloadInfo> {
    // Bug M5: check the envelope first, like every other parser — a
    // {"success": false} response must surface as Error::Api carrying
    // the envelope's own message, not as a confusing Json error about
    // a missing field.
    let v: serde_json::Value = serde_json::from_str(json)?;
    check_success(&v)?;
    let raw: RawDownload = serde_json::from_value(v)?;
    // S-05 (Fix Pass 3): URL hasil server harus https — download.url
    // maupun proxyUrl. http:// di sini berarti proxy/CDN sudah
    // mengembalikan cleartext; tolak seluruh respons, jangan fallback
    // diam-diam ke URL lain.
    require_https_url(&raw.download.url, "download.url")?;
    if let Some(proxy) = &raw.download.proxy_url {
        require_https_url(proxy, "download.proxyUrl")?;
    }
    let formats = raw.available_formats.map(|f| f.items).unwrap_or_default();
    let selected = select_audio_format(&formats).ok_or_else(|| {
        Error::Api(ApiError {
            message: "download response has no available formats".to_string(),
            status: 0,
            success_false: false,
        })
    })?;
    Ok(DownloadInfo {
        video_id: raw.video_id,
        title: raw.title,
        channel: raw.channel.map(|c| c.name),
        thumbnail: raw.thumbnail,
        duration: raw.duration,
        duration_seconds: raw.duration_seconds,
        download_url: raw.download.url,
        filename: raw.download.filename,
        content_type: raw.download.content_type,
        size_bytes: raw.download.size_bytes,
        size_mb: raw.download.size_mb,
        proxy_url: raw.download.proxy_url,
        formats,
        selected_format: selected,
    })
}

/// Parse a {"success": false, "error": "...", "status": 400} response.
pub fn parse_error(json: &str) -> Result<ApiError> {
    Ok(serde_json::from_str(json)?)
}
