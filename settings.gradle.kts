pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://redirector.gvt1.com/edgedl/android/maven2") {
            name = "GoogleMavenDownload"
            content { includeGroupByRegex("androidx[.].*"); includeGroupByRegex("com[.]android[.].*") }
        }
        mavenCentral()
    }
}
rootProject.name = "AB Music"
include(":app")
