# Rust → Kotlin bridge (UniFFI) — build & regen notes

Status 2026-12-21 ~00:03 WIB: **UniFFI path WORKS.** Both ABIs built,
Kotlin binding generated, `RustAudioSource` written. `MusicToday::new()`
now builds the client with Task 8 fallback ON (`with_fallback()`), and
`fallbackActive()` is exposed to Kotlin. Verifikasi sinkronisasi
(binding ↔ Rust, `.so` ↔ Rust):
[`docs/analysis/BRIDGE-VERIFICATION.md`](../docs/analysis/BRIDGE-VERIFICATION.md).

## What is exposed (core/src/bridge.rs)

- `MusicToday()` — constructor, no network. Builds the client with
  Task 8 fallback ON (`YtapiClient::with_fallback()`): home/search/audio
  try ytapi first, then the Local (Innertube) path on network/403/5xx.
- `fallbackActive(): Boolean` — true if the last successful request came
  through the Local (fallback) path; Kotlin shows a "mode cadangan"
  indicator. False on a fresh client (no request yet).
- `clearFallback()` — M3 (RUST3, gelombang F3): manual reset of the
  fallback flag, for app start / pull-to-refresh / network change.
  Resets automatically too: primary ytapi success (F5/B6) or a cache
  hit on ytapi data (M1, F3). Kotlin call sites not yet wired (follow-up).
- `audio(id: String): SongStream` — `GET /api/music/audio`, `track.best`
  + `expiresInSeconds` + `fetchedAtUnix` (bug M1, stamped by
  `YtapiClient::audio()`). Never cached (Rust side).
- `song(id): SongDetail`, `home(): HomeResponse`,
  `search(query, filter: String?): SearchResponse`,
  `lyrics(id, artist, title): Lyrics` (artist+title REQUIRED by the API),
  `download(id): DownloadInfo` (audio-only Opus 71 kbps),
  `album(id): AlbumDetail`, `artist(id): ArtistDetail`,
  `playlist(id): PlaylistDetail`, `moods(): MoodsResponse`,
  `mood(params, browseId: String?): HomeResponse`.
- Errors: `BridgeError` (Rust) → `BridgeException` sealed class in Kotlin
  (`Http(UShort)` / `Api(String)` / `Json(String)` / `Network(String)` /
  `RateLimited(ULong?)` — 429 setelah semua retry, bug I5).

`YtapiClient`, `models`, `cache` behaviour is unchanged — the bridge only
adds `#[derive(uniffi::Record)]` / `#[uniffi::export]` annotations.

## Files

- `core/src/bridge.rs`, `core/src/models.rs` (Record derives),
  `core/src/lib.rs` (`uniffi::setup_scaffolding!()`), `core/Cargo.toml`
  (`uniffi = "0.29"`, `thiserror = "2"`).
- `core/tests/bridge.rs` — 12 offline tests + 5 ignored live tests
  (2026-12-21 ~00:03 WIB; termasuk mapping `RateLimited`,
  `fetched_at_unix`/`remaining_secs()` SongStream, dan
  `fallback_active()` false pada client baru).
- `core/bindgen/` — local `uniffi-bindgen` CLI. uniffi 0.29.5 ships **no
  installable binary crate** (`cargo install uniffi-bindgen --version
  0.29.5` fails: "could not find ... with version =0.29.5"; the
  `uniffi_bindgen` library crate has no binaries). This wrapper calls
  `uniffi::uniffi_bindgen_main()` from the `uniffi` crate's `cli` feature.
  Pin: bindgen version MUST match the `uniffi` version in `core/Cargo.toml`.
- `core/jniLibs/arm64-v8a/libmusictoday_core.so` (5.743.688 B),
  `core/jniLibs/armeabi-v7a/libmusictoday_core.so` (3.977.696 B) — staged
  copies of the release builds (built 2026-12-21 00:03 WIB, includes
  Task 8 fallback + `fallback_active()`). `app/build.gradle.kts`
  mengarahkan `jniLibs.srcDirs` ke `../core/jniLibs`, jadi TIDAK perlu
  disalin ke `app/src/main/jniLibs/`.
- `app/src/main/java/com/musictoday/rust/RustAudioSource.kt` —
  `RustAudioSource : AudioSource` (maps `SongStream` → `StreamInfo`).
- `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`
  — generated binding (3.356 lines, package `uniffi.musictoday_core`).
  Generated from the arm64 `.so`; it is ABI-independent. Includes
  `fallbackActive()` (2026-12-21 00:03 WIB rebuild). NOTE: the file
  lives under `com/musictoday/rust/uniffi/` but declares package
  `uniffi.musictoday_core` — Kotlin does not require directory = package,
  it compiles as-is; relocate if the app module prefers a matching path.

## Toolchain used

- Rust 1.100.1 (`~/.cargo/bin`), `cargo-ndk` 4.1.2, Android targets
  `aarch64-linux-android` + `armv7-linux-androideabi`.
- NDK 27.2.12479018 at `~/android-sdk/ndk/27.2.12479018`, installed from
  the direct zip (`android-ndk-r27c-linux.zip`, dl.google.com) because
  `sdkmanager` needs Java and `apt-get update` took ~12 min via proxy.
  `~/android-sdk/cmdline-tools/latest` is also installed.

## Rebuild commands

```sh
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_NDK_HOME=$HOME/android-sdk/ndk/27.2.12479018
cd core
# both ABIs, release (minSdk 24 -> --platform 24)
cargo ndk -t arm64-v8a -t armeabi-v7a --platform 24 build --release
```

> Alignment 16 KB (audit A6, 2026-12-22): flag linker
> `-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384` untuk kedua
> target Android sudah ada di `.cargo/config.toml` repo root — JANGAN
> hapus selama NDK masih r27 (default 16 KB baru di NDK r28; NDK r27
> default 4096 untuk 32-bit ARM, itu sebabnya `.so` armv7 APK v4 gagal
> alignment). Verifikasi tiap rebuild: `readelf -lW <so> | grep LOAD`
> — semua segmen harus `align 2**14` (atau lebih), dan cek offset ZIP
> `.so` di APK kelipatan 16384 (`zipalign -c -P 16 -v 4 <apk>`).

```sh
# regenerate the Kotlin binding (run from core/, cargo must be on PATH)
./bindgen/target/release/musictoday-bindgen generate \
  --library target/aarch64-linux-android/release/libmusictoday_core.so \
  --language kotlin \
  --out-dir ../app/src/main/java/com/musictoday/rust
# stage .so copies for the app module
cp target/aarch64-linux-android/release/libmusictoday_core.so jniLibs/arm64-v8a/
cp target/armv7-linux-androideabi/release/libmusictoday_core.so jniLibs/armeabi-v7a/
```

## Tests

```sh
cd core
cargo test                                  # 2026-12-21 ~00:03 WIB:
                                            # 94 passed, 0 failed,
                                            # 16 ignored (live)
cargo test --test bridge                    # 12 passed, 5 ignored (live)
cargo test --test bridge -- --ignored       # live bridge audio/home/search/
                                            # song/lyrics/download (5 passed)
cargo test --test live_api -- --ignored     # live smoke vs real API
```

## App-module integration checklist (for the Task 3 / Gradle agent)

1. Add JNA dependency — the generated binding imports `com.sun.jna`
   (`net.java.dev.jna:jna`). Without it the Kotlin binding does not compile.
2. `.so` dipakai langsung dari `core/jniLibs` — `app/build.gradle.kts`
   sudah `jniLibs.srcDirs("../core/jniLibs")`. Jangan copy ke
   `app/src/main/jniLibs/` (langkah itu kedaluwarsa).
3. `RustAudioSource` implements `com.musictoday.player.AudioSource`;
   construct with `RustAudioSource()` (default `MusicToday()`), or inject a
   fake `MusicToday` for tests (UniFFI objects support a `NoPointer`
   test constructor — see generated `MusicToday(NoPointer)`).

## Kotlin unit test (not yet run — no app module / Gradle here)

Suggested test for `app/src/test/.../RustAudioSourceTest.kt`, to be run by
the coordinator once `.sdk-ready` exists (do NOT run `./gradlew` from
this bridge task):

```kotlin
// Fake the UniFFI object via its NoPointer test constructor is awkward;
// simpler: wrap the call — test the mapping with a stub AudioSource, and
// test RustAudioSource against the live API only as an ignored/instrumented
// test. Mapping assertions:
//   SongStream(best=AudioFormat(itag=251u, url="https://...", ...),
//     expiresInSeconds=21540u) -> StreamInfo(url="https://...",
//     expiresInSeconds=21540L, itag=251)
//   BridgeException.Api("invalid video id or url") propagates for a bad id.
```

## Fallback not used

`HttpAudioSource` (OkHttp direct to ytapi) was NOT implemented — UniFFI
succeeded, so no fallback is needed. If the `.so` ever cannot be built
(e.g. CI without NDK), implement it per `docs/API-CONTRACT.md` (browser
User-Agent, `track.best.url`, `expiresInSeconds`) and re-evaluate then.
