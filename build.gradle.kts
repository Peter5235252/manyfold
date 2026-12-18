// Top-level build file. Kotlin support is built into AGP 9.1+; the old
// org.jetbrains.kotlin.android plugin is intentionally not applied.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
