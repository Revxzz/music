# Rust → Kotlin bridge — status & perintah build

Status 2026-12-20 ~22:15 WIB: **UniFFI path WORKS.** Detail lengkap di
[`core/BRIDGE.md`](../core/BRIDGE.md); dokumen ini hanya ringkasannya agar
rujukan dari `RustAudioSource.kt` tidak menggantung (perbaikan M13 audit bug).

## Yang sudah ada

- `.so` per ABI di `core/jniLibs/` (bukan `app/src/main/jniLibs/`):
  - `arm64-v8a/libmusictoday_core.so` (5.382.168 B)
  - `armeabi-v7a/libmusictoday_core.so` (3.700.380 B)
- Binding Kotlin hasil generate:
  `app/src/main/java/com/musictoday/rust/uniffi/musictoday_core/musictoday_core.kt`
  (package `uniffi.musictoday_core`, 2.346 baris, ABI-independent).
- `app/build.gradle.kts` mengarahkan `jniLibs.srcDirs` ke `../core/jniLibs`
  sehingga `.so` ikut ter-packaging tanpa disalin.
- `app/src/main/java/com/musictoday/rust/RustAudioSource.kt` —
  `RustAudioSource : AudioSource` (mapping `SongStream` → `StreamInfo`).
- Aplikasi memasang jembatan di `MusicTodayApp.onCreate()`:
  `PlaybackService.audioSourceFactory = { RustAudioSource() }`.

## Build ulang `.so` per ABI (butuh NDK 27.2.12479018 di `~/android-sdk/ndk/`)

```sh
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_NDK_HOME="$HOME/android-sdk/ndk/27.2.12479018"
cd core
cargo ndk -t arm64-v8a -t armeabi-v7a -o jniLibs build --release
```

## Generate ulang binding Kotlin (bila `core/src/bridge.rs` berubah)

**Jalankan dari `core/`** (`cargo metadata` gagal bila dijalankan dari repo root):

```sh
cd core
cargo run --manifest-path bindgen/Cargo.toml -- generate \
  --library target/aarch64-linux-android/release/libmusictoday_core.so \
  --language kotlin --out-dir ../app/src/main/java/com/musictoday/rust
```

Catatan: `uniffi-bindgen` 0.29.5 tidak punya binary crate yang bisa
`cargo install`; `core/bindgen/` adalah wrapper lokal yang memanggil
`uniffi::uniffi_bindgen_main()`. Versi bindgen HARUS sama dengan `uniffi`
di `core/Cargo.toml`.

## Tes Rust jembatan

```sh
cargo test --manifest-path core/Cargo.toml --test bridge   # 4 offline
cargo test --manifest-path core/Cargo.toml --test bridge -- --ignored  # 3 live (API asli)
```
