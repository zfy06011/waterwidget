pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
        val flutterStorageBase = System.getenv("FLUTTER_STORAGE_BASE_URL") ?: "https://storage.googleapis.com"
        maven("$flutterStorageBase/download.flutter.io") {
            content { includeGroup("io.flutter") }
        }
    }
}

rootProject.name = "WaterWidget"
include(":app")
if (providers.gradleProperty("clientFixPreview").orNull == "true") {
    apply(from = file("flutter_ui/.android/include_flutter.groovy"))
}
