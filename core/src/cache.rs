//! Tiny file cache for home/search-style responses.
//! Audio stream URLs are never cached (they expire).

use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, SystemTime};

/// Default cap for the whole cache dir (bug M8 / revisi putaran 5):
/// home/explore/charts/moods responses are small, 10 MB is ample on a
/// low-end phone and stops the cache growing without bound.
pub const DEFAULT_MAX_BYTES: u64 = 10 * 1024 * 1024;

/// Deterministic FNV-1a 64-bit hash (offset basis / prime from the
/// FNV spec). Std-only and stable across processes and restarts —
/// required here, because the hash IS the cache file name.
fn fnv1a_64(s: &str) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for b in s.as_bytes() {
        hash ^= *b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash
}
/// Penghitung unik per proses untuk nama file sementara `put` (F5):
/// dua core (`MusicToday`) dalam satu proses yang berbagi satu direktori
/// cache tidak boleh berebut nama temp yang sama saat menulis kunci
/// yang sama bersamaan.
static TMP_COUNTER: AtomicU64 = AtomicU64::new(0);

pub struct FileCache {
    dir: PathBuf,
    max_bytes: Option<u64>,
}

impl FileCache {
    pub fn new(dir: impl AsRef<Path>) -> Self {
        Self::with_limit(dir, DEFAULT_MAX_BYTES)
    }

    /// `max_bytes`: total cap for the dir; oldest entries (by mtime)
    /// are evicted on `put` while the total is over the cap.
    pub fn with_limit(dir: impl AsRef<Path>, max_bytes: u64) -> Self {
        let dir = dir.as_ref().to_path_buf();
        let _ = fs::create_dir_all(&dir);
        Self {
            dir,
            max_bytes: Some(max_bytes),
        }
    }

    /// File name for `key`.
    ///
    /// RUST3 C2 (audit 2026-12-21): the old scheme sanitised the key
    /// by mapping every non-alphanumeric character to `_`, so distinct
    /// keys collided on one file (`search:a b:none` and
    /// `search:a_b:none` both became `search_a_b_none.json`) and one
    /// request could be served another request's cached data.
    /// The file name is now `<tag>-<hash>.json`, where `<hash>` is a
    /// deterministic FNV-1a 64-bit hash of the FULL key string — so
    /// two different keys map to different files (up to the 2^-64
    /// accidental-collision probability of the hash), while `<tag>`
    /// (the sanitised namespace before the first `:`) keeps the file
    /// recognisable when listing the cache dir. The name contains
    /// only `[a-z0-9_-]`, so no key — including `../` — can escape
    /// the cache dir.
    /// FNV-1a is used instead of `DefaultHasher` (randomised per
    /// process: the same key would map to a different file after a
    /// restart) and instead of a SHA-256 crate (no new dependency
    /// for a phone cache; 64 bits is ample here).
    ///
    /// Old-format files (`search_a_b_none.json`, ...) are NEVER
    /// addressed by this scheme, so a colliding entry written by an
    /// older build can no longer be served — it is orphaned and is
    /// reclaimed by the 10 MB eviction cap like any other stale file.
    fn path(&self, key: &str) -> PathBuf {
        let tag: String = key
            .split(':')
            .next()
            .unwrap_or("cache")
            .chars()
            .filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '_')
            .take(16)
            .collect();
        let tag = if tag.is_empty() {
            "cache".to_string()
        } else {
            tag
        };
        self.dir.join(format!("{tag}-{:016x}.json", fnv1a_64(key)))
    }

    /// Nama file sementara (F5): hanya untuk temp `put` —
    /// keunikan temp dijamin pid + counter, jadi tabrakan sanitasi
    /// di sini tidak berpengaruh. Nama akhir tetap memakai skema
    /// hash F2 di atas, bukan fungsi ini.
    fn safe_key(key: &str) -> String {
        key.chars()
            .map(|c| {
                if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                    c
                } else {
                    '_'
                }
            })
            .collect()
    }

    /// Returns the cached body when it exists and is younger than
    /// `max_age_secs`; otherwise `None`.
    pub fn get(&self, key: &str, max_age_secs: u64) -> Option<String> {
        let path = self.path(key);
        let meta = fs::metadata(&path).ok()?;
        let modified = meta.modified().ok()?;
        let age = SystemTime::now().duration_since(modified).ok()?;
        if age >= Duration::from_secs(max_age_secs) {
            return None;
        }
        fs::read_to_string(path).ok()
    }

    /// Delete the entry for `key` (C11, sapu bug runtime 2026-12-22):
    /// a cached body that no longer parses is treated as a miss, and
    /// the poisoned file is removed so the next call re-fetches
    /// instead of failing again until the TTL expires. A missing file
    /// is not an error.
    pub fn invalidate(&self, key: &str) {
        let _ = fs::remove_file(self.path(key));
    }

    /// Write an entry, then evict oldest entries while the dir total
    /// is over the cap. Returns the write error instead of swallowing
    /// it (bug M8); callers that treat the cache as best-effort use
    /// `let _ =`.
    ///
    /// F5 (core kedua): tulisnya ATOMIK — isi ditulis ke file
    /// sementara di direktori yang sama lalu `rename` ke nama akhir.
    /// `rename` dalam satu filesystem bersifat atomik, jadi core
    /// kedua yang membaca kunci yang sama hanya melihat isi lama yang
    /// lengkap atau isi baru yang lengkap, tidak pernah badan
    /// setengah-tertulis (tulis langsung ke file akhir dulu bisa
    /// tercampur/terpotong bila dua core menulis bersamaan, dan racun
    /// itu yang dulu ditangani C11). Nama temp unik per proses
    /// (pid + counter) supaya dua penulis bersamaan tidak berebut
    /// temp yang sama; ekstensi `.tmp` supaya `evict_if_needed`
    /// (hanya `*.json`) tidak pernah menghapus temp yang sedang
    /// ditulis, dan sisa temp dari proses yang mati di tengah jalan
    /// tidak pernah dibaca `get`.
    pub fn put(&self, key: &str, body: &str) -> io::Result<()> {
        let path = self.path(key);
        let n = TMP_COUNTER.fetch_add(1, Ordering::Relaxed);
        let tmp = self.dir.join(format!(
            ".{}.{}-{}.tmp",
            Self::safe_key(key),
            std::process::id(),
            n
        ));
        let result = (|| {
            fs::write(&tmp, body)?;
            fs::rename(&tmp, &path)
        })();
        if result.is_err() {
            let _ = fs::remove_file(&tmp);
        }
        result?;
        self.evict_if_needed(&path);
        Ok(())
    }

    /// Delete oldest `*.json` entries until the dir total fits the cap.
    /// The entry just written is never evicted (even if it alone is
    /// over the cap, a single oversized entry is kept, not deleted).
    fn evict_if_needed(&self, keep: &Path) {
        let max = match self.max_bytes {
            Some(m) => m,
            None => return,
        };
        let entries = match fs::read_dir(&self.dir) {
            Ok(e) => e,
            Err(_) => return,
        };
        let mut files: Vec<(PathBuf, u64, SystemTime)> = entries
            .filter_map(|e| e.ok())
            .map(|e| e.path())
            .filter(|p| p.extension().is_some_and(|x| x == "json"))
            .filter_map(|p| {
                let meta = fs::metadata(&p).ok()?;
                Some((p, meta.len(), meta.modified().ok()?))
            })
            .collect();
        let mut total: u64 = files.iter().map(|(_, len, _)| len).sum();
        if total <= max {
            return;
        }
        files.sort_by_key(|(_, _, mtime)| *mtime);
        for (path, len, _) in files {
            if total <= max {
                break;
            }
            if path == keep {
                continue;
            }
            if fs::remove_file(&path).is_ok() {
                total -= len;
            }
        }
    }
}
