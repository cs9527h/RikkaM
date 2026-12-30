pluginManagement {
    includeBuild("build-logic")

    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven("https://repo.itextsupport.com/android")
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "io.objectbox") {
                useModule("io.objectbox:objectbox-gradle-plugin:${requested.version}")
            }
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
        // 不加 mavenLocal()：全仓无 publishToMavenLocal 流程，CI 空 ~/.m2 也能完整解析；
        // 本地 ~/.m2 里的残留构件只会让本机构建与 CI 不一致。本地测 fork 构件请用 init script 临时加。
    }
}

rootProject.name = "rikkahub"
include(":app")
include(":ai")
include(":search")
include(":speech")
include(":common")
include(":document")
include(":web")
include(":material3")
include(":ui")
include(":workspace")
include(":terminal")
include(":app:baselineprofile")
include(":mediagen")
include(":oauth")
