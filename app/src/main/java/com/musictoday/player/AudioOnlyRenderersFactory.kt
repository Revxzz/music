package com.musictoday.player

import android.content.Context
import android.os.Handler
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * C3 (trim ukuran Media3 audio-only, 2026-12-22): RenderersFactory yang
 * hanya membangun renderer audio.
 *
 * Factory default ([DefaultRenderersFactory.createRenderers]) ikut
 * membangun video/text/metadata/image/camera-motion renderer — di APK v4
 * itu 3.276 class Media3 di dex, padahal aplikasi ini audio-only (tidak
 * ada video, subtitle, DRM, atau `PlayerView`). Override ini TIDAK
 * memanggil `super.createRenderers()` lalu memfilter: pemanggilan super
 * saja sudah membuat R8 menyimpan semua renderer itu. Sebagai gantinya
 * cabang audio dibangun lewat helper `protected` yang sama dengan nilai
 * default factory (`EXTENSION_RENDERER_MODE_OFF`,
 * `MediaCodecSelector.DEFAULT`, decoder fallback mati, float output
 * mati) — jadi perilaku pemutaran audio identik dengan factory default,
 * hanya tanpa renderer lain.
 *
 * JANGAN tambah renderer video/text di sini tanpa alasan: setiap
 * referensi baru mengembalikan class-class itu ke dex (R8 hanya
 * membuang yang unreachable, dan `app/proguard-rules.pro` §5.4 sudah
 * tidak lagi menahan paket `exoplayer` secara blanket sejak C3).
 */
class AudioOnlyRenderersFactory(private val appContext: Context) :
    DefaultRenderersFactory(appContext) {

    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput,
    ): Array<Renderer> {
        val out = ArrayList<Renderer>()
        val audioSink = buildAudioSink(
            appContext,
            /* enableFloatOutput = */ false,
            /* enableAudioOutputPlaybackParams = */ false,
        )
        if (audioSink != null) {
            buildAudioRenderers(
                appContext,
                /* extensionRendererMode = */ DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF,
                MediaCodecSelector.DEFAULT,
                /* enableDecoderFallback = */ false,
                audioSink,
                eventHandler,
                audioRendererEventListener,
                out,
            )
        }
        return out.toTypedArray()
    }
}
