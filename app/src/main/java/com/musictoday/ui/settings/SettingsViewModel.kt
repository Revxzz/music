package com.musictoday.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.ViewModel
import com.musictoday.ui.theme.ThemeMode
import com.musictoday.ui.theme.ThemePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Info aplikasi yang ditampilkan di layar Pengaturan. */
data class AppInfo(
    val appName: String,
    val versionName: String,
    val versionCode: Long,
)

/**
 * Baca info aplikasi dari PackageManager. Gagal baca (tidak mungkin
 * dalam praktik, tapi jangan crash layar Pengaturan karenanya) →
 * fallback ke nilai yang dikenal dari build.gradle.kts.
 */
fun readAppInfo(context: Context): AppInfo {
    return try {
        val packageManager = context.packageManager
        val packageInfo = packageManager.getPackageInfo(context.packageName, 0)
        val appName = try {
            packageInfo.applicationInfo
                ?.loadLabel(packageManager)?.toString()
                ?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } ?: "Music Today"
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }
        AppInfo(
            appName = appName,
            versionName = packageInfo.versionName ?: "1.0.0",
            versionCode = versionCode,
        )
    } catch (_: PackageManager.NameNotFoundException) {
        AppInfo(appName = "Music Today", versionName = "1.0.0", versionCode = 1)
    }
}

/** State layar Pengaturan. Error ditampilkan sebagai teks, bukan crash. */
data class SettingsUiState(
    val appInfo: AppInfo,
    /** Dialog konfirmasi hapus cache sedang tampil. */
    val showClearConfirm: Boolean = false,
    /** Penghapusan cache sedang berjalan. */
    val isClearing: Boolean = false,
    /** Hapus cache terakhir berhasil. */
    val cacheCleared: Boolean = false,
    val error: String? = null,
)

/**
 * Cleaner no-op untuk konstruktor tema saja (tes D6): layar Pengaturan
 * yang dibangun hanya untuk tema tidak pernah memanggil clearAll().
 */
private object NoopCacheCleaner : CacheCleaner {
    override suspend fun clearAll() {}
}

/**
 * ViewModel layar Pengaturan (D3 + D6, 2026-12-22).
 *
 * D3 — hapus cache, konfirmasi dulu baru hapus: [requestClearCache]
 * hanya menampilkan dialog; penghapusan baru terjadi di
 * [confirmClearCache]. [cancelClearCache] menutup dialog tanpa
 * menyentuh cache apa pun. Kegagalan [CacheCleaner] menjadi state
 * [SettingsUiState.error], bukan crash — mengikuti pola ViewModel lain
 * (MoodsViewModel dkk.). Dispatcher bisa di-inject supaya unit test
 * memakai TestDispatcher tanpa Dispatchers.Main.
 *
 * D6 — pilihan tema: [themeMode]/[setThemeMode] meneruskan ke
 * [ThemePreferences]. Bila [themePreferences] null (tes D3 membangun
 * tanpa preferensi), tema disimpan di flow lokal saja supaya
 * konstruktor lama tetap kompilasi tanpa konteks Android.
 */
class SettingsViewModel(
    private val cacheCleaner: CacheCleaner,
    appInfo: AppInfo,
    private val themePreferences: ThemePreferences? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    /** Konstruktor ringkas untuk tes tema (D6): tanpa cache/appInfo. */
    constructor(themePreferences: ThemePreferences) : this(
        cacheCleaner = NoopCacheCleaner,
        appInfo = AppInfo(appName = "Music Today", versionName = "1.0.0", versionCode = 1),
        themePreferences = themePreferences,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _uiState = MutableStateFlow(SettingsUiState(appInfo = appInfo))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    /** Fallback tema lokal bila themePreferences null (tes D3). */
    private val themeModeFallback = MutableStateFlow(ThemeMode.SYSTEM)

    /** Mode tema saat ini — dari preferensi bila ada, dari fallback bila tidak. */
    val themeMode: StateFlow<ThemeMode> =
        themePreferences?.themeMode ?: themeModeFallback.asStateFlow()

    /** Teruskan pilihan tema ke preferensi (atau ke fallback bila tanpa preferensi). */
    fun setThemeMode(mode: ThemeMode) {
        if (themePreferences != null) {
            themePreferences.setThemeMode(mode)
        } else {
            themeModeFallback.value = mode
        }
    }

    fun requestClearCache() {
        _uiState.update { it.copy(showClearConfirm = true, cacheCleared = false, error = null) }
    }

    fun cancelClearCache() {
        _uiState.update { it.copy(showClearConfirm = false) }
    }

    fun confirmClearCache() {
        // Guard: tap ganda pada "Hapus" saat penghapusan sedang berjalan
        // tidak boleh menjalankan clearAll() dua kali.
        if (_uiState.value.isClearing) return
        _uiState.update { it.copy(showClearConfirm = false, isClearing = true, error = null) }
        scope.launch {
            try {
                cacheCleaner.clearAll()
                _uiState.update { it.copy(isClearing = false, cacheCleared = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isClearing = false,
                        error = "Gagal menghapus cache: ${e.message ?: "kesalahan tidak diketahui"}",
                    )
                }
            }
        }
    }

    /** Tutup pesan hasil (sukses / error) yang sedang tampil. */
    fun dismissMessage() {
        _uiState.update { it.copy(cacheCleared = false, error = null) }
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()    }
}
