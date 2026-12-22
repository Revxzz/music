package com.musictoday.launch

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * SAFE MODE launch (A11, 2026-12-22).
 *
 * Latar: APK v4 (run #22) lolos CI — tes 0 FAILED — tapi tetap crash
 * saat dibuka di perangkat Malik. Penyebab crash belum diketahui
 * (logcat belum ada), dan dua jalur launch berat masih tanpa
 * perlindungan per-langkah: `PlaybackService.getEngine()` dipanggil
 * di dalam `remember { }` saat komposisi pertama MainActivity (bila
 * melempar, komposisi crash → aplikasi mati), dan core native dibangun
 * sinkron di `Application.onCreate` (memblokir frame pertama).
 *
 * Kelas ini adalah mesin langkah launch yang murni Kotlin (tanpa
 * Android, tanpa Compose) supaya bisa diuji di JVM tanpa Robolectric:
 * tiap langkah dijalankan terpisah dan kegagalannya ditangkap
 * sendiri-sendiri, jadi satu langkah gagal tidak membunuh langkah
 * lain dan tidak membunuh launch. [MainActivity][com.musictoday.MainActivity]
 * yang memetakan status ini ke UI: layar error ramah bahasa Indonesia
 * + tombol "Coba Lagi" per langkah gagal, sementara bagian aplikasi
 * yang langkahnya berhasil tetap tampil.
 *
 * Bukan error boundary umum: langkah yang gagal TETAP gagal sampai
 * di-retry ([retry]/[retryAllFailed]) — tidak ada retry otomatis
 * tersembunyi, dan tidak ada data palsu yang dikembalikan.
 */
enum class LaunchStep(val label: String) {
    /** Mesin musik native (core Rust/JNA) + repository/audio source di atasnya. */
    CORE("Mesin musik"),

    /** Database Room lokal (favorit, riwayat, playlist). */
    DATABASE("Database lokal"),

    /** Mesin playback tunggal (ExoPlayer + PlayerRepository milik PlaybackService). */
    PLAYER("Pemutar audio"),
}

/** Status satu langkah launch. */
sealed class LaunchStepStatus {
    /** Belum dijalankan. */
    object Pending : LaunchStepStatus()

    /** Sedang dijalankan. */
    object Running : LaunchStepStatus()

    /** Berhasil — bagian aplikasi yang bergantung padanya boleh tampil. */
    object Ready : LaunchStepStatus()

    /** Gagal — [message] adalah pesan exception pemicu (apa adanya). */
    data class Failed(val message: String) : LaunchStepStatus()
}

/** Potret status semua langkah launch pada satu saat. */
data class LaunchSnapshot(val steps: Map<LaunchStep, LaunchStepStatus>) {
    init {
        require(steps.keys.containsAll(LaunchStep.values().toList())) {
            "LaunchSnapshot harus memuat semua LaunchStep"
        }
    }

    fun status(step: LaunchStep): LaunchStepStatus = steps.getValue(step)

    /** Langkah-langkah yang gagal, sesuai urutan enum. */
    val failedSteps: List<LaunchStep>
        get() = LaunchStep.values().filter { status(it) is LaunchStepStatus.Failed }

    val hasFailures: Boolean get() = failedSteps.isNotEmpty()

    val allReady: Boolean
        get() = LaunchStep.values().all { status(it) is LaunchStepStatus.Ready }

    /** True bila tidak ada langkah yang masih Pending/Running. */
    val isSettled: Boolean
        get() = LaunchStep.values().all {
            val s = status(it)
            s is LaunchStepStatus.Ready || s is LaunchStepStatus.Failed
        }

    fun failureMessage(step: LaunchStep): String? =
        (status(step) as? LaunchStepStatus.Failed)?.message
}

/**
 * Menjalankan langkah-langkah launch secara berurutan ([runAll]) atau
 * satu per satu ([runStep]/[retry]).
 *
 * Kontrak:
 * - Tiap langkah dibungkus try/catch [Throwable] sendiri: [Error]
 *   seperti [UnsatisfiedLinkError]/[NoClassDefFoundError] (jenis yang
 *   dulu membunuh launch v3) ikut ditangkap dan dicatat sebagai
 *   [LaunchStepStatus.Failed], bukan dilempar ke pemanggil.
 * - [CancellationException] TIDAK ditangkap — pembatalan coroutine
 *   harus tetap menjalar; langkah dikembalikan ke Pending supaya
 *   retry berikutnya bisa menjalankannya lagi.
 * - Langkah yang gagal tidak menghentikan langkah berikut ([runAll]
 *   terus ke langkah selanjutnya).
 * - Aksi boleh null (langkah tidak terdaftar): dianggap sukses —
 *   pemakaian normal selalu mendaftarkan ketiga langkah.
 */
class SafeLaunch(
    private val actions: Map<LaunchStep, suspend () -> Unit>,
) {
    private val _state = MutableStateFlow(
        LaunchSnapshot(LaunchStep.values().associateWith { LaunchStepStatus.Pending }),
    )

    /** Status terakhir; dibaca UI lewat `collectAsStateWithLifecycle()`. */
    val state: StateFlow<LaunchSnapshot> = _state.asStateFlow()

    /** Jalankan semua langkah sesuai urutan enum; kegagalan satu langkah tidak menghentikan yang lain. */
    suspend fun runAll() {
        for (step in LaunchStep.values()) runStep(step)
    }

    /** Jalankan (ulang) satu langkah; statusnya diperbarui sebelum dan sesudah jalan. */
    suspend fun runStep(step: LaunchStep) {
        update(step, LaunchStepStatus.Running)
        try {
            actions[step]?.invoke()
            update(step, LaunchStepStatus.Ready)
        } catch (e: CancellationException) {
            update(step, LaunchStepStatus.Pending)
            throw e
        } catch (t: Throwable) {
            update(step, LaunchStepStatus.Failed(friendlyMessage(t)))
        }
    }

    /** Alias [runStep] untuk tombol "Coba Lagi". */
    suspend fun retry(step: LaunchStep) = runStep(step)

    /** Ulangi semua langkah yang gagal (urutan enum); langkah yang sudah Ready tidak diulang. */
    suspend fun retryAllFailed() {
        for (step in state.value.failedSteps) runStep(step)
    }

    private fun update(step: LaunchStep, status: LaunchStepStatus) {
        _state.update { snapshot -> snapshot.copy(steps = snapshot.steps + (step to status)) }
    }

    private fun friendlyMessage(t: Throwable): String =
        t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName
}
