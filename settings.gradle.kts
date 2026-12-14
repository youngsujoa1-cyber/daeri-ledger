pluginManagement {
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
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // 카카오 SDK (v2-share) — 카카오톡 공식 공유. Maven Central 에 없어 카카오 저장소를 함께 본다
        maven("https://devrepo.kakao.com/nexus/content/groups/public/")
    }
}

rootProject.name = "DaeriLedger"
include(":app")
