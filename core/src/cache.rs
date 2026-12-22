//! Tiny file cache for home/search-style responses.
//! Audio stream URLs are never cached (they expire).

use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::time::{Duration, SystemTime};

/// Default cap for the whole cache dir (bug M8 / revisi putaran 5):
/// home/explore/charts/moods responses are small, 10 MB is ample on a
/// low-end phone and stops the cache growing without bound.
pub const DEFAULT_MAX_BYTES: u64 = 10 * 1024 * 1024;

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

    fn path(&self, key: &str) -> PathBuf {
        let safe: String = key
            .chars()
            .map(|c| {
                if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                    c
                } else {
                    '_'
                }
            })
            .collect();
        self.dir.join(format!("{safe}.json"))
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
    pub fn put(&self, key: &str, body: &str) -> io::Result<()> {
        let path = self.path(key);
        fs::write(&path, body)?;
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
