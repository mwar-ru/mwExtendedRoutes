pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

rootProject.name = "mwExtendedRoutes"

val target = System.getenv("MW_BUILD_TARGET")?.lowercase() ?: "all"
if (target == "all" || target == "android") {
    include(":app")
}
if (target == "all" || target == "desktop") {
    include(":desktop")
}
