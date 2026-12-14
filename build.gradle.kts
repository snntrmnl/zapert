// AGP 9 ships built-in Kotlin support: the kotlin-android plugin is NOT applied in :app,
// it is only declared here to pin the Kotlin Gradle Plugin version to match the Compose compiler.
plugins {
    id("com.android.application") version "9.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
