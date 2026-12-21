//! Live search-filter tests against https://ytapi.apime.cyou.
//! Ignored by default: they need network and the real API.
//! Run: cargo test --test live_filters -- --ignored
//!
//! Probe results (2026-12-20, `scripts/probe_filters.py`, query
//! "payung teduh", samples in `docs/api-samples/search_filter_*.json`):
//! - filter=songs     -> 20/20 type "song"
//! - filter=albums    -> 12 album, 7 single, 1 ep (see note below)
//! - filter=artists   -> 3/3 type "artist"
//! - filter=playlists -> 20/20 type "playlist"
//!
//! The `albums` filter is HONORED, but broader than its name: the server
//! returns every release type (`album` / `single` / `ep`), not only
//! `album`. The test below asserts that observed behaviour — all results
//! are release types and at least one is a plain album — instead of
//! forcing a wrong "every result is album" expectation.

use musictoday_core::{MusicItem, YtapiClient};

const QUERY: &str = "payung teduh";

fn assert_all_types(results: &[MusicItem], expected: &str, filter: &str) {
    assert!(
        !results.is_empty(),
        "filter={filter} must return at least one result"
    );
    let wrong: Vec<&MusicItem> = results.iter().filter(|r| r.item_type != expected).collect();
    assert!(
        wrong.is_empty(),
        "filter={filter}: expected every result to be {expected}, got {} \
         of other types, e.g. {:?}",
        wrong.len(),
        wrong.first().map(|r| (&r.item_type, &r.title)),
    );
}

#[test]
#[ignore]
fn live_search_filter_songs() {
    let client = YtapiClient::new().unwrap();
    let res = client.search(QUERY, Some("songs")).unwrap();
    assert!(res.success);
    assert_eq!(res.filter.as_deref(), Some("songs"));
    assert_all_types(&res.results, "song", "songs");
}

#[test]
#[ignore]
fn live_search_filter_albums() {
    let client = YtapiClient::new().unwrap();
    let res = client.search(QUERY, Some("albums")).unwrap();
    assert!(res.success);
    assert_eq!(res.filter.as_deref(), Some("albums"));
    assert!(
        !res.results.is_empty(),
        "filter=albums must return at least one result"
    );
    // Observed server behaviour (probed 2026-12-20): the albums filter
    // returns release types album/single/ep — e.g. "Akad (Payung Teduh)"
    // is type "single", "Bunga Maaf" is type "ep". No songs/artists/
    // playlists leak in, so the filter is honored, just broader than
    // the literal type name.
    const RELEASE_TYPES: [&str; 3] = ["album", "single", "ep"];
    let non_release: Vec<&MusicItem> = res
        .results
        .iter()
        .filter(|r| !RELEASE_TYPES.contains(&r.item_type.as_str()))
        .collect();
    assert!(
        non_release.is_empty(),
        "filter=albums: every result must be a release type \
         (album/single/ep), got non-release e.g. {:?}",
        non_release.first().map(|r| (&r.item_type, &r.title)),
    );
    assert!(
        res.results.iter().any(|r| r.item_type == "album"),
        "filter=albums: at least one result should be a plain album"
    );
}

#[test]
#[ignore]
fn live_search_filter_artists() {
    let client = YtapiClient::new().unwrap();
    let res = client.search(QUERY, Some("artists")).unwrap();
    assert!(res.success);
    assert_eq!(res.filter.as_deref(), Some("artists"));
    assert_all_types(&res.results, "artist", "artists");
}

#[test]
#[ignore]
fn live_search_filter_playlists() {
    let client = YtapiClient::new().unwrap();
    let res = client.search(QUERY, Some("playlists")).unwrap();
    assert!(res.success);
    assert_eq!(res.filter.as_deref(), Some("playlists"));
    assert_all_types(&res.results, "playlist", "playlists");
}
