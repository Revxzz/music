plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.musictoday"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.musictoday"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // C1 (wave/c1, 2026-12-22): resConfigs "en" + "in" — buang string
        // library untuk 83 locale lain dari APK.
        // Ukuran APK v4 (aapt2 dump resources, app-arm64-v8a-debug.apk):
        // 85 config locale, 4.690 nilai string locale (~148,7 KB teks UTF-8
        // mentah) — SEMUANYA string library (Media3/ExoPlayer, material3,
        // appcompat, WorkManager: exo_*, media3_*, close_drawer,
        // navigation_menu, error_message_*, call_notification_* ...).
        // String milik aplikasi sendiri hanya app_name ("Music Today",
        // netral bahasa) di values/ tanpa varian locale; SEMUA teks UI
        // aplikasi hardcode Bahasa Indonesia di Kotlin (Beranda, Cari,
        // Jeda, Putar, Unduh, ...), jadi tidak ada string aplikasi yang
        // hilang. "en" = fallback default (tidak ada config en telanjang
        // di v4; Inggris adalah config default tanpa qualifier) + varian
        // en-rGB/en-rIN/en-rAU/en-rCA ikut kept; "in" = 57 string library
        // Bahasa Indonesia dipertahankan untuk perangkat locale Indonesia.
        // Perangkat locale lain jatuh ke default Inggris untuk string
        // library (notifikasi Media3, error ExoPlayer) — tradeoff standar,
        // UI aplikasi tetap Indonesia karena hardcode.
        // Estimasi hemat: ~141 KB string mentah yang dibuang + overhead
        // config di resources.arsc (arsc v4 337.208 B, STORED/tanpa
        // kompresi) → hemat APK ≈ 140–150 KB (~1,3% APK arm64 v4 11,1 MB).
        // ANGKA AKHIR HANYA TERBUKTI LEWAT CI: APK tidak bisa di-build
        // lokal (Gradle rusak di VM — socket Java→Java loopback).
        // Lihat docs/ledger-wave/c1.md untuk hitungan lengkap.
        resConfigs("en", "in")
    }

    buildTypes {
        // R8 di DEBUG (tim "optimasi gila", 2026-12-22): minify + shrinkResources
        // aktif supaya efek R8 terukur lewat CI run berikutnya (:app:assembleDebug)
        // TANPA keystore — tidak ada signing/release yang disentuh di sini.
        // Keputusan keystore K1-K6 milik Malik, masih terbuka; blok release
        // di bawah tetap isMinifyEnabled = false sampai keputusan itu ada.
        // Catatan: Gradle lokal rusak (socket Java->Java loopback), jadi
        // validasi kompilasi R8 HANYA lewat GitHub Actions; lihat
        // docs/analysis/R8-VALIDATION.md §1 + §5 (risiko unit test debug).
        debug {
            isMinifyEnabled = true
            isShrinkResources = true
            // C1 (wave/c1, 2026-12-22): matikan pseudo-locale debug.
            // APK v4 membawa config en-rXC (pseudo-locale AGP, 26 string
            // library, ~8,2 KB teks mentah — blok locale tunggal terbesar
            // kedua setelah yang berbahasa non-Latin). Pseudo-locale hanya
            // untuk pengujian tampilan string panjang; tidak dipakai
            // aplikasi (tidak ada locale-switcher, UI hardcode Indonesia).
            // Debug-only; tidak mengubah perilaku rilis.
            isPseudoLocalesEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    // Keputusan N6 (Malik, 2026-12-21 02:12 WIB): split per ABI — target
    // ≤5 MB berlaku PER APK per ABI; APK universal ditinggalkan, arm64-only
    // hanya fallback (docs/analysis/PERF-ABI-SPLIT.md §7–§8).
    // versionCode SAMA untuk kedua APK (aturan sideload R6) — verifikasi
    // saat build pertama (Gradle diblokir saat ini).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets {
        getByName("main") {
            // .so hasil build cargo-ndk (jembatan UniFFI) tinggal di core/jniLibs
            jniLibs.srcDirs("../core/jniLibs")
        }
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // JNA-TRIM (docs/analysis/JNA-TRIM.md): JNA 5.16.0 JAR membawa
            // libjnidispatch untuk 28 platform di dalam jar-nya; 7 file
            // non-.so (AIX/macOS/Windows) ikut masuk ke APK padahal tidak
            // pernah dipakai di Android (JNA di Android hanya mencari
            // android-<abi>, yang bahkan tidak ada di jar ini).
            // Sejak fix JNA-DISPATCH (JNA jar -> AAR), classes.jar di AAR
            // TIDAK lagi mengandung resource native apa pun, jadi excludes
            // di bawah ini sudah menjadi no-op — dipertahankan sebagai
            // pengaman bila dependensi kembali ke jar. File .so dispatch
            // Android kini datang dari jni/<abi>/ AAR (bukan resource),
            // jadi TIDAK ada file android-* yang dibuang di sini.
            // Binding UniFFI tidak disentuh.
            excludes += "com/sun/jna/aix-ppc/libjnidispatch.a"
            excludes += "com/sun/jna/aix-ppc64/libjnidispatch.a"
            excludes += "com/sun/jna/darwin-aarch64/libjnidispatch.jnilib"
            excludes += "com/sun/jna/darwin-x86-64/libjnidispatch.jnilib"
            excludes += "com/sun/jna/win32-aarch64/jnidispatch.dll"
            excludes += "com/sun/jna/win32-x86-64/jnidispatch.dll"
            excludes += "com/sun/jna/win32-x86/jnidispatch.dll"
        }
    }
}

dependencies {
    val media3 = "1.5.0"
    val room = "2.6.1"

    // Kotlin + coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // core-ktx — MainActivity memakai androidx.core.content.ContextCompat
    implementation("androidx.core:core-ktx:1.13.1")

    // Compose (dipakai Task 5; dideklarasi di sini agar MainActivity stub bisa compile)
    // 2024.12.00 TIDAK ADA di Google Maven (404) — rilis Desember 2024 adalah
    // 2024.12.01 (material3 1.3.1, sama seperti APK asli). Build pertama gagal
    // di checkDebugAarMetadata karena versi ini (run 50783673996, 17:49 WIB).
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    // ui-tooling-preview: 0 pemakaian di main+test (tidak ada @Preview /
    // import androidx.compose.ui.tooling.preview — audit DEPS-AUDIT.md §2).
    // Hanya debugImplementation agar kelas Preview tidak ikut ke APK rilis.
    debugImplementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // C4 (APK-SIZE-ANDROIDX-OTHER-B9 §4.4, diverifikasi ulang di APK v4):
    // ProfileInstaller 1.3.1 (runtime dep activity 1.9.3, POM terverifikasi
    // dari Google Maven) hanya memasang baseline profile; repo tidak punya
    // baseline-prof.txt dan APK v4 tidak mengandung .prof apa pun, jadi
    // ProfileInstallReceiver + ProfileInstallerInitializer di APK v4
    // (23 kelas / 131 method / 10.634 B kode, ~4,5 KB deflate) tidak pernah
    // berguna. Exclude aman; butuh CI hijau sebagai bukti (Gradle rusak
    // di VM ini). Manifest hasil merge ikut kehilangan receiver karena
    // manifest fragment-nya datang dari AAR profileinstaller sendiri.
    implementation("androidx.activity:activity-compose:1.9.3") {
        exclude(group = "androidx.profileinstaller")
    }
    implementation("androidx.navigation:navigation-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    // Coil 3 TIDAK menyertakan network fetcher bawaan (berbeda dengan Coil 2):
    // tanpa ini, SEMUA cover art remote gagal dimuat diam-diam (dex APK v3:
    // nol class coil3/network/**). Perbaikan "tidak ada gambar" 2026-12-22.
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")

    // Media3 playback (Task 3)
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-common:$media3")

    // Room (Task 4)
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    // WorkManager (DownloadWorker, Task 4)
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // HTTP (DownloadWorker; Rust core memakai reqwest sendiri)
    // 4.12.0 -> 4.12.1 (audit DEPS-AUDIT.md §3): patch keamanan sertifikat
    // eMudhra, tanpa perubahan API; POM 4.12.1 tetap memakai okio 3.6.0.
    implementation("com.squareup.okhttp3:okhttp:4.12.1")

    // JNA — dipakai binding UniFFI hasil generate (uniffi.musictoday_core).
    // WAJIB @aar (bukan jar): jar JNA 5.16.0 TIDAK mengandung
    // libjnidispatch Android sama sekali (tanpa entri android-*), sehingga
    // Native.<clinit> gagal di perangkat (lihat docs/analysis/JNA-DISPATCH-FIX.md).
    // AAR resmi yang sama (Maven Central, SHA-1 terverifikasi) membawa
    // jni/arm64-v8a + jni/armeabi-v7a/libjnidispatch.so yang dipaketkan AGP
    // ke lib/<abi>/ — persis yang dicari System.loadLibrary("jnidispatch").
    // Split ABI sudah membatasi ke arm64-v8a + armeabi-v7a, jadi .so AAR
    // untuk x86/x86_64/mips/armeabi tidak ikut masuk APK.
    // 5.16.0 -> 5.17.0 (perbaikan crash-on-launch APK v3, 2026-12-22):
    // JNA 5.16.0 SIGSEGV di JNI_OnLoad pada Android 15 dengan page size
    // 16 KB (upstream issue #1647, Pixel 9 ARM64 Android 15 16 KB:
    // System.loadLibrary("jnidispatch") tampak "ok" lalu Fatal signal 11
    // di libjnidispatch.so); changelog resmi JNA 5.17.0: "#1647: Fix calls
    // to jnidispatch on Android with 16KB page size (part 2)". 5.17.0
    // terverifikasi ada di Maven Central (rilis 16 Mar 2025).
    implementation("net.java.dev.jna:jna:5.17.0@aar")

    // Unit tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // G1 + G3 (tes UI Compose di Robolectric, 2026-12-22): G1 regression
    // test jalur launch (MainActivity — createAndroidComposeRule +
    // onNodeWithText); G3 SafeModeTest (layar Mode Aman + tombol retry
    // — createEmptyComposeRule + ActivityScenario). ui-test-junit4
    // dikelola BOM Compose di atas; ui-test-manifest
    // (debugImplementation, sesuai pola resmi Compose) menyediakan
    // activity host untuk createComposeRule. Keduanya test-only: tidak
    // ada yang masuk APK, tidak ada perubahan perilaku produksi, tidak
    // ada dependensi runtime baru.
    // room-testing dihapus di audit ini (DEPS-AUDIT.md §2): 0 pemakaian di test.
    // TestListenableWorkerBuilder untuk DownloadWorkerTest (perbaikan I8,
    // putaran revisi 1) — versi sama dengan work-runtime-ktx di atas.
    testImplementation("androidx.work:work-testing:2.10.0")
}
