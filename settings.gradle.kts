rootProject.name = "copy-cat"

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("vendor/CC-Tweaked/gradle/libs.versions.toml"))
        }
    }
}

includeBuild("vendor/CC-Tweaked/build-logic")
