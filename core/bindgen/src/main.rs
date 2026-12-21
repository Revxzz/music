//! Thin wrapper around `uniffi::uniffi_bindgen_main` — the CLI entry
//! point uniffi 0.29.5 exposes as a library function (`uniffi::cli` is
//! private, but re-exported at the crate root via `pub use cli::*`).
//!
//! Usage (from the repo root, after building the Android .so):
//! ```sh
//! cargo run --manifest-path core/bindgen/Cargo.toml -- generate \
//!   --library core/target/aarch64-linux-android/release/libmusictoday_core.so \
//!   --language kotlin \
//!   --out-dir app/src/main/java/com/musictoday/rust
//! ```
//! Run once per ABI is unnecessary — the binding is ABI-independent;
//! generate from either .so (arm64 preferred).

fn main() {
    uniffi::uniffi_bindgen_main();
}
