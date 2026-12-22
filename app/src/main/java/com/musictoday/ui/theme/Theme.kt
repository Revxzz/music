package com.musictoday.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Tema MusicToday — satu palet teal, selaras dengan ikon launcher (H3).
 *
 * Audit (2026-12-22, docs/ledger-wave/h3.md): sebelum ini MainActivity
 * memakai `MaterialTheme` polos, jadi warna primer in-app adalah default
 * Material 3 ungu `#6750A4`, sementara ikon launcher / splash adalah teal
 * `#0D9488` (diukur dari piksel `ic_launcher.png`: 86% teal, 14% putih;
 * `logo_musictoday.png`: 89% teal, 7% putih, aksen oranye `#FA961F`).
 * Skema di bawah mengganti ungu itu dengan ramp tonal dari seed teal yang
 * sama, terang + gelap, dan meniadakan default ungu di SEMUA peran
 * (peran yang tidak di-override akan tetap memakai default M3 ungu —
 * termasuk `surfaceContainer*` yang bernuansa ungu di baseline).
 *
 * Kenapa bukan teal mentah `#0D9488` sebagai primer terang: putih di atas
 * `#0D9488` hanya 3,74:1 (gagal WCAG AA 4,5:1 untuk teks). Primer terang
 * memakai tonal gelap `#00696A` (putih 6,50:1); primer gelap memakai
 * tonal terang `#4CDAD0` (teks `#003734` 7,67:1; teks primer di atas latar
 * gelap 10,00:1). Teal mentah `#0D9488` sebagai primer gelap dipertimbang-
 * kan dan ditolak: hanya 4,58:1 sebagai teks di atas latar gelap dan hanya
 * 2,50:1 terhadap `primaryContainer`, jadi aksen tidak terbaca berbeda.
 * Aksen oranye logo `#FA961F` dipakai sebagai keluarga tersier (gelap
 * `#8B4D00` di terang, terang `#FFB787` di gelap) — bukan warna baru.
 * Semua pasangan teks/latar di skema ini ≥ 4,5:1 (tabel lengkap di
 * docs/ledger-wave/h3.md). Splash tidak diubah: `splash_background`
 * sudah `#0D9488` dan sudah selaras dengan ikon.
 *
 * Tipografi tidak disentuh; hanya warna. `darkTheme` mengikuti sistem —
 * sebelumnya aplikasi selalu memakai skema terang default walau sistem
 * gelap, karena tidak ada `darkColorScheme` sama sekali.
 */
private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF00696A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9CF2E8),
    onPrimaryContainer = Color(0xFF00201D),
    inversePrimary = Color(0xFF4CDAD0),
    secondary = Color(0xFF4A6360),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE8E3),
    onSecondaryContainer = Color(0xFF05201D),
    tertiary = Color(0xFF8B4D00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDCC0),
    onTertiaryContainer = Color(0xFF2E1500),
    background = Color(0xFFF4FBF9),
    onBackground = Color(0xFF191C1C),
    surface = Color(0xFFF4FBF9),
    onSurface = Color(0xFF191C1C),
    surfaceVariant = Color(0xFFDAE5E2),
    onSurfaceVariant = Color(0xFF3F4947),
    surfaceTint = Color(0xFF00696A),
    inverseSurface = Color(0xFF2D3131),
    inverseOnSurface = Color(0xFFEFF1F0),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    outline = Color(0xFF5E6A67),
    outlineVariant = Color(0xFFBEC9C6),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF4FBF9),
    surfaceDim = Color(0xFFD8DBDA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEEF4F3),
    surfaceContainer = Color(0xFFE8EFEE),
    surfaceContainerHigh = Color(0xFFE2E9E8),
    surfaceContainerHighest = Color(0xFFDCE4E3),
)

/**
 * Mode tema yang dipilih pengguna (D6, dark mode).
 *
 * - [SYSTEM]: ikuti tema sistem (default — perilaku sebelum D6).
 * - [LIGHT]: selalu terang.
 * - [DARK]: selalu gelap.
 *
 * Disimpan sebagai nama enum di SharedPreferences oleh
 * [ThemePreferences]; [parseThemeMode] memetakan nilai mentah (termasuk
 * nilai tak dikenal dari versi lama/rusak) ke [SYSTEM] supaya pilihan
 * yang korup tidak pernah mematikan tema.
 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/** Petakan nilai mentah preferensi ke [ThemeMode]; null/tak dikenal = [ThemeMode.SYSTEM]. */
fun parseThemeMode(raw: String?): ThemeMode = when (raw) {
    ThemeMode.LIGHT.name -> ThemeMode.LIGHT
    ThemeMode.DARK.name -> ThemeMode.DARK
    else -> ThemeMode.SYSTEM
}

/**
 * Logika pemilihan tema gelap — murni, bisa dites tanpa Android.
 * SYSTEM mengikuti sistem; LIGHT/DARK mengabaikan sistem.
 */
fun resolveDarkTheme(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> systemDark
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF4CDAD0),
    onPrimary = Color(0xFF003734),
    primaryContainer = Color(0xFF00504A),
    onPrimaryContainer = Color(0xFF6FF7EC),
    inversePrimary = Color(0xFF00696A),
    secondary = Color(0xFFB0CCC8),
    onSecondary = Color(0xFF1C3532),
    secondaryContainer = Color(0xFF334744),
    onSecondaryContainer = Color(0xFFCCE8E3),
    tertiary = Color(0xFFFFB787),
    onTertiary = Color(0xFF4D2700),
    tertiaryContainer = Color(0xFF6B3A00),
    onTertiaryContainer = Color(0xFFFFDCC0),
    background = Color(0xFF191C1C),
    onBackground = Color(0xFFE0E3E2),
    surface = Color(0xFF191C1C),
    onSurface = Color(0xFFE0E3E2),
    surfaceVariant = Color(0xFF3F4947),
    onSurfaceVariant = Color(0xFFBEC9C6),
    surfaceTint = Color(0xFF4CDAD0),
    inverseSurface = Color(0xFFE0E3E2),
    inverseOnSurface = Color(0xFF191C1C),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF899391),
    outlineVariant = Color(0xFF3F4947),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF2B3130),
    surfaceDim = Color(0xFF101414),
    surfaceContainerLowest = Color(0xFF0D1110),
    surfaceContainerLow = Color(0xFF191C1C),
    surfaceContainer = Color(0xFF1D2020),
    surfaceContainerHigh = Color(0xFF272B2B),
    surfaceContainerHighest = Color(0xFF323737),
)

/**
 * Tema aplikasi (D6 + H3, 2026-12-22): [MusicTodayTheme] memakai
 * skema teal H3 (selaras ikon launcher) dan pemilihan gelap/terang
 * mengikuti [resolveDarkTheme] D6 (pilihan pengguna SYSTEM/LIGHT/
 * DARK di atas tema sistem). Satu-satunya pemanggil adalah
 * MainActivity, yang mengoper `darkTheme` dari preferensi tersimpan.
 */
@Composable
fun MusicTodayTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        content = content,
    )
}
