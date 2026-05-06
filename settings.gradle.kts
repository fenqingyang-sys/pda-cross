pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
        google()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

rootProject.name = "pda-cross"

include(
    ":app",
    ":core:codec",
    ":core:crypto",
    ":core:iso8583",
    ":core:emvtlv",
    ":core:transport",
    ":core:nac",
    ":core:storage",
)
