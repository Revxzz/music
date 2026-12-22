package com.musictoday.ui.settings

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tes RealCacheCleaner (D3).
 *
 * Butuh Robolectric karena memakai [Context.cacheDir] asli (bukan mock):
 * file `*.json` dibuat di cacheDir aplikasi tes, lalu [RealCacheCleaner]
 * dipanggil dan keberadaan file diperiksa. Cache gambar Coil diganti
 * lambda perekam — ImageLoader asli sengaja tidak dipakai di sini
 * (cukup diuji lewat [SettingsViewModelTest] + verifikasi manual di
 * perangkat; memuat Coil penuh di Robolectric rapuh dan di luar
 * cakupan tes ini).
 */
@RunWith(RobolectricTestRunner::class)
class RealCacheCleanerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun cleaner(clearImage: suspend () -> Unit = {}) =
        RealCacheCleaner(context, clearImageCache = clearImage)

    @Test
    fun clearAll_menghapusFileJsonRustDiCacheDir() = runTest {
        val home = File(context.cacheDir, "home.json").apply { writeText("{}") }
        val search = File(context.cacheDir, "search_q.json").apply { writeText("{}") }
        val keep = File(context.cacheDir, "keep.txt").apply { writeText("bukan cache rust") }
        val sub = File(context.cacheDir, "image_cache").apply { mkdirs() }
        val subFile = File(sub, "cover.jpg").apply { writeText("gambar") }

        cleaner().clearAll()

        assertFalse(home.exists())
        assertFalse(search.exists())
        // Bukan *.json di akar cacheDir → tidak disentuh.
        assertTrue(keep.exists())
        // Subdirektori (mis. image_cache Coil) → bukan urusan langkah ini.
        assertTrue(subFile.exists())

        keep.delete()
        subFile.delete()
        sub.delete()
    }

    @Test
    fun clearAll_memanggilPenghapusCacheGambar() = runTest {
        var imageCalls = 0
        cleaner(clearImage = { imageCalls++ }).clearAll()

        assertEquals(1, imageCalls)
    }

    @Test
    fun clearAll_cacheGambarGagal_tetapHapusFileRustLaluLempar() = runTest {
        val home = File(context.cacheDir, "home.json").apply { writeText("{}") }

        try {
            cleaner(clearImage = { throw RuntimeException("coil gagal") }).clearAll()
            fail("seharusnya melempar IllegalStateException")
        } catch (e: IllegalStateException) {
            assertTrue(e.message?.contains("coil gagal") == true)
        }

        // Langkah Rust tetap jalan walau langkah gambar gagal.
        assertFalse(home.exists())
    }

    @Test
    fun clearAll_tanpaFileCache_tidakGagal() = runTest {
        // cacheDir kosong (atau tanpa *.json) → clearAll sukses, bukan error.
        context.cacheDir.listFiles { f -> f.isFile && f.extension == "json" }
            ?.forEach { it.delete() }

        cleaner().clearAll()
    }

    @Test
    fun clearRustFileCache_mengembalikanJumlahYangDihapus() {
        val a = File(context.cacheDir, "a.json").apply { writeText("{}") }
        val b = File(context.cacheDir, "b.json").apply { writeText("{}") }

        assertEquals(2, RealCacheCleaner.clearRustFileCache(context.cacheDir))

        assertFalse(a.exists())
        assertFalse(b.exists())
    }
}
