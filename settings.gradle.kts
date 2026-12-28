pluginManagement {
    repositories { gradlePluginPortal(); google(); mavenCentral() }
    plugins {
        kotlin("jvm") version "2.0.21"
        kotlin("android") version "2.0.21"
        kotlin("plugin.serialization") version "2.0.21"
        id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
        // At least 8.9 is needed for SDK 36.
        id("com.android.application") version "8.9.3"
    }
}
dependencyResolutionManagement { repositories { mavenCentral(); google() } }
rootProject.name = "HafganaRadar"
include(":engine", ":scan", ":server")
// Everything but the app can be built and tested on a machine without the Android SDK.
if (System.getenv("HAFGANA_ENGINE_ONLY") == null) include(":app")
