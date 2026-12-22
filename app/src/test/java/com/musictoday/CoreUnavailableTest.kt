package com.musictoday

import android.app.Application
import com.musictoday.player.PlaybackService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tes mode terdegradasi [MusicTodayApp] bila core native gagal dibuat
 * (worker A7, gelombang 50 agent, 2026-12-22).
 *
 * Latar: APK v3 crash LANGSUNG saat dibuka — penyebab paling mungkin
 * JNA 5.16.0 SIGSEGV di Android 15 16 KB, dan secara struktural
 * `createSharedCore()` lama membiarkan `java.lang.Error`
 * ([UnsatisfiedLinkError]/[ExceptionInInitializerError]/
 * [NoClassDefFoundError] dari pemuatan JNA/`.so`) lolos dari
 * `catch (e: Exception)` dan membunuh launch di [Application.onCreate].
 * Perbaikannya (komit d55c116): tangkap [Throwable] di `onCreate` +
 * di `createSharedCore()`, lalu jalan mode terdegradasi
 * ([isCoreAvailable] `false`, konsumen diisi implementasi
 * `Unavailable*` yang melempar [IllegalStateException] — sebuah
 * `Exception` biasa yang ditangkap ViewModel/Worker dan ditampilkan
 * sebagai state Error, bukan crash).
 *
 * Sebelum file ini: TIDAK ADA tes yang membuktikan jalur itu. Tes ini
 * mensimulasikan kegagalan muat native TANPA perangkat dan TANPA `.so`:
 * seam [MusicTodayApp.coreFactory] dipasang pabrik yang melempar —
 * persis jenis kegagalan yang dilempar JNA saat `.so` gagal dimuat —
 * lalu membuktikan aplikasi tetap terbentuk dan setiap konsumen gagal
 * secara graceful. SIGSEGV native sendiri TIDAK bisa ditangkap dari
 * Java dan TIDAK diuji di sini; yang diuji adalah semua kegagalan
 * level-Java yang tersisa (itu yang ditutup penangkap `Throwable`).
 *
 * Pola Robolectric sama seperti [SharedCoreWiringTest]:
 * `@Config(application = Application::class)` supaya framework TIDAK
 * membuat `MusicTodayApp` dari manifest sebelum tes, lalu
 * `MusicTodayApp().apply { onCreate() }` eksplisit setelah
 * [MusicTodayApp.coreFactory] dipasang.
 *
 * BELUM TERVERIFIKASI: Gradle tidak bisa jalan di VM ini, jadi tes di
 * file ini ditulis, belum dieksekusi. Jalankan dengan:
 * `./gradlew :app:testDebugUnitTest --tests
 * "com.musictoday.CoreUnavailableTest"` setelah blocker Gradle
 * teratasi (atau di CI run berikutnya).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CoreUnavailableTest {

    @After
    fun tearDown() {
        MusicTodayApp.coreFactory = null
        PlaybackService.audioSourceFactory = null
    }

    /** Bangun aplikasi dengan pabrik core yang selalu gagal seperti
     *  yang dilempar [error]. */
    private fun buildAppWithFailingFactory(error: Throwable): MusicTodayApp {
        MusicTodayApp.coreFactory = { throw error }
        return MusicTodayApp().apply { onCreate() }
    }

    @Test
    fun jnaLoadGagal_unsatisfiedLinkError_aplikasiTetapJalan_modeTerdegradasi() {
        // Simulasi JNA gagal memuat libmusictoday_core.so — jenis Error
        // yang dulu lolos dari catch (e: Exception) dan membunuh launch.
        val app = buildAppWithFailingFactory(
            UnsatisfiedLinkError(
                "dlopen failed: library \"libmusictoday_core.so\" not found",
            ),
        )

        // Aplikasi terbentuk; core dilaporkan tidak tersedia.
        assertFalse(app.isCoreAvailable)
        assertNull(app.sharedCore)

        // Factory PlaybackService memakai audioSource terdegradasi yang
        // sama (bukan null, bukan instance baru).
        assertSame(app.audioSource, PlaybackService.audioSourceFactory?.invoke())

        // Setiap konsumen melempar IllegalStateException (Exception,
        // bukan Error) dengan pesan yang bisa sampai ke pengguna —
        // bukan crash, bukan data palsu, bukan layar kosong.
        val audioError = assertThrows(IllegalStateException::class.java) {
            app.audioSource.getAudio("song-a")
        }
        assertTrue(audioError.message!!.contains("Mesin musik tidak tersedia"))

        val downloadError = assertThrows(IllegalStateException::class.java) {
            app.downloadUrlProvider.getDownloadUrl("song-a")
        }
        assertTrue(downloadError.message!!.contains("Mesin musik tidak tersedia"))

        assertThrows(IllegalStateException::class.java) {
            runBlocking { app.musicRepository.home() }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { app.musicRepository.audio("song-a") }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                app.musicRepository.lyrics("song-a", "Artis", "Judul")
            }
        }

        // Mode terdegradasi BUKAN mode cadangan: tidak ada banner
        // "Mode cadangan" untuk core yang mati total.
        assertFalse(app.musicRepository.isFallbackActive())
    }

    @Test
    fun coreFactoryMelemparExceptionBiasa_jugaModeTerdegradasi() {
        // Regresi: penangkap Throwable harus menutup Exception biasa
        // juga, bukan hanya Error — mis. pabrik gagal karena alasan
        // lain (cache dir, konfigurasi). Perilaku harus sama persis.
        val app = buildAppWithFailingFactory(
            RuntimeException("newWithCache gagal"),
        )

        assertFalse(app.isCoreAvailable)
        assertNull(app.sharedCore)
        assertThrows(IllegalStateException::class.java) {
            app.audioSource.getAudio("song-a")
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { app.musicRepository.search("payung teduh", null) }
        }
    }

    @Test
    fun coreFactoryMelemparNoClassDefFoundError_jugaModeTerdegradasi() {
        // Varian Error kedua dari pemuatan JNA: kelas JNA tidak ada di
        // classpath (mis. dependensi JNA hilang dari APK).
        val app = buildAppWithFailingFactory(
            NoClassDefFoundError("com/sun/jna/Native"),
        )

        assertFalse(app.isCoreAvailable)
        assertNull(app.sharedCore)
        assertEquals(
            "Mesin musik tidak tersedia di perangkat ini. " +
                "Coba tutup lalu buka lagi aplikasi.",
            assertThrows(IllegalStateException::class.java) {
                app.downloadUrlProvider.getDownloadUrl("song-a")
            }.message,
        )
    }
}
