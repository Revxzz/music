package com.musictoday

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import com.musictoday.data.smallThumbnail
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.musictoday_core.AlbumRef
import uniffi.musictoday_core.ArtistRef
import uniffi.musictoday_core.MusicItem
import uniffi.musictoday_core.Thumbnail
import java.io.File

/**
 * Tes G2 — vektor crash grup A V9: gambar gagal (cover art / thumbnail).
 *
 * Latar: APK v3 "tidak ada gambar" — Coil 3 tidak menyertakan network
 * fetcher bawaan, dan semua call site AsyncImage sudah dipasangi
 * `placeholder` + `error` (ColorPainter surfaceVariant) supaya gambar
 * gagal tampil sebagai bidang warna, bukan crash / layar kosong
 * (perbaikan 2026-12-22, commit e819a4b). Tes di sini membuktikan
 * sisi runtime-nya: kegagalan muat gambar BERAKHIR sebagai ErrorResult
 * (degraded), TIDAK PERNAH sebagai exception yang lolos ke pemanggil.
 *
 * Semua tes di file ini [LOLOS-DI-BASE] menurut ekspektasi (Coil
 * mengembalikan ErrorResult, bukan melempar) — kunci regresi supaya
 * perbaikan A tidak merusak jalur gambar. Pengecualian dicatat di
 * tiap tes.
 *
 * KEJUJURAN BUKTI: Gradle rusak di VM ini — TIDAK ADA tes di file ini
 * yang sudah dieksekusi; kompilasi + eksekusi hanya terbukti lewat CI
 * (`./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.ImageLoadFailureTest"`). Yang TIDAK diuji di sini:
 * komposisi AsyncImage itu sendiri (tidak ada dependensi compose-test
 * di app/build.gradle.kts) — placeholder/error painter hanya
 * diverifikasi lewat pembacaan kode (9 call site AsyncImage, semuanya
 * memasang placeholder + error; PlayerScreen juga menangani coverUrl
 * null dengan Surface "Tidak ada sampul"). Bukti visual penuh hanya
 * dari perangkat.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ImageLoadFailureTest {

    private fun sampleItem(thumbnails: List<Thumbnail>) = MusicItem(
        itemType = "song",
        id = "id1",
        title = "Lagu 1",
        subtitle = "Artis Tes",
        artists = listOf(ArtistRef("Artis Tes", "UCxxx")),
        album = AlbumRef("Album Tes", "MPREbxxx"),
        duration = null,
        durationSeconds = null,
        plays = null,
        year = null,
        index = null,
        thumbnails = thumbnails,
        url = "https://music.youtube.com/watch?v=id1",
        explicit = false,
    )

    // ------------------------------------------------------------------
    // Model gambar (pure Kotlin — tanpa Robolectric, tanpa jaringan).
    // ------------------------------------------------------------------

    /**
     * V9 [LOLOS-DI-BASE]: item tanpa thumbnail → smallThumbnail() null
     * → AsyncImage(model = null) menampilkan placeholder, bukan crash.
     */
    @Test
    fun smallThumbnail_tanpaThumbnail_null() {
        assertNull(sampleItem(emptyList()).smallThumbnail())
    }

    /**
     * V9 [LOLOS-DI-BASE]: thumbnail dengan URL kosong/blank diabaikan
     * (AsyncImage(model = "") gagal diam-diam) — yang dipakai hanya
     * URL yang bisa dimuat; bila semuanya blank, hasilnya null.
     */
    @Test
    fun smallThumbnail_urlKosong_diabaikan() {
        val item = sampleItem(
            listOf(
                Thumbnail("", 60u, 60u),
                Thumbnail("   ", 120u, 120u),
                Thumbnail("https://example.com/thumb-w60", 60u, 60u),
            ),
        )
        assertEquals("https://example.com/thumb-w60", item.smallThumbnail()?.url)

        val semuaBlank = sampleItem(
            listOf(Thumbnail("", 60u, 60u), Thumbnail(" ", 120u, 120u)),
        )
        assertNull(semuaBlank.smallThumbnail())
    }

    // ------------------------------------------------------------------
    // Eksekusi Coil ImageLoader (Robolectric — tanpa jaringan nyata
    // kecuali tes terakhir yang ditandai).
    // ------------------------------------------------------------------

    private fun buildLoader(context: Context): ImageLoader =
        ImageLoader.Builder(context).build()

    /**
     * V9 [LOLOS-DI-BASE]: file lokal yang tidak ada → ErrorResult,
     * bukan exception. Ini jalur fetcher file Coil; memastikan
     * `ImageLoader.execute` tidak pernah melempar untuk data yang
     * tidak bisa dimuat.
     */
    @Test
    fun imageLoader_fileTidakAda_errorResultBukanThrow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val loader = buildLoader(context)
        val request = ImageRequest.Builder(context)
            .data(File("/definitely/not/here-cover.png"))
            .build()

        val result = runBlocking { loader.execute(request) }

        assertTrue("hasil harus ErrorResult, bukan $result", result is ErrorResult)
        assertNotNull((result as ErrorResult).throwable)
    }

    /**
     * V9 [LOLOS-DI-BASE]: model null → ErrorResult, bukan crash.
     * Menutup jalur AsyncImage(model = null) di level loader.
     */
    @Test
    fun imageLoader_dataNull_errorResultBukanThrow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val loader = buildLoader(context)
        val request = ImageRequest.Builder(context)
            .data(null)
            .build()

        val result = runBlocking { loader.execute(request) }

        assertTrue("hasil harus ErrorResult, bukan $result", result is ErrorResult)
    }

    /**
     * V9 [LOLOS-DI-BASE, sensitif-lingkungan]: URL remote yang tidak
     * bisa di-resolve (TLD `.invalid` yang dicadangkan — tidak pernah
     * ada di DNS) → ErrorResult lewat OkHttp network fetcher, bukan
     * exception dan bukan hang. Ini satu-satunya tes di file ini yang
     * menyentuh resolver DNS; kegagalan DNS untuk `.invalid` harusnya
     * instan (NXDOMAIN), dan `withTimeoutOrNull(20 dtk)` menjaga tes
     * tetap selesai bila lingkungan CI memperlambat DNS. Bila tes ini
     * timeout di CI, penyebabnya lingkungan (DNS lambat), bukan
     * perilaku aplikasi — bedakan dari kegagalan lain saat membaca
     * hasil CI.
     */
    @Test
    fun imageLoader_hostTidakValid_errorResultBukanThrow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val loader = buildLoader(context)
        val request = ImageRequest.Builder(context)
            .data("https://invalid.invalid/cover-tidak-ada.png")
            .build()

        val result = runBlocking {
            withTimeoutOrNull(20_000) { loader.execute(request) }
        } ?: fail("ImageLoader.execute tidak selesai dalam 20 detik untuk host .invalid")

        assertTrue("hasil harus ErrorResult, bukan $result", result is ErrorResult)
    }
}
