// Top-level build file for AI Guitar Coach.
// Versions are mirrored 1:1 in gradle/libs.versions.toml and in
// .github/workflows/build-apk.yml (compileSdk / ndk / cmake).
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.1.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.10" apply false
}
