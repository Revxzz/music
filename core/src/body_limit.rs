//! S-02 (Fix Pass 4) — batas ukuran respons JSON.
//!
//! reqwest 0.12 tidak menyediakan API batas ukuran body (diperiksa
//! dari sumber crate: hanya ada accessor `content_length()`). Satu-
//! satunya cara andal adalah membaca body secara streaming dengan
//! hitungan byte sendiri dan menolak bila melewati batas.
//!
//! Header `Content-Length` TIDAK dipakai sebagai patokan: header itu
//! dikontrol penyerang dan bisa absen (chunked) atau berbohong. Yang
//! dihitung di sini adalah byte yang benar-benar dibaca dari socket,
//! jadi framing apa pun (Content-Length, chunked, close-delimited)
//! tunduk pada batas yang sama.
//!
//! Nilai batas — 10 MiB (10.485.760 byte):
//! - Respons JSON ytapi/Innertube yang sah berukuran puluhan–ratusan
//!   KB (sampel terbesar di `docs/api-samples/` dan fixture Innertube
//!   < 1 MB); 10 MB berarti ~10–100x headroom untuk respons sah.
//! - Di HP kentang (target RAM aplikasi < 100 MB) satu respons 10 MB
//!   masih aman sebagai `String` + `serde_json::Value` hasil parse
//!   (beberapa kali lipatnya), sementara respons raksasa (ratusan MB)
//!   yang bisa OOM-kan proses sudah ditolak jauh sebelumnya.
//! - Ambang: body yang ukurannya TEPAT sama dengan batas masih lolos;
//!   1 byte di atasnya ditolak.
//!
//! Dipakai di `api.rs::get_json_deadline` (semua GET ytapi) dan
//! `local.rs::post` (semua POST Innertube). Yang SENGAJA tidak
//! dibatasi di sini: unduhan audio/stream itu sendiri (bukan JSON —
//! diunduh `DownloadWorker` Kotlin/OkHttp dan diputar ExoPlayer,
//! bukan dibaca ke memori Rust), serta baca cache lokal
//! (`FileCache`, dari disk sendiri, bukan jaringan).

use crate::models::{ApiError, Error, Result};
use std::io::Read;

/// Batas ukuran body respons JSON (byte). Lihat penjelasan modul.
pub const MAX_RESPONSE_BODY_BYTES: usize = 10 * 1024 * 1024;

/// Batas di atas dalam bentuk yang dibaca manusia, dipakai pesan error.
pub const MAX_RESPONSE_BODY_DISPLAY: &str = "10 MB";

/// Error bila body respons melewati batas. `Error::Api` (status 0,
/// seperti `deadline_err` di api.rs) — sengaja BUKAN varian baru:
/// `Error::Api` tidak fallback-eligible, jadi respons ytapi yang
/// raksasa tidak memicu percobaan jalur Lokal yang sia-sia, dan
/// permukaan UniFFI (`BridgeError`) tidak berubah sehingga binding
/// Kotlin/`.so` tidak perlu diregenerasi untuk item ini.
pub fn body_too_large_err(limit_bytes: usize) -> Error {
    Error::Api(ApiError {
        message: format!(
            "respons server melebihi batas {MAX_RESPONSE_BODY_DISPLAY} ({limit_bytes} byte) — ditolak agar tidak membanjiri memori"
        ),
        status: 0,
        success_false: false,
    })
}

/// Baca body respons HTTP secara streaming dengan hitungan byte
/// sendiri. Berhenti dan error segera setelah total byte yang dibaca
/// melewati `limit_bytes` — sisa body tidak dibaca (koneksi ditutup
/// saat `resp` di-drop), jadi respons raksasa tidak pernah menumpuk
/// di memori. `Content-Length` diabaikan sepenuhnya.
pub fn read_body_limited(resp: reqwest::blocking::Response, limit_bytes: usize) -> Result<String> {
    let mut buf = Vec::new();
    let mut chunk = [0u8; 8192];
    let mut resp = resp;
    loop {
        let n = resp.read(&mut chunk).map_err(|e| {
            Error::Api(ApiError {
                message: format!("gagal membaca respons server: {e}"),
                status: 0,
                success_false: false,
            })
        })?;
        if n == 0 {
            break;
        }
        if buf.len() + n > limit_bytes {
            return Err(body_too_large_err(limit_bytes));
        }
        buf.extend_from_slice(&chunk[..n]);
    }
    String::from_utf8(buf).map_err(|e| {
        Error::Api(ApiError {
            message: format!("respons server bukan UTF-8 valid: {e}"),
            status: 0,
            success_false: false,
        })
    })
}
