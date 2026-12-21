# Temuan jembatan: `AudioFormat.url` kosong lolos parse (bug M6 setengah jalan)

Ditulis 2026-12-20 ~23:05 WIB oleh Rust Bridge Engineer (agen #3).
File yang perlu diperbaiki: `core/src/models.rs` — file panas revisi
putaran 2, BUKAN file agen ini, jadi hanya dicatat di sini.

## Masalah

Komentar M6 di `models.rs` pada `AudioFormat` menyatakan: *"a format
without itag/url is unplayable — fail parsing instead of handing
ExoPlayer an empty URL."* Revisi putaran 2 sudah membuat `itag` dan `url`
wajib (mencabut `#[serde(default)]`), sehingga **key yang hilang** gagal
parse. Tetapi **string kosong** masih lolos:

```text
parse_audio({"success": true, "track": {..., "best": {"itag": 251,
  "mimeType": "audio/webm", "url": "", ...}}})
→ Ok(SongStream { best: AudioFormat { itag: 251, url: "", ... } })
```

Bukti: `cargo test --test edge_cases parse_audio_empty_best_url_is_an_error`
GAGAL (tes menuntut error, dapat `Ok`). Tes itu ditulis sebelum revisi
putaran 2; revisi bermaksud memenuhi tuntutannya tapi baru setengah.

## Dampak ke jembatan

`SongStream.best.url == ""` menyeberang via UniFFI ke Kotlin sebagai
`SongStream.best.url` kosong. `RustAudioSource` lalu menyerahkan URL kosong
ke ExoPlayer — gagal putar di runtime, bukan gagal parse di Rust.
`BridgeError` tidak ikut campur karena parse sukses.

## Usulan perbaikan (untuk agen pemilik models.rs)

Validasi di `parse_audio` (atau custom `Deserialize` untuk `AudioFormat`):
tolak `best.url` kosong (dan `best.itag == 0` bila relevan) dengan
`Error::Json`/`Error::Api` yang jelas, mis. `"audio best format has empty url"`.
Tes yang sudah ada (`edge_cases::parse_audio_empty_best_url_is_an_error`)
menjadi hijau tanpa diubah. Perhatikan efek samping: `parse_download`
punya pola serupa — envelope `{"success": false}` tanpa `videoId` kini
gagal sebagai `Json("missing field videoId")` bukan `Error::Api`
(`edge_cases::parse_download_success_false_is_api_error` gagal); putuskan
apakah envelope error harus dicek SEBELUM parse detail struct.
