pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        // For AppMetrica Gradle plugins
        maven("https://ads.maven.yandex.net/")
    }
}

@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // For AppMetrica Gradle plugins
        maven("https://ads.maven.yandex.net/")
    }
    versionCatalogs {
        create("appMetricaLibs") {
            from(files("libs.versions.toml"))
        }
    }
}
