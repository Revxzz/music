//! FileCache behavior: fresh entries hit, expired entries miss.

use musictoday_core::cache::FileCache;

fn tmpdir(name: &str) -> std::path::PathBuf {
    let dir = std::env::temp_dir().join(format!("musictoday-cache-test-{name}"));
    let _ = std::fs::remove_dir_all(&dir);
    dir
}

#[test]
fn put_then_get_returns_body() {
    let cache = FileCache::new(tmpdir("hit"));
    cache.put("home", r#"{"success":true}"#).unwrap();
    assert_eq!(
        cache.get("home", 3600).as_deref(),
        Some(r#"{"success":true}"#)
    );
}

#[test]
fn expired_entry_is_a_miss() {
    let cache = FileCache::new(tmpdir("expired"));
    cache.put("home", r#"{"success":true}"#).unwrap();
    assert_eq!(cache.get("home", 0), None);
}

#[test]
fn missing_key_is_a_miss() {
    let cache = FileCache::new(tmpdir("missing"));
    assert_eq!(cache.get("nope", 3600), None);
}

#[test]
fn unsafe_key_characters_are_sanitized() {
    let cache = FileCache::new(tmpdir("sanitize"));
    cache.put("../../etc/passwd", "x").unwrap();
    assert_eq!(cache.get("../../etc/passwd", 3600).as_deref(), Some("x"));
    // Nothing was written outside the cache dir.
    assert!(!std::path::Path::new("/tmp/etc/passwd").exists());
}

#[test]
fn eviction_removes_oldest_when_over_limit() {
    // Limit 100 bytes; each body is 40 bytes: 3 puts = 120 > 100,
    // so the oldest entry must be evicted and the two newest kept.
    let cache = FileCache::with_limit(tmpdir("evict"), 100);
    let body = |c: char| format!(r#"{{"k":"{}"}}"#, c.to_string().repeat(32));
    assert_eq!(body('a').len(), 40);
    cache.put("a", &body('a')).unwrap();
    std::thread::sleep(std::time::Duration::from_millis(20));
    cache.put("b", &body('b')).unwrap();
    std::thread::sleep(std::time::Duration::from_millis(20));
    cache.put("c", &body('c')).unwrap();
    assert_eq!(cache.get("a", 3600), None, "oldest entry must be evicted");
    assert_eq!(cache.get("b", 3600).as_deref(), Some(body('b').as_str()));
    assert_eq!(cache.get("c", 3600).as_deref(), Some(body('c').as_str()));
}

#[test]
fn default_limit_keeps_small_entries() {
    // Default 10 MB limit: a handful of small entries must all survive.
    let cache = FileCache::new(tmpdir("default-limit"));
    for key in ["home", "explore", "charts", "moods"] {
        cache.put(key, r#"{"success":true}"#).unwrap();
    }
    for key in ["home", "explore", "charts", "moods"] {
        assert_eq!(cache.get(key, 3600).as_deref(), Some(r#"{"success":true}"#));
    }
}

#[test]
fn invalidate_removes_entry_and_missing_key_is_fine() {
    // C11 (sapu bug runtime 2026-12-22): entri cache yang gagal
    // di-parse harus bisa dihapus supaya panggilan berikut mengambil
    // ulang dari jaringan, bukan gagal sampai TTL habis.
    let cache = FileCache::new(tmpdir("invalidate"));
    cache.put("home", r#"{"success":true}"#).unwrap();
    assert!(cache.get("home", 3600).is_some());
    cache.invalidate("home");
    assert_eq!(cache.get("home", 3600), None);
    // Menghapus kunci yang tidak ada bukan error.
    cache.invalidate("tidak-ada");
}
