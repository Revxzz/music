// Perbaikan 2026-12-22: Maven Central membatasi (HTTP 429) runner GitHub
// Actions sehingga resolusi plugin KSP 2.1.0-1.0.29 gagal dua kali
// (run 50949295999 attempt #1 dan #2) padahal artefaknya ada di repositori.
// Plugin Portal diutamakan untuk plugin (semua plugin yang dipakai ada di
// sana), dan mirror resmi Google untuk Maven Central dipakai sebelum Central
// sendiri supaya build tidak bergantung penuh pada Central yang membatasi.
pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
    }
}
rootProject.name = "musictoday-rebuild"
include(":app")
