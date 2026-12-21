pub mod api;
pub mod body_limit;
pub mod bridge;
pub mod cache;
pub mod local;
pub mod models;

pub use api::{YtapiClient, BASE_URL, CACHE_TTL_SECS, USER_AGENT};
pub use bridge::{BridgeError, MusicToday};
pub use cache::FileCache;
pub use local::LocalClient;
pub use models::*;

// UniFFI scaffolding: generates the FFI exports for `#[uniffi::export]`
// items in bridge.rs and the Record types in models.rs. The Kotlin
// binding is generated from the built .so with `uniffi-bindgen`.
uniffi::setup_scaffolding!();
