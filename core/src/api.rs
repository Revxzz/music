//! Blocking HTTP client for simple-ytapi (see docs/API-CONTRACT.md).
//!
//! Rules from the contract, enforced here:
//! - browser User-Agent (Cloudflare 403s anything else, error 1010)
//! - no API key / auth header
//! - lyrics() always sends artist AND title (API 400s otherwise)

use crate::body_limit::{read_body_limited, MAX_RESPONSE_BODY_BYTES};
use crate::cache::FileCache;
use crate::local::LocalClient;
use crate::models::*;
use reqwest::blocking::Client;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

pub const BASE_URL: &str = "https://yt.apime.cyou";
pub const USER_AGENT: &str = "Mozilla/5.0 (Linux; Android 13; Pixel 7) \
    AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

/// Home/search responses are cached for this long; audio URLs are never cached.
pub const CACHE_TTL_SECS: u64 = 3600;

/// Ruling M7 (2026-12-20 22:56 WIB, LEDGER.md): `search()` IS cached,
/// with a SHORT TTL of 300 seconds, keyed per query+filter.
/// The key is length-prefixed (`search:<len(query)>:<query>:<filter>`)
/// so it is injective: RUST3 C2 showed the plain `search:<query>:
/// <filter>` form let ("a:b", filter "c") and ("a", filter "b:c")
/// build the IDENTICAL key string. A missing filter is keyed as `none`,
/// so `None` and `Some("songs")` never share an entry.
pub const SEARCH_TTL_SECS: u64 = 300;

/// Default retry policy (bug I5): up to 3 retries for 429/5xx with
/// exponential backoff from this base delay. 4xx is never retried.
pub const DEFAULT_MAX_RETRIES: u8 = 3;
pub const DEFAULT_RETRY_BASE_DELAY_MS: u64 = 500;
/// A single backoff wait never exceeds this, even when the server's
/// `Retry-After` asks for longer (a phone should not block for minutes).
pub const MAX_BACKOFF_MS: u64 = 5_000;

/// Per-attempt network timeout (bug I4). Applies to ONE attempt, not
/// to the whole operation — see the operation deadlines below.
pub const PER_ATTEMPT_TIMEOUT_SECS: u64 = 15;

/// F7 (FINAL-REVIEW-2): total deadline per operation, checked between
/// attempts. Without it the worst case was 4 attempts x 15s + backoff
/// (~67s) of blocking before an error came back. The deadline bounds
/// the whole `get_json` call — attempts, backoff waits, and slow
/// responses — so one tap on a slow server can never hang the caller
/// for a minute. Documented in docs/API-CONTRACT.md.
/// Default for home/search/song/lyrics/detail/download.
pub const DEFAULT_OPERATION_DEADLINE_SECS: u64 = 30;
/// Audio gets a shorter deadline: playback must fail fast so the UI
/// can fall back / report quickly instead of stalling the player.
pub const AUDIO_OPERATION_DEADLINE_SECS: u64 = 20;

pub struct YtapiClient {
    base_url: String,
    client: Client,
    cache: Option<FileCache>,
    max_retries: u8,
    retry_base_delay_ms: u64,
    /// F7: total deadline per operation (default
    /// [`DEFAULT_OPERATION_DEADLINE_SECS`]); audio uses `audio_deadline`.
    operation_deadline: Duration,
    audio_deadline: Duration,
    /// Jalur cadangan Innertube (Task 8). Dipakai hanya bila `fallback`
    /// aktif dan request ytapi gagal dengan error yang layak difallback.
    local: LocalClient,
    fallback: bool,
    /// True bila request terakhir yang berhasil lewat jalur Lokal —
    /// dibaca UI untuk penanda "mode cadangan". F5: di-reset ke false
    /// pada tiap request ytapi (primer) yang sukses, jadi banner hanya
    /// mencerminkan request terakhir, bukan "pernah fallback sekali".
    /// M1 (RUST3, 2026-12-22): cache hit atas data ytapi juga me-reset
    /// flag — flag mencerminkan ASAL data terakhir yang ditampilkan
    /// (ytapi, lewat jaringan atau cache segar), bukan "request jaringan
    /// terakhir". Tanpa ini banner "mode cadangan" tetap menyala padahal
    /// layar menampilkan data ytapi dari cache.
    fallback_active: AtomicBool,
}

/// Error ytapi yang layak mencoba jalur Lokal: jaringan mati, atau
/// server/proxy menolak (Cloudflare 403, 5xx). F4: `success: false`
/// pada HTTP 200 juga layak — proxy menjawab 200 tapi badannya
/// menyatakan gagal (`ApiError.success_false`, hanya disetel oleh
/// `check_success` di `models.rs`), jadi upstream primer yang
/// bermasalah dan jalur berikutnya patut dicoba. Error lain (400, 404,
/// 429 rate-limit, JSON rusak, missing-key, deadline) dikembalikan
/// apa adanya — fallback tidak akan memperbaikinya. Pembedanya adalah
/// status HTTP, bukan isi envelope: HTTP 400 dengan body
/// `success:false` yang sama tetap TIDAK fallback (dikunci
/// `no_fallback_on_400` di `fallback_domain.rs`), karena di sana
/// server menolak request-nya secara eksplisit.
fn fallback_eligible(e: &Error) -> bool {
    match e {
        Error::Network(_) => true,
        Error::Http(status) => *status == 403 || (500..=599).contains(status),
        Error::Api(api_err) => api_err.success_false,
        _ => false,
    }
}

fn fallback_err(primary: Error, local_err: Error) -> Error {
    Error::Api(ApiError {
        message: format!("ytapi tidak tersedia ({primary}); jalur Lokal juga gagal: {local_err}"),
        status: 0,
        success_false: false,
    })
}

impl YtapiClient {
    pub fn new() -> Result<Self> {
        Self::with_base(BASE_URL)
    }

    pub fn with_base(base_url: &str) -> Result<Self> {
        // I4: fail fast instead of hanging forever on a slow/dead API.
        // S-05 (Fix Pass 3): https_only — jangan ikuti redirect
        // https→http (default reqwest: sampai 10 hop). Diberlakukan
        // bila base-nya https (produksi: BASE_URL). Base http hanya
        // dipakai tes dengan mock server loopback (127.0.0.1) — cleartext
        // ke loopback bukan ancaman S-05, dan memaksa https di sana
        // mematikan harness tes mock tanpa menambah keamanan produksi.
        // Base URL dikontrol kode, bukan server — server tidak bisa
        // mengubah base menjadi http.
        let https_only = base_url
            .trim_start()
            .to_ascii_lowercase()
            .starts_with("https://");
        let client = Client::builder()
            .user_agent(USER_AGENT)
            .https_only(https_only)
            .timeout(Duration::from_secs(PER_ATTEMPT_TIMEOUT_SECS))
            .build()?;
        Ok(Self {
            base_url: base_url.trim_end_matches('/').to_string(),
            client,
            cache: None,
            max_retries: DEFAULT_MAX_RETRIES,
            retry_base_delay_ms: DEFAULT_RETRY_BASE_DELAY_MS,
            operation_deadline: Duration::from_secs(DEFAULT_OPERATION_DEADLINE_SECS),
            audio_deadline: Duration::from_secs(AUDIO_OPERATION_DEADLINE_SECS),
            local: LocalClient::new()?,
            fallback: false,
            fallback_active: AtomicBool::new(false),
        })
    }

    pub fn with_cache(mut self, cache: FileCache) -> Self {
        self.cache = Some(cache);
        self
    }

    /// Task 8: aktifkan mode cadangan — home/search/audio mencoba ytapi
    /// dulu, lalu jalur Lokal bila ytapi gagal (network/403/5xx).
    pub fn with_fallback(mut self) -> Self {
        self.fallback = true;
        self
    }

    /// Ganti klien Lokal (untuk tes: arahkan ke base yang mati).
    pub fn with_local_client(mut self, local: LocalClient) -> Self {
        self.local = local;
        self
    }

    /// True bila request terakhir yang berhasil datang dari jalur Lokal.
    pub fn fallback_active(&self) -> bool {
        self.fallback_active.load(Ordering::Relaxed)
    }

    fn mark_fallback(&self) {
        self.fallback_active.store(true, Ordering::Relaxed);
    }

    /// F5: tiap request ytapi (primer) yang sukses mengembalikan flag
    /// ke false — banner "mode cadangan" hanya mencerminkan request
    /// terakhir, dan hilang sendiri begitu ytapi pulih. M1 (RUST3):
    /// cache hit atas data ytapi juga memanggil ini (lihat
    /// `get_cached_parsed`). M3 (RUST3): reset manual dari luar lewat
    /// `MusicToday::clear_fallback` (bridge.rs) juga memakai ini.
    pub fn clear_fallback(&self) {
        self.fallback_active.store(false, Ordering::Relaxed);
    }

    /// Override the retry policy (bug I5). Tests use a tiny base delay
    /// so retry tests stay fast; production keeps the defaults.
    pub fn with_retry_policy(mut self, max_retries: u8, retry_base_delay_ms: u64) -> Self {
        self.max_retries = max_retries;
        self.retry_base_delay_ms = retry_base_delay_ms;
        self
    }

    /// F7: override the total operation deadlines (tests use short
    /// deadlines so deadline tests stay fast; production keeps the
    /// defaults — 30s general, 20s audio).
    pub fn with_operation_deadlines(
        mut self,
        operation_deadline: Duration,
        audio_deadline: Duration,
    ) -> Self {
        self.operation_deadline = operation_deadline;
        self.audio_deadline = audio_deadline;
        self
    }

    /// Error returned when the total operation deadline (F7) is
    /// exceeded. An `Api` error with status 0 (like `fallback_err`):
    /// deliberately NOT fallback-eligible, so a dead-slow ytapi does
    /// not also burn time on the Local path before the caller hears
    /// back — the deadline error itself is the answer.
    fn deadline_err(deadline: Duration) -> Error {
        Error::Api(ApiError {
            message: format!(
                "batas waktu operasi {} detik terlampaui — server terlalu lambat, coba lagi",
                deadline.as_secs()
            ),
            status: 0,
            success_false: false,
        })
    }

    /// Backoff wait before retry `attempt` (0-based): exponential from
    /// the base delay, capped at [`MAX_BACKOFF_MS`]. A `Retry-After`
    /// header (seconds) overrides the computed delay, also capped.
    fn backoff_wait(&self, attempt: u8, retry_after_secs: Option<u64>) -> Duration {
        let ms = match retry_after_secs {
            Some(s) => s.saturating_mul(1000),
            None => self
                .retry_base_delay_ms
                .saturating_mul(1u64 << attempt.min(10)),
        };
        Duration::from_millis(ms.min(MAX_BACKOFF_MS))
    }

    fn get_json(&self, path: &str, query: &[(&str, &str)]) -> Result<serde_json::Value> {
        self.get_json_deadline(path, query, self.operation_deadline)
    }

    /// GET with an explicit total deadline (F7). The deadline bounds
    /// the whole call: every attempt is capped at the time remaining
    /// (`min(15s, remaining)`, so a single stalled attempt cannot
    /// overshoot the deadline by more than the in-flight request), and
    /// backoff waits are cut short once the deadline is reached.
    /// S-02 (Fix Pass 4): the response body is also capped at
    /// [`MAX_RESPONSE_BODY_BYTES`] (10 MB) — read streaming with a
    /// byte count of our own, so a giant response is rejected before
    /// it can flood memory.
    fn get_json_deadline(
        &self,
        path: &str,
        query: &[(&str, &str)],
        deadline: Duration,
    ) -> Result<serde_json::Value> {
        let url = format!("{}{}", self.base_url, path);
        let start = Instant::now();
        let mut attempt: u8 = 0;
        loop {
            // F7: no new attempt once the total deadline is spent.
            let remaining = deadline.saturating_sub(start.elapsed());
            if remaining.is_zero() {
                return Err(Self::deadline_err(deadline));
            }
            // Bound this attempt by the time left, never above the
            // per-attempt timeout — a stalled server then fails at the
            // deadline instead of at attempt-timeout + overrun.
            let per_attempt = remaining.min(Duration::from_secs(PER_ATTEMPT_TIMEOUT_SECS));
            let deadline_bound = per_attempt < Duration::from_secs(PER_ATTEMPT_TIMEOUT_SECS);
            let resp = match self
                .client
                .get(&url)
                .query(query)
                .timeout(per_attempt)
                .send()
            {
                Ok(r) => r,
                // A timeout on a deadline-bound attempt means the
                // deadline itself ran out mid-flight — report it as
                // such; a plain 15s timeout keeps the old behaviour
                // (Network error, no retry).
                Err(e) if e.is_timeout() && deadline_bound => {
                    return Err(Self::deadline_err(deadline));
                }
                Err(e) => return Err(e.into()),
            };
            let status = resp.status();
            let retry_after = resp
                .headers()
                .get("retry-after")
                .and_then(|v| v.to_str().ok())
                .and_then(|s| s.trim().parse::<u64>().ok());
            // S-02 (Fix Pass 4): baca body secara streaming dengan
            // hitungan byte sendiri — `resp.text()` tidak punya batas
            // dan respons raksasa akan menumpuk di memori. Batas:
            // [`MAX_RESPONSE_BODY_BYTES`] (10 MB); lihat body_limit.rs.
            let text = read_body_limited(resp, MAX_RESPONSE_BODY_BYTES)?;
            if status.is_success() {
                // M5: an HTTP 200 can still carry {"success": false, ...} —
                // reject it here with the envelope's own error, before any
                // caller parses an empty body as a silent success.
                let value: serde_json::Value = serde_json::from_str(&text)?;
                check_success(&value)?;
                // F5: a successful primary ytapi request clears the
                // fallback flag — the banner reflects the last request.
                self.clear_fallback();
                return Ok(value);
            }
            // Retryable: 429 (rate limit) and 5xx only, never 4xx.
            let retryable = status.as_u16() == 429 || status.is_server_error();
            if retryable && attempt < self.max_retries {
                let wait = self.backoff_wait(attempt, retry_after);
                // F7: never sleep past the deadline — if the next
                // attempt cannot start before the deadline, fail now.
                if start.elapsed() + wait >= deadline {
                    return Err(Self::deadline_err(deadline));
                }
                std::thread::sleep(wait);
                attempt += 1;
                continue;
            }
            if status.as_u16() == 429 {
                return Err(Error::RateLimited {
                    retry_after_secs: retry_after,
                });
            }
            // C1 (RUST3, 2026-12-22): 403/5xx must stay
            // fallback-eligible even when the error body is JSON —
            // check the status BEFORE trying `ApiError`, because any
            // JSON object parses as `ApiError` (both fields
            // `#[serde(default)]`), and `Error::Api` is not
            // fallback-eligible, so a JSON 500 used to never reach
            // the Local path. 400/404 with a JSON body still become
            // `Error::Api` below and stay ineligible, as designed.
            if status.as_u16() == 403 || status.is_server_error() {
                return Err(Error::Http(status.as_u16()));
            }
            if let Ok(err) = serde_json::from_str::<ApiError>(&text) {
                return Err(Error::Api(err));
            }
            return Err(Error::Http(status.as_u16()));
        }
    }

    /// Cached GET that parses the body into `T` via `parse`
    /// (home/search/explore/charts/album/artist/playlist/moods/mood).
    ///
    /// C11 (sapu bug runtime 2026-12-22): dua racun cache yang dulu
    /// membuat panggilan gagal keras padahal jaringan/server sehat.
    /// Pertama, entri cache yang isinya bukan JSON valid — `put`
    /// menulis dengan `fs::write` non-atomik, jadi proses yang mati
    /// di tengah tulis meninggalkan file terpotong. Dulu
    /// `serde_json::from_str(&body)?` langsung mengembalikan
    /// `Error::Json` TANPA mencoba jaringan atau fallback Lokal,
    /// dan entri racun itu bertahan sampai TTL habis (home 1 jam).
    /// Kedua, badan respons jaringan yang JSON-nya valid tapi
    /// bentuknya tidak cocok dengan `T` — dulu badan itu tetap
    /// di-`put` ke cache SEBELUM pemanggil memvalidasi bentuknya,
    /// sehingga setiap panggilan berikut gagal di parse sampai TTL
    /// habis, bahkan setelah server diperbaiki (bentuk API pernah
    /// berubah, 2026-12-21: audio).
    /// Kini: entri cache yang gagal di-parse dianggap miss — dihapus
    /// (`invalidate`) lalu jaringan dicoba; dan ke cache hanya
    /// disimpan badan yang SUDAH berhasil di-parse. Entri yang valid
    /// dan segar tetap dilayani dari cache seperti sebelumnya (tes
    /// `home_second_call_served_from_cache`).
    fn get_cached_parsed<T>(
        &self,
        key: &str,
        path: &str,
        query: &[(&str, &str)],
        ttl_secs: u64,
        parse: impl Fn(&str) -> Result<T>,
    ) -> Result<T> {
        if let Some(cache) = &self.cache {
            if let Some(body) = cache.get(key, ttl_secs) {
                match parse(&body) {
                    Ok(parsed) => {
                        // M1 (RUST3): entri cache adalah data ytapi,
                        // bukan data Lokal — menyajikannya sambil flag
                        // fallback menyala berarti banner "mode cadangan"
                        // berbohong tentang asal data yang ditampilkan.
                        // Cache hit di sini setara sukses primer (F5):
                        // reset flag, seperti sukses jaringan apa pun
                        // (lihat `clear_fallback` di `get_json_deadline`).
                        self.clear_fallback();
                        return Ok(parsed);
                    }
                    // Entri racun: hapus lalu jatuh ke jaringan di bawah.
                    Err(_) => cache.invalidate(key),
                }
            }
        }
        let value = self.get_json(path, query)?;
        let raw = value.to_string();
        let parsed = parse(&raw)?;
        if let Some(cache) = &self.cache {
            // Cache is best-effort: a failed write must not fail the call.
            // Hanya badan yang lolos parse yang disimpan — badan
            // berbentuk salah tidak pernah meracuni cache.
            let _ = cache.put(key, &raw);
        }
        Ok(parsed)
    }

    pub fn home(&self) -> Result<HomeResponse> {
        match self.get_cached_parsed("home", "/api/music/home", &[], CACHE_TTL_SECS, parse_home) {
            Ok(home) => Ok(home),
            Err(e) if self.fallback && fallback_eligible(&e) => match self.local.home() {
                Ok(home) => {
                    self.mark_fallback();
                    Ok(home)
                }
                Err(local_err) => Err(fallback_err(e, local_err)),
            },
            Err(e) => Err(e),
        }
    }

    pub fn explore(&self) -> Result<HomeResponse> {
        self.get_cached_parsed(
            "explore",
            "/api/music/explore",
            &[],
            CACHE_TTL_SECS,
            parse_home,
        )
    }

    pub fn charts(&self) -> Result<HomeResponse> {
        self.get_cached_parsed(
            "charts",
            "/api/music/charts",
            &[],
            CACHE_TTL_SECS,
            parse_home,
        )
    }

    /// Ruling M7: cached with TTL [`SEARCH_TTL_SECS`] (300s), keyed per
    /// query+filter — length-prefixed (see the M7 comment above), so
    /// the separator can never make two requests share one key.
    pub fn search(&self, q: &str, filter: Option<&str>) -> Result<SearchResponse> {
        let mut query = vec![("q", q)];
        if let Some(f) = filter {
            query.push(("filter", f));
        }
        let key = format!("search:{}:{}:{}", q.len(), q, filter.unwrap_or("none"));
        match self.get_cached_parsed(
            &key,
            "/api/music/search",
            &query,
            SEARCH_TTL_SECS,
            parse_search,
        ) {
            Ok(search) => Ok(search),
            Err(e) if self.fallback && fallback_eligible(&e) => {
                match self.local.search(q, filter) {
                    Ok(search) => {
                        self.mark_fallback();
                        Ok(search)
                    }
                    Err(local_err) => Err(fallback_err(e, local_err)),
                }
            }
            Err(e) => Err(e),
        }
    }

    pub fn song(&self, id: &str) -> Result<SongDetail> {
        // REVISION-CANDIDATES #2: use envelope() (via parse_song) so a
        // missing key is reported by name — never unwrap_or(Value::Null),
        // which turned it into a confusing "invalid type: null".
        let v = self.get_json("/api/music/song", &[("id", id)])?;
        parse_song(&v.to_string())
    }

    pub fn audio(&self, id: &str) -> Result<SongStream> {
        // Never cached: stream URLs expire (~6h) and must be fresh.
        // F7: audio uses the shorter deadline (20s) so playback fails
        // fast instead of stalling the player.
        match self.get_json_deadline("/api/music/audio", &[("id", id)], self.audio_deadline) {
            Ok(v) => {
                let mut stream = parse_audio(&v.to_string())?;
                // M1: stamp the fetch time so remaining lifetime is real, not a
                // snapshot that stays "fresh" forever if the object is stored.
                stream.fetched_at_unix = now_unix_secs();
                Ok(stream)
            }
            Err(e) if self.fallback && fallback_eligible(&e) => match self.local.audio(id) {
                Ok(stream) => {
                    self.mark_fallback();
                    Ok(stream)
                }
                Err(local_err) => Err(fallback_err(e, local_err)),
            },
            Err(e) => Err(e),
        }
    }

    /// artist and title are REQUIRED by the API (400 otherwise) even
    /// though the original APK interface marked them optional.
    pub fn lyrics(&self, id: &str, artist: &str, title: &str) -> Result<Lyrics> {
        let v = self.get_json(
            "/api/music/lyrics",
            &[("id", id), ("artist", artist), ("title", title)],
        )?;
        parse_lyrics(&v.to_string())
    }

    /// `GET /api/music/album?id=...` — cached (album data rarely changes).
    pub fn album(&self, id: &str) -> Result<AlbumDetail> {
        self.get_cached_parsed(
            &format!("album:{id}"),
            "/api/music/album",
            &[("id", id)],
            CACHE_TTL_SECS,
            parse_album,
        )
    }

    /// `GET /api/music/artist?id=...` — cached.
    pub fn artist(&self, id: &str) -> Result<ArtistDetail> {
        self.get_cached_parsed(
            &format!("artist:{id}"),
            "/api/music/artist",
            &[("id", id)],
            CACHE_TTL_SECS,
            parse_artist,
        )
    }

    /// `GET /api/music/playlist?id=...` — cached.
    pub fn playlist(&self, id: &str) -> Result<PlaylistDetail> {
        self.get_cached_parsed(
            &format!("playlist:{id}"),
            "/api/music/playlist",
            &[("id", id)],
            CACHE_TTL_SECS,
            parse_playlist,
        )
    }

    /// `GET /api/music/moods` — cached (static list).
    pub fn moods(&self) -> Result<MoodsResponse> {
        self.get_cached_parsed(
            "moods",
            "/api/music/moods",
            &[],
            CACHE_TTL_SECS,
            parse_moods,
        )
    }

    /// `GET /api/music/mood?params=...&browseId=...` — playlists for one
    /// mood. `params` comes from a [`Mood`]; `browse_id` defaults to
    /// `FEmusic_moods_and_genres_category` (the value in every moods entry).
    /// Cached per params AND browse_id — RUST3 M7: the old key
    /// (`mood:{params}`) dropped `browse_id`, so two moods with the
    /// same params but different browseIds shared one entry. The key
    /// is length-prefixed like `search` so the separator can never
    /// make two requests share one key.
    pub fn mood(&self, params: &str, browse_id: Option<&str>) -> Result<HomeResponse> {
        let browse_id = browse_id.unwrap_or("FEmusic_moods_and_genres_category");
        self.get_cached_parsed(
            &format!("mood:{}:{}:{}", params.len(), params, browse_id),
            "/api/music/mood",
            &[("params", params), ("browseId", browse_id)],
            CACHE_TTL_SECS,
            parse_mood,
        )
    }

    /// `GET /api/download/v3?id=...&type=audio` — NEVER cached: the
    /// resolved download URL is single-use / time-limited like audio.
    /// The returned [`DownloadInfo`] pre-selects audio-only Opus 71 kbps
    /// as the frugal default (API-CONTRACT.md § Download).
    pub fn download(&self, id: &str) -> Result<DownloadInfo> {
        let v = self.get_json("/api/download/v3", &[("id", id), ("type", "audio")])?;
        parse_download(&v.to_string())
    }
}
