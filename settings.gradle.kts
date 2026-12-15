pluginManagement {
    repositories {
        // GitHub Actions can only reliably reach the canonical repositories.
        // Put them first: KSP 2.x lives on Maven Central / the Plugin Portal and
        // is not published to Google Maven, so resolving from a Chinese mirror
        // first makes CI fail when that mirror is unreachable.
        google()
        mavenCentral()
        gradlePluginPortal()
        // Fallbacks for local development on networks with restricted access.
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://maven.aliyun.com/repository/google")
        maven("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/")
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Fallbacks for local development on networks with restricted access.
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
        maven("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/")
    }
}

rootProject.name = "UltraSend"
include(":app")
