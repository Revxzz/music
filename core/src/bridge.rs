//! UniFFI bridge: exposes [`YtapiClient`] to Kotlin (Task 3, docs/PLAN.md).
//!
//! This module only *adds* FFI exports; it does not change any behaviour
//! of `YtapiClient`, `models`, or `cache`. The Kotlin side calls
//! `MusicToday.audio(id)` and maps the returned [`SongStream`] to
//! `StreamInfo` (see `app/src/main/java/com/musictoday/rust/`).

use crate::api::YtapiClient;
use crate::cache::FileCache;
use crate::models::{
    AlbumDetail, ArtistDetail, DownloadInfo, Error, HomeResponse, Lyrics, MoodsResponse,
    PlaylistDetail, SearchResponse, SongDetail, SongStream,
};

/// Error type visible to Kotlin. Variants carry plain data only so the
/// generated binding can represent them.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum BridgeError {
    #[error("HTTP {0}")]
    Http(u16),
    #[error("API error: {0}")]
    Api(String),
    #[error("JSON error: {0}")]
    Json(String),
    #[error("Network error: {0}")]
    Network(String),
    /// 429 after all retries (bug I5); seconds from `Retry-After`, if any.
    #[error("rate limited (429), retry after {0:?}s")]
    RateLimited(Option<u64>),
}

impl From<Error> for BridgeError {
    fn from(e: Error) -> Self {
        match e {
            Error::Http(s) => BridgeError::Http(s),
            Error::Api(e) => BridgeError::Api(e.message),
            Error::Json(e) => BridgeError::Json(e.to_string()),
            Error::Network(e) => BridgeError::Network(e.to_string()),
            Error::RateLimited { retry_after_secs } => BridgeError::RateLimited(retry_after_secs),
        }
    }
}

/// The single entry point Kotlin constructs. One instance owns one
/// reqwest client; audio URLs are never cached (see `api.rs`).
#[derive(uniffi::Object)]
pub struct MusicToday {
    client: YtapiClient,
}

#[uniffi::export]
impl MusicToday {
    /// Build a client. No network access happens here.
    /// Task 8 fallback is ON: home/search/audio try ytapi first, then
    /// the Local (Innertube) path if ytapi fails (network/403/5xx).
    #[uniffi::constructor]
    pub fn new() -> Result<Self, BridgeError> {
        Ok(Self {
            client: YtapiClient::new()?.with_fallback(),
        })
    }

    /// F1 (FINAL-REVIEW-2): build a client with a file cache rooted at
    /// `cache_dir` (Kotlin passes `context.cacheDir`). Home/search/
    /// explore/charts/album/artist/playlist/moods/mood are then served
    /// from cache within their TTLs (home 1h, search 300s per ruling
    /// M7) instead of hitting the network on every call. The directory
    /// is created if it does not exist; audio/download are never
    /// cached. Task 8 fallback is ON, same as [`Self::new`].
    /// Exposed as `MusicToday(cacheDir: String)` in Kotlin.
    #[uniffi::constructor]
    pub fn new_with_cache(cache_dir: String) -> Result<Self, BridgeError> {
        Ok(Self {
            client: YtapiClient::new()?
                .with_cache(FileCache::new(cache_dir))
                .with_fallback(),
        })
    }

    /// True if the last successful request came through the Local
    /// (fallback) path — Kotlin shows a "mode cadangan" indicator.
    /// Exposed as `fallbackActive()` in Kotlin.
    pub fn fallback_active(&self) -> bool {
        self.client.fallback_active()
    }

    /// M3 (RUST3): reset manual penanda "mode cadangan" — Kotlin
    /// memanggil ini saat app start, pull-to-refresh, atau ganti
    /// jaringan. Sebelumnya satu-satunya reset adalah otomatis: sukses
    /// primer ytapi (F5/B6) atau cache hit atas data ytapi (M1). Bila
    /// ytapi pulih tetapi pengguna hanya membuka layar ter-cache,
    /// tanpa reset manual flag tidak pernah padam sampai ada request
    /// jaringan berikutnya. Idempotent: aman dipanggil saat flag
    /// sudah false. Exposed as `clearFallback()` in Kotlin (binding
    /// perlu regen dari `.so` baru — lihat `core/BRIDGE.md`).
    pub fn clear_fallback(&self) {
        self.client.clear_fallback();
    }

    /// `GET /api/music/song?id=...` — song detail.
    pub fn song(&self, id: String) -> Result<SongDetail, BridgeError> {
        Ok(self.client.song(&id)?)
    }

    /// `GET /api/music/audio?id=...` — the only source of stream URLs.
    /// Returns the best format (`track.best`) plus `expiresInSeconds`.
    pub fn audio(&self, id: String) -> Result<SongStream, BridgeError> {
        Ok(self.client.audio(&id)?)
    }

    /// `GET /api/music/home` — sections for the Home screen.
    pub fn home(&self) -> Result<HomeResponse, BridgeError> {
        Ok(self.client.home()?)
    }

    /// `GET /api/music/search?q=...` — `filter` is e.g. `"songs"`.
    pub fn search(
        &self,
        query: String,
        filter: Option<String>,
    ) -> Result<SearchResponse, BridgeError> {
        Ok(self.client.search(&query, filter.as_deref())?)
    }

    /// `GET /api/music/lyrics?id=...&artist=...&title=...` — lyrics.
    /// `artist` and `title` are REQUIRED by the API (400 otherwise).
    pub fn lyrics(&self, id: String, artist: String, title: String) -> Result<Lyrics, BridgeError> {
        Ok(self.client.lyrics(&id, &artist, &title)?)
    }

    /// `GET /api/download/v3?id=...&type=audio` — download info; never
    /// cached, pre-selects audio-only Opus 71 kbps (see `api.rs`).
    pub fn download(&self, id: String) -> Result<DownloadInfo, BridgeError> {
        Ok(self.client.download(&id)?)
    }

    /// `GET /api/music/album?id=...` — album detail + track list.
    pub fn album(&self, id: String) -> Result<AlbumDetail, BridgeError> {
        Ok(self.client.album(&id)?)
    }

    /// `GET /api/music/artist?id=...` — artist detail + sections.
    pub fn artist(&self, id: String) -> Result<ArtistDetail, BridgeError> {
        Ok(self.client.artist(&id)?)
    }

    /// `GET /api/music/playlist?id=...` — playlist detail + track list.
    pub fn playlist(&self, id: String) -> Result<PlaylistDetail, BridgeError> {
        Ok(self.client.playlist(&id)?)
    }

    /// `GET /api/music/moods` — list of moods/genres with their `params`.
    pub fn moods(&self) -> Result<MoodsResponse, BridgeError> {
        Ok(self.client.moods()?)
    }

    /// N8 (FINAL-REVIEW-2): `GET /api/music/explore` — same shape as
    /// home (`sections[]`), cached 1h like home.
    pub fn explore(&self) -> Result<HomeResponse, BridgeError> {
        Ok(self.client.explore()?)
    }

    /// N8 (FINAL-REVIEW-2): `GET /api/music/charts` — charts
    /// (`sections[]`), cached 1h like home.
    pub fn charts(&self) -> Result<HomeResponse, BridgeError> {
        Ok(self.client.charts()?)
    }

    /// `GET /api/music/mood?params=...` — playlists for one mood.
    /// `browse_id` defaults to `FEmusic_moods_and_genres_category` when None.
    pub fn mood(
        &self,
        params: String,
        browse_id: Option<String>,
    ) -> Result<HomeResponse, BridgeError> {
        Ok(self.client.mood(&params, browse_id.as_deref())?)
    }
}
