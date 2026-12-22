package com.musictoday

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.Uri
import coil3.network.NetworkFetcher
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tes factory ImageLoader eksplisit [MusicTodayApp.newImageLoader]
 * (worker A9, 2026-12-22).
 *
 * Latar: semua gambar dimuat Coil 3 lewat singleton default, yang
 * menemukan network fetcher OkHttp LEWAT ServiceLoader. Bila discovery
 * itu gagal di bawah R8, gambar remote mati DIAM-DIAM — tanpa crash,
 * tanpa log. Factory eksplisit mendaftarkan
 * `OkHttpNetworkFetcherFactory()` yang sama, jadi fetcher tidak lagi
 * bergantung pada discovery runtime.
 *
 * Yang dibuktikan tes ini (tanpa perangkat, tanpa jaringan):
 * - factory tidak throw saat membangun loader (throw di sini =
 *   crash saat komposisi AsyncImage pertama, karena
 *   `SingletonImageLoader.get()` tidak menangkap exception factory);
 * - loader hasil factory punya network fetcher untuk Uri http(s);
 * - request ke host yang tidak terjangkau berakhir [ErrorResult],
 *   bukan throw — gambar boleh gagal, launch tidak boleh.
 *
 * Batasan kejujuran: `fetcherFactories` juga memuat kontribusi
 * ServiceLoader (Coil menggabungkan komponen eksplisit + ServiceLoader),
 * jadi tes ini membuktikan "network fetcher ADA di loader hasil
 * factory", bukan "fetcher ini HANYA dari pendaftaran eksplisit".
 * Sifat eksplisit-nya dibuktikan dari kode (pemanggilan `add(...)`
 * di factory) + bacaan sumber RealImageLoader Coil 3.0.4 (registry
 * eksplisit digabung SEBELUM komponen ServiceLoader).
 *
 * Pola Robolectric sama seperti [CoreUnavailableTest]:
 * `@Config(application = Application::class)` supaya framework TIDAK
 * membuat `MusicTodayApp` dari manifest sebelum tes (onCreate-nya
 * mencoba memuat core native).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ImageLoaderFactoryTest {

    private fun appContext(): Context =
        ApplicationProvider.getApplicationContext()

    @Test
    fun newImageLoader_tidakThrow_danPunyaFetcher() {
        val loader = MusicTodayApp().newImageLoader(appContext())
        assertTrue(loader.components.fetcherFactories.isNotEmpty())
    }

    @Test
    fun newImageLoader_mendaftarkanNetworkFetcherUntukUri() {
        val loader = MusicTodayApp().newImageLoader(appContext())
        assertTrue(
            "ImageLoader harus punya network fetcher untuk Uri http(s)",
            loader.components.fetcherFactories.any { (factory, type) ->
                type == Uri::class && factory is NetworkFetcher.Factory
            },
        )
    }

    @Test
    fun gambarTidakTerjangkau_gagalErrorBukanThrow() = runBlocking {
        val loader = MusicTodayApp().newImageLoader(appContext())
        // Port 1 di loopback tidak pernah listen: connection refused
        // seketika, tanpa DNS dan tanpa jaringan luar.
        val request = ImageRequest.Builder(appContext())
            .data("https://127.0.0.1:1/cover.jpg")
            .build()
        val result = withTimeout(15_000) { loader.execute(request) }
        assertTrue(
            "Request ke host tak terjangkau harus ErrorResult, bukan throw",
            result is ErrorResult,
        )
    }
}
