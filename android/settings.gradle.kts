pluginManagement {
    repositories {
        val localCache = rootDir.resolve(".gradle/pair-maven")
        if (localCache.isDirectory) maven { url = localCache.toURI() }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val localCache = rootDir.resolve(".gradle/pair-maven")
        if (localCache.isDirectory) maven { url = localCache.toURI() }
        google()
        mavenCentral()
    }
}

rootProject.name = "Meijian"
include(":app")
