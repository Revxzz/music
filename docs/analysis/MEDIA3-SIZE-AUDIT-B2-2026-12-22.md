# Audit Ukuran APK — Media3 / ExoPlayer (worker B2)

- **Tanggal:** 2026-12-22, ~12:40–13:00 WIB
- **APK yang diukur:** `~/workspace/musictoday-apk/v3/app-arm64-v8a-debug.apk`
  (11.085.727 B) dan `app-armeabi-v7a-debug.apk` (9.669.005 B)
- **Repo/branch:** `~/workspace/musictoday-rebuild`, `plan/rebuild-2026-12-20`
- **Media3:** 1.5.0 — dideklarasi hanya `media3-exoplayer`, `media3-session`,
  `media3-common` di `app/build.gradle.kts` (sisanya transitif).
- **Status:** pengukuran selesai, terverifikasi dari APK v3. **Tidak ada file
  produksi yang diubah oleh worker ini** — semua usulan perubahan ada di §6
  sebagai diff persis untuk diputuskan/diterapkan terpisah. Tidak ada komit
  ke file bersama; file ini satu-satunya file yang dikomit worker B2.

## 0. Ringkasan eksekutif

- Media3 di APK v3 = **3.276 class, 21.583 method, 1.093,7 KiB kode mentah**,
  ~28% dari seluruh dex → estimasi **~1,8 MB dari dex terkompresi**
  (estimasi proporsional, lihat §2).
- Aplikasi ini **audio-only**: tidak ada video, subtitle, DRM, DASH/HLS,
  unduhan ExoPlayer, atau `PlayerView` — tetapi semua kodenya ikut terpaket
  karena `ExoPlayer.Builder(appContext).build()` memakai semua factory
  default (`PlaybackService.kt:180`).
- Trim yang **aman lewat public API** (T1+T2+T3, §6): **~202–237 KiB kode
  → estimasi ~0,32–0,38 MB dex terkompresi**. APK arm64 11,09 MB → ~10,71–10,77 MB.
- **Verdict jujur: trim Media3 saja TIDAK bisa mencapai target ≤5 MB.**
  Dex terkompresi total saja 6,56 MB dan `.so` Rust 3,78 MB — bahkan bila
  SELURUH Media3 (~1,8 MB) dihapus, APK tetap ~9,3 MB. Target 5 MB butuh
  keputusan di luar Media3 (dex lain + `.so`), bukan di paket ini.

## 1. Yang benar-benar dipakai aplikasi (bukti dari sumber, bukan asumsi)

- Satu-satunya pembangunan player:
  `PlaybackService.getEngine()` — `ExoPlayer.Builder(appContext)`
  `.setAudioAttributes(...)` `.setHandleAudioBecomingNoisy(true)` `.build()`.
  **Tidak ada** `setRenderersFactory`, `setMediaSourceFactory`,
  `setExtractorsFactory`, `setTrackSelector`, `setLoadControl` di seluruh
  `app/src/main` — semua default Media3 aktif.
- Import Media3 di aplikasi hanya: `ExoPlayer`, `MediaSession`,
  `MediaSessionService`, `SessionToken`, `MediaController`, `MediaItem`,
  `Player`, `ForwardingPlayer`, `AudioAttributes`, `C`.
- Format audio yang bisa sampai ke player (bukti dari Rust core):
  ytapi → Opus/webm (itag 251) atau MP3 320 kbps (`best.itag: null`,
  `core/src/models.rs:113-120`); local scraper → Opus dulu lalu audio/mp4
  (m4a, `core/src/local.rs:857-916`). Jadi extractor yang dibutuhkan:
  **Mp3 + Ogg (Opus) + Mp4 saja**.
- Unduhan TIDAK memakai ExoPlayer offline — `DownloadWorker` memakai OkHttp
  + header `Range` (`app/src/main/.../player/DownloadWorker.kt`).
- Nol pemakaian di `app/src/main`: `PlayerView`, `SurfaceView`/`TextureView`,
  `setVideoSurface`, `CacheDataSource`/`SimpleCache`, `DrmSessionManager`,
  `Cues`/subtitle, `CommandButton`, `setNotificationProvider`.
  (Lirik adalah teks dari API, bukan cue ExoPlayer.)

## 2. Cara ukur (reprodusibel)

Tidak ada `dexdump`/`aapt` di VM ini, jadi ditulis parser Python dari nol
(`/tmp/apk-b2/`, tidak dikomit — alat sekali pakai):

1. **`dex_measure.py`** — parse `classes.dex` + `classes2.dex` (header,
   `string_ids`, `type_ids`, `class_defs`, `class_data`, `code_item`):
   per package dihitung class, method, dan `insns_size` (unit kode 2-byte).
   `code_u16 × 2` = byte kode mentah per modul. Ini metrik utama — ukuran
   byte per class TIDAK tersimpan di dex, jadi tidak ada klaim byte-per-class
   yang palsu.
2. **`res_refs.py`** — parse `resources.arsc` (string pool + package +
   type chunk → `resId → (type, nama)`) dan 8 layout notifikasi (binary AXML,
   atribut `TYPE_REFERENCE`) → referensi antar-resource.
3. **`rfield_usage.py`** — library R field bersifat non-final, jadi pemakaian
   resource di kode muncul sebagai instruksi `sget` (0x60–0x66), bukan
   konstanta int. Scan semua code item untuk pola `sget` ke field
   `androidx.media3.*.R$*` → pembaca tiap resource, per class.
4. **`call_edges.py`** — scan instruksi `invoke` (0x6e–0x72, 0x74–0x78)
   di code item suatu class → class lain yang dipanggilnya. Dipakai untuk
   membuktikan edge dependensi (mis. `Mp3Extractor → Id3Peeker →
   Id3Decoder`), bukan menebak.
5. Ukuran terkompresi dari `zipfile` (entri ZIP APK) — satu-satunya angka
   "terkompresi" yang eksak. **Estimasi per modul**: dex adalah satu stream
   terkompresi, jadi kontribusi terkompresi per modul TIDAK bisa diukur
   langsung. Estimasi yang dipakai: pangsa kode modul × total dex
   terkompresi, dan untuk penghematan trim: faktor
   6.562.603 B (dex terkompresi) / 4.009.140 B (kode mentah) = **1,637**.
   Setiap angka estimasi ditandai "est." di dokumen ini.

### Angka dasar APK v3 (arm64)

| | mentah | terkompresi (ZIP) |
|---|---|---|
| `classes.dex` | 12.210.064 B | 5.300.677 B |
| `classes2.dex` | 3.045.080 B | 1.261.926 B |
| **dex total** | **15.255.144 B** | **6.562.603 B (59,2% APK)** |
| `libmusictoday_core.so` | 3.780.896 B | 3.780.896 B (stored) |
| `libjnidispatch.so` + `libandroidx.graphics.path.so` | 178.424 B | 178.424 B |
| `resources.arsc` | 335.804 B | 335.804 B (stored) |
| APK total | 19.816.211 B | **11.085.727 B** |

Total dex: **12.426 class, 74.005 method, 2.004.570 code_u16 =
4.009.140 B kode mentah**. Dex armv7 **identik byte-per-byte** dengan arm64
(md5 `e1e8fe89…` / `52066e85…`), jadi semua angka dex berlaku untuk kedua ABI.

## 3. Hasil: kontribusi per modul Media3 (APK v3, terverifikasi)

Modul = pohon package artifact (`androidx/media3/<modul>/…`).

| Modul | Class | Method | Kode mentah | Pangsa kode dex |
|---|---|---|---|---|
| `exoplayer` | 1.339 | 8.704 | 411,2 KiB | 10,5% |
| `extractor` | 495 | 2.787 | 241,1 KiB | 6,2% |
| `session` | 850 | 5.843 | 227,9 KiB | 5,8% |
| `common` | 403 | 3.247 | 158,0 KiB | 4,0% |
| `datasource` | 142 | 790 | 38,0 KiB | 1,0% |
| `container` | 29 | 132 | 15,2 KiB | 0,4% |
| `decoder` | 15 | 73 | 2,3 KiB | 0,1% |
| `database` | 3 | 7 | 0,2 KiB | 0,0% |
| `ui` | **0** | 0 | 0 | — (tidak ada di dex) |
| **MEDIA3 TOTAL** | **3.276** | **21.583** | **1.093,7 KiB** | **27,9%** |

Estimasi pangsa dex terkompresi Media3: ~28% × 6.562.603 B ≈ **~1,8 MB
(est.)**. Perbandingan: Compose 1.245 KiB kode, `com.musictoday` 200 KiB,
WorkManager 152 KiB — Media3 adalah penyumbang dex terbesar ke-2 setelah
Compose.

### 3a. Rincian `exoplayer` (411,2 KiB)

| Sub-package | Class | Kode | Status buat aplikasi ini |
|---|---|---|---|
| root (`ExoPlayerImpl` 16,1 + `ExoPlayerImplInternal` 20,5 KiB) | 255 | 82,3 KiB | inti — **keep** |
| `source` root (Progressive + base) | 164 | 50,4 KiB | **keep** (progressive) |
| `upstream` (BandwidthMeter, DataSource util) | 73 | 47,5 KiB | inti — **keep** |
| `video` | 81 | 37,3 KiB | **DROP (T1)** — tanpa surface |
| `audio` | 105 | 36,2 KiB | **keep** |
| `analytics` | 148 | 24,9 KiB | keep (dibangun `ExoPlayerImpl` selalu) |
| `mediacodec` | 63 | 23,8 KiB | **keep** — infrastruktur bersama audio+video (tidak ada class bernama `*Video*`/`*Audio*` di sini; `MediaCodecRenderer` dipakai `MediaCodecAudioRenderer`) |
| `trackselection` | 59 | 22,6 KiB | keep (lihat §7) |
| `offline` (DownloadManager/Service) | 60 | 21,9 KiB | tidak dipakai app — **tapi JANGAN hapus tangan**, lihat §7 |
| `drm` | 83 | 15,4 KiB | tidak dipakai app — **tapi tidak bisa di-drop via public API**, lihat §7 |
| `source/ads` | 24 | 9,7 KiB | **DROP (T3)** |
| `source/chunk` | 29 | 8,7 KiB | kemungkinan drop (T3, belum pasti) |
| `source/preload` | 50 | 7,5 KiB | kemungkinan drop (T3, belum pasti) |
| `text` | 10 | 5,0 KiB | **DROP (T1)** |
| `image` | 19 | 3,9 KiB | **DROP (T1)** |
| `source/mediaparser` | 24 | 3,8 KiB | kemungkinan drop (T3, belum pasti) |
| `scheduler` | 12 | 2,3 KiB | ikut offline — lihat §7 |
| `metadata` | 4 | 1,4 KiB | **DROP (T1)** |
| `util` | 9 | 6,7 KiB | keep |

### 3b. Rincian `extractor` (241,1 KiB)

| Sub-package | Class | Kode | Status |
|---|---|---|---|
| root (base + `Id3Peeker`, `MpegAudioUtil`, `DefaultExtractorsFactory` 1,7 KiB) | 84 | 29,3 KiB | **keep** sebagian (lihat bawah) |
| `mp4` | 42 | 40,3 KiB | **keep** (m4a) |
| `ts` | 58 | 38,4 KiB | **DROP (T2)** |
| `text` (subtitle parser) | 82 | 59,1 KiB | **DROP sebagian (T2)** — ttml 13,5 + cea 13,0 + webvtt 10,7 + ssa 5,8 + dvb 5,6 + subrip 1,9 + tx3g 1,5 + pgs 1,4 = 53,4 KiB; **keep `text/` root 5,6 KiB** (`SubtitleTranscodingExtractorOutput` dipanggil `Mp4Extractor`) |
| `mkv` | 11 | 18,2 KiB | **DROP (T2)** |
| `metadata` | 73 | 23,6 KiB | **DROP sebagian (T2)** — scte35 3,9 + icy 2,0 + flac 1,4 + emsg 1,2 + dvbsi 0,8 + vorbis 0,1 + root 0,1 = 9,5 KiB; **keep `id3` 12,5 KiB + `mp4` 1,7 KiB** (lihat §4, jebakan) |
| `mp3` | 11 | 5,8 KiB | **keep** |
| `ogg` (Opus/Vorbis) | 15 | 5,8 KiB | **keep** |
| `avi` | 10 | 5,0 KiB | **DROP (T2)** |
| `wav` | 9 | 4,3 KiB | **DROP (T2)** |
| `flv` | 7 | 3,6 KiB | **DROP (T2)** |
| `jpeg` | 8 | 3,0 KiB | **DROP (T2)** |
| `flac` | 6 | 1,9 KiB | **DROP (T2)** |
| `amr` | 2 | 1,9 KiB | **DROP (T2)** |
| `webp`/`avif`/`heif`/`png`/`bmp` | 1 each | 0,1–0,2 KiB | **DROP (T2)** |

Util format di root yang ikut drop bila extractornya drop (perkiraan,
bukan jaminan — R8 yang memutuskan): `DtsUtil` 3,2 + `Ac4Util` 2,9 +
`Ac3Util` 2,8 + `AacUtil` 1,1 + `HevcConfig` 1,0 + `FlacFrameReader` 1,0 +
`FlacMetadataReader` 0,9 ≈ 12,9 KiB.

### 3c. Rincian `session` (227,9 KiB), `common`, `datasource`, lain-lain

- `session`: root ~158,8 KiB (`MediaSession`, `MediaController`,
  `DefaultMediaNotificationProvider`, `MediaStyleNotificationHelper`,
  `CommandButton`) — **keep**. `session/legacy` 199–211 class / **69,1 KiB**
  (`MediaSessionCompat`, `MediaBrowserCompat`, `MediaControllerCompat`) —
  **keep**, lihat §7.
- `common` 158,0 KiB: `util` 53,4 + `audio` 10,0 + `text` 4,2 + root ~90,4
  (`Format`, `MediaItem`, `Player`, `C`) — **keep** (inti).
- `datasource` 38,0 KiB: root ~21,8 KiB (`DefaultHttpDataSource`,
  `DefaultDataSource`) **keep**; `datasource/cache` 33 class / 16,2 KiB
  (`CacheDataSource`, `SimpleCache`) — tidak dipakai app, **tapi JANGAN
  hapus tangan**, lihat §7.
- `container` 15,2 KiB — **keep** (`Mp4Extractor` memanggil `Mp4Box`).
- `decoder` 2,3 KiB, `database` 0,2 KiB — **keep** (kecil, inti).

### 3d. Resource Media3 (res/, bukan dex)

- Entri `media3_*`: **82 entri, 97.055 B mentah / 45.624 B terkompresi**
  (dari total res 170 entri / 89.162 B terkompresi).
- 8 layout notifikasi (`media3_notification_template_*` + `…_media_action`):
  **semuanya dipakai** — 7 dibaca lewat `sget` oleh
  `MediaStyleNotificationHelper` (`MediaStyle`/`DecoratedMediaCustomViewStyle`),
  `media3_notification_template_lines_media` di-`<include>` oleh layout lain
  (terbukti dari parse AXML). Layout-layout ini **tidak mereferensikan ikon
  apa pun**.
- 74 drawable (`media3_icon_*` + `media3_notification_small_icon`):
  **semuanya dibaca hanya oleh `CommandButton`** (tabel ikon statis —
  `sget` ke field `R$drawable`, satu-satunya pembaca; aplikasi tidak pernah
  membuat `CommandButton`). Di runtime notifikasi yang benar-benar dipakai
  hanya play/pause/next/previous/stop/rewind + small icon (lewat
  `DefaultMediaNotificationProvider`/`MediaStyleNotificationHelper`).
  Trim res dibahas di §7 — **tidak direkomendasikan** (rapuh, kecil).
- String `exo_download_*` dibaca `DownloadNotificationHelper` — bukti kode
  offline memang ter-link di dex meski aplikasi tidak memakainya (§7).

## 4. Yang SUDAH di-trim R8 (jangan kerjakan ulang)

Terbukti **ABSENT** dari dex (cek keberadaan class):

- `DashMediaSource`, `HlsMediaSource`, `SsMediaSource`, `RtspMediaSource`
  — R8 sudah membuang keempat adaptive media source meski
  `DefaultMediaSourceFactory` ada. `ProgressiveMediaSource` PRESENT.
- `androidx.media3.ui.PlayerView` — **0 class `media3/ui`** di dex;
  modul `media3-ui` tidak ikut sama sekali.

## 5. Jebakan yang ditemukan pengukuran (bukan asumsi)

1. **`metadata/id3` (12,5 KiB) WAJIB dipertahankan.** Edge invoke terbukti:
   `Mp3Extractor → Id3Peeker → Id3Decoder` (2 invoke). MP3 tanpa ID3
   praktis tidak ada — menghapus `id3` = pemutaran MP3 rusak. Rencana awal
   "buang semua metadata kecuali mp4" **salah** dan sudah dikoreksi.
2. **`metadata/mp4` (1,7 KiB) dipertahankan**: `Mp4Extractor → …/MotionPhotoMetadata`.
3. **`extractor/text/` root (5,6 KiB) dipertahankan**: `Mp4Extractor →
   SubtitleTranscodingExtractorOutput`.
4. **`mediacodec` (23,8 KiB) TIDAK bisa di-drop** meski video dibuang —
   isinya infrastruktur bersama (`MediaCodecRenderer` dkk.) yang dipakai
   `MediaCodecAudioRenderer`.
5. **`DefaultRenderersFactory` memanggil semua jenis renderer** (terbukti:
   invoke ke `video`, `video/spherical`, `image`, `metadata`, `text`,
   `audio`, `mediacodec`) — jadi trim T1 HARUS mengganti factory-nya,
   bukan memfilter hasil `super.createRenderers()` (memanggil super =
   referensi video tetap ada = R8 tetap menyimpan).
6. **Semua ID resource muncul tepat 1× di dex** — itu hanya field statis
   class `R$*` (`androidx.media3.session.R$*` ikut terpaket, 517 field).
   Satu-satunya sinyal pemakaian resource yang sah adalah `sget` di code
   (§2 poin 3), bukan keberadaan ID di dex.

## 6. Usulan perubahan (TIDAK dikomit — file bersama, butuh keputusan)

Perubahan perilaku produksi: **tidak ada perubahan perilaku yang
diharapkan** — pemutaran audio yang sama, lewat factory yang lebih sempit.
Risiko residual: bila suatu backend di masa depan mengembalikan format di
luar Mp3/Ogg/Mp4 (mis. FLAC/WAV) atau konten video, player gagal dengan
error ExoPlayer yang jelas (bukan diam-diam). Mitigasi: tambah extractor
itu kembali (satu baris) bila backend berubah.

**Tidak ada perubahan `app/proguard-rules.pro` yang dibutuhkan** — R8
membuang class yang jadi unreachable secara otomatis begitu factory
default tidak lagi direferensikan. Tidak ada perubahan
`.github/workflows/*`, tidak ada perubahan tes.

### T1+T2+T3 — satu-satunya titik sentuh: `PlaybackService.getEngine()`

Konteks saat ini (`app/src/main/java/com/musictoday/player/PlaybackService.kt`,
`getEngine()`, sekitar baris 179–204):

```kotlin
                val player = ExoPlayer.Builder(appContext)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        /* handleAudioFocus = */ true,
                    )
                    .setHandleAudioBecomingNoisy(true)
                    .build()
```

Diff usulan (T1 renderers audio-only, T2 extractors Mp3/Ogg/Mp4,
T3 progressive-only media source):

```diff
                 val player = ExoPlayer.Builder(appContext)
                     .setAudioAttributes(
                         AudioAttributes.Builder()
                             .setUsage(C.USAGE_MEDIA)
                             .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                             .build(),
                         /* handleAudioFocus = */ true,
                     )
                     .setHandleAudioBecomingNoisy(true)
+                    // B2 (audit ukuran Media3, 2026-12-22): aplikasi audio-only.
+                    // DefaultRenderersFactory ikut membuat video/text/metadata/
+                    // image renderer (~49 KiB kode, §6 docs/analysis/
+                    // MEDIA3-SIZE-AUDIT-B2-2026-12-22.md) dan
+                    // DefaultMediaSourceFactory/DefaultExtractorsFactory ikut
+                    // membawa semua extractor + AdsMediaSource (~152-186 KiB
+                    // kode). Factory di bawah ini mempersempit ke yang
+                    // dipakai: renderer audio saja, extractor Mp3/Ogg/Mp4
+                    // (format ytapi + local scraper), source progressive
+                    // saja. Perilaku pemutaran audio tidak berubah.
+                    .setRenderersFactory(AudioOnlyRenderersFactory(appContext))
+                    .setMediaSourceFactory(
+                        ProgressiveMediaSource.Factory(
+                            DefaultDataSource.Factory(appContext),
+                            ExtractorsFactory {
+                                arrayOf(
+                                    Mp3Extractor(),
+                                    OggExtractor(),
+                                    Mp4Extractor(),
+                                    FragmentedMp4Extractor(),
+                                )
+                            },
+                        ),
+                    )
                     .build()
```

Import tambahan yang dibutuhkan di `PlaybackService.kt`:

```kotlin
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ogg.OggExtractor
```

`AudioOnlyRenderersFactory` (file baru milik usulan ini, mis.
`app/src/main/java/com/musictoday/player/AudioOnlyRenderersFactory.kt`)
— **sketsa, WAJIB diverifikasi kompilasi lewat CI** (Gradle rusak di VM,
tidak ada sumber Media3 lokal untuk menyalin cabang audio persis):

```kotlin
package com.musictoday.player

import android.content.Context
import android.os.Handler
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * B2 (audit ukuran Media3, 2026-12-22): RenderersFactory audio-only.
 * PENTING: JANGAN memanggil super.createRenderers() lalu memfilter —
 * pemanggilan super saja sudah membuat R8 menyimpan semua renderer video/
 * text/metadata/image. Cabang audio di bawah disalin dari
 * DefaultRenderersFactory.createRenderers() Media3 1.5.0 tanpa cabang lain.
 * Tanda tangan/konstruktor MediaCodecAudioRenderer HARUS dicocokkan dengan
 * Media3 1.5.0 saat kompilasi CI; bila tidak cocok, perbaiki di sini saja.
 */
class AudioOnlyRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: androidx.media3.exoplayer.text.TextOutput,
        metadataRendererOutput: androidx.media3.exoplayer.metadata.MetadataOutput,
    ): Array<Renderer> {
        val audioSink = buildAudioSink(context, /* enableFloatOutput = */ false, /* enableAudioTrackPlaybackParams = */ false)
        return arrayOf(
            MediaCodecAudioRenderer(
                context,
                MediaCodecSelector.DEFAULT,
                /* enableDecoderFallback = */ true,
                eventHandler,
                audioRendererEventListener,
                audioSink,
            ),
        )
    }
}
```

Catatan kejujuran untuk T1: konstruktor `MediaCodecAudioRenderer` dan
`buildAudioSink` di atas ditulis dari struktur public API Media3 1.5.0
yang saya ketahui — **belum bisa saya buktikan kompilasinya di VM ini**.
Bila CI menolak, opsi fallback yang tetap aman: biarkan T1 (hemat ~81 KB
est.), terapkan hanya T2+T3 (~0,23–0,26 MB est.) yang memakai API yang
sudah pasti (`ExtractorsFactory`, `ProgressiveMediaSource.Factory`).

### Estimasi penghematan (faktor 1,637 — dex terkompresi / kode mentah, §2)

| Trim | Kode yang hilang | Hemat dex terkompresi (est.) |
|---|---|---|
| T1 renderers audio-only | ~49,4 KiB | ~81 KB |
| T2 extractors Mp3/Ogg/Mp4 | ~142–157 KiB | ~232–257 KB |
| T3 progressive-only (ads pasti; chunk/preload/mediaparser belum pasti) | 9,7 KiB pasti (+20,0 KiB mungkin) | ~16 KB pasti (s.d. ~49 KB) |
| **Total T1+T2+T3** | **~202–237 KiB** | **~0,32–0,38 MB** |

## 7. Yang TIDAK diusulkan di-trim (dengan alasan terukur)

| Modul / ukuran | Alasan tidak di-trim |
|---|---|
| `session/legacy` 69,1 KiB | Terhubung ke `MediaSession` (`LegacyConversions`, `MediaControllerCompat` — dipakai klien lama: Android Auto/Wear/kontrol sistem). Menghapus = risiko notifikasi/lock-screen/Auto. Bukan trim public API. |
| `drm` 15,4 KiB | `ProgressiveMediaSource` sendiri memanggil DRM (3 invoke) dan `ExoPlayer.Builder` membuat `DefaultDrmSessionManagerProvider` secara default — tidak bisa hilang lewat public API. |
| `offline` 21,9 KiB + `scheduler` 2,3 KiB + `datasource/cache` 16,2 KiB | Aplikasi 0 pemakaian (grep sumber), TAPI tetap ada di dex — rantai keep-nya belum diketahui (kemungkinan consumer keep-rule AAR media3-exoplayer, atau referensi internal). **Jangan hapus dengan `-keep` negatif / `assumenosideeffects` tanpa bukti.** Butuh `usage.txt`/`seeds.txt`/`configuration.txt` CI untuk menjelaskan (§8). |
| `analytics` 24,9 KiB | `DefaultAnalyticsCollector` selalu dibangun `ExoPlayerImpl`. |
| `trackselection` 22,6 KiB | `DefaultTrackSelector` inti ExoPlayer. `TrackSelector` custom memang mungkin, tapi itu perubahan perilaku nyata — bukan "trim aman", tidak diusulkan di sini. |
| `upstream` 47,5 KiB, `common` 158,0 KiB, exoplayer root 82,3 KiB, `mediacodec` 23,8 KiB | Inti player / dipakai renderer audio. |
| Resource ikon `media3_icon_*` (~40 KB terkompresi dari 45,6 KB res Media3) | Semua 73 ikon direferensikan tabel statis `CommandButton` → `shrinkResources` mempertahankannya secara sah. `packaging.resources.excludes` bisa membuangnya, TAPI: rapuh (bila suatu saat `CommandButton` dengan ikon itu dipakai → `Resources$NotFoundException` di runtime) dan hematnya kecil (~40 KB). **Tidak direkomendasikan.** |
| `metadata/id3` 12,5 KiB, `metadata/mp4` 1,7 KiB, `text/` root 5,6 KiB, `container` 15,2 KiB | Wajib dipertahankan — lihat §5 poin 1–3. |

## 8. Yang masih butuh CI & yang masih terbuka

**Butuh CI (Gradle rusak di VM ini — kompilasi Kotlin HANYA bisa dibuktikan
CI; semua angka di atas adalah pengukuran APK, bukan bukti kompilasi):**

1. Kompilasi usulan §6 (khususnya `AudioOnlyRenderersFactory` — tanda
   tangan `createRenderers` + konstruktor `MediaCodecAudioRenderer` /
   `buildAudioSink` Media3 1.5.0). Bila T1 gagal kompilasi, terapkan T2+T3
   saja.
2. APK hasil CI diukur ulang dengan metode §2 (parser yang sama):
   `TsExtractor`, `Mp4Extractor`/`Mp3Extractor`/`OggExtractor`,
   `MediaCodecVideoRenderer`, `DefaultExtractorsFactory`,
   `DefaultRenderersFactory`, `AdsMediaSource` harus ABSEN; `Mp3Extractor`,
   `OggExtractor`, `Mp4Extractor`, `Id3Decoder`, `MotionPhotoMetadata`
   harus PRESENT.
3. Smoke test perangkat (di luar jangkauan worker ini): putar lagu Opus
   (itag 251) + MP3 320 kbps + m4a lokal; notifikasi media muncul dan
   tombol play/pause/next/prev berfungsi; putar dari background + lock
   screen; unduhan tetap jalan (DownloadWorker tidak tersentuh).
4. **Workflow CI saat ini TIDAK meng-upload `mapping.txt`/`usage.txt`/
   `seeds.txt`/`configuration.txt`** (disebut di header
   `app/proguard-rules.pro`). Tanpa itu, rantai keep `offline`/`cache`
   (§7) tidak bisa dijelaskan dan trim lanjutan tidak bisa dibuktikan.
   Usulan ke koordinator: tambahkan upload artefak mapping R8.

**Terbuka (bukan blocker untuk T1–T3):**

- Q-B2-1: Mengapa `offline`/`cache`/`scheduler` bertahan di dex padahal
  aplikasi 0 pemakaian? Jawaban butuh `usage.txt` CI.
- Q-B2-2: Apakah `source/chunk`/`preload`/`mediaparser` ikut hilang bila
  `DefaultMediaSourceFactory` diganti `ProgressiveMediaSource.Factory`?
  Jawaban butuh APK pasca-T3 + `usage.txt`.
- Q-B2-3: `session/legacy` — apakah ada klien lama (Auto/Wear) yang
  benar-benar memakai `MediaControllerCompat` di perangkat target Malik?
  Bila tidak, ada potensi hemat 69,1 KiB kode (~113 KB est.) — tapi butuh
  uji perangkat, bukan sekadar hapus dependensi.
- Target ≤5 MB tetap tidak tercapai lewat Media3 saja (§0) — keputusan
  ada di koordinator/Malik (dex lain, `.so`, atau revisi target).

## 9. File & jejak kerja

- Dokumen ini: `docs/analysis/MEDIA3-SIZE-AUDIT-B2-2026-12-22.md`
  (satu-satunya file worker B2; tidak ada file produksi yang disentuh).
- Parser sekali pakai di `/tmp/apk-b2/` (`dex_measure.py`, `res_refs.py`,
  `rfield_usage.py`, `call_edges.py`) — tidak dikomit; metode lengkap di §2
  sehingga pengukuran bisa diulang siapa pun.
- Tidak ada perubahan Rust → `cargo test` tidak tersentuh (tetap 136/0/20
  dari gelombang sebelumnya, tidak diklaim ulang di sini).
- CI run #15 sedang berjalan saat audit — tidak disentuh, sesuai instruksi.
