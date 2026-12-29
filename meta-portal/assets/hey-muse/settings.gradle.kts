pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "hey-muse"
includeBuild("muse-gadget-android") {
    dependencySubstitution {
        listOf("core", "media-rtc", "wakeword").forEach {
            substitute(module("com.github.muserooms.muse-gadget-android:$it")).using(project(":$it"))
        }
    }
}
include(":app")
