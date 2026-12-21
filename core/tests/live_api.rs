//! Live smoke tests against https://ytapi.apime.cyou.
//! Ignored by default: they need network and the real API.
//! Run: cargo test --test live_api -- --ignored

use musictoday_core::YtapiClient;

#[test]
#[ignore]
fn live_home_search_audio_lyrics() {
    let client = YtapiClient::new().unwrap();

    let home = client.home().unwrap();
    assert!(!home.sections.is_empty(), "home must have sections");

    let search = client.search("payung teduh", None).unwrap();
    assert_eq!(search.query, "payung teduh");
    assert!(!search.results.is_empty());

    let audio = client.audio("BLQPNaBklGA").unwrap();
    assert!(audio.best.url.starts_with("https://"));
    assert!(!audio.is_expired_soon(60));

    let lyrics = client
        .lyrics("BLQPNaBklGA", "Denny Caknan", "Negoro Angin")
        .unwrap();
    assert!(lyrics.plain_lyrics.contains("Tak tempuh"));

    let err = client.song("invalid123xyz").unwrap_err();
    assert!(format!("{err}").contains("invalid video id"));
}

#[test]
#[ignore]
fn live_detail_moods_and_download() {
    let client = YtapiClient::new().unwrap();

    let album = client.album("MPREb_Td7gsVHlRUa").unwrap();
    assert_eq!(album.title, "Negoro Angin");
    assert!(!album.tracks.is_empty());

    let artist = client.artist("UCrXRY_7SVVmc6TykwhRGUNQ").unwrap();
    assert_eq!(artist.name, "Denny Caknan");
    assert!(!artist.sections.is_empty());

    let playlist = client
        .playlist("RDCLAK5uy_nDL8KeBrUagwyISwNmyEiSfYgz1gVCesg")
        .unwrap();
    assert_eq!(playlist.title, "Mellow Pop Classics");
    assert!(!playlist.tracks.is_empty());

    let moods = client.moods().unwrap();
    assert!(!moods.moods.is_empty());
    let params = moods.moods[0].params.clone();

    let mood = client.mood(&params, None).unwrap();
    assert!(!mood.sections.is_empty());

    let dl = client.download("BLQPNaBklGA").unwrap();
    assert_eq!(dl.video_id, "BLQPNaBklGA");
    assert!(!dl.formats.is_empty());
    assert_eq!(dl.selected_format.extension, "opus");
    assert_eq!(dl.selected_format.bitrate_kbps, Some(71));
    assert!(dl.download_url.starts_with("https://"));
}
