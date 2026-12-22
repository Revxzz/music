package com.musictoday

import android.app.Application
import com.musictoday.player.DownloadUrlProvider
import com.musictoday.player.PlaybackService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.musictoday_core.MusicToday
import uniffi.musictoday_core.NoPointer

/**
 * Tes lazy-init [MusicTodayApp.downloadUrlProvider] (E2, 2026-12-22).
 *
 * Latar: D2 (komit 8701be7) sudah memindahkan pembangunan provider
 * keluar dari `onCreate` ke getter malas — tapi TIDAK ADA tes yang
 * membuktikan kemalasan itu, dan `buildDownloadUrlProvider` lama TIDAK
 * menangkap kegagalan pembangunan: bila sentuhan pertama pada kelas
 * `RustDownloadUrlProvider` melempar `Error` muat-kelas (mis.
 * `NoClassDefFoundError` bila kelas UniFFI/JNA hilang dari APK),
 * Error itu lolos dari getter — yang dipanggil
 * `workManagerConfiguration` dari `WorkManager.getInstance()` di thread
 * pemanggil saat pengguna menekan unduh — dan crash. E2 menutup celah
 * itu (tangkap `Throwable` → [UnavailableDownloadUrlProvider]) dan
 * membuktikannya di sini.
 *
 * Observasi kemalasan butuh seam: konstruktor `RustDownloadUrlProvider`
 * trivial (hanya menyimpan referensi core) tanpa efek samping yang
 * terlihat, jadi tes memasang [MusicTodayApp.downloadUrlProviderFactory]
 * pencatat — menghitung berapa kali provider dibangun dan core apa yang
 * diterimanya. Pola seam sama seperti [MusicTodayApp.coreFactory].
 *
 * Pola Robolectric sama seperti [SharedCoreWiringTest] /
 * [CoreUnavailableTest]: `@Config(application = Application::class)`
 * supaya framework TIDAK membuat `MusicTodayApp` dari manifest sebelum
 * tes, lalu `MusicTodayApp().apply { onCreate() }` eksplisit setelah
 * seam dipasang.
 *
 * "Pemakaian pertama tetap bekerja sama seperti sekarang" untuk jalur
 * produksi (provider nyata → `proxyUrl` dari `download/v3`) SUDAH
 * dibuktikan [SharedCoreWiringTest.satuInstanceDipakaiRepositoryAudioSourceDanProvider];
 * tes di sini membuktikan kemalasan + kegagalan graceful, bukan
 * mengulang jalur sukses itu.
 *
 * BELUM TERVERIFIKASI: Gradle tidak bisa jalan di VM ini, jadi tes di
 * file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.DownloadUrlProviderLazyTest"` setelah blocker Gradle
 * teratasi (atau di CI run berikutnya).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DownloadUrlProviderLazyTest {

    /** Fake bridge minimal: tidak ada override, tidak ada native. */
    private class FakeMusicToday : MusicToday(NoPointer)

    /** Stub provider pencatat: membuktikan pembangunan + pemakaian pertama. */
    private class CountingProvider : DownloadUrlProvider {
        var buildCount = 0
        var lastCore: MusicToday? = null

        override fun getDownloadUrl(songId: String): String =
            "https://example.com/file-$songId.mp3"
    }

    private lateinit var fake: FakeMusicToday
    private lateinit var counting: CountingProvider

    @Before
    fun setUp() {
        fake = FakeMusicToday()
        counting = CountingProvider()
        MusicTodayApp.coreFactory = { fake }
        MusicTodayApp.downloadUrlProviderFactory = { core ->
            counting.buildCount++
            counting.lastCore = core
            counting
        }
    }

    @After
    fun tearDown() {
        MusicTodayApp.coreFactory = null
        MusicTodayApp.downloadUrlProviderFactory = null
        PlaybackService.audioSourceFactory = null
    }

    @Test
    fun providerTidakDibangunSaatLaunch_dibangunSekaliSaatPertamaDipakai() {
        val app = MusicTodayApp().apply { onCreate() }

        // Launch selesai: provider BELUM dibangun — onCreate tidak
        // menyentuh pabrik sama sekali (D2).
        assertEquals(0, counting.buildCount)

        // Pembacaan pertama membangunnya, dari core bersama yang sama.
        val first = app.downloadUrlProvider
        assertEquals(1, counting.buildCount)
        assertSame(fake, counting.lastCore)
        assertSame(counting, first)

        // Pembacaan berikutnya memakai instance yang sama — tidak
        // dibangun ulang.
        assertSame(first, app.downloadUrlProvider)
        assertEquals(1, counting.buildCount)

        // Pemakaian pertama bekerja: URL yang sama seperti yang
        // dikembalikan provider.
        assertEquals(
            "https://example.com/file-song-x.mp3",
            app.downloadUrlProvider.getDownloadUrl("song-x"),
        )
        assertEquals(1, counting.buildCount)
    }

    @Test
    fun pembangunanProviderGagal_errorRamahBukanCrash() {
        // Simulasi sentuhan pertama pada kelas RustDownloadUrlProvider
        // melempar Error muat-kelas (kelas UniFFI/JNA hilang dari APK).
        MusicTodayApp.downloadUrlProviderFactory = {
            throw NoClassDefFoundError("com/sun/jna/Native")
        }
        val app = MusicTodayApp().apply { onCreate() }

        // Membaca provider TIDAK melempar — kegagalan pembangunan
        // berakhir di varian terdegradasi, bukan crash di thread
        // pemanggil (WorkManager.getInstance() saat pengguna menekan
        // unduh).
        val provider = app.downloadUrlProvider

        // Pemakaian pertama gagal dengan pesan yang bisa sampai ke
        // pengguna (IllegalStateException biasa, ditangkap
        // DownloadWorker.doWork → Result.failure()).
        val error = assertThrows(IllegalStateException::class.java) {
            provider.getDownloadUrl("song-a")
        }
        assertTrue(error.message!!.contains("Mesin musik tidak tersedia"))

        // Hasil terdegradasi di-cache: baca berikutnya tidak melempar
        // dan tidak mencoba membangun ulang.
        assertSame(provider, app.downloadUrlProvider)
        assertThrows(IllegalStateException::class.java) {
            app.downloadUrlProvider.getDownloadUrl("song-a")
        }
    }

    @Test
    fun modeTerdegradasi_providerJugaMalas() {
        // Core gagal total (mode terdegradasi): provider tetap TIDAK
        // dibangun saat launch, dan dibangun malas dari core null.
        MusicTodayApp.coreFactory = {
            throw UnsatisfiedLinkError(
                "dlopen failed: library \"libmusictoday_core.so\" not found",
            )
        }
        MusicTodayApp.downloadUrlProviderFactory = { core ->
            counting.buildCount++
            counting.lastCore = core
            UnavailableDownloadUrlProvider
        }
        val app = MusicTodayApp().apply { onCreate() }

        assertEquals(0, counting.buildCount)

        val provider = app.downloadUrlProvider
        assertEquals(1, counting.buildCount)
        assertEquals(null, counting.lastCore)
        assertSame(UnavailableDownloadUrlProvider, provider)

        assertEquals(
            "Mesin musik tidak tersedia di perangkat ini. " +
                "Coba tutup lalu buka lagi aplikasi.",
            assertThrows(IllegalStateException::class.java) {
                provider.getDownloadUrl("song-a")
            }.message,
        )
    }
}
